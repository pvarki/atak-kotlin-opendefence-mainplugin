package fi.opendefence.atak.main.core.symbol

/**
 * What the Equipment button offers. [type] is the APP-6D type text, e.g. `T-72` (field V, or H on a land unit); an
 * option with a [set] and [entity] also changes the symbol itself, e.g. an unknown contact turns out to be an SUV.
 */
enum class Equipment(
    val type: String?,
    internal val set: SymbolSet? = null,
    internal val entity: String? = null,
) {
    GENERAL(null, SymbolSet.LAND_UNIT, "000000"),
    PERSON(null, SymbolSet.LAND_CIVILIAN, "110300"),
    CAR_SEDAN(null, SymbolSet.LAND_EQUIPMENT, "160103"),
    CAR_ESTATE("Estate", SymbolSet.LAND_EQUIPMENT, "160100"),
    CAR_SMALL(null, SymbolSet.LAND_EQUIPMENT, "160101"),
    CAR_SUV(null, SymbolSet.LAND_EQUIPMENT, "160401"),
    CAR_MILITARY(null, SymbolSet.LAND_EQUIPMENT, "140100"),
    TRUCK(null, SymbolSet.LAND_EQUIPMENT, "140800"),
    AMBULANCE(null, SymbolSet.LAND_EQUIPMENT, "230100"),
    FIRE_ENGINE(null, SymbolSet.LAND_EQUIPMENT, "230200"),
    POLICE_CAR(null, SymbolSet.LAND_EQUIPMENT, "170700"),
    VAN_BUS(null, SymbolSet.LAND_EQUIPMENT, "160300"),
    T72("T-72"),
    T80("T-80"),
    T90("T-90"),
    BTR("BTR"),
    BMP1("BMP-1"),
    BMP2("BMP-2"),
    BMP3("BMP-3"),
    MORTAR_82("82 mm"),
    MORTAR_120("120 mm"),
    D30("D-30"),
    S2S1("2S1"),
    S2S3("2S3"),
    S2S19("2S19"),
    MULTIROTOR("Multirotor"),
    FIXED_WING_ELECTRIC("Fixed wing, electric"),
    FIXED_WING_COMBUSTION("Fixed wing, combustion"),
    UA_MULTIROTOR("Multirotor", SymbolSet.AIR, "110400"),
    UA_VTOL_WING("VTOL wing", SymbolSet.AIR, "110400"),
    UA_WING_ELECTRIC("Electric", SymbolSet.AIR, "110300"),
    UA_WING_COMBUSTION("Combustion", SymbolSet.AIR, "110300"),
    ;

    /** [symbol] with this equipment: the symbol changes only for an option that names one. */
    fun applyTo(symbol: MilSymbol): MilSymbol = if (set == null || entity == null) symbol else symbol.withEntity(set, entity)

    companion object {
        // A drone unit's drones by what can be seen and heard of them, not their model: the airframe, and a fixed wing's engine.
        private val DRONES = listOf(MULTIROTOR, FIXED_WING_ELECTRIC, FIXED_WING_COMBUSTION)

        // A drone itself: the airframe is the symbol, APP-6D's vertical-takeoff UAV for a multirotor or a VTOL wing and its
        // UAV for a wing that needs a runway or a launcher, which every TAK client draws; the engine is its type text.
        private val AIR_DRONES = listOf(UA_MULTIROTOR, UA_VTOL_WING, UA_WING_ELECTRIC, UA_WING_COMBUSTION)
        private val GENERAL_LIST = listOf(GENERAL, PERSON, CAR_SEDAN, CAR_ESTATE, CAR_SMALL, CAR_SUV, CAR_MILITARY, TRUCK)

        // Each list, keyed by the unit and equipment symbols it belongs to. Picking an option that changes the symbol
        // keeps its list.
        private val LISTS: Map<String, List<Equipment>> =
            lists(
                listOf("10000000") to GENERAL_LIST,
                listOf("10120500", "15120200", "15120201", "15120202", "15120203") to listOf(T72, T80, T90),
                listOf("10121102", "10121105", "15120103") to listOf(BTR, BMP1, BMP2, BMP3),
                listOf("10130800", "15111400", "15111401", "15111402", "15111403") to listOf(MORTAR_82, MORTAR_120),
                listOf("10130300") to listOf(D30, S2S1, S2S3, S2S19),
                listOf("01110300", "01110400") to AIR_DRONES,
                listOf("10121900") to DRONES,
            )

        // A neutral's own list, before the others: rescuers' and the police's vehicles.
        private val NEUTRAL_LISTS: Map<String, List<Equipment>> =
            lists(listOf("10000000") to GENERAL_LIST + listOf(AMBULANCE, FIRE_ENGINE, POLICE_CAR, VAN_BUS))

        private fun lists(vararg lists: Pair<List<String>, List<Equipment>>): Map<String, List<Equipment>> =
            lists
                .flatMap { (keys, options) ->
                    (keys + options.mapNotNull { o -> o.set?.let { it.sidc + o.entity } }).map { it to options }
                }.toMap()

        /** The equipment that fits [symbol] in its identity; empty when none does. */
        fun forSymbol(symbol: MilSymbol): List<Equipment> {
            val key = symbol.set.sidc + symbol.entity
            val neutral = NEUTRAL_LISTS[key].takeIf { symbol.identity == Identity.NEUTRAL }
            return neutral ?: LISTS[key].orEmpty()
        }
    }
}
