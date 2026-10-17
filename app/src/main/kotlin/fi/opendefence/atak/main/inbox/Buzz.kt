package fi.opendefence.atak.main.inbox

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import com.atakmap.android.maps.MapView

/**
 * The Inbox's one vibration, long-short-long, apart from ATAK's chat. It follows the phone's own vibration setting, so
 * a phone silenced for a hide stays still; No buzz silences it in ODMain alone. Below Android 8 there is none: the old
 * call is deprecated, and the build refuses it.
 */
internal class Buzz(
    private val context: Context,
) {
    /** Vibrates once; whether this device could. */
    fun buzz(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val vibrator = (MapView.getMapView()?.context ?: context).getSystemService(Vibrator::class.java) ?: return false
        if (!vibrator.hasVibrator()) return false
        vibrator.vibrate(VibrationEffect.createWaveform(PATTERN, NO_REPEAT))
        return true
    }

    private companion object {
        // Off and on, milliseconds: long, short, long.
        val PATTERN = longArrayOf(0, 400, 150, 120, 150, 400)
        const val NO_REPEAT = -1
    }
}
