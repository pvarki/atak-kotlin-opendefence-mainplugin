package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText

/**
 * Feed names as the Inbox shows them, by [NetText.isFeedName] against the admin's feeds, [admin], and Data Sync's
 * writable ones, [writable]. Those are re-read at most every [KNOWN_MS]: a display filter, which never decides write
 * access, and Data Sync's list walks every contact. A refused name is not shown: its items still list, from a feed
 * with no name, and raise no feed alert. Each refused name is AUDIT-counted once through [audit], without the name,
 * up to [MAX_REFUSED]. Map thread only.
 */
class FeedNames(
    private val admin: () -> Collection<String>,
    private val writable: () -> Collection<String>,
    private val audit: (String) -> Unit,
) {
    private var known: Set<String> = emptySet()
    private var knownAt: Long? = null

    // The names refused so far, only to count each once; memory only, never logged.
    private val refused = HashSet<String>()

    /** [name] when NetText lets it show at [now], elapsed time in ms; else null. */
    fun shown(
        name: String?,
        now: Long,
    ): String? {
        if (name == null) return null
        if (NetText.isFeedName(name, known(now))) return name
        if (refused.size < MAX_REFUSED && refused.add(name)) {
            val count = if (refused.size == MAX_REFUSED) "at least $MAX_REFUSED" else "${refused.size}"
            audit("inbox refused $count feed names so far")
        }
        return null
    }

    private fun known(now: Long): Set<String> {
        val at = knownAt
        if (at != null && now >= at && now - at < KNOWN_MS) return known
        known = NetText.knownFeeds(admin(), writable())
        knownAt = now
        return known
    }

    companion object {
        const val KNOWN_MS = 5_000L
        const val MAX_REFUSED = 64
    }
}
