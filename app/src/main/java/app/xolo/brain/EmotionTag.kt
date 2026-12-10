package app.xolo.brain

/**
 * Reads the emotion tag at the start of a reply, e.g. `[happy] Hey, you're back!`.
 * Robust against: missing tag, unknown tag, odd spacing/case, markdown around the tag,
 * and extra tags later in the text (they are removed so they are never spoken).
 */
object EmotionTag {

    data class Parsed(
        val emotion: Emotion,
        /** The text to speak, with all tags removed. */
        val text: String,
        /** False if the tag was missing or not a known emotion (we then use neutral). */
        val tagWasValid: Boolean,
    )

    private val leadingTag = Regex("""^[\s*_"'`]*\[\s*([A-Za-z]+)\s*][\s*_"'`]*""")
    private val anyTag = Regex("""\[\s*[A-Za-z]+\s*]""")
    private val spaces = Regex("""\s{2,}""")

    fun parse(raw: String): Parsed {
        val match = leadingTag.find(raw)
        val emotion = match?.let { Emotion.fromTag(it.groupValues[1]) }
        val rest = if (match != null) raw.substring(match.range.last + 1) else raw
        val clean = rest.replace(anyTag, " ").replace(spaces, " ").trim()
        return Parsed(emotion ?: Emotion.NEUTRAL, clean, emotion != null)
    }
}
