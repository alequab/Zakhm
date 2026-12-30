package app.zakhm

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private val MAX_TRACK_WIDTH = 400.dp
private val TRACK_HEIGHT = 64.dp
private val THUMB_WIDTH = 72.dp
private val THUMB_INSET = 4.dp
private val TRACK_CORNER = 14.dp
private val THUMB_SHAPE = RoundedCornerShape(TRACK_CORNER - THUMB_INSET)
private val MAX_PICTURE = 104.dp
private val MIN_PICTURE = 56.dp
private val PICTURE_GAP = 20.dp

/** The title and the line under it, each on two lines, at the usual text size. */
private val WORDS_HEIGHT = 100.dp

/** How much of the way the thumb must go. Less than this is a touch by accident. */
private const val ENOUGH = 0.7f

/** Stands where both instruments do until the phone is in its place, and starts them with one swipe. */
@Composable
internal fun WaitingPanel(onStart: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.panel().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).widthIn(max = MAX_TRACK_WIDTH)) {
            // Beside an update's banner on a small phone with large text, only the title has room.
            val showBody = maxHeight >= WORDS_HEIGHT * LocalDensity.current.fontScale
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                // The words come first; the picture takes what they leave, or goes.
                BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                    val side = minOf(maxHeight - PICTURE_GAP, MAX_PICTURE)
                    if (side >= MIN_PICTURE) {
                        Box(
                            Modifier.padding(bottom = PICTURE_GAP).size(side).background(Accent.copy(alpha = ICON_WELL_ALPHA), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { PhoneInMount(Accent, Modifier.size(side * 0.52f)) }
                    }
                }
                Text(
                    stringResource(R.string.swipe_title),
                    color = Primary,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = DashText.Title.fontSize),
                    style = DashText.Title.copy(lineBreak = LineBreak.Heading, lineHeight = 1.3.em),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                if (showBody) {
                    Text(
                        stringResource(R.string.swipe_body),
                        Modifier.padding(top = 6.dp),
                        color = Secondary,
                        style = DashText.Body.copy(lineBreak = LineBreak.Heading),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        SwipeTrack(onStart, Modifier.padding(top = 16.dp).widthIn(max = MAX_TRACK_WIDTH).fillMaxWidth())
    }
}

/** Follows the finger from anywhere on it, starts when let go near the end, and otherwise slides back. */
@Composable
private fun SwipeTrack(onStart: () -> Unit, modifier: Modifier) {
    val colors = LocalDash.current
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val gone = remember { Animatable(0f) }
    var way by remember { mutableFloatStateOf(1f) }
    val besideWay = with(LocalDensity.current) { (THUMB_WIDTH + THUMB_INSET * 2).toPx() }
    val action = stringResource(R.string.swipe_action)
    Box(
        modifier
            .height(IntrinsicSize.Min)
            // Android's own back swipe begins at the same edge.
            .systemGestureExclusion()
            .onSizeChanged { way = (it.width - besideWay).coerceAtLeast(1f) }
            .clip(ControlShape)
            .background(colors.control)
            .drawBehind {
                val end = gone.value * way + besideWay
                drawRoundRect(colors.accent.copy(alpha = ICON_WELL_ALPHA), Offset(if (mirrored) size.width - end else 0f, 0f), Size(end, size.height), CornerRadius(TRACK_CORNER.toPx()))
            }
            .draggable(
                rememberDraggableState { by ->
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { gone.snapTo((gone.value + by / way).coerceIn(0f, 1f)) }
                },
                Orientation.Horizontal,
                startDragImmediately = gone.isRunning,
                reverseDirection = mirrored,
                onDragStopped = {
                    if (gone.value >= ENOUGH) {
                        gone.animateTo(1f)
                        onStart()
                    } else {
                        gone.animateTo(0f)
                    }
                },
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(action) {
                    onStart()
                    true
                }
            }
            .heightIn(min = TRACK_HEIGHT),
    ) {
        Text(
            stringResource(R.string.swipe_label),
            Modifier
                .align(Alignment.Center)
                .padding(start = THUMB_WIDTH + THUMB_INSET * 3, end = 12.dp, top = 8.dp, bottom = 8.dp)
                .graphicsLayer { alpha = (1f - 2 * gone.value).coerceAtLeast(0f) },
            color = colors.primary,
            style = DashText.Item,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .padding(THUMB_INSET)
                .offset { IntOffset((gone.value * way).roundToInt(), 0) }
                .width(THUMB_WIDTH)
                .fillMaxHeight()
                .background(colors.accent, THUMB_SHAPE),
            contentAlignment = Alignment.Center,
        ) { DashIconImage(DashIcon.FORWARD, colors.onAccent, Modifier.size(28.dp)) }
    }
}

/** A phone held in a mount, with the same stroke as the app's icons. */
@Composable
private fun PhoneInMount(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.width / 24f
        val pen = 2f * unit
        drawRoundRect(color, Offset(7f * unit, 1.5f * unit), Size(10f * unit, 17f * unit), CornerRadius(2.5f * unit), style = Stroke(pen))
        drawLine(color, Offset(10.5f * unit, 15.5f * unit), Offset(13.5f * unit, 15.5f * unit), pen, StrokeCap.Round)
        val cradle = Path().apply {
            moveTo(3f * unit, 12f * unit)
            lineTo(3f * unit, 22.5f * unit)
            lineTo(21f * unit, 22.5f * unit)
            lineTo(21f * unit, 12f * unit)
        }
        drawPath(cradle, color, style = Stroke(pen, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
