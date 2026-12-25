package app.zakhm

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zakhm.core.DriveRoad
import app.zakhm.core.MapBox
import app.zakhm.core.MapSheet
import app.zakhm.core.RoadColours
import app.zakhm.core.RoadLayer
import app.zakhm.core.RoadMark
import app.zakhm.core.RoadMarkKind
import app.zakhm.core.RoadShape
import app.zakhm.core.SpeedBands
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A colour written as `RRGGBB`. */
internal fun rgb(hex: String) = Color(0xFF000000 or hex.toLong(16))

internal val SpeedColours = RoadColours.SPEED.map(::rgb)
internal val GColours = RoadColours.G_FORCE.map(::rgb)
internal val SpeedInks = IntArray(SpeedColours.size) { SpeedColours[it].toArgb() }
internal val GInks = IntArray(GColours.size) { GColours[it].toArgb() }

/** A saved drive's course on the sheet, for the map of every road driven. */
internal class RoadOnSheet(val trip: SavedTrip, sheet: MapSheet) {
    val shape: RoadShape = trip.road
    val x = FloatArray(shape.size) { sheet.x(shape.longitudes[it]) }
    val y = FloatArray(shape.size) { sheet.y(shape.latitudes[it]) }
    val box = MapBox(x.min(), y.min(), x.max(), y.max())
    val starts = BooleanArray(shape.size) { shape.pieceStart(it) }

    /** How far a place is from this road, in metres. */
    fun distanceTo(px: Float, py: Float): Double {
        var least = Double.MAX_VALUE
        for (i in 1 until shape.size) {
            if (!starts[i]) least = min(least, RoadShape.distanceToLine(px, py, x[i - 1], y[i - 1], x[i], y[i]))
        }
        return least
    }
}

/** The car on the sheet: where it is and which way it goes. */
internal class CarOnSheet(val x: Float, val y: Float, val headingDegrees: Float?)

/**
 * What part of the sheet the map shows. Only drawing reads it, so moving the map redraws it
 * without working out anything else on the screen again.
 */
@Stable
internal class RoadView {
    /** The place in the middle, in metres on the sheet. */
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set

    /** Pixels per metre; 0 until there's something to show. */
    var scale by mutableFloatStateOf(0f)
        private set
    var size by mutableStateOf(IntSize.Zero)

    /** Pixels at the top that a bar covers, kept clear when something is fitted into the view. */
    var coveredTop = 0f

    private var motion: Job? = null

    /** From the sheet to the screen, as it is now. For many points take one [Lens]: every reading of [x] or [scale] is noted by Compose. */
    fun lens() = Lens(scale, size.width / 2f - x * scale, size.height / 2f - y * scale, size.width.toFloat(), size.height.toFloat())

    fun screenX(sheetX: Float) = (sheetX - x) * scale + size.width / 2f
    fun screenY(sheetY: Float) = (sheetY - y) * scale + size.height / 2f
    fun sheetX(screenX: Float) = (screenX - size.width / 2f) / scale + x
    fun sheetY(screenY: Float) = (screenY - size.height / 2f) / scale + y

    /** The part of the sheet in view. */
    fun visible(margin: Float = 0f) = MapBox(sheetX(-margin), sheetY(-margin), sheetX(size.width + margin), sheetY(size.height + margin))

    fun move(by: Offset) {
        if (scale <= 0f) return
        x -= by.x / scale
        y -= by.y / scale
    }

    fun zoom(by: Float, around: Offset) {
        if (scale <= 0f) return
        val beforeX = sheetX(around.x)
        val beforeY = sheetY(around.y)
        scale = (scale * by).coerceIn(MIN_SCALE, MAX_SCALE)
        // What was under the fingers stays under them.
        x += beforeX - sheetX(around.x)
        y += beforeY - sheetY(around.y)
    }

    fun halt() {
        motion?.cancel()
        motion = null
    }

    private class Look(val x: Float, val y: Float, val scale: Float)

    /** How to look at [box] so all of it shows, with [padding] pixels around it. */
    private fun lookAt(box: MapBox, padding: Float): Look? {
        if (size.width == 0 || size.height == 0) return null
        val width = (size.width - 2 * padding).coerceAtLeast(1f)
        val height = (size.height - coveredTop - 2 * padding).coerceAtLeast(1f)
        val fitted = min(width / max(box.width, MIN_FIT_M), height / max(box.height, MIN_FIT_M)).coerceIn(MIN_SCALE, MAX_SCALE)
        return Look(box.centreX, box.centreY - coveredTop / 2 / fitted, fitted)
    }

