package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.send.Roles
import fi.opendefence.atak.main.core.symbol.COUNTS

/** What an observed unit is doing: a SALUTE report's Activity (size, activity, location, unit, time, equipment). */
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
    /**
     * The ORBAT unit the mark belongs to: its id. On a hostile, unknown or neutral mark, the unit that reported it, set
     * once when it is placed and carried on by every copy: `u` in `contract/README.md`.
     */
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

    /**
     * `t` on `obs`: when the mark was placed, epoch seconds. ODMain sets it as it places a mark, an edit keeps it and
     * every copy carries it on ([carried]), so a receiver ages the mark from it. The sender's word, as CoT `start` is;
     * read apart from the mark like [ROLES], so one outside [decodePlaced]'s window is dropped alone.
     */
    const val PLACED = "t"

    /** `k` of a mark's own detail: an observation. */
    const val OBSERVATION = "obs"

    /**
     * The attributes an observation carries for the mark itself, all that [encode] writes and [decodeObservation] reads:
     * version, kind, count, activity, heading, owner and unit. [ROLES] and [PLACED] are read apart.
     */
    val OBSERVATION_KEYS: List<String> = listOf("v", "k", "n", "a", "h", "o", "u")

    /** The attributes a request carries, after `v`: all that [encode] writes for one and an item keeps. */
    val REQUEST_KEYS: List<String> = listOf("k", "id", "r", "t", "g", "to", "x", "ts", "u")

    /** The attributes an answer carries, after `v`: all that [encode] writes for one and an item keeps. */
    val ANSWER_KEYS: List<String> = listOf("k", "id", "s", "l", "by")
    private const val VERSION = "1"
    private const val REQUEST = "req"
    private const val ANSWER = "ans"
    private const val AREA = "area"
    private const val MAX_ATTRIBUTES = 16
    private const val MAX_VALUE_LENGTH = 64
    private const val SEPARATOR = ","
    private const val SECOND_MS = 1_000L
    private const val MAX_SECONDS_DIGITS = 12
    private const val PLACED_BEFORE_MS = 30 * 24 * 60 * 60 * SECOND_MS
    private const val PLACED_AFTER_MS = 60 * SECOND_MS

    // What a relay may add to a copy's CoT time, as TAK Server stamps its own as it relays (seen: 6 s).
    private const val RELAY_MS = 60 * SECOND_MS

    /**
     * [request] as `<__odmain>` carries it: `to` always, `g` only for an area, `x` only when the plugin showed choices,
     * `ts` when it has an asking time, `u` when it has a unit.
     */
    fun encode(request: Request): Map<String, String> =
        buildMap {
            put("v", VERSION)
            put("k", REQUEST)
            put("id", request.id)
            put("r", request.topic.token)
            put("t", request.target)
            if (request.area) put("g", AREA)
            put("to", request.to)
            if (request.x.isNotEmpty()) put("x", request.x.joinToString(SEPARATOR))
            request.asked?.let { put("ts", it.toString()) }
            request.unit?.let { put("u", it) }
        }

    /** [answer] as `<__odmain>` carries it: the request's `id`, the new state `s`, the plugin's line `l` and label `by`. */
    fun encode(answer: Answer): Map<String, String> =
        mapOf(
            "v" to VERSION,
            "k" to ANSWER,
            "id" to answer.requestId,
            "s" to answer.state.wire,
            "l" to answer.line,
            "by" to answer.by,
        )

    /** Whether [attributes] name a request, to be read by [decodeRequest]; a malformed one is dropped and counted. */
    fun isRequest(attributes: Map<String, String>): Boolean = attributes["k"] == REQUEST

    /** Whether [attributes] name an answer, to be read by [decodeAnswer]; a malformed one is dropped and counted. */
    fun isAnswer(attributes: Map<String, String>): Boolean = attributes["k"] == ANSWER

    /**
     * The request [attributes] carry, or null if any known value is malformed or a word unknown: `to` is a provider and
     * required, `x` is 1 to [Request.MAX_VALUES] comma-separated values of a plugin's ([Request.isValue]) and absent when
     * it showed none, `g` absent as a mark and its only word is `area`. `ts` is read apart as [decodePlaced] reads an `obs`'s `t`, against the copy's CoT time
     * [timeMs]: one outside its window, or with no [timeMs], is dropped alone and the request kept without it. `u`, the
     * asker's unit, is an ORBAT id, absent when unset: a malformed one drops the whole detail.
     */
    fun decodeRequest(
        attributes: Map<String, String>,
        timeMs: Long? = null,
    ): Request? {
        if (!wellFormed(attributes, REQUEST)) return null
        val id = attributes["id"]?.takeIf(ConfigText::isId) ?: return null
        val topic = Topic.parse(attributes["r"]) ?: return null
        val target = attributes["t"]?.takeIf(::isUid) ?: return null
        val area = attributes["g"]?.let { if (it == AREA) true else return null } ?: false
        val to = attributes["to"]?.takeIf(::isProvider) ?: return null
        val x = attributes["x"]?.let { text -> text.split(SEPARATOR).takeIf(Request::isValues) ?: return null }.orEmpty()
        val asked = attributes["ts"]?.let { text -> timeMs?.let { decodePlaced(text, it) } }?.div(SECOND_MS)
        val unit = attributes["u"]?.let { it.takeIf(ConfigText::isId) ?: return null }
        return Request(id, topic, target, to, x, asked, unit, area)
    }

    /**
     * The answer [attributes] carry, or null if any known value is malformed or missing: `l` and `by` are texts
     * ([NetText.isText]) of 1 to 48 and 1 to 24 characters. SENT is never an answer: only the requester's own device
     * sets it.
     */
    fun decodeAnswer(attributes: Map<String, String>): Answer? {
        if (!wellFormed(attributes, ANSWER)) return null
        val id = attributes["id"]?.takeIf(ConfigText::isId) ?: return null
        val state = RequestState.entries.firstOrNull { it.wire == attributes["s"] && it != RequestState.SENT } ?: return null
        val line = attributes["l"]?.takeIf { NetText.isText(it, Answer.MAX_LINE) } ?: return null
        val by = attributes["by"]?.takeIf { NetText.isText(it, Answer.MAX_BY) } ?: return null
        return Answer(id, state, line, by)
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

    /** [epochMs], a placing time, as [PLACED] carries it: whole seconds. */
    fun encodePlaced(epochMs: Long): String {
        require(epochMs >= 0) { "a time since 1970" }
        return (epochMs / SECOND_MS).toString()
    }

    /**
     * The placing time, epoch milliseconds, that [text] gives on a copy whose CoT `time` is [timeMs]: null unless it is
     * ASCII digits within 30 days before [timeMs] to 60 s after it.
     */
    fun decodePlaced(
        text: String,
        timeMs: Long,
    ): Long? = seconds(text)?.takeIf { it in timeMs - PLACED_BEFORE_MS..timeMs + PLACED_AFTER_MS }

    /**
     * The placing time, epoch milliseconds, that a copy whose CoT `time` is [timeMs] carries for a mark whose kept
     * [PLACED] is [text]: never later than [timeMs], and an older one than [decodePlaced] takes brought up to a minute
     * inside its window, so a mark kept past 30 days still reads old on a receiver, never fresh, even through a relay
     * that stamps a later CoT `time`. Null unless [text] is ASCII digits.
     */
    fun carried(
        text: String,
        timeMs: Long,
    ): Long? = seconds(text)?.let { minOf(maxOf(it, timeMs - PLACED_BEFORE_MS + RELAY_MS), timeMs) }?.takeIf { it >= 0 }

    // [text], epoch seconds, in milliseconds: null unless it is ASCII digits, at most [MAX_SECONDS_DIGITS] of them.
    private fun seconds(text: String): Long? =
        text.takeIf { it.length in 1..MAX_SECONDS_DIGITS && it.all { c -> c in '0'..'9' } }?.toLong()?.times(SECOND_MS)

    /**
     * When a copy's mark was seen, epoch milliseconds, for its age and Stale: at its valid [placed] time, never after
     * its CoT [time]; else at its CoT [start], else its [time], which ATAK stamps as it sends the copy.
     */
    fun seen(
        placed: Long?,
        start: Long?,
        time: Long?,
    ): Long? = placed?.let { minOf(it, time ?: it) } ?: start ?: time

    /** [text] as a number in [range]: digits only, no sign, spaces or leading plus, and at most three of them. */
    internal fun number(
        text: String,
        range: IntRange,
    ): Int? = text.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt()?.takeIf { it in range }
}
