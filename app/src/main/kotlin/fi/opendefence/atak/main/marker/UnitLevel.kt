package fi.opendefence.atak.main.marker

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * One level of the ORBAT as every unit list shows it, like an iOS list: the way back up, the unit you are in as the
 * card on top, and the units directly under it, indented. One tap rule everywhere: a row with › goes into its unit,
 * the whole row and not only the chevron; a row without one chooses it; the card on top chooses the unit you are in.
 */
internal class UnitLevel(
    private val context: Context,
    private val look: Look,
) {
    /**
     * Adds [level] of [orbat] to [body]; null is the top, when several units are there.
     * - [open] goes to a level; [choose] is a tap on the card on top or on a row without ›; [goesIn] says which rows
     *   have ›.
     * - [selected] outlines a unit, [detail] is its muted note, and a unit not [enabled] is greyed out.
     * - [extra] is a row of the caller's, after the unit with that id, or after the last row for null.
     * - [home] is a way out above the top.
     */
    fun fill(
        body: LinearLayout,
        orbat: Orbat,
        level: OrbatUnit?,
        open: (OrbatUnit?) -> Unit,
        choose: (OrbatUnit) -> Unit,
        goesIn: (OrbatUnit) -> Boolean,
        selected: (OrbatUnit) -> Boolean = { false },
        detail: (OrbatUnit) -> String? = { null },
        enabled: (OrbatUnit) -> Boolean = { true },
        extra: Pair<String?, View>? = null,
        home: Pair<String, () -> Unit>? = null,
    ) {
        crumbs(orbat, level, open, home)?.let { body.addView(it) }
        level?.let {
            body.addView(
                look.row(it.symbol.sidc, it.designation, selected(it), { choose(it) }, null, detail(it)),
                look.rowParams(),
            )
        }
        // Going in puts another row under the finger: Look's tap guard keeps a double tap from choosing it.
        orbat.children(level?.id).forEach { unit ->
            val drill = if (goesIn(unit)) ({ open(unit) }) else null
            val row =
                look.row(
                    unit.symbol.sidc,
                    unit.designation,
                    selected(unit),
                    drill ?: { choose(unit) },
                    drill,
                    detail(unit),
                    enabled = enabled(unit),
                )
            body.addView(row, indented())
            if (extra != null && extra.first == unit.id) body.addView(extra.second, indented())
        }
        if (extra != null && (extra.first == null || orbat.unit(extra.first)?.parent != level?.id)) body.addView(extra.second, indented())
    }

    private fun indented() = look.rowParams().apply { marginStart = look.dp(INDENT_DP) } // under the unit they belong to

    /** The units above [level], each a tap back up, and [home] before them; null when there is nothing to show. */
    private fun crumbs(
        orbat: Orbat,
        level: OrbatUnit?,
        open: (OrbatUnit?) -> Unit,
        home: Pair<String, () -> Unit>?,
    ): View? {
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val above = level?.let(orbat::ancestors).orEmpty()
        if (home != null && above.isEmpty() && (level == null || orbat.root != null)) {
            line.addView(look.chip("‹ ${home.first}", home.second, Look.Kind.QUIET))
        }
        if (level != null && orbat.root == null) line.addView(look.chip("⌂", { open(null) }, Look.Kind.QUIET))
        above.forEachIndexed { i, unit ->
            if (line.childCount > 0) line.addView(look.caption("›"))
            val text = if (i == 0 && orbat.root != null) "‹ ${unit.designation}" else unit.designation // the way back up
            line.addView(look.chip(text, { open(unit) }, Look.Kind.QUIET))
        }
        if (line.childCount == 0) return null
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(line)
        }
    }

    private companion object {
        const val INDENT_DP = 20
    }
}
