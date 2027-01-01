package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresRegistry
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeldTextTest {
    private val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
    private val plan = Feed("tak-8443-ssl-PLAN", "PLAN")
    private val one = "odmain-ans-r1-1a2b3c4d"
    private val two = "odmain-ans-r2-1a2b3c4d"
    private val now = 1_792_490_400_000L
    private val asked = now - 60_000
    private val launched = Answer("r1", RequestState.ACCEPTED, "Launched 1412", "Drones")
    private val landed = Answer("r2", RequestState.DONE, "Landed", "Drones")

    private fun parse(text: String?) = HeldText.parse(text, now)

    private fun line(
        uid: String = one,
        contact: String = fires.contactUid,
        name: String = fires.name,
        fields: String = "ans|r1|acc|Launched 1412|Drones",
    ) = "A|$uid|$contact|$name|$fields"

    // A request line as the file holds it, one field changed when [at] is given.
    private fun rline(
        at: Int? = null,
        value: String = "",
    ) = listOf(
        "R",
        "r1",
        "fires",
        "odmain-enemy-3",
        "fi.example.atak.drones",
        "recon,fast",
        "$asked",
        "k-j1",
        "1",
        fires.contactUid,
        "FIRES",
        "Drones",
        "PANSSARI",
    ).toMutableList().also { if (at != null) it[at] = value }.joinToString("|")

    private fun request(
        id: String = "r1",
        x: List<String> = listOf("recon", "fast"),
        at: Long = asked,
        unit: String? = "k-j1",
        area: Boolean = true,
        name: String = "PANSSARI",
        feed: Feed = fires,
    ) = Own(
        Request(id, Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", x, at / 1_000, unit, area),
        "Drones",
        name,
        at,
        phase = Phase.Waiting(feed),
    )

    private val tasked = Latest(RequestState.ACCEPTED, "Tasked 1J", "Drones", asked + 5_000)

    // A line for a request that went, as the file holds it, one field changed when [at] is given.
    private fun sline(
        at: Int? = null,
        value: String = "",
    ) = listOf(
        "S",
        "r1",
        "fires",
        "odmain-enemy-3",
        "fi.example.atak.drones",
        "recon,fast",
        "$asked",
        "k-j1",
        "1",
        "Drones",
        "PANSSARI",
        "acc",
        "Tasked 1J",
        "Drones",
        "${asked + 5_000}",
        "1",
    ).toMutableList().also { if (at != null) it[at] = value }.joinToString("|")

    private fun went(
        id: String = "r1",
        at: Long = asked,
        latest: Latest? = tasked,
        removed: Boolean = false,
    ) = request(id = id, at = at).copy(latest = latest, phase = if (removed) Phase.Removed else Phase.Went)

    @Test
    fun `held answers come back as they were written, oldest first`() {
        val held = HeldAnswers()
        held.hold(two, plan, landed)
        held.hold(one, fires, launched)
        val text = HeldText.format(held, emptyList())
        assertEquals(
            "A|$two|${plan.contactUid}|PLAN|ans|r2|don|Landed|Drones\nA|$one|${fires.contactUid}|FIRES|ans|r1|acc|Launched 1412|Drones",
            text,
        )
        val parsed = parse(text)
        assertEquals(0, parsed.skipped)
        assertEquals(listOf(HeldAnswer(two, plan, landed), HeldAnswer(one, fires, launched)), parsed.value.answers.entries)
        assertEquals("", HeldText.format(HeldAnswers(), emptyList()))
        // After a restart ATAK restores each item with the answer it was made with, and it is still due.
        val back = parsed.value.answers.take(setOf(fires, plan), { true }) { if (it == one) launched else landed }
        assertEquals(2, back.due)
        assertEquals(0, back.dropped)
    }

    @Test
    fun `no file and an empty file hold nothing and skip nothing`() {
        for (text in listOf(null, "", "\n")) {
            val parsed = parse(text)
            assertTrue(parsed.value.answers.isEmpty, "$text")
            assertTrue(parsed.value.requests.isEmpty(), "$text")
            assertEquals(0, parsed.skipped, "$text")
        }
    }

    @Test
    fun `a text over the cap is skipped whole and counted once`() {
        val parsed = parse(line() + "\n".repeat(HeldText.MAX_TEXT))
        assertTrue(parsed.value.answers.isEmpty)
        assertEquals(1, parsed.skipped)
        assertEquals(0, parse(line() + "\n".repeat(HeldText.MAX_TEXT - line().length)).skipped, "at the cap it is read")
    }

    @Test
    fun `a line that is not a held answer's is skipped and counted`() {
        val bad =
            listOf(
                "A|$one|${fires.contactUid}|FIRES|ans|r1|acc|Launched 1412", // too few fields: no label
                "${line()}|extra", // too many
                "X|$one|${fires.contactUid}|FIRES|ans|r1|acc|Launched 1412|Drones", // not an answer
                line(fields = ""), // no answer
                line(fields = "obs|r1|acc|Launched 1412|Drones"), // not an answer's kind
                line(fields = "ans||acc|Launched 1412|Drones"), // no request id
                line(fields = "ans|bad id|acc|Launched 1412|Drones"), // not an id
                line(fields = "ans|r1|soon|Launched 1412|Drones"), // not a state
                line(fields = "ans|r1|snt|Launched 1412|Drones"), // a request's state, never an answer's
                line(fields = "ans|r1|acc||Drones"), // no line
                line(fields = "ans|r1|acc|${"x".repeat(Answer.MAX_LINE + 1)}|Drones"), // a line too long
                line(fields = "ans|r1|acc|Launched\u0007 1412|Drones"), // a control character
                line(fields = "ans|r1|acc|Launched 1412|${"x".repeat(Answer.MAX_BY + 1)}"), // a label too long
                line(uid = "odmain-1"), // not an answer's uid
                line(uid = "odmain-ans-bad uid"), // not a uid
                line(contact = "${fires.contactUid}\u0007"), // a control character
                line(name = ""), // no feed name
                line(name = "x".repeat(1_100)), // over the line cap
            )
        for (text in bad) {
            val parsed = parse(text)
            assertTrue(parsed.value.answers.isEmpty, text.take(40))
            assertEquals(1, parsed.skipped, text.take(40))
        }
        val mixed = parse(listOf(line(), bad[2], line(uid = two, contact = plan.contactUid, name = "PLAN")).joinToString("\n"))
        assertEquals(
            listOf(HeldAnswer(one, fires, launched), HeldAnswer(two, plan, launched)),
            mixed.value.answers.entries,
            "the good lines stay",
        )
        assertEquals(1, mixed.skipped)
    }

    @Test
    fun `an answer twice is kept once, the second counted`() {
        val parsed = parse(listOf(line(), line(contact = plan.contactUid, name = "PLAN")).joinToString("\n"))
        assertEquals(listOf(HeldAnswer(one, fires, launched)), parsed.value.answers.entries, "the first stays")
        assertEquals(1, parsed.skipped)
    }

    @Test
    fun `more than the held limit keeps the newest and counts the rest`() {
        val lines = (1..FiresRegistry.MAX_HELD + 2).map { line(uid = "odmain-ans-r$it-1a2b3c4d") }
        val parsed = parse(lines.joinToString("\n"))
        val uids =
            parsed.value.answers.entries
                .map { it.uid }
        assertEquals(FiresRegistry.MAX_HELD, uids.size)
        assertEquals("odmain-ans-r3-1a2b3c4d", uids.first(), "the oldest two went")
        assertEquals("odmain-ans-r${FiresRegistry.MAX_HELD + 2}-1a2b3c4d", uids.last())
        assertEquals(2, parsed.skipped)
    }

    @Test
    fun `held requests come back as they were written`() {
        val all = request()
        val bare = request(id = "r2", x = emptyList(), at = asked + 1_000, unit = null, area = false, name = "", feed = plan)
        val text = HeldText.format(HeldAnswers(), listOf(all, bare))
        assertEquals(
            "R|r1|fires|odmain-enemy-3|fi.example.atak.drones|recon,fast|$asked|k-j1|1|${fires.contactUid}|FIRES|Drones|PANSSARI\n" +
                "R|r2|fires|odmain-enemy-3|fi.example.atak.drones||${asked + 1_000}||" +
                "|${plan.contactUid}|PLAN|Drones|",
            text,
        )
        val parsed = parse(text)
        assertEquals(0, parsed.skipped)
        assertEquals(listOf(all, bare), parsed.value.requests)
        assertEquals(
            "",
            HeldText.format(HeldAnswers(), listOf(all.copy(phase = Phase.Unsent))),
            "a request that never went is not kept",
        )
    }

    @Test
    fun `requests that went come back as they were written, with the latest answer and the removal`() {
        val answered = went(removed = true)
        val bare =
            Own(
                Request("r2", Topic("fires"), "odmain-enemy-3", "fi.example.atak.drones", emptyList(), (asked + 1_000) / 1_000),
                "Drones",
                "",
                asked + 1_000,
            )
        val text = HeldText.format(HeldAnswers(), listOf(answered, bare))
        assertEquals(
            "${sline()}\nS|r2|fires|odmain-enemy-3|fi.example.atak.drones||${asked + 1_000}|||Drones||||||",
            text,
        )
        val parsed = parse(text)
        assertEquals(0, parsed.skipped)
        assertEquals(listOf(answered, bare), parsed.value.requests)
        assertEquals(sline(15, ""), HeldText.format(HeldAnswers(), listOf(went())), "no removal: the flag is empty")
    }

    @Test
    fun `every state an answer can be in is kept, and a request that waits and one that went keep their order`() {
        val states = listOf(RequestState.RECEIVED, RequestState.ACCEPTED, RequestState.REJECTED, RequestState.DONE)
        val rows = states.mapIndexed { i, state -> went(id = "w$i", latest = tasked.copy(state = state)) } + request(id = "h1")
        val parsed = parse(HeldText.format(HeldAnswers(), rows))
        assertEquals(0, parsed.skipped)
        assertEquals(rows, parsed.value.requests)
    }

    @Test
    fun `a removed request an answer came for since is kept as that`() {
        val followed = went().copy(phase = Phase.Followed)
        val text = HeldText.format(HeldAnswers(), listOf(followed))
        assertEquals(sline(15, "2"), text)
        assertEquals(listOf(followed), parse(text).value.requests)
    }

    @Test
    fun `a request opened again keeps the time of the acc it was opened after`() {
        val again = went(latest = tasked.copy(state = RequestState.RECEIVED, spent = asked + 4_000))
        val text = HeldText.format(HeldAnswers(), listOf(again))
        assertEquals(sline(11, "rcv").removeSuffix("|1") + "||${asked + 4_000}", text)
        assertEquals(listOf(again), parse(text).value.requests)
        val bad = listOf("", "0", "soon", "0${asked + 4_000}", "${asked + 5_001}").map { "${sline()}|$it" }
        for (line in bad + "${sline().replace("|acc|Tasked 1J|Drones|${asked + 5_000}|", "|||||")}|${asked + 4_000}") {
            assertEquals(1, parse(line).skipped, line)
        }
    }

    @Test
    fun `a line for a request that went with a bad field is skipped and counted`() {
        val bad =
            listOf(
                "${sline()}|${asked + 4_000}|extra", // too many fields
                sline().substringBeforeLast("|"), // too few fields
                sline(0, "R"), // a request that waits has no such line
                sline(1, "bad id"),
                sline(2, "Fires"),
                sline(3, "bad uid"),
                sline(4, "Drones"),
                sline(5, "RECON"),
                sline(6, "soon"),
                sline(6, "0$asked"),
                sline(7, "bad unit"),
                sline(8, "2"),
                sline(9, ""), // no label
                sline(9, "x".repeat(13)),
                sline(10, "PAN\u0007SARI"),
                sline(11, "snt"), // the state of no answer
                sline(11, "ACC"),
                sline(11, ""), // the line, label and time are there, the state is not
                sline(12, ""),
                sline(12, "x".repeat(49)),
                sline(12, "Tasked\u0007"),
                sline(13, ""),
                sline(13, "x".repeat(25)),
                sline(14, ""),
                sline(14, "soon"),
                sline(14, "-1"),
                sline(14, "0${asked + 5_000}"), // not as it is written
                sline(14, "${now + InboxPost.TTL_MAX_MS + 1}"), // a clock more than a day ahead
                sline(15, "3"),
                "${sline(15, "2").replace("|acc|Tasked 1J|Drones|${asked + 5_000}|", "|||||")}", // answered, with no answer
                sline(15, "true"),
            )
        for (text in bad) {
            val parsed = parse(text)
            assertTrue(parsed.value.requests.isEmpty(), text)
            assertEquals(1, parsed.skipped, text)
        }
        assertEquals(1, parse(sline()).value.requests.size, "the good one stays")
    }

    @Test
    fun `an answer is all there or all empty, and its time may run a day ahead`() {
        val none = parse(sline(11, "").replace("|Tasked 1J|Drones|${asked + 5_000}|", "||||"))
        assertEquals(listOf(went(latest = null, removed = true)), none.value.requests)
        assertEquals(0, none.skipped)
        val ahead = parse(sline(14, "${now + InboxPost.TTL_MAX_MS}"))
        assertEquals(listOf(tasked.copy(at = now + InboxPost.TTL_MAX_MS)), ahead.value.requests.map { it.latest })
        for (part in 11..14) assertEquals(1, parse(sline(part, "")).skipped, "field $part empty alone")
    }

    @Test
    fun `an answer that cannot be read back keeps no line`() {
        val bad =
            listOf(
                tasked.copy(line = "Tasked | 1J"),
                tasked.copy(line = ""),
                tasked.copy(line = "x".repeat(49)),
                tasked.copy(by = "x".repeat(25)),
                tasked.copy(state = RequestState.SENT),
                tasked.copy(at = -1),
            )
        for (latest in bad) {
            assertEquals("", HeldText.format(HeldAnswers(), listOf(went(latest = latest))), "$latest")
        }
        val longest = tasked.copy(line = "L".repeat(48), by = "B".repeat(24))
        assertEquals(listOf(went(latest = longest)), parse(HeldText.format(HeldAnswers(), listOf(went(latest = longest)))).value.requests)
    }

    @Test
    fun `a request that went is dropped a day after its asking, as one that waits, and one from the future is skipped`() {
        val edge = parse(sline(6, "${now - InboxPost.TTL_MAX_MS + 1}"))
        assertEquals(1, edge.value.requests.size)
        assertEquals(0, edge.value.tooOld)
        for (at in listOf(now - InboxPost.TTL_MAX_MS, now - 2 * InboxPost.TTL_MAX_MS)) {
            val old = parse(sline(6, "$at"))
            assertTrue(old.value.requests.isEmpty(), "$at")
            assertEquals(0, old.skipped, "$at")
            assertEquals(1, old.value.tooOld, "$at")
        }
        val future = parse(sline(6, "${now + 1}"))
        assertTrue(future.value.requests.isEmpty())
        assertEquals(1, future.skipped)
    }

    @Test
    fun `an id held twice, as a request that waits and one that went, is kept once`() {
        val parsed = parse(listOf(rline(), sline()).joinToString("\n"))
        assertEquals(listOf(request()), parsed.value.requests, "the first stays")
        assertEquals(1, parsed.skipped)
    }

    @Test
    fun `the 50 newest requests stay whether they waited or went, and the lines over the limit are counted`() {
        val many = (1..OwnRequests.MAX_ROWS + 3).map { if (it % 2 == 0) sline(1, "r$it") else rline(1, "r$it") }
        val parsed = parse(many.joinToString("\n"))
        val ids = parsed.value.requests.map { it.request.id }
        assertEquals(OwnRequests.MAX_ROWS, ids.size)
        assertEquals("r4", ids.first(), "the oldest three went, as OwnRequests.add drops them")
        assertEquals("r${OwnRequests.MAX_ROWS + 3}", ids.last())
        assertEquals(3, parsed.skipped)
        assertEquals(0, parsed.value.tooOld)
        assertEquals(
            listOf(true, false),
            parsed.value.requests
                .take(2)
                .map { it.went },
            "a line of each kind",
        )
    }

    @Test
    fun `a request line with a bad field is skipped and counted`() {
        val bad =
            listOf(
                "${rline()}|extra", // too many fields
                rline().substringBeforeLast("|"), // too few fields
                rline(0, "X"), // not a request's kind, though every other field is
                rline(0, "r"),
                rline(0, ""),
                rline(1, "bad id"),
                rline(1, ""),
                rline(2, "Fires"), // not a topic
                rline(3, "bad uid"),
                rline(4, "Drones"), // not a provider
                rline(5, "RECON"), // not a value
                rline(5, "a,b,c,d"), // more than a plugin has
                rline(5, "a,,b"),
                rline(6, "soon"),
                rline(6, "0$asked"), // not as it is written
                rline(7, "bad unit"),
                rline(8, "2"),
                rline(9, "${fires.contactUid}\u0007"),
                rline(10, ""),
                rline(11, ""),
                rline(11, "x".repeat(13)),
                rline(12, "PAN\u0007SARI"),
            )
        for (text in bad) {
            val parsed = parse(text)
            assertTrue(parsed.value.requests.isEmpty(), text)
            assertEquals(1, parsed.skipped, text)
        }
        assertEquals(1, parse(rline()).value.requests.size, "the good one stays")
    }

    @Test
    fun `a request asked in the future is skipped, one asked a day ago is dropped and counted apart`() {
        assertEquals(1, parse(rline(6, "$now")).value.requests.size, "asked now")
        val edge = parse(rline(6, "${now - InboxPost.TTL_MAX_MS + 1}"))
        assertEquals(1, edge.value.requests.size, "a day less a millisecond")
        assertEquals(0, edge.skipped)
        assertEquals(0, edge.value.tooOld)
        val future = parse(rline(6, "${now + 1}"))
        assertTrue(future.value.requests.isEmpty())
        assertEquals(1, future.skipped, "a time that cannot be is no age")
        assertEquals(0, future.value.tooOld)
        for (at in listOf(now - InboxPost.TTL_MAX_MS, now - 2 * InboxPost.TTL_MAX_MS)) {
            val old = parse(rline(6, "$at"))
            assertTrue(old.value.requests.isEmpty(), "$at")
            assertEquals(0, old.skipped, "$at")
            assertEquals(1, old.value.tooOld, "$at")
        }
        val lines = listOf(rline(6, "${now - InboxPost.TTL_MAX_MS}"), rline(1, "bad id"), rline(1, "r2"))
        val mixed = parse(lines.joinToString("\n"))
        assertEquals(listOf("r2"), mixed.value.requests.map { it.request.id })
        assertEquals(1, mixed.value.tooOld)
        assertEquals(1, mixed.skipped, "only the malformed line")
    }

    @Test
    fun `a name the file cannot hold is written empty`() {
        for (name in listOf("PAN|SARI", "x".repeat(129), "PAN\u0007SARI")) {
            val parsed = parse(HeldText.format(HeldAnswers(), listOf(request(name = name))))
            assertEquals(0, parsed.skipped, name.take(20))
            assertEquals(listOf(request(name = "")), parsed.value.requests, name.take(20))
        }
        val longest = "x".repeat(128)
        assertEquals(listOf(request(name = longest)), parse(HeldText.format(HeldAnswers(), listOf(request(name = longest)))).value.requests)
    }

    @Test
    fun `a request id twice is kept once, the second counted`() {
        val twice = parse(listOf(rline(), rline(10, "PLAN")).joinToString("\n"))
        assertEquals(listOf(request()), twice.value.requests, "the first stays")
        assertEquals(1, twice.skipped)
    }

    @Test
    fun `answers and requests in one file come back apart`() {
        val held = HeldAnswers()
        held.hold(one, fires, launched)
        val text = HeldText.format(held, listOf(request()))
        val parsed = parse(listOf(rline(1, "r0"), text, "junk").joinToString("\n"))
        assertEquals(listOf(HeldAnswer(one, fires, launched)), parsed.value.answers.entries)
        assertEquals(listOf("r0", "r1"), parsed.value.requests.map { it.request.id })
        assertEquals(1, parsed.skipped, "the junk line")
    }
}
