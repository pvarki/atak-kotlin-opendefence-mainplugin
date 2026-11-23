package fi.opendefence.atak.main.marker

import fi.opendefence.atak.main.core.symbol.ATAK_TABLE_VERSION
import fi.opendefence.atak.main.core.symbol.toAtakForm

/**
 * The code [code] as ATAK resolves it ([ATAK_TABLE_VERSION]): what goes to ATAK's symbol providers and onto a
 * map item's `milsym`. Whatever ODMain keeps or sends on stays as `:core` has it, version 10.
 */
internal fun forAtak(code: String): String = toAtakForm(code, ATAK_TABLE_VERSION)