    fun show(box: MapBox, padding: Float) {
        halt()
        val look = lookAt(box, padding) ?: return
        x = look.x
        y = look.y
        scale = look.scale
    }

    /** Glides to [box]; any touch takes over at once. */
    fun glideTo(box: MapBox, padding: Float, scope: CoroutineScope) {
        val look = lookAt(box, padding) ?: return
        glide(look, scope)
    }

    fun glideZoom(by: Float, around: Offset, scope: CoroutineScope) {
        if (scale <= 0f) return
        val target = (scale * by).coerceIn(MIN_SCALE, MAX_SCALE)
        val px = sheetX(around.x)
        val py = sheetY(around.y)
        glide(Look(px - (around.x - size.width / 2f) / target, py - (around.y - size.height / 2f) / target, target), scope)
    }

    fun glideOver(sheetX: Float, sheetY: Float, scope: CoroutineScope) = glide(Look(sheetX, sheetY, scale), scope)

    private fun glide(to: Look, scope: CoroutineScope) {
        if (scale <= 0f) {
            x = to.x
            y = to.y
            scale = to.scale
            return
        }
        halt()
        val from = Look(x, y, scale)
        motion = scope.launch {
            Animatable(0f).animateTo(1f, tween(GLIDE_MS, easing = FastOutSlowInEasing)) {
                val t = value
                scale = exp(ln(from.scale) + (ln(to.scale) - ln(from.scale)) * t)
                // Zooming, the place moves in step with the zoom, or it would swing out of view midway.
                val share = if (abs(to.scale - from.scale) < from.scale * 0.01f) t else (1 / from.scale - 1 / scale) / (1 / from.scale - 1 / to.scale)
                x = from.x + (to.x - from.x) * share
                y = from.y + (to.y - from.y) * share
            }
        }
    }

    /** Carries on after a flick, slowing down. */
    fun drift(velocity: Offset, scope: CoroutineScope) {
        halt()
        motion = scope.launch {
            var last = Offset.Zero
            Animatable(Offset.Zero, Offset.VectorConverter).animateDecay(velocity, exponentialDecay(frictionMultiplier = 1.6f)) {
                move(value - last)
                last = value
            }
        }
    }

    /** Eases toward a moving car, called again with each new reading. */
    fun follow(car: CarOnSheet, comfortable: Float) {
        if (motion?.isActive == true) return
        if (scale <= 0f) {
            x = car.x
            y = car.y
            scale = comfortable
            return
        }
        x += (car.x - x) * FOLLOW_EASE
        y += (car.y - y) * FOLLOW_EASE
    }

    companion object {
        /** About a continent across a phone, and a car length across a thumb. */
        private const val MIN_SCALE = 0.0002f
        private const val MAX_SCALE = 24f

        /** A drive around the block still shows some road around it. */
        private const val MIN_FIT_M = 60f
        private const val GLIDE_MS = 380
        private const val FOLLOW_EASE = 0.2f
    }
}

/** The view at one moment, in plain numbers. */
internal class Lens(val scale: Float, private val left: Float, private val top: Float, val width: Float, val height: Float) {
    fun x(sheetX: Float) = sheetX * scale + left
    fun y(sheetY: Float) = sheetY * scale + top
}

private const val DOUBLE_TAP_MS = 300L
private const val MIN_FLING = 250f

/** Drag, pinch, flick and double tap, as on any map. A tap is answered at once. */
private fun Modifier.mapGestures(view: RoadView, scope: CoroutineScope, onMoved: () -> Unit, onTap: (Offset) -> Unit) = pointerInput(view) {
    val tracker = VelocityTracker()
    var lastTap = 0L
    var lastPlace = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown()
        view.halt()
        tracker.resetTracking()
        var moved = false
        var dragged = Offset.Zero
        var pinched = 1f
        do {
            val event = awaitPointerEvent()
            val pan = event.calculatePan()
            val zoom = event.calculateZoom()
            if (!moved) {
                dragged += pan
                pinched *= zoom
                val spread = abs(1 - pinched) * event.calculateCentroidSize(useCurrent = false)
                if (dragged.getDistance() > viewConfiguration.touchSlop || spread > viewConfiguration.touchSlop) {
                    moved = true
                    onMoved()
                }
            }
            if (moved) {
                if (zoom != 1f) view.zoom(zoom, event.calculateCentroid(useCurrent = false))
                if (pan != Offset.Zero) view.move(pan)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            // Only one finger's flick carries on; lifting out of a pinch doesn't.
            if (event.changes.size == 1) tracker.addPointerInputChange(event.changes[0]) else tracker.resetTracking()
        } while (event.changes.any { it.pressed })
        if (moved) {
            val v = tracker.calculateVelocity()
            if (hypot(v.x, v.y) > MIN_FLING) view.drift(Offset(v.x, v.y), scope)
        } else {
            val now = down.uptimeMillis
            if (now - lastTap < DOUBLE_TAP_MS && (down.position - lastPlace).getDistance() < 3 * viewConfiguration.touchSlop) {
                onMoved()
                view.glideZoom(2.2f, down.position, scope)
                lastTap = 0L
            } else {
                lastTap = now
                lastPlace = down.position
                onTap(down.position)
            }
        }
    }
}

