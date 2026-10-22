package fi.opendefence.atak.main.server

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.comms.NetConnectString
import fi.opendefence.atak.main.core.PluginLog
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * The TAK server ODMain calls: the one connected server, over ssl, and only while it is the bound one. The first is
 * bound when ODMain first calls. Another one later gets no call until the user says to use it ([pending], [rebind]), so
 * a server that a preference import adds or swaps in gets no call and hands out no setup. The binding is kept in ATAK's
 * private files, where a preference import cannot write. Safe on any thread.
 */
internal class BoundServer(
    private val log: PluginLog,
) {
    /** Where to call: the host, and ATAK's connect string for it. */
    class Target(
        val host: String,
        val connectString: String,
    )

    private val file = File(File(MapView.getMapView().context.filesDir, FOLDER), NAME)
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

    /** The server to call now, or null: none or several connected, not over ssl, or not the bound one. */
    @Synchronized
    fun target(): Target? {
        val connected =
            CotMapComponent
                .getInstance()
                ?.servers
                ?.filter { it.isConnected }
                .orEmpty()
        val connectString = connected.singleOrNull()?.connectString
        val host = connectString?.let(::host)
        if (connectString == null || host == null) {
            waiting = null // asked again once one server is connected
            return null
        }
        when (bound) {
            null -> {
                bind(connectString)
            }

            connectString -> {
                waiting = null
            }

            else -> {
                if (waiting != connectString) log.audit("another TAK server is connected; ODMain calls it once the user says so")
                waiting = connectString
                return null
            }
        }
        return Target(host, connectString)
    }

    /**
     * Binds [shown], the connect string of the [pending] server the user said to use, if it is still the one waiting.
     * Whether it was: another server may have taken its place since the menu showed it, and that one waits for its own
     * word.
     */
    @Synchronized
    fun rebind(shown: String): Boolean {
        if (waiting != shown) return false
        bind(shown)
        waiting = null
        return true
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
            if (!file.isFile || file.length() > MAX_BYTES) {
                null
            } else {
                FileInputStream(file).use { String(it.readBytes(), Charsets.UTF_8) }.trim().takeIf { host(it) != null }
            }
        } catch (_: IOException) {
            null
        }

    // Aside, then renamed into place: never half a file.
    private fun write(text: String) {
        val temp = File(file.parentFile, NAME + TEMP)
        val saved =
            try {
                file.parentFile?.mkdirs()
                FileOutputStream(temp).use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                temp.renameTo(file)
            } catch (_: IOException) {
                false
            }
        if (!saved) temp.delete()
    }

    private companion object {
        const val SSL = "ssl"
        const val FOLDER = "odmain"
        const val NAME = "server.txt"
        const val TEMP = ".tmp"
        const val MAX_BYTES = 512L
    }
}
