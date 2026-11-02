package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import com.atakmap.android.dropdown.DropDownManager
import com.atakmap.android.maps.MapView
import com.atakmap.android.toolbar.widgets.TextContainer
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.Speed
import fi.opendefence.atak.main.core.relevance.bearingDegrees
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Draw mode, the same in every ODMain tool: the map darkens and ATAK's prompt says what to do. Where the finger lands is
 * where the mark goes; swiping from there points it, and the longer the swipe, the faster it moves. Cancel, or BACK,
 * leaves.
 */
internal class DrawMode(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look
    private var overlay: Overlay? = null
    private val back = BackKey(::stop)

    /** Whether draw mode is on: the map's touches are its own. */
    val active: Boolean get() = overlay != null

    // Told when draw mode ends without a place: Cancel, BACK, or another start.
    private var onCancel: (() -> Unit)? = null

    /**
     * [onPlace] gets the position, and the heading and speed when the user swiped. Without [speeds], a swipe only says
     * which way the mark faces, e.g. an observation post. [onCancel] hears when it ends with no place.
     */
    fun start(
        sidc: String,
        airborne: Boolean,
        speeds: Boolean = true,
        prompt: Int? = null,
        onCancel: (() -> Unit)? = null,
        onPlace: (GeoPoint, Int?, Speed?) -> Unit,
    ) {
        stop()
        this.onCancel = onCancel
        val map = MapView.getMapView()
        val host =
            look.mapHost() ?: return run {
                this.onCancel = null
                onCancel?.invoke()
            }
        val view = Overlay(map, sidc, airborne, speeds, onPlace)
        host.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = view
        map.addOnKeyListener(back)
        val text = prompt ?: if (speeds) R.string.draw_prompt else R.string.draw_prompt_facing
        TextContainer.getInstance().displayPrompt(context.getString(text))
        engine.busyChanged() // the map's touches are draw mode's now
    }

    fun stop() {
        val view = overlay ?: return
        overlay = null
        MapView.getMapView()?.removeOnKeyListener(back)
        (view.parent as? ViewGroup)?.removeView(view)
        TextContainer.getInstance().closePrompt()
        engine.busyChanged()
        onCancel?.also { onCancel = null }?.invoke()
    }

    private inner class Overlay(
        private val map: MapView,
        sidc: String,
        private val airborne: Boolean,
        private val speeds: Boolean,
        private val onPlace: (GeoPoint, Int?, Speed?) -> Unit,
    ) : FrameLayout(context) {
        private val icon = engine.icon(sidc, look.dp(ICON_DP))
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private val opened = SystemClock.uptimeMillis()
        private val bands = Speed.scale(airborne)
        private val line =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                strokeWidth = look.dp(4).toFloat()
                strokeCap = Paint.Cap.ROUND
                style = Paint.Style.STROKE
            }
        private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(0xE6, 0x1C, 0x1C, 0x1E) }
        private val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = look.dp(14).toFloat()
                color = Look.MUTED
            }
        private val current =
            Paint(text).apply {
                color = Look.ACCENT
                typeface = Typeface.DEFAULT_BOLD
            }
        private var down: PointF? = null
        private var downGeo: GeoPoint? = null
        private var finger = PointF()
        private var swiping = false

        init {
            setWillNotDraw(false)
            setBackgroundColor(DIM)
            addView(
                look.cancel(::stop),
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                    val m = look.dp(16)
                    setMargins(m, m, m, m)
                },
            )
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            finger = PointF(event.x, event.y)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // The second tap of a double tap on Place lands here, too soon to be a placing.
                    val placing = event.eventTime - opened >= ViewConfiguration.getDoubleTapTimeout()
                    down = PointF(event.x, event.y).takeIf { placing }
                    downGeo = if (placing) engine.groundAt(onMap(finger)) else null
                    swiping = false
                }

                MotionEvent.ACTION_MOVE -> {
                    swiping = swiping || length() > slop
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    // A second finger is a pinch, never a placing: nothing is placed until a fresh touch.
                    down = null
                    downGeo = null
                    swiping = false
                }

                MotionEvent.ACTION_UP -> {
                    performClick() // lifting the finger places, like a click
                    finish()
                }

                MotionEvent.ACTION_CANCEL -> {
                    down = null
                }
            }
            invalidate()
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        private fun finish() {
            val at = downGeo ?: return
            val speed = if (swiping && speeds) Speed.forSwipe(length() / look.dp(1), STEP_DP, airborne) else null
            val faces = swiping && !speeds
            val to = if (speed?.moving == true || faces) engine.groundAt(onMap(finger)) else null
            val heading = to?.let { bearingDegrees(at.latitude, at.longitude, it.latitude, it.longitude) }
            onCancel = null
            stop()
            engine.timings.tap() // the map tap that places
            // A swipe off the globe has no heading: the mark is placed, without movement.
            onPlace(at, heading, speed.takeIf { heading != null || it?.moving == false })
        }

        private fun length(): Float = down?.let { hypot(finger.x - it.x, finger.y - it.y) } ?: 0f

        /** This view's point on the map view, which it covers but need not start at. */
        private fun onMap(point: PointF): PointF {
            val mine = IntArray(2).also(::getLocationOnScreen)
            val theirs = IntArray(2).also(map::getLocationOnScreen)
            return PointF(point.x + mine[0] - theirs[0], point.y + mine[1] - theirs[1])
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val from = down ?: return
            if (swiping) {
                canvas.drawLine(from.x, from.y, finger.x, finger.y, line)
                arrowHead(canvas, from)
                if (speeds) speedBox(canvas, Speed.forSwipe(length() / look.dp(1), STEP_DP, airborne))
            }
            icon?.let {
                val half = look.dp(ICON_DP) / 2
                it.setBounds(from.x.toInt() - half, from.y.toInt() - half, from.x.toInt() + half, from.y.toInt() + half)
                it.draw(canvas)
            }
        }

        private fun arrowHead(
            canvas: Canvas,
            from: PointF,
        ) {
            val angle = atan2(finger.y - from.y, finger.x - from.x)
            val size = look.dp(16).toFloat()
            val path =
                Path().apply {
                    moveTo(finger.x, finger.y)
                    lineTo(finger.x - size * cos(angle - WING), finger.y - size * sin(angle - WING))
                    lineTo(finger.x - size * cos(angle + WING), finger.y - size * sin(angle + WING))
                    close()
                }
            canvas.drawPath(path, head)
        }

        /** Bottom left: every band, the one the swipe has reached highlighted. */
        private fun speedBox(
            canvas: Canvas,
            speed: Speed,
        ) {
            val pad = look.dp(12).toFloat()
            val row = text.textSize * 1.4f
            val labels = bands.map { context.getString(label(it)) }
            val width = labels.maxOf { current.measureText(it) } + 2 * pad
            val height = row * labels.size + 2 * pad
            val bottom = this.height - look.dp(16).toFloat()
            val left = look.dp(16).toFloat()
            canvas.drawRoundRect(RectF(left, bottom - height, left + width, bottom), pad, pad, box)
            labels.forEachIndexed { i, label ->
                val baseline = bottom - height + pad + row * (i + 1) - row * 0.3f
                canvas.drawText(label, left + pad, baseline, if (bands[i] == speed) current else text)
            }
        }
    }

    private companion object {
        const val ICON_DP = 40
        const val STEP_DP = 40f // swipe length per speed band
        const val WING = 0.5f // arrowhead half-angle, radians
        val DIM = Color.argb(0x50, 0, 0, 0)

        fun label(speed: Speed): Int =
            when (speed) {
                Speed.STATIONARY, Speed.AIR_STATIONARY -> R.string.speed_stationary
                Speed.SLOW -> R.string.speed_slow
                Speed.RUNNING -> R.string.speed_running
                Speed.DRIVING_SLOW -> R.string.speed_driving_slow
                Speed.DRIVING -> R.string.speed_driving
                Speed.DRIVING_FAST -> R.string.speed_driving_fast
                Speed.AIR_SLOW -> R.string.speed_air_slow
                Speed.QUICK -> R.string.speed_quick
                Speed.FAST -> R.string.speed_fast
                Speed.FASTMOVER -> R.string.speed_fastmover
            }
    }
}

/**
 * BACK as ATAK's own tools take it: the map hears the keys before any view does, and a drop-down that asks to close
 * before a tool, such as ATAK's list of overlapping marks, has BACK first. [then] runs as BACK is let go; the press is
 * taken too, so nothing else acts on it. While [active] says no, BACK goes on to the next listener, then to ATAK.
 */
internal class BackKey(
    private val then: () -> Unit,
    private val active: () -> Boolean = { true },
) : View.OnKeyListener {
    override fun onKey(
        v: View,
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK || !active() || DropDownManager.getInstance().shouldCloseFirst()) return false
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) then()
        return true
    }
}
