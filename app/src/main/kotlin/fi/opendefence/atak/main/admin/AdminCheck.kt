package fi.opendefence.atak.main.admin

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.comms.NetConnectString
import com.atakmap.comms.http.TakHttpClient
import com.atakmap.comms.http.TakHttpException
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.AdminAnswer
import fi.opendefence.atak.main.core.config.AdminGate
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Whether this user is an admin, as the TAK server they are connected to says: `GET /Marti/api/util/isAdmin` with the
 * user's TAK certificate, through ATAK's own client, as TAK's own pages ask it. Deploy App's promote and demote set and
 * clear that role, so it is the one admin list. This is the only class allowed ATAK's TAK HTTP client
 * (gradle/class-scan-exceptions-app.txt): one fixed path, GET only, the one connected server. The answer is kept in
 * ATAK's private files, where a preference import cannot write.
 */
internal class AdminCheck(
    private val log: PluginLog,
) {
    private val file = File(File(MapView.getMapView().context.filesDir, FOLDER), NAME)
    private var gate = AdminGate.parse(read())
    private var asking = false

    /** Whether the admin settings show now. */
    fun isAdmin(): Boolean = gate.isAdmin(System.currentTimeMillis())

    /**
     * Asks the server again; [done] runs on the UI thread with whether the admin settings show. Offline, or with more
     * than one server connected, the last answer stands. One question at a time; a second one meanwhile is dropped.
     */
    fun refresh(done: (Boolean) -> Unit) {
        if (asking) return
        // ponytail: one connected server only; with several, bind to the one that answered first, when needed.
        val connected =
            CotMapComponent
                .getInstance()
                ?.servers
                ?.filter { it.isConnected }
                .orEmpty()
        val server = connected.singleOrNull()?.connectString
        if (server == null) {
            log.info("admin check skipped: ${connected.size} servers connected")
            return done(isAdmin())
        }
        asking = true
        val worker =
            Thread(
                object : Runnable {
                    override fun run() {
                        val answer = ask(server)
                        MapView.getMapView()?.post(
                            object : Runnable {
                                override fun run() {
                                    asking = false
                                    settle(answer)
                                    done(isAdmin())
                                }
                            },
                        ) ?: run { asking = false }
                    }
                },
                THREAD,
            )
        worker.start()
    }

    // The one call, off the UI thread.
    private fun ask(connectString: String): AdminAnswer {
        val host = NetConnectString.fromString(connectString)?.host ?: return AdminAnswer.UNKNOWN
        val client =
            try {
                TakHttpClient("https://$host", connectString)
            } catch (_: RuntimeException) {
                return AdminAnswer.UNKNOWN
            }
        return try {
            AdminAnswer.of(OK, client.get(client.getUrl(PATH)))
        } catch (e: TakHttpException) {
            AdminAnswer.of(e.statusCode, null)
        } catch (_: IOException) {
            AdminAnswer.UNKNOWN
        } catch (_: RuntimeException) {
            AdminAnswer.UNKNOWN
        } finally {
            client.shutdown()
        }
    }

    private fun settle(answer: AdminAnswer) {
        log.info("admin check answered $answer")
        val was = isAdmin()
        val next = gate.answered(answer, System.currentTimeMillis())
        if (next != gate) {
            gate = next
            write(next.format())
        }
        if (isAdmin() != was) log.audit("admin settings ${if (was) "hidden" else "shown"}: TAK answered $answer")
    }

    private fun read(): String? =
        try {
            if (!file.isFile || file.length() > MAX_BYTES) null else FileInputStream(file).use { String(it.readBytes(), Charsets.UTF_8) }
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
        const val PATH = "/api/util/isAdmin" // after the client's https://<host>:<api port>/Marti
        const val OK = 200
        const val THREAD = "odmain-admin-check"
        const val FOLDER = "odmain"
        const val NAME = "admin.txt"
        const val TEMP = ".tmp"
        const val MAX_BYTES = 64L
    }
}
