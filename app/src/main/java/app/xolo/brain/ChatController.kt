package app.xolo.brain

import android.os.SystemClock
import app.xolo.debug.XoloLog
import app.xolo.llm.LanguageModel
import app.xolo.llm.LlmStatus
import app.xolo.memory.EventKind
import app.xolo.memory.FactText
import app.xolo.memory.Memory
import app.xolo.skills.SkillOutcome
import app.xolo.speech.SentenceSplitter
import app.xolo.speech.Speaker
import app.xolo.speech.Utterance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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
    private val memory: Memory,
) {
    /** Builds what Xolo remembers for each message (set up by XoloApp). */
    var memoryContext: suspend (String) -> MemoryContext = { MemoryContext() }
    /** The AI started a game with `[play: …]` (see ReplyActions); the skills keep the score. */
    var onPlayGame: (app.xolo.skills.GameKind) -> Unit = {}
    /** One photo from the front camera for the AI (`[look]`), or null. Memory only. */
    var takePhoto: suspend () -> ByteArray? = { null }
    /** Why Xolo can't look right now (privacy switch, camera off…), or null if it can. */
    var cantLook: () -> String? = { "there is no camera" }
    /** Offline skills (timers, games...): checked before the AI answers (set up by XoloApp). */
    var skills: suspend (String) -> SkillOutcome? = { null }
    private var summaryJob: Job? = null
    private val _ui = MutableStateFlow(ChatUi())
    val ui: StateFlow<ChatUi> = _ui.asStateFlow()

    private val _latency = MutableStateFlow(VoiceLatency())
    val latency: StateFlow<VoiceLatency> = _latency.asStateFlow()

    /** Called after a spoken question was answered out loud (opens the follow-up window). */
    var onVoiceTurnDone: () -> Unit = {}

    private var job: Job? = null
    private var turns = 0
    private var lastTurnAt = 0L
    /** A turn of this conversation happened while the privacy switch was on: never summarise it. */
    private var hadPrivateTurn = false
    @Volatile private var needsNewConversation = true
    /**
     * The last two exchanges (what you said, what Xolo said), kept in memory only. When a full
     * conversation is replaced by a new one, they are passed on so the topic isn't lost
     * ("and then?" in the middle of an SQL lesson). Never saved anywhere.
     */
    private val lastExchanges = ArrayDeque<Pair<String, String>>()
    /** When Xolo last looked (a follow-up like "and now?" may look again). */
    @Volatile private var lastLookAt = -LOOK_FOLLOW_UP_MS

    /** Forget the short-term conversation (e.g. after the personality was edited). */
    fun resetConversation() {
        needsNewConversation = true
    }

    /** "Forget everything" / restore: drop the conversation and any summary that was about to be saved. */
    fun forget() {
        summaryJob?.cancel()
        summaryJob = null
        lastExchanges.clear()
        turns = 0
        hadPrivateTurn = false
        needsNewConversation = true
    }

    /** Phase 6: the phone is warm, so replies are kept short (less work for the chip). */
    @Volatile var shortReplies = false
        set(value) { if (field != value) { field = value; needsNewConversation = true } }

    /**
     * [lookNote] is set for the second half of a "look" ([lookAndAnswer]): the question was already
     * handled, and [photo] (if any) is shown to the AI with it.
     */
    fun send(text: String, heard: Utterance? = null, photo: ByteArray? = null, lookNote: String? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val lookTurn = lookNote != null
        if (lookTurn && (llm.status.value !is LlmStatus.Ready || brain.hot)) { photo?.fill(0); return }
        if (llm.status.value !is LlmStatus.Ready || brain.hot) {
            // Skills still work without the brain (said in plain words).
            job = scope.launch {
                val found = FactText.find(clean)
                val outcome = if (found != null) {
                    // Facts are saved by the app, so they work without the brain too.
                    val saved = runCatching { memory.addFact(found.text) }.getOrDefault(false)
                    SkillOutcome("", if (saved) "Okay, I'll remember that." else "My privacy switch is on, so I can't save that.")
                } else runCatching { skills(clean) }.getOrNull()
                if (outcome == null && brain.hot) {
                    _ui.value = ChatUi(userText = clean, reply = HOT_REPLY)
                    if (speaker.isReady()) { speaker.say(HOT_REPLY); speaker.finish() }
                    brain.calm() // back to the sweaty resting face (not stuck "listening")
                    return@launch
                }
                if (outcome == null) {
                    _ui.value = ChatUi(userText = clean, error = "The brain is not loaded yet (see Brain models).")
                    brain.react(Emotion.SAD, 3_000)
                    return@launch
                }
                _ui.value = ChatUi(busy = true, userText = clean, reply = outcome.plain)
                if (speaker.isReady()) { speaker.say(outcome.plain); speaker.finish() }
                _ui.update { it.copy(busy = false) }
                brain.calm()
                outcome.after?.invoke()
            }
            return
        }
        val previous = job
        val summary = summaryJob
        job = scope.launch {
            previous?.cancelAndJoin() // let an older reply finish stopping first
            summary?.cancelAndJoin()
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
                var justBefore: String? = null
                if (needsNewConversation || turns >= MAX_TURNS || now - lastTurnAt > FORGET_AFTER_MS) {
                    // Still talking (not a long pause): carry the last exchanges into the new conversation.
                    if (now - lastTurnAt <= FORGET_AFTER_MS && !memory.privacy.value) justBefore = carryOver()
                    lastExchanges.clear()
                    llm.newConversation(prompts.systemPrompt(), if (shortReplies) SHORT_REPLY_TOKENS else MAX_REPLY_TOKENS)
                    needsNewConversation = false
                    turns = 0
                    hadPrivateTurn = false
                }
                if (memory.privacy.value) hadPrivateTurn = true
                XoloLog.v(TAG) { "user: $clean" }
                // "Remember that ..." is saved by the app itself (the model never changes).
                val found = if (lookTurn) null else FactText.find(clean)
                val fact = found?.text
                val saved = fact?.takeIf { memory.addFact(it) }
                if (saved != null) XoloLog.i(TAG, "saved a fact (${saved.length} chars)")
                else if (fact != null) XoloLog.i(TAG, "not saved: privacy switch is on")
                val context = runCatching { memoryContext(clean) }.getOrElse {
                    XoloLog.w(TAG, "memory unavailable: ${it.message}"); MemoryContext()
                }.copy(justSaved = saved, couldNotSave = fact != null && saved == null, privacyOn = memory.privacy.value, justBefore = justBefore,
                    cantLook = if (lookTurn) null else if (!llm.canSee) "your AI model can't see pictures" else cantLook())
                // Skills look only at the words before "remember that ..." (a fact can mention an alarm).
                val skillText = if (found == null) clean else "${clean.substring(0, found.start).trim()} ${found.rest}".trim()
                val outcome = if (lookTurn || skillText.length < 3) null else runCatching { skills(skillText) }.getOrElse {
                    XoloLog.e(TAG, "skill failed", it); null
                }
                if (outcome != null) XoloLog.v(TAG) { "skill note: ${outcome.note}" }
                llm.generate(
                    prompts.userTurn(clean, brain.state.value, spoken = heard != null, memory = context, skillNote = lookNote ?: outcome?.note),
                    photo,
                ).collect { piece ->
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
                if (!memory.privacy.value) lastExchanges.addLast(clean.take(200) to parsed.text.take(300))
                while (lastExchanges.size > 2) lastExchanges.removeFirst()
                // Each turn re-sends what Xolo remembers: start fresh before the conversation gets too long.
                llm.stats.value.contextTokens?.let { if (it > CONTEXT_BUDGET_TOKENS) needsNewConversation = true }
                XoloLog.i(TAG, "reply done: emotion=${parsed.emotion.tag}, tagValid=${parsed.tagWasValid}, " +
                    "chars=${parsed.text.length}")
                XoloLog.v(TAG) { "xolo raw: $raw" }
                photo?.fill(0) // the photo is gone once the AI has looked at it
                // The AI asked to look; the app checks the words asked about something to see
                // (or follow a look within 2 minutes: "and now?").
                val aiLook = doReplyActions(raw.toString(), skillHandled = outcome != null) && !lookTurn
                val wantsLook = aiLook &&
                    (ReplyActions.asksToSee(clean) || SystemClock.elapsedRealtime() - lastLookAt < LOOK_FOLLOW_UP_MS)
                if (aiLook && !wantsLook) XoloLog.i(TAG, "AI asked to look, but the question wasn't about seeing: no photo")
                if (lookTurn) lastLookAt = SystemClock.elapsedRealtime()
                outcome?.after?.invoke()
                if (wantsLook) {
                    // "Let me look!" was said: now take the photo and answer (the last thing this job does).
                    scope.launch { lookAndAnswer(clean, heard) }
                    return@launch
                }
                if (heard != null && speak && outcome?.endsConversation != true) onVoiceTurnDone()
                scheduleSummary()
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

    private fun carryOver(): String? {
        if (lastExchanges.isEmpty()) return null
        val owner = PetProfile.OWNER_NAME
        return lastExchanges.joinToString(" Then ") { (said, reply) -> "$owner said: \"$said\" and you answered: \"$reply\"." }
    }

    /**
     * The notes the AI put at the end of its reply: `[remember: …]` facts (checked, then saved unless
     * the privacy switch is on) and `[play: …]` games. The AI decides; the app checks and acts.
     */
    /** Returns true if the AI asked to look ([look]). */
    private suspend fun doReplyActions(raw: String, skillHandled: Boolean): Boolean {
        var look = false
        for (action in ReplyActions.find(raw)) when (action) {
            ReplyActions.Action.Look -> look = true
            is ReplyActions.Action.Remember -> {
                // Shown on the Memory screen as "noticed by Xolo".
                val ok = runCatching { memory.addFact(action.fact, source = "noticed") }.getOrDefault(false)
                XoloLog.i(TAG, if (ok) "AI saved a fact (${action.fact.length} chars)" else "AI fact not saved: privacy switch is on")
                XoloLog.v(TAG) { "AI fact: ${action.fact}" }
            }
            is ReplyActions.Action.Play -> if (!skillHandled) {
                XoloLog.i(TAG, "AI started a game: ${action.game.title}")
                onPlayGame(action.game)
            }
        }
        return look
    }

    /**
     * The AI said "Let me look!" ([look]): one photo from the front camera, shown to the AI with
     * [question]. The photo lives in memory only and is wiped right after the AI has seen it.
     */
    private suspend fun lookAndAnswer(question: String, heard: Utterance?) {
        val why = cantLook() ?: if (!llm.canSee) "your AI model can't see pictures" else null
        val photo = if (why == null) runCatching { takePhoto() }.getOrNull() else null
        val owner = PetProfile.OWNER_NAME
        val note = when {
            photo != null -> "(You are looking right now: the image above is what your front camera sees at this moment. " +
                "Answer $owner's question from it now: \"${question.replace("\"", "'").take(200)}\". Talk as if you see it " +
                "with your own eyes: don't call it a photo or a picture, don't say 'let me look', and don't write [look]. " +
                "If you can't tell, say so honestly.)"
            why != null -> "(You tried to look, but you can't right now: $why. Say so briefly.)"
            else -> "(You tried to look, but your camera gave no picture. Say so briefly.)"
        }
        XoloLog.i(TAG, if (photo != null) "looking: photo shown to the AI" else "could not look: ${why ?: "no picture"}")
        send(question, heard, photo, lookNote = note)
    }

    /**
     * A while after the last message (or when the conversation is full), Xolo writes a one-line
     * summary of it into its memory. Full conversations are never stored.
     */
    private fun scheduleSummary() {
        summaryJob?.cancel()
        // A full (or too long) conversation is summed up right away, before the next one replaces it.
        val wait = if (turns >= MAX_TURNS || needsNewConversation) 0L else SUMMARY_AFTER_MS
        summaryJob = scope.launch {
            delay(wait)
            while (brain.hot) delay(60_000) // no extra work while the phone is hot
            if (turns == 0 || hadPrivateTurn || memory.privacy.value) return@launch
            val owner = PetProfile.OWNER_NAME
            val text = StringBuilder()
            try {
                llm.generate(
                    "(Note from your memory, not from $owner, not spoken: in one short line of at most 15 words " +
                        "and without an emotion tag, write what you and $owner talked about in this conversation, " +
                        "in the third person, like: $owner asked about the time and an exam on Friday.)",
                ).collect { text.append(it) }
            } catch (e: CancellationException) {
                llm.cancel()
                needsNewConversation = true // the half-written note is in the conversation now
                throw e
            } catch (e: Throwable) {
                XoloLog.w(TAG, "summary failed: ${e.message}")
            }
            val line = EmotionTag.parse(text.toString()).text.trim().lines().firstOrNull()?.trim()?.take(160).orEmpty()
            if (line.isNotEmpty() && !ChatNote.isGood(line, owner)) {
                XoloLog.i(TAG, "conversation summary dropped (not about the chat)")
                XoloLog.v(TAG) { "dropped summary: $line" }
            } else if (line.isNotEmpty()) {
                memory.logEvent(EventKind.CHAT, line, minutes = turns)
                XoloLog.i(TAG, "conversation summary saved (${turns} turns)")
                XoloLog.v(TAG) { "summary: $line" }
            }
            needsNewConversation = true
            turns = 0
        }
    }

    /**
     * A job for the brain that isn't part of the chat (the nightly diary, the weekly profile).
     * Runs in its own fresh conversation and is never spoken. Returns null if the brain is busy or
     * not loaded, or if you start talking meanwhile (your message cancels it).
     */
    suspend fun sideTask(system: String, prompt: String, maxTokens: Int): String? {
        if (llm.status.value !is LlmStatus.Ready || brain.hot || _ui.value.busy || job?.isActive == true ||
            summaryJob?.isActive == true
        ) return null
        val result = CompletableDeferred<String?>()
        job = scope.launch {
            try {
                needsNewConversation = true // the chat starts fresh afterwards
                llm.newConversation(system, maxTokens)
                val text = StringBuilder()
                llm.generate(prompt).collect { text.append(it) }
                result.complete(EmotionTag.parse(text.toString()).text.trim())
            } catch (e: CancellationException) {
                llm.cancel()
                result.complete(null)
                throw e
            } catch (e: Throwable) {
                XoloLog.w(TAG, "side task failed: ${e.message}")
                result.complete(null)
            }
        }
        return result.await()
    }

    /** Stop the current reply (e.g. a tap on the face while speaking). */
    fun stop() {
        job?.cancel()
        speaker.stop()
    }

    /** Before the brain is reloaded: stop the reply, the summary and any side task, and wait for them. */
    suspend fun stopAll() {
        speaker.stop()
        job?.cancelAndJoin()
        summaryJob?.cancelAndJoin()
        summaryJob = null
    }

    private companion object {
        const val TAG = "Chat"
        const val LOOK_FOLLOW_UP_MS = 2 * 60_000L
        const val MAX_TURNS = 8
        const val FORGET_AFTER_MS = 10 * 60_000L
        /**
         * Room for a long explanation, a lesson or a story (about 750 words, a few minutes of speech).
         * The AI picks the length: everyday chat stays 1 or 2 sentences. A tap stops a long answer.
         */
        const val MAX_REPLY_TOKENS = 1024
        const val SHORT_REPLY_TOKENS = 100
        /** Start a new conversation once it holds this many tokens (keeps well inside the model's limit). */
        // Lower than before (2 500) so a long reply still fits: the topic carries over (lastExchanges).
        const val CONTEXT_BUDGET_TOKENS = 2_000
        const val HOT_REPLY = "I'm too hot to think right now. Let me cool down for a bit!"
        const val SUMMARY_AFTER_MS = 5 * 60_000L
    }
}
