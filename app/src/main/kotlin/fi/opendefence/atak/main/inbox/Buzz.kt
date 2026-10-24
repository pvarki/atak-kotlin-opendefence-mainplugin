package fi.opendefence.atak.main.inbox

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.inbox.Ringer

/**
 * The Inbox's one vibration, long-short-long, apart from ATAK's chat. It vibrates as an alarm, so Do Not Disturb lets
 * it through, but a phone set to silent stays still ([Ringer.buzzes]); No buzz silences it in ODMain alone. Below
 * Android 8 there is none: the old call is deprecated, and the build refuses it.
 */
internal class Buzz(
    private val context: Context,
) {
    /** Vibrates once, unless the phone is set to silent; whether it did. */
    fun buzz(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val host = MapView.getMapView()?.context ?: context
        if (!ringer(host).buzzes) return false
        val vibrator = host.getSystemService(Vibrator::class.java) ?: return false
        if (!vibrator.hasVibrator()) return false
        val effect = VibrationEffect.createWaveform(PATTERN, NO_REPEAT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION") // its VibrationAttributes form starts at API 33
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        return true
    }

    private fun ringer(host: Context): Ringer =
        when ((host.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> Ringer.SOUND
            AudioManager.RINGER_MODE_VIBRATE -> Ringer.VIBRATE
            AudioManager.RINGER_MODE_SILENT -> Ringer.SILENT
            else -> Ringer.UNKNOWN
        }

    private companion object {
        // Off and on, milliseconds: long, short, long.
        val PATTERN = longArrayOf(0, 400, 150, 120, 150, 400)
        const val NO_REPEAT = -1
    }
}
