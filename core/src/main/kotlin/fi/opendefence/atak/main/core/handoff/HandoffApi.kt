package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import java.util.Locale

/**
 * The in-ATAK API, `contract/IN-ATAK.md`, as plain extras maps: `:app` copies only the listed keys of a broadcast,
 * with `getStringExtra`, so `:core` never sees an Intent. Decoding reads only the listed keys: a missing or malformed
 * one, or an over-long value, rejects the whole message with null, and any other key is ignored, so that a newer
 * sender's optional extra keeps `v`. The echoed `nonce` of an OFFER or WITHDRAW and `key` of a result are the
 * exception: decoding passes them on as they came, missing or wrong, for [HandoffRegistry] to refuse as forged. It
 * never throws.
 */
object HandoffApi {
    /** The highest API version ODMain speaks. */
    const val VERSION = 1

    /** The lowest API version ODMain still speaks: [VERSION] − 1 after a bump, until ODMain's next minor version. */
    const val VERSION_MIN = 1
    const val MAX_VERSION = 999

    /** The caps a sender keeps; a receiver reads only the listed extras. */
    const val MAX_EXTRAS = 16
    const val MAX_HANDOFF_EXTRAS = 20
    const val MAX_VALUE = 64

    /**
     * The additions this ODMain takes, as `P.PING.result` lists them in `has`: lower-case words joined by `,` with no
     * space, in this order. `feed` is `where=feed` in a hand-off offer and `pick` is `pick=1` in a setting offer. A
     * provider uses an addition only when `has` lists it, and ignores a word it does not know.
     */
    const val HAS = "feed,pick"

    const val PREFIX = "fi.opendefence.atak.main.api."
    const val DISCOVER = PREFIX + "HANDOFF_DISCOVER"
    const val OFFER = PREFIX + "HANDOFF_OFFER"
    const val WITHDRAW = PREFIX + "HANDOFF_WITHDRAW"
    const val HANDOFF = PREFIX + "HANDOFF"
    const val RESULT = "$HANDOFF.result"
    const val PING = PREFIX + "PING"
    const val PING_RESULT = "$PING.result"

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS =
        setOf(
            "v",
            "provider",
            "topic",
            "label",
            "label_fi",
            "app",
            "symbol",
            "ids",
            "roles",
            "ver",
            "nonce",
            "key",
            "where",
            "any",
            "note",
        )
    val WITHDRAW_KEYS = setOf("v", "provider", "topic", "nonce")
    val RESULT_KEYS = setOf("v", "call", "state", "key")
    val PING_KEYS = setOf("v", "id")

    private val TOKEN = Regex("[0-9a-f]{32}")
    private val VER = Regex("[0-9.+]{1,16}")
    private val API_VERSION = Regex("[1-9][0-9]{0,2}")

    /** A token: 32 lower-case hex characters. A call id, ODMain's nonce and a provider's key are tokens. */
    fun isToken(text: String): Boolean = TOKEN.matches(text)

    /** A plugin's own version, e.g. `1.0.0+261016`. */
    fun isVer(text: String): Boolean = VER.matches(text)

    /** ODMain's DISCOVER, with this start's [nonce]. */
    fun encodeDiscover(nonce: String): Map<String, String> {
        require(isToken(nonce)) { "not a nonce" }
        return mapOf("v" to "$VERSION", "vmin" to "$VERSION_MIN", "nonce" to nonce)
    }

