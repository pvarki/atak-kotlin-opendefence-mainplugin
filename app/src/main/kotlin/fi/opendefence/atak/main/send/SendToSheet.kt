package fi.opendefence.atak.main.send

import android.app.Dialog
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.Timings.Via
import fi.opendefence.atak.main.core.handoff.MapMark
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.handoff.handoffIdentity
import fi.opendefence.atak.main.core.handoff.sendable
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.Mute
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.SendSheet
import fi.opendefence.atak.main.core.send.SendState
import fi.opendefence.atak.main.core.send.SheetRow
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.inbox.listParams
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * Send to…, one short menu from the radial and from the card after Place: Feed ›, the favourite target, strong,
 * Role ›, Request fires › on one hostile or unknown point mark, a family plugin's Send to… rows with its app beside
 * them, such as To Element · ODMatrix ›, then HAND TO. Feed › and Role › open a selector over it, which dims it: the admin's feeds for my unit first, then the rest A to Z;
 * the roles, with their phones online. One tap sends to one target, closes the sheets and gives a haptic tick; a muted
 * row only says why. Request fires › opens a selector of its own, the priority and the effect wanted, and Send. A plugin's row closes the menu and hands the item on, and the plugin's own picker sends. ✕, a pull
 * down, Back and a tap outside cancel and send nothing. Targets are read when it opens, and again at the tap. It sends
 * my marks, as one, or anyone's item it shows on, which never becomes mine.
 */
