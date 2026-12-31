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
private const val FIRST_DAY = -719_528L // 0000-01-01
private const val LAST_DAY = 2_932_896L // 9999-12-31

// The zone letters from -12 to +12 hours: Z is 0, A to I are +1 to +9, K to M +10 to +12 (no J), N to Y -1 to -12.
private const val ZONES = "YXWVUTSRQPONZABCDEFGHIKLM" // pragma: allowlist secret
private const val ZONE_HOURS = 12L
private const val DAY_LENGTH = 2 // the DD of a DTG
private const val HHMM_LENGTH = 4
private const val ZONE_END = DAY_LENGTH + HHMM_LENGTH + 1 // a DTG's day, hour, minute and zone letter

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
): Long = (time.coerceIn(FIRST_MS, LAST_MS) + shift.coerceIn(-DAY_MS, DAY_MS)).coerceIn(FIRST_MS, LAST_MS)

// The hour and minute of a local instant, `1430`.
private fun hhmm(at: Long): String {
    val minute = (at - Math.floorDiv(at, DAY_MS) * DAY_MS) / MINUTE_MS
    return String.format(Locale.ROOT, "%02d%02d", minute / 60, minute % 60)
}

// The epoch minute of [time], kept within the years 0 to 9999: two times in one are one time on any clock.
private fun epochMinute(time: Long): Long = Math.floorDiv(time.coerceIn(FIRST_MS, LAST_MS), MINUTE_MS)

// A DTG's day, zone letter, month and year, without its hour and minute: two DTGs with the same one share a clock and a day.
private fun dayOf(dtg: String): String = dtg.substring(0, DAY_LENGTH) + dtg.substring(DAY_LENGTH + HHMM_LENGTH)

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
    val date = civil(Math.floorDiv(at, DAY_MS))
    val letter = ZONES[(ZONE_HOURS + shift / HOUR_MS).toInt()]
    return String.format(
        Locale.ROOT,
        "%02d%s%c%s%04d",
        date % 100,
        hhmm(at),
        letter,
        MONTHS[(date / 100 % 100 - 1).toInt()],
        date / 10_000,
    )
}

/**
 * When [time] was, as this phone states it: `1430` on the local day of [now], else [dtgOf]. [offset] gives the clock's
 * shift ahead of UTC at an instant, as `LocalClock` takes it; the shorthand is always local.
 */
fun shownAt(
    time: Long,
    now: Long,
    offset: (Long) -> Long,
): String {
    val shift = offset(time)
    val at = local(time, shift)
    if (Math.floorDiv(at, DAY_MS) != Math.floorDiv(local(now, offset(now)), DAY_MS)) return dtgOf(time, shift)
    return hhmm(at)
}

/**
 * [shownAt] for a place too narrow for a DTG on one line: `1430` alone on the local day of [now]; else the full DTG
 * in two lines, split after its zone letter, `291842B` over `DEC2026`.
 */
fun shownLinesAt(
    time: Long,
    now: Long,
    offset: (Long) -> Long,
): List<String> {
    val shown = shownAt(time, now, offset)
    if (shown.length == HHMM_LENGTH) return listOf(shown)
    return listOf(shown.substring(0, ZONE_END), shown.substring(ZONE_END))
}

/**
 * The phone's local time of [time], `1449`, whatever the day: for a place where a heading or an axis names the day.
 * [offset] as [shownAt] takes it.
 */
fun clockAt(
    time: Long,
    offset: (Long) -> Long,
): String = hhmm(local(time, offset(time)))

/**
 * From [from] to [to] as clock times, `1449–1456`, for a place where a heading or an axis names the day. One time for a
 * span within a minute. [offset] as [shownAt] takes it.
 */
fun clockSpanAt(
    from: Long,
    to: Long,
    offset: (Long) -> Long,
): String {
    val a = clockAt(from, offset)
    return if (epochMinute(from) == epochMinute(to)) a else "$a–${clockAt(to, offset)}"
}

/**
 * From [from] to [to] as this phone states it: `1449–1456` within today; `282310BDEC2026–2340` within an earlier day,
 * the start in full; across midnight both ends in full, `282310BDEC2026–291105BDEC2026`. One time for a span within a
 * minute. [offset] as [shownAt] takes it.
 */
fun spanAt(
    from: Long,
    to: Long,
    now: Long,
    offset: (Long) -> Long,
): String {
    val a = shownAt(from, now, offset)
    val b = shownAt(to, now, offset)
    // Not by the words: the hour the clock goes back reads twice, 0330 and 0330 an hour apart.
    if (epochMinute(from) == epochMinute(to)) return a
    if (a.length == HHMM_LENGTH && b.length == HHMM_LENGTH) return "$a–$b"
    val start = dtgOf(from, offset(from))
    val end = dtgOf(to, offset(to))
    // Its end as the start's clock reads it: UTC where the start's zone letter is Z for an offset no letter names.
    val last = hhmm(local(to, zone(offset(to))))
    return if (dayOf(start) == dayOf(end)) "$start–$last" else "$start–$end"
}

/** The local day [epochDay], days since 1970-01-01, as a heading names it: `28DEC2026`. Clamped as [dtgOf] is. */
fun dateOf(epochDay: Long): String {
    val date = civil(epochDay.coerceIn(FIRST_DAY, LAST_DAY))
    return String.format(Locale.ROOT, "%02d%s%04d", date % 100, MONTHS[(date / 100 % 100 - 1).toInt()], date / 10_000)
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
