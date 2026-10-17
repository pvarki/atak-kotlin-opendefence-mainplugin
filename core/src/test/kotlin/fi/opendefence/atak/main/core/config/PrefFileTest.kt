package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrefFileTest {
    @Test
    fun `admin config goes out and comes back the same`() {
        val values = mapOf("odmain_orbat" to "k|1K & co <x>|10031000151211000000|", "odmain_palette_enemy" to "a|\"b\"\nc|'d'")
        val xml = PrefFile.write(values + ("odmain_local_pinned" to "true"))
        assertTrue("name=\"com.atakmap.app_preferences\"" in xml, "the name every ATAK flavour reads as its own")
        assertEquals(values, PrefFile.read(xml))
    }

    @Test
    fun `ATAK's own keys are ignored`() =
        assertEquals(
            mapOf("odmain_orbat" to "x"),
            PrefFile.read(
                """<entry key="locationCallsign" class="class java.lang.String">EVIL</entry>""" +
                    """<entry key="odmain_orbat" class="class java.lang.String">x</entry>""",
            ),
        )

    @Test
    fun `a file that tries more is refused whole`() {
        assertNull(PrefFile.read("""<entry key="odmain_my_unit" class="class java.lang.String">k</entry>"""), "not an admin key")
        val twice = """<entry key="odmain_orbat" class="class java.lang.String">a</entry>"""
        assertNull(PrefFile.read(twice + twice), "twice")
        assertNull(PrefFile.read("""<entry key="odmain_orbat" class="class java.lang.String">&#x41;</entry>"""), "an entity")
        assertNull(PrefFile.read("""<entry key="odmain_orbat" class="class java.lang.String">a &amp b</entry>"""), "unterminated")
        assertNull(PrefFile.read("x".repeat(300 * 1024)), "too long")
    }

    @Test
    fun `the manifest names the preference file`() {
        val manifest = PrefFile.manifest("odmain-config-1", "ODMain <config>")
        assertTrue("zipEntry=\"ODMain_Config.pref\"" in manifest)
        assertTrue("ODMain &lt;config&gt;" in manifest)
    }
}
