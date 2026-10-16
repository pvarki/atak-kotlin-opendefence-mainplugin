package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.graphics.Color
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Shape
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.fire.normal
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.relevance.bearingDegrees
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Geometry
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LineStyle
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Position
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import java.util.Locale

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

    // The Position kind: what it places, in what state, and whether to show what can be seen from it.
    private var position: Position = tool.settings.recentPositions().firstOrNull() ?: Position.OBSERVATION_POST
    private var positionStatus = Status.PRESENT
    private var sight = true
    private var colour = PATROL_COLOURS.first() // a patrol line's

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
                    if (kind == Kind.POSITION) {
                        View.GONE
                    } else if (symbol.isUnit) {
                        View.VISIBLE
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
        if (kind == Kind.POSITION) {
            renderPosition(middle)
        } else {
            renderUnit(middle)
        }
        content.addView(middle, look.rowParams())

        val status = if (kind == Kind.POSITION) positionStatus else symbol.status
        val states = Status.entries.map { labels.status(it) to Look.LIGHT }
        content.addView(look.segmented(states, Status.entries.indexOf(status)) { setStatus(Status.entries[it]) }, look.rowParams())

        // MGRS places a point; a line or an area is drawn.
        val point = kind != Kind.POSITION || position.geometry == Geometry.POINT
        val actions =
            listOfNotNull(
                look.chip(context.getString(R.string.cancel), ::dismiss),
                if (point) look.chip(context.getString(if (typedAt == null) R.string.mgrs else R.string.mgrs_set), ::askMgrs) else null,
                look.chip(context.getString(R.string.place), ::place, Look.Kind.STRONG),
            )
        content.addView(look.grid(actions, actions.size))
    }

    private fun setStatus(status: Status) =
        set {
            if (kind == Kind.POSITION) positionStatus = status else symbol = symbol.copy(status = status)
        }

    /** Modifiers, the symbol and its equipment. */
    private fun renderUnit(middle: LinearLayout) {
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
    }

    /** A post's view all round, a fighting or firing position's firing area, or a patrol line's colour; and the item. */
    private fun renderPosition(middle: LinearLayout) {
        val fires = position.firingArea
        val view =
            if (position.coloured) {
                look.cell(context.getString(R.string.colour), SWATCH, ::chooseColour, tint = colour)
            } else {
                look.cell(
                    context.getString(if (fires) R.string.firing_area else R.string.sight),
                    if (!sight) {
                        NONE
                    } else if (fires) {
                        context.getString(R.string.on)
                    } else {
                        SIGHT_LABEL
                    },
                    { set { sight = !sight } },
                    selected = sight,
                )
            }
        view.visibility = if (position.sees || fires || position.coloured) View.VISIBLE else View.INVISIBLE
        middle.addView(view, look.cellParams(1f))
        middle.addView(positionTile(position, hero = true, onClick = ::pickSymbol), look.cellParams(1.3f))
        middle.addView(Space(context), look.cellParams(1f)) // a plain View would take every pixel offered
    }

    /**
     * An item's icon as the map shows it: its APP-6D symbol, the symbol table's picture of an APP-6D line or area, a
     * unit's own purple spot, or a sample of a plain line: a fighting position's teeth, a patrol's colour.
     */
    private fun positionTile(
        item: Position,
        hero: Boolean = false,
        selected: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val label = if (hero) "${labels.position(item)} ›" else labels.position(item)
        val symbol = item.symbol(Identity.FRIEND)?.copy(status = positionStatus)
        val size = if (hero) ICON_DP else TILE_DP
        val stroke = {
            val ink = if (item.coloured) colour else Look.ACCENT
            look.strokeTile(
                item.geometry == Geometry.AREA,
                lineStyle(item),
                label,
                size,
                hero,
                selected,
                ink,
                item.hasGatheringPoint,
                onClick,
            )
        }
        return when {
            item.internal -> {
                look.tile("", label, size, hero, selected, look.dot(PURPLE), onClick)
            }

            symbol == null -> {
                stroke()
            }

            item.geometry == Geometry.POINT -> {
                look.tile(symbol.sidc, label, size, hero = hero, selected = selected, onClick = onClick)
            }

            else -> {
                engine.preview(symbol.sidc, look.dp(size))?.let { look.tile(symbol.sidc, label, size, hero, selected, it, onClick) }
                    ?: stroke()
            }
        }
    }

    /** A patrol line's colour, as swatches: one tap. */
    private fun chooseColour() =
        choose(PATROL_COLOURS.size / 2) { done ->
            PATROL_COLOURS.map { c ->
                look.tile("", "", SWATCH_DP, selected = c == colour, icon = look.dot(c, SWATCH_DP)) { done { colour = c } }.apply {
                    contentDescription = String.format(Locale.ROOT, "#%06X", c and RGB)
                }
            }
        }

    /** One sheet: what this device used recently, then every item under its group's heading; each is one tap. */
    private fun choosePosition() {
        lateinit var sheet: Dialog
        val pick = { item: Position ->
            sheet.dismiss()
            set { position = item }
        }
        val tile = { item: Position -> positionTile(item, selected = item == position) { pick(item) } }
        val recent =
            labels.recent() to
                tool.settings
                    .recentPositions()
                    .take(RECENT_SHOWN)
                    .map(tile)
        val groups = Position.entries.groupBy { it.group }.map { (group, items) -> labels.group(group) to items.map(tile) }
        sheet = look.sheet(ScrollView(context).apply { addView(look.sections(listOf(recent) + groups, POSITION_COLUMNS)) }, CHOICE_WIDTH_DP)
    }

    /**
     * What a mark is called without a typed name. A position is named by its abbreviation and its unit, e.g.
     * `OP 1R/1J`, so the map shows whose it is; anything else by [label].
     */
    private fun defaultName(): String {
        if (kind != Kind.POSITION) return label()
        return listOfNotNull(position.short, unitLabel()).joinToString(" ")
    }

    private fun unitLabel(): String? = tool.orbat().let { orbat -> orbat.unit(unitId)?.let(orbat::label) }

    /** A kind remembers its own last mark: switching to positions offers the last one used, or an observation post. */
    private fun switchKind(next: Kind) =
        set {
            kind = next
            if (next == Kind.POSITION) {
                position = tool.settings.recentPositions().firstOrNull() ?: position
            } else {
                val made = tool.lastMade(symbol.identity)
                favourite = made?.favourite
                symbol = made?.symbol ?: MilSymbol(symbol.identity, SymbolSet.LAND_UNIT, "000000")
                equipment = made?.equipment
                ownType = made?.ownType
            }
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
        if (kind == Kind.POSITION) return choosePosition()
        val orbat = tool.orbat()
        if (!tool.picksUnits || orbat.units.isEmpty()) return pickType()
        UnitPicker(context, look).show(orbat, favourite?.unit ?: unitId, context.getString(R.string.other_type) to ::pickType) { unit ->
            take(Favourite(unit.symbol, orbat.label(unit), unit.markUid, unit.id))
        }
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
        if (kind == Kind.POSITION) return placePosition(name.ifEmpty { null })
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

    /**
     * A point by a tap or MGRS, a line or an area with the pen. Then a post's view all round, or a fighting or firing
     * position's firing area, and a fighting position's Y-piste.
     */
    private fun placePosition(name: String?) {
        val item = position
        val label = defaultName()
        val unit = unitLabel()
        tool.settings.recordPosition(item)
        val symbol = item.symbol(Identity.FRIEND)?.copy(status = positionStatus)
        val fires = sight && item.firingArea
        if (item.geometry == Geometry.POINT && symbol != null) {
            val spot = if (item.internal) PURPLE else null // a peitepiste: for the unit itself, plainly not a symbol
            val mark = Mark(symbol, label, engine.newUid(), name, item.type, owner = owner, unit = unitId, colour = spot)
            val put = { at: GeoPoint, heading: Int? ->
                engine.send(mark.copy(heading = heading), at)
                if (sight && item.sees) engine.showViewshed(mark.uid, at, SIGHT_RADIUS)
                if (fires) tool.fire.start(listOf(at), (heading ?: 0).toDouble()) { it?.let { set -> sendFiringArea(set, name ?: label) } }
            }
            typedAt?.let { return put(it, null) }
            tool.drawMode.start(symbol.sidc, airborne = false, speeds = false) { at, heading, _ -> put(at, heading) }
            return
        }
        val area = item.geometry == Geometry.AREA
        tool.pen.start(closed = area) { points ->
            val send = { line: List<GeoPoint> ->
                val ink = if (item.coloured) colour else null
                engine.sendShape(MarkShape(line, area, symbol, lineStyle(item), label, engine.newUid(), name, owner, unitId, ink))
                if (item.hasGatheringPoint) placeGatheringPoint(unit)
            }
            if (!fires) return@start send(points)
            // A fighting position's symbol shows its firing area's limits, so it goes out once they are set.
            tool.fire.start(points, ahead(points)) { set ->
                send(set?.symbol ?: points)
                set?.let { sendFiringArea(it, name ?: label) }
            }
        }
    }

    /** A firing area's outline for everyone, and the ground its position sees in it for this device. */
    private fun sendFiringArea(
        set: FireEditor.Result,
        position: String,
    ) {
        val label = "$AREA $position"
        engine.sendShape(
            MarkShape(set.outline, true, null, Shape.BASIC_LINE_STYLE_SOLID, label, engine.newUid(), owner = owner, unit = unitId),
        )
        engine.showSeen(set.seen)
    }

    /** Where a drawn line faces to start with: left of the way it was drawn, as when drawn left to right facing the enemy. */
    private fun ahead(line: List<GeoPoint>): Double {
        val a = line.first()
        val b = line.last()
        return normal(bearingDegrees(a.latitude, a.longitude, b.latitude, b.longitude) - QUARTER)
    }

    /** Right after a fighting position: its Y-piste, where the unit gathers before moving in. Cancel skips it. */
    private fun placeGatheringPoint(unit: String?) {
        val symbol = Position.GATHERING_POINT.symbol(Identity.FRIEND) ?: return
        val label = listOfNotNull(Position.GATHERING_POINT.short, unit).joinToString(" ")
        tool.drawMode.start(symbol.sidc, airborne = false, speeds = false, prompt = R.string.prompt_gathering) { at, heading, _ ->
            engine.send(Mark(symbol, label, engine.newUid(), heading = heading, owner = owner, unit = unitId), at)
        }
    }

    private fun lineStyle(item: Position): Int =
        when (item.style) {
            LineStyle.DASHED -> Shape.BASIC_LINE_STYLE_DASHED
            LineStyle.DOTTED -> Shape.BASIC_LINE_STYLE_DOTTED
            LineStyle.SOLID, null -> Shape.BASIC_LINE_STYLE_SOLID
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
        const val SIGHT_RADIUS = 2000.0 // metres
        const val SIGHT_LABEL = "2 km"
        const val SWATCH = "⬤"
        const val SWATCH_DP = 36
        const val RGB = 0xFFFFFF
        val PURPLE = Color.rgb(0xAF, 0x52, 0xDE) // iOS purple, the owner's colour for what is the unit's own

        // A patrol's line: red, orange, yellow, green, teal and white; not blue (friendly) nor purple (the unit's own).
        val PATROL_COLOURS =
            listOf(
                Color.rgb(0xFF, 0x3B, 0x30),
                Color.rgb(0xFF, 0x95, 0x00),
                Color.rgb(0xFF, 0xCC, 0x00),
                Color.rgb(0x34, 0xC7, 0x59),
                Color.rgb(0x30, 0xB0, 0xC7),
                Color.WHITE,
            )
        const val AREA = "TULIALUE" // a firing area's name before its position's, as on a Finnish map
        const val QUARTER = 90.0
        const val RECENT_SHOWN = 4
        const val POSITION_COLUMNS = 3
        const val TILE_DP = 40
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
