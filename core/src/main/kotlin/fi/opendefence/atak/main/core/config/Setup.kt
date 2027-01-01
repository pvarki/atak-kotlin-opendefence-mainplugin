package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.relevance.STALE_HOURS
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.send.FeedsToFollow
import fi.opendefence.atak.main.core.send.FollowedFeed
import fi.opendefence.atak.main.core.send.SendTo
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.UnitFeed
import fi.opendefence.atak.main.core.send.UnitTarget
import fi.opendefence.atak.main.core.symbol.Identity
import java.util.Locale
import java.util.zip.CRC32
import kotlin.random.Random

/** Why an admin's page does not add a line ([Setup.followRefusal], [Setup.targetRefusal]). */
enum class LineRefusal {
    /** Its unit is not in the ORBAT: a newer setup took it out while the page was open. */
    NO_UNIT,

    /** The line is there already. */
    THERE,

    /** The list has its most lines already. */
    FULL,

    /** The feed looks like one in the setup, or on the server's open feed list, but is not it. */
    LOOKALIKE,

    /** A unit, or a phone with none, would follow more than [FeedsToFollow.MAX_UNIT] feeds ([Setup.overCap]). */
    TOO_MANY,
}

/** Which list a published setup is: its [version], when and by whom it was published, and the setup it belongs to. */
data class SetupMeta(
    val version: Long,
    /** Epoch seconds. */
    val published: Long,
    /** The callsign the publisher wrote in: unverified, as setups are not signed. */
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

        // 18 digits: a version plus SetupInbox.MAX_AHEAD never overflows.
        internal const val MAX_NUMBER = 999_999_999_999_999_999L
        internal val NUMBER = Regex("0|[1-9][0-9]{0,17}")
        internal val SETUP_ID = Regex("[a-z0-9]{8}")
    }
}

/**
 * What an admin publishes to every user: the ORBAT, each side's favourites, the [staleHours], each unit's usual targets,
 * the feeds it follows and the family plugins' settings, and the [meta] line saying which list it is. The ORBAT is never
 * empty; an empty palette means the built-in favourites. Equal setups have the same meta and text.
 */
