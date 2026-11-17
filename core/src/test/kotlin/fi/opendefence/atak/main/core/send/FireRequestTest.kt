package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The fixed parts of Request fires, `contract/README.md`. */
class FireRequestTest {
    @Test
    fun `the feed and the lapse are the contract's`() {
        assertEquals("FIRES", FireRequest.FEED)
        assertEquals(7_200L, FireRequest.LAPSE_S)
    }

    @Test
    fun `the uid is odmain-req- and the id, a CoT uid`() {
        // pragma: allowlist nextline secret
        val id = "0123456789abcdef0123456789abcdef"
        assertEquals("odmain-req-$id", FireRequest.uid(id))
        assertTrue(isUid(FireRequest.uid(id)))
    }

    @Test
    fun `the title is the plugin's label and the name, without the placing stamp`() {
        assertEquals("Drones: PANSSARI", FireRequest.title("Drones", "PANSSARI"))
        assertEquals("Indirect: PANSSARI", FireRequest.title("Indirect", "161605OCT26-PANSSARI"))
    }

    @Test
    fun `a long name is cut so the whole fits a label`() {
        val title = FireRequest.title("Drones", "A".repeat(60))
        assertEquals("Drones: " + "A".repeat(15) + "…", title)
        assertEquals(ConfigText.MAX_LABEL, title.length)
        listOf("A".repeat(17), "A".repeat(18), "B".repeat(24), "😀".repeat(30)).forEach { name ->
            listOf("A", "Drones", "x".repeat(12)).forEach { label ->
                assertTrue(ConfigText.isLabel(FireRequest.title(label, name)), "$label $name")
            }
        }
        assertEquals("x".repeat(12) + ": " + "A".repeat(9) + "…", FireRequest.title("x".repeat(12), "A".repeat(60)))
        assertFailsWith<IllegalArgumentException> { FireRequest.title("x".repeat(13), "A") }
    }

    @Test
    fun `a name that may not be shown reads as a diamond`() {
        listOf("", "bad‮name", "tab\tname").forEach { assertEquals("Drones: ◆", FireRequest.title("Drones", it), it) }
    }

    @Test
    fun `the request is a fires request to a plugin, asked now in whole seconds, with the values chosen`() {
        val request = FireRequest.request("abc", "odmain-enemy-3", DRONES, listOf("recon", "now"), 1_792_490_400_999L)
        assertEquals(
            mapOf(
                "v" to "1",
                "k" to "req",
                "id" to "abc",
                "r" to "fires",
                "t" to "odmain-enemy-3",
                "to" to DRONES,
                "x" to "recon,now",
                "ts" to "1792490400",
            ),
            OdmainDetail.encode(request),
        )
        assertNull(OdmainDetail.encode(FireRequest.request("abc", "u-1", DRONES, emptyList(), 1_792_490_400_999L))["x"], "no choice, no x")
    }

    @Test
    fun `an area's request carries g`() {
        val request = FireRequest.request("abc", "u-area-1", DRONES, emptyList(), 1_792_490_400_999L, area = true)
        assertEquals("area", OdmainDetail.encode(request)["g"])
        assertNull(OdmainDetail.encode(FireRequest.request("abc", "u-1", DRONES, emptyList(), 1_792_490_400_999L))["g"])
    }

    private fun target(
        type: String,
        how: String? = "h-e",
        sidc: String? = null,
        point: Boolean = true,
        closed: Boolean = false,
        own: Boolean = false,
    ) = FireRequest.target(type, how, sidc, point, closed, own)

