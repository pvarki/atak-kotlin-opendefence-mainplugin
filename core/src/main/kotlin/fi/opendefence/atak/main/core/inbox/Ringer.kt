package fi.opendefence.atak.main.core.inbox

/** The phone's ringer, as its sound setting has it: sound, vibrate or silent; [UNKNOWN] where it cannot be read. */
enum class Ringer {
    SOUND,
    VIBRATE,
    SILENT,
    UNKNOWN,
    ;

    /**
     * Whether a buzz vibrates under this ringer. A phone set to silent stays still, as its user set it for a hide, and so
     * does one whose ringer cannot be read. Do Not Disturb is not the ringer: a buzz goes through it.
     */
    val buzzes: Boolean get() = this == SOUND || this == VIBRATE
}
