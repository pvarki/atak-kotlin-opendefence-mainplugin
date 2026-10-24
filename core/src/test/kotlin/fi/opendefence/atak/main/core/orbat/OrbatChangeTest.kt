package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.orbat.OrbatChange.Kind
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.UnitType
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrbatChangeTest {
    private val company = Orbat.FINNISH_RIFLE_COMPANY

    private fun Orbat.adding(parentId: String) = addFilled(parentId, proposal(parentId)!!, Random(1))

    @Test
    fun `the same list gives no change`() {
        assertTrue(company.diff(company).isEmpty())
        assertTrue(
            company
                .startOver(Template.RIFLE_COMPANY.orbat)
                .ok()
                .diff(company)
                .isEmpty(),
        )
        assertTrue(
            company
                .move("k-j1", "k")
                .ok()
                .diff(company)
                .isEmpty(),
        )
    }

    @Test
    fun `a unit added or removed comes with the count under it`() {
        val edit = company.adding("k")
        val id = (edit as Edit.Ok).id
        assertEquals(listOf(OrbatChange(Kind.ADDED, id, "5J", 5)), edit.orbat.diff(company))
        assertEquals(listOf(OrbatChange(Kind.REMOVED, "k-j4", "4J", 5)), company.remove("k-j4").diff(company))
        assertEquals(listOf(OrbatChange(Kind.REMOVED, "k-j4-r1", "1R/4J", 0)), company.remove("k-j4-r1").diff(company))
    }

    @Test
    fun `a unit moved, renamed, retyped or resized says what it was`() {
        assertEquals(
            listOf(OrbatChange(Kind.MOVED, "k-knto-pst", "PSTR/2J", 0, was = "PSTR/KNTOJ")),
            company.move("k-knto-pst", "k-j2").ok().diff(company),
        )
        assertEquals(listOf(OrbatChange(Kind.RENAMED, "k-j2", "6J", 5, was = "2J")), company.rename("k-j2", "6J").ok().diff(company))
        val recon = UnitType.RECONNAISSANCE.symbol(Echelon.SECTION)
        assertEquals(listOf(OrbatChange(Kind.RETYPED, "k-j1-r1", "1R/1J", 0)), company.retype("k-j1-r1", recon).ok().diff(company))
        assertEquals(listOf(OrbatChange(Kind.RESIZED, "k-j1", "1J", 5)), company.resize("k-j1", Echelon.COMPANY).ok().diff(company))
        val both = company.retype("k-j1-r1", UnitType.RECONNAISSANCE.symbol(Echelon.SQUAD)).ok().diff(company)
        assertEquals(listOf(Kind.RETYPED, Kind.RESIZED), both.map { it.kind }, "type and size, each a line")
        assertEquals(
            listOf(OrbatChange(Kind.MOVED, "k-j1-r1", "4R/2J", 0, "1R/1J"), OrbatChange(Kind.RENAMED, "k-j1-r1", "4R/2J", 0, "1R/1J")),
            company.move("k-j1-r1", "k-j2").ok().diff(company),
            "renumbered where it went",
        )
    }

    @Test
    fun `only what moved along or went with a unit counts under it`() {
        val added = company.adding("k").ok()
        val five = added.children("k").single { it.designation == "5J" }.id
        val attached = added.move("k-knto-pst", five).ok()
        assertEquals(
            listOf(OrbatChange(Kind.ADDED, five, "5J", 5), OrbatChange(Kind.MOVED, "k-knto-pst", "PSTR/5J", 0, "PSTR/KNTOJ")),
            attached.diff(company),
            "PSTR was not added",
        )
        val saved = company.move("k-j4-r1", "k-knto").ok().remove("k-j4")
        assertEquals(
            listOf(OrbatChange(Kind.REMOVED, "k-j4", "4J", 4), OrbatChange(Kind.MOVED, "k-j4-r1", "1R/KNTOJ", 0, "1R/4J")),
            saved.diff(company),
            "its 1R left first",
        )
    }

    @Test
    fun `changes come added, removed, moved, renamed, retyped, resized`() {
        val all =
            company
                .resize("k-j1", Echelon.COMPANY)
                .ok()
                .rename("k-j2", "6J")
                .ok()
                .retype("k-j3-r1", UnitType.ENGINEER.symbol(Echelon.SECTION))
                .ok()
                .move("k-knto-pst", "k-j2")
                .ok()
                .remove("k-j4")
                .adding("k")
                .ok()
        assertEquals(
            listOf(Kind.ADDED, Kind.REMOVED, Kind.MOVED, Kind.RENAMED, Kind.RETYPED, Kind.RESIZED),
            all.diff(company).map { it.kind },
        )
        val replaced = company.startOver(Template.RIFLE_PLATOON.orbat, Random(2)).ok()
        val changes = replaced.diff(company)
        assertEquals(listOf(Kind.ADDED, Kind.REMOVED), changes.map { it.kind })
        assertEquals(listOf("1J" to 5, "1K" to 45), changes.map { it.label to it.under })
    }

    @Test
    fun `units in another order are one change, and only with nothing else`() {
        assertEquals(0, company.changeCount(company))
        val reordered =
            company
                .move("k-j1", "k-knto")
                .ok()
                .move("k-j1", "k")
                .ok()
        assertTrue(reordered.diff(company).isEmpty(), "away and back: 1J is last now")
        assertEquals(1, reordered.changeCount(company), "a change a picker shows")
        assertEquals(1, reordered.rename("k-j2", "6J").ok().changeCount(company), "the rename counts, the order does not")
        assertEquals(
            2,
            company
                .rename("k-j2", "6J")
                .ok()
                .remove("k-j4")
                .changeCount(company),
        )
    }
}
