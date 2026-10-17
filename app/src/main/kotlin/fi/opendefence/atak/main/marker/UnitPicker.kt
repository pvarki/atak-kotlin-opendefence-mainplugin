package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Picks an ORBAT unit a level at a time, like an iOS list. It opens where the current unit is, among its neighbours.
 * One tap rule: a row with › goes into its unit, a row without one chooses it, the card on top chooses the unit it is
 * in, and the breadcrumb goes back up. [extra] is a last row for something else, e.g. a type that is not in the ORBAT.
 */
internal class UnitPicker(
    private val context: Context,
    private val look: Look,
) {
    fun show(
        orbat: Orbat,
        selected: String?,
        extra: Pair<String, () -> Unit>?,
        onPick: (OrbatUnit) -> Unit,
    ) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog
        val pick = { unit: OrbatUnit ->
            sheet.dismiss()
            onPick(unit)
        }

        // A level is a unit and those directly under it; null is the top, when the ORBAT has several units there.
        fun open(level: OrbatUnit?) {
            body.removeAllViews()
            level?.let { body.addView(crumbs(orbat, it, ::open)) }
            level?.let { body.addView(look.row(it.symbol.sidc, it.designation, it.id == selected, { pick(it) }, null), look.rowParams()) }
            // Going in puts another row under the finger: Look's tap guard keeps a double tap from choosing it.
            orbat.children(level?.id).forEach { unit ->
                val drill = if (orbat.children(unit.id).isEmpty()) null else ({ open(unit) })
                val row = look.row(unit.symbol.sidc, unit.designation, unit.id == selected, drill ?: { pick(unit) }, drill)
                body.addView(row, look.rowParams().apply { marginStart = look.dp(INDENT_DP) })
            }
            extra?.let { (label, action) ->
                val other =
                    look.chip(label, {
                        sheet.dismiss()
                        action()
                    }, Look.Kind.QUIET)
                body.addView(other, look.rowParams())
            }
        }
        val current = orbat.unit(selected)
        open(current?.let { orbat.unit(it.parent) ?: it } ?: orbat.root)
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    /** The units above [level], each a tap back up; empty at the top. */
    private fun crumbs(
        orbat: Orbat,
        level: OrbatUnit,
        open: (OrbatUnit?) -> Unit,
    ): View {
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val above = orbat.ancestors(level)
        if (orbat.root == null) line.addView(look.chip("⌂", { open(null) }, Look.Kind.QUIET))
        above.forEachIndexed { i, unit ->
            if (line.childCount > 0) line.addView(look.caption("›"))
            val text = if (i == 0 && orbat.root != null) "‹ ${unit.designation}" else unit.designation // the way back up
            line.addView(look.chip(text, { open(unit) }, Look.Kind.QUIET))
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(line)
        }
    }

    private companion object {
        const val WIDTH_DP = 380
        const val INDENT_DP = 20 // under the unit they belong to
    }
}
