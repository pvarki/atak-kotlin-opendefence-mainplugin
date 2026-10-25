package fi.opendefence.atak.main.core.inbox

/**
 * The phone's ringer as its user set it: sound, vibrate or silent; [UNKNOWN] where it cannot be read. `:app` reads it
 * from Android's ringer setting ([of]), which Do Not Disturb leaves as the user set it, unless it lets only alarms or
 * nothing through: Android then sets it to silent until Do Not Disturb ends.
 */
enum class Ringer {
    SOUND,
    VIBRATE,
    SILENT,
    UNKNOWN,
    ;

    /**
     * Whether a buzz vibrates under this ringer. A phone set to silent stays still, as its user set it for a hide, and
     * so does one whose ringer cannot be read.
     */
    val buzzes: Boolean get() = this == SOUND || this == VIBRATE

    /**
     * How a buzz vibrates under this ringer: not at all where it never [buzzes]; as an alarm, which Do Not Disturb lets
     * through, when it is a close enemy's ([alarm]); else as a notification, which Do Not Disturb keeps still.
     */
    fun vibration(alarm: Boolean): Vibration =
        when {
            !buzzes -> Vibration.NONE
            alarm -> Vibration.ALARM
            else -> Vibration.NOTIFICATION
        }

    companion object {
        /** The ringer of Android's ringer setting [value], in AudioManager's numbers: 0 silent, 1 vibrate, 2 sound. */
        fun of(value: Int): Ringer =
            when (value) {
                0 -> SILENT
                1 -> VIBRATE
                2 -> SOUND
                else -> UNKNOWN
            }
    }
}

/** How a buzz vibrates, by the vibration usage Android's Do Not Disturb judges it by. */
enum class Vibration {
    NONE,
    NOTIFICATION,
    ALARM,
}
