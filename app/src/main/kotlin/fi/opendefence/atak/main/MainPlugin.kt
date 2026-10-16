package fi.opendefence.atak.main

import android.content.Context
import com.atak.plugins.impl.PluginContextProvider
import com.atakmap.android.cot.detail.CotDetailManager
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.enemy.EnemyTool
import fi.opendefence.atak.main.friendly.FriendlyTool
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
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
    private var settings: Settings? = null
    private var tools: List<MarkerTool> = emptyList()

    override fun onStart() {
        CotDetailManager.getInstance().registerHandler(detailHandler)
        // Built here, not in the constructor: they read ATAK's map and preferences, which exist once ATAK starts us.
        val started = Settings(log, ::refreshAll).also { it.start() }
        settings = started
        tools = listOf(EnemyTool(context, ui, engine, started), FriendlyTool(context, ui, engine, started))
        tools.forEach { ui?.addToolbarItem(it.toolbarItem) }
        log.info("started")
    }

    override fun onStop() {
        tools.forEach {
            it.stop()
            ui?.removeToolbarItem(it.toolbarItem)
        }
        tools = emptyList()
        settings?.stop()
        settings = null
        CotDetailManager.getInstance().unregisterHandler(detailHandler)
        log.info("stopped")
    }

    private fun refreshAll() = tools.forEach { it.refresh() }

    private companion object {
        const val TAG = "OdMain"
    }
}
