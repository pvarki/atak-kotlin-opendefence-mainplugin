package fi.opendefence.atak.main

import android.content.Context
import com.atak.plugins.impl.PluginContextProvider
import com.atakmap.android.cot.detail.CotDetailManager
import fi.opendefence.atak.main.admin.ConfigMenu
import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.enemy.EnemyTool
import fi.opendefence.atak.main.friendly.FriendlyTool
import fi.opendefence.atak.main.marker.Ageing
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.FireEditor
import fi.opendefence.atak.main.marker.MapDimmer
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.Pen
import gov.tak.api.plugin.IPlugin
import gov.tak.api.plugin.IServiceController
import gov.tak.api.ui.IHostUIService

/**
 * The plugin's composition root. ATAK creates it from assets/plugin.xml;
 * whatever onStart registers, onStop unregisters.
 */
class MainPlugin(
    services: IServiceController,
) : IPlugin {
    private val context: Context =
        requireNotNull(services.getService(PluginContextProvider::class.java))
            .pluginContext
            .apply { setTheme(R.style.PluginTheme) }
    private val ui: IHostUIService? = services.getService(IHostUIService::class.java)
    private val log = PluginLog(TAG)
    private val detailHandler = OdmainDetailHandler(log)
    private val engine = MarkerEngine(context, log)
    private val drawMode = DrawMode(context, engine)
    private val pen = Pen(context, engine)
    private val fire = FireEditor(context, engine)
    private val dimmer = MapDimmer()
    private val ageing = Ageing(context)
    private var tools: List<MarkerTool> = emptyList()
    private var menu: ConfigMenu? = null
    private var toolbarSlot: ToolbarSlot? = null

    override fun onStart() {
        CotDetailManager.getInstance().registerHandler(detailHandler)
        // Built here, not in the constructor: they read ATAK's map and preferences, which exist once ATAK starts us.
        val settings = Settings(log)
        engine.start(settings)
        tools =
            listOf(EnemyTool(context, engine, drawMode, pen, fire, settings), FriendlyTool(context, engine, drawMode, pen, fire, settings))
        tools.forEach { ui?.addToolbarItem(it.toolbarItem) }
        menu =
            ConfigMenu(context, engine, settings, dimmer, drawMode, pen, DraftStore(log)).also {
                ui?.addToolbarItem(it.toolbarItem) // in ATAK's menu
            }
        toolbarSlot = ToolbarSlot(tools.map { it.identifier } + ConfigMenu.IDENTIFIER, settings, log).also { it.start() } // Enemy first
        dimmer.set(settings.dim())
        ageing.start(settings)
        log.info("started")
    }

    override fun onStop() {
        tools.forEach {
            it.stop()
            ui?.removeToolbarItem(it.toolbarItem)
        }
        tools = emptyList()
        menu?.let {
            it.stop()
            ui?.removeToolbarItem(it.toolbarItem)
        }
        menu = null
        engine.look.dismissAll() // the sheets opened from the popup and the menu, too
        engine.stop()
        dimmer.stop()
        ageing.stop()
        toolbarSlot?.stop()
        toolbarSlot = null
        CotDetailManager.getInstance().unregisterHandler(detailHandler)
        log.info("stopped")
    }

    private companion object {
        const val TAG = "OdMain"
    }
}
