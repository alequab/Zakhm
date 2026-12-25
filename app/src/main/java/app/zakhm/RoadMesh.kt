package app.zakhm

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Straight pieces of a road on the screen, each in its own colour. A piece that starts where the one before it ended goes on from it. */
internal class RoadPieces {
    /** Four numbers each: from x, y to x, y. */
    var ends = FloatArray(512)
        private set
    var inks = IntArray(128)
        private set
    var size = 0
        private set

    fun add(x1: Float, y1: Float, x2: Float, y2: Float, ink: Int = 0) {
        if (x1 == x2 && y1 == y2) return
        if (size == inks.size) {
            ends = ends.copyOf(ends.size * 2)
            inks = inks.copyOf(inks.size * 2)
        }
        ends[4 * size] = x1
        ends[4 * size + 1] = y1
        ends[4 * size + 2] = x2
        ends[4 * size + 3] = y2
        inks[size++] = ink
    }

    /** Gives every piece from the one numbered [first] on the same colour. */
    fun paint(first: Int, ink: Int) = inks.fill(ink, first, size)
}

/**
 * Roads as triangles with a soft edge, drawn in one call, the last added on top.
 *
 * Android's own thick lines are too slow for a map that follows a finger. It works out a long path
 * on the processor again for each frame, and separate lines one at a time: 80 to 240 ms a frame on
 * a cheap phone.
 */
internal class RoadMesh(
    /** The graphics chip takes triangles since Android 10. Before that, the pieces are drawn as lines. */
    private val triangles: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
) {
    /** One call can't number more corners than fit in 16 bits. */
    private class Part {
        var places = FloatArray(4096)
        var inks = IntArray(2048)
        var order = ShortArray(9216)
        var corners = 0
        var steps = 0

        /** Four corners across the road: clear, full, full, clear. [joined] fills the way from the four before. */
        fun rib(x: Float, y: Float, acrossX: Float, acrossY: Float, aheadX: Float, aheadY: Float, inner: Float, outer: Float, ink: Int, joined: Boolean) {
            if (corners + 4 > inks.size) {
                places = places.copyOf(places.size * 2)
                inks = inks.copyOf(inks.size * 2)
            }
            if (steps + 18 > order.size) order = order.copyOf(order.size * 2)
            for (i in 0..3) {
                val reach = if (i == 0 || i == 3) outer else inner
                val side = if (i < 2) -reach else reach
                places[2 * (corners + i)] = x + acrossX * side + aheadX * reach
                places[2 * (corners + i) + 1] = y + acrossY * side + aheadY * reach
                inks[corners + i] = if (i == 0 || i == 3) ink and 0xFFFFFF else ink
            }
            if (joined) {
                for (a in corners - 4..corners - 2) {
                    order[steps++] = a.toShort()
                    order[steps++] = (a + 1).toShort()
                    order[steps++] = (a + 4).toShort()
                    order[steps++] = (a + 1).toShort()
                    order[steps++] = (a + 5).toShort()
                    order[steps++] = (a + 4).toShort()
                }
            }
            corners += 4
        }
    }

    private val parts = arrayListOf(Part())
    private var used = 0
    private val lines = ArrayList<Triple<RoadPieces, Float, Int?>>()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun clear() {
        parts.forEach {
            it.corners = 0
            it.steps = 0
        }
        used = 0
        lines.clear()
    }

    /** A road [width] pixels wide with round ends and corners, all in [ink] or each piece in its own. */
    fun add(pieces: RoadPieces, width: Float, ink: Int? = null) {
        if (!triangles) {
            lines += Triple(pieces, width, ink)
            return
        }
        val inner = max(width / 2 - 0.5f, 0f)
        val outer = width / 2 + 0.5f
        val ends = pieces.ends
        // Across the start of a piece: square, or halfway between two pieces that meet at a gentle bend.
        var cutX = 0f
        var cutY = 0f
        var goesOn = false
        for (i in 0 until pieces.size) {
            val part = room()
            val at = 4 * i
            val x1 = ends[at]
            val y1 = ends[at + 1]
            val x2 = ends[at + 2]
            val y2 = ends[at + 3]
            val length = hypot(x2 - x1, y2 - y1)
            val dx = (x2 - x1) / length
            val dy = (y2 - y1) / length
            val colour = ink ?: pieces.inks[i]
            fun roundEnd(x: Float, y: Float, dx: Float, dy: Float) {
                for (k in SINES.indices) part.rib(x, y, -dy * COSINES[k], dx * COSINES[k], dx * SINES[k], dy * SINES[k], inner, outer, colour, joined = k > 0)
            }
            if (!goesOn) {
                roundEnd(x1, y1, -dx, -dy)
                cutX = -dy
                cutY = dx
            }
            part.rib(x1, y1, cutX, cutY, 0f, 0f, inner, outer, colour, joined = false)
            goesOn = false
            cutX = -dy
            cutY = dx
            if (i + 1 < pieces.size && ends[at + 4] == x2 && ends[at + 5] == y2) {
                val next = hypot(ends[at + 6] - x2, ends[at + 7] - y2)
                val nx = (ends[at + 6] - x2) / next
                val ny = (ends[at + 7] - y2) / next
                val straight = dx * nx + dy * ny
                if (straight > GENTLE) {
                    goesOn = true
                    cutX = (-dy - ny) / (1 + straight)
                    cutY = (dx + nx) / (1 + straight)
                }
            }
            part.rib(x2, y2, cutX, cutY, 0f, 0f, inner, outer, colour, joined = true)
            if (!goesOn) roundEnd(x2, y2, dx, dy)
        }
    }

    private fun room(): Part {
        if (parts[used].corners > MAX_CORNERS) {
            used++
            if (used == parts.size) parts += Part()
        }
        return parts[used]
    }

    fun draw(canvas: Canvas) {
        pen.color = Color.WHITE
        for (part in parts) {
            if (part.steps > 0) canvas.drawVertices(Canvas.VertexMode.TRIANGLES, 2 * part.corners, part.places, 0, null, 0, part.inks, 0, part.order, 0, part.steps, pen)
        }
        for ((pieces, width, ink) in lines) {
            pen.strokeWidth = width
            for (i in 0 until pieces.size) {
                pen.color = ink ?: pieces.inks[i]
                canvas.drawLines(pieces.ends, 4 * i, 4, pen)
            }
        }
    }

    private companion object {
        /** Leaves room for one more piece with two round ends. */
        const val MAX_CORNERS = 65_000

        /** The cosine of the sharpest bend two pieces are cut to fit: 25 degrees. */
        const val GENTLE = 0.906f

        /** A quarter turn, for round ends that look round up to 100 pixels wide. */
        val SINES = FloatArray(9) { sin(it * PI / 16).toFloat() }
        val COSINES = FloatArray(9) { cos(it * PI / 16).toFloat() }
    }
}
