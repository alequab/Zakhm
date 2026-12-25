package app.zakhm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The map's roads, made of triangles, look like the same roads drawn as one of Android's thick paths. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RoadMeshTest {
    private val side = 900

    private fun picture(draw: (Canvas) -> Unit): IntArray {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        draw(canvas)
        return IntArray(side * side).also { bitmap.getPixels(it, 0, side, 0, 0, side, side) }
    }

    private fun apart(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))

    /** Before Android 10 the pieces are drawn as lines, whose soft edges add up where they overlap: they may be a little brighter. */
    private fun assertLooksLikeOnePath(road: RoadPieces, width: Float) {
        val path = Path()
        for (i in 0 until road.size) {
            val (x1, y1, x2, y2) = road.ends.copyOfRange(4 * i, 4 * i + 4).toList()
            if (i == 0 || road.ends[4 * i - 2] != x1 || road.ends[4 * i - 1] != y1) path.moveTo(x1, y1)
            path.lineTo(x2, y2)
        }
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = width
            color = Color.WHITE
        }
        val exact = picture { it.drawPath(path, pen) }
        val drawn = exact.count { it != Color.BLACK }
        assertTrue("something is drawn", drawn > 5_000)
        fun light(p: IntArray) = p.sumOf { Color.red(it).toLong() }.toDouble()
        for ((triangles, brighter) in listOf(true to 0.01, false to 0.12)) {
            val ours = picture { canvas -> RoadMesh(triangles).also { it.add(road, width, Color.WHITE) }.draw(canvas) }
            val wrong = ours.indices.count { apart(ours[it], exact[it]) > 90 }
            assertTrue("$width wide, triangles $triangles: $wrong of $drawn pixels look different", wrong < drawn * 0.002)
            val share = light(ours) / light(exact)
            assertTrue("$width wide, triangles $triangles: $share of the light", share in 0.99..1 + brighter)
        }
    }

    @Test
    fun bendsCornersAndEnds() {
        val road = RoadPieces()
        // A gentle bend, a right angle, a turn back on itself, and a piece on its own.
        var x = 100f
        var y = 700f
        for (i in 0..60) {
            val turn = i * 0.05
            val nx = x + (9 * cos(turn)).toFloat()
            val ny = y - (9 * sin(turn)).toFloat()
            road.add(x, y, nx, ny)
            x = nx
            y = ny
        }
        for ((dx, dy) in listOf(0f to -220f, 260f to 0f, -200f to 12f)) {
            road.add(x, y, x + dx, y + dy)
            x += dx
            y += dy
        }
        road.add(700f, 700f, 820f, 640f)
        for (width in listOf(6f, 18f, 42f)) assertLooksLikeOnePath(road, width)
    }

    /** At a stop, GPS wanders about, and the road is a scribble of short sharp turns. */
    @Test
    fun aScribble() {
        val random = Random(3)
        val road = RoadPieces()
        var x = 450f
        var y = 450f
        repeat(400) {
            val nx = (x + random.nextGaussian().toFloat() * 14).coerceIn(100f, 800f)
            val ny = (y + random.nextGaussian().toFloat() * 14).coerceIn(100f, 800f)
            road.add(x, y, nx, ny)
            x = nx
            y = ny
        }
        assertLooksLikeOnePath(road, 12f)
    }

    @Test
    fun theLastAddedLiesOnTop() {
        val road = RoadPieces().apply { add(100f, 450f, 800f, 450f, Color.RED) }
        val across = RoadPieces().apply { add(450f, 100f, 450f, 800f, Color.GREEN) }
        for (triangles in listOf(true, false)) {
            val mesh = RoadMesh(triangles)
            mesh.add(road, 60f, Color.GRAY)
            mesh.add(road, 30f)
            mesh.add(across, 30f)
            val pixels = picture(mesh::draw)
            fun at(x: Int, y: Int) = pixels[y * side + x]
            assertEquals(Color.GRAY, at(300, 472))
            assertEquals(Color.RED, at(300, 450))
            assertEquals(Color.GREEN, at(450, 450))
            assertEquals(Color.BLACK, at(300, 482))
        }
    }

    /** One call can only number so many corners: a day's driving takes several, and none of it goes missing. */
    @Test
    fun moreRoadThanOneCallHolds() {
        val road = RoadPieces()
        var x = 50f
        var y = 60f
        var step = 1f
        repeat(20_000) {
            if (x + step !in 50f..850f) {
                road.add(x, y, x, y + 9f)
                y += 9f
                step = -step
            }
            road.add(x, y, x + step * 2, y)
            x += step * 2
        }
        assertTrue("$y", max(x, y) < side)
        assertLooksLikeOnePath(road, 5f)
    }

    @Test
    fun aMeshCanBeLaidAgain() {
        val mesh = RoadMesh()
        val road = RoadPieces().apply { add(100f, 100f, 800f, 800f, Color.WHITE) }
        mesh.add(road, 40f)
        mesh.clear()
        assertTrue(picture(mesh::draw).all { it == Color.BLACK })
    }
}
