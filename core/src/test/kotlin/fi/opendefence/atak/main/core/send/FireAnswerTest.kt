package fi.opendefence.atak.main.core.send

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
    fun `the title is the plugin's label, the mark's name without its stamp and the plugin's line`() {
        assertEquals("Drones: E2E C1 Aborted, open again", FireAnswer.title("Drones", "E2E C1", "Aborted, open again"))
        assertEquals("Indirect: PANSSARI Done 1412", FireAnswer.title("Indirect", "161605OCT26-PANSSARI", "Done 1412"))
    }

    @Test
    fun `a long name and line are cut so the whole fits, the name first`() {
        listOf("Air", "Drones", "x".repeat(12)).forEach { label ->
            listOf("A", "L".repeat(48)).forEach { line ->
                listOf("A".repeat(60), "").forEach { name ->
                    val title = FireAnswer.title(label, name, line)
                    assertTrue(title.length <= 64, title)
                    assertTrue(title.startsWith("$label: "), title)
                }
            }
            val short = FireAnswer.title(label, "A".repeat(60), "A")
            assertTrue(short.endsWith(" A"), "a one-character line is kept whole: $short")
        }
        assertEquals(
            "x".repeat(12) + ": " + "A".repeat(7) + "… " + "L".repeat(40) + "…",
            FireAnswer.title("x".repeat(12), "A".repeat(60), "L".repeat(48)),
            "the name is cut down to 8, then the line",
        )
        assertEquals(
            "Drones: " + "A".repeat(21) + "… " + "L".repeat(33),
            FireAnswer.title("Drones", "A".repeat(60), "L".repeat(33)),
            "the line is whole while the name keeps 8 or more",
        )
        assertFailsWith<IllegalArgumentException> { FireAnswer.title("x".repeat(13), "A", "Done") }
    }

    @Test
    fun `a name that may not be shown reads as a diamond`() {
        listOf("", "bad‮name", "tab\tname").forEach {
            assertEquals("Drones: ◆ Declined: weather", FireAnswer.title("Drones", it, "Declined: weather"), it)
        }
    }
}
