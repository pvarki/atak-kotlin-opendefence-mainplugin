package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The sources the tests' compiled table holds, as the fixtures in `contract/inbox/` expect. */
val TEST_SOURCES =
    listOf(
        Source("fi.opendefence.atak.example", "Example", "Esimerkki"),
        Source("fi.opendefence.atak.other", "Other", "Muu"),
    ).associateBy { it.id }

/** ODMain's nonce for this start, as the fixtures in `contract/inbox/` expect. */
val TEST_NONCE = "5a".repeat(16)

class InboxPostTest {
    private val every =
        mapOf(
            "v" to "1",
            "source" to "fi.opendefence.atak.example",
            "id" to "req-1",
            "kind" to "needs",
            "state" to "snt",
            "title" to "Tehtävä odottaa",
            "line" to "Avaa ja kuittaa",
            "sidc" to "10061000001211000000",
            "target" to "odmain-0a1b2c3d",
            "urgent" to "1",
            "ttl" to "600",
            "nonce" to TEST_NONCE,
        )
    private val least = mapOf("v" to "1", "source" to "fi.opendefence.atak.other", "id" to "a", "kind" to "info", "title" to "Huom")

    private fun parse(extras: Map<String, String>) = InboxPost.parse(extras, TEST_SOURCES)?.message

    @Test
    fun `reads every field of a post`() {
        val post = parse(every)
        val expected =
            Post(
                "fi.opendefence.atak.example",
                "req-1",
                PostKind.NEEDS,
                "Tehtävä odottaa",
                "Avaa ja kuittaa",
                RequestState.SENT,
                "10061000001211000000",
                "odmain-0a1b2c3d",
                urgent = true,
                ttlMs = 600_000,
            )
        assertEquals(expected, post)
        assertEquals("fi.opendefence.atak.example:req-1", post?.key)
    }

    @Test
    fun `fills in what a post leaves out, and clamps its lifetime to a day`() {
        val post = parse(least)
        assertEquals(Post("fi.opendefence.atak.other", "a", PostKind.INFO, "Huom"), post)
        assertEquals(InboxPost.TTL_MAX_MS, post?.ttlMs)
        assertFalse(post!!.urgent)
        assertEquals(InboxPost.TTL_MAX_MS, parse(least + ("ttl" to "999999999"))?.ttlMs)
        assertEquals(1_000, parse(least + ("ttl" to "1"))?.ttlMs)
        assertEquals(RequestState.ACCEPTED, parse(least + ("kind" to "sent") + ("state" to "acc"))?.state)
    }

    @Test
    fun `one bad field drops the whole post`() {
        listOf(
            "v" to "2",
            "source" to "fi.opendefence.atak.unknown",
            "id" to "a b",
            "kind" to "order",
            "state" to "ok",
            "title" to "A".repeat(33),
            "title" to "Tank ‮knat",
            "line" to "B".repeat(49),
            "line" to "a‍b",
            "sidc" to "1006100000121100000",
            "target" to "odmain 1",
            "urgent" to "yes",
            "ttl" to "0",
            "ttl" to "1000000000",
        ).forEach { assertNull(parse(every + it), "$it") }
        listOf("v", "source", "id", "kind", "title").forEach { assertNull(parse(every - it), "no $it") }
        assertNull(parse(least + ("kind" to "sent")), "a sent request without its state")
    }

    @Test
    fun `a value over 64 characters drops the post, unless no one reads its key`() {
        assertNull(parse(every + ("id" to "i".repeat(65))))
        assertEquals(parse(least), parse(least + ("colour" to "‮" + "x".repeat(100))))
    }

