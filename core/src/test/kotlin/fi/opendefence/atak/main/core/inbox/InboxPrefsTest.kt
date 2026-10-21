package fi.opendefence.atak.main.core.inbox

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InboxPrefsTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    @Test
    fun `the radius is 1 to 50 km, written exactly, anything else 1 km`() {
        assertEquals(10_000, InboxPrefs.radius("10000"))
        assertEquals(2_000, InboxPrefs.radius(" 2000 "))
        assertEquals(1_001, InboxPrefs.radius("1001"))
        assertEquals(50_000, InboxPrefs.radius("50000"))
        listOf(null, "", "999", "50001", "02000", "+2000", "2000.0", "2 km", "-5000", "99999999999", "٢٠٠٠").forEach {
            assertEquals(1_000, InboxPrefs.radius(it), "$it")
        }
    }

    @Test
    fun `a typed radius is 1 to 50 km, to the metre`() {
        assertEquals(2_500, InboxPrefs.typed("2.5"))
        assertEquals(2_500, InboxPrefs.typed(" 2,5 "))
        assertEquals(1_000, InboxPrefs.typed("1"))
        assertEquals(50_000, InboxPrefs.typed("50"))
        assertEquals(1_234, InboxPrefs.typed("1.234"))
        listOf("", "0.999", "0.5", "50.001", "0", "100", ".5", "2.", "1.2345", "2.5 km", "-1", "1e1", "NaN", "2.5.1", "٢").forEach {
            assertNull(InboxPrefs.typed(it), it)
        }
    }

    @Test
    fun `the radius reads in kilometres, as typed reads it back`() {
        val fi = Locale.forLanguageTag("fi")
        assertEquals("1 km", InboxPrefs.told(1_000, fi))
        assertEquals("2.5 km", InboxPrefs.told(2_500, Locale.ENGLISH))
        assertEquals("2,5 km", InboxPrefs.told(2_500, fi))
        assertEquals("1.234 km", InboxPrefs.told(1_234, Locale.ENGLISH))
        listOf(1_000, 1_234, 2_500, 10_000, 50_000).forEach {
            assertEquals(it, InboxPrefs.typed(InboxPrefs.km(it, Locale.ROOT)), "$it")
            assertEquals(it, InboxPrefs.typed(InboxPrefs.km(it, fi)), "$it")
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
