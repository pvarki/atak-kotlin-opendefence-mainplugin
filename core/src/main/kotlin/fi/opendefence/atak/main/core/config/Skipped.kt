package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Identity

/** The admin config lines a parse skipped: the [malformed] ones, and those [overCap], past the list's cap. */
data class Skipped(
    val malformed: Int,
    val overCap: Int,
) {
    companion object {
        /** What [Orbat.parse] skipped in [text]: every line after the one that gave the last unit the cap allows. */
        fun orbat(text: String?): Skipped {
            val lines = ConfigText.lines(text)
            val all = units(lines, lines.size)
            if (all < Orbat.MAX_UNITS) return Skipped(lines.size - all, 0)
            // The fewest first lines that give the cap: the parse stopped after them. More lines never give fewer units.
            var low = Orbat.MAX_UNITS
            var high = lines.size
            while (low < high) {
                val mid = (low + high) / 2
                if (units(lines, mid) < Orbat.MAX_UNITS) low = mid + 1 else high = mid
            }
            return Skipped(low - Orbat.MAX_UNITS, lines.size - low)
        }

        /** What [Palette.parse] skipped in [text] for [identity]: the good entries past [Palette.MAX_ENTRIES]. */
        fun palette(
            text: String?,
            identity: Identity,
        ): Skipped {
            val lines = ConfigText.lines(text)
            val good = lines.count { Palette.parse(it, identity, NONE).entries.isNotEmpty() }
            return Skipped(lines.size - good, (good - Palette.MAX_ENTRIES).coerceAtLeast(0))
        }

        private val NONE = Palette(emptyList())

        // How many units the first [count] lines give.
        private fun units(
            lines: List<String>,
            count: Int,
        ) = Orbat.parse(lines.take(count).joinToString("\n")).units.size
    }
}
