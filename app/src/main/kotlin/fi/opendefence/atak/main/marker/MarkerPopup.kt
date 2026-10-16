package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Position
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet

/**
 * The marker popup, like symbols.army but simpler: the affiliation slider; the name above the marker; the marker in
 * the middle (tap it for favourites or search), its size mark above it, modifiers left, equipment right, state below;
 * then Cancel, MGRS and Place. Only what fits the symbol is shown. It opens on the type placed last, if there is one.
 * Place goes to draw mode, or straight onto a typed MGRS.
 */
internal class MarkerPopup(
    private val tool: MarkerTool,
) {
    private val context = tool.context
    private val engine = tool.engine
    private val look = engine.look
    private val labels = MarkerLabels(context)
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var dialog: Dialog? = null

    // Friendly marks come in kinds; a tool without kinds places units.
    private var kind: Kind = tool.kinds.firstOrNull() ?: Kind.UNIT

    private val last = tool.lastMade(tool.startIdentity())
    private var favourite: Favourite? = last?.favourite
    private var symbol = last?.symbol ?: MilSymbol(tool.startIdentity(), SymbolSet.LAND_UNIT, "000000")
    private var equipment: Equipment? = last?.equipment
    private var ownType: String? = last?.ownType
    private var typedAt: GeoPoint? = null
    private var typedMgrs = ""

    // Every mark belongs to a unit and has an owner: by default the unit picked, else my unit, and me.
    private var unitId: String? = last?.favourite?.unit ?: tool.myUnit()?.id
    private var owner: String? = engine.myCallsign()?.takeIf(::isMarkName)

    // Kept across renders, so typing is not lost when something else changes.
    private val stamp = look.caption(mono = true)
    private val nameField =
        look.field("").apply {
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
    private val nameRow = look.fieldRow(nameField, stamp)

    fun show() {
        render()
        dialog =
            look.sheet(content, WIDTH_DP).apply {
                window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) // keyboard only for Name
            }
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    private fun render() {
        content.removeAllViews()
        if (tool.identities.size > 1) {
            val options = tool.identities.map { labels.identity(it) to labels.colour(it) }
            content.addView(look.segmented(options, tool.identities.indexOf(symbol.identity)) { setIdentity(tool.identities[it]) })
        }
        if (tool.kinds.isNotEmpty()) {
            val options = tool.kinds.map { context.getString(it.label) to Look.LIGHT }
            content.addView(
                look.segmented(options, tool.kinds.indexOf(kind), enabled = { tool.kinds[it].built }) { switchKind(tool.kinds[it]) },
            )
        }
        // Above the marker, as on the map: its name, after the stamp every placed mark gets.
        stamp.text = engine.stamp()
        nameField.hint = defaultName()
        (nameRow.parent as? ViewGroup)?.removeView(nameRow)
        content.addView(nameRow, look.rowParams())
        if (tool.showsOwnership) {
            val orbat = tool.orbat()
            val unitName = orbat.unit(unitId)?.let(orbat::label)
            val cells =
                listOf(
                    look.cell(context.getString(R.string.owning_unit), unitName ?: NONE, ::chooseUnit),
                    look.cell(context.getString(R.string.owner), owner ?: NONE, ::chooseOwner),
                )
            content.addView(look.grid(cells, cells.size))
        }

        // The size mark sits right above the symbol, as APP-6 draws it.
        val mark = labels.size(symbol.echelon)
        val size =
            look.pill(mark.ifEmpty { context.getString(R.string.size) }, ::chooseSize, muted = mark.isEmpty()).apply {
                // Hidden but kept where the layout must not jump; a position never has one, so no gap.
                visibility =
                    if (symbol.isUnit) {
                        View.VISIBLE
                    } else if (symbol.isControl) {
                        View.GONE
                    } else {
                        View.INVISIBLE
                    }
            }
        content.addView(size, look.rowParams(wrap = true).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val middle =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false // tiles and buttons line up by their boxes, not their text
            }
        val indicators = symbol.indicators.joinToString(" · ", transform = labels::indicatorShort)
        val modifiers =
            look.cell(
                context.getString(R.string.modifiers),
                indicators.ifEmpty { NONE },
                ::chooseModifiers,
                selected = indicators.isNotEmpty(),
            )
        modifiers.visibility = if (symbol.isUnit) View.VISIBLE else View.INVISIBLE
        val kitValue = equipment?.let(labels::equipment) ?: ownType
        val kit = look.cell(context.getString(R.string.equipment), kitValue ?: NONE, ::chooseEquipment, selected = kitValue != null)
        kit.visibility = if (symbol.isControl) View.INVISIBLE else View.VISIBLE
        middle.addView(modifiers, look.cellParams(1f))
        middle.addView(look.tile(symbol.sidc, "${label()} ›", ICON_DP, hero = true, onClick = ::pickSymbol), look.cellParams(1.3f))
        middle.addView(kit, look.cellParams(1f))
        content.addView(middle, look.rowParams())

        val states = Status.entries.map { labels.status(it) to Look.LIGHT }
        content.addView(
            look.segmented(states, Status.entries.indexOf(symbol.status)) {
                set {
                    symbol =
                        symbol.copy(status = Status.entries[it])
                }
            },
            look.rowParams(),
        )

        val actions =
            listOf(
                look.chip(context.getString(R.string.cancel), ::dismiss),
                look.chip(context.getString(if (typedAt == null) R.string.mgrs else R.string.mgrs_set), ::askMgrs),
                look.chip(context.getString(R.string.place), ::place, Look.Kind.STRONG),
            )
        content.addView(look.grid(actions, actions.size))
    }

    /**
     * What a mark is called without a typed name. A position is named by its abbreviation and its unit, e.g.
     * `OP 1R/1J`, so the map shows whose it is; anything else by [label].
     */
    private fun defaultName(): String {
        val position = Position.of(symbol) ?: return label()
        val orbat = tool.orbat()
        return listOfNotNull(position.short, orbat.unit(unitId)?.let(orbat::label)).joinToString(" ")
    }

    /** A kind remembers its own last mark: switching to positions offers the last position, or an observation post. */
    private fun switchKind(next: Kind) =
        set {
            kind = next
            val made = tool.lastMade(symbol.identity, position = next == Kind.POSITION)
            val first =
                if (next == Kind.POSITION) {
                    Position.OBSERVATION_POST.let { Favourite(it.symbol(symbol.identity), labels.position(it)) }
                } else {
                    null
                }
            favourite = made?.favourite ?: first
            symbol = made?.symbol ?: first?.symbol ?: MilSymbol(symbol.identity, SymbolSet.LAND_UNIT, "000000")
            equipment = made?.equipment
            ownType = made?.ownType
        }

    /** What the mark is called without a name: the equipment when it changed the symbol, the type, or the affiliation. */
    private fun label(): String =
        equipment?.takeIf { changed() }?.let(labels::equipment) ?: favourite?.label ?: labels.identity(symbol.identity)

    /** The symbol picked, or the plain one. */
    private fun base(): MilSymbol = favourite?.symbol ?: MilSymbol(symbol.identity, SymbolSet.LAND_UNIT, "000000")

    private fun changed() = symbol.set != base().set || symbol.entity != base().entity

    private fun set(change: () -> Unit) {
        change()
        render()
    }

    private fun setIdentity(identity: Identity) =
        set {
            tool.identityChanged(identity)
            symbol = symbol.copy(identity = identity)
        }

    /** A friendly unit mark is nearly always an ORBAT unit: the tree first, other types a row away. */
    private fun pickSymbol() {
        if (kind == Kind.POSITION) return pickPosition()
        val orbat = tool.orbat()
        if (!tool.picksUnits || orbat.units.isEmpty()) return pickType()
        UnitPicker(context, look).show(orbat, favourite?.unit ?: unitId, context.getString(R.string.other_type) to ::pickType) { unit ->
            take(Favourite(unit.symbol, orbat.label(unit), unit.markUid, unit.id))
        }
    }

    private fun pickPosition() {
        val groups =
            Position.entries.groupBy { it.group }.map { (group, positions) ->
                labels.group(group) to positions.map { Favourite(it.symbol(symbol.identity), labels.position(it)) }
            }
        SymbolPicker(context, look).showGroups(groups, ::take)
    }

    private fun pickType() = SymbolPicker(context, look).show(tool.favourites(symbol.identity), symbol.identity, ::take)

    private fun take(picked: Favourite) =
        set {
            favourite = picked
            picked.unit?.let { unitId = it } // an ORBAT unit is its own unit
            val chosen = picked.symbol.copy(identity = symbol.identity, status = symbol.status)
            // A type keeps the size and indicators already set; an ORBAT unit brings its own.
            val keep = chosen.isUnit && symbol.isUnit && chosen.echelon == Echelon.NONE
            symbol = if (keep) chosen.copy(echelon = symbol.echelon, indicators = symbol.indicators) else chosen
            equipment = null
            ownType = null
        }

    /** The unit the mark belongs to, picked a level at a time. */
    private fun chooseUnit() {
        val orbat = tool.orbat()
        if (orbat.units.isEmpty()) return
        UnitPicker(context, look).show(orbat, unitId, null) { unit -> set { unitId = unit.id } }
    }

    /** Me first, then the users ATAK knows; "…" writes a callsign in. */
    private fun chooseOwner() {
        val people = (listOfNotNull(engine.myCallsign()) + engine.contactCallsigns()).filter(::isMarkName).distinct().take(MAX_PEOPLE)
        choose(2) { done ->
            val known =
                people.map { person ->
                    look.chip(
                        person,
                        { done { owner = person } },
                        if (person ==
                            owner
                        ) {
                            Look.Kind.STRONG
                        } else {
                            Look.Kind.PLAIN
                        },
                    )
                }
            val other =
                look.chip("…", {
                    done {}
                    askOwner()
                })
            known + other
        }
    }

    private fun askOwner() =
        askText(context.getString(R.string.owner_own), owner.orEmpty()) { text ->
            val ok = isMarkName(text)
            if (ok) set { owner = text } else toast(R.string.bad_name)
            ok
        }

    /** The symbol drawn at each size: no words needed. */
    private fun chooseSize() =
        choose(SIZE_COLUMNS) { done ->
            labels.sizes.map { echelon ->
                val sized = symbol.copy(echelon = echelon)
                look.tile(sized.sidc, "", SIZE_ICON_DP, selected = echelon == symbol.echelon) { done { symbol = sized } }
            }
        }

    /** What fits the symbol, then "…" to write the type in. */
    private fun chooseEquipment() {
        val fits = Equipment.forSymbol(symbol)
        val options = if (Equipment.GENERAL in fits) fits else listOf(null) + fits
        choose(2) { done ->
            val listed =
                options.map { option ->
                    val kind = if (option == equipment && ownType == null) Look.Kind.STRONG else Look.Kind.PLAIN
                    look.chip(option?.let(labels::equipment) ?: "—", {
                        done {
                            symbol =
                                option?.applyTo(symbol)
                                    ?: if (changed()) base().copy(identity = symbol.identity, status = symbol.status) else symbol
                            equipment = option
                            ownType = null
                        }
                    }, kind)
                }
            val own =
                look.chip("…", {
                    done {}
                    askType()
                }, if (ownType != null) Look.Kind.STRONG else Look.Kind.PLAIN)
            listed + own
        }
    }

    /** Toggles, applied at once; OK closes. */
    private fun chooseModifiers() {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog

        fun fill() {
            body.removeAllViews()
            val toggles =
                HqTfDummy.entries.map { indicator ->
                    val on = indicator in symbol.indicators
                    look.chip(labels.indicator(indicator), {
                        set { symbol = symbol.copy(indicators = if (on) symbol.indicators - indicator else symbol.indicators + indicator) }
                        fill()
                    }, if (on) Look.Kind.STRONG else Look.Kind.PLAIN)
                }
            body.addView(look.grid(toggles + look.chip(context.getString(R.string.ok), { sheet.dismiss() }, Look.Kind.QUIET), 1))
        }
        fill()
        sheet = look.sheet(body, CHOICE_WIDTH_DP)
    }

    private fun askMgrs() =
        askText(context.getString(R.string.mgrs), typedMgrs) { text ->
            val point =
                try {
                    if (text.isEmpty()) null else CoordinateFormatUtilities.convert(text, CoordinateFormat.MGRS)
                } catch (ignored: IllegalArgumentException) {
                    null
                }
            val ok = text.isEmpty() || point?.isValid == true
            if (ok) {
                set {
                    typedAt = point
                    typedMgrs = text
                }
            } else {
                toast(R.string.bad_mgrs)
            }
            ok
        }

    /** The equipment type written in, for what the list does not have. */
    private fun askType() =
        askText(context.getString(R.string.equipment_own), ownType.orEmpty()) { text ->
            val ok = text.isEmpty() || isMarkName(text)
            if (ok) {
                set {
                    ownType = text.ifEmpty { null }
                    if (ownType != null) equipment = null
                }
            } else {
                toast(R.string.bad_name)
            }
            ok
        }

    /** A sheet with one field, Cancel and OK; [accept] says whether the text is good enough to close it. */
    private fun askText(
        hint: String,
        initial: String,
        accept: (String) -> Boolean,
    ) {
        val input =
            look.field(hint).apply {
                setText(initial)
                inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
        lateinit var sheet: Dialog
        val buttons =
            listOf(
                look.chip(context.getString(R.string.cancel), { sheet.dismiss() }),
                look.chip(context.getString(R.string.ok), { if (accept(input.text.toString().trim())) sheet.dismiss() }, Look.Kind.STRONG),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.fieldRow(input))
                addView(look.grid(buttons, 2))
            }
        sheet = look.sheet(body, CHOICE_WIDTH_DP)
    }

    private fun place() {
        val name = nameField.text.toString().trim()
        if (name.isNotEmpty() && !isMarkName(name)) return toast(R.string.bad_name)
        dismiss()
        val mark =
            Mark(
                symbol,
                defaultName(),
                favourite?.uid ?: engine.newUid(),
                name.ifEmpty { null },
                equipment?.type ?: ownType,
                owner = owner,
                unit = unitId,
            )
        val placed = { tool.placed(symbol, label(), equipment, ownType) }
        val typed = typedAt
        if (typed != null) {
            engine.send(mark, typed)
            placed()
            return
        }
        tool.drawMode.start(symbol.sidc, symbol.isAirborne, speeds = !symbol.isControl) { at, heading, speed ->
            engine.send(mark.copy(heading = heading, speed = speed), at)
            placed()
        }
    }

    /** A sheet of [cells] in [columns]; a cell calls `done { change }` to apply its change and close the sheet. */
    private fun choose(
        columns: Int,
        cells: (done: (() -> Unit) -> Unit) -> List<View>,
    ) {
        lateinit var sheet: Dialog
        val done: (() -> Unit) -> Unit = { change ->
            sheet.dismiss()
            set(change)
        }
        // A long list, such as a whole company's units, scrolls inside the sheet.
        sheet = look.sheet(ScrollView(context).apply { addView(look.grid(cells(done), columns)) }, CHOICE_WIDTH_DP)
    }

    private fun toast(message: Int) = Toast.makeText(MapView.getMapView().context, context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val WIDTH_DP = 400
        const val CHOICE_WIDTH_DP = 360
        const val ICON_DP = 64
        const val SIZE_ICON_DP = 40
        const val SIZE_COLUMNS = 4
        const val NAME_MAX = 24
        const val MAX_PEOPLE = 11 // and "…": six rows
        const val NONE = "—"
    }
}
