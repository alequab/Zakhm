package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Situations seen on a real drive, recreated so they stay fixed. */
class RealDriveTest {
    private val engine = TelemetryEngine()

    private fun city(t: Double): CarMotion {
        val phase = t % 40.0
        return when {
            phase < 6 -> CarMotion(accel = 1.2)
            phase < 14 -> CarMotion()
            phase < 19 -> CarMotion(yawRate = 0.3)
            phase < 27 -> CarMotion()
            phase < 33 -> CarMotion(accel = -1.2)
            else -> CarMotion()
        }
    }

    private fun calibrated(sim: DriveSimulator) {
        sim.run(4.0)
        sim.run(60.0, ::city)
        assertEquals(CalibrationState.READY, engine.snapshot().calibration)
    }

    /** Brakes to a standstill from whatever speed the car has. */
    private fun brakeToAStop(sim: DriveSimulator) {
        while (sim.speed > 0.0) sim.run(0.1, { CarMotion(accel = -1.5) })
    }

    @Test
    fun downIsFoundWhenStraightStretchesKeepGettingInterrupted() {
        val sim = DriveSimulator(engine, startSpeed = 16.0)
        // Never five steady seconds in a row: real roads have small bends and speed changes all the time.
        var seconds = Double.POSITIVE_INFINITY
        val start = sim.time
        sim.run(60.0, { t ->
            val phase = t % 7.0
            when {
                phase < 4 -> CarMotion()
                phase < 5.5 -> CarMotion(yawRate = 0.15)
                else -> CarMotion(yawRate = -0.15)
            }
        }) {
            if (seconds.isInfinite() && engine.snapshot().calibration != CalibrationState.WAITING_FOR_STOP) {
                seconds = sim.time - start
            }
        }
        println("down found after $seconds s of interrupted cruising")
        assertTrue("took $seconds s", seconds < 30.0)
        val found = engine.mountCalibration()!!.up
        assertTrue("down is off, dot=${found dot DriveSimulator.MOUNT_TILTED.third}", (found dot DriveSimulator.MOUNT_TILTED.third) > 0.995)
    }

