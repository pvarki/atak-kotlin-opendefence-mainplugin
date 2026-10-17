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
 * sender's optional extra keeps `v`. It never throws.
 */
object HandoffApi {
    /** The highest API version ODMain speaks. */
    const val VERSION = 1

    /** The lowest API version ODMain still speaks: [VERSION] − 1 for one release train after a bump. */
    const val VERSION_MIN = 1
    const val MAX_VERSION = 999

    /** The caps a sender keeps; a receiver reads only the listed extras. */
    const val MAX_EXTRAS = 16
    const val MAX_HANDOFF_EXTRAS = 20
    const val MAX_VALUE = 64

    const val PREFIX = "fi.opendefence.atak.main.api."
    const val DISCOVER = PREFIX + "HANDOFF_DISCOVER"
    const val OFFER = PREFIX + "HANDOFF_OFFER"
    const val WITHDRAW = PREFIX + "HANDOFF_WITHDRAW"
    const val HANDOFF = PREFIX + "HANDOFF"
    const val RESULT = "$HANDOFF.result"
    const val PING = PREFIX + "PING"
    const val PING_RESULT = "$PING.result"

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS = setOf("v", "provider", "topic", "label", "label_fi", "app", "symbol", "ids", "roles", "ver")
    val WITHDRAW_KEYS = setOf("v", "provider", "topic")
    val RESULT_KEYS = setOf("v", "call", "state")
    val PING_KEYS = setOf("v", "id")

    private val CALL = Regex("[0-9a-f]{32}")
    private val VER = Regex("[0-9.+]{1,16}")
    private val API_VERSION = Regex("[1-9][0-9]{0,2}")

    /** A call id: 32 lower-case hex characters. */
    fun isCall(text: String): Boolean = CALL.matches(text)

    /** A plugin's own version, e.g. `1.0.0+261016`. */
    fun isVer(text: String): Boolean = VER.matches(text)

    fun encodeDiscover(): Map<String, String> = mapOf("v" to "$VERSION", "vmin" to "$VERSION_MIN")

    fun decodeOffer(extras: Map<String, String>): Offer? {
        val version = wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val topic = extras["topic"]?.let { Topic.parse(it) } ?: return null
        val label = extras["label"] ?: return null
        val app = extras["app"] ?: return null
        val symbol = extras["symbol"]?.let(::parseSidc) ?: return null
        val ids = extras["ids"] ?: return null
        val accepts = ids.map { c -> Identity.entries.firstOrNull { it.cot == c } ?: return null }.toSet()
        val roles = extras["roles"]?.split(',').orEmpty()
        val ver = extras["ver"] ?: return null
        if (accepts.size != ids.length || roles.toSet().size != roles.size) return null
        // The offer checks itself; here a refusal is a malformed message.
        return try {
            Offer(provider, topic, label, extras["label_fi"], app, symbol, accepts, roles.toSet(), version, ver)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    fun encode(offer: Offer): Map<String, String> =
        buildMap {
            put("v", "${offer.version}")
            put("provider", offer.provider)
            put("topic", offer.topic.token)
            put("label", offer.label)
            offer.labelFi?.let { put("label_fi", it) }
            put("app", offer.app)
            put("symbol", offer.symbol.sidc)
            put("ids", Identity.entries.filter { it in offer.accepts }.joinToString("") { "${it.cot}" })
            if (offer.roles.isNotEmpty()) put("roles", offer.roles.joinToString(","))
            put("ver", offer.appVersion)
        }

    fun decodeWithdraw(extras: Map<String, String>): Withdraw? {
        wellFormed(extras, WITHDRAW_KEYS) ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val topic = extras["topic"]?.let { Topic.parse(it) ?: return null }
        return Withdraw(provider, topic)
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
        }
    }

    fun decodeResult(extras: Map<String, String>): CallResult? {
        wellFormed(extras, RESULT_KEYS) ?: return null
        val call = extras["call"]?.takeIf(::isCall) ?: return null
        val state = CallState.entries.firstOrNull { it.wire == extras["state"] } ?: return null
        return CallResult(call, state)
    }

    fun encode(result: CallResult): Map<String, String> = mapOf("v" to "$VERSION", "call" to result.call, "state" to result.state.wire)

    /** The caller's id, or null. */
    fun decodePing(extras: Map<String, String>): String? {
        wellFormed(extras, PING_KEYS) ?: return null
        return extras["id"]?.takeIf(ConfigText::isId)
    }

    /** ODMain's answer to the PING [id], with its own version [ver]. */
    fun encodePingResult(
        id: String,
        ver: String,
    ): Map<String, String> {
        require(ConfigText.isId(id) && isVer(ver)) { "not an id and a version" }
        return mapOf("v" to "$VERSION", "vmin" to "$VERSION_MIN", "id" to id, "ver" to ver)
    }

    /** The message's API version if its listed [keys] are plain, short values, or null. */
    private fun wellFormed(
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
