package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.SetupMeta
import fi.opendefence.atak.main.core.inbox.Parsed
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * [MyMarks] in the local preference `odmain_local_my_marks`, one mark per line as [format] writes it. A data package can
 * set any preference, so [parse] reads it as untrusted text: a line is taken only when every field is exactly what
 * [format] writes for its state; anything else is skipped and counted, for the AUDIT line. It never throws.
 *
 * A line: `uid|set|kind|identity|placed|state|contact|feed|t1|t2|x|roles|phones|rolesAt|previous`, where the
 * state's own fields are the feed's contact uid and name, up to two times, and `x`: who removed it, the provider, `b` for
 * a send of many marks at once and `u` for an update. A held mark (`Q`) keeps no times: one an older build wrote is read
 * and dropped. Its `x` is `n` for a first send never handed to Data Sync, `u` for an update, else empty. The unknown
 * case is the safe one: a bare `Q`, as older builds wrote, reads as handed over, for the feed may have the mark. An
 * update is never a first send.
 */
object MyMarksText {
    /** The longest text kept: the most valuable marks that fit, as [MyMarks] would keep them. */
    const val MAX_TEXT = 256 * 1024
    private const val FIELDS = 15
    private const val MAX_LINE = 8 * 1024
    private const val BATCH = "b"
    private const val UPDATE = "u"
    private const val NEVER_HANDED = "n"
    private val SENDING_FLAGS = setOf("", BATCH, UPDATE, BATCH + UPDATE)
    private val HELD_FLAGS = setOf("", UPDATE, NEVER_HANDED)
    private val UPDATE_FLAGS = setOf("", UPDATE)
    private val NO_FLAGS = setOf("")
    private val COORDINATE = Regex("-?[0-9]{1,3}(\\.[0-9]{1,17})?(E-?[0-9]{1,2})?")

    fun format(marks: MyMarks): String {
        val lines = marks.all.associate { it.uid to line(it) }
        // The most valuable first, while their lines and a newline each still fit.
        val kept = HashSet<String>()
        var size = -1
        for (mark in marks.byValue()) {
            size += lines.getValue(mark.uid).length + 1
            if (size > MAX_TEXT) break
            kept += mark.uid
        }
        return marks.all.filter { it.uid in kept }.joinToString("\n") { lines.getValue(it.uid) }
    }

    fun parse(text: String?): Parsed<MyMarks> {
        val marks = MyMarks()
        if (text == null) return Parsed(marks, 0)
        if (text.length > MAX_TEXT) return Parsed(marks, 1)
        var skipped = 0
        for (line in text.split('\n')) {
            if (line.isEmpty()) continue
            val mark = mark(line)
            if (mark == null || mark.uid in marks) skipped++ else marks.restore(mark)
        }
        return Parsed(marks, skipped + marks.evicted)
    }

    private fun line(mark: MyMark): String {
        val s = mark.state
        val times =
            when (s) {
                is SendState.Sending -> listOf(s.at, null)
                is SendState.InFeed -> listOf(s.confirmedAt, null)
                is SendState.Removing -> listOf(s.at, null)
                else -> listOf(null, null)
            }
        val x =
            when (s) {
                is SendState.Removed -> s.by.wire
                is SendState.Handed -> s.provider
                is SendState.Shared -> s.provider
                is SendState.Sending -> (if (s.batch) BATCH else "") + (if (s.update) UPDATE else "")
                is SendState.Queued -> held(s)
                is SendState.NotConfirmed -> if (s.update) UPDATE else ""
                else -> ""
            }
        val feed = (s as? SendState.Removed)?.feed ?: mark.feed
        val roles = mark.roles
        return listOf(
            mark.uid,
            mark.setId.orEmpty(),
            mark.kind.wire,
            mark.identity.cot.toString(),
            mark.placedAt.toString(),
            token(s),
            feed?.contactUid.orEmpty(),
            feed?.name.orEmpty(),
            times[0]?.toString().orEmpty(),
            times[1]?.toString().orEmpty(),
            x,
            roles?.roles?.joinToString(",").orEmpty(),
            roles?.uids?.joinToString(",").orEmpty(),
            roles?.at?.toString().orEmpty(),
            mark.previous?.let { "${it.lat},${it.lon}" }.orEmpty(),
        ).joinToString("|")
    }

    // A first send is told only while no send of it was handed to Data Sync.
    private fun held(state: SendState.Queued): String =
        when (state.held) {
            Held.UPDATE -> UPDATE
            Held.AGAIN -> ""
            Held.FIRST -> NEVER_HANDED
        }

