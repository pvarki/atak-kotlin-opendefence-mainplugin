package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.FeedItem
import fi.opendefence.atak.main.core.inbox.MineKind
import fi.opendefence.atak.main.marker.Look

/**
 * The Inbox's rows about feeds: FOR YOU's notices about my marks, FROM FEEDS, and the quiet catch-up fold. Words from
 * the network (titles, feed names, callsigns) pass NetText through [InboxText] and are plain text, never links. A row
 * is read when tapped or seen.
 */
internal class FeedRows(
    private val context: Context,
    private val look: Look,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    private val reader: RowReader,
) {
    /**
     * FOR YOU's rows about my marks, newest first: changed or removed in a feed by someone else, or removed here only
     * with the role phones still holding it, which offers [removeFromRoles] once.
     */
    fun mine(
        list: LinearLayout,
        now: Long,
        tap: (String) -> Unit,
        removeFromRoles: ((String) -> Boolean)?,
    ) {
        for (notice in watcher.feeds.mine()) {
            val item = look.itemRow(null, null) { tap(notice.uid) }
            item.dot.visibility = if (notice.unread) View.VISIBLE else View.INVISIBLE
            item.title.text = text.mine(notice)
            item.caption.text = listOfNotNull(text.by(notice.by), text.age(notice.at, now)).joinToString(SEPARATOR)
            list.addView(item.view, look.rowParams())
            if (notice.unread) reader.track(notice.uid, item.view)
            val roles = notice.roles.joinToString(", ")
            if (notice.kind == MineKind.REMOVED_HERE_ONLY && removeFromRoles != null && roles.isNotEmpty()) {
                lateinit var chip: View
                chip =
                    look.chip(
                        context.getString(R.string.inbox_remove_roles_too, roles),
                        look.once {
                            if (removeFromRoles(notice.uid)) chip.alpha = DONE
                        },
                        Look.Kind.DESTRUCTIVE,
                    )
                list.addView(chip, look.rowParams())
            }
        }
    }

    /** FROM FEEDS, newest first, without the enemy marks a band [listed]; then 'Caught up from feeds · n', folded. */
    fun feeds(
        list: LinearLayout,
        listed: Set<String>,
        now: Long,
        tap: (String) -> Unit,
    ) {
        val rows = watcher.feeds.rows(listed)
        val caught = watcher.feeds.caughtUp()
        if (rows.isEmpty() && caught.isEmpty()) return
        list.addView(look.caption(context.getString(R.string.inbox_from_feeds).uppercase()), look.rowParams())
        rows.forEach { list.addView(row(it, now, tap), look.rowParams()) }
        if (caught.isEmpty()) return
        lateinit var fold: View
        fold =
            look.chip(context.getString(R.string.inbox_caught_up, caught.size), {
                val at = list.indexOfChild(fold)
                list.removeView(fold)
                caught.forEachIndexed { i, item -> list.addView(row(item, now, tap), at + i, look.rowParams()) }
            }, Look.Kind.QUIET)
        list.addView(fold, look.rowParams())
    }

    private fun row(
        feed: FeedItem,
        now: Long,
        tap: (String) -> Unit,
    ): View {
        val item = look.itemRow(text.icon(feed.sighting, look.dp(ICON_DP)), null) { tap(feed.key) }
        item.dot.visibility = if (feed.unread) View.VISIBLE else View.INVISIBLE
        item.title.text = text.title(feed.sighting)
        val name = text.feed(watcher.tags[feed.key]?.feed)
        item.caption.text =
            if (feed.edit == FeedEdit.REMOVED) {
                name?.let { context.getString(R.string.inbox_removed_from, it) } ?: context.getString(R.string.inbox_removed_now)
            } else {
                listOfNotNull(
                    name,
                    context.getString(R.string.inbox_changed).takeIf { feed.edit == FeedEdit.CHANGED },
                    text.age(feed.since, now),
                ).joinToString(SEPARATOR)
            }
        if (feed.edit == FeedEdit.REMOVED) item.view.alpha = GONE
        item.title.setTextColor(if (feed.edit == FeedEdit.REMOVED) Look.MUTED else Color.WHITE)
        if (feed.unread) reader.track(feed.key, item.view)
        return item.view
    }

    private companion object {
        const val ICON_DP = 32
        const val SEPARATOR = " · "
        const val GONE = 0.5f
        const val DONE = 0.35f
    }
}
