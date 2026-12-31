package fi.opendefence.atak.main.core.inbox

/** The report or post [key] offers an alert of [level]. */
data class Raised(
    val key: String,
    val level: Level,
)

/**
 * What a batch of changes asks of `:app`: the alerts to offer the gate, in the order of the changes; how many of them
 * the bands raised, by band, in the bands' order, for the log (the bands that raised none left out); and the keys of
 * every row and picture the Inbox and Received hold now, for the event thread, in no order.
 */
data class Routed(
    val alerts: List<Raised>,
    val tally: Map<Band, Int>,
    val known: Set<String>,
)

/** Which alert, if any, each change raises. */
object AlertRouting {
    /**
     * Reads the copies in Received, among the keys of [changes] that are not [Change.IGNORED], of the stale reports [inbox]
     * holds ([Inbox.staleReports]), when the copy's observation was already stale by [lifetime] as it first reached this
     * phone ([FeedItem.arrivedAge]): one rule everywhere, a stale arrival never shows as new, though its Older row was
     * read before a later change. A mark that came fresh and went stale unread stays unread in Received, over a later
     * change and a restart too, though the Inbox's own rebuild cannot tell it from an arrival. Whether a row changed, for
     * `:app` to save the read state. Call it before [route], so no alert is offered for a row it read.
     */
    fun readStaleArrivals(
        inbox: Inbox,
        feeds: FeedInbox,
        changes: Map<String, Change>,
        lifetime: Long,
    ): Boolean {
        val stale = inbox.staleReports()
        if (stale.isEmpty()) return false
        val arrived =
            changes
                .filterValues { it != Change.IGNORED }
                .keys
                .filter { key -> key in stale && feeds[key]?.let { it.arrivedAge >= lifetime } == true }
        return feeds.markRead(arrived)
    }

    /**
     * [changes], as `:app` saw them, at [now], epoch milliseconds, with an observation's [lifetime]. Null when every one is
     * [Change.IGNORED]: nothing changed. Otherwise a change to the Inbox's rows ([feed] false) raises what [Inbox.alert]
     * says, and none that Data Sync [caughtUp] after offline time but a close enemy; a change to Received's ([feed]) raises
     * what [FeedInbox.alert] says, unless a band raised its own alert for the same change. The tally counts the bands'
     * alerts for reports only, never Received's.
     */
    fun route(
        inbox: Inbox,
        feeds: FeedInbox,
        changes: Map<String, Change>,
        feed: Boolean,
        caughtUp: Boolean,
        now: Long,
        lifetime: Long,
    ): Routed? {
        if (changes.values.all { it == Change.IGNORED }) return null
        val known = inbox.pictureKeys() + feeds.keys()
        val alerts = ArrayList<Raised>()
        val counts = HashMap<Band, Int>()
        for ((key, change) in changes) {
            val level = if (feed) feeds.alert(key, change, now, lifetime, inbox.alerted(key)) else inbox.alert(key, change, caughtUp)
            if (level == null) continue
            alerts.add(Raised(key, level))
            if (!feed) inbox.reports().firstOrNull { it.key == key }?.let { counts[it.band] = (counts[it.band] ?: 0) + 1 }
        }
        return Routed(alerts, Band.entries.filter { it in counts }.associateWith { counts.getValue(it) }, known)
    }
}
