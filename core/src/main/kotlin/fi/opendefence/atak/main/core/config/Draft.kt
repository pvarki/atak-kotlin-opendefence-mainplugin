package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.changeCount
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.random.Random

/**
 * An admin's unpublished edits: the [setup] as it stands, the accepted list it started from, up to [MAX_UNDO] earlier
 * states to step back to, and whether it matched the list in use. It lives in ODMain's private files and is read back
 * as untrusted text.
 */
class Draft private constructor(
    /** The accepted list's version when the draft began, 0 for the built-in list: a publish is one more. */
    val baseVersion: Long,
    /** Without a meta: that is made at publish. */
    val setup: Setup,
    /** The earlier states, the oldest first. */
    val undos: List<Setup>,
    /** Whether [setup] was the list in use when last saved: then it holds no changes of its own. */
    val synced: Boolean,
) {
    constructor(baseVersion: Long, setup: Setup) : this(baseVersion, bare(setup), emptyList(), false)

    init {
        require(baseVersion in 0..SetupMeta.MAX_NUMBER) { "the base version is 0 to 18 digits" }
        require(undos.size <= MAX_UNDO) { "at most $MAX_UNDO undo steps" }
    }

    /** With [next] as the setup and this one as an undo step, the oldest step dropped past [MAX_UNDO]; no change, no step. */
    fun edit(next: Setup): Draft {
        val bare = bare(next)
        return if (bare == setup) this else Draft(baseVersion, bare, (undos + setup).takeLast(MAX_UNDO), false)
    }

    /** One step back, or null when there is none. */
    fun undo(): Draft? = undos.lastOrNull()?.let { Draft(baseVersion, it, undos.dropLast(1), false) }

    /** This draft, marked as [synced] or not; the same draft when that changes nothing. */
    fun synced(synced: Boolean): Draft = if (synced == this.synced) this else Draft(baseVersion, setup, undos, synced)

    /**
     * This draft against [inUse], the setup this device uses, before it is shown or saved. First, once [inUse] is
     * published, each unit with an id that [inUse] lacks takes the id of [inUse]'s unit with its designation path, as
     * Start over keeps them: a publish gave such units ids of their own ([ownIds]). Its path in the draft's setup
     * counts first, then in each undo step from the latest, so an edit made since that publish keeps them too; the new
     * id goes in every undo step ([withIds]). Then one with no change over [inUse] is marked [synced], whatever brought
     * it there. One marked synced that [inUse] has moved past since, by a publish, takes [inUse] as one more undo step:
     * it held no changes of its own to keep. One with changes of its own stays as it is.
     */
    fun follow(inUse: Setup): Draft {
        val draft = if (inUse.meta == null) this else withIds(byPath(inUse, listOf(inUse)))
        return when {
            draft.changes(inUse) == 0 -> draft.synced(true)
            draft.synced -> draft.edit(inUse).synced(true)
            else -> draft
        }
    }

    /**
     * How many changes this draft holds over [inUse]: the ORBAT's, one for each side whose favourites differ, one for
     * other stale hours, one for other usual targets, one for other feeds to follow and one for other plugin settings.
     */
    fun changes(inUse: Setup): Int =
        setup.orbat.changeCount(inUse.orbat) + Identity.entries.count { setup.palette(it).entries != inUse.palette(it).entries } +
            (if (setup.staleHours != inUse.staleHours) 1 else 0) + (if (setup.sendTo != inUse.sendTo) 1 else 0) +
            (if (setup.feeds != inUse.feeds) 1 else 0) + (if (setup.plugins != inUse.plugins) 1 else 0)

    /**
     * New ids, by the old, for the units of this draft's setup as it goes out to a TAK server ([toPublish]), which
     * holds one operation: [inUse], the setup this device took from that server, if any, else [Setup.BUILT_IN], and
     * [newest], the newest setup there. An id that either has stays, as marks carry it. Every other gets a new one,
     * such as one of the built-in list, which every phone with no setup uses, or one of a setup from another server:
     * setups that kept them would share them. The unit takes the id of [newest]'s unit with its designation path, as
     * [follow] takes them, so a draft that has not followed [newest] keeps its ids too; else a random one that the
     * draft and both setups lack.
     */
    fun ownIds(
        inUse: Setup,
        newest: Setup?,
        random: Random = Random.Default,
    ): Map<String, String> {
        val published = listOfNotNull(inUse.takeIf { it.meta != null }, newest)
        val kept = newest?.let { byPath(it, published) }.orEmpty()
        val old = unitIds(setup).filter { renewed(it, published) && it !in kept }
        return kept + Orbat.newIds(old, (published + undos + setup).flatMapTo(HashSet(), ::unitIds), random)
    }

    // For each id this draft has that none of [published] has, the id of [other]'s unit with its designation path in
    // the setup, else in the latest undo step with one; none that another unit of the setup has already.
    private fun byPath(
        other: Setup,
        published: List<Setup>,
    ): Map<String, String> {
        val states = listOf(setup) + undos.asReversed()
        if (states.none { state -> state.orbat.units.any { renewed(it.id, published) } }) return emptyMap()
        val here = unitIds(setup).toSet()
        return other.orbat.idsByPath(states.map { it.orbat }) { renewed(it, published) }.filterValues { it !in here }
    }

    /**
     * This draft with the ids [ids] gives by the old, those [follow] takes by designation path, in its setup and in every
     * undo step, so Undo never brings an old one back; no step is added, and a step that only those ids told from the
     * next one goes. The same draft when none of the old ids is here, or when [ids] would give two units of one step one
     * id.
     */
    internal fun withIds(ids: Map<String, String>): Draft {
        if (ids.isEmpty()) return this
        val states = undos + setup
        if (states.any { state -> unitIds(state).map { ids[it] ?: it }.let { it.toSet().size != it.size } }) return this
        val renewed = states.map { it.withIds(ids) }
        if (renewed == states) return this
        val kept = renewed.filterIndexed { i, state -> i == renewed.lastIndex || state != renewed[i + 1] }
        return Draft(baseVersion, kept.last(), kept.dropLast(1), synced)
    }

    /**
     * This draft as the next published setup, its units with the new ids [ids] gives by the old ([ownIds]) and the
     * draft itself left as it is: one version past the draft's base, [inUse] (the setup this device took from the
     * server, else [Setup.BUILT_IN]) and [newest] (the newest on the server), keeping the newer one's setup id, else
     * [newSetupId]: a server is one operation, so another server's never goes out. Null when phones that use [inUse]
     * would refuse it as more than [SetupInbox.MAX_AHEAD] versions ahead, or when it would pass the last version: a
     * far-ahead [newest] is never built on.
     */
    fun toPublish(
        inUse: Setup,
        newest: Setup?,
        published: Long,
        publisher: String,
        newSetupId: String,
        ids: Map<String, String> = emptyMap(),
    ): Setup? {
        val metas = listOfNotNull(inUse.meta, newest?.meta)
        val version = (metas.map { it.version } + baseVersion).max() + 1
        val limit = inUse.meta?.let { it.version + SetupInbox.MAX_AHEAD } ?: SetupMeta.MAX_NUMBER
        if (version > minOf(limit, SetupMeta.MAX_NUMBER)) return null
        val id = metas.maxByOrNull { it.version }?.setupId ?: newSetupId
        return setup.withIds(ids).copy(meta = SetupMeta(version, published, publisher, id))
    }

    /** As text, which [parse] reads back to the same draft: a header line, then the setup and each undo step. */
    fun format(): String {
        // The header is FORMAT|base version|setup id|synced; the setup id stays empty, so the header keeps FORMAT 1.
        val header = "$FORMAT|$baseVersion||${if (synced) SYNCED else ""}"
        return (listOf(header, setup.format()) + undos.map { it.format() }).joinToString("\n")
    }

    companion object {
        const val MAX_UNDO = 30

        private const val FORMAT = "1"
        private const val SYNCED = "s"
        private const val MAX_TEXT = (MAX_UNDO + 1) * Setup.MAX_TEXT

        private fun bare(setup: Setup) = if (setup.meta == null) setup else setup.copy(meta = null)

        private fun unitIds(setup: Setup) = setup.orbat.units.map { it.id }

        // Whether a publish gives [id] a new one: none of [published], one operation's setups, has it.
        private fun renewed(
            id: String,
            published: List<Setup>,
        ) = published.none { it.orbat.unit(id) != null }

        /** What [format] wrote, or null for anything else: every setup in it is read as strictly as a published one. */
        fun parse(text: String?): Draft? {
            if (text == null || text.length > MAX_TEXT) return null
            val lines = text.split('\n')
            // A header of three columns is read too, as a draft not in use. A setup id in the third column is checked
            // and left unread.
            val header = ConfigText.columns(lines.first(), 4) ?: ConfigText.columns(lines.first(), 3)?.plus("") ?: return null
            val (format, base, id, synced) = header
            val valid =
                format == FORMAT && SetupMeta.NUMBER.matches(base) && (id.isEmpty() || SetupMeta.SETUP_ID.matches(id)) &&
                    (synced.isEmpty() || synced == SYNCED)
            if (!valid) return null
            // Each setup's text begins with the ORBAT's key, which no line inside one can be.
            val setups = mutableListOf<MutableList<String>>()
            for (line in lines.drop(1)) {
                if (line == Setup.ORBAT) setups.add(mutableListOf())
                (setups.lastOrNull() ?: return null).add(line)
            }
            if (setups.isEmpty() || setups.size > MAX_UNDO + 1) return null
            val parsed = setups.map { Setup.fromCanonical(it, null) ?: return null }
            return Draft(base.toLong(), parsed.first(), parsed.drop(1), synced == SYNCED)
        }
    }
}
