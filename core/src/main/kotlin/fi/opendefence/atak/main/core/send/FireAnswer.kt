package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.RequestState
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
    private const val MAX_TITLE = 32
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

    /** The state in words, as an answer's name and the Inbox say it: Received, Accepted, Rejected, Done. */
    fun word(state: RequestState): String =
        when (state) {
            RequestState.SENT -> "Sent"
            RequestState.RECEIVED -> "Received"
            RequestState.ACCEPTED -> "Accepted"
            RequestState.REJECTED -> "Rejected"
            RequestState.DONE -> "Done"
        }

    /**
     * The answer's name on a map: the plugin's [label], `: `, [markName] without its placing stamp and the state in words,
     * the name cut with an ellipsis so the whole fits [MAX_TITLE] characters; a name that may not be shown reads as ◆.
     */
    fun title(
        label: String,
        markName: String,
        state: RequestState,
    ): String {
        require(label.length <= FiresApi.MAX_LABEL) { "not a plugin's label" }
        val word = word(state)
        val prefix = label + SEPARATOR
        val name = Display.label(titleOf(markName)) ?: NAMELESS
        return prefix + Display.ellipsised(name, MAX_TITLE - prefix.length - 1 - word.length) + " " + word
    }
}
