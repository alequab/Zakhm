package app.zakhm

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipe
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.AvailableUpdate
import app.zakhm.core.CalibrationState
import app.zakhm.core.CarProfile
import app.zakhm.core.CarTheme
import app.zakhm.core.Peaks
import app.zakhm.core.SpeedSource
import app.zakhm.core.TelemetrySnapshot
import app.zakhm.core.ThemePreset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The dashboard before the swipe, in every view, saved to `build/screens/wait-*.png` to look at. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-xxhdpi")
class WaitingScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var started = 0

    private val settings = ScreenSettings(
        useMph = false, rotation = RotationMode.AUTO, obdDevices = emptyList(), scanningForAdapters = false, needsBluetoothPermission = false, language = AppLanguage.ENGLISH,
    )

    private fun actions(setDriveMode: (Boolean) -> Unit = {}) = ScreenActions(
        requestPermission = {}, calibrate = {}, resetPeaks = {}, setUseMph = {}, setRotation = {}, setLanguage = {},
        setTheme = { _, _, _ -> }, selectInput = {}, selectObdDevice = {}, requestBluetooth = {}, scanForAdapters = {},
        toggleObdConnection = {}, selectCar = {}, addCar = {}, renameCar = { _, _ -> }, deleteCar = {},
        saveUnknownCarToCurrent = {}, saveUnknownCarAsNew = {}, skipUnknownCar = {}, toggleRecording = {},
        shareRecording = {}, startUpdate = {}, dismissUpdate = {}, setDriveMode = setDriveMode, beginReadings = { started++ },
    )

    private fun state(theme: CarTheme = CarTheme.DEFAULT, name: String = "Hatchback") = TelemetryUiState(
        snapshot = TelemetrySnapshot(speedSource = SpeedSource.LIVE, speedSigmaMps = 0.2, calibration = CalibrationState.READY, peaks = Peaks(0.31, 0.48, 0.39, 0.65), phoneInHand = true),
        cars = listOf(CarProfile("a", name, theme = theme)),
        activeCarId = "a",
        satellitesUsed = 18,
        waitingForSwipe = true,
    )

    private fun show(state: TelemetryUiState = state(), focus: Focus? = null, update: UpdateState = UpdateState.None) {
        compose.setContent { TelemetryScreen(state, update, true, settings, actions(), startFocus = focus) }
        compose.waitForIdle()
    }

    private fun save(name: String) {
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "wait-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun swipes() {
        compose.onNodeWithText("Swipe to start").assertIsDisplayed().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(1, started)
    }

    @Test
    fun portrait() { show(); save("portrait"); swipes() }

    @Test
    fun halfWay() {
        show()
        compose.onNodeWithText("Swipe to start").performTouchInput {
            down(centerLeft)
            moveBy(androidx.compose.ui.geometry.Offset(width * 0.25f, 0f))
            moveBy(androidx.compose.ui.geometry.Offset(width * 0.25f, 0f))
        }
        save("half-way")
    }

    @Test
    @Config(qualifiers = "ar-w393dp-h851dp-port-xxhdpi")
    fun arabicSlidesTheOtherWay() {
        show()
        save("portrait-ar")
        val control = compose.onNodeWithText("اسحب للبدء")
        control.performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(0, started)
        control.performTouchInput { swipe(centerRight, center, 200) }
        compose.waitForIdle()
        assertEquals(0, started)
        control.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, started)
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun landscape() { show(); save("landscape"); swipes() }

    @Test
    @Config(qualifiers = "ar-w851dp-h393dp-land-xxhdpi")
    fun landscapeArabic() { show(); save("landscape-ar") }

    @Test
    fun speedFullScreen() { show(focus = Focus.SPEED); save("focus-speed"); swipes() }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun gFullScreen() { show(focus = Focus.G); save("focus-g-landscape"); swipes() }

    @Test
    fun lightTheme() { show(state(ThemePreset.WHITE.theme)); save("light"); swipes() }

    @Test
    fun everyTheme() {
        var theme by mutableStateOf(CarTheme.DEFAULT)
        compose.setContent { TelemetryScreen(state(theme), UpdateState.None, true, settings, actions()) }
        ThemePreset.entries.forEach {
            theme = it.theme
            save("theme-${it.name.lowercase()}")
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun smallPhone() { show(); save("320"); swipes() }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi", fontScale = 2.0f)
    fun smallPhoneLargeText() { show(); save("320-text200"); swipes() }

    @Test
    @Config(qualifiers = "ar-w320dp-h568dp-port-xhdpi", fontScale = 2.0f)
    fun smallPhoneLargeTextArabic() { show(); save("320-text200-ar") }

    @Test
    @Config(qualifiers = "w568dp-h320dp-land-xhdpi", fontScale = 2.0f)
    fun smallLandscapeLargeText() { show(); save("320-land-text200"); swipes() }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi", fontScale = 2.0f)
    fun smallPhoneLargeTextWithAnUpdate() {
        show(update = UpdateState.Available(AvailableUpdate(99, "1.7.0", "The road you drove, on the app's own map.", "0".repeat(64), 1L)))
        save("320-text200-update")
        swipes()
    }

    /** The clean view would take the swipe as the touch that only brings the rest back. */
    @Test
    fun driveModeHidesNothingWhileWaiting() {
        var driveMode by mutableStateOf(false)
        var now by mutableStateOf(state())
        compose.setContent { TelemetryScreen(now, UpdateState.None, true, settings.copy(driveMode = driveMode), actions { driveMode = it }) }
        compose.onNodeWithContentDescription("Drive mode", substring = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").assertExists()
        compose.mainClock.advanceTimeBy(25_000)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").assertExists()
        save("drive-mode")
        swipes()
        now = now.copy(waitingForSwipe = false)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(21_000)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").assertDoesNotExist()
        // Asked for again, the rest comes back by itself.
        now = now.copy(waitingForSwipe = true)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").assertExists()
    }
}
