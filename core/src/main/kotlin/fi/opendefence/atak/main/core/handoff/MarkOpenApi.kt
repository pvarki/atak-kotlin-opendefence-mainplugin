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
) {
    init {
        require(Offer.isProvider(provider) && HandoffApi.isToken(call)) { "not a provider and a call" }
        require(lat in -MarkOpenApi.MAX_LAT..MarkOpenApi.MAX_LAT && lon in -MarkOpenApi.MAX_LON..MarkOpenApi.MAX_LON) { "not a point" }
        require(NetText.isText(line, MarkOpenApi.MAX_LINE)) { "not a line" }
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
 * whole message with null, and any other key is ignored. The echoed `nonce` passes on as it came, for the bridge to refuse
 * as forged. Decoding never throws.
 */
object MarkOpenApi {
    const val OPEN = HandoffApi.PREFIX + "MARK_OPEN"
    const val RESULT = "$OPEN.result"

    /** A line under the popup's title: a text of 1 to 48 characters. */
    const val MAX_LINE = FiresApi.MAX_LINE
    internal const val MAX_LAT = 90.0
    internal const val MAX_LON = 180.0

    /** The extras `:app` copies from each message ODMain receives. */
    val OPEN_KEYS = setOf("v", "provider", "nonce", "call", "lat", "lon", "line")

    // Plain decimal degrees: no exponent, no sign but a minus, no NaN or infinity; up to the 6 places the contract writes.
    private val DEGREES = Regex("-?[0-9]{1,3}(\\.[0-9]{1,6})?")

    /**
     * The open and the nonce it echoes, or null unless `v` is one ODMain speaks, `provider` a provider id, `nonce` and
     * `call` tokens, `lat` and `lon` plain decimals in range and `line` a text of 1 to 48 characters.
     */
    fun decodeOpen(extras: Map<String, String>): Pair<MarkOpen, String>? {
        val version = HandoffApi.wellFormed(extras, OPEN_KEYS) ?: return null
        if (version !in HandoffApi.VERSION_MIN..HandoffApi.VERSION) return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        val nonce = extras["nonce"]?.takeIf(HandoffApi::isToken) ?: return null
        val call = extras["call"]?.takeIf(HandoffApi::isToken) ?: return null
        val lat = degrees(extras["lat"], MAX_LAT) ?: return null
        val lon = degrees(extras["lon"], MAX_LON) ?: return null
        val line = extras["line"]?.takeIf { NetText.isText(it, MAX_LINE) } ?: return null
        return MarkOpen(provider, call, lat, lon, line) to nonce
    }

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
