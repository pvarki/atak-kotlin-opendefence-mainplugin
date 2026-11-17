package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic

/**
 * A family plugin's offer of one setting that holds for the whole operation (`contract/IN-ATAK.md`, `P.SETTING_OFFER`):
 * [setting], a topic, under the caption [label], and 2 to [SettingsApi.MAX_OPTIONS] [options], the one at [first] being
 * the plugin's default. ODMain reads no meaning into any of it. [key] is the provider's token, which ODMain echoes in
 * every `P.SETTING`.
 */
data class SettingOffer(
    /** The provider's id, as in [Offer.provider]. */
    val provider: String,
    val setting: String,
    /** The setting's caption in the admin section: a label. */
    val label: String,
    val options: List<FiresOption>,
    /** The index of the default option. */
    val first: Int,
    val key: String,
    /** The in-ATAK API version the provider speaks. */
    val version: Int = HandoffApi.VERSION,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(Topic.isToken(setting)) { "not a setting's name" }
        require(ConfigText.isLabel(label)) { "not a label" }
        require(options.size in SettingsApi.MIN_OPTIONS..SettingsApi.MAX_OPTIONS) { "2 to 4 options" }
        require(options.map { it.value }.toSet().size == options.size) { "a value once" }
        require(first in options.indices) { "no such option" }
        require(HandoffApi.isToken(key)) { "not a key" }
        require(version in 1..HandoffApi.MAX_VERSION) { "not an API version" }
    }

    /** The value that holds while the setup holds none: the default option's. */
    val default: String get() = options[first].value

    /** Whether [value] is one of the options'. */
    fun has(value: String): Boolean = options.any { it.value == value }
}

/** What ODMain tells [provider] of the setting [setting] (`P.SETTING`): the [value] the setup in use holds, or none. */
data class SettingValue(
    val provider: String,
    val key: String,
    val setting: String,
    /** The setup in use, as `P.UNIT_RESULT` names it. */
    val setup: String,
    val value: String?,
)

/**
 * The settings messages of the in-ATAK API (`contract/IN-ATAK.md`, Settings), as plain extras maps, decoded as [FiresApi]
 * decodes the fires': only the listed keys, each a plain short value; a missing or malformed one rejects the whole
 * message with null, and any other key is ignored. The echoed `nonce` passes on as it came, for [SettingsRegistry] to
 * refuse as forged. What ODMain emits is checked against the contract's grammars first. Decoding never throws.
 */
object SettingsApi {
    const val OFFER = HandoffApi.PREFIX + "SETTING_OFFER"
    const val WITHDRAW = HandoffApi.PREFIX + "SETTING_WITHDRAW"
    const val SETTING = HandoffApi.PREFIX + "SETTING"

    /** A setting has 2 to 4 options. */
    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 4

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS = setOf("v", "provider", "setting", "label", "opts", "nonce", "key")
    val WITHDRAW_KEYS = setOf("v", "provider", "nonce")

    /**
     * The offer and the nonce it echoes, or null unless every listed extra is well formed: `v` an API version, `provider`
     * a provider id, `setting` a topic, `label` a label, `opts` 2 to 4 options as in Fires, `key` a token.
     */
    fun decodeOffer(extras: Map<String, String>): Echoed<SettingOffer>? {
        val version = HandoffApi.wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val setting = extras["setting"] ?: return null
        val label = extras["label"] ?: return null
        val (options, first) = FiresApi.options(extras["opts"] ?: return null) ?: return null
        val key = extras["key"] ?: return null
        // The offer checks itself; here a refusal is a malformed message.
        return try {
            Echoed(SettingOffer(provider, setting, label, options, first, key, version), extras["nonce"])
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** The provider that withdraws its settings, and the nonce it echoes. */
    fun decodeWithdraw(extras: Map<String, String>): Echoed<String>? {
        HandoffApi.wellFormed(extras, WITHDRAW_KEYS)?.takeIf { it in HandoffApi.VERSION_MIN..HandoffApi.VERSION } ?: return null
        val provider = extras["provider"]?.takeIf(Offer::isProvider) ?: return null
        return Echoed(provider, extras["nonce"])
    }

    /** ODMain's SETTING to the plugin that holds [value]'s key: the setup's value for the setting, if it holds one. */
    fun encode(value: SettingValue): Map<String, String> {
        require(Offer.isProvider(value.provider) && HandoffApi.isToken(value.key)) { "not a provider and a key" }
        require(Topic.isToken(value.setting) && UnitApi.isSetup(value.setup)) { "not a setting and a setup" }
        require(value.value == null || Request.isValue(value.value)) { "not a value" }
        val map =
            buildMap {
                put("v", "${HandoffApi.VERSION}")
                put("provider", value.provider)
                put("key", value.key)
                put("setting", value.setting)
                put("setup", value.setup)
                value.value?.let { put("value", it) }
            }
        require(map.size <= HandoffApi.MAX_EXTRAS && map.values.all { it.length <= HandoffApi.MAX_VALUE }) { "too much for a message" }
        return map
    }
}
