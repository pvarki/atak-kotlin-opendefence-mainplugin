package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Parsed
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.isUid

/**
 * The answers held for a TAK server, as kept over a restart (`held_sends.txt`): a line each, oldest first,
 * `A|<answer uid>|<feed contact uid>|<feed name>|` and the fields of its `__odmain` detail, as [OdmainDetail.ANSWER_KEYS]
 * names them: `ans|<request id>|<state>|<line>|<label>`. [parse] takes only what [format] writes: anything else is
 * skipped and counted, for the AUDIT line. It never throws.
 */
object HeldText {
    const val MAX_TEXT = 64 * 1024 // characters
    private const val MAX_LINE = 1024
    private const val ANSWER = "A"
    private const val ANSWER_FIELDS = 9

    fun format(answers: HeldAnswers): String =
        answers.entries.joinToString("\n") { "$ANSWER|${it.uid}|${it.feed.contactUid}|${it.feed.name}|${answerFields(it.answer)}" }

    fun parse(text: String?): Parsed<HeldAnswers> {
        val held = HeldAnswers()
        if (text.isNullOrEmpty()) return Parsed(held, 0)
        if (text.length > MAX_TEXT) return Parsed(held, 1)
        val seen = HashSet<String>()
        var skipped = 0
        for (line in text.split('\n')) {
            if (line.isEmpty()) continue
            val answer = answer(line)
            if (answer == null || !seen.add(answer.uid)) {
                skipped++
            } else {
                skipped += held.hold(answer.uid, answer.feed, answer.answer)
            }
        }
        return Parsed(held, skipped)
    }

    private fun answerFields(answer: Answer): String {
        val encoded = OdmainDetail.encode(answer)
        return OdmainDetail.ANSWER_KEYS.joinToString("|") { encoded.getValue(it) }
    }

    private fun answer(line: String): HeldAnswer? {
        if (line.length > MAX_LINE) return null
        val fields = line.split('|')
        if (fields.size != ANSWER_FIELDS || fields[0] != ANSWER) return null
        val uid = fields[1]
        if (!isUid(uid) || !uid.startsWith(FireAnswer.UID_PREFIX)) return null
        val attributes = OdmainDetail.ANSWER_KEYS.zip(fields.drop(4)).toMap() + mapOf("v" to "1")
        val kept = OdmainDetail.decodeAnswer(attributes) ?: return null
        return Feed.of(fields[2], fields[3])?.let { HeldAnswer(uid, it, kept) }
    }
}
