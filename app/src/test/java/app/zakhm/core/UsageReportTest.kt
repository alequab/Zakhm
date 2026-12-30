package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageReportTest {
    private val waitingForGps = TelemetrySnapshot(speedSource = SpeedSource.ACQUIRING)
    private val driving = TelemetrySnapshot(speedMps = 12.0, speedSource = SpeedSource.LIVE, speedSigmaMps = 0.4, calibration = CalibrationState.READY, longitudinalG = 0.1)

    private fun UsageReport.at(second: Int, s: TelemetrySnapshot, waiting: Boolean = false, recording: Boolean = false, obd: Boolean? = null, obdFailed: Boolean = false) =
        see(second * 1000L, s, waiting, SpeedInput.OBD, recording, obd, obdFailed)

    @Test
    fun tellsHowLongEachThingTookAndHowOftenItWasLost() {
        val report = UsageReport(0)
        report.at(1, waitingForGps, waiting = true)
        report.at(8, waitingForGps)
        report.at(12, driving.copy(calibration = CalibrationState.LEARNING_FORWARD, longitudinalG = null))
        report.at(30, driving, recording = true)
        report.at(40, driving.copy(speedSource = SpeedSource.ESTIMATED), recording = true)
        report.at(41, driving.copy(speedSource = SpeedSource.NO_SIGNAL), recording = true)
        report.at(45, driving.copy(calibration = CalibrationState.WAITING_FOR_STOP, longitudinalG = null))
        report.at(60, driving, recording = true)
        assertEquals(
            mapOf(
                "open_s" to 90, "start_s" to 8, "gps_s" to 12, "g_s" to 22, "g_lost" to 1, "gps_lost" to 1,
                "accuracy" to 0.4, "swipes" to 1, "source" to "OBD", "drives" to 2,
            ),
            report.values(90_000),
        )
    }

    @Test
    fun whatNeverHappenedIsLeftOut() {
        val report = UsageReport(0)
        report.at(1, waitingForGps, waiting = true)
        val values = report.values(5_000)
        for (key in listOf("start_s", "gps_s", "g_s", "accuracy", "obd_ok", "obd_failed")) assertFalse(key, key in values)
    }

    @Test
    fun anAdapterThatConnectedOnceCountsAsConnected() {
        val report = UsageReport(0)
        report.at(1, driving, obd = false)
        report.at(2, driving, obd = false, obdFailed = true)
        report.at(3, driving, obd = false, obdFailed = true)
        report.at(4, driving, obd = true)
        report.at(5, driving, obd = false, obdFailed = true)
        assertEquals(true, report.values(6_000)["obd_ok"])
        assertEquals(2, report.values(6_000)["obd_failed"])
    }

    @Test
    fun theWaitForTheSwipeIsNotALoss() {
        val report = UsageReport(0)
        report.at(1, driving)
        report.at(2, waitingForGps, waiting = true)
        report.at(3, driving)
        assertEquals(0, report.values(4_000)["g_lost"])
        assertEquals(0, report.values(4_000)["gps_lost"])
        assertEquals(1, report.values(4_000)["swipes"])
    }

    @Test
    fun aCrashSaysWhereButNotWhatItSaid() {
        val text = UsageReport.crash(IllegalStateException("private words", java.io.IOException("AA:BB:CC:DD:EE:FF")))
        assertTrue(text, text.startsWith("java.lang.IllegalStateException\nat app.zakhm.core.UsageReportTest."))
        assertTrue(text, "caused by java.io.IOException" in text)
        assertFalse(text, "private" in text || "AA:BB" in text)
        val endless = Exception().apply { initCause(Exception(this)) }
        assertTrue(UsageReport.crash(endless).length <= 4000)
    }
}
