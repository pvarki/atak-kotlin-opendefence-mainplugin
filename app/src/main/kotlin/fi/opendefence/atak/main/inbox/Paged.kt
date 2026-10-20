package fi.opendefence.atak.main.inbox

import android.view.View
import android.widget.LinearLayout
import fi.opendefence.atak.main.marker.Look

/** A line of a long list, built only when shown: an [entry], or a heading over entries. */
internal class PagedLine(
    val entry: Boolean,
    val view: () -> View,
)

/**
 * Adds [lines] to [rows] from [start] up to the next [first] entries, [page] unless told, then a fold over the [left]
 * entries after them, in [more]'s words, which adds the next [page] in place: a long list builds only what is shown.
 */
internal fun Look.reveal(
    rows: LinearLayout,
    lines: List<PagedLine>,
    page: Int,
    more: (Int) -> String,
    start: Int = 0,
    left: Int = lines.count { it.entry },
    first: Int = page,
) {
    var i = start
    var shown = 0
    while (i < lines.size && shown < first) {
        if (lines[i].entry) shown++
        rows.addView(lines[i++].view(), rowParams())
    }
    val next = i
    val rest = left - shown
    if (rest <= 0) return
    lateinit var fold: View
    fold =
        chip(more(rest), {
            rows.removeView(fold)
            reveal(rows, lines, page, more, next, rest)
        })
    rows.addView(fold, rowParams())
}
