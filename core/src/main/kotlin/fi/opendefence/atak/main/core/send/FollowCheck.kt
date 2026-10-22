package fi.opendefence.atak.main.core.send

/** Where this phone stands with a feed it is to follow, from what it already reads. */
enum class Following {
    /** Data Sync lists it among the feeds this user writes, or TAK says this device subscribes to it. */
    SUBSCRIBED,

    /** On the server's open feed list, and TAK said this device does not subscribe to it. */
    NOT_SUBSCRIBED,

    /**
     * Not on the open feed list, which says only an invitation lets a user in ([FeedAccess.INVITE_ONLY]), and Data Sync
     * does not list it.
     */
    INVITE_ONLY,

    /**
     * Not known yet: no feed list read, one that may hold it ([FeedAccess.UNKNOWN]), or no subscription check yet. Never
     * counted.
     */
    UNKNOWN,
}

/** One of my unit's feeds and where this phone stands with it. Never logged: [toString] holds no name. */
data class FollowRow(
    val feed: FollowedFeed,
    val state: Following,
) {
    override fun toString(): String = "FollowRow($state)"
}

/** What the Inbox line on my unit's feeds says. */
enum class FeedsNudge {
    /** Data Sync is not loaded, so no feed reaches this phone. */
    DATA_SYNC_OFF,

    /** Some of my unit's feeds are not subscribed: [FollowCheck.missing] of them. */
    NOT_SUBSCRIBED,
}

/**
 * My unit's [feeds] checked against what this phone already reads, with no read of its own: the last good open feed
 * list ([directory]), Data Sync's [writable] feeds, whether it is [dataSync] loaded, and TAK's last answer, by
 * guid, on whether this device subscribes to a listed feed ([subscribed]). Names compare exactly, as the list and
 * Data Sync spell them. A feed this user only reads counts through TAK's answer alone, which stays "subscribed" after a leave in
 * Data Sync: the check can miss a feed, and never calls one missing that this device is in. Counts only in [toString].
 */
class FollowCheck(
    feeds: List<FollowedFeed>,
    directory: FeedDirectory?,
    writable: Collection<Feed>,
    /** Whether Data Sync is loaded on this phone: off, no feed reaches it, and the sheet says what to do. */
    val dataSync: Boolean,
    subscribed: Map<String, Boolean>,
) {
    /** Each feed, in my unit's order, with where this phone stands with it. */
    val rows: List<FollowRow> = feeds.map { FollowRow(it, state(it.name, directory, writable, subscribed)) }

    /** How many feeds are [Following.NOT_SUBSCRIBED]. */
    val missing: Int = rows.count { it.state == Following.NOT_SUBSCRIBED }

    /**
     * The Inbox line, once a feed list was read and only for a unit with feeds: Data Sync off, else the feeds not
     * subscribed, if any. An invitation-only feed or one not known yet is no reason for it.
     */
    val nudge: FeedsNudge? =
        when {
            rows.isEmpty() || directory == null -> null
            !dataSync -> FeedsNudge.DATA_SYNC_OFF
            missing > 0 -> FeedsNudge.NOT_SUBSCRIBED
            else -> null
        }

    override fun toString(): String {
        val counts = Following.entries.joinToString(", ") { s -> "${rows.count { it.state == s }} ${s.name.lowercase()}" }
        return "FollowCheck(${rows.size} feeds: $counts; $nudge)"
    }

    private companion object {
        // A feed not listed but which the list may hold is not invitation-only for that ([FeedDirectory.access]).
        fun state(
            name: String,
            directory: FeedDirectory?,
            writable: Collection<Feed>,
            subscribed: Map<String, Boolean>,
        ): Following {
            val listed = directory?.feeds?.firstOrNull { it.name == name }
            val writes = writable.any { if (directory == null) it.name == name else it.matches(directory.server, name) }
            val answer = listed?.let { subscribed[it.guid] }
            return when {
                writes || answer == true -> Following.SUBSCRIBED
                directory == null -> Following.UNKNOWN
                listed == null -> if (directory.access(name) == FeedAccess.INVITE_ONLY) Following.INVITE_ONLY else Following.UNKNOWN
                answer == false -> Following.NOT_SUBSCRIBED
                else -> Following.UNKNOWN
            }
        }
    }
}
