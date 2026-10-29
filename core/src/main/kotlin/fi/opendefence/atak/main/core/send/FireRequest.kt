package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.symbol.Identity

/** What a request for fires can be about (`contract/IN-ATAK.md`, Fires, Asking). */
enum class FireTarget {
    /** A hostile or unknown point mark. */
    MARK,

    /** A drawn area. */
    AREA,
}

/**
 * Request fires (`contract/README.md`): the request is an event of its own, never the mark or the area, sent to the feed [FEED],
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
    private const val MACHINE = "m-"
    private val MARKS = listOf("a-h-", "a-u-")
    private val ENEMY = setOf(Identity.HOSTILE, Identity.UNKNOWN)
    private val ALWAYS_CLOSED = setOf("u-d-r", "u-d-c-c", "u-d-c-e")

    // A rectangle, a circle and an ellipse are closed shapes; a freeform shape only when it is closed.
    private fun areaShape(
        type: String,
        closed: Boolean,
    ) = type in ALWAYS_CLOSED || (type == "u-d-f" && closed)

    /**
     * What a request may be about, from what `:app` reads off an item: its CoT [type] and `how`, whether it is a [point]
     * mark, whether a drawing is [closed], the [identity] ODMain reads off a drawing's code (a mark's is its type's, so
     * it is not asked), and whether it is this device's own marker or a TAK contact ([own]).
     *
     * A [FireTarget.MARK] is a hostile or unknown point mark (`a-h-…`, `a-u-…`) that is not [own] and not a machine's
     * track (`how` `m-…`). A [FireTarget.AREA] is a closed drawing (`u-d-r`, `u-d-c-c`, `u-d-c-e`, or a closed `u-d-f`)
     * with no identity or a hostile or unknown one. Anything else is null, so an open `u-d-f` line, a friendly or neutral
     * area and every other item is turned away.
     */
    fun target(
        type: String,
        how: String?,
        point: Boolean,
        closed: Boolean,
        identity: Identity?,
        own: Boolean,
    ): FireTarget? =
        when {
            point -> FireTarget.MARK.takeIf { !own && how?.startsWith(MACHINE) != true && MARKS.any(type::startsWith) }
            else -> FireTarget.AREA.takeIf { areaShape(type, closed) && (identity == null || identity in ENEMY) }
        }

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
     * The request [id] for the mark, or with [area] the drawn area, [target], asked at [now], epoch milliseconds, in whole seconds, by a device whose
     * My unit is [unit], an ORBAT id, or none.
     */
    fun request(
        id: String,
        target: String,
        priority: Priority,
        effect: Effect,
        now: Long,
        unit: String? = null,
        area: Boolean = false,
    ): Request = Request(id, Topic(TOPIC), target, priority, effect, OdmainDetail.encodePlaced(now).toLong(), unit, area)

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
