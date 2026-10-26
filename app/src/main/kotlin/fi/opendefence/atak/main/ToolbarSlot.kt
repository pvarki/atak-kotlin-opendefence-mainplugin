package fi.opendefence.atak.main

import com.atakmap.android.navigation.NavButtonManager
import com.atakmap.android.navigation.models.LoadoutItemModel
import com.atakmap.android.navigation.models.NavButtonModel
import com.atakmap.android.navigation.views.loadout.LoadoutManager
import com.atakmap.android.util.ATAKConstants
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.OneTool
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.marker.MarkerTool

/**
 * Keeps ODMain's tools on ATAK's toolbar. ATAK resolves the toolbar when it starts, before plugins load, drops buttons
 * it cannot find yet and never looks again; so once ATAK knows all [identifiers], the toolbar is read back from its
 * saved form. The first time ever, Markers goes in the slot left of the menu if it is free, else in the first free
 * slot; the [inbox] goes in the first free slot from 1, tried again at each start until it is on the toolbar once.
 * Never over another button, so a full toolbar stays as it is. After that, the toolbar is the user's (or the admin's
 * loadout): a button the user takes off stays off. A toolbar that holds the Enemy or Friendly references of
 * pre-release ODMain builds gets Markers in Enemy's slot first, else Friendly's ([OneTool]).
 */
internal class ToolbarSlot(
    private val identifiers: List<String>,
    private val inbox: String,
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
        if ((identifiers + inbox).any { buttons.getModelByReference(it) == null }) return
        val loadouts = LoadoutManager.getInstance() ?: return
        val loadout = loadouts.currentLoadout ?: return
        done = true
        settings.loadout(loadout.uid)?.let { LoadoutItemModel.fromStringSet(it) }?.let(loadout::copy)
        if (oneTool(loadout, buttons)) log.info("one marker tool on the toolbar")
        if (!settings.pinned()) {
            if (pin(loadout, buttons.getModelByReference(MarkerTool.IDENTIFIER), 0 until SLOTS)) log.info("tool on the toolbar")
            settings.setPinned() // once, even with no slot free: after that the toolbar is the user's
        }
        if (!settings.inboxPinned() && pin(loadout, buttons.getModelByReference(inbox), 1 until SLOTS)) {
            log.info("inbox on the toolbar")
            settings.setInboxPinned() // only once it is there: a full toolbar is tried again at the next start
        }
        loadouts.notifyLoadoutChanged(loadout)
    }

    // [model] in the first free one of [slots], never over another button; whether it is on the toolbar now.
    private fun pin(
        loadout: LoadoutItemModel,
        model: NavButtonModel,
        slots: IntRange,
    ): Boolean {
        if (loadout.containsButton(model)) return true
        val free = slots.firstOrNull { loadout.getButton(slot(it)) == null } ?: return false
        loadout.setButton(free, model)
        loadout.persist()
        return true
    }

    // Enemy's slot, else Friendly's, to Markers, and the two off, as OneTool has it; whether either was there.
    private fun oneTool(
        loadout: LoadoutItemModel,
        buttons: NavButtonManager,
    ): Boolean {
        val slots = (0 until SLOTS).map { loadout.getButton(slot(it))?.reference }
        val after = OneTool.merged(slots, MarkerTool.IDENTIFIER) ?: return false
        after.forEachIndexed { i, reference ->
            if (reference == slots[i]) return@forEachIndexed
            if (reference == null) loadout.removeButton(slot(i)) else loadout.setButton(i, buttons.getModelByReference(reference))
        }
        loadout.persist()
        return true
    }

    // ATAK's key for a toolbar slot, as its loadout names it.
    private fun slot(index: Int) = "${ATAKConstants.getPackageName()}:id/tak_nav_button_$index"

    private companion object {
        const val SLOTS = 6 // the toolbar of ATAK 5.6 and 5.8: tak_nav_button_0 to 5
    }
}
