package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.drawing.mapItems.DrawingShape
import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapTouchController
import com.atakmap.android.maps.MapView
import com.atakmap.android.toolbar.Tool
import com.atakmap.android.toolbar.ToolManagerBroadcastReceiver
import com.atakmap.android.toolbar.widgets.TextContainer
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.coords.GeoPointMetaData
import com.atakmap.map.elevation.ElevationManager
import com.atakmap.math.PointD
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.hasNoSize
import fi.opendefence.atak.main.core.symbol.ScreenPoint
import fi.opendefence.atak.main.core.symbol.simplify
import gov.tak.api.engine.map.IMapRendererEnums
import java.util.SortedSet
import kotlin.math.hypot

/**
 * The pen, for lines and areas, the same in every ODMain tool: the map darkens and a card shows the gestures till the
 * first stroke or tap. One finger draws, and the stroke becomes the few corners it means; a tap adds a corner; two
 * fingers move and zoom the map as always. Undo takes back the last stroke or tap, Done finishes, Cancel leaves, and
 * so does BACK, which ATAK hands to the tool in use.
 */
internal class Pen(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look
    private var overlay: View? = null
    private var gestures: View? = null // the card, out of the way once something is drawn
    private var tool: PenTool? = null
    private var prompt = ""
    private var hinted = false // the prompt says what Done is missing
    private var preview: DrawingShape? = null
    private val corners = mutableListOf<GeoPoint>()
    private val marks = mutableListOf<Int>() // the corner count before each stroke or tap, for undo
    private var stroke = mutableListOf<Drawn>()
    private var closed = false
    private var onDone: ((List<GeoPoint>) -> Unit)? = null

    // Told when the pen ends without a finished stroke: Cancel, BACK, another start, or [stop].
    private var onCancel: (() -> Unit)? = null
    private var started = 0L
    private var early = false // this touch came too soon after the start

    /** Whether the pen is drawing: the map's touches are its own. */
    val active: Boolean get() = tool != null

    // One-finger drags draw instead of panning; taps add corners. Scale and move stay ATAK's: two fingers still work.
    // On top of a mark the same: the touch is the pen's, never a drag of the mark or its menu.
    private val listener =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                if (overlay == null) return // a stopped pen draws nothing, whatever is left on the map's listeners
                // ATAK 5.9 deprecates getPointF() for getPointF(int), which 5.6 to 5.8 lack; 5.12 removes it.
                @Suppress("DEPRECATION")
                val at = event.pointF ?: return
                if (event.type == MapEvent.MAP_PRESS || event.type == MapEvent.ITEM_PRESS) {
                    early = SystemClock.uptimeMillis() - started < ViewConfiguration.getDoubleTapTimeout()
                }
                if (early) return // the second tap of a double tap on the button that started the pen
                when (event.type) {
                    MapEvent.MAP_PRESS, MapEvent.ITEM_PRESS -> {
                        stroke = mutableListOf(onGround(at))
                    }

                    MapEvent.MAP_DRAW, MapEvent.ITEM_DRAG_STARTED, MapEvent.ITEM_DRAG_CONTINUED -> {
                        stroke.add(onGround(at))
                        show(corners + stroke.mapNotNull { it.ground })
                    }

                    MapEvent.MAP_RELEASE, MapEvent.ITEM_DRAG_DROPPED -> {
                        endStroke()
                    }

                    MapEvent.MAP_CLICK, MapEvent.ITEM_CLICK -> {
                        engine.groundAt(at)?.let { add(listOf(it)) }
                    }
                }
            }
        }

    // While the pen runs no item is ever under the finger, so a stroke that starts over overlapping marks draws, and
    // ATAK's long press never opens its move list: skipDeconfliction alone does not stop that.
    private val hits =
        object : MapTouchController.DeconflictionListener {
            override fun onConflict(sortedSet: SortedSet<MapItem>) = sortedSet.clear()
        }

    /** Starts the pen. [onDone] gets the finished corners; [onCancel] hears when it ends without them. */
    fun start(
        closed: Boolean,
        prompt: String? = null,
        onCancel: (() -> Unit)? = null,
        onDone: (List<GeoPoint>) -> Unit,
    ) {
        stop()
        val host = look.mapHost() ?: return run { onCancel?.invoke() }
        this.onCancel = onCancel
        this.closed = closed
        this.onDone = onDone
        this.prompt = prompt ?: context.getString(if (closed) R.string.pen_prompt_area else R.string.pen_prompt_line)
        val view = layer()
        host.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = view
        // One of ATAK's tools while it draws: ATAK ends the tool in use before it, and ends it before any other begins,
        // so each tool's map listeners come off in the order they went on.
        val tool = PenTool(MapView.getMapView())
        this.tool = tool
        ToolManagerBroadcastReceiver.getInstance().apply {
            registerTool(TOOL, tool)
            startTool(TOOL, Bundle())
        }
        engine.busyChanged() // the map's touches are the pen's now
    }

    fun stop() {
        val tool = tool ?: return
        val tools = ToolManagerBroadcastReceiver.getInstance()
        // Through ATAK when it is the tool in use, so ATAK knows it is over; either way onToolEnd clears up.
        if (tools.activeTool === tool) tools.endCurrentTool() else tool.end()
        clear()
    }

    private inner class PenTool(
        map: MapView,
    ) : Tool(map, TOOL) {
        override fun onToolBegin(extras: Bundle): Boolean {
            started = SystemClock.uptimeMillis()
            early = false
            pushMapListeners()
            _mapView.mapEventDispatcher.apply {
                DRAWING.forEach(::clearListeners)
                HANDLED.forEach { addMapEventListener(it, listener) }
            }
            // As ATAK's own drawing tools: a tap on overlapping marks is the tool's, not a list to choose a mark from.
            _mapView.mapTouchController.apply {
                addDeconflictionListener(hits)
                skipDeconfliction(true)
                setToolActive(true)
            }
            TextContainer.getInstance().displayPrompt(prompt)
            hinted = false
            return true
        }

        // ATAK takes the pen's map listeners off once this returns.
        override fun onToolEnd() {
            _mapView.mapTouchController.apply {
                removeDeconflictionListener(hits)
                skipDeconfliction(false)
                setToolActive(false)
            }
            TextContainer.getInstance().closePrompt()
            clear()
        }

        override fun dispose() = Unit

        fun end() = endTool()
    }

    private fun clear() {
        MapView.getMapView()?.mapTouchController?.removeDeconflictionListener(hits)
        val view = overlay ?: return
        overlay = null
        gestures = null
        tool = null
        ToolManagerBroadcastReceiver.getInstance().unregisterTool(TOOL)
        (view.parent as? ViewGroup)?.removeView(view)
        preview?.removeFromGroup()
        preview = null
        corners.clear()
        marks.clear()
        onDone = null
        engine.busyChanged()
        onCancel?.also { onCancel = null }?.invoke()
    }

    /** A stroke's point as the finger drew it, and the ground under it then: the map may move before the finger lifts. */
    private class Drawn(
        val screen: ScreenPoint,
        val ground: GeoPoint?,
    )

    // Put on the ground once, as it comes, and without its height, which only the corners kept need. The same ray
    // cast as a tap's, so a drawn corner and a tapped one land on the same surface.
    private fun onGround(at: PointF): Drawn {
        val ground = GeoPoint.createMutable()
        val hit =
            MapView.getMapView().renderer3.inverse(
                PointD(at),
                ground,
                IMapRendererEnums.InverseMode.RayCast,
                0,
                IMapRendererEnums.DisplayOrigin.UpperLeft,
            )
        val onGlobe = hit != IMapRendererEnums.InverseResult.None && ground.isValid
        return Drawn(ScreenPoint(at.x.toDouble(), at.y.toDouble()), if (onGlobe) ground else null)
    }

    private fun endStroke() {
        val drawn = stroke
        stroke = mutableListOf()
        if (drawn.size < 2) return // a tap: MAP_CLICK adds it
        // The corners are some of the very points simplify is given; each brings its ground along.
        val kept = simplify(drawn.map { it.screen }, look.dp(TOLERANCE_DP).toDouble())
        val ground = drawn.filter { p -> kept.any { it === p.screen } }.mapNotNull { it.ground }
        add(ground.map { GeoPoint(it.latitude, it.longitude, ElevationManager.getElevation(it.latitude, it.longitude, null)) })
    }

    private fun add(points: List<GeoPoint>) {
        val before = corners.size
        points.forEach { if (corners.isEmpty() || !same(corners.last(), it)) corners.add(it) }
        if (corners.size == before) return
        marks.add(before)
        if (hinted) TextContainer.getInstance().displayPrompt(prompt)
        hinted = false
        show(corners)
    }

    // Corners a few dp apart on the map as it is now are one corner, tapped or drawn twice.
    private fun same(
        a: GeoPoint,
        b: GeoPoint,
    ): Boolean {
        val map = MapView.getMapView()
        val p = map.forward(a)
        val q = map.forward(b)
        return hypot(p.x - q.x, p.y - q.y) < look.dp(SAME_DP)
    }

    private fun undo() {
        val back = marks.removeLastOrNull() ?: return
        while (corners.size > back) corners.removeAt(corners.lastIndex)
        show(corners)
    }

    private fun done() {
        // An outline drawn back to its start closes itself: that last corner is the first.
        val points = corners.toList().let { if (closed && it.size > 1 && same(it.first(), it.last())) it.dropLast(1) else it }
        if (points.size < (if (closed) 3 else 2) || flat(points)) {
            TextContainer.getInstance().displayPrompt(context.getString(if (closed) R.string.pen_few_area else R.string.pen_few_line))
            hinted = true
            return
        }
        val then = onDone
        onCancel = null // a finished stroke is no cancel
        stop()
        then?.invoke(points)
    }

    // A line or an area with no real size, a few metres being none.
    private fun flat(points: List<GeoPoint>): Boolean {
        val plane = Plane(points.first().latitude, points.first().longitude)
        return hasNoSize(points.map { plane.xy(it.latitude, it.longitude) }, closed, FEW_METRES)
    }

    /** The shape so far, drawn by ATAK itself, so it follows the map as it moves. */
    private fun show(points: List<GeoPoint>) {
        gestures?.visibility = if (points.isEmpty()) View.VISIBLE else View.GONE
        val shape =
            preview ?: DrawingShape(MapView.getMapView(), MapView.getMapView().rootGroup, "odmain-pen-preview").also {
                it.strokeColor = PREVIEW
                it.strokeWeight = STROKE
                it.setClosed(closed)
                MapView.getMapView().rootGroup.addItem(it)
                preview = it
            }
        shape.setPoints(points.map { GeoPointMetaData.wrap(it) }.toTypedArray())
    }

    /** The dim layer: it passes every touch through to the map, except on its card and buttons. */
    private fun layer(): View =
        FrameLayout(context).apply {
            setBackgroundColor(DIM)
            val card = hint().also { gestures = it }
            addView(
                card,
                FrameLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.START,
                    ).apply {
                        val m = look.dp(16)
                        setMargins(m, m, m, look.dp(BUTTONS_DP))
                    },
            )
            val buttons =
                look.grid(
                    listOf(
                        look.chip(context.getString(R.string.undo), ::undo),
                        look.cancel(::stop),
                        look.chip(context.getString(R.string.done), ::done, Look.Kind.STRONG),
                    ),
                    3,
                )
            addView(
                buttons,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                    val m = look.dp(12)
                    setMargins(m, 0, m, m)
                },
            )
        }

    /** The gestures as pictures: one finger drawing a line, two fingers moving the map. */
    private fun hint(): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = look.card()
            val pad = look.dp(12)
            setPadding(pad, pad, pad, pad)
            addView(gesture(icon(1), R.string.pen_hint_draw))
            addView(gesture(icon(2), R.string.pen_hint_move), look.rowParams())
        }

    private fun icon(fingers: Int): View =
        GestureIcon(context).apply {
            this.fingers = fingers
            dot = look.dp(5).toFloat()
            thickness(look.dp(3).toFloat())
        }

    private fun gesture(
        icon: View,
        text: Int,
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon, LinearLayout.LayoutParams(look.dp(ICON_DP), look.dp(ICON_DP * 2 / 3)))
            addView(
                TextView(context).apply {
                    setText(text)
                    textSize = 14f // sp
                    setTextColor(Color.WHITE)
                    setPadding(look.dp(10), 0, 0, 0)
                },
            )
        }

    /** A small drawing of a gesture: one finger and the squiggle it draws, or two fingers and a two-way arrow. */
    private class GestureIcon(
        context: Context,
    ) : View(context) {
        var fingers = 1
        var dot = 0f
        private val path = Path()
        private val ink =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Look.ACCENT
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
        private val tip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

        fun thickness(width: Float) {
            ink.strokeWidth = width
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (fingers == 1) {
                path.reset()
                path.moveTo(w * 0.1f, h * 0.7f)
                path.cubicTo(w * 0.35f, h * 0.1f, w * 0.55f, h * 0.95f, w * 0.85f, h * 0.35f)
                canvas.drawPath(path, ink)
                canvas.drawCircle(w * 0.85f, h * 0.35f, dot, tip)
            } else {
                canvas.drawLine(w * 0.15f, h * 0.5f, w * 0.85f, h * 0.5f, ink)
                canvas.drawLine(w * 0.15f, h * 0.5f, w * 0.27f, h * 0.35f, ink)
                canvas.drawLine(w * 0.15f, h * 0.5f, w * 0.27f, h * 0.65f, ink)
                canvas.drawLine(w * 0.85f, h * 0.5f, w * 0.73f, h * 0.35f, ink)
                canvas.drawLine(w * 0.85f, h * 0.5f, w * 0.73f, h * 0.65f, ink)
                canvas.drawCircle(w * 0.42f, h * 0.2f, dot, tip)
                canvas.drawCircle(w * 0.58f, h * 0.2f, dot, tip)
            }
        }
    }

    private companion object {
        const val TOOL = "fi.opendefence.atak.main.marker.Pen"

        // What ATAK does with a one-finger drag or a tap on the map or a mark, set aside while the pen draws.
        val DRAWING =
            listOf(
                MapEvent.MAP_SCROLL,
                MapEvent.MAP_DRAW,
                MapEvent.MAP_PRESS,
                MapEvent.MAP_RELEASE,
                MapEvent.MAP_CLICK,
                MapEvent.MAP_LONG_PRESS,
                MapEvent.MAP_DOUBLE_TAP,
                MapEvent.MAP_CONFIRMED_CLICK,
                MapEvent.ITEM_PRESS,
                MapEvent.ITEM_RELEASE,
                MapEvent.ITEM_CLICK, // a corner on top of a mark, not its menu
                MapEvent.ITEM_CONFIRMED_CLICK,
                MapEvent.ITEM_LONG_PRESS,
                MapEvent.ITEM_DOUBLE_TAP,
                MapEvent.ITEM_DRAG_STARTED, // a stroke over a mark, which must not move it
                MapEvent.ITEM_DRAG_CONTINUED,
                MapEvent.ITEM_DRAG_DROPPED,
            )

        // The events the pen draws with.
        val HANDLED =
            listOf(
                MapEvent.MAP_PRESS,
                MapEvent.MAP_DRAW,
                MapEvent.MAP_RELEASE,
                MapEvent.MAP_CLICK,
                MapEvent.ITEM_PRESS,
                MapEvent.ITEM_CLICK,
                MapEvent.ITEM_DRAG_STARTED,
                MapEvent.ITEM_DRAG_CONTINUED,
                MapEvent.ITEM_DRAG_DROPPED,
            )
        val DIM = Color.argb(0x50, 0, 0, 0)
        val PREVIEW = Color.rgb(0x0A, 0x84, 0xFF)
        const val STROKE = 4.0
        const val TOLERANCE_DP = 6 // a wobble smaller than this is not a corner
        const val SAME_DP = 8
        const val FEW_METRES = 3.0
        const val BUTTONS_DP = 84 // the card sits above the buttons
        const val ICON_DP = 48
    }
}
