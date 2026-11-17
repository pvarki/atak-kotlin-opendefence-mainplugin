package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.orbat.Orbat

/** How a `P.UNIT_PICK` ends: the user [PICKED] a unit, closed the picker ([CANCEL]), or ODMain had no screen for it ([BUSY]). */
enum class PickState(
    val wire: String,
) {
    PICKED("picked"),
    CANCEL("cancel"),
    BUSY("busy"),
}

/**
 * The units messages of the in-ATAK API (`contract/IN-ATAK.md`, Units), as plain extras maps, decoded as [HandoffApi]
 * decodes the hand-off's: only the listed keys, each a plain short value; a missing or malformed one rejects the whole
 * message with null, and any other key is ignored. Every value ODMain emits is checked against the contract's grammar
 * first, so it never sends a malformed extra. It never throws on what it decodes.
 */
object UnitApi {
    const val UNIT = HandoffApi.PREFIX + "UNIT"
    const val UNIT_RESULT = "$UNIT.result"
    const val PICK = HandoffApi.PREFIX + "UNIT_PICK"
    const val PICK_RESULT = "$PICK.result"
    const val CHANGED = HandoffApi.PREFIX + "UNITS_CHANGED"

    /** The extras `:app` copies from each message ODMain receives. */
    val UNIT_KEYS = setOf("v", "id", "unit")
    val PICK_KEYS = setOf("v", "id", "nonce", "title", "under", "at", "mine")

    /** `unit` for this device's own unit, in place of an ORBAT id. */
    const val MINE = "mine"

    /** The most units above a unit that a reply names. */
    const val MAX_UP = 8

    /** The most UNITs ODMain answers in a second. */
    const val RATE_PER_S = 50

    /** The longest designation path, and the longest picker title. */
    private const val MAX_PATH = 64
    private const val MAX_TITLE = ConfigText.MAX_LABEL
    private const val BUILTIN = "builtin"
    private val SIDC = Regex("[0-9]{20}")
    private val SETUP = Regex("[a-z0-9]{8}:(0|[1-9][0-9]{0,17})")

    /** A question about [unit], an ORBAT id or [MINE], under the caller's call [id]. */
    data class Ask(
        val id: String,
        val unit: String,
    )

    /** A request to pick a unit: [mine] makes the pick this device's My unit. */
    data class Pick(
        val id: String,
        val title: String,
        val under: String?,
        val at: String?,
        val mine: Boolean,
    )

    /** What ODMain says about a unit: its id, designation path, APP-6D code and the ids above it, nearest first. */
    data class Answer(
        val unit: String,
        val path: String,
        val sidc: String,
        val up: List<String>,
    ) {
        init {
            require(isUnit(unit) && NetText.isText(path, MAX_PATH) && SIDC.matches(sidc)) { "not a unit's answer" }
            require(up.size <= MAX_UP && up.all(::isUnit)) { "not the units above" }
        }
    }

    /** The question, or null unless `v` is 1, `id` a token and `unit` an ORBAT id or [MINE]. */
    fun decodeUnit(extras: Map<String, String>): Ask? {
        if (HandoffApi.wellFormed(extras, UNIT_KEYS) != HandoffApi.VERSION) return null
        val id = extras["id"]?.takeIf(HandoffApi::isToken) ?: return null
        val unit = extras["unit"]?.takeIf(::isUnit) ?: return null
        return Ask(id, unit)
    }

    /**
     * The pick and the nonce it echoes, or null unless `v` is 1, `id` and `nonce` are tokens, `title` a text, `under`
     * and `at` ORBAT ids when present and `mine` absent or `1`. A wrong nonce is the bridge's to refuse, as forged.
     */
    fun decodePick(extras: Map<String, String>): Pair<Pick, String>? {
        if (HandoffApi.wellFormed(extras, PICK_KEYS) != HandoffApi.VERSION) return null
        val id = extras["id"]?.takeIf(HandoffApi::isToken) ?: return null
        val nonce = extras["nonce"]?.takeIf(HandoffApi::isToken) ?: return null
        val title = extras["title"]?.takeIf { NetText.isText(it, MAX_TITLE) } ?: return null
        val under = extras["under"]?.let { it.takeIf(::isUnit) ?: return null }
        val at = extras["at"]?.let { it.takeIf(::isUnit) ?: return null }
        val mine =
            when (extras["mine"]) {
                null -> false
                "1" -> true
                else -> return null
            }
        return Pick(id, title, under, at, mine) to nonce
    }

