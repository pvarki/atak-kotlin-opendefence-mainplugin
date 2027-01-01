package fi.opendefence.atak.main.admin

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.api.OfferedSettings
import fi.opendefence.atak.main.api.discover
import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.config.SetupSync
import fi.opendefence.atak.main.config.TemplateFiles
import fi.opendefence.atak.main.config.UserManual
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.handoff.SettingOffer
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.core.orbat.changeCount
import fi.opendefence.atak.main.core.relevance.staleAge
import fi.opendefence.atak.main.core.relevance.staleChoices
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.inbox.FeedsSheet
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDimmer
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.Pen
import fi.opendefence.atak.main.marker.UnitPicker
import fi.opendefence.atak.main.marker.told
import fi.opendefence.atak.main.send.clock
import fi.opendefence.atak.main.send.wordsLocale
import fi.opendefence.atak.main.server.BoundServer
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * ODMain in ATAK's menu, on a pane of its own ([AdminPane]): my unit, how the map looks on this device, what counts as
 * near me and how far back Timelines reach, my unit's feeds to follow, the user manual and, only for those the TAK
 * server calls admin, the
 * server's setup, which an admin builds here on a private draft (the ORBAT, the favourites, the stale hours, each
 * unit's usual targets, the feeds it follows and the family plugins' settings that this phone's plugins offer) and
 * publishes to every phone through the TAK server. The menu is the pane's first page; the ORBAT builder, the favourites,
 * the usual targets, the feeds to follow and the import list are pages over it. Opening it ends draw mode and the pen, so
 * no tap meant for the menu places a mark.
 */
