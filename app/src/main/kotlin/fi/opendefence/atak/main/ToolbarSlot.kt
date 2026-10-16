package fi.opendefence.atak.main

import com.atakmap.android.navigation.NavButtonManager
import com.atakmap.android.navigation.models.LoadoutItemModel
import com.atakmap.android.navigation.views.loadout.LoadoutManager
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog

/**
 * Keeps ODMain's tools on ATAK's toolbar. ATAK resolves the toolbar when it starts, before plugins load, drops buttons
 * it cannot find yet and never looks again; so once ATAK knows all [identifiers], the toolbar is read back from its
 * saved form. The first time ever, the first tool also goes in the slot left of the menu; after that, the toolbar is
 * the user's (or the admin's loadout).
 */
internal class ToolbarSlot(
    private val identifiers: List<String>,
    private val settings: Settings,
    private val log: PluginLog,
) : NavButtonManager.OnModelListChangedListener {
    private var done = false

    fun start() {
        NavButtonManager.getInstance()?.addModelListChangedListener(this)
        onModelListChanged() // in case ATAK already knows it
    }

    fun stop() {
        NavButtonManager.getInstance()?.removeModelListChangedListener(this)
    }

    override fun onModelListChanged() {
        if (done) return
        val buttons = NavButtonManager.getInstance() ?: return
        if (identifiers.any { buttons.getModelByReference(it) == null }) return
        val loadouts = LoadoutManager.getInstance() ?: return
        val loadout = loadouts.currentLoadout ?: return
        done = true
        settings.loadout(loadout.uid)?.let { LoadoutItemModel.fromStringSet(it) }?.let(loadout::copy)
        if (!settings.pinned()) {
            loadout.setButton(0, buttons.getModelByReference(identifiers.first()))
            loadout.persist()
            settings.setPinned()
            log.info("tool put on the toolbar")
        }
        loadouts.notifyLoadoutChanged(loadout)
    }
}
