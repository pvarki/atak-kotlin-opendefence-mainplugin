package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.normal
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.splitStamp
import fi.opendefence.atak.main.core.symbol.titleCount
import fi.opendefence.atak.main.core.symbol.withCount
import fi.opendefence.atak.main.core.symbol.withoutCount
import java.util.Locale
import kotlin.math.roundToLong

/** How the Inbox shows a report's untrusted text and its numbers. `:app` adds the words, in the user's language. */
object Display {
    const val MAX_TITLE = 24
    private const val ELLIPSIS = "…"
    private const val KM = 1_000.0

    /**
     * A row's title: the mark's [name] without its placing stamp when [NetText] lets it show, else [typeLabel]; then
     * ×[count] for more than one, or the [count] before it where the name shows it so, as an air mark's does (`3× FPV`);
     * ellipsised at [MAX_TITLE]. A name with bidi overrides, control characters, a line separator, stacked marks or 2000
     * characters is refused, so the type shows instead. Never HTML.
     */
    fun title(
        name: String?,
        typeLabel: String,
        count: Int?,
    ): String {
        val rest = name?.let { splitStamp(it).second }
        val before = count?.takeIf { rest != null && titleCount(rest) == it } // shown once, where the name has it
        val shown = NetText.shown(if (before != null) rest?.let(::withoutCount) else rest, MAX_TITLE) ?: typeLabel
        val text =
            when {
                before != null -> withCount(shown, before)
                count != null && count > 1 -> "$shown ×$count"
                else -> shown
            }
        return ellipsised(text, MAX_TITLE)
    }

    /** [text] cut to [max] characters with an ellipsis, never through a character outside the Basic Multilingual Plane. */
    fun ellipsised(
        text: String,
        max: Int,
    ): String {
        require(max >= 2) { "no room for an ellipsis" }
        if (text.length <= max) return text
        val end = if (Character.isHighSurrogate(text[max - 2])) max - 2 else max - 1
        return text.substring(0, end) + ELLIPSIS
    }

    /** Metres as the rows show them: `420 m` to the 10 m, then `1.4 km` (`1,4 km` in Finnish), then whole kilometres. */
    fun distance(
        metres: Double,
        locale: Locale,
    ): String {
        val safe = if (metres.isFinite()) metres.coerceAtLeast(0.0) else 0.0
        val tens = (safe / 10).roundToLong() * 10
        val km = safe / KM
        return when {
            tens < KM -> "$tens m"
            km < 9.95 -> "%.1f km".format(locale, km)
            else -> "${km.roundToLong()} km"
        }
    }

    /** The arrow's angle on screen, degrees clockwise from up: the [bearing] less the map's [rotation], heading-up too. */
    fun arrow(
        bearing: Int,
        rotation: Double,
    ): Double = normal(bearing - rotation)
}
