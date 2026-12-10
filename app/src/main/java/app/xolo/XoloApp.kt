package app.xolo

import android.app.Application
import app.xolo.brain.PetBrain
import app.xolo.debug.CrashReporter
import app.xolo.debug.XoloLog
import kotlinx.coroutines.MainScope

/** Starts logging and crash reporting first, then the pet's brain (which outlives screen rotations). */
class XoloApp : Application() {
    val appScope = MainScope()
    lateinit var brain: PetBrain
        private set

    override fun onCreate() {
        super.onCreate()
        XoloLog.init(this)
        CrashReporter.install(this)
        XoloLog.i("App", "start ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        brain = PetBrain(appScope)
    }
}
