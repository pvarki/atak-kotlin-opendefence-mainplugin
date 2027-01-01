package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Post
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
    private val lines = OwnLines("Lapsed", "Waiting to send", "Not sent", "Removed") { "$it did not confirm" }
    private val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
    private val onMap: (String) -> Boolean = { true }

    private fun request(
        id: String,
        asked: Long? = now / 1_000,
    ) = Request(id, Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", listOf("recon"), asked)

    // An answer made at [at], as the tests say, when the clock here is far ahead of it: [OwnRequests.apply] clamps to the clock.
    private fun OwnRequests.apply(
        answer: Answer,
        at: Long,
    ) = apply(answer, at, Long.MAX_VALUE)

    // Every feed's server up, as the tests say unless they say other.
    private fun OwnRequests.take(
        writable: Set<Feed>,
        onMap: (String) -> Boolean,
        now: Long,
    ) = take(writable, { true }, onMap, now)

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
    fun `an answer is dated no later than the clock here, so a clock far ahead blocks no later answer`() {
        own.add(request("a"), "Drones", "A", now)
        val ahead = now + 2 * InboxPost.TTL_MAX_MS // a forged rcv, or a phone whose clock is two days ahead
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Forged"), ahead, now + 1_000))
        assertEquals(now + 1_000, own["a"]?.latest?.at, "the clock here")
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Assigned 1J"), now + 1_500, now + 2_000), "a genuine rcv after it")
        assertEquals("Assigned 1J", own["a"]?.latest?.line)
        assertEquals(0, HeldText.parse(HeldText.format(HeldAnswers(), own.kept), now + 2_000).skipped, "what is kept is read back")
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
        assertFalse(own.apply(answer("a", RequestState.RECEIVED), now + 2), "no newer than the acc")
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
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Late"), now + 20), "no newer than the acc")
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
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Late"), now + 30), "no newer than the acc")
    }

    @Test
    fun `rcv after acc opens a request again, so a reassignment reaches its row and it can lapse again`() {
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 1J"), now + 1_000)
        assertFalse(own.apply(answer("a", RequestState.RECEIVED, line = "Old"), now + 1_000), "no newer than the acc")
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Aborted, open again"), now + 2_000))
        assertEquals(RequestState.RECEIVED, own["a"]?.state)
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Assigned 2J"), now + 3_000))
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 1J"), now + 1_000), "the old acc again")
        assertEquals("Assigned 2J", line("a"))
        assertEquals(setOf("a"), own.lapsed(now + FireRequest.LAPSE_S * 1_000))
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED, line = "Launched"), now + 4_000))
        assertEquals("Launched", line("a"))
        assertEquals(emptySet(), own.lapsed(now + FireRequest.LAPSE_S * 1_000))
    }

    @Test
    fun `an answer made no later than the reopened acc is dropped, after a new acc too`() {
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 1J"), now + 5_000)
        own.apply(answer("a", RequestState.RECEIVED, line = "Aborted, open again"), now + 11_000)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 2J"), now + 12_000)
        assertFalse(own.apply(answer("a", RequestState.DONE, line = "Done"), now + 5_000), "made with the old acc")
        assertEquals("Assigned 2J", line("a"))
    }

    @Test
    fun `a request opened again after its 120 minutes reads Lapsed until a new acc`() {
        val end = now + FireRequest.LAPSE_S * 1_000
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 1J"), now + 1_000)
        assertTrue(own.apply(answer("a", RequestState.RECEIVED, line = "Aborted, open again"), end + 1_000))
        assertEquals("Lapsed", line("a", end + 2_000))
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 2J"), end + 3_000))
        assertEquals("Assigned 2J", line("a", end + 4_000))
    }

    @Test
    fun `an acc made before the rcv that opened a request again is dropped, though it was never seen`() {
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 1J"), now + 5_000)
        own.apply(answer("a", RequestState.RECEIVED, line = "Aborted, open again"), now + 11_000)
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED, line = "Launched"), now + 10_000), "held offline")
        assertEquals("Aborted, open again", line("a"))
        assertTrue(own.apply(answer("a", RequestState.ACCEPTED, line = "Assigned 2J"), now + 12_000))
        assertEquals("Assigned 2J", line("a"))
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
        val post = assertNotNull(own.rows(now)[1].post(lines))
        assertEquals(InboxPost.ODMAIN, post.source)
        assertEquals(PostKind.SENT, post.kind)
        assertEquals("Drones: NEW", post.title)
        assertEquals(RequestState.SENT, post.state)
        assertNull(post.line, "no answer yet: the state word stands")
        assertEquals("odmain-enemy-3", post.target)
        assertEquals("Air: TIE", own.rows(now)[0].post(lines)?.title, "each row reads its own plugin's label")
    }

    @Test
    fun `a row shows the latest line alone, or Lapsed`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Launched 1412", by = "Drones"), now + 1_000)
        val rows = own.rows(now + 2_000).associateBy { it.own.request.id }
        assertEquals("Launched 1412", rows.getValue("a").post(lines)?.line)
        assertEquals(RequestState.ACCEPTED, rows.getValue("a").post(lines)?.state)
        val end = now + FireRequest.LAPSE_S * 1_000
        val later = own.rows(end).associateBy { it.own.request.id }
        assertTrue(later.getValue("b").lapsed)
        assertFalse(later.getValue("a").lapsed)
        assertEquals("Lapsed", later.getValue("b").post(lines)?.line)
        assertNull(
            later.getValue("b").post(OwnLines("bad‮line", "Waiting to send", "Not sent", "Removed") { "$it did not confirm" }),
            "a word the Inbox may not show makes no post",
        )
    }

    @Test
    fun `the longest line fits a row whole`() {
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "L".repeat(48), by = "B".repeat(24)), now + 1)
        val line =
            own
                .rows(now)
                .single()
                .post(lines)
                ?.line
        assertEquals("L".repeat(InboxPost.MAX_LINE), line)
    }

    private fun failed(id: String) {
        own.checks.handed(listOf(FireRequest.uid(id)), fires, 0)
        own.checks.tick(Link(30_000, 0))
    }

    @Test
    fun `a request its feed did not confirm says so on its row`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        failed("a")
        assertEquals("FIRES", own.unconfirmed("a", now)?.name)
        assertNull(own.unconfirmed("b", now), "not checked")
        val rows = own.rows(now).associateBy { it.own.request.id }
        assertEquals("FIRES", rows.getValue("a").unconfirmed)
        assertEquals("FIRES did not confirm", rows.getValue("a").post(lines)?.line)
        assertEquals(RequestState.SENT, rows.getValue("a").post(lines)?.state)
        assertNull(rows.getValue("b").unconfirmed)
        assertNull(rows.getValue("b").post(lines)?.line)
    }

    @Test
    fun `removed and lapsed come above did not confirm, and one that waits or never went is never flagged`() {
        val tags = FeedTags()
        own.add(request("a"), "Drones", "A", now)
        own.add(request("held"), "Drones", "H", now)
        assertTrue(own.restore(Own(request("never"), "Drones", "N", now, phase = Phase.Unsent)))
        failed("a")
        failed("held")
        failed("never")
        own.hold("held", fires)
        assertNull(own.unconfirmed("held", now), "it waits for a server")
        assertNull(own.unconfirmed("never", now), "it never went")
        assertEquals("Waiting to send", line("held"))
        assertEquals("Not sent", line("never"))
        read(tags, ContentKind.REMOVED, "a")
        assertTrue(own.leftFeed(tags, "FIRES"))
        assertNull(own.unconfirmed("a", now), "it left its feed")
        assertEquals("Removed", line("a"))
        val row = OwnRow(assertNotNull(own["a"]), lapsed = false, unconfirmed = "FIRES")
        assertEquals("Removed", row.post(lines)?.line, "even if the check says so")
        assertEquals("Lapsed", row.copy(own = row.own.copy(phase = Phase.Went), lapsed = true).post(lines)?.line)
    }

    @Test
    fun `a lapsed request is not flagged, and did not confirm comes above an answer's line until the feed is known to have it`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.apply(answer("a", RequestState.RECEIVED, line = "Seen"), now + 1_000)
        failed("a")
        failed("b")
        assertEquals("FIRES did not confirm", line("a"))
        assertTrue(own.checks.reached(FireRequest.uid("a")))
        assertEquals("Seen", line("a"), "the answer's line again")
        val end = now + FireRequest.LAPSE_S * 1_000
        assertNull(own.unconfirmed("b", end), "Try again is pointless once it lapsed")
        assertEquals(
            "Lapsed",
            own
                .rows(end)
                .single { it.own.request.id == "b" }
                .post(lines)
                ?.line,
        )
    }

    @Test
    fun `an own line is cut with an ellipsis at its own limit, never left off`() {
        own.add(request("a"), "Drones", "A", now)
        failed("a")
        val row = own.rows(now).single()
        val fits = row.post(lines.copy(unconfirmed = { "x".repeat(InboxPost.MAX_LINE + 1) }))
        assertEquals("x".repeat(InboxPost.MAX_LINE + 1), fits?.line, "49 characters fit an own row, not a plugin's")
        val whole = row.post(lines.copy(unconfirmed = { "x".repeat(InboxPost.MAX_OWN_LINE) }))
        assertEquals("x".repeat(InboxPost.MAX_OWN_LINE), whole?.line)
        val cut = row.post(lines.copy(unconfirmed = { "x".repeat(InboxPost.MAX_OWN_LINE + 1) }))
        assertEquals("x".repeat(InboxPost.MAX_OWN_LINE - 1) + "…", cut?.line)
        assertNull(row.post(lines.copy(unconfirmed = { "bad\u202Eline" })), "a word the Inbox may not show makes no post")
    }

    @Test
    fun `the did-not-confirm sentence fits a row whole, in both languages, with the longest feed name`() {
        val english = "%s did not confirm this request. If you left it, join it again in Data Sync."
        val finnish = "%s ei vahvistanut tätä pyyntöä. Jos poistuit syötteestä, liity siihen uudelleen Data Syncissä."
        val name = "F".repeat(Feed.MAX_NAME)
        own.add(request("a"), "Drones", "A", now)
        for (sentence in listOf(english, finnish)) {
            val words = sentence.replace("%s", name)
            val row = OwnRow(assertNotNull(own["a"]), lapsed = false, unconfirmed = name)
            assertEquals(words, row.post(lines.copy(unconfirmed = { sentence.replace("%s", it) }))?.line)
            assertTrue(words.length <= InboxPost.MAX_OWN_LINE, "${words.length}")
        }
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
    fun `a request made while no server is connected waits, and its row says so`() {
        own.add(request("a"), "Drones", "A", now)
        assertTrue(own.hold("a", fires))
        assertFalse(own.hold("nobody", fires), "not made here")
        val post = assertNotNull(own.rows(now).single().post(lines))
        assertEquals("Waiting to send", post.line)
        assertEquals(RequestState.SENT, post.state)
        assertEquals(listOf("a"), own.waiting.map { it.request.id })
        assertEquals(Phase.Waiting(fires), own["a"]?.phase)
    }

    @Test
    fun `a held request never lapses, and past its 120 minutes its row says Not sent while it waits`() {
        own.add(request("a"), "Drones", "A", now)
        own.hold("a", fires)
        val end = now + FireRequest.LAPSE_S * 1_000
        assertEquals(
            "Waiting to send",
            own
                .rows(end - 1)
                .single()
                .post(lines)
                ?.line,
            "a millisecond short of it",
        )
        for (late in listOf(end, end + 1)) {
            assertEquals(emptySet(), own.lapsed(late), "it never reached a plugin: it does not lapse")
            assertFalse(own.rows(late).single().lapsed)
            assertEquals(
                "Not sent",
                own
                    .rows(late)
                    .single()
                    .post(lines)
                    ?.line,
                "never sent, though it still waits",
            )
        }
        assertEquals(listOf("a"), own.waiting.map { it.request.id }, "the next wait for a server settles it")
    }

    @Test
    fun `a held request is expired from its 120th minute, and waits only until then`() {
        val held = Own(request("a"), "Drones", "A", now, phase = Phase.Waiting(fires))
        val end = now + FireRequest.LAPSE_S * 1_000
        assertFalse(held.expired(end - 1))
        assertTrue(held.expired(end))
        assertFalse(held.copy(phase = Phase.Went).expired(end), "one that went is not held")
        assertFalse(held.copy(phase = Phase.Unsent).expired(end), "nor one settled")
        assertTrue(held.waits(end - 1))
        assertFalse(held.waits(end), "past its 120 minutes it waits no more, and never goes")
        assertFalse(held.copy(phase = Phase.Went).waits(end - 1), "one that went waits for nothing")
        assertTrue(own.restore(held))
        assertFalse(own.rows(end - 1).single().expired)
        assertTrue(own.rows(end).single().expired)
    }

    private fun carriers(
        kind: ContentKind,
        vararg ids: String,
        uids: List<String> = ids.map(FireRequest::uid),
    ) = FeedChange("FIRES", null, uids.map { ContentChange(kind, it, "ANDROID-me", null, null) })

    // What my feed's history said of [ids], read at [now]: the only word that takes a request off its feed.
    private fun read(
        tags: FeedTags,
        kind: ContentKind,
        vararg ids: String,
        uids: List<String> = ids.map(FireRequest::uid),
    ) = tags.listed("FIRES", carriers(kind, uids = uids).changes.map { HistoryRow(it, 10) }, now)

    private fun post(
        id: String,
        at: Long = now,
    ): Post? {
        val row = own.rows(at).single { it.own.request.id == id }
        return row.post(lines)
    }

    private fun line(
        id: String,
        at: Long = now,
    ) = post(id, at)?.line

    @Test
    fun `a request whose carrier left the feed reads Removed until a newer answer, and ends a day after its asking`() {
        val tags = FeedTags()
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Planned: Recon 5, 302108BDEC2026–2140"), now + 1_000)
        read(tags, ContentKind.ADDED, "a", "b")
        assertFalse(own.leftFeed(tags, "FIRES"), "in its feed")
        assertEquals("Planned: Recon 5, 302108BDEC2026–2140", line("a"))
        read(tags, ContentKind.REMOVED, "a")
        assertTrue(own.leftFeed(tags, "FIRES"))
        assertEquals("Removed", line("a"))
        assertNull(line("b"), "the other stays as it was")
        assertEquals(RequestState.ACCEPTED, post("a")?.state)
        assertFalse(own.leftFeed(tags, "FIRES"), "once")
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED, line = "Planned"), now + 1_000), "the same answer again")
        assertEquals("Removed", line("a"))
        assertTrue(own.apply(answer("a", RequestState.DONE, line = "Landed"), now + 6_000))
        assertEquals("Landed", line("a"), "a newer answer is the row's line again")
        assertFalse(own.leftFeed(tags, "FIRES"), "the history still says removed")
        assertEquals("Landed", line("a"))
        assertEquals(2, own.rows(now + InboxPost.TTL_MAX_MS - 1).size)
        assertEquals(emptyList(), own.rows(now + InboxPost.TTL_MAX_MS), "a day after its asking, as any row")
    }

    @Test
    fun `a change notice alone never takes a request off its feed, only my feed's history does`() {
        val tags = FeedTags()
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Launched 1412"), now + 1_000)
        tags.note(carriers(ContentKind.REMOVED, "a"), now + 2_000)
        assertFalse(own.leftFeed(tags, "FIRES"), "any member of the feed can send a notice")
        assertEquals("Launched 1412", line("a"))
        read(tags, ContentKind.REMOVED, "a")
        assertTrue(own.leftFeed(tags, "FIRES"))
        assertEquals("Removed", line("a"))
        own.add(request("b"), "Drones", "B", now)
        read(tags, ContentKind.ADDED, "b")
        assertFalse(own.leftFeed(tags, "FIRES"), "an add says nothing of a removal")
    }

    @Test
    fun `a removal in another feed's history leaves the row as it was`() {
        val tags = FeedTags()
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Launched 1412"), now + 1_000)
        // A member of OBS adds the carrier's uid there and removes it again: the history of OBS says so, in OBS.
        tags.listed("OBS", carriers(ContentKind.REMOVED, "a").changes.map { HistoryRow(it, 10) }, now)
        assertFalse(own.leftFeed(tags, "FIRES"))
        assertEquals("Launched 1412", line("a"))
        read(tags, ContentKind.REMOVED, "a")
        assertTrue(own.leftFeed(tags, "FIRES"), "its own feed's history does")
        assertEquals("Removed", line("a"))
    }

    @Test
    fun `a removal that is not of a request made here, or of one that went nowhere, changes no row`() {
        val tags = FeedTags()
        own.add(request("a"), "Drones", "A", now)
        own.add(request("held"), "Drones", "H", now)
        own.hold("held", fires)
        assertTrue(own.restore(Own(request("unsent"), "Drones", "U", now, phase = Phase.Unsent)))
        read(tags, ContentKind.REMOVED, uids = listOf(FireRequest.uid("someone-elses"), "odmain-a", "a"))
        read(tags, ContentKind.REMOVED, "held", "unsent")
        assertFalse(own.leftFeed(tags, "FIRES"))
        assertEquals("Waiting to send", line("held"), "it never reached the feed")
        assertEquals("Not sent", line("unsent"))
        assertNull(line("a"), "a mark's uid, or one without the prefix, is no carrier of it")
    }

    @Test
    fun `after the wait, a held request goes to its feed and is a Sent row again`() {
        own.add(request("a"), "Drones", "A", now)
        own.hold("a", fires)
        val went = own.take(setOf(fires), onMap, now + 20_000)
        assertEquals(mapOf(fires to listOf("a")), went.mapValues { (_, own) -> own.map { it.request.id } })
        assertEquals(Phase.Went, went.getValue(fires).single().phase)
        assertTrue(own.waiting.isEmpty())
        assertNull(
            own
                .rows(now + 20_000)
                .single()
                .post(lines)
                ?.line,
            "the state word stands",
        )
        assertEquals(emptyMap(), own.take(setOf(fires), onMap, now + 30_000), "it goes once")
    }

    @Test
    fun `a held request whose feed's server is down keeps waiting, and goes once it is up`() {
        val plan = Feed("tak2-8443-ssl-PLAN", "PLAN")
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.hold("a", fires)
        own.hold("b", plan)
        val went = own.take(setOf(fires, plan), { it == fires }, onMap, now + 20_000)
        assertEquals(mapOf(fires to listOf("a")), went.mapValues { (_, own) -> own.map { it.request.id } })
        assertEquals(listOf("b"), own.waiting.map { it.request.id }, "still waiting")
        assertEquals("Waiting to send", line("b"))
        val later = own.take(setOf(fires, plan), { true }, onMap, now + 30_000)
        assertEquals(mapOf(plan to listOf("b")), later.mapValues { (_, own) -> own.map { it.request.id } })
    }

    @Test
    fun `a held request whose feed is neither ready nor writable keeps waiting, its server being only down`() {
        own.add(request("a"), "Drones", "A", now)
        own.hold("a", fires)
        assertEquals(emptyMap(), own.take(emptySet(), { false }, onMap, now + 20_000))
        assertEquals(listOf("a"), own.waiting.map { it.request.id }, "Data Sync lists no feed while its server is down")
        assertEquals(emptyMap(), own.take(emptySet(), { true }, onMap, now + 30_000))
        assertEquals(Phase.Unsent, own["a"]?.phase, "with its server up, an unlisted feed is the end of it")
    }

    @Test
    fun `a request no notice confirmed while its feed's server was down marks no feed as left`() {
        val remote = Feed("b.example-8443-ssl-FIRES", "FIRES")
        val up = listOf("a.example:8443:ssl") // only the server of another feed is connected
        val reach = FeedReach { it.serverUp(up) }
        own.add(request("a"), "Drones", "A", now)
        own.checks.handed(listOf(FireRequest.uid("a")), remote, 0)
        own.checks.tick(Link(now = MyMarks.TIMEOUT_MS, since = 0)) { reach.unconfirmed(it) }
        assertEquals(remote, own.unconfirmed("a", now), "flagged: nothing confirmed it")
        assertEquals(emptySet(), reach.left(listOf(remote)), "but a feed whose server is down is not one that was left")
    }

    @Test
    fun `a held request whose feed is not writable, or whose lapse passed, is never sent`() {
        own.add(request("a"), "Drones", "A", now)
        own.hold("a", fires)
        assertEquals(emptyMap(), own.take(emptySet(), onMap, now + 20_000), "no feed")
        assertEquals(
            "Not sent",
            own
                .rows(now + 20_000)
                .single()
                .post(lines)
                ?.line,
        )
        own.add(request("b"), "Drones", "B", now)
        own.hold("b", fires)
        val late = now + FireRequest.LAPSE_S * 1_000
        assertEquals(emptyMap(), own.take(setOf(fires), onMap, late), "its 120 minutes passed while it waited")
        assertEquals(setOf("a", "b"), own.rows(late).filter { it.own.phase == Phase.Unsent }.mapTo(HashSet()) { it.own.request.id })
        assertTrue(own.rows(late).all { it.post(lines)?.line == "Not sent" })
        assertEquals(emptySet(), own.lapsed(late + 1_000), "a request never sent does not lapse")
        assertTrue(own.waiting.isEmpty())
    }

    @Test
    fun `a held request past 120 minutes reads Not sent though its carrier left, an earlier one is taken back`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b", asked = now / 1_000 + 600), "Drones", "B", now)
        own.hold("a", fires)
        own.hold("b", fires)
        val at = now + FireRequest.LAPSE_S * 1_000
        assertEquals(emptyMap(), own.take(setOf(fires), { false }, at))
        assertEquals(listOf("a"), own.rows(at).map { it.own.request.id }, "b was in time: taken back, no row")
        assertEquals(
            "Not sent",
            own
                .rows(at)
                .single()
                .post(lines)
                ?.line,
            "a was not: the user sees what happened",
        )
        assertFalse(own.has("b"))
        assertTrue(own.waiting.isEmpty())
    }

    @Test
    fun `a held request whose carrier left the map is taken back`() {
        own.add(request("a"), "Drones", "A", now)
        own.hold("a", fires)
        assertEquals(emptyMap(), own.take(setOf(fires), { false }, now + 20_000))
        assertFalse(own.has("a"))
        assertEquals(emptyList(), own.rows(now + 20_000))
    }

    @Test
    fun `a cancelled request is taken back and never goes`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.add(request("c"), "Drones", "C", now)
        own.hold("a", fires)
        own.hold("c", fires)
        assertTrue(own.cancel("a"))
        assertFalse(own.has("a"))
        assertEquals(listOf("c", "b"), own.rows(now).map { it.own.request.id })
        assertFalse(own.cancel("a"), "a second time")
        assertFalse(own.cancel("b"), "one that never waited")
        assertEquals(listOf("c"), own.take(setOf(fires), onMap, now + 20_000).getValue(fires).map { it.request.id }, "a is not among them")
        assertFalse(own.cancel("c"), "one that went")
        assertTrue(own.has("c"))
    }

    @Test
    fun `an answer counts only for a request that went`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.hold("a", fires)
        own.hold("b", fires)
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED), now), "held")
        own.take(emptySet(), onMap, now + 20_000)
        assertFalse(own.apply(answer("a", RequestState.ACCEPTED), now), "never sent")
        own.add(request("c"), "Drones", "C", now)
        own.hold("c", fires)
        own.take(setOf(fires), onMap, now + 20_000)
        assertTrue(own.apply(answer("c", RequestState.ACCEPTED), now), "went")
    }

    @Test
    fun `a held request pushed out over the limit is counted`() {
        val pushed =
            (0..OwnRequests.MAX_ROWS).map {
                val out = own.add(request("r$it", asked = now / 1_000 + it), "Drones", "N$it", now + it * 1_000L)
                if (it == 0) own.hold("r0", fires)
                out
            }
        assertEquals(List(OwnRequests.MAX_ROWS) { 0 } + 1, pushed, "only the last add pushed one out, and it was held")
        assertFalse(own.has("r0"))
        assertEquals(0, own.add(request("more", asked = now / 1_000 + 99), "Drones", "N", now + 99_000), "r1 was not held")
        assertTrue(own.waiting.isEmpty())
    }

    @Test
    fun `a held request read back at start is restored once`() {
        val held = Own(request("a"), "Drones", "A", now, phase = Phase.Waiting(fires))
        assertTrue(own.restore(held))
        assertFalse(own.restore(held), "known already")
        assertEquals(listOf(held), own.waiting)
        assertEquals(
            "Waiting to send",
            own
                .rows(now)
                .single()
                .post(lines)
                ?.line,
        )
        (1 until OwnRequests.MAX_ROWS).forEach { assertTrue(own.restore(held.copy(request = request("r$it")))) }
        assertFalse(own.restore(held.copy(request = request("over"))), "over the limit")
    }

    @Test
    fun `a row read back at start says so, and is dated by what it last did`() {
        val back = Own(request("a"), "Drones", "A", now, phase = Phase.Waiting(fires))
        val answered = Own(request("b"), "Drones", "B", now, latest = Latest(RequestState.ACCEPTED, "Tasked", "Drones", now + 5_000))
        val plain = Own(request("c"), "Drones", "C", now)
        own.restore(back)
        own.restore(answered)
        own.add(request("d"), "Drones", "D", now)
        val rows = own.rows(now + 10_000).associateBy { it.own.request.id }
        assertTrue(rows.getValue("a").restored && rows.getValue("b").restored)
        assertFalse(rows.getValue("d").restored, "made in this run")
        assertEquals(now, rows.getValue("a").at(false), "it waits: when it was asked")
        assertEquals(now, rows.getValue("a").at(true))
        assertEquals(now + 5_000, rows.getValue("b").at(true), "back: its latest answer")
        assertNull(rows.getValue("b").at(false), "in this run it is dated when it is posted")
        assertNull(rows.getValue("d").at(false))
        assertEquals(now, rows.getValue("d").at(true), "back, with no answer: its asking")
        assertEquals(now, OwnRow(plain, lapsed = false, restored = true).at(true))
    }

    @Test
    fun `a waiting request past its 120 minutes is dated by its asking only when it is back`() {
        own.restore(Own(request("a"), "Drones", "A", now, phase = Phase.Waiting(fires)))
        val row = own.rows(now + FireRequest.LAPSE_S * 1_000).single()
        assertTrue(row.expired)
        assertNull(row.at(false), "it reads Not sent from that minute, dated when posted")
        assertEquals(now, row.at(true))
    }

    @Test
    fun `a request that went is kept over a restart with its answer, one that never went is not`() {
        own.add(request("a"), "Drones", "A", now)
        own.add(request("b"), "Drones", "B", now)
        own.add(request("c"), "Drones", "C", now)
        own.add(request("d"), "Drones", "D", now)
        own.hold("b", fires)
        own.hold("c", fires)
        own.take(emptySet(), onMap, now + 20_000) // b and c wait: c is not in writable, so it never goes
        own.hold("d", fires)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Tasked 1J"), now + 1_000)
        assertEquals(listOf("a", "d"), own.kept.map { it.request.id }, "b and c never went")
        assertEquals(listOf("d"), own.waiting.map { it.request.id })
    }

    @Test
    fun `a request that went comes back after a restart as this device's own, with the row it had`() {
        own.add(request("a"), "Drones", "PANSSARI", now)
        own.add(request("b"), "Drones", "B", now + 1_000)
        own.apply(answer("a", RequestState.ACCEPTED, line = "Tasked 1J"), now + 5_000)
        own.hold("b", fires)
        val later = now + 10 * 60_000
        val before = own.rows(later).map { it.post(lines) }
        val text = HeldText.format(HeldAnswers(), own.kept)
        val back = OwnRequests()
        val parsed = HeldText.parse(text, later)
        assertEquals(0, parsed.skipped)
        parsed.value.requests.forEach { assertTrue(back.restore(it)) }
        assertTrue(back.has("a") && back.has("b"))
        assertEquals(RequestState.ACCEPTED, back["a"]?.state)
        assertEquals(Latest(RequestState.ACCEPTED, "Tasked 1J", "Drones", now + 5_000), back["a"]?.latest)
        assertEquals(Phase.Went, back["a"]?.phase, "it went: a plugin is handed it as it arrives, mine")
        assertEquals(Phase.Waiting(fires), back["b"]?.phase, "it still waits")
        assertEquals(before, back.rows(later).map { it.post(lines) }, "the rows read as they did")
        assertFalse(back.apply(answer("a", RequestState.REJECTED), later), "a new answer takes the same rules")
        assertTrue(back.apply(answer("a", RequestState.DONE, line = "Landed"), later))
    }

    @Test
    fun `a request that went reads Lapsed from the end of its 120 minutes, not from the time of its last answer`() {
        own.add(request("a"), "Drones", "A", now)
        own.apply(answer("a", RequestState.RECEIVED, line = "Seen"), now + 5 * 60_000)
        val end = now + FireRequest.LAPSE_S * 1_000
        val row = own.rows(end).single()
        assertTrue(row.lapsed)
        assertEquals(end, row.at(false), "from its asking")
        assertEquals(end, row.at(true), "also when it is back")
        val gone = own.rows(end - 1).single()
        assertFalse(gone.lapsed)
        assertNull(gone.at(false), "before the end it is dated when it is posted")
        assertEquals(now + 5 * 60_000, gone.at(true), "back, not yet lapsed: its latest answer")
        val removed = OwnRow(own["a"]!!.copy(phase = Phase.Removed), lapsed = true)
        assertNull(removed.at(false), "a row that reads Removed is not dated by the lapse")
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
