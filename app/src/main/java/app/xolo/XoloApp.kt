package app.xolo

import android.app.Application
import app.xolo.brain.ChatController
import app.xolo.brain.PetBrain
import app.xolo.brain.PromptBuilder
import app.xolo.debug.CrashReporter
import app.xolo.debug.XoloLog
import app.xolo.llm.LanguageModel
import app.xolo.llm.LiteRtLanguageModel
import app.xolo.models.ModelStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * Owns the long-lived parts of Xolo (they survive screen rotations):
 * logging, crash reporting, the brain state machine, the language model and chat.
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
        chat = ChatController(appScope, brain, llm, prompts)
        reloadBrain()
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
            }
        }
    }
}
