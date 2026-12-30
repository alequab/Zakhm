package app.zakhm.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

const val STANDARD_GRAVITY = 9.80665

/** Where the displayed speed comes from. */
enum class SpeedSource { ACQUIRING, LIVE, STOPPED, ESTIMATED, NO_SIGNAL }

enum class CalibrationState { WAITING_FOR_STOP, LEARNING_FORWARD, READY }

/** A speed reading from GPS or the car. [time] is when it was measured, in seconds on the IMU clock. */
data class SpeedFix(
    val time: Double,
    val speed: Double?,
    val speedAccuracy: Double?,
    val horizontalAccuracy: Double?,
    val source: FixSource = FixSource.GPS,
)

enum class FixSource { GPS, CAR }

/** What the engine has learned about a car beyond its mount, saved with the car. */
data class LearnedCar(
    val stillness: StillnessStats = StillnessStats(),
    val carLag: Double? = null,
    val gpsLag: Double? = null,
    val carScale: Double? = null,
)

/** How a GPS reading compared with the car's own speed at the same moment, for the log. */
data class GpsCheck(
    val time: Double,
    val gpsSpeed: Double,
    val gpsAccuracy: Double?,
    val carSpeed: Double?,
    val estimate: Double,
    val gpsLag: Double?,
)

data class Peaks(
    val accel: Double = 0.0,
    val brake: Double = 0.0,
    val left: Double = 0.0,
    val right: Double = 0.0,
)

data class TelemetrySnapshot(
    val speedMps: Double? = null,
    val speedSource: SpeedSource = SpeedSource.ACQUIRING,
    val speedSigmaMps: Double? = null,
    val calibration: CalibrationState = CalibrationState.WAITING_FOR_STOP,
    val learningProgress: Double = 0.0,
    /** Positive = speeding up, negative = braking. Null until forward is known. */
    val longitudinalG: Double? = null,
    /** Positive = accelerating toward the car's left. Null until forward is known. */
    val lateralG: Double? = null,
    /** Size of the horizontal G-force. Null until "down" is known. */
    val totalG: Double? = null,
    val peaks: Peaks = Peaks(),
    val stopped: Boolean = false,
    val gpsSpeedAccuracyMps: Double? = null,
    val gpsHorizontalAccuracyM: Double? = null,
    /** Someone is holding or moving the phone, so G-force is hidden and peaks are paused. */
    val phoneInHand: Boolean = false,
)

/**
 * Turns raw accelerometer, gyroscope and GPS readings into speed and G-force.
 *
 * All vectors are in the phone's sensor frame. Three estimates feed each other:
 *  - `mountUp` and `forward` give the car's axes, fixed for as long as the mount doesn't move.
 *  - `gravityUp` is the current direction of gravity. It differs from `mountUp`
 *    on hills and banked roads. The gyroscope carries it from moment to moment,
 *    and GPS-derived motion corrects its drift.
 *  - [SpeedFilter] integrates forward acceleration and is corrected by GPS.
 *
 * Not thread safe: call everything from one thread.
 */
class TelemetryEngine {
    private val history = SampleHistory()
    private val speedFilter = SpeedFilter()
    private val learner = ForwardLearner()

    private var now = 0.0
    private var lastAccelTime = Double.NaN
    private var lastGyroTime = Double.NaN
    private var lastStopCheck = Double.NEGATIVE_INFINITY

    /** When the phone's readings began. NaN until they do, and again while the phone is set aside. */
    private var feltSince = Double.NaN

    private var rawGyro = Vec3.ZERO
    private var gyroBias = Vec3.ZERO
    private var gravityMagnitude = STANDARD_GRAVITY
    private var calmForce: Vec3? = null
    private var calmGyro = Vec3.ZERO

    /** One stretch between two speed readings. */
    private class StraightPiece(
        val seconds: Double,
        val forceTimesSeconds: Vec3,
        val turnTimesSeconds: Vec3,
        val startSpeed: Double,
        val endSpeed: Double,
    )

    /** "Down" measured at the current stop: the last moments kept apart, as they may be pulling away. */
    private val stopRecent = ArrayDeque<Pair<Double, Vec3>>()
    private var stopSettledSum = Vec3.ZERO
    private var stopSettledSeconds = 0.0

    /** The latest unbroken run of driving, oldest first, to find gravity in. */
    private val straightRun = ArrayDeque<StraightPiece>()

    private var mountUp: Vec3? = null
    private var forward: Vec3? = null
    private var gravityUp: Vec3? = null

    /** The angle comes from an earlier drive, or from before a break, and hasn't been compared yet with what the phone feels. */
    private var mountUnchecked = false

    /** [forward] was worked out on this drive, not only loaded from an earlier one. */
    private var forwardFromThisDrive = false

    private var stopped = false

    /** "Down" at each check of the latest stop: how the phone sits at rest, and how much that swings by itself. */
    private val restDown = ArrayDeque<Pair<Double, Vec3>>()
    private var pushedChecks = 0

    /** Since when the car moves on the phone's word alone, with GPS still at 0 after a stop. NaN when it doesn't. */
    private var movingByFeel = Double.NaN

    /** The latest GPS reading was exactly 0. */
    private var gpsAtZero = false

    private var lastUsableFix: SpeedFix? = null
    private var anchorTime = Double.NaN
    private var anchorSpeed = 0.0
    private var gpsSpeedAccuracy: Double? = null
    private var gpsHorizontalAccuracy: Double? = null

    private var smoothing1 = Vec3.ZERO
    private var smoothing2 = Vec3.ZERO
    private var smoothedAccel: Vec3? = null
    private var peakSignal: Vec3? = null
    private var peaks = Peaks()

    private var inHand = false
    private var lastShake = Double.NEGATIVE_INFINITY
    private var lastHandCheck = Double.NEGATIVE_INFINITY
    private var lastPeaksCheckpoint = Double.NEGATIVE_INFINITY
    private var recentPeaks = Peaks()
    private var olderPeaks = Peaks()

    private var stillnessModel = StillnessModel()
    private var carTiming = SourceTiming()
    private var gpsTiming = SourceTiming()
    private var carScale = SpeedScale()

    /** How much to believe this phone's own GPS accuracy. Kept for the phone, not the car. */
    private var gpsTrust = GpsTrust()
    private var lastCarFix = Double.NEGATIVE_INFINITY
    private var lastStillnessLearned = Double.NEGATIVE_INFINITY
    private var parkedSince = Double.NaN

