package app.xolo

import android.app.Application
import app.xolo.body.BodyLink
import app.xolo.brain.Behaviors
import app.xolo.brain.ChatController
import app.xolo.brain.MemoryContext
import app.xolo.brain.PetBrain
import app.xolo.brain.PetState
import app.xolo.brain.Emotion
import app.xolo.brain.PetProfile
import app.xolo.llm.LlmStatus
import app.xolo.system.Heat
import app.xolo.system.PhoneHealth
import app.xolo.system.SystemAlarms
import app.xolo.brain.PromptBuilder
import app.xolo.debug.CrashReporter
import app.xolo.debug.XoloLog
import app.xolo.llm.LanguageModel
import app.xolo.llm.LiteRtLanguageModel
import app.xolo.memory.EventKind
import app.xolo.memory.Memory
import app.xolo.memory.WhenLabel
import app.xolo.models.ModelStore
import app.xolo.routine.RoutineKeeper
import app.xolo.skills.Skills
import app.xolo.senses.BodySenses
import app.xolo.senses.Eyesight
import app.xolo.speech.Chime
import app.xolo.speech.Ears
import app.xolo.speech.Speaker
import app.xolo.speech.SpeechStore
import app.xolo.speech.VoiceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.plus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Owns the long-lived parts of Xolo (they survive screen rotations):
 * logging, crash reporting, the brain state machine, the language model, chat, voice and senses.
 */
class XoloApp : Application() {
    /**
     * Lives as long as the app. An error in one background task is logged instead of closing the
     * whole app (it runs all day; one bad moment must not stop it).
     */
    val appScope = MainScope() + CoroutineExceptionHandler { _, e -> XoloLog.e("App", "background task failed", e) }
    lateinit var brain: PetBrain
        private set
    lateinit var models: ModelStore
        private set
    lateinit var prompts: PromptBuilder
        private set
    lateinit var llm: LanguageModel
        private set
    lateinit var chat: ChatController
        private set
    lateinit var speech: SpeechStore
        private set
    lateinit var speaker: Speaker
        private set
    lateinit var ears: Ears
        private set
    lateinit var eyes: Eyesight
        private set
    lateinit var body: BodySenses
        private set
    lateinit var behaviors: Behaviors
        private set
    lateinit var memory: Memory
        private set
    lateinit var skills: Skills
        private set
    lateinit var routine: RoutineKeeper
        private set
    lateinit var health: PhoneHealth
        private set
    lateinit var bodyLink: BodyLink
        private set

