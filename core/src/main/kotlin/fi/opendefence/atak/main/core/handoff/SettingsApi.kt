package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic

/**
 * A family plugin's offer of one setting that holds for the whole operation (`contract/IN-ATAK.md`, `P.SETTING_OFFER`):
 * [setting], a topic, under the caption [label], and 2 to [SettingsApi.MAX_OPTIONS] [options], the one at [first] being
 * the plugin's default. A picked setting ([pick]) has no options: the plugin's own picker chooses its value, and while the
 * setup holds none, the plugin's own default holds. ODMain reads no meaning into any of it. [key] is the provider's
 * token, which ODMain echoes in every `P.SETTING` and `P.SETTING_PICK`.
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
    /** A picked setting (`pick=1`): no [options], and a value the plugin's own picker chooses. */
    val pick: Boolean = false,
    /**
     * The plugin's words for the value in use on this phone (`note`), e.g. a chat's name: a text. It may change from one
     * offer to the next. Only with [pick].
     */
    val note: String? = null,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(Topic.isToken(setting)) { "not a setting's name" }
        require(ConfigText.isLabel(label)) { "not a label" }
        if (pick) {
            require(options.isEmpty() && first == 0) { "a picked setting has no options and no default of ODMain's" }
        } else {
            require(options.size in SettingsApi.MIN_OPTIONS..SettingsApi.MAX_OPTIONS) { "2 to 4 options" }
            require(options.map { it.value }.toSet().size == options.size) { "a value once" }
            require(first in options.indices) { "no such option" }
        }
        require(note == null || (pick && Snapshot.isText(note))) { "a note is a text, and only a picked setting's" }
        require(HandoffApi.isToken(key)) { "not a key" }
        require(version in 1..HandoffApi.MAX_VERSION) { "not an API version" }
    }

    /** The value that holds while the setup holds none: the default option's; none for a picked setting, whose plugin's own holds. */
    val default: String? get() = options.getOrNull(first)?.value

    /** Whether [value] is one of the options'. */
    fun has(value: String): Boolean = options.any { it.value == value }

    /**
     * What a picked setting's row says the draft holds, in the plugin's own words: the [caption] a pick on this phone
     * returned for the [drafted] value; else, when [drafted] is the value [inUse], the offer's [note]; else null, and the
     * row says only whether there is a value. Null too while [drafted] is none.
     */
    fun holds(
        drafted: String?,
        inUse: String?,
        caption: String?,
    ): String? =
        when {
            drafted == null -> null
            caption != null -> caption
            drafted == inUse -> note
            else -> null
        }
}

/** How a plugin's own picker ended (`P.SETTING_PICK.result`). */
enum class SettingPickState(
    internal val wire: String,
) {
    /** The user picked a value. */
    PICKED("picked"),

    /** The user closed the picker without one. */
    CANCEL("cancel"),
}

/**
 * A provider's `P.SETTING_PICK.result`: the [call] it answers, the [key] it echoes (null when it carries none, for
 * [SettingsRegistry] to refuse as forged), and its [state]. A `picked` result carries the [value] picked and the [caption]
 * that names it; a `cancel` carries neither.
 */
data class PickResult(
    val call: String,
    val key: String?,
    val state: SettingPickState,
    val value: String? = null,
    val caption: String? = null,
) {
    init {
        require(HandoffApi.isToken(call)) { "not a call" }
        when (state) {
            SettingPickState.PICKED -> require(value != null && caption != null) { "a pick names a value and a caption" }
            SettingPickState.CANCEL -> require(value == null && caption == null) { "a cancel names neither" }
        }
        require(value == null || Request.isValue(value)) { "not a value" }
        require(caption == null || Snapshot.isText(caption)) { "not a text" }
    }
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
    const val PICK = HandoffApi.PREFIX + "SETTING_PICK"
    const val PICK_RESULT = "$PICK.result"

    /** A setting has 2 to 4 options. */
    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 4

    /** The extras `:app` copies from each message ODMain receives. */
    val OFFER_KEYS = setOf("v", "provider", "setting", "label", "opts", "nonce", "key", "pick", "note")
    val WITHDRAW_KEYS = setOf("v", "provider", "nonce")
    val PICK_RESULT_KEYS = setOf("v", "call", "key", "state", "value", "caption")

    /**
     * The offer and the nonce it echoes, or null unless every listed extra is well formed: `v` an API version, `provider`
     * a provider id, `setting` a topic, `label` a label, `opts` 2 to 4 options as in Fires, `key` a token. A picked setting
     * (`pick=1`) has no `opts`, and with `opts` is malformed; `pick` is only `1`; `note` is a text, and only with `pick=1`.
     */
    fun decodeOffer(extras: Map<String, String>): Echoed<SettingOffer>? {
        val version = HandoffApi.wellFormed(extras, OFFER_KEYS) ?: return null
        val provider = extras["provider"] ?: return null
        val setting = extras["setting"] ?: return null
        val label = extras["label"] ?: return null
        val pick =
            when (extras["pick"]) {
                null -> false
                "1" -> true
                else -> return null
            }
        val (options, first) =
            if (pick) {
                if ("opts" in extras) return null
                emptyList<FiresOption>() to 0
            } else {
                FiresApi.options(extras["opts"] ?: return null) ?: return null
            }
        val key = extras["key"] ?: return null
        // The offer checks itself, a note included; here a refusal is a malformed message.
        return try {
            Echoed(SettingOffer(provider, setting, label, options, first, key, version, pick, extras["note"]), extras["nonce"])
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

    /**
     * ODMain's SETTING_PICK to the plugin that offered the picked setting [offer], under [call], a fresh token: the plugin
     * opens its own picker, and answers with a `P.SETTING_PICK.result` that echoes [call] and its key.
     */
    fun encodePick(
        offer: SettingOffer,
        call: String,
    ): Map<String, String> {
        require(offer.pick) { "not a picked setting" }
        require(HandoffApi.isToken(call)) { "not a call" }
        return mapOf(
            "v" to "${offer.version}",
            "provider" to offer.provider,
            "key" to offer.key,
            "setting" to offer.setting,
            "call" to call,
        )
    }

    /**
     * The provider's answer to a pick, or null unless every listed extra is well formed: `v` an API version, `call` a
     * token, `state` `picked` or `cancel` and, with `picked`, `value` a value and `caption` a text; with `cancel` they
     * are ignored. A missing or wrong `key` passes on as it came, for [SettingsRegistry] to refuse as forged. It never
     * throws.
     */
    fun decodePickResult(extras: Map<String, String>): PickResult? {
        HandoffApi.wellFormed(extras, PICK_RESULT_KEYS) ?: return null
        val call = extras["call"]?.takeIf(HandoffApi::isToken) ?: return null
        val state = SettingPickState.entries.firstOrNull { it.wire == extras["state"] } ?: return null
        if (state == SettingPickState.CANCEL) return PickResult(call, extras["key"], state)
        val value = extras["value"]?.takeIf(Request::isValue) ?: return null
        val caption = extras["caption"]?.takeIf(Snapshot::isText) ?: return null
        return PickResult(call, extras["key"], state, value, caption)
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
