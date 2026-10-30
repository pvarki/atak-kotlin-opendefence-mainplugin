package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.config.SetupSync
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.AdminAnswer
import fi.opendefence.atak.main.core.config.Draft
import fi.opendefence.atak.main.core.config.Published
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.config.SetupBundle
import fi.opendefence.atak.main.core.config.SetupMeta
import fi.opendefence.atak.main.core.relevance.staleAge
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.told
import fi.opendefence.atak.main.server.BoundServer
import fi.opendefence.atak.main.server.ServerWork
import fi.opendefence.atak.main.server.TakServerCalls
import java.util.UUID

/**
 * Publish: the admin's draft as everyone's setup, after one confirmation, "Replaces everyone's setup". On the worker,
 * the server's newest setup is read first, so the new version is past it, unless it is too far ahead to follow; then
 * [TakServerCalls.publish] asks TAK isAdmin before it writes anything; then the download it read back must hold this
 * setup, and this phone must take it. One at a time, and no cancel midway: every partial state is safe to publish again.
 * A TAK server holds one operation: what goes out keeps the unit ids of the setups this phone and the server hold from
 * there, and has new ones for every other, such as the built-in list's or another server's ([Draft.ownIds]); the draft
 * itself is left as it is, and takes them by designation path once this phone uses the setup ([Draft.follow]), as My
 * unit does ([SetupSync.sent]).
 * It never holds the map: meanwhile the button says Publishing…, and a toast tells how it went.
 */
