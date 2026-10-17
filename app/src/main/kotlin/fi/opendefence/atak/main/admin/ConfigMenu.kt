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
import fi.opendefence.atak.main.config.ConfigPackage
import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.config.PrefFile
import fi.opendefence.atak.main.core.handoff.Health
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDimmer
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.Pen
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * ODMain in ATAK's menu: how the map looks on this device, and, only for those the TAK server calls admin, the server's
 * configuration, which an admin builds here (the ORBAT on a private draft, and the favourites), tries on this device,
 * and hands to every user as an ATAK data package. Opening it ends draw mode and the pen, so no tap meant for the menu places a mark.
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
    /** ENEMY NEAR ME changed: the Inbox measures again. */
    private val radiusChanged: () -> Unit,
) {
    private val look = engine.look
    private val labels = MarkerLabels(context)
    private var sheet: Dialog? = null
    private var worksWith: LinearLayout? = null
    private var adminSection: LinearLayout? = null

    // One builder while ODMain runs, so it opens where the admin left it.
    private val builder by lazy { UnitBuilder(context, look, settings, store, ::open) }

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

    fun stop() {
        sheet?.dismiss()
        sheet = null
        worksWith = null
        adminSection = null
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

        // The admin settings only for those TAK calls admin, asked again each time the menu opens.
        val section = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showAdmin(section)
        body.addView(section)
        adminSection = section
        admin.refresh { adminSection?.let(::showAdmin) }
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // The server's configuration, for admins only: Deploy App's promote makes one, and TAK says so.
    private fun showAdmin(section: LinearLayout) {
        section.removeAllViews()
        if (!admin.isAdmin()) return
        section.addView(look.caption(context.getString(R.string.menu_server).uppercase()), look.rowParams())
        val config = settings.adminConfig()
        val orbat = settings.orbat()
        val ownOrbat = PrefFile.ORBAT in config
        val ownFavourites = PrefFile.FAVOURITES.values.any { it in config }
        val pending = builder.pending()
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
                    { edit(builder::show) },
                    selected = ownOrbat || pending > 0,
                ),
                look.cell(
                    context.getString(R.string.menu_favourites),
                    context.getString(if (ownFavourites) R.string.menu_set else R.string.menu_built_in),
                    { edit { FavouritesEditor(context, look, settings).show() } },
                    selected = ownFavourites,
                ),
            )
        section.addView(look.grid(cells, 2), look.rowParams())
        val actions =
            listOf(
                look.chip(context.getString(R.string.menu_import), { edit(::chooseImport) }),
                look.chip(context.getString(R.string.menu_export), ::export, Look.Kind.STRONG),
            )
        section.addView(look.grid(actions, 2))
        section.addView(look.caption(context.getString(R.string.menu_hint)), look.rowParams())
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

    /** The configuration in use, the built-in defaults where the admin set none, as a data package. */
    private fun export() {
        val values =
            mapOf(PrefFile.ORBAT to settings.orbat().format()) +
                PrefFile.FAVOURITES.map { (identity, key) -> key to settings.favourites(identity).format() }
        val file = ConfigPackage.export(values, engine.stamp().trimEnd('-'))
        toast(if (file == null) context.getString(R.string.menu_export_failed) else context.getString(R.string.menu_exported, file.path))
    }

    private fun chooseImport() {
        lateinit var list: Dialog
        val files = ConfigPackage.candidates()
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (files.isEmpty()) body.addView(look.caption(context.getString(R.string.menu_no_packages)))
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

    // What the package holds, before it replaces this device's configuration.
    private fun confirmImport(file: File) {
        val values = ConfigPackage.read(file) ?: return toast(context.getString(R.string.menu_not_config))
        val orbat = values[PrefFile.ORBAT]?.let { Orbat.parse(it) }
        val favourites =
            PrefFile.FAVOURITES.entries.sumOf { (identity, key) ->
                values[key]?.let { Palette.parse(it, identity, Palette(emptyList())).entries.size }
                    ?: 0
            }
        val summary =
            listOfNotNull(
                orbat?.let {
                    context.resources.getQuantityString(
                        R.plurals.menu_units,
                        it.units.size,
                        it.units.size,
                    ) + skipped(it.skipped)
                },
                context.resources.getQuantityString(R.plurals.menu_favourite_count, favourites, favourites).takeIf { favourites > 0 },
            ).joinToString(" · ")
        lateinit var confirm: Dialog
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(file.name, mono = true))
                addView(look.caption(summary), look.rowParams())
                addView(look.caption(context.getString(R.string.menu_import_replaces)), look.rowParams())
                val buttons =
                    listOf(
                        look.chip(context.getString(R.string.cancel), { confirm.dismiss() }),
                        look.chip(context.getString(R.string.menu_apply), {
                            confirm.dismiss()
                            settings.applyAdminConfig(values)
                            toast(context.getString(R.string.menu_applied))
                            open()
                        }, Look.Kind.STRONG),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        confirm = look.sheet(body, WIDTH_DP)
    }

    private fun skipped(count: Int) = if (count > 0) " " + context.resources.getQuantityString(R.plurals.menu_skipped, count, count) else ""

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
