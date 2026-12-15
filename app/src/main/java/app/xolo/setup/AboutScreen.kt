package app.xolo.setup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.xolo.BuildConfig
import app.xolo.debug.XoloLog

/** Phase 6: version, privacy in one line, and the licenses of everything inside the app. */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val notices = remember {
        runCatching { context.assets.open("THIRD_PARTY_NOTICES.md").bufferedReader().use { it.readText() } }
            .getOrDefault("(licenses could not be read)")
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0E11)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("About Xolo", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", fontSize = 14.sp)
        Text(
            "Xolo works fully offline: the app has no internet permission. Sound and camera pictures are " +
                "used in memory only and never saved. Everything it remembers stays on this phone.",
            fontSize = 14.sp,
        )
        Text("Licenses", style = MaterialTheme.typography.titleMedium, color = Color(0xFF4FE3F0))
        Text(notices, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Phase 6: Xolo can be the phone's home screen (a desk-pet phone then always comes back to Xolo).
 * A second, normally switched-off entry in the manifest ("HomeAlias") says "I am a home app".
 */
object HomeScreen {
    private fun alias(context: Context) = ComponentName(context, "app.xolo.HomeAlias")

    fun isOn(context: Context) =
        context.packageManager.getComponentEnabledSetting(alias(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** Switches the home entry on or off, then opens Android's "Default home app" page to pick it. */
    fun set(context: Context, on: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            alias(context),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        XoloLog.i("Home", "home screen entry ${if (on) "on" else "off"}")
        runCatching {
            context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
