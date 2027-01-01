package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.item.NetText

/** How a feed read went: a feed's history, the open feed list or a feed's subscribers. */
enum class ReadOutcome {
    /** A 200 whose body `:core` read. */
    OK,

    /** No server to ask: none, several or another one bound, or not the one whose list gave the feed. */
    NO_SERVER,

    /** No answer: an I/O error, the deadline, or no client for the server. */
    NO_ANSWER,

    /** The answer passed its cap and was aborted unread. */
    OVER_CAP,

    /** 401 or 403: TAK refused this user. */
    REFUSED,

    /** 404: no such feed, or none in the user's groups. */
    NOT_FOUND,

    /** 410: the feed was deleted. */
    GONE,

    /** A 200 with no body, which TAK sends when its controller failed, or with one not as expected: never "none". */
    MALFORMED,

    /** Any other status. */
    FAILED,
    ;

    /** A round of reads stops here: nothing to ask, or the server did not answer. */
    val stopsRound: Boolean get() = this == NO_SERVER || this == NO_ANSWER

    /** TAK no longer has the feed: no such feed, or deleted. */
    val feedGone: Boolean get() = this == NOT_FOUND || this == GONE

    companion object {
        /** What TAK's [status] says before its [body] is read: below 0 is an answer past its cap, a 200 is OK with a body. */
        fun of(
            status: Int,
            body: ByteArray?,
        ): ReadOutcome =
            when {
                status < 0 -> OVER_CAP
                status == 200 -> if (body == null || body.isEmpty()) MALFORMED else OK
                status == 401 || status == 403 -> REFUSED
                status == 404 -> NOT_FOUND
                status == 410 -> GONE
                else -> FAILED
            }
    }
}

/** A feed read's [outcome] and, when it is [ReadOutcome.OK], what `:core` made of the answer. */
data class FeedRead<out T>(
    val outcome: ReadOutcome,
    val value: T? = null,
)

/**
 * A feed that TAK's open feed list gave on the TAK [server], ATAK's `host:port:proto`: its [name]; its [guid], a
 * canonical lowercase UUID, 36 characters of `[0-9a-f-]` that go into a request path as they are; and whether its
 * default role lets a subscriber only read it ([readOnly]). Only [FeedDirectory] makes one, so a feed read names a guid
 * that the bound server listed, never one from a notice or a setting. Never logged: [toString] holds no name or guid.
 */
class ListedFeed internal constructor(
    val server: String,
    val name: String,
    val guid: String,
    val readOnly: Boolean = false,
) {
    override fun toString(): String = "ListedFeed"

    companion object {
        /** A guid's length. */
        const val GUID_LENGTH = 36
        private val GUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        /** Whether [text] is a guid as a listed feed's is: a canonical lowercase UUID. */
        fun isGuid(text: String): Boolean = GUID.matches(text)
    }
}

/**
 * One entry of TAK's feed list as `:app` read it: each field null when it is missing or not of its JSON type;
 * [defaultRole] is the `type` of its `defaultRole` object.
 */
data class FeedFacts(
    val name: String?,
    val guid: String?,
    val tool: String?,
    val passwordProtected: Boolean?,
    val defaultRole: String? = null,
)

/** What the open feed list says of a feed by its name, for the admin's feeds to follow and each phone's check of them. */
enum class FeedAccess {
    /** Listed: any user in its groups may subscribe to it, and send to it. */
    OPEN,

    /** Listed, and its default role only reads: any user in its groups may subscribe to it, and not send to it. */
    READ_ONLY,

    /** Not listed, on a list read whole with no entry refused and no lookalike: only an invitation lets a user in. */
    INVITE_ONLY,

    /** Not listed, on a list not read whole, with an entry refused or with a lookalike of it: it may be there. */
    UNKNOWN,
}

/**
 * The open feeds TAK's list gave for the TAK [server]: [feeds], each checked, in TAK's order; how many entries were
 * [refused]; and how many were [notRead], past [MAX_READ]. Memory only.
 */
