package fi.opendefence.atak.main.core.inbox

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The Inbox's local settings, `odmain_local_inbox_*`: this device's own, never admin keys, never exported. Their text
 * is untrusted, as a data package can set any preference, so each is read strictly and falls back to the default.
 */
object InboxPrefs {
    /**
     * ENEMY NEAR ME, metres (owner question 5): two choices, or any value typed from 1 to 50 km. Never under 1 km, as
     * [Band.CLOSE] already holds everything under 500 m.
     */
    val RADII = listOf(1_000, 10_000)
    const val RADIUS_DEFAULT = 1_000
    private const val RADIUS_MIN = 1_000
    private const val RADIUS_MAX = 50_000
    private const val KM = 1_000
    private val TYPED = Regex("""[0-9]{1,2}([.,][0-9]{1,3})?""")

    /** The No buzz… choices, hours. */
    val QUIET_HOURS = listOf(1, 4, 8)
    private const val HOUR_MS = 60 * 60_000L
    const val QUIET_MAX_MS = 8 * HOUR_MS

    /** Metres from [RADIUS_MIN] to [RADIUS_MAX], written exactly; anything else is [RADIUS_DEFAULT]. */
    fun radius(text: String?): Int {
        val trimmed = text?.trim()
        return trimmed?.toIntOrNull()?.takeIf { it in RADIUS_MIN..RADIUS_MAX && "$it" == trimmed } ?: RADIUS_DEFAULT
    }

    /** Kilometres as typed, `2.5` or `2,5`, as metres; null when unreadable or outside [RADIUS_MIN]..[RADIUS_MAX]. */
    fun typed(text: String): Int? =
        text
            .trim()
            .takeIf(TYPED::matches)
            ?.let { (it.replace(',', '.').toDouble() * KM).roundToInt() }
            ?.takeIf { it in RADIUS_MIN..RADIUS_MAX }

    /** [metres] in kilometres, to the metre: `2.5` (`2,5` in Finnish), as [typed] reads it back. */
    fun km(
        metres: Int,
        locale: Locale,
    ): String = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 3 }.format(metres.toDouble() / KM)

    /** ENEMY NEAR ME as the menu and the Inbox tell it: `2.5 km` (`2,5 km` in Finnish). */
    fun told(
        metres: Int,
        locale: Locale,
    ): String = "${km(metres, locale)} km"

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
