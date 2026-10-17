package fi.opendefence.atak.main.core.config

/** What TAK Server said when asked `GET /Marti/api/util/isAdmin` with this user's certificate. */
enum class AdminAnswer {
    /** The certificate has ROLE_ADMIN, which Deploy App's promote gives it. */
    ADMIN,

    /** Not an admin: TAK refused the call or said false. */
    NOT_ADMIN,

    /** No answer: offline, no server, or something that is neither. */
    UNKNOWN,
    ;

    companion object {
        /**
         * TAK's reply as an answer: 200 with `true` is an admin; 200 with `false`, or 401 or 403 (the endpoint is for
         * ROLE_ADMIN only), is not; anything else, a status of 0 for no reply included, says nothing.
         */
        fun of(
            status: Int,
            body: String?,
        ): AdminAnswer =
            when {
                status == OK && body?.trim() == "true" -> ADMIN
                status == OK && body?.trim() == "false" -> NOT_ADMIN
                status == UNAUTHORIZED || status == FORBIDDEN -> NOT_ADMIN
                else -> UNKNOWN
            }

        private const val OK = 200
        private const val UNAUTHORIZED = 401
        private const val FORBIDDEN = 403
    }
}

/**
 * Whether this device shows the admin settings. TAK's answer decides; Deploy App's promote and demote set it. A "no"
 * hides them at once. Without an answer, the last "yes" holds for [OFFLINE_MS], so an admin out of reach keeps working
 * on the draft; publishing asks TAK again. Times are epoch milliseconds; the state is one line, read as untrusted.
 */
data class AdminGate(
    /** When TAK last said yes, or null. */
    val lastYes: Long? = null,
) {
    fun answered(
        answer: AdminAnswer,
        now: Long,
    ): AdminGate =
        when (answer) {
            AdminAnswer.ADMIN -> AdminGate(now)
            AdminAnswer.NOT_ADMIN -> AdminGate(null)
            AdminAnswer.UNKNOWN -> this
        }

    /** Whether the admin settings show now; a "yes" from the future (a clock moved back) does not count. */
    fun isAdmin(now: Long): Boolean = lastYes != null && lastYes <= now && now - lastYes < OFFLINE_MS

    fun format(): String = lastYes?.toString().orEmpty()

    companion object {
        /** How long a "yes" holds without a new answer: a week. */
        const val OFFLINE_MS: Long = 7L * 24 * 60 * 60 * 1000

        /** The state written by [format]; anything else is no "yes". */
        fun parse(text: String?): AdminGate =
            AdminGate(
                text
                    ?.trim()
                    ?.takeIf { it.length <= MAX_DIGITS }
                    ?.toLongOrNull()
                    ?.takeIf { it > 0 },
            )

        private const val MAX_DIGITS = 19
    }
}
