package fi.opendefence.atak.main.config

import android.os.Bundle
import android.os.SystemClock
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.comms.CommsMapComponent
import com.atakmap.comms.CotServiceRemote
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.Arrival
import fi.opendefence.atak.main.core.config.Decision
import fi.opendefence.atak.main.core.config.Download
import fi.opendefence.atak.main.core.config.Inbox
import fi.opendefence.atak.main.core.config.KeepReason
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.config.SetupBundle
import fi.opendefence.atak.main.server.ServerWork
import fi.opendefence.atak.main.server.TakServerCalls

/**
 * Brings the setup an admin published to this phone: from ODMain's tool profile on the bound TAK server, shortly
 * after ODMain starts, when the phone connects, when the menu opens, and when Friendly or Enemy opens if the last ask
 * is older than 15 minutes, when the ORBAT and favourites are about to be used. No timer runs. A setup replaces the one in
 * use only when [Inbox] takes it: a newer one, or the server's copy of the same version. Offline, or on any error, the
 * one in use stays.
 */
internal class SetupSync(
    private val calls: TakServerCalls,
    private val work: ServerWork,
    private val store: SetupStore,
    private val settings: Settings,
    private val log: PluginLog,
) {
    /** Runs on the UI thread after each fetch, whether or not a new setup came. */
    var fetched: (() -> Unit)? = null

    private var fetching = false
    private var connected = false

    private var askedAt = 0L

    private val first =
        object : Runnable {
            override fun run() = fetch()
        }

    // A server output changed: once ATAK's list has caught up, a phone that is newly connected fetches.
    private val check =
        object : Runnable {
            override fun run() {
                val now = CotMapComponent.getInstance()?.servers?.any { it.isConnected } == true
                if (now && !connected) fetch()
                connected = now
            }
        }

    private val outputs =
        object : CotServiceRemote.OutputsChangedListener {
            override fun onCotOutputUpdated(data: Bundle?) = later()

            override fun onCotOutputRemoved(data: Bundle?) = later()
        }

    fun start() {
        connected = CotMapComponent.getInstance()?.servers?.any { it.isConnected } == true
        CommsMapComponent.getInstance()?.addOutputsChangedListener(outputs)
        MapView.getMapView()?.postDelayed(first, START_MS)
    }

    fun stop() {
        CommsMapComponent.getInstance()?.removeOutputsChangedListener(outputs)
        MapView.getMapView()?.apply {
            removeCallbacks(first)
            removeCallbacks(check)
        }
    }

    /** Asks the server again if the last ask is older than 15 minutes: Friendly or Enemy is opening. */
    fun fetchIfStale() {
        if (SystemClock.elapsedRealtime() - askedAt >= STALE_MS) fetch()
    }

    /** Asks the server for the setup now; a second ask while one is under way is dropped. */
    fun fetch() {
        if (fetching) return
        fetching = true
        askedAt = SystemClock.elapsedRealtime()
        // The zip is untrusted and up to 4 MiB: unpacked on the worker too, never on the UI thread.
        work.run({ calls.fetchSetup()?.let { it to it.zip?.let(SetupBundle::pick) } }, null) { answer ->
            fetching = false
            answer?.let { (reply, download) -> take(reply, download) }
            fetched?.invoke()
        }
    }

    /** [setup], which [server] holds, in use if [Inbox] takes it over the one accepted from there. Whether it is in use. */
    fun offer(
        server: String,
        setup: Setup,
    ): Boolean =
        when (val decision = Inbox.decide(setup, store.accepted(server))) {
            is Decision.Accept -> {
                accept(server, decision.setup)
                true
            }

            is Decision.KeepOld -> {
                if (decision.reason == KeepReason.TOO_FAR_AHEAD) log.audit("a setup too far ahead was refused")
                decision.reason == KeepReason.SAME
            }
        }

    private fun later() {
        MapView.getMapView()?.apply {
            removeCallbacks(check)
            postDelayed(check, SETTLE_MS)
        }
    }

    private fun take(
        answer: TakServerCalls.Fetched,
        unpacked: Download?,
    ) {
        if (answer.status != OK) return log.info("setup fetch answered ${answer.status}") // 204: nothing published
        val download = unpacked ?: return log.audit("setup download refused: over a cap or damaged")
        if (download.unreadable > 0) log.audit("skipped ${download.unreadable} unreadable setup files")
        download.setup?.let { offer(answer.server, it) }
    }

    private fun accept(
        server: String,
        setup: Setup,
    ) {
        val previous = store.current
        if (!store.accept(server, setup)) log.audit("the new setup is in use but could not be saved")
        val mine = settings.myUnitId()
        Arrival.myUnit(previous, setup, mine)?.takeIf { it != mine }?.let(settings::setMyUnitId)
        log.audit("setup version ${setup.meta?.version} in use")
    }

    private companion object {
        const val OK = 200
        const val START_MS = 5_000L
        const val SETTLE_MS = 3_000L
        const val STALE_MS = 15 * 60 * 1000L
    }
}
