package app.zakhm

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.CalibrationState
import app.zakhm.core.CarIdentity
import app.zakhm.core.CarProfile
import app.zakhm.core.CarTheme
import app.zakhm.core.Peaks
import app.zakhm.core.SpeedInput
import app.zakhm.core.SpeedSource
import app.zakhm.core.TelemetrySnapshot
import app.zakhm.core.TripSummary
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The screens with the worst data a real driver can produce (break-ui, 2026-12-21): the longest car names the
 * app accepts or suggests, top speeds and G a fast car reaches, a recording left on for a day and a half, many
 * cars and drives, Arabic, a small phone and large text. Saved to `build/screens/worst-*.png` to look at;
 * a failure here means a screen crashed while being composed.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-xxhdpi")
class WorstCaseScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** 40 characters: the most the name box takes. */
    private val longName = "Hyundai Grand i10 Nios Sportz Dual Tone!"
    private val longArabicName = "كيا بيكانتو الفضية سيارة العائلة الكبيرة"

    /** Named by the app itself from Android Auto's model, which skips the name box's limit. */
    private val suggested = "Mercedes-Benz GLE 450 4MATIC Coupé AMG Line Night Edition 2024"

    private val fast = TelemetrySnapshot(
        speedMps = 287 / 3.6,
        speedSource = SpeedSource.LIVE,
        speedSigmaMps = 0.2,
        calibration = CalibrationState.READY,
        learningProgress = 1.0,
        longitudinalG = -1.42,
        lateralG = 1.97,
        totalG = 2.43,
        peaks = Peaks(accel = 1.12, brake = 1.87, left = 2.05, right = 1.99),
    )

    private fun cars(arabic: Boolean) = (0 until 12).map { i ->
        CarProfile(
            id = "c$i",
            name = when (i % 3) {
                0 -> if (arabic) longArabicName else longName
                1 -> suggested
                else -> "X"
            },
            input = SpeedInput.entries[i % SpeedInput.entries.size],
            obdAddress = "00:11:22:33:44:%02d".format(i),
            bluetoothName = "Hands-Free System of the Car Multimedia Unit $i",
            bluetoothAddress = "AA:BB:CC:DD:EE:%02d".format(i),
        )
    }

    private fun state(arabic: Boolean = false, carCount: Int = 12) = TelemetryUiState(
        snapshot = fast,
        selectedInput = SpeedInput.OBD,
        activeInput = SpeedInput.PHONE,
        obdState = ObdState.FAILED,
        obdAddress = "00:11:22:33:44:00",
        cars = cars(arabic).take(carCount),
        activeCarId = "c1",
        carNotice = suggested,
        unknownCar = CarIdentity("vin:WDD2923591A123456", suggested),
        satellitesUsed = 64,
        recording = true,
        recordingSeconds = 37 * 3600 + 42 * 60 + 9,
        recordingError = "Couldn't save the drive for the map: the phone's storage is full.",
        trips = drives(250),
    )

    private fun drives(count: Int) = (0 until count).map { i ->
        val minutes = if (i == 0) 26 * 60L + 59 else 1L + i % 90
        SavedTrip(
            File("drive-$i.trip"),
            TripSummary(
                startMs = 1_762_870_000_000 - i * 86_400_000L,
                durationS = minutes * 60,
                distanceM = if (i == 0) 1_834_250.0 else 900.0 + i * 1_000,
                topSpeedMps = if (i == 0) 287 / 3.6 else 31.4,
                strongestG = if (i == 0) 2.43 else 0.62,
                climbM = if (i == 0) 3_412.0 else null,
                carSpeedShare = if (i == 0) 1.0 else null,
            ),
        )
    }

    private val settings = ScreenSettings(
        useMph = false,
        rotation = RotationMode.AUTO,
        obdDevices = emptyList(),
        scanningForAdapters = false,
        needsBluetoothPermission = false,
        language = AppLanguage.ENGLISH,
    )

    private val actions = ScreenActions(
        requestPermission = {}, calibrate = {}, resetPeaks = {}, setUseMph = {}, setRotation = {}, setLanguage = {},
        setTheme = { _, _, _ -> }, selectInput = {}, selectObdDevice = {}, requestBluetooth = {}, scanForAdapters = {},
        toggleObdConnection = {}, selectCar = {}, addCar = {}, renameCar = { _, _ -> }, deleteCar = {},
        saveUnknownCarToCurrent = {}, saveUnknownCarAsNew = {}, skipUnknownCar = {}, toggleRecording = {},
        shareRecording = {}, startUpdate = {}, dismissUpdate = {}, enableBluetooth = {},
    )

    private fun dashboard(state: TelemetryUiState, mph: Boolean = false) {
        compose.setContent { TelemetryScreen(state, UpdateState.None, true, settings.copy(useMph = mph), actions) }
        compose.waitForIdle()
    }

    private fun settingsPage(page: String?, state: TelemetryUiState, arabic: Boolean = false) {
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SettingsScreen(state, settings.copy(language = if (arabic) AppLanguage.ARABIC else AppLanguage.ENGLISH), actions, onClose = {}, startPage = page)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun drivesList(trips: List<SavedTrip>, mph: Boolean = false) {
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Column(
                    Modifier.fillMaxSize().background(Panel).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { TripsSection(trips, useMph = mph, onShare = { _, _ -> }, onDelete = {}) }
            }
        }
        compose.waitForIdle()
    }

    private fun save(name: String) {
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "worst-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun dashboardSmallPhone() {
        dashboard(state())
        // A day and a half of recording read "2262:09" as minutes.
        compose.onNodeWithText("37:42:09").assertExists()
        save("dashboard-320")
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi", fontScale = 2.0f)
    fun dashboardSmallPhoneLargeText() { dashboard(state(), mph = true); save("dashboard-320-text200") }

    @Test
    @Config(qualifiers = "ar-w393dp-h851dp-port-xxhdpi")
    fun dashboardArabic() { dashboard(state(arabic = true)); save("dashboard-ar") }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun dashboardLandscape() { dashboard(state()); save("dashboard-land") }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun carsPage() { settingsPage("CAR", state()); save("cars-320") }

    @Test
    @Config(qualifiers = "ar-w393dp-h851dp-port-xxhdpi", fontScale = 1.5f)
    fun carsPageArabicLargeText() { settingsPage("CAR", state(arabic = true), arabic = true); save("cars-ar-text150") }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun sourcePage() { settingsPage("SOURCE", state()); save("source-320") }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun settingsList() { settingsPage(null, state()); save("settings-320") }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun longestDrive() {
        drivesList(drives(3), mph = true)
        compose.onNodeWithText("26 h 59 min · 1,139.8 mi · top 178 mph · 2.43 G").assertExists()
        save("drives-320-mph")
    }

    @Test
    @Config(qualifiers = "ar-w320dp-h568dp-port-xhdpi", fontScale = 1.5f)
    fun drivesArabicLargeText() {
        drivesList(drives(3))
        // Arabic-Indic digits beside the Western ones the rest of the line uses, and a Latin comma in the date.
        compose.onNodeWithText("26 س 59 د · 1,834.3 كم · الأعلى 287 كم/س · 2.43 G").assertExists()
        compose.onNodeWithText("الثلاثاء 11 نوفمبر 2025، 16:06", substring = true).assertExists()
        save("drives-ar-320-text150")
    }

    @Test
    fun oneDrive() { drivesList(drives(1)); save("drives-one") }

    @Test
    fun aQuarterThousandDrives() { drivesList(drives(250)); save("drives-250") }

    @Test
    @Config(qualifiers = "ar-w320dp-h568dp-port-xhdpi", fontScale = 1.5f)
    fun debugChannelAsksForItsKey() {
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SettingsScreen(
                        state(),
                        settings.copy(
                            language = AppLanguage.ARABIC,
                            updateChannel = app.zakhm.core.UpdateChannel.DEBUG,
                            needsDebugKey = true,
                            debugKeyRefused = true,
                            thisBuild = "1.6.5-debug (27)",
                        ),
                        actions,
                        onClose = {},
                        startPage = "TOOLS",
                    )
                }
            }
        }
        compose.onNodeWithText("رفض خادم التحديث هذا المفتاح.").assertExists()
        compose.onNodeWithText("هذه النسخة: \u20661.6.5-debug (27)\u2069").assertExists()
        save("tools-debug-key-ar")
    }

    @Test
    fun oneCar() { settingsPage("CAR", state(carCount = 1)); save("cars-one") }
}
