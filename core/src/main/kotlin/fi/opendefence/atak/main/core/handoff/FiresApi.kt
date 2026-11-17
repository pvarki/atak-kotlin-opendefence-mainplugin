package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.symbol.Identity
import java.util.Locale

/**
 * A fires plugin's offer to take fire requests (`contract/IN-ATAK.md`, `P.FIRES_OFFER`): [label], and [labelFi] in
 * Finnish, is its segment in the Request sheet's switch and its name on the asker's Inbox row, [accepts] the identities of
 * the marks it takes and [areas] whether it takes drawn areas too. [key] is the provider's token, which ODMain echoes in
 * every `P.FIRES_FORM` and `P.FIRES_REQUEST`.
 */
data class FiresOffer(
    /** The provider's id, as in [Offer.provider]. */
    val provider: String,
    /** A bar label, 1 to [FiresApi.MAX_LABEL] characters. */
    val label: String,
    val labelFi: String? = null,
    /** The identities of the marks it takes. */
    val accepts: Set<Identity>,
    /** It also takes a drawn area (`areas=1`). */
    val areas: Boolean = false,
    /** The in-ATAK API version the provider speaks. */
    val version: Int = HandoffApi.VERSION,
    val key: String,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(BarApi.isLabel(label) && (labelFi == null || BarApi.isLabel(labelFi))) { "not a bar label" }
        require(accepts.isNotEmpty()) { "takes no marks" }
        require(version in 1..HandoffApi.MAX_VERSION) { "not an API version" }
        require(HandoffApi.isToken(key)) { "not a key" }
    }

    /** Its label in ODMain's language: [labelFi] in Finnish when it has one, else [label]. */
    fun labelIn(finnish: Boolean): String = labelFi?.takeIf { finnish } ?: label

    /**
     * Whether it takes an item of this [kind] whose [identity], as ODMain reads it, is given: a mark when its identity is
     * one of [accepts]; an area only with [areas], and then when it has no identity or one of [accepts].
     */
    fun takes(
        kind: FireTarget,
        identity: Identity?,
    ): Boolean =
        when (kind) {
            FireTarget.MARK -> identity != null && identity in accepts
            FireTarget.AREA -> areas && (identity == null || identity in accepts)
        }
}

/** What ODMain tells [offer]'s plugin of a request (`P.FIRES_REQUEST`); the optional parts are those ODMain knows. */
data class FiresDelivery(
    val offer: FiresOffer,
    /** The request's id, as in [fi.opendefence.atak.main.core.item.Request.id]. */
    val id: String,
    /** The uid of the mark or the drawn area it is about. */
    val target: String,
    /** The values chosen in the plugin's sheet, in the order of its choices; none when it showed none. */
    val x: List<String> = emptyList(),
    /** When it was asked, epoch seconds. */
    val asked: Long,
    /** The asker's callsign, a text. */
    val by: String? = null,
    /** The asker's device uid, from the request's author link: the sender's word, never proof. */
    val byUid: String? = null,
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
        require(Request.isValues(x)) { "not the values of a plugin's choices" }
        require(by == null || NetText.isText(by, FiresApi.MAX_TEXT)) { "not a callsign" }
        require(byUid == null || isUid(byUid)) { "not a uid" }
        require(unit == null || UnitApi.isUnit(unit)) { "not a unit" }
        require(name == null || NetText.isText(name, FiresApi.MAX_TEXT)) { "not a name" }
        require((lat == null) == (lon == null)) { "a point has both" }
        require(lat == null || lon == null || (lat in -90.0..90.0 && lon in -180.0..180.0)) { "not a point" }
    }
}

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

/**
 * ODMain's `P.FIRES_FORM` to the plugin [offer] holds: what the Request sheet asks it to fill the sheet with, for the item
 * [snapshot] (a mark's point or an area's centre), [area] when it is a drawn area. [call] is a new token: the reply
 * carries it.
 */
data class FiresFormAsk(
    val offer: FiresOffer,
    val call: String,
    val snapshot: Snapshot,
    val area: Boolean = false,
) {
    init {
        require(HandoffApi.isToken(call)) { "not a call" }
    }
}

