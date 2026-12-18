package app.xolo.setup

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.xolo.MainActivity
import app.xolo.XoloApp
import app.xolo.brain.PetProfile
import app.xolo.speech.SpeechCatalog

/** Whether the first-start setup has been finished (or skipped). */
object Setup {
    private const val PREFS = "xolo_setup"
    fun done(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("done", false)
    fun markDone(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("done", true).apply()
}

/**
 * Phase 6: the first-start setup. One page, top to bottom: names, wake phrase, language,
 * permissions, a check of this phone, then the brain and voice files.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(app: XoloApp, activity: MainActivity, onOpenModels: () -> Unit, onDone: () -> Unit) {
    var petName by remember { mutableStateOf(PetProfile.PET_NAME) }
    var ownerName by remember { mutableStateOf(if (PetProfile.OWNER_NAME == PetProfile.DEFAULT_OWNER) "" else PetProfile.OWNER_NAME) }
    var wakePhrase by remember { mutableStateOf(app.ears.wakePhrase) }
    // Re-read the permissions each time Android's question was answered.
    val permTick = activity.permissionsChanged.intValue
    val mic = remember(permTick) { activity.granted(Manifest.permission.RECORD_AUDIO) }
    val camera = remember(permTick) { activity.granted(Manifest.permission.CAMERA) }
    val notify = remember(permTick) { activity.granted(Manifest.permission.POST_NOTIFICATIONS) }
    val advice = remember {
        val am = activity.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        DeviceCheck.advise(mem.totalMem / (1024 * 1024), Build.SOC_MODEL.takeIf { it != Build.UNKNOWN } ?: "")
    }
    val brainInstalled = remember { app.models.active() }
    val earsInstalled = remember { app.ears.modelsInstalled() }

    fun save() {
        PetProfile.save(activity, petName, ownerName)
        app.chat.resetConversation() // the new names go into Xolo's instructions
        app.ears.setWakePhrase(wakePhrase)
        Setup.markDone(activity)
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0E11)).imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Set up your desk pet", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { Setup.markDone(activity); onDone() }) { Text("Skip") }
        }
        Text("You can change all of this later (triple-tap the top-left corner, then Setup…).", fontSize = 13.sp, color = Hint)

        Step("1. Names")
        OutlinedTextField(petName, { petName = it.take(30) }, label = { Text("Pet's name") }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(ownerName, { ownerName = it.take(30) }, label = { Text("Your name") }, singleLine = true,
            modifier = Modifier.fillMaxWidth())
        if (ownerName.isBlank()) {
            Text("Type your name, or ${petName.trim().ifBlank { "the pet" }} will call you \"${PetProfile.DEFAULT_OWNER}\".",
                fontSize = 12.sp, color = Warn)
        }

        Step("2. Wake phrase (what you say to call it)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpeechCatalog.WAKE_PHRASES.forEach { p ->
                if (p.id == wakePhrase.id) Button(onClick = {}) { Text(p.label) }
                else OutlinedButton(onClick = { wakePhrase = p }) { Text(p.label) }
            }
        }
        Text("The pet's name and the wake phrase can be different.", fontSize = 12.sp, color = Hint)

        Step("3. Language")
        Text("English (the only language for now).", fontSize = 14.sp)

        Step("4. Permissions")
        Text("No sound or pictures are ever recorded or saved: they are used in memory and thrown away.", fontSize = 12.sp, color = Hint)
        PermissionRow("Microphone: hear its name and what you say", mic) { activity.ask(listOf(Manifest.permission.RECORD_AUDIO)) }
        PermissionRow("Camera: see when you are at your desk, and look when you ask", camera) { activity.ask(listOf(Manifest.permission.CAMERA)) }
        PermissionRow("Notifications: ring timers with the screen off", notify) {
            activity.ask(listOf(Manifest.permission.POST_NOTIFICATIONS))
        }

        Step("5. This phone")
        Text(advice.text, fontSize = 14.sp, color = if (advice.fit == Fit.WEAK || advice.fit == Fit.TOO_WEAK) Warn else Color.Unspecified)
        Text("Suggested brain: ${advice.modelName}", fontSize = 14.sp)

        Step("6. Brain and voice files")
        Text(
            "Brain: " + (brainInstalled?.displayName ?: "not installed yet") + "\n" +
                "Ears (wake phrase and speech-to-text): " + (if (earsInstalled) "installed" else "not installed yet"),
            fontSize = 14.sp,
        )
        Text("The files are big, so you download them on a computer or in the browser and import them. " +
            "The next screen shows the links.", fontSize = 12.sp, color = Hint)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { save(); onOpenModels() }) { Text("Save and import files…") }
            Button(onClick = { save(); onDone() }) { Text("Done") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private val Hint = Color(0xFFB0BEC5)
private val Warn = Color(0xFFFFB74D)

@Composable
private fun Step(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = Color(0xFF4FE3F0), modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onAsk: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (granted) Text("✓ allowed", color = Color(0xFF81C784), fontSize = 14.sp)
        else OutlinedButton(onClick = onAsk) { Text("Allow") }
    }
}
