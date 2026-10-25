package fi.opendefence.atak.main.inbox

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.inbox.Ringer
import fi.opendefence.atak.main.core.inbox.Vibration

/**
 * The Inbox's one vibration, long-short-long, apart from ATAK's chat. A close enemy's vibrates as an alarm, which Do
 * Not Disturb lets through; any other as a notification, which it keeps still. A phone set to silent stays still: the
 * ringer is Android's ringer setting, as the user set it ([Ringer]), not AudioManager's ringer mode, which reads silent
 * under any Do Not Disturb. No buzz silences it in ODMain alone. Below Android 8 there is none: the old call is
 * deprecated, and the build refuses it.
 */
internal class Buzz(
    private val context: Context,
) {
    /** Vibrates once, as an alarm when [alarm], unless the phone is set to silent; whether it did. */
    fun buzz(alarm: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val host = MapView.getMapView()?.context ?: context
        val vibration = ringer(host).vibration(alarm)
        if (vibration == Vibration.NONE) return false
        val vibrator = host.getSystemService(Vibrator::class.java) ?: return false
        if (!vibrator.hasVibrator()) return false
        val effect = VibrationEffect.createWaveform(PATTERN, NO_REPEAT)
        val asAlarm = vibration == Vibration.ALARM
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val usage = if (asAlarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(usage))
        } else {
            val usage = if (asAlarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
            @Suppress("DEPRECATION") // its VibrationAttributes form starts at API 33
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(usage).build())
        }
        return true
    }

    // A public setting any app may read; unknown, so still, if Android ever refuses it.
    private fun ringer(host: Context): Ringer =
        try {
            Ringer.of(Settings.Global.getInt(host.contentResolver, Settings.Global.MODE_RINGER, UNSET))
        } catch (_: SecurityException) {
            Ringer.UNKNOWN
        }

    private companion object {
        // Off and on, milliseconds: long, short, long.
        val PATTERN = longArrayOf(0, 400, 150, 120, 150, 400)
        const val NO_REPEAT = -1
        const val UNSET = -1
    }
}