    /** The latest GPS reading next to the car's speed at the same moment, for the log. */
    var lastGpsCheck: GpsCheck? = null
        private set

    /** Whether the speed comes from the phone's own feeling right now, with GPS still at 0 after a stop, for the log. */
    val moveFelt: Boolean get() = !movingByFeel.isNaN()

    /** What the vibration said at the last stop check, for the log. */
    var lastStillness = Stillness.UNKNOWN
        private set

    private var mountCheckTime = Double.NaN
    private var mountCheckSpeed = 0.0
    private var mountMismatches = 0
    private var peaksBeforeMismatch = Peaks()

    fun onGyro(time: Double, gyro: Vec3) {
        // One bad reading would otherwise poison every estimate that follows it.
        if (!time.isFinite() || !gyro.isFinite) return
        now = max(now, time)
        rawGyro = gyro
        val previous = lastGyroTime
        lastGyroTime = time
        val up = gravityUp ?: return
        if (previous.isNaN()) return
        val dt = time - previous
        if (dt <= 0.0 || dt > MAX_SENSOR_GAP) return
        // World "up" is fixed, so in the rotating phone frame it turns the opposite way.
        gravityUp = (up + (up cross (gyro - gyroBias)) * dt).normalized()
    }

    fun onAccel(time: Double, force: Vec3) {
        if (!time.isFinite() || !force.isFinite) return
        if (feltSince.isNaN()) {
            feltSince = time
            now = time
        }
        now = max(now, time)
        val previous = lastAccelTime
        lastAccelTime = time
        val dt = if (previous.isNaN()) 0.0 else time - previous
        val validDt = dt > 0.0 && dt <= MAX_SENSOR_GAP

        val up = gravityUp
        val fwd = forward
        if (validDt) {
            val motion = up?.let { force - it * gravityMagnitude }
            // A hand's movements say nothing about the car's, so GPS alone carries the speed meanwhile.
            val forwardAccel = if (fwd != null && motion != null && !inHand && !mountUnchecked) motion dot fwd else null
            speedFilter.predict(dt, forwardAccel)
            if (motion != null) smoothAndTrackPeaks(motion, dt)
        }

        // A running engine shakes the phone far faster than a car moves, so measure stillness without it.
        val calmAlpha = if (validDt) 1.0 - exp(-dt * CALM_RATE) else 1.0
        val calm = calmForce?.let { it + (force - it) * calmAlpha } ?: force
        calmForce = calm
        calmGyro += (rawGyro - calmGyro) * calmAlpha

        history.add(time, force, rawGyro, speedFilter.speed - speedFilter.cumulativeCorrection, calm, calmGyro, speedFilter.integral)

        if (time - lastHandCheck >= HAND_CHECK_INTERVAL) {
            lastHandCheck = time
            checkHand(time)
        }
        if (time - lastStopCheck >= STOP_CHECK_INTERVAL) {
            lastStopCheck = time
            checkStopped(time)
        }
    }

    /**
     * Notices the phone being picked up or moved within a fraction of a second. A hand
     * turns the phone far faster than a car turns: measured on a real drive, about
     * 1.2 rad/s of wobble in a hand against under 0.06 in a mount, even through turns.
     */
    private fun checkHand(time: Double) {
        val w = history.window(time - HAND_WINDOW_SECONDS, time) ?: return
        val shaking = w.gyroStd > HAND_GYRO_STD
        if (shaking) lastShake = time
        val up = mountUp
        val tracked = gravityUp
        val tilted = !mountUnchecked && up != null && tracked != null && angleBetween(up, tracked) > MOUNT_MOVED_RADIANS
        val settling = time - lastShake < HAND_SETTLE_SECONDS

        if (!inHand && (shaking || tilted)) {
            inHand = true
            // The first moments of handling got through before it was noticed.
            peaks = olderPeaks
            peaksBeforeMismatch = olderPeaks
            peakSignal = null
            smoothedAccel = null
            straightRun.clear()
        }
        if (inHand && !settling) {
            // Put back the same way, the calibration still fits. Turned, it has to be learned again.
            if (tilted) {
                noteCalibrationLoss("put back at a different angle: %.1f deg".format(java.util.Locale.US, Math.toDegrees(angleBetween(up!!, tracked!!))))
                resetMount()
            }
            inHand = false
            smoothedAccel = null
            peakSignal = null
            anchorTime = Double.NaN
            mountCheckTime = Double.NaN
        }

        if (!inHand && time - lastPeaksCheckpoint >= PEAKS_CHECKPOINT_SECONDS) {
            lastPeaksCheckpoint = time
            olderPeaks = recentPeaks
            recentPeaks = peaks
        }
    }

