package fi.opendefence.atak.main.core.sheet

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SwipeTest {
    @Test
    fun `a short sheet closes after 96 dp`() {
        assertFalse(swipeDismisses(95f, 200f, 0f))
        assertTrue(swipeDismisses(96f, 200f, 0f))
        assertTrue(swipeDismisses(96f, 384f, 0f), "a quarter of 384 dp is 96 dp")
    }

    @Test
    fun `a tall sheet needs a quarter of its height`() {
        assertFalse(swipeDismisses(149f, 600f, 0f))
        assertTrue(swipeDismisses(150f, 600f, 0f))
    }

    @Test
    fun `a flick closes after 24 dp`() {
        assertTrue(swipeDismisses(24f, 600f, 1000f))
        assertFalse(swipeDismisses(23f, 600f, 5000f), "too short to be a flick")
        assertFalse(swipeDismisses(80f, 600f, 999f), "too slow")
    }

    @Test
    fun `a short pull springs back, whatever the flick`() {
        assertFalse(swipeDismisses(40f, 300f, -2000f))
        assertFalse(swipeDismisses(0f, 300f, 0f))
    }

    @Test
    fun `a long pull closes, even flicked back up`() {
        assertTrue(swipeDismisses(150f, 300f, -2000f), "D2: the distance alone decides")
    }
}
