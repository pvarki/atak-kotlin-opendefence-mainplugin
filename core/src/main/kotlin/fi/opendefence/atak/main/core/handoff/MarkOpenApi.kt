package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.isUid

/** A provider asks ODMain to open the marker popup at a point (`P.MARK_OPEN`), saying [line] under its title. */
data class MarkOpen(
    val provider: String,
    /** A token, the plugin's name for this ask, echoed in the result. */
    val call: String,
    /** WGS 84 degrees, -90 to 90. */
    val lat: Double,
    /** WGS 84 degrees, -180 to 180. */
    val lon: Double,
    /** A text of 1 to [MarkOpenApi.MAX_LINE] characters. */
    val line: String,
    /** Metres above the WGS 84 ellipsoid, -14000 to 76000, or null when the plugin gave none. */
    val hae: Double? = null,
    /** The radius round the point that holds the true spot 9 times in 10, whole metres, 0 to 9999, or null when none. */
    val ce: Int? = null,
) {
    init {
        require(Offer.isProvider(provider) && HandoffApi.isToken(call)) { "not a provider and a call" }
        require(lat in -MarkOpenApi.MAX_LAT..MarkOpenApi.MAX_LAT && lon in -MarkOpenApi.MAX_LON..MarkOpenApi.MAX_LON) { "not a point" }
        require(NetText.isText(line, MarkOpenApi.MAX_LINE)) { "not a line" }
        // A range check also refuses NaN and the infinities.
        require(hae == null || hae in MarkOpenApi.MIN_HAE..MarkOpenApi.MAX_HAE) { "not a height" }
        require(ce == null || ce in 0..MarkOpenApi.MAX_CE) { "not an error radius" }
    }
}

/** What became of a `P.MARK_OPEN`, as ODMain tells every plugin. */
enum class MarkOpenState(
    internal val wire: String,
) {
    /** The user placed the mark. */
    PLACED("placed"),

    /** The user closed the popup without placing. */
    CANCELLED("cancelled"),

    /** Draw mode, the pen or one of ODMain's sheets was up, and nothing opened. */
    BUSY("busy"),
}

/** ODMain's answer to the [call]: its [state] and, for a mark placed as one mark, its [uid]. Never a position. */
data class MarkOpenResult(
    val call: String,
    val state: MarkOpenState,
    val uid: String? = null,
) {
    init {
        require(HandoffApi.isToken(call)) { "not a call" }
        require(uid == null || (state == MarkOpenState.PLACED && isUid(uid))) { "a uid only for a mark placed" }
    }
}

/**
 * The marker popup messages of the in-ATAK API (`contract/IN-ATAK.md`, `P.MARK_OPEN`), as plain extras maps, decoded as
 * [FiresApi] decodes its opens: only the listed keys, each a plain short value; a missing or malformed one rejects the
 * whole message with null, and any other key is ignored. The one exception is the optional `hae` and `ce`: one that is
 * malformed or out of range is left out ([leftOut]), so every message an ODMain that reads neither would open still
 * opens. The echoed `nonce` passes on as it came, for the bridge to refuse as forged. Decoding never throws.
 */
object MarkOpenApi {
    const val OPEN = HandoffApi.PREFIX + "MARK_OPEN"
    const val RESULT = "$OPEN.result"

    /** A line under the popup's title: a text of 1 to 48 characters. */
    const val MAX_LINE = FiresApi.MAX_LINE
    internal const val MAX_LAT = 90.0
    internal const val MAX_LON = 180.0

    /** The heights ATAK holds valid, metres: past them it sends a mark on without its height. */
    internal const val MIN_HAE = -14_000.0
    internal const val MAX_HAE = 76_000.0

    /** The widest error radius, whole metres: four digits. */
    internal const val MAX_CE = 9_999

    // What every open carries. `hae` and `ce` are read apart from these.
    private val REQUIRED_KEYS = setOf("v", "provider", "nonce", "call", "lat", "lon", "line")

    /** The extras `:app` copies from each message ODMain receives. */
    val OPEN_KEYS = REQUIRED_KEYS + setOf("hae", "ce")

    // Plain decimal degrees: no exponent, no sign but a minus, no NaN or infinity; up to the 6 places the contract writes.
    private val DEGREES = Regex("-?[0-9]{1,3}(\\.[0-9]{1,6})?")
    private val HAE = Regex("-?[0-9]{1,5}(\\.[0-9])?")
    private val CE = Regex("[0-9]{1,4}")

    /**
     * The open and the nonce it echoes, or null unless `v` is one ODMain speaks, `provider` a provider id, `nonce` and
     * `call` tokens, `lat` and `lon` plain decimals in range and `line` a text of 1 to 48 characters. `hae` and `ce` are
     * read when they are given and well formed, and one that is not is left out.
     */
    fun decodeOpen(extras: Map<String, String>): Pair<MarkOpen, String>? {
        val version = HandoffApi.wellFormed(extras, REQUIRED_KEYS) ?: return null
        if (version !in HandoffApi.VERSION_MIN..HandoffApi.VERSION) return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val nonce = extras["nonce"]?.takeIf(HandoffApi::isToken) ?: return null
        val call = extras["call"]?.takeIf(HandoffApi::isToken) ?: return null
        val lat = degrees(extras["lat"], MAX_LAT) ?: return null
        val lon = degrees(extras["lon"], MAX_LON) ?: return null
        val line = extras["line"]?.takeIf { NetText.isText(it, MAX_LINE) } ?: return null
        val hae = extras["hae"]?.takeIf(HAE::matches)?.toDouble()?.takeIf { it in MIN_HAE..MAX_HAE }
        val ce = extras["ce"]?.takeIf(CE::matches)?.toInt()
        return MarkOpen(provider, call, lat, lon, line, hae, ce) to nonce
    }

    /** Whether [extras] held a `hae` or a `ce` that [open] left out: the bridge counts it for the AUDIT log. */
    fun leftOut(
        extras: Map<String, String>,
        open: MarkOpen,
    ): Boolean = (extras["hae"] != null && open.hae == null) || (extras["ce"] != null && open.ce == null)

    /** ODMain's `P.MARK_OPEN.result`: `v`, `call`, `state` and, when a mark was placed as one mark, its `uid`. */
    fun encode(result: MarkOpenResult): Map<String, String> =
        buildMap {
            put("v", "${HandoffApi.VERSION}")
            put("call", result.call)
            put("state", result.state.wire)
            result.uid?.let { put("uid", it) }
        }

    private fun degrees(
        text: String?,
        limit: Double,
    ): Double? = text?.takeIf(DEGREES::matches)?.toDouble()?.takeIf { it in -limit..limit }
}
