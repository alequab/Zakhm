package app.zakhm.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The flat sheet the app's own map is drawn on: metres east ([x]) and south ([y]) of one
 * place. The app has no map of the world, only the roads it has driven, so all of them share a sheet.
 */
class MapSheet(val latitude: Double, val longitude: Double) {
    private val metresPerLongitude = METRES_PER_DEGREE * cos(Math.toRadians(latitude))

    fun x(longitude: Double): Float {
        // The short way round, for a drive near the 180th meridian.
        val east = ((longitude - this.longitude + 540.0) % 360.0) - 180.0
        return (east * metresPerLongitude).toFloat()
    }

    fun y(latitude: Double): Float = ((this.latitude - latitude) * METRES_PER_DEGREE).toFloat()

    companion object {
        /** On a sphere of 6,371 km, the one [Trips.metersBetween] measures on. */
        const val METRES_PER_DEGREE = 111_194.93
    }
}

/** A box on a [MapSheet], in metres. */
data class MapBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centreX get() = (left + right) / 2
    val centreY get() = (top + bottom) / 2

    fun touches(o: MapBox) = left <= o.right && right >= o.left && top <= o.bottom && bottom >= o.top

    fun grown(by: Float) = MapBox(left - by, top - by, right + by, bottom + by)
}

/**
 * The course of one drive with only the points its shape and colours need, so a hundred drives
 * fit in memory, and draw together as the map of every road driven.
 */
