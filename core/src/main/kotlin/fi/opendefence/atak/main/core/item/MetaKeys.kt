package fi.opendefence.atak.main.core.item

/**
 * The map item metadata keys ODMain reads and writes, each named once here. ODMain's own start with [ODMAIN]: the
 * `__odmain` observation as the detail handler stored it, re-encoded, under [OBSERVATION]; the placing time; and this
 * device's own notes, never sent on. ATAK's own are those ODMain reads in more than one place.
 */
object MetaKeys {
    /** What every ODMain key starts with. */
    const val ODMAIN = "odmain."

    /** The observation's attributes as an item keeps them: [OdmainDetail.OBSERVATION_KEYS], each after [ODMAIN]. */
    val OBSERVATION: List<String> = OdmainDetail.OBSERVATION_KEYS.map { ODMAIN + it }

    /** What a request's attributes start with on the item that carries it, apart from every mark's keys. */
    const val REQUEST = ODMAIN + "req."

    /** Set on the item of a request: its detail's kind. A mark never has it. */
    const val REQUEST_KIND = REQUEST + "k"

    /** A request's attributes as its item keeps them: [OdmainDetail.REQUEST_KEYS], each after [REQUEST]. */
    val REQUEST_KEYS: List<String> = OdmainDetail.REQUEST_KEYS.map { REQUEST + it }

    /** What an answer's attributes start with on the item that carries it, apart from every mark's and request's keys. */
    const val ANSWER = ODMAIN + "ans."

    /** Set on the item of an answer: its detail's kind. A mark never has it. */
    const val ANSWER_KIND = ANSWER + "k"

    /** An answer's attributes as its item keeps them: [OdmainDetail.ANSWER_KEYS], each after [ANSWER]. */
    val ANSWER_KEYS: List<String> = OdmainDetail.ANSWER_KEYS.map { ANSWER + it }

    /** The detail's kind, [OdmainDetail.OBSERVATION] on a mark. */
    const val KIND = ODMAIN + "k"

    /** Who drew the mark and keeps it up to date. */
    const val OWNER = ODMAIN + "o"

    /** The ORBAT unit the mark belongs to, or the one that reported it. */
    const val UNIT = ODMAIN + "u"

    /** When the mark was placed (`__odmain t`), epoch seconds, as its copy says. */
    const val PLACED = ODMAIN + OdmainDetail.PLACED

    /** When the mark was seen, epoch milliseconds: its placing time, else its event's start or time. */
    const val SEEN = ODMAIN + "local.seen"

    /** This copy's CoT time, epoch milliseconds. */
    const val SENT = ODMAIN + "local.sent"

    /** The roles this copy says it was sent to (`__odmain r`), for its map label. */
    const val ROLES = ODMAIN + "local.roles"

    /** The fingerprint of what ATAK drew of the mark at its last copy ([Drawn]): a change redraws it. */
    const val DRAWN = ODMAIN + "local.drawn"

    /**
     * UAVOps's: the kind of a card it carries on a point. Set by UAVOps's own detail handler on the items it reads,
     * never by this plugin.
     */
    const val UAVOPS_KIND = "uavops.k"

    /** ATAK's: a mark's APP-6D code. */
    const val MILSYM = "milsym"

    /** ATAK's: the name drawn on an APP-6D graphic, its field T. */
    const val DESIGNATION = "milsym.modifier.T"

    /** ATAK's: when it last took the item in, epoch milliseconds. */
    const val UPDATED = "lastUpdateTime"

    /** ATAK's: the CoT `how` the item came with. */
    const val HOW = "how"

    /** ATAK's: the uid of the device that made the item. */
    const val AUTHOR = "parent_uid"

    /** ATAK's: that device's callsign. */
    const val AUTHOR_CALLSIGN = "parent_callsign"

    /**
     * The observation an item keeps, by its `__odmain` attribute names, for [OdmainDetail.decodeObservation]: each of
     * [OBSERVATION] that [read] gives a value for.
     */
    fun observation(read: (String) -> String?): Map<String, String> =
        OdmainDetail.OBSERVATION_KEYS.mapNotNull { key -> read(ODMAIN + key)?.let { key to it } }.toMap()

    /**
     * The request an item keeps, by its `__odmain` attribute names, for [OdmainDetail.decodeRequest]: each of
     * [OdmainDetail.REQUEST_KEYS] that [read] gives a value for, and the version.
     */
    fun request(read: (String) -> String?): Map<String, String> =
        OdmainDetail.REQUEST_KEYS.mapNotNull { key -> read(REQUEST + key)?.let { key to it } }.toMap() + mapOf("v" to "1")

    /**
     * The answer an item keeps, by its `__odmain` attribute names, for [OdmainDetail.decodeAnswer]: each of
     * [OdmainDetail.ANSWER_KEYS] that [read] gives a value for, and the version.
     */
    fun answer(read: (String) -> String?): Map<String, String> =
        OdmainDetail.ANSWER_KEYS.mapNotNull { key -> read(ANSWER + key)?.let { key to it } }.toMap() + mapOf("v" to "1")
}