/** One option of a plugin's choice: its [value], a word, and its [label], a text of 1 to [FiresApi.MAX_CHOICE_LABEL] characters with no `,` or `:`. */
data class FiresOption(
    val value: String,
    val label: String,
) {
    init {
        require(Request.isValue(value)) { "not a value" }
        require(FiresApi.isOptionLabel(label)) { "not an option's label" }
    }
}

/**
 * One choice a plugin's sheet shows: a row of 1 to [FiresApi.MAX_OPTIONS] [options] under its [label], the option at
 * [first] chosen at first, or none when [first] is [NONE].
 */
data class FiresChoice(
    val label: String,
    val options: List<FiresOption>,
    val first: Int = 0,
) {
    init {
        require(FiresApi.isChoiceLabel(label)) { "not a choice's label" }
        require(options.size in FiresApi.MIN_OPTIONS..FiresApi.MAX_OPTIONS) { "1 to 16 options" }
        require(options.map { it.value }.toSet().size == options.size) { "a value once" }
        require(first == NONE || first in options.indices) { "no such option" }
    }

    companion object {
        /** [first] when no option is chosen at first: the user picks one before Send. */
        const val NONE = -1
    }
}

/**
 * What a plugin's sheet shows under the switch, from its `P.FIRES_FORM.result`: up to [FiresApi.MAX_CHOICES] [choices], a
 * [line] of its own, and whether Send is on; with it off, [why] shows in Send's place.
 */
data class FiresForm(
    val choices: List<FiresChoice> = emptyList(),
    val line: String? = null,
    val send: Boolean = true,
    val why: String? = null,
) {
    init {
        require(choices.size <= FiresApi.MAX_CHOICES) { "at most 3 choices" }
        require(line == null || NetText.isText(line, FiresApi.MAX_LINE)) { "not a line" }
        require(why == null || NetText.isText(why, FiresApi.MAX_LINE)) { "not a reason" }
        require(send || why != null) { "Send off says why" }
    }

    /** The values of the options at [picked] (one index per choice) in the order of the choices: what a request's `x` carries. */
    fun values(picked: List<Int>): List<String> = chosen(picked).map { it.value }

    /** The labels of the options at [picked], as [values] orders them: a request's remarks. */
    fun labels(picked: List<Int>): List<String> = chosen(picked).map { it.label }

    private fun chosen(picked: List<Int>): List<FiresOption> {
        require(picked.size == choices.size && picked.indices.all { picked[it] in choices[it].options.indices }) { "no such option" }
        return choices.mapIndexed { i, choice -> choice.options[picked[i]] }
    }
}

/** A plugin's `P.FIRES_FORM.result` for the [call] ODMain issued, with the [key] it echoes: null when it carries none. */
data class FiresFormResult(
    val call: String,
    val key: String?,
    val form: FiresForm,
) {
    init {
        require(HandoffApi.isToken(call)) { "not a call" }
    }
}

/**
 * The fires messages of the in-ATAK API (`contract/IN-ATAK.md`, Fires), as plain extras maps, decoded as [HandoffApi]
 * decodes the hand-off's: only the listed keys, each a plain short value; a missing or malformed one rejects the whole
 * message with null, and any other key is ignored. The echoed `nonce` and `key` pass on as they came, for
 * [FiresRegistry] to refuse as forged. Every map ODMain emits is checked against the contract's grammars first, and holds
 * at most [HandoffApi.MAX_EXTRAS] extras. Decoding never throws.
 */
object FiresApi {
    const val OFFER = HandoffApi.PREFIX + "FIRES_OFFER"
    const val FORM = HandoffApi.PREFIX + "FIRES_FORM"
    const val FORM_RESULT = "$FORM.result"
    const val REQUEST = HandoffApi.PREFIX + "FIRES_REQUEST"
    const val STATUS = HandoffApi.PREFIX + "FIRES_STATUS"
    const val ANSWER = HandoffApi.PREFIX + "FIRES_ANSWER"
    const val OPEN = HandoffApi.PREFIX + "FIRES_OPEN"
    const val WITHDRAW = HandoffApi.PREFIX + "FIRES_WITHDRAW"

    /** A plugin's label: a bar label of 1 to 12 characters. */
    const val MAX_LABEL = BarApi.MAX_LABEL

    /** An asker's callsign or a mark's name: texts of 1 to 24 characters. */
    const val MAX_TEXT = 24

