package app.zakhm.core

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * How far the shown speed is from the car's true speed on GPS alone. On real drives in
 * late November the phone's push along the car was off by far more than the filter
 * assumed, so it corrected only about a third of each error, and the shown speed was
 * often 5 km/h off while GPS itself was within 1.5.
 */
class SpeedAccuracyTest {
    private fun city(t: Double): CarMotion {
        val phase = t % 40.0
        return when {
            phase < 6 -> CarMotion(accel = 1.8)
            phase < 14 -> CarMotion()
            phase < 19 -> CarMotion(yawRate = 0.25)
            phase < 27 -> CarMotion()
            phase < 33 -> CarMotion(accel = -1.8)
            else -> CarMotion()
        }
    }

    /** Root mean square error of the shown speed, in m/s, after two minutes to learn. */
    private fun error(drift: Double, seed: Long): Double {
        val engine = TelemetryEngine()
        // As learned on a real phone: it reports about 1 m/s and is really within 0.4.
        engine.loadGpsTrust(GpsTrust.Saved(errorSquares = 0.185 * 1000, reportedSquares = 1000.0, samples = 1000))
        val sim = DriveSimulator(engine, gpsNoise = 0.33, gpsReportedAccuracy = 1.0, roadRumble = 0.3, forwardDrift = drift, seed = seed)
        sim.run(4.0)
        var sum = 0.0
        var count = 0
        sim.run(400.0, ::city) { truth ->
            val shown = engine.snapshot().speedMps
            if (truth.time > 220 && shown != null) {
                sum += (shown - truth.speed) * (shown - truth.speed)
                count++
            }
        }
        return sqrt(sum / count)
    }

    private fun average(drift: Double) = (1L..6L).map { error(drift, it) }.average()

    @Test
    fun aRoughRoadDoesNotPullTheShownSpeedAwayFromGps() {
        val calm = average(0.0)
        val real = average(0.5)
        val rough = average(1.0)
        println("shown speed error: steady sensors %.2f, as on real drives %.2f, rough %.2f m/s".format(java.util.Locale.US, calm, real, rough))
        assertTrue("rough: $rough", rough < 1.2)
        // Good sensors must stay as good as they were.
        assertTrue("steady sensors: $calm", calm < 0.35)
        assertTrue("as on real drives: $real", real < 0.65)
    }
}
