package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.RequestState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InboxOrderTest : InboxFixture() {
    @Test
    fun `the order is read strictly, nearest unless it says newest`() {
        assertEquals(InboxOrder.NEWEST, InboxOrder.parse("newest"))
        assertEquals(InboxOrder.NEAREST, InboxOrder.parse("nearest"))
        listOf(null, "", "Newest", " newest", "newest ", "1", "oldest").forEach {
            assertEquals(InboxOrder.NEAREST, InboxOrder.parse(it), "$it")
        }
        InboxOrder.entries.forEach { assertEquals(it, InboxOrder.parse(it.text)) }
    }

    @Test
    fun `newest lists every band and Older as one list, newest first`() {
        observe(enemy("far", north = 1_500.0, time = now - 3 * minute))
        observe(enemy("close", time = now - 5 * minute))
        observe(enemy("old", time = now - 30 * hour))
        observe(enemy("latest", north = 1_800.0, time = now - minute))
        val newest = InboxOrder.newest(inbox.rows())
        assertEquals(listOf("latest", "far", "close", "old"), newest.map { it.second.key })
        assertEquals(listOf(Section.NEAR, Section.NEAR, Section.CLOSE, Section.OLDER), newest.map { it.first })
    }

    @Test
    fun `newest holds the reports the bands hold, no more and no fewer`() {
        observe(enemy("a", time = now - 4 * minute))
        observe(enemy("b", north = 1_500.0, time = now - 3 * minute))
        observe(enemy("c", time = now - 30 * hour))
        observe(enemy("out", north = 9_000.0))
        val rows = inbox.rows()
        val banded = rows.values.flatten().map { it.key }
        assertEquals(banded.sorted(), InboxOrder.newest(rows).map { it.second.key }.sorted())
        assertEquals(listOf("a", "b", "c"), banded.sorted())
    }

    @Test
    fun `a tie keeps the bands' order, closest first, then each band's own`() {
        observe(enemy("near", north = 1_500.0))
        observe(enemy("close1", north = 100.0))
        observe(enemy("close2", north = 200.0))
        assertEquals(listOf("close2", "close1", "near"), InboxOrder.newest(inbox.rows()).map { it.second.key })
    }

    @Test
    fun `walking a report into a closer band does not lift it above a later one`() {
        observe(enemy("older", north = 1_500.0, time = now - 5 * minute))
        now += minute
        observe(enemy("later", north = 1_800.0, time = now - minute))
        now += minute
        me = Fix(HOME.at(north = 1_100.0).lat, HOME.lon)
        assertEquals(mapOf("older" to Change.ESCALATED), inbox.tick(at()))
        assertTrue(report("older").since > report("later").since)
        assertEquals(listOf("later", "older"), InboxOrder.newest(inbox.rows()).map { it.second.key })
    }

    @Test
    fun `no reports is an empty list`() {
        assertEquals(emptyList(), InboxOrder.newest(inbox.rows()))
    }

    @Test
    fun `there is a report to order while one is listed, Older's too, and never for posts alone`() {
        assertFalse(InboxOrder.offered(inbox.rows()), "no switch for an empty Inbox")
        inbox.post(Post("fi.example.atak", "need", PostKind.NEEDS, "Tehtävä", ttlMs = hour), now)
        assertFalse(InboxOrder.offered(inbox.rows()), "nor for posts")
        observe(enemy("old", time = now - 30 * hour))
        assertEquals(setOf(Section.OLDER), inbox.rows().keys - setOf(Section.FOR_YOU), "only Older holds a report")
        assertTrue(InboxOrder.offered(inbox.rows()), "the switch stays for Older")
    }

    @Test
    fun `with only Older reports nothing is new in either order`() {
        observe(enemy("old", time = now - 30 * hour))
        InboxOrder.entries.forEach { assertTrue(it.layout(inbox.rows(), inbox.listed()).nothingNew, "$it") }
        observe(enemy("close"))
        InboxOrder.entries.forEach { assertFalse(it.layout(inbox.rows(), inbox.listed()).nothingNew, "$it") }
    }

    @Test
    fun `newest keeps FOR YOU and SENT as sections and every report flat, nearest folds Older`() {
        observe(enemy("close", time = now - 5 * minute))
        observe(enemy("old", time = now - 30 * hour))
        inbox.post(Post("fi.example.atak", "need", PostKind.NEEDS, "Tehtävä", ttlMs = hour), now)
        inbox.post(Post("fi.example.atak", "ask", PostKind.SENT, "Pyyntö", state = RequestState.SENT, ttlMs = hour), now)
        val newest = InboxOrder.NEWEST.layout(inbox.rows(), inbox.listed())
        assertEquals(listOf(Section.FOR_YOU, Section.SENT), newest.sections.keys.toList())
        assertEquals(listOf("close", "old"), newest.flat.map { it.second.key })
        val nearest = InboxOrder.NEAREST.layout(inbox.rows(), inbox.listed())
        assertEquals(listOf(Section.FOR_YOU, Section.SENT, Section.CLOSE), nearest.sections.keys.toList())
        assertEquals(emptyList(), nearest.flat)
        assertEquals(inbox.listed(), nearest.listed)
        assertEquals(inbox.listed(), newest.listed)
        assertTrue("old" in nearest.listed && "old" in newest.listed, "Older's report is listed in both")
    }

    @Test
    fun `nearest lists the closest mark first in each band, a tie the newest seen first`() {
        radius = 10_000
        observe(enemy("c100", north = 100.0))
        now += minute
        observe(enemy("c200", north = 200.0))
        now += minute
        observe(enemy("n760", north = 760.0))
        now += minute
        observe(enemy("n3300", north = 3_300.0))
        now += minute
        observe(enemy("n3300b", north = 3_300.0))
        assertEquals(listOf("c200", "c100"), keys(Section.CLOSE), "held by the last change, newest first")
        assertEquals(listOf("n3300b", "n3300", "n760"), keys(Section.NEAR))
        val nearest = InboxOrder.NEAREST.layout(inbox.rows(), inbox.listed())
        assertEquals(listOf("c100", "c200"), nearest.sections.getValue(Section.CLOSE).map { it.key })
        assertEquals(listOf("n760", "n3300b", "n3300"), nearest.sections.getValue(Section.NEAR).map { it.key })
        assertEquals(listOf(Section.CLOSE, Section.NEAR), nearest.sections.keys.toList(), "the bands keep their order")
    }

    @Test
    fun `nearest breaks a distance tie by when the mark was seen, not by its last change`() {
        val earlier = now - 10 * minute
        observe(enemy("changedLater", north = 1_500.0, time = earlier))
        observe(enemy("seenLater", north = 1_500.0, time = now - minute))
        now += minute
        observe(enemy("changedLater", north = 1_500.0, time = earlier, count = 2))
        assertEquals(listOf("changedLater", "seenLater"), keys(Section.NEAR), "held by the last change")
        val nearest = InboxOrder.NEAREST.layout(inbox.rows(), inbox.listed())
        assertEquals(listOf("seenLater", "changedLater"), nearest.sections.getValue(Section.NEAR).map { it.key })
    }

    @Test
    fun `a mark with no distance comes last in its band, and the sections without distances keep their order`() {
        observe(enemy("a", north = 1_500.0))
        now += minute
        observe(enemy("b", north = 1_200.0))
        now += minute
        observe(enemy("c", north = 1_800.0))
        val held = inbox.rows().getValue(Section.NEAR).map { it as Report }
        assertEquals(listOf("c", "b", "a"), held.map { it.key })
        val rows =
            mapOf(
                Section.NEAR to listOf(held[0].copy(distance = null), held[1], held[2]),
                Section.NO_FIX to held,
            )
        val layout = InboxOrder.NEAREST.layout(rows, emptySet())
        assertEquals(listOf("b", "a", "c"), layout.sections.getValue(Section.NEAR).map { it.key })
        assertEquals(listOf("c", "b", "a"), layout.sections.getValue(Section.NO_FIX).map { it.key }, "as held")
    }

    @Test
    fun `an Older report that also came on a feed is listed once in either order`() {
        observe(enemy("close", time = now - 5 * minute))
        observe(enemy("old", time = now - 30 * hour))
        val received =
            listOf("old", "close", "other").map {
                ReceivedRow(it, ReceivedKind.ENEMY, null, Author(Author.How.NONE), "RECON", false, FeedEdit.ADDED, now, false)
            }
        val newest = InboxOrder.NEWEST.layout(inbox.rows(), inbox.listed())
        val nearest = InboxOrder.NEAREST.layout(inbox.rows(), inbox.listed())
        assertEquals(inbox.listed(), newest.listed)
        assertEquals(inbox.listed(), nearest.listed)
        assertEquals(1, newest.flat.count { it.second.key == "old" })
        val lines = { listed: Set<String> -> Received.lines(received, emptySet(), listed).flatten().map { it.key } }
        assertEquals(listOf("other"), lines(newest.listed), "an Older report is listed once, Received leaves its copy out")
        assertEquals(listOf("other"), lines(nearest.listed))
    }
}
