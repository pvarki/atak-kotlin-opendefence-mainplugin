package fi.opendefence.atak.main.core

import fi.opendefence.atak.main.core.TwoTools.MARKER
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TwoToolsTest {
    private val enemy = "fi.opendefence.atak.main.enemy"
    private val friendly = "fi.opendefence.atak.main.friendly"
    private val inbox = "fi.opendefence.atak.main.inbox"
    private val menu = "fi.opendefence.atak.main.menu"

    private fun back(vararg slots: String?) = TwoTools.back(slots.toList(), enemy, friendly)

    @Test
    fun `Enemy takes the marker's slot and Friendly the first free one`() {
        assertEquals(listOf(friendly, inbox, "plugin", enemy, null, "zoom"), back(null, inbox, "plugin", MARKER, null, "zoom"))
    }

    @Test
    fun `a full toolbar gets Enemy back and no Friendly over another button`() {
        assertEquals(listOf("a", inbox, enemy, "b", "c", "d"), back("a", inbox, MARKER, "b", "c", "d"))
    }

    @Test
    fun `Friendly may take a slot right of Enemy`() {
        assertEquals(listOf(enemy, friendly, inbox, "a", "b", "c"), back(MARKER, null, inbox, "a", "b", "c"))
    }

    @Test
    fun `a toolbar without the marker button stays as it is`() {
        assertNull(back(null, inbox, "a", null, null, null))
        assertNull(back(enemy, friendly, inbox, null, null, null))
    }

    @Test
    fun `a tool already on the toolbar stays where it is and is not doubled`() {
        assertEquals(listOf(friendly, null, enemy, inbox, null, null), back(friendly, MARKER, enemy, inbox, null, null))
    }

    @Test
    fun `a second marker button goes too`() {
        assertEquals(listOf(enemy, friendly, inbox, null, null, null), back(MARKER, MARKER, inbox, null, null, null))
    }
}
