package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Picks an ORBAT unit a level at a time, by [UnitLevel]'s tap rule. It opens where the current unit is, among its
 * neighbours. [extra] is a last row for something else, e.g. a type that is not in the ORBAT, or the first [onTop].
 */
internal class UnitPicker(
    private val context: Context,
    private val look: Look,
) {
    private val level = UnitLevel(context, look)

    fun show(
        orbat: Orbat,
        selected: String?,
        extra: Pair<String, () -> Unit>?,
        onTop: Boolean = false,
        onPick: (OrbatUnit) -> Unit,
    ) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog
        val pick = { unit: OrbatUnit ->
            sheet.dismiss()
            onPick(unit)
        }

        // A level is a unit and those directly under it; null is the top, when the ORBAT has several units there.
        fun open(at: OrbatUnit?) {
            body.removeAllViews()
            val other =
                extra?.let { (label, action) ->
                    look.chip(label, {
                        sheet.dismiss()
                        action()
                    }, if (onTop) Look.Kind.PLAIN else Look.Kind.QUIET) // on top, a button: never read as the title
                }
            if (onTop) other?.let { body.addView(it) }
            level.fill(body, orbat, at, ::open, pick, goesIn = { orbat.children(it.id).isNotEmpty() }, selected = { it.id == selected })
            if (!onTop) other?.let { body.addView(it, look.rowParams()) }
        }
        val current = orbat.unit(selected)
        open(current?.let { orbat.unit(it.parent) ?: it } ?: orbat.root)
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    private companion object {
        const val WIDTH_DP = 380
    }
}
