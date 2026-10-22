package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.inbox.FeedPoll
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.orbat.Orbat

/**
 * One line of the admin's feeds to follow: [unit], an ORBAT unit's id or null for every unit, follows the feed [name],
 * a name Send to… shows ([Target]'s rule) with no blanks around it, so that its line reads back the same.
 */
data class UnitFeed(
    val unit: String?,
    val name: String,
) {
    init {
        require(unit == null || ConfigText.isId(unit)) { "a unit id" }
        require(Target.of(TargetKind.FEED, name) != null && name.trim() == name) { "a feed name with no blanks around it" }
    }
}

/**
 * The feeds each unit follows, which the admin publishes with the setup under `odmain_feeds`, one
 * `<unit id or *>|<feed name>` per line, in the admin's order. ODMain only checks them on each phone and says which
 * are missing: it subscribes to nothing. No two names [NetText.fold] alike, since nothing would tell them apart.
 */
data class FeedsToFollow(
    val lines: List<UnitFeed>,
) {
    init {
        require(lines.size <= MAX_LINES && lines.distinct() == lines) { "at most $MAX_LINES lines, each once" }
        require(apart(lines)) { "no two names alike" }
    }

    fun isEmpty(): Boolean = lines.isEmpty()

    /** Every feed a line names, each once, in the admin's order. */
    val names: List<String> get() = lines.map { it.name }.distinct()

    /** As text, which [parse] reads back to the same lines. */
    fun format(): String = lines.joinToString("\n") { "${it.unit ?: EVERY}|${it.name}" }

    /** Whether every unit a line names is in [orbat]. */
    fun fits(orbat: Orbat): Boolean = lines.all { it.unit == null || orbat.unit(it.unit) != null }

    /** These lines without those for units that are not in [orbat], as when the admin removes a unit. */
    fun within(orbat: Orbat): FeedsToFollow =
        if (fits(orbat)) this else FeedsToFollow(lines.filter { it.unit == null || orbat.unit(it.unit) != null })

    /**
     * Whether no name here [NetText.fold]s like one of [usual], the usual targets' feeds, without being exactly it, so
     * that a lookalike never stands in for a usual target in my unit's list. Taking a line out of either never breaks it.
     */
    fun apartFrom(usual: Collection<String>): Boolean {
        val folds = usual.groupBy { NetText.fold(it) }
        return names.all { name -> folds[NetText.fold(name)].orEmpty().all { it == name } }
    }

    /**
     * The feeds my unit follows, [myUnitId] in [orbat]: every unit's lines, then those of each unit above mine from
     * the top, then my own, then [usual], my usual targets' feeds; each name once, the first kept and marked usual if it
     * is one; at most [cap]. With no unit, or one not in [orbat], every unit's lines and [usual]. Names compare
     * exactly: [apartFrom] keeps lookalikes out.
     */
    fun forUnit(
        orbat: Orbat,
        myUnitId: String?,
        usual: List<String>,
        cap: Int = MAX_UNIT,
    ): List<FollowedFeed> {
        val mine = orbat.unit(myUnitId)
        val chain = listOf(null) + (if (mine == null) emptyList() else orbat.ancestors(mine) + mine).map { it.id }
        val listed = chain.flatMap { unit -> lines.filter { it.unit == unit } }.map { FollowedFeed(it.name, it.unit, it.name in usual) }
        return (listed + usual.map { FollowedFeed(it, null, true) }).distinctBy { it.name }.take(cap)
    }

    companion object {
        const val MAX_LINES = 64

        /** The most feeds a unit follows: one round's subscription checks. */
        const val MAX_UNIT = FeedPoll.MAX_ROUND
        val NONE = FeedsToFollow(emptyList())
        private const val EVERY = "*"

        /**
         * What [format] wrote for units in [orbat], or null for anything else: no lines, more than [MAX_LINES], a line
         * twice, a malformed line, a name Send to… would refuse, two names alike, a name like one of [usual] but not it
         * ([apartFrom]), or a unit that is not in [orbat]. It never throws.
         */
        fun parse(
            text: String?,
            orbat: Orbat,
            usual: Collection<String>,
        ): FeedsToFollow? {
            if (text.isNullOrEmpty()) return null
            val lines =
                text.split('\n').map { line ->
                    val fields = ConfigText.columns(line, 2) ?: return null
                    val unit = fields[0].takeIf { it != EVERY }
                    if (unit != null && !ConfigText.isId(unit)) return null
                    if (Target.of(TargetKind.FEED, fields[1]) == null) return null
                    UnitFeed(unit, fields[1])
                }
            if (lines.size > MAX_LINES || lines.distinct() != lines || !apart(lines)) return null
            return FeedsToFollow(lines).takeIf { it.fits(orbat) && it.apartFrom(usual) && it.format() == text }
        }

        // Whether no two different names fold alike.
        private fun apart(lines: List<UnitFeed>): Boolean {
            val names = lines.map { it.name }.distinct()
            return names.map { NetText.fold(it) }.distinct().size == names.size
        }
    }
}

/**
 * A feed my unit follows: its [name], the unit whose line lists it ([unit]; null for every unit, or for a usual target
 * only), and whether it is one of my [usual] targets. Never logged: [toString] holds no name or unit.
 */
data class FollowedFeed(
    val name: String,
    val unit: String?,
    val usual: Boolean,
) {
    override fun toString(): String = "FollowedFeed"
}
