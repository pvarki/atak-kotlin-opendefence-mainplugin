package fi.opendefence.atak.main

import fi.opendefence.atak.main.api.Fires
import fi.opendefence.atak.main.api.Refusals
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Drawn
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.isUid
import gov.tak.api.cot.detail.ICotDetailHandler2
import gov.tak.api.cot.event.CotDetail
import gov.tak.api.cot.event.CotEvent
import gov.tak.api.util.AttributeSet

/**
 * Reads and writes the `__odmain` detail through `:core`'s allow-list. Only re-encoded, validated values reach the
 * item's metadata, under `odmain.` keys; a malformed detail is dropped and audited, never copied. A request is kept
 * apart, under `odmain.req.` keys and never the observation's: it is not a mark, and a plugin that takes it reads it
 * there. An answer is kept apart too, under `odmain.ans.` keys, and is applied to the request this device made, if it
 * is one ([onAnswer]); a request is handed on to the fires plugins ([onRequest]). The roles a copy says it was sent to are
 * this copy's, kept for its map label under a local key and never written back out; a malformed `r` is dropped and
 * audited alone. The placing time `t` is the mark's: kept, the mark's age counted from it, and written back out on every
 * copy, someone else's mark too; a malformed one is dropped and audited alone. It bumps the item's `modifierVersion`,
 * so ATAK redraws the mark, when what ATAK draws of it changed.
 */
