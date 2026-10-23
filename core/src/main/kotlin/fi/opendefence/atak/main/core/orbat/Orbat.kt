package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.UnitType
import fi.opendefence.atak.main.core.symbol.parseSidc
import java.util.Locale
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
 * structure.
 */
class Orbat private constructor(
    given: List<OrbatUnit>,
    val skipped: Int,
) {
    /**
     * Every unit, parents first: each unit at the top, then the units under it depth first, siblings in the order they
     * were given. A unit whose chain does not reach the top is left out, so no cycle can form.
     */
    val units: List<OrbatUnit> = preorder(given)

    private val byId = units.associateBy { it.id }

    // Each unit's children, in order; under null, the units at the top.
    private val kids = units.groupBy { it.parent }

    /** The one unit at the top, when there is exactly one. */
    val root: OrbatUnit? = kids[null]?.singleOrNull()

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

    /** The units directly below [id], in order; for null, the units at the top. */
    fun children(id: String?): List<OrbatUnit> = kids[id].orEmpty()

    /** The units above [unit], the top one first. */
    fun ancestors(unit: OrbatUnit): List<OrbatUnit> = generateSequence(unit(unit.parent)) { unit(it.parent) }.toList().asReversed()

    /**
     * Where a view of [id] in [was] goes in this ORBAT: that unit; when it is gone, deleted or undone, the nearest unit
     * above it in [was] that is still here; else the one unit at the top, if there is one.
     */
    fun nearest(
        id: String?,
        was: Orbat,
    ): OrbatUnit? {
        unit(id)?.let { return it }
        val above = was.unit(id)?.let(was::ancestors).orEmpty()
        return above.asReversed().firstNotNullOfOrNull { unit(it.id) } ?: root
    }

    /** The units below [id], depth first, in order. */
    fun subordinates(id: String): List<OrbatUnit> = children(id).flatMap { child -> listOf(child) + subordinates(child.id) }

    /** For the Friendly picker: my unit, then the units under it, then everyone else, each in order. */
    fun forPicker(myId: String?): List<OrbatUnit> {
        val mine = unit(myId) ?: return units
        val top = listOf(mine) + subordinates(mine.id)
        return top + units.filter { it !in top }
    }

    /**
     * As admin config text, which [parse] reads back to the same ORBAT: parents first, as [parse] drops a unit listed
     * before its parent.
     */
    fun format(): String = units.joinToString("\n") { "${it.id}|${it.designation}|${it.symbol.sidc}|${it.parent.orEmpty()}" }

    /** [id] named [designation], trimmed; refused unless [isDesignation], or if a sibling has it, in any case. */
    fun rename(
        id: String,
        designation: String,
    ): Edit {
        val unit = unit(id) ?: return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        val name = designation.trim()
        return when {
            !isDesignation(name) -> Edit.Refused(Edit.Reason.BAD_LABEL)
            taken(unit.parent, name, id) -> Edit.Refused(Edit.Reason.DUPLICATE_NAME)
            else -> Edit.Ok(replaced(unit.copy(designation = name)), id)
        }
    }

    /**
     * Whether a unit beside one under [parent], other than [except], is called [designation], in any case, so no two
     * read the same: a sibling; with one unit at the top, which [label] leaves out, also that unit for those under it,
     * and those under it for that unit.
     */
    fun taken(
        parent: String?,
        designation: String,
        except: String? = null,
    ): Boolean = namesake(parent, designation, except) != null

    /** The unit that makes [designation] [taken] under [parent], so a refusal can name it; null when it is free. */
    fun namesake(
        parent: String?,
        designation: String,
        except: String? = null,
    ): OrbatUnit? = beside(parent).firstOrNull { it.id != except && it.designation.equals(designation, ignoreCase = true) }

    // The units a unit under [parent] could read the same as: the one at the top and those under it are one level.
    private fun beside(parent: String?): List<OrbatUnit> {
        val top = root ?: return children(parent)
        return if (parent == null || parent == top.id) children(null) + children(top.id) else children(parent)
    }

    /** [id] drawn as [symbol], its size included; refused unless that is a friendly land unit. */
    fun retype(
        id: String,
        symbol: MilSymbol,
    ): Edit {
        val unit = unit(id) ?: return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        if (!isOwnUnit(symbol)) return Edit.Refused(Edit.Reason.NOT_FRIENDLY)
        return Edit.Ok(replaced(unit.copy(symbol = symbol)), id)
    }

    /**
     * [id] as a unit of [type]: only its entity changes, so the size, the status and the HQ, task force or dummy
     * indicators stay, which a type picked does not carry. Refused unless [type] is a friendly land unit.
     */
    fun retypeAs(
        id: String,
        type: MilSymbol,
    ): Edit {
        val unit = unit(id) ?: return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        if (!isOwnUnit(type)) return Edit.Refused(Edit.Reason.NOT_FRIENDLY)
        return retype(id, unit.symbol.withEntity(SymbolSet.LAND_UNIT, type.entity))
    }

    /**
     * [id] at size [echelon], its type and name kept: 2R stays 2R. Any size is allowed, as attachments exist, and the
     * units proposed under it then follow its new size.
     */
    fun resize(
        id: String,
        echelon: Echelon,
    ): Edit {
        val unit = unit(id) ?: return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        return Edit.Ok(replaced(unit.copy(symbol = unit.symbol.copy(echelon = echelon))), id)
    }

    /**
     * [id] and the units under it, moved under [parentId] as its last unit. Ids are kept, so marks and My unit choices
     * stay attached. Refused under itself or one of its own units. It is called [designation] (by default its name):
     * when a sibling there has that, a numbered name (1R, 2TÄYDR) takes the number after the highest, and
     * [Edit.Ok.renamedFrom] says so; any other name is refused, and [freeName] suggests one.
     */
    fun move(
        id: String,
        parentId: String,
        designation: String? = null,
    ): Edit {
        val unit = unit(id) ?: return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        if (parentId !in byId) return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        val moving = listOf(unit) + subordinates(id)
        if (moving.any { it.id == parentId }) return Edit.Refused(Edit.Reason.CYCLE)
        val asked = designation?.trim() ?: unit.designation
        if (!isDesignation(asked)) return Edit.Refused(Edit.Reason.BAD_LABEL)
        val renumbered =
            NUMBERED
                .matchEntire(asked)
                ?.groupValues
                ?.get(2)
                ?.let { "${nextNumber(parentId, it)}$it" }
        val name =
            when {
                !taken(parentId, asked, id) -> asked
                renumbered != null && isDesignation(renumbered) -> renumbered
                else -> return Edit.Refused(Edit.Reason.DUPLICATE_NAME)
            }
        val moved = unit.copy(designation = name, parent = parentId)
        if (moved == unit) return Edit.Ok(this, id)
        // Last in the list, it comes last under its new parent, its units after it.
        val next = if (parentId == unit.parent) replaced(moved) else Orbat(units - moving.toSet() + moved + moving.drop(1), 0)
        return Edit.Ok(next, id, asked.takeIf { name != asked })
    }

    /** [designation], or when a unit under [parentId] has it, the first of it with 2, 3… after it that none has: PSTR2. */
    fun freeName(
        parentId: String?,
        designation: String,
    ): String =
        generateSequence(1) { it + 1 }
            .map { n -> if (n == 1) designation else designation.take(ConfigText.MAX_LABEL - "$n".length) + n }
            .first { !taken(parentId, it) }

    /**
     * [template] in place of this whole ORBAT, as one edit, so Undo brings this one back. A unit whose designation path
     * from the top (1K, 1J, 2R; in any case) is the path of one unit here keeps that unit's id, so marks and My unit
     * choices survive, and starting over with the same list changes nothing. Every other unit gets a new id, never one
     * used here. Refused for an empty template: an empty ORBAT reads back as the built-in one.
     */
    fun startOver(
        template: Orbat,
        random: Random = Random.Default,
    ): Edit {
        if (template.units.isEmpty()) return Edit.Refused(Edit.Reason.NO_SUCH_UNIT)
        val next = startingOver(template, random).first
        return Edit.Ok(next, next.units.first().id)
    }

    /** [template] in place of this ORBAT, as [startOver] makes it, and the id each of its units has there, by its own. */
    internal fun startingOver(
        template: Orbat,
        random: Random,
    ): Pair<Orbat, Map<String, String>> {
        val keep = idsByPath(template)
        val used = HashSet(byId.keys)
        val ids = template.units.associate { it.id to (keep[it.id] ?: newId(random, used).also(used::add)) }
        val next = template.units.map { it.copy(id = ids.getValue(it.id), parent = it.parent?.let(ids::getValue)) }
        return Orbat(next, 0) to ids
    }

    /**
     * The id of the unit here whose designation path is that of a unit of [other], by that unit's id there, as [startOver]
     * keeps ids: a path that two units here share matches none, and each id here is given once.
     */
    internal fun idsByPath(other: Orbat): Map<String, String> = idsByPath(listOf(other)) { true }

    /**
     * As [idsByPath], for each id that [which] picks among the units of [others], by its path in the first of them that
     * has a unit here at that path.
     */
    internal fun idsByPath(
        others: List<Orbat>,
        which: (String) -> Boolean,
    ): Map<String, String> {
        val here = units.groupBy(::path).filterValues { it.size == 1 }.mapValues { it.value.single().id }
        val kept = HashSet<String>()
        val ids = LinkedHashMap<String, String>()
        for (other in others) {
            for (unit in other.units) {
                if (unit.id in ids || !which(unit.id)) continue
                here[other.path(unit)]?.takeIf(kept::add)?.let { ids[unit.id] = it }
            }
        }
        return ids
    }

    /** This ORBAT with the new ids [ids] gives by the old, in each unit and each link to the unit above; the rest kept. */
    internal fun withIds(ids: Map<String, String>): Orbat =
        Orbat(units.map { unit -> unit.copy(id = ids[unit.id] ?: unit.id, parent = unit.parent?.let { ids[it] ?: it }) }, 0)

    // Each designation from the top down, in lower case: a list, so a '/' inside one cannot make two paths alike.
    private fun path(unit: OrbatUnit): List<String> = (ancestors(unit) + unit).map { it.designation.lowercase(Locale.ROOT) }

    // [id] at the top, with the units under it.
    internal fun subtree(id: String): Orbat = Orbat(listOfNotNull(unit(id)?.copy(parent = null)) + subordinates(id), 0)

    /**
     * The unit the dashed row under [parentId] offers: the size one below the parent's, lettered as the Finnish SML
     * (K, J, R, P), numbered after the highest sibling so lettered. It is filled like that sibling, its units copied, so
     * 5J comes as 4J is; without one, from the [Template] for the parent's type at that size; without that, the
     * parent's type alone. It goes after the last numbered sibling. Null when nothing goes under: below a patrol.
     */
    fun proposal(parentId: String): Proposal? {
        val parent = unit(parentId) ?: return null
        val echelon = sizeUnder(parent) ?: return null
        val letter = letter(echelon)
        val numbered = children(parentId).mapNotNull { child -> numberOf(child.designation, letter)?.let { child to it } }
        val like = numbered.maxByOrNull { it.second }?.first ?: return filled(parentId, parent.symbol.entity, echelon)
        val units = subtree(like.id).units.renamed("${nextNumber(parentId, letter)}$letter", like.symbol.copy(echelon = echelon))
        return Proposal(units, like.designation, null, numbered.last().first.id)
    }

    /**
     * [template] under [parentId], at its own size. A numbered name takes the number after the highest (1J becomes
     * 5J); another name a sibling has takes the first free number in front, 2KRHJ, and [Proposal.renamedFrom] says so.
     */
    fun proposal(
        parentId: String,
        template: Template,
    ): Proposal? {
        if (parentId !in byId) return null
        val root = template.orbat.units.first()
        val suffix = NUMBERED.matchEntire(root.designation)?.groupValues?.get(2)
        val name =
            when {
                suffix != null -> "${nextNumber(parentId, suffix)}$suffix"
                !taken(parentId, root.designation) -> root.designation
                else -> "${maxOf(nextNumber(parentId, root.designation), 2L)}${root.designation}"
            }
        val after = suffix?.let { lastNumbered(parentId, it) }
        return Proposal(
            template.orbat.units.renamed(name, root.symbol),
            null,
            root.designation.takeIf { suffix == null && name != it },
            after,
        )
    }

    /** A unit of [type] under [parentId], one size below it, filled from its [Template] if it has one; null below a patrol. */
    fun proposal(
        parentId: String,
        type: UnitType,
    ): Proposal? {
        val parent = unit(parentId) ?: return null
        return sizeUnder(parent)?.let { filled(parentId, type.entity, it) }
    }

    /**
     * What the ⋯ sheet under [parentId] offers before More…, each once, at the size the dashed row offers: first ODMain's
     * unit types already there, the last unit's first, then the other [Template]s of that size. A type comes filled from
     * its template, as that template; without one, alone. Empty where nothing goes under.
     */
    fun addOptions(parentId: String): List<AddOption> {
        val parent = unit(parentId) ?: return emptyList()
        val size = sizeUnder(parent) ?: return emptyList()
        val types =
            children(parentId).asReversed().mapNotNull { child ->
                UnitType.entries.firstOrNull { it.entity == child.symbol.entity }
            }
        val used =
            types.distinct().mapNotNull { type ->
                val template = Template.of(type.entity, size)
                filled(parentId, type.entity, size)?.let { AddOption(it, template, type.takeIf { template == null }, used = true) }
            }
        val shown = used.mapNotNullTo(HashSet()) { it.template }
        val others =
            Template.entries
                .filter { it !in shown && it.symbol.echelon == size }
                .mapNotNull { template -> proposal(parentId, template)?.let { AddOption(it, template, null, used = false) } }
        return used + others
    }

    /**
     * [proposal] under [parentId] with new ids, all its units or none: refused when the parent is gone, when that
     * would pass [MAX_UNITS], or when a sibling now has its name (a second tap on the same row).
     */
    fun addFilled(
        parentId: String,
        proposal: Proposal,
        random: Random = Random.Default,
    ): Edit {
        val adding = proposal.units
        val refusal =
            when {
                parentId !in byId -> Edit.Reason.NO_SUCH_UNIT
                units.size + adding.size > MAX_UNITS -> Edit.Reason.FULL
                adding.any { !isDesignation(it.designation) } -> Edit.Reason.BAD_LABEL
                adding.any { !isOwnUnit(it.symbol) } -> Edit.Reason.NOT_FRIENDLY
                taken(parentId, proposal.designation) -> Edit.Reason.DUPLICATE_NAME
                else -> null
            }
        if (refusal != null) return Edit.Refused(refusal)
        val used = HashSet(byId.keys)
        val ids = adding.associate { it.id to newId(random, used).also(used::add) }
        // The new unit alone has no parent in the proposal.
        val fresh = adding.map { it.copy(id = ids.getValue(it.id), parent = it.parent?.let(ids::getValue) ?: parentId) }
        // Right after the sibling it follows, it comes after that sibling's units too.
        val at = proposal.after?.takeIf { unit(it)?.parent == parentId }?.let { after -> units.indexOfFirst { it.id == after } + 1 }
        val next = if (at == null) units + fresh else units.take(at) + fresh + units.drop(at)
        return Edit.Ok(Orbat(next, 0), fresh.first().id, proposal.renamedFrom)
    }

    // A unit of [entity] at [echelon] under [parentId]: its template, else alone, numbered with its letter.
    private fun filled(
        parentId: String,
        entity: String,
        echelon: Echelon,
    ): Proposal? {
        Template.of(entity, echelon)?.let { return proposal(parentId, it) }
        val letter = letter(echelon)
        val alone =
            OrbatUnit(
                "new",
                "${nextNumber(parentId, letter)}$letter",
                MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon),
                null,
            )
        return Proposal(listOf(alone), null, null, lastNumbered(parentId, letter))
    }

    private fun lastNumbered(
        parentId: String,
        suffix: String,
    ): String? = children(parentId).lastOrNull { numberOf(it.designation, suffix) != null }?.id

    /** Whether [id] can be removed: not the last unit at the top, since an empty ORBAT reads back as the built-in one. */
    fun canRemove(id: String): Boolean = unit(id)?.let { it.parent != null || children(null).size > 1 } == true

    /** Without [id] and every unit under it; unchanged unless [canRemove], so the ORBAT is never empty. */
    fun remove(id: String): Orbat {
        if (!canRemove(id)) return this
        val gone = setOf(id) + subordinates(id).map { it.id }
        return Orbat(units.filter { it.id !in gone }, 0)
    }

    // The number for a new unit under [parent] called <number><suffix>: one past the highest sibling so called, in any
    // case, so a deleted unit's name never comes back; after 1J to 4J comes 5J, whatever else is there (KNTOJ, KRHJ…).
    private fun nextNumber(
        parent: String?,
        suffix: String,
    ): Long {
        val highest = children(parent).mapNotNull { numberOf(it.designation, suffix) }.maxOrNull() ?: 0L
        return generateSequence(highest + 1) { it + 1 }.first { !taken(parent, "$it$suffix") }
    }

    // [unit] in place of the unit with its id.
    private fun replaced(unit: OrbatUnit) = Orbat(units.map { if (it.id == unit.id) unit else it }, 0)

    companion object {
        const val MAX_UNITS = 500
        private const val ID_LENGTH = 8
        private const val ID_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"

        // The Finnish shorthand for each size, after the SML: pataljoona, komppania, joukkue, ryhmä (two dots) and
        // partio (one dot). P is both pataljoona and partio; the size tells them apart.
        private val LETTERS =
            mapOf(
                Echelon.BATTALION to "P",
                Echelon.COMPANY to "K",
                Echelon.PLATOON to "J",
                Echelon.SECTION to "R",
                Echelon.SQUAD to "P",
            )

        // The size of a unit added under [parent], or null under a patrol, which is the smallest a unit is.
        private fun sizeUnder(parent: OrbatUnit): Echelon? = below(parent.symbol.echelon).takeIf { it != Echelon.TEAM }

        // [this] with its first unit, at the top, called [designation] and drawn as [symbol].
        private fun List<OrbatUnit>.renamed(
            designation: String,
            symbol: MilSymbol,
        ) = listOf(first().copy(designation = designation, symbol = symbol, parent = null)) + drop(1)

        // One size down, as Finnish units nest: a joukkue holds ryhmät, a ryhmä partiot.
        private fun below(echelon: Echelon): Echelon =
            when (echelon) {
                Echelon.BRIGADE, Echelon.REGIMENT -> Echelon.BATTALION
                Echelon.BATTALION -> Echelon.COMPANY
                Echelon.COMPANY -> Echelon.PLATOON
                Echelon.PLATOON -> Echelon.SECTION
                Echelon.SECTION -> Echelon.SQUAD
                Echelon.SQUAD, Echelon.TEAM, Echelon.NONE -> Echelon.TEAM
            }

        val EMPTY = Orbat(emptyList(), 0)

        /** A new id for each of [old], by it, as [addFilled] gives one: none in [used], no two the same. */
        internal fun newIds(
            old: Collection<String>,
            used: Set<String>,
            random: Random,
        ): Map<String, String> {
            val taken = HashSet(used)
            return old.associate { it to newId(random, taken).also(taken::add) }
        }

        // u and eight random base-36 characters, never one in [used]. Random, so a deleted unit's id, whose marks would
        // move to the new unit, comes back only by a chance in 36^8, and two setups' units share one only by such a chance.
        // Random.Default is the platform's: a java.util.Random per thread, seeded from the clock, or ThreadLocalRandom on
        // Android 14 and later. Only tests pass a seeded one.
        private fun newId(
            random: Random,
            used: Set<String>,
        ): String =
            generateSequence { "u" + buildString { repeat(ID_LENGTH) { append(ID_CHARS[random.nextInt(ID_CHARS.length)]) } } }
                .first { it !in used }

        // One unit, drawn as [symbol]; its id stands in until an edit gives it a real one.
        internal fun lone(
            designation: String,
            symbol: MilSymbol,
        ) = Orbat(listOf(OrbatUnit("new", designation, symbol, null)), 0)

        // The Finnish letter for a unit of [echelon], e.g. J for a platoon; none above a battalion or below a patrol.
        internal fun letter(echelon: Echelon): String = LETTERS[echelon].orEmpty()

        // The number of a designation <number><suffix>, in any case, e.g. 4 for 4J; null for any other, KRHJ or 1TÄYDR.
        private fun numberOf(
            designation: String,
            suffix: String,
        ): Long? {
            if (!designation.endsWith(suffix, ignoreCase = true)) return null
            val digits = designation.dropLast(suffix.length)
            return if (NUMBER.matches(digits)) digits.toLong() else null
        }

        private val NUMBER = Regex("[0-9]{1,9}")

        // A numbered designation: its number, then what follows it, e.g. 2 and TÄYDR; a team's is the number alone.
        private val NUMBERED = Regex("([0-9]{1,9})([^0-9].*)?")

        // [given] depth first from the top, each unit's children in the order given.
        private fun preorder(given: List<OrbatUnit>): List<OrbatUnit> {
            val under = given.groupBy { it.parent }
            val out = ArrayList<OrbatUnit>(given.size)

            fun walk(parent: String?) {
                under[parent]?.forEach {
                    out.add(it)
                    walk(it.id)
                }
            }
            walk(null)
            return out
        }

        /**
         * The ORBAT when the admin gives none: the Finnish public basic infantry company (jääkärikomppania), after the
         * Army's public *Jääkärijoukkueen ja -ryhmän käsikirja* 2018, simplified: Company 1K; the command
         * platoon KNTOJ (the company's command squad KNTOR, and recon, anti-tank, signals and forward observer squads);
         * four rifle platoons 1J to 4J, each with three rifle squads and a forward observer squad, no patrols yet; the
         * mortar platoon KRHJ (three fire squads and the tasoryhmä); and the support platoon HUOLJ (catering, two
         * resupply, support services, maintenance and medical squads). Every platoon's first squad is its johtoryhmä JOR.
         * Designations and sizes follow *Sotilasmerkistö ja -lyhenteet*: capitals, no full stops; a squad (ryhmä) has
         * two dots.
         */
        val FINNISH_RIFLE_COMPANY: Orbat =
            parse(
                buildList {
                    add(line("k", "1K", Echelon.COMPANY, INFANTRY, null))
                    platoon("k-knto", "KNTOJ", INFANTRY)
                    add(squad("k-knto-kom", "KNTOR", COMMAND, "k-knto"))
                    add(squad("k-knto-tied", "TIEDR", RECON, "k-knto"))
                    add(squad("k-knto-pst", "PSTR", ANTI_TANK, "k-knto"))
                    add(squad("k-knto-vi", "VIESTIR", SIGNAL, "k-knto"))
                    add(squad("k-knto-tj", "TJR", OBSERVER, "k-knto"))
                    for (j in 1..4) {
                        val id = "k-j$j"
                        platoon(id, "${j}J", INFANTRY)
                        (1..3).forEach { r -> add(squad("$id-r$r", "${r}R", INFANTRY, id)) }
                        add(squad("$id-tj", "TJR", OBSERVER, id))
                    }
                    platoon("k-krh", "KRHJ", MORTAR)
                    (1..3).forEach { r -> add(squad("k-krh-r$r", "${r}R", MORTAR, "k-krh")) }
                    add(squad("k-krh-taso", "TASOR", MORTAR, "k-krh"))
                    platoon("k-huol", "HUOLJ", SUPPORT)
                    add(squad("k-huol-muon", "MUONR", CATERING, "k-huol"))
                    (1..2).forEach { r -> add(squad("k-huol-tayd$r", "${r}TÄYDR", RESUPPLY, "k-huol")) }
                    add(squad("k-huol-hpalv", "HPALVR", SERVICES, "k-huol"))
                    add(squad("k-huol-korj", "KORJR", MAINTENANCE, "k-huol"))
                    add(squad("k-huol-laak", "LÄÄKR", MEDICAL, "k-huol"))
                }.joinToString("\n"),
            )

        // APP-6D land unit entities, from ATAK's 2525D table.
        private const val COMMAND = "110000" // command and control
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

        // A platoon of the company, its johtoryhmä first.
        private fun MutableList<String>.platoon(
            id: String,
            designation: String,
            entity: String,
        ) {
            add(line(id, designation, Echelon.PLATOON, entity, "k"))
            add(squad("$id-jo", "JOR", COMMAND, id))
        }

        private fun squad(
            id: String,
            designation: String,
            entity: String,
            parent: String,
        ) = line(id, designation, Echelon.SECTION, entity, parent)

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
            if (!ConfigText.isId(id) || !isDesignation(designation)) return null
            if (parent.isNotEmpty() && !ConfigText.isId(parent)) return null
            val symbol = parseSidc(code)?.takeIf(::isOwnUnit) ?: return null
            return OrbatUnit(id, designation, symbol, parent.ifEmpty { null })
        }

        /** Whether [text] can name a unit: a label without '/', which [label] puts between the levels. */
        private fun isDesignation(text: String): Boolean = ConfigText.isLabel(text) && '/' !in text

        // A unit has a size, so only a friendly land unit can be one.
        private fun isOwnUnit(symbol: MilSymbol) = symbol.identity == Identity.FRIEND && symbol.isUnit
    }
}