    fun onSpeedFix(fix: SpeedFix) {
        val reported = fix.speed?.takeIf { it.isFinite() } ?: return
        val isCar = fix.source == FixSource.CAR
        if (!isCar) {
            gpsHorizontalAccuracy = fix.horizontalAccuracy
            gpsSpeedAccuracy = fix.speedAccuracy
        }
        // Trust the fix's own timestamp unless it's clearly on a different clock.
        val stamped = if (!fix.time.isFinite() || fix.time < now - MAX_FIX_AGE || fix.time > now + MAX_FIX_LEAD) now else fix.time

        // Each source reports a little late; once that delay is measured, the reading goes where it belongs.
        val timing = if (isCar) carTiming else gpsTiming
        // While the angle looks wrong, the phone's side of the comparison is wrong too.
        if (phoneSpeedKnown() && mountMismatches == 0) timing.add(stamped, reported, ::phoneSpeedAt) else timing.breakChain()
        val fixTime = stamped - (timing.lag ?: 0.0)
        // Part of what happened between two speed readings teaches nothing if the phone only felt the rest of it.
        val felt = fixTime >= feltSince

        val wokeUp = !isCar && gpsAtZero && reported >= GPS_WAKE_SPEED && lastStillness != Stillness.PARKED && !inHand
        if (!isCar) gpsAtZero = reported < GPS_ZERO_SPEED

        val measured: Double
        if (isCar) {
            carScale.addCar(fixTime, reported)
            measured = reported * carScale.factor
            lastCarFix = stamped
        } else {
            measured = reported
            val car = carScale.addGps(fixTime, reported, fix.speedAccuracy)
            car?.let { gpsTrust.add(reported, it, fix.speedAccuracy) }
            lastGpsCheck = GpsCheck(
                time = fixTime,
                gpsSpeed = reported,
                gpsAccuracy = fix.speedAccuracy,
                carSpeed = car,
                estimate = (history.speedAt(fixTime)?.plus(speedFilter.cumulativeCorrection)) ?: speedFilter.speed,
                gpsLag = timing.lag,
            )
            // With the car's own speed coming in, GPS is compared and learned from, not shown.
            if (stamped - lastCarFix <= CAR_FRESH_SECONDS) return
        }
        val reportedSigma = fix.speedAccuracy?.takeIf { it > 0.0 && it.isFinite() }
        // A phone's own figure for its GPS can be far too modest; what has been measured counts instead.
        val sigma = when {
            reportedSigma == null -> DEFAULT_GPS_SIGMA
            isCar -> reportedSigma
            else -> gpsTrust.sigma(reportedSigma)
        }
        if (sigma > MAX_GPS_SIGMA) return
        if (!isCar && gpsAtZero && !movingByFeel.isNaN()) {
            // GPS is alive but still asleep after the stop, and the phone knows better.
            lastUsableFix = fix.copy(time = stamped)
            return
        }
        if (wokeUp) {
            // The jump is GPS catching up, not a push of the car: nothing may be learned from it.
            anchorTime = Double.NaN
            mountCheckTime = Double.NaN
            straightRun.clear()
        }
        if (!inHand && felt && mountWasMoved(fixTime, measured)) {
            resetMount()
            peaks = peaksBeforeMismatch
            speedFilter.restartFrom(measured, max(sigma, MIN_GPS_SIGMA))
        }
        val predicted = history.speedAt(fixTime)?.plus(speedFilter.cumulativeCorrection)

        val accepted = speedFilter.update(measured, max(sigma, MIN_GPS_SIGMA), predicted ?: speedFilter.speed, certain = wokeUp)
        if (!accepted) return
        now = max(now, fixTime)
        // Kept with the time it was stamped, not moved back by its delay, as this says how fresh it is.
        lastUsableFix = fix.copy(time = stamped, speed = measured)
        // Whatever the sensors felt in a hand would teach the wrong axes.
        if (inHand || !felt) {
            anchorTime = Double.NaN
            return
        }
        learnFromFix(fixTime, measured)
    }

    /** Forget the phone's position in the car and start again. Peaks are kept. */
    fun requestCalibration() {
        resetMount()
        stopped = false
        lastStopCheck = Double.NEGATIVE_INFINITY
    }

    fun resetPeaks() {
        peaks = Peaks()
        rememberPeaksAsSafe()
    }

    private fun rememberPeaksAsSafe() {
        peaksBeforeMismatch = peaks
        recentPeaks = peaks
        olderPeaks = peaks
    }

    /** Whether the phone's angle was worked out on this drive, rather than loaded with a car. */
    val angleFromThisDrive: Boolean get() = forwardFromThisDrive && !inHand

    fun mountCalibration(): MountCalibration? = mountUp?.let { MountCalibration(it, forward) }

    fun currentPeaks(): Peaks = peaks

    /** Loads what was learned about this phone's GPS on earlier runs. */
    fun loadGpsTrust(saved: GpsTrust.Saved?) {
        gpsTrust = GpsTrust(saved)
    }

    fun gpsTrust(): GpsTrust.Saved = gpsTrust.saved()

    /** What the phone's reported GPS accuracy is multiplied by, and whether it has been measured yet. */
    fun gpsTrustScale(): Pair<Double, Boolean> = gpsTrust.scale to gpsTrust.learned

    /**
     * Switches to a saved car's calibration and peaks. The calibration is only a
     * starting point: it's compared with what the phone feels before anything is shown
     * from it, and a phone turned differently is corrected by fresh forward learning.
     * Choosing a car doesn't move the phone, so an angle worked out on this drive stays.
     */
    fun loadCar(mount: MountCalibration?, savedPeaks: Peaks, learned: LearnedCar = LearnedCar()) {
        if (!angleFromThisDrive) {
            resetMount()
            mountUp = mount?.up
            gravityUp = mount?.up
            forward = mount?.forward
            mountUnchecked = mount != null
            stopped = false
        }
        stillnessModel = StillnessModel(learned.stillness)
        carTiming = SourceTiming(learned.carLag)
        gpsTiming = SourceTiming(learned.gpsLag)
        carScale = SpeedScale(learned.carScale)
        lastStillness = Stillness.UNKNOWN
        peaks = savedPeaks
        rememberPeaksAsSafe()
        peakSignal = null
        lastStopCheck = Double.NEGATIVE_INFINITY
    }

    /** The app is back after a break, in which the phone may have been moved: its angle is compared again first. */
    fun resume() {
        mountUnchecked = mountUp != null
        smoothedAccel = null
        peakSignal = null
    }

    /**
     * The phone is being put in its place, and its readings stop until it is there. What it felt last says nothing
     * about where it will sit, so its angle is compared again first, as after a break. Speed goes on from GPS or
     * the car alone; see [passTime].
     */
    fun setAside() {
        forgetLastMoments()
        feltSince = Double.NaN
        history.clear()
        stopped = false
        mountCheckTime = Double.NaN
        parkedSince = Double.NaN
        lastStillness = Stillness.UNKNOWN
        inHand = false
        lastShake = Double.NEGATIVE_INFINITY
        mountUnchecked = mountUp != null
        // Taken out of its place, it may be put in another car next.
        forwardFromThisDrive = false
    }

    /** Moves the clock on to [time] while the phone is set aside, as its readings do otherwise. */
    fun passTime(time: Double) {
        if (time <= now) return
        speedFilter.predict(time - now, null)
        now = time
    }

