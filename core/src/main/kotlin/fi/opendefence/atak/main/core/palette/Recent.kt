package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.parseSidc

/** A type this device placed, size and all, and the ORBAT unit it was, by id, if it was one. */
data class Recent(
    val entry: PaletteEntry,
    val unit: String? = null,
)

/**
 * Reads this device's recents, newest first, one `<APP-6D code>|<label>` or `<APP-6D code>|<label>|<unit id>` per line
 * as [formatRecents] writes them, keeping only [identity]'s. Malformed lines are skipped.
 */
fun parseRecents(
    text: String?,
    identity: Identity,
): List<Recent> =
    ConfigText.lines(text).mapNotNull { line ->
        val fields = ConfigText.columns(line, 3) ?: ConfigText.columns(line, 2) ?: return@mapNotNull null
        val symbol = parseSidc(fields[0])?.takeIf { it.identity == identity } ?: return@mapNotNull null
        val unit = fields.getOrNull(2)
        if (!ConfigText.isLabel(fields[1]) || (unit != null && !ConfigText.isId(unit))) return@mapNotNull null
        Recent(PaletteEntry(symbol, fields[1]), unit)
    }

/**
 * [recents] once [recent] is placed: it first, present and its label cut to a label's length, then the others of
 * another type, newest first; at most [max].
 */
fun withUse(
    recents: List<Recent>,
    recent: Recent,
    max: Int,
): List<Recent> {
    val entry = recent.entry
    val used =
        recent.copy(
            entry = entry.copy(symbol = entry.symbol.copy(status = Status.PRESENT), label = entry.label.take(ConfigText.MAX_LABEL)),
        )
    return (listOf(used) + recents.filter { it.entry.symbol.type != entry.symbol.type }).take(max)
}

/** As text, which [parseRecents] reads back to the same recents. */
fun formatRecents(recents: List<Recent>): String =
    recents.joinToString("\n") { listOfNotNull(it.entry.symbol.sidc, it.entry.label, it.unit).joinToString("|") }
