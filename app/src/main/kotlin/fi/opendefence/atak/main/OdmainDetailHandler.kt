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
 * is dropped and audited alone.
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
        // When it was seen, for its age on the map: this device's own note, never sent on. ATAK's event here may lack
        // its start; its time is when it was sent. ATAK stamps both as it makes the copy it sends, so for ODMain's marks
        // they are the send, not the placing.
        (event.start ?: event.time)?.milliseconds?.let { item.setAttribute(SEEN, it.toString()) }
        // The CoT time alone, for the field timings' network leg.
        event.time?.milliseconds?.let { item.setAttribute(SENT, it.toString()) }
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
        root.addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(observation).forEach { (k, v) -> setAttribute(k, v) } })
        return true
    }

    private companion object {
        const val PREFIX = "odmain."
        const val MODIFIER_VERSION = "modifierVersion"

        /** When the mark was seen, epoch milliseconds, as its event says. */
        const val SEEN = "odmain.local.seen"

        /** This copy's CoT time, epoch milliseconds. */
        const val SENT = "odmain.local.sent"

        /** The roles this copy says it was sent to (`__odmain r`), for its map label. */
        const val ROLES = "odmain.local.roles"
        val KEYS = listOf("v", "k", "n", "a", "h", "o", "u")
    }
}