    fun snapshot(): TelemetrySnapshot {
        val up = mountUp
        val fwd = forward
        val motion = smoothedAccel?.takeIf { !inHand && !mountUnchecked }
        val longitudinal: Double?
        val lateral: Double?
        val total: Double?
        if (up != null && fwd != null && motion != null) {
            val left = up cross fwd
            longitudinal = (motion dot fwd) / STANDARD_GRAVITY
            lateral = (motion dot left) / STANDARD_GRAVITY
            total = motion.perpendicularTo(up).norm / STANDARD_GRAVITY
        } else {
            longitudinal = null
            lateral = null
            total = if (up != null && motion != null) {
                motion.perpendicularTo(up).norm / STANDARD_GRAVITY
            } else {
                null
            }
        }

        val source = speedSource()
        return TelemetrySnapshot(
            speedMps = when (source) {
                SpeedSource.LIVE, SpeedSource.ESTIMATED -> speedFilter.speed
                SpeedSource.STOPPED -> 0.0
                SpeedSource.ACQUIRING, SpeedSource.NO_SIGNAL -> null
            },
            speedSource = source,
            speedSigmaMps = when {
                !speedFilter.initialized -> null
                // With no readings coming in, the doubt really does keep growing.
                source == SpeedSource.ESTIMATED -> speedFilter.sigma
                else -> speedFilter.sigmaAtReading
            },
            calibration = when {
                up == null -> CalibrationState.WAITING_FOR_STOP
                fwd == null -> CalibrationState.LEARNING_FORWARD
                else -> CalibrationState.READY
            },
            learningProgress = learner.progress,
            longitudinalG = longitudinal,
            lateralG = lateral,
            totalG = total,
            peaks = peaks,
            stopped = stopped,
            gpsSpeedAccuracyMps = gpsSpeedAccuracy,
            gpsHorizontalAccuracyM = gpsHorizontalAccuracy,
            phoneInHand = inHand,
        )
    }

    private fun speedSource(): SpeedSource {
        val fix = lastUsableFix ?: return SpeedSource.ACQUIRING
        if (stopped) return SpeedSource.STOPPED
        val age = now - fix.time
        return when {
            age <= LIVE_SECONDS -> SpeedSource.LIVE
            forward != null && !feltSince.isNaN() && age <= MAX_ESTIMATE_SECONDS &&
                speedFilter.sigma <= MAX_ESTIMATE_SIGMA -> SpeedSource.ESTIMATED
            else -> SpeedSource.NO_SIGNAL
        }
    }

    private fun smoothAndTrackPeaks(motion: Vec3, dt: Double) {
        // Two cascaded one-pole filters: copes with uneven sensor timing and rejects vibration.
        val alpha = 1.0 - exp(-dt * SMOOTHING_RATE)
        if (smoothedAccel == null) {
            smoothing1 = motion
            smoothing2 = motion
        }
        smoothing1 += (motion - smoothing1) * alpha
        smoothing2 += (smoothing1 - smoothing2) * alpha
        smoothedAccel = smoothing2

        // A pothole or a shaky mount lasts a moment, while a car's real forces build over a few tenths of a second.
        val peakAlpha = 1.0 - exp(-dt * PEAK_SMOOTHING_RATE)
        val held = peakSignal?.let { it + (smoothing2 - it) * peakAlpha } ?: smoothing2
        peakSignal = held

        if (inHand || mountUnchecked) return
        val up = mountUp ?: return
        val fwd = forward ?: return
        val longitudinal = (held dot fwd) / STANDARD_GRAVITY
        val lateral = (held dot (up cross fwd)) / STANDARD_GRAVITY
        peaks = Peaks(
            accel = max(peaks.accel, longitudinal),
            brake = max(peaks.brake, -longitudinal),
            left = max(peaks.left, lateral),
            right = max(peaks.right, -lateral),
        )
    }

    private fun checkStopped(time: Double) {
        val wasStopped = stopped
        try {
            decideStopped(time)
        } finally {
            if (wasStopped && !stopped) settleMountAfterStop()
        }
        if (mountUnchecked && !inHand) checkSavedMount(time)
    }

    /**
     * Compares a saved angle with what the phone feels now. An old one shown unchecked put
     * 0.7 G on the screen at walking pace, and wrote a brake peak of 0.98 G in a parked car.
     */
    private fun checkSavedMount(time: Double) {
        val up = mountUp ?: return
        val w = history.window(time - SAVED_MOUNT_WINDOW_SECONDS, time) ?: return
        if (w.spanSeconds < STOP_WINDOW_SECONDS * 0.8) return
        val off = angleBetween(up, w.meanForce.normalized())
        if (off > MOUNT_MOVED_RADIANS) {
            noteCalibrationLoss("the saved angle doesn't fit: %.1f deg".format(java.util.Locale.US, Math.toDegrees(off)))
            resetMount()
            return
        }
        mountUnchecked = false
        // The gyroscope turned it with the phone, which may have been in a hand since.
        gravityUp = up
        smoothedAccel = null
        peakSignal = null
    }

    private fun decideStopped(time: Double) {
        val w = history.window(time - STOP_WINDOW_SECONDS, time)
        if (w == null || w.spanSeconds < STOP_WINDOW_SECONDS * 0.8) {
            stopped = false
            return
        }

        val fix = lastUsableFix
        val gpsFresh = fix != null && time - fix.time <= GPS_FRESH_SECONDS
        val fromGps = fix?.source != FixSource.CAR
        val still = stillnessModel.classify(w.forceStd, w.gyroStd)
        lastStillness = still
        if (still != Stillness.PARKED) parkedSince = Double.NaN else if (parkedSince.isNaN()) parkedSince = time
        // A smooth moment while rolling can look parked briefly; a parked car stays that way.
        val parkedForAWhile = !parkedSince.isNaN() && time - parkedSince >= PARKED_HOLD_SECONDS
        if (stillMovingByFeel(time, parkedForAWhile) || (gpsFresh && fromGps && pullsAway(time))) {
            stopped = false
            return
        }
        if (gpsFresh) learnStillness(time, w, fix!!)

        // A car on a smooth road can feel still, so the measured speed has the final say when it's
        // available. The exception: a small GPS speed while this car's learned vibration says
        // parked, as receivers report several km/h standing still.
        if (gpsFresh && fix!!.speed!! > GPS_STOPPED_SPEED) {
            val gpsDrift = fromGps && parkedForAWhile && fix.speed!! <= MAX_PARKED_GPS_SPEED
            if (!gpsDrift) {
                stopped = false
                return
            }
        }
        // Only "parked" overrules GPS. A "rolling" verdict once also ended stops early, but it
        // came up at real stops too, and on a real drive it fought GPS ten times a second.

        // Without GPS, a smooth road can feel still, so the car must also have slowed down to count as stopped.
        if (!gpsFresh && speedFilter.initialized && speedFilter.speed > GPS_STOPPED_SPEED) {
            stopped = false
            return
        }

        // With GPS also saying stopped, allow a rough idle, and only rule out someone moving the phone.
        // Harder to leave than to enter, so readings near a limit can't flip the state back and forth.
        val hold = if (stopped) STOP_RELEASE_FACTOR else 1.0
        val forceLimit = (if (gpsFresh) STOP_FORCE_STD else STOP_FORCE_STD_NO_GPS) * hold
        val gyroLimit = (if (gpsFresh) STOP_GYRO_STD else STOP_GYRO_STD_NO_GPS) * hold
        val turning = (w.meanGyro - gyroBias).norm
        stopped = w.forceStd < forceLimit && w.gyroStd < gyroLimit && turning < STOP_GYRO_MEAN * hold
        if (stopped) onStopped(time, w)
    }

