package fi.opendefence.atak.main.core.symbol

import java.util.Locale

/**
 * The friendly land-unit types an admin starts over with or adds from More…: the [COMMON] tiles first, then the rest a
 * search finds. Each has its APP-6D entity from ATAK's 2525D table, a tile label, and the English and Finnish words a
 * search matches.
 */
enum class UnitType(
    internal val entity: String,
    val label: String,
    words: String,
) {
    INFANTRY("121100", "Infantry", "infantry jalkaväki jääkäri jv"),
    RECONNAISSANCE("121300", "Recon", "reconnaissance recon scout cavalry tiedustelu"),
    ANTI_ARMOUR("120400", "Anti-armour", "anti-armour anti-armor anti-tank antitank at panssarintorjunta pst"),
    ENGINEER("140700", "Engineer", "engineer sapper pioneeri"),
    SIGNAL("111000", "Signal", "signal signals communications viesti"),
    HEADQUARTERS("110000", "HQ", "hq headquarters command control c2 esikunta komento"), // APP-6D command and control
    MORTAR("130800", "Mortar", "mortar kranaatinheitin krh"),
    MEDICAL("161300", "Medical", "medical medic lääkintä"),
    MAINTENANCE("161100", "Maintenance", "maintenance repair mechanic korjaus kunnossapito"),
    SUPPLY("161700", "Supply", "supply huolto täydennys"), // multiple classes of supply
    MECHANISED_INFANTRY("121102", "Mech. infantry", "mechanised mechanized mech infantry ifv mekanisoitu panssarijääkäri"),
    AIR_DEFENCE("130100", "Air defence", "air defence defense ilmatorjunta it"),
    FIRE_OBSERVER("130400", "Fire observer", "fire observer forward fo artillery tulenjohto tj"),
    FIELD_ARTILLERY("130300", "Artillery", "field artillery tykistö kenttätykistö"),
    ARMOUR("120500", "Armour", "armour armor armoured tank panssari panssarivaunu"),
    MOTORISED_INFANTRY("121104", "Motorised infantry", "motorised motorized infantry moottoroitu"),
    SNIPER("121500", "Sniper", "sniper tarkka-ampuja"),
    DRONES("121900", "Drones", "unmanned aerial uas uav drone drones lennokki"),
    SUSTAINMENT("160600", "Sustainment", "sustainment combat service support css logistics huolto"),
    QUARTERMASTER("162900", "Quartermaster", "quartermaster huoltopalvelu"),
    RATIONS("161800", "Rations", "rations food catering class muonitus"), // NATO supply class I
    AMMUNITION("160400", "Ammunition", "ammunition ammo ampumatarvike"),
    TRANSPORT("163600", "Transport", "transportation transport kuljetus"),
    SURVEY("130900", "Survey", "survey mittaus tasoryhmä"),
    MILITARY_POLICE("141200", "Military police", "military police mp sotilaspoliisi"),
    SECURITY("141700", "Security", "security guard vartio"),
    CBRN("140100", "CBRN defence", "cbrn chemical biological radiological nuclear nbc suojelu"),
    EOD("140800", "EOD", "explosive ordnance disposal eod raivaaja"),
    ELECTRONIC_WARFARE("150500", "Electronic warfare", "electronic warfare ew elso"),
    ;

    private val keys: List<String> = searchWords(words)

    /** This type as a friendly land unit of [echelon]. */
    fun symbol(echelon: Echelon): MilSymbol = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon)

    companion object {
        /** The tiles shown before any typing, so gloves need no keyboard: the first twelve. */
        val COMMON: List<UnitType> = entries.take(12)

        private const val MIN_QUERY = 2
        private const val MAX_QUERY = 40

        /**
         * The types where every word of [query] begins one of their words, in catalogue order, so common ones come
         * first. A query of under two letters or over forty characters finds none. ä and å match a, and ö matches o.
         */
        fun search(query: String): List<UnitType> {
            if (query.length > MAX_QUERY) return emptyList()
            val parts = searchWords(query)
            if (parts.sumOf { it.length } < MIN_QUERY) return emptyList()
            return entries.filter { type -> parts.all { part -> type.keys.any { it.startsWith(part) } } }
        }
    }
}

// Lower case, ä and å as a, ö as o, split at anything but a letter, a digit or a hyphen.
private fun searchWords(text: String): List<String> =
    buildString {
        for (c in text.lowercase(Locale.ROOT)) {
            append(
                when {
                    c == 'ä' || c == 'å' -> 'a'
                    c == 'ö' -> 'o'
                    c.isLetterOrDigit() || c == '-' -> c
                    else -> ' '
                },
            )
        }
    }.split(' ').filter { it.isNotEmpty() }
