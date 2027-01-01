package fi.opendefence.atak.main.api

import android.os.SystemClock
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.handoff.PickResult
import fi.opendefence.atak.main.core.handoff.SettingOffer
import fi.opendefence.atak.main.core.handoff.SettingValue
import fi.opendefence.atak.main.core.handoff.SettingsApi
import fi.opendefence.atak.main.core.handoff.SettingsRegistry
import fi.opendefence.atak.main.core.handoff.UnitApi
import fi.opendefence.atak.main.core.handoff.Verdict

/**
 * ODMain's end of the settings API (`contract/IN-ATAK.md`, Settings): the settings the family plugins offer for the whole
 * operation, which an admin sets in the admin section of the menu and the setup carries. It decides nothing about a
 * setting: the name, the words and the options are the plugin's. A plugin is told only the value of the setup in use,
 * never an admin's draft: when it first offers a setting with a key, and for every live offer when a setup is taken into
 * use. A picked setting's value comes from its plugin's own picker, which an admin opens from the admin section: the pick
 * call goes out with the plugin's key, and the answer, if it is the live call's with that key, sets the admin's draft
 * through [picked]. Counts only at AUDIT: never a label, a name, a caption or a value. On the thread ATAK delivers
 * broadcasts on.
 */
internal class OfferedSettings(
    /** This start's nonce, the one the other registries hold. */
    nonce: String,
    private val settings: Settings,
    private val refusals: Refusals,
) {
    private val registry = SettingsRegistry(nonce) { SystemClock.elapsedRealtime() }

    /** The live settings, in the order they were first offered: the admin section's rows. */
    val offers: List<SettingOffer> get() = registry.offers

    /** Tells that the live settings changed, for the admin section to draw again; set by the menu. */
    var changed: (() -> Unit)? = null

    /** Tells that an admin picked [value] for a picked setting, for the menu to put it in the draft; set by the menu. */
    var picked: ((SettingOffer, String) -> Unit)? = null

    /** Takes a plugin's SETTING_OFFER; one new here, or with a new key, is told the value of the setup in use at once. */
    fun offer(
        offer: SettingOffer,
        nonce: String?,
    ): Verdict {
        val before = registry.offers
        val fresh = registry.isNew(offer)
        val verdict = registry.offer(offer, nonce)
        if (verdict == Verdict.TAKEN && fresh) send(offer)
        if (registry.offers != before) changed?.invoke()
        return verdict
    }

    /** Takes every setting of [provider] off, if the withdrawal echoes this start's nonce. */
    fun withdraw(
        provider: String,
        nonce: String?,
    ): Verdict {
        val before = registry.offers
        val verdict = registry.withdraw(provider, nonce)
        if (registry.offers != before) changed?.invoke()
        return verdict
    }

    /** What the plugin called [value] of its picked setting [setting] when a pick on this phone returned it, if it did. */
    fun caption(
        provider: String,
        setting: String,
        value: String,
    ): String? = registry.caption(provider, setting, value)

    /**
     * The admin tapped Pick… for [offer]: asks its plugin to open its own picker, under a fresh call that replaces the one
     * before. Nothing goes out for a setting that is no longer a live picked one.
     */
    fun pick(offer: SettingOffer) {
        val call = newToken()
        val live = registry.beginPick(offer.provider, offer.setting, call) ?: return
        broadcast(SettingsApi.PICK, SettingsApi.encodePick(live, call))
    }

    /**
     * A plugin's answer to a pick. A `picked` one for the live call, with its plugin's key, within 10 minutes of the tap,
     * is told to [picked] and the admin section draws again, for its caption shows; a `cancel` ends the call. Any other
     * is refused, and its verdict is for the AUDIT log.
     */
    fun pickResult(result: PickResult): Verdict {
        val outcome = registry.pickResult(result)
        val offer = outcome.offer
        val value = outcome.value
        if (outcome.verdict == Verdict.TAKEN && offer != null && value != null) {
            picked?.invoke(offer, value)
            changed?.invoke()
        }
        return outcome.verdict
    }

    /** A setup was taken into use: tells every plugin that has a live offer the value it now holds. */
    fun applied() = registry.offers.forEach(::send)

    // The setup in use's value for the offer's setting, or none: the plugin's default then holds.
    private fun send(offer: SettingOffer) {
        val inUse = settings.inUse()
        val meta = inUse.meta
        val setup = UnitApi.setupLabel(meta?.setupId, meta?.version)
        val value = SettingValue(offer.provider, offer.key, offer.setting, setup, inUse.plugins.value(offer.provider, offer.setting))
        val extras =
            try {
                SettingsApi.encode(value)
            } catch (_: IllegalArgumentException) {
                refusals.note("settings a plugin cannot be told")
                return
            }
        broadcast(SettingsApi.SETTING, extras)
    }
}
