package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.symbol.Identity

/** What a request for fires can be about (`contract/IN-ATAK.md`, Fires, Asking). */
enum class FireTarget {
    /** A point mark (`a-…`) that is not this device's own marker, a TAK contact or a machine's track. */
    MARK,

    /** A drawn area. */
    AREA,
}

/** What ODMain reads of an item a request may be about: which [kind] it is and its [identity], if any; the plugins decide who takes it. */
data class FireItem(
    val kind: FireTarget,
    /** The identity ODMain reads from its CoT type and code; null when neither tells, or the two disagree. */
    val identity: Identity?,
)

/**
 * Request fires (`contract/README.md`): the request is an event of its own, never the mark or the area, sent to the feed [FEED],
 * where the fires plugin it names reads it. These are its fixed parts; `:app` builds the event.
 */
object FireRequest {
    /** The Data Sync feed a request goes to. */
    const val FEED = "FIRES"

    /** How long an untaken request stays on a map: 120 minutes. */
    const val LAPSE_S = 120 * 60L

    /** The topic of ODMain's own request: the one fires plugins take. */
    const val TOPIC = "fires"

    private const val SEPARATOR = ": "
    private const val NAMELESS = "◆"
    private const val MACHINE = "m-"
    private const val MARK = "a-"
    private val ALWAYS_CLOSED = setOf("u-d-r", "u-d-c-c", "u-d-c-e")

    // A rectangle, a circle and an ellipse are closed shapes; a freeform shape only when it is closed.
    private fun areaShape(
        type: String,
        closed: Boolean,
    ) = type in ALWAYS_CLOSED || (type == "u-d-f" && closed)

    /**
     * What a request may be about, from what `:app` reads off an item: its CoT [type] and `how`, its APP-6D [sidc] if it
     * has one, whether it is a [point] mark, whether a drawing is [closed], and whether it is this device's own marker or
     * a TAK contact ([own]).
     *
     * A [FireTarget.MARK] is a point mark (`a-…`) that is not [own] and not a machine's track (`how` `m-…`). A
     * [FireTarget.AREA] is a closed drawing (`u-d-r`, `u-d-c-c`, `u-d-c-e`, or a closed `u-d-f`). Anything else is null,
     * so an open `u-d-f` line and every other item is turned away. The [FireItem.identity] is what ODMain reads, never
     * judged here: which plugins take the item is the registry's.
     */
    fun target(
        type: String,
        how: String?,
        sidc: String?,
        point: Boolean,
        closed: Boolean,
        own: Boolean,
    ): FireItem? {
        val kind =
            when {
                point -> FireTarget.MARK.takeIf { !own && how?.startsWith(MACHINE) != true && type.startsWith(MARK) }
                else -> FireTarget.AREA.takeIf { areaShape(type, closed) }
            } ?: return null
        return FireItem(kind, Identity.fromCotType(type, sidc))
    }

    /** What every request carrier's CoT uid starts with. */
    const val UID_PREFIX = "odmain-req-"

    /** The CoT uid of the request [id]. */
    fun uid(id: String) = "$UID_PREFIX$id"

    /**
     * The request's name on a map, the plugin's [label], `: ` and [markName] without its placing stamp, cut with an
     * ellipsis so the whole fits a label; a name that may not be shown reads as ◆.
     */
    fun title(
        label: String,
        markName: String,
    ): String {
        require(label.length <= FiresApi.MAX_LABEL) { "not a plugin's label" }
        val prefix = label + SEPARATOR
        val name = Display.label(titleOf(markName)) ?: NAMELESS
        return prefix + Display.ellipsised(name, ConfigText.MAX_LABEL - prefix.length)
    }

    /**
     * The request [id] for the mark, or with [area] the drawn area, [target], to the fires plugin [to] with the values [x]
     * it chose, asked at [now], epoch milliseconds, in whole seconds, by a device whose My unit is [unit], an ORBAT id, or
     * none.
     */
    fun request(
        id: String,
        target: String,
        to: String,
        x: List<String>,
        now: Long,
        unit: String? = null,
        area: Boolean = false,
    ): Request = Request(id, Topic(TOPIC), target, to, x, OdmainDetail.encodePlaced(now).toLong(), unit, area)

    /** The request's remarks, in words for a phone with no plugin: the labels of the options chosen, comma-separated. */
    fun remarks(labels: List<String>): String = labels.joinToString(", ")
}
