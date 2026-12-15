package app.xolo.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.SystemClock
import app.xolo.debug.XoloLog
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.sqrt

enum class VoiceEngine { KITTEN, PIPER }

/** The voice the user picked in the voice tester (saved on the phone). */
data class VoiceSettings(
    val engine: VoiceEngine = VoiceEngine.KITTEN,
    val speakerId: Int = 0,
    val pitch: Float = 1.15f,
    val speed: Float = 1.0f,
) {
    companion object {
        private const val PREFS = "xolo_voice"
        fun load(context: Context): VoiceSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return VoiceSettings(
                engine = runCatching { VoiceEngine.valueOf(p.getString("engine", null) ?: "") }
                    .getOrDefault(VoiceEngine.KITTEN),
                speakerId = p.getInt("sid", 0),
                pitch = p.getFloat("pitch", 1.15f),
                speed = p.getFloat("speed", 1.0f),
            )
        }
        fun save(context: Context, s: VoiceSettings) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("engine", s.engine.name).putInt("sid", s.speakerId)
                .putFloat("pitch", s.pitch).putFloat("speed", s.speed).apply()
        }
    }
}

sealed interface VoiceStatus {
    data object MissingModels : VoiceStatus
    data object Loading : VoiceStatus
    data class Ready(val engine: VoiceEngine, val speakers: Int, val sampleRate: Int) : VoiceStatus
    data class Failed(val message: String) : VoiceStatus
}

/**
 * Text-to-speech with sherpa-onnx (Kitten or Piper voice) and playback.
 * Sentences are queued: the next one is generated while the current one plays.
 * The voice is pitched up a little with AudioTrack playback parameters.
 */
class Speaker(private val context: Context, private val scope: CoroutineScope, private val speechDir: File) {

    private val ttsThread = Executors.newSingleThreadExecutor { Thread(it, "xolo-tts") }.asCoroutineDispatcher()
    private val playThread = Executors.newSingleThreadExecutor { Thread(it, "xolo-play") }.asCoroutineDispatcher()

    @Volatile private var tts: OfflineTts? = null
    private var fallingBack = false
    @Volatile private var track: AudioTrack? = null
    /** Frames written to [track] since it was last flushed (to know when playback has finished). */
    private var framesWritten = 0L
    @Volatile var settings: VoiceSettings = VoiceSettings.load(context)
        private set

    private val _status = MutableStateFlow<VoiceStatus>(VoiceStatus.MissingModels)
    val status: StateFlow<VoiceStatus> = _status.asStateFlow()

    /** Loudness of what is playing right now (0..1), for moving the eyes. */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    /** Called once, the moment the first audio of a reply starts playing. */
    @Volatile var onFirstAudio: (() -> Unit)? = null

    private sealed interface Item {
        data class Say(val text: String) : Item
        data class End(val done: CompletableDeferred<Unit>) : Item
    }
    private sealed interface Clip {
        data class Audio(val samples: FloatArray, val rate: Int) : Clip
        data class End(val done: CompletableDeferred<Unit>) : Clip
    }

    private var sentences = Channel<Item>(Channel.UNLIMITED)
    private var clips = Channel<Clip>(2)
    private var workers: List<Job> = emptyList()
    /** Waiters of [finish] that have not been released yet (released by [stop] too). */
    private val waiters = java.util.Collections.synchronizedSet(mutableSetOf<CompletableDeferred<Unit>>())

    fun dir(spec: SpeechModelSpec) = File(speechDir, spec.id)

