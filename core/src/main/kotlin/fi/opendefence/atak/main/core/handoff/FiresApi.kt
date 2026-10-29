package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.isUid
import java.util.Locale

/**
 * A fires plugin's offer to take fire requests (`contract/IN-ATAK.md`, `P.FIRES_OFFER`): [label] is how the asker sees
 * the plugin, [effects] the effects it serves. [key] is the provider's token, which ODMain echoes in every
 * `P.FIRES_REQUEST`.
 */
data class FiresOffer(
    /** The provider's id, as in [Offer.provider]. */
    val provider: String,
    val label: String,
    /** `uas`, `ind` or both: never [Effect.ANY], which is only what a request may ask. */
    val effects: Set<Effect>,
    /** The in-ATAK API version the provider speaks. */
    val version: Int = HandoffApi.VERSION,
    val key: String,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(NetText.isText(label, FiresApi.MAX_LABEL)) { "not a text" }
        require(effects.isNotEmpty() && Effect.ANY !in effects) { "uas, ind or both" }
        require(version in 1..HandoffApi.MAX_VERSION) { "not an API version" }
        require(HandoffApi.isToken(key)) { "not a key" }
    }

    /** Whether it takes a request that wants [effect]: `any` goes to every plugin. */
    fun serves(effect: Effect): Boolean = effect == Effect.ANY || effect in effects
}

/** What ODMain tells [offer]'s plugin of a request (`P.FIRES_REQUEST`); the optional parts are those ODMain knows. */
data class FiresDelivery(
    val offer: FiresOffer,
    /** The request's id, as in [fi.opendefence.atak.main.core.item.Request.id]. */
    val id: String,
    /** The uid of the mark or the drawn area it is about. */
    val target: String,
    val priority: Priority,
    val effect: Effect,
    /** When it was asked, epoch seconds. */
    val asked: Long,
    /** The asker's callsign, a text. */
    val by: String? = null,
    /** The asker's unit: an ORBAT id. */
    val unit: String? = null,
    /** The mark's or the area's name, a text. */
    val name: String? = null,
    /** The request's point, the mark's or the centre of the area, WGS 84 degrees; both or neither. */
    val lat: Double? = null,
    val lon: Double? = null,
    /** This device asked. */
    val mine: Boolean = false,
    /** [target] is a drawn area (`g=area`), not a mark. */
    val area: Boolean = false,
) {
    init {
        require(ConfigText.isId(id) && isUid(target) && asked >= 0) { "not a request" }
        require(by == null || NetText.isText(by, FiresApi.MAX_LABEL)) { "not a callsign" }
        require(unit == null || UnitApi.isUnit(unit)) { "not a unit" }
        require(name == null || NetText.isText(name, FiresApi.MAX_LABEL)) { "not a name" }
        require((lat == null) == (lon == null)) { "a point has both" }
        require(lat == null || lon == null || (lat in -90.0..90.0 && lon in -180.0..180.0)) { "not a point" }
    }
}

/** A plugin's `P.FIRES_ASK`: a request to make for the mark or area [target], as ODMain's own sheet makes one. */
data class FiresAsk(
    val provider: String,
    /** The call's id, a token: the reply carries it. */
    val id: String,
    val target: String,
    val priority: Priority,
    val effect: Effect,
)

/** A plugin's `P.FIRES_STATUS`: where its users say the request [id] stands, in the plugin's own words. */
data class FiresStatus(
    val provider: String,
    val id: String,
    val state: RequestState,
    val line: String,
) {
    init {
        require(Offer.isProvider(provider) && ConfigText.isId(id)) { "not a provider and a request" }
        require(state != RequestState.SENT) { "snt is never an answer" }
        require(NetText.isText(line, FiresApi.MAX_LINE)) { "not a line" }
    }
}

/** Why ODMain made no request for a `P.FIRES_ASK`. */
enum class AskWhy(
    internal val wire: String,
) {
    /** No writable fires feed. */
    FEED("feed"),

    /** Not an item the target button takes on this map: a hostile or unknown point mark, or a drawn area. */
    MARK("mark"),
}

