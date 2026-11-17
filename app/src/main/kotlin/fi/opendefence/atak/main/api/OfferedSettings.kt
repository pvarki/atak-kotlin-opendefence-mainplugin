package fi.opendefence.atak.main.api

import android.os.SystemClock
import fi.opendefence.atak.main.config.Settings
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
 * use. Counts only at AUDIT: never a label, a name or a value. On the thread ATAK delivers broadcasts on.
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
