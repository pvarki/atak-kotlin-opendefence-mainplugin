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
    private val hostile = "a-h-G-U-C-I"

    @Test
    fun `the owner's rows, each with only the parts that apply`() {
        val line = { status: LabelStatus, f: Freshness, by: String?, sentTo: List<String> ->
            Summary.of(status, f, hostile, by, by, sentTo)
        }
        // 5 min ago · NOT SENT: mine, only on this phone.
        assertEquals(
            SummaryLine(LabelStatus.NotSent, Tone.AMBER, Priority.HIGH),
            line(LabelStatus.NotSent, Freshness.FRESH, null, emptyList()),
        )
        // 20 min ago · Sent to HQ: mine, sent to a role.
        assertEquals(SummaryLine(roles, Tone.WHITE, Priority.HIGH), line(roles, Freshness.FRESH, null, emptyList()))
        // 1 h ago · Feed: RECON: mine, in a feed.
        assertEquals(SummaryLine(feed, Tone.WHITE, Priority.HIGH), line(feed, Freshness.FRESH, null, emptyList()))
        // 12 min ago · Local · sent to HQ by OPEMU1: someone else's, sent to my role, not in a feed.
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH, by = "OPEMU1", sentTo = listOf("HQ")),
            line(LabelStatus.Local, Freshness.FRESH, "OPEMU1", listOf("HQ")),
        )
        // 3 h ago · Local · by OPEMU1: someone else's, not in a feed, role unknown.
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH, by = "OPEMU1"),
            line(LabelStatus.Local, Freshness.AGING, "OPEMU1", emptyList()),
        )
        // 40 min ago · Feed: RECON · by ALFA-2, added by CP-1: someone else's, in a feed.
        assertEquals(
            SummaryLine(feed, Tone.WHITE, Priority.HIGH, by = "ALFA-2", addedBy = "CP-1"),
            Summary.of(feed, Freshness.FRESH, hostile, "ALFA-2", "ALFA-2", addedBy = "CP-1"),
        )
        // 2 d ago · Stale · Feed: RECON · by ALFA-2.
        assertEquals(
            SummaryLine(feed, Tone.GREY, Priority.LOW, stale = true, by = "ALFA-2"),
            line(feed, Freshness.STALE, "ALFA-2", emptyList()),
        )
    }

    @Test
    fun `NOT SENT wins the colour over the age, amber at high priority, and still says Stale`() {
        ages.forEach {
            assertEquals(SummaryLine(LabelStatus.NotSent, Tone.AMBER, Priority.HIGH), Summary.of(LabelStatus.NotSent, it, "a-h-G"))
            assertEquals(SummaryLine(LabelStatus.NotSent, Tone.AMBER, Priority.HIGH), Summary.of(LabelStatus.NotSent, it, "a-f-G"))
        }
        assertEquals(
            SummaryLine(LabelStatus.NotSent, Tone.AMBER, Priority.HIGH, stale = true),
            Summary.of(LabelStatus.NotSent, Freshness.STALE, "a-h-G"),
        )
    }

    @Test
    fun `someone else's mark not known to be in a feed is amber as NOT SENT, at high priority until stale`() {
        ages.forEach {
            assertEquals(SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH), Summary.of(LabelStatus.Local, it, "a-f-G"))
        }
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.GREY, Priority.LOW, stale = true),
            Summary.of(LabelStatus.Local, Freshness.STALE, "a-h-G"),
        )
    }

    @Test
    fun `a stale mark is grey, says Stale and gives way first, whatever it says`() {
        listOf(roles, feed, caught, handed).forEach {
            assertEquals(SummaryLine(it, Tone.GREY, Priority.LOW, stale = true), Summary.of(it, Freshness.STALE, hostile))
        }
    }

    @Test
    fun `everything else is white, and high only when hostile`() {
        for (status in listOf(roles, feed, caught, handed)) {
            ages.forEach {
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.HIGH), Summary.of(status, it, hostile))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.HIGH), Summary.of(status, it, "a-s-G"), "suspect")
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "a-u-G"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "a-n-G"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "a-f-G-U-C"))
                assertEquals(SummaryLine(status, Tone.WHITE, Priority.STANDARD), Summary.of(status, it, "b-m-p-s-m"))
            }
        }
    }

    @Test
    fun `only someone else's Local or feed mark names who it is by, and only Local the roles`() {
        listOf(LabelStatus.NotSent, roles, handed).forEach {
            val line = Summary.of(it, Freshness.FRESH, hostile, "OPEMU1", "OPEMU1", listOf("HQ"))
            assertNull(line.by, "$it is mine")
            assertEquals(emptyList(), line.sentTo)
        }
        assertEquals(
            SummaryLine(caught, Tone.WHITE, Priority.HIGH, by = "ALFA-2"),
            Summary.of(caught, null, hostile, "ALFA-2", "HQ", listOf("HQ")),
        )
        assertEquals(
            SummaryLine(feed, Tone.WHITE, Priority.HIGH, by = "ALFA-2"),
            Summary.of(feed, null, hostile, "ALFA-2", "HQ", listOf("HQ")),
        )
    }

    @Test
    fun `someone else's feed mark says who added it, unless that is its author or unknown`() {
        for (status in listOf(feed, caught)) {
            assertEquals(
                SummaryLine(status, Tone.WHITE, Priority.HIGH, by = "ALFA-2", addedBy = "CP-1"),
                Summary.of(status, Freshness.FRESH, hostile, by = "ALFA-2", addedBy = "CP-1"),
            )
            assertEquals(
                SummaryLine(status, Tone.WHITE, Priority.HIGH, by = "ALFA-2"),
                Summary.of(status, Freshness.FRESH, hostile, by = "ALFA-2", addedBy = "ALFA-2"),
                "the same person",
            )
            assertEquals(
                SummaryLine(status, Tone.WHITE, Priority.HIGH, addedBy = "CP-1"),
                Summary.of(status, Freshness.FRESH, hostile, by = null, addedBy = "CP-1"),
                "its author unknown: no by",
            )
            assertEquals(SummaryLine(status, Tone.WHITE, Priority.HIGH, by = "ALFA-2"), Summary.of(status, null, hostile, "ALFA-2"))
        }
        // 2 d ago · Stale · Feed: RECON · by ALFA-2, added by CP-1.
        assertEquals(
            SummaryLine(feed, Tone.GREY, Priority.LOW, stale = true, by = "ALFA-2", addedBy = "CP-1"),
            Summary.of(feed, Freshness.STALE, hostile, by = "ALFA-2", addedBy = "CP-1"),
        )
    }

    @Test
    fun `only a feed mark says who added it`() {
        listOf(LabelStatus.NotSent, roles, handed).forEach {
            assertNull(Summary.of(it, Freshness.FRESH, hostile, addedBy = "CP-1").addedBy, "$it is mine")
        }
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH, by = "ALFA-2"),
            Summary.of(LabelStatus.Local, null, hostile, by = "ALFA-2", addedBy = "CP-1"),
            "not known to be in a feed",
        )
    }

    @Test
    fun `sent to a role names who sent the copy, not who owns the mark`() {
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH, by = "OPEMU1", sentTo = listOf("HQ")),
            Summary.of(LabelStatus.Local, null, hostile, by = "ALFA-2", sender = "OPEMU1", roles = listOf("HQ")),
            "OPEMU1 placed ALFA-2's mark and sent it to HQ",
        )
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH, by = "ALFA-2"),
            Summary.of(LabelStatus.Local, null, hostile, by = "ALFA-2", sender = null, roles = listOf("HQ")),
            "no sender known: by its author",
        )
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH, by = "ALFA-2"),
            Summary.of(LabelStatus.Local, null, hostile, by = "ALFA-2", sender = "OPEMU1"),
            "no roles known: by its author",
        )
    }

    @Test
    fun `nothing known, no origin`() {
        assertEquals(
            SummaryLine(LabelStatus.Local, Tone.AMBER, Priority.HIGH),
            Summary.of(LabelStatus.Local, null, hostile, null, null, listOf("HQ")),
        )
        assertEquals(SummaryLine(feed, Tone.WHITE, Priority.HIGH), Summary.of(feed, null, hostile))
    }

    @Test
    fun `who it is by, who sent it or who added it is cut at 16 characters too`() {
        val line = Summary.of(LabelStatus.Local, null, hostile, "ALFA-2", "ABCDEFGHIJKLMNOPQ", listOf("HQ", "Medic"))
        assertEquals("ABCDEFGHIJKLMNOP…", line.by)
        assertEquals(listOf("HQ", "Medic"), line.sentTo)
        assertEquals("ABCDEFGHIJKLMNOP", Summary.of(feed, null, hostile, "ABCDEFGHIJKLMNOP").by)
        val added = Summary.of(feed, null, hostile, by = "ABCDEFGHIJKLMNOPQ", addedBy = "ABCDEFGHIJKLMNOPR")
        assertEquals("ABCDEFGHIJKLMNOP…", added.by)
        assertEquals("ABCDEFGHIJKLMNOP…", added.addedBy, "two people, told apart by their whole names")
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
        assertEquals("RECON", Summary.name("RECON"))
        assertEquals("ABCDEFGHIJKLMNOP", Summary.name("ABCDEFGHIJKLMNOP"))
        assertEquals("ABCDEFGHIJKLMNOP…", Summary.name("ABCDEFGHIJKLMNOPQ"))
    }

    @Test
    fun `every role is named`() {
        assertEquals("HQ", Summary.roles(listOf("HQ")))
        assertEquals("HQ, Medic, Sniper", Summary.roles(listOf("HQ", "Medic", "Sniper")))
    }
}