    /**
     * Notices the car pulling away while GPS still says 0. After a stop, GPS held 0 for up to
     * 5 s in the logs, and once jumped from it straight to 28 km/h. The push is measured against how the
     * phone sat while the car stood, with any tilt since then, which the gyroscope sees, taken
     * out: someone getting in rocks the car, but doesn't push it forward for a second.
     */
    private fun pullsAway(time: Double): Boolean {
        val push = if (gpsAtZero && !inHand && !mountUnchecked) pushFromRest(time) else null
        if (push == null || push.forward < max(MIN_PULL_AWAY_PUSH, push.swing * PUSH_OVER_SWING) || push.forward < push.total * MIN_FORWARD_SHARE) {
            pushedChecks = 0
            return false
        }
        if (++pushedChecks < PULL_AWAY_CHECKS) return false
        pushedChecks = 0
        movingByFeel = time
        // Meanwhile the start of the push was being taken for a tilt.
        gravityUp = push.up
        speedFilter.restartFrom(max(push.gainedSpeed, 0.0), PULL_AWAY_SIGMA)
        return true
    }

    /** What the phone has felt since the car stood still, against [swing], the most it felt while standing. */
    private class Push(val forward: Double, val total: Double, val swing: Double, val gainedSpeed: Double, val up: Vec3)

    private fun pushFromRest(time: Double): Push? {
        val fwd = forward ?: return null
        // Without a gyroscope, a tilt can't be told from a push.
        if (lastGyroTime.isNaN() || time - lastGyroTime > MAX_SENSOR_GAP) return null
        // The last second is what's being judged, so it isn't part of the rest.
        val rest = restDown.filter { it.first <= time - PUSH_SECONDS }
        if (rest.size < MIN_REST_CHECKS || time - rest.last().first > MAX_REST_AGE_SECONDS) return null
        val down = rest.fold(Vec3.ZERO) { sum, it -> sum + it.second }.normalized()
        val end = rest.last().first
        // Each check is itself an average over the window before it.
        val middle = (rest.first().first - STOP_WINDOW_SECONDS + end) / 2
        val turnRate = (history.window(middle, time) ?: return null).meanGyro - gyroBias
        fun upAt(at: Double) = (down + (down cross turnRate) * (at - middle)).normalized()
        fun motion(from: Double) = history.window(from, time)?.let { it.meanForce - upAt((from + time) / 2) * gravityMagnitude }
        val now = motion(time - PUSH_SECONDS) ?: return null
        val since = motion(end) ?: return null
        return Push(
            forward = now dot fwd,
            total = now.perpendicularTo(down).norm,
            swing = rest.maxOf { abs((it.second - down) dot fwd) } * gravityMagnitude,
            gainedSpeed = (since dot fwd) * (time - end),
            up = upAt(time),
        )
    }

    /** Whether the car still moves by feel: until GPS wakes up, the car slows down again, or it has gone on too long to be true. */
    private fun stillMovingByFeel(time: Double, parked: Boolean): Boolean {
        val since = time - movingByFeel
        if (since.isNaN()) return false
        val over = !gpsAtZero || inHand || parked || forward == null || since > MAX_FEEL_SECONDS ||
            (since > PUSH_SECONDS && speedFilter.speed < GPS_STOPPED_SPEED)
        if (over) movingByFeel = Double.NaN
        return !over
    }

    /**
     * Notices a phone that moved while the car was moving, which the check at a stop
     * can't see. The car's speed says how hard it's really accelerating, so a large,
     * lasting disagreement with the sensors means the saved axes no longer fit.
     */
    private fun mountWasMoved(fixTime: Double, measured: Double): Boolean {
        val previousTime = mountCheckTime
        if (!previousTime.isNaN() && fixTime - previousTime < MIN_ANCHOR_SPACING) return false
        val previousSpeed = mountCheckSpeed
        mountCheckTime = fixTime
        mountCheckSpeed = measured
        val up = mountUp
        val tracked = gravityUp
        val interval = fixTime - previousTime
        val averageSpeed = (measured + previousSpeed) / 2
        if (up == null || tracked == null || previousTime.isNaN() || interval > MAX_ANCHOR_SPACING ||
            averageSpeed < MIN_LEARNING_SPEED
        ) {
            mountMismatches = 0
            peaksBeforeMismatch = peaks
            return false
        }
        val w = history.window(previousTime, fixTime) ?: return false
        val speedChangeRate = (measured - previousSpeed) / interval
        val turnAccel = averageSpeed * ((w.meanGyro - gyroBias) dot tracked)
        val motion = w.meanForce - tracked * gravityMagnitude
        val fwd = forward
        val unexplained = if (fwd != null) {
            (motion - fwd * speedChangeRate - (up cross fwd) * turnAccel).norm
        } else {
            motion.norm - hypot(speedChangeRate, turnAccel)
        }
        val tilt = angleBetween(up, tracked)
        val mismatch = unexplained > MAX_UNEXPLAINED_ACCEL || tilt > MOUNT_MOVED_RADIANS
        if (!mismatch) {
            mountMismatches = 0
            peaksBeforeMismatch = peaks
            return false
        }
        mountMismatches++
        if (mountMismatches < MOUNT_MISMATCHES_NEEDED) return false
        mountMismatches = 0
        noteCalibrationLoss(
            "sensors disagree with speed: unexplained=%.2f m/s2 tilt=%.1f deg speed=%.1f km/h rate=%.2f turn=%.2f forwardKnown=%s".format(
                java.util.Locale.US, unexplained, Math.toDegrees(tilt), averageSpeed * 3.6, speedChangeRate, turnAccel, fwd != null,
            ),
        )
        return true
    }

