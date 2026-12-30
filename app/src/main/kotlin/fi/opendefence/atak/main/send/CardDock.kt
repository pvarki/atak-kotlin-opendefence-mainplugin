package fi.opendefence.atak.main.send

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.menu.MapMenuEventListener
import com.atakmap.android.menu.MapMenuReceiver
import com.atakmap.coremap.cot.event.CotEvent
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.send.Access
import fi.opendefence.atak.main.core.send.Chip
import fi.opendefence.atak.main.core.send.ChipState
import fi.opendefence.atak.main.core.send.FeedReach
import fi.opendefence.atak.main.core.send.Link
import fi.opendefence.atak.main.core.send.LinkWatch
import fi.opendefence.atak.main.core.send.MarkCard
import fi.opendefence.atak.main.core.send.MarkKind
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.RemovedBy
import fi.opendefence.atak.main.core.send.SendState
import fi.opendefence.atak.main.core.send.SheetRow
import fi.opendefence.atak.main.core.send.UndoPlan
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.LockSheet
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * The card after Place, in the dock's MARK slot: it follows the mark placed last, shows its title and description,
 * then a small amber NOT SENT while it is not sent, or where it stands, and offers Undo, Edit, Send to…, always in
 * that order, with the usual target last. ✕ only closes it, and never discards anything. It hides while a sheet, the
 * popup, draw mode or ATAK's radial on another mark is up. `:core`'s MarkCard decides; this draws it and runs it.
 */
