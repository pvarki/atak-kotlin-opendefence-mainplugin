package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.ok
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ArrivalTest {
    private fun code(echelon: Echelon) = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", echelon).sidc

    // A company, its platoons 1J and 2J, and squads 1R and 2R in 1J; [k] names the ids, [top] the company.
    private fun orbat(
        k: String = "k",
        top: String = "1K",
        squads: String = "1R,2R",
        squadsIn: String = "j1",
    ): Orbat =
        Orbat.parse(
            (
                listOf(
                    "$k|$top|${code(Echelon.COMPANY)}|",
                    "$k-j1|1J|${code(Echelon.PLATOON)}|$k",
                    "$k-j2|2J|${code(Echelon.PLATOON)}|$k",
                ) +
                    squads.split(',').mapIndexed { i, r -> "$k-r$i|$r|${code(Echelon.SECTION)}|$k-$squadsIn" }
            ).joinToString("\n"),
        )

    private fun setup(
        orbat: Orbat,
        publisher: String? = "OMEGA",
    ) = Setup(orbat, emptyMap(), publisher?.let { SetupMeta(5, 100, it, "ab12cd34") })

    private val previous = setup(orbat())
    private val mine = "k-r1" // 2R/1J

    private fun card(
        current: Setup,
        myUnitId: String? = mine,
        from: Setup = previous,
    ) = Arrival.card(from, current, myUnitId, ownPublish = false)

    @Test
    fun `my unit keeps its id when renamed or moved, and the card shows its new label`() {
        val renamed = setup(orbat().rename(mine, "4R").ok())
        assertEquals(Card.Updated("4R/1J"), card(renamed))
        val moved = setup(orbat(squadsIn = "j2"))
        assertEquals(mine, Arrival.myUnit(previous, moved, mine))
        assertEquals(Card.Updated("2R/2J"), card(moved))
    }

    @Test
    fun `a gone id is re-matched by its designation path`() {
        val rekeyed = setup(orbat(k = "n"))
        assertEquals("n-r1", Arrival.myUnit(previous, rekeyed, mine))
        assertEquals(Card.Updated("2R/1J"), card(rekeyed))
    }

    @Test
    fun `my unit is gone when neither its id nor one unit with its path is left`() {
        val removed = setup(orbat().remove(mine))
        assertNull(Arrival.myUnit(previous, removed, mine))
        assertEquals(Card.UnitGone("2R/1J"), card(removed))
        assertEquals(Card.UnitGone("2R/1J"), card(setup(orbat(k = "n", squads = "1R,2R,2R"))), "two units with the path")
        assertEquals(Card.UnitGone("2R/1J"), card(setup(orbat(k = "n", top = "2K"))), "another company's 2R/1J")
        assertEquals(Card.UnitGone("2R/1J"), card(setup(orbat().remove(mine), publisher = "KILO-6")), "before a new publisher")
    }

    @Test
    fun `without a unit of mine the card has no label`() {
        assertEquals(Card.Updated(null), card(setup(orbat(k = "n")), myUnitId = null))
        assertNull(Arrival.myUnit(previous, previous, null))
        assertEquals(Card.Updated(null), card(setup(orbat(k = "n")), myUnitId = "nobody"), "a stale id")
        assertEquals(Card.Updated("1R/1J"), card(setup(orbat(k = "n")), myUnitId = "n-r0"), "an id only the new list has")
    }

    @Test
    fun `the card names a new publisher`() {
        assertEquals(Card.NewPublisher("2R/1J", "OMEGA"), card(setup(orbat(), publisher = "KILO-6")))
        assertEquals(Card.Updated("2R/1J"), card(setup(orbat(), publisher = "KILO-6"), from = setup(orbat(), null)), "none before")
        assertEquals(Card.Updated("2R/1J"), card(setup(orbat(), publisher = null)), "none now")
    }

    @Test
    fun `the first list replaces the built-in one`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        val squad = company.units.first { company.label(it) == "2R/1J" }.id
        val current = setup(Orbat.parse(company.format().replace("\n$squad|", "\nu-x|")))
        assertEquals("u-x", Arrival.myUnit(Setup.BUILT_IN, current, squad))
        assertEquals(Card.Updated("2R/1J"), card(current, myUnitId = squad, from = Setup.BUILT_IN), "re-matched")
    }

    @Test
    fun `the phone that published gets no card`() = assertNull(Arrival.card(previous, setup(orbat().remove(mine)), mine, ownPublish = true))
}