    private fun token(state: SendState): String =
        when (state) {
            SendState.Local -> "L"
            is SendState.Sending -> "S"
            is SendState.Queued -> "Q"
            is SendState.InFeed -> "F"
            is SendState.NotConfirmed -> "N"
            is SendState.Changed -> "C"
            is SendState.Removing -> "R"
            is SendState.Removed -> "X"
            is SendState.Handed -> "H"
            is SendState.Shared -> "D"
        }

    // The mark on [line], or null unless every field is exactly what [format] writes.
    private fun mark(line: String): MyMark? {
        if (line.length > MAX_LINE) return null
        val f = line.split('|').takeIf { it.size == FIELDS } ?: return null
        val kind = MarkKind.entries.firstOrNull { it.wire == f[2] } ?: return null
        val identity = Identity.entries.firstOrNull { it.cot.toString() == f[3] } ?: return null
        val placed = time(f[4]) ?: return null
        val state = state(f[5], f[6], f[7], f[8], f[9], f[10]) ?: return null
        val roles = if (f[11].isEmpty() && f[12].isEmpty() && f[13].isEmpty()) null else roles(f[11], f[12], f[13]) ?: return null
        val previous = if (f[14].isEmpty()) null else previous(f[14]) ?: return null
        return try {
            MyMark(f[0], f[1].ifEmpty { null }, kind, identity, placed, state, roles, previous)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    // The state named by [token] with its own fields set and every other field empty, or null.
    private fun state(
        token: String,
        contact: String,
        name: String,
        t1: String,
        t2: String,
        x: String,
    ): SendState? {
        val feed = Feed.of(contact, name)
        val noFeed = contact.isEmpty() && name.isEmpty()
        val at = time(t1)
        val bare = t1.isEmpty() && t2.isEmpty()
        return when (token) {
            "L" -> {
                SendState.Local.takeIf { noFeed && bare && x.isEmpty() }
            }

            "H" -> {
                SendState.Handed(x).takeIf { noFeed && bare }
            }

            "D" -> {
                SendState.Shared(x).takeIf { noFeed && bare }
            }

            "X" -> {
                val by = RemovedBy.entries.firstOrNull { it.wire == x }
                if (by != null && bare && (feed != null || noFeed)) SendState.Removed(by, feed) else null
            }

            else -> {
                feedState(token, feed ?: return null, at, t1, t2, x)
            }
        }
    }

    private fun feedState(
        token: String,
        feed: Feed,
        at: Long?,
        t1: String,
        t2: String,
        x: String,
    ): SendState? {
        val flags =
            when (token) {
                "S" -> SENDING_FLAGS
                "Q" -> HELD_FLAGS
                "N" -> UPDATE_FLAGS
                else -> NO_FLAGS
            }
        if (x !in flags) return null
        val batch = x.startsWith(BATCH)
        val update = x.endsWith(UPDATE)
        val second = if (t2.isEmpty()) null else time(t2) ?: return null
        val held =
            when {
                update -> Held.UPDATE
                x == NEVER_HANDED -> Held.FIRST
                else -> Held.AGAIN
            }
        return when (token) {
            "S" -> SendState.Sending(feed, at ?: return null, batch, update).takeIf { second == null }

            // t2: when an older build saw a server again, read and dropped
            "Q" -> SendState.Queued(feed, held).takeIf { t1.isEmpty() }

            "F" -> if (t1.isEmpty()) SendState.InFeed(feed, null).takeIf { second == null } else at?.let { SendState.InFeed(feed, it) }

            "N" -> SendState.NotConfirmed(feed, update).takeIf { t1.isEmpty() && second == null }

            "C" -> SendState.Changed(feed).takeIf { t1.isEmpty() && second == null }

            "R" -> SendState.Removing(feed, at ?: return null).takeIf { second == null }

            else -> null
        }
    }

    private fun roles(
        roles: String,
        phones: String,
        at: String,
    ): RoleSend? {
        val uids = phones.split(',')
        val time = time(at) ?: return null
        if (uids.size != uids.toSet().size) return null
        return try {
            RoleSend(roles.split(','), uids.toSet(), time)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun previous(text: String): Point? {
        val parts = text.split(',').takeIf { it.size == 2 && it.all(COORDINATE::matches) } ?: return null
        return Point(parts[0].toDouble(), parts[1].toDouble()).takeIf { it.valid }
    }

    private fun time(text: String): Long? = text.takeIf(SetupMeta.NUMBER::matches)?.toLong()
}
