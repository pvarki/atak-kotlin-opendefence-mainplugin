package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.send.Roles
import fi.opendefence.atak.main.core.symbol.COUNTS

/** Quick SALUTE activity of an observed unit. */
enum class Activity(
    internal val wire: String,
) {
    MOVING("mov"),
    STATIONARY("sta"),
    DIGGING_IN("dig"),
    FIRING("fir"),
}

/**
 * What ODMain adds to a mark beyond standard CoT. The symbol travels in the standard `<__milicon id='…'/>` code, so
 * plain TAK clients draw the same thing.
 */
data class Observation(
    /** How many, 1 to 999. */
    val count: Int? = null,
    val activity: Activity? = null,
    /** Direction of movement in degrees true, 0 to 359. */
    val heading: Int? = null,
    /** Who drew the mark and keeps it up to date: a callsign. */
    val owner: String? = null,
    /** The ORBAT unit the mark belongs to: its id. */
    val unit: String? = null,
) {
    init {
        require(count == null || count in COUNTS) { "count out of range" }
        require(heading == null || heading in 0..359) { "heading out of range" }
        require(owner == null || ConfigText.isLabel(owner)) { "owner is a callsign" }
        require(unit == null || ConfigText.isId(unit)) { "unit is an ORBAT id" }
    }
}

/**
 * The ODMain CoT detail, `<__odmain v='1' k='obs' …/>`, as a plain attribute map: `:app` converts ATAK's CotDetail to
 * and from it, so `:core` never parses XML. Decoding is an allow-list: unknown keys are ignored and never copied
 * anywhere, and any malformed value rejects the whole detail with null. It never throws.
 */
object OdmainDetail {
    const val NAME = "__odmain"

    /**
     * `r` on `obs`: the ATAK roles a copy was sent to, set only on the copy sent to the phones holding them. The sender's
     * word, for the receiver's map label and nothing else; never part of the mark, so never sent on, and read apart from
     * it: a malformed `r` is dropped alone, so a role a later ATAK adds never costs an older receiver the mark.
     */
    const val ROLES = "r"
    private const val VERSION = "1"
    private const val OBSERVATION = "obs"
    private const val REQUEST = "req"
    private const val ANSWER = "ans"
    private const val MAX_ATTRIBUTES = 16
    private const val MAX_VALUE_LENGTH = 64
    private const val SEPARATOR = ","

    fun encode(request: Request): Map<String, String> =
        mapOf("v" to VERSION, "k" to REQUEST, "id" to request.id, "r" to request.topic.token, "t" to request.target)

    fun encode(answer: Answer): Map<String, String> =
        mapOf(
            "v" to VERSION,
            "k" to ANSWER,
            "id" to answer.requestId,
            "s" to answer.state.wire,
        )

    fun decodeRequest(attributes: Map<String, String>): Request? {
        if (!wellFormed(attributes, REQUEST)) return null
        val id = attributes["id"]?.takeIf(ConfigText::isId) ?: return null
        val topic = Topic.parse(attributes["r"]) ?: return null
        val target = attributes["t"]?.takeIf(::isUid) ?: return null
        return Request(id, topic, target)
    }

    /** SENT is never an answer: only the requester's own device sets it. */
    fun decodeAnswer(attributes: Map<String, String>): Answer? {
        if (!wellFormed(attributes, ANSWER)) return null
        val id = attributes["id"]?.takeIf(ConfigText::isId) ?: return null
        val state = RequestState.entries.firstOrNull { it.wire == attributes["s"] && it != RequestState.SENT } ?: return null
        return Answer(id, state)
    }

    private fun wellFormed(
        attributes: Map<String, String>,
        kind: String,
    ): Boolean =
        attributes.size <= MAX_ATTRIBUTES &&
            attributes.values.none { it.length > MAX_VALUE_LENGTH } &&
            attributes["v"] == VERSION &&
            attributes["k"] == kind

    fun encode(observation: Observation): Map<String, String> =
        buildMap {
            put("v", VERSION)
            put("k", OBSERVATION)
            observation.count?.let { put("n", it.toString()) }
            observation.activity?.let { put("a", it.wire) }
            observation.heading?.let { put("h", it.toString()) }
            observation.owner?.let { put("o", it) }
            observation.unit?.let { put("u", it) }
        }

    fun decodeObservation(attributes: Map<String, String>): Observation? {
        if (!wellFormed(attributes, OBSERVATION)) return null
        val count = attributes["n"]?.let { number(it, COUNTS) ?: return null }
        val activity = attributes["a"]?.let { wire -> Activity.entries.firstOrNull { it.wire == wire } ?: return null }
        val heading = attributes["h"]?.let { number(it, 0..359) ?: return null }
        val owner = attributes["o"]?.let { it.takeIf(ConfigText::isLabel) ?: return null }
        val unit = attributes["u"]?.let { it.takeIf(ConfigText::isId) ?: return null }
        return Observation(count, activity, heading, owner, unit)
    }

    /** [roles], known ATAK roles each once, as [ROLES] carries them: comma-separated, e.g. `HQ,Medic`. */
    fun encodeRoles(roles: List<String>): String {
        require(roles.isNotEmpty() && roles.all(Roles::isRole) && roles.distinct() == roles) { "known roles, once each" }
        return roles.joinToString(SEPARATOR)
    }

    /** The roles [text] names as [ROLES] carries them, or null unless each is a known ATAK role, once. */
    fun decodeRoles(text: String): List<String>? = text.split(SEPARATOR).takeIf { it.all(Roles::isRole) && it.distinct() == it }

    /** [text] as a number in [range]: digits only, no sign, spaces or leading plus, and at most three of them. */
    internal fun number(
        text: String,
        range: IntRange,
    ): Int? = text.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt()?.takeIf { it in range }
}
