package fi.opendefence.atak.main.core.config

/**
 * A byte scan of an untrusted answer before Android's org.json reads it. org.json recurses once per level, and ODMain's
 * worker catches no Error, so a deeply nested answer would end ATAK's process with a StackOverflowError. org.json is
 * also lenient: comments, single quotes and unquoted words could hide a bracket or a quote from a plain scan. So,
 * outside strings, the scan refuses any byte that is not strict JSON's, and a quote anywhere but where a key or a value
 * starts. What passes, org.json reads with the strings and levels the scan saw, never deeper than counted.
 */
object JsonDepth {
    /** The deepest answer read: TAK's feed and profile answers nest at most 5 levels. */
    const val MAX = 16

    /** [bytes] as text for org.json, or null: none, deeper than [MAX] ([within]), or not UTF-8. */
    fun text(bytes: ByteArray?): String? = bytes?.takeIf(::within)?.let(Capped::utf8)

    /** Whether org.json reads [bytes] at most [MAX] levels deep, as above. */
    fun within(bytes: ByteArray): Boolean {
        var depth = 0
        var string = false
        var escaped = false
        var last = ' ' // the last byte outside strings that is not a space
        for (b in bytes) {
            val c = (b.toInt() and BYTE).toChar()
            if (string) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> string = false
                }
                if (!string) last = c
                continue
            }
            when (c) {
                ' ', '\t', '\n', '\r' -> continue
                '"' -> if (last in OPENS) string = true else return false
                '[', '{' -> if (++depth > MAX) return false
                ']', '}' -> if (--depth < 0) return false
                else -> if (c !in TOKENS) return false
            }
            last = c
        }
        return true
    }

    private const val BYTE = 0xFF

    // Where a key or a value starts: a quote anywhere else is inside a word, and org.json would read it as text.
    private const val OPENS = "[{,:"

    // Strict JSON's tokens besides strings and brackets: numbers, true, false and null.
    private const val TOKENS = ",:0123456789+-.eEtrufalsn"
}
