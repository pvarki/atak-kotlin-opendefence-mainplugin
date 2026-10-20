package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.Category
import fi.opendefence.atak.main.core.inbox.Delivery
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.send.DataSyncFeeds

/**
 * The Alerts sheet (screen 15): Buzz, Banner or List only per category and per feed, as family segmented controls, and
 * Direct, for what is in no feed, below the feeds. A change applies at once and is saved in this device's local keys;
 * Done and Back only close. Turning close-enemy alerts down to List only asks once. The Inbox always lists everything,
 * whatever is set here.
 */
internal class AlertsSheet(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    private val watcher: SightingWatcher,
) {
    /** Shows the sheet over the Inbox for [prefs], which it changes in place; [closed] runs when it goes. */
    fun show(
        prefs: AlertPrefs,
        closed: () -> Unit,
    ) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (category in Category.entries - Category.DIRECT) section(body, label(category)) { category(it, prefs, category) }
        val feeds = feedRows()
        if (feeds.isNotEmpty()) body.addView(look.heading(context.getString(R.string.inbox_from_feeds)), look.rowParams())
        for (name in feeds) section(body, name) { feed(it, prefs, name) }
        section(body, label(Category.DIRECT)) { category(it, prefs, Category.DIRECT) }
        body.addView(look.caption(context.getString(R.string.alerts_direct_line)), look.rowParams())
        lateinit var sheet: Dialog
        val done = look.chip(context.getString(R.string.done), { sheet.dismiss() }, Look.Kind.STRONG)
        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(body) }, listParams())
                addView(done, look.rowParams()) // pinned: Done never scrolls away
            }
        sheet = look.sheet(column, WIDTH_DP, context.getString(R.string.alerts_title), onClose = closed)
    }

    // [title] over a row of its own in [body], which [fill] fills.
    private fun section(
        body: LinearLayout,
        title: String,
        fill: (LinearLayout) -> Unit,
    ) {
        body.addView(look.heading(title), look.rowParams())
        val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fill(row)
        body.addView(row, look.rowParams())
    }

    // One category's control in [row], redrawn there on each tap; close enemy down to List only asks first.
    private fun category(
        row: LinearLayout,
        prefs: AlertPrefs,
        category: Category,
    ) {
        row.removeAllViews()
        row.addView(
            control(prefs[category]) { delivery ->
                val set = {
                    prefs[category] = delivery
                    save(prefs)
                    category(row, prefs, category)
                }
                if (AlertPrefs.confirms(category, delivery)) {
                    look.confirm(
                        context.getString(R.string.alerts_close_off),
                        context.getString(R.string.alerts_keep_buzz),
                        options()[2],
                        set,
                    )
                } else {
                    set()
                }
            },
        )
    }

    private fun feed(
        row: LinearLayout,
        prefs: AlertPrefs,
        name: String,
    ) {
        row.removeAllViews()
        row.addView(
            control(prefs.feed(name)) { delivery ->
                prefs.setFeed(name, delivery)
                save(prefs)
                feed(row, prefs, name)
            },
        )
    }

    private fun control(
        now: Delivery,
        pick: (Delivery) -> Unit,
    ) = look.segmented(options().map { it to Look.LIGHT }, Delivery.entries.indexOf(now)) { pick(Delivery.entries[it]) }

    private fun options(): List<String> =
        listOf(context.getString(R.string.alerts_buzz), context.getString(R.string.alerts_banner), context.getString(R.string.alerts_list))

    private fun label(category: Category): String =
        context.getString(
            when (category) {
                Category.CLOSE -> R.string.alerts_close
                Category.REQUESTS -> R.string.alerts_requests
                Category.NEAR -> R.string.alerts_near
                Category.MY_MARKS -> R.string.alerts_my_marks
                Category.DIRECT -> R.string.inbox_direct
            },
        )

    // The admin's feeds, then Data Sync's writable ones, then those change notices named, at most 20.
    private fun feedRows(): List<String> {
        val admin = settings.inUse().sendTo.feeds
        val writable = DataSyncFeeds.writable().map { it.name }.sorted()
        return AlertPrefs.feedRows(admin, writable, watcher.tags.feeds(AlertPrefs.MAX_FEEDS))
    }

    private fun save(prefs: AlertPrefs) = settings.setAlertValues(prefs.format())

    private companion object {
        const val WIDTH_DP = 400
    }
}
