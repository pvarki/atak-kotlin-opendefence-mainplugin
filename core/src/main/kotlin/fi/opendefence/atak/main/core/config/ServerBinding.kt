package fi.opendefence.atak.main.core.config

/**
 * A TAK server ATAK lists as connected: its [connectString], and the [host] it names when it is over ssl, which `:app`
 * reads with ATAK's parser. Either is null when there is none.
 */
class ConnectedServer(
    val connectString: String?,
    val host: String?,
)

/** The server ODMain calls: ATAK's [connectString] for it and its ssl [host]. */
data class ServerTarget(
    val connectString: String,
    val host: String,
)

/**
 * What a look at the connected servers, or the user's word to use the one that waits, decided: the [target] to call (null
 * for none), the connect string that [waiting] is now for the user's word (null for none), whether to [bind] the target and
 * save it, and whether to [logWaiting], that another server waits, which only a server new to waiting asks for.
 */
data class ServerStep(
    val target: ServerTarget?,
    val waiting: String?,
    val bind: Boolean,
    val logWaiting: Boolean,
)

/**
 * Which TAK server ODMain calls, so that a server a preference import adds or swaps in gets no call and hands out no setup:
 * trust on first use. The one connected server over ssl is bound when ODMain first calls; another one later gets no call
 * and waits until the user says to use it ([rebind]). None or several connected, or one not over ssl, give none. The binding
 * itself, the connect string kept in ATAK's private files, is `:app`'s; this only decides, from what it is told.
 */
object ServerBinding {
    /**
     * What to do with the [connected] servers, given the [bound] connect string (null before the first call) and the one
     * [waiting] for the user's word. The target is the only connected server when it is over ssl and is the bound one, or
     * when nothing is bound yet, which binds it; another one waits and gets no call.
     */
    fun look(
        connected: List<ConnectedServer>,
        bound: String?,
        waiting: String?,
    ): ServerStep {
        val only = connected.singleOrNull()
        val connectString = only?.connectString
        val host = only?.host
        // Asked again once one server is connected.
        if (connectString == null || host == null) return ServerStep(null, null, bind = false, logWaiting = false)
        val target = ServerTarget(connectString, host)
        return when (bound) {
            null -> ServerStep(target, waiting, bind = true, logWaiting = false)
            connectString -> ServerStep(target, null, bind = false, logWaiting = false)
            else -> ServerStep(null, connectString, bind = false, logWaiting = waiting != connectString)
        }
    }

    /**
     * The user said to use [shown], the connect string the menu showed as waiting: it is bound only if it is still the one
     * [waiting]. Another server may have taken its place since the menu showed it, and that one waits for its own word.
     */
    fun rebind(
        shown: String,
        waiting: String?,
    ): ServerStep =
        if (waiting == shown) {
            ServerStep(null, null, bind = true, logWaiting = false)
        } else {
            ServerStep(null, waiting, bind = false, logWaiting = false)
        }

    /**
     * The setup a phone uses: [stored], the last setup it accepted with the connect string of the server it came from,
     * while that is the [bound] one (null before the first call), else [Setup.BUILT_IN]. So a setup taken from one
     * server is not used once ODMain is bound to another, and is used again once ODMain is bound back to that one.
     */
    fun setupInUse(
        stored: Pair<String, Setup>?,
        bound: String?,
    ): Setup = stored?.takeIf { it.first == bound }?.second ?: Setup.BUILT_IN

    /**
     * Whether a setup from [server] is the first after another server's: [stored], the last setup the phone accepted
     * with the connect string of the server it came from, came from another one. Then no unit of that server's ORBAT
     * carries over as My unit, by id or by designation path ([Arrival.card]).
     */
    fun fromAnotherServer(
        stored: Pair<String, Setup>?,
        server: String,
    ): Boolean = stored != null && stored.first != server

    /** The binding read from the file's [text]: trimmed, and none unless it parses, as [hostOf] says, to an ssl host. */
    fun stored(
        text: String?,
        hostOf: (String) -> String?,
    ): String? = text?.trim()?.takeIf { hostOf(it) != null }
}
