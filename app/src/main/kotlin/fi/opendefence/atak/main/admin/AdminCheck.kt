package fi.opendefence.atak.main.admin

import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.AdminAnswer
import fi.opendefence.atak.main.core.config.AdminGate
import fi.opendefence.atak.main.server.ServerWork
import fi.opendefence.atak.main.server.TakServerCalls
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Whether this user is an admin, as the TAK server they are connected to says ([TakServerCalls.isAdmin]). Deploy App's
 * promote and demote set and clear that role, so it is the one admin list. The answer is kept in ATAK's private files,
 * where a preference import cannot write.
 */
internal class AdminCheck(
    private val log: PluginLog,
    private val calls: TakServerCalls,
    private val work: ServerWork,
) {
    private val file = File(File(MapView.getMapView().context.filesDir, FOLDER), NAME)
    private var gate = AdminGate.parse(read())
    private var asking = false

    /** Whether the admin settings show now. */
    fun isAdmin(): Boolean = gate.isAdmin(System.currentTimeMillis())

    /**
     * Asks the server again; [done] runs on the UI thread with whether the admin settings show. Without a bound server
     * to ask, or without an answer, the last answer stands. One question at a time; a second one meanwhile is dropped.
     */
    fun refresh(done: (Boolean) -> Unit) {
        if (asking) return
        asking = true
        work.run({ calls.isAdmin() }, AdminAnswer.UNKNOWN) { answer ->
            asking = false
            settled(answer)
            done(isAdmin())
        }
    }

    /** Takes [answer], which TAK gave on the worker thread, e.g. before a publish; on the UI thread. */
    fun settled(answer: AdminAnswer) {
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
        const val FOLDER = "odmain"
        const val NAME = "admin.txt"
        const val TEMP = ".tmp"
        const val MAX_BYTES = 64L
    }
}
