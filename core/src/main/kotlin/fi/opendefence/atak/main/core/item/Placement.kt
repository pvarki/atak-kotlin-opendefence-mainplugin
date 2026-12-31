package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.config.ConfigText
import java.util.Locale

/**
 * How fast a mark moves, from the length of the swipe that placed it: each band is one step longer. [kmh] is the
 * speed sent in CoT `track`, inside the band.
 */
enum class Speed(
    val kmh: Int,
    val airborne: Boolean,
) {
    STATIONARY(0, false),
    SLOW(3, false),
    RUNNING(10, false),
    DRIVING_SLOW(20, false),
    DRIVING(45, false),
    DRIVING_FAST(80, false),
    AIR_STATIONARY(0, true),
    AIR_SLOW(30, true),
    QUICK(75, true),
    FAST(150, true),
    FASTMOVER(400, true),
    ;

    val moving: Boolean get() = kmh > 0

    companion object {
        /** The bands for ground or air, slowest first. */
        fun scale(airborne: Boolean): List<Speed> = entries.filter { it.airborne == airborne }

        /** The band for a swipe [length] long, when each band is [step] long; both in the same unit, e.g. dp. */
        fun forSwipe(
            length: Float,
            step: Float,
            airborne: Boolean,
        ): Speed {
            val bands = scale(airborne)
            return bands[(length / step).toInt().coerceIn(0, bands.lastIndex)]
        }
    }
}

/**
 * The date-time group of a mark ODMain places, `DDHHMMMONYY`, e.g. `161605OCT26`: when it was placed, in the military
 * style. Its remarks start with it ([Remarks.sent]). [month] is 1 to 12.
 */
fun dtgOf(
    year: Int,
    month: Int,
    day: Int,
    hour: Int,
    minute: Int,
): String {
    require(month in 1..12 && day in 1..31 && hour in 0..23 && minute in 0..59 && year >= 0) { "not a date and time" }
    return "%02d%02d%02d%s%02d".format(Locale.ROOT, day, hour, minute, MONTHS[month - 1], year % 100)
}

private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

/**
 * A date-time group as ODMain reads one: `DDHHMMZMONYYYY`, the older `DDHHMMMONYY`, and another client's, with a zone
 * letter (not J) and either year. Both inner groups stay non-capturing: [STAMPED] counts its own.
 */
internal val DTG = Regex("[0-9]{6}[A-IK-Z]?(?:${MONTHS.joinToString("|")})(?:[0-9]{4}|[0-9]{2})")
private val STAMPED = Regex("(${DTG.pattern})([- ])(.+)", RegexOption.IGNORE_CASE)

/**
 * A mark's title as a placing stamp (DTG, `DDHHMMZMONYYYY-`, the older `DDHHMMMONYY-`, or another client's) at its
 * start, when it has one, and its name after it: `161605COCT2026-PANSSARI` is `161605COCT2026` and `PANSSARI`. A title
 * without a stamp, or with nothing after it, is all name. ODMain names the marks it places without one; received titles may carry one. [loose] also takes a stamp
 * in any case, or one a space follows, as a timeline's mark leaves off: `161605coct2026 PANSSARI`.
 */
fun splitStamp(
    title: String,
    loose: Boolean = false,
): Pair<String?, String> {
    val (stamp, after, name) = STAMPED.matchEntire(title)?.destructured ?: return null to title
    val strict = after == "-" && stamp == stamp.uppercase(Locale.ROOT)
    return if (loose || strict) stamp to name else null to title
}

/** A mark's [title] as the card and Send to… show it: its name after the stamp, or ◆ when it has none. */
fun titleOf(title: String?): String = title?.let { splitStamp(it).second }?.takeIf { it.isNotBlank() } ?: UNNAMED

private const val UNNAMED = "◆"

/** A name the user gives a mark: up to 24 characters, none of them control or format characters. */
fun isMarkName(text: String): Boolean = ConfigText.isLabel(text)
