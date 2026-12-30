package app.zakhm

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zakhm.core.CarTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w432dp-h960dp-port-xxhdpi")
class UsageReportsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = File(context.filesDir, "usage-reports.txt")
    private val sent = mutableListOf<JSONObject>()
    private var answer: () -> Int = { 200 }

    private val reports = UsageReports(context, "https://server.example/metrics") { _, body ->
        sent += JSONObject(String(body))
        answer()
    }

    private fun report(n: Int) = mapOf<String, Any>("open_s" to n)

    @Test
    fun nothingIsKeptOrSentUntilItIsTurnedOn() {
        assertTrue(reports.available)
        assertFalse(reports.on)
        reports.add(report(1))
        reports.send()
        assertFalse(file.exists())
        assertEquals(0, sent.size)
    }

    @Test
    fun aReportIsSentOnceWithWhatTheServerExpects() {
        reports.turn(true)
        reports.add(report(1))
        reports.add(report(2))
        reports.send()
        reports.send()
        val body = sent.single()
        assertEquals(setOf("v", "id", "app", "code", "store", "android", "phone", "reports"), body.keys().asSequence().toSet())
        assertTrue(body.getString("id").matches(Regex("[0-9a-f]{32}")))
        assertEquals(if (BuildConfig.PLAY_BUILD) "play" else "github", body.getString("store"))
        assertEquals(35, body.getInt("android"))
        assertEquals(listOf(1, 2), (0..1).map { body.getJSONArray("reports").getJSONObject(it).getInt("open_s") })
        assertTrue(body.getJSONArray("reports").getJSONObject(0).getString("day").matches(Regex("\\d{4}-\\d\\d-\\d\\d")))
        assertFalse(file.exists())
    }

    @Test
    fun aReportWaitsForAServerThatCantTakeIt() {
        reports.turn(true)
        reports.add(report(1))
        for (failure in listOf({ 500 }, { 429 }, { throw IOException() }, { throw IllegalStateException() })) {
            answer = failure
            reports.send()
            assertTrue(file.exists())
        }
        // One it refuses for good would be refused again.
        answer = { 400 }
        reports.send()
        assertFalse(file.exists())
    }

    /** An app that ends at every start writes the same report again and again. */
    @Test
    fun aReportWrittenWhileOthersAreSentStaysEvenIfItIsTheSame() {
        reports.turn(true)
        reports.add(report(1))
        answer = { reports.add(report(1)); 200 }
        reports.send()
        assertEquals(1, JSONObject(file.readText()).getInt("open_s"))
    }

    @Test
    fun onlyTheNewestAreKeptAndACutOffLineIsLeftOut() {
        reports.turn(true)
        repeat(25) { reports.add(report(it)) }
        file.appendText("\n{\"open_s\":99,\"cra")
        reports.send()
        val list = sent.single().getJSONArray("reports")
        assertEquals(20, list.length())
        assertEquals(5, list.getJSONObject(0).getInt("open_s"))
    }

    @Test
    fun manyCrashesGoInPartsTheServerTakes() {
        reports.turn(true)
        repeat(20) { reports.add(report(it) + ("crash" to "x\n".repeat(2000))) }
        while (file.exists()) reports.send()
        assertTrue(sent.size > 1)
        assertTrue(sent.all { it.toString().toByteArray().size < 32 * 1024 })
        assertEquals((0..19).toList(), sent.flatMap { body -> body.getJSONArray("reports").let { list -> (0 until list.length()).map { list.getJSONObject(it).getInt("open_s") } } })
    }

    @Test
    fun turningItOffForgetsTheReportsAndTheNumber() {
        reports.turn(true)
        reports.add(report(1))
        reports.send()
        reports.add(report(2))
        reports.turn(false)
        assertFalse(file.exists())
        reports.turn(true)
        reports.add(report(3))
        reports.send()
        assertNotEquals(sent[0].getString("id"), sent[1].getString("id"))
        assertEquals(1, sent[1].getJSONArray("reports").length())
    }

    @Test
    fun aCrashIsWrittenAndStillReachesAndroid() {
        val seen = mutableListOf<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        try {
            CrashNote.write = { seen += it; error("the note failed too") }
            val crash = IllegalStateException()
            try {
                Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), crash)
            } catch (_: IllegalStateException) {
            }
            assertEquals(listOf<Throwable>(crash), seen)
        } finally {
            CrashNote.write = null
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    private fun tools(sendReports: Boolean?, arabic: Boolean = false, recording: Boolean = false, openPolicy: () -> Unit = {}, onChoice: (Boolean) -> Unit = {}) = compose.setContent {
        DashTheme(CarTheme.DEFAULT) {
            Box(Modifier.fillMaxSize().background(Background).padding(horizontal = 12.dp, vertical = 8.dp)) {
                SettingsScreen(
                    TelemetryUiState(recording = recording),
                    ScreenSettings(
                        useMph = false, rotation = RotationMode.AUTO, obdDevices = emptyList(), scanningForAdapters = false, needsBluetoothPermission = false,
                        language = if (arabic) AppLanguage.ARABIC else AppLanguage.ENGLISH, sendReports = sendReports, thisBuild = "1.8.0 (30)",
                    ),
                    ScreenActions(
                        requestPermission = {}, calibrate = {}, resetPeaks = {}, setUseMph = {}, setRotation = {}, setLanguage = {},
                        setTheme = { _, _, _ -> }, selectInput = {}, selectObdDevice = {}, requestBluetooth = {}, scanForAdapters = {},
                        toggleObdConnection = {}, selectCar = {}, addCar = {}, renameCar = { _, _ -> }, deleteCar = {},
                        saveUnknownCarToCurrent = {}, saveUnknownCarAsNew = {}, skipUnknownCar = {}, toggleRecording = {},
                        shareRecording = {}, startUpdate = {}, dismissUpdate = {}, setSendReports = onChoice, openPrivacyPolicy = openPolicy,
                    ),
                    onClose = {},
                    startPage = "TOOLS",
                )
            }
        }
    }

    private fun save(name: String) {
        compose.waitForIdle()
        val root = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name${if (BuildConfig.PLAY_BUILD) "-play" else ""}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theToolsPageAsksAndSaysWhatIsSent() {
        val chosen = mutableListOf<Boolean>()
        tools(sendReports = false) { chosen += it }
        compose.onNodeWithText("never your location", substring = true).assertExists()
        compose.onNodeWithText("only if you're 16 or older", substring = true).assertExists()
        compose.onNodeWithText("Send reports").performScrollTo().performClick()
        assertEquals(listOf(true), chosen)
        compose.onNodeWithText("This build: \u20661.8.0 (30)\u2069").assertExists()
        save("tools-reports")
    }

    @Test
    @Config(qualifiers = "ar-w320dp-h568dp-port-xhdpi", fontScale = 1.5f)
    fun theToolsPageInArabicOnASmallPhone() {
        tools(sendReports = true, arabic = true)
        compose.onNodeWithText("أرسل التقارير").performScrollTo().assertIsDisplayed()
        save("tools-reports-ar-320-text150")
        compose.onNodeWithText("قراءة سياسة الخصوصية").performScrollTo().assertIsDisplayed()
        save("tools-privacy-ar-320-text150")
    }

    @Test
    fun aBuildWithNoServerHasNoSuchChoice() {
        var opened = 0
        tools(sendReports = null, openPolicy = { opened++ })
        compose.onNodeWithText("Help improve Zakhm").assertDoesNotExist()
        // Google wants the policy inside the app, whatever the build sends.
        compose.onNodeWithText("Read the privacy policy").performScrollTo().performClick()
        assertEquals(1, opened)
        save("tools-privacy")
    }

    @Test
    fun thePolicyCannotBeOpenedWhileADriveIsRecorded() {
        tools(sendReports = false, recording = true)
        compose.onNodeWithText("Read the privacy policy").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun bothLanguagesOpenTheSamePublicPolicy() {
        val page = "https://github.com/alequab/Zakhm/blob/main/PRIVACY.md"
        assertEquals("$page#english", context.getString(R.string.privacy_url))
        val arabic = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("ar")) })
        assertEquals(page, arabic.getString(R.string.privacy_url))
    }
}
