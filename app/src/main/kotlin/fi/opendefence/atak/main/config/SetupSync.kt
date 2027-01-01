package fi.opendefence.atak.main.config

import android.os.SystemClock
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.Arrival
import fi.opendefence.atak.main.core.config.Card
import fi.opendefence.atak.main.core.config.Decision
import fi.opendefence.atak.main.core.config.Download
import fi.opendefence.atak.main.core.config.KeepReason
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.config.SetupBundle
import fi.opendefence.atak.main.core.config.SetupInbox
import fi.opendefence.atak.main.server.ServerWork
import fi.opendefence.atak.main.server.TakServerCalls

/**
 * Brings the setup an admin published to this phone: from ODMain's tool profile on the bound TAK server, shortly after
 * ODMain starts, when the menu opens, and when Markers opens if the last ask is older than 15 minutes, when
 * the ORBAT and favourites are about to be used. No timer and no server listener: ATAK hands its listeners a server's
 * stored passwords. A setup replaces the one in use only when [SetupInbox] takes it: a newer one, or the server's copy
 * of the same version. Offline, or on any error, the one in use stays.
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

    /**
     * Runs on the UI thread once another setup is in use: a new one, fetched or the admin's own publish, or the one a
     * server change leaves in use ([rebound]).
     */
    var applied: (() -> Unit)? = null

    /** Shows the map card for a new setup in use, if any ([Arrival.card]): on the UI thread, before [applied]. */
    var arrived: ((Card) -> Unit)? = null

    private var fetching = false

    private var askedAt = 0L

    // This phone's last publish as it went out, and the draft's setup it was made from ([sent]).
    private var ownPublish: Pair<Setup, Setup>? = null

    private val first =
        object : Runnable {
            override fun run() = fetch()
        }

    fun start() {
        MapView.getMapView()?.postDelayed(first, START_MS)
    }

    fun stop() {
        MapView.getMapView()?.removeCallbacks(first)
        applied = null
        arrived = null
        fetched = null
    }

    /** Asks the server again if the last ask is older than 15 minutes: Markers is opening. */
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

    /**
     * ODMain was bound to another server ([fi.opendefence.atak.main.server.BoundServer.rebind]): the setup in use is
     * now the one taken from that server, else the built-in one, so whatever follows the setup in use is told, as after
     * a new one. No card: no setup arrived.
     */
    fun rebound() {
        applied?.invoke()
    }

    /**
     * [setup] went out from this phone, made from [draft], the admin's draft's setup: when it is taken, now or by a later
     * fetch, My unit follows the draft's designation paths ([Arrival.myUnit]).
     */
    fun sent(
        setup: Setup,
        draft: Setup,
    ) {
        ownPublish = setup to draft
    }

    /** The setup this phone accepted from [server], or null: none yet, or the one kept came from another server. */
    fun accepted(server: String): Setup? = store.accepted(server)

    /**
     * [setup], which [server] holds, in use if [server] is the bound one and [SetupInbox] takes it over the one
     * accepted from there. Whether it is in use.
     */
    fun offer(
        server: String,
        setup: Setup,
    ): Boolean {
        // ODMain was bound to another server while the call was under way: only the bound server's setup is taken.
        if (!store.isBound(server)) {
            log.info("a setup from a server no longer bound was dropped")
            return false
        }
        return when (val decision = SetupInbox.decide(setup, store.accepted(server))) {
            is Decision.Accept -> {
                accept(server, decision.setup)
                true
            }

            is Decision.KeepOld -> {
                if (decision.reason == KeepReason.TOO_FAR_AHEAD) log.audit("a setup too far ahead was refused")
                decision.reason == KeepReason.SAME
            }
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
        // [offer] took it from the bound server, so this is the one accepted from there, else the built-in one.
        val previous = store.current
        // Asked before the store forgets it: a setup kept from another server lends My unit nothing, by id or by path.
        val newServer = store.fromAnotherServer(server)
        if (!store.accept(server, setup)) log.audit("the new setup is in use but could not be saved")
        val mine = settings.storedUnitId()
        val draft = ownPublish?.takeIf { it.first == setup }?.second
        val next = Arrival.myUnitAfter(previous, setup, mine, draft, newServer)
        if (next != mine) settings.setMyUnitId(next)
        log.audit("setup version ${setup.meta?.version} in use")
        Arrival.card(previous, setup, mine, draft, newServer)?.let { arrived?.invoke(it) }
        applied?.invoke()
    }

    private companion object {
        const val OK = 200
        const val START_MS = 5_000L
        const val STALE_MS = 15 * 60 * 1000L
    }
}
