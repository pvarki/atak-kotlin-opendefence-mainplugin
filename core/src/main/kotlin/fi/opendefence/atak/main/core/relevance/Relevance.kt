package fi.opendefence.atak.main.core.relevance

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** How old an item looks on the map. */
enum class Freshness {
    FRESH,
    AGING,
    STALE,
}

/** Hours until an enemy observation is stale, unless the published setup sets other (owner, 2026-10-17). */
const val STALE_HOURS_DEFAULT = 24

/** The stale hours a setup may set: an hour to 30 days. */
val STALE_HOURS = 1..720

/** The stale hours an admin picks from: 6 h, 12 h, a day, two days and a week. */
val STALE_HOURS_CHOICES = listOf(6, 12, 24, 48, 168)

/** [STALE_HOURS_CHOICES] with each of [kept] among them, in order: a setup may hold another value, e.g. from a template. */
fun staleChoices(vararg kept: Int): List<Int> = (STALE_HOURS_CHOICES + kept.toList()).distinct().sorted()

/** Stale [hours] as an age to show: hours up to two days, whole days beyond, so a week reads 7 d. */
fun staleAge(hours: Int): Age =
    when {
        hours > 2 * DAY_HOURS && hours % DAY_HOURS == 0 -> Age((hours / DAY_HOURS).toLong(), AgeUnit.DAYS)
        else -> Age(hours.toLong(), AgeUnit.HOURS)
    }

/** An observation's lifetime in milliseconds for [hours] stale hours. */
fun lifetimeMs(hours: Int): Long = hours * HOUR_MS

/**
 * The CoT `stale` of a mark of CoT [type] observed at [observedAt], epoch milliseconds: after the admin's [hours] if it
 * [ages], else after a year, as ATAK gives a point a user places.
 */
fun staleAt(
    observedAt: Long,
    type: String,
    hours: Int,
): Long = observedAt + if (ages(type)) lifetimeMs(hours) else YEAR_DAYS * DAY_HOURS * HOUR_MS

/**
 * Fresh for the first half of its lifetime, aging for the second, stale after. Times are epoch milliseconds. An
 * observation time in the future (clock skew between devices) counts as fresh.
 */
fun freshness(
    observedAt: Long,
    now: Long,
    lifetime: Long,
): Freshness {
    require(lifetime > 0) { "lifetime must be positive" }
    val age = now - observedAt
    return when {
        age < lifetime / 2 -> Freshness.FRESH
        age < lifetime -> Freshness.AGING
        else -> Freshness.STALE
    }
}

/**
 * How old a mark of CoT [cotType] seen at [since] looks at [now], as its map label tells it: null when it never
 * [ages], or when its time is not known. The one Stale rule: whatever else tells a mark stale asks this.
 */
fun freshness(
    cotType: String,
    since: Long?,
    now: Long,
    lifetime: Long,
): Freshness? = since?.takeIf { ages(cotType) }?.let { freshness(it, now, lifetime) }

/**
 * Whether a CoT type is someone else's, the marks that age on the map: hostile, unknown and neutral, and the other
 * non-friendly affiliations other clients send (suspect, joker, faker, pending). Friend and assumed friend never age.
 */
fun ages(cotType: String): Boolean = cotType.length > 3 && cotType.startsWith("a-") && cotType[3] == '-' && cotType[2] !in "fa"

/** The units an age is told in. */
enum class AgeUnit {
    MINUTES,
    HOURS,
    DAYS,
}

/** An age in whole [unit]s. */
data class Age(
    val count: Long,
    val unit: AgeUnit,
) {
    /** Under a minute: told as now, never as `0 min ago`. */
    val now: Boolean get() = unit == AgeUnit.MINUTES && count < 1
}

/**
 * The age since [observedAt] in the largest whole unit that fits: minutes under an hour, hours under a day, then days.
 * Never negative: a clock running ahead on the sender counts as now.
 */
fun age(
    observedAt: Long,
    now: Long,
): Age {
    val minutes = ((now - observedAt) / MINUTE_MS).coerceAtLeast(0)
    return when {
        minutes < HOUR_MINUTES -> Age(minutes, AgeUnit.MINUTES)
        minutes < DAY_MINUTES -> Age(minutes / HOUR_MINUTES, AgeUnit.HOURS)
        else -> Age(minutes / DAY_MINUTES, AgeUnit.DAYS)
    }
}

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val HOUR_MINUTES = 60L
private const val DAY_MINUTES = 24 * HOUR_MINUTES
private const val DAY_HOURS = 24
private const val YEAR_DAYS = 365

private const val EARTH_RADIUS_M = 6_371_008.8 // mean radius

/**
 * Great-circle distance in metres between two WGS84 points, by the haversine formula on a sphere. Good to about 0.5 %,
 * plenty for "is this near me".
 */
fun distanceMeters(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val h = sin(dLat / 2).let { it * it } + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
    return 2 * EARTH_RADIUS_M * asin(sqrt(min(1.0, h)))
}

/** Initial great-circle bearing in whole degrees true, 0 to 359, from the first point towards the second. */
fun bearingDegrees(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Int {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLon = Math.toRadians(lon2 - lon1)
    val y = sin(dLon) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
    val degrees = Math.toDegrees(atan2(y, x))
    return (Math.round(degrees).toInt() % 360 + 360) % 360
}
