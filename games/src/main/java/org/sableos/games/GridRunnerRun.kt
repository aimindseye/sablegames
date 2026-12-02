package org.sableos.games

import kotlin.math.abs
import kotlin.random.Random

/** Popup and spark colours (ARGB). */
internal object GrInk {
    const val CYAN = 0xFF00E5FF.toInt()
    const val TEAL = 0xFF00F5D4.toInt()
    const val GOLD = 0xFFFFB703.toInt()
    const val RED = 0xFFFF1E42.toInt()
    const val PINK = 0xFFFF2A55.toInt()
    const val BLUE = 0xFF00A8FF.toInt()
    const val VIOLET = 0xFFC77DFF.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
}

/**
 * One run of Grid Runner: Overdrive, a top-down four-lane highway racer. The car holds a lane, the road scrolls
 * at the stage's speed, and gates along the way give energy, credits or the next car. Traffic, police cruisers
 * and drones come at you; the reactor powers Thrust (J), Shield (K) or a Jammer pulse (L).
 *
 * Positions are fractions of the square board: lanes 0-3 across, and y from 0 (the horizon) to 1 (the bottom),
 * with the player's car at [carY]. No Android here, so the rules are tested on the JVM ([seed] fixes the traffic).
 */
internal class GrRun(
    seed: Long,
    private val data: GridRunnerData = GridRunnerData,
) {
    private val rng = Random(seed)
    private val reactor get() = data.reactor

    var phase = GrPhase.Riding
        private set

    // The player's car.
    var targetLane = 1
        private set
    var lanePos = 1f
        private set
    private var laneVel = 0f
    var tiltDeg = 0f
        private set
    val carY = CAR_Y

    /** -1 brake, 0 cruise, 1 surge: W and S while held. */
    var throttle = 0f
    var mode = GrMode.Shield
        private set
    var energy = reactor.maxEnergy
        private set

    var speedKmh = data.stages.first().baseSpeedKmh
        private set
    var km = 0f
        internal set // Tests start a run just short of a gate.
    var credits = 0
        private set
    var roadScroll = 0f
        private set
    var sceneryScroll = 0f
        private set
    var elapsed = 0f
        private set

    var stage = data.stages.first()
        private set
    val vehicle: GrVehicle get() = data.vehicles.firstOrNull { it.id == stage.vehicleId } ?: data.vehicles.first()
    var scenery = stage.scenery
        private set
    var sceneryLabel = stage.sceneryLabel
        private set

    var boostTimer = 0f
        private set
    var ghostTimer = 0f
        private set
    var bannerTitle = ""
        private set
    var bannerSubtitle = ""
        private set
    var bannerTimer = 0f
        private set
    var flash = 0f
        private set
    var shake = 0f
        private set
    var jammerRadius = 0f
        private set
    var jammerActive = false
        private set
    private var hitStop = 0f
    private var gateQuiet = 0f

    val traffic = ArrayList<GrCar>()
    val police = ArrayList<GrCop>()
    val drones = ArrayList<GrDrone>()
    val sparks = ArrayList<GrSpark>()
    val popups = ArrayList<GrPopup>()
    var gate: GrLiveGate? = null
        private set

    /** Filled each step; the screen plays them and clears the list. */
    val events = ArrayList<GrEvent>()

    private val triggeredGates = mutableSetOf<Float>()
    private var nextEndlessKm = data.endless.firstGateKm
    private var endlessIndex = 0
    private var spawnMs = 0f
    private var policeCooldown = POLICE_FIRST_SEC
    private var droneCooldown = DRONE_FIRST_SEC

    init {
        banner("STAGE 1: ${stage.name}", "${vehicle.name}  •  ${vehicle.perk.removePrefix("PERK: ")}", 2.4f)
    }

    /** A, D, Q, E, the trackpad or a tap: move one lane, held inside the four. */
    fun steer(dir: Int) {
        if (phase != GrPhase.Riding) return
        val next = (targetLane + dir).coerceIn(0, LANES - 1)
        if (next != targetLane) {
            targetLane = next
            events += GrEvent.Lane
        }
    }

    /** J or K: route the reactor to Thrust or Shield. */
    fun setMode(m: GrMode) {
        if (phase != GrPhase.Riding || mode == m) return
        mode = m
        events += GrEvent.Mode
    }

    /**
     * L: spend energy on a pulse that stuns every police car and drone on the road, for a bounty. The reactor stays
     * in Jammer mode (no Shield) until J or K, as in the original game.
     */
    fun jammer() {
        if (phase != GrPhase.Riding) return
        val cost = reactor.jammerCost * vehicle.jammerCostMult
        mode = GrMode.Jammer
        if (energy < cost) {
            events += GrEvent.Mode
            return
        }
        energy -= cost
        jammerActive = true
        jammerRadius = 0.05f
        if (vehicle.jammerPhaseSec > 0f) ghostTimer = vehicle.jammerPhaseSec
        var bonus = 0
        for (cop in police) {
            if (cop.stunnedTimer <= 0f) {
                cop.stunnedTimer = 2.8f
                cop.ramming = false
                cop.ramTelegraphTimer = 0f
                bonus += JAM_COP
                sparks(cop.lanePos, cop.y, GrInk.VIOLET, 10)
            }
        }
        for (d in drones) {
            if (d.stunnedTimer <= 0f) {
                d.stunnedTimer = 2.6f
                d.lunging = false
                bonus += JAM_DRONE
                sparks(d.lanePos, d.y, GrInk.VIOLET, 10)
            }
        }
        if (bonus > 0) {
            credits += bonus
            popup("ESCAPED +$bonus", lanePos, carY - 0.13f, 1.4f, GrInk.VIOLET)
        }
        events += GrEvent.Jammer
    }

    /** Moves the world on by [dt] seconds (capped by the caller). */
    fun step(dt: Float) {
        elapsed += dt
        shake = if (shake > 0.2f) shake * 0.85f else 0f
        if (flash > 0.01f) flash = (flash - dt * 1.4f).coerceAtLeast(0f)
        if (bannerTimer > 0f) bannerTimer = (bannerTimer - dt).coerceAtLeast(0f)
        stepParticles(dt)
        if (phase != GrPhase.Riding) return
        if (hitStop > 0f) {
            hitStop -= dt
            return
        }
        if (boostTimer > 0f) boostTimer = (boostTimer - dt).coerceAtLeast(0f)
        if (ghostTimer > 0f) ghostTimer = (ghostTimer - dt).coerceAtLeast(0f)
        val v = vehicle
        stepSpring(v.springStiffness, dt)
        stepReactor(v, dt)
        stepSpeed(dt)
        if (jammerActive) {
            jammerRadius += dt * 1.85f
            if (jammerRadius > 0.72f) jammerActive = false
        }
        stepGates(dt)
        stepTraffic(v, dt)
    }

    /** A critically damped spring toward the target lane, so a lane change snaps without overshooting much. */
    private fun stepSpring(
        stiffness: Float,
        dt: Float,
    ) {
        val accel = (targetLane - lanePos) * stiffness - laneVel * SPRING_DAMPING
        laneVel += accel * dt
        lanePos += laneVel * dt
        tiltDeg = (laneVel * 2.4f).coerceIn(-MAX_TILT_DEG, MAX_TILT_DEG)
    }

    private fun stepReactor(
        v: GrVehicle,
        dt: Float,
    ) {
        if (mode == GrMode.Thrust && energy > 0f) {
            energy = (energy - reactor.thrustDrainPerSec * v.thrustDrainMult * dt).coerceAtLeast(0f)
            if (energy <= 0f) mode = GrMode.Shield
        } else {
            energy = (energy + reactor.regenPerSec * dt).coerceAtMost(reactor.maxEnergy)
        }
    }

    private fun stepSpeed(dt: Float) {
        val endless = if (stage.index == data.stages.last().index) (km - stage.startKm).coerceAtLeast(0f) * data.endless.speedKmhPerKm else 0f
        val thrust = if (mode == GrMode.Thrust) THRUST_SPEED else 1f
        val target = (stage.baseSpeedKmh + endless) * thrust * (1f + throttle * 0.22f)
        speedKmh += (target - speedKmh) * (dt * 4.5f)
        val scroll = speedKmh / 200f * 1.15f
        roadScroll = (roadScroll + scroll * dt) % 1f
        sceneryScroll = (sceneryScroll + scroll * 0.45f * dt) % 1f
        km += speedKmh / 3600f * dt
    }

    private fun stepParticles(dt: Float) {
        sparks.forEach {
            it.lanePos += it.vLane * dt
            it.y += it.vy * dt
            it.life -= dt
        }
        sparks.removeAll { it.life <= 0f }
        popups.forEach {
            it.y -= 0.11f * dt
            it.life -= dt
        }
        popups.removeAll { it.life <= 0f }
    }

    // --- Gates ---

    private fun stepGates(dt: Float) {
        if (gate == null) spawnDueGate()
        val g = gate ?: return
        g.y += speedKmh / 200f * 0.62f * dt
        if (!g.resolved && g.y >= carY - 0.02f) {
            g.resolved = true
            resolve(g)
        }
        if (g.y > 1.15f) gate = null
    }

    private fun spawnDueGate() {
        val current = data.stages.lastOrNull { km >= it.startKm } ?: data.stages.first()
        if (current.gates.isNotEmpty()) {
            val due = current.gates.firstOrNull { it.atKm !in triggeredGates && km >= it.atKm - GATE_LEAD_KM } ?: return
            triggeredGates += due.atKm
            spawnGate(due)
            return
        }
        if (km < nextEndlessKm - ENDLESS_LEAD_KM) return
        val e = data.endless
        val next = e.sceneries[(endlessIndex + 1) % e.sceneries.size]
        val split = endlessIndex % 2 == 0
        spawnGate(
            GrGate(
                atKm = nextEndlessKm,
                kind = if (split) GrGateKind.SplitEnergyBounty else GrGateKind.PrecisionBonus,
                leftLabel = if (split) e.splitLeftLabel else "+${e.bonusCredits} CR",
                rightLabel = if (split) e.splitRightLabel else "",
                bonusCredits = if (split) 0 else e.bonusCredits,
                nextScenery = next.first,
                nextSceneryLabel = next.second,
            ),
        )
        nextEndlessKm += e.gateEveryKm
        endlessIndex++
    }

    private fun spawnGate(g: GrGate) {
        gateQuiet = 2f
        gate = GrLiveGate(g, bonusLane = rng.nextInt(LANES))
    }

    /** The car is under the gate: [targetLane] decides which side it took. */
    private fun resolve(live: GrLiveGate) {
        val g = live.gate
        val left = targetLane <= 1
        val textY = carY - 0.12f
        events += GrEvent.Gate
        flash = 0.45f
        when (g.kind) {
            GrGateKind.SplitEnergyBounty, GrGateKind.SplitEnergyEmp -> {
                when {
                    left -> {
                        energy = (energy + 50f).coerceAtMost(reactor.maxEnergy)
                        popup("+50% ENERGY", lanePos, textY, 1.4f, GrInk.TEAL)
                    }

                    g.kind == GrGateKind.SplitEnergyEmp -> {
                        police.clear()
                        drones.clear()
                        popup("EMP SWEEP!", lanePos, textY, 1.4f, GrInk.VIOLET)
                    }

                    else -> {
                        boostTimer = BOOST_SEC
                        popup("${g.rightLabel} 12S!", lanePos, textY, 1.4f, GrInk.GOLD)
                    }
                }
            }

            GrGateKind.SplitShieldBounty -> {
                if (left) {
                    energy = reactor.maxEnergy
                    mode = GrMode.Shield
                    popup("FULL SHIELD!", lanePos, textY, 1.4f, GrInk.CYAN)
                } else {
                    boostTimer = BOOST_SEC
                    popup("2X CREDITS 12S!", lanePos, textY, 1.4f, GrInk.GOLD)
                }
            }

            GrGateKind.PrecisionBonus, GrGateKind.PrecisionStun -> {
                if (targetLane == live.bonusLane) {
                    credits += g.bonusCredits
                    popup("+${g.bonusCredits} CR", lanePos, textY, 1.5f, GrInk.GOLD)
                    if (g.kind == GrGateKind.PrecisionStun) {
                        police.forEach { it.stunnedTimer = 3f }
                        drones.forEach { it.stunnedTimer = 3f }
                    }
                } else {
                    popup("GATE PASSED", lanePos, carY - 0.10f, 1.1f, GrInk.WHITE)
                }
            }

            GrGateKind.StageSwap -> {
                credits += g.bonusCredits
                energy = reactor.maxEnergy
                data.stages.firstOrNull { it.index == stage.index + 1 }?.let { next ->
                    stage = next
                    val v = vehicle
                    banner("STAGE ${next.index}: ${next.name}", "${v.name}  •  ${v.perk.removePrefix("PERK: ")}", 3.2f)
                }
            }
        }
        scenery = g.nextScenery
        sceneryLabel = g.nextSceneryLabel
        if (g.kind != GrGateKind.StageSwap) banner("ENTERING ${g.nextSceneryLabel}", "STAGE ${stage.index}  •  ${stage.name}", 2f)
    }

    // --- Traffic and pursuers ---

    private fun stepTraffic(
        v: GrVehicle,
        dt: Float,
    ) {
        spawn(dt)
        val ghost = ghostTimer > 0f
        if (stepCars(v, dt, ghost)) return
        if (stepPolice(v, dt, ghost)) return
        stepDrones(v, dt, ghost)
    }

    private fun spawn(dt: Float) {
        val quiet = gateQuiet > 0f
        if (quiet) {
            gateQuiet -= dt
        } else {
            spawnMs += dt * 1000f
            if (spawnMs >= stage.spawnIntervalMs) {
                spawnMs = 0f
                spawnWave()
            }
        }
        if (quiet) return
        val late = stage.index >= 3
        if (km >= POLICE_FROM_KM && police.size < (if (late) 2 else 1)) {
            policeCooldown -= dt
            if (policeCooldown <= 0f) {
                policeCooldown = if (late) 5.5f else 8f
                if (rng.nextFloat() < stage.policeChance + 0.35f) {
                    val lane = (0 until LANES).filter { it != targetLane }.random(rng)
                    police += GrCop(lanePos = lane.toFloat(), targetLane = lane, y = 1.06f)
                }
            }
        }
        if (km >= DRONES_FROM_KM && stage.droneChance > 0f && drones.size < (if (late) 2 else 1)) {
            droneCooldown -= dt
            if (droneCooldown <= 0f) {
                droneCooldown = 5.5f
                if (rng.nextFloat() < stage.droneChance + 0.30f) drones += GrDrone(lanePos = targetLane.toFloat(), y = 1.08f)
            }
        }
    }

    private fun spawnWave() {
        val count = if (stage.maxCarsPerWave > 1 && rng.nextFloat() < 0.42f) 2 else 1
        for (lane in (0 until LANES).shuffled(rng).take(count)) {
            if (traffic.any { it.targetLane == lane && it.y < 0.25f }) continue
            val type =
                when {
                    stage.index >= 3 && rng.nextFloat() < 0.30f -> GrTrafficType.Van
                    stage.index >= 2 && rng.nextFloat() < 0.30f -> GrTrafficType.Truck
                    else -> GrTrafficType.Sedan
                }
            val shift =
                if (type == GrTrafficType.Van) {
                    listOf(lane - 1, lane + 1).filter { it in 0 until LANES }.randomOrNull(rng) ?: -1
                } else {
                    -1
                }
            val speed =
                when (type) {
                    GrTrafficType.Truck -> 0.65f
                    GrTrafficType.Van -> 0.85f
                    GrTrafficType.Sedan -> rng.nextFloat() * 0.20f + 0.78f
                }
            traffic +=
                GrCar(lane, lane, lane.toFloat(), -0.08f, speed, type, blinkTimer = if (shift >= 0) 0.85f else 0f, willShiftTo = shift)
        }
    }

    /** True when the car crashed. */
    private fun stepCars(
        v: GrVehicle,
        dt: Float,
        ghost: Boolean,
    ): Boolean {
        val scroll = speedKmh / 200f * 0.56f
        val it = traffic.iterator()
        while (it.hasNext()) {
            val car = it.next()
            car.y += scroll * car.speedFactor * dt
            if (car.type == GrTrafficType.Van && car.willShiftTo >= 0 && car.y > 0.18f) {
                car.blinkTimer -= dt
                if (car.blinkTimer <= 0f) {
                    car.targetLane = car.willShiftTo
                    car.lane = car.willShiftTo
                    car.willShiftTo = -1
                }
            }
            car.lanePos += (car.targetLane - car.lanePos) * (dt * 6f)
            val hitH = if (car.type == GrTrafficType.Truck) 0.145f else 0.115f
            val dLane = abs(car.lanePos - lanePos)
            val dy = abs(car.y - carY)
            if (!ghost && dLane < 0.48f && dy < hitH) {
                car.nearMissAwarded = true
                if (!absorb(reactor.shieldHitCost * v.shieldCostMult)) return crash()
                hitStop = 0.045f
                shake = 13f
                popup("SHIELD ABSORB", car.lanePos, car.y - 0.08f, 1.2f, GrInk.GOLD)
                sparks(car.lanePos, car.y, GrInk.CYAN, 12)
                events += GrEvent.Shield
                it.remove()
                continue
            }
            if (!car.nearMissAwarded && dLane < 1.15f && dLane > 0.48f && dy < 0.085f) {
                car.nearMissAwarded = true
                val bonus = nearMissBonus(v)
                credits += bonus
                shake = 4.5f
                popup("+$bonus CR", lanePos, carY - 0.10f, 1.4f, GrInk.CYAN)
                sparks((lanePos + car.lanePos) * 0.5f, carY, GrInk.WHITE, 6)
                events += GrEvent.NearMiss
            }
            if (car.y > 1.22f) it.remove()
        }
        return false
    }

    /** 150 credits, times the car's Thrust multiplier while thrusting, doubled by a credits gate. */
    fun nearMissBonus(v: GrVehicle = vehicle): Int =
        NEAR_MISS * (if (mode == GrMode.Thrust) v.thrustBountyMult else 1) * (if (boostTimer > 0f) 2 else 1)

    /** The Shield takes a hit if it has the energy for it. */
    private fun absorb(cost: Float): Boolean {
        if (mode != GrMode.Shield || energy < cost) return false
        energy = (energy - cost).coerceAtLeast(0f)
        return true
    }

    /**
     * Police cruisers come up from behind, tailgate in your lane, flash a warning and lunge (a PIT). Dodge the lunge
     * (+100), ram it with the Shield (+350), stun it with the Jammer or Thrust away until it drops off the screen (+150).
     * True when the car crashed. (The uploaded build ran this loop twice a frame by mistake, so its cruisers moved and
     * timed out twice as fast as the numbers here say.)
     */
    private fun stepPolice(
        v: GrVehicle,
        dt: Float,
        ghost: Boolean,
    ): Boolean {
        val it = police.iterator()
        while (it.hasNext()) {
            val cop = it.next()
            cop.sirenPhase += dt * (if (cop.ramTelegraphTimer > 0f || cop.ramming) 26f else 10f)
            if (cop.stunnedTimer > 0f) {
                cop.stunnedTimer -= dt
                cop.y += 0.42f * dt
                if (cop.y > 1.2f) it.remove()
                continue
            }
            chase(cop, dt)
            if (mode == GrMode.Thrust) {
                cop.y += 0.24f * dt
                if (cop.ramming && cop.y > 0.76f) {
                    cop.ramming = false
                    cop.ramTimer = 2.5f
                }
                if (cop.y > 1.15f) {
                    credits += OUTRUN
                    popup("OUTRUN +$OUTRUN", lanePos, carY - 0.12f, 1.3f, GrInk.CYAN)
                    it.remove()
                    continue
                }
            }
            if (!ghost && abs(cop.lanePos - lanePos) < 0.52f && abs(cop.y - carY) < 0.12f) {
                if (!absorb(reactor.shieldHitCost * v.shieldCostMult)) return crash()
                credits += TAKEDOWN
                hitStop = 0.05f
                shake = 16f
                popup("TAKEDOWN +$TAKEDOWN", cop.lanePos, cop.y - 0.08f, 1.4f, GrInk.BLUE)
                sparks(cop.lanePos, cop.y, GrInk.RED, 16)
                events += GrEvent.Shield
                it.remove()
            }
        }
        return false
    }

    private fun chase(
        cop: GrCop,
        dt: Float,
    ) {
        when {
            cop.ramming -> {
                cop.y -= 0.72f * dt
                if (cop.y < carY - 0.14f) {
                    cop.ramming = false
                    cop.ramTimer = 2.6f
                    if (abs(cop.lanePos - lanePos) < 1.35f) {
                        credits += EVADE
                        popup("EVADED +$EVADE", lanePos, carY - 0.12f, 1.3f, GrInk.CYAN)
                        events += GrEvent.NearMiss
                    }
                }
            }

            cop.ramTelegraphTimer > 0f -> {
                cop.ramTelegraphTimer -= dt
                cop.y += (0.70f - cop.y) * (dt * 4f)
                cop.lanePos += (cop.targetLane - cop.lanePos) * (dt * 6f)
                if (cop.ramTelegraphTimer <= 0f) cop.ramming = true
            }

            else -> {
                cop.y += (0.72f - cop.y) * (dt * 2.2f)
                cop.blockTimer -= dt
                if (cop.blockTimer <= 0.7f && cop.telegraphTimer <= 0f && cop.targetLane != targetLane) cop.telegraphTimer = 0.7f
                if (cop.telegraphTimer > 0f) {
                    cop.telegraphTimer -= dt
                    if (cop.telegraphTimer <= 0f) {
                        cop.targetLane = targetLane
                        cop.blockTimer = 2.4f
                    }
                }
                cop.lanePos += (cop.targetLane - cop.lanePos) * (dt * 3.4f)
                if (cop.y < 0.78f) {
                    cop.ramTimer -= dt
                    if (cop.ramTimer <= 0f) {
                        cop.targetLane = targetLane
                        cop.ramTelegraphTimer = 0.7f
                        popup("INTERCEPT!", cop.lanePos, cop.y - 0.10f, 0.75f, GrInk.RED)
                    }
                }
            }
        }
    }

    /** Drones come in from behind, lock onto your lane and lunge. True when the car crashed. */
    private fun stepDrones(
        v: GrVehicle,
        dt: Float,
        ghost: Boolean,
    ): Boolean {
        val it = drones.iterator()
        while (it.hasNext()) {
            val d = it.next()
            if (d.stunnedTimer > 0f) {
                d.stunnedTimer -= dt
                d.y += 0.45f * dt
                if (d.y > 1.2f) it.remove()
                continue
            }
            d.lanePos += (targetLane - d.lanePos) * (dt * 3f)
            if (d.lunging) {
                d.y -= 0.72f * dt
            } else {
                d.y += (0.78f - d.y) * (dt * 3.2f)
                d.chargeTimer -= dt
                if (d.chargeTimer <= 0f) d.lunging = true
            }
            if (!ghost && abs(d.lanePos - lanePos) < 0.50f && abs(d.y - carY) < 0.10f) {
                val cost = reactor.shieldHitCost * 0.7f * v.shieldCostMult
                if (mode != GrMode.Shield || energy < cost) return crash()
                energy = (energy - cost + v.droneRefundEnergy).coerceIn(0f, reactor.maxEnergy)
                credits += DRONE
                hitStop = 0.045f
                shake = 15f
                popup("DRONE +$DRONE", d.lanePos, d.y - 0.06f, 1.4f, GrInk.PINK)
                sparks(d.lanePos, d.y, GrInk.PINK, 14)
                events += GrEvent.Shield
                it.remove()
                continue
            }
            if (d.y < -0.15f) it.remove()
        }
        return false
    }

    private fun crash(): Boolean {
        phase = GrPhase.Crashed
        throttle = 0f
        shake = 22f
        sparks(lanePos, carY, GrInk.PINK, 22)
        events += GrEvent.Crash
        return true
    }

    private fun banner(
        title: String,
        subtitle: String,
        seconds: Float,
    ) {
        bannerTitle = title
        bannerSubtitle = subtitle
        bannerTimer = seconds
    }

    private fun popup(
        text: String,
        lane: Float,
        y: Float,
        life: Float,
        color: Int,
    ) {
        popups += GrPopup(text, lane, y, life, color)
    }

    private fun sparks(
        lane: Float,
        y: Float,
        color: Int,
        count: Int,
    ) {
        repeat(count) {
            sparks += GrSpark(lane, y, (rng.nextFloat() - 0.5f) * 3f, (rng.nextFloat() - 0.5f) * 0.8f, 0.4f + rng.nextFloat() * 0.2f, color)
        }
    }

    companion object {
        const val LANES = 4
        const val CAR_Y = 0.54f
        const val NEAR_MISS = 150
        const val TAKEDOWN = 350
        const val DRONE = 300
        const val EVADE = 100
        const val OUTRUN = 150
        const val JAM_COP = 250
        const val JAM_DRONE = 200
        const val BOOST_SEC = 12f
        const val THRUST_SPEED = 1.32f

        /** Police join after the first gate, drones after the first gate of stage 2. */
        const val POLICE_FROM_KM = 1.70f
        const val DRONES_FROM_KM = 7.20f
        private const val POLICE_FIRST_SEC = 6f
        private const val DRONE_FIRST_SEC = 5f
        private const val GATE_LEAD_KM = 0.12f
        private const val ENDLESS_LEAD_KM = 0.15f
        private const val SPRING_DAMPING = 24f
        private const val MAX_TILT_DEG = 13f
    }
}
