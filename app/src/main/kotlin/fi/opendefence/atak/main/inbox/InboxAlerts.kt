package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.Action
import fi.opendefence.atak.main.core.inbox.Alert
import fi.opendefence.atak.main.core.inbox.AlertGate
import fi.opendefence.atak.main.core.inbox.Band
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * Whether ODMain vibrates. TODO(owner): the long-short-long vibration on BUZZ_AND_BANNER waits for VIBRATE in the
 * plugin manifest. Until it ships, No buzz, Buzz on and the crossed bell stay hidden: they would tell a soldier that
 * the phone buzzes for a close enemy, and it never does.
 */
internal const val BUZZES = false

/**
 * What interrupts (owner question 3): only a close enemy, or a request that needs me, and only through the gate, at
 * most once per 10 s, nothing in the first 20 s. Then a silent banner under the toolbar, which waits while a sheet,
 * draw mode, the pen or the firing-area editor has the screen. Never a sound, an Android notification or a screen wake.
 */
internal class InboxAlerts(
    private val context: Context,
    engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    private val log: PluginLog,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen. */
    private val busy: () -> Boolean,
    /** The banner of one item was tapped: fly to it. */
    private val open: (String) -> Unit,
    /** A merged banner was tapped: open the Inbox. */
    private val openInbox: () -> Unit,
) {
    private val look = engine.look
    private val dock = engine.dock
    private val gate = AlertGate(SystemClock.elapsedRealtime())
    private var lastKey: String? = null
    private var banner: View? = null
    private var shownAt = 0L

    // A banner held while something else has the screen, and when its alert came.
    private var held: Pair<Alert, Long>? = null

    private val check =
        object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                gate.due(now, quiet())?.let(::act)
                held?.let { (alert, at) -> if (!busy()) release(alert, at, now) }
                if (gate.holding || held != null) MapView.getMapView()?.postDelayed(this, CHECK_MS)
            }
        }

    private val hide =
        object : Runnable {
            override fun run() {
                banner?.let { dock.clear(MapDock.Slot.BANNER, it) }
                banner = null
            }
        }

    /** The report or post [key] offers an alert of [level]. */
    fun offer(
        key: String,
        level: Level,
    ) {
        lastKey = key
        act(gate.offer(level, SystemClock.elapsedRealtime(), quiet()))
        schedule()
    }

    fun stop() {
        MapView.getMapView()?.removeCallbacks(check)
        hide.run()
        MapView.getMapView()?.removeCallbacks(hide)
        held = null
    }

    private fun quiet(): Boolean = BUZZES && settings.inboxQuietUntil(System.currentTimeMillis()) != null

    private fun schedule() {
        MapView.getMapView()?.removeCallbacks(check)
        if (gate.holding || held != null) MapView.getMapView()?.postDelayed(check, CHECK_MS)
    }

    private fun act(alert: Alert) {
        if (alert.action == Action.NONE) return
        // BUZZ_AND_BANNER vibrates here once [BUZZES] ships; until then every alert is the banner alone.
        if (busy()) {
            held = alert to SystemClock.elapsedRealtime()
            schedule()
        } else {
            show(alert)
        }
    }

    // A held banner shows once the screen is free, if what it was about came under 2 minutes ago.
    private fun release(
        alert: Alert,
        at: Long,
        now: Long,
    ) {
        held = null
        if (now - at < STALE_BANNER_MS) show(alert)
    }

    // The banner, if something it was about is still unread: one item, or 'n close enemy' for more.
    private fun show(alert: Alert) {
        val unread = watcher.inbox.unread()
        val one = lastKey?.takeIf { key -> alert.count == 1 && unread.any { it.key == key } }
        val close = unread.filterIsInstance<Report>().filter { it.band == Band.CLOSE && it.standing == Standing.LIVE }
        val view =
            when {
                one != null -> {
                    single(one)
                }

                alert.level == Level.CLOSE && close.size == 1 -> {
                    single(close[0].key)
                }

                alert.level == Level.CLOSE && close.size > 1 -> {
                    merged(
                        context.resources.getQuantityString(R.plurals.inbox_close_enemy, close.size, close.size),
                    )
                }

                else -> {
                    null
                }
            } ?: return
        banner?.let { dock.clear(MapDock.Slot.BANNER, it) }
        banner = view
        shownAt = SystemClock.uptimeMillis()
        dock.show(MapDock.Slot.BANNER, view, wide = true)
        MapView.getMapView()?.apply {
            removeCallbacks(hide)
            postDelayed(hide, SHOW_MS)
        }
        log.info("inbox banner shown")
    }

    private fun single(key: String): View? {
        val now = System.currentTimeMillis()
        val row = watcher.inbox.find(key) ?: return null
        return when (row) {
            is Report -> {
                // The arrow points where the mark is on screen, in eight steps: a caption's text cannot turn on its own.
                val glyph =
                    text.arrow(row, MapView.getMapView()?.mapRotation ?: 0.0)?.let {
                        ARROWS[
                            ((it + EIGHTH / 2) / EIGHTH).toInt() %
                                ARROWS.size,
                        ]
                    }
                val where = listOfNotNull(glyph, text.distance(row).takeIf { it.isNotEmpty() }).joinToString(" ")
                val line = listOf(where, text.age(row.time, now)).filter { it.isNotEmpty() }.joinToString(SEPARATOR)
                val seen = settings.orbat().let { o -> o.unit(row.sighting.reporterUnit)?.let(o::label) }
                card(
                    text.title(row.sighting),
                    line,
                    seen?.let {
                        context.getString(R.string.inbox_seen_by, it)
                    },
                    text.icon(row.sighting, look.dp(ICON_DP)),
                ) {
                    open(key)
                }
            }

            is Notice -> {
                card(row.post.title, row.post.line.orEmpty(), null, text.icon(row, look.dp(ICON_DP))) { open(key) }
            }
        }
    }

    private fun merged(title: String): View = card(title, "", null, null, openInbox)

    // A map card under the toolbar: the body flies or opens, ✕ hides it and leaves the badge. Taps within half a
    // second of it appearing are not for it.
    private fun card(
        title: String,
        line: String,
        second: String?,
        icon: Drawable?,
        tap: () -> Unit,
    ): View {
        val guard = { action: () -> Unit ->
            if (SystemClock.uptimeMillis() - shownAt >= GUARD_MS) action()
        }
        val texts =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(title, TITLE_SP, Color.WHITE, MEDIUM))
                if (line.isNotEmpty()) addView(text(line, CAPTION_SP, Look.MUTED, null))
                second?.let { addView(text(it, CAPTION_SP, Look.MUTED, null)) }
            }
        val close = look.chip(CROSS, { guard(::hideNow) })
        close.contentDescription = context.getString(R.string.close)
        close.minWidth = look.dp(TARGET_DP)
        close.minimumWidth = look.dp(TARGET_DP)
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = look.card()
            setPadding(look.dp(12), look.dp(8), look.dp(4), look.dp(8))
            if (icon !=
                null
            ) {
                addView(
                    ImageView(context).apply { setImageDrawable(icon) },
                    LinearLayout.LayoutParams(look.dp(ICON_DP), look.dp(ICON_DP)),
                )
            }
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = look.dp(12) })
            addView(close)
            setOnClickListener(
                object : View.OnClickListener {
                    override fun onClick(v: View) =
                        guard {
                            hideNow()
                            tap()
                        }
                },
            )
        }
    }

    private fun hideNow() {
        MapView.getMapView()?.removeCallbacks(hide)
        hide.run()
    }

    private fun text(
        value: String,
        sp: Float,
        colour: Int,
        face: Typeface?,
    ) = TextView(context).apply {
        text = value
        textSize = sp
        setTextColor(colour)
        face?.let { typeface = it }
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private companion object {
        const val CHECK_MS = 1_000L
        const val SHOW_MS = 15_000L
        const val GUARD_MS = 500L
        const val STALE_BANNER_MS = 2 * 60_000L
        const val ICON_DP = 32
        const val TARGET_DP = 44 // gloves
        const val TITLE_SP = 17f
        const val CAPTION_SP = 14f
        const val CROSS = "✕"
        const val SEPARATOR = " · "
        const val EIGHTH = 45f

        // The arrow in eight directions, clockwise from up.
        val ARROWS = listOf("↑", "↗", "→", "↘", "↓", "↙", "←", "↖")
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
