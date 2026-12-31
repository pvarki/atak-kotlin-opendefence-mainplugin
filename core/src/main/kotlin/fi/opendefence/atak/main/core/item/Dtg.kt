package fi.opendefence.atak.main.core.item

import java.util.Locale

// Declared before DTG: a file's top-level properties start in the order they appear.
private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

/**
 * A date-time group as ODMain reads one: `DDHHMMZMONYYYY`, the older `DDHHMMMONYY`, and another client's, with a zone
 * letter (not J) and either year. Both inner groups stay non-capturing: the title's stamp pattern counts its own.
 */
internal val DTG = Regex("[0-9]{6}[A-IK-Z]?(?:${MONTHS.joinToString("|")})(?:[0-9]{4}|[0-9]{2})")

private const val HOUR_MS = 3_600_000L
private const val MINUTE_MS = 60_000L
private const val DAY_MS = 86_400_000L
private const val FIRST_MS = -62_167_219_200_000L // 0000-01-01T00:00Z
private const val LAST_MS = 253_402_300_799_999L // 9999-12-31T23:59:59.999Z

// The zone letters from -12 to +12 hours: Z is 0, A to I are +1 to +9, K to M +10 to +12 (no J), N to Y -1 to -12.
private const val ZONES = "YXWVUTSRQPONZABCDEFGHIKLM" // pragma: allowlist secret
private const val ZONE_HOURS = 12L

// Days from 0000-03-01 to 1970-01-01. A year starts in March here, so a leap day ends its year.
internal const val EPOCH_FROM_MARCH = 719_468L
private const val ERA_DAYS = 146_097L // 400 years
private const val CENTURY = 36_524L
private const val FOUR_YEARS = 1_460L
private const val YEAR_DAYS = 365L
private const val MONTHS_DAYS = 153L // March to July, a run of 31, 30, 31, 30, 31 days

// The shift of the clock a DTG reads: [offset] when a zone letter names it, whole hours up to 12 either way; else UTC.
private fun zone(offset: Long): Long = if (offset % HOUR_MS == 0L && offset / HOUR_MS in -ZONE_HOURS..ZONE_HOURS) offset else 0L

// [time] on a clock [shift] ahead of UTC, kept within the years 0 to 9999, so every Long formats and nothing overflows.
private fun local(
    time: Long,
    shift: Long,
): Long = (time.coerceIn(FIRST_MS, LAST_MS) + shift).coerceIn(FIRST_MS, LAST_MS)

/**
 * The date-time group of [time], epoch milliseconds, on a phone whose clock is [offset] ms ahead of UTC then:
 * `DDHHMMZMONYYYY`, the phone's local time, its zone letter and a 4-digit year, e.g. `161605COCT2026`. An [offset] a
 * zone letter does not name (not whole hours, or past 12 hours) gives UTC and `Z`. The seconds are cut, never rounded.
 * Every [time] formats: one outside the years 0 to 9999 reads as the nearest end of them. Remarks of a mark ODMain
 * places start with it ([Remarks.sent]).
 */
fun dtgOf(
    time: Long,
    offset: Long,
): String {
    val shift = zone(offset)
    val at = local(time, shift)
    val day = Math.floorDiv(at, DAY_MS)
    val minute = (at - day * DAY_MS) / MINUTE_MS
    val date = civil(day)
    val letter = ZONES[(ZONE_HOURS + shift / HOUR_MS).toInt()]
    return String.format(
        Locale.ROOT,
        "%02d%02d%02d%c%s%04d",
        date % 100,
        minute / 60,
        minute % 60,
        letter,
        MONTHS[(date / 100 % 100 - 1).toInt()],
        date / 10_000,
    )
}

/**
 * The Gregorian date of [epochDay], days since 1970-01-01, as one number: year, month, day, 20261230. A year before 0
 * makes it negative: -0001-12-31 is -8769.
 */
internal fun civil(epochDay: Long): Long {
    // Days since 0000-03-01, in 400-year eras, so a leap day ends its year.
    val z = epochDay + EPOCH_FROM_MARCH
    val era = (if (z >= 0) z else z - ERA_DAYS + 1) / ERA_DAYS
    val inEra = z - era * ERA_DAYS
    val year = (inEra - inEra / FOUR_YEARS + inEra / CENTURY - inEra / (ERA_DAYS - 1)) / YEAR_DAYS
    val inYear = inEra - (YEAR_DAYS * year + year / 4 - year / 100)
    val month = (5 * inYear + 2) / MONTHS_DAYS
    val day = inYear - (MONTHS_DAYS * month + 2) / 5 + 1
    val calendar = if (month < 10) month + 3 else month - 9
    return ((year + era * 400 + (if (calendar <= 2) 1 else 0)) * 100 + calendar) * 100 + day
}
