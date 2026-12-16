package fi.opendefence.atak.main.marker

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import com.atakmap.android.contact.Contacts
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.drawing.mapItems.DrawingShape
import com.atakmap.android.elev.ViewShedReceiver
import com.atakmap.android.importexport.CotEventFactory
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.maps.DefaultMapGroup
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.android.maps.Polyline
import com.atakmap.android.maps.Shape
import com.atakmap.android.routes.Route
import com.atakmap.android.routes.RouteMapReceiver
import com.atakmap.android.util.ATAKUtilities
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.coords.GeoPointMetaData
import com.atakmap.coremap.maps.time.CoordinatedTime
import com.atakmap.map.elevation.ElevationManager
import com.atakmap.map.elevation.ElevationSource
import com.atakmap.math.PointD
import fi.opendefence.atak.main.Failures
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Timings
import fi.opendefence.atak.main.core.fire.Grid
import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.item.UnitModifiers
import fi.opendefence.atak.main.core.item.dtgOf
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.relevance.staleAt
import fi.opendefence.atak.main.core.send.MarkKind
import fi.opendefence.atak.main.core.symbol.CotTypes
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.send.Placing
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.engine.map.IMapRendererEnums
import gov.tak.api.symbology.ISymbolTable
import gov.tak.api.symbology.ISymbologyProvider
import gov.tak.api.util.AttributeSet
import gov.tak.platform.marshal.MarshalManager
import gov.tak.platform.symbology.SymbologyProvider
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import android.graphics.Bitmap as AndroidBitmap
import gov.tak.api.commons.graphics.Drawable as TakDrawable

/** A mark the user is making. Its name on the map is [name], or [label] without one. */
internal data class Mark(
    val symbol: MilSymbol,
    /** What the favourite, ORBAT unit or equipment calls it. */
    val label: String,
    val uid: String,
    val name: String? = null,
    /** The equipment type, e.g. `T-72`: APP-6D field V, or H on a land unit, where ATAK draws no V. */
    val type: String? = null,
    /** Degrees true, set by a swipe. */
    val heading: Int? = null,
    val speed: Speed? = null,
    /** Who drew it and keeps it: a callsign. */
    val owner: String? = null,
    /** The ORBAT unit it belongs to: its id. */
    val unit: String? = null,
    /** Set for a plain coloured point in place of the APP-6D symbol, e.g. a unit's own purple cover point (peitepiste). */
    val colour: Int? = null,
    /**
     * What it is doing, the Activity of a SALUTE report (size, activity, location, unit, time, equipment), when the
     * user said; otherwise a swipe's speed says moving or stationary.
     */
    val activity: Activity? = null,
    /**
     * Its CoT remarks: its placing DTG (date-time group), then its description ([Remarks.sent]); empty clears an edited
     * mark's.
     */
    val remarks: String,
    /** When it was placed, epoch milliseconds, the instant of its DTG; null for an edit, which keeps the mark's own. */
    val placed: Long? = null,
)

/** A line or an area on its way to the map. [style] is ATAK's basic line style; [symbol] null draws a plain line. */
internal data class MarkShape(
    val points: List<GeoPoint>,
    val closed: Boolean,
    val symbol: MilSymbol?,
    val style: Int,
    val label: String,
    val uid: String,
    val name: String? = null,
    val owner: String? = null,
    val unit: String? = null,
    /** The line's colour, e.g. one patrol's; friendly blue without. */
    val colour: Int? = null,
    /** What the graphic itself shows, when not its name: e.g. `1K` where ATAK writes `AO` before it. */
    val designation: String? = null,
    /** Whose it is: our own side's unless it shows the enemy's. */
    val identity: Identity = Identity.FRIEND,
    /** Its CoT remarks: its placing DTG, then its description ([Remarks.sent]). */
    val remarks: String,
    /** When it was placed, epoch milliseconds, the instant of its DTG. */
    val placed: Long,
    /** The graphic's control point, which ATAK keeps apart from its corners: the back of an axis's arrowhead. */
    val control: GeoPoint? = null,
)

