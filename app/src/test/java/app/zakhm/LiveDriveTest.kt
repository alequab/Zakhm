package app.zakhm

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.TripPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
import kotlin.math.abs

/**
 * A drive through the real app: the phone's sensors and GPS go in, the controller, engine and screens
 * work as they do in the car, and the drive is recorded, watched on the map, saved and opened.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w432dp-h960dp-port-xxhdpi")
class LiveDriveTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val gps = app.getSystemService(LocationManager::class.java)
    private lateinit var controller: TelemetryController
    private lateinit var looper: Looper

    private val settings = ScreenSettings(
        useMph = false, rotation = RotationMode.AUTO, obdDevices = emptyList(), scanningForAdapters = false, needsBluetoothPermission = false, language = AppLanguage.ENGLISH,
    )

    private fun actions() = ScreenActions(
        requestPermission = {}, calibrate = {}, resetPeaks = {}, setUseMph = {}, setRotation = {}, setLanguage = {},
        setTheme = { _, _, _ -> }, selectInput = {}, selectObdDevice = {}, requestBluetooth = {}, scanForAdapters = {},
        toggleObdConnection = {}, selectCar = {}, addCar = {}, renameCar = { _, _ -> }, deleteCar = {},
        saveUnknownCarToCurrent = {}, saveUnknownCarAsNew = {}, skipUnknownCar = {}, toggleRecording = { controller.toggleRecording() },
        shareRecording = {}, startUpdate = {}, dismissUpdate = {}, beginReadings = { controller.beginReadings() },
    )

    @Before
    fun aPhoneInTheCar() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        for (type in listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) shadowOf(sensors).addSensor(ShadowSensor.newInstance(type))
        shadowOf(gps).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val before = ShadowLooper.getAllLoopers().toSet()
        controller = TelemetryController(app)
        looper = ShadowLooper.getAllLoopers().single { it !in before && it.thread.name == "telemetry" }
        controller.start()
        shadowOf(looper).idle()
    }

    @After
    fun off() = controller.shutdown()

    private fun feel(type: Int, x: Double, y: Double, z: Double) {
        val event = ShadowSensorManager.createSensorEvent(3, type)
        event.values[0] = x.toFloat()
        event.values[1] = y.toFloat()
        event.values[2] = z.toFloat()
        event.timestamp = SystemClock.elapsedRealtimeNanos()
        shadowOf(sensors).sendSensorEventToListeners(event)
    }

    /** Drives along [road], a second for each point: a hundred sensor readings, then GPS. The phone lies flat, its top forward. */
    private fun drive(road: List<TripPoint>) {
        val background = Handler(looper)
        road.zipWithNext { from, to ->
            val push = to.speedMps!! - from.speedMps!!
            repeat(10) {
                background.post {
                    repeat(10) { i ->
                        ShadowSystemClock.advanceBy(Duration.ofMillis(10))
                        val shake = if (from.speedMps!! > 0) 0.12 * (if (i % 2 == 0) 1 else -1) else 0.01 * (i % 3 - 1)
                        feel(Sensor.TYPE_GYROSCOPE, 0.0, 0.0, 0.0)
                        feel(Sensor.TYPE_ACCELEROMETER, shake, push + shake, 9.81 + shake)
                    }
                }
                shadowOf(looper).idle()
            }
            shadowOf(gps).simulateLocation(
                Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = to.latitude
                    longitude = to.longitude
                    altitude = to.altitudeM ?: 0.0
                    speed = to.speedMps!!.toFloat()
                    speedAccuracyMetersPerSecond = 0.3f
                    accuracy = 4f
                    val ahead = FloatArray(2).also { Location.distanceBetween(from.latitude, from.longitude, to.latitude, to.longitude, it) }
                    bearing = (ahead[1] + 360) % 360
                    time = to.timeMs
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                },
            )
            shadowOf(looper).idle()
            compose.waitForIdle()
        }
        // The app shows its state 20 times a second.
        ShadowSystemClock.advanceBy(Duration.ofMillis(60))
        shadowOf(looper).idle()
    }

    private fun described(text: String) = compose.onNode(SemanticsMatcher("described as $text") { it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { d -> d.startsWith(text) } == true })

    private fun save(name: String) {
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "live-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun aDriveIsRecordedWatchedSavedAndOpened() {
        compose.setContent {
            val state by controller.state.collectAsState()
            TelemetryScreen(state, UpdateState.None, hasPermission = true, settings, actions())
        }
        compose.onNodeWithText("Swipe to start").performTouchInput { swipeRight() }
        compose.waitForIdle()
        shadowOf(looper).idle()
        val road = SampleDrives.long()
        drive(road.subList(0, 25))
        val before = controller.state.value
        assertEquals("the speed on the screen", road[24].speedMps!!, before.snapshot.speedMps!!, 0.8)
        assertNotNull("the map knows where the car is", before.position)
        assertTrue("nothing is kept before recording starts", before.road.isEmpty())
        save("dashboard")

        described("Record").performClick()
        shadowOf(looper).idle()
        described("Map").performClick()
        drive(road.subList(24, 90))
        val now = controller.state.value
        assertTrue(now.recording)
        assertEquals("a point for every second", 65, now.road.size)
        assertEquals(road[89].latitude, now.position!!.latitude, 1e-9)
        now.road.forEachIndexed { i, p ->
            assertEquals("position $i", road[25 + i].longitude, p.longitude, 1e-9)
            assertEquals("speed $i", road[25 + i].speedMps!!, p.speedMps!!, 1.5)
        }
        assertTrue("braking and speeding up are felt", now.road.maxOf { abs(it.forwardG ?: 0.0) } > 0.1)
        compose.onNodeWithText("Stop recording").assertIsDisplayed()
        save("map")

        compose.onNodeWithText("Stop recording").performClick()
        shadowOf(looper).idle()
        // The drive is read back from its file on a thread of its own, then handed to the controller's.
        val deadline = System.nanoTime() + 10_000_000_000
        while (controller.state.value.trips.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(20)
            ShadowSystemClock.advanceBy(Duration.ofMillis(50))
            shadowOf(looper).idle()
        }
        val saved = controller.state.value.trips.single()
        assertEquals(65, TripStore.read(saved.file).size)
        assertEquals("the road for the list", road[25].latitude, saved.road.latitudes[0], 1e-6)
        compose.waitUntil(10_000) { compose.onAllNodes(SemanticsMatcher("play") { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Play the drive") == true }).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Export to Google Earth or another map").assertIsDisplayed()
        save("saved")
    }
}
