package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ServerBindingTest {
    private val alpha = "alpha.example:8443:ssl"
    private val bravo = "bravo.example:8443:ssl"
    private val charlie = "charlie.example:8443:ssl"

    private fun ssl(connectString: String) = ConnectedServer(connectString, connectString.substringBefore(':'))

    private fun look(
        vararg connected: ConnectedServer,
        bound: String? = null,
        waiting: String? = null,
    ) = ServerBinding.look(connected.toList(), bound, waiting)

    @Test
    fun `the first server connected over ssl is bound and called`() {
        val step = look(ssl(alpha))
        assertEquals(ServerTarget(alpha, "alpha.example"), step.target)
        assertTrue(step.bind, "bound and saved")
        assertNull(step.waiting)
        assertFalse(step.logWaiting)
    }

    @Test
    fun `the bound server is called again and binds nothing`() {
        val step = look(ssl(alpha), bound = alpha)
        assertEquals(ServerTarget(alpha, "alpha.example"), step.target)
        assertFalse(step.bind)
        assertNull(step.waiting)
        assertFalse(step.logWaiting)
    }

    @Test
    fun `the bound server connected again clears a server that was waiting`() {
        assertNull(look(ssl(alpha), bound = alpha, waiting = bravo).waiting)
    }

    @Test
    fun `another server waits for the user's word, gets no call and is logged once`() {
        val first = look(ssl(bravo), bound = alpha)
        assertNull(first.target, "a server a preference import swapped in")
        assertFalse(first.bind)
        assertEquals(bravo, first.waiting)
        assertTrue(first.logWaiting)
        val again = look(ssl(bravo), bound = alpha, waiting = first.waiting)
        assertNull(again.target)
        assertEquals(bravo, again.waiting)
        assertFalse(again.logWaiting, "once per server that starts waiting")
        val other = look(ssl(charlie), bound = alpha, waiting = bravo)
        assertNull(other.target)
        assertEquals(charlie, other.waiting, "the new one waits instead")
        assertTrue(other.logWaiting)
    }

    @Test
    fun `several connected servers give no call and no waiting one`() {
        val step = look(ssl(alpha), ssl(bravo), bound = alpha, waiting = charlie)
        assertNull(step.target)
        assertNull(step.waiting)
        assertFalse(step.bind)
        assertFalse(step.logWaiting)
        assertNull(look(ssl(alpha), ssl(bravo)).target, "none bound yet either")
        assertFalse(look(ssl(alpha), ssl(bravo)).bind)
    }

    @Test
    fun `no server connected gives no call and no waiting one`() {
        val step = look(bound = alpha, waiting = bravo)
        assertNull(step.target)
        assertNull(step.waiting)
        assertFalse(step.bind)
    }

    @Test
    fun `a server not over ssl, or one that does not parse, gives no call`() {
        val plain = ConnectedServer("alpha.example:8087:tcp", null)
        listOf(
            look(plain),
            look(plain, bound = alpha, waiting = bravo),
            look(ConnectedServer(null, null)),
            look(ConnectedServer(alpha, null)),
        ).forEach {
            assertNull(it.target)
            assertNull(it.waiting)
            assertFalse(it.bind)
            assertFalse(it.logWaiting)
        }
        assertNull(look(ConnectedServer(null, "alpha.example")).target, "a host without a connect string")
        assertFalse(look(plain, ssl(alpha)).bind, "the plain one still counts as connected")
    }

    @Test
    fun `the user's word binds the server that still waits, and only that one`() {
        val yes = ServerBinding.rebind(bravo, bravo)
        assertTrue(yes.bind)
        assertNull(yes.waiting)
        assertNull(yes.target)
        assertFalse(yes.logWaiting)
        val replaced = ServerBinding.rebind(bravo, charlie)
        assertFalse(replaced.bind, "another server took its place since the menu showed it")
        assertEquals(charlie, replaced.waiting, "and it waits for its own word")
        val nobody = ServerBinding.rebind(bravo, null)
        assertFalse(nobody.bind)
        assertNull(nobody.waiting)
    }

    @Test
    fun `a stored binding is the trimmed text, and none unless it parses to an ssl host`() {
        val parse = { text: String -> if (text.endsWith(":ssl")) text.substringBefore(':') else null }
        assertEquals(alpha, ServerBinding.stored(alpha, parse))
        assertEquals(alpha, ServerBinding.stored(" $alpha\n", parse))
        assertNull(ServerBinding.stored("alpha.example:8087:tcp", parse), "not ssl")
        assertNull(ServerBinding.stored("garbage", parse))
        assertNull(ServerBinding.stored("", parse))
        assertNull(ServerBinding.stored(" \n", parse))
        assertNull(ServerBinding.stored(null, parse), "no file")
    }

    @Test
    fun `only the setup taken from the bound server is in use`() {
        val taken = Setup.BUILT_IN.copy(meta = SetupMeta(3, 1_792_245_720, "OMEGA", "ab12cd34"))
        assertSame(taken, ServerBinding.setupInUse(alpha to taken, alpha), "and again once bound back to it")
        assertSame(Setup.BUILT_IN, ServerBinding.setupInUse(alpha to taken, bravo), "bound to another server")
        assertSame(Setup.BUILT_IN, ServerBinding.setupInUse(alpha to taken, null), "nothing bound")
        assertSame(Setup.BUILT_IN, ServerBinding.setupInUse(null, alpha), "nothing taken yet")
        assertSame(Setup.BUILT_IN, ServerBinding.setupInUse(null, null))
    }

    @Test
    fun `bound to another server, My unit is none until its setup arrives, and back on the old one it returns`() {
        val published = Setup.BUILT_IN.copy(meta = SetupMeta(3, 1_792_245_720, "OMEGA", "ab12cd34"))
        assertNull(ServerBinding.setupInUse(alpha to published, bravo).myUnitId("k-j1"))
        assertEquals("k-j1", ServerBinding.setupInUse(alpha to published, alpha).myUnitId("k-j1"))
    }

    @Test
    fun `a setup is the first after another server's only when the one kept came from another`() {
        val taken = Setup.BUILT_IN.copy(meta = SetupMeta(3, 1_792_245_720, "OMEGA", "ab12cd34"))
        assertTrue(ServerBinding.fromAnotherServer(alpha to taken, bravo))
        assertFalse(ServerBinding.fromAnotherServer(alpha to taken, alpha), "the same server")
        assertFalse(ServerBinding.fromAnotherServer(null, bravo), "the phone's first setup")
    }
}
