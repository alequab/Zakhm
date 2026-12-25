package app.zakhm

import app.zakhm.core.SpeedInput
import app.zakhm.core.TripFile
import app.zakhm.core.TripPoint
import java.io.File
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Made-up drives on made-up roads, for the map's pictures and tests: a car that speeds up, slows
 * for bends, waits at lights and loses GPS once. The place is a race track's, nobody's home.
 */
internal object SampleDrives {
    private const val LATITUDE = 50.3350
    private const val LONGITUDE = 6.9470
    private const val METRES = 111_194.93

    /** Streets of a small town with a ring road, corner by corner, in metres east and north. */
    private val TOWN = listOf(
        0 to 0, 420 to 40, 640 to 330, 1180 to 420, 1260 to 900, 900 to 1240, 1100 to 1680, 1720 to 1820, 2380 to 1540, 2920 to 1660, 3300 to 1240, 3180 to 700, 3560 to 260,
    )
    private val ERRAND = listOf(0 to 0, 420 to 40, 640 to 330, 1180 to 420, 1700 to 300, 1880 to -220, 1420 to -560, 900 to -420)
    private val VILLAGE = listOf(3560 to 260, 3180 to 700, 3300 to 1240, 3720 to 1700, 3560 to 2300, 2900 to 2560, 2300 to 2380, 1720 to 1820)
    private val LAKE = listOf(900 to 1240, 420 to 1420, 160 to 1900, 460 to 2380, 1080 to 2460, 1500 to 2200, 1720 to 1820)

    fun long(startMs: Long = 1_794_480_000_000) = drive(TOWN, startMs, limitKmh = 92.0, stopsAt = listOf(1150.0, 2900.0), lostAt = 4300.0, weakFrom = 5200.0)

    /** Four drives in [folder] as the app saves them, newest first when listed. */
    fun saveAll(folder: File): List<SavedTrip> {
        val day = 86_400_000L
        val drives = listOf(
            long(),
            drive(ERRAND, 1_794_480_000_000 - day, limitKmh = 58.0, stopsAt = listOf(700.0)),
            drive(VILLAGE, 1_794_480_000_000 - 2 * day, limitKmh = 74.0, stopsAt = emptyList()),
            drive(LAKE, 1_794_480_000_000 - 3 * day, limitKmh = 66.0, stopsAt = listOf(1300.0)),
        )
        drives.forEachIndexed { i, points -> save(File(folder, "drive-2026111${9 - i}-120000.csv"), points) }
        return TripStore(folder).list()
    }

    fun save(file: File, points: List<TripPoint>) = file.writeText((listOf(TripFile.HEADER) + points.map(TripFile::line)).joinToString("\n"))

    private class Metre(val east: Double, val north: Double)