internal class SendToSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val mine: Mine,
    private val sends: Sends,
    private val handoffs: Handoffs,
    private val fires: FireRequests,
) {
    private val look = engine.look
    private val words = SendText(context)

    /** Opens Send to… on [uids]: my marks still on the map, as one, or one item of anyone's that Send to… shows. */
    fun open(uids: List<String>) {
        val marks = uids.mapNotNull { mine[it] }.filter { it.state !is SendState.Removed && engine.find(it.uid) != null }
        // An item no longer one of my live marks, if on the map again, goes as someone else's.
        val theirs = uids.singleOrNull()?.takeIf { marks.isEmpty() }?.let(::live)
        if (marks.isEmpty() && theirs == null) return
        val one = marks.singleOrNull()
        val uid = one?.uid ?: theirs?.uid
        // Offered before the sheet is up: nothing is offered while an ODMain sheet has the screen. One item only, and
        // not my mark on its way out of a feed.
        val item = uid?.takeIf { one?.canHandOff != false }?.let(engine::find)
        val handTo = item?.let(handoffs::offersFor).orEmpty()
        val rows = item?.let(handoffs::destinationsFor).orEmpty()
        val sheet = if (theirs == null) sends.sheet(marks) else sends.sheet(theirs)
        val subject = Subject(marks, theirs, theirs?.let { sends.feedOf(it.uid) }, sheet.usual)
        lateinit var menu: Dialog
        val close = { menu.dismiss() }
        val explain = look.caption().apply { setTextColor(AGING) }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        list.addView(opener(FEED, R.string.send_feed, sheet.feedMute, explain) { feeds(sheet, subject, close) }, look.rowParams())
        favourite(list, sheet, subject, explain, close)
        val roles = { selector(R.string.send_roles, sheet.roles, 0, subject, close) }
        list.addView(opener(ROLE, R.string.send_role, sheet.roleMute, explain, roles), look.rowParams())
        uid?.let(engine::find)?.takeIf(fires::canAsk)?.let { list.addView(fireRow(it.uid, explain, close), look.rowParams()) }
        subject.placed()?.let { list.addView(look.caption(it), look.rowParams()) }
        if (uid != null) {
            for (offer in rows) {
                val row =
                    look.glyphRow(SHARE, handoffs.sendRow(offer), CHEVRON, {
                        close()
                        handoffs.start(uid, offer)
                    })
                list.addView(row, look.rowParams())
            }
            if (handTo.isNotEmpty()) handTo(list, uid, handTo, close)
        }
        menu = sheet(list, explain, title(marks, theirs))
    }

    // The headline, 'Send: Car / small': the item's title without its stamp, or how many marks.
    private fun title(
        marks: List<MyMark>,
        theirs: MapMark?,
    ): String {
        val text =
            if (marks.size > 1) {
                context.resources.getQuantityString(R.plurals.send_title_many, marks.size, marks.size)
            } else {
                titleOf((marks.singleOrNull()?.uid ?: theirs?.uid)?.let(engine::find)?.title)
            }
        return context.getString(R.string.send_title, text)
    }

    // Feed › or Role ›: a tap opens its selector; muted, it only says why.
    private fun opener(
        glyph: String,
        title: Int,
        mute: Mute?,
        explain: TextView,
        open: () -> Unit,
    ): View {
        val detail = mute?.let { words.short(it) } ?: CHEVRON
        return look.glyphRow(glyph, context.getString(title), detail, {
            if (mute == null) open() else explain.text = words.reason(mute)
        }, muted = mute != null)
    }

    // Request fires ›: muted, with its line, while Data Sync lists no writable feed FIRES; else it opens its selector.
    private fun fireRow(
        uid: String,
        explain: TextView,
        closeMenu: () -> Unit,
    ): View {
        val none = fires.feed() == null
        val words = context.getString(R.string.fires_no_feed)
        return look.glyphRow(FIRES, context.getString(R.string.fires_row), if (none) words else CHEVRON, {
            if (none) explain.text = words else fireSelector(uid, closeMenu)
        }, muted = none)
    }

    // A selector over the menu: the priority, the effect wanted and Send. Normal and Any are picked first; the control
    // shows a choice only as it is built, so each is built again at a tap.
    private fun fireSelector(
        uid: String,
        closeMenu: () -> Unit,
    ) {
        val item = engine.find(uid) ?: return
        var priority = Priority.NORMAL
        var effect = Effect.ANY
        val explain = look.caption().apply { setTextColor(AGING) }
        val priorities = LinearLayout(context)
        val effects = LinearLayout(context)
        lateinit var selector: Dialog
        lateinit var send: View

        fun pick() {
            priorities.removeAllViews()
            effects.removeAllViews()
            val levels = PRIORITIES.map { (_, words) -> context.getString(words) to Look.LIGHT }
            priorities.addView(
                look.segmented(levels, PRIORITIES.indexOfFirst { it.first == priority }) {
                    priority = PRIORITIES[it].first
                    pick()
                },
            )
            val wanted = EFFECTS.map { (_, words) -> context.getString(words) to Look.LIGHT }
            effects.addView(
                look.segmented(wanted, EFFECTS.indexOfFirst { it.first == effect }) {
                    effect = EFFECTS[it].first
                    pick()
                },
            )
        }
        pick()
        // One request per tap that worked: a refused Send stays live, so the user can try again.
        var sentOnce = false
        val tap = {
            if (!sentOnce) {
                val sent = engine.find(uid)?.let { fires.ask(it, priority, effect) } == true
                if (sent) {
                    sentOnce = true
                    send.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    selector.dismiss()
                    closeMenu()
                } else {
                    explain.text = context.getString(R.string.send_not_sent, FireRequest.FEED)
                }
            }
        }
        send = look.chip(context.getString(R.string.fires_send), tap, Look.Kind.STRONG)
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(priorities, look.rowParams())
                addView(effects, look.rowParams())
                addView(look.grid(listOf(look.cancel { selector.dismiss() }, send), 2), look.rowParams())
                addView(explain, look.rowParams())
            }
        selector = look.sheet(body, WIDTH_DP, context.getString(R.string.fires_title, titleOf(item.title)))
    }

    // A provider plugin's own sheet, through a hand-off ([Handoffs]): it sends nothing under the mark's uid.
    private fun handTo(
        list: LinearLayout,
        uid: String,
        offers: List<Offer>,
        close: () -> Unit,
    ) {
        list.addView(look.heading(context.getString(R.string.send_hand_to)), look.rowParams())
        for (offer in offers) {
            val row =
                look.glyphRow(HAND, handoffs.label(offer), null, {
                    close()
                    handoffs.start(uid, offer)
                })
            list.addView(row, look.rowParams())
        }
    }

    // The feed selector: the admin's feeds for my unit first, then the rest A to Z; with none, how to get one.
    private fun feeds(
        sheet: SendSheet,
        subject: Subject,
        closeMenu: () -> Unit,
    ) {
        val rows = sheet.feeds + sheet.otherFeeds
        val units = if (sheet.from != null && sheet.otherFeeds.isNotEmpty()) sheet.feeds.size else 0
        val none = mutableListOf<View>()
        if (rows.isEmpty()) {
            val name =
                sheet.usual
                    ?.target
                    ?.takeIf { it.kind == TargetKind.FEED }
                    ?.name
            none +=
                look.caption(name?.let { context.getString(R.string.send_no_feed_named, it) } ?: context.getString(R.string.send_no_feed))
            none += look.chip(context.getString(R.string.send_open_data_sync), { DataSyncFeeds.showFeeds() }, Look.Kind.QUIET)
        }
        selector(R.string.send_feeds, rows, units, subject, closeMenu, none)
    }

    // A selector over the menu, which it dims: [rows], the first [units] the admin's feeds for my unit, under [top].
    private fun selector(
        title: Int,
        rows: List<SheetRow>,
        units: Int,
        subject: Subject,
        closeMenu: () -> Unit,
        top: List<View> = emptyList(),
    ) {
        lateinit var selector: Dialog
        val close = {
            selector.dismiss()
            closeMenu()
        }
        val explain = look.caption().apply { setTextColor(AGING) }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        top.forEach { list.addView(it, look.rowParams()) }
        rows.forEachIndexed { i, target -> list.addView(row(target, subject, explain, close, i < units), look.rowParams()) }
        selector = sheet(list, explain, context.getString(title))
    }

    // A sheet of rows that scroll over the line that says why a row is muted, pinned under them.
    private fun sheet(
        list: LinearLayout,
        explain: TextView,
        title: String,
    ): Dialog {
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(list) }, listParams())
                addView(explain, look.rowParams())
            }
        return look.sheet(body, WIDTH_DP, title)
    }

    // A feed or role row: a tap sends, or, muted, says why.
    private fun row(
        row: SheetRow,
        subject: Subject,
        explain: TextView,
        close: () -> Unit,
        unit: Boolean,
    ): View {
        val role = row.target.kind == TargetKind.ROLE
        val detail =
            when {
                row.mute != null -> subject.short(row)
                role -> context.resources.getQuantityString(R.plurals.send_online, row.online ?: 0, row.online ?: 0)
                unit -> context.getString(R.string.send_unit_feed)
                else -> null
            }
        lateinit var view: View
        view =
            look.glyphRow(
                if (role) ROLE else FEED,
                row.label,
                detail,
                look.once { tap(row, subject, explain, view, close) },
                row.mute != null,
            )
        return view
    }

    // The favourite (the usual target), strong: one tap sends; muted, a tap says why and offers the admin's alternative.
    private fun favourite(
        list: LinearLayout,
        sheet: SendSheet,
        subject: Subject,
        explain: TextView,
        close: () -> Unit,
    ) {
        val row = sheet.usual ?: return
        val mark = subject.marks.firstOrNull()
        val update = mark?.state is SendState.Changed && row.feed == mark?.feed
        val label = if (update) context.getString(R.string.send_update, row.label) else row.label
        val caption =
            listOfNotNull(
                words.usual(sheet.from, row, subject.identity),
                row.mute?.let { subject.short(row) },
            ).joinToString(" · ")
        val alternative = sheet.alternative?.takeIf { it.mute == null }
        lateinit var view: View
        val tap = {
            tap(row, subject, explain, view, close)
            if (row.mute != null && alternative != null) offer(list, list.indexOfChild(view) + 1, alternative, subject, explain, close)
        }
        view =
            look.glyphRow(FAVOURITE, label, null, look.once(tap), muted = row.mute != null, strong = row.mute == null, subtitle = caption)
        list.addView(view, look.rowParams())
    }

    // [Send to RECON], the admin's second target, offered under the favourite only after it said why it is muted.
    private fun offer(
        list: LinearLayout,
        at: Int,
        alternative: SheetRow,
        subject: Subject,
        explain: TextView,
        close: () -> Unit,
    ) {
        lateinit var chip: View
        chip =
            look.chip(
                context.getString(R.string.send_alternative, alternative.label),
                look.once { send(alternative, subject, explain, chip, close) },
                Look.Kind.STRONG,
            )
        list.addView(chip, at, look.rowParams())
    }

    private fun tap(
        row: SheetRow,
        subject: Subject,
        explain: TextView,
        view: View,
        close: () -> Unit,
    ) {
        if (row.mute == null) return send(row, subject, explain, view, close)
        explain.text = subject.reason(row)
    }

    // Sends to one target and closes the sheets; a send gives a haptic tick, one that sent nothing says why.
    private fun send(
        row: SheetRow,
        subject: Subject,
        explain: TextView,
        view: View,
        close: () -> Unit,
    ) {
        if (subject.send(row) == 0) {
            explain.text = words.notSent(row)
            return
        }
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        close()
    }

    // Someone else's item [uid] as the map holds it now, while Send to… shows on it.
    private fun live(uid: String): MapMark? = engine.find(uid)?.let(handoffs::read)?.takeIf { it.sendable() }

    /**
     * What Send to… sends: my [marks], as one, or someone else's item [theirs], in the feed [tag] says, if any; [usual]
     * is the favourite's row.
     */
    private inner class Subject(
        val marks: List<MyMark>,
        val theirs: MapMark?,
        val tag: LabelStatus.InFeed?,
        val usual: SheetRow?,
    ) {
        /** For the favourite's caption: the kind of mark its last used target is kept for. */
        val identity = marks.firstOrNull()?.identity ?: theirs?.handoffIdentity()

        /** How many went to [row]'s target; someone else's item is read again first, its feed too. */
        fun send(row: SheetRow): Int {
            // The favourite row itself, not an equal row picked under Role › or Feed ›.
            if (theirs == null) return sends.send(marks.map { it.uid }, row, Via.FAVOURITE.takeIf { row === usual })
            return live(theirs.uid)?.let { sends.send(it, row) } ?: 0
        }

        fun reason(row: SheetRow): String = words.reason(row, marks.firstOrNull(), tag)

        fun short(row: SheetRow): String = words.short(row, marks.firstOrNull(), tag)

        /** Why it goes nowhere else, when it is in a feed: one place per item. My mark changed here may go again. */
        fun placed(): String? {
            if (tag != null) return words.inAFeed(null, tag)
            return marks.firstOrNull { it.feed != null && it.state !is SendState.Changed }?.let { words.inAFeed(it, null) }
        }
    }

    private companion object {
        const val WIDTH_DP = 400
        const val HAND = "⌖"
        const val SHARE = "↗"
        const val FEED = "▤"
        const val ROLE = "◎"
        const val FAVOURITE = "↑"
        const val CHEVRON = "›"
        const val FIRES = "◉"
        val PRIORITIES =
            listOf(
                Priority.HIGH to R.string.fires_high,
                Priority.NORMAL to R.string.fires_normal,
                Priority.LOW to R.string.fires_low,
            )
        val EFFECTS = listOf(Effect.ANY to R.string.fires_any, Effect.UAS to R.string.fires_drone, Effect.IND to R.string.fires_indirect)
    }
}
