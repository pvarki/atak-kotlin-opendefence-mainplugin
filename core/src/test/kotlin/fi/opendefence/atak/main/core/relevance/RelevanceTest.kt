package fi.opendefence.atak.main.core.relevance

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RelevanceTest {
    private val life = lifetimeMs(STALE_HOURS_DEFAULT)

    @Test
    fun `ages in three steps`() {
        assertEquals(Freshness.FRESH, freshness(0, 0, life))
        assertEquals(Freshness.FRESH, freshness(0, life / 2 - 1, life))
        assertEquals(Freshness.AGING, freshness(0, life / 2, life))
        assertEquals(Freshness.AGING, freshness(0, life - 1, life))
        assertEquals(Freshness.STALE, freshness(0, life, life))
    }

    @Test
    fun `stale after a day`() = assertEquals(24 * 60 * 60_000L, life)

    @Test
    fun `an admin picks stale hours from five, and keeps any other the setup holds`() {
        assertEquals(listOf(6, 12, 24, 48, 168), staleChoices())
        assertEquals(listOf(6, 12, 24, 36, 48, 168), staleChoices(36, 24))
        assertEquals(listOf(1, 6, 12, 24, 48, 168, 720), staleChoices(720, 1))
        assertTrue(STALE_HOURS_CHOICES.all { it in STALE_HOURS } && STALE_HOURS_DEFAULT in STALE_HOURS_CHOICES)
    }

    @Test
    fun `stale hours read in hours up to two days, then in whole days`() {
        assertEquals(Age(6, AgeUnit.HOURS), staleAge(6))
        assertEquals(Age(48, AgeUnit.HOURS), staleAge(48))
        assertEquals(Age(7, AgeUnit.DAYS), staleAge(168))
        assertEquals(Age(3, AgeUnit.DAYS), staleAge(72))
        assertEquals(Age(50, AgeUnit.HOURS), staleAge(50))
        assertEquals(Age(30, AgeUnit.DAYS), staleAge(720))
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

    @Test
    fun `bears to the compass points`() {
        assertEquals(0, bearingDegrees(60.0, 25.0, 61.0, 25.0))
        assertEquals(180, bearingDegrees(61.0, 25.0, 60.0, 25.0))
        assertEquals(90, bearingDegrees(0.0, 25.0, 0.0, 26.0))
        assertEquals(270, bearingDegrees(0.0, 26.0, 0.0, 25.0))
        assertEquals(0, bearingDegrees(60.0, 25.0, 60.0, 25.0)) // same point: north, not NaN
        assertTrue(bearingDegrees(60.17, 24.94, 60.18, 24.96) in 40..60) // north-east across Helsinki
    }

    private fun assertClose(
        expected: Double,
        actual: Double,
        tolerance: Double,
    ) = assertTrue(abs(expected - actual) <= tolerance, "expected $expected ± $tolerance, was $actual")

    @Test
    fun `only someone else's marks age`() {
        assertTrue(ages("a-h-G-U-C-I") && ages("a-u-G") && ages("a-n-G"))
        assertTrue(ages("a-s-G") && ages("a-j-A") && ages("a-k-G-E") && ages("a-p-G"), "suspect, joker, faker, pending")
        assertFalse(ages("a-f-G-U-C-I") || ages("a-a-G"), "friend and assumed friend")
        assertFalse(ages("b-m-p-s-m") || ages("u-d-f") || ages("a-h") || ages("a-") || ages(""))
    }

    @Test
    fun `a mark's label ages only someone else's mark of a known time`() {
        assertEquals(Freshness.STALE, freshness("a-h-G", 0, life, life))
        assertEquals(Freshness.AGING, freshness("a-u-G", 0, life - 1, life))
        assertEquals(null, freshness("a-f-G", 0, life, life), "never ages")
        assertEquals(null, freshness("a-h-G", null, life, life), "no time")
    }

    @Test
    fun `a mark's CoT stale counts from its observation, a year for a mark that never ages`() {
        val placed = 1_792_490_400_000L
        assertEquals(placed + 6 * 3_600_000L, staleAt(placed, "a-h-G-U-C-I", 6))
        assertEquals(placed + 720 * 3_600_000L, staleAt(placed, "a-u-G", 720))
        assertEquals(placed + 365 * 24 * 3_600_000L, staleAt(placed, "a-f-G-U-C-I", 6))
        assertEquals(placed + 365 * 24 * 3_600_000L, staleAt(placed, "b-m-p-s-m", 6))
    }

    @Test
    fun `age is in the largest whole unit and never negative`() {
        val minute = 60_000L
        assertEquals(Age(0, AgeUnit.MINUTES), age(1_000, 59_999 + 1_000))
        assertEquals(Age(12, AgeUnit.MINUTES), age(0, 12 * minute + 30_000))
        assertEquals(Age(59, AgeUnit.MINUTES), age(0, 60 * minute - 1))
        assertEquals(Age(1, AgeUnit.HOURS), age(0, 60 * minute))
        assertEquals(Age(23, AgeUnit.HOURS), age(0, 24 * 60 * minute - 1))
        assertEquals(Age(1, AgeUnit.DAYS), age(0, 24 * 60 * minute))
        assertEquals(Age(3, AgeUnit.DAYS), age(0, 3 * 24 * 60 * minute + 5 * 60 * minute))
        assertEquals(Age(0, AgeUnit.MINUTES), age(10_000, 0), "the sender's clock ahead")
    }

    @Test
    fun `under a minute is now, never 0 min ago`() {
        assertTrue(Age(0, AgeUnit.MINUTES).now)
        assertFalse(Age(1, AgeUnit.MINUTES).now)
        assertFalse(Age(0, AgeUnit.HOURS).now, "not an age the clock gives, and not now")
        assertFalse(Age(0, AgeUnit.DAYS).now)
    }
}