internal class OdmainDetailHandler(
    log: PluginLog,
) : ICotDetailHandler2 {
    // Any peer can send a malformed detail, and an older phone gets one from a newer detail version on every copy, so
    // the AUDIT log gets a count a minute, not a line each.
    private val refusals = Refusals(log, OdmainDetail.NAME)

    /** Told of a well-formed request, with its CoT time's worth of what the copy says of its sender and point. Off the map's thread. */
    var onRequest: ((Request, Fires.Facts) -> Unit)? = null

    /** Told of a well-formed answer, the CoT time it carries, epoch milliseconds, and the item's uid. Off the map's thread. */
    var onAnswer: ((Answer, Long, String?) -> Unit)? = null

    /** Tells the counts still held. */
    fun stop() = refusals.stop()

    override fun getDetailNames(): Set<String> = setOf(OdmainDetail.NAME)

    override fun isSupported(
        target: Any?,
        item: AttributeSet,
        event: CotEvent,
        detail: CotDetail,
    ): Boolean = true

    // ICotDetailHandler2 still returns the result type nested in the deprecated ICotDetailHandler; there is no other.
    @Suppress("DEPRECATION")
    override fun toItemMetadata(
        target: Any?,
        item: AttributeSet,
        event: CotEvent,
        detail: CotDetail,
    ): gov.tak.api.cot.detail.ICotDetailHandler.ImportResult {
        val drawnBefore = item.getStringAttribute(MetaKeys.DRAWN, null)
        MetaKeys.OBSERVATION.forEach { item.removeAttribute(it) }
        MetaKeys.REQUEST_KEYS.forEach { item.removeAttribute(it) }
        MetaKeys.ANSWER_KEYS.forEach { item.removeAttribute(it) }
        item.removeAttribute(MetaKeys.SENT) // a copy dropped below leaves no note of an earlier one's time
        item.removeAttribute(MetaKeys.PLACED)
        item.removeAttribute(MetaKeys.ROLES)
        item.removeAttribute(MetaKeys.DRAWN) // gone after a copy dropped, so the next one redraws
        val attributes = detail.attributes.associate { it.name to it.value }
        if (OdmainDetail.isAnswer(attributes)) return answer(item, attributes, event)
        if (OdmainDetail.isRequest(attributes)) return request(item, attributes, event)
        val observation = OdmainDetail.decodeObservation(attributes)
        if (observation == null) {
            refusals.note("malformed details")
            return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.IGNORE
        }
        val encoded = OdmainDetail.encode(observation)
        encoded.forEach { (k, v) -> item.setAttribute(MetaKeys.ODMAIN + k, v) }
        attributes[OdmainDetail.ROLES]?.let { text ->
            when (val roles = OdmainDetail.decodeRoles(text)) {
                null -> refusals.note("malformed r")
                else -> item.setAttribute(MetaKeys.ROLES, OdmainDetail.encodeRoles(roles))
            }
        }
        val time = event.time?.milliseconds
        val text = attributes[OdmainDetail.PLACED]
        val placed = text?.let { time?.let { OdmainDetail.decodePlaced(text, it) } }
        if (text != null && placed == null) refusals.note("malformed t")
        placed?.let { item.setAttribute(MetaKeys.PLACED, OdmainDetail.encodePlaced(it)) }
        // When it was seen, for its age on the map, Stale, the Inbox and a hand-off: this device's own note, never sent
        // on. Its placing time when the copy has one; else ATAK's start or time, which ATAK stamps as it makes the copy
        // it sends, so the send, not the placing.
        OdmainDetail.seen(placed, event.start?.milliseconds, time)?.let { item.setAttribute(MetaKeys.SEEN, it.toString()) }
        // The CoT time alone, for the field timings' network leg.
        time?.let { item.setAttribute(MetaKeys.SENT, it.toString()) }
        // ATAK redraws a point symbol only when "milsym" or "modifierVersion" changes, not when an update changes its
        // fields (count, equipment type, direction). Bumping the version makes every ODMain device redraw it, only when
        // what ATAK draws changed ([Drawn]): a re-send of an unchanged mark redraws nothing. An int, as ATAK keeps it.
        val drawn = Drawn.of(encoded, modifiers(event))
        item.setAttribute(MetaKeys.DRAWN, drawn)
        if (drawn != drawnBefore) item.setAttribute(MODIFIER_VERSION, modifierVersion(item) + 1)
        return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.SUCCESS
    }

    // A request: its attributes under the `odmain.req.` keys, re-encoded and validated, and this copy's CoT time, as on
    // every item. Never the observation's keys, so ODMain's marks, labels and Inbox never take it for a mark.
    @Suppress("DEPRECATION")
    private fun request(
        item: AttributeSet,
        attributes: Map<String, String>,
        event: CotEvent,
    ): gov.tak.api.cot.detail.ICotDetailHandler.ImportResult {
        val time = event.time?.milliseconds
        val request = OdmainDetail.decodeRequest(attributes, time)
        if (request == null) {
            refusals.note("malformed requests")
            return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.IGNORE
        }
        if (attributes.containsKey(TS) && request.asked == null) refusals.note("malformed ts")
        val encoded = OdmainDetail.encode(request)
        OdmainDetail.REQUEST_KEYS.forEach { key -> encoded[key]?.let { item.setAttribute(MetaKeys.REQUEST + key, it) } }
        time?.let { item.setAttribute(MetaKeys.SENT, it.toString()) }
        onRequest?.invoke(request, facts(event, request.unit))
        return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.SUCCESS
    }

    // An answer: its attributes under the `odmain.ans.` keys, re-encoded and validated, and this copy's CoT time, as on
    // every item. Never the observation's or the request's keys. Whether it moves a request of this device on is for
    // [onAnswer] to say; elsewhere it is only kept.
    @Suppress("DEPRECATION")
    private fun answer(
        item: AttributeSet,
        attributes: Map<String, String>,
        event: CotEvent,
    ): gov.tak.api.cot.detail.ICotDetailHandler.ImportResult {
        val time = event.time?.milliseconds
        val answer = OdmainDetail.decodeAnswer(attributes)
        if (answer == null) {
            refusals.note("malformed answers")
            return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.IGNORE
        }
        val encoded = OdmainDetail.encode(answer)
        OdmainDetail.ANSWER_KEYS.forEach { key -> encoded[key]?.let { item.setAttribute(MetaKeys.ANSWER + key, it) } }
        time?.let { item.setAttribute(MetaKeys.SENT, it.toString()) }
        onAnswer?.invoke(answer, time ?: System.currentTimeMillis(), event.uid)
        return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.SUCCESS
    }

    // What the request's copy says of its sender and point, and its `u` as [unit]: the sender's word, which `:core` checks
    // before a plugin sees it.
    private fun facts(
        event: CotEvent,
        unit: String?,
    ): Fires.Facts {
        val link =
            event.detail
                ?.getChildrenByName(LINK)
                .orEmpty()
                .firstOrNull { it.getAttribute(RELATION) == AUTHOR }
        val point = event.point
        val placed = point != null && point.latitude.isFinite() && point.longitude.isFinite()
        return Fires.Facts(
            link?.getAttribute(CALLSIGN),
            link?.getAttribute(UID)?.takeIf(::isUid),
            unit,
            point?.latitude?.takeIf { placed },
            point?.longitude?.takeIf { placed },
        )
    }

    // The copy's `<unitmodifier>` fields, code and text, read off the event: ATAK's handler of `__milicon` may already
    // have put them on the item, or not, as handlers run in no set order.
    private fun modifiers(event: CotEvent): List<Pair<String?, String?>> =
        event.detail
            ?.getFirstChildByName(MILICON)
            ?.getChildrenByName(MODIFIER)
            .orEmpty()
            .map { it.getAttribute(CODE) to it.innerText }

    /** The item's modifier version, or 0 if it has none or holds it as text. */
    private fun modifierVersion(item: AttributeSet): Int =
        try {
            item.getIntAttribute(MODIFIER_VERSION, 0)
        } catch (ignored: IllegalArgumentException) {
            0
        }

    override fun toCotDetail(
        target: Any?,
        item: AttributeSet,
        event: CotEvent,
        root: CotDetail,
    ): Boolean {
        val time = event.time?.milliseconds
        // A request goes out as it came in, or as this device made it: re-encoded from what the item kept.
        val kept = OdmainDetail.decodeRequest(MetaKeys.request { item.getStringAttribute(it, null) }, time)
        if (kept != null) {
            root.addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(kept).forEach { (k, v) -> setAttribute(k, v) } })
            return true
        }
        // So does an answer.
        val answered = OdmainDetail.decodeAnswer(MetaKeys.answer { item.getStringAttribute(it, null) })
        if (answered != null) {
            root.addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(answered).forEach { (k, v) -> setAttribute(k, v) } })
            return true
        }
        val stored = MetaKeys.observation { item.getStringAttribute(it, null) }
        val observation = OdmainDetail.decodeObservation(stored) ?: return false
        // The mark's own placing time, never a new one: a re-send of someone else's mark keeps theirs.
        val placed = time?.let { item.getStringAttribute(MetaKeys.PLACED, null)?.let { text -> OdmainDetail.carried(text, it) } }
        root.addChild(
            CotDetail(OdmainDetail.NAME).apply {
                OdmainDetail.encode(observation).forEach { (k, v) -> setAttribute(k, v) }
                placed?.let { setAttribute(OdmainDetail.PLACED, OdmainDetail.encodePlaced(it)) }
            },
        )
        return true
    }

    private companion object {
        const val MODIFIER_VERSION = "modifierVersion"
        const val MILICON = "__milicon"
        const val MODIFIER = "unitmodifier"
        const val CODE = "code"
        const val TS = "ts"
        const val LINK = "link"
        const val RELATION = "relation"
        const val AUTHOR = "p-p"
        const val CALLSIGN = "parent_callsign"
        const val UID = "uid"
    }
}