    /** The offer and the nonce it echoes; a missing or wrong nonce is the registry's to refuse, as forged. */
    fun decodeOffer(extras: Map<String, String>): Echoed<Offer>? {
        val version = wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val topic = extras["topic"]?.let { Topic.parse(it) } ?: return null
        val label = extras["label"] ?: return null
        val app = extras["app"] ?: return null
        val symbol = extras["symbol"]?.let(::parseSidc) ?: return null
        val ids = extras["ids"] ?: return null
        val accepts = identities(ids) ?: return null
        val roles = extras["roles"]?.split(',').orEmpty()
        val ver = extras["ver"] ?: return null
        val key = extras["key"] ?: return null
        val where = extras["where"]
        val send = where == "send"
        val feed = where == "feed"
        if (where != null && !send && !feed) return null
        val anyItem =
            when (extras["any"]) {
                null -> false
                "1" -> true
                else -> return null
            }
        if (roles.toSet().size != roles.size) return null
        // The offer checks itself, a note included; here a refusal is a malformed message.
        return try {
            Echoed(
                Offer(
                    provider,
                    topic,
                    label,
                    extras["label_fi"],
                    app,
                    symbol,
                    accepts,
                    roles.toSet(),
                    version,
                    ver,
                    key,
                    send,
                    anyItem,
                    feed,
                    extras["note"],
                ),
                extras["nonce"],
            )
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** A provider's OFFER, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        offer: Offer,
        nonce: String,
    ): Map<String, String> {
        require(isToken(nonce)) { "not a nonce" }
        return buildMap {
            put("v", "${offer.version}")
            put("provider", offer.provider)
            put("topic", offer.topic.token)
            put("label", offer.label)
            offer.labelFi?.let { put("label_fi", it) }
            put("app", offer.app)
            put("symbol", offer.symbol.sidc)
            put("ids", ids(offer.accepts))
            if (offer.roles.isNotEmpty()) put("roles", offer.roles.joinToString(","))
            put("ver", offer.appVersion)
            put("nonce", nonce)
            put("key", offer.key)
            if (offer.send) put("where", "send")
            if (offer.feed) put("where", "feed")
            if (offer.anyItem) put("any", "1")
            offer.note?.let { put("note", it) }
        }
    }

    /** The identities [ids] names, letters with no separator, each once; null for any other letter, a repeat or no letter. */
    internal fun identities(ids: String): Set<Identity>? {
        if (ids.isEmpty()) return null
        val identities = ids.map { c -> Identity.entries.firstOrNull { it.cot == c } ?: return null }.toSet()
        return identities.takeIf { it.size == ids.length }
    }

    /** [identities] as `ids` carries them: letters with no separator, in one order. */
    internal fun ids(identities: Set<Identity>): String = Identity.entries.filter { it in identities }.joinToString("") { "${it.cot}" }

    /** The withdrawal and the nonce it echoes, as [decodeOffer]. */
    fun decodeWithdraw(extras: Map<String, String>): Echoed<Withdraw>? {
        wellFormed(extras, WITHDRAW_KEYS) ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val topic = extras["topic"]?.let { Topic.parse(it) ?: return null }
        return Echoed(Withdraw(provider, topic), extras["nonce"])
    }

    /** A provider's WITHDRAW, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        withdraw: Withdraw,
        nonce: String,
    ): Map<String, String> {
        require(isToken(nonce)) { "not a nonce" }
        return mapOf("v" to "$VERSION", "provider" to withdraw.provider, "nonce" to nonce) +
            listOfNotNull(withdraw.topic?.let { "topic" to it.token })
    }

    /** The hand-off of [snapshot] under [call]: the snapshot must be of the call's mark. */
    fun encode(
        call: Call,
        snapshot: Snapshot,
    ): Map<String, String> {
        require(call.uid == snapshot.uid) { "the snapshot is of another mark" }
        return buildMap {
            put("v", "${call.version}")
            put("call", call.id)
            put("provider", call.provider)
            put("topic", call.topic.token)
            put("key", call.key)
            put("uid", snapshot.uid)
            put("type", snapshot.type)
            snapshot.sidc?.let { put("sidc", it) }
            snapshot.name?.let { put("name", it) }
            put("lat", decimal(snapshot.lat, 6))
            put("lon", decimal(snapshot.lon, 6))
            snapshot.hae?.let { put("hae", decimal(it, 1)) }
            snapshot.ce?.let { put("ce", decimal(it, 1)) }
            put("time", "${snapshot.time}")
            put("own", if (snapshot.own) "1" else "0")
            snapshot.owner?.let { put("owner", it) }
            snapshot.unit?.let { put("unit", it) }
            snapshot.count?.let { put("n", "$it") }
            snapshot.activity?.let { put("a", it.wire) }
            call.feed?.let { put("feed", it) }
        }
    }

    fun decodeResult(extras: Map<String, String>): CallResult? {
        wellFormed(extras, RESULT_KEYS) ?: return null
        val call = extras["call"]?.takeIf(::isToken) ?: return null
        val state = CallState.entries.firstOrNull { it.wire == extras["state"] } ?: return null
        // A missing or wrong key is the registry's to refuse, as forged.
        return CallResult(call, state, extras["key"])
    }

    fun encode(result: CallResult): Map<String, String> =
        mapOf("v" to "$VERSION", "call" to result.call, "state" to result.state.wire) + listOfNotNull(result.key?.let { "key" to it })

    /** The caller's id, or null. */
    fun decodePing(extras: Map<String, String>): String? {
        wellFormed(extras, PING_KEYS) ?: return null
        return extras["id"]?.takeIf(ConfigText::isId)
    }

    /**
     * ODMain's answer to the PING [id], with its own version [ver], this start's [nonce] and the additions it takes
     * ([HAS]). A provider takes the nonce only from the reply to its own PING, whose fresh id no app outside ATAK's
     * process can read.
     */
    fun encodePingResult(
        id: String,
        ver: String,
        nonce: String,
    ): Map<String, String> {
        require(ConfigText.isId(id) && isVer(ver) && isToken(nonce)) { "not an id, a version and a nonce" }
        return mapOf("v" to "$VERSION", "vmin" to "$VERSION_MIN", "id" to id, "ver" to ver, "nonce" to nonce, "has" to HAS)
    }

    /** The message's API version if its listed [keys] are plain, short values, or null. */
    internal fun wellFormed(
        extras: Map<String, String>,
        keys: Set<String>,
    ): Int? {
        if (keys.any { key -> extras[key]?.let { it.length > MAX_VALUE || it.any(::isHidden) } == true }) return null
        return extras["v"]?.takeIf(API_VERSION::matches)?.toInt()
    }

    // Control and format characters, which include the bidi overrides and isolates.
    private fun isHidden(c: Char): Boolean = Character.isISOControl(c) || Character.getType(c) == Character.FORMAT.toInt()

    private fun decimal(
        value: Double,
        places: Int,
    ): String = "%.${places}f".format(Locale.ROOT, value)
}
