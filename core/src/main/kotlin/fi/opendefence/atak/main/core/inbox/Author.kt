package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.isUid

/**
 * What `:app` knows of who wrote an item. Every value but [mine] is the sender's word, a hint and never proof: uids
 * raw, and [contacts], ATAK's contact names for them by uid, unchecked, with this device's own callsign under its uid.
 */
data class AuthorFacts(
    /** A point; else a line, an area or a route. */
    val point: Boolean,
    /** Its uid is in MyMarks or OwnSends: never taken from [parentUid], which any sender can set. */
    val mine: Boolean = false,
    /** It came through a feed: a notice's feed tag, or Data Sync's catch-up. */
    val fromFeed: Boolean = false,
    /** `__odmain o`, the owner: who drew it and keeps it. */
    val owner: String? = null,
    /** ATAK's `parent_uid` and `parent_callsign`: a feed point's last publisher, as Data Sync rewrites them. */
    val parentUid: String? = null,
    val parentCallsign: String? = null,
    /** The creator uid of the earliest add to its feed that TAK Server's history (T3) knows. */
    val firstAdder: String? = null,
    /** The creator uid of its latest change, as the latest notice names it. */
    val lastChanger: String? = null,
    val contacts: Map<String, String> = emptyMap(),
)

/** Someone the Inbox names: [name], which NetText lets show, or null for "unknown". Never a uid. */
data class Who(
    val name: String?,
)

/**
 * Who wrote an item, as the Inbox's rows and card say it: [how], and [by] after "by" or "published by". The card adds
 * [sentBy] when the owner is not who sent it, [changedBy] when a feed point's latest change is not its first adder's,
 * and [addedBy] when someone else first added it to its feed.
 */
data class Author(
    val how: How,
    val by: Who? = null,
    val sentBy: Who? = null,
    val changedBy: Who? = null,
    val addedBy: Who? = null,
) {
    enum class How { YOU, BY, PUBLISHED_BY, NONE }

    /** Who it is by, as a map label names it: a plain [by]'s name, never "you" or its last publisher; null if unknown. */
    val byName: String? get() = by?.name?.takeIf { how == How.BY }

    companion object {
        /** The longest contact name or callsign shown; a longer one is refused. */
        const val MAX_NAME = 64

        /**
         * The author by the first rule that holds (FEEDS-SEND-TO.md screen 14): mine is "you"; then the owner; then a line, an area
         * or a route, or a point not from a feed, by its parent; a feed point by its first adder, else "published by"
         * its parent, whom Data Sync rewrites at every publish; else no "by". A device is named by its contact, else by
         * `parent_callsign` when it is the parent, else "unknown". A uid [isUid] refuses counts as none. Then who first
         * added it to its feed ([adder]), unless that is who it is by or who sent it, names compared whole.
         */
        fun of(f: AuthorFacts): Author {
            val author = resolve(f)
            val adder = adder(f)?.takeIf { it != author.by?.name && it != author.sentBy?.name } ?: return author
            return author.copy(addedBy = Who(adder))
        }

        // [of]'s author, by the first rule that holds.
        private fun resolve(f: AuthorFacts): Author {
            if (f.mine) return Author(How.YOU)
            val parent = f.parentUid?.takeIf(::isUid)
            val owner = NetText.shown(f.owner, ConfigText.MAX_LABEL)
            if (owner != null) return Author(How.BY, Who(owner), sentBy = sender(f)?.takeIf { it != owner }?.let(::Who))
            val first = f.firstAdder?.takeIf(::isUid)
            val feedPoint = f.point && f.fromFeed
            return when {
                feedPoint && first != null -> {
                    val latest = f.lastChanger?.takeIf(::isUid) ?: parent
                    Author(How.BY, named(f, first), changedBy = latest?.takeIf { it != first }?.let { named(f, it) })
                }

                parent == null -> {
                    Author(How.NONE)
                }

                feedPoint -> {
                    Author(How.PUBLISHED_BY, named(f, parent))
                }

                else -> {
                    Author(How.BY, named(f, parent))
                }
            }
        }

        /** Who sent this copy: its parent, named as [of] names it; null when it is mine or the name is unknown. */
        fun sender(f: AuthorFacts): String? = f.parentUid?.takeIf { !f.mine && isUid(it) }?.let { named(f, it).name }

        /** Who first added a feed item to its feed: its first adder, named as [of] names it; null when mine or unknown. */
        fun adder(f: AuthorFacts): String? = f.firstAdder?.takeIf { !f.mine && f.fromFeed && isUid(it) }?.let { named(f, it).name }

        private fun named(
            f: AuthorFacts,
            uid: String,
        ) = Who(NetText.shown(f.contacts[uid], MAX_NAME) ?: NetText.shown(f.parentCallsign?.takeIf { uid == f.parentUid }, MAX_NAME))
    }
}
