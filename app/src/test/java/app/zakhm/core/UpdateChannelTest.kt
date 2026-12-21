package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateChannelTest {
    @Test
    fun onItsOwnChannelOnlyANewerBuildIsOffered() {
        assertFalse(UpdateChannel.offered(26, UpdateChannel.STABLE, built = UpdateChannel.STABLE, installedCode = 26))
        assertTrue(UpdateChannel.offered(27, UpdateChannel.STABLE, built = UpdateChannel.STABLE, installedCode = 26))
        assertFalse(UpdateChannel.offered(26, UpdateChannel.DEBUG, built = UpdateChannel.DEBUG, installedCode = 26))
    }

    @Test
    fun switchingChannelOffersTheSameVersionButNeverAnOlderOne() {
        // Stable 1.6.5 to debug 1.6.5 and back, without waiting for a newer release.
        assertTrue(UpdateChannel.offered(27, UpdateChannel.DEBUG, built = UpdateChannel.STABLE, installedCode = 27))
        assertTrue(UpdateChannel.offered(27, UpdateChannel.STABLE, built = UpdateChannel.DEBUG, installedCode = 27))
        // Android refuses to install an older version over a newer one.
        assertFalse(UpdateChannel.offered(26, UpdateChannel.DEBUG, built = UpdateChannel.STABLE, installedCode = 27))
    }

    @Test
    fun eachChannelHasItsOwnPlaceOnTheServer() {
        assertEquals("/latest", UpdateChannel.STABLE.latestPath)
        assertEquals("/apk/27", UpdateChannel.STABLE.apkPath(27))
        assertEquals("/debug/latest", UpdateChannel.DEBUG.latestPath)
        assertEquals("/debug/apk/27", UpdateChannel.DEBUG.apkPath(27))
        assertEquals(UpdateChannel.DEBUG, UpdateChannel.of("DEBUG"))
        assertEquals(null, UpdateChannel.of("BETA"))
    }
}
