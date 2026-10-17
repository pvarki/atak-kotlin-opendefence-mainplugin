package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.Favourite
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.SymbolPicker

/**
 * Builds the server's ORBAT a level at a time, as the unit picker shows it: a unit's row opens what can be done to it
 * (name, type, size, add a unit under it, delete), its chevron opens the units under it. Every change is set on this
 * device at once, so the pickers show it; Export in the menu hands it to everyone.
 */
internal class OrbatEditor(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
) {
    private val labels = MarkerLabels(context)
    private var orbat = settings.orbat()

    // The unit whose units are shown, by id: a unit object would be stale after an edit. Null is the top.
    private var levelId: String? = orbat.root?.id
    private var sheet: Dialog? = null

    fun show() {
        sheet?.dismiss()
        val level = orbat.unit(levelId) ?: orbat.root.takeIf { levelId != null }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.caption(context.getString(R.string.menu_orbat).uppercase()))
        level?.let { body.addView(crumbs(it), look.rowParams()) }
        level?.let { body.addView(look.row(it.symbol.sidc, it.designation, true, { actions(it) }, null), look.rowParams()) }
        orbat.children(level?.id).forEach { unit ->
            val drill = { open(unit) }
            body.addView(
                look.row(unit.symbol.sidc, unit.designation, false, { actions(unit) }, drill),
                look.rowParams().apply { marginStart = look.dp(INDENT_DP) },
            )
        }
        if (orbat.units.isEmpty()) body.addView(look.caption(context.getString(R.string.orbat_empty)), look.rowParams())
        val buttons =
            listOf(
                look.chip(context.getString(R.string.orbat_start_over), ::startOver),
                look.chip(context.getString(R.string.orbat_add), { add(level) }, Look.Kind.STRONG),
            )
        body.addView(look.grid(buttons, 2), look.rowParams())
        body.addView(look.chip(context.getString(R.string.done), { sheet?.dismiss() }, Look.Kind.QUIET), look.rowParams())
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    private fun open(unit: OrbatUnit?) {
        levelId = unit?.id
        show()
    }

    // The way back up: every unit above this level, and the top.
    private fun crumbs(at: OrbatUnit): HorizontalScrollView {
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(look.chip("⌂", { open(null) }, Look.Kind.QUIET))
        orbat.ancestors(at).forEach { unit ->
            line.addView(look.caption("›"))
            line.addView(look.chip(unit.designation, { open(unit) }, Look.Kind.QUIET))
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(line)
        }
    }

    private fun actions(unit: OrbatUnit) {
        lateinit var menu: Dialog
        val close = { action: () -> Unit ->
            {
                menu.dismiss()
                action()
            }
        }
        // The last unit at the top stays: Start over replaces it.
        val cells =
            listOfNotNull(
                look.chip(context.getString(R.string.orbat_rename), close { rename(unit) }),
                look.chip(context.getString(R.string.orbat_type), close { retype(unit) }),
                look.chip(context.getString(R.string.size), close { resize(unit) }),
                look.chip(context.getString(R.string.orbat_add_under), close { add(unit) }, Look.Kind.STRONG),
                if (orbat.canRemove(unit.id)) look.chip(context.getString(R.string.orbat_delete), close { delete(unit) }) else null,
                look.chip(context.getString(R.string.cancel), { menu.dismiss() }, Look.Kind.QUIET),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.row(unit.symbol.sidc, orbat.label(unit), false, {}, null))
                addView(look.grid(cells, 2), look.rowParams())
            }
        menu = look.sheet(body, WIDTH_DP)
    }

    // A unit under [parent], one level down, named and typed as its neighbours are; the admin renames it if need be.
    private fun add(parent: OrbatUnit?) {
        if (!current()) return
        val (designation, symbol) = orbat.child(parent)
        val next = orbat.add(parent?.id, designation, symbol) ?: return toast(R.string.orbat_too_many)
        save(next)
        levelId = parent?.id ?: next.root?.id
        show()
    }

    private fun rename(unit: OrbatUnit) =
        look.ask(context.getString(R.string.orbat_rename), unit.designation) { text ->
            if (!current()) return@ask true
            val next = orbat.rename(unit.id, text)
            when {
                next != null -> save(next).also { show() }
                orbat.taken(unit.parent, text, unit.id) -> toast(R.string.orbat_name_taken)
                else -> toast(R.string.bad_name)
            }
            next != null
        }

    // A land unit type from the friendly favourites or a search; the unit keeps its size.
    private fun retype(unit: OrbatUnit) {
        val favourites =
            settings
                .favourites(Identity.FRIEND)
                .types()
                .filter { it.symbol.isUnit }
                .map { Favourite(it.symbol, it.label) }
        SymbolPicker(context, look).show(favourites, Identity.FRIEND) { picked ->
            if (!picked.symbol.isUnit) return@show toast(R.string.orbat_not_unit)
            if (!current()) return@show
            orbat.retype(unit.id, picked.symbol.copy(echelon = unit.symbol.echelon))?.let(::save)
            show()
        }
    }

    // Each size by its mark and its name, e.g. •• Squad, so no one takes one dot for a squad.
    private fun resize(unit: OrbatUnit) {
        lateinit var sizes: Dialog
        val cells =
            SIZES.map { echelon ->
                look.chip("${labels.size(echelon)}  ${labels.sizeName(echelon)}", {
                    sizes.dismiss()
                    if (!current()) return@chip
                    orbat.retype(unit.id, unit.symbol.copy(echelon = echelon))?.let(::save)
                    show()
                }, selected = echelon == unit.symbol.echelon)
            }
        sizes = look.sheet(look.grid(cells, SIZE_COLUMNS), WIDTH_DP)
    }

    private fun delete(unit: OrbatUnit) {
        val under = orbat.subordinates(unit.id).size
        lateinit var confirm: Dialog
        val buttons =
            listOf(
                look.chip(context.getString(R.string.cancel), { confirm.dismiss() }),
                look.chip(context.getString(R.string.orbat_delete), {
                    confirm.dismiss()
                    if (!current()) return@chip
                    save(orbat.remove(unit.id))
                    if (orbat.unit(levelId) == null) levelId = orbat.unit(unit.parent)?.id ?: orbat.root?.id
                    show()
                }, Look.Kind.STRONG),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.resources.getQuantityString(R.plurals.orbat_delete_what, under, orbat.label(unit), under)))
                addView(look.grid(buttons, 2), look.rowParams())
            }
        confirm = look.sheet(body, WIDTH_DP)
    }

    // From the top unit alone (an ORBAT is never empty: empty means the built-in one), or the built-in rifle company.
    private fun startOver() {
        lateinit var choice: Dialog

        fun start(from: Orbat) {
            choice.dismiss()
            if (!current()) return
            val (designation, symbol) = from.child(null)
            save(if (from.units.isEmpty()) from.add(null, designation, symbol) ?: from else from)
            levelId = orbat.root?.id
            show()
        }
        val buttons =
            listOf(
                look.chip(context.getString(R.string.orbat_empty_start), { start(Orbat.EMPTY) }),
                look.chip(context.getString(R.string.orbat_company), { start(Orbat.FINNISH_RIFLE_COMPANY) }),
                look.chip(context.getString(R.string.cancel), { choice.dismiss() }, Look.Kind.QUIET),
            )
        choice = look.sheet(look.grid(buttons, 1), WIDTH_DP)
    }

    // Whether this editor still holds the stored ORBAT. If an import or a data package changed it meanwhile, the editor
    // shows that one and says so, instead of overwriting it with an edit.
    private fun current(): Boolean {
        val stored = settings.orbat()
        if (stored.units == orbat.units) return true
        orbat = stored
        if (orbat.unit(levelId) == null) levelId = orbat.root?.id
        toast(R.string.config_changed)
        show()
        return false
    }

    private fun save(next: Orbat) {
        orbat = next
        settings.setOrbat(next)
    }

    private fun toast(text: Int) = Toast.makeText(MapView.getMapView().context, context.getString(text), Toast.LENGTH_SHORT).show()

    private companion object {
        // Smallest first: crew, patrol (one dot), squad (two dots), then platoon up.
        val SIZES =
            listOf(
                Echelon.TEAM,
                Echelon.SQUAD,
                Echelon.SECTION,
                Echelon.PLATOON,
                Echelon.COMPANY,
                Echelon.BATTALION,
                Echelon.REGIMENT,
                Echelon.BRIGADE,
            )
        const val SIZE_COLUMNS = 2 // a mark and a name each
        const val WIDTH_DP = 380
        const val INDENT_DP = 20
    }
}
