package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a fire request's or an answer's point lapses, and which uids are carriers, `contract/README.md`. */
class CarriersTest {
    private val t = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private val request = 120 * minute
    private val answer = 24 * hour

    private fun seconds(ms: Long): String = (ms / 1_000L).toString()

    @Test
    fun `a request lapses 120 minutes after its CoT time`() {
        assertFalse(Carriers.lapsed("req", null, t.toString(), asked = null, now = t + request - 1))
        assertTrue(Carriers.lapsed("req", null, t.toString(), asked = null, now = t + request))
    }

    @Test
    fun `an answer lapses 24 hours after its CoT time`() {
        assertFalse(Carriers.lapsed(null, "ans", t.toString(), asked = null, now = t + answer - 1))
        assertTrue(Carriers.lapsed(null, "ans", t.toString(), asked = null, now = t + answer))
    }

    @Test
    fun `an item with both kinds follows the request's rule`() {
        assertTrue(Carriers.lapsed("req", "ans", t.toString(), asked = null, now = t + request))
    }

    @Test
    fun `any other item never lapses`() {
        assertFalse(Carriers.lapsed(null, null, t.toString(), asked = null, now = t + 10 * answer))
    }

    @Test
    fun `no readable time never lapses`() {
        listOf(null, "", "x", "1e3", "12.5").forEach { sent ->
            assertFalse(Carriers.lapsed("req", null, sent, asked = null, now = t), "sent $sent")
        }
    }

    @Test
    fun `a time ahead of now never lapses`() {
        assertFalse(Carriers.lapsed("req", null, (t + minute).toString(), asked = null, now = t))
    }

    @Test
    fun `the smallest time does not overflow into a lapse`() {
        assertFalse(Carriers.lapsed("req", null, Long.MIN_VALUE.toString(), asked = null, now = t))
    }

    @Test
    fun `a request asked three hours ago lapses though its copy is a minute old`() {
        assertTrue(Carriers.lapsed("req", null, (t - minute).toString(), seconds(t - 3 * hour), t))
    }

    @Test
    fun `a request asked ten minutes ago stays though its copy is three hours old`() {
        assertFalse(Carriers.lapsed("req", null, (t - 3 * hour).toString(), seconds(t - 10 * minute), t))
    }

    @Test
    fun `an unreadable asked time falls back to the CoT time`() {
        listOf("x", "", "-5", "1000000000000").forEach { asked ->
            assertTrue(Carriers.lapsed("req", null, (t - 3 * hour).toString(), asked, t), "old sent, asked $asked")
            assertFalse(Carriers.lapsed("req", null, (t - minute).toString(), asked, t), "new sent, asked $asked")
        }
    }

    @Test
    fun `a request asked an hour ahead of now never lapses`() {
        assertFalse(Carriers.lapsed("req", null, (t - 3 * hour).toString(), seconds(t + hour), t))
    }

    @Test
    fun `an answer never reads the asked time`() {
        assertFalse(Carriers.lapsed(null, "ans", (t - minute).toString(), seconds(t - 3 * hour), t))
    }

    @Test
    fun `carriers and hidden cards are known by their uid`() {
        val hex = "0f8e4c2a9b7d41e6a3c5d8f01b2e7a94" // pragma: allowlist secret
        listOf(
            FireRequest.uid("r7f3c2"),
            FireAnswer.uid("r7f3c2", "ANDROID-1"),
            "uavops.quo.$hex",
            "uavops.asg.$hex",
            "uavops.dec.$hex",
        ).forEach { assertTrue(Carriers.isCarrierUid(it), it) }
    }

    @Test
    fun `marks and other items are not`() {
        val hex = "0f8e4c2a-9b7d-41e6-a3c5-d8f01b2e7a94" // pragma: allowlist secret
        listOf(
            "odmain-$hex",
            "odmain-unit-1K",
            "uavops.cor.$hex",
            "uavops.abc123",
            "ODMAIN-REQ-1",
            "xodmain-req-1",
            "",
        ).forEach { assertFalse(Carriers.isCarrierUid(it), it) }
    }
}