    /** A status's or a form's line, and the reason Send is off: a text of 1 to 48 characters. */
    const val MAX_LINE = 48

    /** A choice's or an option's label: a text of 1 to 16 characters. */
    const val MAX_CHOICE_LABEL = 16

    /** At most this many choices, each a row of options. */
    const val MAX_CHOICES = 3

    /** A choice has 1 to 16 options. */
    const val MIN_OPTIONS = 1
    const val MAX_OPTIONS = 16

    /** A choice's options list goes in at most this many extras: `fN.opts`, then `fN.opts2` to `fN.opts5`. */
    const val MAX_OPTION_PARTS = 5

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS = setOf("v", "provider", "label", "label_fi", "ids", "areas", "nonce", "key")
    val FORM_RESULT_KEYS =
        setOf("v", "call", "key", "line", "send", "why") +
            (1..MAX_CHOICES).flatMap { i -> listOf("f$i") + (1..MAX_OPTION_PARTS).map { k -> optionsKey(i, k) } }
    val STATUS_KEYS = setOf("v", "provider", "nonce", "id", "s", "line")
    val OPEN_KEYS = setOf("v", "provider", "nonce", "uid")
    val WITHDRAW_KEYS = setOf("v", "provider", "nonce")

    private const val SEPARATOR = ","
    private const val VALUE_SEPARATOR = ":"
    private const val DEFAULT = '*'
    private val STATES = listOf(RequestState.RECEIVED, RequestState.ACCEPTED, RequestState.REJECTED, RequestState.DONE)

    /** Whether [text] is a choice's label: a text of 1 to [MAX_CHOICE_LABEL] characters. */
    fun isChoiceLabel(text: String): Boolean = NetText.isText(text, MAX_CHOICE_LABEL)

    /** Whether [text] is an option's label: a choice's label with no `,` or `:`, which the options' wire separates by. */
    fun isOptionLabel(text: String): Boolean = isChoiceLabel(text) && SEPARATOR !in text && VALUE_SEPARATOR !in text

