package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.handoff.Echoed
import fi.opendefence.atak.main.core.handoff.HandoffApi
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.parseSidc
import fi.opendefence.atak.main.core.symbol.toCanonical

/** What a post is. */
enum class PostKind(
    internal val wire: String,
) {
    /** It needs me: FOR YOU, and on the badge until its source clears it. */
    NEEDS("needs"),

    /** For my information: FOR YOU, never on the badge. */
    INFO("info"),

    /** A request I sent: SENT, unread once on each change of state. */
    SENT("sent"),
}

/**
 * How a source says its row looks: the word is the source's, the colour ODMain's own, from its fixed palette. A `v=1` source
 * sends only these four words, and a new word needs a new `v`. A tone is only for looks: it never changes the badge, the banner
 * or [Post.urgent].
 */
enum class Tone(
    internal val wire: String?,
) {
    /** The source gave none: the row looks as rows do. It has no word on the wire. */
    NONE(null),

    /** Needs action now. */
    URGENT("urgent"),

    /** Information is missing or stale. */
    MISSING("missing"),

    /** Something changed. */
    CHANGE("change"),

    /** The user handled it. */
    DONE("done"),
}

/**
 * A source in ODMain's compiled table: only these may post, and the Inbox shows ODMain's label for them, never theirs.
 * The table holds UAVOps, compiled in, and only a code change adds another.
 */
data class Source(
    val id: String,
    val label: String,
    val labelFi: String,
) {
    init {
        require(Offer.isProvider(id) && ConfigText.isLabel(label) && ConfigText.isLabel(labelFi)) { "not a source" }
    }
}

/**
 * A generic Inbox row from a family plugin or from ODMain's own requests: the source's own [title] and [line], an
 * icon, an optional mark to fly to, a state, and whether it needs me. ODMain holds no vocabulary of a source's: a tap
 * hands control back to it. A source's line is at most [InboxPost.MAX_LINE] characters, ODMain's own [InboxPost.MAX_OWN_LINE].
 */
data class Post(
    /** The source's id, in the grammar of a hand-off provider. */
    val source: String,
    val id: String,
    val kind: PostKind,
    val title: String,
    val line: String? = null,
    /** Where a request stands; a [PostKind.SENT] post always has one. */
    val state: RequestState? = null,
    /** Its icon: a 20-digit APP-6D code that ODMain draws, kept in version 10 whichever version the source gave. */
    val sidc: String? = null,
    /** The uid of a mark to fly to. */
    val target: String? = null,
    /** Interrupts when it needs me. */
    val urgent: Boolean = false,
    /** How long it lives unless its source clears it first. */
    val ttlMs: Long = InboxPost.TTL_MAX_MS,
    /** How the row looks, for looks alone: [Tone.NONE] when the source gave none. */
    val tone: Tone = Tone.NONE,
) {
    init {
        require(Offer.isProvider(source) && ConfigText.isId(id)) { "not a source and an id" }
        val most = if (source == InboxPost.ODMAIN) InboxPost.MAX_OWN_LINE else InboxPost.MAX_LINE
        require(NetText.isText(title, InboxPost.MAX_TITLE) && (line == null || NetText.isText(line, most))) {
            "not a title and a line"
        }
        require(kind != PostKind.SENT || state != null) { "a sent request has a state" }
        require(sidc == null || parseSidc(sidc) != null) { "not a code ODMain draws" }
        require(target == null || isUid(target)) { "not a uid" }
        require(ttlMs in 1..InboxPost.TTL_MAX_MS) { "lives up to a day" }
    }

    /** Names it among every source's posts, so two sources never collide. */
    val key: String get() = "$source:$id"
}

/** A source takes its post [id] out of the Inbox. */
data class PostClear(
    val source: String,
    val id: String,
)

/**
 * The Inbox post of `contract/in-atak/inbox-v1.md`, version 1 (fixtures in `contract/inbox/`), as a plain extras map.
 * [SOURCES] holds UAVOps, compiled in, so only a code change lets another plugin post; a receiver copies only [KEYS] or
 * [CLEAR_KEYS] with `getStringExtra`, so `:core` never sees an Intent. A missing or malformed field, an over-long value,
 * a title or line [NetText] refuses, or a source outside the compiled table drops the whole message with null; any
 * other key is ignored. The echoed `nonce` is the exception: decoding passes it on as it came, missing or wrong, for
 * [Inbox] to refuse as forged before any quota. It never throws.
 */
object InboxPost {
    const val VERSION = "1"
    const val MAX_TITLE = 32
    const val MAX_LINE = 48

    /**
     * The longest line of ODMain's own rows, which wrap: the longest sentence ODMain says of a request, in English or in
     * Finnish, with a feed name of [fi.opendefence.atak.main.core.send.Feed.MAX_NAME] characters, is 156. A source's post
     * keeps [MAX_LINE].
     */
    const val MAX_OWN_LINE = 160
    private const val MAX_VALUE = 64
    private const val TTL_MAX_S = 24 * 60 * 60L
    const val TTL_MAX_MS = TTL_MAX_S * 1_000

