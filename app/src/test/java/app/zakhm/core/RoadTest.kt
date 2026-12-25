package app.zakhm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The app's own map: where each drive's road lies, how it is thinned out, and what is marked on it. */
class RoadTest {
    private val start = 1_700_000_000_000L

    /** A drive from positions in metres east and north of a made-up place, one a second. */
    private fun drive(places: List<Pair<Double, Double>>, speed: (Int) -> Double = { 10.0 }, side: (Int) -> Double = { 0.0 }, forward: (Int) -> Double = { 0.0 }, time: (Int) -> Long = { it * 1000L }) =
        places.mapIndexed { i, (east, north) ->
            TripPoint(
                start + time(i),
                50.335 + north / MapSheet.METRES_PER_DEGREE,
                6.947 + east / (MapSheet.METRES_PER_DEGREE * cos(Math.toRadians(50.335))),
                speed(i), forward(i), side(i),
            )
        }

    private fun road(points: List<TripPoint>) = DriveRoad(points, MapSheet(50.335, 6.947), listOf(60 / 3.6, 100 / 3.6), 1000.0)

    @Test
    fun theSheetKeepsRealDistancesAndDirections() {
        val sheet = MapSheet(50.335, 6.947)
        val a = TripPoint(0, 50.385, 6.867, null, null, null)
        val b = TripPoint(0, 50.315, 7.007, null, null, null)
        val onSheet = hypot((sheet.x(b.longitude) - sheet.x(a.longitude)).toDouble(), (sheet.y(b.latitude) - sheet.y(a.latitude)).toDouble())
        assertEquals(1.0, onSheet / Trips.metersBetween(a, b), 0.002)
        assertTrue("east is to the right", sheet.x(b.longitude) > sheet.x(a.longitude))
        assertTrue("south is down", sheet.y(b.latitude) > sheet.y(a.latitude))
    }

    @Test
    fun aDriveAcrossThe180thMeridianStaysInOnePiece() {
        val sheet = MapSheet(-17.0, 179.99)
        assertTrue(sheet.x(-179.99) in 2000f..2300f)
    }

    @Test
    fun aStraightRoadAtOneSpeedNeedsOnlyItsEnds() {
        val shape = RoadShape.of(drive((0..600).map { it * 10.0 to 0.0 }))
        assertEquals(2, shape.size)
        assertEquals(6.947, shape.longitudes.first(), 1e-9)
    }

    @Test
    fun aThinnedRoadStaysWithinAFewMetresOfTheRealOne() {
        // A winding road of 9 km.
        val points = drive((0..900).map { it * 10.0 to 120 * sin(it / 40.0) + 30 * sin(it / 7.0) }, speed = { 12 + 6 * sin(it / 60.0) })
        val shape = RoadShape.of(points)
        assertTrue("${shape.size} of ${points.size} points kept", shape.size < points.size / 3)
        val sheet = MapSheet(50.335, 6.947)
        val x = FloatArray(shape.size) { sheet.x(shape.longitudes[it]) }
        val y = FloatArray(shape.size) { sheet.y(shape.latitudes[it]) }
        val worst = points.maxOf { p ->
            (1 until shape.size).minOf { RoadShape.distanceToLine(sheet.x(p.longitude), sheet.y(p.latitude), x[it - 1], y[it - 1], x[it], y[it]) }
        }
        assertTrue("the thinned road is up to $worst m off", worst <= RoadShape.TOLERANCE_M + 0.1)
    }

    @Test
    fun aStraightRoadKeepsItsColours() {
        // Faster and faster on a dead straight road.
        val points = drive((0..300).map { it * 20.0 to 0.0 }, speed = { it / 10.0 })
        val bands = SpeedBands.of(points)
        val seen = RoadShape.of(points).speeds.map { bands.band(it.toDouble()) }.toSet()
        assertEquals(RoadColours.SPEED.indices.toSet(), seen)
    }

    @Test
    fun aBreakInGpsIsABreakInTheRoad() {
        val points = drive((0..100).map { it * 10.0 to 0.0 }, time = { if (it < 50) it * 1000L else it * 1000L + 30_000 })
        val shape = RoadShape.of(points)
        assertEquals(2, shape.pieces.size)
        assertTrue(shape.pieceStart(shape.pieces[1]))
        assertFalse(shape.pieceStart(shape.pieces[1] + 1))
        val road = road(points)
        assertEquals(listOf(0, 50), road.pieces.toList())
        assertEquals(1, road.marks.count { it.kind == RoadMarkKind.GPS_LOST })
        assertEquals(31.0, road.marks.single { it.kind == RoadMarkKind.GPS_LOST }.value, 0.01)
    }

    @Test
    fun aDriveOfOnePlaceDrawsNothingAndBreaksNothing() {
        assertTrue(RoadShape.of(drive(listOf(0.0 to 0.0))).isEmpty)
        assertTrue(RoadShape.of(emptyList()).isEmpty)
        val road = road(drive(listOf(0.0 to 0.0)))
        assertTrue(road.marks.isEmpty())
        assertNull(road.heading(0))
        assertEquals(0, road.indexAlong(50f))
        assertNull(road(emptyList()).box)
        assertNull(road(emptyList()).nearest(0f, 0f))
    }

