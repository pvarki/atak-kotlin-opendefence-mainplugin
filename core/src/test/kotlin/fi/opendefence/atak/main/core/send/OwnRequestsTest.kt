package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.PostKind
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnRequestsTest {
    private val own = OwnRequests()
    private val now = 1_792_490_400_000L

    private fun request(
        id: String,
        asked: Long? = now / 1_000,
    ) = Request(id, Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), asked)

    private fun answer(
        id: String,
        state: RequestState,
        line: String = "Launched 1412",
        by: String = "Drones",
    ) = Answer(id, state, line, by)

    @Test
    fun `holds a request as sent, with the time it says it was asked`() {
        own.add(request("a"), "Drones", "PANSSARI", now + 5_000)
        val held = assertNotNull(own["a"])
        assertEquals(now, held.asked, "ts, in milliseconds")
        assertEquals(RequestState.SENT, held.state)
        assertNull(held.latest)
        assertTrue(own.has("a"))
        assertFalse(own.has("b"))
        own.add(request("b", asked = null), "Drones", "X", now + 5_000)
        assertEquals(now + 5_000, own["b"]?.asked, "no ts: when it was made")
        own.add(request("a"), "Other", "OTHER NAME", now)
        assertEquals("PANSSARI", own["a"]?.name, "a request held is not replaced")
        assertEquals("Drones", own["a"]?.label)
        own.forget("a")
        assertFalse(own.has("a"))
    }

    @Test
    fun `applies only an answer to a request made here`() {
        own.add(request("a"), "Drones", "PANSSARI", now)
        assertFalse(own.apply(answer("someone-elses", RequestState.ACCEPTED), now))
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Seen", by = "Guns"), now + 1_000))
        assertEquals(Latest(RequestState.RECEIVED, "Seen", "Guns", now + 1_000), own["a"]?.latest)
    }

    @Test
    fun `follows the legal states, rcv may be skipped, rej and don end it`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.add(request("c"), "Drones", "C", now)
        assertFalse(own.apply(answer("a", RequestState.DONE), now), "done before accepted")
        assertTrue(own.apply(answer("a", RequestState.RECEIVED), now))
        assertTrue(own.apply(answer("a", RequestState.RECEIVED), now + 1), "a newer rcv")
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED), now + 2))
        assertFalse(own.apply(answer("a", RequestState.RECEIVED), now + 3), "back")
        assertFalse(own.apply(answer("a", RequestState.REJECTED), now + 3), "after accepted")
        assertTrue(own.apply(answer("a", RequestState.DONE), now + 4))
        assertFalse(own.apply(answer("a", RequestState.DONE), now + 5))
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED), now + 6), "after done")
        assertTrue(own.apply(answer("b", RequestState.ACCEPTED), now), "rcv skipped")
        assertTrue(own.apply(answer("c", RequestState.REJECTED), now))
        assertFalse(own.apply(answer("c", RequestState.ACCEPTED), now + 1), "rej is final")
        assertEquals(RequestState.DONE, own["a"]?.state)
        assertEquals(RequestState.REJECTED, own["c"]?.state)
    }

    @Test
    fun `a newer acc updates the line, an older or equal one is dropped`() {
        own.add(request("a"), "Drones", "A", now)
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED, line = "Tasked"), now + 10))
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED, line = "Launched"), now + 20))
        assertEquals("Launched", own["a"]?.latest?.line)
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED, line = "Stale news"), now + 15), "older")
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED, line = "Same time"), now + 20), "equal")
        assertEquals("Launched", own["a"]?.latest?.line)
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Late"), now + 30), "a lower state is no step")
        assertTrue(own.apply(answer("a", RequestState.DONE, line = "Landed"), now + 40))
        assertEquals(RequestState.DONE, own["a"]?.state)
    }

    @Test
    fun `a newer rcv updates the line, an older or equal one is dropped`() {
        own.add(request("a"), "Drones", "A", now)
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Assigned 1J"), now + 10))
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Assigned 2J"), now + 20))
        assertEquals("Assigned 2J", own["a"]?.latest?.line)
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Stale news"), now + 15), "older")
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Same time"), now + 20), "equal")
        assertEquals("Assigned 2J", own["a"]?.latest?.line)
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED, line = "Tasked"), now + 30))
        assertEquals(RequestState.ACCEPTED, own["a"]?.state)
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Late"), now + 40), "a lower state is no step")
    }

    @Test
    fun `lapses with no acc 120 minutes after it was asked`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.add(request("c"), "Drones", "C", now)
        own.add(request("d"), "Drones", "D", now)
        own.apply(answer("b", RequestState.ACCEPTED), now + 1_000)
        own.apply(answer("c", RequestState.RECEIVED), now + 1_000)
        own.apply(answer("d", RequestState.REJECTED), now + 1_000)
        val end = now + FireRequest.LAPSE_S * 1_000
        assertEquals(emptySet(), own.lapsed(end - 1))
        assertEquals(setOf("a", "c"), own.lapsed(end), "taken or rejected ones do not lapse")
        assertEquals(setOf("a", "c"), own.lapsed(end + 1_000_000))
    }

    @Test
    fun `rows are newest first, each as an Inbox post under Sent`() {
        own.add(request("old", asked = now / 1_000 - 600), "Drones", "OLD", now)
        own.add(request("new", asked = now / 1_000 - 60), "Drones", "161605OCT26-NEW", now)
        own.add(request("tie", asked = now / 1_000 - 60), "Air", "TIE", now)
        assertEquals(listOf("tie", "new", "old"), own.rows(now).map { it.own.request.id }, "a tie: the later made first")
        val post = assertNotNull(own.rows(now)[1].post("Lapsed"))
        assertEquals(InboxPost.ODMAIN, post.source)
        assertEquals(PostKind.SENT, post.kind)
        assertEquals("Drones: NEW", post.title)
        assertEquals(RequestState.SENT, post.state)
        assertNull(post.line, "no answer yet: the state word stands")
        assertEquals("odmain-enemy-3", post.target)
        assertEquals("Air: TIE", own.rows(now)[0].post("Lapsed")?.title, "each row reads its own plugin's label")
    }

    @Test
    fun `a row shows the latest line alone, or Lapsed`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Launched 1412", by = "Drones"), now + 1_000)
        val rows = own.rows(now + 2_000).associateBy { it.own.request.id }
        assertEquals("Launched 1412", rows.getValue("a").post("Lapsed")?.line)
        assertEquals(RequestState.ACCEPTED, rows.getValue("a").post("Lapsed")?.state)
        val end = now + FireRequest.LAPSE_S * 1_000
        val later = own.rows(end).associateBy { it.own.request.id }
        assertTrue(later.getValue("b").lapsed)
        assertFalse(later.getValue("a").lapsed)
        assertEquals("Lapsed", later.getValue("b").post("Lapsed")?.line)
        assertNull(later.getValue("b").post("bad‮line"), "a word the Inbox may not show makes no post")
    }

    @Test
    fun `the longest line fits a row whole`() {
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "L".repeat(48), by = "B".repeat(24)), now + 1)
        val line =
            own
                .rows(now)
                .single()
                .post("Lapsed")
                ?.line
        assertEquals("L".repeat(InboxPost.MAX_LINE), line)
    }

    @Test
    fun `holds at most 50, the oldest dropped first`() {
        (1..OwnRequests.MAX_ROWS + 3).forEach { own.add(request("r$it", asked = now / 1_000 + it), "Drones", "N$it", now + it * 1_000L) }
        assertFalse(own.has("r1") || own.has("r2") || own.has("r3"))
        assertTrue(own.has("r4") && own.has("r53"))
        assertEquals(OwnRequests.MAX_ROWS, own.rows(now + 100_000).size)
        assertFalse(own.apply(answer("r1", RequestState.ACCEPTED), now), "a dropped request takes no answer")
    }

    @Test
    fun `a request stays a day after its asking`() {
        own.add(request("a"), "Drones", "A", now)
        val day = 24 * 60 * 60 * 1_000L
        assertEquals(1, own.rows(now + day - 1).size)
        assertEquals(emptyList(), own.rows(now + day))
        own.add(request("b", asked = (now + day) / 1_000), "Drones", "B", now + day)
        assertFalse(own.has("a"), "dropped when the next one comes")
        assertTrue(own.has("b"))
    }
}
