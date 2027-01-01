package fi.opendefence.atak.main.server

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.comms.NetConnectString
import fi.opendefence.atak.main.config.privateFile
import fi.opendefence.atak.main.config.readCapped
import fi.opendefence.atak.main.config.writeWhole
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.ConnectedServer
import fi.opendefence.atak.main.core.config.ServerBinding
import java.io.IOException

/**
 * The TAK server ODMain calls: the one connected server, over ssl, and only while it is the bound one. The first is
 * bound when ODMain first calls. Another one later gets no call until the user says to use it ([pending], [rebind]), so
 * a server that a preference import adds or swaps in gets no call and hands out no setup. The binding is kept in ATAK's
 * private files, where a preference import cannot write. `:core`'s [ServerBinding] decides; this reads ATAK's servers and
 * connect strings, keeps the file and the lock, and writes the audit lines. Safe on any thread.
 */
internal class BoundServer(
    private val log: PluginLog,
) {
    /** Where to call: the host, and ATAK's connect string for it. */
    class Target(
        val host: String,
        val connectString: String,
    )

    private val file = privateFile(NAME)
    private var bound: String? = read()
    private var waiting: String? = null

    /** The bound server's host, or null before the first call. */
    @get:Synchronized
    val boundHost: String? get() = bound?.let(::host)

    /** The bound server's connect string, or null before the first call: what a feed read from it names as its server. */
    @get:Synchronized
    val boundConnectString: String? get() = bound

    /** A connected server that is not the bound one, while there is one: the menu asks about it. */
    @get:Synchronized
    val pending: Target? get() = waiting?.let { connectString -> host(connectString)?.let { Target(it, connectString) } }

    /** Whether the bound server is connected now, among others or not. Changes nothing, unlike [target]. */
    @Synchronized
    fun connected(): Boolean {
        val bound = bound ?: return false
        return CotMapComponent.getInstance()?.servers?.any { it.isConnected && it.connectString == bound } == true
    }

    /** The server to call now, or null: none or several connected, not over ssl, or not the bound one. */
    @Synchronized
    fun target(): Target? {
        val connected =
            CotMapComponent
                .getInstance()
                ?.servers
                ?.filter { it.isConnected }
                .orEmpty()
                .map { server -> ConnectedServer(server.connectString, server.connectString?.let(::host)) }
        val step = ServerBinding.look(connected, bound, waiting)
        waiting = step.waiting
        if (step.logWaiting) log.audit("another TAK server is connected; ODMain calls it once the user says so")
        val target = step.target ?: return null
        if (step.bind) bind(target.connectString)
        return Target(target.host, target.connectString)
    }

    /**
     * Binds [shown], the connect string of the [pending] server the user said to use, if it is still the one waiting.
     * Whether it was: another server may have taken its place since the menu showed it, and that one waits for its own
     * word.
     */
    @Synchronized
    fun rebind(shown: String): Boolean {
        val step = ServerBinding.rebind(shown, waiting)
        waiting = step.waiting
        if (step.bind) bind(shown)
        return step.bind
    }

    private fun bind(connectString: String) {
        bound = connectString
        write(connectString)
        log.audit("TAK server bound for ODMain's calls")
    }

    // The host of an ssl connect string, else null.
    private fun host(connectString: String): String? {
        val address = NetConnectString.fromString(connectString) ?: return null
        return address.host?.takeIf { address.proto == SSL && it.isNotEmpty() }
    }

    private fun read(): String? =
        try {
            if (file.isFile) ServerBinding.stored(readCapped(file, MAX_BYTES), ::host) else null
        } catch (_: IOException) {
            null
        }

    // Aside, then renamed into place: never half a file.
    private fun write(text: String) {
        writeWhole(file, text.toByteArray(Charsets.UTF_8))
    }

    private companion object {
        const val SSL = "ssl"
        const val NAME = "server.txt"
        const val MAX_BYTES = 512
    }
}
