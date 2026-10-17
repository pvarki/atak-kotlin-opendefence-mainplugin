package fi.opendefence.atak.main.marker

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.contact.Contacts
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.drawing.mapItems.DrawingShape
import com.atakmap.android.elev.ViewShedReceiver
import com.atakmap.android.importexport.CotEventFactory
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.maps.DefaultMapGroup
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Polyline
import com.atakmap.android.maps.Shape
import com.atakmap.android.routes.Route
import com.atakmap.android.routes.RouteMapReceiver
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.coords.GeoPointMetaData
import com.atakmap.coremap.maps.time.CoordinatedTime
import com.atakmap.map.elevation.ElevationManager
import com.atakmap.map.elevation.ElevationSource
import com.atakmap.math.PointD
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.fire.Grid
import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.item.placedStamp
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.relevance.ages
import fi.opendefence.atak.main.core.symbol.MilSymbol
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.engine.map.IMapRendererEnums
import gov.tak.api.symbology.ISymbolTable
import gov.tak.api.symbology.ISymbologyProvider
import gov.tak.api.util.AttributeSet
import gov.tak.platform.marshal.MarshalManager
import gov.tak.platform.symbology.SymbologyProvider
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import android.graphics.Bitmap as AndroidBitmap
import gov.tak.api.commons.graphics.Drawable as TakDrawable

/** A mark the user is making. Its name on the map is the placing stamp and [name], or [label] without one. */
internal data class Mark(
    val symbol: MilSymbol,
    /** What the favourite, ORBAT unit or equipment calls it. */
    val label: String,
    val uid: String,
    val name: String? = null,
    /** The equipment type, APP-6D modifier V, e.g. `T-72`. */
    val type: String? = null,
    /** Degrees true, set by a swipe. */
    val heading: Int? = null,
    val speed: Speed? = null,
    /** Who drew it and keeps it: a callsign. */
    val owner: String? = null,
    /** The ORBAT unit it belongs to: its id. */
    val unit: String? = null,
    /** Set for a plain coloured point in place of the APP-6D symbol, e.g. a unit's own purple peitepiste. */
    val colour: Int? = null,
    /** What it is doing (quick SALUTE), when the user said; otherwise a swipe's speed says moving or stationary. */
    val activity: Activity? = null,
    /** Minutes until receivers count it stale; null: someone else's observation by the admin's stale hours, else a year. */
    val staleMinutes: Int? = null,
)

/** How long our own marks and graphics stay fresh, in minutes: a year, as ATAK gives a point a user places. */
internal const val OWN_STALE_MINUTES = 365 * 24 * 60

private const val MINUTES_PER_HOUR = 60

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
)

/**
 * The marker engine every marker tool shares: sending a mark (a new uid adds it, the same uid moves it everywhere), the
 * ground under a screen point, ATAK-rendered symbol icons, and the [look] the popups are built from. Marks are
 * standard CoT, with type and direction also as APP-6 modifiers so every TAK client draws them, plus `__odmain`.
 */
