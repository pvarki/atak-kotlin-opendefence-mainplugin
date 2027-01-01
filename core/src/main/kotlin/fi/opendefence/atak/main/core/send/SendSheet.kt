package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.item.NetText
import java.util.Locale

/** Why a row of Send to… is muted; a tap on it explains, and ODMain never swaps in another target. */
enum class Mute {
    /** The feed is not among Data Sync's subscribed, writable feeds: 'you're not in it'. */
    NOT_IN_IT,

    /** Data Sync is not loaded on this phone. */
    NO_DATA_SYNC,

    /** Two servers have a feed of that name, and nothing tells which. */
    TWO_FEEDS,

    /** Nobody holding the role is online. */
    NOBODY_ONLINE,

    /** No TAK server is connected: a role send reaches only phones online now. */
    OFFLINE,

    /** The mark is in a feed already: one place per mark (TAK's strict UID mode). */
    IN_A_FEED,

    /** No known contact holds a role Send to… offers. */
    NO_ROLE,
}

/** Where the usual row comes from: the admin's target for my unit, or the target used last for this identity. */
enum class UsualFrom {
    UNIT,
    LAST_USED,
}

/** One row of Send to…: its [target], the Data Sync [feed] a feed row sends to, its [label], and why it is muted. */
data class SheetRow(
    val target: Target,
    val feed: Feed? = null,
    val label: String = target.name,
    /** Phones online, for a role. */
    val online: Int? = null,
    val mute: Mute? = null,
)

/**
 * Send to…'s targets: the usual row with its [alternative], and for its selectors every feed (the admin's for my unit,
 * then the rest) and every role, the usual one too. Family plugins' rows come from the in-ATAK API's hand-off registry
 * (`contract/IN-ATAK.md`), not from here.
 */
data class SendSheet(
    val feeds: List<SheetRow>,
    val otherFeeds: List<SheetRow>,
    val roles: List<SheetRow>,
    val usual: SheetRow?,
    val from: UsualFrom?,
    /** The admin's second target for my unit, offered when the usual one is muted. */
    val alternative: SheetRow?,
    /** Feeds hidden as the Inbox hides them ([NetText.isFeedName]), lookalikes of the admin's among them; AUDIT-counted. */
    val hidden: Int,
    /** Whether Data Sync is loaded: without it, Feed › is muted and says so. */
    val dataSync: Boolean,
) {
    /** Why Feed › is muted: Data Sync is not loaded. */
    val feedMute: Mute? get() = Mute.NO_DATA_SYNC.takeUnless { dataSync }

    /** Why Role › is muted: nobody holds a role it offers. */
    val roleMute: Mute? get() = Mute.NO_ROLE.takeIf { roles.isEmpty() }

    /**
     * Whether a send to a feed can go from this sheet: some feed row is open. The usual and the alternative row are
     * among them when they name a feed, as they come from the same rows.
     */
    val feedOpen: Boolean get() = (feeds + otherFeeds).any { it.mute == null }

    companion object {
        /** The longest feed name shown. */
        const val MAX_LABEL = 32

        /**
         * The sheet for [marks]: [feeds] are Data Sync's writable feed contacts, null when Data Sync is not loaded;
         * [roles] the phones online per role held by a known contact; [mine] the admin's targets for my unit, in order;
         * [adminFeeds] every feed the setup names; [last] the target used last for the marks' identity; [online] whether
         * a TAK server is connected. A row is open when any of [marks] may go there. No [marks] is someone else's item,
         * [inAFeed] when TAK's notices or Data Sync's catch-up put it in one: then, one place per item, it goes nowhere.
         */
        fun of(
            marks: List<MyMark>,
            feeds: List<Feed>?,
            roles: Map<String, Int>,
            mine: List<Target>,
            adminFeeds: Set<String>,
            last: Used?,
            online: Boolean,
            inAFeed: Boolean = false,
        ): SendSheet {
            val (hidden, shown) = feeds.orEmpty().partition { !NetText.isFeedName(it.name, adminFeeds) }
            val context = Context(marks, inAFeed, shown, feeds != null, roles, online)
            val usual = mine.firstOrNull()?.let { Used(it) } ?: last
            val usualRow = usual?.let { context.row(it) }
            val adminNames = mine.filter { it.kind == TargetKind.FEED }.map { it.name }
            val feedRows = shown.map(context::feedRow)
            val (listed, others) =
                if (adminNames.isEmpty()) {
                    feedRows.sortedWith(A_TO_Z) to emptyList()
                } else {
                    feedRows.filter { it.target.name in adminNames }.sortedBy { adminNames.indexOf(it.target.name) } to
                        feedRows.filter { it.target.name !in adminNames }.sortedWith(A_TO_Z)
                }
            val roleRows = Roles.ATAK.filter { it in roles }.map { context.row(Used(Target(TargetKind.ROLE, it))) }
            val alternative = mine.getOrNull(1)?.takeIf { usualRow?.mute != null }?.let { context.row(Used(it)) }
            val from = if (mine.isNotEmpty()) UsualFrom.UNIT else UsualFrom.LAST_USED.takeIf { last != null }
            return SendSheet(listed, others, roleRows, usualRow, from, alternative, hidden.size, feeds != null)
        }

        private val A_TO_Z = compareBy<SheetRow>({ it.target.name.lowercase(Locale.ROOT) }, { it.label })
        private const val ELLIPSIS = "\u2026"
    }

    // What every row is measured against.
    private class Context(
        val marks: List<MyMark>,
        val inAFeed: Boolean,
        val feeds: List<Feed>,
        val dataSync: Boolean,
        val roles: Map<String, Int>,
        val online: Boolean,
    ) {
        // The names two servers share: their rows name the host.
        private val clashes = feeds.groupBy { it.name }.filterValues { it.size > 1 }.keys

        fun feedRow(feed: Feed): SheetRow {
            val name = if (feed.name.length > MAX_LABEL) feed.name.take(MAX_LABEL - 1) + ELLIPSIS else feed.name
            val label = if (feed.name in clashes) "$name, ${feed.host ?: feed.contactUid}" else name
            val mute = Mute.IN_A_FEED.takeIf { inAFeed || (marks.isNotEmpty() && marks.none { it.canSendTo(feed) }) }
            return SheetRow(Target(TargetKind.FEED, feed.name), feed, label, mute = mute)
        }

        fun row(used: Used): SheetRow {
            val target = used.target
            if (target.kind == TargetKind.ROLE) {
                val count = roles[target.name] ?: 0
                val mute =
                    when {
                        inAFeed || (marks.isNotEmpty() && marks.none { it.canSendToRoles }) -> Mute.IN_A_FEED
                        !online -> Mute.OFFLINE
                        count == 0 -> Mute.NOBODY_ONLINE
                        else -> null
                    }
                return SheetRow(target, online = count, mute = mute)
            }
            val named = feeds.filter { it.name == target.name }
            val feed = named.firstOrNull { it.contactUid == used.contactUid } ?: named.singleOrNull()
            return when {
                feed != null -> feedRow(feed)
                !dataSync -> SheetRow(target, mute = Mute.NO_DATA_SYNC)
                named.isEmpty() -> SheetRow(target, mute = Mute.NOT_IN_IT)
                else -> SheetRow(target, mute = Mute.TWO_FEEDS)
            }
        }
    }
}
