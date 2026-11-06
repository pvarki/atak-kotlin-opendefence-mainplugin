package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.Action
import fi.opendefence.atak.main.core.inbox.Alert
import fi.opendefence.atak.main.core.inbox.AlertGate
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.Band
import fi.opendefence.atak.main.core.inbox.BannerChoice
import fi.opendefence.atak.main.core.inbox.Category
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.FeedTally
import fi.opendefence.atak.main.core.inbox.HeldAlert
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.PostKind
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Row
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * What interrupts, as the Alerts sheet sets each category and feed (Buzz, Banner or List only), and only through the
 * gate, at most once per 10 s, nothing in the first 20 s: a close enemy and a request that needs me buzz by default; a
 * new enemy near me or in my unit's area, something new in a feed or directly and a change to my marks are banners. A
 * buzz is the long-short-long vibration, a close enemy's alone through Do Not Disturb, unless No buzz is on or the
 * phone is set to silent ([Buzz]), with a silent banner under the toolbar, which waits while a sheet, draw mode, the
 * pen or the firing-area editor has the screen. Never a sound, an Android notification or a screen wake.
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

    // The items offered since the last banner, by feed or Direct: '37 new, RECON 30, Direct 7' of those still unread.
    private val fromFeeds = FeedTally()
    private var banner: View? = null
    private var shownAt = 0L

    // A banner held while something else has the screen: the stronger alert that came, when, and its last offer's key.
    private var held: HeldAlert? = null

    private val check =
        object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                gate.due(now, quiet())?.let(::act)
                held?.let { if (!busy()) release(it, now) }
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
        val direct = level == Level.FEED && watcher.feeds[key]?.direct == true
        // Direct, or its feed once named as NetText lets it show.
        val source =
            when {
                direct -> context.getString(R.string.inbox_direct)
                level == Level.FEED -> source(key)
                else -> null
            }
        val prefs = prefs()
        val delivery =
            when (level) {
                Level.CLOSE -> prefs[Category.CLOSE]
                Level.URGENT -> prefs[Category.REQUESTS]
                Level.NEAR -> prefs[Category.NEAR]
                Level.MY_MARK -> prefs[Category.MY_MARKS]
                Level.FEED -> if (direct) prefs[Category.DIRECT] else source?.let(prefs::feed) ?: return
            }
        val alert = gate.offer(level, delivery, SystemClock.elapsedRealtime(), quiet()) ?: return // list only
        lastKey = key
        source?.let { fromFeeds.add(it, key, ::unread) }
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
        if (alert.action == Action.BUZZ_AND_BANNER && buzz.buzz(alert.alarm)) log.info("inbox vibrated") // never waits for the screen
        if (busy()) {
            // A weaker alert never replaces a stronger one held: the buzz was for that.
            val came = HeldAlert(alert, SystemClock.elapsedRealtime(), lastKey)
            held = held?.against(came) ?: came
            schedule()
        } else {
            show(alert, lastKey)
        }
    }

    // A held banner shows once the screen is free, if what it was about came under 2 minutes ago; else it is forgotten.
    private fun release(
        came: HeldAlert,
        now: Long,
    ) {
        held = null
        if (now - came.at < STALE_BANNER_MS) show(came.alert, came.key) else fromFeeds.clear()
    }

    // The banner, if something it was about is still unread: one item, or 'n close enemy' for more. [key] is the last
    // item offered when [alert] was.
    private fun show(
        alert: Alert,
        key: String?,
    ) {
        val unread = watcher.inbox.unread()
        val live = unread.filterIsInstance<Report>().filter { it.standing == Standing.LIVE }
        val close = live.filter { it.band == Band.CLOSE }
        val near = live.filter { it.band == Band.NEAR || it.band == Band.AREA }
        val urgent = unread.filterIsInstance<Notice>().filter { it.post.kind == PostKind.NEEDS && it.post.urgent }
        // Only those still unread: a sheet that had the screen while the banner waited may have shown and read them.
        val feeds = fromFeeds.take(::unread)
        val view =
            when (alert.level) {
                Level.FEED -> {
                    feedBanner(feeds)
                }

                Level.MY_MARK -> {
                    mineBanner(alert, key)
                }

                else -> {
                    val lastUnread = key != null && unread.any { it.key == key }
                    val choice = BannerChoice.of(alert.level, alert.count, lastUnread, close.size, near.size, urgent.size)
                    kindBanner(choice, key, mapOf(Level.CLOSE to close, Level.NEAR to near, Level.URGENT to urgent))
                }
            } ?: return
        put(view)
        log.info("inbox banner shown")
    }

    // The banner [choice] names, of the unread [kinds] of rows by the level that alerts for each.
    private fun kindBanner(
        choice: BannerChoice,
        key: String?,
        kinds: Map<Level, List<Row>>,
    ): View? =
        when (choice) {
            BannerChoice.SingleLast -> {
                key?.let(::single)
            }

            is BannerChoice.SingleFirst -> {
                single(kinds.getValue(choice.level)[0].key)
            }

            is BannerChoice.Merged -> {
                merged(context.resources.getQuantityString(MERGED.getValue(choice.level), choice.count, choice.count))
            }

            BannerChoice.None -> {
                null
            }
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
                    text.arrow(row.bearing, MapView.getMapView()?.mapRotation ?: 0.0)?.let {
                        ARROWS[
                            ((it + EIGHTH / 2) / EIGHTH).toInt() %
                                ARROWS.size,
                        ]
                    }
                val where = listOfNotNull(glyph, text.distance(row.distance, row.bearing).takeIf { it.isNotEmpty() }).joinToString(" ")
                val line = listOf(where, text.at(row.time, now)).filter { it.isNotEmpty() }.joinToString(SEPARATOR)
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
                card(text.title(row), row.post.line.orEmpty(), null, text.icon(row, look.dp(ICON_DP))) { open(key) }
            }
        }
    }

    private fun merged(
        title: String,
        line: String = "",
    ): View = card(title, line, null, null, openInbox)

    // Of the unread items offered, by source: one item new or changed in a feed or directly, with when its
    // observation is, or 'n new, RECON 30, Direct 7'; nothing when all were read meanwhile.
    private fun feedBanner(feeds: List<Pair<String, List<String>>>): View? {
        val keys = feeds.flatMap { it.second }
        if (keys.size > 1) {
            val by = feeds.take(TOP_FEEDS).joinToString(SEPARATOR) { "${it.first} ${it.second.size}" }
            return merged(context.resources.getQuantityString(R.plurals.inbox_new_received, keys.size, keys.size), by)
        }
        val item = keys.singleOrNull()?.let { watcher.feeds[it] } ?: return null
        val changed = context.getString(R.string.inbox_changed).takeIf { item.edit == FeedEdit.CHANGED }
        val feed = source(item.key).takeUnless { item.direct }
        val what =
            when {
                item.direct -> listOfNotNull(changed, context.getString(R.string.inbox_direct)).joinToString(SEPARATOR)
                feed != null -> context.getString(if (changed != null) R.string.inbox_changed_in else R.string.inbox_new_in, feed)
                else -> changed
            }
        val near =
            watcher.inbox
                .find(item.key)
                ?.let { it as? Report }
                ?.let { text.distance(it.distance, it.bearing) }
                ?.takeIf { it.isNotEmpty() }
        val line = listOfNotNull(near, text.at(item.sighting.time, System.currentTimeMillis())).joinToString(SEPARATOR)
        val title = listOfNotNull(text.title(item.sighting), what).joinToString(SEPARATOR)
        return card(title, line, null, text.icon(item.sighting, look.dp(ICON_DP))) { open(item.key) }
    }

    // Whether the item [key] that came through a feed or directly is still unread.
    private fun unread(key: String): Boolean = watcher.feeds[key]?.unread == true

    // The feed the row [key] names, as NetText lets it show, as the Inbox's row does.
    private fun source(key: String): String? = text.feed(watcher.tags.rowFeed(key))

    // A change to a mark of mine by someone else, or 'n changes to your marks'.
    private fun mineBanner(
        alert: Alert,
        key: String?,
    ): View? {
        val notices = watcher.feeds.mine().filter { it.unread }
        if (notices.isEmpty()) return null
        val one = notices.firstOrNull { it.uid == key }?.takeIf { alert.count == 1 }
        if (one == null) return merged(context.resources.getQuantityString(R.plurals.inbox_mine_changes, notices.size, notices.size))
        val line = listOfNotNull(text.by(one.by), text.at(one.at, System.currentTimeMillis())).joinToString(SEPARATOR)
        return card(text.mine(one), line, null, null) { open(one.uid) }
    }

    // A map card under the toolbar: the body flies or opens, ✕ hides it and leaves the badge. Taps within [GUARD_MS]
    // of it appearing are not for it.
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
                addView(look.line(TITLE_SP, Color.WHITE, MEDIUM, title))
                if (line.isNotEmpty()) addView(look.line(CAPTION_SP, Look.MUTED, text = line))
                second?.let { addView(look.line(CAPTION_SP, Look.MUTED, text = it)) }
            }
        val close = look.cross({ guard(::hideNow) }, Look.Kind.PLAIN)
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE // TalkBack reads a new alert as it comes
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

    private companion object {
        const val CHECK_MS = 1_000L
        const val SHOW_MS = 15_000L
        const val GUARD_MS = 600L
        const val TOP_FEEDS = 3
        const val STALE_BANNER_MS = 2 * 60_000L
        const val ICON_DP = 32
        const val TITLE_SP = 17f
        const val CAPTION_SP = 14f
        const val SEPARATOR = ", "
        const val EIGHTH = 45f

        // The merged banner's words, by the level of the alert.
        val MERGED =
            mapOf(
                Level.CLOSE to R.plurals.inbox_close_enemy,
                Level.NEAR to R.plurals.inbox_near_enemy,
                Level.URGENT to R.plurals.inbox_requests_for_you,
            )

        // The arrow in eight directions, clockwise from up.
        val ARROWS = listOf("↑", "↗", "→", "↘", "↓", "↙", "←", "↖")
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
