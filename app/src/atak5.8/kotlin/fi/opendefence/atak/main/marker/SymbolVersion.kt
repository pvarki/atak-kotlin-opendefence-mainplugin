package fi.opendefence.atak.main.marker

/**
 * The version digits ODMain hands ATAK 5.8: 2525D's 11, the one every line hands. ATAK 5.6.0.24 and later resolve only
 * 11, so one wire form draws on every line. 5.8 draws 11 through its 2525D provider, whose art matches APP-6D's for
 * every symbol ODMain has built in. Switch back to APP-6D's 10 when TAK ships an APP-6D provider on 5.6.
 */
internal const val SYMBOL_VERSION = 11
