package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic

/**
 * One value an admin set for a family plugin's setting (`contract/setup.md`, `odmain_plugins`): the plugin's [provider],
 * its [setting] and the [value] chosen. ODMain reads no meaning into any of it.
 */
data class PluginSetting(
    val provider: String,
    val setting: String,
    val value: String,
) {
    init {
        require(Offer.isProvider(provider)) { "not a provider id" }
        require(Topic.isToken(setting)) { "not a setting's name" }
        require(Request.isValue(value)) { "not a value" }
    }

    companion object {
        /** Whether the three words are a provider id, a topic and a value. */
        fun isLine(
            provider: String,
            setting: String,
            value: String,
        ): Boolean = Offer.isProvider(provider) && Topic.isToken(setting) && Request.isValue(value)
    }
}

/**
 * The family plugins' settings of a setup: up to [MAX_LINES] values, each plugin's setting once, in order of provider and
 * then setting, so equal settings have one text. Values of plugins this phone does not know are kept as they are.
 */
class PluginSettings(
    val lines: List<PluginSetting>,
) {
    init {
        require(lines.size <= MAX_LINES) { "at most $MAX_LINES lines" }
        require(lines.map { it.provider to it.setting }.toSet().size == lines.size) { "a setting once" }
        require(lines == lines.sortedWith(ORDER)) { "in order of provider, then setting" }
    }

    fun isEmpty(): Boolean = lines.isEmpty()

    /** The lines of the setup's section: `provider|setting|value`, one to a line. */
    fun format(): String = lines.joinToString("\n") { "${it.provider}|${it.setting}|${it.value}" }

    /** The value held for [provider]'s [setting], or null. */
    fun value(
        provider: String,
        setting: String,
    ): String? = lines.firstOrNull { it.provider == provider && it.setting == setting }?.value

    /**
     * These settings with [value] for [provider]'s [setting], replacing its line or adding one in order; the same settings
     * when a new line would pass [MAX_LINES], or when [provider], [setting] or [value] is no word of the grammars.
     */
    fun with(
        provider: String,
        setting: String,
        value: String,
    ): PluginSettings {
        if (!PluginSetting.isLine(provider, setting, value)) return this
        val others = lines.filterNot { it.provider == provider && it.setting == setting }
        if (others.size >= MAX_LINES) return this
        return PluginSettings((others + PluginSetting(provider, setting, value)).sortedWith(ORDER))
    }

    /**
     * These settings without [provider]'s [setting]: the same settings when none is held, so an unknown pair costs nothing.
     * The order of the other lines holds.
     */
    fun without(
        provider: String,
        setting: String,
    ): PluginSettings {
        val others = lines.filterNot { it.provider == provider && it.setting == setting }
        return if (others.size == lines.size) this else PluginSettings(others)
    }

    override fun equals(other: Any?): Boolean = other is PluginSettings && lines == other.lines

    override fun hashCode(): Int = lines.hashCode()

    companion object {
        const val MAX_LINES = 32

        private val ORDER = compareBy<PluginSetting>({ it.provider }, { it.setting })

        val NONE = PluginSettings(emptyList())

        /**
         * What [format] wrote, or null for anything else: null or empty text, a line that is not three columns, a bad
         * grammar, a setting twice, lines out of order, more than [MAX_LINES], or any padding.
         */
        fun parse(text: String?): PluginSettings? {
            if (text.isNullOrEmpty()) return null
            val lines = text.split('\n')
            if (lines.size > MAX_LINES) return null
            val parsed =
                lines.map { line ->
                    val (provider, setting, value) = ConfigText.columns(line, 3) ?: return null
                    if (!PluginSetting.isLine(provider, setting, value)) return null
                    PluginSetting(provider, setting, value)
                }
            // The settings check themselves: each pair once, in order.
            val settings =
                try {
                    PluginSettings(parsed)
                } catch (e: IllegalArgumentException) {
                    return null
                }
            return settings.takeIf { it.format() == text }
        }
    }
}
