package app.zakhm.core

import kotlin.math.round

/** One use of the app in a few numbers, to find out where it works badly. Never where the car was, how fast, or which car. */
class UsageReport(private val openedMs: Long) {
    private var startedMs: Long? = null
    private var firstSpeedMs: Long? = null
    private var gReadyMs: Long? = null
    private var gLost = 0
    private var gpsLost = 0
    private var swipes = 0
    private var drives = 0
    private var obdConnected: Boolean? = null
    private var obdFailed = 0
    private var source = SpeedInput.PHONE
    private var accuracySum = 0.0
    private var accuracyCount = 0

    private var hadG = false
    private var hadSpeed = false
    private var wasWaiting = false
    private var wasRecording = false
    private var wasObdFailed = false

    /** [obdConnected] is null while no adapter is being tried. */
    fun see(nowMs: Long, s: TelemetrySnapshot, waiting: Boolean, source: SpeedInput, recording: Boolean, obdConnected: Boolean?, obdFailed: Boolean) {
        this.source = source
        if (startedMs == null && !waiting) startedMs = nowMs
        if (wasWaiting && !waiting) swipes++
        wasWaiting = waiting

        val hasSpeed = s.speedSource == SpeedSource.LIVE || s.speedSource == SpeedSource.STOPPED
        if (hasSpeed && firstSpeedMs == null) firstSpeedMs = nowMs
        if (hadSpeed && !hasSpeed && !waiting) gpsLost++
        hadSpeed = hasSpeed
        if (s.speedSource == SpeedSource.LIVE) s.speedSigmaMps?.takeIf { it.isFinite() }?.let {
            accuracySum += it
            accuracyCount++
        }

        if (s.longitudinalG != null && gReadyMs == null) gReadyMs = nowMs
        val hasAngle = s.calibration == CalibrationState.READY
        if (hadG && !hasAngle && !waiting) gLost++
        hadG = hasAngle && !waiting

        if (recording && !wasRecording) drives++
        wasRecording = recording

        if (obdConnected != null) this.obdConnected = this.obdConnected == true || obdConnected
        if (obdFailed && !wasObdFailed) this.obdFailed++
        wasObdFailed = obdFailed
    }

    /** What didn't happen is left out. */
    fun values(nowMs: Long): Map<String, Any> = buildMap {
        put("open_s", seconds(openedMs, nowMs))
        startedMs?.let { put("start_s", seconds(openedMs, it)) }
        firstSpeedMs?.let { put("gps_s", seconds(openedMs, it)) }
        gReadyMs?.let { put("g_s", seconds(startedMs ?: openedMs, it)) }
        put("g_lost", gLost)
        put("gps_lost", gpsLost)
        if (accuracyCount > 0) put("accuracy", round(accuracySum / accuracyCount * 100) / 100)
        put("swipes", swipes)
        put("source", source.name)
        obdConnected?.let {
            put("obd_ok", it)
            put("obd_failed", obdFailed)
        }
        put("drives", drives)
    }

    private fun seconds(from: Long, to: Long) = ((to - from) / 1000).toInt()

    companion object {
        private const val MAX_CRASH = 4000
        private const val MAX_CAUSES = 4
        private const val MAX_FRAMES = 14

        /** Where the app ended, without the messages, which can hold names and addresses. */
        fun crash(error: Throwable): String =
            generateSequence(error) { it.cause }.take(MAX_CAUSES).joinToString("\ncaused by ") { cause ->
                (listOf(cause.javaClass.name) + cause.stackTrace.take(MAX_FRAMES).map { "at $it" }).joinToString("\n")
            }.take(MAX_CRASH)
    }
}
