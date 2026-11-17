package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InboxUnseenTest : InboxFixture() {
    @Test
    fun `a live report the map walk did not see is removed, one it saw is kept`() {
        observe(enemy("gone"))
        observe(enemy("here", north = 600.0))
        val changes = inbox.removeUnseen(setOf("here"), now)
        assertEquals(mapOf("gone" to Change.REMOVED), changes)
        assertEquals(Standing.REMOVED, report("gone").standing)
        assertEquals(now, report("gone").goneAt)
        assertFalse(report("gone").unread)
        assertEquals(Standing.LIVE, report("here").standing)
        assertTrue(report("here").unread)
    }

    @Test
    fun `a report of my own that left the map is removed as well, silently`() {
        observe(enemy("mine", mine = true))
        observe(enemy("kept", mine = true))
        assertEquals(mapOf("mine" to Change.SILENT), inbox.removeUnseen(setOf("kept"), now))
        assertFalse(inbox.owns("mine"))
        assertTrue(inbox.owns("kept"))
    }

    @Test
    fun `a removed or turned row is kept whether seen or not, and a key the Inbox does not hold is nothing`() {
        observe(enemy("removed"))
        inbox.remove("removed", now)
        observe(enemy("turned"))
        observe(enemy("turned", identity = Identity.FRIEND))
        assertEquals(Standing.TURNED, report("turned").standing)
        assertEquals(emptyMap(), inbox.removeUnseen(emptySet(), now))
        assertEquals(emptyMap(), inbox.removeUnseen(setOf("removed", "turned", "unknown"), now))
        assertEquals(Standing.REMOVED, report("removed").standing)
        assertEquals(Standing.TURNED, report("turned").standing)
        assertEquals(emptyMap(), Inbox().removeUnseen(emptySet(), now), "an empty Inbox")
    }

    @Test
    fun `reports go before my own, each newest first, and a second walk finds nothing more`() {
        observe(enemy("old", north = 500.0))
        now += minute
        observe(enemy("mine", mine = true))
        observe(enemy("new", north = 600.0))
        assertEquals(listOf("new", "old", "mine"), inbox.removeUnseen(emptySet(), now).keys.toList())
        assertEquals(emptyMap(), inbox.removeUnseen(emptySet(), now))
    }
}
