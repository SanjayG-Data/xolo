package app.xolo.brain

import android.os.SystemClock
import app.xolo.debug.XoloLog
import app.xolo.llm.LanguageModel
import app.xolo.llm.LlmStatus
import app.xolo.speech.SentenceSplitter
import app.xolo.speech.Speaker
import app.xolo.speech.Utterance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUi(
    val busy: Boolean = false,
    val userText: String = "",
    val reply: String = "",
    val error: String? = null,
)

/** Timings of the last turn, all counted from the end of speech (or from Send when typed). */
data class VoiceLatency(
    val sttMs: Long? = null,
    val firstTokenMs: Long? = null,
    val firstAudioMs: Long? = null,
)

/**
 * One conversation turn: think → stream the reply → speak it sentence by sentence
 * (the first sentence plays while the rest is still being written) → show the emotion.
 */
class ChatController(
    private val scope: CoroutineScope,
    private val brain: PetBrain,
    private val llm: LanguageModel,
    private val prompts: PromptBuilder,
    private val speaker: Speaker,
) {
    private val _ui = MutableStateFlow(ChatUi())
    val ui: StateFlow<ChatUi> = _ui.asStateFlow()

    private val _latency = MutableStateFlow(VoiceLatency())
    val latency: StateFlow<VoiceLatency> = _latency.asStateFlow()

    /** Called after a spoken question was answered out loud (opens the follow-up window). */
    var onVoiceTurnDone: () -> Unit = {}

    private var job: Job? = null
    private var turns = 0
    private var lastTurnAt = 0L
    @Volatile private var needsNewConversation = true

    /** Forget the short-term conversation (e.g. after the personality was edited). */
    fun resetConversation() {
        needsNewConversation = true
    }

    fun send(text: String, heard: Utterance? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (llm.status.value !is LlmStatus.Ready) {
            _ui.value = ChatUi(userText = clean, error = "The brain is not loaded yet (see Brain models).")
            brain.react(Emotion.SAD, 3_000)
            return
        }
        val previous = job
        job = scope.launch {
            previous?.cancelAndJoin() // let an older reply finish stopping first
            _ui.value = ChatUi(busy = true, userText = clean)
            brain.thinking()
            val raw = StringBuilder()
            var tagShown = false
            val start = heard?.endOfSpeechAt ?: SystemClock.elapsedRealtime()
            _latency.value = VoiceLatency(sttMs = heard?.sttMs)
            val speak = speaker.isReady()
            val splitter = SentenceSplitter()
            speaker.onFirstAudio = {
                val ms = SystemClock.elapsedRealtime() - start
                _latency.update { it.copy(firstAudioMs = ms) }
                XoloLog.i(TAG, "first audio after $ms ms")
            }
            try {
                val now = SystemClock.elapsedRealtime()
                if (needsNewConversation || turns >= MAX_TURNS || now - lastTurnAt > FORGET_AFTER_MS) {
                    llm.newConversation(prompts.systemPrompt(), MAX_REPLY_TOKENS)
                    needsNewConversation = false
                    turns = 0
                }
                XoloLog.v(TAG) { "user: $clean" }
                llm.generate(prompts.userTurn(clean, brain.state.value, spoken = heard != null)).collect { piece ->
                    if (raw.isEmpty() && piece.isNotEmpty()) {
                        _latency.update { it.copy(firstTokenMs = SystemClock.elapsedRealtime() - start) }
                    }
                    raw.append(piece)
                    if (!tagShown && EmotionTag.isDecided(raw)) {
                        brain.speaking(EmotionTag.parse(raw.toString()).emotion)
                        tagShown = true
                    }
                    if (tagShown) {
                        val textSoFar = EmotionTag.parse(raw.toString()).text
                        _ui.update { it.copy(reply = textSoFar) }
                        if (speak) splitter.feed(textSoFar).forEach(speaker::say)
                    }
                }
                val parsed = EmotionTag.parse(raw.toString())
                _ui.update { it.copy(reply = parsed.text) }
                if (speak) {
                    if (!tagShown) brain.speaking(parsed.emotion)
                    splitter.finish(parsed.text)?.let(speaker::say)
                    speaker.finish() // wait until the last sentence has been played
                }
                _ui.update { it.copy(busy = false) }
                brain.react(parsed.emotion)
                turns++
                lastTurnAt = SystemClock.elapsedRealtime()
                XoloLog.i(TAG, "reply done: emotion=${parsed.emotion.tag}, tagValid=${parsed.tagWasValid}, " +
                    "chars=${parsed.text.length}")
                XoloLog.v(TAG) { "xolo raw: $raw" }
                if (heard != null && speak) onVoiceTurnDone()
            } catch (e: CancellationException) {
                llm.cancel()
                speaker.stop()
                _ui.update { it.copy(busy = false) }
                brain.calm()
                throw e
            } catch (e: Throwable) {
                XoloLog.e(TAG, "chat failed", e)
                speaker.stop()
                needsNewConversation = true
                _ui.update { it.copy(busy = false, error = "Error: ${e.message ?: e.javaClass.simpleName}") }
                brain.react(Emotion.SAD, 4_000)
            }
        }
    }

    /** Stop the current reply (e.g. a tap on the face while speaking). */
    fun stop() {
        job?.cancel()
        speaker.stop()
    }

    private companion object {
        const val TAG = "Chat"
        const val MAX_TURNS = 8
        const val FORGET_AFTER_MS = 10 * 60_000L
        const val MAX_REPLY_TOKENS = 200
    }
}