    @Test
    fun `nothing posts as ODMain, and nothing posts while the table is empty`() {
        val odmain = Source(InboxPost.ODMAIN, "ODMain", "ODMain")
        assertNull(InboxPost.parse(least + ("source" to InboxPost.ODMAIN), TEST_SOURCES + (odmain.id to odmain)))
        assertNull(InboxPost.parse(least))
        assertNull(InboxPost.parseClear(clear + ("source" to InboxPost.ODMAIN), TEST_SOURCES + (odmain.id to odmain)))
        assertNull(InboxPost.parseClear(clear))
        assertTrue(InboxPost.SOURCES.isEmpty())
    }

    @Test
    fun `the echoed nonce passes on as it came, for the Inbox to refuse as forged`() {
        assertEquals(TEST_NONCE, InboxPost.parse(every, TEST_SOURCES)?.nonce)
        assertEquals(null, InboxPost.parse(least, TEST_SOURCES)?.nonce)
        assertEquals("wrong", InboxPost.parse(least + ("nonce" to "wrong"), TEST_SOURCES)?.nonce)
        assertNull(parse(every + ("nonce" to "n".repeat(65))), "over-long, it is malformed")
        assertNull(parse(every + ("nonce" to "a\u202Eb")), "with a bidi override, it is malformed")
    }

    private val clear = mapOf("v" to "1", "source" to "fi.opendefence.atak.example", "id" to "req-1", "nonce" to TEST_NONCE)

    @Test
    fun `reads a clear and the nonce it echoes`() {
        val cleared = InboxPost.parseClear(clear, TEST_SOURCES)
        assertEquals(PostClear("fi.opendefence.atak.example", "req-1"), cleared?.message)
        assertEquals(TEST_NONCE, cleared?.nonce)
        assertEquals(null, InboxPost.parseClear(clear - "nonce", TEST_SOURCES)?.nonce)
        listOf("v" to "2", "source" to "fi.opendefence.atak.unknown", "id" to "a b", "nonce" to "n".repeat(65)).forEach {
            assertNull(InboxPost.parseClear(clear + it, TEST_SOURCES), "$it")
        }
        listOf("v", "source", "id").forEach { assertNull(InboxPost.parseClear(clear - it, TEST_SOURCES), "no $it") }
    }

    @Test
    fun `a table with a bad source refuses rather than throws`() {
        val example = TEST_SOURCES.values.first()
        assertNull(InboxPost.parse(least + ("source" to "Not.A.Source"), mapOf("Not.A.Source" to example)))
    }

    @Test
    fun `ODMain's own request maps onto a sent row`() {
        val request = Request("r1", Topic("example"), "odmain-0a1b2c3d", "fi.example.atak.drones")
        val post = InboxPost.of(request, RequestState.RECEIVED, "Pyyntö")
        assertEquals(PostKind.SENT, post.kind)
        assertEquals("${InboxPost.ODMAIN}:r1", post.key)
        assertEquals("odmain-0a1b2c3d", post.target)
        assertEquals(RequestState.RECEIVED, post.state)
    }

    @Test
    fun `a post and a source check themselves`() {
        assertFailsWith<IllegalArgumentException> { Post("fi.example.atak", "x", PostKind.SENT, "No state") }
        assertFailsWith<IllegalArgumentException> { Post("fi.example.atak", "x", PostKind.INFO, "A".repeat(33)) }
        assertFailsWith<IllegalArgumentException> { Post("fi.example.atak", "x", PostKind.INFO, "T", ttlMs = 0) }
        assertFailsWith<IllegalArgumentException> { Post("fi.example.atak", "x", PostKind.INFO, "T", sidc = "1") }
        assertFailsWith<IllegalArgumentException> { Post("fi.example.atak", "x", PostKind.INFO, "T", target = "a b") }
        assertFailsWith<IllegalArgumentException> { Post("fi.example.atak", "x", PostKind.INFO, "T", line = "") }
        assertFailsWith<IllegalArgumentException> { Post("fi", "x", PostKind.INFO, "T") }
        assertFailsWith<IllegalArgumentException> { Source("fi.example.atak", "", "Muu") }
    }
}
