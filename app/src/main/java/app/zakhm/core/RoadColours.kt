package app.zakhm.core

import java.util.Locale
import kotlin.math.max

/** What the road on a map is coloured by. */
enum class RoadLayer { SPEED, G_FORCE }

/** The colours a drive is drawn in, as `RRGGBB`, the same on the app's own map and in the files it exports. */
object RoadColours {
    /** Slow to fast. */
    val SPEED = listOf("2B6CFF", "00A6E0", "00B894", "5BC236", "C8D21E", "FFB300", "FF6A00", "E81E1E")

    /** Gentle to hard, with where each colour begins, in G. */
    val G_FORCE = listOf("2B6CFF", "00B894", "C8D21E", "FF6A00", "E81E1E")
    val G_STEPS = listOf(0.0, 0.1, 0.2, 0.3, 0.4)

    /** What each kind of hard push is marked in. */
    val EVENTS = mapOf(
        GEventKind.SPEEDING_UP to "2ECC71",
        GEventKind.BRAKING to "E81E1E",
        GEventKind.LEFT_TURN to "FFB300",
        GEventKind.RIGHT_TURN to "FFB300",
    )

    fun gBand(point: TripPoint): Int {
        val g = Trips.combinedG(point) ?: 0.0
        return G_STEPS.indexOfLast { g >= it }.coerceAtLeast(0)
    }

    fun gBandName(band: Int) =
        if (band == G_STEPS.lastIndex) "≥ %.1f G".format(Locale.US, G_STEPS[band]) else "%.1f–%.1f G".format(Locale.US, G_STEPS[band], G_STEPS[band + 1])
}

/** Shares a drive's speeds out over [RoadColours.SPEED], from standing still to its [topMps]. */
class SpeedBands(topMps: Double) {
    /** Metres per second in one band. Never finer than a crawl in traffic, which would be painted red. */
    val step = max(topMps, MIN_TOP_MPS) / RoadColours.SPEED.size

    fun band(mps: Double?) = ((mps ?: 0.0) / step).toInt().coerceIn(0, RoadColours.SPEED.lastIndex)

    companion object {
        private const val MIN_TOP_MPS = 8.0

        fun of(points: List<TripPoint>) = SpeedBands(points.maxOfOrNull { it.speedMps ?: 0.0 } ?: 0.0)
    }
}
