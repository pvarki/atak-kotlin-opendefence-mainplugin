package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.relevance.STALE_HOURS
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.send.SendTo
import fi.opendefence.atak.main.core.symbol.Identity
import java.util.Locale
import java.util.zip.CRC32

/** Which list a published setup is: its [version], when and by whom it was published, and the setup it belongs to. */
data class SetupMeta(
    val version: Long,
    /** Epoch seconds. */
    val published: Long,
    /** The callsign the publisher wrote in: unverified until signing (S0-3). */
    val publisher: String,
    /** Made at the first publish and kept by every later one, so the list stays the same setup. */
    val setupId: String,
) {
    init {
        require(version in 0..MAX_NUMBER && published in 0..MAX_NUMBER) { "version and time are 0 to 18 digits" }
        require(ConfigText.isLabel(publisher) && publisher.trim() == publisher) { "the publisher is a label" }
        require(SETUP_ID.matches(setupId)) { "the setup id is 8 of a-z0-9" }
    }

    companion object {
        /** A callsign as a publisher: what a label may hold, at most [ConfigText.MAX_LABEL] characters, else `ODMain`. */
        fun publisherOf(callsign: String?): String =
            callsign
                .orEmpty()
                .filter { ConfigText.isLabel(it.toString()) }
                .trim()
                .take(ConfigText.MAX_LABEL)
                .trim()
                .ifEmpty { "ODMain" }

        internal const val MAX_NUMBER = 999_999_999_999_999_999L // 18 digits: a version plus Inbox.MAX_AHEAD never overflows
        internal val NUMBER = Regex("0|[1-9][0-9]{0,17}")
        internal val SETUP_ID = Regex("[a-z0-9]{8}")
    }
}

/**
 * What an admin publishes to every user: the ORBAT, each side's favourites, the [staleHours], each unit's usual targets
 * and the [meta] line saying which list it is. The ORBAT is never empty; an empty palette means the built-in favourites.
 * Equal setups have the same meta and text.
 */
