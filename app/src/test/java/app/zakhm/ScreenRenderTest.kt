package app.zakhm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.CalibrationState
import app.zakhm.core.CarProfile
import app.zakhm.core.CarRegistry
import app.zakhm.core.CarTheme
import app.zakhm.core.Peaks
import app.zakhm.core.SpeedInput
import app.zakhm.core.SpeedSource
import app.zakhm.core.TelemetrySnapshot
import app.zakhm.core.ThemePreset
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Draws the real screens without a phone, and saves them to `build/screens` to look
 * at. A failure here means a screen crashed while being composed.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-port-xxhdpi")
class ScreenRenderTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private fun state(
        theme: CarTheme = CarTheme.DEFAULT,
        snapshot: TelemetrySnapshot = driving,
    ) = TelemetryUiState(
        snapshot = snapshot,
        selectedInput = SpeedInput.OBD,
        activeInput = SpeedInput.OBD,
        obdState = ObdState.CONNECTED,
        obdAddress = "00:11:22:33:44:55",
        cars = listOf(CarProfile("a", "Hatchback", input = SpeedInput.OBD, theme = theme)),
        activeCarId = "a",
        satellitesUsed = 18,
    )

    private val settings = ScreenSettings(
        useMph = false,
        rotation = RotationMode.AUTO,
        obdDevices = emptyList(),
        scanningForAdapters = false,
        needsBluetoothPermission = false,
        language = AppLanguage.ENGLISH,
    )

    private val actions = actionsWith()

    private fun actionsWith(
        enableBluetooth: () -> Unit = {},
        toggleRecording: () -> Unit = {},
        resetPeaks: () -> Unit = {},
        openLocationSettings: () -> Unit = {},
    ) = ScreenActions(
        requestPermission = {},
        calibrate = {},
        resetPeaks = resetPeaks,
        setUseMph = {},
        setRotation = {},
        setLanguage = {},
        setTheme = { _, _, _ -> },
        selectInput = {},
        selectObdDevice = {},
        requestBluetooth = {},
        scanForAdapters = {},
        toggleObdConnection = {},
        selectCar = {},
        addCar = {},
        renameCar = { _, _ -> },
        deleteCar = {},
        saveUnknownCarToCurrent = {},
        saveUnknownCarAsNew = {},
        skipUnknownCar = {},
        toggleRecording = toggleRecording,
        shareRecording = {},
        startUpdate = {},
        dismissUpdate = {},
        enableBluetooth = enableBluetooth,
        openLocationSettings = openLocationSettings,
    )

    private fun show(state: TelemetryUiState, screenSettings: ScreenSettings = settings) {
        compose.setContent { TelemetryScreen(state, UpdateState.None, true, screenSettings, actions) }
        compose.waitForIdle()
    }

    /** A common phone size: 1080 x 2400 pixels at 400 dpi. */
    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun phone1080x2400() {
        show(state())
        save("portrait-1080x2400")
    }

    private fun hasClickLabel(label: String) =
        SemanticsMatcher("tap label \"$label\"") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }

    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun speedFullScreen() {
        compose.setContent { TelemetryScreen(state(), UpdateState.None, true, settings, actions, startFocus = Focus.SPEED) }
        save("focus-speed")
    }

    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun gFullScreen() {
        compose.setContent { TelemetryScreen(state(), UpdateState.None, true, settings.copy(gView = GView.DRIVER, gRange = 1.5), actions, startFocus = Focus.G) }
        save("focus-g")
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun gFullScreenLandscape() {
        compose.setContent { TelemetryScreen(state(), UpdateState.None, true, settings, actions, startFocus = Focus.G) }
        // A drive can be started without leaving full screen.
        compose.onNodeWithContentDescription("Record drive").assertExists()
        save("focus-g-landscape")
    }

    @Test
    fun tappingAnInstrumentFillsTheScreenAndTappingAgainComesBack() {
        show(state())
        compose.onNodeWithText("km/h").assertExists()
        compose.onAllNodes(hasClickLabel("Show full screen"))[1].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("km/h").assertDoesNotExist()
        // Where the speed comes from must stay on screen in full screen too.
        compose.onNodeWithText("OBD-II", substring = true).assertExists()
        compose.onNode(hasClickLabel("Show both again")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("km/h").assertExists()
    }

    /** Felt by driver, ring at 1.5 G. */
    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun phone1080x2400DriverView() {
        show(state(), settings.copy(gView = GView.DRIVER, gRange = 1.5))
        save("portrait-1080x2400-driver-1.5")
    }

    @Test
    fun driverViewZoomedIn() {
        show(state(), settings.copy(gView = GView.DRIVER, gRange = 0.5))
        save("g-driver-zoom")
    }

    private fun save(name: String) {
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun portraitDashboard() {
        show(state())
        save("portrait-en")
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun landscapeDashboard() {
        show(state())
        save("landscape-en")
    }

    @Test
    @Config(qualifiers = "ar-w393dp-h851dp-port-xxhdpi")
    fun arabicDashboard() {
        show(state())
        save("portrait-ar")
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi")
    fun smallPhone() {
        show(state())
        save("portrait-small")
    }

    @Test
    fun calibrating() {
        show(state(snapshot = driving.copy(calibration = CalibrationState.LEARNING_FORWARD, longitudinalG = null, lateralG = null)))
        save("calibrating")
    }

    @Test
    @Config(qualifiers = "ar-w393dp-h851dp-port-xxhdpi")
    fun phoneInHand() {
        show(state(snapshot = driving.copy(phoneInHand = true, longitudinalG = null, lateralG = null, totalG = null)))
        save("phone-in-hand-ar")
    }

    @Test
    fun everyThemeDraws() {
        var current by mutableStateOf(state())
        compose.setContent { TelemetryScreen(current, UpdateState.None, true, settings, actions) }
        ThemePreset.entries.forEach { preset ->
            current = state(theme = preset.theme)
            save("theme-${preset.name.lowercase()}")
        }
    }

    @Test
    fun bluetoothOffSaysSoAndOffersToTurnItOn() {
        var asked = false
        val off = state().copy(obdState = ObdState.BLUETOOTH_OFF, activeInput = SpeedInput.PHONE)
        compose.setContent { TelemetryScreen(off, UpdateState.None, true, settings, actionsWith(enableBluetooth = { asked = true })) }
        compose.waitForIdle()
        compose.onNodeWithText("Bluetooth is off", substring = true).assertExists()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Speed source").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Turn on Bluetooth"))
        compose.onNodeWithText("Turn on Bluetooth").performClick()
        assertTrue(asked)
        save("settings-bluetooth-off")
    }

    /** Each G-force style on the dashboard and full screen, saved to look at. */
    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun gForceStyles() {
        var style by mutableStateOf(GStyle.RING)
        var focus by mutableStateOf<Focus?>(null)
        compose.setContent {
            androidx.compose.runtime.key(focus) {
                TelemetryScreen(state(), UpdateState.None, true, settings.copy(gStyle = style), actions, startFocus = focus)
            }
        }
        listOf(GStyle.RING, GStyle.WINDOW).forEach {
            style = it
            focus = null
            compose.onNodeWithText("0.38", substring = true).assertExists()
            save("g-style-${it.name.lowercase()}")
            focus = Focus.G
            save("g-style-${it.name.lowercase()}-full")
        }
    }

    /** The window lit for a light push, medium and strong turns, and hard braking felt in the seat. */
    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun windowStates() {
        var reading by mutableStateOf(driving)
        var view by mutableStateOf(GView.CAR)
        compose.setContent { TelemetryScreen(state(snapshot = reading), UpdateState.None, true, settings.copy(gStyle = GStyle.WINDOW, gView = view), actions) }
        listOf(
            "light" to driving.copy(longitudinalG = 0.12, lateralG = 0.0, totalG = 0.12),
            "medium-left" to driving.copy(longitudinalG = 0.05, lateralG = 0.45, totalG = 0.45),
            "strong-right" to driving.copy(longitudinalG = -0.1, lateralG = -0.85, totalG = 0.86),
        ).forEach { (name, snapshot) ->
            reading = snapshot
            save("g-window-$name")
        }
        view = GView.DRIVER
        reading = driving.copy(longitudinalG = -0.7, lateralG = 0.0, totalG = 0.7)
        save("g-window-braking-felt")
        // While still learning, the message stays inside the number's box.
        reading = driving.copy(calibration = CalibrationState.LEARNING_FORWARD, longitudinalG = null, lateralG = null, totalG = null)
        save("g-window-learning")
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun gForceStylesLandscape() {
        var style by mutableStateOf(GStyle.RING)
        compose.setContent { TelemetryScreen(state(), UpdateState.None, true, settings.copy(gStyle = style), actions) }
        save("g-style-ring-land")
        style = GStyle.WINDOW
        save("g-style-window-land")
    }

    /** Each style full screen in landscape: the whole instrument must fit, labels included. */
    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun gFullScreenLandscapeEachStyle() {
        var style by mutableStateOf(GStyle.CIRCLE)
        compose.setContent { TelemetryScreen(state(), UpdateState.None, true, settings.copy(gStyle = style), actions, startFocus = Focus.G) }
        GStyle.entries.forEach {
            style = it
            save("focus-g-land-${it.name.lowercase()}")
        }
    }

    /** The button hides all but the readings; a touch brings the rest back, and 20 s untouched hides it again. */
    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun driveModeHidesAllButTheReadingsUntilTouched() {
        var driveMode by mutableStateOf(false)
        compose.setContent {
            TelemetryScreen(state(), UpdateState.None, true, settings.copy(driveMode = driveMode), ScreenActions(
                requestPermission = {}, calibrate = {}, resetPeaks = {}, setUseMph = {}, setRotation = {}, setLanguage = {},
                setTheme = { _, _, _ -> }, selectInput = {}, selectObdDevice = {}, requestBluetooth = {}, scanForAdapters = {},
                toggleObdConnection = {}, selectCar = {}, addCar = {}, renameCar = { _, _ -> }, deleteCar = {},
                saveUnknownCarToCurrent = {}, saveUnknownCarAsNew = {}, skipUnknownCar = {}, toggleRecording = {},
                shareRecording = {}, startUpdate = {}, dismissUpdate = {}, setDriveMode = { driveMode = it },
            ))
        }
        compose.onNodeWithText("RIGHT").assertExists()
        compose.onNodeWithContentDescription("Drive mode", substring = true).performClick()
        compose.waitForIdle()
        // Only the readings, the status and the record button stay.
        compose.onNodeWithText("RIGHT").assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").assertDoesNotExist()
        compose.onNodeWithContentDescription("Record drive").assertExists()
        compose.onNodeWithText("OBD-II", substring = true).assertExists()
        save("drive-mode-landscape")
        // A touch brings the rest back without also pressing what's under it.
        compose.onNodeWithText("97").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("RIGHT").assertExists()
        compose.onNodeWithText("km/h").assertExists()
        compose.mainClock.advanceTimeBy(21_000)
        compose.waitForIdle()
        compose.onNodeWithText("RIGHT").assertDoesNotExist()
        // Touch, then leave drive mode: everything stays.
        compose.onNodeWithText("97").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Leave drive mode").performClick()
        compose.mainClock.advanceTimeBy(21_000)
        compose.waitForIdle()
        compose.onNodeWithText("RIGHT").assertExists()
    }

    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun theDashboardStartsAndStopsRecording() {
        var toggled = 0
        var recording by mutableStateOf(false)
        compose.setContent {
            val shown = if (recording) state().copy(recording = true, recordingSeconds = 65) else state()
            TelemetryScreen(shown, UpdateState.None, true, settings, actionsWith(toggleRecording = { toggled++ }))
        }
        compose.onNodeWithContentDescription("Record drive").performClick()
        assertEquals(1, toggled)
        recording = true
        compose.waitForIdle()
        // While recording it says so with the time, and offers to stop.
        compose.onNodeWithText("1:05").assertExists()
        compose.onNodeWithContentDescription("Stop recording").performClick()
        assertEquals(2, toggled)
        save("dashboard-recording")
    }

    @Test
    fun obdRetriesSlowDownWhileTheAdapterStaysAway() {
        assertEquals(3_000L, obdRetryDelayMs(1))
        assertEquals(3_000L, obdRetryDelayMs(OBD_QUICK_RETRIES))
        assertEquals(15_000L, obdRetryDelayMs(OBD_QUICK_RETRIES + 1))
    }

    @Test
    fun settingsSheetWithThemeEditor() {
        show(state())
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Car").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Edit colours"))
        compose.onNodeWithText("Edit colours").performClick()
        compose.waitForIdle()
        save("settings-theme")
    }

    @Test
    fun themeEditor() {
        var theme by mutableStateOf(ThemePreset.BLUE.theme)
        compose.setContent {
            DashTheme(theme) {
                Column(
                    Modifier.fillMaxSize().background(Panel).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThemeSettings(theme) { changed, _ -> theme = changed }
                }
            }
        }
        compose.onNodeWithText("Edit colours").performClick()
        save("theme-editor")
        compose.onNodeWithText("White").performClick()
        save("theme-editor-white")
        assertEquals(ThemePreset.WHITE.theme, theme)
    }

    private fun showSettings(open: String?, arabic: Boolean = false) {
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SettingsScreen(state(), settings.copy(language = if (arabic) AppLanguage.ARABIC else AppLanguage.ENGLISH), actions, onClose = {}, startPage = open)
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun settingsFitOneScreenWhenClosed() {
        showSettings(null)
        listOf("How to use Zakhm", "Car", "Speed source", "Display", "G-force", "Tools").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        // Each group says what it's set to, and the speed source how its connection is.
        compose.onNodeWithText("OBD-II · car speed").assertExists()
        compose.onNodeWithText("km/h · Auto").assertExists()
        save("settings-closed")
    }

    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun eachGroupOpensItsOwnPageAndBackReturns() {
        showSettings(null)
        compose.onNodeWithText("Display").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Portrait").assertExists()
        compose.onNodeWithText("G-force").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Portrait").assertDoesNotExist()
        compose.onNodeWithText("G-force").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Felt by driver").assertExists()
        save("settings-g-open")
    }

    /** Every group's own page, saved to look at. */
    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun everySettingsPage() {
        var page by mutableStateOf("CAR")
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    // A fresh screen for each page, opened straight on it.
                    androidx.compose.runtime.key(page) { SettingsScreen(state(), settings, actions, onClose = {}, startPage = page) }
                }
            }
        }
        listOf("CAR", "SOURCE", "DISPLAY", "G_FORCE", "GUIDE", "TOOLS").forEach {
            page = it
            save("settings-page-${it.lowercase()}")
        }
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun settingsListLandscapeUsesTwoColumns() {
        showSettings(null)
        listOf("Car", "Speed source", "Display", "G-force", "Tools").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        save("settings-landscape")
    }

    @Test
    @Config(qualifiers = "ar-w432dp-h960dp-port-xxhdpi")
    fun settingsListArabic() {
        showSettings(null, arabic = true)
        save("settings-closed-ar")
    }

    @Test
    @Config(qualifiers = "w432dp-h960dp-port-xxhdpi")
    fun settingsGuide() {
        showSettings("GUIDE")
        compose.onNodeWithText("Fix the phone in a mount.", substring = true).assertExists()
        save("settings-guide")
    }

    @Test
    @Config(qualifiers = "ar-w432dp-h960dp-port-xxhdpi")
    fun settingsGuideArabic() {
        showSettings("GUIDE", arabic = true)
        save("settings-guide-ar")
    }

    /** `%d` in a string takes the language's own digits, beside the Western ones used everywhere else. */
    @Test
    @Config(qualifiers = "ar-rEG-w393dp-h851dp-port-xxhdpi")
    fun arabicKeepsOneKindOfDigits() {
        show(state(snapshot = driving.copy(calibration = CalibrationState.LEARNING_FORWARD, learningProgress = 0.4, longitudinalG = null, lateralG = null)).copy(selectedInput = SpeedInput.PHONE, activeInput = SpeedInput.PHONE))
        compose.onNodeWithText("40%", substring = true).assertExists()
        compose.onNodeWithText("الأقمار: 18", substring = true).assertExists()
        save("portrait-ar-learning")
    }

    /**
     * How far from the left Android puts the second letter of each part, away from the edges where two directions meet. Only
     * its own layout tells: it orders nested direction marks (U+2067) differently from the Unicode rules.
     */
    private fun arabicPlaces(line: String, vararg parts: String): List<Float> {
        val layout = StaticLayout.Builder.obtain(line, 0, line.length, TextPaint().apply { textSize = 40f }, 2000)
            .setTextDirection(TextDirectionHeuristics.RTL).build()
        return parts.map { layout.getPrimaryHorizontal(line.indexOf(it) + 1) }
    }

    /** "GPS" is a Latin word, so a number right after it jumps to its other side in an Arabic line. */
    @Test
    @Config(qualifiers = "ar-w393dp-h851dp-port-xxhdpi")
    fun theArabicGpsLineReadsInOrder() {
        show(state().copy(selectedInput = SpeedInput.PHONE, activeInput = SpeedInput.PHONE))
        save("portrait-ar-gps")
        val line = compose.onNodeWithText("الأقمار: 18", substring = true).fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        val places = arabicPlaces(line, "GPS", "0.7", "كم", "الأقمار", "18")
        assertEquals(line, places.sortedDescending(), places)
    }

    @Test
    fun theCarsNameAndTheStatusOpenTheirOwnPages() {
        show(state())
        compose.onNode(hasClickLabel("Your cars")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add car").assertExists()
        // Straight back to the dashboard, not through the list.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("km/h").assertExists()
        compose.onNode(hasClickLabel("Speed source")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Android Auto").assertExists()
    }

    @Test
    fun resettingThePeaksAsksFirst() {
        var resets = 0
        compose.setContent { TelemetryScreen(state(), UpdateState.None, true, settings, actionsWith(resetPeaks = { resets++ })) }
        compose.onNode(hasClickLabel("Reset peaks")).performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, resets)
        compose.onNode(hasClickLabel("Reset peaks")).performClick()
        compose.onNodeWithText("Reset peaks").performClick()
        assertEquals(1, resets)
    }

    /** A recording that fails from the dashboard has to say so there, in full screen too. */
    @Test
    fun aFailedRecordingIsSaidOnTheDashboard() {
        val failed = state().copy(notice = "Could not start recording", noticeIsError = true)
        var focus by mutableStateOf<Focus?>(null)
        compose.setContent { androidx.compose.runtime.key(focus) { TelemetryScreen(failed, UpdateState.None, true, settings, actions, startFocus = focus) } }
        compose.onNodeWithText("Could not start recording").assertIsDisplayed()
        save("dashboard-notice")
        focus = Focus.SPEED
        compose.waitForIdle()
        compose.onNodeWithText("Could not start recording").assertIsDisplayed()
    }

    @Test
    fun askingForLocation() {
        compose.setContent { TelemetryScreen(state(), UpdateState.None, false, settings, actions) }
        compose.onNodeWithText("Allow precise location").assertIsDisplayed()
        save("permission")
    }

    @Test
    fun locationOffOffersToTurnItOn() {
        var asked = false
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Box(Modifier.fillMaxSize().background(Background).padding(12.dp)) {
                    SettingsScreen(state().copy(gpsEnabled = false), settings, actionsWith(openLocationSettings = { asked = true }), onClose = {}, startPage = "SOURCE")
                }
            }
        }
        compose.onNodeWithText("Turn on location").performClick()
        assertTrue(asked)
        save("settings-location-off")
    }

    /**
     * The README's pictures, with sample readings and drives, at 540 x 1145 pixels like
     * the earlier ones. Saved to `build/screens/readme-*.png` and copied into `docs/images` by hand.
     */
    @Test
    @Config(qualifiers = "w360dp-h763dp-port-hdpi")
    fun readmeEnglish() = readme("en", AppLanguage.ENGLISH)

    @Test
    @Config(qualifiers = "ar-w360dp-h763dp-port-hdpi")
    fun readmeArabic() = readme("ar", AppLanguage.ARABIC)

    private fun readme(name: String, language: AppLanguage) {
        val shown = settings.copy(gView = GView.DRIVER, gRange = 1.5, language = language)
        val drives = SampleDrives.saveAll(folder.root)
        var screen by mutableStateOf(0)
        compose.setContent {
            when (screen) {
                0 -> TelemetryScreen(state(), UpdateState.None, true, shown, actions)
                1 -> DashTheme(CarTheme.DEFAULT) {
                    Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        SettingsScreen(state().copy(trips = drives), shown, actions, onClose = {})
                    }
                }
                else -> DashTheme(CarTheme.DEFAULT) { MapScreen(state().copy(trips = drives), shown, actions, onClose = {}, startDrive = drives.first().file.name) }
            }
        }
        save("readme-dashboard-$name")
        screen = 1
        save("readme-settings-$name")
        screen = 2
        // The drive is read on another thread.
        val profile = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)
        compose.waitUntil(10_000) { compose.onAllNodes(profile).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(profile).performSemanticsAction(SemanticsActions.SetProgress) { it(118f) }
        save("readme-drives-$name")
    }

    /**
     * Google Play's pictures: phone screens of 1080 x 1920 pixels with a line over each, the banner and the icon.
     * Saved to `build/screens/store-*.png` and uploaded in Play Console by hand.
     */
    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xxhdpi")
    fun storeScreensEnglish() = storeScreens(
        "en", AppLanguage.ENGLISH, "Family car",
        listOf(
            "Speed and G-force, live", "Your drive, coloured by speed", "Three styles of G-force meter",
            "Open drives in Google Earth", "A theme for each car", "Full screen with one tap",
        ),
    )

    @Test
    @Config(qualifiers = "ar-w360dp-h640dp-port-xxhdpi")
    fun storeScreensArabic() = storeScreens(
        "ar", AppLanguage.ARABIC, "سيارة العائلة",
        listOf(
            "السرعة وقوة G لحظة بلحظة", "رحلتك ملوّنة حسب السرعة", "ثلاثة أشكال لمقياس G",
            "افتح رحلاتك في Google Earth", "مظهر لكل سيارة", "ملء الشاشة بلمسة واحدة",
        ),
    )

    private fun storeScreens(name: String, language: AppLanguage, secondCar: String, lines: List<String>) {
        val drives = SampleDrives.saveAll(folder.root)
        val shown = settings.copy(language = language)
        // Speed from the phone alone, as most people will use it.
        fun phone(preset: ThemePreset, snapshot: TelemetrySnapshot = driving) = state(snapshot = snapshot.copy(speedSigmaMps = null)).copy(
            selectedInput = SpeedInput.PHONE, activeInput = SpeedInput.PHONE, obdState = ObdState.IDLE, obdAddress = null, satellitesUsed = null, trips = drives,
            cars = listOf(CarProfile("a", CarRegistry.DEFAULT_NAME, theme = preset.theme), CarProfile("b", secondCar, theme = ThemePreset.BLUE.theme)),
        )
        val presets = listOf(ThemePreset.AMBER, ThemePreset.AMBER, ThemePreset.BLUE, ThemePreset.AMBER, ThemePreset.GREEN, ThemePreset.RED)
        var page by mutableStateOf(0)
        compose.setContent {
            val preset = presets[page]
            StoreFrame(lines[page], preset.theme) {
                when (page) {
                    0 -> TelemetryScreen(phone(preset), UpdateState.None, true, shown, actions)
                    1, 3 -> MapScreen(phone(preset), shown, actions, onClose = {}, startDrive = drives.first().file.name)
                    2 -> TelemetryScreen(phone(preset, brakingRight), UpdateState.None, true, shown.copy(gStyle = GStyle.WINDOW), actions)
                    4 -> Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        SettingsScreen(phone(preset), shown, actions, onClose = {}, startPage = SettingsGroup.CAR.name)
                    }
                    else -> TelemetryScreen(phone(preset), UpdateState.None, true, shown, actions, startFocus = Focus.SPEED)
                }
            }
        }
        // The export page follows the drive's own, whose map is drawn by then.
        listOf(0, 1, 3, 2, 4, 5).forEach {
            page = it
            compose.waitForIdle()
            when (it) {
                1 -> {
                    // The drive is read on another thread.
                    val profile = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo)
                    compose.waitUntil(10_000) { compose.onAllNodes(profile).fetchSemanticsNodes().isNotEmpty() }
                    compose.onNode(profile).performSemanticsAction(SemanticsActions.SetProgress) { set -> set(118f) }
                }
                3 -> compose.onNodeWithText(compose.activity.getString(R.string.map_export)).performClick()
                4 -> compose.onAllNodes(hasScrollAction()).onFirst()
                    .performScrollToNode(hasText(compose.activity.getString(R.string.theme_customize)))
            }
            save("store-$name-${it + 1}")
        }
    }

    /** One line over the app's screen, which is laid out for a common phone and drawn smaller. */
    @Composable
    private fun StoreFrame(line: String, theme: CarTheme, screen: @Composable () -> Unit) = DashTheme(theme) {
        val edge = RoundedCornerShape(26.dp)
        Column(Modifier.fillMaxSize().background(Background), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(84.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(line, color = Primary, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            Box(Modifier.size(292.dp, 536.dp).clip(edge).border(1.5.dp, PanelEdge, edge)) {
                val here = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(here.density * 292 / 400, here.fontScale), content = screen)
            }
        }
    }

    @Test
    @Config(qualifiers = "w512dp-h250dp-land-xhdpi")
    fun storeBannerEnglish() = storeBanner("en", "Speed and G-force on your phone")

    @Test
    @Config(qualifiers = "ar-w512dp-h250dp-land-xhdpi")
    fun storeBannerArabic() = storeBanner("ar", "سرعة السيارة وقوة G على هاتفك")

    private fun storeBanner(name: String, line: String) {
        compose.setContent {
            DashTheme(CarTheme.DEFAULT) {
                Row(Modifier.fillMaxSize().background(Background).padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), color = Accent, fontSize = 50.sp, lineHeight = 68.sp, fontWeight = FontWeight.Bold)
                        Text(line, color = Primary, fontSize = 18.sp, lineHeight = 26.sp)
                    }
                    GMeter(driving, GView.CAR, 1.0, GStyle.CIRCLE, Modifier.fillMaxHeight().aspectRatio(1.45f))
                }
            }
        }
        save("store-banner-$name")
    }

    /** The app's icon as Play wants it: a full square, which Play rounds by itself. */
    @Test
    fun storeIcon() {
        val icon = compose.activity.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val side = 512
        // A launcher shows the middle 72 of a layer's 108 parts.
        val outside = side / 4
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        for (layer in listOf(icon.background, icon.foreground)) {
            layer.setBounds(-outside, -outside, side + outside, side + outside)
            layer.draw(Canvas(bitmap))
        }
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "store-icon.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The main controls are named, and the map opens from the dashboard and comes back to it. */
    @Test
    fun theMapOpensFromTheDashboard() {
        show(state())
        listOf("Record", "Map", "Drive mode", "Settings").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithContentDescription("Map").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Saved drives").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("km/h").assertIsDisplayed()
    }

    @Test
    fun anUpdateIsOfferedAndSaysHowFarItIs() {
        val update = app.zakhm.core.AvailableUpdate(99, "1.7.0", "The road you drove, on the app's own map.", "0".repeat(64), 1L)
        var now by mutableStateOf<UpdateState>(UpdateState.Available(update))
        compose.setContent { TelemetryScreen(state(), now, true, settings, actions) }
        compose.onNodeWithText("Update available: 1.7.0").assertIsDisplayed()
        save("update-available")
        now = UpdateState.Downloading(update, 40)
        compose.onNodeWithText("Downloading 1.7.0: 40%").assertIsDisplayed()
        save("update-downloading")
    }

    @Test
    fun badNumbersDoNotCrash() {
        show(state(snapshot = driving.copy(speedMps = Double.NaN, totalG = Double.POSITIVE_INFINITY)))
    }

    private companion object {
        val driving = TelemetrySnapshot(
            speedMps = 27.0,
            speedSource = SpeedSource.LIVE,
            speedSigmaMps = 0.2,
            calibration = CalibrationState.READY,
            learningProgress = 1.0,
            longitudinalG = 0.22,
            lateralG = 0.31,
            totalG = 0.38,
            peaks = Peaks(accel = 0.31, brake = 0.48, left = 0.39, right = 0.65),
        )

        val brakingRight = driving.copy(longitudinalG = -0.30, lateralG = -0.58, totalG = 0.65)
    }
}
