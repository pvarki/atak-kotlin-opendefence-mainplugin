package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.random.Random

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
     * label or is [taken], a [symbol] that is not a friendly land unit, a parent that does not exist, or one unit too
     * many. Its id is drawn from [random].
     */
    fun add(
        parent: String?,
        designation: String,
        symbol: MilSymbol,
        random: Random = Random.Default,
    ): Orbat? {
        if (units.size >= MAX_UNITS || (parent != null && parent !in byId) || taken(parent, designation)) return null
        return with(OrbatUnit(newId(random), designation, symbol, parent))
    }

    /** [id] named [designation], or null if that is not a label, is [taken], or there is no such unit. */
    fun rename(
        id: String,
        designation: String,
    ): Orbat? = unit(id)?.takeIf { !taken(it.parent, designation, id) }?.let { with(it.copy(designation = designation)) }

    /**
     * Whether a unit under [parent], other than [except], is called [designation], in any case: no two siblings read
     * the same.
     */
    fun taken(
        parent: String?,
        designation: String,
        except: String? = null,
    ): Boolean = children(parent).any { it.id != except && it.designation.equals(designation, ignoreCase = true) }

    /** [id] drawn as [symbol], or null if that is not a friendly land unit or there is no such unit. */
    fun retype(
        id: String,
        symbol: MilSymbol,
    ): Orbat? = unit(id)?.let { with(it.copy(symbol = symbol)) }

    /** Whether [id] can be removed: not the last unit at the top, since an empty ORBAT reads back as the built-in one. */
    fun canRemove(id: String): Boolean = unit(id)?.let { it.parent != null || children(null).size > 1 } == true

    /** Without [id] and every unit under it. */
    fun remove(id: String): Orbat {
        val gone = setOf(id) + subordinates(id).map { it.id }
        return Orbat(units.filter { it.id !in gone }, 0)
    }

    /** What a new unit under [parent] starts as: the next number and letter one level down, of the parent's type. */
    fun child(parent: OrbatUnit?): Pair<String, MilSymbol> {
        val echelon = parent?.symbol?.echelon?.let(::below) ?: Echelon.COMPANY
        val letter = LETTERS[echelon].orEmpty()
        // The next free number: after 1J to 4J comes 5J, whatever else the company holds (KNTOJ, KRHJ…).
        val number = generateSequence(1) { it + 1 }.first { !taken(parent?.id, "$it$letter") }
        val entity = parent?.symbol?.entity ?: INFANTRY
        return "$number$letter" to MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon)
    }

    // [unit] in place of the unit with its id, or added at the end: after its parent, which is already there.
    private fun with(unit: OrbatUnit): Orbat? {
        if (!ConfigText.isLabel(unit.designation) || !isOwnUnit(unit.symbol)) return null
        val replaced = units.map { if (it.id == unit.id) unit else it }
        return Orbat(if (unit.id in byId) replaced else units + unit, 0)
    }

    // u and eight random base-36 characters, never the id of a deleted unit, whose mark would move to this one.
    private fun newId(random: Random): String =
        generateSequence { "u" + buildString { repeat(ID_LENGTH) { append(ID_CHARS[random.nextInt(ID_CHARS.length)]) } } }
            .first { it !in byId }

    companion object {
        const val MAX_UNITS = 500
        private const val ID_LENGTH = 8
        private const val ID_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"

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
         * The ORBAT when the admin gives none: the Finnish public basic infantry company (jääkärikomppania), after the
         * Army's public *Jääkärijoukkueen ja -ryhmän käsikirja* 2018 and the owner's spec. Company 1K; the command
         * platoon KNTOJ (command, recon, anti-tank, signals and forward observer squads); four rifle platoons 1J to 4J,
         * each with three rifle squads of three patrols and a forward observer squad; the mortar platoon KRHJ (three fire
         * squads and the tasoryhmä); and the support platoon HUOLJ (catering, two resupply, support services, maintenance
         * and medical squads). Designations follow *Sotilasmerkistö ja -lyhenteet*: capitals, no full stops.
         */
        val FINNISH_RIFLE_COMPANY: Orbat =
            parse(
                buildList {
                    add(line("k", "1K", Echelon.COMPANY, INFANTRY, null))
                    add(line("k-knto", "KNTOJ", Echelon.PLATOON, INFANTRY, "k"))
                    add(line("k-knto-kom", "KNTOR", Echelon.SQUAD, INFANTRY, "k-knto"))
                    add(line("k-knto-tied", "TIEDR", Echelon.SQUAD, RECON, "k-knto"))
                    add(line("k-knto-pst", "PSTR", Echelon.SQUAD, ANTI_TANK, "k-knto"))
                    add(line("k-knto-vi", "VIESTIR", Echelon.SQUAD, SIGNAL, "k-knto"))
                    add(line("k-knto-tj", "TJR", Echelon.SQUAD, OBSERVER, "k-knto"))
                    for (j in 1..4) {
                        val platoon = "k-j$j"
                        add(line(platoon, "${j}J", Echelon.PLATOON, INFANTRY, "k"))
                        for (r in 1..3) {
                            val squad = "$platoon-r$r"
                            add(line(squad, "${r}R", Echelon.SQUAD, INFANTRY, platoon))
                            (1..3).forEach { p -> add(line("$squad-p$p", "${p}P", Echelon.TEAM, INFANTRY, squad)) }
                        }
                        add(line("$platoon-tj", "TJR", Echelon.SQUAD, OBSERVER, platoon))
                    }
                    add(line("k-krh", "KRHJ", Echelon.PLATOON, MORTAR, "k"))
                    (1..3).forEach { r -> add(line("k-krh-r$r", "${r}R", Echelon.SQUAD, MORTAR, "k-krh")) }
                    add(line("k-krh-taso", "TASOR", Echelon.SQUAD, MORTAR, "k-krh"))
                    add(line("k-huol", "HUOLJ", Echelon.PLATOON, SUPPORT, "k"))
                    add(line("k-huol-muon", "MUONR", Echelon.SQUAD, CATERING, "k-huol"))
                    (1..2).forEach { r -> add(line("k-huol-tayd$r", "${r}TÄYDR", Echelon.SQUAD, RESUPPLY, "k-huol")) }
                    add(line("k-huol-hpalv", "HPALVR", Echelon.SQUAD, SERVICES, "k-huol"))
                    add(line("k-huol-korj", "KORJR", Echelon.SQUAD, MAINTENANCE, "k-huol"))
                    add(line("k-huol-laak", "LÄÄKR", Echelon.SQUAD, MEDICAL, "k-huol"))
                }.joinToString("\n"),
            )

        // APP-6D land unit entities, from ATAK's 2525D table.
        private const val INFANTRY = "121100"
        private const val RECON = "121300"
        private const val ANTI_TANK = "120400"
        private const val SIGNAL = "111000"
        private const val OBSERVER = "130400" // field artillery observer
        private const val MORTAR = "130800"
        private const val SUPPORT = "160600" // combat service support
        private const val CATERING = "161800" // NATO supply class I
        private const val RESUPPLY = "161700" // multiple classes of supply
        private const val SERVICES = "162900" // quartermaster
        private const val MAINTENANCE = "161100"
        private const val MEDICAL = "161300"

        private fun line(
            id: String,
            designation: String,
            echelon: Echelon,
            entity: String,
            parent: String?,
        ) = "$id|$designation|${MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon).sidc}|${parent.orEmpty()}"

        /**
         * Parses ORBAT-lite, one `<id>|<designation>|<APP-6D code>|<parent id or empty>` per line; blank or absent
         * text gives [fallback]. A unit is kept only if every field is valid, its symbol is a friendly land unit ODMain
         * can draw, its id is new, its parent is a kept unit (or empty) and it is within [MAX_UNITS]. Everything else is
         * skipped and counted, so a skipped unit takes every unit under it along. Cycles cannot form, because a parent
         * must appear before its children.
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
            val symbol = parseSidc(code)?.takeIf(::isOwnUnit) ?: return null
            return OrbatUnit(id, designation, symbol, parent.ifEmpty { null })
        }

        // A unit has a size, so only a friendly land unit can be one.
        private fun isOwnUnit(symbol: MilSymbol) = symbol.identity == Identity.FRIEND && symbol.isUnit
    }
}