/**
 * The app's own map: a plain sheet with a grid for scale, every road driven in the road's grey,
 * and one drive on top of them in the colours of its speed or G-force. There are no streets on
 * it but the ones the car has taken.
 */
@Composable
internal fun RoadMap(
    view: RoadView,
    others: List<RoadOnSheet>,
    drive: DriveRoad?,
    layer: RoadLayer,
    useMph: Boolean,
    description: String,
    modifier: Modifier = Modifier,
    /** The place being read, as a point's index with a share of the way to the next. */
    cursor: () -> Float? = { null },
    /** The car now. On a drive still being recorded, the road reaches up to it. */
    car: () -> CarOnSheet? = { null },
    selected: RoadMark? = null,
    onMoved: () -> Unit = {},
    onTap: (Offset) -> Unit = {},
) {
    val colors = LocalDash.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val moved by rememberUpdatedState(onMoved)
    val tapped by rememberUpdatedState(onTap)
    val zoomIn = stringResource(R.string.map_zoom_in)
    val zoomOut = stringResource(R.string.map_zoom_out)
    val metre = stringResource(R.string.unit_m)
    val far = stringResource(if (useMph) R.string.unit_mi else R.string.unit_km)
    val metresPerFar = if (useMph) METERS_PER_MILE else METERS_PER_KM
    val density = LocalDensity.current
    val marks = remember(drive, metresPerFar, density) { drive?.let { rankedMarks(it, measurer, metresPerFar) }.orEmpty() }
    val mesh = remember { RoadMesh() }

    Spacer(
        modifier
            .clipToBounds()
            .onSizeChanged { view.size = it }
            .mapGestures(view, scope, { moved() }) { tapped(it) }
            .semantics {
                contentDescription = description
                val middle = { Offset(view.size.width / 2f, view.size.height / 2f) }
                customActions = listOf(
                    CustomAccessibilityAction(zoomIn) { moved(); view.glideZoom(2f, middle(), scope); true },
                    CustomAccessibilityAction(zoomOut) { moved(); view.glideZoom(0.5f, middle(), scope); true },
                )
            }
            .drawWithCache {
                val ruler = ruler(view.scale, metre, far, metresPerFar, measurer, colors)
                val lens = view.lens()
                val shown = lens.scale > 0f
                val now = car()?.takeIf { shown }?.let { Offset(lens.x(it.x), lens.y(it.y)) }
                val widths = RoadWidths(this, lens.scale)
                mesh.clear()
                if (shown) {
                    val old = otherRoads(lens, others, drive)
                    mesh.add(old, widths.old + widths.edge, lerp(colors.background, colors.roadEdge, 0.55f).toArgb())
                    mesh.add(old, widths.old, colors.road.toArgb())
                }
                val lost = if (shown && drive != null) layDrive(mesh, lens, drive, layer, widths, now, colors) else emptyList()
                val badges = if (shown && drive != null) placedMarks(lens, drive, marks) else emptyList()
                val dashes = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx()))
                onDrawBehind {
                    drawRect(colors.background)
                    ruler?.let { grid(view, it.gridM, colors) }
                    lost.forEach { (from, to) -> drawLine(colors.secondary, from, to, 2.dp.toPx(), StrokeCap.Round, dashes) }
                    mesh.draw(drawContext.canvas.nativeCanvas)
                    badges.forEach { drawMark(it, it.mark === selected, colors) }
                    val at = cursor()
                    if (drive != null && at != null) placeAt(lens, drive, at)?.let { (place, heading) -> carArrow(place, heading, colors) }
                    now?.let { carArrow(it, car()?.headingDegrees, colors) }
                    ruler?.let { drawRuler(it, colors) }
                }
            },
    )
}

/** How wide roads are drawn: enough to see and touch from afar, and to scale once close. */
private class RoadWidths(density: Density, scale: Float) {
    val edge = with(density) { 3.dp.toPx() }
    private val real = REAL_ROAD_M * scale
    val road = max(with(density) { 11.dp.toPx() }, real).coerceAtMost(with(density) { 30.dp.toPx() })
    val old = max(with(density) { 5.dp.toPx() }, real).coerceAtMost(road)
    val colour = road * 0.56f

