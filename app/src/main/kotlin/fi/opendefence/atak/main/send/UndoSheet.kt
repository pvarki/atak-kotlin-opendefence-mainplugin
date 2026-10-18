package fi.opendefence.atak.main.send

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * The sheets behind the card's Undo: which item of a set, and, for a mark that left this phone, one confirmation that
 * names where it went. Cancel is always the big bottom button, where a mashing thumb lands; nothing here sends.
 */
internal class UndoSheet(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look

    /** An item of a set: its uid, its name and its symbol, and whether it was placed last. */
    data class Item(
        val uid: String,
        val name: String,
        val sidc: String?,
        val last: Boolean,
    )

    /**
     * The one confirmation for [name], which left this phone for [feeds] and the [phones] of [roles] (screen 7): who
     * loses it, that Data Sync asks once more, the red Remove on top, armed after 600 ms, and Cancel big at the bottom.
     * [queued] adds that a send Data Sync still holds may reach the feed anyway. [remove] sends the role phones a
     * delete, then takes it off here, which raises Data Sync's prompt.
     */
    fun confirm(
        name: String,
        feeds: List<String>,
        roles: List<String>,
        phones: Int,
        queued: Boolean,
        remove: () -> Unit,
    ) {
        lateinit var sheet: Dialog
        val body = column()
        val res = context.resources
        val who = roles.joinToString(", ")
        body.addView(heading(context.getString(R.string.undo_title, name)))
        feeds.forEach { body.addView(line(context.getString(R.string.undo_feed_loses, it)), look.rowParams()) }
        if (phones > 0) body.addView(line(res.getQuantityString(R.plurals.undo_roles_delete, phones, who, phones)), look.rowParams())
        if (queued) feeds.forEach { body.addView(line(context.getString(R.string.undo_queued, it)), look.rowParams()) }
        if (feeds.isNotEmpty()) body.addView(line(context.getString(R.string.undo_data_sync_asks)), look.rowParams())
        val names = feeds.joinToString(", ")
        val label =
            when {
                phones == 0 -> context.getString(R.string.undo_remove_from, names)
                feeds.isEmpty() -> res.getQuantityString(R.plurals.undo_remove_phones, phones, phones, who)
                else -> context.getString(R.string.undo_remove_both, names, who)
            }
        val danger = look.chip(label, look.once { close(sheet, remove) }, Look.Kind.DANGER)
        body.addView(armed(danger), look.rowParams())
        body.addView(cancel { sheet.dismiss() }, look.rowParams().apply { topMargin = look.dp(GAP_DP) })
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    /**
     * Undo when Data Sync on this phone is set never to remove from [feeds] (screen 8): they keep [name], whose owner
     * can remove it; [mapOnly] takes it off this map only. ODMain never changes Data Sync's preference.
     */
    fun neverRemoves(
        name: String,
        feeds: List<String>,
        mapOnly: () -> Unit,
    ) {
        lateinit var sheet: Dialog
        val body = column()
        val names = feeds.joinToString(", ")
        body.addView(heading(context.getString(R.string.undo_title, name)))
        body.addView(line(context.getString(R.string.undo_never_removes, names, name)), look.rowParams())
        body.addView(line(context.getString(R.string.undo_ask_owner, names)), look.rowParams())
        body.addView(look.chip(context.getString(R.string.undo_map_only), look.once { close(sheet, mapOnly) }), look.rowParams())
        body.addView(cancel { sheet.dismiss() }, look.rowParams())
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    /**
     * Undo of an ORBAT unit [name] placed again, whose move went to [feed]: Move back restores its spot before here,
     * and [feed] gets the old spot too ([move]). Cancel is the big bottom button.
     */
    fun moveBack(
        name: String,
        feed: String,
        move: () -> Unit,
    ) {
        lateinit var sheet: Dialog
        val body = column()
        body.addView(heading(context.getString(R.string.undo_title, name)))
        body.addView(line(context.getString(R.string.undo_feed_gets_old, feed)), look.rowParams())
        body.addView(armed(look.chip(context.getString(R.string.undo_move_back, name), look.once { close(sheet, move) })), look.rowParams())
        body.addView(cancel { sheet.dismiss() }, look.rowParams().apply { topMargin = look.dp(GAP_DP) })
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // Faint until a tap would count, as a sheet ignores taps for its first 600 ms.
    private fun armed(button: View): View {
        button.alpha = FAINT
        val arm =
            object : Runnable {
                override fun run() {
                    button.alpha = 1f
                }
            }
        button.postDelayed(arm, ARM_MS)
        return button
    }

    private fun line(text: String): View = look.caption(text).apply { setTextColor(Color.WHITE) }

    /**
     * Undo on a set called [title] (screen 9): 'Undo all n' on top, then a row per item with its picture, the one
     * placed last marked. A row undoes only that item, through [one]; [all] undoes every item. Without [all], it is
     * Edit's: titled EDIT, and a row opens that item.
     */
    fun set(
        title: String,
        items: List<Item>,
        one: (String) -> Unit,
        all: (() -> Unit)?,
    ) {
        lateinit var sheet: Dialog
        val body = column()
        val heading = if (all == null) R.plurals.edit_set_title else R.plurals.undo_set_title
        body.addView(heading(context.resources.getQuantityString(heading, items.size, title, items.size)))
        if (all != null) {
            val everything = context.resources.getQuantityString(R.plurals.undo_all, items.size, items.size)
            body.addView(look.chip(everything, look.once { close(sheet, all) }), look.rowParams())
        }
        for (item in items) {
            val last = if (item.last) context.getString(R.string.undo_last) else null
            body.addView(
                look.row(item.sidc.orEmpty(), item.name, false, look.once { close(sheet) { one(item.uid) } }, null, last),
                look.rowParams(),
            )
        }
        body.addView(cancel { sheet.dismiss() }, look.rowParams())
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // Closes [sheet] before [then], so a sheet [then] opens is not covered by this one.
    private fun close(
        sheet: Dialog,
        then: () -> Unit,
    ) {
        sheet.dismiss()
        then()
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun heading(text: String): View = look.caption(text.uppercase())

    // The large bottom button.
    private fun cancel(onClick: () -> Unit): View =
        look.chip(context.getString(R.string.cancel), onClick).apply {
            minHeight = look.dp(BIG_DP)
            minimumHeight = look.dp(BIG_DP)
        }

    private companion object {
        const val WIDTH_DP = 360
        const val BIG_DP = 56
        const val GAP_DP = 24
        const val ARM_MS = 600L
        const val FAINT = 0.35f
    }
}
