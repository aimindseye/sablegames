package org.sableos.games

/**
 * Grid Runner: Overdrive's tuning, from docs/grid-runner/data/grid_runner_config.json (see
 * [GridRunnerData], written by tools/gridrunner/gen_data.py). Colours are ARGB ints, so the run needs no Android.
 */
internal data class GrReactor(
    val maxEnergy: Float,
    val regenPerSec: Float,
    val thrustDrainPerSec: Float,
    val shieldHitCost: Float,
    val jammerCost: Float,
)

/** One of the four cars; the run swaps to the next one at each stage gate. */
internal data class GrVehicle(
    val id: String,
    val name: String,
    val perk: String,
    val springStiffness: Float,
    /** In the data but not used by the rules yet: near misses use a fixed band (see [GrRun]). */
    val nearMissWidth: Float,
    val shieldCostMult: Float,
    val droneRefundEnergy: Float,
    val jammerPhaseSec: Float,
    val jammerCostMult: Float,
    val thrustDrainMult: Float,
    val thrustBountyMult: Int,
)

/** What a gate does when the car passes under it. */
internal enum class GrGateKind {
    /** Left lanes refill 50 energy, right lanes double credits for 12 seconds. */
    SplitEnergyBounty,

    /** Left lanes fill the reactor and switch to Shield, right lanes double credits. */
    SplitShieldBounty,

    /** Left lanes refill 50 energy, right lanes clear every police car and drone. */
    SplitEnergyEmp,

    /** One lit lane pays the bonus. */
    PrecisionBonus,

    /** One lit lane pays the bonus and stuns the pursuers. */
    PrecisionStun,

    /** Next stage: a new car, a full reactor and a bonus. */
    StageSwap,
    ;

    val split get() = this == SplitEnergyBounty || this == SplitShieldBounty || this == SplitEnergyEmp
    val precision get() = this == PrecisionBonus || this == PrecisionStun
}

/** The roadside scenery behind each gate. */
internal enum class GrScenery {
    METRO_TOWERS,
    SYNTH_VILLAS,
    OUTER_HOOD,
    CARGO_DOCKS,
    PLASMA_FOUNDRY,
    MAGLEV_YARDS,
    FINANCIAL_PLAZA,
    HOLO_DISTRICT,
    CITADEL_APPROACH,
    ORBITAL_SKYWAY,
    DATA_TUNNEL,
    HYPER_CORE,
}

internal data class GrGate(
    val atKm: Float,
    val kind: GrGateKind,
    val leftLabel: String,
    val rightLabel: String,
    val bonusCredits: Int,
    val nextScenery: GrScenery,
    val nextSceneryLabel: String,
)

internal data class GrStage(
    val index: Int,
    val name: String,
    val vehicleId: String,
    val startKm: Float,
    val railColor: Int,
    val skyColor: Int,
    val baseSpeedKmh: Float,
    val spawnIntervalMs: Long,
    val maxCarsPerWave: Int,
    val policeChance: Float,
    val droneChance: Float,
    val scenery: GrScenery,
    val sceneryLabel: String,
    val gates: List<GrGate>,
)

/** Stage 4 has no fixed gates: a split gate and a bonus gate take turns every [gateEveryKm]. */
internal data class GrEndless(
    val firstGateKm: Float,
    val gateEveryKm: Float,
    val speedKmhPerKm: Float,
    val splitLeftLabel: String,
    val splitRightLabel: String,
    val bonusCredits: Int,
    val sceneries: List<Pair<GrScenery, String>>,
)

/** A colour for the player's car, chosen in the garage. */
internal data class GrPaint(
    val name: String,
    val swatch: Int,
    val glow: Int,
)

/** Where the reactor's power goes: J, K and L. */
internal enum class GrMode { Thrust, Shield, Jammer }

internal enum class GrPhase { Riding, Crashed }

internal enum class GrTrafficType { Sedan, Truck, Van }

/** Things that happened this frame, for the vibration to answer. */
internal enum class GrEvent { Lane, Mode, Jammer, NearMiss, Gate, Shield, Crash }

internal class GrCar(
    var lane: Int,
    var targetLane: Int,
    var lanePos: Float,
    var y: Float,
    val speedFactor: Float,
    val type: GrTrafficType,
    var blinkTimer: Float = 0f,
    var willShiftTo: Int = -1,
    var nearMissAwarded: Boolean = false,
)

internal class GrCop(
    var lanePos: Float,
    var targetLane: Int,
    var y: Float,
    var blockTimer: Float = 1.6f,
    var telegraphTimer: Float = 0f,
    var ramTimer: Float = 2.5f,
    var ramTelegraphTimer: Float = 0f,
    var ramming: Boolean = false,
    var stunnedTimer: Float = 0f,
    var sirenPhase: Float = 0f,
)

internal class GrDrone(
    var lanePos: Float,
    var y: Float,
    var chargeTimer: Float = 2.2f,
    var lunging: Boolean = false,
    var stunnedTimer: Float = 0f,
)

internal class GrLiveGate(
    val gate: GrGate,
    val bonusLane: Int,
    var y: Float = 0.06f,
    var resolved: Boolean = false,
)

internal class GrSpark(
    var lanePos: Float,
    var y: Float,
    val vLane: Float,
    val vy: Float,
    var life: Float,
    val color: Int,
)

internal class GrPopup(
    val text: String,
    val lanePos: Float,
    var y: Float,
    var life: Float,
    val color: Int,
)

/** What the player has earned, kept between runs: credits banked, the farthest run and the chosen paint. */
internal data class GrProgress(
    val wallet: Int = 0,
    val bestKm: Float = 0f,
    val paint: Int = 0,
) {
    fun bank(
        credits: Int,
        km: Float,
    ) = copy(wallet = wallet + credits, bestKm = maxOf(bestKm, km))
}
