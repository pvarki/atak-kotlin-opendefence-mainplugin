package fi.opendefence.atak.main.core.config

/** A TAK device profile, as TAK's profile API describes it: what ODMain checks before it changes anything. */
data class ProfileFacts(
    val id: Long,
    val name: String?,
    val active: Boolean,
    val type: String?,
    val tool: String?,
    val groups: List<String>,
)

/** One file of a profile, as TAK's files list gives it. */
data class ProfileFile(
    val id: Long,
    val name: String?,
)

/** How a profile TAK found by ODMain's name fits ODMain's rules. */
enum class Fit {
    /** ODMain's own tool profile, as it must be: ODMain may write to it. */
    OURS,

    /** ODMain's name, but a field is off, e.g. just created or edited in TAK's web pages: repaired once, then checked again. */
    REPAIR,

    /** Not ODMain's: never written to. */
    FOREIGN,
}

/** How a publish to ODMain's profile ended (ADMIN-CONFIG.md B4, B7). */
enum class Published {
    /** Written, and the server's download holds it. */
    LIVE,

    /** As [LIVE], but an older copy could not be deleted: phones still take the newest, and the next publish cleans up. */
    LIVE_CLEANUP_PENDING,

    /** Written, but the server's download holds another setup, e.g. another admin's newer one. */
    NOT_CONFIRMED,

    /** TAK refused: this user is not an admin there. */
    NOT_ADMIN,

    /** No TAK server to call: none, several or another one connected, or not over ssl. */
    NO_SERVER,

    /** A profile of ODMain's name that is not ODMain's: nothing written to it. */
    NOT_OURS,

    /** TAK did not create ODMain's profile. */
    NOT_CREATED,

    /** The server's newest setup is too far ahead to build on: phones that use this device's setup would refuse it. */
    CANNOT_FOLLOW,

    /** The setup is over [OwnProfile.MAX_SETUP]. */
    TOO_BIG,

    /** No answer, or one that was not expected: nothing was written that phones take. Safe to try again. */
    FAILED,
}

/**
 * ODMain's own TAK tool profile, which carries the published setup to every phone (ADMIN-CONFIG.md B2-B4). TAK's write
 * calls pick a profile by its number, not its name, so ODMain reads its own profile by name and checks it before each
 * write, and deletes only its own file, by numbers from its own profile's files list.
 */
object OwnProfile {
    /** The profile's name and tool: never `Default-ATAK`, the connection profile Deploy App keeps. */
    const val NAME = "odmain-setup"
    const val TOOL = NAME
    const val TYPE = "Tool"

    /** The one group: Deploy App's, which every user is in. ODMain never creates a group. */
    const val GROUP = "default"

    /** The setup file's name in the profile. */
    const val FILE = "odmain-setup.txt"

    /** The largest setup file: a setup's text is at most 136 Ki characters, up to 3 bytes each. */
    const val MAX_SETUP = 512 * 1024

    /** The largest tool-profile download, and the most it may unpack to. */
    const val MAX_ZIP = 4 * 1024 * 1024

    /** The most entries a tool-profile download may hold. */
    const val MAX_ENTRIES = 16

    /** The largest JSON answer read from TAK's profile API. */
    const val MAX_ANSWER = 64 * 1024

    fun check(facts: ProfileFacts): Fit =
        when {
            facts.name != NAME || facts.id <= 0 -> Fit.FOREIGN
            facts.type == TYPE && facts.tool == TOOL && facts.active && facts.groups == listOf(GROUP) -> Fit.OURS
            else -> Fit.REPAIR
        }

    /** The body of the one PUT that repairs ODMain's profile [id]: TAK picks the profile by this id. */
    fun putBody(id: Long): String {
        require(id > 0) { "a profile id from TAK's own answer" }
        return """{"id":$id,"name":"$NAME","active":true,"type":"$TYPE","tool":"$TOOL","groups":["$GROUP"]}"""
    }

    /**
     * The files to delete once [newId] is uploaded: ODMain's own file, each copy older than [newId], from the profile's
     * own files list. When two admins publish at once, the newest file stays.
     */
    fun staleFileIds(
        files: List<ProfileFile>,
        newId: Long,
    ): List<Long> = files.filter { it.name == FILE && it.id in 1 until newId }.map { it.id }.distinct()
}
