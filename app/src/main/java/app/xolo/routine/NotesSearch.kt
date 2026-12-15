package app.xolo.routine

import kotlin.math.ln

/**
 * Imported notes: split into pieces when imported, and searched with simple word matching
 * when you talk (light and fast; no AI). Only the best one or two pieces go into the prompt.
 */
object NotesSearch {
    const val PIECE_CHARS = 600

    /** Splits a note into pieces of about [PIECE_CHARS], on paragraph and line breaks where possible. */
    fun split(text: String, max: Int = PIECE_CHARS): List<String> {
        val clean = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (clean.isEmpty()) return emptyList()
        val paragraphs = clean.split(Regex("""\n\s*\n|\n(?=\s*(?:#|[-*•]\s|\d+[.)]\s))""")).map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        val cur = StringBuilder()
        fun flush() { if (cur.isNotBlank()) out += cur.toString().trim(); cur.clear() }
        for (p in paragraphs) {
            if (p.length > max) {
                flush()
                // A very long paragraph: cut at sentence ends, else hard.
                var rest = p
                while (rest.length > max) {
                    var cut = rest.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'), max - 1).takeIf { it > max / 3 } ?: (max - 1)
                    if (Character.isHighSurrogate(rest[cut])) cut-- // never cut an emoji in half
                    out += rest.substring(0, cut + 1).trim()
                    rest = rest.substring(cut + 1).trim()
                }
                if (rest.isNotEmpty()) cur.append(rest)
                continue
            }
            if (cur.length + p.length + 2 > max) flush()
            if (cur.isNotEmpty()) cur.append("\n\n")
            cur.append(p)
        }
        flush()
        return out
    }

    private val stop = setOf(
        "the", "a", "an", "and", "or", "but", "is", "are", "was", "were", "be", "to", "of", "in", "on", "at", "for",
        "with", "my", "me", "i", "you", "your", "it", "this", "that", "what", "when", "where", "who", "how", "do",
        "does", "did", "can", "could", "would", "should", "will", "have", "has", "had", "about", "tell", "please",
        "xolo", "nova", "hi", "hey", "there", "from", "so", "just", "any", "some", "know", "remember", "today",
    )

    fun words(text: String): List<String> =
        text.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 1 && it !in stop }.map(::stem)

    /** "meetings" → "meeting", "exams" → "exam" (just enough for matching). */
    private fun stem(w: String) = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }

    /**
     * The pieces that best match [query], best first (at most [limit], together at most [maxChars]).
     * A piece needs at least one shared word, weighted by how rare the word is across all pieces.
     */
    fun <T> search(
        query: String, pieces: List<T>, text: (T) -> String, limit: Int = 2, maxChars: Int = 900,
        /** The words of each piece, worked out once when the notes are loaded (optional, saves time). */
        wordSets: List<Set<String>>? = null,
    ): List<T> {
        val q = words(query).toSet()
        if (q.isEmpty() || pieces.isEmpty()) return emptyList()
        val docs = wordSets?.takeIf { it.size == pieces.size } ?: pieces.map { words(text(it)).toSet() }
        val df = HashMap<String, Int>()
        docs.forEach { d -> d.forEach { w -> if (w in q) df[w] = (df[w] ?: 0) + 1 } }
        val n = pieces.size.toDouble()
        val scored = pieces.indices.mapNotNull { i ->
            val shared = q.filter { it in docs[i] }
            if (shared.isEmpty()) return@mapNotNull null
            val score = shared.sumOf { ln(1 + n / df.getValue(it)) }
            // One common word alone (in most pieces) isn't a real match.
            if (shared.size == 1 && df.getValue(shared[0]) > maxOf(2.0, n / 2)) return@mapNotNull null
            i to score
        }.sortedByDescending { it.second }
        val out = ArrayList<T>()
        var chars = 0
        for ((i, _) in scored) {
            val len = text(pieces[i]).length
            if (out.size >= limit || (out.isNotEmpty() && chars + len > maxChars)) break
            out += pieces[i]; chars += len
        }
        return out
    }
}