/**
 * The fires messages of the in-ATAK API (`contract/IN-ATAK.md`, Fires), as plain extras maps, decoded as [HandoffApi]
 * decodes the hand-off's: only the listed keys, each a plain short value; a missing or malformed one rejects the whole
 * message with null, and any other key is ignored. The echoed `nonce` passes on as it came, for [FiresRegistry] to
 * refuse as forged. Every map ODMain emits is checked against the contract's grammars first, and holds at most
 * [HandoffApi.MAX_EXTRAS] extras. Decoding never throws.
 */
object FiresApi {
    const val OFFER = HandoffApi.PREFIX + "FIRES_OFFER"
    const val REQUEST = HandoffApi.PREFIX + "FIRES_REQUEST"
    const val ASK = HandoffApi.PREFIX + "FIRES_ASK"
    const val ASK_RESULT = "$ASK.result"
    const val STATUS = HandoffApi.PREFIX + "FIRES_STATUS"
    const val WITHDRAW = HandoffApi.PREFIX + "FIRES_WITHDRAW"

    /** A plugin's label and an asker's callsign or a mark's name: texts of 1 to 24 characters. */
    const val MAX_LABEL = 24

    /** A status's line: a text of 1 to 48 characters. */
    const val MAX_LINE = 48

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS = setOf("v", "provider", "label", "effects", "nonce", "key")
    val ASK_KEYS = setOf("v", "provider", "nonce", "id", "t", "p", "e")
    val STATUS_KEYS = setOf("v", "provider", "nonce", "id", "s", "line")
    val WITHDRAW_KEYS = setOf("v", "provider", "nonce")

    private const val SEPARATOR = ","
    private val STATES = listOf(RequestState.RECEIVED, RequestState.ACCEPTED, RequestState.REJECTED, RequestState.DONE)
    private val SERVED = listOf(Effect.UAS, Effect.IND)

