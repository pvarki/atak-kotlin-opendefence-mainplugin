package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.atakmap.android.maps.MapView
import com.atakmap.android.toolbar.widgets.TextContainer
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.map.AtakMapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.fire.FiringArea
import fi.opendefence.atak.main.core.fire.Grid
import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Terrain
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.fire.fightingPosition
import fi.opendefence.atak.main.core.fire.inside
import fi.opendefence.atak.main.core.fire.lookouts
import fi.opendefence.atak.main.core.fire.normal
import fi.opendefence.atak.main.core.fire.patches
import fi.opendefence.atak.main.core.fire.pointAlong
import fi.opendefence.atak.main.core.fire.visible
import kotlin.math.hypot

/**
 * The firing area, set right after a fighting or firing position is placed. It first shows all the ground that can be
 * seen from the position; dragging the left and right limits, and the range if there is one, cuts it down to the
 * firing area. Two fingers, or one away from the handles, move the map as always. Cancel, or BACK, drops it all.
 */
internal class FireEditor(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look
    private var layer: Layer? = null

    // Told when the editor ends without a result: Cancel, BACK, another start, or [stop].
    private var onCancel: (() -> Unit)? = null
    private val back = BackKey(::stop)

    /** Whether a firing area is being set: the map's touches are its own. */
    val active: Boolean get() = layer != null

    /** A firing area as set, on the map: its outline, a fighting position's symbol, and the seen ground in it. */
    class Result(
        val outline: List<GeoPoint>,
        val symbol: List<GeoPoint>?,
        val seen: List<List<GeoPoint>>,
    )

    /**
     * Starts from [from], the position's point or its line, facing [facing]. [onDone] gets the result, or null when
     * the user skips the firing area; it is not called when the user cancels, [onCancel] is: on Cancel, BACK, another
     * start or [stop], and never after [onDone].
     */
    fun start(
        from: List<GeoPoint>,
        facing: Double,
        onCancel: (() -> Unit)? = null,
        onDone: (Result?) -> Unit,
    ) {
        stop()
        val host = look.mapHost() ?: return run { onCancel?.invoke() }
        this.onCancel = onCancel
        val view = Layer(MapView.getMapView(), from, facing, onDone)
        host.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        layer = view
        MapView.getMapView().addOnMapMovedListener(view.follow)
        MapView.getMapView().addOnKeyListener(back)
        TextContainer.getInstance().displayPrompt(context.getString(R.string.fire_working))
        engine.busyChanged() // the map's touches are the editor's now
    }

    fun stop() {
        val view = layer ?: return
        layer = null
        MapView.getMapView()?.apply {
            removeOnMapMovedListener(view.follow)
            removeOnKeyListener(back)
        }
        (view.parent as? ViewGroup)?.removeView(view)
        TextContainer.getInstance().closePrompt()
        engine.busyChanged()
        onCancel?.also { onCancel = null }?.invoke()
    }

    private enum class Handle { LEFT, RIGHT, RANGE }

    private inner class Layer(
        private val map: MapView,
        from: List<GeoPoint>,
        facing: Double,
        private val onDone: (Result?) -> Unit,
    ) : FrameLayout(context) {
        private val plane = Plane(from.first().latitude, from.first().longitude)
        private val points = from.map { plane.xy(it.latitude, it.longitude) }
        private val line = points.size > 1

        // A line starts facing ahead of it, 120° wide; a point starts all round, its seam behind it.
        private var left = if (line) normal(facing - HALF_WIDTH) else normal(facing + HALF_TURN)
        private var right = if (line) normal(facing + HALF_WIDTH) else left
        private var range: Double? = null
        private var ordered = FiringArea.leftToRight(points, facing)
        private var dragging: Handle? = null

        // Worked out once, in the background: what can be seen all round; then cut to the area on each change.
        private var grid: Grid? = null
        private var seen: BooleanArray? = null
        private var rings: List<List<Xy>> = emptyList()
        private var cuts = 0 // the last cut asked for: an earlier one that finishes after it is dropped
        private var waiting = false

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SEEN }
        private val edge =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = look.dp(2).toFloat()
            }
        private val symbolInk = Paint(edge).apply { color = Look.ACCENT }
        private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val knobText =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = look.dp(13).toFloat()
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
        private val seenPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val edgePath = Path()
        private val symbolPath = Path()

        // Drawn again when the map moves under it, and on each change; never every frame.
        val follow =
            object : AtakMapView.OnMapMovedListener {
                override fun onMapMoved(
                    view: AtakMapView,
                    animate: Boolean,
                ) = postInvalidate()
            }

        init {
            setWillNotDraw(false)
            val edits =
                listOfNotNull(
                    if (line) look.chip(context.getString(R.string.flip), ::flip) else null,
                    look.chip(context.getString(R.string.no_range), ::clearRange),
                )
            // Cancel and Done where the pen, just before, has them.
            val ends =
                listOf(
                    look.chip(context.getString(R.string.skip), ::skip),
                    look.cancel(::stop),
                    look.chip(context.getString(R.string.done), ::done, Look.Kind.STRONG),
                )
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(look.grid(edits, 2))
                    addView(look.grid(ends, ends.size))
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                    val m = look.dp(12)
                    setMargins(m, 0, m, m)
                },
            )
            // A plain thread: Kotlin's thread {} sets a class loader, which the deny scan refuses.
            Thread(
                object : Runnable {
                    override fun run() = work()
                },
                "odmain-sight",
            ).start()
        }

        private fun area() = FiringArea(ordered, left, right, range)

        // What can be seen all round, out to ODMain's sight, from the point or along the line. A thread of ODMain's own:
        // what its work throws is counted and answered as no data, never rethrown, as that would end ATAK.
        private fun work() {
            try {
                val whole = FiringArea(points, 0.0, 0.0)
                val g = Grid.around(whole)
                val terrain = Terrain(g, engine.heights(g, plane))
                val from = lookouts(points, g.cell * LOOKOUT_CELLS)
                val s = visible(terrain, from)
                // As visible() has it: a lookout without ground under it sees nothing, whatever data there is around it.
                val known = from.any { !terrain.height(it).isNaN() }
                post(
                    object : Runnable {
                        override fun run() {
                            if (layer !== this@Layer) return
                            grid = g
                            seen = s
                            TextContainer.getInstance().displayPrompt(
                                context.getString(if (known) R.string.fire_prompt else R.string.fire_no_data),
                            )
                            cut()
                            if (waiting) done()
                        }
                    },
                )
            } catch (_: RuntimeException) {
                engine.failures.note("in the firing area's sight thread")
                post(
                    object : Runnable {
                        override fun run() {
                            if (layer === this@Layer) TextContainer.getInstance().displayPrompt(context.getString(R.string.fire_no_data))
                        }
                    },
                )
            }
        }

        // The seen ground cut to the area as it is now, off the main thread, so letting go never stalls the map.
        private fun cut() {
            val g = grid ?: return
            val s = seen ?: return
            val outline = area().outline()
            val asked = ++cuts
            Thread(
                object : Runnable {
                    override fun run() {
                        // A thread of ODMain's own: what its work throws is counted, never rethrown, as that would end ATAK.
                        try {
                            val cut = seenIn(g, s, outline)
                            post(
                                object : Runnable {
                                    override fun run() {
                                        if (layer !== this@Layer || asked != cuts) return
                                        rings = cut
                                        invalidate()
                                    }
                                },
                            )
                        } catch (_: RuntimeException) {
                            engine.failures.note("in the firing area's cut thread")
                        }
                    }
                },
                "odmain-cut",
            ).start()
        }

        private fun skip() {
            onCancel = null // a skip is an answer, not a cancel
            stop()
            onDone(null)
        }

        // The same spread, on the other side of the line: both limits turn round, so the line's ends swap sides.
        private fun flip() {
            left = normal(left + HALF_TURN)
            right = normal(right + HALF_TURN)
            settle()
        }

        private fun clearRange() {
            range = null
            settle()
        }

        private fun done() {
            val g = grid
            val s = seen
            if (g == null || s == null) {
                waiting = true // finishes once the ground is worked out
                return
            }
            // The ends and the seen ground as the limits now are, whatever happened to the last drag or cut.
            ordered = FiringArea.leftToRight(points, area().facing)
            val area = area()
            val outline = area.outline()
            val result =
                Result(
                    outline.map(::geo),
                    if (line) fightingPosition(ordered, area).map(::geo) else null,
                    seenIn(g, s, outline).map { ring -> ring.map(::geo) },
                )
            onCancel = null
            stop()
            onDone(result)
        }

        // After a change: which end is left may have swapped; cut the seen ground again.
        private fun settle() {
            ordered = FiringArea.leftToRight(points, area().facing)
            cut()
            invalidate() // also before the seen ground is worked out
        }

        private fun geo(p: Xy) = GeoPoint(plane.lat(p), plane.lon(p))

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    measure()
                    dragging = nearest(event.x, event.y)
                    return dragging != null // elsewhere, the map has the touch
                }

                MotionEvent.ACTION_MOVE -> {
                    drag(event.x, event.y)
                }

                MotionEvent.ACTION_UP -> {
                    performClick() // letting go sets the limit, like a click
                    dragging = null
                    settle()
                }

                MotionEvent.ACTION_CANCEL -> {
                    dragging = null
                    settle() // the limit stays where the drag left it
                }
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        private fun drag(
            x: Float,
            y: Float,
        ) {
            val handle = dragging ?: return
            val at = engine.groundAt(onMap(x, y)) ?: return
            val p = plane.xy(at.latitude, at.longitude)
            when (handle) {
                Handle.LEFT -> left = ordered.first().bearingTo(p)
                Handle.RIGHT -> right = ordered.last().bearingTo(p)
                Handle.RANGE -> range = middle().distanceTo(p).coerceIn(MIN_RANGE, MAX_RANGE)
            }
            invalidate()
        }

        private fun nearest(
            x: Float,
            y: Float,
        ): Handle? {
            val reach = look.dp(TOUCH_DP).toFloat()
            return Handle.entries
                .map { it to screen(handleAt(it)) }
                .filter { (_, p) -> hypot(p.x - x, p.y - y) < reach }
                .minByOrNull { (_, p) -> hypot(p.x - x, p.y - y) }
                ?.first
        }

        // A limit's handle sits a thumb's reach out along it; the range's on the main direction, at the range. All
        // round, each limit's handle sits just inside the area on its own side, so a small drag only trims the circle.
        private fun handleAt(handle: Handle): Xy {
            val out = look.dp(HANDLE_DP) * map.mapResolution
            val all = area().spread == FULL
            return when (handle) {
                Handle.LEFT -> onScreen(ordered.first(), left + if (all) APART else 0.0, out)
                Handle.RIGHT -> onScreen(ordered.last(), right - if (all) APART else 0.0, out)
                Handle.RANGE -> onScreen(middle(), area().facing, range ?: (out * RANGE_OUT).coerceAtMost(FiringArea.SIGHT))
            }
        }

        // Out along [bearing] from [from], but drawn no further than keeps the handle clear of the edges, the buttons, and
        // ATAK's toolbar along the top of the map: as tall as ATAK says it is, and no less than a safe band.
        private fun onScreen(
            from: Xy,
            bearing: Double,
            distance: Double,
        ): Xy {
            val edge = look.dp(KNOB_DP * 2).toFloat()
            val top = shift.y + maxOf(map.maxActionBarHeight, look.dp(BarLayout.TOOLBAR_DP)) + look.dp(KNOB_DP)
            val bottom = height - look.dp(BUTTONS_DP).toFloat()
            var d = distance
            repeat(FIT_TRIES) {
                val s = screen(from.toward(bearing, d))
                if (s.x in edge..(width - edge) && s.y in top..bottom) return from.toward(bearing, d)
                d *= FIT_SHRINK
            }
            // None is clear, as when the map is moved until the position itself is under the toolbar: the handle sits
            // where the full reach would be, pulled into the clear, and its first drag swings the limit to the finger.
            val s = screen(from.toward(bearing, distance))
            val x = s.x.coerceIn(edge, maxOf(edge, width - edge))
            val y = s.y.coerceIn(top, maxOf(top, bottom))
            val clear = engine.groundAt(PointF(x - shift.x, y - shift.y)) ?: return from.toward(bearing, d)
            return plane.xy(clear.latitude, clear.longitude)
        }

        private fun middle(): Xy = pointAlong(ordered, HALF)

        // Where the map view sits in this one, which covers it but need not start at it; measured once a frame.
        private var shift = PointF()

        private fun measure() {
            val mine = IntArray(2).also(::getLocationOnScreen)
            val theirs = IntArray(2).also(map::getLocationOnScreen)
            shift = PointF((theirs[0] - mine[0]).toFloat(), (theirs[1] - mine[1]).toFloat())
        }

        private fun screen(p: Xy): PointF {
            val s = map.forward(plane.lat(p), plane.lon(p))
            return PointF(s.x + shift.x, s.y + shift.y)
        }

        private fun onMap(
            x: Float,
            y: Float,
        ): PointF {
            measure()
            return PointF(x - shift.x, y - shift.y)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            measure()
            trace(seenPath, rings, closed = true)
            canvas.drawPath(seenPath, fill)
            trace(edgePath, listOf(area().outline()), closed = true)
            canvas.drawPath(edgePath, edge)
            if (line) {
                trace(symbolPath, listOf(fightingPosition(ordered, area())), closed = false)
                canvas.drawPath(symbolPath, symbolInk)
            }
            Handle.entries.forEach { drawHandle(canvas, it) }
        }

        private fun trace(
            path: Path,
            rings: List<List<Xy>>,
            closed: Boolean,
        ) {
            path.rewind()
            for (ring in rings) {
                ring.forEachIndexed { i, p ->
                    // ATAK's forward makes a point of its own; no second one each vertex, each frame.
                    val s = map.forward(plane.lat(p), plane.lon(p))
                    if (i == 0) path.moveTo(s.x + shift.x, s.y + shift.y) else path.lineTo(s.x + shift.x, s.y + shift.y)
                }
                if (closed) path.close()
            }
        }

        // The handles' words, read once, and the range's as last drawn: each frame draws them, and builds none.
        private val leftLabel = context.getString(R.string.limit_left)
        private val rightLabel = context.getString(R.string.limit_right)
        private val rangeWord = context.getString(R.string.range)
        private var rangeDrawn = -1
        private var rangeText = ""

        private fun rangeLabel(metres: Int): String {
            if (metres != rangeDrawn) {
                rangeDrawn = metres
                rangeText = context.getString(R.string.metres, metres)
            }
            return rangeText
        }

        private fun drawHandle(
            canvas: Canvas,
            handle: Handle,
        ) {
            val p = screen(handleAt(handle))
            val label =
                when (handle) {
                    Handle.LEFT -> leftLabel
                    Handle.RIGHT -> rightLabel
                    Handle.RANGE -> range?.let { rangeLabel(it.toInt()) } ?: rangeWord
                }
            val radius = look.dp(KNOB_DP).toFloat()
            val width = maxOf(radius * 2, knobText.measureText(label) + radius)
            canvas.drawRoundRect(p.x - width / 2, p.y - radius, p.x + width / 2, p.y + radius, radius, radius, knob)
            canvas.drawText(label, p.x, p.y - (knobText.ascent() + knobText.descent()) / 2, knobText)
        }
    }

    private companion object {
        val SEEN = Color.argb(0x66, 0x30, 0xD1, 0x58) // iOS green, see-through
        const val HALF_WIDTH = 60.0 // degrees each side of a line's facing to start with
        const val HALF_TURN = 180.0
        const val FULL = 360.0
        const val APART = 8.0 // degrees: a point's two limits start together, behind it; their handles do not
        const val HALF = 0.5
        const val LOOKOUT_CELLS = 2.0 // look from about every second cell along a line
        const val MIN_RANGE = 20.0 // metres
        const val MAX_RANGE = 20_000.0 // metres: a drag towards the horizon must not reach across the map
        const val HANDLE_DP = 110
        const val RANGE_OUT = 1.6 // the range's handle, without a range, a little beyond the limits'
        const val TOUCH_DP = 36
        const val KNOB_DP = 16
        const val BUTTONS_DP = 148 // the two button rows at the bottom
        const val FIT_TRIES = 12
        const val FIT_SHRINK = 0.8

        // The ground [seen] on [grid] inside [outline], as rings in metres. It touches no view: any thread.
        fun seenIn(
            grid: Grid,
            seen: BooleanArray,
            outline: List<Xy>,
        ): List<List<Xy>> {
            val mask = BooleanArray(grid.size) { seen[it] && inside(grid.centre(it), outline) }
            return patches(mask, grid).map { ring -> ring.map(grid::at) }
        }
    }
}
