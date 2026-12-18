package app.xolo.brain

/**
 * Reads the emotion tag at the start of a reply, e.g. `[happy] Hey, you're back!`.
 *
 * Robust against what small models actually write:
 *  - `[happy] Hi`, `**[happy]** Hi`, `[ Happy ]Hi`
 *  - `(happy) Hi`
 *  - `happy. Hi`, `Happy: Hi`, `happy - Hi`, `happy` + new line (seen from Gemma 4 E2B on the S23)
 *  - missing or unknown tag → neutral (an unknown *bare* word is kept as normal text,
 *    so "Hi! I'm Xolo" stays intact)
 *  - everything else in `[square brackets]` later in the text is removed so it is never spoken
 *    (more emotion tags, the AI's notes for the app like `[remember: …]`, an unfinished `[…`).
 */
object EmotionTag {

    data class Parsed(
        val emotion: Emotion,
        /** The text to speak, with all tags removed. */
        val text: String,
        /** False if the tag was missing or not a known emotion (we then use neutral). */
        val tagWasValid: Boolean,
    )

    private const val LEAD = """^[\s*_"'`]*"""
    private val bracketTag = Regex("""$LEAD\[\s*([A-Za-z]+)\s*][\s*_"'`]*""")
    private val parenTag = Regex("""$LEAD\(\s*([A-Za-z]+)\s*\)[\s*_"'`.:!,;—–-]*""")
    private val bareTag = Regex("""$LEAD([A-Za-z]+)[*_]*[ \t]*(?:[.:!,;—–-]+[\s*_]*|\r?\n\s*)""")
    /** Any later `[...]`: emotion tags, the AI's notes for the app (`[remember: …]`), copied notes. */
    private val anyTag = Regex("""\[[^\[\]]{0,400}]""")
    /** While a reply streams in: a note that has started but not closed yet ("… [remember: Sanj"). */
    private val openTag = Regex("""\[[^\]]*$""")
    private val spaces = Regex("""\s{2,}""")

    fun parse(raw: String): Parsed {
        var emotion: Emotion? = null
        var rest = raw

        val bracket = bracketTag.find(raw)
        if (bracket != null) {
            // Brackets mean "this is a tag", so drop it even if the word is unknown.
            emotion = Emotion.fromTag(bracket.groupValues[1])
            rest = raw.substring(bracket.range.last + 1)
        } else {
            val other = parenTag.find(raw) ?: bareTag.find(raw)
            val known = other?.let { Emotion.fromTag(it.groupValues[1]) }
            if (other != null && known != null) {
                emotion = known
                rest = raw.substring(other.range.last + 1)
            }
        }
        val clean = rest.replace(anyTag, " ").replace(openTag, " ").replace(spaces, " ").trim()
        return Parsed(emotion ?: Emotion.NEUTRAL, clean, emotion != null)
    }

    /**
     * While a reply streams in: true once we can tell whether it starts with a tag,
     * so the face can change at the right moment.
     */
    fun isDecided(raw: CharSequence): Boolean {
        val s = raw.trimStart()
        if (s.isEmpty()) return false
        if (s.length > 40) return true
        return when (s[0]) {
            '[' -> s.contains(']')
            '(' -> s.contains(')')
            '*', '_', '"', '\'', '`' -> s.any { it.isLetter() } && s.dropWhile { !it.isLetter() }.any { !it.isLetter() }
            else -> s.any { !it.isLetter() } // the first word is complete
        }
    }
}
