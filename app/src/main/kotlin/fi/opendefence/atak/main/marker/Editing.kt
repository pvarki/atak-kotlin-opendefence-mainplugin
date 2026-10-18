package fi.opendefence.atak.main.marker

import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.core.item.MarkFill
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status

/**
 * Edit of a mark of mine: the marker popup opens on it, filled from the item ([fill]), with Save in place of Place.
 * A point keeps its uid and placing DTG, and moves only on Save; a line, an area or a route changes its name,
 * description and state, its shape staying with ATAK's own editor.
 */
internal class Editing(
    val uid: String,
    val fill: MarkFill,
    val identity: Identity,
    /** A point's spot now; null for a line, an area or a route. */
    val at: GeoPoint?,
    /** What the popup's title says: EDIT · NOT SENT, or where the mark is. */
    val header: String,
    /** Where Save sends the change, under the buttons; null when it stays here. */
    val caption: String?,
    /** The feed that no longer takes my changes, read now; null while I may change the mark. */
    val locked: () -> String?,
    /** Saves a point as [Mark] at [GeoPoint]. */
    val save: (Mark, GeoPoint) -> Unit,
    /** Saves a line, an area or a route: its name (null keeps it), its remarks (its DTG, then its description) and state. */
    val saveShape: (String?, String, Status) -> Unit,
) {
    val shape: Boolean get() = at == null
}
