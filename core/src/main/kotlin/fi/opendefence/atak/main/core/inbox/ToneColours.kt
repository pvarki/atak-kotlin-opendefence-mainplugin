package fi.opendefence.atak.main.core.inbox

/**
 * The colours of the Inbox's tones, and the one calculation that makes their tints, in one place. A source only says which
 * tone a row has ([Tone]); these are ODMain's own, iOS system colours as the family look has them, mostly dark-mode ones
 * ([MUTED_ON_TINT] is systemGray2), and the same as Know's Watch draws its rows in. The row's fill is `:app`'s: a tint is
 * blended over the fill passed in, so the two cannot drift. `:app` reads these and holds no colour of a tone itself.
 */
object ToneColours {
    /**
     * The muted text colour of a row with a tone, iOS systemGray2. `:app`'s muted text colour holds 4.3 to 1 on the row's
     * fill and only 3.2 to 3.7 on a tint, under the 4.5 to 1 a line needs; this holds 4.7 to 1 on the amber tint, the least,
     * and more on the others (`ToneColoursTest`).
     */
    const val MUTED_ON_TINT = 0xFFAEAEB2.toInt()

    const val RED = 0xFFFF453A.toInt()
    const val AMBER = 0xFFFFCC00.toInt()
    const val BLUE = 0xFF0A84FF.toInt()
    const val GREEN = 0xFF30D158.toInt()

    private const val URGENT_SHARE = 14
    private const val SHARE = 12
    private const val PERCENT = 100
    private const val BYTE = 0xFF
    private const val OPAQUE = 0xFF000000.toInt()
    private val SHIFTS = intArrayOf(16, 8, 0)

    /** The stripe colour of [tone]: red for urgent, amber for missing, blue for change and green for done; null for [Tone.NONE]. */
    fun stripe(tone: Tone): Int? =
        when (tone) {
            Tone.NONE -> null
            Tone.URGENT -> RED
            Tone.MISSING -> AMBER
            Tone.CHANGE -> BLUE
            Tone.DONE -> GREEN
        }

    /**
     * The fill of a row in [tone]: its [stripe] colour over [surface], the row's fill with no tone, as one opaque colour, so a
     * tinted row never lets the sheet show through. 14 percent for red and 12 for the rest; null for [Tone.NONE].
     */
    fun tint(
        tone: Tone,
        surface: Int,
    ): Int? = stripe(tone)?.let { blend(surface, it, if (tone == Tone.URGENT) URGENT_SHARE else SHARE) }

    /**
     * [top] laid over [base] at [percent] (0 to 100, anything else is cut to that), each of red, green and blue rounded to
     * the nearest step, and opaque whatever the alpha of the two was.
     */
    internal fun blend(
        base: Int,
        top: Int,
        percent: Int,
    ): Int {
        val share = percent.coerceIn(0, PERCENT)
        var out = OPAQUE
        for (shift in SHIFTS) {
            val below = (base ushr shift) and BYTE
            val above = (top ushr shift) and BYTE
            out = out or ((((below * (PERCENT - share)) + (above * share) + PERCENT / 2) / PERCENT) shl shift)
        }
        return out
    }
}
