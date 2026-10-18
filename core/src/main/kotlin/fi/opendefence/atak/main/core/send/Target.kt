package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.orbat.Orbat

/** What a target is. */
enum class TargetKind(
    internal val wire: String,
) {
    FEED("feed"),
    ROLE("role"),
}

/** Where Send to… may send a mark: a feed by its name, or a role it offers. */
data class Target(
    val kind: TargetKind,
    val name: String,
) {
    init {
        require(valid(kind, name)) { "not a target" }
    }

    companion object {
        /** The target, or null when [name] is not one of [kind]. It never throws. */
        fun of(
            kind: TargetKind,
            name: String,
        ): Target? = if (valid(kind, name)) Target(kind, name) else null

        /**
         * The feeds an admin may pick of [writable], Data Sync's names, sorted: each once, with no blanks around it,
         * that [NetText.isFeedName] shows beside the setup's [known] feeds, and none that folds like another, which
         * nothing tells apart.
         */
        fun feedChoices(
            writable: Collection<String>,
            known: Set<String>,
        ): List<String> {
            val names = writable.filter { it.trim() == it && NetText.isFeedName(it, known) }.distinct()
            val folds = names.groupBy { NetText.fold(it) }
            return names.filter { folds[NetText.fold(it)]?.size == 1 }.sorted()
        }

        // A feed's name as the Inbox and Send to… show it, or a role Send to… offers.
        private fun valid(
            kind: TargetKind,
            name: String,
        ): Boolean = if (kind == TargetKind.FEED) NetText.isFeedName(name, emptySet()) else Roles.isOffered(name)
    }
}

/**
 * One line of the admin's usual targets: [unit], an ORBAT unit's id or null for every unit, sends to [target], whose
 * name has no blanks around it, so that its line reads back the same.
 */
data class UnitTarget(
    val unit: String?,
    val target: Target,
) {
    init {
        require(unit == null || ConfigText.isId(unit)) { "a unit id" }
        require(target.name.trim() == target.name) { "no blanks around the name" }
    }
}

/**
 * Each unit's usual targets, which the admin publishes with the setup under `odmain_send_to` (owner decision 2), one
 * `<unit id or *>|feed|<name>` or `<unit id or *>|role|<role>` per line, in the admin's order: a unit's first is its
 * usual target, the next its alternative, and its feeds list first in Send to….
 */
data class SendTo(
    val lines: List<UnitTarget>,
) {
    init {
        require(lines.size <= MAX_LINES && lines.distinct() == lines) { "at most $MAX_LINES lines, each once" }
    }

    fun isEmpty(): Boolean = lines.isEmpty()

    /** Every feed a line names, in the admin's order. */
    val feeds: List<String> get() = lines.filter { it.target.kind == TargetKind.FEED }.map { it.target.name }

    /** As text, which [parse] reads back to the same targets. */
    fun format(): String = lines.joinToString("\n") { "${it.unit ?: EVERY}|${it.target.kind.wire}|${it.target.name}" }

    /** Whether every unit a line names is in [orbat]. */
    fun fits(orbat: Orbat): Boolean = lines.all { it.unit == null || orbat.unit(it.unit) != null }

    /** These targets without the lines for units that are not in [orbat], as when the admin removes a unit. */
    fun within(orbat: Orbat): SendTo = if (fits(orbat)) this else SendTo(lines.filter { it.unit == null || orbat.unit(it.unit) != null })

    /**
     * The targets for my unit, [myUnitId] in [orbat], in the admin's order: those of my unit or of its nearest ancestor
     * that has any, else those for every unit.
     */
    fun forUnit(
        orbat: Orbat,
        myUnitId: String?,
    ): List<Target> {
        val mine = orbat.unit(myUnitId)
        val chain = if (mine == null) emptyList() else listOf(mine) + orbat.ancestors(mine).asReversed()
        for (unit in chain.map { it.id } + listOf(null)) {
            val found = lines.filter { it.unit == unit }.map { it.target }
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    companion object {
        const val MAX_LINES = 20
        val NONE = SendTo(emptyList())
        private const val EVERY = "*"

        /**
         * What [format] wrote for units in [orbat], or null for anything else: no lines, more than [MAX_LINES], a line
         * twice, a malformed line, or a unit that is not in [orbat]. It never throws.
         */
        fun parse(
            text: String?,
            orbat: Orbat,
        ): SendTo? {
            if (text.isNullOrEmpty()) return null
            val lines =
                text.split('\n').map { line ->
                    val fields = ConfigText.columns(line, 3) ?: return null
                    val unit = fields[0].takeIf { it != EVERY }
                    val kind = TargetKind.entries.firstOrNull { it.wire == fields[1] } ?: return null
                    val target = Target.of(kind, fields[2]) ?: return null
                    if (unit != null && !ConfigText.isId(unit)) return null
                    UnitTarget(unit, target)
                }
            if (lines.size > MAX_LINES || lines.distinct() != lines) return null
            return SendTo(lines).takeIf { it.fits(orbat) && it.format() == text }
        }
    }
}
