package fi.opendefence.atak.main.core.relevance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SummaryTest {
    private val roles = LabelStatus.Roles(listOf("HQ"))
    private val feed = LabelStatus.InFeed("RECON")
    private val caught = LabelStatus.InFeed(null)
    private val handed = LabelStatus.Handed("fi.example.fires")
    private val ages = listOf(Freshness.FRESH, Freshness.AGING, null)

    @Test
    fun `NOT SENT wins over the age, the whole label amber at high priority`() {
        (Freshness.entries + null).forEach {
            assertEquals(SummaryLine(LabelStatus.NotSent, Tone.AMBER, Priority.HIGH), Summary.of(LabelStatus.NotSent, it, "a-h-G"))
            assertEquals(SummaryLine(LabelStatus.NotSent, Tone.AMBER, Priority.HIGH), Summary.of(LabelStatus.NotSent, it, "a-f-G"))
        }
    }

    @Test
    fun `someone else's mark not known to be in a feed is purple at high priority until stale`() {
        ages.forEach {
            assertEquals(
                SummaryLine(LabelStatus.Local, Tone.PURPLE, Priority.HIGH),
                Summary.of(LabelStatus.Local, it, "a-f-G"),
            )
        }
        assertEquals(SummaryLine(LabelStatus.Local, Tone.GREY, Priority.LOW), Summary.of(LabelStatus.Local, Freshness.STALE, "a-h-G"))
    }

    @Test
    fun `a stale mark is grey and gives way first, whatever it says`() {
        listOf(roles, feed, caught, handed).forEach {
            assertEquals(SummaryLine(it, Tone.GREY, Priority.LOW), Summary.of(it, Freshness.STALE, "a-h-G-U-C-I"))
        }
    }

    @Test
    fun `everything else is white, no longer amber while ageing, and high only when hostile`() {
        for (status in listOf(roles, feed, caught, handed)) {
            ages.forEach {
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.HIGH), Summary.of(status, it, "a-h-G-U-C-I"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.HIGH), Summary.of(status, it, "a-s-G"), "suspect")
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "a-u-G"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "a-n-G"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "a-f-G-U-C"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "b-m-p-s-m"))
            }
        }
    }

    @Test
    fun `the age runs from the earlier of seen and received`() {
        assertEquals(100L, Summary.since(seen = 100, received = 200))
        assertEquals(100L, Summary.since(seen = 300, received = 100), "the sender's clock ahead")
        assertEquals(300L, Summary.since(seen = 300, received = null))
        assertEquals(200L, Summary.since(seen = null, received = 200))
        assertNull(Summary.since(null, null))
    }

    @Test
    fun `a feed name is cut at 16 characters`() {
        assertEquals("RECON", Summary.feed("RECON"))
        assertEquals("ABCDEFGHIJKLMNOP", Summary.feed("ABCDEFGHIJKLMNOP"))
        assertEquals("ABCDEFGHIJKLMNOP…", Summary.feed("ABCDEFGHIJKLMNOPQ"))
    }

    @Test
    fun `one or two roles are named, more are counted`() {
        assertEquals("HQ", Summary.roles(listOf("HQ")))
        assertEquals("HQ, Medic", Summary.roles(listOf("HQ", "Medic")))
        assertEquals("HQ +2", Summary.roles(listOf("HQ", "Medic", "Sniper")))
        assertEquals("HQ +3", Summary.roles(listOf("HQ", "Medic", "Sniper", "RTO")))
    }
}
