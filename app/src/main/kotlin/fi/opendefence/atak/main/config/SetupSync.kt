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
 * ODMain starts, when the menu opens, and when Friendly or Enemy opens if the last ask is older than 15 minutes, when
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

    /** Runs on the UI thread once a new setup is in use, fetched or the admin's own publish. */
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

    /** The setup this phone accepted from [server], or null: none yet, or the one in use came from another server. */
    fun accepted(server: String): Setup? = store.accepted(server)

    /**
     * [setup], which [server] holds, in use if [SetupInbox] takes it over the one accepted from there. Whether it is in
     * use.
     */
    fun offer(
        server: String,
        setup: Setup,
    ): Boolean =
        when (val decision = SetupInbox.decide(setup, store.accepted(server))) {
            is Decision.Accept -> {
                accept(server, decision.setup)
                true
            }

            is Decision.KeepOld -> {
                if (decision.reason == KeepReason.TOO_FAR_AHEAD) log.audit("a setup too far ahead was refused")
                decision.reason == KeepReason.SAME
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
        val draft = ownPublish?.takeIf { it.first == setup }?.second
        Arrival.myUnit(previous, setup, mine, draft)?.takeIf { it != mine }?.let(settings::setMyUnitId)
        log.audit("setup version ${setup.meta?.version} in use")
        Arrival.card(previous, setup, mine, draft)?.let { arrived?.invoke(it) }
        applied?.invoke()
    }

    private companion object {
        const val OK = 200
        const val START_MS = 5_000L
        const val STALE_MS = 15 * 60 * 1000L
    }
}
