package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.Latest
import fi.opendefence.atak.main.core.send.Link
import fi.opendefence.atak.main.core.send.Own
import fi.opendefence.atak.main.core.send.OwnLines
import fi.opendefence.atak.main.core.send.OwnRequests
import fi.opendefence.atak.main.core.send.Phase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnPostsTest : InboxFixture() {
    private val asks = OwnRequests()
    private val posts = OwnPosts(inbox)
    private val word = "No answer"

    private fun key(id: String) = "${InboxPost.ODMAIN}:$id"

    private fun ask(
        id: String,
        name: String = "PANSSARI",
    ) = asks.add(Request(id, Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), now / 1_000), "Drones", name, now)

    private fun answer(
        id: String,
        state: RequestState,
        line: String,
        at: Long = now,
    ) = assertTrue(asks.apply(Answer(id, state, line, "Drones"), at, Long.MAX_VALUE))

    private fun sync(
        at: Long = now,
        fresh: String? = null,
        answered: String? = null,
        lapsedLine: String = word,
    ) = posts.sync(
        asks.rows(at),
        OwnLines(lapsedLine, "Waiting to send", "Not sent", "Removed") { "$it did not confirm" },
        at,
        fresh,
        answered,
    )

    private fun row(id: String) = assertNotNull(inbox.find(key(id)) as? Notice)

    @Test
    fun `a request is posted as an unread Sent row, and the same again changes nothing`() {
        assertFalse(sync(), "no requests")
        ask("a")
        assertTrue(sync())
        assertEquals(listOf(key("a")), keys(Section.SENT))
        val post = row("a").post
        assertEquals(PostKind.SENT, post.kind)
        assertEquals(RequestState.SENT, post.state)
        assertEquals("Drones: PANSSARI", post.title)
        assertTrue(row("a").unread)
        assertFalse(sync(), "the same post")
        assertFalse(sync(now + minute), "a minute later")
    }

    @Test
    fun `the request just made is read at once, the others are not`() {
        ask("a")
        ask("b")
        assertTrue(sync(fresh = "a"))
        assertFalse(row("a").unread)
        assertTrue(row("b").unread)
        ask("c")
        assertTrue(sync(fresh = "a"), "c is new, and a is not read twice")
        assertTrue(row("c").unread)
    }

    @Test
    fun `an answer changes its post and brings it back unread, a changed line alone does so only when it is the answered one`() {
        ask("a")
        ask("b")
        sync()
        inbox.markRead(listOf(key("a"), key("b")))
        answer("a", RequestState.ACCEPTED, "Tasked")
        answer("b", RequestState.ACCEPTED, "Tasked")
        assertTrue(sync(answered = "a"))
        assertEquals(RequestState.ACCEPTED, row("a").post.state)
        assertTrue(row("a").unread && row("b").unread, "a new state is unread once")
        inbox.markRead(listOf(key("a"), key("b")))
        answer("a", RequestState.ACCEPTED, "Launched 1412", now + 1_000)
        answer("b", RequestState.ACCEPTED, "Launched 1412", now + 1_000)
        assertTrue(sync(now + 1_000, answered = "a"))
        assertEquals("Launched 1412", row("a").post.line)
        assertEquals("Launched 1412", row("b").post.line)
        assertTrue(row("a").unread, "the answered one: unread again")
        assertFalse(row("b").unread, "a line alone stays read")
        assertFalse(sync(now + 1_000, answered = "a"), "posted")
    }

    @Test
    fun `a request whose carrier left the feed is a Sent row that reads Removed, and stays read`() {
        ask("a")
        sync()
        answer("a", RequestState.ACCEPTED, "Planned: Recon 5, 2108 to 2140")
        sync(answered = "a")
        inbox.markRead(listOf(key("a")))
        val gone = ContentChange(ContentKind.REMOVED, FireRequest.uid("a"), "ANDROID-me", null, null)
        val tags = FeedTags()
        tags.listed("FIRES", listOf(HistoryRow(gone, 10)), now)
        assertTrue(asks.leftFeed(tags, "FIRES"))
        assertTrue(sync(now + minute))
        assertEquals("Removed", row("a").post.line)
        assertEquals(RequestState.ACCEPTED, row("a").post.state)
        assertFalse(row("a").unread)
        assertEquals(listOf(key("a")), keys(Section.SENT), "still a Sent row")
        assertFalse(sync(now + 2 * minute), "posted")
    }

    @Test
    fun `one the Inbox refused is not kept as posted and is tried again`() {
        repeat(Inbox.MAX_POSTS_PER_SECOND + 1) { ask("r$it") }
        assertTrue(sync())
        assertEquals(Inbox.MAX_POSTS_PER_SECOND, inbox.rows().getValue(Section.SENT).size, "ten a second from one source")
        assertTrue(sync(now + 1_000))
        assertEquals(Inbox.MAX_POSTS_PER_SECOND + 1, inbox.rows().getValue(Section.SENT).size, "the next second")
        assertFalse(sync(now + 1_000))
    }

    @Test
    fun `a request that left is cleared from the Inbox, and one never posted clears nothing`() {
        ask("a")
        ask("b")
        sync()
        asks.forget("a")
        assertTrue(sync())
        assertFalse(inbox.has(key("a")))
        assertTrue(inbox.has(key("b")))
        assertFalse(sync(), "cleared once")
        asks.forget("b")
        assertTrue(sync(now + 1_000))
        assertTrue(inbox.rows().isEmpty())
        assertFalse(sync())
        ask("c")
        sync()
        assertTrue(sync(now + 24 * hour), "a day after its asking the row is gone")
        assertFalse(inbox.has(key("c")))
    }

    @Test
    fun `a held request's row says it waits, and one never sent says so`() {
        val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
        ask("a")
        ask("b")
        asks.hold("a", fires)
        asks.hold("b", fires)
        assertTrue(sync(fresh = "a"))
        assertEquals("Waiting to send", row("a").post.line)
        assertEquals("Waiting to send", row("b").post.line)
        assertFalse(sync(now + 1_000), "the same posts")
        asks.take(setOf(fires), { true }, { it == "a" }, now + 20_000)
        assertTrue(sync(now + 20_000))
        assertNull(row("a").post.line, "it went: the state word stands")
        assertFalse(inbox.has(key("b")), "its carrier left the map: the row went")
        ask("c")
        asks.hold("c", fires)
        asks.take(emptySet(), { true }, { true }, now + 20_000)
        assertTrue(sync(now + 20_000))
        assertEquals("Not sent", row("c").post.line)
    }

    @Test
    fun `a held request's row says Not sent in place once its 120 minutes pass, with no server`() {
        val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
        ask("a")
        asks.hold("a", fires)
        assertTrue(sync(fresh = "a"))
        assertEquals("Waiting to send", row("a").post.line)
        val end = now + FireRequest.LAPSE_S * 1_000
        assertFalse(sync(end - 1), "a millisecond short of it")
        assertTrue(sync(end), "the tick settles the row, though no server came")
        assertEquals("Not sent", row("a").post.line)
        assertEquals(RequestState.SENT, row("a").post.state)
        assertFalse(row("a").unread, "a line alone stays read")
        assertEquals(listOf("a"), asks.waiting.map { it.request.id }, "still held until a server comes")
    }

    @Test
    fun `a held request restored at start is posted read, with the time it was asked`() {
        val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
        val asked = now - 40 * minute
        val request = Request("a", Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), asked / 1_000)
        assertTrue(asks.restore(Own(request, "Drones", "PANSSARI", asked, phase = Phase.Waiting(fires))))
        ask("b")
        assertTrue(sync())
        assertEquals("Waiting to send", row("a").post.line)
        assertEquals(asked, row("a").since, "the time asked, not the restart")
        assertFalse(row("a").unread, "read, as its read state is not kept")
        assertTrue(row("b").unread, "a request made in this run is as it was")
        assertEquals(listOf(key("b"), key("a")), keys(Section.SENT), "newest first by the time asked")
        asks.take(setOf(fires), { true }, { true }, now + 20_000)
        assertTrue(sync(now + 20_000))
        assertNull(row("a").post.line, "it went")
        assertEquals(asked, row("a").since)
        assertFalse(row("a").unread, "a line alone stays read")
    }

    @Test
    fun `a request waiting for a server is dated by its asking, one restored that is expired keeps it`() {
        val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
        val asked = now - FireRequest.LAPSE_S * 1_000 - minute
        val request = Request("a", Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), asked / 1_000)
        assertTrue(asks.restore(Own(request, "Drones", "PANSSARI", asked, phase = Phase.Waiting(fires))))
        assertTrue(sync())
        assertEquals("Not sent", row("a").post.line, "past its 120 minutes")
        assertEquals(asked, row("a").since)
        assertFalse(row("a").unread)
    }

    @Test
    fun `a request that went and came back at start is posted read, dated by its last answer`() {
        val asked = now - 40 * minute
        val request = Request("a", Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), asked / 1_000)
        val latest = Latest(RequestState.ACCEPTED, "Tasked 1J", "Drones", asked + 5 * minute)
        assertTrue(asks.restore(Own(request, "Drones", "PANSSARI", asked, latest)))
        assertTrue(sync())
        assertEquals("Tasked 1J", row("a").post.line)
        assertEquals(RequestState.ACCEPTED, row("a").post.state)
        assertEquals(asked + 5 * minute, row("a").since, "when the answer came, not the restart")
        assertFalse(row("a").unread)
        answer("a", RequestState.DONE, "Landed 1412", now + minute)
        assertTrue(sync(now + minute, answered = "a"))
        assertEquals(now + minute, row("a").since, "a new answer is dated when it comes")
        assertTrue(row("a").unread)
    }

    @Test
    fun `a lapsed request reads Lapsed from the end of its 120 minutes, not from its last answer`() {
        ask("a")
        sync(fresh = "a")
        answer("a", RequestState.RECEIVED, "Seen", now + 5 * minute)
        assertTrue(sync(now + 5 * minute, answered = "a"))
        assertEquals(now + 5 * minute, row("a").since)
        inbox.markRead(listOf(key("a")))
        val end = now + FireRequest.LAPSE_S * 1_000
        assertTrue(sync(end))
        assertEquals(word, row("a").post.line)
        assertEquals(end, row("a").since, "when it lapsed")
        assertFalse(row("a").unread, "a line alone stays read")
        assertFalse(sync(end + minute), "posted")
        assertEquals(end, row("a").since)
    }

    @Test
    fun `a lapsed request back at start is posted read, dated by the end of its 120 minutes`() {
        val asked = now - FireRequest.LAPSE_S * 1_000 - 10 * minute
        val request = Request("a", Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), asked / 1_000)
        val latest = Latest(RequestState.RECEIVED, "Seen", "Drones", asked + minute)
        assertTrue(asks.restore(Own(request, "Drones", "PANSSARI", asked, latest)))
        assertTrue(sync())
        assertEquals(word, row("a").post.line)
        assertEquals(asked + FireRequest.LAPSE_S * 1_000, row("a").since)
        assertFalse(row("a").unread)
    }

    @Test
    fun `a lapsed request changes its line in place, and a word the Inbox may not show leaves it as it was`() {
        ask("a")
        sync(fresh = "a")
        val later = now + FireRequest.LAPSE_S * 1_000
        assertFalse(sync(later, lapsedLine = "bad\u202Eline"), "no post to make")
        assertNull(row("a").post.line)
        assertTrue(sync(later))
        assertEquals(word, row("a").post.line)
        assertFalse(row("a").unread, "a line alone stays read")
    }

    @Test
    fun `an own row's line may be longer than a plugin's, and one over its limit is cut with an ellipsis, never left off`() {
        ask("a")
        sync(fresh = "a")
        val later = now + FireRequest.LAPSE_S * 1_000
        assertTrue(sync(later, lapsedLine = "x".repeat(InboxPost.MAX_LINE + 1)))
        assertEquals("x".repeat(InboxPost.MAX_LINE + 1), row("a").post.line, "49 characters fit")
        assertTrue(sync(later, lapsedLine = "y".repeat(InboxPost.MAX_OWN_LINE)))
        assertEquals("y".repeat(InboxPost.MAX_OWN_LINE), row("a").post.line)
        assertTrue(sync(later, lapsedLine = "z".repeat(InboxPost.MAX_OWN_LINE + 1)))
        assertEquals("z".repeat(InboxPost.MAX_OWN_LINE - 1) + "…", row("a").post.line, "cut, not refused")
        assertFalse(sync(later, lapsedLine = "z".repeat(InboxPost.MAX_OWN_LINE + 40)), "the same cut")
    }

    @Test
    fun `a source's post keeps 48 characters, only ODMain's own may have more`() {
        assertFailsWith<IllegalArgumentException> {
            Post(InboxPost.UAVOPS, "a", PostKind.INFO, "T", "x".repeat(InboxPost.MAX_LINE + 1))
        }
        assertEquals(
            InboxPost.MAX_OWN_LINE,
            Post(InboxPost.ODMAIN, "a", PostKind.INFO, "T", "x".repeat(InboxPost.MAX_OWN_LINE)).line?.length,
        )
        assertFailsWith<IllegalArgumentException> {
            Post(InboxPost.ODMAIN, "a", PostKind.INFO, "T", "x".repeat(InboxPost.MAX_OWN_LINE + 1))
        }
    }

    private fun fail(id: String) {
        asks.checks.handed(listOf(FireRequest.uid(id)), Feed("tak-8443-ssl-FIRES", "FIRES"), 0)
        asks.checks.tick(Link(30_000, 0))
    }

    @Test
    fun `a request the feed did not confirm turns unread once, then back to Sent and stays read`() {
        ask("a")
        sync(fresh = "a")
        assertFalse(row("a").unread)
        assertNull(row("a").post.line)
        fail("a")
        assertTrue(sync(now + minute))
        assertEquals("FIRES did not confirm", row("a").post.line)
        assertEquals(RequestState.SENT, row("a").post.state)
        assertTrue(row("a").unread, "unread once, as it changed")
        assertFalse(sync(now + 2 * minute), "the same post changes nothing")
        inbox.markRead(listOf(key("a")))
        assertFalse(sync(now + 3 * minute))
        assertFalse(row("a").unread, "and read stays read")
        assertTrue(asks.checks.reached(FireRequest.uid("a")))
        assertTrue(sync(now + 4 * minute))
        assertNull(row("a").post.line, "back to Sent")
        assertFalse(row("a").unread, "stays read")
    }

    @Test
    fun `a request flagged and then answered shows the answer's line, unread`() {
        ask("a")
        sync(fresh = "a")
        fail("a")
        sync(now + minute)
        inbox.markRead(listOf(key("a")))
        answer("a", RequestState.RECEIVED, "Seen 1412", now + 2 * minute)
        asks.checks.reached(FireRequest.uid("a"))
        assertTrue(sync(now + 2 * minute, answered = "a"))
        assertEquals("Seen 1412", row("a").post.line)
        assertTrue(row("a").unread)
    }

    @Test
    fun `the did-not-confirm sentence is a Sent row's line whole, in Finnish with the longest feed name`() {
        ask("a")
        sync(fresh = "a")
        fail("a")
        val sentence =
            "F".repeat(Feed.MAX_NAME) + " ei vahvistanut tätä pyyntöä. Jos poistuit syötteestä, liity siihen uudelleen Data Syncissä."
        val lines = OwnLines(word, "Waiting to send", "Not sent", "Removed") { _ -> sentence }
        assertTrue(posts.sync(asks.rows(now + minute), lines, now + minute))
        assertEquals(sentence, row("a").post.line)
    }
}
