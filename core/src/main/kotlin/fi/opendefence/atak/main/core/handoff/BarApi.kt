package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Topic

/**
 * A family plugin's button on ODMain's thumb bar (`contract/IN-ATAK.md`, `P.BAR_OFFER`): [label] under the icon of the
 * provider's own ATAK toolbar item [icon], as ATAK holds it. A tap only tells the provider, which opens its own UI.
 */
data class BarOffer(
    /** The provider's id, as in [Offer.provider]. */
    val provider: String,
    val topic: Topic,
    val label: String,
    val labelFi: String? = null,
    /** The provider's name, as in [Offer.app]. */
    val app: String,
    /** The identifier of the provider's own ATAK toolbar item, whose icon ODMain draws: [provider] or under it. */
    val icon: String,
    /** The in-ATAK API version the provider speaks. */
    val version: Int = HandoffApi.VERSION,
    /** The provider's own version. */
    val appVersion: String,
    /** The provider's `key`, a token: every BAR_TAP to this button carries it. */
    val key: String,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(BarApi.isLabel(label) && (labelFi == null || BarApi.isLabel(labelFi))) { "not a bar label" }
        require(ConfigText.isLabel(app) && app.length <= Offer.MAX_APP) { "not an app name" }
        require(NetText.reserved(app) !in Offer.OWN_NAMES) { "ODMain's own name" }
        require(BarApi.isIcon(icon, provider)) { "not the provider's toolbar item" }
        require(version in 1..HandoffApi.MAX_VERSION) { "not an API version" }
        require(HandoffApi.isVer(appVersion)) { "not a version" }
        require(HandoffApi.isToken(key)) { "not a key" }
    }

    /** Names the button among all of them: its provider and topic. */
    val id: String get() = idOf(provider, topic)

    /** Its label in ODMain's language: [labelFi] in Finnish when it has one, else [label]. */
    fun labelIn(finnish: Boolean): String = labelFi?.takeIf { finnish } ?: label
}

/** A provider's count for its bar button under [topic]: 0 hides the badge. */
data class BarBadge(
    val provider: String,
    val topic: Topic,
    val count: Int,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(count in 0..BarApi.MAX_COUNT) { "count out of range" }
    }
}

/** ODMain tells the provider that the user tapped its bar button; [call] is new for every tap. */
data class BarTap(
    val call: String,
    val offer: BarOffer,
)

/**
 * The thumb bar's messages of the in-ATAK API (`contract/IN-ATAK.md`), decoded as [HandoffApi] decodes the hand-off's:
 * only the listed keys, each a plain short value; a missing or malformed one rejects the whole message with null, and
 * the echoed `nonce` passes on as it came, for [BarRegistry] to refuse as forged. `P.BAR_WITHDRAW` carries
 * `P.HANDOFF_WITHDRAW`'s extras, and [HandoffApi.decodeWithdraw] reads it. It never throws.
 */
object BarApi {
    const val OFFER = HandoffApi.PREFIX + "BAR_OFFER"
    const val WITHDRAW = HandoffApi.PREFIX + "BAR_WITHDRAW"
    const val BADGE = HandoffApi.PREFIX + "BAR_BADGE"
    const val TAP = HandoffApi.PREFIX + "BAR_TAP"

    /** A label under the icon: 1 to 12 characters. */
    const val MAX_LABEL = 12

    /** An icon reference: at most 64 characters. */
    const val MAX_ICON = 64

    /** The most a badge counts. */
    const val MAX_COUNT = 99

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS = setOf("v", "provider", "topic", "label", "label_fi", "app", "icon", "ver", "nonce", "key")
    val WITHDRAW_KEYS = HandoffApi.WITHDRAW_KEYS
    val BADGE_KEYS = setOf("v", "provider", "topic", "count", "nonce")

    // Further `.`-separated parts after the provider's id.
    private val PARTS = Regex("[a-z0-9_]+(\\.[a-z0-9_]+)*")
    private val COUNT = Regex("0|[1-9][0-9]?")

