package fi.opendefence.atak.main.config

import fi.opendefence.atak.main.core.PluginLog
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

/**
 * Writes ODMain's private files off the map's thread, each whole ([writeWhole]), on one writer thread: a file's newer
 * text replaces one still waiting, so a burst of changes writes once. At stop it writes what waits, and waits up to
 * [STOP_MS] for it, so a plugin started again reads it back. Logs a file not written, by name.
 */
internal class PrivateWriter(
    private val log: PluginLog,
) {
    private val writer: ExecutorService =
        Executors.newSingleThreadExecutor(
            object : ThreadFactory {
                override fun newThread(job: Runnable): Thread = Thread(job, THREAD)
            },
        )

    // The text waiting for each file, newest only.
    private val waiting = HashMap<File, ByteArray>()

    /** [bytes] go to [file] soon, in place of any still waiting for it. */
    fun write(
        file: File,
        bytes: ByteArray,
    ) {
        if (synchronized(waiting) { waiting.put(file, bytes) } != null) return // its write is queued already
        try {
            writer.execute(
                object : Runnable {
                    override fun run() {
                        val next = synchronized(waiting) { waiting.remove(file) } ?: return
                        if (!writeWhole(file, next)) log.info("${file.name} not written")
                    }
                },
            )
        } catch (_: RejectedExecutionException) {
            synchronized(waiting) { waiting.remove(file) }
            log.info("${file.name} not written: stopped")
        }
    }

    /** Ends the writer after what waits, and waits for it up to [STOP_MS]. */
    fun stop() {
        writer.shutdown()
        try {
            if (!writer.awaitTermination(STOP_MS, TimeUnit.MILLISECONDS)) log.info("private files not written by stop")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private companion object {
        const val THREAD = "odmain-files"
        const val STOP_MS = 2_000L
    }
}
