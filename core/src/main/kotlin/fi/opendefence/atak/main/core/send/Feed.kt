package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.isUid
import java.util.Locale

/**
 * A feed as Data Sync lists it among ATAK's contacts: the [contactUid] a send names, and the feed's [name]. Data Sync's
 * contacts are in-process, but their names come from the TAK server, so both are checked: no control, format or
 * surrogate characters, and no `|`.
 */
data class Feed(
    val contactUid: String,
    val name: String,
) {
    init {
        require(isName(name) && isContactUid(contactUid)) { "not a feed" }
    }

    /**
     * The server's host, when [contactUid] has Data Sync 3.7.4's undocumented form `<host>-<port>-<proto>-<name>`;
     * otherwise null. It tells apart two feeds of the same name on two servers, and nothing else.
     */
    val host: String?
        get() {
            val rest = contactUid.removeSuffix("-$name").takeIf { it != contactUid } ?: return null
            return rest.substringBeforeLast('-', "").substringBeforeLast('-', "").ifEmpty { null }
        }

    /**
     * Whether TAK's change notice about the feed [name], from the server [connect] (ATAK's `host:port:proto`), is about
     * this feed: the same name, and the same host when [contactUid] shows one.
     */
    fun matches(
        connect: String,
        name: String,
    ): Boolean = name == this.name && onHost(connect)

    /**
     * Whether a TAK server that holds the feed is among the [connected] ones, each as ATAK's `host:port:proto`: one at
     * the feed's [host], or any when [contactUid] shows none. A send to the feed goes only when this holds: a server of
     * another feed being up says nothing of this one.
     */
    fun serverUp(connected: Collection<String>): Boolean = connected.any { onHost(it) }

    // [connect] is `host:port:proto` and an IPv6 host holds colons: cut the last two fields, not from the first colon.
    private fun onHost(connect: String): Boolean {
        val server = connect.substringBeforeLast(':', "").substringBeforeLast(':', "")
        return host.let { it == null || it.equals(server, ignoreCase = true) }
    }

    companion object {
        const val MAX_NAME = 64
        private const val MAX_CONTACT = 160

        /** A feed name ODMain shows and keeps: 1 to [MAX_NAME] characters, not blank, nothing hidden and no `|`. */
        fun isName(text: String): Boolean = ConfigText.isText(text, MAX_NAME) && text.isNotBlank()

        fun isContactUid(text: String): Boolean = ConfigText.isText(text, MAX_CONTACT) && text.isNotBlank()

        /**
         * The [feeds] that the name [wanted] picks: those named exactly so, and only when none is, those named so but for
         * case: the same under both folds, lower-cased and upper-cased with [Locale.ROOT]. One fold alone matches a
         * look-alike (the Kelvin sign for k, the Angstrom sign for a-ring, the long s, the dotless i). Two that differ only
         * by case give two, so a caller that wants one gets none, and nothing goes to a feed the user did not mean.
         */
        fun named(
            wanted: String,
            feeds: Collection<Feed>,
        ): List<Feed> {
            val exact = feeds.filter { it.name == wanted }
            if (exact.isNotEmpty()) return exact
            return feeds.filter { folded(it.name, wanted) }
        }

        private fun folded(
            a: String,
            b: String,
        ): Boolean = a.lowercase(Locale.ROOT) == b.lowercase(Locale.ROOT) && a.uppercase(Locale.ROOT) == b.uppercase(Locale.ROOT)

        /** The feed, or null when either part is malformed. It never throws. */
        fun of(
            contactUid: String?,
            name: String?,
        ): Feed? = if (contactUid != null && name != null && isName(name) && isContactUid(contactUid)) Feed(contactUid, name) else null
    }
}

/**
 * Data Sync's own timeline as ODMain opens it with SHOW_TIMELINE: the [mission] it shows, a feed contact
 * uid Data Sync itself lists, or [ALL] for every feed, never a name from a notice; and the [item] it scrolls to, if
 * any. Never logged: [toString] holds neither.
 */
class TimelineLink private constructor(
    val mission: String,
    val item: String?,
) {
    override fun toString(): String = "TimelineLink(item=${item != null})"

    companion object {
        /** Data Sync's word for every feed. */
        const val ALL = "*"

        /**
         * The link to [feed] on the TAK [server] (ATAK's `host:port:proto`), when known, at the item [item]: the one
         * [writable] feed that matches, else [ALL], as for a feed this user only reads or a name two feeds share; the
         * item only when it is a uid.
         */
        fun of(
            feed: String,
            server: String?,
            writable: Collection<Feed>,
            item: String?,
        ): TimelineLink {
            val contact = writable.singleOrNull { if (server == null) it.name == feed else it.matches(server, feed) }
            return TimelineLink(contact?.contactUid ?: ALL, item?.takeIf(::isUid))
        }
    }
}
