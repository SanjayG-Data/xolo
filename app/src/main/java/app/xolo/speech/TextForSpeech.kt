package app.xolo.speech

/**
 * Prepares text for the voice. The pronunciation dictionary only knows words, and
 * sherpa-onnx silently skips anything it doesn't know, so numbers, times and symbols
 * are turned into words here, and markdown/emojis are removed.
 */
object TextForSpeech {

    private val ones = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val ordinalFix = mapOf(
        "one" to "first", "two" to "second", "three" to "third", "five" to "fifth",
        "eight" to "eighth", "nine" to "ninth", "twelve" to "twelfth",
    )

    fun numberToWords(n: Long): String {
        if (n < 0) return "minus " + numberToWords(-n)
        if (n < 20) return ones[n.toInt()]
        if (n < 100) return tens[(n / 10).toInt()] + if (n % 10 != 0L) " " + ones[(n % 10).toInt()] else ""
        if (n < 1000) return ones[(n / 100).toInt()] + " hundred" + if (n % 100 != 0L) " " + numberToWords(n % 100) else ""
        val scales = listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1_000L to "thousand")
        for ((value, name) in scales) {
            if (n >= value) {
                return numberToWords(n / value) + " " + name + if (n % value != 0L) " " + numberToWords(n % value) else ""
            }
        }
        return n.toString()
    }

    fun ordinal(n: Long): String {
        val words = numberToWords(n).split(" ").toMutableList()
        val last = words.last()
        words[words.size - 1] = ordinalFix[last] ?: when {
            last.endsWith("y") -> last.dropLast(1) + "ieth"
            else -> last + "th"
        }
        return words.joinToString(" ")
    }

    private fun time(h: Int, m: Int): String = when {
        m == 0 -> numberToWords(h.toLong()) + " o'clock"
        m < 10 -> numberToWords(h.toLong()) + " oh " + numberToWords(m.toLong())
        else -> numberToWords(h.toLong()) + " " + numberToWords(m.toLong())
    }

    private val markdown = Regex("""[*_#`~>|]+""")
    private val emoji = Regex("""[\x{1F000}-\x{1FAFF}\x{2600}-\x{27BF}\x{FE0F}\x{200D}]""")
    private val timeRe = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val ordinalRe = Regex("""\b(\d+)(st|nd|rd|th)\b""", RegexOption.IGNORE_CASE)
    private val decimalRe = Regex("""\b(\d+)\.(\d+)\b""")
    private val intRe = Regex("""\b\d{1,12}\b""")
    private val commaNumberRe = Regex("""\b(\d{1,3}(?:,\d{3})+)\b""")
    private val spaces = Regex("""\s+""")

    fun prepare(input: String): String {
        var s = input
        s = s.replace(markdown, " ").replace(emoji, " ")
        s = s.replace("&", " and ").replace("%", " percent").replace("°C", " degrees")
            .replace("°", " degrees").replace("+", " plus ").replace("=", " equals ")
            .replace("@", " at ").replace("$", " dollars ").replace("€", " euros ")
        s = s.replace(commaNumberRe) { it.value.replace(",", "") }
        s = s.replace(timeRe) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            if (h <= 24 && min < 60) time(h, min) else m.value.replace(":", " ")
        }
        s = s.replace(ordinalRe) { m -> m.groupValues[1].takeIf { it.length <= 15 }?.toLongOrNull()?.let(::ordinal) ?: digits(m.groupValues[1]) }
        s = s.replace(decimalRe) { m ->
            whole(m.groupValues[1]) + " point " +
                m.groupValues[2].map { ones[it - '0'] }.joinToString(" ")
        }
        s = s.replace(intRe) { whole(it.value) }
        return s.replace(spaces, " ").trim()
    }

    /** A whole number in words; a huge one (more than 15 digits) is read digit by digit instead of crashing. */
    private fun whole(number: String): String =
        number.takeIf { it.length <= 15 }?.toLongOrNull()?.let(::numberToWords) ?: digits(number)

    private fun digits(number: String) = number.filter { it.isDigit() }.map { ones[it - '0'] }.joinToString(" ")
}

/**
 * Cuts streamed reply text into sentences, so the first sentence can be spoken while
 * the rest is still being generated.
 */
class SentenceSplitter(private val minLength: Int = 12) {
    private var consumed = 0

    /** Give the whole reply text so far; returns sentences that are now complete. */
    fun feed(textSoFar: String): List<String> {
        val out = mutableListOf<String>()
        var i = consumed
        while (i < textSoFar.length) {
            val c = textSoFar[i]
            val isEnd = c == '.' || c == '!' || c == '?' || c == '…' || c == '\n'
            // Only cut when the next character proves the sentence is over (space or new line).
            if (isEnd && i + 1 < textSoFar.length && textSoFar[i + 1].isWhitespace()) {
                val sentence = textSoFar.substring(consumed, i + 1).trim()
                if (sentence.length >= minLength) {
                    out += sentence
                    consumed = i + 1
                }
            }
            i++
        }
        return out
    }

    /** Whatever is left when the reply is complete. */
    fun finish(textSoFar: String): String? {
        val rest = if (consumed < textSoFar.length) textSoFar.substring(consumed).trim() else ""
        consumed = textSoFar.length
        return rest.ifEmpty { null }
    }
}
