package app.zakhm

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.CalibrationState
import app.zakhm.core.CarProfile
import app.zakhm.core.CarTheme
import app.zakhm.core.MapBox
import app.zakhm.core.MapSheet
import app.zakhm.core.SpeedSource
import app.zakhm.core.TelemetrySnapshot
import app.zakhm.core.ThemePreset
import app.zakhm.core.TripPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * The app's own map, on made-up drives. Pictures go to `build/screens/map-*.png` to look at.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w432dp-h960dp-port-xxhdpi")
class MapScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private val calls = mutableListOf<String>()

    private val settings = ScreenSettings(
        useMph = false, rotation = RotationMode.AUTO, obdDevices = emptyList(), scanningForAdapters = false, needsBluetoothPermission = false, language = AppLanguage.ENGLISH,
    )

    private val actions = ScreenActions(
        requestPermission = {}, calibrate = {}, resetPeaks = {}, setUseMph = {}, setRotation = {}, setLanguage = {},
        setTheme = { _, _, _ -> }, selectInput = {}, selectObdDevice = {}, requestBluetooth = {}, scanForAdapters = {},
        toggleObdConnection = {}, selectCar = {}, addCar = {}, renameCar = { _, _ -> }, deleteCar = {},
        saveUnknownCarToCurrent = {}, saveUnknownCarAsNew = {}, skipUnknownCar = {}, toggleRecording = { calls += "record" },
        shareRecording = {}, startUpdate = {}, dismissUpdate = {},
        shareTrip = { _, format -> calls += "share $format" },
        deleteTrip = { calls += "delete ${it.file.name}" },
        openInEarth = { _, fresh -> calls += if (fresh) "earth again" else "earth" },
        openEarthApp = { calls += "earth list" },
        openInGoogleMaps = { calls += "google maps" },
        openInMapApp = { calls += "map app" },
        forgetExportNotice = { calls += "forget" },
    )

    private fun state(trips: List<SavedTrip>, theme: CarTheme = CarTheme.DEFAULT) = TelemetryUiState(
        snapshot = TelemetrySnapshot(
            speedMps = 17.8, speedSource = SpeedSource.LIVE, speedSigmaMps = 0.2, calibration = CalibrationState.READY, learningProgress = 1.0,
            longitudinalG = 0.12, lateralG = -0.27, totalG = 0.30,
        ),
        cars = listOf(CarProfile("a", "Hatchback", theme = theme)),
        activeCarId = "a",
        satellitesUsed = 18,
        trips = trips,
    )

    private fun drives() = SampleDrives.saveAll(folder.root)

    private fun show(state: TelemetryUiState, shown: ScreenSettings = settings, start: String? = null, export: Boolean = false) {
        compose.setContent {
            DashTheme(state.cars.first().theme) { MapScreen(state, shown, actions, onClose = { calls += "close" }, startDrive = start, startExport = export) }
        }
        compose.waitForIdle()
        if (start != null) awaitDrive()
    }

    /** A drive is read on another thread. */
    private fun awaitDrive() {
        compose.waitUntil(10_000) { compose.onAllNodes(hasDescription("Play the drive") or hasDescription("إعادة عرض الرحلة") or hasText("Export this drive")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun hasDescription(text: String) = SemanticsMatcher("described as $text") { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(text) == true }

    private fun save(name: String) {
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "map-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theMapOfEveryRoadDrivenWithTheDrivesUnderIt() {
        val trips = drives()
        show(state(trips))
        compose.onNodeWithText("Saved drives").assertIsDisplayed()
        compose.onNodeWithText("Record drive").assertIsDisplayed()
        assertEquals(4, compose.onAllNodesWithText(" · top", substring = true).fetchSemanticsNodes().size)
        save("list")
        compose.onAllNodesWithText(" · top", substring = true).onFirst().performClick()
        awaitDrive()
        compose.onNodeWithText("Export to Google Earth or another map").assertIsDisplayed()
        save("drive")
        compose.onNodeWithText("G-force").performClick()
        save("drive-g")
        // The way back leads through the list, then out.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Saved drives").assertIsDisplayed()
        assertTrue(calls.isEmpty())
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("close"), calls)
    }

    @Test
    @Config(qualifiers = "ar-w432dp-h960dp-port-xxhdpi")
    fun arabic() {
        val trips = drives()
        show(state(trips), start = trips.first().file.name)
        save("drive-ar")
        compose.onNodeWithContentDescription("رجوع").performClick()
        save("list-ar")
    }

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xxhdpi")
    fun landscape() {
        val trips = drives()
        show(state(trips), start = trips.first().file.name)
        save("drive-landscape")
        compose.onNodeWithContentDescription("Back").performClick()
        save("list-landscape")
    }

    @Test
    fun onALightTheme() {
        val trips = drives()
        show(state(trips, ThemePreset.WHITE.theme), start = trips.first().file.name)
        save("drive-white")
    }

    @Test
    fun readingADrivePointByPoint() {
        val trips = drives()
        show(state(trips), start = trips.first().file.name)
        val profile = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        fun at() = profile.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertEquals(0f, at())
        profile.performTouchInput { down(Offset(width * 0.5f, height / 2f)); up() }
        compose.waitForIdle()
        val middle = at()
        assertTrue("the middle of the road is point $middle", middle > 50)
        profile.performSemanticsAction(SemanticsActions.SetProgress) { it(10f) }
        compose.waitForIdle()
        assertEquals(10f, at())
        save("drive-read")
    }

    @Test
    fun aDrivePlaysToItsEndAndCanBePaused() {
        val trips = drives()
        show(state(trips), start = trips.first().file.name)
        val profile = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        fun at() = profile.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        compose.mainClock.autoAdvance = false
        /** The click lands first; only then does time pass. */
        fun advance(ms: Long) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(ms)
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("Play the drive").performClick()
        advance(4_000)
        val after = at()
        assertTrue("4 s of playing reached point $after", after > 10)
        save("drive-playing")
        compose.onNodeWithContentDescription("Pause").performClick()
        advance(500)
        val paused = at()
        advance(2_000)
        assertEquals(paused, at())
        compose.onNodeWithContentDescription("Play the drive").performClick()
        advance(90_000)
        val range = profile.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals("the car reaches the end", range.range.endInclusive, range.current)
        compose.onNodeWithContentDescription("Play the drive").assertExists()
    }

    @Test
    fun aDriveCanBeHandedToAnyMap() {
        val trips = drives()
        show(state(trips), start = trips.first().file.name, export = true)
        save("export")
        compose.onNodeWithText("Google Earth").performClick()
        compose.onNodeWithText("Google Maps").performClick()
        compose.onNodeWithText("Another map app").performClick()
        compose.onNodeWithText("KMZ").performScrollTo().performClick()
        compose.onNodeWithText("GPX").performClick()
        assertEquals(listOf("earth", "google maps", "map app", "share KMZ", "share GPX"), calls)
    }

    @Test
    fun googleEarthIsNotSentTheSameDriveTwiceUnasked() {
        val trips = drives()
        show(state(trips), settings.copy(openedInEarth = setOf(trips.first().file.name)), start = trips.first().file.name, export = true)
        compose.onNodeWithText("Open Google Earth").performClick()
        compose.onNodeWithText("New copy").performClick()
        assertEquals(listOf("earth list", "earth again"), calls)
        save("export-again")
    }

    /** Making a long drive's file takes seconds: it says so, and nothing can be started twice. */
    @Test
    fun nothingElseCanBeExportedWhileAFileIsMade() {
        val trips = drives()
        show(state(trips), settings.copy(preparingTrip = trips.first().file), start = trips.first().file.name, export = true)
        compose.onNodeWithText("Preparing the map file…").assertIsDisplayed()
        compose.onNodeWithText("Google Earth").assertIsNotEnabled()
        compose.onNodeWithText("KMZ").assertIsNotEnabled()
    }

    /** It says why until the page is left, so it isn't still there for the next drive. */
    @Test
    fun aFailedExportSaysWhy() {
        val trips = drives()
        show(state(trips), settings.copy(exportNotice = R.string.export_no_gpx), start = trips.first().file.name, export = true)
        compose.onNodeWithText("No app on this phone opens GPX files. OsmAnd and Organic Maps do.").assertIsDisplayed()
        assertTrue(calls.isEmpty())
        compose.onAllNodes(hasDescription("Back")).onFirst().performClick()
        compose.waitForIdle()
        assertEquals(listOf("forget"), calls)
    }

    @Test
    fun deletingADriveAsksFirst() {
        val trips = drives()
        show(state(trips), start = trips.first().file.name)
        compose.onNodeWithContentDescription("Delete this drive?").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(calls.isEmpty())
        compose.onNodeWithContentDescription("Delete this drive?").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf("delete ${trips.first().file.name}"), calls)
    }

    @Test
    fun aDriveThatCannotBeReadSaysSo() {
        val trips = drives()
        trips.first().file.writeText("nothing here")
        compose.setContent { DashTheme(CarTheme.DEFAULT) { MapScreen(state(trips), settings, actions, onClose = {}, startDrive = trips.first().file.name) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("This drive can't be read.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Export to Google Earth or another map").assertIsNotEnabled()
    }

    @Test
    fun beforeAnyDriveItSaysWhatWillAppear() {
        show(state(emptyList()))
        compose.onNodeWithText("No drives yet. Record one, and the road you take appears here.").assertIsDisplayed()
        compose.onNodeWithText("Record drive").performClick()
        assertEquals(listOf("record"), calls)
        save("empty")
    }

    /** While recording, the road grows and the map keeps up with the car. */
    @Test
    fun theRoadGrowsWhileADriveIsRecorded() {
        val all = SampleDrives.long(startMs = 1_794_600_000_000)
        val trips = drives().drop(1)
        fun after(points: Int): TelemetryUiState {
            val road = all.take(points)
            val p = road.last()
            return state(trips).copy(recording = true, recordingSeconds = points.toLong(), road = road, position = LivePosition(p.latitude, p.longitude, 40f, 0L))
        }
        var now by mutableStateOf(after(60))
        compose.setContent { DashTheme(CarTheme.DEFAULT) { MapScreen(now, settings, actions, onClose = {}) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("0.0 km").fetchSemanticsNodes().isEmpty() }
        now = after(120)
        compose.waitForIdle()
        compose.onNodeWithText("2:00").assertIsDisplayed()
        // Each reading eases the map a little further toward the car.
        repeat(40) { i ->
            now = now.copy(snapshot = now.snapshot.copy(speedMps = 17.8 + i / 100.0))
            compose.waitForIdle()
        }
        save("live")
        // The saved drives are a tap away, and so is the way back to the live map.
        compose.onNodeWithContentDescription("Saved drives").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Saved drives").assertIsDisplayed()
        compose.onNodeWithContentDescription("Recording…").performClick()
        compose.waitForIdle()
        // Stopped here, the drive just made opens as soon as it's saved.
        compose.onNodeWithText("Stop recording").performClick()
        assertEquals(listOf("record"), calls)
        now = now.copy(recording = false, road = emptyList(), notice = "Drive saved")
        compose.waitForIdle()
        compose.onNodeWithText("Saved drives").assertIsDisplayed()
        compose.onNodeWithText("Drive saved").assertIsDisplayed()
        val made = File(folder.root, "drive-20261120-120000.csv")
        SampleDrives.save(made, all)
        now = now.copy(trips = TripStore(folder.root).list())
        awaitDrive()
        compose.onNodeWithText("Export to Google Earth or another map").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port-xhdpi", fontScale = 1.5f)
    fun smallPhoneWithLargeText() {
        val trips = drives()
        show(state(trips), settings.copy(useMph = true), start = trips.first().file.name)
        save("drive-320-text150")
        compose.onNodeWithContentDescription("Back").performClick()
        save("list-320-text150")
    }

    /** A trip to another city shares the start of its road with the others, and would shrink them all to a dot. */
    @Test
    fun aLongTripDoesNotShrinkTheRoadsAroundHome() {
        val trips = drives()
        val sheet = MapSheet(trips.first().road.latitudes[0], trips.first().road.longitudes[0])
        val home = trips.map { RoadOnSheet(it, sheet) }
        val alone = overview(home)!!
        for (road in home) assertTrue("every road around home is shown", road.box.left >= alone.left && road.box.right <= alone.right && road.box.top >= alone.top && road.box.bottom <= alone.bottom)

        val start = SampleDrives.long().first()
        val away = List(2_000) { start.copy(timeMs = start.timeMs - 9 * 86_400_000L + it * 1000L, latitude = start.latitude + it * 0.0008, speedMps = 30.0) }
        SampleDrives.save(File(folder.root, "drive-20261101-120000.csv"), away)
        val roads = TripStore(folder.root).list().map { RoadOnSheet(it, sheet) }
        assertEquals(5, roads.size)
        val shown = overview(roads)!!
        assertTrue("the long road itself is ${roads.maxOf { it.box.height }} m", roads.maxOf { it.box.height } > 170_000)
        assertTrue("${shown.height} m high for ${alone.height}", shown.height < alone.height + 7_000)
        assertTrue(shown.left <= alone.left && shown.right >= alone.right && shown.bottom >= alone.bottom)

        // Right after the long trip, all of that trip is what's new.
        assertTrue(overview(roads.reversed())!!.height > 170_000)
    }

    /** From afar, a road changes colour in stretches, not at every reading. */
    @Test
    fun coloursComeInStretches() {
        val inks = IntArray(8) { 100 + it }
        fun colours(strongest: Boolean, step: Float): List<Int> {
            val pieces = RoadPieces()
            val colouring = Colouring(pieces, inks, least = 10f, strongest)
            for (i in 0 until 40) {
                colouring.reading(if (i % 2 == 0) 2 else 6)
                pieces.add(i * step, 0f, (i + 1) * step, 0f)
                colouring.went(step)
            }
            colouring.settle()
            return pieces.inks.take(pieces.size)
        }
        assertEquals("the average speed", setOf(104), colours(strongest = false, step = 2.5f).toSet())
        assertEquals("the hardest push", setOf(106), colours(strongest = true, step = 2.5f).toSet())
        assertEquals("close up, each reading has its own", setOf(102, 106), colours(strongest = false, step = 12f).toSet())
    }

    @Test
    fun theViewFitsWhatItShowsAndZoomsAroundTheFingers() {
        val view = RoadView().apply { size = IntSize(1000, 1600); coveredTop = 200f }
        val box = MapBox(-300f, 100f, 900f, 500f)
        view.show(box, 50f)
        assertEquals(50f, view.screenX(box.left), 0.5f)
        assertEquals(950f, view.screenX(box.right), 0.5f)
        // In the middle of what the bar at the top leaves free.
        assertEquals(900f, (view.screenY(box.top) + view.screenY(box.bottom)) / 2, 0.5f)
        val under = view.sheetX(200f) to view.sheetY(700f)
        view.zoom(3f, Offset(200f, 700f))
        assertEquals(under.first, view.sheetX(200f), 0.1f)
        assertEquals(under.second, view.sheetY(700f), 0.1f)
        view.move(Offset(30f, -40f))
        assertEquals(230f, view.screenX(under.first), 0.5f)
        assertEquals(660f, view.screenY(under.second), 0.5f)
        // However hard it's pinched, there's still something to see.
        repeat(80) { view.zoom(0.5f, Offset.Zero) }
        assertTrue(view.scale > 0f && view.sheetX(1000f).isFinite())
        repeat(80) { view.zoom(2f, Offset.Zero) }
        assertTrue(view.scale < 100f)
        assertTrue(abs(view.x) < 1e8f)
    }
}
