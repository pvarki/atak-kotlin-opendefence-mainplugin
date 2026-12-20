package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.isUid

/** What a parse of local text gave: the [value], and how many lines it [skipped] as malformed or over the cap. */
data class Parsed<T>(
    val value: T,
    val skipped: Int,
)

/**
 * The marks the user has read since they last changed materially ([FeedInbox.material]), each with the minute of the
 * report read, the newest kept: read stays read across a restart, whatever a copy's time. Kept in a local preference
 * as [format] writes it; never sent anywhere.
 */
class ReadSet(
    cap: Int = MAX,
) {
    private val minutes = Minutes(cap)

    val size: Int get() = minutes.size

    /** Whether the report of [uid] has been read since it last changed materially. */
    operator fun contains(uid: String): Boolean = minutes[uid] != null

    fun add(
        uid: String,
        observedAt: Long,
    ) = minutes.put(uid, minute(observedAt))

    /** The report of [uid] changed materially: unread again. */
    fun forget(uid: String) = minutes.remove(uid)

    fun format(): String = minutes.format()

    companion object {
        const val MAX = 300

        fun parse(text: String?): Parsed<ReadSet> = ReadSet().let { Parsed(it, it.minutes.read(text)) }
    }
}

/**
 * The uids this device sent, each with the minute it sent them: what makes a mark mine. Kept in a local preference as
 * [format] writes it.
 */
class SentSet(
    cap: Int = MAX,
) {
    private val minutes = Minutes(cap)

    val size: Int get() = minutes.size

    operator fun contains(uid: String): Boolean = minutes[uid] != null

    /** Notes [uid] as sent at [now], epoch milliseconds. */
    fun add(
        uid: String,
        now: Long,
    ) = minutes.put(uid, minute(now))

    fun format(): String = minutes.format()

    companion object {
        const val MAX = 200

        fun parse(text: String?): Parsed<SentSet> = SentSet().let { Parsed(it, it.minutes.read(text)) }
    }
}

/**
 * The uids of new items ATAK added here that name this device their author and no import followed: made here, each with
 * the minute it was noted. Kept apart from [SentSet] and small: any sender can write that name, so a uid leaves it when
 * a copy from the network of it comes ([OwnSends.imported]). Kept in a local preference as [format] writes it.
 */
class MadeSet(
    cap: Int = MAX,
) {
    private val minutes = Minutes(cap)

    val size: Int get() = minutes.size

    operator fun contains(uid: String): Boolean = minutes[uid] != null

    /** Notes [uid] as made here at [now], epoch milliseconds. */
    fun add(
        uid: String,
        now: Long,
    ) = minutes.put(uid, minute(now))

    /** [uid] was no item made here after all. Whether it was noted. */
    fun remove(uid: String): Boolean = (uid in this).also { minutes.remove(uid) }

    fun format(): String = minutes.format()

    companion object {
        const val MAX = 64

        fun parse(text: String?): Parsed<MadeSet> = MadeSet().let { Parsed(it, it.minutes.read(text)) }
    }
}

/**
 * The Received rows from a feed left unread, each with the minute of its last material change, for the TAK [server]:
 * read back at the start, so each comes back unread as ATAK puts its mark back. Kept in ATAK's private files as
 * [format] writes it, the server on the first line; never sent anywhere.
 */
class UnreadSet(
    val server: String,
    cap: Int = MAX,
) {
    private val minutes = Minutes(cap)

    val uids: Set<String> get() = HashSet(minutes.uids)

    /** When the row of [uid] last changed, epoch milliseconds to the minute, or null. */
    operator fun get(uid: String): Long? = minutes[uid]?.let { it * MINUTE_MS }

    fun add(
        uid: String,
        since: Long,
    ) = minutes.put(uid, minute(since))

    fun remove(uid: String) = minutes.remove(uid)

    fun format(): String = server + "\n" + minutes.format()

    companion object {
        const val MAX = FeedInbox.MAX_ROWS

        /**
         * [text] read back at [now] for the bound [server]: none when either is missing or the text is another
         * server's; entries over [SeenLog.KEEP_MS] old are dropped, bad lines skipped and counted.
         */
        fun parse(
            text: String?,
            server: String?,
            now: Long,
        ): Parsed<UnreadSet> {
            val none = Parsed(UnreadSet(server.orEmpty()), 0)
            if (server.isNullOrEmpty() || text == null) return none
            val newline = text.indexOf('\n')
            if (newline < 0 || text.substring(0, newline) != server) return none
            val set = UnreadSet(server)
            val skipped = set.minutes.read(text.substring(newline + 1))
            set.minutes.dropBefore(minute(now - SeenLog.KEEP_MS))
            return Parsed(set, skipped)
        }
    }
}

private const val MINUTE_MS = 60_000L

private fun minute(epochMs: Long): Long = Math.floorDiv(epochMs, MINUTE_MS)

/**
 * Uids with a minute each, as strict `uid|epochMinute` lines: the newest [cap] kept, in at most [MAX_TEXT] characters.
 * Text from a local preference is untrusted: a data package can fill it with anything.
 */
private class Minutes(
    private val cap: Int,
) {
    private val byUid = HashMap<String, Long>()

    val size: Int get() = byUid.size

    operator fun get(uid: String): Long? = byUid[uid]

    val uids: Set<String> get() = byUid.keys

    fun remove(uid: String) {
        byUid.remove(uid)
    }

    /** Drops the entries older than [minute]. */
    fun dropBefore(minute: Long) {
        byUid.values.removeAll { it < minute }
    }

    /** Keeps the later minute for a uid; a bad uid or a negative minute changes nothing. */
    fun put(
        uid: String,
        minute: Long,
    ) {
        if (!isUid(uid) || minute < 0) return
        byUid[uid] = maxOf(byUid[uid] ?: minute, minute)
        trim()
    }

    // Drops the oldest down to the cap, in one sort however many lines a data package stuffed in, and says how many.
    private fun trim(): Int {
        val over = byUid.size - cap
        if (over <= 0) return 0
        for (uid in byUid.entries
            .sortedWith(ORDER)
            .take(over)
            .map { it.key }) {
            byUid.remove(uid)
        }
        return over
    }

    /** Oldest first, the newest that fit in [MAX_TEXT]. */
    fun format(): String {
        val lines = byUid.entries.sortedWith(ORDER).map { "${it.key}|${it.value}" }
        var size = -1
        val fit = lines.asReversed().takeWhile { line -> (size + line.length + 1).also { size = it } <= MAX_TEXT }
        return fit.asReversed().joinToString("\n")
    }

    /** Adds what [text] holds and returns the lines skipped; text over [MAX_TEXT] is refused whole, as one. */
    fun read(text: String?): Int {
        if (text == null) return 0
        if (text.length > MAX_TEXT) return 1
        var skipped = 0
        for (line in text.split('\n')) {
            if (line.isEmpty()) continue
            val bar = line.indexOf('|')
            val uid = if (bar < 0) "" else line.substring(0, bar)
            val minute = if (bar < 0) "" else line.substring(bar + 1)
            if (!isUid(uid) || !MINUTE.matches(minute)) {
                skipped++
                continue
            }
            byUid[uid] = maxOf(byUid[uid] ?: 0L, minute.toLong())
        }
        return skipped + trim()
    }

    companion object {
        const val MAX_TEXT = 16 * 1024
        private val MINUTE = Regex("[0-9]{1,10}")
        private val ORDER = compareBy<Map.Entry<String, Long>>({ it.value }, { it.key })
    }
}
