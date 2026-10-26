package fi.opendefence.atak.main.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OneToolTest {
    private val enemy = "fi.opendefence.atak.main.enemy"
    private val friendly = "fi.opendefence.atak.main.friendly"
    private val marker = "fi.opendefence.atak.main.marker"
    private val inbox = "fi.opendefence.atak.main.inbox"

    private fun merged(vararg slots: String?) = OneTool.merged(slots.toList(), marker)

    @Test
    fun `the retired tools' ids are Enemy's and Friendly's, Enemy first`() {
        assertEquals(listOf(enemy, friendly), OneTool.RETIRED)
    }

    @Test
    fun `the marker takes Enemy's slot and Friendly's comes free`() {
        assertEquals(listOf(null, inbox, "plugin", marker, null, "zoom"), merged(friendly, inbox, "plugin", enemy, null, "zoom"))
    }

    @Test
    fun `without Enemy the marker takes Friendly's slot`() {
        assertEquals(listOf("a", inbox, marker, "b", "c", "d"), merged("a", inbox, friendly, "b", "c", "d"))
        assertEquals(listOf(marker, inbox, null, null, null, null), merged(enemy, inbox, null, null, null, null))
    }

    @Test
    fun `a toolbar without them stays as it is`() {
        assertNull(merged(null, inbox, "a", null, null, null))
        assertNull(merged(marker, inbox, null, null, null, null))
    }

    @Test
    fun `a marker already on the toolbar stays where it is and is not doubled`() {
        assertEquals(listOf(null, inbox, marker, null, null, null), merged(enemy, inbox, marker, friendly, null, null))
    }

    @Test
    fun `a second Enemy button goes too`() {
        assertEquals(listOf(null, marker, inbox, null, null, null), merged(friendly, enemy, inbox, enemy, null, null))
    }
}
