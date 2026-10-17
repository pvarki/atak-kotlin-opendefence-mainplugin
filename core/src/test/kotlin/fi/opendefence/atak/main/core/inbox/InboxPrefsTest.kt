package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InboxPrefsTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    @Test
    fun `the radius is 1, 2 or 5 km, anything else 2 km`() {
        assertEquals(1_000, InboxPrefs.radius("1000"))
        assertEquals(5_000, InboxPrefs.radius(" 5000 "))
        listOf(null, "", "3000", "01000", "+1000", "1000.0", "2 km", "-5000", "99999999999").forEach {
            assertEquals(2_000, InboxPrefs.radius(it), "$it")
        }
    }

    @Test
    fun `no buzz ends within 8 hours or not at all`() {
        assertEquals(now + 4 * hour, InboxPrefs.quietUntil("${now + 4 * hour}", now))
        assertEquals(now + 8 * hour, InboxPrefs.quietUntil("${now + 8 * hour}", now))
        listOf(null, "", "${now + 8 * hour + 1}", "$now", "${now - 1}", "-1", "1e12", "${Long.MAX_VALUE}", "x").forEach {
            assertNull(InboxPrefs.quietUntil(it, now), "$it")
        }
    }

    @Test
    fun `no buzz is 1, 4 or 8 hours`() {
        assertEquals(now + hour, InboxPrefs.quietFor(1, now))
        assertEquals(now + 8 * hour, InboxPrefs.quietFor(8, now))
        assertFailsWith<IllegalArgumentException> { InboxPrefs.quietFor(2, now) }
        assertEquals(4, InboxPrefs.quietLast("4"))
        listOf(null, "2", "", "four").forEach { assertNull(InboxPrefs.quietLast(it)) }
    }
}
