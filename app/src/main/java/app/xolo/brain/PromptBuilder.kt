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

/** What Xolo remembers, added to every message (kept short: it costs context). */
data class MemoryContext(
    /** 0 = you are here now; null = unknown (camera off or never seen). */
    val minutesSinceSeen: Int? = null,
    /** The "about you" profile (Phase 5c); empty until then. */
    val about: String = "",
    /** Things you asked Xolo to remember, newest first. */
    val facts: List<String> = emptyList(),
    /** One-line summaries of the last few conversations, newest first. */
    val recentChats: List<String> = emptyList(),
    /** A fact saved just now from this very message. */
    val justSaved: String? = null,
)

/**
 * Builds what the model sees: the editable system prompt (personality) plus a short
 * context line with every message (time, mood, and what Xolo remembers).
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
        memory: MemoryContext = MemoryContext(),
        now: LocalDateTime = LocalDateTime.now(),
    ): String {
        val owner = PetProfile.OWNER_NAME
        val date = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH))
        val seen = when (val m = memory.minutesSinceSeen) {
            null -> "unknown"
            0 -> "$owner is in front of you now"
            else -> "$m"
        }
        return buildString {
            append("(Your clock: $date, ${timeOfDay(now.hour)}. ")
            append("Minutes since you last saw $owner: $seen. ")
            append("Your current mood: ${snapshot.emotion.tag}. ")
            append("About $owner: ${memory.about.ifBlank { "nothing learned yet" }}.")
            if (memory.facts.isNotEmpty()) {
                append(" Things $owner asked you to remember: ")
                append(memory.facts.joinToString("; "))
                append(".")
            }
            if (memory.recentChats.isNotEmpty()) {
                append(" Earlier conversations: ")
                append(memory.recentChats.joinToString("; "))
                append(".")
            }
            memory.justSaved?.let { append(" You just saved this to your memory: '$it'. Say you will remember it.") }
            append(")\n")
            append("$owner says${if (spoken) " (by voice)" else ""}: $text")
        }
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
