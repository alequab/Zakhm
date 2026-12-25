package app.zakhm.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Kalman filter over speed and accelerometer bias.
 *
 * The forward acceleration predicts speed between GPS fixes and the GPS corrects
 * it. The bias state soaks up whatever constant error remains in that
 * acceleration, which is what keeps the estimate usable when GPS drops out.
 */
class SpeedFilter {
    var speed = 0.0
        private set
    var bias = 0.0
        private set
    var initialized = false
        private set

    /**
     * Sum of every correction so far. History stores `speed - cumulativeCorrection`,
     * so a late fix compares against old predictions as corrected by later fixes
     * instead of correcting the same error twice.
     */
    var cumulativeCorrection = 0.0
        private set

    /**
     * The forward acceleration added up, with nothing corrected. A source's delay is measured
     * against this: [speed] and [bias] are already pulled toward the late readings.
     */
    var integral = 0.0
        private set

    private var pvv = 0.0
    private var pvb = 0.0
    private var pbb = INITIAL_BIAS_VARIANCE
    private var rejectedInARow = 0
    private var usingAccel = false

    /**
     * How far the forward acceleration is trusted right now, as process noise. Slopes, bends and
     * a phone sitting a little off its learned angle make it worse than a fixed figure would say,
     * so it follows how much the readings really surprise the filter.
     */
    private var accelNoise = ACCEL_PROCESS_NOISE
    private var predictedSeconds = 0.0

    val sigma: Double get() = sqrt(max(pvv, 0.0))

    /** [sigma] as the last reading left it. Between readings it grows and drops back, too fast to read. */
    var sigmaAtReading = 0.0
        private set

    fun predict(dt: Double, forwardAccel: Double?) {
        if (!initialized) return
        usingAccel = forwardAccel != null
        predictedSeconds += dt
        if (forwardAccel != null) {
            integral += forwardAccel * dt
            speed = max(speed + (forwardAccel - bias) * dt, 0.0)
            pvv += -2 * dt * pvb + dt * dt * pbb + accelNoise * dt
            pvb -= dt * pbb
            pbb += BIAS_PROCESS_NOISE * dt
        } else {
            // Without a known forward axis, speed can only be assumed to wander.
            pvv += NO_ACCEL_PROCESS_NOISE * dt
        }
    }

    /**
     * Applies a measurement of what the speed was at the fix's timestamp.
     *
     * @param predictedAtFix our own estimate for that same moment.
     * @param certain however far off it is, the measurement isn't noise.
     * @return true if the measurement was used.
     */
    fun update(measured: Double, measurementSigma: Double, predictedAtFix: Double = speed, certain: Boolean = false): Boolean {
        val used = apply(measured, measurementSigma, predictedAtFix, certain)
        if (used) sigmaAtReading = sigma
        return used
    }

    private fun apply(measured: Double, measurementSigma: Double, predictedAtFix: Double, certain: Boolean): Boolean {
        val r = measurementSigma * measurementSigma
        if (!initialized) {
            speed = measured
            pvv = r
            pvb = 0.0
            initialized = true
            return true
        }

        val innovation = measured - predictedAtFix
        val s = pvv + r
        if (abs(innovation) > GATE_SIGMAS * sqrt(s) + GATE_MARGIN) {
            // One wild fix is noise; several in a row mean we are the ones who are wrong.
            if (!certain && ++rejectedInARow < MAX_REJECTED_IN_A_ROW) return false
            cumulativeCorrection += measured - speed
            speed = measured
            pvv = r
            pvb = 0.0
            pbb = INITIAL_BIAS_VARIANCE
            rejectedInARow = 0
            return true
        }
        rejectedInARow = 0
        learnAccelNoise(innovation, s)

        val kv = pvv / s
        val kb = pvb / s
        val before = speed
        speed = max(speed + kv * innovation, 0.0)
        cumulativeCorrection += speed - before
        if (usingAccel) {
            bias = (bias + kb * innovation).coerceIn(-MAX_BIAS, MAX_BIAS)
        }
        val newPbb = pbb - kb * pvb
        val newPvb = (1 - kv) * pvb
        pvv = (1 - kv) * pvv
        pvb = newPvb
        pbb = newPbb
        return true
    }

    /** Moves the noise until the readings are as far from the prediction as the filter expects them to be. */
    private fun learnAccelNoise(innovation: Double, expectedVariance: Double) {
        val seconds = predictedSeconds
        predictedSeconds = 0.0
        if (!usingAccel || seconds <= 0.0 || seconds > MAX_LEARNING_GAP) return
        val surprise = innovation * innovation - expectedVariance
        accelNoise = (accelNoise + surprise / ACCEL_NOISE_SECONDS).coerceIn(ACCEL_PROCESS_NOISE, MAX_ACCEL_PROCESS_NOISE)
    }

    /** Starts again from a trusted [measured] speed, dropping anything learned from a bad acceleration signal. */
    fun restartFrom(measured: Double, measurementSigma: Double) {
        if (initialized) cumulativeCorrection += measured - speed
        speed = measured
        bias = 0.0
        pvv = measurementSigma * measurementSigma
        pvb = 0.0
        pbb = INITIAL_BIAS_VARIANCE
        rejectedInARow = 0
        initialized = true
    }

    /** The car is known to be stopped. */
    fun updateStopped() {
        if (!initialized) return
        // Standing still says nothing about how good the acceleration is on the move.
        predictedSeconds = 0.0
        update(0.0, STOPPED_SIGMA)
    }

    private companion object {
        /**
         * The least the forward acceleration is ever doubted. Chosen on 160 captures from real drives:
         * against 0.04, the speed shown after a GPS reading is 1.0 km/h off it instead of 2.8.
         */
        const val ACCEL_PROCESS_NOISE = 0.3
        const val MAX_ACCEL_PROCESS_NOISE = 2.0

        /** Several fixes' worth, so one odd reading changes little. */
        const val ACCEL_NOISE_SECONDS = 5.0

        /** Over a longer gap the error is a lost signal's, not the acceleration's. */
        const val MAX_LEARNING_GAP = 2.5
        const val NO_ACCEL_PROCESS_NOISE = 4.0
        const val BIAS_PROCESS_NOISE = 1e-5
        const val INITIAL_BIAS_VARIANCE = 0.04
        const val MAX_BIAS = 1.5
        const val GATE_SIGMAS = 5.0
        const val GATE_MARGIN = 1.0
        const val MAX_REJECTED_IN_A_ROW = 3
        const val STOPPED_SIGMA = 0.02
    }
}
