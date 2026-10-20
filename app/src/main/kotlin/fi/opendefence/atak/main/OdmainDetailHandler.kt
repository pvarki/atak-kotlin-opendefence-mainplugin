package fi.opendefence.atak.main

import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.OdmainDetail
import gov.tak.api.cot.detail.ICotDetailHandler2
import gov.tak.api.cot.event.CotDetail
import gov.tak.api.cot.event.CotEvent
import gov.tak.api.util.AttributeSet

/**
 * Reads and writes the `__odmain` detail through `:core`'s allow-list. Only re-encoded, validated values reach the
 * item's metadata, under `odmain.` keys; a malformed detail is dropped and audited, never copied. The roles a copy says
 * it was sent to are this copy's, kept for its map label under a local key and never written back out; a malformed `r`
 * is dropped and audited alone. The placing time `t` is the mark's: kept, the mark's age counted from it, and written
 * back out on every copy, someone else's mark too; a malformed one is dropped and audited alone.
 */
internal class OdmainDetailHandler(
    private val log: PluginLog,
) : ICotDetailHandler2 {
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
        KEYS.forEach { item.removeAttribute(PREFIX + it) }
        item.removeAttribute(PLACED)
        item.removeAttribute(ROLES)
        val attributes = detail.attributes.associate { it.name to it.value }
        val observation = OdmainDetail.decodeObservation(attributes)
        if (observation == null) {
            log.audit("dropped a malformed ${OdmainDetail.NAME} detail")
            return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.IGNORE
        }
        OdmainDetail.encode(observation).forEach { (k, v) -> item.setAttribute(PREFIX + k, v) }
        attributes[OdmainDetail.ROLES]?.let { text ->
            when (val roles = OdmainDetail.decodeRoles(text)) {
                null -> log.audit("dropped a malformed ${OdmainDetail.NAME} r")
                else -> item.setAttribute(ROLES, OdmainDetail.encodeRoles(roles))
            }
        }
        val time = event.time?.milliseconds
        val text = attributes[OdmainDetail.PLACED]
        val placed = text?.let { time?.let { OdmainDetail.decodePlaced(text, it) } }
        if (text != null && placed == null) log.audit("dropped a malformed ${OdmainDetail.NAME} t")
        placed?.let { item.setAttribute(PLACED, OdmainDetail.encodePlaced(it)) }
        // When it was seen, for its age on the map, Stale, the Inbox and a hand-off: this device's own note, never sent
        // on. Its placing time when the copy has one; else ATAK's start or time, which ATAK stamps as it makes the copy
        // it sends, so the send, not the placing.
        OdmainDetail.seen(placed, event.start?.milliseconds, time)?.let { item.setAttribute(SEEN, it.toString()) }
        // The CoT time alone, for the field timings' network leg.
        time?.let { item.setAttribute(SENT, it.toString()) }
        // ATAK redraws a point symbol only when "milsym" or "modifierVersion" changes, not when an update changes its
        // modifiers (count, direction). Bumping the version makes every ODMain device redraw it. An int, as ATAK keeps it.
        item.setAttribute(MODIFIER_VERSION, modifierVersion(item) + 1)
        return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.SUCCESS
    }

    /** The item's modifier version, or 0 if it has none or an older ODMain stored it as text. */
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
        val stored = KEYS.mapNotNull { k -> item.getStringAttribute(PREFIX + k, null)?.let { k to it } }.toMap()
        val observation = OdmainDetail.decodeObservation(stored) ?: return false
        // The mark's own placing time, never a new one: a re-send of someone else's mark keeps theirs.
        val time = event.time?.milliseconds
        val placed = time?.let { item.getStringAttribute(PLACED, null)?.let { text -> OdmainDetail.carried(text, it) } }
        root.addChild(
            CotDetail(OdmainDetail.NAME).apply {
                OdmainDetail.encode(observation).forEach { (k, v) -> setAttribute(k, v) }
                placed?.let { setAttribute(OdmainDetail.PLACED, OdmainDetail.encodePlaced(it)) }
            },
        )
        return true
    }

    internal companion object {
        const val PREFIX = "odmain."
        const val MODIFIER_VERSION = "modifierVersion"

        /** When the mark was placed (`__odmain t`), epoch seconds, as its copy says. */
        const val PLACED = PREFIX + OdmainDetail.PLACED

        /** When the mark was seen, epoch milliseconds: its placing time, else its event's start or time. */
        const val SEEN = "odmain.local.seen"

        /** This copy's CoT time, epoch milliseconds. */
        const val SENT = "odmain.local.sent"

        /** The roles this copy says it was sent to (`__odmain r`), for its map label. */
        const val ROLES = "odmain.local.roles"
        val KEYS = listOf("v", "k", "n", "a", "h", "o", "u")
    }
}