    /** Teaches the car's parked and rolling vibration from moments a trusted speed says which it is. */
    private fun learnStillness(time: Double, w: WindowStats, fix: SpeedFix) {
        if (inHand || time - lastStillnessLearned < STILLNESS_LEARN_SECONDS) return
        val speed = fix.speed ?: return
        val parked = when (fix.source) {
            // The car's own speed is the best judge; it reads whole km/h, so 0 is a true stop.
            FixSource.CAR -> when {
                speed == 0.0 -> true
                speed in CAR_ROLLING_LEARN_RANGE -> false
                else -> null
            }
            // GPS only when it's clear-cut: zero and sure of itself, or well above the speeds it imagines.
            FixSource.GPS -> {
                val accuracy = fix.speedAccuracy ?: Double.MAX_VALUE
                when {
                    speed < GPS_PARKED_LEARN_SPEED && accuracy <= GPS_PARKED_LEARN_ACCURACY -> true
                    speed in GPS_ROLLING_LEARN_RANGE && accuracy <= GPS_ROLLING_LEARN_ACCURACY -> false
                    else -> null
                }
            }
        } ?: return
        lastStillnessLearned = time
        if (parked) stillnessModel.learnParked(w.forceStd, w.gyroStd) else stillnessModel.learnRolling(w.forceStd, w.gyroStd)
    }

    private fun phoneSpeedKnown() = mountUp != null && forward != null && !inHand && speedFilter.initialized

    private fun phoneSpeedAt(time: Double): Double? = history.integralAt(time)

    /** How many times calibration has been thrown away, and why the last time, for the log. */
    var calibrationLosses = 0
        private set
    var lastCalibrationLoss: String? = null
        private set

    private fun noteCalibrationLoss(reason: String) {
        calibrationLosses++
        lastCalibrationLoss = reason
    }

    /** What's been learned about this car beyond its mount, to save with it. */
    fun learnedCar() = LearnedCar(
        stillness = stillnessModel.stats,
        carLag = carTiming.lag,
        gpsLag = gpsTiming.lag,
        carScale = carScale.learned ?: carScale.factor.takeIf { it != 1.0 },
    )

    /** One line on everything learned so far, for the debug log. */
    fun learningSummary(): String =
        "still={${stillnessModel.describe()}} now=$lastStillness obd={${carTiming.describe()}} " +
            "gps={${gpsTiming.describe()}} scale=%.4f learned=%s samples=%d gpsTrust=%.3f learned=%s samples=%d".format(
                java.util.Locale.US,
                carScale.factor,
                carScale.learned != null,
                carScale.sampleCount,
                gpsTrust.scale,
                gpsTrust.learned,
                gpsTrust.sampleCount,
            )

    private fun onStopped(time: Double, w: WindowStats) {
        val measuredUp = w.meanForce.normalized()
        gravityMagnitude += (w.meanForce.norm - gravityMagnitude) * STOPPED_BLEND
        // Android's gyroscope is already calibrated, so what's left of its bias is tiny. A bigger
        // mean is the car creeping round while GPS still reads 0, as when leaving a parking
        // spot; taken as bias, it tilted "down" 20 degrees within a minute of driving.
        if (w.meanGyro.norm <= MAX_GYRO_BIAS) gyroBias += (w.meanGyro - gyroBias) * STOPPED_BLEND

        val up = mountUp
        if (up == null || angleBetween(up, measuredUp) > MOUNT_MOVED_RADIANS) {
            if (up != null) {
                noteCalibrationLoss("tilted at a stop: %.1f deg".format(java.util.Locale.US, Math.toDegrees(angleBetween(up, measuredUp))))
            }
            resetMount()
            mountUp = measuredUp
            gravityUp = measuredUp
        } else {
            gravityUp = if (mountUnchecked) measuredUp else (gravityUp!! + (measuredUp - gravityUp!!) * STOPPED_BLEND).normalized()
            if (mountUnchecked) {
                mountUnchecked = false
                smoothedAccel = null
                peakSignal = null
            }
            // Kept for when the stop ends; see settleMountAfterStop.
            stopRecent.addLast(time to measuredUp)
            while (stopRecent.first().first < time - STOP_END_DISCARD_SECONDS) {
                stopSettledSum += stopRecent.removeFirst().second * STOP_CHECK_INTERVAL
                stopSettledSeconds += STOP_CHECK_INTERVAL
            }
        }
        restDown.addLast(time to measuredUp)
        while (time - restDown.first().first > REST_SECONDS + PUSH_SECONDS) restDown.removeFirst()
        speedFilter.updateStopped()
    }

    /**
     * A phone put back a little differently, or a saved car's angle from another day: the
     * car's axes settle on what the stop measured, forward turning with "down", rather than
     * staying off by up to the 20 degrees that count as moved for the whole drive. The
     * stop's last moments are left out, as the car may already be pulling away before its
     * speed shows it, and a longer stop counts for more than a short one.
     */
    private fun settleMountAfterStop() {
        val up = mountUp
        val seconds = stopSettledSeconds
        val measured = stopSettledSum.normalized()
        stopRecent.clear()
        stopSettledSum = Vec3.ZERO
        stopSettledSeconds = 0.0
        if (up == null || seconds <= 0.0 || angleBetween(up, measured) > MOUNT_MOVED_RADIANS) return
        val weight = min(seconds / STOP_SETTLE_SECONDS, 1.0)
        val settled = (up + (measured - up) * weight).normalized()
        forward = forward?.let { rotateWith(it, up, settled) }
        mountUp = settled
    }

    private fun resetMount() {
        mountUp = null
        gravityUp = null
        forward = null
        mountUnchecked = false
        forwardFromThisDrive = false
        // What the phone felt with a wrong angle would teach a false delay: it once came out at 1.7 s.
        carTiming.forgetReadings()
        gpsTiming.forgetReadings()
        learner.reset()
        forgetLastMoments()
    }

    /** Drops what the phone felt lately and hasn't been drawn a conclusion from yet. */
    private fun forgetLastMoments() {
        restDown.clear()
        pushedChecks = 0
        movingByFeel = Double.NaN
        anchorTime = Double.NaN
        smoothedAccel = null
        peakSignal = null
        straightRun.clear()
        stopRecent.clear()
        stopSettledSum = Vec3.ZERO
        stopSettledSeconds = 0.0
        mountMismatches = 0
    }

