package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Parsed
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isProvider
import fi.opendefence.atak.main.core.item.isUid

/**
 * The sends held for a TAK server, as kept over a restart (`held_sends.txt`): a line each, the answers and then the
 * requests, each oldest first.
 *
 * - An answer: `A|<answer uid>|<feed contact uid>|<feed name>|` and the fields of its `__odmain` detail, as
 *   [OdmainDetail.ANSWER_KEYS] names them: `ans|<request id>|<state>|<line>|<label>`.
 * - A request: `R|<id>|<topic>|<target>|<to>|<x, comma-joined, may be empty>|<asked, epoch ms>|<unit or empty>|<1 for an
 *   area, or empty>|<feed contact uid>|<feed name>|<label>|<name or empty>`. A name that cannot be kept is written empty.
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
    private const val ANSWER_FIELDS = 9
    private const val REQUEST_FIELDS = 13
    private const val MS_PER_S = 1_000L

    /**
     * What [parse] read: the answers held, and the requests that wait, oldest first, at most [OwnRequests.MAX_ROWS] of
     * them, the newest. [tooOld] counts the requests dropped for being asked a day ago or more.
     */
    class Held(
        val answers: HeldAnswers,
        val requests: List<Own>,
        val tooOld: Int = 0,
    )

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
            val request = fields?.takeIf { it[0] == REQUEST }?.let { request(it, now) }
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

    private fun requestLine(own: Own): String? {
        val feed = own.waitsFor ?: return null
        val request = own.request
        val name = own.name.takeIf { ConfigText.isText(it, MAX_NAME) }.orEmpty()
        return listOf(
            REQUEST,
            request.id,
            request.topic.token,
            request.target,
            request.to,
            request.x.joinToString(","),
            own.asked.toString(),
            request.unit.orEmpty(),
            if (request.area) "1" else "",
            feed.contactUid,
            feed.name,
            own.label,
            name,
        ).joinToString("|")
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

    // A request is read only when every field is exactly what [requestLine] writes, and it was not asked in the future
    // of [now]; [parse] drops one asked a day ago or more: the Inbox keeps a row no longer, and one past its lapse is
    // never sent.
    private fun request(
        fields: List<String>,
        now: Long,
    ): Own? {
        if (fields.size != REQUEST_FIELDS) return null
        val id = fields[1]
        val target = fields[3]
        val to = fields[4]
        val x = if (fields[5].isEmpty()) emptyList() else fields[5].split(',')
        val unit = fields[7].takeIf { it.isNotEmpty() }
        val area = fields[8]
        val label = fields[11]
        val name = fields[12]
        if (!ConfigText.isId(id) || !isUid(target) || !isProvider(to) || !Request.isValues(x)) return null
        if (unit != null && !ConfigText.isId(unit)) return null
        if (area != "1" && area.isNotEmpty()) return null
        if (!NetText.isText(label, FiresApi.MAX_LABEL) || (name.isNotEmpty() && !ConfigText.isText(name, MAX_NAME))) return null
        val topic = Topic.parse(fields[2]) ?: return null
        val feed = Feed.of(fields[9], fields[10]) ?: return null
        val asked = fields[6].toLongOrNull()?.takeIf { it.toString() == fields[6] && it in 0..now }
        return asked?.let { Own(Request(id, topic, target, to, x, it / MS_PER_S, unit, area == "1"), label, name, it, waitsFor = feed) }
    }
}