    @Test
    fun marksSitWhereThingsHappened() {
        // Pull away hard, cruise, turn left hard, brake hard, wait half a minute, go on.
        val speed = { i: Int -> when { i < 3 -> 0.0; i < 13 -> (i - 2) * 2.9; i < 60 -> 29.0; i < 66 -> 29.0 - (i - 59) * 4.8; i < 100 -> 0.0; else -> 10.0 } }
        var east = 0.0
        val points = drive(
            (0..160).map { i -> east += speed(i); east to 0.0 },
            speed = speed,
            forward = { i -> when { i in 3..12 -> 0.32; i in 60..65 -> -0.5; else -> 0.0 } },
            side = { i -> if (i in 30..33) 0.45 else 0.0 },
        )
        val road = road(points)
        fun at(kind: RoadMarkKind) = road.marks.filter { it.kind == kind }
        assertEquals(0, at(RoadMarkKind.START).single().index)
        assertEquals(160, at(RoadMarkKind.END).single().index)
        assertEquals(29.0, at(RoadMarkKind.TOP_SPEED).single().value, 1e-9)
        assertTrue(at(RoadMarkKind.SPEEDING_UP).single().index in 3..12)
        assertTrue(at(RoadMarkKind.LEFT_TURN).single().index in 30..33)
        val braking = at(RoadMarkKind.BRAKING).single()
        assertTrue(braking.index in 60..65)
        assertEquals(29.0, braking.braking!!.from.speedMps!!, 1e-9)
        // Down to 0.2 m/s, which counts as standing.
        assertEquals(65, at(RoadMarkKind.STOP).single().index)
        assertEquals(2, at(RoadMarkKind.LAUNCH).single().launch!!.reached.size)
        assertEquals(listOf(1000.0), at(RoadMarkKind.DISTANCE).map { it.value }.take(1))
        assertTrue(at(RoadMarkKind.RIGHT_TURN).isEmpty())
    }

    @Test
    fun readingTheRoadFindsThePlaceAndTheWay() {
        // North for 1 km, then east.
        val points = drive((0..200).map { i -> if (i <= 100) 0.0 to i * 10.0 else (i - 100) * 10.0 to 1000.0 })
        val road = road(points)
        assertEquals(0f, road.heading(50)!!, 1f)
        assertEquals(90f, road.heading(150)!!, 1f)
        val (index, off) = road.nearest(road.x[150] + 3f, road.y[150] + 4f)!!
        assertEquals(150, index)
        assertEquals(5.0, off, 0.1)
        assertEquals(1990f, road.along[199], 1f)
        assertEquals(50, road.indexAlong(road.along[50]))
        assertEquals(200, road.indexAlong(1e9f))
    }

    @Test
    fun standingStillTheWayComesFromTheRoadAround() {
        // Stopped at the 50th point for a minute, facing east.
        val points = drive((0..160).map { i -> (if (i < 50) i else if (i < 110) 50 else i - 60) * 8.0 to 0.0 })
        assertEquals(90f, road(points).heading(80)!!, 1f)
    }

    @Test
    fun googleMapsGetsARouteThroughTheDrive() {
        val points = drive((0..2000).map { 3000 * cos(it * 2 * PI / 2000) to 3000 * sin(it * 2 * PI / 2000) })
        val before = Locale.getDefault()
        val link = try {
            // Arabic digits would make a link nothing opens.
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            MapLinks.googleMaps(points)!!
        } finally {
            Locale.setDefault(before)
        }
        assertTrue(link, link.startsWith("https://www.google.com/maps/dir/?api=1&origin=50.33500,6.9"))
        assertTrue(link, link.endsWith("&travelmode=driving"))
        val places = link.substringAfter("waypoints=").substringBefore("&").split("%7C")
        assertEquals("Google Maps takes nine places between the ends", 9, places.size)
        assertTrue(link, places.all { Regex("-?\\d+\\.\\d{5},-?\\d+\\.\\d{5}").matches(it) })
        // Spread evenly: a tenth of the circle, about 1.9 km, from one to the next.
        val spots = places.map { val (a, b) = it.split(","); TripPoint(0, a.toDouble(), b.toDouble(), null, null, null) }
        spots.zipWithNext().forEach { (a, b) -> assertEquals(1854.0, Trips.metersBetween(a, b), 40.0) }
    }

    @Test
    fun aShortDriveNeedsNoPlacesBetween() {
        val link = MapLinks.googleMaps(drive((0..30).map { it * 10.0 to 0.0 }))!!
        assertFalse(link, link.contains("waypoints"))
        assertNull(MapLinks.googleMaps(drive(listOf(0.0 to 0.0))))
    }

    @Test
    fun aLongDriveIsThinnedQuickly() {
        // Three hours, one point a second.
        val points = drive((0..10_800).map { it * 15.0 to 400 * sin(it / 90.0) + 60 * sin(it / 13.0) }, speed = { 15 + 10 * sin(it / 50.0) })
        val from = System.nanoTime()
        val shape = RoadShape.of(points)
        val ms = (System.nanoTime() - from) / 1e6
        println("3 h drive: ${points.size} points thinned to ${shape.size} in ${"%.0f".format(Locale.US, ms)} ms")
        assertTrue(shape.size < 4000)
        assertTrue("$ms ms", ms < 1500)
    }
}