    private fun drive(corners: List<Pair<Int, Int>>, startMs: Long, limitKmh: Double, stopsAt: List<Double>, lostAt: Double? = null, weakFrom: Double? = null): List<TripPoint> {
        val way = metreByMetre(corners)
        // How sharply the road turns at each metre, left positive, over 24 m so it has no kinks.
        val turn = DoubleArray(way.size)
        for (i in 12 until way.size - 12) {
            val a = atan2(way[i].north - way[i - 12].north, way[i].east - way[i - 12].east)
            val b = atan2(way[i + 12].north - way[i].north, way[i + 12].east - way[i].east)
            var d = b - a
            if (d > Math.PI) d -= 2 * Math.PI
            if (d < -Math.PI) d += 2 * Math.PI
            turn[i] = d / 12
        }
        // The limit changes along the way, and nobody holds a speed exactly.
        val fastest = DoubleArray(way.size) {
            val allowed = limitKmh / 3.6 * (0.74 + 0.26 * sin(it / 420.0) + 0.05 * sin(it / 61.0)).coerceIn(0.42, 1.0)
            min(allowed, sqrt(4.3 / max(abs(turn[it]), 1e-4)))
        }
        (stopsAt.map { it.toInt() } + listOf(0, way.lastIndex)).forEach { if (it in fastest.indices) fastest[it] = 0.0 }
        for (i in 1 until way.size) fastest[i] = min(fastest[i], sqrt(fastest[i - 1] * fastest[i - 1] + 2 * 2.6))
        for (i in way.size - 2 downTo 0) fastest[i] = min(fastest[i], sqrt(fastest[i + 1] * fastest[i + 1] + 2 * 3.7))

        val random = Random(7)
        val out = ArrayList<TripPoint>()
        var ms = startMs
        var nextPoint = startMs.toDouble()
        var time = startMs.toDouble()
        var hardest = 0.0
        var widest = 0.0
        fun add(i: Int, speed: Double) {
            val doubt = if (weakFrom != null && i > weakFrom && i < weakFrom + 380) 24.0 else 4.0
            val north = way[i].north + random.nextGaussian() * doubt * 0.12
            val east = way[i].east + random.nextGaussian() * doubt * 0.12
            out += TripPoint(
                ms, LATITUDE + north / METRES, LONGITUDE + east / (METRES * cos(Math.toRadians(LATITUDE))), speed, hardest / 9.81, widest / 9.81,
                altitudeM = 420 + 30 * sin(i / 700.0), accuracyM = doubt, speedFrom = SpeedInput.PHONE,
            )
            hardest = 0.0
            widest = 0.0
            ms += 1000
            nextPoint += 1000
        }
        repeat(4) { add(0, 0.0) }
        time = nextPoint
        for (i in 1 until way.size) {
            val v = (fastest[i] + fastest[i - 1]) / 2
            time += 1000 / max(v, 0.6)
            val push = (fastest[i] * fastest[i] - fastest[i - 1] * fastest[i - 1]) / 2
            if (abs(push) > abs(hardest)) hardest = push
            val side = v * v * turn[i]
            if (abs(side) > abs(widest)) widest = side
            while (time >= nextPoint) {
                val lost = lostAt != null && i > lostAt && i < lostAt + 330
                if (lost) {
                    ms += 1000
                    nextPoint += 1000
                } else {
                    add(i, fastest[i])
                }
            }
            if (fastest[i] == 0.0 && i < way.lastIndex) {
                repeat(28) { add(i, 0.0) }
                time = nextPoint
            }
        }
        repeat(5) { add(way.lastIndex, 0.0) }
        return out
    }

    /** The road through the corners, each rounded like a real junction or bend. */
    private fun metreByMetre(corners: List<Pair<Int, Int>>): List<Metre> {
        val rough = ArrayList<Metre>()
        rough += Metre(corners.first().first.toDouble(), corners.first().second.toDouble())
        for (k in 1 until corners.lastIndex) {
            val (px, py) = corners[k - 1]
            val (cx, cy) = corners[k]
            val (nx, ny) = corners[k + 1]
            val before = hypot((cx - px).toDouble(), (cy - py).toDouble())
            val after = hypot((nx - cx).toDouble(), (ny - cy).toDouble())
            val r = min(min(before, after) * 0.42, if (k % 3 == 0) 60.0 else 190.0)
            val ax = cx - (cx - px) / before * r
            val ay = cy - (cy - py) / before * r
            val bx = cx + (nx - cx) / after * r
            val by = cy + (ny - cy) / after * r
            for (s in 0..24) {
                val t = s / 24.0
                rough += Metre((1 - t) * (1 - t) * ax + 2 * (1 - t) * t * cx + t * t * bx, (1 - t) * (1 - t) * ay + 2 * (1 - t) * t * cy + t * t * by)
            }
        }
        rough += Metre(corners.last().first.toDouble(), corners.last().second.toDouble())
        val out = ArrayList<Metre>()
        var carried = 0.0
        for (k in 1 until rough.size) {
            val length = hypot(rough[k].east - rough[k - 1].east, rough[k].north - rough[k - 1].north)
            var at = carried
            while (at < length) {
                val t = at / length
                out += Metre(rough[k - 1].east + (rough[k].east - rough[k - 1].east) * t, rough[k - 1].north + (rough[k].north - rough[k - 1].north) * t)
                at += 1.0
            }
            carried = at - length
        }
        return out
    }
}