class FeedDirectory private constructor(
    val server: String,
    val feeds: List<ListedFeed>,
    val refused: Int,
    val notRead: Int,
) {
    /**
     * My feeds: those this device subscribes to ([subscribed] guids), that the admin's [setup] names,
     * that Data Sync lists as [writable] for this server, or that a change notice from this server named in the last
     * 24 h ([noticed]). Only mine are read, listed as chips, alerted and counted. An admin reads every feed, and that
     * does not make it mine.
     */
    fun mine(
        subscribed: Set<String>,
        setup: Collection<String>,
        writable: Collection<Feed>,
        noticed: Set<String>,
    ): List<ListedFeed> =
        feeds.filter { f ->
            f.guid in subscribed ||
                f.name in noticed ||
                writable.any { it.matches(f.server, f.name) } ||
                setup.any { it.equals(f.name, ignoreCase = true) }
        }

    /** What this list says of the feed [name], which compares exactly ([FeedAccess]). */
    fun access(name: String): FeedAccess {
        val listed = feeds.firstOrNull { it.name == name }
        val fold = NetText.fold(name)
        return when {
            listed != null -> if (listed.readOnly) FeedAccess.READ_ONLY else FeedAccess.OPEN
            notRead > 0 || refused > 0 || feeds.any { NetText.fold(it.name) == fold } -> FeedAccess.UNKNOWN
            else -> FeedAccess.INVITE_ONLY
        }
    }

    companion object {
        /** The largest list read: TAK sends each feed's items too, about 150 bytes each. */
        const val MAX_ANSWER = 2 * 1024 * 1024

        /** The most entries read; the rest are counted in [notRead]. */
        const val MAX_READ = 256
        private const val PUBLIC = "public"
        private const val READ_ONLY = "MISSION_READONLY_SUBSCRIBER"

        /**
         * The feeds of [facts], the first entries of a list of [total], that pass every check: the guid a canonical
         * lowercase UUID; the name one [NetText.isFeedName] lets show, no lookalike of a [known] feed; `tool` exactly
         * `public`; `passwordProtected` exactly false. A guid, or a name that folds like another's, given twice drops
         * every copy, so an ambiguous name never maps to a guid. Read-only only with the default role exactly TAK's
         * `MISSION_READONLY_SUBSCRIBER`. Only from TAK's answer: in `:app`, a prek hook keeps every file but
         * TakServerCalls and FeedAnswers from it.
         */
        fun of(
            server: String,
            facts: List<FeedFacts>,
            total: Int,
            known: Set<String>,
        ): FeedDirectory {
            val read = facts.take(MAX_READ)
            val valid =
                read.mapNotNull { f ->
                    val name = f.name?.takeIf { NetText.isFeedName(it, known) }
                    val guid = f.guid?.takeIf(ListedFeed::isGuid)
                    if (name == null || guid == null || f.tool != PUBLIC ||
                        f.passwordProtected != false
                    ) {
                        null
                    } else {
                        ListedFeed(server, name, guid, f.defaultRole == READ_ONLY)
                    }
                }
            val guids = valid.groupBy { it.guid }
            val names = valid.groupBy { NetText.fold(it.name) }
            val feeds = valid.filter { guids[it.guid]?.size == 1 && names[NetText.fold(it.name)]?.size == 1 }
            return FeedDirectory(server, feeds, read.size - feeds.size, maxOf(0, total - read.size))
        }
    }
}

/** A feed's subscriber list, checked. */
object FeedSubscribers {
    /** The largest list read. */
    const val MAX_ANSWER = 256 * 1024

    /** The most subscribers read: more, and the answer is refused. */
    const val MAX = 4_096
    private const val MAX_UID = 128

    /**
     * Whether [self], this device's uid, is among [uids], the entries of a list of [total], compared exactly as TAK
     * compares; null when the list holds more than [MAX], or an entry that is not a string (null here) of at most 128
     * characters. The other uids are only compared: never kept, returned or logged.
     */
    fun has(
        uids: List<String?>,
        total: Int,
        self: String,
    ): Boolean? = if (total > MAX || uids.any { it == null || it.length > MAX_UID }) null else self in uids
}
