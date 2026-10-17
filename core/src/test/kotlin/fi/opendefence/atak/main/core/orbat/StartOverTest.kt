package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.UnitType
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StartOverTest {
    private val company = Orbat.FINNISH_RIFLE_COMPANY

    private fun code(echelon: Echelon) = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", echelon).sidc

    @Test
    fun `the same list again changes nothing`() {
        val edit = company.startOver(Template.RIFLE_COMPANY.orbat)
        assertEquals(Edit.Ok(edit.ok(), "k"), edit)
        assertEquals(company.units, edit.ok().units)
        assertEquals(company.format(), edit.ok().format())
    }

    @Test
    fun `a unit keeps its id where its designation path is the same`() {
        val edited =
            company
                .rename("k-j2", "6J")
                .ok()
                .rename("k-krh", "KrhJ")
                .ok()
                .move("k-knto-pst", "k-j1")
                .ok()
                .remove("k-j4")
                .let { it.addFilled("k", it.proposal("k")!!, Random(1)).ok() }
        val fresh = edited.startOver(Template.RIFLE_COMPANY.orbat, Random(2)).ok()
        val labels =
            Template.RIFLE_COMPANY.orbat.units
                .map { company.label(it) }
        assertEquals(labels, fresh.units.map { fresh.label(it) }, "the template, unit for unit")
        val same =
            fresh.units
                .filter { company.unit(it.id) != null }
                .map { fresh.label(it) }
                .toSet()
        val renewed = labels.toSet() - same
        assertEquals(
            setOf("2J", "JOR/2J", "1R/2J", "2R/2J", "3R/2J", "TJR/2J", "4J", "JOR/4J", "1R/4J", "2R/4J", "3R/4J", "TJR/4J", "PSTR/KNTOJ"),
            renewed,
            "6J's path is not 2J's, 4J was deleted, and PSTR moved",
        )
        assertEquals("k-krh", fresh.units.single { it.designation == "KRHJ" }.id, "in any case")
        val renewedIds = fresh.units.filter { fresh.label(it) in renewed }.map { it.id }
        assertTrue(renewedIds.none { edited.unit(it) != null }, "never an id in use, the moved PSTR's included")
        assertEquals(
            fresh.units.size,
            fresh.units
                .map { it.id }
                .toSet()
                .size,
        )
        assertEquals(fresh.units, Orbat.parse(fresh.format()).units)
    }

    @Test
    fun `another top unit renews every id, and another type keeps the path's`() {
        val platoon = company.startOver(Template.RIFLE_PLATOON.orbat, Random(3)).ok()
        assertEquals(listOf("1J", "JOR", "1R", "2R", "3R", "TJR"), platoon.units.map { it.designation })
        assertTrue(platoon.units.none { company.unit(it.id) != null }, "1J at the top is not 1K/1J")
        val engineers = company.startOver(Template.start(UnitType.ENGINEER, Echelon.COMPANY), Random(4))
        assertEquals(Edit.Ok(engineers.ok(), "k"), engineers, "1K is still 1K")
        assertEquals(
            UnitType.ENGINEER.symbol(Echelon.COMPANY),
            engineers
                .ok()
                .units
                .single()
                .symbol,
        )
    }

    @Test
    fun `a path two units share is never kept twice`() {
        val twins =
            Orbat.parse(
                """
                k|1K|${code(Echelon.COMPANY)}|
                a|1J|${code(Echelon.PLATOON)}|k
                b|1j|${code(Echelon.PLATOON)}|k
                c|2J|${code(Echelon.PLATOON)}|k
                """.trimIndent(),
            )
        val doubled =
            Orbat.parse(
                """
                t|1K|${code(Echelon.COMPANY)}|
                t1|1J|${code(Echelon.PLATOON)}|t
                t2|2J|${code(Echelon.PLATOON)}|t
                t3|2J|${code(Echelon.PLATOON)}|t
                """.trimIndent(),
            )
        val fresh = twins.startOver(doubled, Random(5)).ok()
        val ids = fresh.units.map { it.id }
        assertEquals(listOf("k", ids[1], "c", ids[3]), ids, "1J is ambiguous here; the second 2J gets its own")
        assertTrue(ids[1] !in setOf("a", "b") && ids[3] !in setOf("a", "b", "c"))
        assertEquals(4, ids.toSet().size)
    }

    @Test
    fun `an empty template is refused`() {
        assertEquals(refused(Edit.Reason.NO_SUCH_UNIT), company.startOver(Orbat.EMPTY))
        assertEquals(
            "1K",
            Orbat.EMPTY
                .startOver(Template.RIFLE_COMPANY.orbat)
                .ok()
                .root!!
                .designation,
            "from nothing",
        )
    }
}
