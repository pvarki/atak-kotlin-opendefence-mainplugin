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
 * and the screen is on, is read. A row scrolled away, a pocket open, a dark screen or a sheet hidden under another
 * starts its count again. What it read is [looked]: those rows keep their dots until the sheet closes.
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
                // A sheet hidden under one opened alone (Timelines) has no focus and waits; it ends as it closes.
                val dialog = sheet?.takeIf { it.window?.decorView?.isAttachedToWindow == true } ?: return
                val visible = if (dialog.window?.decorView?.hasWindowFocus() == true && interactive()) visible() else emptySet()
                val read = dwell.seen(visible, SystemClock.uptimeMillis())
                if (read.isNotEmpty()) watcher.markRead(read)
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    /** The rows tracked since [clear], each unread when it was built or shown so since, by key. */
    val tracked: Map<String, View> get() = rows

    /** The keys this reader read since [reset]: their dots stay, whichever way the list is filled again. */
    val looked: Set<String> get() = dwell.read

    /**
     * [view] shows the row [key], unread now. One this reader read by looking, and that is unread again while the list
     * stands, is not read again; a row is read again only once the list has been filled again ([clear]), its dot
     * staying meanwhile.
     */
    fun track(
        key: String,
        view: View,
    ) {
        dwell.shownUnread(key, tracked = key in rows)
        rows[key] = view
    }

    /** Stops reading the row [key]: its dot went, read elsewhere. */
    fun untrack(key: String) {
        rows.remove(key)
    }

    /** Forgets the rows: the list is filled again. What was read by looking stays [looked], with its dot. */
    fun clear() {
        rows.clear()
    }

    /** Forgets the rows, what was read and every count: the sheet closed, or its dots were all taken off. */
    fun reset() {
        clear()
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
        reset()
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