    private companion object {
        const val REAL_ROAD_M = 8f
    }
}

/** Points closer together than this on the screen say nothing more. */
private const val MIN_STEP_PX = 2.2f

/** Every road driven but the one on top. */
private fun otherRoads(lens: Lens, roads: List<RoadOnSheet>, drive: DriveRoad?): RoadPieces {
    val out = RoadPieces()
    val margin = 40f
    val driven = drive?.points?.firstOrNull()?.timeMs
    for (road in roads) {
        val box = road.box
        val seen = lens.x(box.left) < lens.width + margin && lens.x(box.right) > -margin && lens.y(box.top) < lens.height + margin && lens.y(box.bottom) > -margin
        if (!seen || road.trip.summary.startMs == driven) continue
        val starts = road.starts
        var lastX = 0f
        var lastY = 0f
        for (i in starts.indices) {
            val x = lens.x(road.x[i])
            val y = lens.y(road.y[i])
            if (!starts[i]) {
                val last = i + 1 == starts.size || starts[i + 1]
                if (!last && abs(x - lastX) + abs(y - lastY) < MIN_STEP_PX) continue
                if (max(x, lastX) > -margin && min(x, lastX) < lens.width + margin && max(y, lastY) > -margin && min(y, lastY) < lens.height + margin) out.add(lastX, lastY, x, y)
            }
            lastX = x
            lastY = y
        }
    }
    return out
}

/** A colour goes on for at least this much of the road's width. */
private const val COLOUR_STRETCH = 0.5f

/** Colours [pieces] in stretches of at least [least] pixels. From afar, a colour for each reading would look like scales. */
internal class Colouring(private val pieces: RoadPieces, private val inks: IntArray, private val least: Float, private val strongest: Boolean) {
    private var first = 0
    private var length = 0f
    private var readings = 0
    private var sum = 0
    private var most = 0
    var ink = inks[0]
        private set

    fun reading(band: Int) {
        readings++
        sum += band
        most = max(most, band)
    }

    fun went(pixels: Float) {
        length += pixels
        if (length >= least) settle()
    }

    /** The stretch ends here, in the colour of its average, or of its strongest reading. */
    fun settle() {
        if (readings == 0) return
        ink = inks[if (strongest) most else (sum + readings / 2) / readings]
        pieces.paint(first, ink)
        first = pieces.size
        length = 0f
        readings = 0
        sum = 0
        most = 0
    }
}

/** Worse than this, GPS may put the road on the wrong side of the street. */
private const val WEAK_GPS_M = 15.0
private const val ARROW_EVERY_DP = 92f

/** Further than this, the last point isn't where the car just was. */
private const val MAX_LEAD_PX = 400f

/**
 * Lays [drive] on [mesh]: where GPS was unsure, the road's edge and surface, the drive's colour down
 * the middle and arrows for its way. With a car still on it, the road goes on from the last GPS
 * reading up to where the car is [now].
 *
 * Returns the gaps where GPS was lost: nothing is known in between.
 */
