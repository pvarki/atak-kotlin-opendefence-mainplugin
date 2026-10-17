package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals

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
    private val unversioned = Setup(orbat, emptyMap(), null)

    private fun keep(reason: KeepReason) = Decision.KeepOld(reason)

    @Test
    fun `a setup without a meta line is never taken`() {
        listOf(null, five, unversioned).forEach { accepted ->
            assertEquals(keep(KeepReason.UNREADABLE), Inbox.decide(unversioned, accepted))
        }
    }

    @Test
    fun `a phone's first setup may carry any version`() {
        assertEquals(Decision.Accept(setup(0)), Inbox.decide(setup(0), null))
        val far = setup(999_999_999_999_999_999)
        assertEquals(Decision.Accept(far), Inbox.decide(far, null))
    }

    @Test
    fun `a newer version wins, within a thousand of the accepted one`() {
        assertEquals(keep(KeepReason.OLDER), Inbox.decide(setup(4), five))
        assertEquals(keep(KeepReason.SAME), Inbox.decide(five, five))
        assertEquals(keep(KeepReason.SAME), Inbox.decide(setup(5), five), "sent again")
        assertEquals(Decision.Accept(setup(6)), Inbox.decide(setup(6), five))
        assertEquals(Decision.Accept(setup(1005)), Inbox.decide(setup(1005), five))
        assertEquals(keep(KeepReason.TOO_FAR_AHEAD), Inbox.decide(setup(1006), five))
    }

    @Test
    fun `after a setup without a meta line, versions count from 0`() {
        assertEquals(Decision.Accept(setup(0)), Inbox.decide(setup(0), unversioned))
        assertEquals(Decision.Accept(setup(1000)), Inbox.decide(setup(1000), unversioned))
        assertEquals(keep(KeepReason.TOO_FAR_AHEAD), Inbox.decide(setup(1001), unversioned))
    }

    @Test
    fun `for one version, the setup the server holds now wins`() {
        listOf(setup(5, published = 101), setup(5, published = 99), setup(5, publisher = "PAPA"), setup(5, label = "Jalka2"))
            .forEach { rival ->
                assertEquals(Decision.Accept(rival), Inbox.decide(rival, five))
                assertEquals(Decision.Accept(five), Inbox.decide(five, rival))
            }
    }

    @Test
    fun `two admins who publish at once leave every phone on the copy the server keeps`() {
        val a = setup(6, published = 100, publisher = "ALFA")
        val b = setup(6, published = 90, publisher = "BRAVO") // tapped first, or a clock behind
        // P takes A's copy before B's cleanup deletes it; Q only ever sees B's.
        val p = (Inbox.decide(a, five) as Decision.Accept).setup
        val q = (Inbox.decide(b, five) as Decision.Accept).setup
        assertEquals(Decision.Accept(b), Inbox.decide(b, p), "P follows the server")
        assertEquals(keep(KeepReason.SAME), Inbox.decide(b, q))
        // While both copies are on the server, every phone's download picks the same one.
        assertEquals(a, listOf(b, a).maxWith(Inbox.ORDER))
    }

    @Test
    fun `the order puts the setup every phone takes first`() {
        val all = listOf(setup(4), setup(5, published = 101), five, unversioned, setup(5, publisher = "PAPA"))
        assertEquals(setup(5, published = 101), all.maxWith(Inbox.ORDER))
        assertEquals(unversioned, all.minWith(Inbox.ORDER), "no meta line is the oldest")
        assertEquals(listOf(unversioned, setup(4), five, setup(5, publisher = "PAPA")), all.sortedWith(Inbox.ORDER).take(4))
    }
}
