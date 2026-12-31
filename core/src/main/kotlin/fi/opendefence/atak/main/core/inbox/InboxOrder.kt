package fi.opendefence.atak.main.core.inbox

/**
 * The order of the Inbox's enemy reports, this phone's own choice: [NEAREST] lists them in bands, the closest band
 * first and the closest mark first in each, and [NEWEST] in one list, newest first. Kept in a local preference as
 * [text] writes it, which a preference import can set, so [parse] reads it strictly. Never sent anywhere.
 */
enum class InboxOrder(
    val text: String,
) {
    NEAREST("nearest"),
    NEWEST("newest"),
    ;

    /**
     * What the Inbox lists of [rows] in this order. [NEAREST] keeps every section but Older, which folds below, and
     * lists the closest mark first in Close, Near and Area. [NEWEST] keeps FOR YOU and SENT as sections
     * and lists every report, Older's too, in one list. [listed] are the keys already listed outside Older: Received
     * leaves out those and the flat list's, so each is listed once.
     */
    fun layout(
        rows: Map<Section, List<Row>>,
        listed: Set<String>,
    ): InboxLayout {
        if (this == NEAREST) {
            val sections =
                rows
                    .filterKeys { it != Section.OLDER }
                    .mapValues { (section, items) -> if (section in BANDS) closestFirst(items) else items }
            return InboxLayout(sections, emptyList(), listed)
        }
        val flat = newest(rows)
        val posts = rows.filterKeys { it == Section.FOR_YOU || it == Section.SENT }
        return InboxLayout(posts, flat, listed + flat.map { it.second.key })
    }

    companion object {
        private val BANDS = setOf(Section.CLOSE, Section.NEAR, Section.AREA)
        private val REPORTS = BANDS + setOf(Section.NO_FIX, Section.OLDER)
        private val CLOSEST =
            compareBy<Row>({ (it as? Report)?.distance == null }, { (it as? Report)?.distance })
                .thenByDescending { (it as? Report)?.time }
                .thenByDescending { it.since }

        /** What [text] keeps: exactly one choice; anything else, or none, is [NEAREST]. */
        fun parse(text: String?): InboxOrder = entries.firstOrNull { it.text == text } ?: NEAREST

        /**
         * [rows] of one band, the closest first: by distance from me, a row with none last, a tie the newest seen first,
         * then the later change, then as given. Taken as the list is filled, so a row never moves under a finger.
         */
        private fun closestFirst(rows: List<Row>): List<Row> = rows.sortedWith(CLOSEST)

        /**
         * Whether [rows] hold a report to order, Older's too: the Inbox offers the choice only then, never for posts
         * alone.
         */
        fun offered(rows: Map<Section, List<Row>>): Boolean = newest(rows).isNotEmpty()

        /**
         * Every report of [rows], Older's too, as one list, newest first by when it was observed, each with the
         * section it is in. A tie goes to the later change, then keeps the band order, then the order the band lists it
         * in. Walking into a closer band moves a report's change time, never its observation time: it keeps its place.
         */
        fun newest(rows: Map<Section, List<Row>>): List<Pair<Section, Report>> =
            Section.entries
                .filter { it in REPORTS }
                .flatMap { section -> rows[section].orEmpty().filterIsInstance<Report>().map { section to it } }
                .sortedWith(
                    compareByDescending<Pair<Section, Report>> { it.second.time }.thenByDescending { it.second.since },
                )
    }
}

/** The Inbox's lists in one [InboxOrder]: see [InboxOrder.layout]. */
class InboxLayout(
    /** The sections listed as sections, each with its rows. */
    val sections: Map<Section, List<Row>>,
    /** Every report with its section, in one list; none in [InboxOrder.NEAREST]. */
    val flat: List<Pair<Section, Report>>,
    /** The keys Received leaves out. */
    val listed: Set<String>,
) {
    /** Whether it lists nothing but Older's reports, if any: the same in either order, so the Inbox may say so. */
    val nothingNew: Boolean get() = sections.isEmpty() && flat.all { it.first == Section.OLDER }
}
