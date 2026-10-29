package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.isUid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The fixed parts of the answer, `contract/README.md`, The answer. */
class FireAnswerTest {
    @Test
    fun `the uid is the request's id and 8 hex of the SHA-256 of the device uid`() {
        assertEquals("odmain-ans-r1-9548cded", FireAnswer.uid("r1", "ANDROID-1"), "the SHA-256 of ANDROID-1 begins 9548cded")
        assertTrue(Regex("odmain-ans-r1-[0-9a-f]{8}").matches(FireAnswer.uid("r1", "ANDROID-1")))
        assertTrue(isUid(FireAnswer.uid("a".repeat(32), "x")))
    }

    @Test
    fun `two devices never share an answer's uid, one device always does`() {
        assertNotEquals(FireAnswer.uid("r1", "ANDROID-1"), FireAnswer.uid("r1", "ANDROID-2"))
        assertEquals(FireAnswer.uid("r1", "ANDROID-1"), FireAnswer.uid("r1", "ANDROID-1"))
        assertNotEquals(FireAnswer.uid("r1", "ANDROID-1"), FireAnswer.uid("r2", "ANDROID-1"))
    }

    @Test
    fun `the uid has the whole digest's first 4 bytes, leading zeros kept`() {
        assertEquals("odmain-ans-r1-e3b0c442", FireAnswer.uid("r1", ""), "the SHA-256 of nothing begins e3b0c442")
        assertEquals("odmain-ans-r1-ba7816bf", FireAnswer.uid("r1", "abc"), "the SHA-256 of abc begins ba7816bf")
        assertFailsWith<IllegalArgumentException> { FireAnswer.uid("has space", "x") }
        assertFailsWith<IllegalArgumentException> { FireAnswer.uid("a".repeat(33), "x") }
    }

    @Test
    fun `the answer lives 24 hours`() {
        assertEquals(86_400L, FireAnswer.STALE_S)
    }

    @Test
    fun `the state words`() {
        assertEquals(
            listOf("Sent", "Received", "Accepted", "Rejected", "Done"),
            RequestState.entries.map(FireAnswer::word),
        )
    }

    @Test
    fun `the title is the plugin's label, the mark's name without its stamp and the state`() {
        assertEquals("Drones: PANSSARI Accepted", FireAnswer.title("Drones", "PANSSARI", RequestState.ACCEPTED))
        assertEquals("Indirect: PANSSARI Done", FireAnswer.title("Indirect", "161605OCT26-PANSSARI", RequestState.DONE))
    }

    @Test
    fun `a long name is cut so the whole fits, the state always last`() {
        listOf("Air", "Drones", "x".repeat(12)).forEach { label ->
            RequestState.entries.forEach { state ->
                val title = FireAnswer.title(label, "A".repeat(60), state)
                assertTrue(title.length <= 32, title)
                assertTrue(title.endsWith(" " + FireAnswer.word(state)), title)
                assertTrue(title.startsWith("$label: AAAA") && "…" in title, title)
            }
        }
        assertEquals("Drones: " + "A".repeat(18) + "… Done", FireAnswer.title("Drones", "A".repeat(60), RequestState.DONE))
        assertFailsWith<IllegalArgumentException> { FireAnswer.title("x".repeat(13), "A", RequestState.DONE) }
    }

    @Test
    fun `a name that may not be shown reads as a diamond`() {
        listOf("", "bad‮name", "tab\tname").forEach {
            assertEquals("Drones: ◆ Rejected", FireAnswer.title("Drones", it, RequestState.REJECTED), it)
        }
    }
}