internal class CardDock(
    private val context: Context,
    private val engine: MarkerEngine,
    private val mine: Mine,
    private val settings: Settings,
    private val reach: FeedReach,
    private val log: PluginLog,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen. */
    private val busy: () -> Boolean,
) {
    private val look = engine.look
    private val dock = engine.dock
    private val text = CardText(context, reach)
    private val words = SendText(context)
    private val sheets = UndoSheet(context, engine)
    private val card = MarkCard()
    private val watch = LinkWatch()

    // Marks undone from this card, as CoT, for Put back: until the card follows another mark, ✕ or Put back lapses.
    private val held = LinkedHashMap<String, CotEvent>()

    // Marks as last seen on the map: a mark undone is no longer there to ask. Kept only while the card follows the same
    // mark, as `held` is.
    private val names = HashMap<String, Shown>()
    private var radial: String? = null

    // Marks whose removal from a feed was asked while Data Sync still asked: if its 'never remove' turns that off, say so.
    private val asked = HashSet<String>()
    private var drawn: List<Any?>? = null // what the card shown was drawn from
    private var started = false

    /** Opens Send to… on marks: the card's and those placed with it. */
    var sendTo: ((List<String>) -> Unit)? = null

    /** Opens Edit on a mark; without it there is no Edit chip. */
    var edit: ((String) -> Unit)? = null

    /** Opens Edit a copy of a point: a new mark with its content. */
    var copy: ((String) -> Unit)? = null

    /** The usual target's row for a mark, by Send to…'s rules; null for none. */
    var usual: (MyMark) -> SheetRow? = { null }

    /** Sends marks straight to the usual target, as one, how many went; without it there is no usual chip. */
    var sendUsual: ((List<String>, SheetRow) -> Int)? = null

    /** Sends marks not confirmed to their feed again, how many went; without it there is no Try again. */
    var retry: ((List<String>) -> Int)? = null

    /** Sends the marks held while offline, once a TAK server is connected; called each second with the TAK link. */
    var flush: ((Link?) -> Unit)? = null

    /** Sends a mark's change to its feed, with the marks placed with it. */
    var update: ((String) -> Unit)? = null

    /** Told each second of the TAK link, after my marks' timeouts. */
    var ticked: ((Link?) -> Unit)? = null

    private val tick =
        object : Runnable {
            override fun run() {
                step()
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    private val redraw =
        object : Runnable {
            override fun run() = render()
        }

    // The lines on the dock still waiting to go, taken off the queue at [stop].
    private val notices = HashSet<Runnable>()

    private val radialMenu =
        object : MapMenuEventListener {
            override fun onShowMenu(item: MapItem?): Boolean {
                radial = item?.uid
                busyChanged()
                return false
            }

            override fun onHideMenu(item: MapItem?) {
                radial = null
                busyChanged()
            }
        }

    fun start() {
        started = true
        MapMenuReceiver.getInstance()?.addEventListener(radialMenu)
        MapView.getMapView()?.post(tick)
    }

    fun stop() {
        started = false
        MapMenuReceiver.getInstance()?.removeEventListener(radialMenu)
        MapView.getMapView()?.apply {
            removeCallbacks(tick)
            removeCallbacks(redraw)
            notices.forEach { removeCallbacks(it) }
        }
        notices.clear()
        forget()
        dock.clear(MapDock.Slot.MARK)
    }

    /** The user placed a mark: the card follows it, and Put back for the one before is gone. */
    fun placed(placing: Placing) {
        forget()
        card.placed(placing.uid, SystemClock.uptimeMillis())
        render()
    }

    /** My marks changed. */
    fun changed() = render()

    /** ODMain's radial button on a mark of mine: the card opens on it. */
    fun open(uid: String) {
        forget()
        card.placed(uid, SystemClock.uptimeMillis())
        render()
    }

    /** A sheet, the popup, draw mode or the radial opened or closed. */
    fun busyChanged() {
        val other = radial?.let { it != card.uid } == true
        card.busy(busy() || other, SystemClock.uptimeMillis())
        render()
    }

    private fun step() {
        if (radial != null && MapMenuReceiver.getCurrentItem() == null) {
            radial = null
            busyChanged()
        }
        val link = watch.at(online(), SystemClock.elapsedRealtime())
        flush?.invoke(link)
        val now = System.currentTimeMillis()
        mine.change { it.tick(now, link) { feed -> reach.unconfirmed(feed) }.isNotEmpty() }
        ticked?.invoke(link)
        asked.retainAll { mine[it]?.state is SendState.Removing }
        if (asked.isNotEmpty() && !settings.dataSyncAsksToRemove()) {
            asked.clear()
            notice(context.getString(R.string.card_removing_off))
        }
        card.tick(SystemClock.uptimeMillis(), card.uid?.let { mine[it] })
        if (!card.putBack) held.clear()
        render()
    }

    private fun online(): Boolean = CotMapComponent.getInstance()?.isServerConnected == true

    // What Edit and Undo may do, with Data Sync's writable feeds read now (DataSyncFeeds.writable).
    private fun access(mark: MyMark): Access = if (mark.feed == null) Access.OPEN else mark.access(DataSyncFeeds.writable())

    private fun render() {
        if (!started) return
        val mark = card.uid?.let { mine[it] }
        if (card.showing && mark != null) {
            cardOf(mark, SystemClock.uptimeMillis())
        } else {
            drawn = null
            dock.clear(MapDock.Slot.MARK)
        }
    }

    private fun cardOf(
        mark: MyMark,
        now: Long,
    ) {
        val live = card.live(now)
        val access = access(mark)
        val usual = usual(mark)
        val overdue = online() && mine.marks.removalOverdue(mark, System.currentTimeMillis())
        val chips = MarkCard.chips(mark, access, usual, card.putBack && mark.uid in held, overdue && mark.uid in held)
        val onMap = mine.marks.together(mark.uid)
        val named = shown(onMap.firstOrNull()?.uid?.takeIf { onMap.size > 1 } ?: mark.uid)
        val heading = named.copy(title = text.title(named.title, onMap.size))
        val line = text.line(mark, access == Access.LOCKED, overdue)
        val putBack = chips.any { it.chip == Chip.PUT_BACK } || (card.putBack && held.isNotEmpty())
        val row = chips.filter(::offered)
        // Compared part by part, never joined into one text each time.
        val key = listOf(mark, heading, line, live, putBack, row, usual)
        draw(key) { cardView(mark, heading, line, row, usual, putBack, live) }
        if (!live) {
            MapView.getMapView()?.apply {
                removeCallbacks(redraw)
                postDelayed(redraw, MarkCard.GUARD_MS)
            }
        }
    }

    // The chips whose action is set here; Put back sits on the first row instead.
    private fun offered(chip: ChipState): Boolean =
        when (chip.chip) {
            Chip.UNDO -> true
            Chip.EDIT -> edit != null
            Chip.SEND_TO -> sendTo != null
            Chip.USUAL -> sendUsual != null
            Chip.TRY_AGAIN -> retry != null
            Chip.PUT_BACK -> false
        }

    private fun draw(
        key: List<Any?>,
        build: () -> View,
    ) {
        if (key == drawn && dock.holds(MapDock.Slot.MARK)) return
        drawn = key
        dock.show(MapDock.Slot.MARK, build(), wide = true)
    }

    /** A mark as the card shows it: its [title], its symbol, and its remarks on one line, [note]: its DTG, then its description. */
    private data class Shown(
        val title: String,
        val sidc: String?,
        val note: String,
    )

    // Two rows, so that three 44 dp chips and the ✕ fit a phone held upright: the symbol, the words (the mark, its DTG
    // and description, muted, and its last [line]), Put back and ✕; then the chips.
    private fun cardView(
        mark: MyMark,
        shown: Shown,
        line: CardText.Line,
        chips: List<ChipState>,
        usual: SheetRow?,
        putBack: Boolean,
        live: Boolean,
    ): View {
        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(look.dp(8), 0, look.dp(6), 0)
                addView(look.line(TITLE_SP, TEXT, text = shown.title, rows = 2))
                if (shown.note.isNotEmpty()) addView(look.line(SMALL_SP, Look.MUTED, text = shown.note))
                addView(look.line(SMALL_SP, if (line.amber) AGING else TEXT, text = line.text, rows = 2))
            }
        val top =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                // At its own size, as ATAK draws it: a wide frame or a size mark above it is never squeezed.
                shown.sidc?.let { engine.icon(it, look.dp(ICON_DP)) }?.let { icon ->
                    val image = ImageView(context).apply { setImageDrawable(icon) }
                    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
                    addView(image, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = look.dp(6) })
                }
                addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (putBack) addView(chip(ChipState(Chip.PUT_BACK), mark, null, live, strong = false, fit = false))
                addView(look.cross(::close, Look.Kind.PLAIN))
            }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = look.card()
            setPadding(look.dp(8), look.dp(6), look.dp(8), look.dp(8))
            addView(top)
            if (chips.isNotEmpty()) {
                val strongest = chips.last().chip
                val cells = chips.map { chip(it, mark, usual, live, strong = it.chip == strongest) }
                addView(look.grid(cells, cells.size))
            }
        }
    }

    private fun chip(
        state: ChipState,
        mark: MyMark,
        usual: SheetRow?,
        live: Boolean,
        strong: Boolean,
        fit: Boolean = true,
    ): View {
        val label =
            when (state.chip) {
                Chip.UNDO -> context.getString(R.string.undo)
                Chip.EDIT -> context.getString(R.string.builder_edit)
                Chip.SEND_TO -> context.getString(R.string.send_to)
                Chip.USUAL -> usual?.let(words::chip).orEmpty()
                Chip.TRY_AGAIN -> context.getString(R.string.try_again)
                Chip.PUT_BACK -> context.getString(R.string.put_back)
            }
        val kind = if (strong) Look.Kind.STRONG else Look.Kind.PLAIN
        lateinit var button: View
        val tap = { tapped(state, mark, usual, button) }
        // The chips of the row share its width and read whole at a smaller size; Put back sits beside the title as it is.
        button = if (fit) look.fitChip(label, tap, kind) else look.chip(label, tap, kind).apply { maxLines = 1 }
        button.alpha = if (live && !state.muted) 1f else FAINT
        return button
    }

    // A chip counts after the guard, once; it is live again when the state changes or the sheet it opened closes.
    private fun tapped(
        state: ChipState,
        mark: MyMark,
        usual: SheetRow?,
        button: View,
    ) {
        if (!card.tap(SystemClock.uptimeMillis())) return
        render()
        val feed = mark.feed
        val point = mark.kind == MarkKind.POINT
        when {
            !state.muted -> act(state, mark, usual, button)
            state.chip == Chip.USUAL -> usual?.let { notice(words.reason(it, mark)) }
            feed == null -> Unit
            access(mark) == Access.LOCKED -> LockSheet.show(context, look, feed.name, copy?.takeIf { point }?.let { { it(mark.uid) } })
            state.chip == Chip.EDIT -> notice(context.getString(R.string.card_edit_waits, feed.name))
        }
        if (!look.showing) card.sheetClosed(SystemClock.uptimeMillis())
        render()
    }

    private fun act(
        state: ChipState,
        mark: MyMark,
        usual: SheetRow?,
        button: View,
    ) {
        // A placement of several items goes as one: one SEND_TO_MISSION carries every item still on the map.
        val uids = (listOf(mark) + mine.marks.together(mark.uid)).map { it.uid }.distinct()
        when (state.chip) {
            Chip.UNDO -> undo(mark)
            Chip.EDIT -> editSet(mark)
            Chip.SEND_TO -> sendTo?.invoke(uids)
            Chip.USUAL -> usual?.let { row -> sent(button, sendUsual?.invoke(uids, row), row) }
            Chip.TRY_AGAIN -> sent(button, retry?.invoke(uids), null)
            Chip.PUT_BACK -> putBack()
        }
    }

    // A send gives a haptic tick, so it never looks like a cancel; one that sent nothing says why.
    private fun sent(
        button: View,
        count: Int?,
        row: SheetRow?,
    ) {
        if (count == null) return
        if (count > 0) {
            button.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        } else {
            notice(row?.let(words::notSent) ?: context.getString(R.string.send_not_sent_again))
        }
    }

    /** A set's sheet, for Edit and for Undo: its [title], and an [items] row for each mark, the one placed last marked. */
    private class SetSheet(
        val title: String,
        val items: List<UndoSheet.Item>,
    )

    private fun setSheet(set: List<MyMark>): SetSheet {
        val newest = set.maxOf { it.placedAt }
        val items = set.map { shown(it.uid).let { s -> UndoSheet.Item(it.uid, s.title, s.sidc, it.placedAt == newest) } }
        return SetSheet(shown(set.first().uid).title, items)
    }

    // Edit on a set asks which item, as Undo does, with no 'all'; on a mark alone, it opens that one.
    private fun editSet(mark: MyMark) {
        val open = edit ?: return
        val set = mine.marks.together(mark.uid)
        if (set.size < 2) return open(mark.uid)
        val sheet = setSheet(set)
        sheets.set(sheet.title, sheet.items, open, null)
    }

    /** Undo on a set asks which item, or all; on a mark alone, it undoes that one. */
    private fun undo(mark: MyMark) {
        val set = mine.marks.together(mark.uid)
        if (set.size < 2) return undoOne(mark)
        val sheet = setSheet(set)
        sheets.set(sheet.title, sheet.items, { uid -> mine[uid]?.let(::undoOne) }, { undoMarks(set, sheet.title) })
    }

    private fun undoOne(mark: MyMark) = undoMarks(listOf(mark), shown(mark.uid).title)

    /**
     * Undo of [marks], called [title]: `:core`'s [UndoPlan] decides what it does and this draws the sheet it names. Undo
     * always means 'remove this mark': one never sent goes at once, and Put back brings it back. An ORBAT unit placed
     * again, with the move kept here, moves back to its spot before instead. In a feed, one confirmation first, unless its
     * feed no longer takes my changes; then Data Sync's own prompt removes them from it. With that prompt switched off,
     * they can leave only this map.
     */
    private fun undoMarks(
        marks: List<MyMark>,
        title: String,
    ) {
        val uids = marks.map { it.uid }
        when (val plan = UndoPlan.of(marks, DataSyncFeeds.writable(), settings.dataSyncAsksToRemove())) {
            is UndoPlan.MoveBack -> moveBack(uids.single(), plan.to)
            is UndoPlan.MoveBackInFeed -> moveBackInFeed(marks.single(), plan, title)
            UndoPlan.TakeOff -> takeOff(uids)
            is UndoPlan.Locked -> LockSheet.show(context, look, plan.feed.name, null)
            is UndoPlan.NeverRemoves -> sheets.neverRemoves(title, plan.feeds) { removeHere(uids) }
            is UndoPlan.Confirm -> sheets.confirm(title, plan.feeds, plan.roles, plan.phones) { removeEverywhere(uids) }
        }
    }

    // An ORBAT unit whose move went to its feed: Move back, and the feed gets the old spot too, after one confirmation;
    // a feed that no longer takes my changes keeps the move, and its lock says so.
    private fun moveBackInFeed(
        mark: MyMark,
        plan: UndoPlan.MoveBackInFeed,
        title: String,
    ) {
        sheets.moveBack(title, plan.feed.name) {
            val my = mine[mark.uid] ?: return@moveBack
            if (UndoPlan.moveBackFeed(my, DataSyncFeeds.writable()) == null) return@moveBack
            moveBack(my.uid, plan.to)
            engine.later { update?.invoke(my.uid) } // once the map holds the old spot
        }
    }

    // The phones a role send reached get ATAK's delete first, only those recorded; then each mark leaves here, and one
    // in a feed raises Data Sync's prompt, removing until TAK's notice says so.
    private fun removeEverywhere(uids: List<String>) {
        val now = System.currentTimeMillis()
        val deletes = UndoPlan.deletes(uids.mapNotNull { mine[it] })
        deletes.forEach { engine.forceDelete(it.uid, it.phones) }
        if (deletes.isNotEmpty()) log.audit("the user sent a delete for ${deletes.size} marks to the phones they went to")
        val out = { uid: String -> mine[uid]?.sentFeed != null }
        if (uids.any(out)) log.audit("the user removed ${uids.count(out)} marks from a feed")
        for (uid in uids) {
            shown(uid)
            if (!out(uid)) {
                mine.change { it.removed(uid, RemovedBy.ME) }
            } else {
                mine.change { it.removing(uid, now) }
                asked += uid
            }
            engine.takeOff(uid)?.let { held[uid] = it }
        }
        card.undone(SystemClock.uptimeMillis())
    }

    // Off this map only: the feed keeps them, so there is no Put back.
    private fun removeHere(uids: List<String>) {
        for (uid in uids) {
            shown(uid)
            mine.change { it.removedHere(uid) }
            engine.takeOff(uid)
        }
    }

    private fun moveBack(
        uid: String,
        to: Point,
    ) {
        val name = shown(uid).title
        if (!engine.moveBack(uid, to)) return
        mine.change { it.movedBack(uid) }
        notice(context.getString(R.string.card_moved_back, name))
    }

    // A line on the dock for a few seconds, e.g. what Undo did when the card itself does not change.
    private fun notice(text: String) {
        val view = dock.card(text)
        dock.show(MapDock.Slot.CARD, view, wide = true)
        val gone =
            object : Runnable {
                override fun run() {
                    notices.remove(this)
                    dock.clear(MapDock.Slot.CARD, view)
                }
            }
        notices.add(gone)
        MapView.getMapView()?.postDelayed(gone, NOTICE_MS)
    }

    private fun takeOff(uids: List<String>) {
        for (uid in uids) {
            shown(uid)
            mine.change { it.removed(uid, RemovedBy.ME) }
            engine.takeOff(uid)?.let { held[uid] = it }
        }
        card.undone(SystemClock.uptimeMillis())
    }

    private fun putBack() {
        for ((uid, event) in held) {
            engine.putBack(event)
            mine.change { it.putBack(uid) }
        }
        held.clear()
    }

    private fun close() {
        card.close()
        forget()
        render()
    }

    // The card follows another mark, or none: Put back lapses, and what the last one was called goes with it.
    private fun forget() {
        held.clear()
        names.clear()
    }

    // The mark as the map shows it while it is there, else as it was last seen.
    private fun shown(uid: String): Shown {
        engine.find(uid)?.let {
            names[uid] = Shown(titleOf(it.title), it.getMetaString(MetaKeys.MILSYM, null), Remarks.oneLine(it.remarks))
        }
        return names[uid] ?: Shown(titleOf(null), null, "")
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val NOTICE_MS = 4_000L
        const val ICON_DP = 24
        const val TITLE_SP = 15f
        const val SMALL_SP = 13f
        const val FAINT = 0.35f
        const val TEXT = Color.WHITE
    }
}
