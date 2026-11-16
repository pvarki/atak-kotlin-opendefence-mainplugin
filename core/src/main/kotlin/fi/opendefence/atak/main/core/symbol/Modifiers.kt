package fi.opendefence.atak.main.core.symbol

import fi.opendefence.atak.main.core.symbol.SectorModifier.AID_ORGANISATION
import fi.opendefence.atak.main.core.symbol.SectorModifier.AIRBORNE
import fi.opendefence.atak.main.core.symbol.SectorModifier.ARMOURED
import fi.opendefence.atak.main.core.symbol.SectorModifier.ARMOURED_VEHICLE
import fi.opendefence.atak.main.core.symbol.SectorModifier.ATTACK
import fi.opendefence.atak.main.core.symbol.SectorModifier.DOG
import fi.opendefence.atak.main.core.symbol.SectorModifier.LEADER
import fi.opendefence.atak.main.core.symbol.SectorModifier.REFUGEES
import fi.opendefence.atak.main.core.symbol.SectorModifier.RIOT_CONTROL
import fi.opendefence.atak.main.core.symbol.SectorModifier.SKI
import fi.opendefence.atak.main.core.symbol.SectorModifier.SNIPER
import fi.opendefence.atak.main.core.symbol.SectorModifier.TRACKED
import fi.opendefence.atak.main.core.symbol.SectorModifier.TRACKED_VEHICLE
import fi.opendefence.atak.main.core.symbol.SectorModifier.WHEELED
import fi.opendefence.atak.main.core.symbol.SectorModifier.WHEELED_VEHICLE

/** What the Modifiers sheet sets on a symbol: an HQ, task force or dummy indicator, or a sector modifier. */
sealed interface Modifier

/** Where a sector modifier goes in the code: sector 1 is digits 17 and 18, sector 2 digits 19 and 20. */
enum class Sector(
    internal val start: Int,
) {
    ONE(16),
    TWO(18),
}

/**
 * The sector modifiers ODMain draws, and nothing else: each is one set's code in one sector, checked against ATAK 5.6's
 * own tables (`smd.txt`, and 5.8's for the air ones), so a land unit's sector 1 `14` (crowd and riot control) and a civilian's (an aid organisation)
 * are two entries.
 */
enum class SectorModifier(
    internal val set: SymbolSet,
    val sector: Sector,
    internal val code: String,
) : Modifier {
    ARMOURED(SymbolSet.LAND_UNIT, Sector.ONE, "58"),
    SNIPER(SymbolSet.LAND_UNIT, Sector.ONE, "61"),
    RIOT_CONTROL(SymbolSet.LAND_UNIT, Sector.ONE, "14"),
    DOG(SymbolSet.LAND_UNIT, Sector.ONE, "20"),
    AIRBORNE(SymbolSet.LAND_UNIT, Sector.TWO, "01"),
    SKI(SymbolSet.LAND_UNIT, Sector.TWO, "42"),
    WHEELED(SymbolSet.LAND_UNIT, Sector.TWO, "51"),
    TRACKED(SymbolSet.LAND_UNIT, Sector.TWO, "77"),
    REFUGEES(SymbolSet.LAND_CIVILIAN, Sector.ONE, "09"),
    AID_ORGANISATION(SymbolSet.LAND_CIVILIAN, Sector.ONE, "14"),
    LEADER(SymbolSet.LAND_CIVILIAN, Sector.TWO, "01"),
    ARMOURED_VEHICLE(SymbolSet.LAND_EQUIPMENT, Sector.ONE, "16"),
    TRACKED_VEHICLE(SymbolSet.LAND_EQUIPMENT, Sector.TWO, "05"),
    WHEELED_VEHICLE(SymbolSet.LAND_EQUIPMENT, Sector.TWO, "08"),
    ATTACK(SymbolSet.AIR, Sector.ONE, "01"),
    BOMBER(SymbolSet.AIR, Sector.ONE, "02"),
    CARGO(SymbolSet.AIR, Sector.ONE, "03"),
    JAMMER(SymbolSet.AIR, Sector.ONE, "16"),
    RECONNAISSANCE(SymbolSet.AIR, Sector.ONE, "18"),
    COMMUNICATIONS(SymbolSet.AIR, Sector.ONE, "23"),
    CLOSE_RANGE(SymbolSet.AIR, Sector.TWO, "07"),
    SHORT_RANGE(SymbolSet.AIR, Sector.TWO, "08"),
    MEDIUM_RANGE(SymbolSet.AIR, Sector.TWO, "09"),
    LONG_RANGE(SymbolSet.AIR, Sector.TWO, "10"),
}

