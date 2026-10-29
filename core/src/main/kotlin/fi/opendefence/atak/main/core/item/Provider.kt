package fi.opendefence.atak.main.core.item

private const val MAX_PROVIDER = 48
private val PROVIDER = Regex("[a-z][a-z0-9_]*(\\.[a-z0-9_]+){2,}")

/** Whether [text] is a provider id: a dotted lowercase name of at least three parts, up to 48 characters. */
fun isProvider(text: String): Boolean = text.length <= MAX_PROVIDER && PROVIDER.matches(text)