    /** The offer and the nonce it echoes; a missing or wrong nonce is the registry's to refuse, as forged. */
    fun decodeOffer(extras: Map<String, String>): Echoed<FiresOffer>? {
        val version = HandoffApi.wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val label = extras["label"] ?: return null
        val accepts = extras["ids"]?.let(HandoffApi::identities) ?: return null
        val areas =
            when (extras["areas"]) {
                null -> false
                "1" -> true
                else -> return null
            }
        val key = extras["key"] ?: return null
        // The offer checks itself; here a refusal is a malformed message.
        return try {
            Echoed(FiresOffer(provider, label, extras["label_fi"], accepts, areas, version, key), extras["nonce"])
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
        return buildMap {
            put("v", "${offer.version}")
            put("provider", offer.provider)
            put("label", offer.label)
            offer.labelFi?.let { put("label_fi", it) }
            put("ids", HandoffApi.ids(offer.accepts))
            if (offer.areas) put("areas", "1")
            put("nonce", nonce)
            put("key", offer.key)
        }
    }

    /**
     * ODMain's FIRES_FORM to the plugin that [FiresFormAsk.offer] holds: its provider and key, the new call, and the item as
     * the hand-off carries it.
     */
    fun encode(ask: FiresFormAsk): Map<String, String> {
        val item = ask.snapshot
        val map =
            buildMap {
                put("v", "${ask.offer.version}")
                put("provider", ask.offer.provider)
                put("key", ask.offer.key)
                put("call", ask.call)
                put("uid", item.uid)
                put("type", item.type)
                item.name?.let { put("name", it) }
                put("lat", decimal(item.lat))
                put("lon", decimal(item.lon))
                if (ask.area) put("g", "area")
                put("own", if (item.own) "1" else "0")
            }
        require(map.size <= HandoffApi.MAX_EXTRAS && map.values.all { it.length <= HandoffApi.MAX_VALUE }) { "too much for a message" }
        return map
    }

    /**
     * The form result and the call and key it echoes, or null unless every listed extra is well formed: `v` one ODMain
     * speaks, `call` a token; `f1` to `f3` each with its `.opts`, without a gap; 1 to 16 options, comma-separated
     * `value:label`, each value a word once, at most one starting with `*`, the one chosen first, else the first, or none
     * chosen first when a lone `*` begins the list, in
     * `fN.opts` and, past 64 characters, on in `fN.opts2` to `fN.opts5` (joined with `,`; no part missing before one that
     * is there, none empty, none without `fN` and `fN.opts`);
     * `line` a text of 1 to 48 characters; `send` `on`, or `off` with `why`, a text of 1 to 48 characters. A missing or
     * wrong `key` is the registry's to refuse, as forged.
     */
    fun decodeFormResult(extras: Map<String, String>): FiresFormResult? {
        speaks(extras, FORM_RESULT_KEYS) ?: return null
        val call = extras["call"]?.takeIf(HandoffApi::isToken) ?: return null
        val choices = mutableListOf<FiresChoice>()
        var gap = false
        for (i in 1..MAX_CHOICES) {
            val label = extras["f$i"]
            val parts = optionParts(extras, i) ?: return null
            if (label == null && parts.isEmpty()) {
                gap = true
                continue
            }
            if (gap || label == null || parts.isEmpty()) return null
            choices += choice(label, parts.joinToString(SEPARATOR)) ?: return null
        }
        val line = extras["line"]?.let { text -> text.takeIf { NetText.isText(it, MAX_LINE) } ?: return null }
        val why = extras["why"]?.let { text -> text.takeIf { NetText.isText(it, MAX_LINE) } ?: return null }
        val send =
            when (extras["send"]) {
                "on" -> true
                "off" -> false
                else -> return null
            }
        if (!send && why == null) return null
        return FiresFormResult(call, extras["key"], FiresForm(choices, line, send, why))
    }

    /** A plugin's FIRES_FORM.result, echoing the call's key. */
    fun encode(result: FiresFormResult): Map<String, String> {
        val form = result.form
        val map =
            buildMap {
                put("v", "${HandoffApi.VERSION}")
                put("call", result.call)
                result.key?.let { put("key", it) }
                form.choices.forEachIndexed { i, choice ->
                    put("f${i + 1}", choice.label)
                    encodeOptions(choice).forEachIndexed { k, part -> put(optionsKey(i + 1, k + 1), part) }
                }
                form.line?.let { put("line", it) }
                put("send", if (form.send) "on" else "off")
                if (!form.send) form.why?.let { put("why", it) }
            }
        require(map.size <= HandoffApi.MAX_EXTRAS && map.values.all { it.length <= HandoffApi.MAX_VALUE }) { "too much for a message" }
        return map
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
                if (delivery.x.isNotEmpty()) put("x", delivery.x.joinToString(SEPARATOR))
                put("ts", "${delivery.asked}")
                delivery.by?.let { put("by", it) }
                delivery.byUid?.let { put("buid", it) }
                delivery.unit?.let { put("u", it) }
                delivery.name?.let { put("name", it) }
                delivery.lat?.let { put("lat", decimal(it)) }
                delivery.lon?.let { put("lon", decimal(it)) }
                if (delivery.mine) put("mine", "1")
            }
        require(map.size <= HandoffApi.MAX_EXTRAS && map.values.all { it.length <= HandoffApi.MAX_VALUE }) { "too much for a message" }
        return map
    }

