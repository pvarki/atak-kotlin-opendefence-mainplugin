package fi.opendefence.atak.main.core.item

// Grid zone 1 to 60 and its band, the 100 km square's column and row, then easting and northing, 0 to 5 digits each.
private val MGRS = Regex("(0?[1-9]|[1-5][0-9]|60)[C-HJ-NP-X]([A-HJ-NP-Z])[A-HJ-NP-V](\\d\\d){0,5}")

// The square columns a zone has, by (zone - 1) % 3. ATAK reads any other letter as a square up to 1,200 km away.
private val COLUMNS = listOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")

/**
 * A typed MGRS reference, e.g. `35vlg 12345 67890`, upper case and without spaces, or null if it is not one. ATAK's
 * converter takes a short or malformed one without complaint, or throws, so nothing else reaches it. Invisible format
 * marks go with the spaces, so one copied from ATAK, which puts direction marks between the parts, reads too.
 */
fun parseMgrs(text: String): String? {
    val mgrs = text.uppercase().filterNot { it.isWhitespace() || it.category == CharCategory.FORMAT }
    val match = MGRS.matchEntire(mgrs) ?: return null
    val zone = match.groupValues[1].toInt()
    return mgrs.takeIf { match.groupValues[2] in COLUMNS[(zone - 1) % COLUMNS.size] }
}