    val KEYS = setOf("v", "source", "id", "kind", "state", "title", "line", "sidc", "target", "urgent", "ttl", "tone", "nonce")
    val CLEAR_KEYS = setOf("v", "source", "id", "nonce")

    /** ODMain's own requests' source: never accepted from a post. */
    const val ODMAIN = "fi.opendefence.atak.main"

    /** UAVOps, the one source that may post. */
    const val UAVOPS = "fi.opendefence.atak.uavops"

    /** The sources that may post: UAVOps, compiled in, so only a code change adds another. */
    val SOURCES: Map<String, Source> = listOf(Source(UAVOPS, "Drones", "Lennokit")).associateBy { it.id }

    /** ODMain tells every plugin it is ready for posts: `v` only. */
    const val READY = HandoffApi.PREFIX + "INBOX_READY"

    /** A source posts a row. */
    const val POST = HandoffApi.PREFIX + "INBOX_POST"

    /** A source takes a row out. */
    const val CLEAR = HandoffApi.PREFIX + "INBOX_CLEAR"

    /** ODMain tells a source its row was tapped: `v`, `source` and `id`. */
    const val OPEN = HandoffApi.PREFIX + "INBOX_OPEN"

    private val TTL = Regex("[0-9]{1,9}")

    /** The extras of [READY]. */
    fun ready(): Map<String, String> = mapOf("v" to VERSION)

    /** The extras of [OPEN] for [post]'s source. */
    fun open(post: Post): Map<String, String> = mapOf("v" to VERSION, "source" to post.source, "id" to post.id)

    /** The label of [source] in ODMain's table, in Finnish if [finnish]; null for ODMain's own and for any id not in the table. */
    fun label(
        source: String,
        finnish: Boolean,
    ): String? = SOURCES[source]?.let { if (finnish) it.labelFi else it.label }

    /** The post and the nonce it echoes; a missing or wrong nonce is the Inbox's to refuse, as forged. */
    fun parse(
        extras: Map<String, String>,
        sources: Map<String, Source> = SOURCES,
    ): Echoed<Post>? {
        if (!wellFormed(extras, KEYS)) return null
        val source = source(extras, sources) ?: return null
        val id = extras["id"]?.takeIf(ConfigText::isId) ?: return null
        val kind = PostKind.entries.firstOrNull { it.wire == extras["kind"] } ?: return null
        val state = extras["state"]?.let { wire -> RequestState.entries.firstOrNull { it.wire == wire } ?: return null }
        val title = extras["title"]?.takeIf { NetText.isText(it, MAX_TITLE) } ?: return null
        val line = extras["line"]?.let { it.takeIf { NetText.isText(it, MAX_LINE) } ?: return null }
        // Kept in version 10, whichever version the source gave, so one symbol is one code.
        val sidc = extras["sidc"]?.let { it.takeIf { parseSidc(it) != null }?.let(::toCanonical) ?: return null }
        val target = extras["target"]?.let { it.takeIf(::isUid) ?: return null }
        val urgent =
            when (extras["urgent"]) {
                null, "0" -> false
                "1" -> true
                else -> return null
            }
        val ttl = extras["ttl"]?.let { it.takeIf(TTL::matches)?.toLong()?.takeIf { s -> s > 0 } ?: return null } ?: TTL_MAX_S
        // Any word but the four is malformed, `none` and an empty one too: only a missing extra means no tone.
        val tone = extras["tone"]?.let { word -> Tone.entries.firstOrNull { it.wire == word } ?: return null } ?: Tone.NONE
        return try {
            val post = Post(source, id, kind, title, line, state, sidc, target, urgent, minOf(ttl, TTL_MAX_S) * 1_000, tone)
            Echoed(post, extras["nonce"])
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** The clear and the nonce it echoes, as [parse]. */
    fun parseClear(
        extras: Map<String, String>,
        sources: Map<String, Source> = SOURCES,
    ): Echoed<PostClear>? {
        if (!wellFormed(extras, CLEAR_KEYS)) return null
        val source = source(extras, sources) ?: return null
        val id = extras["id"]?.takeIf(ConfigText::isId) ?: return null
        return Echoed(PostClear(source, id), extras["nonce"])
    }

    // Every listed value short and visible, and this version.
    private fun wellFormed(
        extras: Map<String, String>,
        keys: Set<String>,
    ): Boolean = keys.none { key -> extras[key]?.let { it.length > MAX_VALUE || it.any(::isHidden) } == true } && extras["v"] == VERSION

    // A source in the compiled table, never ODMain itself.
    private fun source(
        extras: Map<String, String>,
        sources: Map<String, Source>,
    ): String? = extras["source"]?.takeIf { it in sources && it != ODMAIN }

    /** ODMain's own [request], sent from this device, as a SENT row in [state]. */
    fun of(
        request: Request,
        state: RequestState,
        title: String,
        line: String? = null,
    ): Post = Post(ODMAIN, request.id, PostKind.SENT, title, line, state, target = request.target)

    // Control and format characters, which include the bidi overrides and isolates.
    private fun isHidden(c: Char): Boolean = Character.isISOControl(c) || Character.getType(c) == Character.FORMAT.toInt()
}
