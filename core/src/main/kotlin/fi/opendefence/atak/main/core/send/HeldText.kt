package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Parsed
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isProvider
import fi.opendefence.atak.main.core.item.isUid

/**
 * What is kept over a restart (`held_sends.txt`): a line each, the answers held for a TAK server and then the requests
 * this device made, each oldest first.
 *
 * - An answer: `A|<answer uid>|<feed contact uid>|<feed name>|` and the fields of its `__odmain` detail, as
 *   [OdmainDetail.ANSWER_KEYS] names them: `ans|<request id>|<state>|<line>|<label>`.
 * - A request that waits for a TAK server: `R|<id>|<topic>|<target>|<to>|<x, comma-joined, may be empty>|<asked, epoch ms>|
 *   <unit or empty>|<1 for an area, or empty>|<feed contact uid>|<feed name>|<label>|<name or empty>`. A name that cannot
 *   be kept is written empty.
 * - A request that went, for its Sent row: `S|` and the eight fields of an R line from `<id>` to the area flag, then
 *   `<label>|<name or empty>|<state of its latest answer>|<its line>|<its label>|<its time, epoch ms>|<1 when its
 *   carrier left the feed, 2 when an answer came since, or empty>`. The four fields of the answer are all there or all
 *   empty. A request that was opened again has one field more, `|<the time of the acc it was opened after, epoch ms>`.
 *   A request that never went is not kept, and nor is one whose answer cannot be kept.
 *
 * [parse] takes only what [format] writes: anything else is skipped and counted, for the AUDIT line. A request asked a
 * day ago or more is no fault: it is dropped and counted apart ([Held.tooOld]). It never throws.
 */
object HeldText {
    const val MAX_TEXT = 64 * 1024 // characters
    private const val MAX_LINE = 1024
    private const val MAX_NAME = 128
    private const val ANSWER = "A"
    private const val REQUEST = "R"
    private const val SENT = "S"
    private const val REMOVED = "1"
    private const val FOLLOWED = "2"
    private const val ANSWER_FIELDS = 9
    private const val REQUEST_FIELDS = 13
    private const val SENT_FIELDS = 16
    private const val ANSWER_PARTS = 4 // the state, line, label and time of an answer
    private const val LATEST_AT = 11 // the field an S line's answer begins at
    private const val MS_PER_S = 1_000L

    // The time of an answer is the answering phone's word: one up to a day ahead of this phone's clock is read.
    private const val SKEW_MS = InboxPost.TTL_MAX_MS

    /**
     * What [parse] read: the answers held, and the requests kept, those that wait for a server and those that went,
     * oldest first, at most [OwnRequests.MAX_ROWS] of them, the newest. [tooOld] counts the requests dropped for being
     * asked a day ago or more.
     */
    class Held(
        val answers: HeldAnswers,
        val requests: List<Own>,
        val tooOld: Int = 0,
    )

    /** The text that keeps [answers] and [requests], a line each: one that never went ([Phase.Unsent]) has none. */
    fun format(
        answers: HeldAnswers,
        requests: List<Own>,
    ): String =
        (
            answers.entries.map { "$ANSWER|${it.uid}|${it.feed.contactUid}|${it.feed.name}|${answerFields(it.answer)}" } +
                requests.mapNotNull(::requestLine)
        ).joinToString("\n")

    /**
     * The held text [text] holds, with the requests that were asked within a day of [now], epoch milliseconds. Over
     * [OwnRequests.MAX_ROWS] requests the newest stay, as [OwnRequests.add] keeps them, and each pushed out is skipped.
     */
    fun parse(
        text: String?,
        now: Long,
    ): Parsed<Held> {
        val answers = HeldAnswers()
        val requests = ArrayList<Own>()
        if (text.isNullOrEmpty()) return Parsed(Held(answers, requests), 0)
        if (text.length > MAX_TEXT) return Parsed(Held(answers, requests), 1)
        val seenAnswers = HashSet<String>()
        val seenRequests = HashSet<String>()
        var skipped = 0
        var tooOld = 0
        for (line in text.split('\n')) {
            if (line.isEmpty()) continue
            val fields = line.split('|').takeIf { line.length <= MAX_LINE }
            val answer = fields?.takeIf { it[0] == ANSWER }?.let(::answer)
            val request =
                fields?.let {
                    when (it[0]) {
                        REQUEST -> request(it, now)
                        SENT -> sent(it, now)
                        else -> null
                    }
                }
            when {
                answer != null && seenAnswers.add(answer.uid) -> {
                    skipped += answers.hold(answer.uid, answer.feed, answer.answer)
                }

                request != null && request.asked <= now - InboxPost.TTL_MAX_MS -> {
                    tooOld++
                }

                request != null && seenRequests.add(request.request.id) -> {
                    requests += request
                }

                else -> {
                    skipped++
                }
            }
        }
        skipped += maxOf(0, requests.size - OwnRequests.MAX_ROWS) // the oldest go: the file is oldest first
        return Parsed(Held(answers, requests.takeLast(OwnRequests.MAX_ROWS), tooOld), skipped)
    }