private fun Density.layDrive(mesh: RoadMesh, lens: Lens, drive: DriveRoad, layer: RoadLayer, widths: RoadWidths, now: Offset?, colors: DashColors): List<Pair<Offset, Offset>> {
    val bands = drive.colours(layer)
    val road = RoadPieces()
    val colouring = Colouring(road, if (layer == RoadLayer.SPEED) SpeedInks else GInks, widths.road * COLOUR_STRETCH, strongest = layer == RoadLayer.G_FORCE)
    val arrows = RoadPieces()
    val lost = ArrayList<Pair<Offset, Offset>>()
    val every = ARROW_EVERY_DP.dp.toPx()
    val margin = 60f
    val right = lens.width + margin
    val bottom = lens.height + margin
    val count = drive.points.size

    var piece = 0
    var lastX = 0f
    var lastY = 0f
    var sinceArrow = every / 2
    var doubt: RoadPieces? = null
    var doubtM = 0.0
    fun endDoubt() {
        doubt?.let { mesh.add(it, max((2 * doubtM * lens.scale).toFloat(), 18.dp.toPx()), lerp(colors.background, colors.secondary, 0.18f).toArgb()) }
        doubt = null
        doubtM = 0.0
    }
    for (i in 0 until count) {
        val x = lens.x(drive.x[i])
        val y = lens.y(drive.y[i])
        if (piece < drive.pieces.size && drive.pieces[piece] == i) {
            piece++
            endDoubt()
            if (i > 0) lost += Offset(lens.x(drive.x[i - 1]), lens.y(drive.y[i - 1])) to Offset(x, y)
            lastX = x
            lastY = y
            continue
        }
        colouring.reading(bands[i].toInt())
        val last = i + 1 == count || (piece < drive.pieces.size && drive.pieces[piece] == i + 1)
        if (!last && abs(x - lastX) + abs(y - lastY) < MIN_STEP_PX) continue
        val inView = max(x, lastX) > -margin && min(x, lastX) < right && max(y, lastY) > -margin && min(y, lastY) < bottom
        if (inView) road.add(lastX, lastY, x, y)
        val length = hypot(x - lastX, y - lastY)
        colouring.went(length)
        if (last) colouring.settle()
        val accuracy = drive.points[i].accuracyM ?: 0.0
        if (accuracy > WEAK_GPS_M) {
            val pieces = doubt ?: RoadPieces().also { doubt = it }
            if (inView) pieces.add(lastX, lastY, x, y)
            doubtM = max(doubtM, accuracy)
        } else {
            endDoubt()
        }
        sinceArrow += length
        if (sinceArrow >= every) {
            sinceArrow = 0f
            if (inView) drive.heading(i)?.let { arrows.arrowhead((x + lastX) / 2, (y + lastY) / 2, it, widths.road * 0.36f) }
        }
        lastX = x
        lastY = y
    }
    endDoubt()
    if (now != null && count > 0 && hypot(now.x - lastX, now.y - lastY) < MAX_LEAD_PX) road.add(lastX, lastY, now.x, now.y, colouring.ink)

    mesh.add(road, widths.road + widths.edge, colors.roadEdge.toArgb())
    mesh.add(road, widths.road, colors.road.toArgb())
    mesh.add(road, widths.colour)
    // Arrows as wide as the road, dark under white, so they show on any of its colours.
    val thick = max(2.2.dp.toPx(), widths.road * 0.17f)
    mesh.add(arrows, thick + 2.dp.toPx(), MARK_INK.toArgb())
    mesh.add(arrows, thick, Color.White.toArgb())
    return lost
}

/** Two pieces that meet in a point, [reach] to each side, the way [heading] says. */
private fun RoadPieces.arrowhead(x: Float, y: Float, heading: Float, reach: Float) {
    val turn = Math.toRadians(heading.toDouble())
    val aheadX = (sin(turn) * reach * 0.55).toFloat()
    val aheadY = (-cos(turn) * reach * 0.55).toFloat()
    val sideX = (cos(turn) * reach).toFloat()
    val sideY = (sin(turn) * reach).toFloat()
    add(x - sideX - aheadX, y - sideY - aheadY, x + aheadX, y + aheadY)
    add(x + aheadX, y + aheadY, x + sideX - aheadX, y + sideY - aheadY)
}

/** Where a cursor stands on the screen, with the way the car went there. */
private fun placeAt(lens: Lens, drive: DriveRoad, cursor: Float): Pair<Offset, Float?>? {
    if (drive.points.isEmpty()) return null
    val i = cursor.toInt().coerceIn(0, drive.points.lastIndex)
    val next = (i + 1).coerceAtMost(drive.points.lastIndex)
    val share = if (drive.pieceStart(next)) 0f else (cursor - i).coerceIn(0f, 1f)
    val x = drive.x[i] + (drive.x[next] - drive.x[i]) * share
    val y = drive.y[i] + (drive.y[next] - drive.y[i]) * share
    return Offset(lens.x(x), lens.y(y)) to drive.heading(i)
}

