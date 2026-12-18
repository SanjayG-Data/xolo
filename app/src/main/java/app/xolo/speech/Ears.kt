package app.xolo.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import app.xolo.debug.XoloLog
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors

enum class EarsMode(val label: String) {
    OFF("off"),
    MISSING_MODELS("speech files missing"),
    NO_PERMISSION("no microphone permission"),
    PAUSED("paused (app not on screen)"),
    LOADING("loading…"),
    WAITING("waiting for the wake phrase"),
    LISTENING("listening…"),
    TRANSCRIBING("turning speech into text…"),
    MUTED("muted while Xolo thinks/talks"),
    FAILED("failed"),
}

/** One thing that was said to Xolo, with timings for the latency line. */
data class Utterance(val text: String, val endOfSpeechAt: Long, val sttMs: Long, val byWakeWord: Boolean)

/**
 * The microphone side of Xolo. Audio stays in memory only and is never saved or logged.
 *
 * 1. Voice detection (Silero VAD) runs on every 32 ms of sound. It is cheap.
 * 2. Only while someone is talking, the wake-word detector hears the last ~1 s and what follows.
 * 3. After "Xolo", everything until a short pause is turned into text (Moonshine) and handed on.
 * Half-duplex: while Xolo thinks or talks, the microphone is ignored (so it doesn't hear itself).
 */
class Ears(context: Context, private val scope: CoroutineScope, private val speechDir: File) {

