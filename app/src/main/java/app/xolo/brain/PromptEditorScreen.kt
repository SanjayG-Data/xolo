package app.xolo.brain

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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

/** Edit Xolo's personality (the system prompt file). */
@Composable
fun PromptEditorScreen(prompts: PromptBuilder, chat: ChatController, onBack: () -> Unit) {
    var text by remember { mutableStateOf(prompts.rawPrompt()) }
    var note by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0E11)).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Personality", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Back") }
        }
        Text(
            "This is what Xolo is told about itself before every conversation. " +
                "{{PET_NAME}} and {{OWNER_NAME}} are filled in automatically. " +
                "Keep the line about emotion tags, or the face can't show feelings.",
            fontSize = 13.sp,
            color = Color(0xFFB0BEC5),
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; note = "" },
            modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                prompts.save(text)
                chat.resetConversation()
                note = "Saved. Xolo uses it from the next message."
            }) { Text("Save") }
            OutlinedButton(onClick = {
                prompts.resetToDefault()
                text = prompts.rawPrompt()
                chat.resetConversation()
                note = "Back to the original personality."
            }) { Text("Reset to default") }
        }
        if (note.isNotEmpty()) Text(note, color = Color(0xFF7CE38B), fontSize = 13.sp)
    }
}