    /**
     * The direction of gravity from the latest few seconds of driving, or null.
     *
     * Over any stretch the car's average push along its length is exactly its change of
     * speed divided by the time, whatever happened in between, so speeding up and braking
     * cancel out and the speed readings say how much is left. Likewise its average push
     * across is the speed times its overall change of heading, which the gyroscope gives,
     * so a bend one way and then the other cancel too. The average force over a stretch
     * whose speed and heading changed little overall is therefore gravity, to about a
     * degree, without waiting for a stop or a steady straight road (which whole-km/h car
     * readings rarely show from one second to the next anyway).
     */
    private fun straightGravity(w: WindowStats, interval: Double, startSpeed: Double, endSpeed: Double): Vec3? {
        val averageSpeed = (startSpeed + endSpeed) / 2
        val turn = w.meanGyro - gyroBias
        // Too slow to read the speed well, or turning faster than a car does: start again.
        if (averageSpeed < MIN_LEARNING_SPEED || turn.norm > MAX_RUN_ROTATION) {
            straightRun.clear()
            return null
        }
        val piece = StraightPiece(interval, w.meanForce * interval, turn * interval, startSpeed, endSpeed)
        // A phone moved within the stretch would average two angles into neither, so a jump
        // in angle drops everything before it. Hard cornering tilts the force from the
        // stretch's average by up to about 30 degrees, so only more than that counts.
        // The piece that showed the jump may hold some of each angle, so it goes too.
        if (straightRun.isNotEmpty()) {
            val runDirection = straightRun.fold(Vec3.ZERO) { sum, p -> sum + p.forceTimesSeconds }.normalized()
            if (angleBetween(runDirection, w.meanForce.normalized()) > MAX_RUN_JUMP_RADIANS) {
                straightRun.clear()
                return null
            }
        }
        straightRun.addLast(piece)
        var total = straightRun.sumOf { it.seconds }
        while (total > MAX_STRAIGHT_RUN_SECONDS) total -= straightRun.removeFirst().seconds

        // The longest stretch ending now that changed speed and heading little overall: the
        // longer, the more the road's small bumps and sways average out.
        var seconds = 0.0
        var force = Vec3.ZERO
        var heading = Vec3.ZERO
        var speedSum = 0.0
        var best: Vec3? = null
        for (i in straightRun.indices.reversed()) {
            val p = straightRun[i]
            seconds += p.seconds
            force += p.forceTimesSeconds
            heading += p.turnTimesSeconds
            speedSum += (p.startSpeed + p.endSpeed) / 2 * p.seconds
            if (seconds < MIN_STRAIGHT_RUN_SECONDS) continue
            val alongPush = abs(endSpeed - p.startSpeed) / seconds
            val sidePush = speedSum / seconds * heading.norm / seconds
            if (alongPush <= MAX_STRAIGHT_SPEED_CHANGE_RATE && sidePush <= MAX_STRAIGHT_SIDE_PUSH) best = force * (1.0 / seconds)
        }
        val gravity = best ?: return null
        if (abs(gravity.norm - gravityMagnitude) > MAX_GRAVITY_ERROR) return null
        return gravity.normalized()
    }

    private fun learnFromFix(fixTime: Double, measured: Double) {
        val previousAnchor = anchorTime
        if (!previousAnchor.isNaN() && fixTime - previousAnchor < MIN_ANCHOR_SPACING) return
        val previousSpeed = anchorSpeed
        anchorTime = fixTime
        anchorSpeed = measured
        val interval = fixTime - previousAnchor
        // A gap breaks the straight run: what happened in it is unknown.
        if (previousAnchor.isNaN() || interval > MAX_ANCHOR_SPACING) {
            straightRun.clear()
            return
        }

        val w = history.window(previousAnchor, fixTime) ?: return
        val speedChangeRate = (measured - previousSpeed) / interval
        val averageSpeed = (measured + previousSpeed) / 2
        val gravityFromStraight = straightGravity(w, interval, previousSpeed, measured)
        val up = mountUp
        val tracked = gravityUp
        if (up == null || tracked == null) {
            gravityFromStraight?.let {
                mountUp = it
                gravityUp = it
            }
            return
        }
        // Until forward is known nothing else corrects the gyroscope's slow drift, which
        // otherwise adds up to a false "the phone was moved" within a few minutes.
        if (forward == null && gravityFromStraight != null) {
            val blend = min(interval / GRAVITY_CORRECTION_SECONDS, 1.0)
            gravityUp = (tracked + (gravityFromStraight - tracked) * blend).normalized()
        }
        if (averageSpeed < MIN_LEARNING_SPEED) return
        val yawRate = (w.meanGyro - gyroBias) dot up
        val turnAccel = averageSpeed * yawRate

        val motion = (w.meanForce - tracked * gravityMagnitude).perpendicularTo(up)
        if (abs(speedChangeRate) >= MIN_LEARNING_RATE && abs(yawRate) < MAX_LEARNING_YAW_RATE) {
            learner.add(speedChangeRate, motion)
        } else if (abs(turnAccel) >= MIN_LEARNING_TURN && abs(speedChangeRate) < abs(turnAccel)) {
            // A left turn pushes toward the car's left, and left crossed with up is forward.
            learner.add(turnAccel, motion cross up)
        }
        learner.estimate(up)?.let {
            forward = it
            forwardFromThisDrive = true
        }

        val fwd = forward ?: return
        val expectedMotion = fwd * speedChangeRate + (up cross fwd) * (averageSpeed * yawRate)
        val gravityOnly = w.meanForce - expectedMotion
        if (abs(gravityOnly.norm - gravityMagnitude) > MAX_GRAVITY_ERROR) return
        val blend = min(interval / GRAVITY_CORRECTION_SECONDS, 1.0)
        gravityUp = (tracked + (gravityOnly.normalized() - tracked) * blend).normalized()
    }

    private fun angleBetween(a: Vec3, b: Vec3) = acos((a dot b).coerceIn(-1.0, 1.0))

    /** [v] turned by the smallest rotation that takes unit vector [from] to [to]. */
    private fun rotateWith(v: Vec3, from: Vec3, to: Vec3): Vec3 {
        val axis = from cross to
        val sin = axis.norm
        if (sin < 1e-9) return v
        val k = axis * (1.0 / sin)
        val cos = from dot to
        // Rodrigues' formula.
        return (v * cos + (k cross v) * sin + k * ((k dot v) * (1 - cos))).normalized()
    }