    /** ODMain's answer to the UNIT [id] that asked about [asked]: without an [answer], the unit is not in the ORBAT. */
    fun unitResult(
        id: String,
        asked: String,
        setup: String,
        answer: Answer?,
    ): Map<String, String> {
        require(HandoffApi.isToken(id) && isUnit(asked) && isSetup(setup)) { "not an id, a unit and a setup" }
        return buildMap {
            put("v", "${HandoffApi.VERSION}")
            put("id", id)
            put("asked", asked)
            put("setup", setup)
            answer?.let {
                put("unit", it.unit)
                put("path", it.path)
                put("sidc", it.sidc)
                it.up.forEachIndexed { i, above -> put("up${i + 1}", above) }
            }
        }
    }

    /** ODMain's answer to the UNIT_PICK [id]: with [PickState.PICKED], the unit picked and the [setup] in use. */
    fun pickResult(
        id: String,
        state: PickState,
        setup: String?,
        answer: Answer?,
    ): Map<String, String> {
        require(HandoffApi.isToken(id)) { "not an id" }
        val base = mapOf("v" to "${HandoffApi.VERSION}", "id" to id, "state" to state.wire)
        if (state != PickState.PICKED) return base
        require(answer != null && setup != null && isSetup(setup)) { "a pick names its unit and setup" }
        return base + mapOf("unit" to answer.unit, "path" to answer.path, "sidc" to answer.sidc, "setup" to setup)
    }

    /** ODMain's UNITS_CHANGED: the [setup] now in use. */
    fun changed(setup: String): Map<String, String> {
        require(isSetup(setup)) { "not a setup" }
        return mapOf("v" to "${HandoffApi.VERSION}", "setup" to setup)
    }

    /** The setup in use: `<setup id>:<version>`, or `builtin` for the built-in one, which has neither. */
    fun setupLabel(
        setupId: String?,
        version: Long?,
    ): String = if (setupId == null || version == null) BUILTIN else "$setupId:$version"

    /**
     * What ODMain says about unit [id] of [orbat]: its designation path ([Orbat.label], cut to 64 characters), its
     * APP-6D code and the ids above it, nearest first and at most [MAX_UP]. Null when [id] is not in it, or when its
     * path is no text a provider may take: no answer, never a malformed one. An ORBAT keeps only ids of the unit
     * grammar and symbols of 20 digits, which [Answer] checks again.
     */
    fun answer(
        orbat: Orbat,
        id: String?,
    ): Answer? {
        val unit = orbat.unit(id) ?: return null
        val path = orbat.label(unit).take(MAX_PATH).takeIf { NetText.isText(it, MAX_PATH) } ?: return null
        return Answer(
            unit.id,
            path,
            unit.symbol.sidc,
            orbat
                .ancestors(unit)
                .asReversed()
                .take(MAX_UP)
                .map { it.id },
        )
    }

    /** The units [id] and under it, as an ORBAT of their own for a picker, or null when [id] is not in [orbat]. */
    fun under(
        orbat: Orbat,
        id: String,
    ): Orbat? = orbat.unit(id)?.let { orbat.subtree(id) }

    /** Whether [s] is an ORBAT id, `[A-Za-z0-9._-]{1,32}`: the grammar of `unit`. */
    fun isUnit(s: String): Boolean = ConfigText.isId(s)

    internal fun isSetup(s: String): Boolean = s == BUILTIN || SETUP.matches(s)
}

/**
 * At most [perSecond] units questions in each whole second of a monotonic clock: [allow] says false for the rest of
 * the second once the count is used up, and counts again from the next. Not thread-safe.
 */
class UnitRate(
    private val perSecond: Int = UnitApi.RATE_PER_S,
) {
    private var second = Long.MIN_VALUE
    private var count = 0

    /** Counts a question at [nowMs], monotonic milliseconds: whether ODMain answers it. */
    fun allow(nowMs: Long): Boolean {
        val now = Math.floorDiv(nowMs, MS_PER_S)
        if (now != second) {
            second = now
            count = 0
        }
        if (count >= perSecond) return false
        count++
        return true
    }

    private companion object {
        const val MS_PER_S = 1_000L
    }
}
