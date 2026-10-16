package fi.opendefence.atak.main.enemy

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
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
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LandUnit
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.engine.map.IMapRendererEnums
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.Pane
import gov.tak.api.ui.PaneBuilder
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.api.util.AttributeSet
import gov.tak.platform.marshal.MarshalManager
import gov.tak.platform.symbology.SymbologyProvider
import java.util.UUID
import android.graphics.Bitmap as AndroidBitmap

/**
 * The Enemy toolset, S1: toolbar icon → pick a unit (echelon preset) → tap the map. The mark is drawn at once and
 * sent to the device's TAK groups as standard CoT plus the `__odmain` detail.
 */
internal class EnemyTool(
    private val context: Context,
    private val ui: IHostUIService?,
    private val log: PluginLog,
) {
    private var echelon = Echelon.PLATOON
    private var chosen: LandUnit? = null
    private var armed = false
    private var pane: Pane? = null
    private lateinit var hint: TextView
    private val echelonButtons = mutableMapOf<Echelon, Button>()

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(context.getString(R.string.enemy), marshalIcon(context.getDrawable(R.drawable.ic_plugin)))
            .setIdentifier(IDENTIFIER) // stable: role loadouts refer to it (spike S0-4)
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = show()
                },
            ).build()

    private val tap =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val unit = chosen ?: return
                val at = event.pointF ?: return
                val ground = groundAt(at) ?: return
                place(LandUnitSymbol(Identity.HOSTILE, unit, echelon), ground)
                disarm()
            }
        }

    fun stop() {
        disarm()
        pane?.let { ui?.closePane(it) }
        pane = null
    }

    private fun show() {
        val host = ui ?: return
        val shown =
            pane ?: PaneBuilder(palette())
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.6)
                .build()
                .also { pane = it }
        if (!host.isPaneVisible(shown)) host.showPane(shown, null)
    }

    private fun palette(): View {
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        hint = TextView(context).apply { text = context.getString(R.string.enemy_pick) }
        root.addView(hint)
        val grid = GridLayout(context).apply { columnCount = 3 }
        PALETTE.forEach { (unit, label) -> grid.addView(unitButton(unit, label)) }
        root.addView(grid)
        val row = GridLayout(context).apply { columnCount = 3 }
        ECHELONS.forEach { (e, label) ->
            row.addView(
                Button(context).apply {
                    text = context.getString(label)
                    setOnClickListener(
                        object : View.OnClickListener {
                            override fun onClick(v: View) = selectEchelon(e)
                        },
                    )
                    echelonButtons[e] = this
                },
            )
        }
        root.addView(row)
        selectEchelon(echelon)
        return root
    }

    private fun unitButton(
        unit: LandUnit,
        label: Int,
    ): Button =
        Button(context).apply {
            text = context.getString(label)
            gravity = Gravity.CENTER
            symbolIcon(
                LandUnitSymbol(Identity.HOSTILE, unit, Echelon.NONE).sidc,
            )?.let { setCompoundDrawablesWithIntrinsicBounds(null, it, null, null) }
            setOnClickListener(
                object : View.OnClickListener {
                    override fun onClick(v: View) = arm(unit)
                },
            )
        }

    private fun selectEchelon(e: Echelon) {
        echelon = e
        echelonButtons.forEach { (key, button) -> button.setTextColor(if (key == e) Color.YELLOW else Color.WHITE) }
    }

    private fun arm(unit: LandUnit) {
        chosen = unit
        hint.text = context.getString(R.string.enemy_tap_map)
        if (armed) return
        MapView.getMapView().mapEventDispatcher.apply {
            pushListeners()
            clearListeners(MapEvent.MAP_CLICK)
            addMapEventListener(MapEvent.MAP_CLICK, tap)
        }
        armed = true
    }

    private fun disarm() {
        if (!armed) return
        MapView.getMapView().mapEventDispatcher.popListeners()
        armed = false
        chosen = null
        if (::hint.isInitialized) hint.text = context.getString(R.string.enemy_pick)
    }

    private fun place(
        symbol: LandUnitSymbol,
        at: GeoPoint,
    ) {
        val now = CoordinatedTime()
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", context.getString(R.string.enemy_label)) })
                addChild(CotDetail("__milicon").apply { setAttribute("id", symbol.sidc) })
                addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(Observation()).forEach { (k, v) -> setAttribute(k, v) } })
            }
        val event =
            CotEvent().apply {
                uid = "odmain-${UUID.randomUUID()}"
                type = symbol.cotType
                how = "h-g-i-g-o"
                time = now
                start = now
                stale = now.addMinutes(30) // ENEMY_OBSERVATION_LIFETIME_MS
                val hae = at.altitude.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
                setPoint(CotPoint(at.latitude, at.longitude, hae, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
                setDetail(detail)
            }
        CotMapComponent.getInternalDispatcher().dispatch(event)
        CotMapComponent.getExternalDispatcher().dispatch(event)
        log.info("enemy mark sent")
        Toast.makeText(MapView.getMapView().context, context.getString(R.string.enemy_sent), Toast.LENGTH_SHORT).show()
    }

    /** The ground under a screen point, with its elevation (HAE) where ATAK has terrain data, or null off the globe. */
    private fun groundAt(screen: android.graphics.PointF): GeoPoint? {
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

    private fun symbolIcon(sidc: String): Drawable? {
        val icon = SymbologyProvider.renderSinglePointIcon(sidc, AttributeSet(), null) ?: return null
        val bitmap = MarshalManager.marshal(icon, Bitmap::class.java, AndroidBitmap::class.java) ?: return null
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun marshalIcon(drawable: Drawable?): Bitmap = MarshalManager.marshal(drawable, Drawable::class.java, Bitmap::class.java)

    private companion object {
        const val IDENTIFIER = "fi.opendefence.atak.main.enemy"

        val PALETTE =
            listOf(
                LandUnit.INFANTRY to R.string.unit_infantry,
                LandUnit.MECHANIZED_INFANTRY to R.string.unit_mech_infantry,
                LandUnit.ARMOR to R.string.unit_armor,
                LandUnit.ANTI_ARMOR to R.string.unit_anti_armor,
                LandUnit.FIELD_ARTILLERY to R.string.unit_artillery,
                LandUnit.MORTAR to R.string.unit_mortar,
                LandUnit.RECONNAISSANCE to R.string.unit_recon,
                LandUnit.UNMANNED_AERIAL to R.string.unit_uas,
                LandUnit.UNSPECIFIED to R.string.unit_unknown,
            )

        val ECHELONS =
            listOf(
                Echelon.TEAM to R.string.echelon_team,
                Echelon.SQUAD to R.string.echelon_squad,
                Echelon.PLATOON to R.string.echelon_platoon,
                Echelon.COMPANY to R.string.echelon_company,
                Echelon.NONE to R.string.echelon_none,
            )
    }
}
