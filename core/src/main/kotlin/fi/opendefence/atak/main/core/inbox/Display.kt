package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.fire.normal
import fi.opendefence.atak.main.core.item.splitStamp
import java.util.Locale
import kotlin.math.roundToLong

/** How the Inbox shows a report's untrusted text and its numbers. `:app` adds the words, in the user's language. */
object Display {
    const val MAX_TITLE = 24
    private const val ELLIPSIS = "…"
    private const val KM = 1_000.0

    /**
     * A row's title: the mark's [name] without its placing stamp when that is a label, else [typeLabel]; then ×[count]
     * for more than one; ellipsised at [MAX_TITLE]. A name with bidi overrides, control characters or 2000 characters
     * is not a label, so the type shows instead. Never HTML.
     */
    fun title(
        name: String?,
        typeLabel: String,
        count: Int?,
    ): String {
        val shown = name?.let { splitStamp(it).second }?.takeIf(ConfigText::isLabel) ?: typeLabel
        return ellipsised(if (count != null && count > 1) "$shown ×$count" else shown, MAX_TITLE)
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
