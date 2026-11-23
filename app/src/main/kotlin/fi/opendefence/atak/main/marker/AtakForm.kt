package fi.opendefence.atak.main.marker

import fi.opendefence.atak.main.core.symbol.toAtakForm

/**
 * The code [code] as this line's ATAK resolves it ([SYMBOL_VERSION]): what goes to ATAK's symbol providers and onto a
 * map item's `milsym`. Whatever ODMain keeps or sends on stays as `:core` has it, version 10.
 */
internal fun forAtak(code: String): String = toAtakForm(code, SYMBOL_VERSION)
