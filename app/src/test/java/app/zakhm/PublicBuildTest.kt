package app.zakhm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PublicBuildTest {
    @Test
    fun thePublicBuildKeepsNoDebugLogAndCarriesNoKey() {
        assumeFalse("only for the public build", BuildConfig.DEBUG_BUILD)
        val context = ApplicationProvider.getApplicationContext<Context>()
        DebugLog.init(context)
        DebugLog.log("TEST", "must not be kept")
        DebugLog.setEnabled(true)
        DebugLog.sendNow()
        assertFalse(File(context.filesDir, "debug.log").exists())
        assertFalse(DebugLog.state.value.enabled)
        assertEquals("", BuildConfig.DEBUG_KEY)
        assertEquals("STABLE", BuildConfig.UPDATE_CHANNEL)
    }
}
