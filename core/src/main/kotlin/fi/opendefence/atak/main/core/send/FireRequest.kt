package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.titleOf

/**
 * Request fires (`contract/README.md`): the request is an event of its own, never the mark, sent to the feed [FEED],
 * where a family plugin reads it. These are its fixed parts; `:app` builds the event.
 */
object FireRequest {
    /** The Data Sync feed a request goes to. */
    const val FEED = "FIRES"

    /** How long an untaken request stays on a map: 120 minutes. */
    const val LAPSE_S = 120 * 60L

    /** The topic of ODMain's own request: the one fires plugins take. */
    const val TOPIC = "fires"

    private const val PREFIX = "Fires: "
    private const val NAMELESS = "◆"

    /** The CoT uid of the request [id]. */
    fun uid(id: String) = "odmain-req-$id"

    /**
     * The request's name on a map, `Fires: ` and [markName] without its placing stamp, cut with an ellipsis so the whole
     * fits a label; a name that may not be shown reads as ◆.
     */
    fun title(markName: String): String {
        val name = Display.label(titleOf(markName)) ?: NAMELESS
        return PREFIX + Display.ellipsised(name, ConfigText.MAX_LABEL - PREFIX.length)
    }

    /**
     * The request [id] for the mark [target], asked at [now], epoch milliseconds, in whole seconds, by a device whose
     * My unit is [unit], an ORBAT id, or none.
     */
    fun request(
        id: String,
        target: String,
        priority: Priority,
        effect: Effect,
        now: Long,
        unit: String? = null,
    ): Request = Request(id, Topic(TOPIC), target, priority, effect, OdmainDetail.encodePlaced(now).toLong(), unit)

    /** The request's remarks, in words for a phone with no plugin: `Priority: high` and `Effect: drone` on two lines. */
    fun remarks(
        priority: Priority,
        effect: Effect,
    ): String {
        val urgency =
            when (priority) {
                Priority.HIGH -> "high"
                Priority.NORMAL -> "normal"
                Priority.LOW -> "low"
            }
        val wanted =
            when (effect) {
                Effect.ANY -> "any"
                Effect.UAS -> "drone"
                Effect.IND -> "indirect"
            }
        return "Priority: $urgency\nEffect: $wanted"
    }
}
