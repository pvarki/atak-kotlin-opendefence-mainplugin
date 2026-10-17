package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.api.discover
import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.config.SetupSync
import fi.opendefence.atak.main.config.TemplateFiles
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.handoff.Health
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.changeCount
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDimmer
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.Pen
import fi.opendefence.atak.main.server.BoundServer
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * ODMain in ATAK's menu: how the map looks on this device, and, only for those the TAK server calls admin, the server's
 * setup, which an admin builds here on a private draft (the ORBAT and the favourites) and publishes to every phone
 * through the TAK server. Opening it ends draw mode and the pen, so no tap meant for the menu places a mark.
 */
internal class ConfigMenu(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val dimmer: MapDimmer,
    private val drawMode: DrawMode,
    private val pen: Pen,
    store: DraftStore,
    private val handoffs: Handoffs,
    private val admin: AdminCheck,
    private val sync: SetupSync,
    private val bound: BoundServer,
    private val publisher: Publisher,
    /** ENEMY NEAR ME changed: the Inbox measures again. */
    private val radiusChanged: () -> Unit,
) {
    private val look = engine.look
    private val labels = MarkerLabels(context)
    private var sheet: Dialog? = null
    private var worksWith: LinearLayout? = null
    private var adminSection: LinearLayout? = null
    private var serverSection: LinearLayout? = null

    // One draft and one builder while ODMain runs, so the builder opens where the admin left it.
    private val drafts by lazy { AdminDraft(store, settings::inUse) { toast(context.getString(R.string.builder_not_read)) } }
    private val builder by lazy { UnitBuilder(context, look, settings, drafts, publisher, ::open) }

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(
                context.getString(R.string.app_name),
                MarshalManager.marshal(context.getDrawable(R.drawable.ic_settings), Drawable::class.java, Bitmap::class.java),
            ).setIdentifier(IDENTIFIER)
            .setListener(
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = open()
                },
            ).build()

    init {
        // After each fetch: a new setup shows in the admin section, and another server waiting to be used shows here.
        sync.fetched = {
            serverSection?.let(::showServer)
            adminSection?.let(::showAdmin)
        }
    }

    fun stop() {
        sheet?.dismiss()
        sheet = null
        worksWith = null
        adminSection = null
        serverSection = null
    }

    /** Redraws WORKS WITH while the menu is open, e.g. when the DISCOVER it sent brings an offer back. */
    fun refresh() {
        worksWith?.let(::showWorksWith)
    }

    private fun open() {
        stop()
        drawMode.stop()
        pen.stop()
        discover(handoffs.registry) // heals a family plugin's offer missed earlier
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.caption(context.getString(R.string.menu_map).uppercase()))
        val dim = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showDim(dim)
        body.addView(dim, look.rowParams())
        body.addView(look.caption(context.getString(R.string.menu_near).uppercase()), look.rowParams())
        val near = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showNear(near)
        body.addView(near, look.rowParams())
        val works = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showWorksWith(works)
        body.addView(works)
        worksWith = works

        // Another TAK server than the one ODMain calls, waiting for the user's word.
        val server = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showServer(server)
        body.addView(server)
        serverSection = server

        // The admin settings only for those TAK calls admin, asked again each time the menu opens, as is the setup.
        val section = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showAdmin(section)
        body.addView(section)
        adminSection = section
        admin.refresh { adminSection?.let(::showAdmin) }
        sync.fetch()
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // The server's configuration, for admins only: Deploy App's promote makes one, and TAK says so.
    private fun showAdmin(section: LinearLayout) {
        section.removeAllViews()
        if (!admin.isAdmin()) return
        section.addView(look.caption(context.getString(R.string.menu_server).uppercase()), look.rowParams())
        val live = settings.inUse().meta
        val state =
            live?.let { context.getString(R.string.setup_live, it.version.toString(), it.publisher) }
                ?: context.getString(R.string.setup_none)
        section.addView(look.caption(state), look.rowParams())
        val draft = drafts.draft.setup
        val orbat = draft.orbat
        val ownOrbat = orbat.format() != Setup.BUILT_IN.orbat.format()
        val ownFavourites = draft.palettes.values.any { it.entries.isNotEmpty() }
        val pending = orbat.changeCount(settings.inUse().orbat)
        val favouritesPending = builder.pending() - pending
        val cells =
            listOf(
                look.cell(
                    context.getString(R.string.menu_orbat),
                    if (pending > 0) {
                        context.resources.getQuantityString(R.plurals.builder_pending, pending, pending)
                    } else if (ownOrbat) {
                        context.resources.getQuantityString(
                            R.plurals.menu_units,
                            orbat.units.size,
                            orbat.units.size,
                        )
                    } else {
                        context.getString(R.string.menu_built_in)
                    },
                    { edit { builder.show() } },
                    selected = ownOrbat || pending > 0,
                ),
                look.cell(
                    context.getString(R.string.menu_favourites),
                    if (favouritesPending > 0) {
                        context.resources.getQuantityString(R.plurals.builder_pending, favouritesPending, favouritesPending)
                    } else {
                        context.getString(if (ownFavourites) R.string.menu_set else R.string.menu_built_in)
                    },
                    { edit { FavouritesEditor(context, look, drafts).show() } },
                    selected = ownFavourites || favouritesPending > 0,
                ),
            )
        section.addView(look.grid(cells, 2), look.rowParams())
        val publish =
            look.chip(
                publisher.label(drafts),
                { publisher.ask(drafts) { adminSection?.let(::showAdmin) } },
                Look.Kind.STRONG,
                enabled = publisher.publishable(drafts),
            )
        section.addView(publish, look.rowParams())
        val actions =
            listOf(
                look.chip(context.getString(R.string.menu_import), { edit(::chooseImport) }),
                look.chip(context.getString(R.string.menu_export), ::export),
            )
        section.addView(look.grid(actions, 2))
        section.addView(look.caption(context.getString(R.string.menu_hint)), look.rowParams())
    }

    // A connected server ODMain does not call until the user says so, e.g. one a preference import added.
    private fun showServer(section: LinearLayout) {
        section.removeAllViews()
        val pending = bound.pending ?: return
        val was = bound.boundHost.orEmpty()
        section.addView(look.caption(context.getString(R.string.server_changed, was, pending.host)), look.rowParams())
        val use =
            look.chip(context.getString(R.string.server_use, pending.host), {
                // Only the server shown: one that took its place since is asked about in its own right.
                if (bound.rebind(pending.connectString)) {
                    sync.fetch()
                    admin.refresh { adminSection?.let(::showAdmin) }
                }
                showServer(section)
            })
        section.addView(use, look.rowParams())
    }

    // The wash-out control in [row], redrawn there on each tap: the sheet stays, so no tap falls through to the map.
    private fun showDim(row: LinearLayout) {
        val levels = DIM_LEVELS.map { (if (it == 0) context.getString(R.string.off) else "$it %") to Look.LIGHT }
        val current = DIM_LEVELS.indexOf(settings.dim()).coerceAtLeast(0)
        row.removeAllViews()
        row.addView(
            look.segmented(levels, current) {
                settings.setDim(DIM_LEVELS[it])
                dimmer.set(DIM_LEVELS[it])
                showDim(row)
            },
        )
    }

    // The Inbox's one setting, this device's own and applied at once: what counts as near me.
    private fun showNear(row: LinearLayout) {
        val radii = InboxPrefs.RADII
        val options = radii.map { context.getString(R.string.inbox_km, it / METRES_PER_KM) to Look.LIGHT }
        row.removeAllViews()
        row.addView(
            look.segmented(options, radii.indexOf(settings.inboxRadius())) {
                settings.setInboxRadius(radii[it])
                radiusChanged()
                showNear(row)
            },
        )
    }

    // The family plugins that work with ODMain here, read-only: nothing at all until one has offered, and never a
    // package id. A row that is not Ready says, on a tap, what to ask for.
    private fun showWorksWith(section: LinearLayout) {
        section.removeAllViews()
        val entries = handoffs.entries()
        if (entries.isEmpty()) return
        section.addView(look.caption(context.getString(R.string.works_with).uppercase()), look.rowParams())
        val hint = look.caption().apply { visibility = View.GONE }
        entries.forEach { entry ->
            val offer = entry.offer
            val state =
                when (entry.health) {
                    Health.READY -> context.getString(R.string.ready)
                    Health.NOT_ANSWERING -> context.getString(R.string.not_answering)
                    Health.UPDATE_PROVIDER -> context.getString(R.string.update_app, offer.app)
                    Health.UPDATE_ODMAIN -> context.getString(R.string.needs_newer)
                }
            val ask =
                when (entry.health) {
                    Health.READY -> ""
                    Health.NOT_ANSWERING -> context.getString(R.string.ask_check, offer.app)
                    Health.UPDATE_PROVIDER -> context.getString(R.string.ask_update, offer.app)
                    Health.UPDATE_ODMAIN -> context.getString(R.string.ask_update, ODMAIN)
                }
            val takes = TAKES.filter { it in offer.accepts }.joinToString(" · ") { labels.identity(it) }
            val tell = {
                hint.text = ask
                hint.visibility = if (ask.isEmpty()) View.GONE else View.VISIBLE
            }
            val row = look.row(offer.symbol.sidc, handoffs.label(offer), false, tell, null, state, takes)
            section.addView(row, look.rowParams())
        }
        section.addView(hint, look.rowParams())
    }

    // An editor on its own sheet; this one closes behind it.
    private fun edit(editor: () -> Unit) {
        stop()
        editor()
    }

    // The draft as a template file, for the admin alone: a file does nothing on any phone.
    private fun export() {
        val file = TemplateFiles.export(drafts.draft.setup, engine.stamp().trimEnd('-'))
        toast(if (file == null) context.getString(R.string.menu_export_failed) else context.getString(R.string.menu_exported, file.path))
    }

    private fun chooseImport() {
        lateinit var list: Dialog
        val files = TemplateFiles.candidates()
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (files.isEmpty()) body.addView(look.caption(context.getString(R.string.menu_no_templates)))
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        files.forEach { file ->
            val row =
                look.cell(date.format(Date(file.lastModified())), file.name, {
                    list.dismiss()
                    confirmImport(file)
                })
            body.addView(row, look.rowParams())
        }
        body.addView(look.chip(context.getString(R.string.cancel), { list.dismiss() }, Look.Kind.QUIET), look.rowParams())
        list = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // What the template holds, before it fills the draft: one Undo step there, nothing on any other phone.
    private fun confirmImport(file: File) {
        val setup = TemplateFiles.read(file) ?: return toast(context.getString(R.string.menu_not_template))
        val favourites = Identity.entries.sumOf { setup.palette(it).entries.size }
        val units = setup.orbat.units.size
        val summary =
            listOfNotNull(
                context.resources.getQuantityString(R.plurals.menu_units, units, units),
                context.resources.getQuantityString(R.plurals.menu_favourite_count, favourites, favourites).takeIf { favourites > 0 },
            ).joinToString(" · ")
        lateinit var confirm: Dialog
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(file.name, mono = true))
                addView(look.caption(summary), look.rowParams())
                addView(look.caption(context.getString(R.string.menu_import_fills)), look.rowParams())
                val buttons =
                    listOf(
                        look.chip(context.getString(R.string.cancel), { confirm.dismiss() }),
                        look.chip(context.getString(R.string.menu_fill), {
                            confirm.dismiss()
                            if (!drafts.change(setup)) toast(context.getString(R.string.builder_not_saved))
                            builder.show(context.getString(R.string.menu_filled, file.name))
                        }, Look.Kind.STRONG),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        confirm = look.sheet(body, WIDTH_DP)
    }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_LONG).show()

    companion object {
        /** The menu item's toolbar reference. */
        const val IDENTIFIER = "fi.opendefence.atak.main.menu"

        private val DIM_LEVELS = listOf(0, 25, 50, 75)
        private const val METRES_PER_KM = 1_000
        private const val ODMAIN = "ODMain"

        // The marks an offer takes, as WORKS WITH lists them: the enemy first.
        private val TAKES = listOf(Identity.HOSTILE, Identity.UNKNOWN, Identity.NEUTRAL, Identity.FRIEND)
        private const val WIDTH_DP = 400
    }
}
