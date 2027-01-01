package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.item.isProvider as isProviderId

/**
 * A family plugin's offer to act on marks under one [topic]: what ODMain shows as a HAND TO entry, a Send to… row
 * ([send]) or a check row that goes with a send to a feed ([feed]). It only ever adds an entry to ODMain's own UI;
 * nothing happens without the user's tap.
 */
data class Offer(
    /** The provider's id, e.g. its package name. */
    val provider: String,
    val topic: Topic,
    val label: String,
    val labelFi: String? = null,
    /**
     * The provider's name as its Send to… rows and a mark's hand-off summary show it, never one that reads as ODMain's
     * own.
     */
    val app: String,
    val symbol: MilSymbol,
    /** The identities of the marks it takes. */
    val accepts: Set<Identity>,
    /** The ATAK roles that see the entry; empty for every role. It gates the UI only. */
    val roles: Set<String> = emptySet(),
    /** The in-ATAK API version the provider speaks. */
    val version: Int = HandoffApi.VERSION,
    /** The provider's own version. */
    val appVersion: String,
    /** The provider's `key`, a token: every HANDOFF to this offer carries it, and its results must echo it. */
    val key: String,
    /** A destination row in Send to… (`where=send`), not a HAND TO entry. */
    val send: Boolean = false,
    /** It takes every item Send to… shows (`any=1`), not only marks of [accepts]. Only with [send] or [feed]. */
    val anyItem: Boolean = false,
    /** A check row in Send to… (`where=feed`) that goes with a send to a feed: never a HAND TO entry or a Send to… row. */
    val feed: Boolean = false,
    /** The line under a feed row's label (`note`): a text. It may change from one offer to the next. Only with [feed]. */
    val note: String? = null,
) {
    init {
        require(isProvider(provider)) { "not a provider id" }
        require(ConfigText.isLabel(label) && (labelFi == null || ConfigText.isLabel(labelFi))) { "not a label" }
        require(ConfigText.isLabel(app) && app.length <= MAX_APP) { "not an app name" }
        require(NetText.reserved(app) !in OWN_NAMES) { "ODMain's own name" }
        require(accepts.isNotEmpty()) { "takes no marks" }
        require(roles.all(::isRole) && roles.joinToString(",").length <= HandoffApi.MAX_VALUE) { "not ATAK roles" }
        require(version in 1..HandoffApi.MAX_VERSION) { "not an API version" }
        require(HandoffApi.isVer(appVersion)) { "not a version" }
        require(HandoffApi.isToken(key)) { "not a key" }
        require(!(send && feed)) { "a Send to… row or a feed row, not both" }
        require(send || feed || !anyItem) { "any item only in Send to… or a feed row" }
        require(note == null || (feed && Snapshot.isText(note))) { "a note is a text, and only a feed row's" }
    }

    /** Names the offer among all of them, e.g. for the one used last. */
    val id: String get() = idOf(provider, topic)

    /** Its label in ODMain's language: [labelFi] in Finnish when it has one, else [label]. */
    fun labelIn(finnish: Boolean): String = labelFi?.takeIf { finnish } ?: label

    /** Its Send to… row or check row: the label with the provider's [app] beside it, e.g. `To Element, ODMatrix`. */
    fun sendRow(finnish: Boolean): String = "${labelIn(finnish)}, $app"

    companion object {
        const val MAX_APP = 16

        // ODMain's own names, as reserved names compare: an app named like them could pose as ODMain's own rows.
        internal val OWN_NAMES = setOf("ODMain", "OpenDefence Main").mapTo(HashSet(), NetText::reserved)

        fun isProvider(text: String): Boolean = isProviderId(text)

        private fun isRole(text: String): Boolean = ConfigText.isLabel(text) && ',' !in text && text.trim() == text
    }
}

/**
 * A provider's message with the `nonce` it echoes, null when it carries none: an OFFER, a WITHDRAW or a thumb bar
 * message. The registry checks it.
 */
data class Echoed<T>(
    val message: T,
    val nonce: String?,
)

/** A provider takes back its offer under [topic], or all its offers when [topic] is null. */
data class Withdraw(
    val provider: String,
    val topic: Topic? = null,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
    }
}

/**
 * A mark as the user saw it when they tapped: what the provider acts on, whatever happens to the live mark later.
 * Optional fields are null when unknown.
 */
