package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText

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
    ): Boolean = name == this.name && host.let { it == null || it == connect.substringBefore(':') }

    companion object {
        const val MAX_NAME = 64
        private const val MAX_CONTACT = 160

        /** A feed name ODMain shows and keeps: 1 to [MAX_NAME] characters, not blank, nothing hidden and no `|`. */
        fun isName(text: String): Boolean = ConfigText.isText(text, MAX_NAME) && text.isNotBlank()

        fun isContactUid(text: String): Boolean = ConfigText.isText(text, MAX_CONTACT) && text.isNotBlank()

        /** The feed, or null when either part is malformed. It never throws. */
        fun of(
            contactUid: String?,
            name: String?,
        ): Feed? = if (contactUid != null && name != null && isName(name) && isContactUid(contactUid)) Feed(contactUid, name) else null
    }
}
