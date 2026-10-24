package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.LocalClock
import fi.opendefence.atak.main.core.inbox.Received
import fi.opendefence.atak.main.core.inbox.ReceivedKind
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.Section
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.send.clockOffset
import fi.opendefence.atak.main.send.wordsLocale
import java.text.DateFormat
import java.util.Date

/**
 * All received, on a sheet over the Inbox, which dims: every mark others placed that reached this
 * phone, directly, through a feed or through my feeds' history, newest first under the phone's days, bursts folded.
 * All, Enemy, Friendly or Other, and a chip per reporting unit, narrow it. [✓ n] marks the unread rows it shows read,
 * never a band's enemy, and offers Undo in its place for 5 s; a row's tap closes the sheets and opens its item's card.
 * Its rows are read as the Inbox's are: a dot it read by looking stays until it closes, one read anywhere else goes at
 * once; ages and distances change in place.
 */
internal class ReceivedSheet(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    text: InboxText,
    /** A row was tapped and this sheet closed: the item [uid]'s card. */
    private val card: (uid: String) -> Unit,
) {
    // Since the rows were filled: the rows [✓ n] took the dots off, less those its Undo brought back.
    private val marked = HashSet<String>()
    private val reader = RowReader(watcher)
    private val rows = FeedRows(context, look, watcher, text, reader, marked)
    private var sheet: Dialog? = null
    private var scroll: ScrollView? = null
    private var filter: LinearLayout? = null
    private var list: LinearLayout? = null
    private var mark: Button? = null
    private var kind: ReceivedKind? = null
    private var unit: String? = null
    private var allUnits = false
    private var shown: List<ReceivedRow> = emptyList() // the rows the filters let through
    private var listed: Set<String> = emptySet() // the enemies a band lists, which [✓ n] leaves to their band
    private var undo: (() -> Unit)? = null
    private var undoWords: String? = null

    // Ages and distances in place, every half minute while the sheet is open; a row whose item left greys.
    private val ager =
        object : Runnable {
            override fun run() {
                if (sheet == null) return
                val orbat = settings.orbat()
                rows.refresh(watcher.received(orbat), System.currentTimeMillis(), orbat)
                count()
                MapView.getMapView()?.postDelayed(this, AGE_TICK_MS)
            }
        }

    private val endUndo =
        object : Runnable {
            override fun run() {
                undo = null
                undoWords = null
                count()
            }
        }

    /** Opens All received, on every kind and unit. */
    fun show() {
        stop()
        kind = null
        unit = null
        allUnits = false
        val filter = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply { addView(list) }
        // [✓ n], then its Undo, keeps its place while hidden, so Done never moves.
        val mark = look.chip("", { undo?.invoke() ?: markRead() }).apply { visibility = View.INVISIBLE }
        val done = look.chip(context.getString(R.string.done), { sheet?.dismiss() }, Look.Kind.STRONG)
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(filter)
                addView(scroll, listParams())
                addView(look.grid(listOf(mark, done), 2), look.rowParams())
            }
        this.scroll = scroll
        this.filter = filter
        this.list = list
        this.mark = mark
        fill()
        lateinit var dialog: Dialog
        dialog = look.sheet(body, WIDTH_DP, context.getString(R.string.received_title)) { closed(dialog) }
        sheet = dialog
        reader.start(dialog)
        MapView.getMapView()?.apply {
            removeCallbacks(ager) // the last sheet's, still waiting
            postDelayed(ager, AGE_TICK_MS)
        }
    }

    fun stop() {
        sheet?.dismiss()
    }

    /** Received changed, its rows now [received]: a row read anywhere else loses its dot at once, and [✓ n] follows. */
    fun changed(received: List<ReceivedRow>) {
        if (sheet == null) return
        rows.relight(received)
        count()
    }

    // A dismissed sheet's state goes, unless a new sheet has replaced it meanwhile: dismissing is posted.
    private fun closed(dialog: Dialog) {
        if (sheet !== dialog) return
        reader.stop()
        rows.clear()
        MapView.getMapView()?.apply {
            removeCallbacks(endUndo)
            removeCallbacks(ager)
        }
        sheet = null
        scroll = null
        filter = null
        list = null
        mark = null
        undo = null
        undoWords = null
    }

    // The filters, then the rows they let through, under their days, [PAGE] lines at a time. A filter only ever
    // narrows the rows, and the sheet keeps its height, so the controls never move under a finger.
    private fun fill() {
        val list = list ?: return
        scroll?.let { it.minimumHeight = it.height }
        list.removeAllViews()
        reader.clear()
        rows.clear()
        marked.clear()
        val now = System.currentTimeMillis()
        val orbat = settings.orbat()
        val all = watcher.received(orbat)
        filter?.let(::kinds)
        units(list, all, orbat)
        val shown = Received.filter(all, kind, unit)
        this.shown = shown
        listed = watcher.inbox.listed()
        if (shown.isEmpty()) list.addView(look.caption(context.getString(R.string.received_none)), look.rowParams())
        val close =
            watcher.inbox
                .rows()[Section.CLOSE]
                .orEmpty()
                .mapTo(HashSet()) { it.key }
        // The phone's clock across the rows shown, so a row near midnight before a summer-time change keeps its day.
        val clock = LocalClock(::clockOffset, minOf(shown.minOfOrNull { it.since } ?: now, now), now)
        val today = clock.date(now)
        val lines = ArrayList<PagedLine>()
        for ((start, dayLines) in Received.days(Received.lines(shown, close), clock)) {
            val at = dayLines.first().first().since
            lines.add(PagedLine(false) { look.heading(day(clock.date(start), today, at)) })
            dayLines.forEach { line -> lines.add(PagedLine(true) { rows.line(list, line, now, orbat, close, ::tap) }) }
        }
        look.reveal(list, lines, PAGE, { context.resources.getQuantityString(R.plurals.received_more, it, it) })
        count()
    }

    // All, Enemy, Friendly or Other, in [box], again: the control shows a choice only as it is built.
    private fun kinds(box: LinearLayout) {
        box.removeAllViews()
        val options = KINDS.map { (words, _) -> context.getString(words) to Look.LIGHT }
        val control =
            look.segmented(options, KINDS.indexOfFirst { it.second == kind }) {
                kind = KINDS[it].second
                fill()
            }
        box.addView(control, look.rowParams())
    }

    // A chip per unit that reported a row, and Others, at most [Received.MAX_UNITS], the last '+n' for the rest; a tap
    // shows only that unit's rows, and again all. None for fewer than two.
    private fun units(
        list: LinearLayout,
        all: List<ReceivedRow>,
        orbat: Orbat,
    ) {
        val units = Received.units(all)
        if (units.size < 2) return
        val folded = !allUnits && units.size > Received.MAX_UNITS
        val visible = if (folded) units.take(Received.MAX_UNITS - 1) else units
        val chips =
            visible.map { id ->
                look.chip(name(id, orbat), {
                    unit = id.takeUnless { it == unit }
                    fill()
                }, selected = id == unit)
            }
        val more =
            look.chip(context.getString(R.string.received_more_units, units.size - visible.size), {
                allUnits = true
                fill()
            })
        list.addView(look.grid(if (folded) chips + more else chips, UNIT_COLUMNS), look.rowParams())
    }

    private fun name(
        unit: String,
        orbat: Orbat,
    ): String = orbat.unit(unit)?.let(orbat::label) ?: context.getString(R.string.received_others)

    // The heading of the local day [date], counted from 1970-01-01: Today or Yesterday, as of [today]; else its date, of
    // the time [at] in it.
    private fun day(
        date: Long,
        today: Long,
        at: Long,
    ): String =
        when (date) {
            today -> context.getString(R.string.received_today)
            today - 1 -> context.getString(R.string.received_yesterday)
            else -> DateFormat.getDateInstance(DateFormat.MEDIUM, wordsLocale(context)).format(Date(at))
        }

    // [✓ n]: the unread rows the filters let through are read, never a band's enemy ([Received.toMark]), and its place
    // offers Undo for [UNDO_MS], which brings back only what was still unread, never a row a look or a tap read.
    private fun markRead() {
        val keys = Received.toMark(shown, listed, rows::dot).mapTo(HashSet()) { it.key }
        if (keys.isEmpty()) return
        marked.addAll(keys)
        val (read, history) = watcher.readReceived(keys) // its change relights the dots ([changed])
        rows.relight() // and one this sheet read by looking, which changes nothing
        if (read.isNotEmpty()) {
            undoWords = context.resources.getQuantityString(R.plurals.received_marked, read.size, read.size)
            undo = {
                marked.removeAll(read)
                watcher.unreadReceived(read, history) // its change relights the dots ([changed])
                endUndo.run()
            }
            MapView.getMapView()?.apply {
                removeCallbacks(endUndo)
                postDelayed(endUndo, UNDO_MS)
            }
        }
        count()
    }

    // [✓ n], shown for [MIN_MARK] unread rows or more; for [UNDO_MS] after a tap, its Undo.
    private fun count() {
        val mark = mark ?: return
        val words = undoWords
        val n = Received.toMark(shown, listed, rows::dot).size
        mark.text = words ?: context.getString(R.string.received_mark, n)
        mark.contentDescription = words ?: context.resources.getQuantityString(R.plurals.received_mark_read, n, n)
        mark.visibility = if (words != null || n >= MIN_MARK) View.VISIBLE else View.INVISIBLE
    }

    private fun tap(key: String) {
        watcher.markRead(listOf(key))
        sheet?.dismiss()
        card(key)
    }

    private companion object {
        const val WIDTH_DP = 400
        const val PAGE = 20 // lines built at a time; the rest wait behind a fold
        const val UNIT_COLUMNS = 3
        const val MIN_MARK = 2
        const val UNDO_MS = 5_000L
        const val AGE_TICK_MS = 30_000L
        val KINDS =
            listOf(
                R.string.received_kind_all to null,
                R.string.received_kind_enemy to ReceivedKind.ENEMY,
                R.string.received_kind_friendly to ReceivedKind.FRIENDLY,
                R.string.received_kind_other to ReceivedKind.OTHER,
            )
    }
}
