package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InboxTest {
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc
    private val hostile = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100").sidc
    private val orbat = Orbat.parse("k|1K|$company|")

    private fun setup(
        version: Long,
        published: Long = 100,
        publisher: String = "OMEGA",
        setupId: String = "ab12cd34",
        label: String = "Jalka",
    ) = Setup(
        orbat,
        mapOf(Identity.HOSTILE to Palette.parse("$hostile|$label", Identity.HOSTILE, Palette(emptyList()))),
        SetupMeta(version, published, publisher, setupId),
    )

    private val five = setup(5)
    private val legacy = mapOf("odmain_orbat" to orbat.format(), "odmain_palette_enemy" to "$hostile|Jalka")
    private val unversioned = Setup.legacy(legacy)!!

    private fun decide(
        received: Setup,
        accepted: Setup?,
    ) = Inbox.decide(received.toPrefs(), accepted)

    private fun keep(reason: KeepReason) = Decision.KeepOld(reason)

    @Test
    fun `an inbox without an ODMain list is ignored`() {
        listOf(null, five, unversioned).forEach { accepted ->
            assertEquals(Decision.Ignore(IgnoreReason.NOTHING), Inbox.decide(emptyMap(), accepted))
            assertEquals(Decision.Ignore(IgnoreReason.NOTHING), Inbox.decide(mapOf("odmain_local_dim" to "50"), accepted))
        }
    }

    @Test
    fun `a list without a meta line is taken only as the first`() {
        val first = Inbox.decide(legacy, null)
        assertEquals(Decision.Accept(unversioned), first)
        assertNull((first as Decision.Accept).setup.meta)
        val favouritesOnly = Inbox.decide(legacy - "odmain_orbat", null) as Decision.Accept
        assertEquals(Orbat.FINNISH_RIFLE_COMPANY.units, favouritesOnly.setup.orbat.units, "the built-in ORBAT")
        assertEquals(keep(KeepReason.UNREADABLE), Inbox.decide(legacy + ("odmain_orbat" to "x|y"), null))
        listOf(five, unversioned).forEach {
            assertEquals(Decision.Ignore(IgnoreReason.NO_META_AFTER_FIRST), Inbox.decide(legacy, it))
        }
    }

    @Test
    fun `a list that is not whole waits, and one that cannot be read is kept out`() {
        val six = setup(6, label = "Jalka6").toPrefs()
        assertEquals(keep(KeepReason.INCOMPLETE), Inbox.decide(six - "odmain_palette_friendly", five), "a key not there yet")
        assertEquals(
            keep(KeepReason.INCOMPLETE),
            Inbox.decide(six + ("odmain_palette_enemy" to five.toPrefs().getValue("odmain_palette_enemy")), five),
            "a key still from the old list",
        )
        assertEquals(keep(KeepReason.UNREADABLE), Inbox.decide(six + (Setup.KEY to "1|6|x"), five), "a bad meta line")
        assertEquals(keep(KeepReason.UNREADABLE), Inbox.decide(six + (Setup.KEY to "1|6|x") - "odmain_orbat", five), "meta first")
        assertEquals(keep(KeepReason.UNREADABLE), Inbox.decide(six + ("odmain_orbat" to "x|y"), five), "a skipped line")
        assertEquals(Decision.Accept(setup(6, label = "Jalka6")), Inbox.decide(six, five))
    }

    @Test
    fun `a phone's first list may carry any version`() {
        assertEquals(Decision.Accept(setup(0)), decide(setup(0), null))
        val far = setup(999_999_999_999_999_999)
        assertEquals(Decision.Accept(far), decide(far, null))
    }

    @Test
    fun `a newer version wins, within a thousand of the accepted one`() {
        assertEquals(keep(KeepReason.OLDER), decide(setup(4), five))
        assertEquals(keep(KeepReason.SAME), decide(five, five))
        assertEquals(keep(KeepReason.SAME), decide(setup(5), five), "sent again")
        assertEquals(Decision.Accept(setup(6)), decide(setup(6), five))
        assertEquals(Decision.Accept(setup(1005)), decide(setup(1005), five))
        assertEquals(keep(KeepReason.TOO_FAR_AHEAD), decide(setup(1006), five))
    }

    @Test
    fun `after a list without a meta line, versions count from 0`() {
        assertEquals(Decision.Accept(setup(0)), decide(setup(0), unversioned))
        assertEquals(Decision.Accept(setup(1000)), decide(setup(1000), unversioned))
        assertEquals(keep(KeepReason.TOO_FAR_AHEAD), decide(setup(1001), unversioned))
    }

    @Test
    fun `a tie ends on the same list on every phone`() {
        val rivals =
            listOf(
                setup(5, published = 101) to "the later publish",
                setup(5, publisher = "PAPA") to "the publisher",
                setup(5, setupId = "zz12cd34") to "the setup id",
                setup(5, label = "Jalka2") to "the checksum",
            )
        rivals.forEach { (rival, why) ->
            val ways = listOf(decide(rival, five), decide(five, rival))
            assertTrue(ways.count { it is Decision.Accept } == 1 && keep(KeepReason.OLDER) in ways, "$why: $ways")
        }
        assertEquals(Decision.Accept(setup(5, published = 101)), decide(setup(5, published = 101), five), "later wins")
        assertEquals(keep(KeepReason.OLDER), decide(setup(5, published = 99), five))
    }
}
