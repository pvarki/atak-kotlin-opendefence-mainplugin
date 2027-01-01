package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Picks an ORBAT unit a level at a time, by [UnitLevel]'s tap rule. It opens where the current unit is, among its
 * neighbours. [extra] is a last row for something else, e.g. a type that is not in the ORBAT, or the first [onTop].
 * It shows [title] on its sheet if there is one, and runs [onCancel] when the sheet closes with no unit picked and no
 * [extra] taken.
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
        title: String? = null,
        onCancel: (() -> Unit)? = null,
        onPick: (OrbatUnit) -> Unit,
    ) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog
        var chosen = false
        val pick = { unit: OrbatUnit ->
            chosen = true
            sheet.dismiss()
            onPick(unit)
        }

        // A level is a unit and those directly under it; null is the top, when the ORBAT has several units there.
        fun open(at: OrbatUnit?) {
            body.removeAllViews()
            val other =
                extra?.let { (label, action) ->
                    look.chip(label, {
                        chosen = true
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
        sheet =
            look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP, title, onClose = { if (!chosen) onCancel?.invoke() })
    }

    private companion object {
        const val WIDTH_DP = 380
    }
}

/** Says on screen that no units are published for this server yet: the built-in ORBAT is an example, and no picker opens. */
internal fun sayNoUnits(context: Context) =
    Toast.makeText(MapView.getMapView().context, context.getString(R.string.no_units_published), Toast.LENGTH_LONG).show()
