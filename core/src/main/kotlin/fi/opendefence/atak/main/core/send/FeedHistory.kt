package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.isCotType
import fi.opendefence.atak.main.core.item.isUid

/**
 * TAK Server's change times, `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`, which it writes in UTC. Strict: exactly that form in ASCII
 * digits (never `Character.isDigit`, which takes other scripts' digits), years 2000 to 2099, real dates, no 24:00 and no
 * leap second. No java.time, which minSdk 21 lacks.
 */
object ServerTime {
    private val FORM = Regex("(20[0-9]{2})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2}):([0-9]{2})\\.([0-9]{3})Z")
    private const val DAYS_TO_1970 = 719_468L // from 0000-03-01, in the count below

    /** The time [text] gives, in epoch milliseconds, or null unless it has exactly TAK's form. */
    fun parse(text: String?): Long? {
        val f =
            text
                ?.let(FORM::matchEntire)
                ?.groupValues
                ?.drop(1)
                ?.map(String::toInt) ?: return null
        val (year, month, day) = f
        // Every fourth year from 2000 to 2099 is a leap year.
        val days =
            when (month) {
                2 -> if (year % 4 == 0) 29 else 28
                4, 6, 9, 11 -> 30
                else -> 31
            }
        if (month !in 1..12 || day !in 1..days || f[3] > 23 || f[4] > 59 || f[5] > 59) return null
        // Days since 1970-01-01 by the days-from-civil count: a year starts in March, so a leap day is its last.
        val y = if (month <= 2) year - 1 else year
        val epochDay = 365L * y + y / 4 - y / 100 + y / 400 + (153 * ((month + 9) % 12) + 2) / 5 + day - 1 - DAYS_TO_1970
        return ((epochDay * 24 + f[3]) * 60 + f[4]) * 60_000L + f[5] * 1_000L + f[6]
    }
}

/**
 * One row of a feed's change history as `:app` read it: each field null when it is missing or not a string; of the
 * details only their `type`, `callsign` and `location` ([lat], [lon], null unless numbers); and whether a file changed
 * ([resource]). Nothing else is read: never the title, log entry, file fields or timestamps.
 */
data class ChangeFacts(
    val type: String?,
    val contentUid: String?,
    val creatorUid: String?,
    val missionName: String?,
    val missionGuid: String?,
    val serverTime: String?,
    val detailsType: String? = null,
    val detailsCallsign: String? = null,
    val resource: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
)

/**
 * One item row of a feed's history: the [change], the server's time of it, epoch milliseconds, and [where] the item
 * was as the server kept it with that change, for "Show where". Memory only: [toString] holds no uid, name or position.
 */
data class HistoryRow(
    val change: ContentChange,
    val serverTime: Long,
    val where: Point? = null,
) {
    /** The dedupe key: one change, whatever its details said at each read. */
    val key: List<Any?> get() = listOf(change.kind, change.uid, change.creator, serverTime)

    override fun toString(): String = "HistoryRow(${change.kind}, $serverTime)"
}

/**
 * One read of a feed's history: its item [rows], newest first; the server times of its [files]' changes, newest
 * first, nothing of a file read; and what it left out: rows naming another feed ([foreign], for the AUDIT line), every
 * other row [skipped] (other change types, malformed ids or times, times out of range), and the rows [notRead] past
 * [FeedHistory.MAX_ROWS]. Never logged whole: [toString] holds counts only.
 */
data class HistoryPage(
    val rows: List<HistoryRow>,
    val files: List<Long>,
    val foreign: Int,
    val skipped: Int,
    val notRead: Int,
) {
    override fun toString(): String =
        "HistoryPage(${rows.size} rows, ${files.size} files, $foreign foreign, $skipped skipped, $notRead not read)"
}

/**
 * A feed's change history, checked row by row: ids refuse a whole row, display text only itself. Every value is
 * the writer's word: the creator uid is whoever made that change, as declared, never the item's author.
 */
object FeedHistory {
    /** The largest answer read: about 2,500 rows. */
    const val MAX_ANSWER = 1024 * 1024

    /** The rows read of one answer, the newest: TAK sends the newest first. */
    const val MAX_ROWS = 500

    /** The most seconds back a read asks for: 7 days. TAK reads 0 or less as the whole history. */
    const val MAX_SECAGO = 604_800L
    private const val AHEAD_MS = 60 * 60_000L
    private const val BEHIND_MS = MAX_SECAGO * 1_000 + AHEAD_MS // the longest read and an hour
    private const val MAX_TEXT = 64

    /**
     * The page that [facts], the first rows of [total], give for [feed] at [now], epoch milliseconds. A row adds or
     * removes an item by its uid, or a file, with no uid, whose time goes in [HistoryPage.files]. A malformed item or
     * creator uid or time, another change type, a row naming both an item and a file, a time more than an hour ahead of
     * [now] or more than [MAX_SECAGO] and an hour before it, or a removal with no details, which anyone in the feed's
     * groups can write for any uid, skips the row; a row naming another feed's guid or name is [HistoryPage.foreign]. A
     * details type, callsign or location that fails its check is left out, and the row stays. A row whose
     * [HistoryRow.key] came before is dropped.
     */
    fun page(
        feed: ListedFeed,
        facts: List<ChangeFacts>,
        total: Int,
        now: Long,
    ): HistoryPage {
        val read = facts.take(MAX_ROWS)
        val files = ArrayList<Long>()
        var foreign = 0
        var skipped = 0
        val rows = ArrayList<HistoryRow>()
        for (f in read) {
            val kind = ContentKind.entries.firstOrNull { it.wire == f.type }
            val uid = f.contentUid
            val time = ServerTime.parse(f.serverTime)
            val itemOrFile = if (uid == null) f.resource else isUid(uid) && !f.resource
            when {
                kind == null || time == null || !itemOrFile || f.creatorUid?.let(::isUid) == false -> {
                    skipped++
                }

                f.missionGuid != feed.guid || f.missionName != feed.name -> {
                    foreign++
                }

                time > now + AHEAD_MS || time < now - BEHIND_MS -> {
                    skipped++
                }

                uid == null -> {
                    files.add(time)
                }

                // A real removal carries the item's details from TAK's archive; anyone can write one for a uid TAK never kept.
                kind == ContentKind.REMOVED && f.detailsType == null && f.detailsCallsign == null -> {
                    skipped++
                }

                else -> {
                    val type = f.detailsType?.takeIf(::isCotType)
                    val where = if (f.lat == null || f.lon == null) null else Point(f.lat, f.lon).takeIf { it.valid }
                    rows.add(
                        HistoryRow(ContentChange(kind, uid, f.creatorUid, type, NetText.shown(f.detailsCallsign, MAX_TEXT)), time, where),
                    )
                }
            }
        }
        val kept = rows.distinctBy { it.key }.sortedByDescending { it.serverTime }
        return HistoryPage(kept, files.sortedDescending(), foreign, skipped, maxOf(0, total - read.size))
    }
}
