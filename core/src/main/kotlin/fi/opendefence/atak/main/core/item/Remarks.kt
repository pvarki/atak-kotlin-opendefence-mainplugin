package fi.opendefence.atak.main.core.item

/**
 * A mark's description, sent as standard CoT `<remarks>`: typed, dictated or pasted here, or received from anyone. It is
 * text only, escaped as text on the wire, never logged, and shown with no links. The remarks of a mark ODMain places
 * start with its placing DTG on a line of its own ([sent]); the user writes and edits only the text after it.
 */
object Remarks {
    /** The most characters a description holds. */
    const val MAX = 500

    /** The counter shows in the last this many characters. */
    const val COUNTER = 100

    /**
     * [text] without control and format characters (bidi controls, zero-width ones and tag characters included) or half
     * characters, newlines kept and other line breaks made newlines, cut at [MAX] characters, never inside a character.
     */
    fun clean(text: String): String = strip(text, MAX)

    /** What goes on the wire for [text]: [clean], without leading or trailing blanks, or null when nothing is left. */
    fun value(text: String?): String? = text?.let(::clean)?.trim()?.ifEmpty { null }

    /**
     * A mark's remarks: its placing [dtg] first, then the user's [text] ([value]) on the next line when there is any;
     * [text] alone when the DTG is not known (null or empty), and empty when neither is.
     */
    fun sent(
        dtg: String?,
        text: String?,
    ): String = listOfNotNull(dtg?.ifEmpty { null }, value(text)).joinToString("\n")

    /**
     * Received [remarks] as what [sent] put together: the placing DTG, when the first line is one and nothing else, and
     * the user's text after it ([value]). Remarks that do not start with a DTG, ATAK's own or another client's, are all
     * text.
     */
    fun split(remarks: String?): Pair<String?, String?> {
        val first = remarks.orEmpty().substringBefore('\n').trim()
        return if (DTG.matches(first)) first to value(remarks.orEmpty().substringAfter('\n', "")) else null to value(remarks)
    }

    /** Whether [clean] cut [text] for length: a paste over the cap, and the counter turns amber. */
    fun cut(text: String): Boolean = strip(text, MAX + 1).length > MAX

    /** The characters left once [length] is in the last [COUNTER]; otherwise null, and no counter shows. */
    fun left(length: Int): Int? = (MAX - length).takeIf { it < COUNTER }?.coerceAtLeast(0)

    /** Its first line with text, for the popup's one-line row; empty for none. */
    fun firstLine(text: String?): String =
        value(text)
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            .orEmpty()

    /**
     * [remarks] on one line, for the card that cuts it with …: the placing DTG, if any, then two spaces and the
     * description's lines with text, joined by a space ([split]); empty for none.
     */
    fun oneLine(remarks: String?): String {
        val (dtg, text) = split(remarks)
        val words =
            text
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.joinToString(" ")
        return listOfNotNull(dtg, words).joinToString("  ")
    }

    // [clean], cut at [limit] characters: it stops before a character that does not fit whole.
    private fun strip(
        text: String,
        limit: Int,
    ): String {
        val out = StringBuilder(minOf(text.length, limit))
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val pair = c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
            val kept =
                when {
                    pair && Character.getType(text.codePointAt(i)) == FORMAT -> ""

                    // tag characters, invisible beams
                    pair -> text.substring(i, i + 2)

                    c == '\n' || c == LINE || c == PARAGRAPH -> "\n"

                    hidden(c) -> ""

                    else -> c.toString()
                }
            if (out.length + kept.length > limit) break
            out.append(kept)
            i += if (pair) 2 else 1
        }
        return out.toString()
    }

    // Control (C0 and C1, newline apart), format and unpaired surrogate characters.
    private fun hidden(c: Char): Boolean = Character.isISOControl(c) || Character.getType(c) == FORMAT || c.isSurrogate()

    private const val FORMAT = Character.FORMAT.toInt()

    private const val LINE = '\u2028'
    private const val PARAGRAPH = '\u2029'
}
