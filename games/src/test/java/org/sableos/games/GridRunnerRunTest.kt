package org.sableos.games

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridRunnerRunTest {
    private fun run() = GrRun(seed = 7L).also { it.clearRoad() }

    /** Empties the road so a test places only the cars it needs. */
    private fun GrRun.clearRoad() {
        traffic.clear()
        police.clear()
        drones.clear()
    }

    private fun GrRun.carAt(
        lanePos: Float,
        y: Float = carY,
    ) {
        val lane = lanePos.toInt()
        traffic += GrCar(lane, lane, lanePos, y, speedFactor = 0f, type = GrTrafficType.Sedan)
    }

    @Test
    fun theConfigDataIsAllThere() {
        assertEquals(4, GridRunnerData.vehicles.size)
        assertEquals(4, GridRunnerData.stages.size)
        assertEquals(5, GridRunnerData.paints.size)
        val ids = GridRunnerData.vehicles.map { it.id }.toSet()
        assertTrue(GridRunnerData.stages.all { it.vehicleId in ids })
        // Stages 1 to 3 end on a swap gate at the next stage's start; stage 4 hands over to the endless gates.
        GridRunnerData.stages.zipWithNext().forEach { (a, b) ->
            assertEquals(GrGateKind.StageSwap, a.gates.last().kind)
            assertEquals(b.startKm, a.gates.last().atKm, 0.001f)
        }
        assertTrue(GridRunnerData.stages.last().gates.isEmpty())
        assertTrue(GridRunnerData.endless.firstGateKm > GridRunnerData.stages.last().startKm)
    }

    @Test
    fun steeringStaysInsideTheFourLanes() {
        val r = run()
        r.steer(-1)
        r.steer(-1)
        r.steer(-1)
        assertEquals(0, r.targetLane)
        assertEquals(listOf(GrEvent.Lane), r.events)
        repeat(6) { r.steer(1) }
        assertEquals(3, r.targetLane)
    }

    @Test
    fun aNearMissPaysAndThrustMultipliesIt() {
        val r = run()
        assertEquals(150, r.nearMissBonus())
        r.setMode(GrMode.Thrust)
        assertEquals(150 * r.vehicle.thrustBountyMult, r.nearMissBonus())

        r.setMode(GrMode.Shield)
        r.carAt(r.lanePos + 1f)
        r.step(0.016f)
        assertEquals(150, r.credits)
        assertTrue(GrEvent.NearMiss in r.events)
        assertEquals(GrPhase.Riding, r.phase)
    }

    @Test
    fun theShieldTakesAHitAndCostsEnergy() {
        val r = run()
        val full = r.energy
        r.carAt(r.lanePos)
        r.step(0.016f)
        assertEquals(GrPhase.Riding, r.phase)
        assertTrue(r.energy < full)
        assertTrue(GrEvent.Shield in r.events)
        assertTrue(r.traffic.isEmpty())
    }

    @Test
    fun aHitWithoutTheShieldEndsTheRun() {
        val r = run()
        r.setMode(GrMode.Thrust)
        r.carAt(r.lanePos)
        r.step(0.016f)
        assertEquals(GrPhase.Crashed, r.phase)
        assertTrue(GrEvent.Crash in r.events)
        // A crashed run ignores the controls.
        r.steer(1)
        assertEquals(1, r.targetLane)
        assertEquals(GrProgress(wallet = 100, bestKm = 3f).bank(r.credits, r.km).wallet, 100 + r.credits)
    }

    @Test
    fun theSwapGateMovesToStageTwoAndItsCar() {
        val r = run()
        // The two earlier gates of stage 1 still come first, one after the other.
        r.km = 5.0f
        var guard = 0
        while (r.stage.index == 1 && guard++ < 8000) {
            r.clearRoad()
            r.step(0.02f)
        }
        assertEquals(2, r.stage.index)
        assertEquals("aegis_x", r.vehicle.id)
        assertEquals(GridRunnerData.reactor.maxEnergy, r.energy, 0.01f)
        assertTrue(r.credits >= 250)
    }

    @Test
    fun theJammerStunsAPursuerForABounty() {
        val r = run()
        val full = r.energy
        r.police += GrCop(lanePos = 2f, targetLane = 2, y = 0.8f)
        r.jammer()
        assertTrue(r.police.first().stunnedTimer > 0f)
        assertEquals(250, r.credits)
        assertEquals(GrMode.Jammer, r.mode)
        assertTrue(r.energy < full)
    }

    @Test
    fun theSameSeedRidesTheSameRoad() {
        val a = GrRun(seed = 11L)
        val b = GrRun(seed = 11L)
        repeat(600) {
            a.step(0.02f)
            b.step(0.02f)
        }
        assertEquals(a.km, b.km, 0f)
        assertEquals(a.traffic.map { it.lane }, b.traffic.map { it.lane })
    }

    @Test
    fun jklAreThePowersNotMovesOnTheTitan2() {
        val controls = GameCatalog.gridRunner.controls.first()
        val profile = DeviceProfile.Titan2
        val bound = BoundKeys(controls, controls.defaults(profile))

        fun cmd(keyCode: Int) = GameKeymap.command(GameKind.GridRunner, GameKeyPress(keyCode), profile, bound)
        assertEquals(GameCommand.Digit(1), cmd(KeyEvent.KEYCODE_J))
        assertEquals(GameCommand.Digit(2), cmd(KeyEvent.KEYCODE_K))
        assertEquals(GameCommand.Digit(3), cmd(KeyEvent.KEYCODE_L))
        assertEquals(GameCommand.Move(-1, 0), cmd(KeyEvent.KEYCODE_A))
        assertEquals(GameCommand.Move(0, -1), cmd(KeyEvent.KEYCODE_W))
        assertNotEquals(GameCommand.Move(0, -1), cmd(KeyEvent.KEYCODE_I))
    }
}
