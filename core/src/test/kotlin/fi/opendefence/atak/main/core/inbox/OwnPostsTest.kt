package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.OwnRequests
import kotlin.test.Test
import kotlin.test.assertEquals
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
    ) = assertTrue(asks.apply(Answer(id, state, line, "Drones"), at))

    private fun sync(
        at: Long = now,
        fresh: String? = null,
        answered: String? = null,
        lapsedLine: String = word,
    ) = posts.sync(asks.rows(at), lapsedLine, at, fresh, answered)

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
    fun `a lapsed request changes its line in place, and a word the Inbox may not show leaves it as it was`() {
        ask("a")
        sync(fresh = "a")
        val later = now + FireRequest.LAPSE_S * 1_000
        assertFalse(sync(later, lapsedLine = "x".repeat(InboxPost.MAX_LINE + 1)), "no post to make")
        assertNull(row("a").post.line)
        assertTrue(sync(later))
        assertEquals(word, row("a").post.line)
        assertFalse(row("a").unread, "a line alone stays read")
    }
}