internal class Publisher(
    private val context: Context,
    private val look: Look,
    private val calls: TakServerCalls,
    private val work: ServerWork,
    private val bound: BoundServer,
    private val sync: SetupSync,
    private val settings: Settings,
    private val admin: AdminCheck,
    private val log: PluginLog,
) {
    private var busy = false

    /** Whether [drafts] holds something to publish, a change or anything before the first publish, and none is under way. */
    fun publishable(drafts: AdminDraft): Boolean = !busy && (drafts.changes() > 0 || settings.inUse().meta == null)

    /** What the Publish button says: Publishing… while one is under way, Publish…, or Published when nothing is new. */
    fun label(drafts: AdminDraft): String =
        context.getString(
            when {
                busy -> R.string.publishing
                publishable(drafts) -> R.string.publish
                else -> R.string.publish_done
            },
        )

    /** Asks once, then publishes [drafts]' setup; [done] redraws the button, as it starts and when it is over. */
    fun ask(
        drafts: AdminDraft,
        done: () -> Unit,
    ) {
        if (busy) return
        if (bound.target() == null) return toast(context.getString(R.string.publish_no_server))
        val draft = drafts.draft
        val units = draft.setup.orbat.units.size
        val favourites =
            Identity.entries.sumOf {
                draft.setup
                    .favourites(it)
                    .entries.size
            }
        lateinit var sheet: Dialog
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val summary =
                    context.resources.getQuantityString(R.plurals.menu_units, units, units) + " · " +
                        context.resources.getQuantityString(R.plurals.menu_favourite_count, favourites, favourites) + " · " +
                        context.getString(R.string.stale_after, told(context, staleAge(draft.setup.staleHours)))
                addView(look.caption(summary))
                if (draft.setup.firstWithFeeds(settings.inUse())) {
                    addView(
                        look.caption(context.getString(R.string.publish_feeds_first)).apply { setTextColor(Look.ACCENT) },
                        look.rowParams(),
                    )
                }
                if (draft.setup.firstWithPlugins(settings.inUse())) {
                    addView(
                        look.caption(context.getString(R.string.publish_plugins_first)).apply { setTextColor(Look.ACCENT) },
                        look.rowParams(),
                    )
                }
                addView(look.caption(context.getString(R.string.publish_detail)), look.rowParams())
                val buttons =
                    listOf(
                        look.cancel { sheet.dismiss() },
                        look.chip(
                            context.getString(R.string.publish_now),
                            look.once {
                                sheet.dismiss()
                                publish(drafts, done)
                            },
                            Look.Kind.STRONG,
                        ),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        sheet = look.sheet(body, Look.ASK_WIDTH_DP, context.getString(R.string.publish_replaces))
    }

    private class Result(
        val outcome: Published,
        val server: String? = null,
        val setup: Setup? = null,
    )

    private fun publish(
        drafts: AdminDraft,
        done: () -> Unit,
    ) {
        if (busy) return
        val server = bound.target()?.connectString ?: return toast(context.getString(R.string.publish_no_server))
        val draft = drafts.draft
        val known = sync.accepted(server) ?: Setup.BUILT_IN
        busy = true
        done() // the button says Publishing…; nothing holds the map
        val publisher = SetupMeta.publisherOf(MapView.getMapView()?.deviceCallsign)
        val now = System.currentTimeMillis() / MS
        val setupId =
            UUID
                .randomUUID()
                .toString()
                .filter { it.isLetterOrDigit() }
                .take(SETUP_ID)
        work.run({ send(draft, server, known, now, publisher, setupId) }, Result(Published.FAILED)) { result ->
            busy = false
            result.setup?.let { sync.sent(it, draft.setup) }
            settle(result)
            done()
        }
    }

    // On the worker: [server]'s newest setup, this one a version past it and [known], the one this phone took from
    // there, with unit ids that keep theirs and none of another operation's, written to [server] alone, and read back.
    private fun send(
        draft: Draft,
        server: String,
        known: Setup,
        now: Long,
        publisher: String,
        setupId: String,
    ): Result {
        val before = calls.fetchSetup()?.takeIf { it.server == server } ?: return Result(Published.FAILED)
        val newest =
            when (before.status) {
                OK -> (before.zip?.let(SetupBundle::pick) ?: return Result(Published.FAILED)).setup
                NO_CONTENT -> null
                else -> return Result(Published.FAILED)
            }
        val ids = draft.ownIds(known, newest)
        val setup = draft.toPublish(known, newest, now, publisher, setupId, ids) ?: return Result(Published.CANNOT_FOLLOW)
        val sent = calls.publish(setup.format().toByteArray(Charsets.UTF_8), server)
        val written = sent.outcome == Published.LIVE || sent.outcome == Published.LIVE_CLEANUP_PENDING
        val held = sent.readBack?.let(SetupBundle::pick)?.setup == setup
        return Result(if (written && !held) Published.NOT_CONFIRMED else sent.outcome, sent.server, setup)
    }

    private fun settle(result: Result) {
        val version = result.setup?.meta?.version ?: 0L
        log.audit("setup publish of version $version: ${result.outcome}")
        when (result.outcome) {
            Published.LIVE, Published.LIVE_CLEANUP_PENDING, Published.NOT_CONFIRMED -> {
                admin.settled(AdminAnswer.ADMIN)
            }

            Published.NOT_ADMIN -> {
                admin.settled(AdminAnswer.NOT_ADMIN)
            }

            else -> {}
        }
        if (result.outcome == Published.NOT_CONFIRMED) sync.fetch()
        // "vN live" only when this phone takes vN as well; otherwise the server and this phone disagree.
        val live = result.outcome == Published.LIVE || result.outcome == Published.LIVE_CLEANUP_PENDING
        if (live && !(result.server != null && result.setup != null && sync.offer(result.server, result.setup))) {
            log.audit("setup publish of version $version: this phone did not take it")
            return toast(context.getString(R.string.publish_not_kept))
        }
        toast(
            when (result.outcome) {
                Published.LIVE -> context.getString(R.string.publish_live, version.toString())
                Published.LIVE_CLEANUP_PENDING -> context.getString(R.string.publish_live_cleanup, version.toString())
                Published.NOT_CONFIRMED -> context.getString(R.string.publish_not_confirmed)
                Published.NOT_ADMIN -> context.getString(R.string.publish_not_admin)
                Published.NO_SERVER -> context.getString(R.string.publish_no_server)
                Published.NOT_OURS -> context.getString(R.string.publish_not_ours)
                Published.NOT_CREATED -> context.getString(R.string.publish_not_created)
                Published.CANNOT_FOLLOW -> context.getString(R.string.publish_cannot_follow)
                Published.TOO_BIG -> context.getString(R.string.publish_too_big)
                Published.FAILED -> context.getString(R.string.publish_failed)
            },
        )
    }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val OK = 200
        const val NO_CONTENT = 204
        const val MS = 1000L
        const val SETUP_ID = 8
    }
}
