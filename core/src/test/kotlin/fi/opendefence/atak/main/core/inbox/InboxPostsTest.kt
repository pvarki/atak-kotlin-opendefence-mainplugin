package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.handoff.Echoed
import fi.opendefence.atak.main.core.item.RequestState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InboxPostsTest : InboxFixture() {
    private val source = "fi.opendefence.atak.example"

    private fun post(
        id: String = "p1",
        kind: PostKind = PostKind.NEEDS,
        state: RequestState? = null,
        title: String = "Tehtävä",
        urgent: Boolean = false,
        from: String = source,
        ttlMs: Long = hour,
        tone: Tone = Tone.NONE,
    ) = Post(from, id, kind, title, state = state, urgent = urgent, ttlMs = ttlMs, tone = tone)

    private fun toneOf(id: String): Tone = (inbox.find("$source:$id") as Notice).post.tone

    private fun send(p: Post) = inbox.post(p, now)

    @Test
    fun `needs me and information go in FOR YOU, my requests in SENT, above every report`() {
        observe(enemy())
        assertEquals(Change.RAISED, send(post("a")))
        assertEquals(Change.RAISED, send(post("b", PostKind.INFO)))
        assertEquals(Change.RAISED, send(post("c", PostKind.SENT, RequestState.SENT)))
        assertEquals(listOf(Section.FOR_YOU, Section.SENT, Section.CLOSE), inbox.rows().keys.toList())
        assertEquals(listOf("$source:b", "$source:a"), keys(Section.FOR_YOU))
        assertEquals(listOf("$source:b", "$source:a", "$source:c", "u1"), inbox.unread().map { it.key })
        assertTrue(inbox.has("$source:a"))
        assertEquals("$source:a", inbox.find("$source:a")?.key)
    }

    @Test
    fun `a post that needs me stays on the badge until its source clears it`() {
        send(post("a"))
        send(post("b", PostKind.INFO))
        send(post("c", PostKind.SENT, RequestState.SENT))
        assertEquals(1, inbox.badged().size)
        assertTrue(inbox.markRead(listOf("$source:a", "$source:b")))
        assertFalse((inbox.rows()[Section.FOR_YOU].orEmpty()).any { it.unread })
        assertEquals(1, inbox.badged().size, "read, it still needs me")
        assertEquals(Change.REMOVED, inbox.clear(source, "a"))
        assertEquals(Change.IGNORED, inbox.clear(source, "a"))
        assertEquals(0, inbox.badged().size)
    }

    @Test
    fun `a new answer is unread once even when only its line changed, a plain edit is not`() {
        val sent = post("a", PostKind.SENT, RequestState.ACCEPTED).copy(line = "Drones: Tasked")
        assertEquals(Change.RAISED, send(sent))
        inbox.markRead(listOf("$source:a"))
        val launched = sent.copy(line = "Drones: Launched 1412")
        assertEquals(Change.SILENT, send(launched), "a line edit alone stays read")
        inbox.markRead(listOf("$source:a"))
        assertEquals(Change.ESCALATED, inbox.post(launched.copy(line = "Drones: Landed"), now, answered = true))
        assertTrue(
            inbox
                .rows()
                .getValue(Section.SENT)
                .single()
                .unread,
        )
        assertEquals(Change.IGNORED, inbox.post(launched.copy(line = "Drones: Landed"), now, answered = true), "the same post again")
    }

    @Test
    fun `a post with a time of its own is dated by it, a new one and a changed line alike`() {
        val earlier = now - 5 * minute
        assertEquals(Change.RAISED, inbox.post(post("a", PostKind.SENT, RequestState.SENT), now, at = earlier))
        assertEquals(earlier, inbox.find("$source:a")?.since)
        assertEquals(Change.RAISED, send(post("b", PostKind.SENT, RequestState.SENT)))
        assertEquals(now, inbox.find("$source:b")?.since, "none given: now")
        val line = post("a", PostKind.SENT, RequestState.SENT).copy(line = "Lapsed")
        assertEquals(Change.SILENT, inbox.post(line, now))
        assertEquals(earlier, inbox.find("$source:a")?.since, "a line alone keeps its time")
        val later = now - minute
        assertEquals(Change.SILENT, inbox.post(line.copy(line = "Waiting"), now, at = later))
        assertEquals(later, inbox.find("$source:a")?.since, "a time given dates a line alone too")
        assertEquals(Change.ESCALATED, inbox.post(post("a", PostKind.SENT, RequestState.ACCEPTED), now, at = earlier))
        assertEquals(earlier, inbox.find("$source:a")?.since, "and a new state")
    }

    @Test
    fun `a change of state is unread once, any other edit is in place`() {
        send(post(kind = PostKind.SENT, state = RequestState.SENT))
        inbox.markRead(listOf("$source:p1"))
        assertEquals(Change.IGNORED, send(post(kind = PostKind.SENT, state = RequestState.SENT)))
        assertEquals(Change.SILENT, send(post(kind = PostKind.SENT, state = RequestState.SENT, title = "Muutettu")))
        assertFalse(inbox.unread().any())
        assertEquals(Change.ESCALATED, send(post(kind = PostKind.SENT, state = RequestState.ACCEPTED)))
        assertTrue(inbox.unread().single().unread)
        assertEquals(Change.ESCALATED, send(post(kind = PostKind.NEEDS, state = RequestState.ACCEPTED)), "a change of kind")
    }

    @Test
    fun `an urgent post that needs me alerts, nothing else does`() {
        send(post("u", urgent = true))
        send(post("n"))
        send(post("i", PostKind.INFO, urgent = true))
        assertEquals(Level.URGENT, inbox.alert("$source:u", Change.RAISED))
        assertNull(inbox.alert("$source:u", Change.SILENT))
        assertNull(inbox.alert("$source:n", Change.RAISED))
        assertNull(inbox.alert("$source:i", Change.RAISED))
        inbox.markRead(listOf("$source:u"))
        assertNull(inbox.alert("$source:u", Change.RAISED), "read")
        assertNull(inbox.alert("nothing", Change.RAISED))
    }

    @Test
    fun `a replacing post takes the new tone and never interrupts`() {
        assertEquals(Change.RAISED, send(post("u", urgent = true, tone = Tone.URGENT)))
        assertEquals(Tone.URGENT, toneOf("u"))
        inbox.markRead(listOf("$source:u"))
        assertEquals(Change.SILENT, send(post("u", urgent = true, tone = Tone.DONE)))
        assertEquals(Tone.DONE, toneOf("u"))
        assertNull(inbox.alert("$source:u", Change.SILENT))
        assertFalse(inbox.unread().any(), "a new tone leaves a read row read")
        assertEquals(Change.SILENT, send(post("u", urgent = true)))
        assertEquals(Tone.NONE, toneOf("u"), "a post with no tone takes the tone away")
        assertEquals(Change.SILENT, send(post("u", urgent = true, tone = Tone.CHANGE)))
        assertEquals(Tone.CHANGE, toneOf("u"))
        assertEquals(1, inbox.badged().size, "the tone changes no badge")
    }

    @Test
    fun `a tone changes neither the badge, the alert nor the urgency`() {
        for (tone in Tone.entries) {
            val id = "t${tone.ordinal}"
            send(post(id, urgent = true, tone = tone))
            send(post("i$id", PostKind.INFO, urgent = true, tone = tone))
            assertEquals(Level.URGENT, inbox.alert("$source:$id", Change.RAISED), "$tone")
            assertNull(inbox.alert("$source:i$id", Change.RAISED), "$tone")
        }
        assertEquals(Tone.entries.size, inbox.badged().size)
    }

    @Test
    fun `two sources never collide`() {
        send(post("same"))
        send(post("same", from = "fi.opendefence.atak.other"))
        assertEquals(2, inbox.badged().size)
    }

    @Test
    fun `a post lapses after its lifetime, or when the clock goes back past a day`() {
        send(post("short", ttlMs = minute))
        send(post("long", ttlMs = InboxPost.TTL_MAX_MS))
        now += minute
        inbox.tick(at())
        assertFalse(inbox.has("$source:short"))
        assertTrue(inbox.has("$source:long"))
        now -= 2 * InboxPost.TTL_MAX_MS
        inbox.tick(at())
        assertFalse(inbox.has("$source:long"))
    }

    @Test
    fun `at most 50 per source, 4 sources and 10 a second from each`() {
        repeat(Inbox.MAX_POSTS_PER_SOURCE) {
            now += 200
            assertEquals(Change.RAISED, send(post("p$it")))
        }
        now += 1_000
        assertEquals(Change.IGNORED, send(post("one-more")))
        assertEquals(Change.SILENT, send(post("p0", title = "Muutettu")), "an update still lands")
        (2..4).forEach { assertEquals(Change.RAISED, send(post(from = "fi.opendefence.atak.s$it"))) }
        assertEquals(Change.IGNORED, send(post(from = "fi.opendefence.atak.s5")))
        now += 1_000
        repeat(Inbox.MAX_POSTS_PER_SECOND) { send(post("p0", title = "T$it")) }
        assertEquals(Change.IGNORED, send(post("p0", title = "Eleventh")))
        now += 1_000
        assertEquals(Change.SILENT, send(post("p0", title = "Next second")))
    }

    @Test
    fun `a flood of source ids holds four, and a clock set back locks no one out`() {
        val sent = (1..40).map { send(post(from = "fi.opendefence.atak.f$it")) }
        assertEquals(Inbox.MAX_SOURCES, sent.count { it == Change.RAISED })
        repeat(Inbox.MAX_POSTS_PER_SECOND - 1) { send(post("x$it", from = "fi.opendefence.atak.f1")) }
        assertEquals(Change.IGNORED, send(post("over", from = "fi.opendefence.atak.f1")))
        now -= 1
        assertEquals(Change.RAISED, send(post("again", from = "fi.opendefence.atak.f1")))
    }

    @Test
    fun `a source's post or clear without this start's nonce is forged, and takes no room or rate`() {
        val wrong = "a5".repeat(16)
        repeat(Inbox.MAX_POSTS_PER_SECOND * 2) {
            assertEquals(Change.IGNORED, inbox.post(Echoed(post("f$it"), wrong), TEST_NONCE, now))
        }
        assertEquals(Change.IGNORED, inbox.post(Echoed(post("none"), null), TEST_NONCE, now))
        assertEquals(Inbox.MAX_POSTS_PER_SECOND * 2 + 1, inbox.forged)
        assertFalse(inbox.has("$source:f0"))
        assertEquals(Change.RAISED, inbox.post(Echoed(post(), TEST_NONCE), TEST_NONCE, now), "no rate used up")
        assertEquals(Change.IGNORED, inbox.clear(Echoed(PostClear(source, "p1"), wrong), TEST_NONCE))
        assertTrue(inbox.has("$source:p1"))
        assertEquals(Inbox.MAX_POSTS_PER_SECOND * 2 + 2, inbox.forged)
        assertEquals(Change.REMOVED, inbox.clear(Echoed(PostClear(source, "p1"), TEST_NONCE), TEST_NONCE))
        assertEquals(Inbox.MAX_POSTS_PER_SECOND * 2 + 2, inbox.forged)
    }
}
