package fi.opendefence.atak.main.core.send

/**
 * The feeds this device may have left in Data Sync, as its own sends tell, in memory only: a restart forgets them. TAK
 * keeps listing a phone that unsubscribed, so no read of TAK says a feed was left. Its change notices reach only phones
 * live in the feed, so a send that no notice confirmed in time, while online, marks the feed ([unconfirmed]), and any
 * notice from it clears the mark ([noticed]). A quiet feed proves nothing. A mark only changes the words on a mark's
 * card and on a request's Sent row, and keeps a feed that is mine by its contact alone out of history reads; Edit, Undo
 * and every send stay open.
 * At most [MAX] feeds are marked, the oldest dropped first. Map thread only: notices and sends both arrive there.
 */
class FeedReach(
    /** Whether a TAK server that holds a feed is connected ([Feed.serverUp]). */
    private val serverUp: (Feed) -> Boolean,
) {
    private val marked = LinkedHashSet<Feed>() // the one marked longest ago first

    /**
     * A send to [feed] was not confirmed by TAK's change notice in time, though a TAK server was connected: the feed's
     * own. With another server up and the feed's down, the send never could be, and the feed is not marked.
     */
    fun unconfirmed(feed: Feed) {
        if (!serverUp(feed)) return
        marked.remove(feed)
        marked.add(feed)
        if (marked.size > MAX) marked.remove(marked.first())
    }

    /** TAK's change notice from the server [server] (ATAK's `host:port:proto`) named the feed [name]: this device is live in it. */
    fun noticed(
        server: String,
        name: String,
    ) {
        marked.removeAll { it.matches(server, name) }
    }

    /** Of Data Sync's [writable] feeds now, those marked: a feed that is not writable any more is none. */
    fun left(writable: Collection<Feed>): Set<Feed> = writable.filterTo(HashSet()) { it in marked }

    private companion object {
        const val MAX = 64
    }
}