internal class MarkerEngine(
    private val context: Context,
    private val log: PluginLog,
) {
    /** The widgets every popup is built from. */
    val look = Look(context, this)

    private var settings: Settings? = null

    /** Starts with the settings that exist once ATAK has started ODMain. */
    fun start(settings: Settings) {
        this.settings = settings
    }

    private fun staleHours() = settings?.staleHours() ?: STALE_HOURS_DEFAULT

    // The viewsheds and seen ground shown, and the chip on the map that hides them all.
    private val sights = mutableListOf<String>()
    private val seen = mutableListOf<Polyline>()
    private var hideSights: View? = null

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

    /** Sends [mark] at [at] to this map and the device's TAK groups. */
    fun send(
        mark: Mark,
        at: GeoPoint,
    ) {
        CotMapComponent.getInternalDispatcher().dispatch(event(mark, at))
        CotMapComponent.getExternalDispatcher().dispatch(event(mark, at))
        log.info("mark sent")
    }

    /**
     * Sends a line or an area as ATAK's own drawing shape, so ATAK draws, edits and shares it like its own: an APP-6D
     * graphic when [shape] has a symbol, else a plain line in its style.
     */
    fun sendShape(shape: MarkShape) {
        // Only an event is wanted: the shape adds a child group to the group it gets, so that is a loose one, not ATAK's.
        val drawing = DrawingShape(MapView.getMapView(), DefaultMapGroup(), shape.uid)
        drawing.setPoints(shape.points.map { GeoPointMetaData.wrap(it) }.toTypedArray())
        drawing.setClosed(shape.closed)
        drawing.title = stamp() + (shape.name ?: shape.label)
        drawing.strokeColor = shape.colour ?: FRIENDLY
        drawing.strokeWeight = STROKE_WEIGHT
        drawing.basicLineStyle = shape.style
        // ATAK's default fill is opaque white. A plain outline, a firing area, is left clear: its seen ground fills it.
        drawing.fillColor = if (shape.symbol == null) Color.TRANSPARENT else tint(shape.colour ?: FRIENDLY)
        shape.symbol?.let { symbol ->
            drawing.setMetaString("milsym", symbol.sidc)
            drawing.setMetaString("milsym.modifier.T", shape.designation ?: shape.name ?: shape.label) // shown on the graphic
        }
        drawing.setMetaBoolean("archive", true)
        if (shape.symbol == null && !shape.closed) drawing.toggleMetaData("labels_on", true) // a plain line's name along it
        val observation = Observation(owner = shape.owner, unit = shape.unit)
        OdmainDetail.encode(observation).forEach { (k, v) -> drawing.setMetaString("odmain.$k", v) }
        // ponytail: ATAK draws the APP-6D graphic on its next camera move, here and on receivers; until then the outline.
        val event = CotEventFactory.createCotEvent(drawing)
        CotMapComponent.getInternalDispatcher().dispatch(event)
        CotMapComponent.getExternalDispatcher().dispatch(event)
        log.info("shape sent")
    }

    /**
     * Sends [points] as a real ATAK route named [name] after the stamp: ATAK draws, edits, shares and navigates it as its
     * own. On foot, as infantry moves; a user can change that in ATAK.
     */
    fun sendRoute(
        points: List<GeoPoint>,
        name: String,
        uid: String,
        owner: String?,
        unit: String?,
    ) {
        val map = MapView.getMapView()
        val route = Route(map, stamp() + name, FRIENDLY, ROUTE_POINTS, uid)
        points.forEach { route.addPoint(GeoPointMetaData.wrap(it)) }
        route.setRouteMethod(Route.RouteMethod.Walking.name)
        route.setMetaBoolean("archive", true)
        OdmainDetail.encode(Observation(owner = owner, unit = unit)).forEach { (k, v) -> route.setMetaString("odmain.$k", v) }
        RouteMapReceiver.getInstance().routeGroup.addItem(route)
        route.persist(map.mapEventDispatcher, null, javaClass)
        CotMapComponent.getExternalDispatcher().dispatch(CotEventFactory.createCotEvent(route))
        log.info("route sent")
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
        if (hideSights != null) return
        // A layer that passes touches through, holding the chip above ATAK's own bottom corners.
        val layer =
            FrameLayout(context).apply {
                val chip = look.chip(context.getString(R.string.hide_sight), ::hideViewsheds)
                addView(
                    chip,
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                        ).apply { bottomMargin = look.dp(HIDE_MARGIN_DP) },
                )
            }
        look.mapHost()?.addView(layer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        hideSights = layer
    }

    /** Takes ODMain's sight off the map, as Hide sight does: nothing of a stopped plugin stays on it. */
    fun stop() = hideViewsheds()

    private fun hideViewsheds() {
        sights.forEach {
            AtakBroadcast.getInstance().sendBroadcast(
                Intent(ViewShedReceiver.ACTION_DISMISS_VIEWSHED).putExtra(ViewShedReceiver.VIEWSHED_UID, it),
            )
        }
        sights.clear()
        seen.forEach { it.removeFromGroup() }
        seen.clear()
        hideSights?.let { (it.parent as? ViewGroup)?.removeView(it) }
        hideSights = null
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

    /** The APP-6D symbol as ATAK draws it, [size] pixels. */
    fun icon(
        sidc: String,
        size: Int,
    ): Drawable? {
        val hints = ISymbologyProvider.RendererHints().apply { iconSize = size }
        val icon = SymbologyProvider.renderSinglePointIcon(sidc, AttributeSet(), hints) ?: return null
        val bitmap = MarshalManager.marshal(icon, Bitmap::class.java, AndroidBitmap::class.java) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

    /**
     * The symbol table's picture of a line or an area, which has no icon, in white as ATAK's own palette shows it, [size]
     * pixels square like [icon].
     */
    fun preview(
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

    private fun event(
        mark: Mark,
        at: GeoPoint,
    ): CotEvent {
        val now = CoordinatedTime()
        val activity = mark.activity ?: mark.speed?.let { if (it.moving) Activity.MOVING else Activity.STATIONARY }
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", stamp() + (mark.name ?: mark.label)) })
                val colour = mark.colour
                if (colour == null) {
                    addChild(
                        CotDetail("__milicon").apply {
                            setAttribute("id", mark.symbol.sidc)
                            mark.type?.let { addChild(modifier("V", it)) } // equipment type
                            mark.heading?.let { addChild(modifier("Q", it.toString())) } // direction of movement
                        },
                    )
                } else {
                    // ATAK's own coloured spot: every client draws it in this colour, which it would not do to a symbol.
                    addChild(CotDetail("color").apply { setAttribute("argb", colour.toString()) })
                    addChild(CotDetail("usericon").apply { setAttribute("iconsetpath", "COT_MAPPING_SPOTMAP/b-m-p-s-m/$colour") })
                }
                val observation = Observation(activity = activity, heading = mark.heading, owner = mark.owner, unit = mark.unit)
                addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(observation).forEach { (k, v) -> setAttribute(k, v) } })
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts; marks must survive one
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
            type = mark.symbol.cotType
            how = "h-g-i-g-o"
            time = now
            start = now
            stale =
                now.addMinutes(mark.staleMinutes ?: if (ages(mark.symbol.cotType)) staleHours() * MINUTES_PER_HOUR else OWN_STALE_MINUTES)
            val hae = at.altitude.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
            setPoint(CotPoint(at.latitude, at.longitude, hae, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
            setDetail(detail)
        }
    }

    /** The stamp a mark placed now gets: local time, as the user reads the clock. */
    fun stamp(): String =
        Calendar.getInstance().run {
            placedStamp(
                get(Calendar.YEAR),
                get(Calendar.MONTH) + 1,
                get(Calendar.DAY_OF_MONTH),
                get(Calendar.HOUR_OF_DAY),
                get(Calendar.MINUTE),
            )
        }

    private fun modifier(
        code: String,
        value: String,
    ) = CotDetail("unitmodifier").apply {
        setAttribute("code", code)
        setInnerText(value)
    }

    private companion object {
        const val STROKE_WEIGHT = 4.0
        const val EYE_HEIGHT = 2.0 // metres: someone standing in the position
        const val HIDE_MARGIN_DP = 96 // above the scale bar and the self-marker box
        val FRIENDLY = Color.rgb(0x0A, 0x84, 0xFF)
        const val TINT_ALPHA = 0x30

        /** [colour], see-through, to fill an area drawn in it. */
        fun tint(colour: Int) = Color.argb(TINT_ALPHA, Color.red(colour), Color.green(colour), Color.blue(colour))

        val SEEN = Color.argb(0x66, 0x30, 0xD1, 0x58) // what ATAK's viewshed shows as seen, in iOS green
        const val KMH_PER_MS = 3.6
        const val ROUTE_POINTS = "CP" // ATAK names a route's turning points CP1, CP2…
    }
}

/** ATAK's symbol table entry for the APP-6D code [sidc], with its full name and its picture; null if it has none. */
internal fun tableSymbol(sidc: String): ISymbolTable.Symbol? {
    val table = SymbologyProvider.getProviderFromSymbol(sidc)?.symbolTable ?: return null
    return table.getSymbol(sidc) ?: table.getSymbol(sidc.replaceRange(IDENTITY, IDENTITY + 1, "0"))
}

private const val IDENTITY = 3 // the SIDC digit a symbol table may leave at 0
