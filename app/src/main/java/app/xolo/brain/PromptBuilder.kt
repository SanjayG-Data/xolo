package app.xolo.brain

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Names used in the prompt. Phase 6 adds a setup wizard to change them. */
object PetProfile {
    const val PET_NAME = "Xolo"
    const val OWNER_NAME = "Sanjay"
}

/**
 * Builds what the model sees: the editable system prompt (personality) plus a short
 * context line with every message (time, mood, and later: what Xolo remembers).
 */
class PromptBuilder(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "system_prompt.txt")

    /** The shipped default, from app/src/main/assets/system_prompt.txt. */
    fun defaultPrompt(): String =
        appContext.assets.open("system_prompt.txt").bufferedReader().use { it.readText() }.trim()

    /** The personality text as the user edited it (with {{PET_NAME}} placeholders). */
    fun rawPrompt(): String = if (file.exists()) file.readText() else defaultPrompt()

    fun isCustomized() = file.exists()

    fun save(text: String) = file.writeText(text.trim())

    fun resetToDefault() {
        file.delete()
    }

    fun systemPrompt(): String = rawPrompt()
        .replace("{{PET_NAME}}", PetProfile.PET_NAME)
        .replace("{{OWNER_NAME}}", PetProfile.OWNER_NAME)

    fun userTurn(
        text: String,
        snapshot: PetSnapshot,
        spoken: Boolean = false,
        now: LocalDateTime = LocalDateTime.now(),
    ): String {
        val owner = PetProfile.OWNER_NAME
        val date = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH))
        return "(Your clock: $date, ${timeOfDay(now.hour)}. " +
            "Minutes since you last saw $owner: unknown. " +
            "Your current mood: ${snapshot.emotion.tag}. " +
            "About $owner: nothing learned yet.)\n" +
            "$owner says${if (spoken) " (by voice)" else ""}: $text"
    }

    companion object {
        fun timeOfDay(hour: Int) = when (hour) {
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..21 -> "evening"
            else -> "night"
        }
    }
}