class Setup(
    val orbat: Orbat,
    val palettes: Map<Identity, Palette>,
    val meta: SetupMeta?,
    /** Hours until someone else's observation is stale, on every phone that uses this setup. */
    val staleHours: Int = STALE_HOURS_DEFAULT,
    /** Each unit's usual targets for Send to…; none by default. */
    val sendTo: SendTo = SendTo.NONE,
    /**
     * The feeds each unit follows, which each phone checks and nudges for; none by default. Each is a usual target's
     * feed exactly or looks like none of them ([FeedsToFollow.apartFrom]).
     */
    val feeds: FeedsToFollow = FeedsToFollow.NONE,
    /** The values an admin set for the family plugins' settings, which ODMain hands each plugin as they are; none by default. */
    val plugins: PluginSettings = PluginSettings.NONE,
) {
    init {
        require(staleHours in STALE_HOURS) { "stale hours are 1 to 720" }
        require(sendTo.fits(orbat)) { "usual targets only for units in the ORBAT" }
        require(feeds.fits(orbat)) { "feeds to follow only for units in the ORBAT" }
        require(feeds.apartFrom(sendTo.feeds)) { "no feed to follow like a usual target but not it" }
    }

    /**
     * This setup with the given fields changed and the rest kept; an ORBAT change drops the targets and the feeds to
     * follow of removed units, and keeps the plugin settings, which name no unit.
     */
    fun copy(
        orbat: Orbat = this.orbat,
        palettes: Map<Identity, Palette> = this.palettes,
        meta: SetupMeta? = this.meta,
        staleHours: Int = this.staleHours,
        sendTo: SendTo = this.sendTo.within(orbat),
        feeds: FeedsToFollow = this.feeds.within(orbat),
        plugins: PluginSettings = this.plugins,
    ) = Setup(orbat, palettes, meta, staleHours, sendTo, feeds, plugins)

    fun palette(identity: Identity): Palette = palettes[identity] ?: NO_PALETTE

    /** The favourites a popup offers for [identity]: the setup's, or the built-in ones where it has none. */
    fun favourites(identity: Identity): Palette = palette(identity).takeIf { it.entries.isNotEmpty() } ?: Palette.builtIn(identity)

    /**
     * Whether a user may pick a unit of this setup's ORBAT, as My unit or for a plugin: only once an admin published it
     * ([meta]). The built-in ORBAT is an example, so no unit picker offers it.
     */
    val unitsPublished: Boolean get() = meta != null

    /** My unit as [stored] says, only while this setup publishes units: the built-in ORBAT is an example. */
    fun myUnitId(stored: String?): String? = stored?.takeIf { unitsPublished }

    /** The feeds my unit, [myUnitId], follows ([FeedsToFollow.forUnit]), its usual targets' feeds among them; at most [cap]. */
    fun feedsFor(
        myUnitId: String?,
        cap: Int = FeedsToFollow.MAX_UNIT,
    ): List<FollowedFeed> {
        val usual = sendTo.forUnit(orbat, myUnitId).filter { it.kind == TargetKind.FEED }.map { it.name }
        return feeds.forUnit(orbat, myUnitId, usual, cap)
    }

    /**
     * The units that follow more than [FeedsToFollow.MAX_UNIT] feeds in [next], and more than in this setup, so that
     * their phones would check only the first: null first, for a phone with no unit, then [next]'s units in ORBAT order.
     * A unit already past the cap here blocks no change that leaves it as it is.
     */
    fun overCap(next: Setup): List<String?> =
        (listOf(null) + next.orbat.units.map { it.id }).filter { unit ->
            val count = next.feedsFor(unit, Int.MAX_VALUE).size
            count > FeedsToFollow.MAX_UNIT && count > feedsFor(unit, Int.MAX_VALUE).size
        }

    /** Every feed this setup names, its usual targets' and those to follow: a new one must be exactly one or like none. */
    val feedNames: Set<String> get() = sendTo.feeds.toSet() + feeds.names

    /** This setup with [line] last among its feeds to follow, once [followRefusal] found no reason against it. */
    fun withFeed(line: UnitFeed): Setup = copy(feeds = FeedsToFollow(feeds.lines + line))

    /** This setup with [line] last among its usual targets, once [targetRefusal] found no reason against it. */
    fun withTarget(line: UnitTarget): Setup = copy(sendTo = SendTo(sendTo.lines + line))

    /**
     * Why the admin's page does not add [line] to the feeds to follow, or null: a unit not in the ORBAT, a line there
     * already, a full list, a name like one this setup names ([feedNames]) or one on the server's open feed list
     * ([listed]) but not it, or a unit then following too many ([overCap]). It never throws.
     */
    fun followRefusal(
        line: UnitFeed,
        listed: Set<String>,
    ): LineRefusal? =
        when {
            line.unit != null && orbat.unit(line.unit) == null -> LineRefusal.NO_UNIT
            line in feeds.lines -> LineRefusal.THERE
            feeds.lines.size >= FeedsToFollow.MAX_LINES -> LineRefusal.FULL
            !NetText.isFeedName(line.name, feedNames) || !NetText.isFeedName(line.name, listed) -> LineRefusal.LOOKALIKE
            overCap(withFeed(line)).isNotEmpty() -> LineRefusal.TOO_MANY
            else -> null
        }

    /**
     * Why the admin's page does not add [line] to the usual targets, or null: a unit not in the ORBAT, a line there
     * already, a full list, a feed like one this setup names ([feedNames]) but not it, or a unit then following too many
     * ([overCap]). It never throws.
     */
    fun targetRefusal(line: UnitTarget): LineRefusal? =
        when {
            line.unit != null && orbat.unit(line.unit) == null -> LineRefusal.NO_UNIT
            line in sendTo.lines -> LineRefusal.THERE
            sendTo.lines.size >= SendTo.MAX_LINES -> LineRefusal.FULL
            line.target.kind == TargetKind.FEED && !NetText.isFeedName(line.target.name, feedNames) -> LineRefusal.LOOKALIKE
            overCap(withTarget(line)).isNotEmpty() -> LineRefusal.TOO_MANY
            else -> null
        }

    /** Whether this setup has feeds to follow and [inUse] none: an ODMain version without them refuses it whole. */
    fun firstWithFeeds(inUse: Setup): Boolean = !feeds.isEmpty() && inUse.feeds.isEmpty()

    /** Whether this setup has plugin settings and [inUse] none: an ODMain version without them refuses it whole. */
    fun firstWithPlugins(inUse: Setup): Boolean = !plugins.isEmpty() && inUse.plugins.isEmpty()

    /**
     * [file], a template file's setup, in place of this one, its units' ids as Start over gives them ([Orbat.startOver]):
     * a unit whose designation path is one here takes that unit's id, every other a new random one, so setups filled
     * from one file never share them. Its usual targets and feeds to follow move with their units, and its plugin settings
     * come with it.
     */
    fun filledFrom(
        file: Setup,
        random: Random = Random.Default,
    ): Setup {
        val (next, ids) = orbat.startingOver(file.orbat, random)
        return file.over(next, ids)
    }

    /** This setup with the new ids [ids] gives by the old: its units', and its usual targets' and feeds' to follow. */
    internal fun withIds(ids: Map<String, String>): Setup = over(orbat.withIds(ids), ids)

    // This setup over [next], whose units have the ids [ids] gives by the old ones: its lines move with them.
    private fun over(
        next: Orbat,
        ids: Map<String, String>,
    ): Setup {
        if (ids.isEmpty()) return this
        val targets = SendTo(sendTo.lines.map { line -> line.copy(unit = line.unit?.let { ids[it] ?: it }) })
        val follow = FeedsToFollow(feeds.lines.map { line -> line.copy(unit = line.unit?.let { ids[it] ?: it }) })
        return copy(orbat = next, sendTo = targets.within(next), feeds = follow.within(next))
    }

    /**
     * The ORBAT's, the palettes' and the settings' texts in a fixed order, each after its key: what [checksum] covers.
     * The settings, the usual targets, the feeds to follow and the plugin settings come only when they hold something, so
     * a setup from an ODMain version without them keeps its text and checksum.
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
            if (!feeds.isEmpty()) put(FEEDS, feeds.format())
            if (!plugins.isEmpty()) put(PLUGINS, plugins.format())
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

        // The settings' key, after the palettes and only with a setting off its default: stale hours, its one setting.
        private const val SETTINGS = "odmain_settings"
        private const val STALE_HOURS_KEY = "stale_hours"
        private val HOURS = Regex("[1-9][0-9]{0,2}")

        // Each unit's usual targets' key, after the settings and only when there are any.
        private const val SEND_TO = "odmain_send_to"

        // The feeds each unit follows' key, after the usual targets and only when there are any. An ODMain version without
        // it refuses a setup that has it.
        private const val FEEDS = "odmain_feeds"

        // The family plugins' settings' key, last and only when there are any; an older ODMain refuses it, too.
        private const val PLUGINS = "odmain_plugins"
        private val OPTIONAL_KEYS = listOf(SETTINGS, SEND_TO, FEEDS, PLUGINS)
        private val KEYS = CONTENT_KEYS + OPTIONAL_KEYS

        /**
         * The largest setup text: an ORBAT's 128 KiB, the palettes, the settings, the keys and the meta line. What [format]
         * writes stays far below it: [Orbat.MAX_UNITS] units take under 56 KiB, the usual targets and the feeds to follow
         * under 9 KiB, and the plugin settings' 32 lines of at most 82 characters under 3 KiB.
         */
        internal const val MAX_TEXT = 136 * 1024

        /** The list in use until one is accepted: the Finnish rifle company and the built-in favourites. */
        val BUILT_IN = Setup(Orbat.FINNISH_RIFLE_COMPANY, emptyMap(), null)

        /**
         * What [format] wrote, or null unless it is exactly that: every key once and in order, the settings' key only
         * with a setting off its default, the usual targets', the feeds to follow's and the plugin settings' keys only with
         * lines, a well-formed meta line whose checksum matches, if there is one, and no skipped line in any text. A setup
         * without settings has every default: stale hours [STALE_HOURS_DEFAULT]; one without usual targets, feeds to follow
         * or plugin settings has none.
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
         * The setup [values] hold, without checking a checksum: null on a skipped line, an oversized text, no ORBAT, or
         * settings, usual targets, feeds to follow or plugin settings that are not exactly what [format] writes.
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
            val feeds = if (FEEDS in values) FeedsToFollow.parse(values[FEEDS], orbat, sendTo.feeds) ?: return null else FeedsToFollow.NONE
            val plugins = if (PLUGINS in values) PluginSettings.parse(values[PLUGINS]) ?: return null else PluginSettings.NONE
            return Setup(orbat, palettes, meta, staleHours, sendTo, feeds, plugins)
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
