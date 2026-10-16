package fi.opendefence.atak.main

import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.OdmainDetail
import gov.tak.api.cot.detail.ICotDetailHandler2
import gov.tak.api.cot.event.CotDetail
import gov.tak.api.cot.event.CotEvent
import gov.tak.api.util.AttributeSet

/**
 * Reads and writes the `__odmain` detail through `:core`'s allow-list. Only re-encoded, validated values reach the
 * item's metadata, under `odmain.` keys; a malformed detail is dropped and audited, never copied.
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
        val attributes = detail.attributes.associate { it.name to it.value }
        val observation = OdmainDetail.decodeObservation(attributes)
        if (observation == null) {
            log.audit("dropped a malformed ${OdmainDetail.NAME} detail")
            return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.IGNORE
        }
        OdmainDetail.encode(observation).forEach { (k, v) -> item.setAttribute(PREFIX + k, v) }
        // ATAK redraws a point symbol only when "milsym" or "modifierVersion" changes, not when an update changes its
        // modifiers (count, direction). Bumping the version makes every ODMain device redraw it.
        item.setAttribute(MODIFIER_VERSION, (item.getStringAttribute(MODIFIER_VERSION, "0").toIntOrNull() ?: 0).plus(1).toString())
        return gov.tak.api.cot.detail.ICotDetailHandler.ImportResult.SUCCESS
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
        val KEYS = listOf("v", "k", "n", "a", "h", "o", "u")
    }
}
