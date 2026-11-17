package fi.opendefence.atak.main.core.handoff

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val KEY = "6b".repeat(16)
private val NONCE = "5a".repeat(16)

class RatesTest {
    private var now = 1_000L
    private val registry = SettingsRegistry(NONCE) { now }

    private fun provider(n: Int) = "fi.example.atak.p$n"

    private fun offer(provider: String) =
        SettingOffer(provider, "quotas", "Quotas", listOf(FiresOption("off", "Off"), FiresOption("on", "On")), first = 0, key = KEY)

    @Test
    fun `a 17th provider's first offer in a minute is dropped and leaves nothing, then is heard a minute on`() {
        val first = (1..16).map { registry.offer(offer(provider(it)), NONCE) }
        assertEquals(
            List(8) { Verdict.TAKEN } + List(8) { Verdict.FULL },
            first,
            "16 providers are heard, the registry's own cap is its answer",
        )
        assertEquals(Verdict.DROPPED, registry.offer(offer(provider(17)), NONCE), "no window left for a 17th")
        assertEquals(8, registry.offers.size, "and it left no setting behind")
        assertEquals(Verdict.DROPPED, registry.offer(offer(provider(17)), NONCE), "it stays dropped, never reported")
        now += 60_000
        registry.withdraw(provider(1), NONCE)
        assertEquals(Verdict.TAKEN, registry.offer(offer(provider(17)), NONCE), "a minute on it is taken")
        assertEquals(provider(17), registry.offers.last().provider)
    }

    @Test
    fun `16 providers hold windows, a 17th leaves none, and one held keeps its own count`() {
        val rates = Rates(limit = 10)
        (1..16).forEach { assertNull(rates.note("p$it", 0L), "p$it") }
        repeat(11) { assertEquals(Verdict.DROPPED, rates.note("p17", 10L), "never RATE: no window was kept") }
        assertEquals(Verdict.DROPPED, rates.note("p17", 59_999L), "windows are still full")
        (2..10).forEach { assertNull(rates.note("p1", 20L), "its ${it}th") }
        assertEquals(Verdict.RATE, rates.note("p1", 20L), "a provider held counts on while the table is full")
        assertEquals(Verdict.DROPPED, rates.note("p1", 20L))
        assertNull(rates.note("p17", 60_000L), "a minute on, the 17th has a fresh window of its own")
        assertNull(rates.note("p1", 60_000L), "and so has the first")
    }
}
