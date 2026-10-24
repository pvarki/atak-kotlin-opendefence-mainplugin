package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals

class SetupInboxTest {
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
            assertEquals(keep(KeepReason.UNREADABLE), SetupInbox.decide(unversioned, accepted))
        }
    }

    @Test
    fun `a phone's first setup may carry any version`() {
        assertEquals(Decision.Accept(setup(0)), SetupInbox.decide(setup(0), null))
        val far = setup(999_999_999_999_999_999)
        assertEquals(Decision.Accept(far), SetupInbox.decide(far, null))
    }

    @Test
    fun `a newer version wins, within a thousand of the accepted one`() {
        assertEquals(keep(KeepReason.OLDER), SetupInbox.decide(setup(4), five))
        assertEquals(keep(KeepReason.SAME), SetupInbox.decide(five, five))
        assertEquals(keep(KeepReason.SAME), SetupInbox.decide(setup(5), five), "sent again")
        assertEquals(Decision.Accept(setup(6)), SetupInbox.decide(setup(6), five))
        assertEquals(Decision.Accept(setup(1005)), SetupInbox.decide(setup(1005), five))
        assertEquals(keep(KeepReason.TOO_FAR_AHEAD), SetupInbox.decide(setup(1006), five))
    }

    @Test
    fun `after a setup without a meta line, versions count from 0`() {
        assertEquals(Decision.Accept(setup(0)), SetupInbox.decide(setup(0), unversioned))
        assertEquals(Decision.Accept(setup(1000)), SetupInbox.decide(setup(1000), unversioned))
        assertEquals(keep(KeepReason.TOO_FAR_AHEAD), SetupInbox.decide(setup(1001), unversioned))
    }

    @Test
    fun `for one version, the setup the server holds now wins`() {
        listOf(setup(5, published = 101), setup(5, published = 99), setup(5, publisher = "PAPA"), setup(5, label = "Jalka2"))
            .forEach { rival ->
                assertEquals(Decision.Accept(rival), SetupInbox.decide(rival, five))
                assertEquals(Decision.Accept(five), SetupInbox.decide(five, rival))
            }
    }

    @Test
    fun `two admins who publish at once leave every phone on the copy the server keeps`() {
        val a = setup(6, published = 100, publisher = "ALFA")
        val b = setup(6, published = 90, publisher = "BRAVO") // tapped first, or a clock behind
        // P takes A's copy before B's cleanup deletes it; Q only ever sees B's.
        val p = (SetupInbox.decide(a, five) as Decision.Accept).setup
        val q = (SetupInbox.decide(b, five) as Decision.Accept).setup
        assertEquals(Decision.Accept(b), SetupInbox.decide(b, p), "P follows the server")
        assertEquals(keep(KeepReason.SAME), SetupInbox.decide(b, q))
        // While both copies are on the server, every phone's download picks the same one.
        assertEquals(a, listOf(b, a).maxWith(SetupInbox.ORDER))
    }

    @Test
    fun `the order puts the setup every phone takes first`() {
        val all = listOf(setup(4), setup(5, published = 101), five, unversioned, setup(5, publisher = "PAPA"))
        assertEquals(setup(5, published = 101), all.maxWith(SetupInbox.ORDER))
        assertEquals(unversioned, all.minWith(SetupInbox.ORDER), "no meta line is the oldest")
        assertEquals(listOf(unversioned, setup(4), five, setup(5, publisher = "PAPA")), all.sortedWith(SetupInbox.ORDER).take(4))
    }
}