    private companion object {
        const val MAX_SENSOR_GAP = 0.25

        const val DEFAULT_GPS_SIGMA = 0.5
        const val MIN_GPS_SIGMA = 0.1
        const val MAX_GPS_SIGMA = 3.0
        const val MAX_FIX_AGE = 3.0
        const val MAX_FIX_LEAD = 0.5

        const val GPS_FRESH_SECONDS = 2.0

        /** One reading may go missing before the signal counts as lost, or the status flashes for an instant. */
        const val LIVE_SECONDS = 2.5
        const val MAX_ESTIMATE_SECONDS = 12.0
        const val MAX_ESTIMATE_SIGMA = 3.0

        /** Gives roughly a 3 Hz cutoff through the two cascaded filters, below most mount and engine shake. */
        const val SMOOTHING_RATE = 2 * Math.PI * 3.0 * 1.55

        /** What a peak must get through, on top of the smoothing above. */
        const val PEAK_SMOOTHING_RATE = 2 * Math.PI * 2.0

        const val HAND_CHECK_INTERVAL = 0.1
        const val HAND_WINDOW_SECONDS = 0.5

        /** Between a mount through hard turns (measured under 0.06) and a hand (measured 1.2 and up). */
        const val HAND_GYRO_STD = 0.3

        /** How long the phone must be left alone before readings come back. */
        const val HAND_SETTLE_SECONDS = 2.0
        const val PEAKS_CHECKPOINT_SECONDS = 1.0

        const val STOP_CHECK_INTERVAL = 0.1
        const val STOP_WINDOW_SECONDS = 1.5
        const val CALM_RATE = 2 * Math.PI * 2.0
        const val STOP_FORCE_STD = 0.5
        const val STOP_FORCE_STD_NO_GPS = 0.08
        const val STOP_GYRO_STD = 0.1
        const val STOP_GYRO_STD_NO_GPS = 0.02
        const val STOP_GYRO_MEAN = 0.05
        const val GPS_STOPPED_SPEED = 0.8

        /** GPS says exactly 0 at a stop, and holds it for a while after. */
        const val GPS_ZERO_SPEED = 0.03

        /** About 8 km/h. All 68 jumps from 0 to this or more in the logs were the car really moving. */
        const val GPS_WAKE_SPEED = 2.2

        /** How far back a saved angle is compared: long enough for a pull or a bend not to look like a tilt. */
        const val SAVED_MOUNT_WINDOW_SECONDS = 2.0

        /** A push of 0.05 G over a second, felt three checks in a row, is a car pulling away. */
        const val PUSH_SECONDS = 1.0

        const val REST_SECONDS = 4.0
        const val MIN_REST_CHECKS = 20

        /**
         * And clearly more than the swing felt while standing. At a stop on GPS's word the car may
         * still creep and brake in a queue; that swing raises the bar, or standing still after the
         * brake would feel like a push.
         */
        const val PUSH_OVER_SWING = 1.5
        const val MIN_PULL_AWAY_PUSH = 0.5
        const val PULL_AWAY_CHECKS = 3

        /** A car pulls away forward; a push that is mostly sideways is something else. */
        const val MIN_FORWARD_SHARE = 0.7
        const val PULL_AWAY_SIGMA = 0.5

        /** The gyroscope carries "down" from the stop this long without drifting. */
        const val MAX_REST_AGE_SECONDS = 6.0

        /** GPS held 0 for up to 5 s in the logs. */
        const val MAX_FEEL_SECONDS = 8.0

        /** About 14 km/h. Faster than any GPS drift seen while parked, so it's always believed. */
        const val MAX_PARKED_GPS_SPEED = 4.0
        const val CAR_FRESH_SECONDS = 2.0
        const val PARKED_HOLD_SECONDS = 2.0
        const val STILLNESS_LEARN_SECONDS = 0.5
        val CAR_ROLLING_LEARN_RANGE = 1.0..5.5
        const val GPS_PARKED_LEARN_SPEED = 0.2
        const val GPS_PARKED_LEARN_ACCURACY = 0.5
        val GPS_ROLLING_LEARN_RANGE = 4.0..6.0
        const val GPS_ROLLING_LEARN_ACCURACY = 1.0
        const val STOPPED_BLEND = 0.2

        /** rad/s, about half a degree a second: more than a calibrated gyroscope is ever off at rest. */
        const val MAX_GYRO_BIAS = 0.01

        /** A stop's last moments, left out of the car's angle: the car may be pulling away already. */
        const val STOP_END_DISCARD_SECONDS = 1.5

        /** How long a clean stop must be to move the car's angle all the way to what it measured. */
        const val STOP_SETTLE_SECONDS = 3.0

        /** More than any road slope: if gravity has moved this far, the phone was moved. */
        const val MOUNT_MOVED_RADIANS = 20.0 * Math.PI / 180.0
        const val STOP_RELEASE_FACTOR = 1.5

        /** About 0.25 G that speed changes and turning can't account for. */
        const val MAX_UNEXPLAINED_ACCEL = 2.5
        const val MOUNT_MISMATCHES_NEEDED = 3

        const val MIN_ANCHOR_SPACING = 0.8
        const val MAX_ANCHOR_SPACING = 2.5
        const val MIN_LEARNING_SPEED = 3.0
        const val MIN_LEARNING_RATE = 0.3
        const val MAX_LEARNING_YAW_RATE = 0.06
        const val MIN_LEARNING_TURN = 0.5

        /** More than cornering tilts the force from its average (0.7 G is about 35 degrees): the phone moved. */
        const val MAX_RUN_JUMP_RADIANS = 35.0 * Math.PI / 180.0

        /** Faster than any car turns, rad/s: the phone is being handled. */
        const val MAX_RUN_ROTATION = 0.6

        /** Average push across the car left over a stretch, m/s²: under a degree of error in "down". */
        const val MAX_STRAIGHT_SIDE_PUSH = 0.15

        /** Long enough for whole-km/h readings to pin the overall speed change to under 0.1 m/s². */
        const val MIN_STRAIGHT_RUN_SECONDS = 4.0
        const val MAX_STRAIGHT_RUN_SECONDS = 20.0

        /** Overall speed change over the stretch, m/s²: what's left of it tilts "down" by under a degree. */
        const val MAX_STRAIGHT_SPEED_CHANGE_RATE = 0.15
        const val MAX_GRAVITY_ERROR = 1.0
        const val GRAVITY_CORRECTION_SECONDS = 8.0
    }
}