class Setup(
    val orbat: Orbat,
    val palettes: Map<Identity, Palette>,
    val meta: SetupMeta?,
    /** Hours until someone else's observation is stale, on every phone that uses this setup. */
    val staleHours: Int = STALE_HOURS_DEFAULT,
    /** Each unit's usual targets for Send to… (owner decision 2); none by default. */
    val sendTo: SendTo = SendTo.NONE,
) {
    init {
        require(staleHours in STALE_HOURS) { "stale hours are 1 to 720" }
        require(sendTo.fits(orbat)) { "usual targets only for units in the ORBAT" }
    }

    /** This setup with the given fields changed and the rest kept; an ORBAT change drops the targets of removed units. */
    fun copy(
        orbat: Orbat = this.orbat,
        palettes: Map<Identity, Palette> = this.palettes,
        meta: SetupMeta? = this.meta,
        staleHours: Int = this.staleHours,
        sendTo: SendTo = this.sendTo.within(orbat),
    ) = Setup(orbat, palettes, meta, staleHours, sendTo)

    fun palette(identity: Identity): Palette = palettes[identity] ?: NO_PALETTE

    /** The favourites a popup offers for [identity]: the setup's, or the built-in ones where it has none. */
    fun favourites(identity: Identity): Palette = palette(identity).takeIf { it.entries.isNotEmpty() } ?: Palette.builtIn(identity)

    /**
     * The ORBAT's, the palettes' and the settings' texts in a fixed order, each after its key: what [checksum] covers.
     * The settings come only when one is off its default, so a setup from before them keeps its text and checksum.
     */
    fun canonical(): String = texts().entries.joinToString("\n") { (key, text) -> if (text.isEmpty()) key else "$key\n$text" }

    /** The CRC-32 of [canonical] in 8 hex digits. It shows a set arrived whole and consistent; it is not security. */
    fun checksum(): String {
        val bytes = canonical().toByteArray(Charsets.UTF_8)
        val crc = CRC32()
        crc.update(bytes, 0, bytes.size)
        return String.format(Locale.ROOT, "%08x", crc.value)
    }

    /**
     * As text, which [parse] reads back to the same setup: with a meta, the meta line first, then [canonical]. ODMain's
     * private files, the published file and template files (without a meta) hold it.
     */
    fun format(): String = listOfNotNull(meta?.let { line(it, checksum()) }, canonical()).joinToString("\n")

    override fun equals(other: Any?): Boolean = other is Setup && meta == other.meta && canonical() == other.canonical()

    override fun hashCode(): Int = canonical().hashCode()

    private fun texts(): Map<String, String> =
        LinkedHashMap<String, String>().apply {
            put(ORBAT, orbat.format())
            PALETTES.forEach { (identity, key) -> put(key, palette(identity).format()) }
            if (staleHours != STALE_HOURS_DEFAULT) put(SETTINGS, "$STALE_HOURS_KEY|$staleHours")
            if (!sendTo.isEmpty()) put(SEND_TO, sendTo.format())
        }

    companion object {
        /** The ORBAT's key in the text. */
        internal const val ORBAT = "odmain_orbat"

        // Each side's favourites key in the text.
        private val FAVOURITES =
            mapOf(
                Identity.HOSTILE to "odmain_palette_enemy",
                Identity.UNKNOWN to "odmain_palette_unknown",
                Identity.NEUTRAL to "odmain_palette_neutral",
                Identity.FRIEND to "odmain_palette_friendly",
            )

        // The meta line: 1|<version>|<published epoch s>|<publisher>|<setup id>|<checksum>.
        private const val FORMAT = "1"
        private val CHECKSUM = Regex("[0-9a-f]{8}")
        private val NO_PALETTE = Palette(emptyList())

        // The order of the palettes in canonical text.
        private val PALETTES =
            listOf(Identity.HOSTILE, Identity.UNKNOWN, Identity.NEUTRAL, Identity.FRIEND).map { it to FAVOURITES.getValue(it) }
        private val CONTENT_KEYS = listOf(ORBAT) + PALETTES.map { it.second }

        // The settings' key, after the palettes and only with a setting off its default; today stale hours alone.
        private const val SETTINGS = "odmain_settings"
        private const val STALE_HOURS_KEY = "stale_hours"
        private val HOURS = Regex("[1-9][0-9]{0,2}")

        // Each unit's usual targets' key, last and only when there are any.
        private const val SEND_TO = "odmain_send_to"
        private val OPTIONAL_KEYS = listOf(SETTINGS, SEND_TO)
        private val KEYS = CONTENT_KEYS + OPTIONAL_KEYS

        /** The largest setup text: an ORBAT's 128 KiB, the palettes, the settings, the keys and the meta line. */
        internal const val MAX_TEXT = 136 * 1024

        /** The list in use until one is accepted: the Finnish rifle company and the built-in favourites. */
        val BUILT_IN = Setup(Orbat.FINNISH_RIFLE_COMPANY, emptyMap(), null)

        /**
         * What [format] wrote, or null unless it is exactly that: every key once and in order, the settings' key only
         * with a setting off its default, the usual targets' key only with targets, a well-formed meta line whose
         * checksum matches, if there is one, and no skipped line in any text. A setup without settings has every
         * default: stale hours [STALE_HOURS_DEFAULT]; one without usual targets has none.
         */
        fun parse(text: String?): Setup? {
            if (text == null || text.length > MAX_TEXT) return null
            val lines = text.split('\n')
            val meta = if ('|' in lines.first()) meta(lines.first()) ?: return null else null
            val setup = fromCanonical(if (meta == null) lines else lines.drop(1), meta?.first) ?: return null
            return setup.takeIf { meta == null || it.checksum() == meta.second }
        }

        /** The meta line's fields and its checksum, or null unless every field is well-formed. */
        internal fun meta(line: String?): Pair<SetupMeta, String>? {
            val fields = ConfigText.columns(line ?: return null, 6) ?: return null
            val (format, version, published, publisher, setupId) = fields
            val valid =
                format == FORMAT && SetupMeta.NUMBER.matches(version) && SetupMeta.NUMBER.matches(published) &&
                    ConfigText.isLabel(publisher) && SetupMeta.SETUP_ID.matches(setupId) && CHECKSUM.matches(fields[5])
            return if (valid) SetupMeta(version.toLong(), published.toLong(), publisher, setupId) to fields[5] else null
        }

        /**
         * The setup [values] hold, without checking a checksum: null on a skipped line, an oversized text, no ORBAT or
         * settings that are not exactly what [format] writes.
         */
        internal fun content(
            values: Map<String, String>,
            meta: SetupMeta?,
        ): Setup? {
            val orbat = Orbat.parse(values[ORBAT]).takeIf { it.skipped == 0 && it.units.isNotEmpty() } ?: return null
            val palettes =
                PALETTES.associate { (identity, key) ->
                    val text = values[key].orEmpty()
                    val palette = Palette.parse(text, identity, NO_PALETTE)
                    // Blank text is the built-in favourites; other text that gives no entry was too long.
                    if (palette.skipped > 0 || (palette.entries.isEmpty() && text.isNotBlank())) return null
                    identity to palette
                }
            val staleHours = staleHours(values[SETTINGS]) ?: return null
            val sendTo = if (SEND_TO in values) SendTo.parse(values[SEND_TO], orbat) ?: return null else SendTo.NONE
            return Setup(orbat, palettes, meta, staleHours, sendTo)
        }

        // The settings' text: none is every default; else the stale hours' one line, in range and off the default.
        private fun staleHours(text: String?): Int? {
            if (text == null) return STALE_HOURS_DEFAULT
            val hours = text.removePrefix("$STALE_HOURS_KEY|").takeIf { it != text && HOURS.matches(it) }?.toInt()
            return hours?.takeIf { it in STALE_HOURS && it != STALE_HOURS_DEFAULT }
        }

        // [canonical] text, split into its lines: every key once, in order, each followed by its own lines; the
        // optional keys may be left out.
        internal fun fromCanonical(
            lines: List<String>,
            meta: SetupMeta?,
        ): Setup? {
            val texts = LinkedHashMap<String, MutableList<String>>()
            var current: MutableList<String>? = null
            var next = 0
            for (line in lines) {
                if ('|' in line) {
                    (current ?: return null).add(line)
                } else {
                    val at = KEYS.indexOf(line)
                    if (at < next || KEYS.subList(next, at).any { it !in OPTIONAL_KEYS }) return null
                    next = at + 1
                    current = mutableListOf<String>().also { texts[line] = it }
                }
            }
            if (!texts.keys.containsAll(CONTENT_KEYS)) return null
            return content(texts.mapValues { it.value.joinToString("\n") }, meta)
        }

        private fun line(
            meta: SetupMeta,
            checksum: String,
        ) = "$FORMAT|${meta.version}|${meta.published}|${meta.publisher}|${meta.setupId}|$checksum"
    }
}