private val HQ = HqTfDummy.HEADQUARTERS
private val TF = HqTfDummy.TASK_FORCE
private val DUMMY = HqTfDummy.FEINT_DUMMY

// What an aircraft, a drone above all, is seen to carry or do (sector 1), and how far it reaches (sector 2): a camera is
// reconnaissance, a strike or FPV drone attack, one that drops bombs a bomber, a jammer electronic combat, a relay
// communications.
private val AIR_TASKS: List<Modifier> =
    listOf(
        SectorModifier.RECONNAISSANCE,
        ATTACK,
        SectorModifier.BOMBER,
        SectorModifier.JAMMER,
        SectorModifier.COMMUNICATIONS,
        SectorModifier.CARGO,
        SectorModifier.CLOSE_RANGE,
        SectorModifier.SHORT_RANGE,
        SectorModifier.MEDIUM_RANGE,
        SectorModifier.LONG_RANGE,
    )

// What fits each identity's symbols of each set. Unknown gets only what an observer sees, never an HQ, task force or
// dummy, which are judgements.
private val OFFERS: Map<Pair<Identity, SymbolSet>, List<Modifier>> =
    mapOf(
        (Identity.HOSTILE to SymbolSet.LAND_UNIT) to listOf(HQ, TF, DUMMY, ARMOURED, WHEELED, TRACKED, AIRBORNE, SNIPER),
        (Identity.HOSTILE to SymbolSet.LAND_EQUIPMENT) to listOf(DUMMY, ARMOURED_VEHICLE, WHEELED_VEHICLE, TRACKED_VEHICLE),
        (Identity.HOSTILE to SymbolSet.AIR) to listOf(DUMMY) + AIR_TASKS,
        (Identity.UNKNOWN to SymbolSet.LAND_UNIT) to listOf(ARMOURED, WHEELED, TRACKED, SKI),
        (Identity.UNKNOWN to SymbolSet.LAND_EQUIPMENT) to listOf(ARMOURED_VEHICLE, WHEELED_VEHICLE, TRACKED_VEHICLE),
        (Identity.UNKNOWN to SymbolSet.AIR) to AIR_TASKS,
        (Identity.NEUTRAL to SymbolSet.LAND_CIVILIAN) to listOf(REFUGEES, AID_ORGANISATION, LEADER),
        // Other neutral land units than rescuers: e.g. a local army in a crisis management mission.
        (Identity.NEUTRAL to SymbolSet.LAND_UNIT) to listOf(HQ, ARMOURED, WHEELED, TRACKED),
        (Identity.FRIEND to SymbolSet.LAND_UNIT) to listOf(HQ, TF, DUMMY),
    )

// Neutral law enforcement and rescue, set 10: law enforcement 200000 to 201300 (none has a subtype), fire fighting,
// search and rescue, and emergency operation.
private val RESCUE = 200000..201300
private val RESCUE_OTHER = setOf("141000", "141800", "190000")
private val RESCUE_OFFERS: List<Modifier> = listOf(RIOT_CONTROL, DOG)

/** What the Modifiers sheet offers for [identity] on a symbol of [set] and [entity], in the sheet's order. */
internal fun offers(
    identity: Identity,
    set: SymbolSet,
    entity: String,
): List<Modifier> {
    val rescue = identity == Identity.NEUTRAL && set == SymbolSet.LAND_UNIT && (entity.toInt() in RESCUE || entity in RESCUE_OTHER)
    return if (rescue) RESCUE_OFFERS else OFFERS[identity to set].orEmpty()
}
