package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.contact.Contacts
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import com.atakmap.map.elevation.ElevationManager
import com.atakmap.math.PointD
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.item.placedStamp
import fi.opendefence.atak.main.core.symbol.MilSymbol
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.engine.map.IMapRendererEnums
import gov.tak.api.symbology.ISymbologyProvider
import gov.tak.api.util.AttributeSet
import gov.tak.platform.marshal.MarshalManager
import gov.tak.platform.symbology.SymbologyProvider
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import android.graphics.Bitmap as AndroidBitmap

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

    private fun event(
        mark: Mark,
        at: GeoPoint,
    ): CotEvent {
        val now = CoordinatedTime()
        val activity = mark.speed?.let { if (it.moving) Activity.MOVING else Activity.STATIONARY }
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", stamp() + (mark.name ?: mark.label)) })
                addChild(
                    CotDetail("__milicon").apply {
                        setAttribute("id", mark.symbol.sidc)
                        mark.type?.let { addChild(modifier("V", it)) } // equipment type
                        mark.heading?.let { addChild(modifier("Q", it.toString())) } // direction of movement
                    },
                )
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
            stale = now.addMinutes(LIFETIME_MINUTES)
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
        const val LIFETIME_MINUTES = 30 // ENEMY_OBSERVATION_LIFETIME_MS
        const val KMH_PER_MS = 3.6
    }
}
