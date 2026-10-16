package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.drawing.mapItems.DrawingShape
import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapView
import com.atakmap.android.toolbar.widgets.TextContainer
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.coremap.maps.coords.GeoPointMetaData
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.ScreenPoint
import fi.opendefence.atak.main.core.symbol.simplify

/**
 * The pen, for lines and areas, the same in every ODMain tool: the map darkens and a card shows the gestures. One
 * finger draws, and the stroke becomes the few corners it means; a tap adds a corner; two fingers move and zoom the
 * map as always. Undo takes back the last stroke or tap, Done finishes, Cancel leaves.
 */
internal class Pen(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look
    private var overlay: View? = null
    private var preview: DrawingShape? = null
    private val corners = mutableListOf<GeoPoint>()
    private val marks = mutableListOf<Int>() // the corner count before each stroke or tap, for undo
    private var stroke = mutableListOf<PointF>()
    private var closed = false
    private var onDone: ((List<GeoPoint>) -> Unit)? = null

    // One-finger drags draw instead of panning; taps add corners. Scale and move stay ATAK's: two fingers still work.
    // On top of a mark the same: the touch is the pen's, never a drag of the mark or its menu.
    private val listener =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val at = event.pointF ?: return
                when (event.type) {
                    MapEvent.MAP_PRESS, MapEvent.ITEM_PRESS -> {
                        stroke = mutableListOf(PointF(at.x, at.y))
                    }

                    MapEvent.MAP_DRAW, MapEvent.ITEM_DRAG_STARTED, MapEvent.ITEM_DRAG_CONTINUED -> {
                        stroke.add(PointF(at.x, at.y))
                        show(corners + stroke.mapNotNull(engine::groundAt))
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

    fun start(
        closed: Boolean,
        prompt: String? = null,
        onDone: (List<GeoPoint>) -> Unit,
    ) {
        stop()
        this.closed = closed
        this.onDone = onDone
        val map = MapView.getMapView()
        val host = look.mapHost() ?: return
        val view = layer()
        host.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = view
        map.mapEventDispatcher.apply {
            pushListeners()
            DRAWING.forEach(::clearListeners)
            HANDLED.forEach { addMapEventListener(it, listener) }
        }
        // As ATAK's own drawing tools: a tap on overlapping marks is the tool's, not a list to choose a mark from.
        map.mapTouchController.apply {
            skipDeconfliction(true)
            setToolActive(true)
        }
        TextContainer.getInstance().displayPrompt(
            prompt ?: context.getString(if (closed) R.string.pen_prompt_area else R.string.pen_prompt_line),
        )
    }

    fun stop() {
        val view = overlay ?: return
        overlay = null
        (view.parent as? ViewGroup)?.removeView(view)
        MapView.getMapView().mapTouchController.apply {
            skipDeconfliction(false)
            setToolActive(false)
        }
        MapView.getMapView().mapEventDispatcher.popListeners()
        TextContainer.getInstance().closePrompt()
        preview?.removeFromGroup()
        preview = null
        corners.clear()
        marks.clear()
        onDone = null
    }

    private fun endStroke() {
        val drawn = stroke
        stroke = mutableListOf()
        if (drawn.size < 2) return // a tap: MAP_CLICK adds it
        val kept = simplify(drawn.map { ScreenPoint(it.x.toDouble(), it.y.toDouble()) }, look.dp(TOLERANCE_DP).toDouble())
        add(kept.mapNotNull { engine.groundAt(PointF(it.x.toFloat(), it.y.toFloat())) })
    }

    private fun add(points: List<GeoPoint>) {
        if (points.isEmpty()) return
        marks.add(corners.size)
        corners.addAll(points)
        show(corners)
    }

    private fun undo() {
        val back = marks.removeLastOrNull() ?: return
        while (corners.size > back) corners.removeAt(corners.lastIndex)
        show(corners)
    }

    private fun done() {
        val points = corners.toList()
        if (points.size < if (closed) 3 else 2) return
        val then = onDone
        stop()
        then?.invoke(points)
    }

    /** The shape so far, drawn by ATAK itself, so it follows the map as it moves. */
    private fun show(points: List<GeoPoint>) {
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
            val card = hint()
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
                        look.chip(context.getString(R.string.cancel), ::stop),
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
        const val BUTTONS_DP = 84 // the card sits above the buttons
        const val ICON_DP = 48
    }
}