    private val prefs = context.applicationContext.getSharedPreferences("xolo_ears", Context.MODE_PRIVATE)
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "xolo-ears") }.asCoroutineDispatcher()

    private val _mode = MutableStateFlow(EarsMode.OFF)
    val mode: StateFlow<EarsMode> = _mode.asStateFlow()
    private val _detail = MutableStateFlow("")
    val detail: StateFlow<String> = _detail.asStateFlow()

    /** Last thing heard (shown in the debug overlay as "Heard:"). */
    private val _heard = MutableStateFlow("")
    val heard: StateFlow<String> = _heard.asStateFlow()

    var enabled: Boolean = prefs.getBoolean("enabled", true)
        private set
    /** 1 (hard to trigger) .. 5 (very easy to trigger). */
    var sensitivity: Int = prefs.getInt("sensitivity", 3)
        private set
    @Volatile private var permission = false
    @Volatile private var foreground = false

    @Volatile private var muted = false
    @Volatile private var unmuteAt = 0L
    @Volatile private var followUpRequested = false
    @Volatile private var cancelRequested = false
    @Volatile private var kwsDirty = true

    /** Called (on the main thread) when Xolo starts listening, gives up, or heard something. */
    var onListening: () -> Unit = {}
    var onGaveUp: () -> Unit = {}
    var onUtterance: (Utterance) -> Unit = {}
    /** True while a timer or alarm rings: then short commands work without the wake phrase. */
    @Volatile var ringing: () -> Boolean = { false }
    /** While ringing: is this (heard without the wake phrase) a command for the ringing alarm? */
    @Volatile var stopsRinging: (String) -> Boolean = { false }

    private var job: Job? = null

    // Models: created and used only on the ears thread.
    private var kws: KeywordSpotter? = null
    private var kwsLenient: KeywordSpotter? = null // second look at short, unclear speech
    private var vad: Vad? = null
    private var stt: OfflineRecognizer? = null

    fun setEnabled(on: Boolean) {
        enabled = on
        prefs.edit().putBoolean("enabled", on).apply()
        XoloLog.i(TAG, "ears ${if (on) "on" else "off"}")
        refresh()
    }

    /** What to say to wake Xolo up (chosen in the debug panel). */
    var wakePhrase: WakePhrase = SpeechCatalog.wakePhrase(prefs.getString("wake_phrase", null))
        private set

    fun setWakePhrase(phrase: WakePhrase) {
        wakePhrase = phrase
        prefs.edit().putString("wake_phrase", phrase.id).apply()
        XoloLog.i(TAG, "wake phrase = ${phrase.label}")
        kwsDirty = true
    }

    /** Also look for the wake phrase with speech-to-text (better from far away; a little more battery while people talk). */
    @Volatile var sttWake: Boolean = prefs.getBoolean("stt_wake", true)
        private set

    fun setSttWake(on: Boolean) {
        sttWake = on
        prefs.edit().putBoolean("stt_wake", on).apply()
        XoloLog.i(TAG, "second wake check (speech-to-text) ${if (on) "on" else "off"}")
    }

    /** Highest mic boost, 1 (off) .. 8: higher hears you from further away (and more room noise). */
    @Volatile var micBoost: Int = prefs.getInt("mic_boost", 4)
        private set

    fun setMicBoost(level: Int) {
        micBoost = level.coerceIn(1, 8)
        prefs.edit().putInt("mic_boost", micBoost).apply()
        XoloLog.i(TAG, "mic boost up to x$micBoost")
    }

    fun setSensitivity(level: Int) {
        sensitivity = level.coerceIn(1, 5)
        prefs.edit().putInt("sensitivity", sensitivity).apply()
        kwsDirty = true
    }

    fun setPermission(granted: Boolean) {
        if (permission == granted) return
        permission = granted
        refresh()
    }

    fun setForeground(fg: Boolean) {
        if (foreground == fg) return
        foreground = fg
        refresh()
    }

    /** True while Xolo is thinking or talking: ignore the microphone. */
    fun setMuted(m: Boolean) {
        if (m) muted = true else if (muted) { muted = false; unmuteAt = SystemClock.elapsedRealtime() + UNMUTE_DELAY_MS }
    }

    /** After Xolo answered a spoken question: listen for a few seconds without the wake word. */
    fun followUp() { followUpRequested = true }

    /** A tap on the face while listening: stop listening. */
    fun cancelListening() { cancelRequested = true }

    fun modelsInstalled() = listOf(SpeechCatalog.KWS, SpeechCatalog.VAD, SpeechCatalog.STT)
        .all { spec -> spec.keep.all { File(File(speechDir, spec.id), it).isFile } }

    /** Start or stop the microphone loop to match the current settings. */
    fun refresh() {
        job?.cancel()
        job = null
        val reason = when {
            !enabled -> EarsMode.OFF
            !modelsInstalled() -> EarsMode.MISSING_MODELS
            !permission -> EarsMode.NO_PERMISSION
            !foreground -> EarsMode.PAUSED
            else -> null
        }
        if (reason != null) {
            _mode.value = reason
            if (reason != EarsMode.PAUSED) scope.launch(thread) { releaseModels() }
            return
        }
        job = scope.launch(thread) {
            try {
                loop()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                XoloLog.e(TAG, "ears failed", e)
                _detail.value = e.message ?: e.javaClass.simpleName
                _mode.value = EarsMode.FAILED
                releaseModels()
                scheduleRetry()
            }
        }
    }

    private var failures = 0
    private var lastFailureAt = 0L

    /**
     * A microphone or model error (e.g. Android's audio service restarted, or not enough memory
     * while the brain loads): try again after 5 s, 30 s, then every 5 minutes.
     */
    private fun scheduleRetry() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFailureAt > 10 * 60_000L) failures = 0 // it worked for a while: start again
        lastFailureAt = now
        val wait = RETRY_MS[failures.coerceAtMost(RETRY_MS.lastIndex)]
        failures++
        XoloLog.i(TAG, "trying the ears again in ${wait / 1000} s")
        scope.launch(Dispatchers.Main) {
            delay(wait)
            if (_mode.value == EarsMode.FAILED) refresh()
        }
    }

    /** Called when Xolo comes on screen: a failed microphone gets another try straight away. */
    fun retryIfFailed() {
        if (_mode.value == EarsMode.FAILED) refresh()
    }

    private fun loadModels() {
        val t0 = SystemClock.elapsedRealtime()
        if (vad == null) {
            vad = Vad(
                null,
                VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = file(SpeechCatalog.VAD, "silero_vad.onnx"),
                        threshold = 0.5f,
                        minSilenceDuration = 0.25f,
                        minSpeechDuration = 0.2f,
                        windowSize = CHUNK,
                        maxSpeechDuration = 20f,
                    ),
                    sampleRate = RATE,
                    numThreads = 1,
                ),
            )
        }
        if (kws == null || kwsDirty) {
            kws?.release(); kwsLenient?.release()
            val keywords = File(speechDir, "keywords.txt").apply { writeText(wakePhrase.keywords) }
            kws = keywordSpotter(keywords, THRESHOLDS[sensitivity - 1])
            kwsLenient = keywordSpotter(keywords, lenientThreshold())
            kwsDirty = false
        }
        if (stt == null) {
            val s = SpeechCatalog.STT
            stt = OfflineRecognizer(
                null,
                OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
                    modelConfig = OfflineModelConfig(
                        moonshine = OfflineMoonshineModelConfig(
                            encoder = file(s, "encoder_model.ort"),
                            mergedDecoder = file(s, "decoder_model_merged.ort"),
                        ),
                        tokens = file(s, "tokens.txt"),
                        numThreads = 4,
                        provider = "cpu",
                    ),
                    decodingMethod = "greedy_search",
                ),
            )
        }
        XoloLog.i(TAG, "ears models ready in ${SystemClock.elapsedRealtime() - t0} ms " +
            "(wake phrase \"${wakePhrase.label}\", sensitivity $sensitivity = threshold ${THRESHOLDS[sensitivity - 1]}, second listen ${lenientThreshold()})")
    }

    private fun lenientThreshold() = maxOf(0.06f, THRESHOLDS[sensitivity - 1] / 2)

    private fun keywordSpotter(keywords: File, threshold: Float): KeywordSpotter {
        val k = SpeechCatalog.KWS
        return KeywordSpotter(
            null,
            KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = file(k, k.keep[0]),
                        decoder = file(k, k.keep[1]),
                        joiner = file(k, k.keep[2]),
                    ),
                    tokens = file(k, "tokens.txt"),
                    numThreads = 1,
                    provider = "cpu",
                ),
                maxActivePaths = 4,
                keywordsFile = keywords.absolutePath,
                keywordsScore = 1.5f,
                keywordsThreshold = threshold,
                numTrailingBlanks = 1,
            ),
        )
    }

    private fun releaseModels() {
        kws?.release(); kws = null
        kwsLenient?.release(); kwsLenient = null
        vad?.release(); vad = null
        stt?.release(); stt = null
        kwsDirty = true
    }

    @SuppressLint("MissingPermission") // checked by MainActivity before setPermission(true)
    private fun CoroutineScope.loop() {
        _mode.value = EarsMode.LOADING
        loadModels()
        val vad = vad!!
        var kws = kws!!
        var stream: OnlineStream = kws.createStream()

        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT, maxOf(minBuf, RATE * 4 / 2), // ~0.5 s buffer
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            stream.release()
            error("microphone could not be opened")
        }

        val chunk = FloatArray(CHUNK)
        val preRoll = ArrayDeque<FloatArray>()  // last ~1 s, always
        val segment = ArrayDeque<FloatArray>()  // what the wake-word detector has heard (max 3 s)
        var kwsActive = false
        var kwsQuiet = 0
        val said = ArrayList<FloatArray>() // the whole stretch of speech while waiting (max 10 s)
        var saidSpeech = 0
        val utterance = ArrayList<FloatArray>()
        var capturing = false
        var byWakeWord = false
        var heardSpeech = false
        var speechChunks = 0
        var chunksSinceStart = 0
        var ignoreChunks = 0 // the "bloop" plays right after listening starts: don't count it as speech
        var firstSpeechIdx = -1 // where (in utterance) speech was first / last heard, to trim before speech-to-text
        var lastSpeechIdx = -1
        val boost = MicBoost(micBoost.toFloat())
        var silentChunks = 0
        var waitLimitChunks = 0
        var wasMuted = true

        fun resetWake() {
            if (kwsActive) { kws.reset(stream); kwsActive = false }
            segment.clear()
            said.clear(); saidSpeech = 0
            kwsQuiet = 0
        }
        fun stopCapture() {
            capturing = false
            utterance.clear()
        }
        fun startCapture(wake: Boolean) {
            capturing = true
            byWakeWord = wake
            // Speech only counts once it lasts a moment after the wake word
            // (so the end of "Xolo" itself doesn't end the listening at once).
            heardSpeech = false
            speechChunks = 0
            chunksSinceStart = 0
            ignoreChunks = (Chime.LENGTH_MS + 250) / CHUNK_MS
            firstSpeechIdx = -1
            lastSpeechIdx = -1
            silentChunks = 0
            waitLimitChunks = (if (wake) NO_SPEECH_AFTER_WAKE_MS else FOLLOW_UP_MS) / CHUNK_MS
            utterance.clear()
            if (wake) utterance.addAll(segment) // includes "Xolo, ..." said in one go
            resetWake()
            preRoll.clear()
            _mode.value = EarsMode.LISTENING
            scope.launch { onListening() }
        }

        try {
            rec.startRecording()
            XoloLog.i(TAG, "microphone on")
            while (isActive) {
                val n = rec.read(chunk, 0, CHUNK, AudioRecord.READ_BLOCKING)
                if (n < 0) error("microphone read error $n")
                if (n == 0) continue
                val samples = chunk.copyOf(n)
                boost.maxGain = micBoost.toFloat()
                boost.process(samples)

                if (muted || SystemClock.elapsedRealtime() < unmuteAt) {
                    if (!wasMuted) {
                        wasMuted = true
                        stopCapture(); resetWake(); preRoll.clear()
                        _mode.value = EarsMode.MUTED
                    }
                    continue
                }
                if (wasMuted) {
                    wasMuted = false
                    vad.reset()
                    _mode.value = EarsMode.WAITING
                }
                if (kwsDirty) { // sensitivity changed
                    stream.release(); loadModels(); kws = this@Ears.kws!!; stream = kws.createStream()
                }

                vad.acceptWaveform(samples)
                val speech = vad.isSpeechDetected()
                while (!vad.empty()) vad.pop() // we only need "is someone talking", not the segments

                if (cancelRequested) {
                    cancelRequested = false
                    if (capturing) { stopCapture(); _mode.value = EarsMode.WAITING; XoloLog.i(TAG, "listening cancelled") }
                }
                if (followUpRequested) {
                    followUpRequested = false
                    XoloLog.i(TAG, "follow-up: listening 8 s without the wake word")
                    startCapture(wake = false)
                    continue
                }

                if (capturing) {
                    // Follow-up: nobody talks during the bloop right after Xolo stops, so blank it out.
                    if (!byWakeWord && chunksSinceStart < (Chime.LENGTH_MS + 100) / CHUNK_MS) samples.fill(0f)
                    utterance += samples
                    chunksSinceStart++
                    if (ignoreChunks > 0) {
                        ignoreChunks-- // audio is kept (you may already be talking), it just doesn't count
                    } else if (speech) {
                        if (firstSpeechIdx < 0) firstSpeechIdx = utterance.size - 1
                        lastSpeechIdx = utterance.size - 1
                        speechChunks++
                        if (speechChunks >= MIN_SPEECH_MS / CHUNK_MS) heardSpeech = true
                        silentChunks = 0
                    } else {
                        silentChunks++
                    }
                    val chunks = utterance.size
                    when {
                        !heardSpeech && chunksSinceStart >= waitLimitChunks -> {
                            XoloLog.i(TAG, "nothing said, back to waiting (${describe(utterance, speechChunks)})")
                            stopCapture()
                            _mode.value = EarsMode.WAITING
                            scope.launch { onGaveUp() }
                        }
                        heardSpeech && silentChunks >= END_SILENCE_MS / CHUNK_MS ||
                            chunks >= MAX_UTTERANCE_MS / CHUNK_MS -> {
                            val endAt = SystemClock.elapsedRealtime()
                            _mode.value = EarsMode.TRANSCRIBING
                            // Only the part with speech (plus a little before/after): the bloop and
                            // long silences at the start confuse speech-to-text (empty or "relax relax...").
                            val from = if (firstSpeechIdx >= 0) maxOf(0, firstSpeechIdx - LEAD_MS / CHUNK_MS) else 0
                            val to = if (lastSpeechIdx >= 0) minOf(utterance.size, lastSpeechIdx + 1 + TAIL_MS / CHUNK_MS)
                            else utterance.size
                            val speechPart = utterance.subList(from, maxOf(from, to))
                            XoloLog.i(TAG, "recorded ${describe(utterance, speechChunks)}; " +
                                "sent %.1f s to speech-to-text, mic boost x%.1f".format(
                                    speechPart.sumOf { it.size } / RATE.toFloat(), boost.gain))
                            val raw = transcribe(speechPart)
                            val text = if (looksLikeNonsense(raw)) {
                                XoloLog.w(TAG, "speech-to-text repeated itself, ignored")
                                ""
                            } else raw
                            val wake = byWakeWord
                            stopCapture()
                            val sttMs = SystemClock.elapsedRealtime() - endAt
                            val clean = stripWakeWord(text)
                            if (isOnlyWakeWord(text)) {
                                // Just "Xolo" (e.g. said again during the follow-up window):
                                // that's a call, not a question, so keep listening.
                                XoloLog.i(TAG, "heard only the wake word, keep listening")
                                _heard.value = "(Xolo)"
                                startCapture(wake = true)
                                continue
                            }
                            if (clean.isBlank() && chunksSinceStart < waitLimitChunks) {
                                // A faint sound (often the echo of the bloop) right at the start: not a question.
                                // Keep listening until the window ends instead of giving up on the real question.
                                XoloLog.i(TAG, "nothing understood, still listening")
                                capturing = true
                                byWakeWord = wake
                                heardSpeech = false
                                speechChunks = 0
                                firstSpeechIdx = -1
                                lastSpeechIdx = -1
                                silentChunks = 0
                                _mode.value = EarsMode.LISTENING
                                continue
                            }
                            _heard.value = clean.ifEmpty { "(nothing understood)" }
                            XoloLog.i(TAG, "heard ${clean.length} chars in $sttMs ms (speech-to-text)")
                            XoloLog.v(TAG) { "heard: $text" }
                            _mode.value = EarsMode.WAITING
                            if (clean.isBlank()) scope.launch { onGaveUp() }
                            else scope.launch { onUtterance(Utterance(clean, endAt, sttMs, wake)) }
                        }
                    }
                    continue
                }

                // Waiting for the wake word.
                preRoll.addLast(samples)
                if (preRoll.size > PRE_ROLL_MS / CHUNK_MS) preRoll.removeFirst()
                if (speech && !kwsActive) {
                    kwsActive = true
                    kwsQuiet = 0
                    said.clear(); saidSpeech = 0
                    for (c in preRoll) { stream.acceptWaveform(c, RATE); segment.addLast(c); said += c }
                } else if (kwsActive) {
                    stream.acceptWaveform(samples, RATE)
                    segment.addLast(samples)
                    if (said.size < SAID_MAX_MS / CHUNK_MS) said += samples
                }
                if (kwsActive) {
                    if (speech) saidSpeech++
                    while (segment.size > SEGMENT_MS / CHUNK_MS) segment.removeFirst()
                    while (kws.isReady(stream)) kws.decode(stream)
                    val keyword = kws.getResult(stream).keyword
                    if (keyword.isNotEmpty()) {
                        XoloLog.i(TAG, "wake word heard (wake-word detector, mic boost x%.1f)".format(boost.gain))
                        startCapture(wake = true)
                        continue
                    }
                    if (speech) kwsQuiet = 0 else kwsQuiet++
                    if (kwsQuiet > KWS_TAIL_MS / CHUNK_MS) {
                        // Someone spoke, but the small detector didn't react. Second check: read what was
                        // said with speech-to-text (bigger, more tolerant model) and look for the name.
                        val whileRinging = ringing()
                        val heardAgain = if ((sttWake || whileRinging) && saidSpeech >= MIN_SPEECH_MS / CHUNK_MS &&
                            said.size < SAID_MAX_MS / CHUNK_MS
                        ) checkSaid(said, saidSpeech, boost.gain, whileRinging) else null
                        resetWake()
                        when {
                            heardAgain == null -> {}
                            heardAgain.isBlank() -> startCapture(wake = true) // just the name: listen
                            else -> { // name + question in one go: answer it straight away
                                scope.launch { onListening() } // bloop + eyes, then straight to thinking
                                _heard.value = heardAgain
                                _mode.value = EarsMode.WAITING
                                val now = SystemClock.elapsedRealtime()
                                scope.launch { onUtterance(Utterance(heardAgain, now, lastSttMs, true)) }
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
            stream.release()
            preRoll.clear(); segment.clear(); utterance.clear()
            XoloLog.i(TAG, "microphone off")
        }
    }

    @Volatile private var lastSttMs = 0L

    /**
     * Second wake check: speech-to-text on what was just said.
     * Returns null if the wake phrase isn't there, "" if it was only the name, else the question.
     */
    private fun checkSaid(said: List<FloatArray>, speechChunks: Int, gain: Float, whileRinging: Boolean = false): String? {
        val t0 = SystemClock.elapsedRealtime()
        val text = transcribe(said)
        lastSttMs = SystemClock.elapsedRealtime() - t0
        val numbers = "${describe(said, speechChunks)}, mic boost x%.1f, speech-to-text $lastSttMs ms".format(gain)
        if (text.isBlank() && speechChunks <= SHORT_SPEECH_MS / CHUNK_MS) {
            // Speech-to-text gives up on very short, far-away speech (a bare "Hi Nova" from across the room).
            // Let the wake-word detector listen to the same clip again, louder and less strict.
            if (lenientWake(said)) {
                XoloLog.i(TAG, "wake phrase heard on second listen (lenient detector, threshold " +
                    "${lenientThreshold()}; $numbers)")
                return ""
            }
            XoloLog.i(TAG, "short speech, nothing understood ($numbers)")
            return null
        }
        if (whileRinging && text.isNotBlank() && !looksLikeNonsense(text) && !wakePhrase.startsText(text) && stopsRinging(text)) {
            XoloLog.i(TAG, "command for the ringing alarm, no wake phrase needed ($numbers)")
            XoloLog.v(TAG) { "heard: $text" }
            return text.trim()
        }
        if (looksLikeNonsense(text) || !wakePhrase.startsText(text)) {
            XoloLog.i(TAG, "speech without wake phrase ($numbers)")
            // Never the words themselves, even in verbose mode: this is speech that wasn't for Xolo
            // (people talking nearby, a meeting, the TV), and logs get shared.
            XoloLog.v(TAG) { "speech without wake phrase: ${if (text.isBlank()) "(nothing understood)" else "${text.length} characters, not shown"}" }
            return null
        }
        XoloLog.i(TAG, "wake phrase heard by speech-to-text ($numbers)")
        XoloLog.v(TAG) { "heard: $text" }
        return stripWakeWord(text)
    }

    /** The lenient wake-word detector on a finished clip, made louder first (peak 0.9). */
    private fun lenientWake(said: List<FloatArray>): Boolean {
        val spotter = kwsLenient ?: return false
        var peak = 0f
        for (c in said) for (v in c) peak = maxOf(peak, kotlin.math.abs(v))
        val gain = if (peak > 0.01f) minOf(4f, 0.9f / peak) else 1f
        val s = spotter.createStream()
        return try {
            for (c in said) {
                val louder = FloatArray(c.size) { (c[it] * gain).coerceIn(-1f, 1f) }
                s.acceptWaveform(louder, RATE)
                louder.fill(0f)
            }
            s.acceptWaveform(FloatArray(RATE / 2), RATE) // a little silence so the end is decoded
            s.inputFinished()
            var hit = false
            while (spotter.isReady(s)) {
                spotter.decode(s)
                if (spotter.getResult(s).keyword.isNotEmpty()) { hit = true; break }
            }
            hit
        } finally {
            s.release()
        }
    }

    /** Length and loudness of a recording, for the log (numbers only, never the audio). */
    private fun describe(chunks: List<FloatArray>, speechChunks: Int): String {
        var peak = 0f
        var sum = 0.0
        var n = 0
        for (c in chunks) for (v in c) {
            val a = kotlin.math.abs(v)
            if (a > peak) peak = a
            sum += v * v
            n++
        }
        val rms = if (n > 0) kotlin.math.sqrt(sum / n) else 0.0
        return "%.1f s, speech %.1f s, peak %.2f, average level %.3f".format(
            n / RATE.toFloat(), speechChunks * CHUNK_MS / 1000f, peak, rms,
        )
    }

    private fun transcribe(chunks: List<FloatArray>): String {
        val total = chunks.sumOf { it.size }
        val all = FloatArray(total)
        var at = 0
        for (c in chunks) { c.copyInto(all, at); at += c.size }
        val recognizer = stt ?: return ""
        val s = recognizer.createStream()
        return try {
            s.acceptWaveform(all, RATE)
            recognizer.decode(s)
            recognizer.getResult(s).text.trim()
        } finally {
            s.release()
            all.fill(0f)
        }
    }

    private fun file(spec: SpeechModelSpec, name: String) = File(File(speechDir, spec.id), name).absolutePath

    companion object {
        private const val TAG = "Ears"
        const val RATE = 16_000
        const val CHUNK = 512 // 32 ms, the size Silero VAD wants
        private const val CHUNK_MS = 32
        private const val PRE_ROLL_MS = 1_000
        private const val SEGMENT_MS = 3_000
        private const val KWS_TAIL_MS = 600
        private const val END_SILENCE_MS = 700
        private const val MIN_SPEECH_MS = 320
        private const val LEAD_MS = 600 // audio kept before the first speech (voice detection reacts a bit late)
        private const val TAIL_MS = 300
        private const val SHORT_SPEECH_MS = 2_000 // "Hi Nova" alone is well under this
        private const val SAID_MAX_MS = 10_000 // longer speech (TV, a long talk) isn't checked for the name
        private const val NO_SPEECH_AFTER_WAKE_MS = 6_000
        private const val FOLLOW_UP_MS = 8_000
        private const val MAX_UTTERANCE_MS = 15_000
        private const val UNMUTE_DELAY_MS = 300L
        /** Wake-word threshold per sensitivity level 1..5 (lower = triggers more easily). */
        val THRESHOLDS = floatArrayOf(0.40f, 0.32f, 0.25f, 0.18f, 0.12f)
        private val RETRY_MS = longArrayOf(5_000, 30_000, 300_000)

        /** Any wake phrase (and how speech-to-text tends to spell "Xolo") at the start of the text. */
        private val wakeWordRe = Regex(
            """^\s*(?:(?:hey|hi|hello|ok|okay)\b[\s,.!?]*)?""" +
                """(?:xolo|zolo|zollo|solo|jolo|zola|xola|zoro|zoe\s*low|joe\s*low|buddy|robot|sparky|nova)\b[\s,.!?]*""",
            RegexOption.IGNORE_CASE,
        )

        /** Speech-to-text sometimes gets stuck repeating a word ("relax relax relax ..."). */
        fun looksLikeNonsense(text: String): Boolean {
            val words = text.lowercase().split(Regex("""[^a-z0-9']+""")).filter { it.isNotEmpty() }
            var run = 1
            for (i in 1 until words.size) {
                run = if (words[i] == words[i - 1]) run + 1 else 1
                if (run >= 4) return true
            }
            return false
        }

        /** True for "Xolo." / "Hey Zolo!": the name and nothing else. */
        fun isOnlyWakeWord(text: String) =
            wakeWordRe.containsMatchIn(text) && stripWakeWord(text).isBlank()

        /** "Xolo, what time is it?" → "what time is it?" */
        fun stripWakeWord(text: String): String {
            val rest = text.replace(wakeWordRe, "").trim()
            return rest.replaceFirstChar { it.uppercaseChar() }
        }
    }
}
