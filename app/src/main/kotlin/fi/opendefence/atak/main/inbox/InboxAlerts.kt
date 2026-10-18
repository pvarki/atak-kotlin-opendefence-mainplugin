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
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.Band
import fi.opendefence.atak.main.core.inbox.Category
import fi.opendefence.atak.main.core.inbox.Delivery
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * What interrupts, as the Alerts sheet sets each category and feed (Buzz, Banner or List only), and only through the
 * gate, at most once per 10 s, nothing in the first 20 s: a close enemy and a request that needs me buzz by default;
 * a new enemy near me or in my unit's area, something new in a feed and a change to my marks are banners. A buzz is
 * the long-short-long vibration, unless No buzz is on, with a silent banner under the toolbar, which waits while a
 * sheet, draw mode, the pen or the firing-area editor has the screen. Never a sound, an Android notification or a
 * screen wake.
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
    /** How each category and feed alerts now. */
    private val prefs: () -> AlertPrefs,
) {
    private val look = engine.look
    private val dock = engine.dock
    private val gate = AlertGate(SystemClock.elapsedRealtime())
    private val buzz = Buzz(context)
    private var lastKey: String? = null

    // The feed items offered since the last banner, by feed: '37 new from feeds · RECON 30 · PLAN 7'.
    private val fromFeeds = LinkedHashMap<String, Int>()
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
                if (waiting()) MapView.getMapView()?.postDelayed(this, CHECK_MS)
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
        val feed = if (level == Level.FEED) text.feed(watcher.tags[key]?.feed) else null
        val prefs = prefs()
        val delivery =
            when (level) {
                Level.CLOSE -> prefs[Category.CLOSE]
                Level.URGENT -> prefs[Category.REQUESTS]
                Level.NEAR -> prefs[Category.NEAR]
                Level.MY_MARK -> prefs[Category.MY_MARKS]
                Level.FEED -> feed?.let(prefs::feed) ?: return // only once a notice named its feed, as NetText lets it show
            }
        val alert = gate.offer(level, delivery, SystemClock.elapsedRealtime(), quiet()) ?: return // list only
        lastKey = key
        feed?.let { fromFeeds[it] = (fromFeeds[it] ?: 0) + 1 }
        act(alert)
        schedule()
    }

    fun stop() {
        MapView.getMapView()?.removeCallbacks(check)
        hide.run()
        MapView.getMapView()?.removeCallbacks(hide)
        held = null
    }

    private fun waiting(): Boolean = gate.holding || held != null

    private fun quiet(): Boolean = settings.inboxQuietUntil(System.currentTimeMillis()) != null

    private fun schedule() {
        MapView.getMapView()?.removeCallbacks(check)
        if (waiting()) MapView.getMapView()?.postDelayed(check, CHECK_MS)
    }

    private fun act(alert: Alert) {
        if (alert.action == Action.NONE) return
        if (alert.action == Action.BUZZ_AND_BANNER && buzz.buzz()) log.info("inbox vibrated") // never waits for the screen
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
        val live = unread.filterIsInstance<Report>().filter { it.standing == Standing.LIVE }
        val close = live.filter { it.band == Band.CLOSE }
        val near = live.filter { it.band == Band.NEAR || it.band == Band.AREA }
        val feeds = fromFeeds.entries.sortedByDescending { it.value }
        fromFeeds.clear()
        val view =
            when {
                alert.level == Level.FEED -> {
                    feedBanner(alert, feeds)
                }

                alert.level == Level.MY_MARK -> {
                    mineBanner(alert)
                }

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

                alert.level == Level.NEAR && near.size == 1 -> {
                    single(near[0].key)
                }

                alert.level == Level.NEAR && near.size > 1 -> {
                    merged(context.resources.getQuantityString(R.plurals.inbox_near_enemy, near.size, near.size))
                }

                else -> {
                    null
                }
            } ?: return
        put(view)
        log.info("inbox banner shown")
    }

    // [view] in the banner slot for its time, in place of any other.
    private fun put(view: View) {
        banner?.let { dock.clear(MapDock.Slot.BANNER, it) }
        banner = view
        shownAt = SystemClock.uptimeMillis()
        dock.show(MapDock.Slot.BANNER, view, wide = true)
        MapView.getMapView()?.apply {
            removeCallbacks(hide)
            postDelayed(hide, SHOW_MS)
        }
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

    private fun merged(
        title: String,
        line: String = "",
    ): View = card(title, line, null, null, tap = openInbox)

    // One item new or changed in a feed, or 'n new from feeds · RECON 30 · PLAN 7'.
    private fun feedBanner(
        alert: Alert,
        feeds: List<Map.Entry<String, Int>>,
    ): View? {
        val total = feeds.sumOf { it.value }
        val item = lastKey?.let { key -> watcher.feeds.rows(emptySet()).firstOrNull { it.key == key && it.unread } }
        if (alert.count > 1 || total > 1 || item == null) {
            if (total == 0 || (total == 1 && item == null)) return null // the one item was read meanwhile: nothing to say
            val by = feeds.take(TOP_FEEDS).joinToString(SEPARATOR) { "${it.key} ${it.value}" }
            return merged(context.resources.getQuantityString(R.plurals.inbox_new_from_feeds, total, total), by)
        }
        val changed = item.edit == FeedEdit.CHANGED
        val what =
            text.feed(watcher.tags[item.key]?.feed)?.let {
                context.getString(if (changed) R.string.inbox_changed_in else R.string.inbox_new_in, it)
            } ?: context.getString(R.string.inbox_changed).takeIf { changed }
        val near =
            watcher.inbox
                .find(item.key)
                ?.let { it as? Report }
                ?.let(text::distance)
                ?.takeIf { it.isNotEmpty() }
        val line = listOfNotNull(near, text.age(item.since, System.currentTimeMillis())).joinToString(SEPARATOR)
        val title = listOfNotNull(text.title(item.sighting), what).joinToString(SEPARATOR)
        return card(title, line, null, text.icon(item.sighting, look.dp(ICON_DP))) { open(item.key) }
    }

    // A change to a mark of mine by someone else, or 'n changes to your marks'.
    private fun mineBanner(alert: Alert): View? {
        val notices = watcher.feeds.mine().filter { it.unread }
        if (notices.isEmpty()) return null
        val one = notices.firstOrNull { it.uid == lastKey }?.takeIf { alert.count == 1 }
        if (one == null) return merged(context.resources.getQuantityString(R.plurals.inbox_mine_changes, notices.size, notices.size))
        val line = listOfNotNull(text.by(one.by), text.age(one.at, System.currentTimeMillis())).joinToString(SEPARATOR)
        return card(text.mine(one), line, null, null) { open(one.uid) }
    }

    // A map card under the toolbar: the body flies or opens, ✕ hides it and leaves the badge. Taps within half a
    // second of it appearing are not for it.
    private fun card(
        title: String,
        line: String,
        second: String?,
        icon: Drawable?,
        /** A chip's label before ✕, e.g. Send to…, which does what a tap on the body does. */
        action: String? = null,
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
            action?.let { label ->
                addView(
                    look.chip(label, {
                        guard {
                            hideNow()
                            tap()
                        }
                    }),
                )
            }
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
        const val GUARD_MS = 600L
        const val TOP_FEEDS = 3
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
