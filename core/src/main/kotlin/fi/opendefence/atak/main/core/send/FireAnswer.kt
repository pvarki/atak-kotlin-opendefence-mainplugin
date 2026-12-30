package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.titleOf
import java.security.MessageDigest

/**
 * The answer to a fire request (`contract/README.md`, The answer): an event of its own, made on the answering device and
 * sent to the feed [FireRequest.FEED] as the request was. These are its fixed parts; `:app` builds the event.
 */
object FireAnswer {
    /** How long an answer stays on a map: 24 hours. */
    const val STALE_S = 24 * 60 * 60L

    /** What every answer carrier's CoT uid starts with. */
    const val UID_PREFIX = "odmain-ans-"

    private const val SEPARATOR = ": "
    private const val NAMELESS = "◆"
    private const val MAX_TITLE = 64
    private const val MIN_NAME = 8
    private const val DIGEST_HEX = 8
    private const val HEX = "0123456789abcdef"
    private const val BYTE_MASK = 0xFF
    private const val NIBBLE = 4
    private const val NIBBLE_MASK = 0xF

    /**
     * The CoT uid of the answer to the request [requestId] from the device [deviceUid]: the request's id and the first 8
     * hex characters of the SHA-256 of the device's uid, so two answering devices never overwrite each other and one
     * device's answers replace its own.
     */
    fun uid(
        requestId: String,
        deviceUid: String,
    ): String {
        require(ConfigText.isId(requestId)) { "not a request id" }
        val digest = MessageDigest.getInstance("SHA-256").digest(deviceUid.toByteArray(Charsets.UTF_8))
        val hex =
            buildString {
                for (i in 0 until DIGEST_HEX / 2) {
                    val byte = digest[i].toInt() and BYTE_MASK
                    append(HEX[byte shr NIBBLE]).append(HEX[byte and NIBBLE_MASK])
                }
            }
        return "$UID_PREFIX$requestId-$hex"
    }

    /**
     * The answer's name on a map: the plugin's [label], `: `, [markName] without its placing stamp, and the plugin's
     * [line], the name cut first and then the line, so the whole fits [MAX_TITLE]; a name that may not be shown reads
     * as ◆. A notice's and a history read's callsigns are capped at 64, so a longer name would not match.
     */
    fun title(
        label: String,
        markName: String,
        line: String,
    ): String {
        require(label.length <= FiresApi.MAX_LABEL) { "not a plugin's label" }
        val prefix = label + SEPARATOR
        val name = Display.label(titleOf(markName)) ?: NAMELESS
        val room = MAX_TITLE - prefix.length - 1 // the name and the line, at least 49
        val shownName = Display.ellipsised(name, maxOf(MIN_NAME, room - line.length))
        val shownLine = Display.ellipsised(line, room - shownName.length)
        return "$prefix$shownName $shownLine"
    }
}
