package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import com.atakmap.map.elevation.ElevationManager
import com.atakmap.math.PointD
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.engine.map.IMapRendererEnums
import gov.tak.api.util.AttributeSet
import gov.tak.platform.marshal.MarshalManager
import gov.tak.platform.symbology.SymbologyProvider
import java.util.UUID
import android.graphics.Bitmap as AndroidBitmap

/** Something a tool can put on the map. A null [uid] means a new mark each time; a fixed one moves the same mark. */
internal data class Placeable(
    val symbol: LandUnitSymbol,
    val label: String,
    val uid: String? = null,
    /** The symbol's unique designation (APP-6D modifier T), e.g. a callsign from the ORBAT. */
    val designation: String? = null,
)

/**
 * The marker engine every marker tool shares: map placement, sending, the "just placed" card with undo, activity and
 * direction, and the widgets the panes are built from. Marks are standard CoT plus `__odmain` (contract/README.md).
 */
internal class MarkerEngine(
    private val context: Context,
    private val log: PluginLog,
) {
    private class Placed(
        val placeable: Placeable,
        val uid: String,
        val at: GeoPoint,
        var observation: Observation,
    )

    private var onTap: ((GeoPoint) -> Unit)? = null
    private var last: Placed? = null
    private val main = Handler(Looper.getMainLooper())

    private val tap =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val handler = onTap ?: return
                val ground = event.pointF?.let(::groundAt) ?: return
                disarm()
                handler(ground)
            }
        }

    /** The next map tap goes to [then] instead of ATAK, once. */
    fun arm(then: (GeoPoint) -> Unit) {
        if (onTap == null) {
            MapView.getMapView().mapEventDispatcher.apply {
                pushListeners()
                clearListeners(MapEvent.MAP_CLICK)
                addMapEventListener(MapEvent.MAP_CLICK, tap)
            }
        }
        onTap = then
    }

    fun disarm() {
        if (onTap == null) return
        onTap = null
        MapView.getMapView().mapEventDispatcher.popListeners()
    }

    /** Sends the mark to this map and the device's TAK groups, and remembers it for the card. */
    fun send(
        placeable: Placeable,
        at: GeoPoint,
    ) {
        val placed = Placed(placeable, placeable.uid ?: "odmain-${UUID.randomUUID()}", at, Observation())
        dispatch(placed)
        last = placed
        log.info("mark sent")
    }

    /** My own position, or null without a GPS fix. */
    fun myPosition(): GeoPoint? =
        MapView
            .getMapView()
            .selfMarker
            ?.point
            ?.takeIf { it.isValid && (it.latitude != 0.0 || it.longitude != 0.0) }

    /** The card shown after a placement: what was sent, Undo, activity and direction. Edits resend the same uid. */
    fun justPlacedCard(onClose: () -> Unit): View {
        val placed = last ?: return View(context)
        val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        card.addView(TextView(context).apply { text = context.getString(R.string.mark_sent, placed.placeable.label) })
        card.addView(
            button(context.getString(R.string.undo)) {
                undo()
                onClose()
            },
        )
        val activityButtons = mutableMapOf<Activity, Button>()
        val activities = GridLayout(context).apply { columnCount = 2 }
        ACTIVITIES.forEach { (activity, label) ->
            activityButtons[activity] =
                button(context.getString(label)) {
                    edit(placed.observation.copy(activity = activity), onClose)
                    highlight(activityButtons, activity)
                }.also(activities::addView)
        }
        card.addView(activities)
        val directionButtons = mutableMapOf<Int, Button>()
        val directions = GridLayout(context).apply { columnCount = 4 }
        DIRECTIONS.forEach { (heading, arrow) ->
            directionButtons[heading] =
                button(arrow) {
                    edit(placed.observation.copy(heading = heading), onClose)
                    highlight(directionButtons, heading)
                }.also(directions::addView)
        }
        card.addView(directions)
        highlight(activityButtons, placed.observation.activity)
        highlight(directionButtons, placed.observation.heading)
        closeLater(onClose)
        return card
    }

    /** A large button with the ATAK-rendered APP-6D icon above the label. */
    fun symbolButton(
        placeable: Placeable,
        onClick: () -> Unit,
    ): Button =
        button(placeable.label, onClick).apply {
            icon(placeable.symbol.sidc)?.let { setCompoundDrawablesWithIntrinsicBounds(null, it, null, null) }
        }

    fun button(
        label: String,
        onClick: () -> Unit,
    ): Button =
        Button(context).apply {
            text = label
            gravity = Gravity.CENTER
            maxLines = 2
            textSize = 14f // sp
            setOnClickListener(
                object : View.OnClickListener {
                    override fun onClick(v: View) = onClick()
                },
            )
        }

    fun highlight(
        buttons: Map<*, Button>,
        selected: Any?,
    ) = buttons.forEach { (key, button) -> button.setTextColor(if (key == selected) Color.YELLOW else Color.WHITE) }

    fun stop() {
        disarm()
        main.removeCallbacksAndMessages(null)
    }

    private fun edit(
        observation: Observation,
        onClose: () -> Unit,
    ) {
        val placed = last ?: return
        placed.observation = observation
        dispatch(placed)
        log.info("mark edited")
        closeLater(onClose) // the card stays while the user is still editing
    }

    private fun closeLater(onClose: () -> Unit) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed(
            object : Runnable {
                override fun run() = onClose()
            },
            CARD_MILLIS,
        )
    }

    private fun undo() {
        val placed = last ?: return
        last = null
        MapView
            .getMapView()
            .rootGroup
            .deepFindUID(placed.uid)
            ?.removeFromGroup()
        val now = CoordinatedTime()
        val delete =
            CotEvent().apply {
                uid = "odmain-${UUID.randomUUID()}"
                type = "t-x-d-d"
                how = "h-g-i-g-o"
                time = now
                start = now
                stale = now.addMinutes(1)
                setPoint(CotPoint(0.0, 0.0, CotPoint.UNKNOWN, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
                setDetail(
                    CotDetail("detail").apply {
                        addChild(
                            CotDetail("link").apply {
                                setAttribute("uid", placed.uid)
                                setAttribute("relation", "none")
                                setAttribute("type", "none")
                            },
                        )
                        addChild(CotDetail("__forcedelete"))
                    },
                )
            }
        CotMapComponent.getExternalDispatcher().dispatch(delete)
        log.info("mark undone")
    }

    private fun dispatch(placed: Placed) {
        val now = CoordinatedTime()
        val symbol = placed.placeable.symbol
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", placed.placeable.designation ?: placed.placeable.label) })
                addChild(
                    CotDetail("__milicon").apply {
                        setAttribute("id", symbol.sidc)
                        placed.placeable.designation?.let { designation ->
                            addChild(
                                CotDetail("unitmodifier").apply {
                                    setAttribute("code", "T")
                                    setInnerText(designation)
                                },
                            )
                        }
                    },
                )
                addChild(
                    CotDetail(OdmainDetail.NAME).apply {
                        OdmainDetail.encode(placed.observation).forEach { (k, v) ->
                            setAttribute(k, v)
                        }
                    },
                )
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts; marks must survive one
                // Standard CoT too, so plain TAK clients see the direction.
                placed.observation.heading?.let { course ->
                    addChild(
                        CotDetail("track").apply {
                            setAttribute("course", course.toString())
                            setAttribute("speed", "0")
                        },
                    )
                }
            }
        val event =
            CotEvent().apply {
                uid = placed.uid
                type = symbol.cotType
                how = "h-g-i-g-o"
                time = now
                start = now
                stale = now.addMinutes(LIFETIME_MINUTES)
                val hae = placed.at.altitude.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
                setPoint(CotPoint(placed.at.latitude, placed.at.longitude, hae, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
                setDetail(detail)
            }
        CotMapComponent.getInternalDispatcher().dispatch(event)
        CotMapComponent.getExternalDispatcher().dispatch(event)
    }

    /** The ground under a screen point, with its elevation (HAE) where ATAK has terrain data, or null off the globe. */
    private fun groundAt(screen: PointF): GeoPoint? {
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

    private fun icon(sidc: String): Drawable? {
        val icon = SymbologyProvider.renderSinglePointIcon(sidc, AttributeSet(), null) ?: return null
        val bitmap = MarshalManager.marshal(icon, Bitmap::class.java, AndroidBitmap::class.java) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

    private companion object {
        const val LIFETIME_MINUTES = 30 // ENEMY_OBSERVATION_LIFETIME_MS
        const val CARD_MILLIS = 10_000L

        val ACTIVITIES =
            listOf(
                Activity.MOVING to R.string.activity_moving,
                Activity.STATIONARY to R.string.activity_stationary,
                Activity.DIGGING_IN to R.string.activity_digging,
                Activity.FIRING to R.string.activity_firing,
            )

        // Map-up is north; language-neutral arrows instead of N, NE, … or P, KO, ….
        val DIRECTIONS =
            listOf(0 to "↑", 45 to "↗", 90 to "→", 135 to "↘", 180 to "↓", 225 to "↙", 270 to "←", 315 to "↖")
    }
}