/**
 * The marker engine every marker tool shares: placing a mark on this map only (a new uid adds it, the same uid moves
 * it), the ground under a screen point, ATAK-rendered symbol icons, and the [look] the popups are built from. Marks are
 * standard CoT, with type and direction also as APP-6 modifiers so every TAK client draws them, plus `__odmain`. Place
 * never sends: a mark leaves this phone only through Send to… or ATAK's own Send.
 */
internal class MarkerEngine(
    private val context: Context,
    private val log: PluginLog,
) {
    /** The widgets every popup is built from. */
    val look = Look(context, this)

    /** The chips and cards at the bottom of the map. */
    val dock = MapDock(context, look)

    /**
     * The field timings ([Timings]) of placing, sending and receiving marks, on the monotonic clock: counts and
     * milliseconds only.
     */
    val timings = Timings({ SystemClock.elapsedRealtime() }, log::info)

    private var settings: Settings? = null

    /** What fails at the top of a background thread of the marker tools, counted for the AUDIT log by kind. */
    val failures = Failures(log)

    // ATAK's own CoT types for APP-6D symbols, read once from the ATAK this runs in; none where it has no table.
    internal val cotTypes: CotTypes by lazy {
        try {
            MapView
                .getMapView()
                .context.assets
                .open(COT_MAPPING)
                .bufferedReader()
                .use { CotTypes.parse(it.readText()) }
        } catch (_: IOException) {
            log.info("no CoT type table in ATAK")
            CotTypes.NONE_KNOWN
        }
    }

    /** [symbol]'s CoT type: ATAK's own, else ODMain's. */
    private fun cotType(symbol: MilSymbol): String = cotTypes.of(symbol) ?: symbol.cotType

    /** Told of each mark, line, area and route the user places, once it is on this map. */
    var onPlaced: ((Placing) -> Unit)? = null

    /** Told of the uid of each mark, line, area and route this device places, just before it goes on the map. */
    var onSent: ((String) -> Unit)? = null

    /** Told when draw mode, the pen, the firing-area editor or an ODMain sheet opens or closes. */
    var onBusy: (() -> Unit)? = null

    fun busyChanged() {
        onBusy?.invoke()
    }

    /** Starts with the settings that exist once ATAK has started ODMain. */
    fun start(settings: Settings) {
        this.settings = settings
    }

    private fun staleHours() = settings?.staleHours() ?: STALE_HOURS_DEFAULT

    // The viewsheds and seen ground shown; a chip on the dock hides them all.
    private val sights = mutableListOf<String>()
    private val seen = mutableListOf<Polyline>()

    fun newUid(): String = "odmain-${UUID.randomUUID()}"

    /** This device's callsign. */
    fun myCallsign(): String? = MapView.getMapView().deviceCallsign

    /** The callsigns of the other users ATAK knows, A to Z. */
    fun contactCallsigns(): List<String> {
        val contacts = Contacts.getInstance()
        return contacts
            .getIndividualContactsByUuid(contacts.allIndividualContactUuids)
            .mapNotNull { it?.name }
            .distinct()
            .sorted()
    }

    /**
     * Puts [mark] at [at] on this map only, as one of [setId]'s items if it is part of a placement of several. Its uid
     * on the map already, an ORBAT unit placed again, moves it, and its spot before is kept for Move back. It gets this
     * device as its author unless its uid has one.
     */
    fun place(
        mark: Mark,
        at: GeoPoint,
        setId: String? = null,
    ) {
        val held = find(mark.uid)
        val previous = (held as? PointMapItem)?.point?.let { Point(it.latitude, it.longitude) }?.takeIf { it.valid }
        onSent?.invoke(mark.uid)
        CotMapComponent.getInternalDispatcher().dispatch(event(mark, at, authored = held?.hasMetaValue(MetaKeys.AUTHOR) != true))
        log.info("mark placed")
        onPlaced?.invoke(Placing(mark.uid, setId, MarkKind.POINT, mark.symbol.identity, previous))
    }

    /**
     * Puts a line or an area on this map only as ATAK's own drawing shape, so ATAK draws, edits and shares it like its
     * own: an APP-6D graphic when [shape] has a symbol, else a plain line in its style.
     */
    fun placeShape(
        shape: MarkShape,
        setId: String? = null,
    ) {
        // Only an event is wanted: the shape adds a child group to the group it gets, so that is a loose one, not ATAK's.
        val drawing = DrawingShape(MapView.getMapView(), DefaultMapGroup(), shape.uid)
        drawing.setPoints(shape.points.map { GeoPointMetaData.wrap(it) }.toTypedArray())
        drawing.setClosed(shape.closed)
        drawing.title = shape.name ?: shape.label
        drawing.strokeColor = shape.colour ?: FRIENDLY
        drawing.strokeWeight = STROKE_WEIGHT
        drawing.basicLineStyle = shape.style
        // ATAK's default fill is opaque white. A plain outline, a firing area, is left clear: its seen ground fills it.
        drawing.fillColor = if (shape.symbol == null) Color.TRANSPARENT else tint(shape.colour ?: FRIENDLY)
        shape.symbol?.let { symbol ->
            drawing.setMetaString(MetaKeys.MILSYM, forAtak(symbol.sidc))
            drawing.setMetaString(MetaKeys.DESIGNATION, shape.designation ?: shape.name ?: shape.label) // shown on the graphic
        }
        shape.control?.let { at ->
            MILSYM_CP.zip(listOf(at.latitude, at.longitude, at.altitude)).forEach { (k, v) -> drawing.setMetaDouble(k, v) }
        }
        drawing.setMetaBoolean("archive", true)
        drawing.remarks = shape.remarks
        if (shape.symbol == null && !shape.closed) drawing.toggleMetaData("labels_on", true) // a plain line's name along it
        val observation = Observation(owner = shape.owner, unit = shape.unit)
        OdmainDetail.encode(observation).forEach { (k, v) -> drawing.setMetaString(MetaKeys.ODMAIN + k, v) }
        drawing.setMetaString(MetaKeys.PLACED, OdmainDetail.encodePlaced(shape.placed))
        ATAKUtilities.setAuthorInformation(drawing) // this device, as ATAK's own drawing tools stamp a new shape
        // ATAK draws the APP-6D graphic on its next camera move, here and on receivers; until then, the outline.
        val event = CotEventFactory.createCotEvent(drawing)
        onSent?.invoke(shape.uid)
        CotMapComponent.getInternalDispatcher().dispatch(event)
        log.info("shape placed")
        onPlaced?.invoke(Placing(shape.uid, setId, MarkKind.SHAPE, shape.identity, null))
    }

    /**
     * Puts [points] on this map only as a real ATAK route named [name], with its CoT [remarks]: ATAK draws, edits,
     * shares and navigates it as its own. On foot, as soldiers move; a user can change that in ATAK.
     */
    fun placeRoute(
        points: List<GeoPoint>,
        name: String,
        uid: String,
        owner: String?,
        unit: String?,
        setId: String?,
        remarks: String,
        placed: Long,
    ) {
        val map = MapView.getMapView()
        val route = Route(map, name, FRIENDLY, ROUTE_POINTS, uid)
        points.forEach { route.addPoint(GeoPointMetaData.wrap(it)) }
        route.setRouteMethod(Route.RouteMethod.Walking.name)
        route.setMetaBoolean("archive", true)
        route.remarks = remarks
        OdmainDetail.encode(Observation(owner = owner, unit = unit)).forEach { (k, v) -> route.setMetaString(MetaKeys.ODMAIN + k, v) }
        route.setMetaString(MetaKeys.PLACED, OdmainDetail.encodePlaced(placed))
        ATAKUtilities.setAuthorInformation(route) // this device, as ATAK's own route tool stamps a new route
        onSent?.invoke(uid)
        RouteMapReceiver.getInstance().routeGroup.addItem(route)
        route.persist(map.mapEventDispatcher, null, javaClass) // no extras: archived, and nothing sent
        log.info("route placed")
        onPlaced?.invoke(Placing(uid, setId, MarkKind.ROUTE, Identity.FRIEND, null))
    }

    /** Changes the point [mark] to this, at [at], on this map only: its uid, placing time and DTG, and author stay. */
    fun update(
        mark: Mark,
        at: GeoPoint,
    ) {
        CotMapComponent.getInternalDispatcher().dispatch(event(mark, at))
        log.info("mark edited")
    }

    /** Keeps the item [uid] as it is now across a restart: persisted with no extras, so nothing is sent. */
    fun persist(uid: String) {
        val map = MapView.getMapView() ?: return
        find(uid)?.persist(map.mapEventDispatcher, null, MarkerEngine::class.java)
    }

    /**
     * Has Data Sync re-publish the item [uid] to the feeds that hold it, with no prompt, once the map holds the change:
     * it is persisted with no 'from', with Data Sync's silent-publish flag set only around that persist.
     */
    fun republish(uid: String) {
        val map = MapView.getMapView() ?: return
        later {
            val item = find(uid) ?: return@later
            item.setMetaBoolean(SILENT_PUBLISH, true)
            item.persist(map.mapEventDispatcher, null, MarkerEngine::class.java)
            item.removeMetaData(SILENT_PUBLISH)
            log.info("mark re-published")
        }
    }

    // The work posted to the map's thread that has not run yet: [stop] takes it off the queue, so none runs after.
    private val posted = HashSet<Runnable>()

    /** Runs [work] once on the map's thread, soon, unless the engine stops first. */
    fun later(work: () -> Unit) {
        val map = MapView.getMapView() ?: return
        val job =
            object : Runnable {
                override fun run() {
                    posted.remove(this)
                    work()
                }
            }
        posted.add(job)
        map.post(job)
    }

    /**
     * Sends the item [uid] as it is now to the phones [to] alone, by their contact uids: ATAK's own external dispatch
     * with `toUIDs`. Never to everyone: no phone, or an item not on the map, sends nothing and is false. This copy alone
     * names the [roles] it was sent to, known ATAK roles each once, in `__odmain r`. An ODMain mark's CoT stale counts
     * from when it was seen, as placing counts it, with the admin's stale hours now: never ATAK's year from the send.
     */
    fun sendTo(
        uid: String,
        to: List<String>,
        roles: List<String>,
    ): Boolean {
        if (to.isEmpty()) return false // ATAK reads a dispatch without recipients as a broadcast
        val item = find(uid) ?: return false
        val event = CotEventFactory.createCotEvent(item) ?: return false
        event.detail?.getFirstChildByName(0, OdmainDetail.NAME)?.setAttribute(OdmainDetail.ROLES, OdmainDetail.encodeRoles(roles))
        val seen = item.getMetaString(MetaKeys.SEEN, null)?.toLongOrNull()
        seen?.let { event.stale = CoordinatedTime(staleAt(it, event.type, staleHours())) }
        CotMapComponent.getExternalDispatcher().dispatch(event, Bundle().apply { putStringArray(TO_UIDS, to.toTypedArray()) })
        log.info("mark sent to ${to.size} phones")
        return true
    }

    /**
     * ATAK's own delete form for the item [itemUid] (t-x-d-d, a p-p link to it and `__forcedelete`), sent only to the
     * phones [to]: those a role send recorded. Never to everyone, and never in answer to anything received.
     */
    fun forceDelete(
        itemUid: String,
        to: List<String>,
    ): Boolean {
        if (to.isEmpty()) return false // ATAK reads a dispatch without recipients as a broadcast
        val item = find(itemUid)
        val at = (item as? PointMapItem)?.point
        val now = CoordinatedTime()
        val event =
            CotEvent().apply {
                this.uid = itemUid
                type = DELETE
                how = "h-g-i-g-o"
                time = now
                start = now
                stale = now.addMinutes(1)
                setPoint(CotPoint(at?.latitude ?: 0.0, at?.longitude ?: 0.0, CotPoint.UNKNOWN, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
                val link =
                    CotDetail("link").apply {
                        setAttribute("uid", itemUid)
                        setAttribute("relation", "p-p")
                        setAttribute("type", item?.type ?: ANY_TYPE) // ATAK needs one, and only logs it
                    }
                setDetail(
                    CotDetail("detail").apply {
                        addChild(link)
                        addChild(CotDetail("__forcedelete"))
                    },
                )
            }
        CotMapComponent.getExternalDispatcher().dispatch(event, Bundle().apply { putStringArray(TO_UIDS, to.toTypedArray()) })
        log.info("delete sent to ${to.size} phones")
        return true
    }

    /** The item [uid] on this map, or null. */
    fun find(uid: String): MapItem? = MapView.getMapView()?.rootGroup?.deepFindUID(uid)

    /**
     * Takes the item [uid] off this map only, and returns it as CoT to put it back; null when it is not on the map. A
     * mark in a feed raises Data Sync's own removal prompt as it goes.
     */
    fun takeOff(uid: String): CotEvent? {
        val item = find(uid) ?: return null
        val event = CotEventFactory.createCotEvent(item)
        item.removeFromGroup()
        timings.undone(uid)
        log.info("mark taken off")
        return event
    }

    /** Moves the point [uid] back to [to] on this map only, otherwise as it is; false when it is not a point here. */
    fun moveBack(
        uid: String,
        to: Point,
    ): Boolean {
        val item = find(uid) as? PointMapItem ?: return false
        val event = CotEventFactory.createCotEvent(item) ?: return false
        event.setPoint(CotPoint(to.lat, to.lon, CotPoint.UNKNOWN, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
        CotMapComponent.getInternalDispatcher().dispatch(event)
        log.info("mark moved back")
        return true
    }

    /** Puts an item [takeOff] took off back on this map only, under the same uid. */
    fun putBack(event: CotEvent) {
        CotMapComponent.getInternalDispatcher().dispatch(event)
        log.info("mark put back")
    }

    /**
     * Shows what can be seen from [at], [radius] metres around, with ATAK's viewshed, for someone standing there.
     * ATAK adds the ground's height itself, so the point carries the eye's height above ground. Without elevation data
     * at [at], nothing is shown and this is false.
     */
    fun showViewshed(
        uid: String,
        at: GeoPoint,
        radius: Double,
    ): Boolean {
        if (!ElevationManager.getElevation(at.latitude, at.longitude, null).isFinite()) return false
        val eye = GeoPoint(at.latitude, at.longitude, EYE_HEIGHT, GeoPoint.AltitudeReference.AGL)
        val intent =
            Intent(ViewShedReceiver.ACTION_SHOW_VIEWSHED)
                .putExtra(ViewShedReceiver.EXTRA_ELEV_POINT, eye)
                .putExtra(ViewShedReceiver.VIEWSHED_UID, uid)
                .putExtra(ViewShedReceiver.EXTRA_ELEV_RADIUS, radius)
                .putExtra(ViewShedReceiver.EXTRA_ELEV_CIRCLE, true)
        AtakBroadcast.getInstance().sendBroadcast(intent)
        sights.add(uid)
        offerHide()
        return true
    }

    /** Shows the ground a firing area's position sees inside it: filled [rings], on this device only. */
    fun showSeen(rings: List<List<GeoPoint>>) {
        val map = MapView.getMapView()
        for (ring in rings) {
            val patch =
                Polyline(newUid()).apply {
                    setPoints(ring.map { GeoPointMetaData.wrap(it) }.toTypedArray())
                    style = Polyline.STYLE_CLOSED_MASK or Shape.STYLE_FILLED_MASK
                    fillColor = SEEN
                    strokeColor = Color.TRANSPARENT // no edge, and no seam where a hole joins
                    setClickable(false)
                    setMetaBoolean("addToObjList", false) // not a mark: kept out of the overlay list
                }
            map.rootGroup.addItem(patch)
            seen.add(patch)
        }
        if (rings.isNotEmpty()) offerHide()
    }

    /**
     * Ground heights (HAE, metres) at [grid]'s cell centres on [plane], from ATAK's elevation data; NaN where there is
     * none. Slow: off the main thread.
     */
    fun heights(
        grid: Grid,
        plane: Plane,
    ): DoubleArray {
        val out = DoubleArray(grid.size) { Double.NaN }
        val points = (0 until grid.size).map { grid.centre(it).let { p -> GeoPoint(plane.lat(p), plane.lon(p)) } }
        try {
            ElevationManager.getElevation(points.iterator(), out, ElevationSource.QueryParameters())
        } catch (e: RuntimeException) {
            log.info("no elevation for a firing area") // a background thread must not throw
            out.fill(Double.NaN)
        }
        return out
    }

    private fun offerHide() {
        if (dock.holds(MapDock.Slot.SIGHT)) return
        dock.show(MapDock.Slot.SIGHT, look.chip(context.getString(R.string.hide_sight), ::hideViewsheds))
    }

    /** Takes ODMain's sight and dock off the map, as Hide sight does: nothing of a stopped plugin stays on it. */
    fun stop() {
        MapView.getMapView()?.let { map -> posted.forEach { map.removeCallbacks(it) } }
        posted.clear()
        hideViewsheds()
        dock.stop()
        failures.stop()
    }

    private fun hideViewsheds() {
        sights.forEach {
            AtakBroadcast.getInstance().sendBroadcast(
                Intent(ViewShedReceiver.ACTION_DISMISS_VIEWSHED).putExtra(ViewShedReceiver.VIEWSHED_UID, it),
            )
        }
        sights.clear()
        seen.forEach { it.removeFromGroup() }
        seen.clear()
        dock.clear(MapDock.Slot.SIGHT)
    }

    /** The ground under a point on the map view, with its elevation (HAE) where ATAK has terrain, or null off the globe. */
    fun groundAt(screen: PointF): GeoPoint? {
        val point = GeoPoint.createMutable()
        val hit =
            MapView.getMapView().renderer3.inverse(
                PointD(screen),
                point,
                IMapRendererEnums.InverseMode.RayCast,
                0,
                IMapRendererEnums.DisplayOrigin.UpperLeft,
            )
        if (hit == IMapRendererEnums.InverseResult.None || !point.isValid) return null
        val hae = ElevationManager.getElevation(point.latitude, point.longitude, null)
        return GeoPoint(point.latitude, point.longitude, hae)
    }

    // Drawn pictures by kind, size and code, the least used dropped first: drawing a symbol is slow, and the Inbox's
    // reports and the symbol search share a handful of codes. Each caller gets its own drawable of the shared picture.
    private val pictures = LinkedHashMap<String, Drawable.ConstantState?>(PICTURES, LOAD, true)

    /** The APP-6D symbol as ATAK draws it, [size] pixels, drawn once and kept a while. */
    fun icon(
        sidc: String,
        size: Int,
    ): Drawable? = forAtak(sidc).let { code -> cached("i$size|$code") { drawIcon(code, size) } }

    /**
     * The symbol table's picture of a line or an area, which has no icon, in white as ATAK's own palette shows it,
     * [size] pixels square like [icon], drawn once and kept a while.
     */
    fun preview(
        sidc: String,
        size: Int,
    ): Drawable? = forAtak(sidc).let { code -> cached("p$size|$code") { drawPreview(code, size) } }

    // [key]'s picture, drawn once; a code too long for any symbol is drawn every time and never kept.
    @Synchronized
    private fun cached(
        key: String,
        draw: () -> Drawable?,
    ): Drawable? {
        if (key.length > MAX_KEY) return draw()
        if (!pictures.containsKey(key)) {
            pictures[key] = draw()?.constantState
            if (pictures.size > PICTURES) pictures.remove(pictures.keys.first())
        }
        return pictures[key]?.newDrawable(context.resources)
    }

    private fun drawIcon(
        sidc: String,
        size: Int,
    ): Drawable? {
        val hints = ISymbologyProvider.RendererHints().apply { iconSize = size }
        val icon = SymbologyProvider.renderSinglePointIcon(sidc, AttributeSet(), hints) ?: return null
        val bitmap = MarshalManager.marshal(icon, Bitmap::class.java, AndroidBitmap::class.java) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun drawPreview(
        sidc: String,
        size: Int,
    ): Drawable? {
        val symbol = tableSymbol(sidc) ?: return null
        val picture =
            MarshalManager.marshal(symbol.getPreviewDrawable(Color.WHITE), TakDrawable::class.java, Drawable::class.java) ?: return null
        val bitmap = AndroidBitmap.createBitmap(size, size, AndroidBitmap.Config.ARGB_8888)
        picture.setBounds(0, 0, size, size)
        picture.draw(Canvas(bitmap))
        return BitmapDrawable(context.resources, bitmap)
    }

    // [mark] as CoT; [authored] adds this device as its author. An edit keeps the mark's placing time, or has none when
    // the mark carries none.
    private fun event(
        mark: Mark,
        at: GeoPoint,
        authored: Boolean = false,
    ): CotEvent {
        val now = CoordinatedTime()
        val placed =
            mark.placed
                ?: find(mark.uid)?.getMetaString(MetaKeys.PLACED, null)?.let { OdmainDetail.carried(it, now.milliseconds) }
        val activity = mark.activity ?: mark.speed?.let { if (it.moving) Activity.MOVING else Activity.STATIONARY }
        val detail =
            CotDetail("detail").apply {
                val called = mark.symbol.titled(mark.name ?: mark.label) // an air symbol's count is in its title only
                addChild(CotDetail("contact").apply { setAttribute("callsign", called) })
                val colour = mark.colour
                if (colour == null) {
                    addChild(
                        CotDetail("__milicon").apply {
                            setAttribute("id", forAtak(mark.symbol.sidc))
                            // Count and equipment type, each field the mark does not use empty, or an item kept under
                            // the uid (an edit, an ORBAT unit placed again) keeps the old one.
                            UnitModifiers.of(mark.symbol, mark.type).forEach { (code, text) ->
                                addChild(modifier(code, text))
                            }
                            mark.heading?.let { addChild(modifier("Q", it.toString())) } // direction of movement
                        },
                    )
                } else {
                    // ATAK's own coloured spot: every client draws it in this colour, which it would not do to a symbol.
                    addChild(CotDetail("color").apply { setAttribute("argb", colour.toString()) })
                    addChild(CotDetail("usericon").apply { setAttribute("iconsetpath", "COT_MAPPING_SPOTMAP/b-m-p-s-m/$colour") })
                }
                val observation =
                    Observation(
                        count = mark.symbol.count,
                        activity = activity,
                        heading = mark.heading,
                        owner = mark.owner,
                        unit = mark.unit,
                    )
                addChild(
                    CotDetail(OdmainDetail.NAME).apply {
                        OdmainDetail.encode(observation).forEach { (k, v) -> setAttribute(k, v) }
                        placed?.let { setAttribute(OdmainDetail.PLACED, OdmainDetail.encodePlaced(it)) }
                    },
                )
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts; marks must survive one
                if (authored) addChild(author(now))
                addChild(CotDetail("remarks").apply { setInnerText(mark.remarks) }) // escaped as text
                mark.heading?.let { course ->
                    addChild(
                        CotDetail("track").apply {
                            setAttribute("course", course.toString())
                            setAttribute("speed", "%.1f".format(Locale.ROOT, (mark.speed?.kmh ?: 0) / KMH_PER_MS))
                        },
                    )
                }
            }
        return CotEvent().apply {
            uid = mark.uid
            type = cotType(mark.symbol)
            how = "h-g-i-g-o"
            time = now
            start = now
            stale = CoordinatedTime(staleAt(placed ?: now.milliseconds, cotType(mark.symbol), staleHours()))
            val hae = at.altitude.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
            // The point's own error radius: a plugin's (`P.MARK_OPEN`) or one set in ATAK's details. A drawn or typed spot has none.
            val ce = at.ce.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
            setPoint(CotPoint(at.latitude, at.longitude, hae, ce, CotPoint.UNKNOWN))
            setDetail(detail)
        }
    }

    /** The placing DTG of a mark made [at], epoch milliseconds, by default now: local time, as the user reads the clock. */
    fun dtg(at: Long = System.currentTimeMillis()): String =
        Calendar.getInstance().run {
            timeInMillis = at
            dtgOf(
                get(Calendar.YEAR),
                get(Calendar.MONTH) + 1,
                get(Calendar.DAY_OF_MONTH),
                get(Calendar.HOUR_OF_DAY),
                get(Calendar.MINUTE),
            )
        }

    /**
     * ATAK's standard author of a new point, the values `ATAKUtilities.setAuthorInformation` gives one: this device's
     * uid, its device type, its callsign and [now]. ATAK keeps it through every later send and edit, and sends it again
     * as `<creator>` too.
     */
    fun author(now: CoordinatedTime): CotDetail {
        val map = MapView.getMapView()
        return CotDetail("link").apply {
            setAttribute("uid", MapView.getDeviceUid())
            setAttribute("type", map.mapData.getMetaString("deviceType", DEVICE_TYPE))
            setAttribute("relation", "p-p")
            map.deviceCallsign?.let { setAttribute("parent_callsign", it) }
            setAttribute("production_time", now.toString())
        }
    }

    private fun modifier(
        code: String,
        value: String,
    ) = CotDetail("unitmodifier").apply {
        setAttribute("code", code)
        setInnerText(value)
    }

    private companion object {
        const val PICTURES = 64
        const val LOAD = 0.75f
        const val MAX_KEY = 40 // a 30-digit code, its kind and size
        const val STROKE_WEIGHT = 4.0
        const val EYE_HEIGHT = 2.0 // metres: someone standing in the position
        val FRIENDLY = Color.rgb(0x0A, 0x84, 0xFF)
        const val TINT_ALPHA = 0x30

        /** [colour], see-through, to fill an area drawn in it. */
        fun tint(colour: Int) = Color.argb(TINT_ALPHA, Color.red(colour), Color.green(colour), Color.blue(colour))

        val SEEN = Color.argb(0x66, 0x30, 0xD1, 0x58) // what ATAK's viewshed shows as seen, in iOS green
        const val KMH_PER_MS = 3.6
        const val ROUTE_POINTS = "CP" // ATAK names a route's turning points CP1, CP2…
        const val SILENT_PUBLISH = "silentDataSyncPublish" // Data Sync's own meta
        const val TO_UIDS = "toUIDs" // ATAK's dispatch extra: the contacts it goes to
        const val DELETE = "t-x-d-d"
        const val ANY_TYPE = "a-u-G"
        const val DEVICE_TYPE = "a-f-G" // ATAK's default deviceType
        const val COT_MAPPING = "ms2525cd-mapping.csv" // in ATAK's assets
    }
}

/** ATAK's symbol table entry for the APP-6D code [sidc], with its full name and its picture; null if it has none. */
internal fun tableSymbol(sidc: String): ISymbolTable.Symbol? {
    val code = forAtak(sidc)
    val table = SymbologyProvider.getProviderFromSymbol(code)?.symbolTable ?: return null
    return table.getSymbol(code) ?: table.getSymbol(code.replaceRange(IDENTITY, IDENTITY + 1, "0"))
}

private const val IDENTITY = 3 // the SIDC digit a symbol table may leave at 0

/** ATAK's metadata for a graphic's control point, sent inside `__milsym`: its latitude, longitude and height. */
internal val MILSYM_CP = listOf("milsym.cp.lat", "milsym.cp.lon", "milsym.cp.alt")
