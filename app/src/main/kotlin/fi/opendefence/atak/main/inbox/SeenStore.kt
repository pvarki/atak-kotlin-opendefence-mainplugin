package fi.opendefence.atak.main.inbox

import fi.opendefence.atak.main.config.privateFile
import fi.opendefence.atak.main.config.readCapped
import fi.opendefence.atak.main.config.writeWhole
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.SeenEntry
import fi.opendefence.atak.main.core.inbox.SeenGap
import fi.opendefence.atak.main.core.inbox.SeenLog
import fi.opendefence.atak.main.core.inbox.SeenLogText
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

/**
 * The seen log (owner rule O8, decision D-B) in ATAK's private files, `odmain/seen.txt`: read back once, strictly, at
 * start ([SeenLogText]), the lines it left out AUDIT-counted; written when it changed, at most every [EVERY_MS], at
 * least every [AWAKE_MS], so its time tells when ODMain last ran, and at stop, which waits up to [STOP_MS] for it. The
 * text is built on the map's thread; one writer thread puts it aside and renames it into place. A log that cannot be
 * read is written over: it holds nothing the user made. Logs counts only.
 */
internal class SeenStore(
    private val log: PluginLog,
) {
    private val file = privateFile(NAME)
    private val writer: ExecutorService =
        Executors.newSingleThreadExecutor(
            object : ThreadFactory {
                override fun newThread(job: Runnable): Thread = Thread(job, THREAD)
            },
        )
    private var savedAt = System.currentTimeMillis()

    /** The log as the file held it at start, kept up to date by the Inbox on the map's thread. */
    val seen: SeenLog = load(savedAt)

    // The entries and gaps last handed to the writer: immutable, so copies of the lists are the log as it was. None at
    // start, so the first write, with the gap of the restart, comes when due.
    private var saved: Pair<List<SeenEntry>, List<SeenGap>>? = null

    /** At [now], on the map's thread: the log goes to the writer when it is due. */
    fun save(now: Long) {
        val age = now - savedAt
        if (age in 0 until EVERY_MS || ((seen.entries to seen.gaps) == saved && age in 0 until AWAKE_MS)) return
        write(now)
    }

    /**
     * At stop: the log goes to the writer a last time, which then ends; it waits for that write, so ATAK ending its
     * process, or a plugin started again reading the file, comes after it.
     */
    fun stop() {
        write(System.currentTimeMillis())
        writer.shutdown()
        try {
            if (!writer.awaitTermination(STOP_MS, TimeUnit.MILLISECONDS)) log.info("seen log not written by stop")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun write(now: Long) {
        val bytes = SeenLogText.format(seen, now).toByteArray(Charsets.UTF_8)
        saved = seen.entries.toList() to seen.gaps.toList()
        savedAt = now
        try {
            writer.execute(
                object : Runnable {
                    override fun run() {
                        if (!writeWhole(file, bytes)) log.info("seen log not written")
                    }
                },
            )
        } catch (_: RejectedExecutionException) {
            log.info("seen log not written: stopped")
        }
    }

    private fun load(now: Long): SeenLog {
        val text =
            try {
                if (file.isFile) readCapped(file, SeenLogText.MAX_TEXT) else ""
            } catch (_: IOException) {
                null
            }
        if (text == null) log.audit("seen log unreadable or over its cap; a new one starts")
        val parsed = SeenLogText.parse(text, now)
        if (parsed.skipped > 0) log.audit("seen log skipped ${parsed.skipped} lines")
        log.info("seen log kept ${parsed.value.entries.size}")
        return parsed.value
    }

    private companion object {
        const val NAME = "seen.txt"
        const val THREAD = "odmain-seen"
        const val EVERY_MS = 30_000L
        const val AWAKE_MS = 5 * 60_000L
        const val STOP_MS = 2_000L
    }
}
