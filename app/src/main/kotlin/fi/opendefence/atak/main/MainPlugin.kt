package fi.opendefence.atak.main

import android.content.Context
import com.atak.plugins.impl.PluginContextProvider
import com.atakmap.android.cot.detail.CotDetailManager
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.enemy.EnemyTool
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
    private val enemy = EnemyTool(context, ui, log)

    override fun onStart() {
        CotDetailManager.getInstance().registerHandler(detailHandler)
        ui?.addToolbarItem(enemy.toolbarItem)
        log.info("started")
    }

    override fun onStop() {
        enemy.stop()
        ui?.removeToolbarItem(enemy.toolbarItem)
        CotDetailManager.getInstance().unregisterHandler(detailHandler)
        log.info("stopped")
    }

    private companion object {
        const val TAG = "OdMain"
    }
}
