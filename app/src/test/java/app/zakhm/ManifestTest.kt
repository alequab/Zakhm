package app.zakhm

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ManifestTest {
    /** Without it, Android 14 and later end the app as it opens and schedules the update check. 1.6.5 did. */
    @Test
    fun theUpdateCheckMayWaitForTheNetwork() {
        assumeFalse("Google Play's build has no update check", BuildConfig.PLAY_BUILD)
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertTrue(Manifest.permission.ACCESS_NETWORK_STATE in asked)
        assertTrue(Manifest.permission.REQUEST_INSTALL_PACKAGES in asked)
    }
}
