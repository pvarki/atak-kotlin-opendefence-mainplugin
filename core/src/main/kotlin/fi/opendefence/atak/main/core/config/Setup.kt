package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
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

    internal companion object {
        const val MAX_NUMBER = 999_999_999_999_999_999L // 18 digits: a version plus Inbox.MAX_AHEAD never overflows
        val NUMBER = Regex("0|[1-9][0-9]{0,17}")
        val SETUP_ID = Regex("[a-z0-9]{8}")
    }
}

/**
 * What an admin publishes to every user: the ORBAT, each side's favourites and the [meta] line saying which list it is.
 * The ORBAT is never empty; an empty palette means the built-in favourites. Equal setups have the same meta and text.
 */
class Setup(
    val orbat: Orbat,
    val palettes: Map<Identity, Palette>,
    val meta: SetupMeta?,
) {
    fun palette(identity: Identity): Palette = palettes[identity] ?: NO_PALETTE

    /** The ORBAT's and the palettes' texts in a fixed order, each after its key: what [checksum] covers. */
    fun canonical(): String = texts().entries.joinToString("\n") { (key, text) -> if (text.isEmpty()) key else "$key\n$text" }

    /** The CRC-32 of [canonical] in 8 hex digits. It shows a set arrived whole and consistent; it is not security. */
    fun checksum(): String {
        val bytes = canonical().toByteArray(Charsets.UTF_8)
        val crc = CRC32()
        crc.update(bytes, 0, bytes.size)
        return String.format(Locale.ROOT, "%08x", crc.value)
    }

    /** The ATAK preferences to publish: each text under its key, and with a meta, the meta line under [KEY]. */
    fun toPrefs(): Map<String, String> = texts() + listOfNotNull(meta?.let { KEY to line(it, checksum()) })

    /** As text for ODMain's private files, which [parse] reads back to the same setup. */
    fun format(): String = listOfNotNull(meta?.let { line(it, checksum()) }, canonical()).joinToString("\n")

    override fun equals(other: Any?): Boolean = other is Setup && meta == other.meta && canonical() == other.canonical()

    override fun hashCode(): Int = canonical().hashCode()

    private fun texts(): Map<String, String> =
        LinkedHashMap<String, String>().apply {
            put(PrefFile.ORBAT, orbat.format())
            PALETTES.forEach { (identity, key) -> put(key, palette(identity).format()) }
        }

    companion object {
        /** The meta line's key: `1|<version>|<published epoch s>|<publisher>|<setup id>|<checksum>`. */
        const val KEY = "odmain_setup"

        private const val FORMAT = "1"
        private val CHECKSUM = Regex("[0-9a-f]{8}")
        private val NO_PALETTE = Palette(emptyList())

        // The order of the palettes in canonical text.
        private val PALETTES =
            listOf(Identity.HOSTILE, Identity.UNKNOWN, Identity.NEUTRAL, Identity.FRIEND).map { it to PrefFile.FAVOURITES.getValue(it) }
        private val CONTENT_KEYS = listOf(PrefFile.ORBAT) + PALETTES.map { it.second }

        /** Every key a published setup sets, the meta line's last. */
        val KEYS: List<String> = CONTENT_KEYS + KEY

        /** The largest setup text: an ORBAT's 128 KiB, the palettes, the keys and the meta line. */
        internal const val MAX_TEXT = 136 * 1024

        /** The list in use until one is accepted: the Finnish rifle company and the built-in favourites. */
        val BUILT_IN = Setup(Orbat.FINNISH_RIFLE_COMPANY, emptyMap(), null)

        /**
         * A published setup from ATAK preference [values], or null unless it is whole and strictly valid: every key of
         * [KEYS] there, a well-formed meta line, no skipped line in any text, and a checksum that matches.
         */
        fun parseStrict(values: Map<String, String>): Setup? {
            val (meta, checksum) = meta(values[KEY]) ?: return null
            if (KEYS.any { it !in values }) return null
            return content(values, meta)?.takeIf { it.checksum() == checksum }
        }

        /** What [format] wrote, read as strictly as [parseStrict], or null. */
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

        /** The setup [values] hold, without checking a checksum: null on a skipped line, an oversized text or no ORBAT. */
        internal fun content(
            values: Map<String, String>,
            meta: SetupMeta?,
        ): Setup? {
            val orbat = Orbat.parse(values[PrefFile.ORBAT]).takeIf { it.skipped == 0 && it.units.isNotEmpty() } ?: return null
            val palettes =
                PALETTES.associate { (identity, key) ->
                    val text = values[key].orEmpty()
                    val palette = Palette.parse(text, identity, NO_PALETTE)
                    // Blank text is the built-in favourites; other text that gives no entry was too long.
                    if (palette.skipped > 0 || (palette.entries.isEmpty() && text.isNotBlank())) return null
                    identity to palette
                }
            return Setup(orbat, palettes, meta)
        }

        /**
         * A list without a meta line, as Deploy App's first delivery or an older ODMain sends it: read as strictly, but a
         * key it leaves out or blank is the built-in one.
         */
        internal fun legacy(values: Map<String, String>): Setup? {
            val orbat = values[PrefFile.ORBAT]?.takeIf { it.isNotBlank() } ?: BUILT_IN.orbat.format()
            return content(values + (PrefFile.ORBAT to orbat), null)
        }

        // [canonical] text, split into its lines: every key once, in order, each followed by its own lines.
        internal fun fromCanonical(
            lines: List<String>,
            meta: SetupMeta?,
        ): Setup? {
            val texts = LinkedHashMap<String, MutableList<String>>()
            var current: MutableList<String>? = null
            for (line in lines) {
                if ('|' in line) {
                    (current ?: return null).add(line)
                } else {
                    if (line != CONTENT_KEYS.getOrNull(texts.size)) return null
                    current = mutableListOf<String>().also { texts[line] = it }
                }
            }
            if (texts.size != CONTENT_KEYS.size) return null
            return content(texts.mapValues { it.value.joinToString("\n") }, meta)
        }

        private fun line(
            meta: SetupMeta,
            checksum: String,
        ) = "$FORMAT|${meta.version}|${meta.published}|${meta.publisher}|${meta.setupId}|$checksum"
    }
}
