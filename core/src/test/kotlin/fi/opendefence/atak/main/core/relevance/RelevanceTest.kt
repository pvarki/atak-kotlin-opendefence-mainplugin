package fi.opendefence.atak.main.core.relevance

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RelevanceTest {
    private val life = ENEMY_OBSERVATION_LIFETIME_MS

    @Test
    fun `ages in three steps`() {
        assertEquals(Freshness.FRESH, freshness(0, 0, life))
        assertEquals(Freshness.FRESH, freshness(0, life / 2 - 1, life))
        assertEquals(Freshness.AGING, freshness(0, life / 2, life))
        assertEquals(Freshness.AGING, freshness(0, life - 1, life))
        assertEquals(Freshness.STALE, freshness(0, life, life))
    }

    @Test
    fun `a time in the future counts as fresh`() = assertEquals(Freshness.FRESH, freshness(10_000, 0, life))

    @Test
    fun `a lifetime must be positive`() {
        assertFailsWith<IllegalArgumentException> { freshness(0, 0, 0) }
    }

    @Test
    fun `measures known distances`() {
        assertEquals(0.0, distanceMeters(60.17, 24.94, 60.17, 24.94))
        // One degree of latitude on the mean sphere.
        assertClose(111_195.0, distanceMeters(60.0, 25.0, 61.0, 25.0), 1.0)
        // Helsinki to Tampere, about 160 km.
        assertClose(160_000.0, distanceMeters(60.1699, 24.9384, 61.4978, 23.7610), 2_000.0)
        // Antipodes: half the circumference, without NaN from rounding.
        assertClose(Math.PI * 6_371_008.8, distanceMeters(0.0, 0.0, 0.0, 180.0), 1.0)
    }

    private fun assertClose(
        expected: Double,
        actual: Double,
        tolerance: Double,
    ) = assertTrue(abs(expected - actual) <= tolerance, "expected $expected ± $tolerance, was $actual")
}
