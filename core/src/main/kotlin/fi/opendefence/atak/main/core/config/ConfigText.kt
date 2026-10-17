package fi.opendefence.atak.main.core.config

/** Shared rules for admin config text: untrusted input, one item per line, fields separated by `|`. */
internal object ConfigText {
    const val MAX_LABEL = 24
    private const val MAX_LINE = 256
    private const val MAX_TEXT = 128 * 1024
    private val ID = Regex("[A-Za-z0-9._-]{1,32}")

    /** The non-blank, trimmed lines. Text over [MAX_TEXT] characters is refused whole and gives no lines. */
    fun lines(text: String?): List<String> =
        text
            ?.takeIf { it.length <= MAX_TEXT }
            .orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

    fun columns(
        line: String,
        count: Int,
    ): List<String>? =
        line
            .takeIf { it.length <= MAX_LINE }
            ?.split('|')
            ?.takeIf { it.size == count }
            ?.map { it.trim() }

    fun isId(text: String): Boolean = ID.matches(text)

    /**
     * A label shown on a button or the map: 1 to [MAX_LABEL] characters, no control or format characters (which would
     * allow bidi tricks), nothing outside the Basic Multilingual Plane (emoji, which ATAK draws as boxes), and no
     * separator. Letters of any script in the plane are fine.
     */
    fun isLabel(text: String): Boolean = isText(text, MAX_LABEL)

    /** A label of 1 to [max] characters, e.g. a family plugin's title in the Inbox. */
    fun isText(
        text: String,
        max: Int,
    ): Boolean = text.length in 1..max && text.none { it == '|' || Character.isISOControl(it) || refused(Character.getType(it)) }

    // A surrogate is half of a character outside the plane.
    private fun refused(type: Int) = type == Character.FORMAT.toInt() || type == Character.SURROGATE.toInt()
}
