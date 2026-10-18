package fi.opendefence.atak.main.core.relevance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SummaryTest {
    @Test
    fun `NOT SENT wins over the age, in amber at high priority`() {
        val line = SummaryLine(LineKind.NOT_SENT, Tone.AMBER, high = true)
        Freshness.entries.forEach { assertEquals(line, Summary.of(notSent = true, freshness = it)) }
        assertEquals(line, Summary.of(notSent = true, freshness = null))
    }

    @Test
    fun `an observation shows its age, white, then amber, then grey and low`() {
        assertEquals(SummaryLine(LineKind.AGE, Tone.WHITE, high = true), Summary.of(false, Freshness.FRESH))
        assertEquals(SummaryLine(LineKind.AGE, Tone.AMBER, high = true), Summary.of(false, Freshness.AGING))
        assertEquals(SummaryLine(LineKind.STALE, Tone.GREY, high = false), Summary.of(false, Freshness.STALE))
    }

    @Test
    fun `a sent mark that does not age has no line`() {
        assertNull(Summary.of(notSent = false, freshness = null))
    }
}