/** The car: an arrowhead the way it goes, or a dot while that isn't known. */
private fun DrawScope.carArrow(at: Offset, heading: Float?, colors: DashColors) {
    val r = 13.dp.toPx()
    drawCircle(colors.background.copy(alpha = 0.45f), r * 1.35f, at)
    if (heading == null) {
        drawCircle(Color.White, r * 0.72f, at)
        drawCircle(colors.accent, r * 0.5f, at)
        return
    }
    rotate(heading, at) {
        val shape = Path().apply {
            moveTo(at.x, at.y - r)
            lineTo(at.x + r * 0.78f, at.y + r * 0.8f)
            lineTo(at.x, at.y + r * 0.42f)
            lineTo(at.x - r * 0.78f, at.y + r * 0.8f)
            close()
        }
        drawPath(shape, Color.White, style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
        drawPath(shape, colors.accent)
        drawPath(shape, colors.accent, style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
    }
}

/** The grid's spacing and the ruler that says what it stands for. */
private class Ruler(val gridM: Double, val rulerPx: Float, val label: TextLayoutResult)

private fun Density.ruler(scale: Float, metre: String, far: String, metresPerFar: Double, measurer: TextMeasurer, colors: DashColors): Ruler? {
    if (scale <= 0f) return null
    // Kilometres or miles from afar, metres from close. A mile is no round number of metres, so it
    // counts in tenths from a tenth of a mile up.
    val miles = metresPerFar != METERS_PER_KM
    fun nice(least: Double): Double {
        var step = if (miles && least > metresPerFar / 20) metresPerFar / 10 else 1.0
        while (true) {
            for (m in doubleArrayOf(1.0, 2.0, 5.0)) if (step * m >= least * 0.999) return step * m
            step *= 10
        }
    }
    val m = nice(64.dp.toPx() / scale.toDouble())
    val inFar = m / metresPerFar
    val text = when {
        inFar > 0.999 -> "%,.0f %s".format(Locale.US, inFar, far)
        miles && inFar > 0.099 -> "%.1f %s".format(Locale.US, inFar, far)
        else -> "%.0f %s".format(Locale.US, m, metre)
    }
    return Ruler(m, (m * scale).toFloat(), measurer.measure(text, DashText.Label.copy(color = colors.secondary, fontWeight = FontWeight.Medium)))
}

private fun DrawScope.grid(view: RoadView, spacingM: Double, colors: DashColors) {
    val seen = view.visible()
    val line = 1.dp.toPx()
    val colour = colors.track.copy(alpha = 0.38f)
    var x = kotlin.math.floor(seen.left / spacingM) * spacingM
    while (x <= seen.right) {
        val at = view.screenX(x.toFloat())
        drawLine(colour, Offset(at, 0f), Offset(at, size.height), line)
        x += spacingM
    }
    var y = kotlin.math.floor(seen.top / spacingM) * spacingM
    while (y <= seen.bottom) {
        val at = view.screenY(y.toFloat())
        drawLine(colour, Offset(0f, at), Offset(size.width, at), line)
        y += spacingM
    }
}

private fun DrawScope.drawRuler(ruler: Ruler, colors: DashColors) {
    val inset = 16.dp.toPx()
    // Clear of the panel's rounded corners, which lie over the map's lower edge.
    val y = size.height - 34.dp.toPx()
    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - inset - ruler.rulerPx else inset
    val right = left + ruler.rulerPx
    val tick = 5.dp.toPx()
    for ((ink, width) in arrayOf(colors.background to 5.dp.toPx(), colors.secondary to 2.dp.toPx())) {
        drawLine(ink, Offset(left, y), Offset(right, y), width, StrokeCap.Square)
        drawLine(ink, Offset(left, y - tick), Offset(left, y), width, StrokeCap.Square)
        drawLine(ink, Offset(right, y - tick), Offset(right, y), width, StrokeCap.Square)
    }
    val at = Offset(left + (ruler.rulerPx - ruler.label.size.width) / 2, y - tick - ruler.label.size.height)
    drawText(ruler.label, topLeft = at)
}

/** A mark with its place on the screen. */
internal class PlacedMark(val mark: RoadMark, val at: Offset, val label: TextLayoutResult?)

/** What to keep when marks crowd: the ends, the best, then the rest by how hard or how long. */
private fun rank(mark: RoadMark): Double = when (mark.kind) {
    RoadMarkKind.START, RoadMarkKind.END -> 100.0
    RoadMarkKind.TOP_SPEED -> 90.0
    RoadMarkKind.LAUNCH -> 50.0 + mark.launch!!.reached.size
    RoadMarkKind.SPEEDING_UP, RoadMarkKind.BRAKING, RoadMarkKind.LEFT_TURN, RoadMarkKind.RIGHT_TURN -> 30.0 + 10 * mark.value
    RoadMarkKind.GPS_LOST -> 25.0
    RoadMarkKind.STOP -> 10.0 + min(mark.value / 60, 9.0)
    RoadMarkKind.DISTANCE -> 0.0
}

private val MARK_SPACING = 27.dp

/** A drive's marks, the most important first, with the numbers on the distance posts measured once. */
private fun rankedMarks(drive: DriveRoad, measurer: TextMeasurer, metresPerUnit: Double): List<Pair<RoadMark, TextLayoutResult?>> {
    val style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MARK_INK, fontFeatureSettings = "tnum")
    return drive.marks.sortedByDescending(::rank).map { mark ->
        mark to if (mark.kind == RoadMarkKind.DISTANCE) measurer.measure("%.0f".format(Locale.US, mark.value / metresPerUnit), style) else null
    }
}

private fun Density.placedMarks(lens: Lens, drive: DriveRoad, marks: List<Pair<RoadMark, TextLayoutResult?>>): List<PlacedMark> {
    val spacing = MARK_SPACING.toPx()
    val placed = ArrayList<PlacedMark>()
    for ((mark, label) in marks) {
        val x = lens.x(drive.x[mark.index])
        val y = lens.y(drive.y[mark.index])
        if (x < -spacing || y < -spacing || x > lens.width + spacing || y > lens.height + spacing) continue
        val must = mark.kind == RoadMarkKind.START || mark.kind == RoadMarkKind.END
        if (!must && placed.any { hypot(it.at.x - x, it.at.y - y) < spacing }) continue
        placed += PlacedMark(mark, Offset(x, y), label)
    }
    // The most important last, so it lies on top.
    return placed.asReversed()
}

/** The mark a finger at [at] means, or null. */
internal fun Density.markAt(view: RoadView, drive: DriveRoad, at: Offset): RoadMark? = drive.marks
    .map { it to (Offset(view.screenX(drive.x[it.index]), view.screenY(drive.y[it.index])) - at).getDistance() }
    .filter { it.second < 22.dp.toPx() }
    .maxByOrNull { rank(it.first) }?.first

private val MARK_INK = Color(0xFF15191F)
private val START_GREEN = Color(0xFF2ECC71)
private val END_RED = Color(0xFFE81E1E)
private val LAUNCH_PURPLE = Color(0xFF8E44AD)
private val STOP_NAVY = Color(0xFF3B4A57)
private val LOST_AMBER = Color(0xFFFFB300)

/** The same signs and colours as in the exported Google Earth file, so one reads like the other. */
private fun DrawScope.drawMark(placed: PlacedMark, selected: Boolean, colors: DashColors) {
    val c = placed.at
    val kind = placed.mark.kind
    val r = if (kind == RoadMarkKind.START || kind == RoadMarkKind.END || kind == RoadMarkKind.TOP_SPEED) 12.dp.toPx() else 10.5.dp.toPx()
    val white = Stroke(2.dp.toPx(), join = StrokeJoin.Round)
    if (selected) drawCircle(colors.accent, r + 6.dp.toPx(), c, style = Stroke(3.dp.toPx()))
    fun disc(fill: Color, edge: Color = Color.White) {
        drawCircle(edge, r, c)
        drawCircle(fill, r - 1.8.dp.toPx(), c)
    }
    fun arrow(turn: Float, ink: Color) = rotate(turn, c) {
        val a = r * 0.42f
        val pen = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(Path().apply { moveTo(c.x - a, c.y + a * 0.1f); lineTo(c.x, c.y - a); lineTo(c.x + a, c.y + a * 0.1f); moveTo(c.x, c.y - a); lineTo(c.x, c.y + a * 1.1f) }, ink, style = pen)
    }
    when (kind) {
        RoadMarkKind.START -> {
            disc(START_GREEN)
            drawPath(Path().apply { moveTo(c.x - r * 0.28f, c.y - r * 0.42f); lineTo(c.x + r * 0.5f, c.y); lineTo(c.x - r * 0.28f, c.y + r * 0.42f); close() }, Color.White)
        }
        RoadMarkKind.END -> {
            disc(END_RED)
            val a = r * 0.34f
            drawRect(Color.White, Offset(c.x - a, c.y - a), Size(2 * a, 2 * a))
        }
        RoadMarkKind.TOP_SPEED -> {
            disc(Color.White, MARK_INK)
            // A chequered flag.
            val cell = r * 0.27f
            val left = c.x - r * 0.36f
            val top = c.y - r * 0.52f
            for (row in 0 until 3) for (col in 0 until 4) if ((row + col) % 2 == 0) drawRect(MARK_INK, Offset(left + col * cell, top + row * cell), Size(cell, cell))
            drawLine(MARK_INK, Offset(left - 1.dp.toPx(), top), Offset(left - 1.dp.toPx(), c.y + r * 0.6f), 1.8.dp.toPx(), StrokeCap.Round)
        }
        RoadMarkKind.LAUNCH -> {
            disc(LAUNCH_PURPLE)
            drawPath(
                Path().apply {
                    moveTo(c.x + r * 0.14f, c.y - r * 0.62f); lineTo(c.x - r * 0.38f, c.y + r * 0.12f); lineTo(c.x - r * 0.02f, c.y + r * 0.12f)
                    lineTo(c.x - r * 0.14f, c.y + r * 0.62f); lineTo(c.x + r * 0.38f, c.y - r * 0.12f); lineTo(c.x + r * 0.02f, c.y - r * 0.12f); close()
                },
                Color.White,
            )
        }
        RoadMarkKind.SPEEDING_UP -> { disc(START_GREEN); arrow(0f, MARK_INK) }
        RoadMarkKind.BRAKING -> { disc(END_RED); arrow(180f, Color.White) }
        RoadMarkKind.LEFT_TURN -> { disc(LOST_AMBER); arrow(-90f, MARK_INK) }
        RoadMarkKind.RIGHT_TURN -> { disc(LOST_AMBER); arrow(90f, MARK_INK) }
        RoadMarkKind.STOP -> {
            disc(STOP_NAVY)
            val w = r * 0.2f
            val h = r * 0.8f
            drawRect(Color.White, Offset(c.x - w * 1.6f, c.y - h / 2), Size(w, h))
            drawRect(Color.White, Offset(c.x + w * 0.6f, c.y - h / 2), Size(w, h))
        }
        RoadMarkKind.GPS_LOST -> {
            val shape = Path().apply { moveTo(c.x, c.y - r); lineTo(c.x + r, c.y + r * 0.8f); lineTo(c.x - r, c.y + r * 0.8f); close() }
            drawPath(shape, MARK_INK, style = Stroke(4.dp.toPx(), join = StrokeJoin.Round))
            drawPath(shape, LOST_AMBER)
            drawPath(shape, LOST_AMBER, style = white)
            drawLine(MARK_INK, Offset(c.x, c.y - r * 0.38f), Offset(c.x, c.y + r * 0.18f), 2.2.dp.toPx(), StrokeCap.Round)
            drawCircle(MARK_INK, 1.3.dp.toPx(), Offset(c.x, c.y + r * 0.5f))
        }
        RoadMarkKind.DISTANCE -> placed.label?.let { label ->
            val pad = 4.dp.toPx()
            val w = max(label.size.width + 2 * pad, 17.dp.toPx())
            val h = label.size.height + pad * 0.5f
            val corner = CornerRadius(4.dp.toPx())
            drawRoundRect(MARK_INK, Offset(c.x - w / 2 - 1.dp.toPx(), c.y - h / 2 - 1.dp.toPx()), Size(w + 2.dp.toPx(), h + 2.dp.toPx()), corner)
            drawRoundRect(lerp(Color.White, colors.secondary, 0.12f), Offset(c.x - w / 2, c.y - h / 2), Size(w, h), corner)
            drawText(label, topLeft = Offset(c.x - label.size.width / 2f, c.y - label.size.height / 2f))
        }
    }
}

/** A drive's course as a small picture for the list, in the colours of its speed. Worked out once, so the list scrolls freely. */
@Composable
internal fun RoadPicture(road: RoadShape, modifier: Modifier = Modifier) {
    val colors = LocalDash.current
    Spacer(
        modifier.drawWithCache {
            if (road.isEmpty) return@drawWithCache onDrawBehind {}
            val sheet = MapSheet(road.latitudes[0], road.longitudes[0])
            val x = FloatArray(road.size) { sheet.x(road.longitudes[it]) }
            val y = FloatArray(road.size) { sheet.y(road.latitudes[it]) }
            val pad = 8.dp.toPx()
            val wide = max(x.max() - x.min(), 1f)
            val high = max(y.max() - y.min(), 1f)
            val scale = min((size.width - 2 * pad) / wide, (size.height - 2 * pad) / high)
            val lens = Lens(scale, (size.width - wide * scale) / 2 - x.min() * scale, (size.height - high * scale) / 2 - y.min() * scale, size.width, size.height)
            val bands = SpeedBands(road.speeds.max().toDouble())
            val width = 5.dp.toPx()
            val pieces = RoadPieces()
            val colouring = Colouring(pieces, SpeedInks, width * COLOUR_STRETCH, strongest = false)
            var lastX = 0f
            var lastY = 0f
            for (i in 0 until road.size) {
                val px = lens.x(x[i])
                val py = lens.y(y[i])
                if (!road.pieceStart(i)) {
                    colouring.reading(bands.band(road.speeds[i].toDouble()))
                    val last = i + 1 == road.size || road.pieceStart(i + 1)
                    if (!last && abs(px - lastX) + abs(py - lastY) < MIN_STEP_PX) continue
                    pieces.add(lastX, lastY, px, py)
                    colouring.went(hypot(px - lastX, py - lastY))
                    if (last) colouring.settle()
                }
                lastX = px
                lastY = py
            }
            val mesh = RoadMesh()
            mesh.add(pieces, width, colors.roadEdge.toArgb())
            mesh.add(pieces, 2.8.dp.toPx())
            onDrawBehind { mesh.draw(drawContext.canvas.nativeCanvas) }
        },
    )
}
