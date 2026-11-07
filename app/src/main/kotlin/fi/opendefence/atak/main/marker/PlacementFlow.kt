package fi.opendefence.atak.main.marker

import android.graphics.Color
import android.widget.Toast
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Shape
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.fire.arrow
import fi.opendefence.atak.main.core.fire.axis
import fi.opendefence.atak.main.core.fire.axisBack
import fi.opendefence.atak.main.core.fire.normal
import fi.opendefence.atak.main.core.fire.supportByFire
import fi.opendefence.atak.main.core.handoff.MarkOpenState
import fi.opendefence.atak.main.core.item.PlacementPlan
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.relevance.bearingDegrees
import fi.opendefence.atak.main.core.symbol.Geometry
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LineStyle
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status

/** iOS purple, the colour of what is the unit's own: its cover point on the map, and its tile on the sheet. */
internal val PURPLE = Color.rgb(0xAF, 0x52, 0xDE)

/** ATAK's line style for [item]: a plain line's stroke. */
internal fun lineStyle(item: Graphic): Int =
    when (item.style) {
        LineStyle.DASHED -> Shape.BASIC_LINE_STYLE_DASHED
        LineStyle.DOTTED -> Shape.BASIC_LINE_STYLE_DOTTED
        LineStyle.SOLID, null -> Shape.BASIC_LINE_STYLE_SOLID
    }

/**
 * What the popup hands a placement at the Place tap: the draft as it stood, frozen, since the sheet is gone by the time
 * anything goes on the map.
 */
internal sealed interface PlacementInput {
    /** The MGRS the user typed, as a point: the mark goes there at once, without draw mode. */
    val typedAt: GeoPoint?
}

/** A unit mark, as the sheet made it, and what to remember of its type once it is on the map. */
internal class MarkInput(
    val mark: Mark,
    override val typedAt: GeoPoint?,
    val remember: () -> Unit,
) : PlacementInput

/** A graphic from a catalogue, and the values its follow-ups share. */
internal class GraphicInput(
    val identity: Identity,
    val status: Status,
    /** What it is called without a typed name. */
    val label: String,
    /** The typed name. */
    val name: String?,
    val owner: String?,
    /** The ORBAT unit's id, and its label as the map shows it. */
    val unit: String?,
    val unitLabel: String?,
    /** Whether it is our own side's. */
    val own: Boolean,
    /** The line's colour; null draws it friendly blue. */
    val ink: Int?,
    /** The CoT remarks of the item: its DTG, then its description. */
    val remarks: String,
    /** The CoT remarks of what goes with it: its DTG alone. */
    val bare: String,
    val placedAt: Long,
    override val typedAt: GeoPoint?,
) : PlacementInput

/**
 * Runs one [PlacementPlan] on the map, one step at a time: draw mode, the pen, the firing area editor, the gathering
 * point and each station. Each step puts its own on the map and asks the next for what follows; the plugin that asked
 * for the mark is told through [answer] once the item is on the map and through [undone] when its first step ends with
 * no place. A follow-up step cancelled ends the placement quietly: the item is on the map. [stop] ends the step waiting
 * for the user, if one is.
 */
