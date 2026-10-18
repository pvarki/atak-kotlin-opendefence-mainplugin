package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.Cell
import fi.opendefence.atak.main.core.inbox.Fit
import fi.opendefence.atak.main.core.inbox.Picture
import fi.opendefence.atak.main.core.inbox.Sectors
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.relevance.staleAge
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.told

/**
 * A leader's enemy picture on top of the Inbox: one cell per sub-unit with its fresh reports, then No sector, a red
 * count and the unread dot; every cell opens that sector's list on a sheet over the Inbox, which dims. Its rows read
 * like the Inbox's, tapped or on screen for 1.5 s, and any of them flies to its report, near or far. Shown only when
 * my unit was set on this device and has sub-units.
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
    /** A sector's list closed: its reads show in the cells. */
    private val closed: () -> Unit,
) {
    /** The picture as the Inbox and my unit's ground stand now, or null for a fighter. */
    fun picture(orbat: Orbat): Picture? {
        val ground = watcher.ground
        return Sectors.group(watcher.inbox.reports(), orbat, settings.myUnitId(), ground.areasByChild, ground.marksByChild)
    }

    /** Fills [box] with [picture]'s heading, cells and how it groups; empty for none. */
    fun fill(
        box: LinearLayout,
        picture: Picture?,
        orbat: Orbat,
    ) {
        box.removeAllViews()
        picture ?: return
        val hours = told(context, staleAge(settings.staleHours()))
        val (heading, grouped) =
            when (picture.echelon) {
                Echelon.COMPANY, Echelon.BATTALION, Echelon.REGIMENT, Echelon.BRIGADE -> {
                    R.string.inbox_picture_company to R.string.inbox_grouped_company
                }

                Echelon.PLATOON -> {
                    R.string.inbox_picture_platoon to R.string.inbox_grouped_platoon
                }

                else -> {
                    R.string.inbox_picture_squad to R.string.inbox_grouped_squad
                }
            }
        box.addView(look.caption(context.getString(heading, hours).uppercase()), look.rowParams())
        val cells =
            picture.shown.map { cell ->
                look.cell(
                    name(cell),
                    cell.count.toString(),
                    { sector(cell, picture, orbat) },
                    tint =
                        if (cell.count >
                            0
                        ) {
                            Look.RED
                        } else {
                            Look.MUTED
                        },
                    dot = cell.unread,
                )
            }
        box.addView(look.grid(cells, COLUMNS), look.rowParams())
        box.addView(look.caption(context.getString(grouped)), look.rowParams())
    }

    private fun name(cell: Cell): String = cell.unit?.designation ?: context.getString(R.string.inbox_no_sector)

    // One sector's reports, newest first, on a sheet over the Inbox: Done closes only this one.
    private fun sector(
        cell: Cell,
        picture: Picture,
        orbat: Orbat,
    ) {
        lateinit var sheet: Dialog
        val reader = RowReader(watcher)
        val name = cell.unit?.let(orbat::label) ?: context.getString(R.string.inbox_no_sector)
        val reports = watcher.inbox.reports().filter { it.key in picture.sectors && picture.sectors[it.key] == cell.unit?.id }
        val now = System.currentTimeMillis()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (reports.isEmpty()) {
            val hours = told(context, staleAge(settings.staleHours()))
            val empty =
                if (cell.unit == null) {
                    context.getString(R.string.inbox_no_sector_empty, hours)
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
            text.fill(row, report, now, orbat)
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

    private companion object {
        const val COLUMNS = 4
        const val ICON_DP = 32
        const val WIDTH_DP = 400
    }
}
