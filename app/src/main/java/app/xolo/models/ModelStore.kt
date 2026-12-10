package app.xolo.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.xolo.debug.XoloLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

sealed interface ImportState {
    data object Idle : ImportState
    data class Copying(val name: String, val done: Long, val total: Long) : ImportState
    data class Done(val message: String) : ImportState
    data class Failed(val message: String) : ImportState
}

/**
 * Model files live in the app's private storage (filesDir/models), so they survive
 * app updates and are never visible to other apps. Imported with the file picker.
 */
class ModelStore(context: Context) {
    private val appContext = context.applicationContext
    val dir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences("xolo_models", Context.MODE_PRIVATE)

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /** Bumped whenever the installed models or the active model change. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    init {
        // Remove leftovers of an import that was interrupted.
        dir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    fun isInstalled(spec: ModelSpec) = File(dir, spec.fileName).let { it.exists() && it.length() == spec.sizeBytes }

    fun installed(): List<ModelSpec> = ModelCatalog.all.filter { isInstalled(it) }

    /** The model Xolo should use: the chosen one if installed, else the best installed one. */
    fun active(): ModelSpec? {
        val chosen = ModelCatalog.byId(prefs.getString(KEY_ACTIVE, null))
        return chosen?.takeIf { isInstalled(it) } ?: installed().firstOrNull()
    }

    fun fileOf(spec: ModelSpec) = File(dir, spec.fileName)

    fun setActive(spec: ModelSpec) {
        prefs.edit().putString(KEY_ACTIVE, spec.id).apply()
        XoloLog.i(TAG, "active model = ${spec.id}")
        _version.value++
    }

    fun delete(spec: ModelSpec) {
        fileOf(spec).delete()
        XoloLog.i(TAG, "deleted ${spec.id}")
        _version.value++
    }

    fun freeSpaceBytes(): Long = dir.usableSpace

    fun clearImportMessage() {
        if (_importState.value !is ImportState.Copying) _importState.value = ImportState.Idle
    }

    /**
     * Copies the picked file into private storage while computing its SHA-256,
     * then checks size and checksum against the catalog. Returns the model on success.
     */
    suspend fun import(uri: Uri): ModelSpec? = withContext(Dispatchers.IO) {
        val (name, size) = queryNameAndSize(uri)
        XoloLog.i(TAG, "import picked: $name ($size bytes)")

        ModelCatalog.wrongVariants[name]?.let { return@withContext fail(it) }
        val spec = ModelCatalog.all.firstOrNull { it.fileName == name }
            ?: ModelCatalog.all.firstOrNull { size != null && it.sizeBytes == size }
            ?: return@withContext fail(
                "\"$name\" is not a model Xolo knows. Pick one of the files listed on this screen.",
            )
        if (size != null && size != spec.sizeBytes) {
            return@withContext fail(
                "This file is ${mb(size)} but ${spec.displayName} should be ${mb(spec.sizeBytes)}. " +
                    "The download is probably incomplete: download it again.",
            )
        }
        if (freeSpaceBytes() < spec.sizeBytes + 300_000_000L) {
            return@withContext fail("Not enough free space. ${spec.displayName} needs ${mb(spec.sizeBytes)} free.")
        }

        val part = File(dir, spec.fileName + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        try {
            _importState.value = ImportState.Copying(spec.displayName, 0, spec.sizeBytes)
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext fail("Could not open the file.")
            input.use { ins ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20)
                    var lastReport = 0L
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        copied += n
                        if (copied - lastReport > 32_000_000) {
                            ensureActive()
                            lastReport = copied
                            _importState.value = ImportState.Copying(spec.displayName, copied, spec.sizeBytes)
                        }
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (copied != spec.sizeBytes || hash != spec.sha256) {
                part.delete()
                XoloLog.w(TAG, "verify failed: size $copied, sha $hash")
                return@withContext fail(
                    "The file is damaged or incomplete (checksum does not match). Please download it again.",
                )
            }
            val target = fileOf(spec)
            target.delete()
            if (!part.renameTo(target)) return@withContext fail("Could not save the model file.")
            if (active() == null || prefs.getString(KEY_ACTIVE, null) == null) setActive(spec)
            _version.value++
            XoloLog.i(TAG, "imported and verified ${spec.id}")
            _importState.value = ImportState.Done(
                "${spec.displayName} imported and verified ✓\n" +
                    "You can now delete the original download to free ${mb(spec.sizeBytes)}: " +
                    "My Files → Downloads → long-press \"${spec.fileName}\" → Delete.",
            )
            spec
        } catch (e: Throwable) {
            part.delete()
            XoloLog.e(TAG, "import failed", e)
            if (e is kotlinx.coroutines.CancellationException) {
                _importState.value = ImportState.Idle
                throw e
            }
            fail("Import failed: ${e.message}")
        }
    }

    private fun fail(message: String): ModelSpec? {
        XoloLog.w(TAG, "import: $message")
        _importState.value = ImportState.Failed(message)
        return null
    }

    private fun queryNameAndSize(uri: Uri): Pair<String, Long?> {
        var name = uri.lastPathSegment ?: "file"
        var size: Long? = null
        appContext.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
        )?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        return name to size
    }

    companion object {
        private const val TAG = "Models"
        private const val KEY_ACTIVE = "active"
        fun mb(bytes: Long) = if (bytes >= 1_000_000_000) "%.2f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"
    }
}
