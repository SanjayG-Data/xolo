package app.xolo.speech

import android.content.Context
import android.net.Uri
import app.xolo.debug.XoloLog
import app.xolo.models.ImportState
import app.xolo.models.ModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Speech files (wake word, voice detection, speech-to-text, voices, dictionary).
 * Each one lives in filesDir/speech/<id>/. Archives are unpacked on the phone while
 * the checksum of the downloaded file is computed, and only the needed files are kept.
 */
class SpeechStore(context: Context) {
    private val appContext = context.applicationContext
    val dir = File(appContext.filesDir, "speech").apply { mkdirs() }

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    init {
        dir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.deleteRecursively() }
    }

    fun folder(spec: SpeechModelSpec) = File(dir, spec.id)

    fun isInstalled(spec: SpeechModelSpec) = spec.keep.all { File(folder(spec), it).isFile }

    fun delete(spec: SpeechModelSpec) {
        folder(spec).deleteRecursively()
        XoloLog.i(TAG, "deleted ${spec.id}")
        _version.value++
    }

    fun clearImportMessage() {
        if (_importState.value !is ImportState.Copying) _importState.value = ImportState.Idle
    }

    /** Imports one picked file that [SpeechCatalog.byFileName] recognized. */
    suspend fun import(uri: Uri, spec: SpeechModelSpec, size: Long?): Boolean = withContext(Dispatchers.IO) {
        if (size != null && size != spec.sizeBytes) {
            return@withContext fail(
                "${spec.fileName} is ${ModelStore.mb(size)} but should be ${ModelStore.mb(spec.sizeBytes)}. " +
                    "The download is probably incomplete: download it again.",
            )
        }
        if (dir.usableSpace < spec.sizeBytes * 3 + 100_000_000L) {
            return@withContext fail("Not enough free space for ${spec.displayName}.")
        }
        val part = File(dir, spec.id + ".part").apply { deleteRecursively(); mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            _importState.value = ImportState.Copying(spec.displayName, 0, spec.sizeBytes)
            val raw = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext fail("Could not open ${spec.fileName}.")
            var lastReport = 0L
            val counting = CountingStream(raw) { n ->
                if (n - lastReport > 4_000_000) {
                    lastReport = n
                    _importState.value = ImportState.Copying(spec.displayName, n, spec.sizeBytes)
                }
            }
            val hashed = DigestInputStream(counting, digest)
            hashed.use { ins ->
                if (spec.archive) unpack(ins, spec, part) else copy(ins, File(part, spec.fileName), close = false)
                // Read whatever is left after the archive's end, so the checksum covers the whole file.
                val buf = ByteArray(1 shl 16)
                while (ins.read(buf) >= 0) { /* hashing */ }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (counting.count != spec.sizeBytes || hash != spec.sha256) {
                part.deleteRecursively()
                XoloLog.w(TAG, "verify failed for ${spec.id}: size ${counting.count}, sha $hash")
                return@withContext fail(
                    "${spec.fileName} is damaged or incomplete (checksum does not match). Please download it again.",
                )
            }
            val missing = spec.keep.filterNot { File(part, it).isFile }
            if (missing.isNotEmpty()) {
                part.deleteRecursively()
                return@withContext fail("${spec.fileName} does not contain ${missing.joinToString()}.")
            }
            val target = folder(spec)
            target.deleteRecursively()
            if (!part.renameTo(target)) return@withContext fail("Could not save ${spec.displayName}.")
            _version.value++
            XoloLog.i(TAG, "imported and verified ${spec.id}")
            _importState.value = ImportState.Done(
                "${spec.displayName} imported and verified ✓\n" +
                    "You can delete \"${spec.fileName}\" from Downloads now.",
            )
            true
        } catch (e: Throwable) {
            part.deleteRecursively()
            if (e is CancellationException) {
                _importState.value = ImportState.Idle
                throw e
            }
            XoloLog.e(TAG, "import of ${spec.id} failed", e)
            fail("Import of ${spec.fileName} failed: ${e.message}")
        }
    }

    private suspend fun unpack(ins: InputStream, spec: SpeechModelSpec, into: File) {
        val tar = TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(ins, 1 shl 16)))
        var found = 0
        while (true) {
            val entry = tar.nextEntry ?: break
            currentCoroutineContext().ensureActive()
            val name = entry.name.substringAfterLast('/')
            if (entry.isDirectory || name !in spec.keep) continue // skip test wavs, espeak data etc.
            copy(tar, File(into, name), close = false)
            found++
            if (found == spec.keep.size) break
        }
        // Don't close tar: that would close the hashing stream before it has read everything.
    }

    private fun copy(from: InputStream, to: File, close: Boolean = true) {
        to.outputStream().use { out ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        }
        if (close) from.close()
    }

    private fun fail(message: String): Boolean {
        XoloLog.w(TAG, "import: $message")
        _importState.value = ImportState.Failed(message)
        return false
    }

    /** Counts bytes read from the original file (for progress and the size check). */
    private class CountingStream(inner: InputStream, val onProgress: (Long) -> Unit) : FilterInputStream(inner) {
        var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) { count++; onProgress(count) } }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) { count += it; onProgress(count) } }
        override fun skip(n: Long): Long = super.skip(n).also { count += it }
    }

    private companion object { const val TAG = "Speech" }
}
