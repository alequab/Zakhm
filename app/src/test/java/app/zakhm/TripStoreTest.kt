package app.zakhm

import app.zakhm.core.TripFile
import app.zakhm.core.TripPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TripStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun drive(name: String, points: Int) = File(folder.root, "drive-$name.csv").apply {
        writeText(
            (listOf(TripFile.HEADER) + (0 until points).map { i ->
                TripFile.line(TripPoint(1_000L * i, 10.0 + i / 10_000.0, 20.0, 10.0, 0.1, 0.0))
            }).joinToString("\n"),
        )
    }

    @Test
    fun drivesAreNewestFirstAndNotReadAgainUntilTheyChange() {
        val store = TripStore(folder.root)
        drive("20260101-100000", 11)
        val newer = drive("20260102-100000", 21)
        val first = store.list()
        assertEquals(listOf(200.0, 100.0), first.map { it.summary.distanceM })
        val second = store.list()
        assertSame(first[1].summary, second[1].summary)
        // A drive that grew is read again.
        drive("20260102-100000", 31)
        assertEquals(300.0, store.list()[0].summary.distanceM, 1e-6)
        store.delete(newer)
        assertEquals(1, store.list().size)
    }

    @Test
    fun aFileWithNoPathIsLeftOut() {
        drive("20260101-100000", 0)
        assertTrue(TripStore(folder.root).list().isEmpty())
    }
}