internal class ConfigMenu(
    private val context: Context,
    ui: IHostUIService?,
    /** Whether draw mode, the pen, the firing-area editor or a sheet has the screen: Back is theirs then. */
    busy: () -> Boolean,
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
    /** My unit's feeds to follow: the menu's row on them, and the sheet it opens. */
    private val feeds: FeedsSheet,
    /** The last good open feed list from the bound server, which the feeds to follow offer: on the map's thread. */
    directory: () -> FeedDirectory?,
    /** The settings the family plugins offer for the whole operation: a row each in the admin section. */
    private val offered: OfferedSettings,
) {
    private val look = engine.look

    // ODMain's own language, as its strings give it: Finnish writes 2,5 km.
    private val locale: Locale = Locale.forLanguageTag(context.getString(R.string.handoff_language))
    private var adminSection: LinearLayout? = null
    private var serverSection: LinearLayout? = null
    private var feedsSection: LinearLayout? = null
    private var unitSection: LinearLayout? = null

    private val menu =
        object : AdminPage {
            override fun title(): String = context.getString(R.string.app_name)

            override fun fill(body: LinearLayout) = fillMenu(body)
        }
    private val pane = AdminPane(context, look, ui, busy, menu)
    private val imports =
        object : AdminPage {
            override fun title(): String = context.getString(R.string.menu_import_title)

            override fun fill(body: LinearLayout) = fillImport(body)
        }

    // One draft and one builder while ODMain runs, so the builder opens where the admin left it.
    private val drafts by lazy { AdminDraft(store, settings::inUse) { toast(context.getString(R.string.builder_not_read)) } }
    private val builder by lazy { UnitBuilder(context, look, settings, drafts, publisher, pane) }
    private val targets by lazy { TargetsEditor(context, look, drafts, pane) }
    private val follow by lazy { FollowEditor(context, look, drafts, pane, directory) }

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
        sync.fetched = ::menuChanged
        // A check of my unit's feeds found other counts.
        feeds.changed = ::menuChanged
        // A family plugin offered a setting, took it back or changed its key.
        offered.changed = ::menuChanged
        // An admin picked a value in a family plugin's own picker.
        offered.picked = ::picked
    }

    fun stop() {
        feeds.changed = null
        offered.changed = null
        offered.picked = null
        pane.stop()
        adminSection = null
        serverSection = null
        feedsSection = null
        unitSection = null
    }

    // The pane where the admin left it, or on the menu; the admin check and the setup are asked again each time.
    fun open() {
        drawMode.stop()
        pen.stop()
        discover(handoffs.registry) // heals a family plugin's offer missed earlier
        admin.refresh(::adminAnswered)
        sync.fetch()
        pane.show()
    }

    // The admin check's answer: no admin page outlives a no, and the menu shows the answer if it is on top.
    private fun adminAnswered(shows: Boolean) {
        if (!shows) pane.back()
        menuChanged()
    }

    // A new setup, the admin check's answer, another server or my unit's feeds: the menu shows them if it is the page on
    // top.
    private fun menuChanged() {
        if (!pane.shows(menu)) return
        unitSection?.let(::showUnit)
        feedsSection?.let(::showFeeds)
        serverSection?.let(::showServer)
        adminSection?.let(::showAdmin)
    }

    private fun fillMenu(body: LinearLayout) {
        body.addView(look.heading(context.getString(R.string.prefs_my_unit)))
        val unit = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showUnit(unit)
        body.addView(unit, look.rowParams())
        unitSection = unit
        body.addView(look.heading(context.getString(R.string.menu_map)), look.rowParams())
        val dim = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showDim(dim)
        body.addView(dim, look.rowParams())
        body.addView(look.heading(context.getString(R.string.menu_near)), look.rowParams())
        val near = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showNear(near)
        body.addView(near, look.rowParams())
        body.addView(look.heading(context.getString(R.string.menu_timeline)), look.rowParams())
        val history = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showHistory(history)
        body.addView(history, look.rowParams())

        // My unit's feeds to follow, while it has any.
        val feeds = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showFeeds(feeds)
        body.addView(feeds)
        feedsSection = feeds

        // Another TAK server than the one ODMain calls, waiting for the user's word.
        val server = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showServer(server)
        body.addView(server)
        serverSection = server

        body.addView(look.heading(context.getString(R.string.prefs_help)), look.rowParams())
        body.addView(manualRow(), look.rowParams())

        // The admin settings only for those TAK calls admin, asked again each time the menu opens, as is the setup.
        val section = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        showAdmin(section)
        body.addView(section)
        adminSection = section
    }

    // The server's configuration, for admins only: Deploy App's promote makes one, and TAK says so.
    private fun showAdmin(section: LinearLayout) {
        section.removeAllViews()
        if (!admin.isAdmin()) return
        section.addView(look.heading(context.getString(R.string.menu_server)), look.rowParams())
        val live = settings.inUse().meta
        val state =
            live?.let { context.getString(R.string.setup_live, it.version.toString(), it.publisher) }
                ?: context.getString(R.string.setup_none)
        section.addView(look.caption(state), look.rowParams())
        val draft = drafts.draft.setup
        val orbat = draft.orbat
        val ownOrbat = orbat.format() != Setup.BUILT_IN.orbat.format()
        val ownFavourites = draft.palettes.values.any { it.entries.isNotEmpty() }
        val liveStale = settings.inUse().staleHours
        val pending = orbat.changeCount(settings.inUse().orbat)
        val targetsPending = draft.sendTo != settings.inUse().sendTo
        val followPending = draft.feeds != settings.inUse().feeds
        val pluginsPending = draft.plugins != settings.inUse().plugins
        val others = listOf(draft.staleHours != liveStale, targetsPending, followPending, pluginsPending).count { it }
        val favouritesPending = builder.pending() - pending - others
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
                    { pane.push(builder) },
                    selected = ownOrbat || pending > 0,
                ),
                look.cell(
                    context.getString(R.string.menu_favourites),
                    if (favouritesPending > 0) {
                        context.resources.getQuantityString(R.plurals.builder_pending, favouritesPending, favouritesPending)
                    } else {
                        context.getString(if (ownFavourites) R.string.menu_set else R.string.menu_built_in)
                    },
                    { pane.push(FavouritesEditor(context, look, drafts, pane)) },
                    selected = ownFavourites || favouritesPending > 0,
                ),
            )
        section.addView(look.grid(cells, 2), look.rowParams())
        val lines = draft.sendTo.lines.size
        val feeds = draft.feeds.lines.size
        val lists =
            listOf(
                look.cell(
                    context.getString(R.string.targets_cell),
                    lineCount(targetsPending, lines, R.string.targets_none),
                    { pane.push(targets) },
                    selected = lines > 0 || targetsPending,
                ),
                look.cell(
                    context.getString(R.string.follow_cell),
                    lineCount(followPending, feeds, R.string.follow_none),
                    { pane.push(follow) },
                    selected = feeds > 0 || followPending,
                ),
            )
        section.addView(look.grid(lists, 2), look.rowParams())
        showStale(section, draft.staleHours, liveStale)
        offered.offers.forEach { showPlugin(section, it) }
        val publish =
            look.chip(
                publisher.label(drafts),
                { publisher.ask(drafts, ::menuChanged) },
                Look.Kind.STRONG,
                enabled = publisher.publishable(drafts),
            )
        section.addView(publish, look.rowParams())
        val actions =
            listOf(
                look.chip(context.getString(R.string.menu_import), { pane.push(imports) }),
                look.chip(context.getString(R.string.menu_export), ::export),
            )
        section.addView(look.grid(actions, 2))
        section.addView(look.caption(context.getString(R.string.menu_hint)), look.rowParams())
    }

    // A list's cell value: one unpublished change, its lines, or [none].
    private fun lineCount(
        pending: Boolean,
        lines: Int,
        none: Int,
    ): String =
        when {
            pending -> context.resources.getQuantityString(R.plurals.builder_pending, 1, 1)
            lines > 0 -> context.resources.getQuantityString(R.plurals.targets_count, lines, lines)
            else -> context.getString(none)
        }

    // When enemy marks go stale on every phone, in the draft: each tap is one Undo step, published with the rest. The
    // published value keeps its segment, as does a draft's value from a template, if neither is one of the five.
    private fun showStale(
        section: LinearLayout,
        drafted: Int,
        live: Int,
    ) {
        val state = context.resources.getQuantityString(R.plurals.builder_pending, 1, 1).takeIf { drafted != live }
        section.addView(look.heading(listOfNotNull(context.getString(R.string.menu_stale), state).joinToString(", ")), look.rowParams())
        val hours = staleChoices(drafted, live)
        val options = hours.map { told(context, staleAge(it)) to Look.LIGHT }
        val control =
            look.segmented(options, hours.indexOf(drafted)) {
                if (!drafts.change(drafts.draft.setup.copy(staleHours = hours[it]))) toast(context.getString(R.string.builder_not_saved))
                showAdmin(section)
            }
        section.addView(control, look.rowParams())
    }

    // A family plugin's setting for the whole operation, in the draft: its caption and words are the plugin's, and each tap is
    // one Undo step, published with the rest. A value the draft holds that is none of the options, e.g. from a template or
    // another admin's setup, is one more segment until another is picked; with no value held the plugin's default is chosen.
    private fun showPlugin(
        section: LinearLayout,
        offer: SettingOffer,
    ) {
        val drafted =
            drafts.draft.setup.plugins
                .value(offer.provider, offer.setting)
        val live = settings.inUse().plugins.value(offer.provider, offer.setting)
        val state = context.resources.getQuantityString(R.plurals.builder_pending, 1, 1).takeIf { drafted != live }
        section.addView(look.heading(listOfNotNull(offer.label, state).joinToString(", ")), look.rowParams())
        if (offer.pick) return showPick(section, offer, drafted, live)
        val odd = drafted?.takeIf { !offer.has(it) }
        val labels = offer.options.map { it.label } + listOfNotNull(odd)
        val at = offer.options.indexOfFirst { it.value == drafted }
        val chosen =
            when {
                drafted == null -> offer.first
                at >= 0 -> at
                else -> offer.options.size
            }
        val control =
            look.segmented(labels.map { it to Look.LIGHT }, chosen) { tapped ->
                val value = offer.options.getOrNull(tapped)?.value ?: return@segmented
                val plugins =
                    drafts.draft.setup.plugins
                        .with(offer.provider, offer.setting, value)
                if (!drafts.change(drafts.draft.setup.copy(plugins = plugins))) toast(context.getString(R.string.builder_not_saved))
                showAdmin(section)
            }
        section.addView(control, look.rowParams())
    }

    // A picked setting's row: what the draft holds, in the plugin's own words, and the chips Pick… and, while the draft holds a
    // value, Clear. The words are the caption a pick on this phone returned for the value; else, for the value in use, the
    // offer's note; else only that it is set, or not. Pick… asks the plugin to open its own picker, whose answer sets the draft
    // ([picked]); Clear takes the draft's line away. Each is one Undo step, published with the rest.
    private fun showPick(
        section: LinearLayout,
        offer: SettingOffer,
        drafted: String?,
        live: String?,
    ) {
        val caption = drafted?.let { offered.caption(offer.provider, offer.setting, it) }
        val words =
            offer.holds(drafted, live, caption) ?: context.getString(if (drafted != null) R.string.menu_set else R.string.menu_not_set)
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val text =
            look.heading(words).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val chips = mutableListOf(look.chip(context.getString(R.string.menu_pick), { offered.pick(offer) }))
        if (drafted != null) chips += look.chip(context.getString(R.string.menu_clear), { clearPick(section, offer) })
        chips.forEach {
            row.addView(
                it,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = look.dp(CHIP_GAP_DP)
                },
            )
        }
        section.addView(row, look.rowParams())
    }

    // The draft without a value for the picked setting [offer]: its plugin's own default holds again, once published.
    private fun clearPick(
        section: LinearLayout,
        offer: SettingOffer,
    ) {
        val plugins =
            drafts.draft.setup.plugins
                .without(offer.provider, offer.setting)
        if (!drafts.change(drafts.draft.setup.copy(plugins = plugins))) toast(context.getString(R.string.builder_not_saved))
        showAdmin(section)
    }

    // An admin picked [value] for [offer] in its plugin's own picker, while an admin: the draft's value, one Undo step as a tap on a
    // segment is. The menu draws again when the setting's answer is taken.
    private fun picked(
        offer: SettingOffer,
        value: String,
    ) {
        if (!admin.isAdmin()) return
        val plugins =
            drafts.draft.setup.plugins
                .with(offer.provider, offer.setting, value)
        if (!drafts.change(drafts.draft.setup.copy(plugins = plugins))) toast(context.getString(R.string.builder_not_saved))
    }

    // My unit's feeds, checked now: a row that says what its Inbox line says, and opens their sheet. Open Data Sync there
    // closes the pane first, so Data Sync's own list is not under it.
    private fun showFeeds(section: LinearLayout) {
        section.removeAllViews()
        val check = feeds.check()
        if (check.rows.isEmpty()) return
        section.addView(look.heading(feeds.title()), look.rowParams())
        val row = look.glyphRow(FEED, feeds.summary(check), CHEVRON, { feeds.show(pane::close) })
        section.addView(row, look.rowParams())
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
                    admin.refresh(::adminAnswered)
                }
                showServer(section)
            })
        section.addView(use, look.rowParams())
    }

    // My unit, this device's own: the ORBAT picker, with No unit to clear it once one is picked.
    private fun showUnit(row: LinearLayout) {
        val orbat = settings.orbat()
        val title = orbat.unit(settings.myUnitId())?.let(orbat::label) ?: context.getString(R.string.pick_your_unit)
        row.removeAllViews()
        row.addView(look.glyphRow(UNIT, title, CHEVRON, { pickUnit(row) }))
    }

    private fun pickUnit(row: LinearLayout) {
        val mine = settings.myUnitId()
        val none = mine?.let { context.getString(R.string.unit_none) to { setUnit(row, null) } }
        UnitPicker(context, look).show(settings.orbat(), mine, none) { setUnit(row, it.id) }
    }

    private fun setUnit(
        row: LinearLayout,
        id: String?,
    ) {
        settings.setMyUnitId(id)
        showUnit(row)
    }

    // The user manual, as on the settings page: TPP builds carry it, others say so.
    private fun manualRow() =
        if (UserManual.inBuild(context)) {
            look.glyphRow(MANUAL, context.getString(R.string.prefs_manual), CHEVRON, {
                (MapView.getMapView()?.context as? Activity)?.let { UserManual.open(context, it) }
            })
        } else {
            look.caption(context.getString(R.string.prefs_manual_missing))
        }

    // The wash-out control in [row], redrawn there on each tap: the pane stays, so no tap falls through to the map.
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

    // The Inbox's one setting, this device's own and applied at once: what counts as near me. A value of its own is the
    // third segment, which a tap opens with that value in it; until there is one, the segment reads "Own…".
    private fun showNear(row: LinearLayout) {
        val radii = InboxPrefs.RADII
        val radius = settings.inboxRadius()
        val own = radius !in radii
        val third = if (own) InboxPrefs.told(radius, locale) else context.getString(R.string.near_own_segment)
        val options = (radii.map { InboxPrefs.told(it, locale) } + third).map { it to Look.LIGHT }
        row.removeAllViews()
        row.addView(
            look.segmented(options, if (own) radii.size else radii.indexOf(radius), toggles = true) {
                if (it < radii.size) setNear(row, radii[it]) else askNear(row, if (own) InboxPrefs.km(radius, locale) else "")
            },
        )
    }

    private fun askNear(
        row: LinearLayout,
        initial: String,
    ) = look.ask(context.getString(R.string.near_own), initial, decimal = true) { text ->
        val metres = InboxPrefs.typed(text)
        if (metres != null) setNear(row, metres) else toast(context.getString(R.string.bad_near))
        metres != null
    }

    private fun setNear(
        row: LinearLayout,
        metres: Int,
    ) {
        settings.setInboxRadius(metres)
        radiusChanged()
        showNear(row)
    }

    // How far back Timelines reach and read, this device's own choice, in [row], redrawn there on each tap: Timelines
    // take it as they open.
    private fun showHistory(row: LinearLayout) {
        val choices = TimelineHistory.entries
        val words =
            mapOf(
                TimelineHistory.DAY to R.string.history_24h,
                TimelineHistory.THREE_DAYS to R.string.history_3d,
                TimelineHistory.WEEK to R.string.history_7d,
            )
        val options = choices.map { context.getString(words.getValue(it)) to Look.LIGHT }
        row.removeAllViews()
        row.addView(
            look.segmented(options, choices.indexOf(settings.timelineHistory())) {
                settings.setTimelineHistory(choices[it])
                showHistory(row)
            },
        )
    }

    // The draft as a template file, for the admin alone: a file does nothing on any phone.
    private fun export() {
        val file = TemplateFiles.export(drafts.draft.setup, engine.dtg())
        toast(if (file == null) context.getString(R.string.menu_export_failed) else context.getString(R.string.menu_exported, file.path))
    }

    // The template files in ATAK's export folder, newest first as TemplateFiles lists them; a tap asks before it fills.
    private fun fillImport(body: LinearLayout) {
        val files = TemplateFiles.candidates()
        if (files.isEmpty()) body.addView(look.caption(context.getString(R.string.menu_no_templates)))
        val date = DateFormat.getDateInstance(DateFormat.SHORT, wordsLocale(context))
        files.forEach { file ->
            val made = "${date.format(Date(file.lastModified()))} ${clock(file.lastModified())}"
            body.addView(look.cell(made, file.name, { confirmImport(file) }), look.rowParams())
        }
    }

    // What the template holds, before it fills the draft: one Undo step there, nothing on any other phone. Its units take
    // ids as Start over gives them ([Setup.filledFrom]). Filled, the builder takes the import list's place, so ‹ goes back
    // to the menu.
    private fun confirmImport(file: File) {
        val setup = TemplateFiles.read(file) ?: return toast(context.getString(R.string.menu_not_template))
        val favourites = Identity.entries.sumOf { setup.palette(it).entries.size }
        val units = setup.orbat.units.size
        val summary =
            listOfNotNull(
                context.resources.getQuantityString(R.plurals.menu_units, units, units),
                context.resources.getQuantityString(R.plurals.menu_favourite_count, favourites, favourites).takeIf { favourites > 0 },
                context.getString(R.string.stale_after, told(context, staleAge(setup.staleHours))),
            ).joinToString(", ")
        lateinit var confirm: Dialog
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.caption(file.name, mono = true))
                addView(look.caption(summary), look.rowParams())
                addView(look.caption(context.getString(R.string.menu_import_fills)), look.rowParams())
                val buttons =
                    listOf(
                        look.cancel { confirm.dismiss() },
                        look.chip(context.getString(R.string.menu_fill), {
                            confirm.dismiss()
                            if (!drafts.change(drafts.draft.setup.filledFrom(setup))) toast(context.getString(R.string.builder_not_saved))
                            builder.tell(context.getString(R.string.menu_filled, file.name))
                            pane.replace(builder)
                        }, Look.Kind.STRONG),
                    )
                addView(look.grid(buttons, 2), look.rowParams())
            }
        confirm = look.sheet(body, WIDTH_DP, context.getString(R.string.menu_import_title))
    }

    private fun toast(text: String) = Toast.makeText(MapView.getMapView().context, text, Toast.LENGTH_LONG).show()

    companion object {
        /** The menu item's toolbar reference. */
        const val IDENTIFIER = "fi.opendefence.atak.main.menu"

        private val DIM_LEVELS = listOf(0, 25, 50, 75)

        // The import confirm sheet's width.
        private const val WIDTH_DP = 400
        private const val FEED = "▤"
        private const val UNIT = "⚑"
        private const val MANUAL = "?"
        private const val CHIP_GAP_DP = 8
        private const val CHEVRON = "›"
    }
}