internal class PlacementFlow(
    private val tool: MarkerTool,
    private val input: PlacementInput,
    private val answer: (MarkOpenState, String?) -> Unit,
    private val undone: (() -> Unit)?,
) {
    private val context = tool.context
    private val engine = tool.engine

    // Ends the step waiting for the user, if one is; set as a step starts, cleared as it ends, either way.
    private var waiting: (() -> Unit)? = null

    /** Starts [plan]: its first step; the follow-ups come as it ends. */
    fun start(plan: PlacementPlan) {
        when (val first = plan.steps.first()) {
            is PlacementPlan.UnitMark -> unitMark()
            is PlacementPlan.Item -> item(first, plan.firingArea, plan.followUps)
            else -> Unit // a plan starts with its item
        }
    }

    /** Ends the step waiting for the user: draw mode, the pen or the firing area editor, with the cancel it always had. */
    fun stop() {
        waiting?.invoke()
    }

    // A unit mark: at the typed MGRS at once, else where draw mode puts it. Its type goes into the recents once it is on
    // the map, and the plugin that asked hears its uid.
    private fun unitMark() {
        val made = input as MarkInput
        val mark = made.mark
        val symbol = mark.symbol
        val typed = made.typedAt
        if (typed != null) {
            engine.place(mark, typed)
            made.remember()
            answer(MarkOpenState.PLACED, mark.uid)
            return
        }
        draw(symbol.sidc, symbol.isAirborne, speeds = !symbol.isControl, cancel = undone) { at, faces, moving ->
            engine.place(mark.copy(heading = faces, speed = moving), at)
            made.remember()
            answer(MarkOpenState.PLACED, mark.uid)
        }
    }

    // A point by a tap or MGRS, a line or an area with the pen; a route as ATAK's own. After it, with the item on the map:
    // the follow-ups start, and then the firing area, already set, goes on the map.
    private fun item(
        step: PlacementPlan.Item,
        fires: Boolean,
        followUps: List<PlacementPlan.Step>,
    ) {
        val made = input as GraphicInput
        val graphic = step.graphic
        val symbol = graphic.symbol(made.identity)?.copy(status = made.status)
        if (graphic.geometry == Geometry.POINT && symbol != null) return point(step, made, symbol, fires, followUps)
        val area = graphic.geometry == Geometry.AREA
        pen(closed = area, cancel = undone) { points ->
            if (graphic.navigable) {
                engine.placeRoute(
                    points = points,
                    name = made.name ?: made.label,
                    uid = engine.newUid(),
                    owner = made.owner,
                    unit = made.unit,
                    setId = step.setId,
                    remarks = made.remarks,
                    placed = made.placedAt,
                )
                answer(MarkOpenState.PLACED, null)
                return@pen
            }
            val send = { line: List<GeoPoint> ->
                val drawn =
                    when {
                        graphic.arrow -> reshaped(line, ::arrow)
                        graphic.axis -> reshaped(line, ::axis)
                        graphic.supportByFire -> reshaped(line) { supportByFire(it, ahead(line)) }
                        else -> line
                    }
                val designation = graphic.designation(made.name, made.unitLabel, made.own)
                val control = if (graphic.axis) reshaped(line) { listOf(axisBack(it)) }.single() else null
                engine.placeShape(
                    MarkShape(
                        points = drawn,
                        closed = area,
                        symbol = symbol,
                        style = lineStyle(graphic),
                        label = made.label,
                        uid = engine.newUid(),
                        name = made.name,
                        owner = made.owner,
                        unit = made.unit,
                        colour = made.ink,
                        designation = designation,
                        identity = made.identity,
                        remarks = made.remarks,
                        placed = made.placedAt,
                        control = control,
                    ),
                    step.setId,
                )
                answer(MarkOpenState.PLACED, null)
                follow(followUps)
            }
            if (!fires) return@pen send(points)
            // A fighting position's symbol shows its firing area's limits, so it goes on the map once they are set.
            fire(points, ahead(points), cancel = undone) { set ->
                send(set?.symbol ?: points)
                set?.let { firingArea(it, made.name ?: made.label, step.setId, made.unit, made.ink) }
            }
        }
    }

    // A cover point (peitepiste) is for the unit itself, plainly not a symbol. The position goes on the map with its firing
    // area, or without one on Skip; Cancel places nothing.
    private fun point(
        step: PlacementPlan.Item,
        made: GraphicInput,
        symbol: MilSymbol,
        fires: Boolean,
        followUps: List<PlacementPlan.Step>,
    ) {
        val spot = if (step.graphic.internal) PURPLE else null
        val mark =
            Mark(
                symbol = symbol,
                label = made.label,
                uid = engine.newUid(),
                name = made.name,
                type = step.graphic.type,
                owner = made.owner,
                unit = made.unit,
                colour = spot,
                remarks = made.remarks,
                placed = made.placedAt,
            )
        val put = { at: GeoPoint, heading: Int? ->
            val send = {
                engine.place(mark.copy(heading = heading), at, step.setId)
                answer(MarkOpenState.PLACED, null) // a catalogue's mark is no single mark: no uid
                if (step.viewshed && !engine.showViewshed(mark.uid, at, SIGHT_RADIUS)) toast(R.string.sight_no_data)
                follow(followUps)
            }
            if (!fires) {
                send()
            } else {
                fire(listOf(at), (heading ?: 0).toDouble(), cancel = undone) { set ->
                    send()
                    set?.let { firingArea(it, made.name ?: made.label, step.setId, made.unit, made.ink) }
                }
            }
        }
        made.typedAt?.let { return put(it, null) }
        draw(symbol.sidc, airborne = false, speeds = false, cancel = undone) { at, heading, _ -> put(at, heading) }
    }

    // The follow-ups, one after another, each when the one before has ended with its place.
    private fun follow(steps: List<PlacementPlan.Step>) {
        val step = steps.firstOrNull() ?: return
        when (step) {
            is PlacementPlan.GatheringPoint -> gathering(step, steps.drop(1))
            is PlacementPlan.Station -> station(step, steps.drop(1))
            else -> Unit // the item and its firing area are done by now
        }
    }

    // Right after a fighting position: its Y-piste, where the unit gathers before moving in. Cancel skips it.
    private fun gathering(
        step: PlacementPlan.GatheringPoint,
        rest: List<PlacementPlan.Step>,
    ) {
        val made = input as GraphicInput
        val symbol = Graphic.GATHERING_POINT.symbol(Identity.FRIEND) ?: return
        val label = Graphic.GATHERING_POINT.name(made.unitLabel, own = true)
        draw(symbol.sidc, airborne = false, speeds = false, prompt = R.string.prompt_gathering) { at, heading, _ ->
            engine.place(
                Mark(
                    symbol = symbol,
                    label = label,
                    uid = engine.newUid(),
                    heading = heading,
                    owner = made.owner,
                    unit = made.unit,
                    remarks = made.bare,
                    placed = made.placedAt,
                ),
                at,
                step.setId,
            )
            follow(rest)
        }
    }

    // After a halt or a rest: a fighting position, with its firing area, for the unit, named for it (`AS 1R/1J`). Cancelling
    // the pen ends the round.
    private fun station(
        step: PlacementPlan.Station,
        rest: List<PlacementPlan.Step>,
    ) {
        val made = input as GraphicInput
        val name = tool.orbat().label(step.unit)
        val label = Graphic.FIGHTING_POSITION.name(name, own = true)
        val style = lineStyle(Graphic.FIGHTING_POSITION)
        pen(closed = false, prompt = context.getString(R.string.pen_prompt_unit, name)) { points ->
            fire(points, ahead(points)) { set ->
                engine.placeShape(
                    MarkShape(
                        points = set?.symbol ?: points,
                        closed = false,
                        symbol = null,
                        style = style,
                        label = label,
                        uid = engine.newUid(),
                        owner = made.owner,
                        unit = step.unit.id,
                        remarks = made.bare,
                        placed = made.placedAt,
                    ),
                    step.setId,
                )
                set?.let { firingArea(it, label, step.setId, step.unit.id, null) }
                follow(rest)
            }
        }
    }

    // A firing area's outline, part of its position's set, and the ground its position sees in it for this device.
    private fun firingArea(
        set: FireEditor.Result,
        name: String,
        setId: String,
        unit: String?,
        colour: Int?,
    ) {
        val made = input as GraphicInput
        engine.placeShape(
            MarkShape(
                points = set.outline,
                closed = true,
                symbol = null,
                style = Shape.BASIC_LINE_STYLE_SOLID,
                label = Graphic.firingAreaName(name),
                uid = engine.newUid(),
                owner = made.owner,
                unit = unit,
                colour = colour,
                remarks = made.bare,
                placed = made.placedAt,
            ),
            setId,
        )
        engine.showSeen(set.seen)
    }

    // The three editors, each with this flow as the one waiting on it until it ends, by a place or without one.
    private fun draw(
        sidc: String,
        airborne: Boolean,
        speeds: Boolean,
        prompt: Int? = null,
        cancel: (() -> Unit)? = null,
        onPlace: (GeoPoint, Int?, Speed?) -> Unit,
    ) {
        waiting = tool.drawMode::stop
        tool.drawMode.start(
            sidc,
            airborne,
            speeds,
            prompt,
            onCancel = {
                waiting = null
                cancel?.invoke()
            },
        ) { at, heading, speed ->
            waiting = null
            onPlace(at, heading, speed)
        }
    }

    private fun pen(
        closed: Boolean,
        prompt: String? = null,
        cancel: (() -> Unit)? = null,
        onDone: (List<GeoPoint>) -> Unit,
    ) {
        waiting = tool.pen::stop
        tool.pen.start(
            closed,
            prompt,
            onCancel = {
                waiting = null
                cancel?.invoke()
            },
        ) { points ->
            waiting = null
            onDone(points)
        }
    }

    private fun fire(
        from: List<GeoPoint>,
        facing: Double,
        cancel: (() -> Unit)? = null,
        onDone: (FireEditor.Result?) -> Unit,
    ) {
        waiting = tool.fire::stop
        tool.fire.start(
            from,
            facing,
            onCancel = {
                waiting = null
                cancel?.invoke()
            },
        ) { set ->
            waiting = null
            onDone(set)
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

    private fun toast(message: Int) = Toast.makeText(MapView.getMapView().context, context.getString(message), Toast.LENGTH_SHORT).show()

    private companion object {
        const val SIGHT_RADIUS = 2000.0 // metres
        const val QUARTER = 90.0
    }
}