data class Snapshot(
    val uid: String,
    /** The CoT type, e.g. `a-h-G-U-C-I`. */
    val type: String,
    /** The 20-digit APP-6D code from `<__milicon>`, in version 10 whichever version the phone's ATAK keeps. */
    val sidc: String? = null,
    /** Its name, a text ([isText]). */
    val name: String? = null,
    val lat: Double,
    val lon: Double,
    /** Height above the ellipsoid, metres. */
    val hae: Double? = null,
    /** Circular error, metres. */
    val ce: Double? = null,
    /** When the mark was observed, epoch milliseconds, never later than when ATAK took it in; an edit keeps it. */
    val time: Long,
    /** Whether this device placed it. */
    val own: Boolean,
    /** The callsign of who keeps it, from a validated `__odmain` detail, a text ([isText]). */
    val owner: String? = null,
    /** The ORBAT unit, from a validated `__odmain` detail. */
    val unit: String? = null,
    val count: Int? = null,
    val activity: Activity? = null,
) {
    init {
        require(isUid(uid)) { "not a uid" }
        require(type.length <= HandoffApi.MAX_VALUE && TYPE.matches(type)) { "not a CoT type" }
        require(sidc == null || isCode(sidc)) { "not a code" }
        require(name == null || isText(name)) { "not a name" }
        // Range checks also refuse NaN and the infinities.
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "not a position" }
        require(hae == null || isHeight(hae)) { "height out of range" }
        require(ce == null || isError(ce)) { "error out of range" }
        require(time >= 0) { "not a time" }
        require(owner == null || isText(owner)) { "owner is a callsign" }
        require(unit == null || ConfigText.isId(unit)) { "unit is an ORBAT id" }
        require(count == null || count in 1..999) { "count out of range" }
    }

    internal companion object {
        /**
         * A name or an owner a provider may copy into its own header: [NetText.isText], 1 to [ConfigText.MAX_LABEL]
         * characters, so nothing that draws blank, breaks a line or hides, as the Inbox shows it.
         */
        fun isText(text: String): Boolean = NetText.isText(text, ConfigText.MAX_LABEL)

        private const val SIDC_LENGTH = 20
        private const val MAX_METRES = 100_000.0
        private val TYPE = Regex("[a-z](-[A-Za-z0-9]+)*")

        /** A 20-digit APP-6D code. */
        fun isCode(text: String): Boolean = text.length == SIDC_LENGTH && text.all { it in '0'..'9' }

        /** A height above the ellipsoid the API carries; NaN and the infinities are not. */
        fun isHeight(metres: Double): Boolean = metres in -MAX_METRES..MAX_METRES

        /** A circular error the API carries. */
        fun isError(metres: Double): Boolean = metres in 0.0..MAX_METRES
    }
}

/**
 * A hand-off ODMain issued: [id] is the `call` its result must name. A feed row's call ([feed]) is a share, as a Send to…
 * row's is, so [send] holds for it too.
 */
data class Call(
    val id: String,
    val provider: String,
    val topic: Topic,
    /** The uid of the mark handed off. */
    val uid: String,
    /** The API version of the offer it answers. */
    val version: Int,
    /** When it went out, by the registry's clock. */
    val started: Long,
    /** The [Offer.key] of the offer at the hand-off: the HANDOFF carries it, and a result must echo it. */
    val key: String,
    /** To a Send to… row ([Offer.send]) or a feed row ([Offer.feed]): its `sent` shared the item, and handed nothing on. */
    val send: Boolean,
    /** For a feed row: the name of the feed the item was sent to, as Data Sync lists it ([Feed.isName]). */
    val feed: String? = null,
) {
    init {
        require(feed == null || (send && Feed.isName(feed))) { "a feed row's call is a share, and names a feed" }
    }

    /** The [Offer.id] of the offer it answers. */
    val offerId: String get() = idOf(provider, topic)
}

/** Names a provider's entry among all of them, a hand-to offer or a bar button: its provider and topic. */
internal fun idOf(
    provider: String,
    topic: Topic,
) = "$provider/${topic.token}"

/** What became of a hand-off, as the provider reports it. */
enum class CallState(
    internal val wire: String,
) {
    /** The provider's sheet is up. */
    OPEN("open"),

    /** The user closed it without sending. */
    CANCEL("cancel"),

    /** The user sent. */
    SENT("sent"),

    /** The provider will not act on this mark. */
    REFUSED("refused"),
}

/** The provider's report on a [call], with the [key] it echoes: null when it carries none. */
data class CallResult(
    val call: String,
    val state: CallState,
    val key: String?,
)