    @Test
    fun `a point mark of any identity is a mark, anyone's but this device's marker, a contact or a machine's track`() {
        listOf("a-h-G-U-C-I", "a-h-A", "a-u-G", "a-u-G-E-V", "a-f-G", "a-n-G", "a-s-G", "a-j-G", "a-p-G", "a-h-", "a-u-").forEach {
            assertEquals(FireTarget.MARK, target(it)?.kind, it)
            assertEquals(FireTarget.MARK, target(it, how = null)?.kind, "no how: $it")
            assertEquals(FireTarget.MARK, target(it, how = "h-g-i-g-o")?.kind, "hand-placed: $it")
        }
        listOf("b-m-p-s-m", "b-m-p-w", "u-d-f", "b-m-r", "u-rb-a", "")
            .forEach { assertNull(target(it), "not a mark: $it") }
        assertNull(target("a-h-G", own = true), "this device's own marker or a TAK contact")
        assertNull(target("a-f-G", own = true))
        assertNull(target("a-h-G", how = "m-g"), "a machine's track")
        assertNull(target("a-u-G", how = "m-"))
        assertEquals(FireTarget.MARK, target("a-h-G", how = "x-m-g")?.kind, "m- only at the start of how")
    }

    @Test
    fun `the identity is what ODMain reads, never judged`() {
        assertEquals(Identity.HOSTILE, target("a-h-G")?.identity)
        assertEquals(Identity.UNKNOWN, target("a-u-G")?.identity)
        assertEquals(Identity.FRIEND, target("a-f-G")?.identity, "a friendly mark is still a mark")
        assertEquals(Identity.NEUTRAL, target("a-n-G")?.identity)
        assertEquals(Identity.HOSTILE, target("a-s-G")?.identity, "from the type's second atom, as everywhere")
        assertEquals(Identity.HOSTILE, target("a-h-G", sidc = "10031000141211000000".replaceRange(3, 4, "6"))?.identity)
        assertNull(target("a-h-G", sidc = "10033000141211000000")?.identity, "a type and a code that disagree tell nothing")
        assertNull(target("a-x-G")?.identity, "a mark with no identity is still a mark")
        assertEquals(FireTarget.MARK, target("a-x-G")?.kind)
    }

    @Test
    fun `a closed drawing is an area, with the identity its code tells, if any`() {
        listOf("u-d-r", "u-d-c-c", "u-d-c-e").forEach {
            assertEquals(FireItem(FireTarget.AREA, null), target(it, point = false), it)
            assertEquals(FireItem(FireTarget.AREA, null), target(it, point = false, closed = true, how = null), "$it closed")
            assertEquals(Identity.HOSTILE, target(it, point = false, sidc = "10061000141211000000")?.identity, "$it hostile")
            assertEquals(Identity.FRIEND, target(it, point = false, sidc = "10031000141211000000")?.identity, "$it friendly")
            assertEquals(Identity.NEUTRAL, target(it, point = false, sidc = "10041000141211000000")?.identity, "$it neutral")
        }
        assertEquals(FireItem(FireTarget.AREA, null), target("u-d-f", point = false, closed = true), "a closed freeform shape")
        assertEquals(Identity.UNKNOWN, target("u-d-f", point = false, closed = true, sidc = "10011000141211000000")?.identity)
    }

    @Test
    fun `an open line and any other item is no target`() {
        assertNull(target("u-d-f", point = false, closed = false), "an open u-d-f line")
        assertNull(target("u-d-f", point = false, closed = false, sidc = "10061000141211000000"), "an open line, even a hostile one")
        listOf("u-d-f-m", "u-d-p", "u-d-c", "u-d-r-x", "u-d-", "u-rb-a", "b-m-r", "b-m-p-s-m", "b-a-o-tbl", "u-r-b-bullseye", "").forEach {
            assertNull(target(it, point = false, closed = true), "not an area: $it")
        }
        assertNull(target("u-d-r", point = true), "a marker is no area")
        assertNull(target("u-d-f", point = true, closed = true))
    }

    @Test
    fun `the remarks are the labels of the options chosen`() {
        assertEquals("Recon, Now", FireRequest.remarks(listOf("Recon", "Now")))
        assertEquals("Strike", FireRequest.remarks(listOf("Strike")))
        assertEquals("", FireRequest.remarks(emptyList()))
    }

    private companion object {
        const val DRONES = "fi.example.atak.drones"
    }
}
