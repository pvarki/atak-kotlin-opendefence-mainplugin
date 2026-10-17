package fi.opendefence.atak.main.core.inbox

/**
 * The Inbox's local settings, `odmain_local_inbox_*`: this device's own, never admin keys, never exported. Their text
 * is untrusted, as a data package can set any preference, so each is read strictly and falls back to the default.
 */
object InboxPrefs {
    /** ENEMY NEAR ME, metres (owner question 5). */
    val RADII = listOf(1_000, 2_000, 5_000)
    const val RADIUS_DEFAULT = 2_000

    /** The No buzz… choices, hours. */
    val QUIET_HOURS = listOf(1, 4, 8)
    private const val HOUR_MS = 60 * 60_000L
    const val QUIET_MAX_MS = 8 * HOUR_MS

    /** One of [RADII], written exactly; anything else is [RADIUS_DEFAULT]. */
    fun radius(text: String?): Int = RADII.firstOrNull { "$it" == text?.trim() } ?: RADIUS_DEFAULT

    /**
     * When No buzz ends, epoch milliseconds, if [text] is a time after [now] and within [QUIET_MAX_MS] of it; otherwise
     * null, and No buzz is off. So it always ends by itself, also after the clock is set back.
     */
    fun quietUntil(
        text: String?,
        now: Long,
    ): Long? =
        text
            ?.trim()
            ?.takeIf { it.length in 1..MAX_DIGITS && it.all { c -> c in '0'..'9' } }
            ?.toLong()
            ?.takeIf { it > now && it - now <= QUIET_MAX_MS }

    /** The end of No buzz for [hours], one of [QUIET_HOURS], from [now]. */
    fun quietFor(
        hours: Int,
        now: Long,
    ): Long {
        require(hours in QUIET_HOURS) { "not a No buzz choice" }
        return now + hours * HOUR_MS
    }

    /** The No buzz choice used last, to highlight; null for none or anything else. */
    fun quietLast(text: String?): Int? = QUIET_HOURS.firstOrNull { "$it" == text?.trim() }

    private const val MAX_DIGITS = 18
}
