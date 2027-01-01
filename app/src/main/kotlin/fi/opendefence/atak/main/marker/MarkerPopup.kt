package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.graphics.Color
import android.text.InputFilter
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.handoff.MarkOpenState
import fi.opendefence.atak.main.core.inbox.MapArea
import fi.opendefence.atak.main.core.inbox.MapFit
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.MarkDraft
import fi.opendefence.atak.main.core.item.MarkUnit
import fi.opendefence.atak.main.core.item.PlacementPlan
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.SideDraft
import fi.opendefence.atak.main.core.item.SideDrafts
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.item.parseMgrs
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.symbol.Catalogue
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Modifier
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Sides
import fi.opendefence.atak.main.core.symbol.Sizing
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.countOf
import java.util.Locale

/**
 * The marker popup: the side slider, Friendly, Neutral, Unknown and Enemy; the name above the marker; the marker in the
 * middle (tap it for favourites or search), its size mark above it, modifiers left, equipment right, state below; then
 * Cancel, MGRS and Place. Only what fits the symbol is shown. It opens on Unknown, on the type placed last there, if
 * there is one. Place goes to draw mode, or straight onto a typed MGRS. [editing] opens it on a mark of mine instead,
 * with Save. [ask] opens it for a family plugin's `P.MARK_OPEN` instead: on the Enemy side, the plugin's line under the
 * header and its point as the typed MGRS, so Place puts the mark straight there; [Asked.done] hears the end once. Upright,
 * that popup sits at the bottom of the screen, and once it is laid out the map moves once, so the point and the circle
 * of its error radius show above it; where the popup leaves no room, the map stays as it is.
 */