    /**
     * ODMain's FIRES_ANSWER to the plugin that [offer] holds: the answer ([state] and [line]) to its request [id] that this
     * device asked, as `FIRES_STATUS` writes them; the offer's provider and key, and no position.
     */
    fun encode(
        offer: FiresOffer,
        id: String,
        state: RequestState,
        line: String,
    ): Map<String, String> {
        require(ConfigText.isId(id) && state in STATES && NetText.isText(line, MAX_LINE)) { "not an answer" }
        return mapOf(
            "v" to "${offer.version}",
            "provider" to offer.provider,
            "key" to offer.key,
            "id" to id,
            "s" to state.wire,
            "line" to line,
        )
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

    /** A provider asks ODMain to open the Request sheet on the item [uid] (`P.FIRES_OPEN`). */
    data class Open(
        val provider: String,
        val uid: String,
    )

    /**
     * The open and the nonce it echoes, or null unless `v` is one ODMain speaks, `provider` a provider id, `nonce` a token
     * and `uid` a [isUid]. A wrong nonce is the bridge's to refuse, as forged.
     */
    fun decodeOpen(extras: Map<String, String>): Pair<Open, String>? {
        speaks(extras, OPEN_KEYS) ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val nonce = extras["nonce"]?.takeIf(HandoffApi::isToken) ?: return null
        val uid = extras["uid"]?.takeIf(::isUid) ?: return null
        return Open(provider, uid) to nonce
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

    // A choice: its label and its options as the wire writes them, or null.
    private fun choice(
        label: String,
        text: String,
    ): FiresChoice? {
        if (!isChoiceLabel(label)) return null
        val (options, first) = options(text) ?: return null
        // The choice checks itself: 1 to 16 options, each value once.
        return try {
            FiresChoice(label, options, first)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * The options [text] writes, comma-separated `value:label`, and the index of the one chosen first: the one starting
     * with `*` (at most one), else the first; none ([FiresChoice.NONE]) when the list begins with a lone `*` (`*,a:A,b:B`),
     * and then no option starts with one. Each value is a word and each label an option's label, each value once; null
     * when [text] is not exactly that, or has no option or more than [MAX_OPTIONS]. Settings share it.
     */
    internal fun options(text: String): Pair<List<FiresOption>, Int>? {
        val all = text.split(SEPARATOR)
        val none = all.first() == DEFAULT.toString()
        val parts = if (none) all.drop(1) else all
        if (parts.isEmpty() || parts.size > MAX_OPTIONS) return null
        var first = -1
        val options =
            parts.mapIndexed { i, part ->
                val chosen = part.startsWith(DEFAULT)
                if (chosen && (first >= 0 || none)) return null
                if (chosen) first = i
                val pair = part.removePrefix(DEFAULT.toString()).split(VALUE_SEPARATOR)
                if (pair.size != 2 || !Request.isValue(pair[0]) || !isOptionLabel(pair[1])) return null
                FiresOption(pair[0], pair[1])
            }
        if (options.map { it.value }.toSet().size != options.size) return null
        return options to if (none) FiresChoice.NONE else maxOf(first, 0)
    }

    // The key of part [part] (1 to MAX_OPTION_PARTS) of choice [choice]'s options: `fN.opts`, `fN.opts2`, ...
    private fun optionsKey(
        choice: Int,
        part: Int,
    ): String = if (part == 1) "f$choice.opts" else "f$choice.opts$part"

    // Choice [choice]'s options parts as they came, in order: those present from the first on, or null when one is empty, one
    // follows a missing one, or an extra part comes without the first.
    private fun optionParts(
        extras: Map<String, String>,
        choice: Int,
    ): List<String>? {
        val present = mutableListOf<String>()
        for (part in 1..MAX_OPTION_PARTS) present += extras[optionsKey(choice, part)] ?: break
        val later = (present.size + 1..MAX_OPTION_PARTS).any { optionsKey(choice, it) in extras }
        if (later || present.any { it.isEmpty() }) return null
        return present
    }

    // [choice]'s options as the wire writes them: `value:label` joined by commas, a `*` before the one chosen first unless it
    // is the first, or a lone `*` before them all when none is, then cut at commas into parts of at most MAX_VALUE
    // characters, filled in order.
    private fun encodeOptions(choice: FiresChoice): List<String> {
        val parts = mutableListOf<String>()
        if (choice.first == FiresChoice.NONE) parts += DEFAULT.toString()
        choice.options.forEachIndexed { i, option ->
            val text = (if (i == choice.first && i != 0) DEFAULT.toString() else "") + option.value + VALUE_SEPARATOR + option.label
            require(text.length <= HandoffApi.MAX_VALUE) { "too much for a message" }
            if (parts.isNotEmpty() && parts.last().length + SEPARATOR.length + text.length <= HandoffApi.MAX_VALUE) {
                parts[parts.lastIndex] = parts.last() + SEPARATOR + text
            } else {
                parts += text
            }
        }
        require(parts.size <= MAX_OPTION_PARTS) { "too much for a message" }
        return parts
    }

    // The version of a message that has all its listed values plain and short, if ODMain speaks it.
    private fun speaks(
        extras: Map<String, String>,
        keys: Set<String>,
    ): Int? = HandoffApi.wellFormed(extras, keys)?.takeIf { it in HandoffApi.VERSION_MIN..HandoffApi.VERSION }

    // WGS 84 degrees with six places.
    private fun decimal(value: Double): String = "%.6f".format(Locale.ROOT, value)
}
