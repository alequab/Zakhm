package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugCaptureTest {
    private val calm = TelemetrySnapshot(calibration = CalibrationState.READY, longitudinalG = 0.1, lateralG = 0.0)

    @Test
    fun aHighReadingSavesTheMomentAndWhatFollowed() {
        val capture = DebugCapture()
        capture.accel(1_000_000_000, 0f, 0f, 9.8f)
        assertNull(capture.check(calm, 0))
        assertNull(capture.check(calm.copy(longitudinalG = 1.0), 1_000))
        assertNull("waits to see what happens next", capture.check(calm, 3_000))
        capture.accel(5_000_000_000, 0f, 0f, 9.8f)
        val saved = capture.check(calm, 6_000)
        assertNotNull(saved)
        assertTrue(saved!!.startsWith("RAW-BEGIN reason=high-g\n"))
        assertTrue(saved.trimEnd().endsWith("RAW-END"))
        assertEquals(2, saved.lines().count { it.startsWith("A,") })
    }

    @Test
    fun aSavedMomentCanBeReplayedThroughTheEngine() {
        val capture = DebugCapture()
        for (i in 0 until 500) {
            val nanos = 1_000_000_000L + i * 5_000_000L
            capture.accel(nanos, 0f, 0f, 9.8f)
            capture.gyro(nanos, 0f, 0f, 0f)
        }
        capture.fix(DriveLog.car(3_000_000_000, 10f, 0.3f))
        capture.request("test", 0)
        val saved = capture.check(calm, 10_000)!!
        val body = saved.lines().filter { !it.startsWith("RAW-") }.joinToString("\n")
        var events = 0
        DriveLog.replay(body.reader().buffered(), TelemetryEngine()) { events++ }
        // 2.5 s at 50 readings a second from two sensors, plus the one speed fix.
        assertTrue("replayed $events", events in 240..260)
    }

    @Test
    fun capturesAreLimitedSoTheLogCantGrowWithoutEnd() {
        val capture = DebugCapture()
        capture.request("first", 0)
        assertNotNull(capture.check(calm, 6_000))
        capture.request("too soon", 60_000)
        assertNull(capture.check(calm, 70_000))
        capture.request("later", 400_000)
        assertNotNull(capture.check(calm, 406_000))
    }

    @Test
    fun aStatusThatKeepsFlippingIsCaught() {
        val capture = DebugCapture()
        var saved: String? = null
        for (i in 0 until 14) {
            val source = if (i % 2 == 0) SpeedSource.LIVE else SpeedSource.ESTIMATED
            saved = capture.check(calm.copy(speedSource = source), i * 1_000L) ?: saved
        }
        assertTrue(saved!!.startsWith("RAW-BEGIN reason=status-flicker"))
    }

    @Test
    fun losingCalibrationIsCaught() {
        val capture = DebugCapture()
        capture.check(calm, 0)
        capture.check(calm.copy(calibration = CalibrationState.LEARNING_FORWARD), 1_000)
        val saved = capture.check(calm, 7_000)
        assertTrue(saved!!.startsWith("RAW-BEGIN reason=calibration-lost"))
    }
}
