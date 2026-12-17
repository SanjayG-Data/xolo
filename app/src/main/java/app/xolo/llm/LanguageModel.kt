package app.xolo.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Is the brain ready? Shown in the debug overlay. */
sealed interface LlmStatus {
    data object NoModel : LlmStatus
    data class Loading(val model: String) : LlmStatus
    data class Ready(val model: String, val backend: String, val loadMs: Long) : LlmStatus
    data class Failed(val model: String, val message: String) : LlmStatus
}

/** Speed of the last reply. */
data class LlmStats(
    /** From sending the message to the first piece of reply. */
    val firstTokenMs: Long? = null,
    /** Reply pieces per second after the first one (each piece is usually one token). */
    val tokensPerSecond: Double? = null,
    val pieces: Int = 0,
    /** Tokens currently in the conversation's memory (prompt + replies). */
    val contextTokens: Int? = null,
)

/**
 * Any on-device language model. Today: LiteRT-LM. Could be llama.cpp later.
 * Load once and keep loaded; only generate when there is something to say.
 */
interface LanguageModel {
    val status: StateFlow<LlmStatus>
    val stats: StateFlow<LlmStats>

    /** Loads [file] (slow: seconds). Replaces any model already loaded. */
    suspend fun load(file: File, displayName: String)

    suspend fun unload()

    /** Starts a fresh conversation (forgets short-term history). */
    suspend fun newConversation(systemPrompt: String, maxReplyTokens: Int)

    /** Can the loaded model look at a photo ([generate] with an image)? */
    val canSee: Boolean get() = false

    /** Streams the reply to [text] piece by piece; [image] (a TGA, see senses/Photo) is shown first. */
    fun generate(text: String, image: ByteArray? = null): Flow<String>

    /** Stops a reply that is being generated. Safe to call any time. */
    fun cancel()
}
