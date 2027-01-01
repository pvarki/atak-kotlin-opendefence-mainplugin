package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.ok
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.random.Random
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
    ) = Arrival.card(from, current, myUnitId)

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
        assertEquals("n-r1", Arrival.myUnit(previous, setup(orbat(k = "n", top = "1k")), mine), "in any case, as Start over")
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
        assertEquals(Card.NewPublisher("KILO-6", "OMEGA"), card(setup(orbat(), publisher = "KILO-6")))
        assertEquals(Card.NewPublisher("KILO-6", "OMEGA"), card(setup(orbat(), publisher = "KILO-6"), myUnitId = null), "mine or not")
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
    fun `the phone that published keeps my unit by its draft's designation paths`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        val renamed = Draft(0, Setup.BUILT_IN).edit(Setup.BUILT_IN.copy(orbat = company.rename("k", "2K").ok()))
        val draft =
            renamed.edit(
                renamed.setup.copy(
                    orbat =
                        renamed.setup.orbat
                            .move("k-j1-r1", "k-j2")
                            .ok(),
                ),
            )
        val ids = draft.ownIds(Setup.BUILT_IN, null, Random(1))
        val first = draft.toPublish(Setup.BUILT_IN, null, 300, "OMEGA", "new12345", ids)!!
        val sent = draft.setup.orbat
        for (mine in listOf("k", "k-j1", "k-j1-r2", "k-knto-tj", "k-j1-r1")) {
            assertNull(Arrival.myUnit(Setup.BUILT_IN, first, mine), "$mine: no path is the same, and every id is new")
            val kept = first.orbat.unit(Arrival.myUnit(Setup.BUILT_IN, first, mine, draft.setup))
            assertEquals(sent.label(sent.unit(mine)!!), kept?.let(first.orbat::label), mine)
        }
        val second = first.copy(orbat = first.orbat.remove(ids.getValue("k-j1-r2")))
        assertNull(Arrival.myUnit(first, second, ids.getValue("k-j1-r2"), draft.setup), "a unit removed is gone")
    }

    @Test
    fun `the phone that published gets a card only when my unit is gone from its draft`() {
        val draft = setup(orbat(top = "2K"), publisher = null)
        assertNull(Arrival.card(previous, setup(orbat(k = "m", top = "2K"), publisher = "KILO-6"), mine, draft), "found")
        val removed = setup(orbat().remove(mine), publisher = null)
        assertEquals(Card.UnitGone("2R/1J"), Arrival.card(previous, setup(orbat().remove(mine)), mine, removed))
        assertEquals(Card.UnitGone("2R/1J"), card(setup(orbat(k = "m", top = "2K"))), "on any other phone")
    }

    @Test
    fun `the first list from another server always asks for my unit`() {
        val theirs = setup(orbat(), publisher = "KILO-6")
        assertEquals(Card.NewServer, Arrival.card(Setup.BUILT_IN, theirs, mine, newServer = true), "my unit's id is in it")
        assertEquals(Card.NewServer, Arrival.card(Setup.BUILT_IN, theirs, null, newServer = true), "no unit of mine")
        val draft = setup(orbat(), publisher = null)
        assertEquals(Card.NewServer, Arrival.card(Setup.BUILT_IN, theirs, mine, draft, newServer = true), "the phone that published")
        assertEquals(Card.Updated("2R/1J"), Arrival.card(Setup.BUILT_IN, theirs, mine), "the same list as a first setup ever")
    }

    @Test
    fun `the first list from another server clears my unit, found by id or by path`() {
        val sameIds = setup(orbat(), publisher = "KILO-6")
        assertNull(Arrival.myUnitAfter(previous, sameIds, mine, newServer = true), "my unit's id is in it")
        val samePath = setup(orbat(k = "n"), publisher = "KILO-6")
        assertNull(Arrival.myUnitAfter(previous, samePath, mine, newServer = true), "my unit's designation path is in it")
        assertNull(Arrival.myUnitAfter(previous, samePath, mine, previous, newServer = true), "the phone that published")
        assertNull(Arrival.myUnitAfter(previous, samePath, null, newServer = true), "no unit of mine")
    }

    @Test
    fun `from the same server my unit is the one found, else unchanged`() {
        assertEquals(mine, Arrival.myUnitAfter(previous, setup(orbat(squadsIn = "j2")), mine), "the same id")
        assertEquals("n-r1", Arrival.myUnitAfter(previous, setup(orbat(k = "n")), mine), "by designation path")
        assertEquals(mine, Arrival.myUnitAfter(previous, setup(orbat().remove(mine)), mine), "gone: the card asks")
        assertNull(Arrival.myUnitAfter(previous, previous, null), "no unit of mine")
    }
}
