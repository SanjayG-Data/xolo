package app.xolo.brain

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What Xolo remembers, added to every message (kept short: it costs context). */
data class MemoryContext(
    /** 0 = you are here now; null = unknown (camera off or never seen). */
    val minutesSinceSeen: Int? = null,
    /** The "about you" profile and your routine (Phase 5c); empty until Xolo has learned some. */
    val about: String = "",
    /** Things Xolo remembers about you (you asked, or it noticed), newest first. */
    val facts: List<String> = emptyList(),
    /** One-line summaries of the last few conversations, newest first. */
    val recentChats: List<String> = emptyList(),
    /** A fact saved just now from this very message. */
    val justSaved: String? = null,
    /** You asked to remember something, but the privacy switch is on, so nothing was saved. */
    val couldNotSave: Boolean = false,
    /** The privacy switch is on: nothing can be saved now (so the AI must not promise to remember). */
    val privacyOn: Boolean = false,
    /** Is the camera watching right now (on, allowed, not paused)? */
    val cameraOn: Boolean = true,
    /** Why Xolo can't look with its camera right now (privacy, camera off…), or null if it can. */
    val cantLook: String? = null,
    /** The end of the conversation just before this one (it was full), so the topic carries on. */
    val justBefore: String? = null,
    /** Pieces of your imported notes that match this message. */
    val notes: List<String> = emptyList(),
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
        /** What a skill just did (timer set, game move...), for the reply. */
        skillNote: String? = null,
        now: LocalDateTime = LocalDateTime.now(),
    ): String {
        val owner = PetProfile.OWNER_NAME
        val date = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH))
        val seen = when (val m = memory.minutesSinceSeen) {
            null -> "unknown"
            0 -> "$owner is in front of you now"
            else -> "$m"
        }.let { if (memory.cameraOn) it else "unknown (your camera is off right now, so you can't see $owner)" }
        return buildString {
            append("(Your clock: $date, ${timeOfDay(now.hour)}. ")
            append("Minutes since you last saw $owner: $seen. ")
            append("Your current mood: ${snapshot.emotion.tag}. ")
            append("About $owner: ${memory.about.ifBlank { "nothing learned yet" }}.")
            if (memory.facts.isNotEmpty()) {
                append(" Things you remember about $owner: ")
                append(memory.facts.joinToString("; "))
                append(".")
            }
            if (memory.recentChats.isNotEmpty()) {
                append(" Earlier conversations: ")
                append(memory.recentChats.joinToString("; "))
                append(".")
            }
            memory.cantLook?.let { append(" You can't look with your camera right now ($it), so don't write [look]: say so if asked.") }
            memory.justBefore?.let {
                append(" This conversation carries on from your last words, so stay on the same topic: ")
                append(it.replace("(", " ").replace(")", " "))
            }
            if (memory.notes.isNotEmpty()) {
                append(" Maybe useful, ")
                append(memory.notes.joinToString("; "))
                append(".")
            }
            memory.justSaved?.let { append(" You just saved this to your memory: '$it'. Say you will remember it (no memory note needed).") }
            if (memory.couldNotSave) {
                append(" $owner asked you to remember something, but your privacy switch is on, so you could NOT save it. Say so.")
            } else if (memory.privacyOn) {
                append(" Your privacy switch is on: you can't save anything right now, so write no memory note and don't promise to remember.")
            }
            append(")\n")
            skillNote?.let { append(it).append("\n") }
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
