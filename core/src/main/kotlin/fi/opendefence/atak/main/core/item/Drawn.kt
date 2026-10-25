package fi.opendefence.atak.main.core.item

/**
 * What ATAK draws of a point mark beyond its code, as a fingerprint the detail handler keeps under [MetaKeys.DRAWN].
 * ATAK redraws a point symbol only when its code or its `modifierVersion` changes, not when an update changes only its
 * fields (count, equipment type, direction), so the handler bumps that version when the fingerprint changes, and only
 * then: a re-send of an unchanged mark redraws nothing.
 */
object Drawn {
    /**
     * The fingerprint of a copy's [observation], as `OdmainDetail.encode` gives it, and of the `<unitmodifier>` fields
     * of its `__milicon`, [modifiers], each code and text as the copy has them, in order: all of them, so a field a
     * plain TAK client set counts too. An absent text and an empty one differ: ATAK keeps a field it is not sent, and
     * clears an empty one. A 32-bit hash: a change it misses, one in four billion, only skips a redraw.
     */
    fun of(
        observation: Map<String, String>,
        modifiers: List<Pair<String?, String?>>,
    ): String {
        val text = StringBuilder()
        observation.forEach { (key, value) ->
            field(text, key)
            field(text, value)
        }
        text.append(BETWEEN)
        modifiers.forEach { (code, value) ->
            field(text, code)
            field(text, value)
        }
        return text.toString().hashCode().toString()
    }

    // [value] after its length, so no two lists of fields read alike; none as a lone mark.
    private fun field(
        text: StringBuilder,
        value: String?,
    ) {
        if (value == null) text.append(NONE) else text.append(value.length).append(':').append(value)
    }

    private const val BETWEEN = '|'
    private const val NONE = '-'
}
