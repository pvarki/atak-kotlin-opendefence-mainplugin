package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a fire request's or an answer's point lapses, `contract/README.md`, Request fires and The answer. */
class CarriersTest {
    private val t = 1_800_000_000_000L
    private val request = 120 * 60_000L
    private val answer = 24 * 3_600_000L

    @Test
    fun `a request lapses 120 minutes after its CoT time`() {
        assertFalse(Carriers.lapsed("req", null, t.toString(), t + request - 1))
        assertTrue(Carriers.lapsed("req", null, t.toString(), t + request))
    }

    @Test
    fun `an answer lapses 24 hours after its CoT time`() {
        assertFalse(Carriers.lapsed(null, "ans", t.toString(), t + answer - 1))
        assertTrue(Carriers.lapsed(null, "ans", t.toString(), t + answer))
    }

    @Test
    fun `an item with both kinds follows the request's rule`() {
        assertTrue(Carriers.lapsed("req", "ans", t.toString(), t + request))
    }

    @Test
    fun `any other item never lapses`() {
        assertFalse(Carriers.lapsed(null, null, t.toString(), t + 10 * answer))
    }

    @Test
    fun `no readable time never lapses`() {
        listOf(null, "", "x", "1e3", "12.5").forEach { sent ->
            assertFalse(Carriers.lapsed("req", null, sent, t), "sent $sent")
        }
    }

    @Test
    fun `a time ahead of now never lapses`() {
        assertFalse(Carriers.lapsed("req", null, (t + 60_000).toString(), t))
    }

    @Test
    fun `the smallest time does not overflow into a lapse`() {
        assertFalse(Carriers.lapsed("req", null, Long.MIN_VALUE.toString(), t))
    }
}
