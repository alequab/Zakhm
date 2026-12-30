package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The engine while the phone is being put in its place: GPS goes on, the phone's own readings don't. */
class SetAsideTest {
    private val engine = TelemetryEngine()

    private fun city(t: Double): CarMotion {
        val phase = t % 40.0
        return when {
            phase < 6 -> CarMotion(accel = 2.0)
            phase < 14 -> CarMotion()
            phase < 19 -> CarMotion(yawRate = 0.3)
            phase < 27 -> CarMotion()
            phase < 33 -> CarMotion(accel = -2.0)
            else -> CarMotion()
        }
    }

    /** GPS alone from [start] for [seconds], with the clock moved on 20 times a second as the app does. */
    private fun gpsOnly(start: Double, seconds: Int, speed: (Double) -> Double): Double {
        var time = start
        repeat(seconds) {
            repeat(20) {
                time += 0.05
                engine.passTime(time)
            }
            engine.onSpeedFix(SpeedFix(time, speed(time - start), 0.3, 4.0))
        }
        return time
    }

    private fun drivenAndSetAside(): DriveSimulator {
        val sim = DriveSimulator(engine, gpsSpeedLag = 0.8)
        sim.run(4.0)
        sim.run(320.0, ::city)
        assertNotNull(engine.learnedCar().gpsLag)
        engine.setAside()
        return sim
    }

    @Test
    fun gpsAloneTeachesNothingAboutTheCar() {
        val sim = drivenAndSetAside()
        val before = Triple(engine.mountCalibration(), engine.currentPeaks(), engine.learnedCar())
        gpsOnly(sim.time, 300) { 10 + 6 * kotlin.math.sin(it / 3) }
        assertEquals(before, Triple(engine.mountCalibration(), engine.currentPeaks(), engine.learnedCar()))
    }

    @Test
    fun theSpeedFollowsGpsMeanwhileAndIsLostWithIt() {
        val sim = drivenAndSetAside()
        val end = gpsOnly(sim.time, 30) { minOf(it * 3, 30.0) }
        assertEquals(30.0, engine.snapshot().speedMps!!, 0.3)
        assertEquals(SpeedSource.LIVE, engine.snapshot().speedSource)
        engine.passTime(end + 3)
        assertEquals("nothing is there to estimate it from", SpeedSource.NO_SIGNAL, engine.snapshot().speedSource)
    }

    @Test
    fun aSavedAngleIsComparedAgainBeforeGIsShown() {
        val sim = drivenAndSetAside()
        val end = gpsOnly(sim.time, 60) { 0.0 }
        val back = DriveSimulator(engine, startTime = end, seed = 9)
        back.run(1.0)
        assertNull(engine.snapshot().totalG)
        back.run(1.5)
        assertNotNull(engine.snapshot().totalG)
        assertEquals(CalibrationState.READY, engine.snapshot().calibration)
    }

    @Test
    fun aPhonePutBackAnotherWayIsCalibratedAgain() {
        val sim = drivenAndSetAside()
        val end = gpsOnly(sim.time, 60) { 0.0 }
        DriveSimulator(engine, Vec3(0.0, 0.0, -1.0), Vec3(0.0, 1.0, 0.0), Vec3(1.0, 0.0, 0.0), startTime = end).run(3.0)
        assertNull(engine.mountCalibration()?.forward)
    }

    /** The car's speed changes a lot between two GPS readings, and the phone is in its place only for the end of it. */
    @Test
    fun aChangeThePhoneOnlyFeltTheEndOfTeachesNoDirection() {
        val sim = drivenAndSetAside()
        val mount = engine.mountCalibration()!!
        engine.loadCar(MountCalibration(mount.up, null), Peaks())
        var time = sim.time
        repeat(8) { round ->
            engine.setAside()
            time = gpsOnly(time, 2) { 25.0 }
            repeat(18) {
                time += 0.05
                engine.passTime(time)
            }
            val change = if (round % 2 == 0) 4.0 else -4.0
            // The last tenth of a second, with a push to the side that has nothing to do with the change.
            repeat(20) {
                time += 0.005
                engine.onGyro(time, Vec3.ZERO)
                engine.onAccel(time, mount.up * STANDARD_GRAVITY + (mount.up cross mount.forward!!) * (change / 2))
            }
            engine.onSpeedFix(SpeedFix(time, 25.0 + change, 0.3, 4.0))
        }
        assertEquals(0.0, engine.snapshot().learningProgress, 0.0)
        assertNull(engine.mountCalibration()!!.forward)
    }
}