    /** Loads (or reloads) the chosen voice. Safe to call again after changing settings. */
    suspend fun load(newSettings: VoiceSettings = settings): Unit = withContext(ttsThread) {
        settings = newSettings
        VoiceSettings.save(context, newSettings)
        val voiceSpec = if (newSettings.engine == VoiceEngine.KITTEN) SpeechCatalog.KITTEN else SpeechCatalog.PIPER
        val lexicon = File(dir(SpeechCatalog.LEXICON), "lexicon-en-us.txt")
        if (!File(dir(voiceSpec), "tokens.txt").exists() || !lexicon.exists()) {
            tts?.release()
            tts = null
            _status.value = VoiceStatus.MissingModels
            return@withContext
        }
        val loaded = (_status.value as? VoiceStatus.Ready)?.engine
        if (tts != null && loaded == newSettings.engine) return@withContext // only pitch/speed/speaker changed
        _status.value = VoiceStatus.Loading
        try {
            tts?.release()
            tts = null
            // One combined dictionary file: Piper (VITS) reads only a single file,
            // unlike Kitten which accepts a comma-separated list (checked in sherpa-onnx v2.0.4).
            val lexicons = combinedLexicon(lexicon).absolutePath
            val vd = dir(voiceSpec)
            val model = when (newSettings.engine) {
                VoiceEngine.KITTEN -> OfflineTtsModelConfig(
                    kitten = OfflineTtsKittenModelConfig(
                        model = File(vd, "model.int8.onnx").absolutePath,
                        voices = File(vd, "voices.bin").absolutePath,
                        tokens = File(vd, "tokens.txt").absolutePath,
                        lexicon = lexicons,
                    ),
                    numThreads = 4,
                )
                VoiceEngine.PIPER -> OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = File(vd, "en_US-libritts_r-medium.onnx").absolutePath,
                        tokens = File(vd, "tokens.txt").absolutePath,
                        lexicon = lexicons,
                    ),
                    numThreads = 2,
                )
            }
            val t0 = SystemClock.elapsedRealtime()
            val engine = OfflineTts(assetManager = null, config = OfflineTtsConfig(model = model))
            tts = engine
            _status.value = VoiceStatus.Ready(newSettings.engine, engine.numSpeakers(), engine.sampleRate())
            XoloLog.i(TAG, "voice ${newSettings.engine} loaded in ${SystemClock.elapsedRealtime() - t0} ms, " +
                "${engine.numSpeakers()} speakers, ${engine.sampleRate()} Hz")
        } catch (e: Throwable) {
            XoloLog.e(TAG, "voice ${newSettings.engine} load failed", e)
            _status.value = VoiceStatus.Failed("${newSettings.engine}: ${e.message ?: e.javaClass.simpleName}")
            // Never leave Xolo silent: fall back to the other voice if it is installed.
            val other = if (newSettings.engine == VoiceEngine.KITTEN) VoiceEngine.PIPER else VoiceEngine.KITTEN
            val otherSpec = if (other == VoiceEngine.KITTEN) SpeechCatalog.KITTEN else SpeechCatalog.PIPER
            if (!fallingBack && File(dir(otherSpec), "tokens.txt").exists()) {
                XoloLog.w(TAG, "falling back to the $other voice")
                fallingBack = true
                try { load(newSettings.copy(engine = other, speakerId = 0)) } finally { fallingBack = false }
            }
        }
    }

    /** lexicon-en-us.txt plus Xolo's extra words, written next to it. */
    private fun combinedLexicon(base: File): File {
        val out = File(speechDir, "lexicon-combined.txt")
        val tmp = File(speechDir, "lexicon-combined.tmp")
        tmp.outputStream().buffered().use { o ->
            base.inputStream().buffered().use { it.copyTo(o) }
            val endsWithNewline = base.length() > 0 &&
                java.io.RandomAccessFile(base, "r").use { f -> f.seek(base.length() - 1); f.read() == NEWLINE }
            if (!endsWithNewline) o.write(NEWLINE)
            o.write(SpeechCatalog.EXTRA_LEXICON.toByteArray(Charsets.UTF_8))
        }
        out.delete()
        check(tmp.renameTo(out)) { "could not write the combined dictionary" }
        return out
    }

    /** Change speaker/pitch/speed without reloading the model. */
    fun tweak(newSettings: VoiceSettings) {
        settings = newSettings
        VoiceSettings.save(context, newSettings)
    }

    fun isReady() = status.value is VoiceStatus.Ready

    /** Queue one sentence to be spoken. */
    fun say(text: String) {
        if (workers.isEmpty()) startWorkers()
        sentences.trySend(Item.Say(text))
    }

    /** Waits until everything queued so far has been played. */
    suspend fun finish() {
        val done = CompletableDeferred<Unit>()
        waiters += done
        if (sentences.trySend(Item.End(done)).isFailure) done.complete(Unit)
        try { done.await() } finally { waiters -= done }
    }

    /** Stop talking right now (tap on the face). */
    fun stop() {
        workers.forEach { it.cancel() }
        workers = emptyList()
        sentences.close()
        clips.close()
        runCatching { track?.pause(); track?.flush() }
        framesWritten = 0
        _level.value = 0f
        _speaking.value = false
        synchronized(waiters) { waiters.forEach { it.complete(Unit) } }
        startWorkers()
    }

    private fun startWorkers() {
        sentences = Channel(Channel.UNLIMITED)
        clips = Channel(2)
        val mySentences = sentences
        val myClips = clips
        val generator = scope.launch(ttsThread) {
            for (item in mySentences) {
                when (item) {
                    is Item.End -> myClips.send(Clip.End(item.done))
                    is Item.Say -> {
                        val engine = tts ?: continue
                        val text = runCatching { TextForSpeech.prepare(item.text) }.getOrDefault(item.text)
                        if (text.isBlank()) continue
                        val s = settings
                        val t0 = SystemClock.elapsedRealtime()
                        val sid = s.speakerId.coerceIn(0, (engine.numSpeakers() - 1).coerceAtLeast(0))
                        val audio = try {
                            engine.generate(text = text, sid = sid, speed = s.speed)
                        } catch (e: Throwable) {
                            XoloLog.e(TAG, "generate failed", e); continue
                        }
                        XoloLog.i(TAG, "generated ${audio.samples.size} samples in ${SystemClock.elapsedRealtime() - t0} ms")
                        myClips.send(Clip.Audio(audio.samples, audio.sampleRate))
                    }
                }
            }
        }
        val player = scope.launch(playThread) {
            for (clip in myClips) {
                when (clip) {
                    is Clip.End -> {
                        waitUntilPlayed()
                        _speaking.value = false
                        _level.value = 0f
                        clip.done.complete(Unit)
                    }
                    is Clip.Audio -> play(clip)
                }
            }
        }
        workers = listOf(generator, player)
    }

    private fun kotlinx.coroutines.CoroutineScope.play(clip: Clip.Audio) {
        val t = trackFor(clip.rate)
        _speaking.value = true
        onFirstAudio?.let { it(); onFirstAudio = null }
        val chunk = clip.rate / 30 // ~33 ms pieces, also used for the eye movement
        if (framesWritten == 0L) {
            // The speaker was paused: a little silence first, so the start of a short word
            // isn't swallowed while the audio output wakes up.
            val lead = FloatArray(clip.rate * LEAD_SILENCE_MS / 1000)
            val w = t.write(lead, 0, lead.size, AudioTrack.WRITE_BLOCKING)
            if (w > 0) framesWritten += w
        }
        var i = 0
        while (i < clip.samples.size && isActive) {
            val n = minOf(chunk, clip.samples.size - i)
            var sum = 0.0
            for (k in i until i + n) sum += clip.samples[k] * clip.samples[k]
            _level.value = (sqrt(sum / n).toFloat() * 4f).coerceIn(0f, 1f)
            val w = t.write(clip.samples, i, n, AudioTrack.WRITE_BLOCKING)
            if (w < 0) { XoloLog.w(TAG, "audio write error $w"); break }
            framesWritten += w
            i += n
        }
        _level.value = 0f
    }

    /** The last sentence was written; wait until the speaker has actually played it, then pause. */
    private fun waitUntilPlayed() {
        val t = track ?: return
        val deadline = SystemClock.elapsedRealtime() + 2_000
        while (SystemClock.elapsedRealtime() < deadline &&
            (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < framesWritten
        ) {
            Thread.sleep(20)
        }
        runCatching { t.pause(); t.flush() }
        framesWritten = 0
    }

    private fun trackFor(rate: Int): AudioTrack {
        val existing = track
        if (existing != null && existing.sampleRate == rate) {
            applyPitch(existing)
            if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                existing.flush() // drop anything left from a stopped sentence
                framesWritten = 0
                existing.play()
            }
            return existing
        }
        existing?.let { runCatching { it.stop(); it.release() } }
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, rate / 5 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        applyPitch(t)
        t.play()
        framesWritten = 0
        track = t
        return t
    }

    private fun applyPitch(t: AudioTrack) {
        runCatching {
            t.playbackParams = PlaybackParams().setPitch(settings.pitch).setSpeed(1f)
        }.onFailure { XoloLog.w(TAG, "pitch not supported: ${it.message}") }
    }

    private companion object {
        const val TAG = "Voice"
        const val NEWLINE = 10 // the byte for a line break
        const val LEAD_SILENCE_MS = 150
    }
}