    @Test
    fun aPhoneMovedHalfwayThroughLearningDownDoesNotMixBothPositions() {
        val first = DriveSimulator(engine, startSpeed = 16.0)
        first.run(3.5)
        assertEquals(CalibrationState.WAITING_FOR_STOP, engine.snapshot().calibration)
        val axes = Triple(Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0))
        val moved = DriveSimulator(engine, axes.first, axes.second, axes.third, startSpeed = 16.0, startTime = first.time)
        moved.run(12.0)
        assertNotEquals(CalibrationState.WAITING_FOR_STOP, engine.snapshot().calibration)
        assertTrue((engine.mountCalibration()!!.up dot axes.third) > 0.995)
    }

    @Test
    fun speedFollowsTheCarWhenPullingAwayFromAStop() {
        val sim = DriveSimulator(engine)
        calibrated(sim)
        brakeToAStop(sim)
        sim.run(30.0)
        var worst = 0.0
        sim.run(10.0, { CarMotion(accel = 1.0) }) { truth ->
            if (truth.time > sim.time - 0.01) worst = maxOf(worst, kotlin.math.abs(engine.snapshot().speedMps!! - truth.speed))
        }
        var gapAfter = 0.0
        sim.run(5.0, { CarMotion() }) { truth -> gapAfter = kotlin.math.abs(engine.snapshot().speedMps!! - truth.speed) }
        println("speed gap pulling away: worst $worst m/s, afterwards $gapAfter m/s")
        assertTrue("speed was $gapAfter m/s off after pulling away", gapAfter < 1.0)
    }

    /**
     * After a stop this phone's GPS said exactly 0 for up to 6 s while the car was already
     * moving, then jumped to the real speed: 68 times in the logs, and all 68 were real.
     * The jump was taken for noise until it had come three times.
     */
    @Test
    fun gpsWakingUpAfterAStopIsBelievedAtOnce() {
        val sim = DriveSimulator(engine, gpsHoldsZeroFor = 4.0, roadRumble = 0.3)
        calibrated(sim)
        brakeToAStop(sim)
        // Too short a stop to know for sure how the phone sits at rest, so only GPS can tell.
        sim.run(1.0)
        val start = sim.time
        var wrongFor = 0.0
        sim.run(9.0, { t -> CarMotion(accel = if (t < 5.0) 1.4 else 0.0) }) { truth ->
            // The first real reading is measured within a second of the hold's end and arrives 0.3 s later.
            val shown = engine.snapshot().speedMps ?: 0.0
            if (truth.time - start > 5.5 && kotlin.math.abs(shown - truth.speed) > 1.5) wrongFor += 0.005
        }
        assertTrue("the speed stayed wrong for $wrongFor s after GPS woke up", wrongFor < 0.3)
    }

    @Test
    fun pullingAwayShowsWhileGpsStillSaysZero() {
        val sim = DriveSimulator(engine, gpsHoldsZeroFor = 5.0, roadRumble = 0.3)
        calibrated(sim)
        brakeToAStop(sim)
        sim.run(12.0)
        var gap = 0.0
        var gError = 0.0
        sim.run(4.0, { CarMotion(accel = 1.2) }) { truth ->
            val s = engine.snapshot()
            gap = kotlin.math.abs((s.speedMps ?: 0.0) - truth.speed)
            gError = kotlin.math.abs((s.longitudinalG ?: 0.0) - truth.longitudinalG)
        }
        println("4 s after pulling away, GPS still at 0: speed off by $gap m/s, G off by $gError")
        assertTrue("4 s after pulling away the speed was $gap m/s off", gap < 1.2)
        // Waiting, "down" follows what the phone feels. The start of the push must not be taken for it.
        assertTrue("G was $gError off", gError < 0.05)
        sim.run(6.0) { truth -> gap = maxOf(if (truth.time > sim.time - 0.01) 0.0 else gap, kotlin.math.abs(engine.snapshot().speedMps!! - truth.speed)) }
        assertTrue("after GPS woke up the speed was $gap m/s off", gap < 1.2)
    }

    @Test
    fun creepingForwardInAQueueEndsAtZeroAgain() {
        val sim = DriveSimulator(engine, gpsHoldsZeroFor = 8.0, roadRumble = 0.3)
        calibrated(sim)
        brakeToAStop(sim)
        sim.run(10.0)
        // A car length forward: GPS never wakes up.
        sim.run(2.0, { CarMotion(accel = 1.0) })
        brakeToAStop(sim)
        sim.run(3.0)
        assertEquals(0.0, engine.snapshot().speedMps!!, 0.01)
        assertTrue(engine.snapshot().stopped)
    }

    /**
     * Stop-and-go traffic, from a recorded drive: a metre or two forward at walking pace and a
     * gentle brake, all with GPS at 0. Standing still after the brake then felt like a push,
     * because "down" had been taken from the braking.
     */
    @Test
    fun standingStillAfterACreepDoesNotFeelLikePullingAway() {
        val sim = DriveSimulator(engine, gpsHoldsZeroFor = 30.0, roadRumble = 0.1)
        calibrated(sim)
        brakeToAStop(sim)
        sim.run(3.0)
        sim.run(3.0, { CarMotion(accel = 0.45) })
        while (sim.speed > 0.0) sim.run(0.1, { CarMotion(accel = -0.6) })
        var fastest = 0.0
        sim.run(10.0) { truth -> if (truth.time > sim.time - 9.0) fastest = maxOf(fastest, engine.snapshot().speedMps ?: 0.0) }
        assertTrue("standing still showed $fastest m/s", fastest < 0.3)
    }

    @Test
    fun aRockingCarAtAStopDoesNotSeemToMove() {
        val sim = DriveSimulator(engine, roadRumble = 0.3)
        calibrated(sim)
        brakeToAStop(sim)
        sim.run(8.0)
        var fastest = 0.0
        // Someone gets in: the car's nose lifts 2 degrees over half a second, stays there, and settles again.
        val tilt = Math.toRadians(2.0)
        sim.run(12.0, { t ->
            val lift = when {
                t < 2.0 -> 0.0
                t < 2.5 -> (t - 2.0) / 0.5
                t < 7.0 -> 1.0
                t < 7.5 -> 1.0 - (t - 7.0) / 0.5
                else -> 0.0
            }
            CarMotion(pitch = tilt * lift)
        }) { fastest = maxOf(fastest, engine.snapshot().speedMps ?: 0.0) }
        assertTrue("a parked car showed $fastest m/s", fastest < 0.3)
    }

    @Test
    fun oneMissingGpsReadingDoesNotSayTheSignalIsLost() {
        val sim = DriveSimulator(engine, startSpeed = 15.0, roadRumble = 0.3)
        sim.run(20.0)
        val seen = mutableSetOf<SpeedSource>()
        // Two seconds between readings instead of one, twice.
        repeat(2) {
            sim.gpsEnabled = false
            sim.run(1.0) { seen += engine.snapshot().speedSource }
            sim.gpsEnabled = true
            sim.run(3.0) { seen += engine.snapshot().speedSource }
        }
        assertEquals(setOf(SpeedSource.LIVE), seen)
    }

    /** The phone as it sat in another car: leaning about 60 degrees away from how it sits now. */
    private val otherCar = MountCalibration(up = Vec3(1.0, 0.0, 0.0), forward = Vec3(0.0, 0.0, -1.0))

    /**
     * The driver picked the right car a minute into the drive. Its saved angle, from another day,
     * replaced the one just learned: the app showed 20 km/h and 0.7 G at walking pace for 7 s.
     */
    @Test
    fun choosingAnotherCarWhileDrivingKeepsTheAngleThisDriveFound() {
        val sim = DriveSimulator(engine, roadRumble = 0.3)
        calibrated(sim)
        while (sim.speed > 1.5) sim.run(0.1, { CarMotion(accel = -1.0) })
        engine.loadCar(otherCar, Peaks(accel = 0.2))
        var worstSpeed = 0.0
        var worstG = 0.0
        sim.run(8.0) { truth ->
            val s = engine.snapshot()
            s.speedMps?.let { worstSpeed = maxOf(worstSpeed, kotlin.math.abs(it - truth.speed)) }
            worstG = maxOf(worstG, s.totalG ?: 0.0)
        }
        assertTrue("speed was up to $worstSpeed m/s off", worstSpeed < 1.0)
        assertTrue("a steady crawl showed $worstG G", worstG < 0.12)
        assertEquals(CalibrationState.READY, engine.snapshot().calibration)
        assertTrue("false peak ${engine.currentPeaks()}", engine.currentPeaks().accel < 0.25)
    }

    /** Opening the app with the phone at a new angle wrote a brake peak of 0.98 G while parked. */
    @Test
    fun anOldSavedAngleShowsNothingAndLeavesNoPeaks() {
        engine.loadCar(otherCar, Peaks(brake = 0.4))
        val sim = DriveSimulator(engine, roadRumble = 0.3)
        var worstG = 0.0
        sim.run(5.0) { worstG = maxOf(worstG, engine.snapshot().totalG ?: 0.0) }
        assertEquals(Peaks(brake = 0.4), engine.currentPeaks())
        assertTrue("a parked car showed $worstG G", worstG < 0.05)
    }

    @Test
    fun anOldSavedAngleIsNoticedWhenTheAppOpensOnTheMove() {
        engine.loadCar(otherCar, Peaks())
        val sim = DriveSimulator(engine, startSpeed = 2.0, roadRumble = 0.3)
        var worstSpeed = 0.0
        sim.run(8.0) { truth -> engine.snapshot().speedMps?.let { worstSpeed = maxOf(worstSpeed, kotlin.math.abs(it - truth.speed)) } }
        assertTrue("speed was up to $worstSpeed m/s off", worstSpeed < 1.0)
        assertTrue("false peaks ${engine.currentPeaks()}", engine.currentPeaks().run { maxOf(accel, brake, left, right) } < 0.1)
    }

    /** Back in the app after a break, the phone may sit differently: the old angle is checked first, as at the start. */
    @Test
    fun comingBackToTheAppWithThePhoneTurnedLeavesNoPeaks() {
        val sim = DriveSimulator(engine, roadRumble = 0.3)
        calibrated(sim)
        val before = engine.currentPeaks()
        engine.resume()
        val turned = DriveSimulator(engine, Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0), startTime = sim.time + 600)
        var worstG = 0.0
        turned.run(4.0) { worstG = maxOf(worstG, engine.snapshot().totalG ?: 0.0) }
        assertEquals(before, engine.currentPeaks())
        assertTrue("a parked car showed $worstG G", worstG < 0.05)
    }

    @Test
    fun aSavedAngleThatStillFitsIsReadyAtOnce() {
        val fits = DriveSimulator.MOUNT_TILTED.let { MountCalibration(it.third, it.first) }
        engine.loadCar(fits, Peaks())
        val sim = DriveSimulator(engine, startSpeed = 12.0, roadRumble = 0.3)
        sim.run(1.5)
        assertEquals(CalibrationState.READY, engine.snapshot().calibration)
        assertTrue("G should show as soon as the angle is checked", engine.snapshot().longitudinalG != null)
        assertEquals(0, engine.calibrationLosses)
    }

    /** Readings taken while the angle was wrong once put the GPS delay at 1.7 s for minutes afterwards. */
    @Test
    fun aWrongAngleDoesNotTeachAFalseGpsDelay() {
        engine.loadCar(null, Peaks(), LearnedCar(gpsLag = 0.3))
        val sim = DriveSimulator(engine, gpsSpeedLag = 0.0, roadRumble = 0.3)
        calibrated(sim)
        // The phone slips in its mount without being shaken, and it takes a few seconds to notice.
        val slipped = DriveSimulator(engine, Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0), startSpeed = sim.speed, startTime = sim.time, roadRumble = 0.3)
        var longest = 0.0
        slipped.run(90.0, ::city) { longest = maxOf(longest, engine.learnedCar().gpsLag ?: 0.0) }
        assertTrue("the delay went up to $longest s", longest < 0.6)
    }
}
