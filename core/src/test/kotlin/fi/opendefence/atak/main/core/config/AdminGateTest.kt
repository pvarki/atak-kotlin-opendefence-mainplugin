package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdminGateTest {
    @Test
    fun `TAK's reply reads as an answer`() {
        assertEquals(AdminAnswer.ADMIN, AdminAnswer.of(200, "true"))
        assertEquals(AdminAnswer.ADMIN, AdminAnswer.of(200, " true\n"))
        assertEquals(AdminAnswer.NOT_ADMIN, AdminAnswer.of(200, "false"))
        assertEquals(AdminAnswer.NOT_ADMIN, AdminAnswer.of(403, null), "ROLE_ADMIN only")
        assertEquals(AdminAnswer.NOT_ADMIN, AdminAnswer.of(401, "x"))
        listOf(0 to null, 200 to null, 200 to "", 200 to "TRUE1", 200 to "<html>", 500 to "true", 302 to "true").forEach { (status, body) ->
            assertEquals(AdminAnswer.UNKNOWN, AdminAnswer.of(status, body), "$status $body")
        }
    }

    @Test
    fun `a yes holds for a week without an answer, a no ends it at once`() {
        val day = 24 * 60 * 60 * 1000L
        val yes = AdminGate().answered(AdminAnswer.ADMIN, 1_000)
        assertTrue(yes.isAdmin(1_000))
        assertTrue(yes.answered(AdminAnswer.UNKNOWN, 3 * day).isAdmin(3 * day))
        assertTrue(yes.isAdmin(1_000 + 7 * day - 1))
        assertFalse(yes.isAdmin(1_000 + 7 * day), "a week without an answer")
        assertFalse(yes.answered(AdminAnswer.NOT_ADMIN, 2_000).isAdmin(2_000), "demoted")
        assertFalse(AdminGate().isAdmin(1_000), "a fresh install shows nothing")
        assertFalse(AdminGate().answered(AdminAnswer.UNKNOWN, 1_000).isAdmin(1_000))
        assertFalse(yes.isAdmin(999), "a yes from the future")
    }

    @Test
    fun `the state goes out and comes back, and garbage is no yes`() {
        val gate = AdminGate(1_700_000_000_000)
        assertEquals(gate, AdminGate.parse(gate.format()))
        assertEquals(AdminGate(), AdminGate.parse(AdminGate().format()))
        listOf(null, "", "x", "-5", "0", "1.5", "9".repeat(40), "1700000000000\n2").forEach {
            assertEquals(AdminGate(), AdminGate.parse(it), it.toString())
        }
    }
}
