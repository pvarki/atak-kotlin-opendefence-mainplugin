package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val DRONES = "fi.example.atak.drones"
private const val GUNS = "fi.example.atak.guns"

class PluginSettingsTest {
    private val text = "$DRONES|quotas|on\n$DRONES|ranges|short\n$GUNS|quotas|off"
    private val settings = PluginSettings.parse(text)!!

    @Test
    fun `parses and formats back the same text`() {
        assertEquals(text, settings.format())
        assertEquals(3, settings.lines.size)
        assertEquals(PluginSetting(GUNS, "quotas", "off"), settings.lines.last())
        assertEquals(settings, PluginSettings.parse(settings.format()))
        assertEquals(settings.hashCode(), PluginSettings.parse(text)!!.hashCode())
        assertEquals("", PluginSettings.NONE.format())
        assertTrue(PluginSettings.NONE.isEmpty() && !settings.isEmpty())
        assertEquals("on", settings.value(DRONES, "quotas"))
        assertNull(settings.value(DRONES, "other"))
        assertNull(settings.value("fi.example.atak.air", "quotas"))
    }

    @Test
    fun `refuses text that is not exactly what format writes`() {
        val over = (1..PluginSettings.MAX_LINES + 1).joinToString("\n") { "$DRONES|s%02d|on".format(it) }
        listOf(
            null,
            "",
            "$DRONES|quotas",
            "$DRONES|quotas|on|x",
            "$DRONES|quotas|",
            " $DRONES|quotas|on",
            "$DRONES|quotas|on ",
            "$DRONES | quotas|on",
            "$DRONES|quotas|On",
            "$DRONES|quotas|on-on-on-on-on-on-on",
            "$DRONES|Quotas|on",
            "$DRONES|q".padEnd(60, 'q') + "|on",
            "drones|quotas|on",
            "Fi.example.atak.drones|quotas|on",
            "$DRONES|quotas|on\n$DRONES|quotas|off",
            "$DRONES|quotas|on\n$DRONES|quotas|on",
            "$DRONES|ranges|short\n$DRONES|quotas|on",
            "$GUNS|quotas|off\n$DRONES|quotas|on",
            "$DRONES|quotas|on\n",
            "\n$DRONES|quotas|on",
            "$DRONES|quotas|on\n\n$GUNS|quotas|off",
            "$DRONES|quotas|on\r\n$GUNS|quotas|off",
            over,
        ).forEach { assertNull(PluginSettings.parse(it), it) }
        val atCap = (1..PluginSettings.MAX_LINES).joinToString("\n") { "$DRONES|s%02d|on".format(it) }
        assertEquals(PluginSettings.MAX_LINES, PluginSettings.parse(atCap)!!.lines.size)
    }

    @Test
    fun `is only made from valid lines, in order, each setting once, at most 32`() {
        assertFailsWith<IllegalArgumentException> { PluginSetting("x", "quotas", "on") }
        assertFailsWith<IllegalArgumentException> { PluginSetting(DRONES, "Quotas", "on") }
        assertFailsWith<IllegalArgumentException> { PluginSetting(DRONES, "quotas", "ON") }
        val one = PluginSetting(DRONES, "quotas", "on")
        assertFailsWith<IllegalArgumentException> { PluginSettings(listOf(one, one)) }
        assertFailsWith<IllegalArgumentException> { PluginSettings(listOf(PluginSetting(GUNS, "q", "a"), one)) }
        assertFailsWith<IllegalArgumentException> { PluginSettings(List(33) { PluginSetting(DRONES, "s%02d".format(it), "on") }) }
    }

    @Test
    fun `with adds a line in order and replaces one`() {
        val first = PluginSettings.NONE.with(GUNS, "quotas", "off")
        assertEquals("$GUNS|quotas|off", first.format())
        val two = first.with(DRONES, "ranges", "short")
        assertEquals("$DRONES|ranges|short\n$GUNS|quotas|off", two.format(), "in order of provider")
        val three = two.with(DRONES, "quotas", "on")
        assertEquals("$DRONES|quotas|on\n$DRONES|ranges|short\n$GUNS|quotas|off", three.format(), "then of setting")
        assertEquals(settings, three.with(DRONES, "ranges", "short"))
        val replaced = three.with(DRONES, "quotas", "off")
        assertEquals("off", replaced.value(DRONES, "quotas"))
        assertEquals(3, replaced.lines.size)
        assertEquals(
            three,
            PluginSettings.NONE
                .with(
                    GUNS,
                    "quotas",
                    "off",
                ).with(DRONES, "quotas", "on")
                .with(DRONES, "ranges", "short")
                .with(GUNS, "quotas", "off"),
        )
    }

    @Test
    fun `with refuses a new line past the cap and a word outside the grammars`() {
        val full = PluginSettings((1..PluginSettings.MAX_LINES).map { PluginSetting(DRONES, "s%02d".format(it), "on") })
        assertSame(full, full.with(GUNS, "quotas", "on"), "past the cap")
        assertEquals("off", full.with(DRONES, "s01", "off").value(DRONES, "s01"), "a replacement still fits")
        assertSame(settings, settings.with("x", "quotas", "on"))
        assertSame(settings, settings.with(DRONES, "Quotas", "on"))
        assertSame(settings, settings.with(DRONES, "quotas", "ON"))
    }

    @Test
    fun `without takes a line away and keeps the order`() {
        val less = settings.without(DRONES, "ranges")
        assertEquals("$DRONES|quotas|on\n$GUNS|quotas|off", less.format())
        assertNull(less.value(DRONES, "ranges"))
        assertEquals("on", less.value(DRONES, "quotas"))
        assertSame(settings, settings.without(DRONES, "other"), "no line, no change")
        assertSame(settings, settings.without("fi.example.atak.air", "quotas"))
        assertTrue(PluginSettings.NONE.without(DRONES, "quotas").isEmpty())
        val none =
            settings
                .without(DRONES, "quotas")
                .without(DRONES, "ranges")
                .without(GUNS, "quotas")
        assertTrue(none.isEmpty())
    }
}
