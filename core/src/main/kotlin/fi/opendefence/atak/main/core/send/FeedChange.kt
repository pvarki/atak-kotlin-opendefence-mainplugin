package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.isCotType
import fi.opendefence.atak.main.core.item.isThisDevice
import fi.opendefence.atak.main.core.item.isUid

/**
 * An XML element as `:app` copies it from ATAK's CotDetail, so `:core` never parses XML: its name, attributes, text and
 * child elements.
 */
data class Element(
    val name: String,
    val attributes: Map<String, String> = emptyMap(),
    val text: String? = null,
    val children: List<Element> = emptyList(),
)

/** What happened to an item in a feed. */
enum class ContentKind(
    internal val wire: String,
) {
    ADDED("ADD_CONTENT"),
    REMOVED("REMOVE_CONTENT"),
}

/**
 * One item's change in a feed: the item's [uid], the device uid that made the change, if given, and the item's CoT
 * [type] and [callsign] as the server saw them, each null when absent or when it failed its check. All of it is the
 * sender's word.
 */
data class ContentChange(
    val kind: ContentKind,
    val uid: String,
    val creator: String?,
    val type: String?,
    val callsign: String?,
)

/**
 * Whether the device [self] made this change, as its creator says. False when [self] is unknown or not a uid, and when
 * the creator is not given: such a change is never taken as mine.
 */
fun ContentChange.madeBy(self: String?): Boolean = isThisDevice(creator, self)

/**
 * TAK Server's feed change notice, a `t-x-m-c` CoT, as ODMain reads it: the feed's name, who made the change, and each
 * item's change. A hint only: it labels Inbox rows, confirms my own sends, and makes a feed on the open feed list one
 * of my feeds for a day, read early (`MyFeeds.noticed`), so that feed's own items may then alert as my feeds' do. It
 * never alerts by itself, and never grants trust or editing, creates, moves or deletes anything. It counts as forgeable
 * by any member of the feed's groups.
 */
data class FeedChange(
    val feed: String,
    val author: String?,
    val changes: List<ContentChange>,
)

/**
 * Reads `t-x-m-c` strictly, with an allow-list: `<mission type='CHANGE' tool='public' name=…>` holding one
 * `<MissionChanges>` of 1 to [MAX_CHANGES] `<MissionChange>` elements, each an `ADD_CONTENT` or `REMOVE_CONTENT` of a
 * map item's uid or of a file, which is skipped and never read. Unknown attributes and elements are ignored
 * and never copied; a known one malformed, missing or given twice gives null for the whole notice, as does a change
 * naming both a file and an item, or more than [MAX_CHILDREN] elements on a level it reads. The exception is an item's
 * `type` and `callsign`, which only label a row: one that fails its check is left out and the notice is kept, as the
 * history read keeps its row. It never throws. Fixtures are in `contract/feed-change/`.
 */
object FeedChanges {
    /** The CoT type of a feed content change; `:app` returns at once on any other, before it copies anything. */
    const val TYPE = "t-x-m-c"
    const val MAX_CHANGES = 50

    /** The most child elements read on any level: a flood is refused before it is walked. */
    const val MAX_CHILDREN = 64
    private const val MAX_VALUE = 64
    private const val UID = "contentUid"
    private const val FILE = "contentResource"
    private val FIELDS = listOf("type", UID, "creatorUid", "missionName", "details", FILE)

    /** The notice in [detail], the event's `<detail>`, or null unless it is exactly a feed content change. */
    fun parse(detail: Element): FeedChange? {
        if (detail.children.size > MAX_CHILDREN) return null
        val mission = detail.children.singleOrNull { it.name == "mission" } ?: return null
        val a = mission.attributes
        if (a["type"] != "CHANGE" || a["tool"] != "public" || mission.children.size > MAX_CHILDREN) return null
        val feed = a["name"]?.takeIf(Feed::isName) ?: return null
        val author = a["authorUid"]?.let { it.takeIf(::isUid) ?: return null }
        val list = mission.children.singleOrNull { it.name == "MissionChanges" } ?: return null
        if (list.children.size > MAX_CHILDREN) return null
        val changes = list.children.filter { it.name == "MissionChange" }
        if (changes.size !in 1..MAX_CHANGES || changes.any { it.children.size > MAX_CHILDREN }) return null
        val items = ArrayList<ContentChange>()
        for (change in changes) {
            val known = change.children.filter { it.name in FIELDS }.groupBy { it.name }
            if (known.values.any { it.size > 1 }) return null
            val kind = kind(known, feed) ?: return null
            // A file's change, checked as an item's is, is skipped, never read.
            when {
                FILE !in known -> items.add(item(kind, known) ?: return null)
                UID in known -> return null // a file and an item in one change
            }
        }
        return FeedChange(feed, author, items)
    }

    // The kind of a change in [feed], of its [known] fields, each given once, when its type, creator and feed check
    // out; else null.
    private fun kind(
        known: Map<String, List<Element>>,
        feed: String,
    ): ContentKind? {
        val creator = known["creatorUid"]?.single()
        if (creator != null && creator.text?.let(::isUid) != true) return null
        if (known["missionName"]?.single()?.let { it.text == feed } == false) return null
        return ContentKind.entries.firstOrNull { it.wire == known["type"]?.single()?.text }
    }

    // The [kind] change of a map item, of its [known] fields, or null.
    private fun item(
        kind: ContentKind,
        known: Map<String, List<Element>>,
    ): ContentChange? {
        val uid = known[UID]?.single()?.text?.takeIf(::isUid) ?: return null
        val details = known["details"]?.single()?.attributes.orEmpty()
        // Display fields nothing here depends on: one that fails its check is left out, the notice stays.
        val type = details["type"]?.takeIf(::isCotType)
        val callsign = details["callsign"]?.takeIf { ConfigText.isText(it, MAX_VALUE) }
        return ContentChange(kind, uid, known["creatorUid"]?.single()?.text, type, callsign)
    }
}

/**
 * At most [max] notices a second, read in monotonic milliseconds: the rest are dropped unread, so a flood never costs
 * more than that. Not thread-safe.
 */
class NoticeGate(
    private val max: Int = MAX,
) {
    private var start: Long? = null
    private var count = 0

    fun allow(now: Long): Boolean {
        val begun = start
        if (begun == null || now - begun !in 0 until SECOND_MS) {
            start = now
            count = 0
        }
        return ++count <= max
    }

    companion object {
        const val MAX = 50
        private const val SECOND_MS = 1_000L
    }
}
