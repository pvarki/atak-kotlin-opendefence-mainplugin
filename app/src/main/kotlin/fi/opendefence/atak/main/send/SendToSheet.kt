package fi.opendefence.atak.main.send

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.item.splitStamp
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
 * Send to… (screens 5 and 6), one sheet: HAND TO, the riskiest rows, at the top, far from the thumb; FEEDS, the admin's
 * for my unit first and the rest folded; ROLES, the mildest, nearest the usual row; then a gap, a hairline and the
 * strong usual row pinned at the bottom, under the thumb. ✕, Back and a tap outside cancel and send nothing. One tap
 * sends to one target, closes the sheet and gives a haptic tick; a muted row only says why. Targets are read when it
 * opens, and again at the tap.
 */
internal class SendToSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val mine: Mine,
    private val sends: Sends,
    private val handoffs: Handoffs,
) {
    private val look = engine.look
    private val words = SendText(context)

    /** Opens Send to… on my marks [uids]: a mark alone gets HAND TO too. */
    fun open(uids: List<String>) {
        val marks = uids.mapNotNull { mine[it] }.filter { it.state !is SendState.Removed && engine.find(it.uid) != null }
        if (marks.isEmpty()) return
        // Offered before the sheet is up: nothing is offered while an ODMain sheet has the screen.
        val offers =
            marks
                .singleOrNull()
                ?.takeIf { it.canHandOff }
                ?.let { m -> engine.find(m.uid)?.let(handoffs::offersFor) }
                .orEmpty()
        val sheet = sends.sheet(marks)
        lateinit var dialog: Dialog
        val explain = look.caption().apply { setTextColor(AGING) }
        val send = { row: SheetRow, view: View -> send(dialog, marks, row, view, explain) }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (offers.isNotEmpty()) handTo(list, marks.single().uid, offers) { dialog.dismiss() }
        feeds(list, sheet, marks, send, explain)
        roles(list, sheet, marks, send, explain)
        marks.firstNotNullOfOrNull { it.feed?.takeIf { _ -> it.state !is SendState.Changed } }?.let {
            list.addView(look.caption(context.getString(R.string.send_in_a_feed, it.name)), look.rowParams())
        }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title(marks) { dialog.dismiss() })
                addView(ScrollView(context).apply { addView(list) }, listParams())
                addView(explain, look.rowParams()) // pinned too: why a row is muted shows wherever it was tapped
                usual(this, sheet, marks, send, explain)
            }
        dialog = look.sheet(body, WIDTH_DP)
    }

    // The heading and the ✕, the one cancel, 44 dp.
    private fun title(
        marks: List<MyMark>,
        close: () -> Unit,
    ): View {
        val one = marks.singleOrNull()
        val text =
            if (one == null) {
                context.resources.getQuantityString(R.plurals.send_title_many, marks.size, marks.size)
            } else {
                val (stamp, name) = engine.find(one.uid)?.title?.let(::splitStamp) ?: (null to null)
                val where = one.feed?.let { context.getString(R.string.send_where, it.name) }
                listOfNotNull(name?.takeIf { it.isNotBlank() } ?: UNNAMED, stamp?.trimEnd('-'), where).joinToString(" · ")
            }
        val cross = look.chip(CROSS, close, Look.Kind.QUIET)
        cross.contentDescription = context.getString(R.string.cancel) // the plugin's words, not the button's context
        cross.minWidth = look.dp(TARGET_DP)
        cross.minimumWidth = look.dp(TARGET_DP)
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(
                look.caption(context.getString(R.string.send_title, text).uppercase()),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(cross)
        }
    }

    // A provider plugin's own sheet, through the hand-off seam: it sends nothing under the mark's uid.
    private fun handTo(
        list: LinearLayout,
        uid: String,
        offers: List<Offer>,
        close: () -> Unit,
    ) {
        list.addView(look.caption(context.getString(R.string.send_hand_to).uppercase()), look.rowParams())
        for (offer in offers) {
            val row =
                look.glyphRow(HAND, handoffs.label(offer), null, {
                    close()
                    handoffs.start(uid, offer)
                })
            list.addView(row, look.rowParams())
        }
    }

    private fun feeds(
        list: LinearLayout,
        sheet: SendSheet,
        marks: List<MyMark>,
        send: (SheetRow, View) -> Unit,
        explain: TextView,
    ) {
        list.addView(look.caption(context.getString(R.string.send_feeds).uppercase()), look.rowParams())
        if (!sheet.dataSync) return list.addView(look.caption(context.getString(R.string.send_no_data_sync)), look.rowParams())
        if (sheet.feeds.isEmpty() && sheet.otherFeeds.isEmpty() && sheet.usual?.feed == null) {
            val name =
                sheet.usual
                    ?.target
                    ?.takeIf { it.kind == TargetKind.FEED }
                    ?.name
            val text = name?.let { context.getString(R.string.send_no_feed_named, it) } ?: context.getString(R.string.send_no_feed)
            list.addView(look.caption(text), look.rowParams())
            list.addView(
                look.chip(context.getString(R.string.send_open_data_sync), { DataSyncFeeds.showFeeds() }, Look.Kind.QUIET),
                look.rowParams(),
            )
            return
        }
        val unit = sheet.from != null && sheet.otherFeeds.isNotEmpty()
        sheet.feeds.forEach { list.addView(row(it, marks, send, explain, unit), look.rowParams()) }
        if (sheet.otherFeeds.isEmpty()) return
        lateinit var fold: View
        fold =
            look.glyphRow("", context.getString(R.string.send_other_feeds, sheet.otherFeeds.size), CHEVRON, {
                val at = list.indexOfChild(fold)
                list.removeView(fold)
                sheet.otherFeeds.forEachIndexed { i, r -> list.addView(row(r, marks, send, explain, false), at + i, look.rowParams()) }
            })
        list.addView(fold, look.rowParams())
    }

    private fun roles(
        list: LinearLayout,
        sheet: SendSheet,
        marks: List<MyMark>,
        send: (SheetRow, View) -> Unit,
        explain: TextView,
    ) {
        if (sheet.roles.isEmpty()) return
        list.addView(look.caption(context.getString(R.string.send_roles).uppercase()), look.rowParams())
        sheet.roles.forEach { list.addView(row(it, marks, send, explain, false), look.rowParams()) }
    }

    // A feed or role row: a tap sends, or, muted, says why.
    private fun row(
        row: SheetRow,
        marks: List<MyMark>,
        send: (SheetRow, View) -> Unit,
        explain: TextView,
        unit: Boolean,
    ): View {
        val role = row.target.kind == TargetKind.ROLE
        val detail =
            when {
                row.mute != null && !role -> words.short(row, marks.firstOrNull())
                role && row.mute == null -> context.resources.getQuantityString(R.plurals.send_online, row.online ?: 0, row.online ?: 0)
                role -> words.short(row, marks.firstOrNull())
                unit -> context.getString(R.string.send_unit_feed)
                else -> null
            }
        lateinit var view: View
        view =
            look.glyphRow(if (role) ROLE else FEED, row.label, detail, look.once { tap(row, marks, send, explain, view) }, row.mute != null)
        return view
    }

    // The usual row, strong and pinned under a gap and a hairline; muted, a tap explains and offers the alternative.
    private fun usual(
        body: LinearLayout,
        sheet: SendSheet,
        marks: List<MyMark>,
        send: (SheetRow, View) -> Unit,
        explain: TextView,
    ) {
        val row = sheet.usual ?: return
        body.addView(
            look.hairline(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, look.dp(1)).apply {
                topMargin =
                    look.dp(GAP_DP)
            },
        )
        val mark = marks.firstOrNull()
        val update = mark?.state is SendState.Changed && row.feed == mark?.feed
        val label = if (update) context.getString(R.string.send_update, row.label) else row.label
        val caption = listOfNotNull(words.usual(sheet.from, row, mark), row.mute?.let { words.short(row, mark) }).joinToString(" · ")
        val glyph = if (row.target.kind == TargetKind.ROLE) ROLE_SENT else FEED_SENT
        val alternative = sheet.alternative?.takeIf { it.mute == null }
        lateinit var view: View
        val tap = {
            tap(row, marks, send, explain, view)
            if (row.mute != null && alternative != null) offer(body, alternative, send)
        }
        view = look.glyphRow(glyph, label, null, look.once(tap), muted = row.mute != null, strong = row.mute == null, subtitle = caption)
        body.addView(view, look.rowParams())
    }

    // [Send to RECON], the admin's second target, offered only after the usual one said why it is muted.
    private fun offer(
        body: LinearLayout,
        alternative: SheetRow,
        send: (SheetRow, View) -> Unit,
    ) {
        lateinit var chip: View
        chip =
            look.chip(
                context.getString(R.string.send_alternative, alternative.label),
                look.once { send(alternative, chip) },
                Look.Kind.STRONG,
            )
        body.addView(chip, look.rowParams())
    }

    private fun tap(
        row: SheetRow,
        marks: List<MyMark>,
        send: (SheetRow, View) -> Unit,
        explain: TextView,
        view: View,
    ) {
        if (row.mute == null) return send(row, view)
        explain.text = words.reason(row, marks.firstOrNull())
    }

    // Sends to one target, closing the sheet; a send gives a haptic tick, one that sent nothing says why on the dock.
    private fun send(
        dialog: Dialog,
        marks: List<MyMark>,
        row: SheetRow,
        view: View,
        explain: TextView,
    ) {
        val sent = sends.send(marks.map { it.uid }, row)
        if (sent == 0) {
            explain.text = words.notSent(row)
            return
        }
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        dialog.dismiss()
    }

    private companion object {
        const val WIDTH_DP = 400
        const val TARGET_DP = 44 // gloves
        const val GAP_DP = 24
        const val CROSS = "✕"
        const val UNNAMED = "◆"
        const val HAND = "⌖"
        const val FEED = "▤"
        const val ROLE = "◎"
        const val FEED_SENT = "↑"
        const val ROLE_SENT = "→"
        const val CHEVRON = "›"
    }
}