internal class MarkerPopup(
    private val tool: MarkerTool,
    private var editing: Editing? = null,
    private val ask: Asked? = null,
) {
    /**
     * What a plugin asked (`contract/IN-ATAK.md`, `P.MARK_OPEN`): the [at] point, its [line] of words, and [done], told
     * once how it ended: placed, with the mark's uid when it is one mark, or cancelled.
     */
    class Asked(
        val at: GeoPoint,
        val line: String,
        val done: (MarkOpenState, String?) -> Unit,
    )

    private val context = tool.context
    private val engine = tool.engine
    private val look = engine.look
    private val labels = MarkerLabels(context)
    private val fly = MapFly(look)

    private var dialog: Dialog? = null

    private var kind: Kind = Kind.UNIT

    // The sides the slider offers, as the popup opens: Edit a copy keeps the mark's, as Edit does.
    private val sides = Sides.offered(editing?.identity)

    // What the mark is: its symbol, the type picked and its equipment; whose it is, below. The other side's mark,
    // friendly or a contact, waits [away] as it was left.
    private val opened = opening(if (ask != null) Identity.HOSTILE else Sides.START)
    private var draft = opened.draft
    private var away: SideDraft? = null
    private val symbol: MilSymbol get() = draft.symbol
    private val favourite: Favourite? get() = draft.favourite
    private val equipment: Equipment? get() = draft.equipment
    private val ownType: String? get() = draft.ownType
    private var typedAt: GeoPoint? = ask?.at
    private var typedMgrs = ask?.at?.let(::mgrsOf).orEmpty()

    // A kind with a catalogue (Position, Route): what it places, in what state, and whether to show what it sees.
    private var graphic: Graphic = firstOf(Catalogue.POSITION)
    private var graphicStatus = Status.PRESENT
    private var sight = true

    // The Activity of a SALUTE report (size, activity, location, unit, time, equipment) for someone else's unit: what it
    // is doing, if the user says; one tap, and optional.
    private var activity: Activity? = null
    private var colour = PATROL_COLOURS.first() // a patrol line's

    // The unit picked for the mark, an ORBAT unit being its own; MarkUnit makes it the unit the mark is filed under, as
    // the popup last showed it, so Place files what the cell said. The owner is me by default.
    private var pickedUnit: String? = opened.unit
    private var owning = MarkUnit(null, asks = false)
    private val unitId: String? get() = owning.unit?.id
    private var owner: String? = opened.owner

    // Edit: the mark's own unit as it came, which Save keeps where the popup shows no Unit cell, as on an enemy report.
    private var keptUnit: String? = null

    // Kept across renders, so typing is not lost when something else changes. Left empty, the mark takes its type's name.
    private val nameField =
        look.field(context.getString(R.string.name_hint)).apply {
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

    // The plugin's ask, answered once: Place hands it to the mark's placing, any other close is a cancel.
    private var answered = false
    private var placing = false
    private val undone: (() -> Unit)? = ask?.let { { answer(MarkOpenState.CANCELLED) } }

    // The sheet's views, built from the draft; what a tap on them does is the popup's.
    private val renderer = SheetRenderer(context, engine, labels, nameRow)
    private val actions =
        SheetActions(
            side = ::setIdentity,
            kind = ::switchKind,
            describe = ::describe,
            size = ::chooseSize,
            status = ::setStatus,
            shapeStatus = { status -> set { graphicStatus = status } },
            activity = { doing -> set { activity = doing.takeIf { it != activity } } },
            sight = { set { sight = !sight } },
            modifiers = ::chooseModifiers,
            equipment = ::chooseEquipment,
            symbol = ::pickSymbol,
            colour = ::chooseColour,
            unit = ::chooseUnit,
            owner = ::chooseOwner,
            move = ::move,
            mgrs = ::askMgrs,
            place = ::place,
            save = ::save,
            cancel = ::cancel,
        )

    // Where the placement stands once Place is tapped: it goes on after the sheet is gone.
    private var flow: PlacementFlow? = null

    init {
        editing?.let(::fill)
    }

    // The popup as the mark is now: whatever the item does not say keeps the popup's own value.
    private fun fill(edit: Editing) {
        val f = edit.fill
        val orbat = tool.orbat()
        val unit = orbat.units.firstOrNull { it.markUid == edit.uid }
        kind = Kind.UNIT
        val read = f.symbol ?: symbol.copy(identity = edit.identity)
        graphicStatus = f.status ?: Status.PRESENT
        spot = f.colour
        val type = Favourite(read.type, unit?.let(orbat::label) ?: f.name ?: labels.identity(read.identity), edit.uid, unit?.id)
        draft = MarkDraft.of(read, type, f.equipmentType)
        activity = f.observation?.activity
        keptUnit = f.observation?.unit
        // Without the Unit cell, a copy is a new report of mine, in my unit; with it, the copy keeps the mark's unit.
        if (own()) pickedUnit = f.observation?.unit ?: unit?.id
        f.observation?.owner?.let { owner = it }
        heading = f.heading
        remarks = f.remarks.orEmpty()
        dtg = f.dtg
        nameField.setText(f.name.orEmpty())
    }

    fun show() {
        dialog =
            look.sheet(
                renderer.content,
                WIDTH_DP,
                keyboard = WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN, // keyboard only for Name
                wideDp = WIDE_DP,
                top = renderer.top,
                onTurn = { render() },
                low = ask != null, // a plugin's point stays in view above it
                mayCancel = ::mayLeave,
                onClose = {
                    gone = true
                    if (!placing) answer(MarkOpenState.CANCELLED)
                },
            )
        render() // once the sheet is there, so it sets the title, or takes it away
        ask?.let(::showPoint)
    }

    // Once the popup is laid out, the map moves, once, so the asked point and the circle of its error radius fill the
    // map above it ([MapFit.markOpen]); none where the popup leaves no room, and the map stays: in its wide form, centred
    // over the map, and where only a sliver of map is left. The view is not put back: ODMain draws no circle, the
    // plugin draws its own.
    private fun showPoint(asked: Asked) {
        val sheet = dialog ?: return
        val decor = sheet.window?.decorView ?: return
        decor.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    decor.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    if (!gone) flyToPoint(sheet, asked)
                }
            },
        )
    }

    private fun flyToPoint(
        sheet: Dialog,
        asked: Asked,
    ) {
        if (look.wide(WIDTH_DP, WIDE_DP)) return // the wide popup is centred over the map: the map stays as it is
        val map = MapView.getMapView() ?: return
        val room = fly.room(map) ?: return
        val area = look.area(sheet) ?: return
        val origin = IntArray(2).also(map::getLocationOnScreen)
        val card = MapArea(area.left - origin[0], area.top - origin[1], area.right - origin[0], area.bottom - origin[1])
        val error = asked.at.ce
        val ce = if (error.isFinite()) error.toInt() else null
        val at = Point(asked.at.latitude, asked.at.longitude)
        fly.go(map, MapFit.markOpen(at, ce, room.open, card, room.focus, room.rotation, room.least))
    }

    fun dismiss() {
        gone = true // before draw mode's cancel can bring a hidden popup back
        dialog?.dismiss()
    }

    /** Ends the popup and the placement it started, if one is waiting for the user: draw mode, the pen or the firing area. */
    fun stop() {
        dismiss()
        flow?.stop()
    }

    // Tells the plugin that asked how it ended, once, and nothing else of it: never the point.
    private fun answer(
        state: MarkOpenState,
        uid: String? = null,
    ) {
        val asked = ask ?: return
        if (answered) return
        answered = true
        asked.done(state, uid)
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

    // Edit's header while it edits a mark; none while placing, so Edit a copy has none again.
    private fun title(): String? = editing?.header

    // [keepTop] keeps the sheet's top where it is, so the slider just tapped stays under the finger; anything else
    // centres it again, as the phone turning does. A popup a plugin opens at a point rests on the bottom edge: a side
    // change that adds a row lifts its top by the row, and the map is not fitted again.
    private fun render(keepTop: Boolean = false) {
        val wide = look.wide(WIDTH_DP, WIDE_DP)
        dialog?.let {
            look.retitle(it, title())
            look.keepTop(it, keepTop)
        }
        val edit = editing
        if (edit?.shape == true) return renderer.shape(edit, dtg, remarks, graphicStatus, actions, wide)
        val orbat = tool.orbat()
        owning =
            MarkUnit.of(
                orbat,
                tool.settings.myUnitId(),
                pickedUnit,
                own = favourite?.unit?.takeIf { kind.catalogue == null },
                published = tool.settings.inUse().unitsPublished,
            )
        renderer.mark(draftOf(orbat), actions, wide)
    }

    // The draft as the sheet shows it now.
    private fun draftOf(orbat: Orbat) =
        SheetDraft(
            kind = kind,
            edit = editing,
            ask = ask?.line,
            sides = sides,
            symbol = symbol,
            equipment = equipment,
            ownType = ownType,
            graphic = graphic,
            graphicStatus = graphicStatus,
            sight = sight,
            colour = colour,
            activity = activity,
            owner = owner,
            owning = owning,
            orbat = orbat,
            own = own(),
            label = label(),
            ink = ink(graphic),
            typedAt = typedAt,
            moved = moved,
            dtg = dtg,
            remarks = remarks,
        )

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
                symbol = symbol,
                label = defaultName(),
                uid = edit.uid,
                name = name.ifEmpty { null },
                type = draft.equipmentType,
                heading = heading,
                speed = speed,
                owner = owner,
                unit = owning.saved(own(), keptUnit),
                colour = spot,
                activity = activity.takeIf { !own() },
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
        draft = draft.asCopy()
        render()
    }

    private fun setStatus(status: Status) =
        set {
            if (kind.catalogue != null) graphicStatus = status else draft = draft.copy(symbol = symbol.copy(status = status))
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
        val tile = { item: Graphic ->
            renderer.graphicTile(item, symbol.identity, graphicStatus, ink(item), selected = item == graphic) { pick(item) }
        }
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
    private fun defaultName(): String = if (kind.catalogue == null) label() else graphic.name(unitLabel(), own())

    /** Whether the mark is friendly: only then does it carry the unit's name, colours and follow-ups. */
    private fun own(): Boolean = draft.own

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
        draft.label({ labels.equipment(it) }, { if (data) it.label else labels.favourite(it) }, { labels.identity(it) })

    private fun set(
        keepTop: Boolean = false,
        change: () -> Unit,
    ) {
        change()
        dirty = true
        render(keepTop)
    }

    // Among the contacts, the mark re-identified: no enemy's HQ left hidden on an unknown. To or from Friendly, the other
    // side's mark: the name, the description, the kind and the state stay as they are. The popup grows or shrinks
    // downward, the slider under the finger.
    private fun setIdentity(identity: Identity) =
        set(keepTop = true) {
            val next = SideDrafts(SideDraft(draft, pickedUnit, owner), away).picked(identity, ::opening)
            draft = next.shown.draft
            pickedUnit = next.shown.unit
            owner = next.shown.owner
            away = next.away
            kind.catalogue?.let { if (!graphic.placeableBy(identity)) graphic = firstOf(it, identity) }
        }

    // A side's mark before anything is picked for it: the unit mark placed last there, else a plain one, with my unit
    // and me.
    private fun opening(identity: Identity): SideDraft {
        val draft = tool.lastMade(identity) ?: MarkDraft.plain(identity)
        return SideDraft(draft, draft.favourite?.unit, engine.myCallsign()?.takeIf(::isMarkName))
    }

    /** A friendly unit mark is nearly always an ORBAT unit: the tree first, other types a row away. */
    private fun pickSymbol() {
        if (editing != null && (symbol.isControl || spot != null)) return // a position or a unit's own point stays what it is
        if (kind.catalogue != null) return chooseGraphic()
        val orbat = tool.orbat()
        if (!Sides.picksUnits(symbol.identity) || orbat.units.isEmpty()) return pickType()
        UnitPicker(context, look).show(orbat, favourite?.unit ?: unitId, context.getString(R.string.other_type) to ::pickType) { unit ->
            take(Favourite(unit.symbol, orbat.label(unit), unit.markUid, unit.id))
        }
    }

    private fun pickType() = SymbolPicker(context, look).show(tool.favourites(symbol.identity), symbol.identity, ::take)

    private fun take(picked: Favourite) =
        set {
            picked.unit?.let { pickedUnit = it } // an ORBAT unit is its own unit
            // A type keeps the size and modifiers already set, where offered for it; an ORBAT unit brings its own.
            draft = draft.took(picked)
        }

    /**
     * The mark's unit, picked a level at a time; where the cell asked for mine, the one picked is my unit from now on.
     * While no units are published no picker opens, and a toast says so: the built-in ORBAT is an example.
     */
    private fun chooseUnit() {
        val orbat = tool.orbat()
        if (orbat.units.isEmpty()) return
        if (!tool.settings.inUse().unitsPublished) return toast(R.string.no_units_published)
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
                    look.chip(n?.toString() ?: SheetRenderer.NONE, { done { draft = draft.copy(symbol = symbol.copy(count = n)) } }, kind)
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
            if (ok) set { draft = draft.copy(symbol = symbol.copy(count = count)) } else toast(R.string.bad_count)
            ok
        }

    /** The symbol drawn at each size, smallest first, named under it, so one dot reads Patrol and two Squad. */
    private fun chooseEchelon() =
        choose(SIZE_COLUMNS, R.string.size) { done ->
            labels.sizes.map { echelon ->
                val sized = symbol.copy(echelon = echelon)
                look.tile(sized.sidc, labels.sizeName(echelon), SIZE_ICON_DP, selected = echelon == symbol.echelon) {
                    done { draft = draft.copy(symbol = sized) }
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
                        done { draft = draft.equipped(option) }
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
        }
        fill()
        // On a phone on its side the toggles scroll; OK stays on screen.
        val ok = look.chip(context.getString(R.string.ok), { sheet.dismiss() }, Look.Kind.QUIET).apply { layoutParams = look.rowParams() }
        sheet = look.sheet(look.pinned(body, ok), CHOICE_WIDTH_DP, context.getString(R.string.modifiers))
    }

    /**
     * [modifier] toggled. Where that drops a sector modifier the picked type brought, the type no longer names the mark:
     * the favourite that does takes its place, the one that brings the most, e.g. Aid organisation for refugees turned
     * aid organisation, or else ATAK's own name for it.
     */
    private fun toggle(modifier: Modifier) =
        set {
            draft =
                draft.toggled(modifier, placing = editing == null, { tool.favourites(symbol.identity) }) { type ->
                    tableSymbol(type.sidc)?.fullName?.takeIf(::isMarkName) ?: labels.identity(type.identity)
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

    /** [point] as the typed MGRS the popup shows for it, or empty where ATAK's text is none. */
    private fun mgrsOf(point: GeoPoint): String =
        parseMgrs(CoordinateFormatUtilities.formatToString(point, CoordinateFormat.MGRS)).orEmpty()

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
            val typed = draft.typed(text)
            if (typed != null) set { draft = typed } else toast(R.string.bad_name)
            typed != null
        }

    /**
     * Place: the mark goes on the map at the typed MGRS, or where draw mode puts it, and its type into this side's
     * recents; a kind with a catalogue goes to [placeGraphic]. A name that cannot be used stops it. What goes on the map,
     * and in what order, is the placement's [PlacementPlan], which a [PlacementFlow] runs.
     */
    private fun place() {
        val name = nameField.text.toString().trim()
        if (name.isNotEmpty() && !isMarkName(name)) return toast(R.string.bad_name)
        placing = true // the plugin that asked hears how the placing ends, not that the popup closed
        dismiss()
        if (kind.catalogue != null) return placeGraphic(name.ifEmpty { null })
        val mark =
            Mark(
                symbol = symbol,
                label = defaultName(),
                uid = favourite?.uid ?: engine.newUid(),
                name = name.ifEmpty { null },
                type = draft.equipmentType,
                heading = heading, // an edit's copy keeps where it faced, its own point its colour
                speed = speed,
                owner = owner,
                unit = unitId,
                colour = spot,
                activity = activity.takeIf { !own() },
                remarks = sent(),
                placed = placedAt,
            )
        // Recents keep the type and its size, in English, and none of what was set for this sighting alone.
        val placed = { tool.placed(draft.remembered, label(data = true), equipment, ownType, favourite?.unit) }
        startPlacement(PlacementPlan.unitMark, MarkInput(mark, typedAt, placed))
    }

    /**
     * A point by a tap or MGRS, a line or an area with the pen; a route as ATAK's own. Then a post's view all round, or
     * a fighting or firing position's firing area, and a fighting position's Y-piste (gathering point); after a halt or a
     * rest, its units' fighting positions. Everything one placement puts on the map is one set.
     */
    private fun placeGraphic(name: String?) {
        val item = graphic
        val setId = engine.newUid()
        val label = defaultName()
        val unit = unitLabel()
        tool.settings.recordGraphic(item)
        val own = own()
        val below = unitId?.takeIf { item.stationsUnits }?.let { tool.orbat().children(it) }.orEmpty()
        val input =
            GraphicInput(
                identity = symbol.identity,
                status = graphicStatus,
                label = label,
                name = name,
                owner = owner,
                unit = unitId,
                unitLabel = unit,
                own = own,
                ink = ink(item),
                remarks = sent(),
                bare = sent(null),
                placedAt = placedAt,
                typedAt = typedAt,
            )
        startPlacement(PlacementPlan.of(item, setId, own, sight, below), input)
    }

    private fun startPlacement(
        plan: PlacementPlan,
        input: PlacementInput,
    ) {
        val running = PlacementFlow(tool, input, ::answer, undone)
        flow = running
        running.start(plan)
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
            set(change = change)
        }
        // A long list, such as a whole company's units, scrolls inside the sheet.
        sheet =
            look.sheet(ScrollView(context).apply { addView(look.grid(cells(done), columns)) }, CHOICE_WIDTH_DP, context.getString(title))
    }

    private fun toast(message: Int) = Toast.makeText(MapView.getMapView().context, context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val RGB = 0xFFFFFF
        const val SWATCH_DP = 36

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
        const val RECENT_SHOWN = 4
        const val GRAPHIC_COLUMNS = 3
        const val WIDTH_DP = 400
        const val WIDE_DP = 800 // on its side: two columns, each as wide as the popup upright
        const val CHOICE_WIDTH_DP = 360
        const val SIZE_ICON_DP = 40
        const val SIZE_COLUMNS = 3 // nine sizes, three by three
        const val QUICK_COUNTS = 9
        const val COUNT_COLUMNS = 4 // none, 1 to 9 and "…": three rows
        const val MODIFIER_COLUMNS = 2
        const val NAME_MAX = 24
        const val MAX_PEOPLE = 11 // and "…": six rows
    }
}