    // The names a provider's button never takes, as reserved names compare: ODMain's own buttons in English and Finnish;
    // Friendly and Enemy, the side slider's words, which also named ODMain's earlier tools; Observations, Enemy's earlier
    // name; and ODMain's own names.
    private val RESERVED_NAMES =
        setOf("Friendly", "Omat", "Observations", "Havainnot", "Inbox", "Saapuneet", "Markers", "Merkit", "Enemy", "Vihollinen")
            .mapTo(HashSet(Offer.OWN_NAMES), NetText::reserved)

    /**
     * A bar label: 1 to [MAX_LABEL] characters that [NetText.isText] lets show, so none blank, hidden or unassigned.
     * Whether it reads as one of ODMain's own names is [reserved]'s.
     */
    fun isLabel(text: String): Boolean = NetText.isText(text, MAX_LABEL)

    /** Whether [icon] names a toolbar item of [provider]'s own: its id, or its id and further `.`-separated parts. */
    fun isIcon(
        icon: String,
        provider: String,
    ): Boolean =
        icon.length <= MAX_ICON &&
            (icon == provider || (icon.startsWith("$provider.") && PARTS.matches(icon.substring(provider.length + 1))))

    /**
     * Whether [label] reads as one of ODMain's own buttons or names, in either language, in any case, spacing or
     * punctuation, with accents or lookalike letters ([NetText.reserved]), compared whole.
     */
    fun reserved(label: String): Boolean = NetText.reserved(label) in RESERVED_NAMES

    /** The button and the nonce it echoes; a missing or wrong nonce is the registry's to refuse, as forged. */
    fun decodeOffer(extras: Map<String, String>): Echoed<BarOffer>? {
        val version = HandoffApi.wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val topic = extras["topic"]?.let { Topic.parse(it) } ?: return null
        val label = extras["label"] ?: return null
        val app = extras["app"] ?: return null
        val icon = extras["icon"] ?: return null
        val ver = extras["ver"] ?: return null
        val key = extras["key"] ?: return null
        // The offer checks itself; here a refusal is a malformed message.
        return try {
            Echoed(BarOffer(provider, topic, label, extras["label_fi"], app, icon, version, ver, key), extras["nonce"])
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** A provider's BAR_OFFER, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        offer: BarOffer,
        nonce: String,
    ): Map<String, String> {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
        return buildMap {
            put("v", "${offer.version}")
            put("provider", offer.provider)
            put("topic", offer.topic.token)
            put("label", offer.label)
            offer.labelFi?.let { put("label_fi", it) }
            put("app", offer.app)
            put("icon", offer.icon)
            put("ver", offer.appVersion)
            put("nonce", nonce)
            put("key", offer.key)
        }
    }

    /** The badge and the nonce it echoes, as [decodeOffer]. */
    fun decodeBadge(extras: Map<String, String>): Echoed<BarBadge>? {
        HandoffApi.wellFormed(extras, BADGE_KEYS) ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val topic = extras["topic"]?.let { Topic.parse(it) } ?: return null
        val count = extras["count"]?.takeIf(COUNT::matches)?.toInt() ?: return null
        return Echoed(BarBadge(provider, topic, count), extras["nonce"])
    }

    /** A provider's BAR_BADGE, echoing the [nonce] of the reply to its own PING. */
    fun encode(
        badge: BarBadge,
        nonce: String,
    ): Map<String, String> {
        require(HandoffApi.isToken(nonce)) { "not a nonce" }
        return mapOf(
            "v" to "${HandoffApi.VERSION}",
            "provider" to badge.provider,
            "topic" to badge.topic.token,
            "count" to "${badge.count}",
            "nonce" to nonce,
        )
    }

    /** ODMain's BAR_TAP: the button's topic and key, and the tap's call, nothing of the map. */
    fun encode(tap: BarTap): Map<String, String> {
        require(HandoffApi.isToken(tap.call)) { "not a call" }
        return mapOf(
            "v" to "${tap.offer.version}",
            "provider" to tap.offer.provider,
            "topic" to tap.offer.topic.token,
            "key" to tap.offer.key,
            "call" to tap.call,
        )
    }
}