    private var loadJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        XoloLog.init(this)
        CrashReporter.install(this)
        XoloLog.i("App", "start ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        PetProfile.load(this)
        SystemAlarms.createChannels(this)
        brain = PetBrain(appScope)
        models = ModelStore(this)
        prompts = PromptBuilder(this)
        llm = LiteRtLanguageModel(File(cacheDir, "litertlm").apply { mkdirs() })
        speech = SpeechStore(this)
        speaker = Speaker(this, appScope, speech.dir)
        ears = Ears(this, appScope, speech.dir)
        memory = Memory(this)
        chat = ChatController(appScope, brain, llm, prompts, speaker, memory)
        eyes = Eyesight(this)
        body = BodySenses(this)
        behaviors = Behaviors(appScope, this, brain, chat, speaker, ears, eyes, body, memory)
        chat.memoryContext = { said ->
            MemoryContext(
                minutesSinceSeen = behaviors.minutesSinceSeen(),
                cameraOn = eyes.mode.value == app.xolo.senses.EyesMode.WATCHING,
                about = routine.about(),
                facts = memory.facts().take(MAX_FACTS_IN_PROMPT).map { it.text },
                recentChats = memory.events(limit = 6, kind = EventKind.CHAT)
                    .filter { app.xolo.brain.ChatNote.isGood(it.detail) } // older versions kept bad notes
                    .take(3).map { "${WhenLabel.of(it.at)}: ${it.detail}" },
                notes = routine.notesFor(said),
            )
        }

        // Voice loop: wake word → listen → text → chat → spoken reply → short follow-up window.
        val chime = Chime()
        skills = Skills(appScope, this, brain, chat, speaker, memory, chime, behaviors)
        routine = RoutineKeeper(appScope, brain, chat, speaker, ears, behaviors, memory)
        chat.skills = { text -> routine.handle(text) ?: skills.handle(text) }
        behaviors.onTapFirst = { skills.dismissAlarm() } // a tap stops a ringing timer or alarm
        chat.onPlayGame = { skills.startGame(it) } // the AI started a game ([play: …])
        // "Let me look!" ([look]): one photo from the front camera for the AI, memory only.
        chat.takePhoto = { behaviors.lookingSoon(); eyes.takePhoto(timeoutMs = 5_000) }
        chat.cantLook = {
            when (eyes.mode.value) {
                app.xolo.senses.EyesMode.OFF -> "the camera is switched off in the debug panel"
                app.xolo.senses.EyesMode.NO_PERMISSION -> "you haven't allowed the camera"
                app.xolo.senses.EyesMode.PRIVACY -> "the privacy switch is on"
                else -> if (body.faceDown.value) "the phone is face-down" else null
            }
        }
        // While it rings, "stop", "okay", "pause" or "snooze" work without the wake phrase.
        ears.ringing = { skills.isRinging.value }
        ears.stopsRinging = { skills.stopsRinging(it) }
        ears.onListening = { behaviors.onSpokenTo(); skills.dismissAlarm(); brain.listening(); chime.listening() }
        ears.onGaveUp = {
            if (brain.state.value.state == PetState.LISTENING) {
                brain.calm()
                chime.gaveUp()
            }
        }
        ears.onUtterance = { heard -> chat.send(heard.text, heard) }
        chat.onVoiceTurnDone = { ears.followUp() }
        // Half-duplex: the microphone is ignored while Xolo thinks or talks.
        appScope.launch {
            combine(chat.ui, speaker.speaking) { ui, talking -> ui.busy || talking }
                .collect { ears.setMuted(it) }
        }

        // Phase 6: when the phone gets warm or hot, Xolo does less (see HeatRules).
        health = PhoneHealth(this, appScope)
        appScope.launch {
            var last = Heat.COOL
            health.heat.collect { heat ->
                eyes.setWarm(heat != Heat.COOL)
                eyes.setHot(heat == Heat.HOT)
                chat.shortReplies = heat != Heat.COOL
                if (heat == Heat.HOT && last != Heat.HOT) {
                    chat.stop()
                    brain.overheat(true)
                    if (brain.state.value.state != PetState.SLEEPING && speaker.isReady()) speaker.say(HOT_LINE)
                } else if (heat != Heat.HOT && last == Heat.HOT) {
                    brain.overheat(false)
                    behaviors.express(COOL_LINE, Emotion.HAPPY)
                }
                last = heat
            }
        }

        // Phase 7: the optional robot body follows your face and Xolo's feelings.
        bodyLink = BodyLink(this, appScope, brain, eyes)
        behaviors.onBody = { bodyLink.connected.value }

        // The brain (about 2.5 GB) loads when Xolo is opened or runs in the background (see wakeUp),
        // not when Android starts the app for a moment (after a restart, an update or an alarm).
        reloadVoice()
        watchBrain()
    }

    private var brainStarted = false

    /** Xolo is on screen or running in the background: load the brain if it isn't yet. */
    fun wakeUp() {
        if (brainStarted) return
        brainStarted = true
        reloadBrain()
    }

    /** If loading the brain failed (e.g. not enough memory right after start), try once more after 2 minutes. */
    private fun watchBrain() {
        appScope.launch {
            var retried: String? = null
            llm.status.collect { status ->
                if (status is LlmStatus.Failed && retried != status.model) {
                    retried = status.model
                    XoloLog.w("App", "brain failed to load, trying again in 2 minutes")
                    delay(120_000)
                    if (llm.status.value is LlmStatus.Failed) reloadBrain()
                } else if (status is LlmStatus.Ready) retried = null
            }
        }
    }

    /** (Re)loads the voice and the ears, e.g. after speech files were imported or deleted. */
    fun reloadVoice() {
        appScope.launch {
            speaker.load()
            ears.refresh()
            if (speaker.status.value is VoiceStatus.Ready) logRam("voice loaded")
        }
    }

    /** (Re)loads the active model. Called at start and when the chosen model changes. */
    fun reloadBrain() {
        loadJob?.cancel()
        loadJob = appScope.launch {
            chat.stopAll() // nothing may still be using the old brain
            chat.resetConversation()
            val spec = models.active()
            if (spec == null) {
                llm.unload()
                XoloLog.i("App", "no model installed")
            } else {
                llm.load(models.fileOf(spec), spec.displayName)
                logRam("brain loaded")
            }
        }
    }

    private companion object {
        /** Facts beyond this many are left out of the prompt (Phase 5c picks the relevant ones). */
        const val MAX_FACTS_IN_PROMPT = 15
        const val HOT_LINE = "Phew, I'm getting too hot. I'll rest my brain until I cool down."
        const val COOL_LINE = "Ahh, much better!"
    }

    private suspend fun logRam(event: String) {
        val mb = withContext(Dispatchers.IO) { android.os.Debug.getPss() / 1024 }
        XoloLog.i("App", "RAM after $event: app $mb MB")
    }
}
