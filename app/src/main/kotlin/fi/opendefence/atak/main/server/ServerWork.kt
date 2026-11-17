package fi.opendefence.atak.main.server

import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.Failures
import fi.opendefence.atak.main.core.PluginLog
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

/**
 * The one thread that ODMain's TAK server calls run on, one job at a time and never on the UI thread; each result goes
 * back to the UI thread. A job that fails, whatever it throws and the Apache classes missing at run time included,
 * gives its fallback and is counted for the AUDIT log by kind; nothing escapes the worker, as an exception that did
 * would end ATAK. A second thread holds each request to its [deadline].
 */
internal class ServerWork(
    log: PluginLog,
) {
    private val failures = Failures(log)

    private val executor: ExecutorService =
        Executors.newSingleThreadExecutor(
            object : ThreadFactory {
                override fun newThread(job: Runnable): Thread = Thread(job, THREAD)
            },
        )

    // Cancelled alarms leave the queue at once; those still set ring after stop, so no call outlives its deadline.
    private val alarms =
        ScheduledThreadPoolExecutor(
            1,
            object : ThreadFactory {
                override fun newThread(job: Runnable): Thread = Thread(job, ALARMS)
            },
        ).apply { removeOnCancelPolicy = true }

    @Volatile
    private var stopped = false

    /** Runs [job] on the worker, then [done] with its result, or with [failed], on the UI thread; nothing once stopped. */
    fun <T> run(
        job: () -> T,
        failed: T,
        done: (T) -> Unit,
    ) {
        if (stopped) return
        try {
            executor.execute(
                object : Runnable {
                    override fun run() {
                        // A job still queued at stop never starts: it would bind a server and build a client.
                        if (stopped) return
                        val result =
                            try {
                                job()
                            } catch (_: RuntimeException) {
                                failures.note("in a TAK server call")
                                failed
                            } catch (_: Exception) {
                                // Kotlin does not make a job handle a checked exception: this is the one place that must.
                                failures.note("in a TAK server call, a checked exception")
                                failed
                            } catch (_: LinkageError) {
                                failures.note("in a TAK server call, a class missing")
                                failed
                            }
                        MapView.getMapView()?.post(
                            object : Runnable {
                                override fun run() {
                                    if (!stopped) done(result)
                                }
                            },
                        )
                    }
                },
            )
        } catch (_: RejectedExecutionException) {
            done(failed)
        }
    }

    /**
     * Runs [abort] on the alarm thread after [ms], unless the [Future] it gives is cancelled first: how a call bounds
     * each request in time, since ATAK's client times out a connect or a silent read, but not a server that trickles.
     */
    fun deadline(
        ms: Long,
        abort: () -> Unit,
    ): Future<*> =
        alarms.schedule(
            object : Runnable {
                override fun run() = abort()
            },
            ms,
            TimeUnit.MILLISECONDS,
        )

    /**
     * Ends the worker: a call under way finishes, by its deadline at the latest, but its result is dropped; a job still
     * queued never starts.
     */
    fun stop() {
        stopped = true
        executor.shutdown()
        alarms.shutdown()
        failures.stop()
    }

    private companion object {
        const val THREAD = "odmain-tak-server"
        const val ALARMS = "odmain-tak-deadline"
    }
}
