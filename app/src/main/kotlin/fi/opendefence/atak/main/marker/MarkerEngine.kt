package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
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
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.engine.map.IMapRendererEnums
import gov.tak.api.symbology.ISymbologyProvider
import gov.tak.api.util.AttributeSet
import gov.tak.platform.marshal.MarshalManager
import gov.tak.platform.symbology.SymbologyProvider
import java.util.UUID
import android.graphics.Bitmap as AndroidBitmap

/** A mark on its way to the map or already there. [at] is null until the user taps the map. */
internal data class Mark(
    val symbol: LandUnitSymbol,
    val label: String,
    val uid: String,
    val at: GeoPoint? = null,
    val observation: Observation = Observation(),
    /** The symbol's unique designation (APP-6D modifier T), e.g. a callsign from the ORBAT. */
    val designation: String? = null,
)

/**
 * The marker engine every marker tool shares: one-shot map taps, sending a mark (a new uid adds it, the same uid
 * updates it everywhere), undo, and the compact widgets the panes are built from. Marks are standard CoT, with count
 * and direction also as APP-6 modifiers so every TAK client draws them, plus `__odmain` (contract/README.md).
 */
internal class MarkerEngine(
    private val context: Context,
    private val log: PluginLog,
) {
    private var onTap: ((GeoPoint) -> Unit)? = null
    private val density = context.resources.displayMetrics.density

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

    fun newUid(): String = "odmain-${UUID.randomUUID()}"

    /** Sends the mark to this map and the device's TAK groups. A mark without a position is not sent. */
    fun send(mark: Mark) {
        val at = mark.at ?: return
        CotMapComponent.getInternalDispatcher().dispatch(event(mark, at))
        CotMapComponent.getExternalDispatcher().dispatch(event(mark, at))
        log.info("mark sent")
    }

    fun undo(mark: Mark) {
        MapView
            .getMapView()
            .rootGroup
            .deepFindUID(mark.uid)
            ?.removeFromGroup()
        val now = CoordinatedTime()
        val delete =
            CotEvent().apply {
                uid = newUid()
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
                                setAttribute("uid", mark.uid)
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

    /** My own position, or null without a GPS fix. */
    fun myPosition(): GeoPoint? =
        MapView
            .getMapView()
            .selfMarker
            ?.point
            ?.takeIf { it.isValid && (it.latitude != 0.0 || it.longitude != 0.0) }

    /** A favourites tile: the ATAK-rendered APP-6D symbol, large, with a short label under it. */
    fun tile(
        sidc: String,
        label: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): Button =
        chip(label, selected, onClick).apply {
            textSize = 12f // sp
            maxLines = 1
            icon(sidc, dp(48))?.let { setCompoundDrawablesWithIntrinsicBounds(null, it, null, null) }
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }

    /** A small rounded button; [selected] fills it. At least 44 dp tall, for gloves. */
    fun chip(
        label: String,
        selected: Boolean,
        onClick: () -> Unit,
    ): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 14f // sp
            gravity = Gravity.CENTER
            minHeight = dp(44)
            minimumHeight = dp(44)
            setTextColor(if (selected) Color.BLACK else Color.WHITE)
            background = rounded(if (selected) SELECTED else CHIP)
            setOnClickListener(
                object : View.OnClickListener {
                    override fun onClick(v: View) = onClick()
                },
            )
        }

    /**
     * The affiliation slider: a pill with [left] and [right]; the active side is the knob, filled with its APP-6
     * colour. A tap anywhere on the other side slides to it.
     */
    fun slider(
        left: Pair<String, Int>,
        right: Pair<String, Int>,
        rightOn: Boolean,
        onChange: (Boolean) -> Unit,
    ): View {
        val track =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                background = rounded(CHIP, 24)
                setPadding(dp(3), dp(3), dp(3), dp(3))
            }
        listOf(false to left, true to right).forEach { (isRight, side) ->
            val on = isRight == rightOn
            val knob =
                TextView(context).apply {
                    text = side.first
                    textSize = 16f // sp
                    gravity = Gravity.CENTER
                    minHeight = dp(44)
                    setTextColor(if (on) Color.BLACK else Color.LTGRAY)
                    if (on) background = rounded(side.second, 22)
                    setOnClickListener(
                        object : View.OnClickListener {
                            override fun onClick(v: View) {
                                if (!on) onChange(isRight)
                            }
                        },
                    )
                }
            track.addView(knob, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        return track
    }

    /** A borderless text action, e.g. "Undo" or "Modifiers ›". */
    fun link(
        label: String,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            text = label
            textSize = 16f // sp
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(0x7F, 0xC8, 0xFF))
            minHeight = dp(44)
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener(
                object : View.OnClickListener {
                    override fun onClick(v: View) = onClick()
                },
            )
        }

    /** A native dropdown; [onSelect] runs only when the user picks something other than [selected]. */
    fun dropdown(
        options: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit,
    ): Spinner =
        Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, options)
            setSelection(selected, false)
            onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>,
                        view: View?,
                        position: Int,
                        id: Long,
                    ) {
                        if (position != selected) onSelect(position)
                    }

                    override fun onNothingSelected(parent: AdapterView<*>) = Unit
                }
        }

    fun dp(value: Int): Int = (value * density).toInt()

    private fun rounded(
        colour: Int,
        radius: Int = 10,
    ) = GradientDrawable().apply {
        setColor(colour)
        cornerRadius = dp(radius).toFloat()
    }

    private fun event(
        mark: Mark,
        at: GeoPoint,
    ): CotEvent {
        val now = CoordinatedTime()
        val observation = mark.observation
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", mark.designation ?: mark.label) })
                addChild(
                    CotDetail("__milicon").apply {
                        setAttribute("id", mark.symbol.sidc)
                        mark.designation?.let { addChild(modifier("T", it)) } // unique designation
                        observation.count?.let { addChild(modifier("C", it.toString())) } // quantity
                        observation.heading?.let { addChild(modifier("Q", it.toString())) } // direction of movement
                    },
                )
                addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(observation).forEach { (k, v) -> setAttribute(k, v) } })
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts; marks must survive one
                observation.heading?.let { course ->
                    addChild(
                        CotDetail("track").apply {
                            setAttribute("course", course.toString())
                            setAttribute("speed", "0")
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

    private fun modifier(
        code: String,
        value: String,
    ) = CotDetail("unitmodifier").apply {
        setAttribute("code", code)
        setInnerText(value)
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

    private fun icon(
        sidc: String,
        size: Int,
    ): Drawable? {
        val hints = ISymbologyProvider.RendererHints().apply { iconSize = size }
        val icon = SymbologyProvider.renderSinglePointIcon(sidc, AttributeSet(), hints) ?: return null
        val bitmap = MarshalManager.marshal(icon, Bitmap::class.java, AndroidBitmap::class.java) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

    private companion object {
        const val LIFETIME_MINUTES = 30 // ENEMY_OBSERVATION_LIFETIME_MS
        val CHIP = Color.rgb(0x3A, 0x3F, 0x47)
        val SELECTED = Color.rgb(0xE8, 0xE8, 0xE8)
    }
}
