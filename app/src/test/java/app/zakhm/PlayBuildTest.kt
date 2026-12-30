package app.zakhm

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Google Play refuses an app that updates itself. Run with -PzakhmPlayBuild=true; skipped in the other builds. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlayBuildTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun onlyThePlayBuild() = assumeTrue(BuildConfig.PLAY_BUILD)

    @Test
    fun asksForNothingAnUpdaterNeeds() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        val updaters = setOf(
            Manifest.permission.REQUEST_INSTALL_PACKAGES, Manifest.permission.RECEIVE_BOOT_COMPLETED,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_NETWORK_STATE,
        )
        assertEquals(emptySet<String>(), asked intersect updaters)
    }

    @Test
    fun hasNoUpdaterAndNoKey() {
        assertEquals("", BuildConfig.UPDATE_URL)
        assertEquals("", BuildConfig.DEBUG_KEY)
        assertFalse(BuildConfig.DEBUG_BUILD)
        assertNull(Updater.check(app))
        val parts = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_ACTIVITIES)
        val names = listOfNotNull(parts.services, parts.receivers, parts.activities).flatMap { it.toList() }.map { it.name }
        assertFalse(names.toString(), names.any { it in setOf("app.zakhm.UpdateJob", "app.zakhm.InstallReceiver", "app.zakhm.InstallResultActivity") })
    }
}
