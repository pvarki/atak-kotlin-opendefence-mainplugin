package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Parsed
import fi.opendefence.atak.main.core.symbol.Identity

/** A target used, and the Data Sync contact it went to when it was a feed. */
data class Used(
    val target: Target,
    val contactUid: String? = null,
) {
    init {
        require(contactUid == null || (target.kind == TargetKind.FEED && Feed.isContactUid(contactUid))) { "a feed's contact" }
    }
}

/**
 * The target used last for each identity, the usual row when the admin set none for my unit: kept per identity, so a
 * route sent to PLAN never becomes the default for enemy reports. A local preference, read as untrusted text.
 */
class LastUsed {
    private val used = LinkedHashMap<Identity, Used>()

    operator fun get(identity: Identity): Used? = used[identity]

    /** [target] was used for a mark of [identity]. */
    fun used(
        identity: Identity,
        target: Used,
    ) {
        used[identity] = target
    }

    /** One `<identity>|<feed or role>|<name>|<contact uid>` line per identity, which [parse] reads back the same. */
    fun format(): String =
        used.entries.joinToString(
            "\n",
        ) { (identity, u) -> "${identity.cot}|${u.target.kind.wire}|${u.target.name}|${u.contactUid.orEmpty()}" }

    companion object {
        private const val MAX_TEXT = 1024

        /** What [format] wrote; a malformed line, or a second one for an identity, is skipped and counted. */
        fun parse(text: String?): Parsed<LastUsed> {
            val last = LastUsed()
            if (text.isNullOrEmpty()) return Parsed(last, 0)
            if (text.length > MAX_TEXT) return Parsed(last, 1)
            var skipped = 0
            for (line in text.split('\n')) {
                val f = line.split('|')
                val identity = Identity.entries.firstOrNull { f.size == 4 && it.cot.toString() == f[0] }
                val kind = TargetKind.entries.firstOrNull { f.size == 4 && it.wire == f[1] }
                val target = if (kind == null) null else Target.of(kind, f[2])
                val contact = f.getOrNull(3)?.ifEmpty { null }
                val badContact = contact != null && (kind != TargetKind.FEED || !Feed.isContactUid(contact))
                if (identity == null || target == null || identity in last.used || badContact) {
                    skipped++
                    continue
                }
                last.used(identity, Used(target, contact))
            }
            return Parsed(last, skipped)
        }
    }
}
