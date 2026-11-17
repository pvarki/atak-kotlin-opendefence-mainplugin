package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.OwnRow

/**
 * The posts of this device's own fire requests as the [inbox] holds them, by request id: what keeps the Sent rows in step
 * with [fi.opendefence.atak.main.core.send.OwnRequests]. Not thread-safe: use it on the map's thread, as the Inbox.
 */
class OwnPosts(
    private val inbox: Inbox,
) {
    private val posted = HashMap<String, Post>()

    /**
     * Brings the Inbox's Sent rows to [rows], as of [now], epoch milliseconds: each row's post ([OwnRow.post], with
     * [lapsedLine] for one that lapsed) goes to the Inbox ODMain's own way when it differs from what was posted, and only
     * what the Inbox took is kept as posted, so one it refused is tried again; a request that left [rows] is cleared. The
     * request [fresh] was just made and is read; the one [answered] just came an answer, so its post is unread once more.
     * Whether any row was posted, changed or cleared.
     */
    fun sync(
        rows: List<OwnRow>,
        lapsedLine: String,
        now: Long,
        fresh: String? = null,
        answered: String? = null,
    ): Boolean {
        var changed = false
        for (row in rows) {
            val id = row.own.request.id
            val post = row.post(lapsedLine) ?: continue
            if (posted[id] == post) continue
            val change = inbox.post(post, now, answered = id == answered)
            if (change == Change.IGNORED) continue
            posted[id] = post
            changed = true
            if (id == fresh) inbox.markRead(listOf(post.key))
        }
        val keep = rows.mapTo(HashSet()) { it.own.request.id }
        for (id in posted.keys.filter { it !in keep }) {
            inbox.clear(InboxPost.ODMAIN, id)
            posted.remove(id)
            changed = true
        }
        return changed
    }
}
