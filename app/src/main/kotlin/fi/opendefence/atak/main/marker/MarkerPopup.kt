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
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Shape
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.fire.arrow
import fi.opendefence.atak.main.core.fire.axis
import fi.opendefence.atak.main.core.fire.normal
import fi.opendefence.atak.main.core.fire.supportByFire
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.MarkUnit
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.item.parseMgrs
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.relevance.bearingDegrees
import fi.opendefence.atak.main.core.symbol.Catalogue
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Geometry
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LineStyle
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Modifier
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Sizing
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.countOf
import java.util.Locale

/**
 * The marker popup, like symbols.army but simpler: the affiliation and kind sliders; the name, large, and the
 * description above the marker; the marker (tap it for favourites or search) between compact cells for what is set
 * less often: whose it is, its size and state, its modifiers and equipment; then Cancel, MGRS and a larger Place. The
 * state, and what someone else's unit is doing, wait behind one pill. Only what fits the symbol is shown. It opens on
 * the type placed last, if there is one. Place goes to draw mode, or straight onto a typed MGRS. [editing] opens it on
 * a mark of mine instead, with Save.
 */
internal class MarkerPopup(
    private val tool: MarkerTool,
    private var editing: Editing? = null,
) {
    private val context = tool.context
    private val engine = tool.engine
    private val look = engine.look
    private val labels = MarkerLabels(context)

    // On a short screen, a phone on its side, the rows scroll; Cancel, MGRS and Place stay below them.
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val actions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val content =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // As tall as the rows, less what the screen lacks.
            val fit = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(ScrollView(context).apply { addView(rows) }, fit)
            addView(actions)
        }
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

    // A kind with a catalogue (Position, Route): what it places, in what state, and whether to show what it sees.
    private var graphic: Graphic = firstOf(Catalogue.POSITION)
    private var graphicStatus = Status.PRESENT
    private var sight = true

    // Quick SALUTE for someone else's unit: what it is doing, if the user says; one tap, and optional.
    private var activity: Activity? = null
    private var colour = PATROL_COLOURS.first() // a patrol line's

    // The unit picked for the mark, an ORBAT unit being its own; MarkUnit makes it the unit the mark is filed under, as
    // the popup last showed it, so Place files what the cell said. The owner is me by default.
    private var pickedUnit: String? = last?.favourite?.unit
    private var owning = MarkUnit(null, asks = false)
    private val unitId: String? get() = owning.unit?.id
    private var owner: String? = engine.myCallsign()?.takeIf(::isMarkName)

    // Kept across renders, so typing is not lost when something else changes. Left empty, the mark takes its type's name.
    private val nameField =
        look.field(context.getString(R.string.name_hint), large = true).apply {
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
    private val nameRow = look.fieldRow(nameField, outlined = true)

    // The description, cleaned, without the DTG before it; never remembered past this popup, so the next one starts empty.
    private var remarks = ""

    // The placing time, taken as the popup opens, when the user has just seen what they mark: the DTG the remarks start
    // with, so the row shows what is sent, and `__odmain t`. Edit keeps the mark's own DTG, or none, and its own time.
    private var placedAt = CoordinatedTime.currentTimeMillis()
    private var dtg: String? = engine.dtg(placedAt)

    // Edit: where the mark moves to on Save, and which way it then faces and how fast it goes; whether anything changed.
    private var moved: GeoPoint? = null
    private var heading: Int? = null
    private var speed: Speed? = null
    private var dirty = false
    private var spot: Int? = null // a unit's own coloured point
    private var gone = false

    init {
        editing?.let(::fill)
    }

    // The popup as the mark is now: whatever the item does not say keeps the popup's own value.
    private fun fill(edit: Editing) {
        val f = edit.fill
        val orbat = tool.orbat()
        val unit = orbat.units.firstOrNull { it.markUid == edit.uid }
        kind = Kind.UNIT
        symbol = f.symbol ?: symbol.copy(identity = edit.identity)
        graphicStatus = f.status ?: Status.PRESENT
        spot = f.colour
        favourite = Favourite(symbol.type, unit?.let(orbat::label) ?: f.name ?: labels.identity(symbol.identity), edit.uid, unit?.id)
        equipment = Equipment.entries.firstOrNull { it.type == f.equipmentType && it in Equipment.forSymbol(symbol) }
        ownType = f.equipmentType.takeIf { equipment == null }
        activity = f.observation?.activity
        pickedUnit = f.observation?.unit ?: unit?.id
        f.observation?.owner?.let { owner = it }
        heading = f.heading
        remarks = f.remarks.orEmpty()
        dtg = f.dtg
        nameField.setText(f.name.orEmpty())
    }

    fun show() {
        render()
        dialog =
            look.sheet(
                content,
                WIDTH_DP,
                title(),
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN, // keyboard only for Name
                mayCancel = ::mayLeave,
                onClose = { gone = true },
            )
    }

    fun dismiss() {
        gone = true // before draw mode's cancel can bring a hidden popup back
        dialog?.dismiss()
    }

    /**
     * Whether the popup may close at once: Cancel, ✕, a pull down, Back or a touch beside it asks first with a
     * description set, and in Edit with any change made; then a toolbar tap asks too. Nothing else asks.
     */
    fun mayLeave(): Boolean {
        val edit = editing
        val changed = if (edit == null) Remarks.value(remarks) != null else dirty || nameField.text.toString() != edit.fill.name.orEmpty()
        if (!changed) return true
        val question = if (edit == null) R.string.discard_description else R.string.discard_changes
        look.confirm(context.getString(question), context.getString(R.string.keep), context.getString(R.string.discard)) {
            dismiss()
        }
        return false
    }

    /** Whether a toolbar tap may close it: only an Edit still open with changes made asks. */
    fun mayReopen(): Boolean = gone || editing == null || mayLeave()

    private fun cancel() {
        if (mayLeave()) dismiss()
    }

    private fun describe() = DescriptionSheet(context, look).show(remarks) { text -> set { remarks = text } }

    // The CoT remarks: the DTG, then [text], the description by default.
    private fun sent(text: String? = remarks): String = Remarks.sent(dtg, text)

    // The tool's name, or Edit's header while it edits a mark: Edit a copy places a new mark, so it is the tool's again.
    private fun title(): String = editing?.header ?: tool.label

    private fun render() {
        dialog?.let { look.retitle(it, title()) }
        rows.removeAllViews()
        val edit = editing
        if (edit?.shape == true) return renderShape(edit)
        val orbat = tool.orbat()
        owning = MarkUnit.of(orbat, tool.settings.myUnitId(), pickedUnit, own = favourite?.unit?.takeIf { kind.catalogue == null })
        if (tool.identities.size > 1) {
            val options = tool.identities.map { labels.identity(it) to labels.colour(it) }
            rows.addView(look.segmented(options, tool.identities.indexOf(symbol.identity)) { setIdentity(tool.identities[it]) })
        }
        if (tool.kinds.isNotEmpty() && edit == null) {
            val options = tool.kinds.map { context.getString(it.label) to Look.LIGHT }
            // Apart from the slider above it: a different question, what kind of mark, not whose.
            rows.addView(
                look.segmented(options, tool.kinds.indexOf(kind), enabled = { tool.kinds[it].built }) { switchKind(tool.kinds[it]) },
                look.rowParams().apply { if (tool.identities.size > 1) topMargin = look.dp(KIND_GAP_DP) },
            )
        }
        // Above the marker, as on the map: its name; then its description, after its fixed DTG.
        (nameRow.parent as? ViewGroup)?.removeView(nameRow)
        rows.addView(nameRow, look.rowParams())
        rows.addView(descriptionRow(context, look, dtg, remarks, ::describe), look.rowParams())

        // Beside the marker, row by row: whose it is, on Friendly; then what the kind of mark has.
        val left = mutableListOf<View>()
        val right = mutableListOf<View>()
        if (tool.showsOwnership) {
            // Without my unit, the cell asks for it, outlined, rather than guess one.
            val unitValue = if (owning.asks) context.getString(R.string.pick_your_unit) else owning.unit?.let(orbat::label) ?: NONE
            left +=
                look.cell(
                    context.getString(R.string.owning_unit),
                    unitValue,
                    ::chooseUnit,
                    selected = owning.asks,
                    lines = UNIT_LINES,
                    compact = true,
                )
            right += look.cell(context.getString(R.string.owner), owner ?: NONE, ::chooseOwner, lines = UNIT_LINES, compact = true)
        }
        val tile = if (kind.catalogue != null) renderPosition(left, right) else renderUnit(left, right)
        rows.addView(look.beside(left, tile, right), look.rowParams())

        edit?.at?.let { rows.addView(position(it), look.rowParams()) }

        // MGRS places a point; a line or an area is drawn.
        val point = kind.catalogue == null || graphic.geometry == Geometry.POINT
        val mgrs = if (point) look.chip(context.getString(if (typedAt == null) R.string.mgrs else R.string.mgrs_set), ::askMgrs) else null
        val strong =
            if (edit == null) {
                look.chip(context.getString(R.string.place), ::place, Look.Kind.STRONG, large = true)
            } else {
                look.chip(context.getString(R.string.save), ::save, Look.Kind.STRONG, large = true)
            }
        buttons(listOfNotNull(look.cancel(::cancel), mgrs), strong, edit?.caption)
    }

    // A line, an area or a route in Edit: its name, description and state; ATAK's own editor changes its shape. Its state
    // takes the place a point's MGRS has.
    private fun renderShape(edit: Editing) {
        (nameRow.parent as? ViewGroup)?.removeView(nameRow)
        rows.addView(nameRow, look.rowParams())
        rows.addView(descriptionRow(context, look, dtg, remarks, ::describe), look.rowParams())
        buttons(
            listOf(look.cancel(::cancel), statusPill()),
            look.chip(context.getString(R.string.save), ::save, Look.Kind.STRONG, large = true),
            edit.caption,
            SHAPE_SAVE_WEIGHT,
        )
    }

    /**
     * Cancel and MGRS, or a shape's state, then Place or Save, [strong], taller and the widest, [weight] to their 1;
     * Edit's [caption] under them.
     */
    private fun buttons(
        others: List<View>,
        strong: View,
        caption: String?,
        weight: Float = STRONG_WEIGHT,
    ) {
        val row =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false
                others.forEach { addView(it, look.cellParams(1f)) }
                addView(strong, look.cellParams(weight))
            }
        actions.removeAllViews()
        actions.addView(row, look.rowParams())
        caption?.let { actions.addView(look.caption(it).apply { gravity = Gravity.CENTER }, look.rowParams()) }
    }

    // Where the mark is: a tap enters draw mode, and the new spot waits for Save; cancelling keeps the old one.
    private fun position(at: GeoPoint): View {
        val to = moved
        val text =
            if (to == null) {
                context.getString(R.string.edit_position)
            } else {
                context.getString(R.string.edit_moved, context.getString(R.string.metres, at.distanceTo(to).toInt()))
            }
        return look.lineRow("$TARGET  $text", to != null, ::move, compact = true)
    }

    private fun move() {
        val window = dialog ?: return
        window.hide()
        val back = { if (!gone) window.show() }
        tool.drawMode.start(symbol.sidc, symbol.isAirborne, speeds = !symbol.isControl, onCancel = back) { at, faces, moving ->
            set {
                moved = at
                typedAt = null
                heading = faces ?: heading
                speed = moving
            }
            back()
        }
    }

    /** Save in Edit: the mark changes in place, its uid and DTG kept; Save says where the change goes. */
    private fun save() {
        val edit = editing ?: return
        val name = nameField.text.toString().trim()
        if (name.isNotEmpty() && !isMarkName(name)) return toast(R.string.bad_name)
        val copying: (() -> Unit)? = if (edit.shape) null else ::copy
        edit.locked()?.let { feed -> return LockSheet.show(context, look, feed, copying) }
        if (edit.shape) {
            edit.saveShape(name.ifEmpty { null }, sent(), graphicStatus)
            return dismiss()
        }
        val at = moved ?: typedAt ?: edit.at ?: return
        val mark =
            Mark(
                symbol,
                defaultName(),
                edit.uid,
                name.ifEmpty { null },
                equipment?.type ?: ownType,
                heading,
                speed,
                owner,
                unitId,
                spot,
                activity.takeIf { !own() },
                remarks = sent(),
            )
        edit.save(mark, at)
        dismiss()
    }

    /** Edit a copy: the same popup, now on a new mark only here, at the same spot, with the edits and a DTG of now. */
    fun copy() {
        val edit = editing ?: return
        typedAt = moved ?: typedAt ?: edit.at
        placedAt = CoordinatedTime.currentTimeMillis()
        dtg = engine.dtg(placedAt)
        editing = null
        favourite = favourite?.copy(uid = null, unit = null)
        render()
    }

    /** Whether the state is the item's own, a position's, a line's or an area's, rather than its symbol's. */
    private fun graphical(): Boolean = kind.catalogue != null || editing?.shape == true

    private var status: Status
        get() = if (graphical()) graphicStatus else symbol.status
        set(value) {
            if (graphical()) graphicStatus = value else symbol = symbol.copy(status = value)
        }

    /** Whether the popup asks what the unit is doing: someone else's units, people, vehicles and drones. */
    private fun acts(): Boolean = kind == Kind.UNIT && editing?.shape != true && !own() && !symbol.isControl

    /**
     * The state, and what the unit is doing where that is asked, behind one pill: "Present ›", or "Present" over
     * "Moving ›".
     */
    private fun statusPill(): View {
        val doing = activity?.takeIf { acts() }?.let(labels::activity)
        return look.pill(listOfNotNull(labels.status(status), doing).joinToString("\n") + " ›", ::chooseStatus)
    }

    /**
     * The state, and what the unit is doing where that is asked, on a sheet over the popup: a tap on either sets it and
     * closes the sheet; a tap on the activity set clears it.
     */
    private fun chooseStatus() {
        lateinit var sheet: Dialog
        val done = { change: () -> Unit ->
            sheet.dismiss()
            set(change)
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val states = Status.entries.map { labels.status(it) to Look.LIGHT }
        body.addView(
            // Toggles only to hear a tap on the state set, which closes the sheet; a state is never cleared.
            look.segmented(states, Status.entries.indexOf(status), toggles = true) { i ->
                val picked = Status.entries[i]
                if (picked == status) sheet.dismiss() else done { status = picked }
            },
        )
        if (acts()) {
            val doing = Activity.entries.map { labels.activity(it) to Look.LIGHT }
            body.addView(
                look.segmented(doing, Activity.entries.indexOf(activity), toggles = true) { i ->
                    done { activity = Activity.entries[i].takeIf { it != activity } }
                },
                look.rowParams(),
            )
        }
        sheet = look.sheet(body, WIDTH_DP, context.getString(R.string.status)) // the popup's, so knobs keep their width
    }

    /** Its size and state, then its modifiers and equipment, into [left] and [right]; the symbol's tile. */
    private fun renderUnit(
        left: MutableList<View>,
        right: MutableList<View>,
    ): View {
        // The size mark, as APP-6 draws it: an echelon, or how many on equipment and air; hidden, but kept, without one.
        val mark = if (symbol.set.sizing == Sizing.COUNT) labels.count(symbol.count) else labels.size(symbol.echelon)
        left +=
            look.pill(mark.ifEmpty { context.getString(R.string.size) }, ::chooseSize, muted = mark.isEmpty(), mark = true).apply {
                visibility = if (symbol.set.sizing != Sizing.NONE) View.VISIBLE else View.INVISIBLE
            }
        right += statusPill()
        val set = symbol.modifiers.joinToString(" · ", transform = labels::modifierShort)
        val modifiers =
            look.cell(
                context.getString(R.string.modifiers),
                set.ifEmpty { NONE },
                ::chooseModifiers,
                selected = set.isNotEmpty(),
                lines = MODIFIER_LINES, // up to five short words: the indicators, then a sector modifier in each sector
                compact = true,
            )
        modifiers.visibility = if (symbol.offered.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        val kitValue = equipment?.let(labels::equipment) ?: ownType
        val kit =
            look.cell(
                context.getString(R.string.equipment),
                kitValue ?: NONE,
                ::chooseEquipment,
                selected = kitValue != null,
                lines = EQUIPMENT_LINES, // "Tila-auto / bussi" whole
                compact = true,
            )
        kit.visibility = if (symbol.isControl) View.INVISIBLE else View.VISIBLE
        left += modifiers
        right += kit
        return look.tile(symbol.sidc, "${label()} ›", ICON_DP, hero = true, onClick = ::pickSymbol)
    }

    /**
     * A post's view all round, a fighting or firing position's firing area, or a patrol line's colour, and its state,
     * into [left] and [right]; the item's tile.
     */
    private fun renderPosition(
        left: MutableList<View>,
        right: MutableList<View>,
    ): View {
        val fires = graphic.firingArea
        val view =
            if (graphic.coloured && own()) {
                look.cell(context.getString(R.string.colour), SWATCH, ::chooseColour, tint = colour, compact = true)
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
                    compact = true,
                )
            }
        view.visibility = if (graphic.sees || fires || (graphic.coloured && own())) View.VISIBLE else View.INVISIBLE
        left += view
        right += statusPill()
        return graphicTile(graphic, hero = true, onClick = ::pickSymbol)
    }

    /**
     * An item's icon as the map shows it: its APP-6D symbol, the symbol table's picture of an APP-6D line or area, a
     * unit's own purple spot, or a sample of a plain line: a fighting position's teeth, a patrol's colour.
     */
    private fun graphicTile(
        item: Graphic,
        hero: Boolean = false,
        selected: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val label = if (hero) "${labels.graphic(item)} ›" else labels.graphic(item)
        val symbol = item.symbol(this.symbol.identity)?.copy(status = graphicStatus)
        val size = if (hero) ICON_DP else TILE_DP
        val stroke = {
            val ink = ink(item) ?: Look.ACCENT
            look.strokeTile(
                item.geometry == Geometry.AREA,
                lineStyle(item),
                label,
                size,
                hero,
                selected,
                ink,
                when {
                    item.hasGatheringPoint -> Look.Mark.TEETH
                    item.arrow -> Look.Mark.ARROW
                    item.navigable -> Look.Mark.ENDS
                    else -> Look.Mark.NONE
                },
                onClick,
            )
        }
        return when {
            item.internal -> {
                look.tile("", label, size, hero, selected, look.dot(PURPLE), onClick = onClick)
            }

            symbol == null -> {
                stroke()
            }

            item.geometry == Geometry.POINT -> {
                look.tile(symbol.sidc, label, size, hero = hero, selected = selected, onClick = onClick)
            }

            else -> {
                val preview = engine.preview(symbol.sidc, look.dp(size))
                preview?.let { look.tile(symbol.sidc, label, size, hero, selected, it, onClick = onClick) } ?: stroke()
            }
        }
    }

    /** A patrol line's colour, as swatches: one tap. */
    private fun chooseColour() =
        choose(PATROL_COLOURS.size / 2, R.string.colour) { done ->
            PATROL_COLOURS.map { c ->
                look.tile("", "", SWATCH_DP, selected = c == colour, icon = look.dot(c, SWATCH_DP)) { done { colour = c } }.apply {
                    contentDescription = String.format(Locale.ROOT, "#%06X", c and RGB)
                }
            }
        }

    /** One sheet: what this device used recently, then every item under its group's heading; each is one tap. */
    private fun chooseGraphic() {
        lateinit var sheet: Dialog
        val pick = { item: Graphic ->
            sheet.dismiss()
            set { graphic = item }
        }
        val tile = { item: Graphic -> graphicTile(item, selected = item == graphic) { pick(item) } }
        val recent =
            labels.recent() to
                tool.settings
                    .recentGraphics()
                    .filter { it.catalogue == kind.catalogue && it.placeableBy(symbol.identity) }
                    .take(RECENT_SHOWN)
                    .map(tile)
        val groups =
            Graphic.entries
                .filter { it.catalogue == kind.catalogue && it.placeableBy(symbol.identity) }
                .groupBy { it.group }
                .map { (group, items) -> labels.group(group) to items.map(tile) }
        val body = ScrollView(context).apply { addView(look.sections(listOf(recent) + groups, GRAPHIC_COLUMNS)) }
        sheet = look.sheet(body, CHOICE_WIDTH_DP, context.getString(kind.label))
    }

    /**
     * What a mark is called without a typed name. A position is named by its abbreviation and its unit, e.g.
     * `OP 1R/1J`, so the map shows whose it is; anything else by [label].
     */
    private fun defaultName(): String {
        if (kind.catalogue == null) return label()
        if (!own()) return graphic.short // the enemy's position is not my unit's
        return listOfNotNull(graphic.short, unitLabel()).joinToString(" ")
    }

    /** Whether the mark is our own side's: only then does it carry the unit's name, colours and follow-ups. */
    private fun own(): Boolean = symbol.identity == Identity.FRIEND

    /** The colour [item] is drawn in: a patrol's chosen colour, the side's colour, or null for friendly blue. */
    private fun ink(item: Graphic): Int? = if (own()) colour.takeIf { item.coloured } else labels.lineColour(symbol.identity)

    /** What a catalogue offers first: what this device placed from it last, or its first item. */
    private fun firstOf(
        catalogue: Catalogue,
        identity: Identity = symbol.identity,
    ): Graphic {
        val offered = { item: Graphic -> item.catalogue == catalogue && item.placeableBy(identity) }
        return tool.settings.recentGraphics().firstOrNull(offered) ?: Graphic.entries.first(offered)
    }

    private fun unitLabel(): String? = tool.orbat().let { orbat -> orbat.unit(unitId)?.let(orbat::label) }

    /**
     * Positions, routes and areas offer the last one used there; Unit keeps what was picked in it, and an ORBAT unit
     * picked is again the mark's unit.
     */
    private fun switchKind(next: Kind) =
        set {
            kind = next
            val catalogue = next.catalogue
            if (catalogue != null) graphic = firstOf(catalogue) else favourite?.unit?.let { pickedUnit = it }
        }

    /**
     * What the mark is called without a name: the equipment when it changed the symbol, the type, or the affiliation. A
     * built-in type shows in the user's language; for [data], the recents, it keeps its English label.
     */
    private fun label(data: Boolean = false): String =
        equipment?.takeIf { changed() }?.let(labels::equipment)
            ?: favourite?.let { if (data) it.label else labels.favourite(it) }
            ?: labels.identity(symbol.identity)

    /** The sector modifiers the picked type brought, which are part of what it is, e.g. refugees. */
    private fun given(): Set<SectorModifier> = favourite?.symbol?.sectors.orEmpty()

    /** The symbol picked, or the plain one. */
    private fun base(): MilSymbol = favourite?.symbol ?: MilSymbol(symbol.identity, SymbolSet.LAND_UNIT, "000000")

    private fun changed() = symbol.set != base().set || symbol.entity != base().entity

    private fun set(change: () -> Unit) {
        change()
        dirty = true
        render()
    }

    private fun setIdentity(identity: Identity) =
        set {
            symbol = symbol.reidentified(identity, given()) // no enemy's HQ left hidden on an unknown
            // Equipment the new identity's list lacks, a Shahed on a neutral, stays as a type written in; one that made
            // the symbol what it is stays as it is.
            val kit = equipment
            if (kit != null && kit !in Equipment.forSymbol(symbol) && !changed()) {
                ownType = kit.type
                equipment = null
            }
            kind.catalogue?.let { if (!graphic.placeableBy(identity)) graphic = firstOf(it, identity) }
        }

    /** A friendly unit mark is nearly always an ORBAT unit: the tree first, other types a row away. */
    private fun pickSymbol() {
        if (editing != null && (symbol.isControl || spot != null)) return // a position or a unit's own point stays what it is
        if (kind.catalogue != null) return chooseGraphic()
        val orbat = tool.orbat()
        if (!tool.picksUnits || orbat.units.isEmpty()) return pickType()
        UnitPicker(context, look).show(orbat, favourite?.unit ?: unitId, context.getString(R.string.other_type) to ::pickType) { unit ->
            take(Favourite(unit.symbol, orbat.label(unit), unit.markUid, unit.id))
        }
    }

    private fun pickType() = SymbolPicker(context, look).show(tool.favourites(symbol.identity), symbol.identity, ::take)

    private fun take(picked: Favourite) =
        set {
            val given = given() // what the type picked before brought
            favourite = picked
            picked.unit?.let { pickedUnit = it } // an ORBAT unit is its own unit
            // A type keeps the size and modifiers already set, where offered for it; an ORBAT unit brings its own.
            symbol = symbol.retyped(picked.symbol, given)
            equipment = null
            ownType = null
        }

    /** The mark's unit, picked a level at a time; where the cell asked for mine, the one picked is my unit from now on. */
    private fun chooseUnit() {
        val orbat = tool.orbat()
        if (orbat.units.isEmpty()) return
        val mine = owning.asks // what the cell showed, not what the ORBAT says now
        UnitPicker(context, look).show(orbat, unitId, null) { unit ->
            if (mine) tool.settings.setMyUnitId(unit.id)
            set { pickedUnit = unit.id }
        }
    }

    /** Me first, then the users ATAK knows; "…" writes a callsign in. */
    private fun chooseOwner() {
        val people = (listOfNotNull(engine.myCallsign()) + engine.contactCallsigns()).filter(::isMarkName).distinct().take(MAX_PEOPLE)
        choose(2, R.string.owner) { done ->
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
        look.ask(context.getString(R.string.owner_own), owner.orEmpty()) { text ->
            val ok = isMarkName(text)
            if (ok) set { owner = text } else toast(R.string.bad_name)
            ok
        }

    /** An echelon on units and civilians, how many on equipment and air. */
    private fun chooseSize() = if (symbol.set.sizing == Sizing.COUNT) chooseCount() else chooseEchelon()

    /** How many, in the order the sheet shows: none, 1 to 9 at one tap, and "…" to write up to 999 in. */
    private fun chooseCount() =
        choose(COUNT_COLUMNS, R.string.size) { done ->
            val quick =
                (listOf(null) + (1..QUICK_COUNTS)).map { n ->
                    val kind = if (n == symbol.count) Look.Kind.STRONG else Look.Kind.PLAIN
                    look.chip(n?.toString() ?: NONE, { done { symbol = symbol.copy(count = n) } }, kind)
                }
            val typed = if ((symbol.count ?: 0) > QUICK_COUNTS) Look.Kind.STRONG else Look.Kind.PLAIN
            quick +
                look.chip("…", {
                    done {}
                    askCount()
                }, typed)
        }

    private fun askCount() =
        look.ask(context.getString(R.string.count_own), symbol.count?.toString().orEmpty(), digits = true) { text ->
            val count = countOf(text)
            val ok = text.isEmpty() || count != null
            if (ok) set { symbol = symbol.copy(count = count) } else toast(R.string.bad_count)
            ok
        }

    /** The symbol drawn at each size, smallest first, named under it, so one dot reads Patrol and two Squad. */
    private fun chooseEchelon() =
        choose(SIZE_COLUMNS, R.string.size) { done ->
            labels.sizes.map { echelon ->
                val sized = symbol.copy(echelon = echelon)
                look.tile(sized.sidc, labels.sizeName(echelon), SIZE_ICON_DP, selected = echelon == symbol.echelon) {
                    done { symbol = sized }
                }
            }
        }

    /** What fits the symbol, then "…" to write the type in. */
    private fun chooseEquipment() {
        val fits = Equipment.forSymbol(symbol)
        val options = if (Equipment.GENERAL in fits) fits else listOf(null) + fits
        choose(2, R.string.equipment) { done ->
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

    /**
     * What is offered for the symbol's identity and set, the indicators, sector 1's and sector 2's each in rows of their
     * own: a toggle, applied at once. Indicators combine; a sector modifier replaces the one set in its rows. OK closes.
     */
    private fun chooseModifiers() {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog

        fun fill() {
            body.removeAllViews()
            symbol.offered.groupBy { (it as? SectorModifier)?.sector }.values.forEach { slot ->
                val toggles =
                    slot.map { modifier ->
                        look.chip(labels.modifier(modifier), {
                            toggle(modifier)
                            fill()
                        }, if (modifier in symbol.modifiers) Look.Kind.STRONG else Look.Kind.PLAIN)
                    }
                body.addView(look.grid(toggles, MODIFIER_COLUMNS), look.rowParams())
            }
            body.addView(look.chip(context.getString(R.string.ok), { sheet.dismiss() }, Look.Kind.QUIET), look.rowParams())
        }
        fill()
        sheet = look.sheet(body, CHOICE_WIDTH_DP, context.getString(R.string.modifiers))
    }

    /**
     * [modifier] toggled. Where that drops a sector modifier the picked type brought, the type no longer names the mark:
     * the favourite that does takes its place, the one that brings the most, e.g. Aid organisation for refugees turned
     * aid organisation, or else ATAK's own name for it.
     */
    private fun toggle(modifier: Modifier) =
        set {
            symbol = symbol.toggled(modifier)
            val picked = favourite
            if (editing == null && picked != null && picked.unit == null && !symbol.isOf(picked.symbol)) {
                val type = symbol.type.copy(sectors = symbol.sectors intersect picked.symbol.sectors)
                favourite = tool
                    .favourites(symbol.identity)
                    .filter { symbol.isOf(it.symbol) }
                    .maxByOrNull { it.symbol.sectors.size }
                    ?: Favourite(type, tableSymbol(type.sidc)?.fullName?.takeIf(::isMarkName) ?: labels.identity(symbol.identity))
            }
        }

    private fun askMgrs() =
        look.ask(context.getString(R.string.mgrs), typedMgrs) { text ->
            val mgrs = parseMgrs(text)
            val point = mgrs?.let(::convertMgrs)
            val ok = text.isEmpty() || point?.isValid == true
            if (ok) {
                set {
                    typedAt = point
                    typedMgrs = mgrs.orEmpty()
                    moved = null // the latest of a typed and a drawn spot counts
                }
            } else {
                toast(R.string.bad_mgrs)
            }
            ok
        }

    /** ATAK's point for a checked MGRS reference, or null where its converter still fails. */
    private fun convertMgrs(mgrs: String): GeoPoint? =
        try {
            CoordinateFormatUtilities.convert(mgrs, CoordinateFormat.MGRS)
        } catch (ignored: RuntimeException) {
            null
        }

    /** The equipment type written in, for what the list does not have. */
    private fun askType() =
        look.ask(context.getString(R.string.equipment_own), ownType.orEmpty()) { text ->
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
    private fun place() {
        val name = nameField.text.toString().trim()
        if (name.isNotEmpty() && !isMarkName(name)) return toast(R.string.bad_name)
        dismiss()
        if (kind.catalogue != null) return placeGraphic(name.ifEmpty { null })
        val mark =
            Mark(
                symbol,
                defaultName(),
                favourite?.uid ?: engine.newUid(),
                name.ifEmpty { null },
                equipment?.type ?: ownType,
                heading, // an edit's copy keeps where it faced, its own point its colour
                speed,
                owner = owner,
                unit = unitId,
                colour = spot,
                activity = activity.takeIf { !own() },
                remarks = sent(),
                placed = placedAt,
            )
        // Recents keep the type and its size, in English, and none of what was set for this sighting alone.
        val placed = { tool.placed(symbol.remembered(given()), label(data = true), equipment, ownType, favourite?.unit) }
        val typed = typedAt
        if (typed != null) {
            engine.place(mark, typed)
            placed()
            return
        }
        tool.drawMode.start(symbol.sidc, symbol.isAirborne, speeds = !symbol.isControl) { at, faces, moving ->
            engine.place(mark.copy(heading = faces, speed = moving), at)
            placed()
        }
    }

    /**
     * A point by a tap or MGRS, a line or an area with the pen; a route as ATAK's own. Then a post's view all round, or
     * a fighting or firing position's firing area, and a fighting position's Y-piste; after a halt or a rest, its
     * units' fighting positions. Everything one placement puts on the map is one set.
     */
    private fun placeGraphic(name: String?) {
        val item = graphic
        val setId = engine.newUid()
        val label = defaultName()
        val unit = unitLabel()
        tool.settings.recordGraphic(item)
        val symbol = item.symbol(this.symbol.identity)?.copy(status = graphicStatus)
        val fires = sight && item.firingArea
        val own = own()
        val ink = ink(item)
        if (item.geometry == Geometry.POINT && symbol != null) {
            val spot = if (item.internal) PURPLE else null // a peitepiste: for the unit itself, plainly not a symbol
            val mark =
                Mark(
                    symbol,
                    label,
                    engine.newUid(),
                    name,
                    item.type,
                    owner = owner,
                    unit = unitId,
                    colour = spot,
                    remarks = sent(),
                    placed = placedAt,
                )
            val put = { at: GeoPoint, heading: Int? ->
                val send = {
                    engine.place(mark.copy(heading = heading), at, setId)
                    if (sight && item.sees && !engine.showViewshed(mark.uid, at, SIGHT_RADIUS)) toast(R.string.sight_no_data)
                }
                if (!fires) {
                    send()
                } else {
                    // The position goes on the map with its firing area, or without one on Skip; Cancel places nothing.
                    tool.fire.start(listOf(at), (heading ?: 0).toDouble()) {
                        send()
                        it?.let { set -> placeFiringArea(set, name ?: label, setId, colour = ink) }
                    }
                }
            }
            typedAt?.let { return put(it, null) }
            tool.drawMode.start(symbol.sidc, airborne = false, speeds = false) { at, heading, _ -> put(at, heading) }
            return
        }
        val area = item.geometry == Geometry.AREA
        tool.pen.start(closed = area) { points ->
            if (item.navigable) {
                return@start engine.placeRoute(points, name ?: label, engine.newUid(), owner, unitId, setId, sent(), placedAt)
            }
            val send = { line: List<GeoPoint> ->
                val drawn =
                    when {
                        item.arrow -> reshaped(line, ::arrow)
                        item.axis -> reshaped(line, ::axis)
                        item.supportByFire -> reshaped(line) { supportByFire(it, ahead(line)) }
                        else -> line
                    }
                val designation = if (item.prefixed) (name ?: unit?.takeIf { own }).orEmpty() else null
                val identity = this.symbol.identity
                engine.placeShape(
                    MarkShape(
                        drawn,
                        area,
                        symbol,
                        lineStyle(item),
                        label,
                        engine.newUid(),
                        name,
                        owner,
                        unitId,
                        ink,
                        designation,
                        identity,
                        sent(),
                        placedAt,
                    ),
                    setId,
                )
                // Our own follow-ups: a fighting position's Y-piste, and a halt's positions for the units under it.
                if (own && item.hasGatheringPoint) placeGatheringPoint(unit, setId)
                if (own && item.stationsUnits) stationUnits(unitId?.let { tool.orbat().children(it) }.orEmpty(), setId)
            }
            if (!fires) return@start send(points)
            // A fighting position's symbol shows its firing area's limits, so it goes on the map once they are set.
            tool.fire.start(points, ahead(points)) { set ->
                send(set?.symbol ?: points)
                set?.let { placeFiringArea(it, name ?: label, setId, colour = ink) }
            }
        }
    }

    /** A firing area's outline, part of its position's [setId], and the ground its position sees in it for this device. */
    private fun placeFiringArea(
        set: FireEditor.Result,
        name: String,
        setId: String,
        unit: String? = unitId,
        colour: Int? = null,
    ) {
        val label = "$AREA $name"
        engine.placeShape(
            MarkShape(
                set.outline,
                true,
                null,
                Shape.BASIC_LINE_STYLE_SOLID,
                label,
                engine.newUid(),
                owner = owner,
                unit = unit,
                colour = colour,
                remarks = sent(null),
                placed = placedAt,
            ),
            setId,
        )
        engine.showSeen(set.seen)
    }

    /**
     * After a halt or a rest: a fighting position, with its firing area, for each of [units], one after another, each
     * named for its unit (`AS 1R/1J`). Cancelling the pen ends the round.
     */
    private fun stationUnits(
        units: List<OrbatUnit>,
        setId: String,
    ) {
        val unit = units.firstOrNull() ?: return
        val name = tool.orbat().label(unit)
        val label = "${Graphic.FIGHTING_POSITION.short} $name"
        val style = lineStyle(Graphic.FIGHTING_POSITION)
        tool.pen.start(closed = false, prompt = context.getString(R.string.pen_prompt_unit, name)) { points ->
            tool.fire.start(points, ahead(points)) { set ->
                engine.placeShape(
                    MarkShape(
                        set?.symbol ?: points,
                        false,
                        null,
                        style,
                        label,
                        engine.newUid(),
                        owner = owner,
                        unit = unit.id,
                        remarks = sent(null),
                        placed = placedAt,
                    ),
                    setId,
                )
                set?.let { placeFiringArea(it, label, setId, unit.id) }
                stationUnits(units.drop(1), setId)
            }
        }
    }

    /** [line] redrawn on a flat map around its start: an arrow, or an axis as ATAK takes one. */
    private fun reshaped(
        line: List<GeoPoint>,
        shape: (List<Xy>) -> List<Xy>,
    ): List<GeoPoint> {
        val plane = Plane(line.first().latitude, line.first().longitude)
        return shape(line.map { plane.xy(it.latitude, it.longitude) }).map { GeoPoint(plane.lat(it), plane.lon(it)) }
    }

    /** Where a drawn line faces to start with: left of the way it was drawn, as when drawn left to right facing the enemy. */
    private fun ahead(line: List<GeoPoint>): Double {
        val a = line.first()
        val b = line.last()
        return normal(bearingDegrees(a.latitude, a.longitude, b.latitude, b.longitude) - QUARTER)
    }

    /** Right after a fighting position: its Y-piste, where the unit gathers before moving in. Cancel skips it. */
    private fun placeGatheringPoint(
        unit: String?,
        setId: String,
    ) {
        val symbol = Graphic.GATHERING_POINT.symbol(Identity.FRIEND) ?: return
        val label = listOfNotNull(Graphic.GATHERING_POINT.short, unit).joinToString(" ")
        tool.drawMode.start(symbol.sidc, airborne = false, speeds = false, prompt = R.string.prompt_gathering) { at, heading, _ ->
            engine.place(
                Mark(
                    symbol,
                    label,
                    engine.newUid(),
                    heading = heading,
                    owner = owner,
                    unit = unitId,
                    remarks = sent(null),
                    placed = placedAt,
                ),
                at,
                setId,
            )
        }
    }

    private fun lineStyle(item: Graphic): Int =
        when (item.style) {
            LineStyle.DASHED -> Shape.BASIC_LINE_STYLE_DASHED
            LineStyle.DOTTED -> Shape.BASIC_LINE_STYLE_DOTTED
            LineStyle.SOLID, null -> Shape.BASIC_LINE_STYLE_SOLID
        }

    /**
     * A sheet of [cells] in [columns] under [title]; a cell calls `done { change }` to apply its change and close the
     * sheet.
     */
    private fun choose(
        columns: Int,
        title: Int,
        cells: (done: (() -> Unit) -> Unit) -> List<View>,
    ) {
        lateinit var sheet: Dialog
        val done: (() -> Unit) -> Unit = { change ->
            sheet.dismiss()
            set(change)
        }
        // A long list, such as a whole company's units, scrolls inside the sheet.
        sheet =
            look.sheet(ScrollView(context).apply { addView(look.grid(cells(done), columns)) }, CHOICE_WIDTH_DP, context.getString(title))
    }

    private fun toast(message: Int) = Toast.makeText(MapView.getMapView().context, context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val SIGHT_RADIUS = 2000.0 // metres
        const val SIGHT_LABEL = "2 km"
        const val KIND_GAP_DP = 14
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
        const val GRAPHIC_COLUMNS = 3
        const val TILE_DP = 40
        const val WIDTH_DP = 400
        const val CHOICE_WIDTH_DP = 360
        const val ICON_DP = 52
        const val STRONG_WEIGHT = 2f // Place as wide as Cancel and MGRS
        const val SHAPE_SAVE_WEIGHT = 1.25f // still the widest, and "Anticipated ›" fits whole beside it
        const val SIZE_ICON_DP = 40
        const val SIZE_COLUMNS = 3 // nine sizes, three by three
        const val QUICK_COUNTS = 9
        const val COUNT_COLUMNS = 4 // none, 1 to 9 and "…": three rows
        const val MODIFIER_COLUMNS = 2
        const val MODIFIER_LINES = 3
        const val EQUIPMENT_LINES = 2
        const val UNIT_LINES = 2 // "Valitse yksikkösi", or a long callsign, whole
        const val NAME_MAX = 24
        const val MAX_PEOPLE = 11 // and "…": six rows
        const val NONE = "—"
        const val TARGET = "⌖"
    }
}
