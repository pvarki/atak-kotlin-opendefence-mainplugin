package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.AuthorFacts
import fi.opendefence.atak.main.core.inbox.Cell
import fi.opendefence.atak.main.core.inbox.Fit
import fi.opendefence.atak.main.core.inbox.Origins
import fi.opendefence.atak.main.core.inbox.Picture
import fi.opendefence.atak.main.core.inbox.Sectors
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.relevance.staleAge
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.authorFacts
import fi.opendefence.atak.main.marker.told

/**
 * A leader's enemy picture on top of the Inbox, by who first reported each report: one cell per sub-unit, then my unit
 * itself, then Others, each with a red count and the unread dot; every cell opens its reports on a sheet over the
 * Inbox, which dims. Its rows read like the Inbox's, but name who reported each, then their unit; read tapped or on
 * screen for 1.5 s, and any of them flies to its report, near or far. Shown only when its switch in ODMain's settings is
 * on, my unit was set on this device and has sub-units.
 */
internal class InboxPicture(
    private val context: Context,
    private val look: Look,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    /** A row was tapped: close every sheet and fly to it. */
    private val open: (String) -> Unit,
    /** Show all on map: close every sheet and fit these points. */
    private val showAll: (List<GeoPoint>) -> Unit,
    /** A cell's list closed: its reads show in the cells. */
    private val closed: () -> Unit,
) {
    /** Whether the phone is on its side now, which [fill] lays the cells out for. */
    fun turned(): Boolean {
        val screen = MapView.getMapView()?.resources?.configuration
        return screen != null && screen.screenWidthDp > screen.smallestScreenWidthDp
    }

    /**
     * The picture as the Inbox and this phone's own reports stand now; null unless its switch is on and my unit was set
     * on this device and has sub-units.
     */
    fun picture(orbat: Orbat): Picture? =
        if (settings.inboxPicture()) Origins.group(watcher.inbox.pictured(), orbat, settings.myUnitId()) else null

    /** The sub-unit each report lies near, by my unit's ground, for its row's 'near 3J'. */
    fun near(orbat: Orbat): Map<String, String> {
        val ground = watcher.ground
        return Sectors.near(watcher.inbox.reports(), orbat, settings.myUnitId(), ground.areasByChild, ground.marksByChild)
    }

    /**
     * Fills [box] with [picture]'s heading and cells; empty for none. On a phone on its side, cells go on one line where
     * a name over a count would not fit ([Picture.oneLine]).
     */
    fun fill(
        box: LinearLayout,
        picture: Picture?,
        orbat: Orbat,
    ) {
        box.removeAllViews()
        picture ?: return
        box.addView(look.heading(context.getString(R.string.inbox_picture)), look.rowParams())
        val oneLine = picture.oneLine(turned())
        val cells =
            picture.cells.map { cell ->
                val open = { sector(cell, picture, orbat) }
                val tint = if (cell.count > 0) Look.RED else Look.MUTED
                val name = picture.name(cell) ?: context.getString(R.string.inbox_others)
                if (oneLine) {
                    look.lineCell(name, cell.count.toString(), open, tint, cell.unread)
                } else {
                    look.cell(name, cell.count.toString(), open, tint = tint, dot = cell.unread)
                }
            }
        box.addView(look.grid(cells, picture.columns), look.rowParams())
    }

    // One cell's reports, newest first, on a sheet over the Inbox: Done closes only this one.
    private fun sector(
        cell: Cell,
        picture: Picture,
        orbat: Orbat,
    ) {
        lateinit var sheet: Dialog
        val reader = RowReader(watcher)
        val name = picture.title(cell, orbat) ?: context.getString(R.string.inbox_others)
        val reports = watcher.inbox.pictured().filter { it.key in picture.origins && picture.origins[it.key] == cell.unit?.id }
        val now = System.currentTimeMillis()
        val authors = watcher.received(orbat).associateBy({ it.key }, { it.author })
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (reports.isEmpty()) {
            val hours = told(context, staleAge(settings.staleHours()))
            val empty =
                if (cell.unit == null) {
                    context.getString(R.string.inbox_others_empty, hours)
                } else {
                    context.getString(R.string.inbox_sector_empty, name, hours)
                }
            list.addView(look.caption(empty))
        }
        reports.forEach { report ->
            val row =
                look.itemRow(text.icon(report.sighting, look.dp(ICON_DP)), null) {
                    watcher.markRead(listOf(report.key))
                    sheet.dismiss()
                    open(report.key)
                }
            row.dot.visibility = if (report.unread) View.VISIBLE else View.INVISIBLE
            if (report.unread) reader.track(report.key, row.view)
            val by = Origins.author(watcher.inbox.owns(report.key), authors[report.key], facts(report.key))
            text.fill(row, report, now, orbat, by = by)
            list.addView(row.view, look.rowParams().apply { if (list.childCount == 0) topMargin = 0 }) // right under the title
        }
        val marks =
            cell.unit
                ?.let { watcher.ground.marksByChild[it.id] }
                .orEmpty()
                .flatMap { it.points }
        val points = Fit.points(reports.flatMap { it.sighting.points } + marks).map { GeoPoint(it.lat, it.lon) }
        val chips =
            listOf(
                look.chip(context.getString(R.string.inbox_show_all), {
                    sheet.dismiss()
                    showAll(points)
                }, enabled = points.isNotEmpty()),
                look.chip(context.getString(R.string.done), { sheet.dismiss() }),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(list) }, listParams())
                addView(look.grid(chips, 2), look.rowParams())
            }
        val title = context.resources.getQuantityString(R.plurals.inbox_sector_reports, reports.size, name, reports.size)
        sheet =
            look.sheet(body, WIDTH_DP, title) {
                reader.stop()
                closed()
            }
        reader.start(sheet)
    }

    // Who wrote the map item [key], as its map label reads it, less who first added it to a feed: Received knows that.
    private fun facts(key: String): AuthorFacts? =
        MapView
            .getMapView()
            ?.rootGroup
            ?.deepFindUID(key)
            ?.let { authorFacts(it, mine = false, fromFeed = watcher.tags.status(key) is LabelStatus.InFeed) }

    private companion object {
        const val ICON_DP = 32
        const val WIDTH_DP = 400
    }
}
