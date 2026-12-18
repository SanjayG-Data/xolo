package app.xolo.llm

import android.os.SystemClock
import app.xolo.debug.XoloLog
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Google LiteRT-LM (com.google.ai.edge.litertlm, API checked against v0.20.1 sources).
 * Tries the GPU first and falls back to the CPU if the GPU can't load the model.
 * All engine calls run on one dedicated thread.
 */
class LiteRtLanguageModel(private val cacheDir: File) : LanguageModel {

    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "xolo-llm") }
        .asCoroutineDispatcher()

    /**
     * One thing at a time: a reply that is still being written holds this lock, so loading,
     * unloading or a new conversation can never close the engine underneath it (native crash).
     */
    private val lock = Mutex()

    @Volatile private var engine: Engine? = null
    @Volatile private var conversation: Conversation? = null

    private val _status = MutableStateFlow<LlmStatus>(LlmStatus.NoModel)
    override val status: StateFlow<LlmStatus> = _status.asStateFlow()
    private val _stats = MutableStateFlow(LlmStats())
    override val stats: StateFlow<LlmStats> = _stats.asStateFlow()

    override suspend fun load(file: File, displayName: String) = withContext(thread) {
        cancel() // stop a reply that is still being written, then wait for it below
        lock.withLock { loadLocked(file, displayName) }
    }

    private fun loadLocked(file: File, displayName: String) {
        closeAll()
        _status.value = LlmStatus.Loading(displayName)
        XoloLog.i(TAG, "loading $displayName (${file.length() / 1_000_000} MB)")
        val t0 = SystemClock.elapsedRealtime()
        try {
            // Pictures (looking when asked) need the model's vision part; if it can't start, load without it.
            val (eng, backend) = try {
                create(file, Backend.GPU(), vision = true).also { canSeeNow = true } to "GPU"
            } catch (visionError: Throwable) {
                XoloLog.w(TAG, "load with vision failed, trying without: ${visionError.message}")
                canSeeNow = false
                try {
                    create(file, Backend.GPU(), vision = false) to "GPU"
                } catch (gpuError: Throwable) {
                    XoloLog.w(TAG, "GPU load failed, trying CPU: ${gpuError.message}")
                    create(file, Backend.CPU(), vision = false) to "CPU"
                }
            }
            XoloLog.i(TAG, "vision ${if (canSeeNow) "on (can look at a photo)" else "off"}")
            engine = eng
            val ms = SystemClock.elapsedRealtime() - t0
            _status.value = LlmStatus.Ready(displayName, backend, ms)
            XoloLog.i(TAG, "loaded $displayName on $backend in $ms ms")
        } catch (e: Throwable) {
            XoloLog.e(TAG, "load failed", e)
            _status.value = LlmStatus.Failed(displayName, e.message ?: e.javaClass.simpleName)
        }
    }

    @Volatile private var canSeeNow = false
    override val canSee: Boolean get() = canSeeNow && engine != null

    private fun create(file: File, backend: Backend, vision: Boolean): Engine {
        val e = Engine(
            EngineConfig(
                modelPath = file.absolutePath,
                backend = backend,
                // The vision part of Gemma 4 is loaded on demand (model card); Google's Gallery runs it on the GPU.
                visionBackend = if (vision) Backend.GPU() else null,
                // Room for the conversation, a long reply and a photo (set explicitly, as Google's Gallery does).
                maxNumTokens = MAX_NUM_TOKENS,
                cacheDir = cacheDir.absolutePath,
            ),
        )
        try {
            e.initialize()
        } catch (t: Throwable) {
            runCatching { e.close() }
            throw t
        }
        return e
    }

    override suspend fun unload() = withContext(thread) {
        cancel()
        lock.withLock {
            closeAll()
            _status.value = LlmStatus.NoModel
        }
    }

    override suspend fun newConversation(systemPrompt: String, maxReplyTokens: Int) = withContext(thread) {
        lock.withLock { newConversationLocked(systemPrompt, maxReplyTokens) }
    }

    private fun newConversationLocked(systemPrompt: String, maxReplyTokens: Int) {
        val eng = engine ?: error("No model loaded")
        conversation?.let { runCatching { it.close() } }
        conversation = null
        val base = ConversationConfig(
            systemInstruction = Contents.of(systemPrompt),
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.8),
            maxOutputToken = maxReplyTokens,
            // Gemma 4 can "think" before answering; that is slow, and Xolo should answer quickly.
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        conversation = try {
            eng.createConversation(base)
        } catch (e: Throwable) {
            XoloLog.w(TAG, "conversation with thinking config failed, retrying without: ${e.message}")
            eng.createConversation(base.copy(thinkingConfig = null))
        }
        XoloLog.i(TAG, "new conversation")
    }

    override fun generate(text: String, image: ByteArray?): Flow<String> =
        flow { lock.withLock { generateLocked(text, image) } }.flowOn(thread)

    private suspend fun FlowCollector<String>.generateLocked(text: String, image: ByteArray?) {
        val conv = conversation ?: error("No conversation")
        val t0 = SystemClock.elapsedRealtime()
        var first = -1L
        var pieces = 0
        // Picture first, then the words (the order Google's Gallery uses).
        val reply = if (image != null && canSee) conv.sendMessageAsync(Contents.of(Content.ImageBytes(image), Content.Text(text)))
        else conv.sendMessageAsync(text)
        reply.collect { message ->
            val piece = message.toString()
            if (piece.isNotEmpty()) {
                if (first < 0) first = SystemClock.elapsedRealtime()
                pieces++
                emit(piece)
            }
        }
        val end = SystemClock.elapsedRealtime()
        val decodeSeconds = (end - first) / 1000.0
        _stats.value = LlmStats(
            firstTokenMs = if (first >= 0) first - t0 else null,
            tokensPerSecond = if (pieces > 1 && decodeSeconds > 0) (pieces - 1) / decodeSeconds else null,
            pieces = pieces,
            contextTokens = runCatching { conv.getTokenCount() }.getOrNull(),
        )
        XoloLog.i(TAG, "reply: first piece ${_stats.value.firstTokenMs} ms, " +
            "%.1f pieces/s, %d pieces, context %s tokens".format(
                _stats.value.tokensPerSecond ?: 0.0, pieces, _stats.value.contextTokens))
    }

    override fun cancel() {
        runCatching { conversation?.cancelProcess() }
    }

    private fun closeAll() {
        conversation?.let { runCatching { it.close() } }
        conversation = null
        engine?.let { runCatching { it.close() } }
        engine = null
    }

    private companion object {
        const val TAG = "LLM"
        const val MAX_NUM_TOKENS = 4096
    }
}
