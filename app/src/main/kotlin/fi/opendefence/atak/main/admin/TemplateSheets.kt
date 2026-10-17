package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.Template
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.UnitType
import fi.opendefence.atak.main.marker.Favourite
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.SymbolPicker

/**
 * Whole units into the draft, from ODMain's Finnish templates or any land unit type: Start over, which replaces the
 * list, and the dashed row's ⋯, which adds under a unit. Each tile shows the unit and how many come with it; one tap
 * makes the change and closes the sheet. Nothing asks first: Undo takes it back.
 */
internal class TemplateSheets(
    private val context: Context,
    private val look: Look,
    private val edits: DraftEdits,
    private val settings: Settings,
) {
    private val labels = MarkerLabels(context)

    /**
     * The rifle company first and largest; then the type and size More… made last, if it did; a rifle platoon; and
     * More…: any unit type, then its size.
     */
    fun startOver() {
        lateinit var sheet: Dialog
        val start = { template: Orbat, name: String ->
            sheet.dismiss()
            edits.apply(edits.orbat.startOver(template)) { context.getString(R.string.start_over_done, name) }
        }
        val company = Template.PRESETS.first()
        val last =
            settings.lastStart()?.let { (type, echelon) ->
                val orbat = Template.start(type, echelon)
                val name = typeName(type)
                val units = context.resources.getQuantityString(R.plurals.menu_units, orbat.units.size, orbat.units.size)
                look.tile(
                    type.symbol(echelon).sidc,
                    name + "\n" + labels.sizeName(echelon) + " · " + units,
                    TILE_DP,
                    onClick = look.once { start(orbat, name) },
                )
            }
        val presets = Template.PRESETS.drop(1).map { tile(it, false, look.once { start(it.orbat, name(it)) }) }
        val more =
            moreTile {
                sheet.dismiss()
                anyType(Echelon.COMPANY) { picked, type ->
                    chooseSize(type) {
                        settings.setLastStart(type, it)
                        start(Template.start(type, it), picked.label)
                    }
                }
            }
        val small = listOfNotNull(last) + presets + more
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.getString(R.string.start_over_title).uppercase()))
                addView(tile(company, hero = true, look.once { start(company.orbat, name(company)) }), look.rowParams())
                addView(look.grid(small, small.size), look.rowParams())
                addView(look.caption(context.getString(R.string.start_over_hint)), look.rowParams())
                addView(look.chip(context.getString(R.string.cancel), { sheet.dismiss() }, Look.Kind.QUIET), look.rowParams())
            }
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    /**
     * What else goes under [parentId], at the size the dashed row offers there: the types already there, the last
     * first and outlined, then ODMain's other templates, then More…, any unit type. A template whose name is taken
     * there is numbered, and the caption says so.
     */
    fun addUnder(parentId: String) {
        val orbat = edits.orbat
        val parent = orbat.unit(parentId) ?: return
        val size = orbat.proposal(parentId)?.symbol?.echelon ?: return
        lateinit var sheet: Dialog
        val tiles =
            orbat.addOptions(parentId).mapIndexed { index, option ->
                val proposal = option.proposal
                look.tile(
                    proposal.symbol.sidc,
                    describe(option.template?.let(::name) ?: option.type?.let(::typeName).orEmpty(), proposal.size),
                    TILE_DP,
                    selected = index == 0 && option.used,
                    onClick =
                        look.once {
                            sheet.dismiss()
                            edits.add(parentId, proposal)
                        },
                )
            }
        val more =
            moreTile {
                sheet.dismiss()
                anyType(size) { _, type -> edits.orbat.proposal(parentId, type)?.let { edits.add(parentId, it) } }
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.getString(R.string.add_under_title, parent.designation).uppercase()))
                addView(look.grid(tiles + more, ADD_COLUMNS), look.rowParams())
                addView(look.chip(context.getString(R.string.cancel), { sheet.dismiss() }, Look.Kind.QUIET), look.rowParams())
            }
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    private fun tile(
        template: Template,
        hero: Boolean,
        onClick: () -> Unit,
    ): View {
        val units = template.orbat.units
        return look.tile(
            units.first().symbol.sidc,
            describe(name(template), units.size),
            if (hero) HERO_DP else TILE_DP,
            hero,
            onClick = onClick,
        )
    }

    // An empty friendly frame: any type.
    private fun moreTile(onClick: () -> Unit): View =
        look.tile(
            ANY_UNIT,
            context.getString(R.string.more_types) + "\n" + context.getString(R.string.more_types_any),
            TILE_DP,
            onClick = onClick,
        )

    private fun describe(
        name: String,
        units: Int,
    ) = name + "\n" + context.resources.getQuantityString(R.plurals.menu_units, units, units)

    // One of ODMain's land unit types, drawn at [echelon].
    private fun anyType(
        echelon: Echelon,
        onType: (Favourite, UnitType) -> Unit,
    ) = SymbolPicker(context, look).showUnitTypes(echelon, table = false) { picked -> picked.type?.let { onType(picked, it) } }

    // How big a unit of [type] is: each size drawn as that type, a word under each.
    private fun chooseSize(
        type: UnitType,
        onSize: (Echelon) -> Unit,
    ) {
        lateinit var sheet: Dialog
        val tiles =
            UnitSheet.SIZES.map { echelon ->
                look.tile(
                    type.symbol(echelon).sidc,
                    labels.sizeName(echelon),
                    UnitSheet.SIZE_ICON_DP,
                    onClick =
                        look.once {
                            sheet.dismiss()
                            onSize(echelon)
                        },
                )
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(context.getString(R.string.how_big).uppercase()))
                addView(look.grid(tiles, UnitSheet.SIZE_COLUMNS), look.rowParams())
                addView(look.chip(context.getString(R.string.cancel), { sheet.dismiss() }, Look.Kind.QUIET), look.rowParams())
            }
        sheet = look.sheet(body, WIDTH_DP)
    }

    private fun typeName(type: UnitType): String =
        if (context.resources.getBoolean(R.bool.unit_types_in_finnish)) type.finnishLabel else type.label

    private fun name(template: Template): String =
        context.getString(
            when (template) {
                Template.RIFLE_COMPANY -> R.string.template_rifle_company
                Template.RIFLE_PLATOON -> R.string.template_rifle_platoon
                Template.MORTAR_PLATOON -> R.string.template_mortar_platoon
                Template.COMMAND_PLATOON -> R.string.template_command_platoon
                Template.SUPPORT_PLATOON -> R.string.template_support_platoon
            },
        )

    private companion object {
        const val WIDTH_DP = 380
        const val TILE_DP = 40
        const val ADD_COLUMNS = 3
        const val HERO_DP = 56
        const val ANY_UNIT = "10031000000000000000" // a friendly land unit frame, no type
    }
}
