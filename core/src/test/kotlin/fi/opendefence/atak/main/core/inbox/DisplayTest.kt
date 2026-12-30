package fi.opendefence.atak.main.core.inbox

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DisplayTest {
    private val fi = Locale.forLanguageTag("fi-FI")

    @Test
    fun `the title is the name without its stamp, with the count`() {
        assertEquals("Panssari ×2", Display.title("161605OCT26-Panssari", "Tank", 2))
        assertEquals("Panssari", Display.title("Panssari", "Tank", 1))
        assertEquals("Tank ×3", Display.title(null, "Tank", 3))
    }

    @Test
    fun `an air mark's count before its name shows once, and its name stays when that makes it long`() {
        assertEquals("3× Lancet", Display.title("171242OCT26-3× Lancet", "UAV", 3))
        assertEquals("T-72 ×3", Display.title("171242OCT26-T-72", "Tank", 3))
        assertEquals("3× " + "N".repeat(20) + "…", Display.title("171242OCT26-3× " + "N".repeat(24), "UAV", 3))
        assertEquals("3× " + "N".repeat(20) + "…", Display.title("171242OCT26-3× " + "N".repeat(25), "UAV", 3))
        assertEquals("3× UAV", Display.title("171242OCT26-3× " + "N".repeat(65), "UAV", 3))
        assertEquals("2× Lancet ×3", Display.title("171242OCT26-2× Lancet", "UAV", 3), "another count is the name's")
    }

    @Test
    fun `an unsafe or overlong name shows the type instead`() {
        listOf(
            "Pans‮sari", // bidi override
            "Pans⁦sari", // bidi isolate
            "Pans\u0000sari",
            "Pans\nsari",
            "A".repeat(2_000),
            "Tank|1",
            "😀",
            "",
        ).forEach { assertEquals("Infantry", Display.title(it, "Infantry", null), it) }
    }

    @Test
    fun `a name NetText refuses shows the type instead`() {
        listOf(
            "T-72${Char(0x2028)}x", // line separator
            "O" + Char(0x0301).toString().repeat(20), // stacked marks
            Char(0x00A0).toString().repeat(3), // NBSP only
            "OBS${Char(0xE000)}", // private use
            "161605OCT26-${Char(0x00A0)}", // blank after its stamp
        ).forEach { assertEquals("Infantry", Display.title(it, "Infantry", null), it) }
    }

    @Test
    fun `the title is ellipsised at 24 characters`() {
        val title = Display.title("A".repeat(24), "Tank", 12)
        assertEquals(24, title.length)
        assertEquals("12× " + "A".repeat(19) + "…", title, "the count first, where it would not fit after")
        assertEquals("A".repeat(20) + " ×3", Display.title("A".repeat(20), "Tank", 3), "after, where it fits")
        assertEquals("A".repeat(24), Display.title("A".repeat(24), "Tank", null))
    }

    @Test
    fun `a title NetText lets show in 64 characters is cut to 24, as the seen log keeps it`() {
        val name = "171242OCT26-ENEMY PLATOON NEAR THE BRIDGE"
        assertEquals("ENEMY PLATOON NEAR THE …", Display.title(name, "Enemy", null))
        assertEquals("ENEMY PLATOON NEAR THE …", Display.label("ENEMY PLATOON NEAR THE BRIDGE"))
        assertEquals("4× T-72 COLUMN EAST OF …", Display.title("171242OCT26-T-72 COLUMN EAST OF RIVER", "Tank", 4), "the count first")
        val log = SeenLog()
        val entry = log.arrived(SeenKind.NEW, "u1", "a-h-G", name, null, unread = true, now = 1_000L)
        assertEquals(Display.title(name, "Enemy", null), entry?.title, "the row and the seen log alike")
        assertEquals("A".repeat(23) + "…", Display.title("A".repeat(Display.MAX_TAKEN), "Tank", null))
        assertEquals("Tank", Display.title("A".repeat(Display.MAX_TAKEN + 1), "Tank", null), "over the longest taken")
        assertEquals("Enemy", Display.title("ENEMY PLATOON NEAR THE BRIDGE\u202E", "Enemy", null), "refused past the cut")
        assertNull(Display.label(null))
    }

    @Test
    fun `the ellipsis never splits a character`() {
        val face = "😀"
        assertEquals("ab…", Display.ellipsised("ab${face}cd", 4))
        assertEquals("abc…", Display.ellipsised("abcde", 4))
        assertFailsWith<IllegalArgumentException> { Display.ellipsised("abc", 1) }
    }

    @Test
    fun `distances in metres to 10 m, then kilometres by locale`() {
        assertEquals("0 m", Display.distance(4.0, Locale.ROOT))
        assertEquals("420 m", Display.distance(417.0, Locale.ROOT))
        assertEquals("990 m", Display.distance(994.0, Locale.ROOT))
        assertEquals("1.0 km", Display.distance(995.0, Locale.ROOT))
        assertEquals("1.4 km", Display.distance(1_449.0, Locale.ENGLISH))
        assertEquals("1,4 km", Display.distance(1_449.0, fi))
        assertEquals("9.9 km", Display.distance(9_944.0, Locale.ROOT))
        assertEquals("10 km", Display.distance(9_950.0, Locale.ROOT))
        assertEquals("38 km", Display.distance(37_600.0, Locale.ROOT))
        assertEquals("0 m", Display.distance(-5.0, Locale.ROOT))
        assertEquals("0 m", Display.distance(Double.NaN, Locale.ROOT))
    }

    @Test
    fun `the arrow turns against the map`() {
        assertEquals(45.0, Display.arrow(45, 0.0))
        assertEquals(315.0, Display.arrow(45, 90.0))
        assertEquals(10.0, Display.arrow(0, 350.0))
        assertEquals(0.0, Display.arrow(90, 90.0))
    }

    @Test
    fun `a caption's parts are joined by the separator, or by a space after a sentence`() {
        assertEquals("Launched 1412, 1405", Display.joined(listOf("Launched 1412", "1405"), ", "))
        assertEquals("Join it again in Data Sync. 1412", Display.joined(listOf("Join it again in Data Sync.", "1412"), ", "))
        assertEquals("A, B. 30.10. 1405", Display.joined(listOf("A", "B.", "30.10. 1405"), ", "))
        assertEquals("only", Display.joined(listOf("only"), ", "))
        assertEquals("", Display.joined(emptyList(), ", "))
    }
}
