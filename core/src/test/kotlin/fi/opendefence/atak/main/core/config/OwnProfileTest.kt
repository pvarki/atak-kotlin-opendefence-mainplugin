package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OwnProfileTest {
    private val ours = ProfileFacts(42, "odmain-setup", true, "Tool", "odmain-setup", listOf("default"))

    @Test
    fun `only ODMain's own tool profile in the default group is written to`() {
        assertEquals(ProfileFit.OURS, OwnProfile.check(ours))
        listOf(
            ours.copy(name = "Default-ATAK"),
            ours.copy(name = "odmain-setup "),
            ours.copy(name = "ODMAIN-SETUP"),
            ours.copy(name = null),
            ours.copy(id = 0),
            ours.copy(id = -1),
        ).forEach { assertEquals(ProfileFit.FOREIGN, OwnProfile.check(it), "$it") }
    }

    @Test
    fun `a profile of ODMain's name with a field off is repaired`() {
        listOf(
            ours.copy(active = false),
            ours.copy(type = null),
            ours.copy(type = "Connection"),
            ours.copy(tool = null),
            ours.copy(tool = "other"),
            ours.copy(groups = emptyList()),
            ours.copy(groups = listOf("default", "__ANON__")),
            ours.copy(groups = listOf("admins")),
        ).forEach { assertEquals(ProfileFit.REPAIR, OwnProfile.check(it), "$it") }
    }

    @Test
    fun `the repair names the profile by the id TAK gave`() {
        assertEquals(
            """{"id":42,"name":"odmain-setup","active":true,"type":"Tool","tool":"odmain-setup","groups":["default"]}""",
            OwnProfile.putBody(42),
        )
        assertFailsWith<IllegalArgumentException> { OwnProfile.putBody(0) }
    }

    @Test
    fun `only ODMain's own older files are deleted`() {
        val files =
            listOf(
                ProfileFile(3, "odmain-setup.txt"),
                ProfileFile(5, "other.txt"),
                ProfileFile(7, "odmain-setup.txt"),
                ProfileFile(7, "odmain-setup.txt"),
                ProfileFile(9, "odmain-setup.txt"),
                ProfileFile(11, "odmain-setup.txt"),
                ProfileFile(0, "odmain-setup.txt"),
                ProfileFile(2, null),
            )
        assertEquals(listOf(3L, 7L), OwnProfile.staleFileIds(files, 9))
        assertEquals(emptyList(), OwnProfile.staleFileIds(files, 1))
    }
}
