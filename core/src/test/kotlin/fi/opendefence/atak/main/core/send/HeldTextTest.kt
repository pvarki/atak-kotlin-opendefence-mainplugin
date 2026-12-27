package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresRegistry
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.RequestState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeldTextTest {
    private val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
    private val plan = Feed("tak-8443-ssl-PLAN", "PLAN")
    private val one = "odmain-ans-r1-1a2b3c4d"
    private val two = "odmain-ans-r2-1a2b3c4d"
    private val launched = Answer("r1", RequestState.ACCEPTED, "Launched 1412", "Drones")
    private val landed = Answer("r2", RequestState.DONE, "Landed", "Drones")

    private fun line(
        uid: String = one,
        contact: String = fires.contactUid,
        name: String = fires.name,
        fields: String = "ans|r1|acc|Launched 1412|Drones",
    ) = "A|$uid|$contact|$name|$fields"

    @Test
    fun `held answers come back as they were written, oldest first`() {
        val held = HeldAnswers()
        held.hold(two, plan, landed)
        held.hold(one, fires, launched)
        val text = HeldText.format(held)
        assertEquals(
            "A|$two|${plan.contactUid}|PLAN|ans|r2|don|Landed|Drones\nA|$one|${fires.contactUid}|FIRES|ans|r1|acc|Launched 1412|Drones",
            text,
        )
        val parsed = HeldText.parse(text)
        assertEquals(0, parsed.skipped)
        assertEquals(listOf(HeldAnswer(two, plan, landed), HeldAnswer(one, fires, launched)), parsed.value.entries)
        assertEquals("", HeldText.format(HeldAnswers()))
        // After a restart ATAK restores each item with the answer it was made with, and it is still due.
        val back = parsed.value.take(setOf(fires, plan)) { if (it == one) launched else landed }
        assertEquals(2, back.due)
        assertEquals(0, back.dropped)
    }

    @Test
    fun `no file and an empty file hold nothing and skip nothing`() {
        for (text in listOf(null, "", "\n")) {
            val parsed = HeldText.parse(text)
            assertTrue(parsed.value.isEmpty, "$text")
            assertEquals(0, parsed.skipped, "$text")
        }
    }

    @Test
    fun `a text over the cap is skipped whole and counted once`() {
        val parsed = HeldText.parse(line() + "\n".repeat(HeldText.MAX_TEXT))
        assertTrue(parsed.value.isEmpty)
        assertEquals(1, parsed.skipped)
        assertEquals(0, HeldText.parse(line() + "\n".repeat(HeldText.MAX_TEXT - line().length)).skipped, "at the cap it is read")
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
            val parsed = HeldText.parse(text)
            assertTrue(parsed.value.isEmpty, text.take(40))
            assertEquals(1, parsed.skipped, text.take(40))
        }
        val mixed = HeldText.parse(listOf(line(), bad[2], line(uid = two, contact = plan.contactUid, name = "PLAN")).joinToString("\n"))
        assertEquals(
            listOf(HeldAnswer(one, fires, launched), HeldAnswer(two, plan, launched)),
            mixed.value.entries,
            "the good lines stay",
        )
        assertEquals(1, mixed.skipped)
    }

    @Test
    fun `an answer twice is kept once, the second counted`() {
        val parsed = HeldText.parse(listOf(line(), line(contact = plan.contactUid, name = "PLAN")).joinToString("\n"))
        assertEquals(listOf(HeldAnswer(one, fires, launched)), parsed.value.entries, "the first stays")
        assertEquals(1, parsed.skipped)
    }

    @Test
    fun `more than the held limit keeps the newest and counts the rest`() {
        val lines = (1..FiresRegistry.MAX_HELD + 2).map { line(uid = "odmain-ans-r$it-1a2b3c4d") }
        val parsed = HeldText.parse(lines.joinToString("\n"))
        val uids = parsed.value.entries.map { it.uid }
        assertEquals(FiresRegistry.MAX_HELD, uids.size)
        assertEquals("odmain-ans-r3-1a2b3c4d", uids.first(), "the oldest two went")
        assertEquals("odmain-ans-r${FiresRegistry.MAX_HELD + 2}-1a2b3c4d", uids.last())
        assertEquals(2, parsed.skipped)
    }
}
