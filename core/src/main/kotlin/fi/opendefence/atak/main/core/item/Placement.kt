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

private val STAMPED = Regex("(${DTG.pattern})([- ])(.+)", RegexOption.IGNORE_CASE)

/**
 * A mark's title as a placing stamp (DTG, `DDHHMMZMONYYYY-`, the older `DDHHMMMONYY-`, or another client's) at its
 * start, when it has one, and its name after it: `161605COCT2026-PANSSARI` is `161605COCT2026` and `PANSSARI`. A title
 * without a stamp, or with nothing after it, is all name. ODMain names the marks it places without one; received
 * titles may carry one. [loose] also takes a stamp in any case, or one a space follows, as a timeline's mark leaves
 * off: `161605coct2026 PANSSARI`.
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