class RoadShape(
    val latitudes: DoubleArray,
    val longitudes: DoubleArray,
    /** Metres per second at each point, for the colours. */
    val speeds: FloatArray,
    /** Where each unbroken piece begins; GPS was lost before it. */
    val pieces: IntArray,
) {
    val size get() = latitudes.size
    val isEmpty get() = size < 2

    fun pieceStart(index: Int) = pieces.binarySearch(index) >= 0

    companion object {
        val EMPTY = RoadShape(DoubleArray(0), DoubleArray(0), FloatArray(0), IntArray(0))

        /** A point nearer than this to the line through its neighbours doesn't change how the road looks. */
        const val TOLERANCE_M = 3.0

        fun of(points: List<TripPoint>): RoadShape {
            if (points.size < 2) return EMPTY
            val bands = SpeedBands.of(points)
            val kept = ArrayList<TripPoint>()
            val pieces = ArrayList<Int>()
            for (piece in Trips.segments(points)) {
                pieces += kept.size
                val sheet = MapSheet(piece.first().latitude, piece.first().longitude)
                val keep = BooleanArray(piece.size)
                keep[0] = true
                keep[piece.lastIndex] = true
                // Where the colour changes, the point stays, or a straight road would lose its speeds.
                for (i in 1 until piece.size) if (bands.band(piece[i].speedMps) != bands.band(piece[i - 1].speedMps)) keep[i] = true
                val x = FloatArray(piece.size) { sheet.x(piece[it].longitude) }
                val y = FloatArray(piece.size) { sheet.y(piece[it].latitude) }
                var from = 0
                for (i in 1..piece.lastIndex) {
                    if (!keep[i]) continue
                    simplify(x, y, from, i, keep)
                    from = i
                }
                piece.filterIndexedTo(kept) { i, _ -> keep[i] }
            }
            return RoadShape(
                DoubleArray(kept.size) { kept[it].latitude },
                DoubleArray(kept.size) { kept[it].longitude },
                FloatArray(kept.size) { (kept[it].speedMps ?: 0.0).toFloat() },
                pieces.toIntArray(),
            )
        }

        /** Marks the points between [from] and [to] that stand out from the straight line, the furthest first (Douglas-Peucker). */
        private fun simplify(x: FloatArray, y: FloatArray, from: Int, to: Int, keep: BooleanArray) {
            val open = ArrayDeque<IntArray>()
            open.addLast(intArrayOf(from, to))
            while (open.isNotEmpty()) {
                val (a, b) = open.removeLast()
                var furthest = 0.0
                var at = -1
                for (i in a + 1 until b) {
                    val d = distanceToLine(x[i], y[i], x[a], y[a], x[b], y[b])
                    if (d > furthest) {
                        furthest = d
                        at = i
                    }
                }
                if (at < 0 || furthest < TOLERANCE_M) continue
                keep[at] = true
                open.addLast(intArrayOf(a, at))
                open.addLast(intArrayOf(at, b))
            }
        }

        /** How far a place is from the straight piece of road between two others. */
        fun distanceToLine(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Double {
            val dx = (bx - ax).toDouble()
            val dy = (by - ay).toDouble()
            val length = dx * dx + dy * dy
            val along = if (length == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / length).coerceIn(0.0, 1.0)
            return hypot(px - (ax + along * dx), py - (ay + along * dy))
        }
    }
}

/** What a mark on the road says. */
enum class RoadMarkKind { START, END, TOP_SPEED, LAUNCH, SPEEDING_UP, BRAKING, LEFT_TURN, RIGHT_TURN, STOP, GPS_LOST, DISTANCE }

/** Something worth marking on a drive, at the point with this [index]. */
class RoadMark(
    val kind: RoadMarkKind,
    val index: Int,
    /** G for a push, seconds for a stop or lost GPS, metres for a distance. */
    val value: Double = 0.0,
    val braking: Braking? = null,
    val launch: Launch? = null,
)

/**
 * One drive in full, ready to draw and to read: where every point lies on the sheet, how far
 * along the drive it is, and what's worth marking.
 */
class DriveRoad(
    val points: List<TripPoint>,
    val sheet: MapSheet,
    launchTargetsMps: List<Double>,
    metresPerPost: Double,
    /** False while it's still being driven: the road has no end yet. */
    finished: Boolean = true,
) {
    val x = FloatArray(points.size) { sheet.x(points[it].longitude) }
    val y = FloatArray(points.size) { sheet.y(points[it].latitude) }

    /** Metres from the start to each point, measured the way the summary measures them. */
    val along = FloatArray(points.size)

    /**
     * Milliseconds to each point when the drive is played back, with the waits cut short: nobody
     * wants to watch a red light.
     */
    val clock = FloatArray(points.size)

    /** Where each unbroken piece begins. */
    val pieces: IntArray

    val speedBands = SpeedBands.of(points)

    /** Each point's colour by speed and by G-force, worked out once: the map goes through them all for every picture it draws. */
    private val speedColours = ByteArray(points.size) { speedBands.band(points[it].speedMps).toByte() }
    private val gColours = ByteArray(points.size) { RoadColours.gBand(points[it]).toByte() }

    val marks: List<RoadMark>
    val box: MapBox?

    init {
        var total = 0.0
        var played = 0.0
        for (i in 1 until points.size) {
            total += Trips.distanceBetween(points[i - 1], points[i])
            along[i] = total.toFloat()
            val still = (points[i].speedMps ?: 0.0) <= Trips.STILL_MPS && (points[i - 1].speedMps ?: 0.0) <= Trips.STILL_MPS
            played += (points[i].timeMs - points[i - 1].timeMs).coerceIn(0, if (still) STILL_STEP_MS else MAX_STEP_MS)
            clock[i] = played.toFloat()
        }
        val starts = ArrayList<Int>()
        for (i in points.indices) if (i == 0 || points[i].timeMs - points[i - 1].timeMs > Trips.GAP_MS) starts += i
        pieces = starts.toIntArray()
        marks = marks(launchTargetsMps, metresPerPost, total, finished)
        box = if (points.isEmpty()) null else MapBox(x.min(), y.min(), x.max(), y.max())
    }

    val lengthM get() = along.lastOrNull() ?: 0f

    fun colours(layer: RoadLayer) = if (layer == RoadLayer.SPEED) speedColours else gColours

    fun pieceStart(index: Int) = pieces.binarySearch(index) >= 0

    private fun marks(launchTargetsMps: List<Double>, metresPerPost: Double, total: Double, finished: Boolean): List<RoadMark> {
        if (points.size < 2) return emptyList()
        val at = HashMap<Long, Int>(points.size * 2)
        points.forEachIndexed { i, p -> at.putIfAbsent(p.timeMs, i) }
        fun index(p: TripPoint) = at[p.timeMs] ?: 0
        val out = ArrayList<RoadMark>()
        out += RoadMark(RoadMarkKind.START, 0)
        if (finished) out += RoadMark(RoadMarkKind.END, points.lastIndex)
        points.indices.filter { points[it].speedMps != null }.maxByOrNull { points[it].speedMps!! }
            ?.takeIf { points[it].speedMps!! > Trips.STILL_MPS }
            ?.let { out += RoadMark(RoadMarkKind.TOP_SPEED, it, points[it].speedMps!!) }
        val events = Trips.events(points)
        val brakings = Trips.brakings(points, events).associateBy { it.event }
        events.forEach { event ->
            val kind = when (event.kind) {
                GEventKind.SPEEDING_UP -> RoadMarkKind.SPEEDING_UP
                GEventKind.BRAKING -> RoadMarkKind.BRAKING
                GEventKind.LEFT_TURN -> RoadMarkKind.LEFT_TURN
                GEventKind.RIGHT_TURN -> RoadMarkKind.RIGHT_TURN
            }
            out += RoadMark(kind, index(event.point), event.g, braking = brakings[event]?.takeIf { it.from !== it.to })
        }
        Trips.launches(points, launchTargetsMps).forEach { out += RoadMark(RoadMarkKind.LAUNCH, index(it.start), launch = it) }
        Trips.stops(points).forEach { out += RoadMark(RoadMarkKind.STOP, index(it.from), it.seconds.toDouble()) }
        Trips.gaps(points).forEach { (before, after) -> out += RoadMark(RoadMarkKind.GPS_LOST, index(before), (after.timeMs - before.timeMs) / 1000.0) }
        Trips.distancePosts(points, postSpacing(total, metresPerPost)).forEach { out += RoadMark(RoadMarkKind.DISTANCE, index(it.point), it.distanceM) }
        return out
    }

    /** The point nearest to a place on the sheet, with how far off it is in metres. */
    fun nearest(px: Float, py: Float): Pair<Int, Double>? {
        var best = -1
        var least = Double.MAX_VALUE
        for (i in points.indices) {
            val d = hypot((x[i] - px).toDouble(), (y[i] - py).toDouble())
            if (d < least) {
                least = d
                best = i
            }
        }
        return if (best < 0) null else best to least
    }

    /** Where playback is after [ms], as a point's index with a share of the way to the next. */
    fun placeAtClock(ms: Float): Float {
        if (points.size < 2) return 0f
        val found = clock.binarySearch(ms)
        if (found >= 0) return found.toFloat()
        val next = -found - 1
        if (next == 0) return 0f
        if (next > clock.lastIndex) return clock.lastIndex.toFloat()
        val step = clock[next] - clock[next - 1]
        return next - 1 + if (step > 0f) (ms - clock[next - 1]) / step else 0f
    }

    /** The first point at least [metres] along the drive. */
    fun indexAlong(metres: Float): Int {
        val found = along.binarySearch(metres)
        return (if (found >= 0) found else -found - 1).coerceIn(0, maxOf(points.lastIndex, 0))
    }

    /**
     * The way the car was going at a point, in degrees from north, or null where it stood still
     * all along. It looks a few metres each way, or GPS wobble would turn it sideways.
     */
    fun heading(index: Int): Float? {
        if (points.isEmpty()) return null
        val from = pieces.last { it <= index }
        val to = (pieces.firstOrNull { it > index } ?: points.size) - 1
        var a = index
        var b = index
        while (hypot(x[b] - x[a], y[b] - y[a]) < HEADING_REACH_M && (a > from || b < to)) {
            if (b < to) b++
            if (a > from && hypot(x[b] - x[a], y[b] - y[a]) < HEADING_REACH_M) a--
        }
        if (hypot(x[b] - x[a], y[b] - y[a]) < 1f) return null
        // North is up, and y grows downward.
        return ((Math.toDegrees(kotlin.math.atan2((x[b] - x[a]).toDouble(), (y[a] - y[b]).toDouble())) + 360) % 360).toFloat()
    }

    companion object {
        private const val HEADING_REACH_M = 8f
        private const val STILL_STEP_MS = 60L
        private const val MAX_STEP_MS = 2_000L
        private const val MAX_POSTS = 60

        /** Posts one unit apart, or a round number of units when that would be too many. */
        fun postSpacing(totalM: Double, metresPerUnit: Double): Double {
            val units = totalM / metresPerUnit
            return listOf(1, 2, 5, 10, 20, 50, 100).first { units / it <= MAX_POSTS || it == 100 } * metresPerUnit
        }
    }
}

/** Ways to hand a drive to map programs that don't open files. */
object MapLinks {
    /** Google Maps takes a start, an end and nine places between. */
    private const val MAX_BETWEEN = 9

    /** Closer together than this, more places only make the link longer. */
    private const val MIN_SPACING_M = 250.0

    /**
     * A link that opens the drive in Google Maps as a route through places spread evenly along
     * it. Google Maps opens no KMZ or GPX files, and draws its own way between the places.
     */
    fun googleMaps(points: List<TripPoint>): String? {
        if (points.size < 2) return null
        val along = DoubleArray(points.size)
        for (i in 1 until points.size) along[i] = along[i - 1] + Trips.metersBetween(points[i - 1], points[i])
        val total = along.last()
        val between = (total / MIN_SPACING_M).toInt().minus(1).coerceIn(0, MAX_BETWEEN)
        val stops = (1..between).map { n ->
            val target = total * n / (between + 1)
            points[along.indices.minBy { abs(along[it] - target) }]
        }.distinct()
        fun place(p: TripPoint) = "%.5f,%.5f".format(Locale.US, p.latitude, p.longitude)
        val via = if (stops.isEmpty()) "" else "&waypoints=" + stops.joinToString("%7C", transform = ::place)
        return "https://www.google.com/maps/dir/?api=1&origin=${place(points.first())}&destination=${place(points.last())}$via&travelmode=driving"
    }
}
