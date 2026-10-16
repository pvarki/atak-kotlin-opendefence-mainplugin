package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.parseSidc

/** An own unit: its id, its designation (in Finnish shorthand, e.g. `1R`), its symbol, and the unit above it. */
data class OrbatUnit(
    val id: String,
    val designation: String,
    val symbol: MilSymbol,
    val parent: String?,
) {
    /** One stable uid per unit, so placing it again moves its mark instead of adding another. */
    val markUid: String get() = "odmain-unit-$id"
}

/**
 * The unit tree. Today it comes from the admin's ORBAT-lite list; when Deploy App has an ORBAT, it fills the same
 * structure (concept §4.4).
 */
class Orbat private constructor(
    val units: List<OrbatUnit>,
    val skipped: Int,
) {
    private val byId = units.associateBy { it.id }

    /** The one unit at the top, when there is exactly one. */
    val root: OrbatUnit? = units.singleOrNull { it.parent == null }

    fun unit(id: String?): OrbatUnit? = id?.let(byId::get)

    /**
     * How a unit is shown, APP-6 style: its designation, then those of the units above it, e.g. `1R/1J`, so no two
     * read the same. The one unit at the top is left out, except for itself: everything belongs to it.
     */
    fun label(unit: OrbatUnit): String {
        val chain = generateSequence(unit) { unit(it.parent) }.toList()
        val shown = if (root != null && chain.size > 1) chain.dropLast(1) else chain
        return shown.joinToString("/") { it.designation }
    }

    /** The units directly below [id], in config order; for null, the units at the top. */
    fun children(id: String?): List<OrbatUnit> = units.filter { it.parent == id }

    /** The units above [unit], the top one first. */
    fun ancestors(unit: OrbatUnit): List<OrbatUnit> = generateSequence(unit(unit.parent)) { unit(it.parent) }.toList().asReversed()

    /** The units below [id], depth first, in config order. */
    fun subordinates(id: String): List<OrbatUnit> =
        units.filter { it.parent == id }.flatMap { child -> listOf(child) + subordinates(child.id) }

    /** For the Friendly picker: my unit, then the units under it, then everyone else, each in config order. */
    fun forPicker(myId: String?): List<OrbatUnit> {
        val mine = unit(myId) ?: return units
        val top = listOf(mine) + subordinates(mine.id)
        return top + units.filter { it !in top }
    }

    /** As admin config text, which [parse] reads back to the same ORBAT: parents come before their units. */
    fun format(): String = units.joinToString("\n") { "${it.id}|${it.designation}|${it.symbol.sidc}|${it.parent.orEmpty()}" }

    /**
     * A new unit under [parent] (null: at the top), or null if it would not be valid: a [designation] that is not a
     * label, a [symbol] that is not friendly, a parent that does not exist, or one unit too many.
     */
    fun add(
        parent: String?,
        designation: String,
        symbol: MilSymbol,
    ): Orbat? {
        if (units.size >= MAX_UNITS || (parent != null && parent !in byId)) return null
        return with(OrbatUnit(nextId(), designation, symbol, parent))
    }

    /** [id] named [designation], or null if that is not a label or there is no such unit. */
    fun rename(
        id: String,
        designation: String,
    ): Orbat? = unit(id)?.let { with(it.copy(designation = designation)) }

    /** [id] drawn as [symbol], or null if that is not friendly or there is no such unit. */
    fun retype(
        id: String,
        symbol: MilSymbol,
    ): Orbat? = unit(id)?.let { with(it.copy(symbol = symbol)) }

    /** Without [id] and every unit under it. */
    fun remove(id: String): Orbat {
        val gone = setOf(id) + subordinates(id).map { it.id }
        return Orbat(units.filter { it.id !in gone }, 0)
    }

    /** What a new unit under [parent] starts as: the next number and letter one level down, of the parent's type. */
    fun child(parent: OrbatUnit?): Pair<String, MilSymbol> {
        val echelon = parent?.symbol?.echelon?.let(::below) ?: Echelon.COMPANY
        val number = children(parent?.id).size + 1
        val entity = parent?.symbol?.entity ?: INFANTRY
        return "$number${LETTERS[echelon].orEmpty()}" to MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon)
    }

    // [unit] in place of the unit with its id, or added at the end: after its parent, which is already there.
    private fun with(unit: OrbatUnit): Orbat? {
        if (!ConfigText.isLabel(unit.designation) || unit.symbol.identity != Identity.FRIEND) return null
        val replaced = units.map { if (it.id == unit.id) unit else it }
        return Orbat(if (unit.id in byId) replaced else units + unit, 0)
    }

    // The first free id of the form u1, u2…: short, so deep trees stay within an id's 32 characters.
    private fun nextId(): String = generateSequence(1) { it + 1 }.map { "u$it" }.first { it !in byId }

    companion object {
        const val MAX_UNITS = 500

        // The Finnish shorthand for each level: komppania, joukkue, ryhmä, partio.
        private val LETTERS = mapOf(Echelon.COMPANY to "K", Echelon.PLATOON to "J", Echelon.SQUAD to "R", Echelon.TEAM to "P")

        private fun below(echelon: Echelon): Echelon =
            when (echelon) {
                Echelon.BRIGADE, Echelon.REGIMENT -> Echelon.BATTALION
                Echelon.BATTALION -> Echelon.COMPANY
                Echelon.COMPANY -> Echelon.PLATOON
                Echelon.PLATOON, Echelon.SECTION -> Echelon.SQUAD
                Echelon.SQUAD, Echelon.TEAM, Echelon.NONE -> Echelon.TEAM
            }

        val EMPTY = Orbat(emptyList(), 0)

        /**
         * The ORBAT when the admin gives none: a US infantry rifle company, in Finnish shorthand. Company 1K; rifle
         * platoons 1J to 3J, each with rifle squads 1R to 3R of two fire teams, 1P and 2P, and a weapons squad 4R; and
         * the 60 mm mortar section, Krh.
         */
        val US_RIFLE_COMPANY: Orbat =
            parse(
                buildList {
                    add(line("k", "1K", Echelon.COMPANY, INFANTRY, null))
                    for (j in 1..3) {
                        val platoon = "k-j$j"
                        add(line(platoon, "${j}J", Echelon.PLATOON, INFANTRY, "k"))
                        for (r in 1..4) {
                            val squad = "$platoon-r$r"
                            add(line(squad, "${r}R", Echelon.SQUAD, INFANTRY, platoon))
                            if (r < 4) (1..2).forEach { p -> add(line("$squad-p$p", "${p}P", Echelon.TEAM, INFANTRY, squad)) }
                        }
                    }
                    add(line("k-krh", "Krh", Echelon.SECTION, MORTAR, "k"))
                }.joinToString("\n"),
            )

        private const val INFANTRY = "121100"
        private const val MORTAR = "130800"

        private fun line(
            id: String,
            designation: String,
            echelon: Echelon,
            entity: String,
            parent: String?,
        ) = "$id|$designation|${MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon).sidc}|${parent.orEmpty()}"

        /**
         * Parses ORBAT-lite, one `<id>|<designation>|<APP-6D code>|<parent id or empty>` per line; blank or absent
         * text gives [fallback]. A unit is kept only if every field is valid, its symbol is a friendly code ODMain can
         * draw, its id is new, its parent is a kept unit (or empty) and it is within [MAX_UNITS]. Everything else is
         * skipped and counted. Cycles cannot form, because a parent must appear before its children.
         */
        fun parse(
            text: String?,
            fallback: Orbat = EMPTY,
        ): Orbat {
            val lines = ConfigText.lines(text)
            if (lines.isEmpty()) return fallback
            val kept = LinkedHashMap<String, OrbatUnit>()
            for (line in lines) {
                if (kept.size == MAX_UNITS) break
                val unit = unitFrom(line) ?: continue
                if (unit.id in kept || (unit.parent != null && unit.parent !in kept)) continue
                kept[unit.id] = unit
            }
            return Orbat(kept.values.toList(), skipped = lines.size - kept.size)
        }

        private fun unitFrom(line: String): OrbatUnit? {
            val (id, designation, code, parent) = ConfigText.columns(line, 4) ?: return null
            if (!ConfigText.isId(id) || !ConfigText.isLabel(designation)) return null
            if (parent.isNotEmpty() && !ConfigText.isId(parent)) return null
            val symbol = parseSidc(code)?.takeIf { it.identity == Identity.FRIEND } ?: return null
            return OrbatUnit(id, designation, symbol, parent.ifEmpty { null })
        }
    }
}
