package app.zakhm

import android.Manifest
import android.app.Application
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.CalibrationState
import app.zakhm.core.CarProfile
import app.zakhm.core.LearnedCar
import app.zakhm.core.MountCalibration
import app.zakhm.core.Peaks
import app.zakhm.core.SpeedSource
import app.zakhm.core.StillnessStats
import app.zakhm.core.Vec3
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSensorManager
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The wait for the swipe, in the whole app: its own activity, screen, controller and saved cars, with made-up sensors and GPS. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w432dp-h960dp-port-xxhdpi")
class SwipeToStartTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val gps = app.getSystemService(LocationManager::class.java)
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var controller: TelemetryController
    private lateinit var looper: Looper
    private val state get() = controller.state.value

    private val car = CarProfile(
        id = "a",
        name = "Hatchback",
        mount = MountCalibration(Vec3(0.0, 0.0, 1.0), Vec3(0.0, 1.0, 0.0)),
        peaks = Peaks(accel = 0.31, brake = 0.42, left = 0.28, right = 0.33),
        learned = LearnedCar(gpsLag = 0.4),
    )

    @Before
    fun aPhoneInTheHand() {
        // The whole app looks for updates, and a debug build sends its log: a proxy that isn't there keeps both on this PC.
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", "1")
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        for (type in listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) shadowOf(sensors).addSensor(ShadowSensor.newInstance(type))
        shadowOf(gps).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        CarProfileStore(app).save(listOf(car), car.id)
        // The view model's factory is kept from test to test, with the first test's application in it.
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        val before = ShadowLooper.getAllLoopers().toSet()
        activity = ActivityScenario.launch(MainActivity::class.java)
        looper = ShadowLooper.getAllLoopers().single { it !in before && it.thread.name == "telemetry" }
        activity.onActivity { controller = ViewModelProvider(it)[TelemetryViewModel::class.java].controller }
        settle()
    }

    @After
    fun off() = activity.close()

    private fun settle() {
        shadowOf(looper).idle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    private fun feel(type: Int, v: Vec3) {
        val event = ShadowSensorManager.createSensorEvent(3, type)
        event.values[0] = v.x.toFloat()
        event.values[1] = v.y.toFloat()
        event.values[2] = v.z.toFloat()
        event.timestamp = SystemClock.elapsedRealtimeNanos()
        shadowOf(sensors).sendSensorEventToListeners(event)
    }

    /**
     * A hundred sensor readings a second, a GPS reading at the end of each, and the app's screen 20 times a second.
     * In a hand the phone swings to and fro by about 40 degrees; in its place it lies flat with its top forward.
     * [lean] is how far its top is held up, in radians.
     */
    private fun live(seconds: Int, kmh: Double = 0.0, hand: Boolean = false, lean: Double = 0.0, pushMps2: Double = 0.0, gpsOn: Boolean = true) {
        val background = Handler(looper)
        repeat(seconds * 20) { step ->
            background.post {
                repeat(5) { i ->
                    ShadowSystemClock.advanceBy(Duration.ofMillis(10))
                    val t = SystemClock.elapsedRealtimeNanos() / 1e9
                    val swing = lean + if (hand) 0.7 * sin(2 * PI * 0.8 * t) else 0.0
                    val turning = if (hand) 0.7 * 2 * PI * 0.8 * cos(2 * PI * 0.8 * t) else 0.0
                    val shake = 0.01 * (i % 3 - 1)
                    feel(Sensor.TYPE_GYROSCOPE, Vec3(turning, 0.0, 0.0))
                    feel(Sensor.TYPE_ACCELEROMETER, Vec3(shake, 9.81 * sin(swing) + pushMps2 + shake, 9.81 * cos(swing) + shake))
                }
            }
            shadowOf(looper).idle()
            if (gpsOn && step % 20 == 19) {
                shadowOf(gps).simulateLocation(
                    Location(LocationManager.GPS_PROVIDER).apply {
                        latitude = 50.335
                        longitude = 6.947
                        speed = (kmh / 3.6).toFloat()
                        speedAccuracyMetersPerSecond = 0.3f
                        accuracy = 4f
                        time = 1_794_480_000_000
                        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                    },
                )
                shadowOf(looper).idle()
            }
        }
        settle()
    }

    private fun swipe() {
        compose.onNodeWithText("Swipe to start").performTouchInput { swipeRight() }
        settle()
    }

    private fun leaveFor(minutes: Double) {
        activity.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        settle()
        ShadowSystemClock.advanceBy(Duration.ofMillis((minutes * 60_000).toLong()))
        activity.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        settle()
    }

    @Test
    fun oneUseOfTheAppBecomesOneReport() {
        assumeTrue("only in a build with a server", BuildConfig.REPORTS_URL.isNotEmpty())
        val file = File(app.filesDir, "usage-reports.txt")
        live(2, hand = true)
        leaveFor(0.1)
        assertFalse("nothing is written before it's turned on", file.exists())

        activity.onActivity { ViewModelProvider(it)[TelemetryViewModel::class.java].setSendReports(true) }
        live(3, hand = true)
        swipe()
        live(8)
        activity.recreate()
        settle()
        assertFalse("a rebuild of the screen is not the end of a use", file.exists())
        leaveFor(0.1)
        val report = JSONObject(file.readText())
        assertEquals(1, report.getInt("swipes"))
        assertEquals(3, report.getInt("start_s"))
        assertEquals(0, report.getInt("gps_lost"))
        assertTrue(report.toString(), report.getInt("open_s") in 11..12 && report.has("gps_s") && report.has("g_s"))
    }

    private fun savedCar(): CarProfile {
        // Leaving the app puts what the engine learned into the car and saves it. Not read back from the file:
        // Android's AtomicFile can't replace one that exists on Windows.
        leaveFor(0.1)
        return state.cars.single()
    }

    private fun described(text: String) = compose.onNode(SemanticsMatcher("described as $text") { it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { d -> d.startsWith(text) } == true })

    @Test
    fun nothingIsShownBeforeTheSwipeAndTheSpeedIsThereRightAfterIt() {
        assertTrue(state.waitingForSwipe)
        live(5, kmh = 0.0, hand = true)
        live(8, kmh = 36.0, hand = true)
        assertTrue(state.waitingForSwipe)
        assertNull(state.snapshot.speedMps)
        assertNull(state.snapshot.totalG)
        compose.onNodeWithText("km/h").assertDoesNotExist()
        compose.onNodeWithText("0.42").assertDoesNotExist()
        // The status says how GPS is doing meanwhile.
        compose.onNodeWithText("GPS ·", substring = true).assertIsDisplayed()

        swipe()
        assertFalse(state.waitingForSwipe)
        assertEquals(SpeedSource.LIVE, state.snapshot.speedSource)
        assertEquals(10.0, state.snapshot.speedMps!!, 0.3)
        compose.onNodeWithText("36").assertIsDisplayed()
        compose.onNodeWithText("0.42").assertIsDisplayed()
        // The first sensor readings don't make the last GPS reading look old.
        live(1, kmh = 36.0)
        assertEquals(SpeedSource.LIVE, state.snapshot.speedSource)
        assertEquals(10.0, state.snapshot.speedMps!!, 0.5)
    }

    @Test
    fun theStatusSaysWhenGpsIsLostWhileWaiting() {
        live(3, kmh = 36.0)
        live(6, gpsOn = false)
        compose.onNodeWithText("No speed signal").assertIsDisplayed()
    }

    @Test
    fun aHandBeforeTheSwipeChangesNothingSavedWithTheCar() {
        live(6, hand = true)
        // Held quietly to be read, which doesn't look like a hand, in a standing car and in one that drives.
        live(8, lean = 0.8)
        live(8, lean = 0.2)
        live(8, kmh = 40.0, lean = 0.2, pushMps2 = 3.0)
        for (kmh in listOf(20, 45, 60, 30, 0, 50, 15, 55, 25, 60)) live(3, kmh = kmh.toDouble(), hand = true)
        assertEquals(car, savedCar())
    }

    @Test
    fun theSavedAngleIsComparedBeforeGIsShown() {
        live(4, hand = true)
        swipe()
        live(1)
        assertNull("not before the check", state.snapshot.totalG)
        live(2)
        assertEquals(CalibrationState.READY, state.snapshot.calibration)
        assertNotNull(state.snapshot.longitudinalG)
        assertEquals("the swipe's shaking isn't a peak", car.peaks, state.snapshot.peaks)
        live(2, kmh = 20.0, pushMps2 = 4.9)
        assertTrue("a push counts again", state.snapshot.peaks.accel > 0.4)
    }

    @Test
    fun aLongAbsenceAsksAgainAndAShortOneDoesNot() {
        swipe()
        live(3)
        leaveFor(4.5)
        assertFalse(state.waitingForSwipe)
        live(3)
        leaveFor(5.5)
        assertTrue(state.waitingForSwipe)
        compose.onNodeWithText("Swipe to start").assertIsDisplayed()
        live(3, kmh = 36.0, hand = true)
        assertNull(state.snapshot.speedMps)
        assertEquals(car.peaks, savedCar().peaks)
    }

    @Test
    fun aRebuiltScreenGoesOn() {
        swipe()
        live(2, kmh = 36.0)
        activity.recreate()
        settle()
        assertFalse(state.waitingForSwipe)
        compose.onNodeWithText("36").assertIsDisplayed()
    }

    @Test
    fun aRebuiltScreenStillWaits() {
        activity.recreate()
        settle()
        assertTrue(state.waitingForSwipe)
        swipe()
        assertFalse(state.waitingForSwipe)
    }

    @Test
    fun pickingUpThePhoneInAStandingCarAsksAgain() {
        swipe()
        live(4)
        live(7, hand = true)
        assertTrue(state.waitingForSwipe)
        val before = savedCar()
        live(6, hand = true)
        assertEquals(before, savedCar())
        swipe()
        live(3)
        assertFalse(state.waitingForSwipe)
        assertNotNull(state.snapshot.totalG)
    }

    @Test
    fun aPressOnTheStandingPhoneDoesNotAskAgain() {
        swipe()
        live(4)
        repeat(3) {
            live(1, hand = true)
            live(4)
        }
        assertFalse(state.waitingForSwipe)
    }

    @Test
    fun aHandOnTheMoveNeverTakesTheSpeedAway() {
        swipe()
        live(4, kmh = 30.0)
        live(20, kmh = 30.0, hand = true)
        assertTrue(state.snapshot.phoneInHand)
        assertFalse(state.waitingForSwipe)
        assertEquals(30 / 3.6, state.snapshot.speedMps!!, 0.5)
    }

    @Test
    fun aHandWithoutAnySpeedReadingDoesNotAskAgain() {
        swipe()
        live(4, kmh = 30.0)
        live(20, hand = true, gpsOn = false)
        assertFalse(state.waitingForSwipe)
    }

    @Test
    fun aHandDuringARecordingDoesNotAskAgain() {
        swipe()
        live(3)
        described("Record").performClick()
        settle()
        assertTrue(state.recording)
        live(10, hand = true)
        assertFalse(state.waitingForSwipe)
        assertTrue(state.recording)
    }

    @Test
    fun recordingWaitsForTheSwipe() {
        described("Record").performClick()
        settle()
        assertFalse(state.recording)
        compose.onNodeWithText("Swipe to start first, then record").assertIsDisplayed()
        swipe()
        assertNull("said, done, and gone", state.notice)
        described("Record").performClick()
        settle()
        assertTrue(state.recording)
    }

    @Test
    fun aTapOrAShortDragDoesNotStart() {
        val control = compose.onNodeWithText("Swipe to start")
        control.performClick()
        settle()
        assertTrue(state.waitingForSwipe)
        control.performTouchInput { swipe(centerLeft, center, 200) }
        settle()
        assertTrue(state.waitingForSwipe)
        // It slid back, so another short one doesn't add up to a whole one.
        control.performTouchInput { swipe(centerLeft, center, 200) }
        settle()
        assertTrue(state.waitingForSwipe)
        control.performTouchInput { swipe(centerRight, centerLeft, 200) }
        settle()
        assertTrue("the wrong way", state.waitingForSwipe)
    }

    @Test
    fun aScreenReaderStartsItWithItsOwnAction() {
        val control = compose.onNodeWithText("Swipe to start")
        assertEquals("start", control.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label)
        control.performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertFalse(state.waitingForSwipe)
    }
}