    // The line that keeps [own]: R while it waits for a server, S once it went, none when it never went or its answer is
    // one [readLatest] would not read back.
    private fun requestLine(own: Own): String? {
        if (own.phase == Phase.Unsent) return null
        val request = own.request
        val name = own.name.takeIf { ConfigText.isText(it, MAX_NAME) }.orEmpty()
        val shared =
            listOf(
                request.id,
                request.topic.token,
                request.target,
                request.to,
                request.x.joinToString(","),
                own.asked.toString(),
                request.unit.orEmpty(),
                if (request.area) "1" else "",
            )
        val feed = (own.phase as? Phase.Waiting)?.feed
        if (feed != null) return (listOf(REQUEST) + shared + listOf(feed.contactUid, feed.name, own.label, name)).joinToString("|")
        val latest = own.latest
        val answer = latest?.let { listOf(it.state.wire, it.line, it.by, it.at.toString()) } ?: List(ANSWER_PARTS) { "" }
        if (latest != null && readLatest(answer, Long.MAX_VALUE) == null) return null
        val removed =
            when (own.phase) {
                Phase.Removed -> REMOVED
                Phase.Followed -> FOLLOWED
                else -> ""
            }
        val spent = listOfNotNull(latest?.spent?.takeIf { it > 0 }?.toString())
        return (listOf(SENT) + shared + listOf(own.label, name) + answer + listOf(removed) + spent).joinToString("|")
    }

    private fun answerFields(answer: Answer): String {
        val encoded = OdmainDetail.encode(answer)
        return OdmainDetail.ANSWER_KEYS.joinToString("|") { encoded.getValue(it) }
    }

    private fun answer(fields: List<String>): HeldAnswer? {
        if (fields.size != ANSWER_FIELDS) return null
        val uid = fields[1]
        if (!isUid(uid) || !uid.startsWith(FireAnswer.UID_PREFIX)) return null
        val attributes = OdmainDetail.ANSWER_KEYS.zip(fields.drop(4)).toMap() + mapOf("v" to "1")
        val kept = OdmainDetail.decodeAnswer(attributes) ?: return null
        return Feed.of(fields[2], fields[3])?.let { HeldAnswer(uid, it, kept) }
    }

    // A request that waits is read only when every field is exactly what [requestLine] writes, and it was not asked in
    // the future of [now]; [parse] drops one asked a day ago or more: the Inbox keeps a row no longer, and one past its
    // lapse is never sent.
    private fun request(
        fields: List<String>,
        now: Long,
    ): Own? {
        if (fields.size != REQUEST_FIELDS) return null
        val feed = Feed.of(fields[9], fields[10]) ?: return null
        return own(fields, now, label = fields[11], name = fields[12])?.copy(phase = Phase.Waiting(feed))
    }

    // A request that went, as [request] reads one: and its answer, whole or not there, and the flag that its carrier left,
    // with an answer since or not.
    private fun sent(
        fields: List<String>,
        now: Long,
    ): Own? {
        if (fields.size != SENT_FIELDS && fields.size != SENT_FIELDS + 1) return null
        val parts = fields.subList(LATEST_AT, LATEST_AT + ANSWER_PARTS)
        val answered = if (parts.all { it.isEmpty() }) null else readLatest(parts, now + SKEW_MS) ?: return null
        val spent = fields.getOrNull(SENT_FIELDS)
        val latest = if (spent == null) answered else answered?.let { openedAfter(it, spent) } ?: return null
        val phase =
            when (fields[15]) {
                "" -> Phase.Went
                REMOVED -> Phase.Removed
                FOLLOWED -> latest?.let { Phase.Followed } ?: return null
                else -> return null
            }
        return own(fields, now, label = fields[9], name = fields[10])?.copy(latest = latest, phase = phase)
    }

    // [answer] with [text], the time of the acc it was opened after, if that is as [requestLine] writes it and no later.
    private fun openedAfter(
        answer: Latest,
        text: String,
    ): Latest? = text.toLongOrNull()?.takeIf { it.toString() == text && it in 1..answer.at }?.let { answer.copy(spent = it) }

    // The latest answer of [parts], state, line, label and time, if each is as [requestLine] writes it and the time is not
    // after [last].
    private fun readLatest(
        parts: List<String>,
        last: Long,
    ): Latest? {
        val state = RequestState.entries.firstOrNull { it.wire == parts[0] }?.takeIf { it != RequestState.SENT } ?: return null
        val at = parts[3].toLongOrNull()?.takeIf { it.toString() == parts[3] && it in 0..last } ?: return null
        if (!NetText.isText(parts[1], Answer.MAX_LINE) || !NetText.isText(parts[2], Answer.MAX_BY)) return null
        return Latest(state, parts[1], parts[2], at)
    }

    // The request of fields 1 to 8, which an R and an S line write alike, with its [label] and [name], or null.
    private fun own(
        fields: List<String>,
        now: Long,
        label: String,
        name: String,
    ): Own? {
        val id = fields[1]
        val target = fields[3]
        val to = fields[4]
        val x = if (fields[5].isEmpty()) emptyList() else fields[5].split(',')
        val unit = fields[7].takeIf { it.isNotEmpty() }
        val area = fields[8]
        if (!ConfigText.isId(id) || !isUid(target) || !isProvider(to) || !Request.isValues(x)) return null
        if (unit != null && !ConfigText.isId(unit)) return null
        if (area != "1" && area.isNotEmpty()) return null
        if (!NetText.isText(label, FiresApi.MAX_LABEL) || (name.isNotEmpty() && !ConfigText.isText(name, MAX_NAME))) return null
        val topic = Topic.parse(fields[2]) ?: return null
        val asked = fields[6].toLongOrNull()?.takeIf { it.toString() == fields[6] && it in 0..now } ?: return null
        return Own(Request(id, topic, target, to, x, asked / MS_PER_S, unit, area == "1"), label, name, asked)
    }
}
