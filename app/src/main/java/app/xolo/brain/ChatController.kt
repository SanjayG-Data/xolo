package app.xolo.brain

import android.os.SystemClock
import app.xolo.debug.XoloLog
import app.xolo.llm.LanguageModel
import app.xolo.llm.LlmStatus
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

/**
 * One conversation turn: think → stream the reply → show the emotion from its tag.
 * Phase 3 adds speaking the reply sentence by sentence.
 */
class ChatController(
    private val scope: CoroutineScope,
    private val brain: PetBrain,
    private val llm: LanguageModel,
    private val prompts: PromptBuilder,
) {
    private val _ui = MutableStateFlow(ChatUi())
    val ui: StateFlow<ChatUi> = _ui.asStateFlow()

    private var job: Job? = null
    private var turns = 0
    private var lastTurnAt = 0L
    @Volatile private var needsNewConversation = true

    /** Forget the short-term conversation (e.g. after the personality was edited). */
    fun resetConversation() {
        needsNewConversation = true
    }

    fun send(text: String) {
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
            try {
                val now = SystemClock.elapsedRealtime()
                if (needsNewConversation || turns >= MAX_TURNS || now - lastTurnAt > FORGET_AFTER_MS) {
                    llm.newConversation(prompts.systemPrompt(), MAX_REPLY_TOKENS)
                    needsNewConversation = false
                    turns = 0
                }
                XoloLog.v(TAG) { "user: $clean" }
                llm.generate(prompts.userTurn(clean, brain.state.value)).collect { piece ->
                    raw.append(piece)
                    if (!tagShown && tagDecided(raw)) {
                        brain.speaking(EmotionTag.parse(raw.toString()).emotion)
                        tagShown = true
                    }
                    if (tagShown) _ui.update { it.copy(reply = EmotionTag.parse(raw.toString()).text) }
                }
                val parsed = EmotionTag.parse(raw.toString())
                _ui.update { it.copy(busy = false, reply = parsed.text) }
                brain.react(parsed.emotion)
                turns++
                lastTurnAt = SystemClock.elapsedRealtime()
                XoloLog.i(TAG, "reply done: emotion=${parsed.emotion.tag}, tagValid=${parsed.tagWasValid}, " +
                    "chars=${parsed.text.length}")
                XoloLog.v(TAG) { "xolo raw: $raw" }
            } catch (e: CancellationException) {
                llm.cancel()
                _ui.update { it.copy(busy = false) }
                brain.calm()
                throw e
            } catch (e: Throwable) {
                XoloLog.e(TAG, "chat failed", e)
                needsNewConversation = true
                _ui.update { it.copy(busy = false, error = "Error: ${e.message ?: e.javaClass.simpleName}") }
                brain.react(Emotion.SAD, 4_000)
            }
        }
    }

    /** Stop the current reply (e.g. a tap on the face while speaking). */
    fun stop() {
        job?.cancel()
    }

    /** True once we know whether the reply starts with an emotion tag. */
    private fun tagDecided(raw: CharSequence): Boolean {
        val s = raw.trimStart()
        if (s.isEmpty()) return false
        if (s[0] != '[' && s[0] != '*') return true // no tag at all
        return s.contains(']') || s.length > 40
    }

    private companion object {
        const val TAG = "Chat"
        const val MAX_TURNS = 8
        const val FORGET_AFTER_MS = 10 * 60_000L
        const val MAX_REPLY_TOKENS = 200
    }
}
