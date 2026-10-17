package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.graphics.Rect
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.inbox.Dwell

/**
 * Reads the rows of one sheet by looking: an unread row at least half on screen for 1.5 s, while its sheet has focus
 * and the screen is on, is read. A row scrolled away, a pocket open or a dark screen starts its count again.
 */
internal class RowReader(
    private val watcher: SightingWatcher,
) {
    private val dwell = Dwell()
    private val rows = HashMap<String, View>()
    private val rect = Rect()
    private var sheet: Dialog? = null

    private val tick =
        object : Runnable {
            override fun run() {
                val dialog = sheet?.takeIf { it.isShowing } ?: return
                val visible = if (dialog.window?.decorView?.hasWindowFocus() == true && interactive()) visible() else emptySet()
                val read = dwell.seen(visible, SystemClock.uptimeMillis())
                if (read.isNotEmpty()) watcher.markRead(read)
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    /** [view] shows the unread row [key]. */
    fun track(
        key: String,
        view: View,
    ) {
        rows[key] = view
    }

    /** Forgets the rows and their counts: the list is filled again. */
    fun clear() {
        rows.clear()
        dwell.clear()
    }

    /** Starts reading the rows tracked on [dialog]. */
    fun start(dialog: Dialog) {
        MapView.getMapView()?.removeCallbacks(tick)
        sheet = dialog
        MapView.getMapView()?.postDelayed(tick, TICK_MS)
    }

    /** The sheet closed. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
        sheet = null
        clear()
    }

    // The rows at least half on screen.
    private fun visible(): Set<String> =
        rows
            .filter { (_, view) -> view.getLocalVisibleRect(rect) && rect.height() * 2 >= view.height }
            .keys

    private fun interactive(): Boolean =
        MapView
            .getMapView()
            ?.context
            ?.getSystemService(Context.POWER_SERVICE)
            .let { it as? PowerManager }
            ?.isInteractive == true

    private companion object {
        const val TICK_MS = 500L
    }
}
