package app.xolo

import android.app.Application
import app.xolo.brain.Behaviors
import app.xolo.brain.ChatController
import app.xolo.brain.MemoryContext
import app.xolo.brain.PetBrain
import app.xolo.brain.PetState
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
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Owns the long-lived parts of Xolo (they survive screen rotations):
 * logging, crash reporting, the brain state machine, the language model, chat, voice and senses.
 */
class XoloApp : Application() {
    val appScope = MainScope()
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

    private var loadJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        XoloLog.init(this)
        CrashReporter.install(this)
        XoloLog.i("App", "start ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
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
                recentChats = memory.events(limit = 3, kind = EventKind.CHAT).map { "${WhenLabel.of(it.at)}: ${it.detail}" },
                notes = routine.notesFor(said),
            )
        }

        // Voice loop: wake word → listen → text → chat → spoken reply → short follow-up window.
        val chime = Chime()
        skills = Skills(appScope, this, brain, chat, speaker, memory, chime, behaviors)
        routine = RoutineKeeper(appScope, brain, chat, speaker, ears, behaviors, memory)
        chat.skills = { text -> routine.handle(text) ?: skills.handle(text) }
        behaviors.onTapFirst = { skills.dismissAlarm() } // a tap stops a ringing timer or alarm
        ears.onListening = { skills.dismissAlarm(); brain.listening(); chime.listening() }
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

        reloadBrain()
        reloadVoice()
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
            chat.stop()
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
    }

    private suspend fun logRam(event: String) {
        val mb = withContext(Dispatchers.IO) { android.os.Debug.getPss() / 1024 }
        XoloLog.i("App", "RAM after $event: app $mb MB")
    }
}
