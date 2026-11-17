package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.send.Feed

/** How an alert reaches me. The Inbox always lists everything. */
enum class Delivery(
    internal val wire: String,
) {
    /** The vibration and the silent banner. */
    BUZZ("buzz"),

    /** The silent banner alone. */
    BANNER("banner"),

    /** Listed, and nothing more. */
    LIST("list"),
}

/** The Alerts sheet's categories, top first, each with its local key and its default. */
enum class Category(
    internal val key: String,
    val default: Delivery,
) {
    CLOSE("close", Delivery.BUZZ),

    /** An urgent post that needs me ([Level.URGENT]). */
    REQUESTS("requests", Delivery.BUZZ),

    /** Enemy near me, or in my unit's area. */
    NEAR("near", Delivery.BANNER),

    /** My marks changed or removed by someone else. */
    MY_MARKS("my_marks", Delivery.BANNER),

    /** What came directly, in no feed, once its wait for a notice is over; the sheet lists it below the feeds. */
    DIRECT("direct", Delivery.BANNER),
    ;

    companion object {
        /** The categories the Alerts sheet offers, top first: Requests only once a source in [sources] can post. */
        fun offered(sources: Map<String, Source> = InboxPost.SOURCES): List<Category> =
            entries.filter { it != REQUESTS || sources.isNotEmpty() }
    }
}

/**
 * How each category and each feed alerts, in this device's local keys `odmain_local_alert_*`, never admin keys. The
 * defaults are on for everything: close enemy and requests buzz; everything else, each feed included, is a banner. A
 * data package can set any preference, so each value is read strictly and falls back to its default. At most
 * [MAX_FEEDS] feeds are kept, the one set longest ago dropped first. Not thread-safe.
 */
class AlertPrefs {
    private val categories = HashMap<Category, Delivery>()
    private val feeds = LinkedHashMap<String, Delivery>()

    operator fun get(category: Category): Delivery = categories[category] ?: category.default

    /** How the feed [name] alerts: a banner for one never set. */
    fun feed(name: String): Delivery = feeds[name] ?: Delivery.BANNER

    operator fun set(
        category: Category,
        delivery: Delivery,
    ) {
        categories[category] = delivery
    }

    fun setFeed(
        name: String,
        delivery: Delivery,
    ) {
        if (!Feed.isName(name)) return
        feeds.remove(name)
        feeds[name] = delivery
        while (feeds.size > MAX_FEEDS) feeds.remove(feeds.keys.first())
    }

    /**
     * How an alert of [level] reaches me: its category's, or for a feed alert the [Category.DIRECT] one when it came
     * [direct]ly, else its feed's, by the feed's shown name [source]. Null when none is offered: a feed alert from a feed
     * with no name to show. [direct] and [source] matter to a feed alert only.
     */
    fun delivery(
        level: Level,
        direct: Boolean,
        source: String?,
    ): Delivery? =
        when (level) {
            Level.CLOSE -> this[Category.CLOSE]
            Level.URGENT -> this[Category.REQUESTS]
            Level.NEAR -> this[Category.NEAR]
            Level.MY_MARK -> this[Category.MY_MARKS]
            Level.FEED -> if (direct) this[Category.DIRECT] else source?.let(::feed)
        }

    /** Close enemy alerts are off: the Inbox says so until they are on again. */
    val closeOff: Boolean get() = this[Category.CLOSE] == Delivery.LIST

    /** The local keys and their values, which [parse] reads back the same. */
    fun format(): Map<String, String> =
        Category.entries.associate { PREFIX + it.key to this[it].wire } +
            (FEEDS to feeds.entries.joinToString("\n") { (name, delivery) -> "$name|${delivery.wire}" })

    companion object {
        const val PREFIX = "odmain_local_alert_"
        private const val FEEDS = PREFIX + "feeds"

        /** The most feeds whose alerts are kept, and the most rows the sheet lists. */
        const val MAX_FEEDS = 20
        private const val MAX_TEXT = 4 * 1024

        /** Every local key [format] writes. */
        val KEYS: List<String> = Category.entries.map { PREFIX + it.key } + FEEDS

        /** Whether setting [category] to [delivery] needs a second tap: turning close enemy alerts down to the list. */
        fun confirms(
            category: Category,
            delivery: Delivery,
        ): Boolean = category == Category.CLOSE && delivery == Delivery.LIST

        /**
         * The feed rows of the Alerts sheet: the admin's feeds, then Data Sync's writable ones, then those seen in change
         * notices, each once, at most [MAX_FEEDS]; a name [NetText.isFeedName] refuses, a lookalike among them, is left out.
         */
        fun feedRows(
            admin: List<String>,
            writable: List<String>,
            seen: List<String>,
        ): List<String> {
            val known = NetText.knownFeeds(admin, writable)
            return (admin + writable + seen).filter { NetText.isFeedName(it, known) }.distinct().take(MAX_FEEDS)
        }

        /** The settings in [values], by local key; a value that is not exactly what [format] writes is skipped and counted. */
        fun parse(values: Map<String, String?>): Parsed<AlertPrefs> {
            val prefs = AlertPrefs()
            var skipped = 0
            for (category in Category.entries) {
                val text = values[PREFIX + category.key] ?: continue
                val delivery = Delivery.entries.firstOrNull { it.wire == text }
                if (delivery == null) skipped++ else prefs[category] = delivery
            }
            val text = values[FEEDS].orEmpty()
            if (text.length > MAX_TEXT) return Parsed(prefs, skipped + 1)
            for (line in text.split('\n')) {
                if (line.isEmpty()) continue
                val name = line.substringBeforeLast('|', "")
                val delivery = Delivery.entries.firstOrNull { it.wire == line.substringAfterLast('|') }
                if (delivery == null || !Feed.isName(name) || name in prefs.feeds || prefs.feeds.size >= MAX_FEEDS) {
                    skipped++
                } else {
                    prefs.feeds[name] = delivery
                }
            }
            return Parsed(prefs, skipped)
        }
    }
}
