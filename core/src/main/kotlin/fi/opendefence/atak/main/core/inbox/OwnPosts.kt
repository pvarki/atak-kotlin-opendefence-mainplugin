package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.OwnLines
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
     * Brings the Inbox's Sent rows to [rows], as of [now], epoch milliseconds: each row's post ([OwnRow.post] with
     * [lines]) goes to the Inbox ODMain's own way when it differs from what was posted, and only what the Inbox took is
     * kept as posted, so one it refused is tried again; a request that left [rows] is cleared. The request [fresh] was
     * just made and is read; the one [answered] just came an answer, so its post is unread once more, and so is the post
     * of a request the feed did not confirm ([OwnRow.unconfirmed]) when it changes to say so. A row read back
     * at start ([OwnRow.restored]) is read when first posted, as the read state of a post is not kept, and each row is
     * dated as [OwnRow.at] says. Whether any row was posted, changed or cleared.
     */
    fun sync(
        rows: List<OwnRow>,
        lines: OwnLines,
        now: Long,
        fresh: String? = null,
        answered: String? = null,
    ): Boolean {
        var changed = false
        for (row in rows) {
            val id = row.own.request.id
            val post = row.post(lines) ?: continue
            if (posted[id] == post) continue
            val back = row.restored && id !in posted
            val change = inbox.post(post, now, answered = id == answered || row.unconfirmed != null, at = row.at(back))
            if (change == Change.IGNORED) continue
            posted[id] = post
            changed = true
            if (id == fresh || back) inbox.markRead(listOf(post.key))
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
