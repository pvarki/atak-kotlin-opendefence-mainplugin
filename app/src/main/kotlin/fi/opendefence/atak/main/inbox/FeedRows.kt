package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.LocalClock
import fi.opendefence.atak.main.core.inbox.Received
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.item.shownAt
import fi.opendefence.atak.main.core.item.spanAt
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.send.clockOffset

/**
 * The rows of what others sent: FOR YOU's notices about my marks, and Received's lines, through a feed or directly, or
 * from my feeds' history, one row or a burst; in the Inbox, its newest lines and the quiet catch-up fold. Words from
 * the network (titles, feed names, callsigns) pass NetText through [InboxText] and are plain text, never links. A row
 * is read when tapped or seen; a burst only once it is opened and its rows are. Ages and distances change in place, and
 * a Received line's dot goes as soon as its item is read anywhere else.
 */
internal class FeedRows(
    private val context: Context,
    private val look: Look,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    private val reader: RowReader,
    /** The Received rows a sheet took the dots off since it was filled, read or not: see [dot]. */
    private val off: Set<String> = emptySet(),
) {
    // How each Received line built since [clear] shows what is unread: [relight] runs them again.
    private val lit = ArrayList<() -> Unit>()

    // Received's rows by key, as the last [relight] found them; null before one, when a line shows its rows as built.
    private var latest: Map<String, ReceivedRow>? = null

    // The rows built since [clear], Received's and FOR YOU's, each by its key: [refresh] puts their words in again.
    private val arrived = ArrayList<Pair<String, Look.ItemRow>>()
    private val notes = ArrayList<Pair<String, Look.ItemRow>>()

    // The time a day heading holds, by the key of a row built under it: the row's times stay that day's as it changes.
    private val headings = HashMap<String, Long>()

    /** Received's heading in the Inbox, once [received] put it there. */
    var start: View? = null
        private set

    /** Opens the catch-up fold in place, while the Inbox holds it shut: its first row now, if any. */
    var openFold: (() -> View?)? = null
        private set

    /** Forgets the lines built: the list is filled again. */
    fun clear() {
        lit.clear()
        arrived.clear()
        notes.clear()
        headings.clear()
        start = null
        openFold = null
        latest = null
    }

    /**
     * Shows again, in place, what [dot] says of the lines built, with Received's [rows] as they are now: their dots and a
     * burst's 'n new'. A row read anywhere else loses its dot, and this sheet stops reading it.
     */
    fun relight(rows: List<ReceivedRow>) {
        latest = rows.associateBy { it.key }
        relight()
    }

    /** Shows again, in place, what [dot] says of the lines built, with Received's rows as the last [relight] found them. */
    fun relight() = lit.forEach { it() }

    /**
     * Whether [r]'s line shows a dot now, as its row stood at the last [relight]: unread, or read here by looking, which
     * keeps its dot until the sheet closes; never one [off], or one gone from Received.
     */
    fun dot(r: ReceivedRow): Boolean {
        val now = held(r) ?: return false
        return now.key !in off && (now.unread || now.key in reader.looked)
    }

    // [r] as the last [relight] found it, as built before one; null once it left Received.
    private fun held(r: ReceivedRow): ReceivedRow? = latest?.get(r.key) ?: r.takeIf { latest == null }

    /**
     * The words of the rows built, ages and distances too, and the dots ([relight]), again in place, from Received's
     * [rows] and FOR YOU's notices as they are now: a row whose item left the Inbox greys. Never a row's place.
     */
    fun refresh(
        rows: List<ReceivedRow>,
        now: Long,
        orbat: Orbat,
    ) {
        val held = rows.associateBy { it.key }
        for ((key, item) in arrived) {
            val r = held[key]
            if (r == null) item.view.alpha = GONE else text.fill(item, r, now, orbat, headings[key] ?: now)
        }
        val notices = watcher.feeds.mine().associateBy { it.uid }
        for ((uid, item) in notes) {
            val n = notices[uid]
            if (n == null) item.view.alpha = GONE else text.fill(item, n, now)
        }
        relight(rows)
    }

    /**
     * FOR YOU's rows about my marks, newest first: changed or removed in a feed by someone else, or removed here only
     * with the role phones still holding it, which offers Remove from HQ too ([InboxText.removeChip]), its tap through
     * [guard].
     */
    fun mine(
        list: LinearLayout,
        now: Long,
        tap: (String) -> Unit,
        guard: (() -> Unit) -> () -> Unit,
        removeFromRoles: ((String) -> Boolean)?,
    ) {
        for (notice in watcher.feeds.mine()) {
            val item = look.itemRow(null, null) { tap(notice.uid) }
            item.dot.visibility = if (notice.unread || notice.uid in reader.looked) View.VISIBLE else View.INVISIBLE
            text.fill(item, notice, now)
            notes.add(notice.uid to item)
            list.addView(item.view, look.rowParams())
            if (notice.unread) reader.track(notice.uid, item.view)
            text.removeChip(notice, removeFromRoles, guard)?.let { list.addView(it, look.rowParams()) }
        }
    }

    /**
     * Received in the Inbox, from [rows], all of it newest first: the newest [SHOWN] lines, without the enemy marks
     * another row of the Inbox [listed], Older's too, a [close] one still keeping its source's rows out of a burst as in
     * All received, or the catch-ups; 'All received (n) ›', which opens [all]; then 'Caught up from feeds (n)', folded,
     * its dot on while it holds catch-ups not seen: opening it, or [openFold], takes its unit off the badge. With none,
     * since when nothing has arrived, never an all clear.
     */
    fun received(
        list: LinearLayout,
        rows: List<ReceivedRow>,
        listed: Set<String>,
        close: Set<String>,
        now: Long,
        orbat: Orbat,
        tap: (String) -> Unit,
        all: () -> Unit,
    ) {
        val heading = look.heading(context.getString(R.string.inbox_received))
        start = heading
        list.addView(heading, look.rowParams())
        if (rows.isEmpty()) {
            list.addView(look.caption(nothingSince(watcher.since, now)), look.rowParams())
            return
        }
        val lines = Received.lines(rows.filter { it.item?.caughtUp != true }, close, listed)
        lines.take(SHOWN).forEach { list.addView(line(list, it, now, orbat, emptySet(), tap, headed = false), look.rowParams()) }
        list.addView(look.chip(context.getString(R.string.received_all, rows.size), all, Look.Kind.STRONG), look.rowParams())
        val caught = rows.filter { it.item?.caughtUp == true }
        if (caught.isEmpty()) return
        val label = context.getString(R.string.inbox_caught_up, caught.size)
        lateinit var fold: View
        val open: () -> View? = {
            watcher.foldOpened()
            openFold = null
            val at = list.indexOfChild(fold)
            list.removeView(fold)
            // The catch-ups as they are now, so what leaves the badge is what shows.
            val time = System.currentTimeMillis()
            watcher
                .received(orbat)
                .filter { it.item?.caughtUp == true }
                .forEachIndexed { i, r -> list.addView(row(r, time, orbat, false, tap).view, at + i, look.rowParams()) }
            list.getChildAt(at)
        }
        fold = look.chip(if (watcher.feeds.foldUnseen) look.dotted(label) else label, { open() }, Look.Kind.QUIET)
        openFold = open
        list.addView(fold, look.rowParams())
    }

    // Since when nothing has arrived: when this phone began to watch, [since], HHMM, with "today", or its full DTG on a
    // day before [now]'s. The words and the time come from the same clock.
    private fun nothingSince(
        since: Long,
        now: Long,
    ): String {
        val days = LocalClock(::clockOffset, minOf(since, now), now)
        val words = if (days.date(since) == days.date(now)) R.string.received_nothing else R.string.received_nothing_day
        return context.getString(words, shownAt(since, now, days::offset))
    }

    /**
     * One line of Received in [parent]: a row, or a burst ([Received.lines]), which a tap opens in place into its rows.
     * A close enemy's row ([close]) is outlined in red. A burst whose marks were all removed greys and reads as a
     * removed row does. Under a day heading, [headed], its times are HHMM on the day of its newest row, the heading's,
     * else the full DTG; with none, HHMM today.
     */
    fun line(
        parent: LinearLayout,
        rows: List<ReceivedRow>,
        now: Long,
        orbat: Orbat,
        close: Set<String>,
        tap: (String) -> Unit,
        headed: Boolean,
    ): View {
        val first = rows.first()
        val heading = first.since.takeIf { headed }
        if (rows.size == 1) return row(first, now, orbat, first.key in close, tap, heading).view
        lateinit var item: Look.ItemRow
        item =
            look.itemRow(text.icon(first, look.dp(ICON_DP)), null) {
                val at = parent.indexOfChild(item.view)
                parent.removeView(item.view)
                val time = System.currentTimeMillis() // opened later than built
                rows.forEachIndexed { i, r -> parent.addView(row(r, time, orbat, false, tap, heading).view, at + i, look.rowParams()) }
            }
        val sender =
            first.author.by
                ?.name
                .orEmpty()
        item.title.text = context.resources.getQuantityString(R.plurals.received_burst, rows.size, sender, rows.size)
        val span = spanAt(rows.last().since, first.since, heading ?: now, ::clockOffset)
        var held = rows // each row as Received last held it: one that left keeps that
        light {
            held = held.map { latest?.get(it.key) ?: it }
            val fresh = rows.count(::dot)
            item.dot.visibility = if (fresh > 0) View.VISIBLE else View.INVISIBLE
            val gone = Received.removedAt(held)
            item.caption.maxLines = RECEIVED_CAPTION_LINES
            item.caption.text =
                if (gone != null) {
                    val time = System.currentTimeMillis()
                    text.removed(first, gone, time, heading ?: time)
                } else {
                    listOfNotNull(
                        text.source(first),
                        span,
                        context.resources.getQuantityString(R.plurals.inbox_new_received, fresh, fresh).takeIf { fresh > 0 },
                    ).joinToString(SEPARATOR)
                }
            item.view.alpha = if (gone != null) GONE else 1f
            item.title.setTextColor(if (gone != null) Look.MUTED else Color.WHITE)
        }
        return item.view
    }

    // One row, its words from [InboxText.fill]; a tap opens its card. An item neither on the map nor given a place by its
    // history is muted and does nothing.
    private fun row(
        r: ReceivedRow,
        now: Long,
        orbat: Orbat,
        outline: Boolean,
        tap: (String) -> Unit,
        heading: Long? = null,
    ): Look.ItemRow {
        val item = look.itemRow(text.icon(r, look.dp(ICON_DP)), Look.RED.takeIf { outline }) { tap(r.key) }
        text.fill(item, r, now, orbat, heading ?: now)
        heading?.let { headings[r.key] = it }
        if (!text.shows(r)) item.view.isClickable = false
        arrived.add(r.key to item)
        light {
            val on = dot(r)
            item.dot.visibility = if (on) View.VISIBLE else View.INVISIBLE
            // One [off] stays tracked, its look counting on, so the dot an Undo brings back is not read again. Nor is a row
            // read by looking and unread again while the list stands: only a refill reads it anew ([RowReader.track]).
            if (on && held(r)?.unread == true) {
                reader.track(r.key, item.view)
            } else if (!on && r.key !in off) {
                reader.untrack(r.key)
            }
        }
        return item
    }

    // Shows a line's unread state now, and again at each [relight].
    private fun light(show: () -> Unit) {
        show()
        lit.add(show)
    }

    private companion object {
        const val ICON_DP = 32
        const val SHOWN = 5 // Received's newest lines in the Inbox
        const val SEPARATOR = ", "
        const val GONE = 0.5f
    }
}
