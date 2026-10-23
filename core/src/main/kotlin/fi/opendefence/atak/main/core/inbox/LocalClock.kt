package fi.opendefence.atak.main.core.inbox

/**
 * The phone's clock from [from] to [to], epoch milliseconds, so that hours and days are the phone's own across a summer
 * time change: how far it runs ahead of UTC at each instant, as `offset` says. `offset` is asked at the start of each
 * day of the span and, where two differ, down to the millisecond the clock changed; a clock that changes and changes
 * back within a day is taken as never changed. A time before [from] or after [to] takes the offset at that end. A time
 * before 1970 is never asked.
 */
class LocalClock(
    offset: (Long) -> Long,
    val from: Long,
    val to: Long,
) {
    // Each offset and the instant it holds from, oldest first; the first holds from any time before.
    private val starts = ArrayList<Long>()
    private val offsets = ArrayList<Long>()

    init {
        require(from <= to) { "a span" }
        var at = from
        var now = offset(from)
        starts.add(Long.MIN_VALUE)
        offsets.add(now)
        while (at < to) {
            val next = minOf(at + TimelineHours.DAY_MS, to)
            val then = offset(next)
            if (then != now) {
                var lo = at // still the old offset
                var hi = next // already the new one
                while (hi - lo > 1) {
                    val mid = lo + (hi - lo) / 2
                    if (offset(mid) == now) lo = mid else hi = mid
                }
                starts.add(hi)
                offsets.add(then)
                now = then
            }
            at = next
        }
    }

    /** How far the clock runs ahead of UTC at [time], in milliseconds. */
    fun offset(time: Long): Long {
        var i = starts.size - 1
        while (starts[i] > time) i--
        return offsets[i]
    }

    /** The local day [time] falls on, counted from 1970-01-01, 0. */
    fun date(time: Long): Long = (time + offset(time)) / TimelineHours.DAY_MS

    /** The start of the local [unit], an hour or a day, that holds [time]: across a change, at the start's own offset. */
    fun start(
        time: Long,
        unit: Long,
    ): Long {
        val local = (time + offset(time)) / unit * unit
        return local - offset(local - offset(time))
    }

    /**
     * Each instant after [after] up to [until], oldest first, at which the local clock shows a whole [step], which
     * divides a day, with what it shows then, in milliseconds since a local 1970-01-01: a local time the clock showed
     * twice, as it went back, is there twice; one it skipped is not there.
     */
    fun every(
        step: Long,
        after: Long,
        until: Long,
    ): List<Pair<Long, Long>> {
        require(step > 0 && TimelineHours.DAY_MS % step == 0L) { "a step that divides a day" }
        val out = ArrayList<Pair<Long, Long>>()
        for (i in starts.indices) {
            val o = offsets[i]
            val begin = maxOf(starts[i], after + 1)
            val end = minOf(starts.getOrNull(i + 1)?.minus(1) ?: Long.MAX_VALUE, until) // the last instant at [o]
            if (begin > end) continue
            var local = (begin + o + step - 1) / step * step
            while (local - o <= end) {
                out.add(local - o to local)
                local += step
            }
        }
        return out
    }
}
