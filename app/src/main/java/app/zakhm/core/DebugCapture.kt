package app.zakhm.core

/**
 * Keeps the last few seconds of raw readings and saves them when something odd
 * happens, in the format [DriveLog.replay] reads, so the moment can be played back
 * through the engine later. Holds no position, like every drive log.
 */
class DebugCapture {
    private val lines = ArrayDeque<String>()
    private var lastAccel = -SAMPLE_SPACING_NANOS
    private var lastGyro = -SAMPLE_SPACING_NANOS

    private var pendingReason: String? = null
    private var pendingAt = 0L
    private var lastCapture = Long.MIN_VALUE / 2
    private var captures = 0

    private var wasReady = false
    private var lastSource: SpeedSource? = null
    private var lastStopped: Boolean? = null
    private var wasInHand = false
    private val sourceChanges = ArrayDeque<Long>()
    private val stoppedChanges = ArrayDeque<Long>()

    fun accel(nanos: Long, x: Float, y: Float, z: Float) {
        if (nanos - lastAccel < SAMPLE_SPACING_NANOS) return
        lastAccel = nanos
        add(DriveLog.accel(nanos, x, y, z))
    }

    fun gyro(nanos: Long, x: Float, y: Float, z: Float) {
        if (nanos - lastGyro < SAMPLE_SPACING_NANOS) return
        lastGyro = nanos
        add(DriveLog.gyro(nanos, x, y, z))
    }

    /** A speed fix the engine used, already in [DriveLog] format. */
    fun fix(line: String) = add(line)

    private fun add(line: String) {
        lines.addLast(line)
        if (lines.size > MAX_LINES) lines.removeFirst()
    }

    /** Checks the latest reading for trouble, and returns a finished capture once one is ready to save. */
    fun check(s: TelemetrySnapshot, nowMs: Long): String? {
        reasonIn(s, nowMs)?.let { request(it, nowMs) }
        val reason = pendingReason ?: return null
        // Waits a little, so the capture also shows what happened next.
        if (nowMs - pendingAt < SECONDS_AFTER_MS) return null
        pendingReason = null
        return buildString {
            append("RAW-BEGIN reason=").append(reason).append('\n')
            append(DriveLog.HEADER).append('\n')
            lines.forEach { append(it).append('\n') }
            append("RAW-END\n")
        }
    }

    /** Saves the moment by hand, or for a reason this class can't see for itself. */
    fun request(reason: String, nowMs: Long) {
        if (pendingReason != null || captures >= MAX_CAPTURES || nowMs - lastCapture < MIN_SPACING_MS) return
        pendingReason = reason
        pendingAt = nowMs
        lastCapture = nowMs
        captures++
    }

    private fun reasonIn(s: TelemetrySnapshot, nowMs: Long): String? {
        val ready = s.calibration == CalibrationState.READY
        val lostCalibration = wasReady && !ready
        wasReady = ready
        val pickedUp = s.phoneInHand && !wasInHand
        wasInHand = s.phoneInHand

        if (lastSource != null && s.speedSource != lastSource) sourceChanges.addLast(nowMs)
        lastSource = s.speedSource
        if (lastStopped != null && s.stopped != lastStopped) stoppedChanges.addLast(nowMs)
        lastStopped = s.stopped
        while (sourceChanges.firstOrNull()?.let { nowMs - it > FLICKER_WINDOW_MS } == true) sourceChanges.removeFirst()
        while (stoppedChanges.firstOrNull()?.let { nowMs - it > FLICKER_WINDOW_MS } == true) stoppedChanges.removeFirst()

        val long = kotlin.math.abs(s.longitudinalG ?: 0.0)
        val lat = kotlin.math.abs(s.lateralG ?: 0.0)
        return when {
            pickedUp -> "phone-in-hand"
            lostCalibration -> "calibration-lost"
            long >= HIGH_G || lat >= HIGH_G -> "high-g"
            sourceChanges.size >= FLICKER_CHANGES -> "status-flicker"
            stoppedChanges.size >= FLICKER_CHANGES -> "stopped-flicker"
            else -> null
        }
    }

    private companion object {
        /** 50 readings a second from each sensor, plenty to replay and small enough to upload. */
        const val SAMPLE_SPACING_NANOS = 20_000_000L
        const val MAX_LINES = 2600
        const val SECONDS_AFTER_MS = 5_000L
        const val MIN_SPACING_MS = 3 * 60 * 1000L
        const val MAX_CAPTURES = 12
        const val FLICKER_WINDOW_MS = 30_000L
        const val FLICKER_CHANGES = 6
        const val HIGH_G = 0.7
    }
}