    /** The offer and the nonce it echoes; a missing or wrong nonce is the registry's to refuse, as forged. */
    fun decodeOffer(extras: Map<String, String>): Echoed<FiresOffer>? {
        val version = HandoffApi.wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val label = extras["label"] ?: return null
        val effects = extras["effects"]?.let(::decodeEffects) ?: return null
        val key = extras["key"] ?: return null
        // The offer checks itself; here a refusal is a malformed message.
        return try {
            Echoed(FiresOffer(provider, label, effects, version, key), extras["nonce"])
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** A plugin's FIRES_OFFER, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        offer: FiresOffer,
        nonce: String,
    ): Map<String, String> {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
        return mapOf(
            "v" to "${offer.version}",
            "provider" to offer.provider,
            "label" to offer.label,
            "effects" to SERVED.filter { it in offer.effects }.joinToString(SEPARATOR) { it.wire },
            "nonce" to nonce,
            "key" to offer.key,
        )
    }

    /** ODMain's FIRES_REQUEST to the plugin that [FiresDelivery.offer] holds: its provider and key, the request, what is known. */
    fun encode(delivery: FiresDelivery): Map<String, String> {
        val map =
            buildMap {
                put("v", "${delivery.offer.version}")
                put("provider", delivery.offer.provider)
                put("key", delivery.offer.key)
                put("id", delivery.id)
                put("t", delivery.target)
                if (delivery.area) put("g", "area")
                put("p", delivery.priority.wire)
                put("e", delivery.effect.wire)
                put("ts", "${delivery.asked}")
                delivery.by?.let { put("by", it) }
                delivery.unit?.let { put("u", it) }
                delivery.name?.let { put("name", it) }
                delivery.lat?.let { put("lat", decimal(it)) }
                delivery.lon?.let { put("lon", decimal(it)) }
                if (delivery.mine) put("mine", "1")
            }
        require(map.size <= HandoffApi.MAX_EXTRAS && map.values.all { it.length <= HandoffApi.MAX_VALUE }) { "too much for a message" }
        return map
    }

    /** The ask and the nonce it echoes, or null unless `id` is a token, `t` a uid and `p` and `e` words, with `v` one ODMain speaks. */
    fun decodeAsk(extras: Map<String, String>): Echoed<FiresAsk>? {
        speaks(extras, ASK_KEYS) ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val id = extras["id"]?.takeIf(HandoffApi::isToken) ?: return null
        val target = extras["t"]?.takeIf(::isUid) ?: return null
        val priority = Priority.entries.firstOrNull { it.wire == extras["p"] } ?: return null
        val effect = Effect.entries.firstOrNull { it.wire == extras["e"] } ?: return null
        return Echoed(FiresAsk(provider, id, target, priority, effect), extras["nonce"])
    }

    /** A plugin's FIRES_ASK, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        ask: FiresAsk,
        nonce: String,
    ): Map<String, String> {
        require(HandoffApi.isToken(nonce) && HandoffApi.isToken(ask.id) && isUid(ask.target)) { "not a nonce, an id and a uid" }
        return mapOf(
            "v" to "${HandoffApi.VERSION}",
            "provider" to ask.provider,
            "nonce" to nonce,
            "id" to ask.id,
            "t" to ask.target,
            "p" to ask.priority.wire,
            "e" to ask.effect.wire,
        )
    }

    /** ODMain's reply to the FIRES_ASK [id] that made the request [req]. */
    fun askSent(
        id: String,
        req: String,
    ): Map<String, String> {
        require(HandoffApi.isToken(id) && ConfigText.isId(req)) { "not an id and a request" }
        return mapOf("v" to "${HandoffApi.VERSION}", "id" to id, "state" to "sent", "req" to req)
    }

    /** ODMain's reply to the FIRES_ASK [id] that made no request, and [why]. */
    fun askRefused(
        id: String,
        why: AskWhy,
    ): Map<String, String> {
        require(HandoffApi.isToken(id)) { "not an id" }
        return mapOf("v" to "${HandoffApi.VERSION}", "id" to id, "state" to "refused", "why" to why.wire)
    }

    /** The status and the nonce it echoes, or null unless `id` is a request id, `s` a state but snt and `line` a text of 1 to 48. */
    fun decodeStatus(extras: Map<String, String>): Echoed<FiresStatus>? {
        speaks(extras, STATUS_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val id = extras["id"] ?: return null
        val state = STATES.firstOrNull { it.wire == extras["s"] } ?: return null
        val line = extras["line"] ?: return null
        return try {
            Echoed(FiresStatus(provider, id, state, line), extras["nonce"])
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** A plugin's FIRES_STATUS, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        status: FiresStatus,
        nonce: String,
    ): Map<String, String> {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
        return mapOf(
            "v" to "${HandoffApi.VERSION}",
            "provider" to status.provider,
            "nonce" to nonce,
            "id" to status.id,
            "s" to status.state.wire,
            "line" to status.line,
        )
    }

    /** The withdrawal and the nonce it echoes: the plugin takes no more requests. */
    fun decodeWithdraw(extras: Map<String, String>): Echoed<Withdraw>? {
        speaks(extras, WITHDRAW_KEYS) ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        return Echoed(Withdraw(provider), extras["nonce"])
    }

    /** A plugin's FIRES_WITHDRAW, echoing the [nonce] of the reply to its own PING. */
    fun encodeWithdraw(
        provider: String,
        nonce: String,
    ): Map<String, String> {
        require(Offer.isProvider(provider) && HandoffApi.isToken(nonce)) { "not a provider and a nonce" }
        return mapOf("v" to "${HandoffApi.VERSION}", "provider" to provider, "nonce" to nonce)
    }

    // The effects a plugin serves: `uas`, `ind` or both, each once, in either order.
    private fun decodeEffects(text: String): Set<Effect>? {
        val effects = text.split(SEPARATOR).map { word -> SERVED.firstOrNull { it.wire == word } ?: return null }
        return effects.toSet().takeIf { it.size == effects.size }
    }

    // The version of a message that has all its listed values plain and short, if ODMain speaks it.
    private fun speaks(
        extras: Map<String, String>,
        keys: Set<String>,
    ): Int? = HandoffApi.wellFormed(extras, keys)?.takeIf { it in HandoffApi.VERSION_MIN..HandoffApi.VERSION }

    // WGS 84 degrees with six places.
    private fun decimal(value: Double): String = "%.6f".format(Locale.ROOT, value)
}
