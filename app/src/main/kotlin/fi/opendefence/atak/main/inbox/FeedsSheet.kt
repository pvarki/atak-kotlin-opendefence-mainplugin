package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedsNudge
import fi.opendefence.atak.main.core.send.FollowCheck
import fi.opendefence.atak.main.core.send.FollowRow
import fi.opendefence.atak.main.core.send.Following
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.send.DataSyncFeeds

/**
 * My unit's feeds to follow, its usual targets' among them (the setup's `feedsFor`), checked against what this phone
 * already reads, with no read of its own ([FollowCheck]): the Inbox's line on them, the menu's row, and the sheet both
 * open, which lists each feed with where this phone stands and opens Data Sync, where the user subscribes. With Data
 * Sync off, the sheet says what to do instead. ODMain subscribes to nothing and sends nothing. Map thread only; logs
 * counts only.
 */
internal class FeedsSheet(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    /** The last good open feed list from the bound server, or null before the first. */
    private val directory: () -> FeedDirectory?,
    /** TAK's last answers, by guid, on whether this device subscribes to a listed feed. */
    private val subscriptions: () -> Map<String, Boolean>,
    private val log: PluginLog,
) {
    private var sheet: Dialog? = null

    // The counts and title the last check told, so another unit with the same counts is told too.
    private var told: Pair<String, String>? = null

    /** A check found other counts, or my unit another title: e.g. the menu shows them again. */
    var changed: (() -> Unit)? = null

    /** My unit's feeds checked now. */
    fun check(): FollowCheck =
        FollowCheck(
            settings.inUse().feedsFor(settings.myUnitId()),
            directory(),
            DataSyncFeeds.writable(),
            DataSyncFeeds.loaded(),
            subscriptions(),
        )

    /**
     * Checks again after [cause], e.g. a feed round or a new setup: when the counts or the title changed, the counts are
     * logged, never a name, and the change told.
     */
    fun recheck(cause: String) {
        val counts = check().toString()
        val now = counts to title()
        if (now == told) return
        told = now
        log.info("feeds to follow, $cause: $counts")
        changed?.invoke()
    }

    /** The Inbox's line for [check], or null when it has none: Data Sync off, or the feeds my unit misses. */
    fun line(check: FollowCheck): String? =
        when (check.nudge) {
            null -> null
            FeedsNudge.DATA_SYNC_OFF -> context.getString(R.string.feeds_line_off)
            FeedsNudge.NOT_SUBSCRIBED -> missing(context.resources.getQuantityString(R.plurals.feeds_line, check.missing, check.missing))
        }

    /** The menu's words for [check], as its Inbox line goes: Data Sync off, the feeds missing, else how many there are. */
    fun summary(check: FollowCheck): String =
        when (check.nudge) {
            FeedsNudge.DATA_SYNC_OFF -> context.getString(R.string.feeds_short_off)
            FeedsNudge.NOT_SUBSCRIBED -> context.resources.getQuantityString(R.plurals.feeds_short_missing, check.missing, check.missing)
            null -> context.resources.getQuantityString(R.plurals.feeds_count, check.rows.size, check.rows.size)
        }

    /** "Feeds for 2J", or for every unit while I have none. */
    fun title(): String = unit()?.let { context.getString(R.string.feeds_for, it) } ?: context.getString(R.string.feeds_for_all)

    /**
     * The sheet, checked now: each feed with where this phone stands, how to subscribe and Open Data Sync, which first
     * runs [leave] to close what opened it; or, with Data Sync off, what to do. Never two on screen.
     */
    fun show(leave: () -> Unit) {
        close()
        val check = check()
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (check.dataSync) rows(body, check, leave) else off(body)
        lateinit var dialog: Dialog
        dialog = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP, title()) { if (sheet === dialog) sheet = null }
        sheet = dialog
    }

    /** Checks again whenever my unit changes on this device, until [stop]. */
    fun start() {
        settings.unitChanged = { recheck("my unit changed") }
    }

    fun stop() {
        settings.unitChanged = null
        close()
    }

    private fun close() {
        sheet?.dismiss()
    }

    // Each feed, then how to subscribe if one is missing, whom to ask for each only an invitation lets in, and Open
    // Data Sync, where a feed is tapped.
    private fun rows(
        body: LinearLayout,
        check: FollowCheck,
        leave: () -> Unit,
    ) {
        check.rows.forEach { body.addView(row(it), look.rowParams()) }
        if (check.missing > 0) body.addView(look.caption(context.getString(R.string.feeds_how)), look.rowParams())
        val orbat = settings.orbat()
        check.rows.filter { it.state == Following.INVITE_ONLY }.forEach { row ->
            val leader = orbat.unit(row.feed.unit)?.designation
            val ask =
                if (leader == null) {
                    context.getString(R.string.feeds_invite_yours, row.feed.name)
                } else {
                    context.getString(R.string.feeds_invite, row.feed.name, leader)
                }
            body.addView(look.caption(ask), look.rowParams())
        }
        val open =
            look.chip(context.getString(R.string.send_open_data_sync), {
                close()
                leave()
                DataSyncFeeds.showFeeds()
            }, Look.Kind.STRONG)
        body.addView(open, look.rowParams())
    }

    // A feed's row, which only says: no tap, and drawn so.
    private fun row(row: FollowRow): View {
        val (glyph, detail) =
            when (row.state) {
                Following.SUBSCRIBED -> SUBSCRIBED to context.getString(R.string.feeds_usual).takeIf { row.feed.usual }
                Following.NOT_SUBSCRIBED -> NOT_SUBSCRIBED to context.getString(R.string.feeds_not_subscribed)
                Following.INVITE_ONLY -> INVITE_ONLY to context.getString(R.string.follow_invite_only)
                Following.UNKNOWN -> UNKNOWN to context.getString(R.string.feeds_unknown)
            }
        return look.glyphRow(glyph, row.feed.name, detail, null)
    }

    // Data Sync is not loaded: no feed reaches this phone, and ODMain never turns another plugin on.
    private fun off(body: LinearLayout) {
        listOf(R.string.feeds_off, R.string.feeds_off_installed, R.string.feeds_off_missing).forEach {
            body.addView(look.caption(context.getString(it)), look.rowParams())
        }
    }

    // "2J: [words]", or the words alone while I have no unit.
    private fun missing(words: String): String = unit()?.let { context.getString(R.string.feeds_line_unit, it, words) } ?: words

    // My unit's designation, while I have one in the ORBAT.
    private fun unit(): String? = settings.orbat().unit(settings.myUnitId())?.designation

    private companion object {
        const val WIDTH_DP = 400
        const val SUBSCRIBED = "✓"
        const val NOT_SUBSCRIBED = "○"
        const val INVITE_ONLY = "⊘"
        const val UNKNOWN = "–"
    }
}
