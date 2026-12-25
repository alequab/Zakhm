package app.zakhm

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import app.zakhm.core.TripPoint
import app.zakhm.core.TripText
import app.zakhm.core.Trips
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the panel beside the map shows. */
private enum class MapPanel { LIVE, LIST, DRIVE, EXPORT }

/** A drive read from its file, or found unreadable. */
private sealed interface LoadedDrive {
    class Ready(val road: DriveRoad) : LoadedDrive
    data object Unreadable : LoadedDrive
}

/** The overview shows this much around the newest drive. One long trip would otherwise shrink every other road to a dot. */
private const val OVERVIEW_REACH_M = 6_000f

/** The panel's share of the height in portrait, and its width in landscape. */
private const val PANEL_SHARE = 0.5f
private val PANEL_WIDTH = 360.dp
private val PANEL_CORNER = 24.dp
private val FIT_PADDING = 44.dp

/** The live map's first look: about 400 m across a phone. */
private const val FOLLOW_SCALE_DP_PER_M = 0.95f

/**
 * The app's own map. It has no streets of its own: it draws the roads this car has driven, and a
 * drive on top of them in the colours of its speed or G-force. While a drive is recorded
 * the road grows as the car goes. A saved drive can be read point by point, played back, and
 * handed to Google Earth, Google Maps or any other map app.
 */
@Composable
internal fun MapScreen(
    state: TelemetryUiState,
    settings: ScreenSettings,
    actions: ScreenActions,
    onClose: () -> Unit,
    /** The file name of a drive to start on, for previews and tests. */
    startDrive: String? = null,
    startExport: Boolean = false,
) {
    var openDrive by rememberSaveable { mutableStateOf(startDrive) }
    var exporting by rememberSaveable { mutableStateOf(startExport) }
    var listWhileRecording by rememberSaveable { mutableStateOf(false) }
    var layer by rememberSaveable { mutableStateOf(RoadLayer.SPEED) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    // Stopped from here, the drive just made opens once it's saved; this is the newest one before it.
    var newestBefore by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.recording, state.trips) {
        if (state.recording) {
            newestBefore = null
            return@LaunchedEffect
        }
        listWhileRecording = false
        val newest = state.trips.firstOrNull()?.file?.name ?: return@LaunchedEffect
        if (newestBefore != null && newest != newestBefore) openDrive = newest
        if (newest != newestBefore) newestBefore = null
    }

    val trip = openDrive?.let { name -> state.trips.firstOrNull { it.file.name == name } }
    val panel = when {
        trip != null -> if (exporting) MapPanel.EXPORT else MapPanel.DRIVE
        state.recording && !listWhileRecording -> MapPanel.LIVE
        else -> MapPanel.LIST
    }
    val back = {
        when {
            trip != null && exporting -> exporting = false
            trip != null -> openDrive = null
            else -> onClose()
        }
    }
    BackHandler(onBack = back)

    // The sheet stays put once there is something on it, or every road would have to be laid out again.
    val nothingYet = state.trips.all { it.road.isEmpty } && state.position == null
    val sheet = remember(nothingYet) {
        val road = state.trips.firstOrNull { !it.road.isEmpty }?.road
        when {
            road != null -> MapSheet(road.latitudes[0], road.longitudes[0])
            else -> state.position?.let { MapSheet(it.latitude, it.longitude) }
        }
    }
    val roads = remember(state.trips, sheet) { if (sheet == null) emptyList() else state.trips.filter { !it.road.isEmpty }.map { RoadOnSheet(it, sheet) } }
    val metresPerPost = if (settings.useMph) METERS_PER_MILE else METERS_PER_KM
    fun road(points: List<TripPoint>, on: MapSheet, finished: Boolean) = DriveRoad(points, on, launchTargets(settings.useMph), metresPerPost, finished)

    val loaded by produceState<LoadedDrive?>(null, trip?.file, sheet, settings.useMph) {
        value = null
        val file = trip?.file
        if (file != null && sheet != null) value = withContext(Dispatchers.IO) { readDrive(file) { road(it, sheet, finished = true) } }
    }
    val live by produceState<DriveRoad?>(null, state.road, sheet, settings.useMph) {
        val points = state.road
        value = if (points.size < 2 || sheet == null) null else withContext(Dispatchers.Default) { road(points, sheet, finished = false) }
    }
    val drive = if (trip != null) (loaded as? LoadedDrive.Ready)?.road else live.takeIf { state.recording }

    val view = remember { RoadView() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val padding = with(density) { FIT_PADDING.toPx() }

    // Once the person moves the map it stays where they put it, until they ask for something else.
    var moved by remember { mutableStateOf(false) }
    val overview = remember(roads) { overview(roads) }
    val target = when (panel) {
        MapPanel.DRIVE, MapPanel.EXPORT -> drive?.box
        MapPanel.LIST -> overview
        MapPanel.LIVE -> null
    }
    val shown = remember { arrayOfNulls<MapBox>(1) }
    LaunchedEffect(target, view.size, panel == MapPanel.LIVE) {
        if (target == null) return@LaunchedEffect
        if (shown[0] != target) {
            moved = false
            shown[0] = target
            view.glideTo(target, padding, scope)
        } else if (!moved) {
            view.show(target, padding)
        }
    }
    LaunchedEffect(panel == MapPanel.LIVE) {
        if (panel == MapPanel.LIVE) {
            moved = false
            shown[0] = null
        }
    }

    val car = sheet?.let { on -> state.position?.let { carNow(it, state.snapshot.speedMps ?: 0.0, on) } }
    val currentCar by rememberUpdatedState(car)
    val follows = panel == MapPanel.LIVE || (panel == MapPanel.LIST && overview == null)
    LaunchedEffect(car, follows, moved) {
        if (follows && !moved && car != null) view.follow(car, with(density) { FOLLOW_SCALE_DP_PER_M.dp.toPx() })
    }

    // The place being read on a saved drive.
    var cursor by remember(trip?.file) { mutableFloatStateOf(0f) }
    var selected by remember(trip?.file) { mutableStateOf<RoadMark?>(null) }
    var playing by remember(trip?.file) { mutableStateOf(false) }
    val seek = { index: Float ->
        playing = false
        selected = null
        cursor = index
    }
    LaunchedEffect(playing, drive) {
        val road = drive
        if (!playing || road == null || trip == null || road.points.size < 2) return@LaunchedEffect
        selected = null
        if (cursor >= road.points.lastIndex) cursor = 0f
        val pace = playPace(road)
        var at = road.clock[cursor.toInt()]
        var last = withFrameNanos { it }
        while (cursor < road.points.lastIndex) {
            val now = withFrameNanos { it }
            at += (now - last) / 1e6f * pace
            last = now
            cursor = road.placeAtClock(at)
            keepInView(view, road, cursor, padding) { x, y -> view.glideOver(x, y, scope) }
        }
        playing = false
    }

    val context = LocalContext.current
    val description = when {
        trip != null -> stringResource(R.string.map_of_drive, tripTitle(context, trip.summary) + ", " + tripDetails(context, trip.summary, settings.useMph))
        else -> stringResource(R.string.map_of_roads)
    }
    val map: @Composable (Modifier) -> Unit = { place ->
        RoadMap(
            view,
            roads,
            drive,
            layer,
            settings.useMph,
            description,
            place,
            cursor = { cursor.takeIf { trip != null } },
            car = { currentCar.takeIf { trip == null } },
            selected = selected,
            onMoved = { moved = true },
            onTap = { at ->
                val road = drive
                if (trip != null && road != null) {
                    val mark = density.markAt(view, road, at)
                    if (mark != null) {
                        seek(mark.index.toFloat())
                        selected = mark
                    } else {
                        road.nearest(view.sheetX(at.x), view.sheetY(at.y))
                            ?.takeIf { (_, off) -> off * view.scale < with(density) { 32.dp.toPx() } }
                            ?.let { (index, _) -> seek(index.toFloat()) }
                    }
                } else if (panel == MapPanel.LIST && view.scale > 0f) {
                    // The newest drive on that road, as the list has the newest first.
                    val reach = with(density) { 24.dp.toPx() } / view.scale
                    roads.map { it to it.distanceTo(view.sheetX(at.x), view.sheetY(at.y)) }.filter { it.second < reach }
                        .minByOrNull { it.second }?.let { openDrive = it.first.trip.file.name }
                }
            },
        )
    }

    // The list and the export page show no live readings, so they aren't redrawn 20 times a second.
    val calm = remember(state.withoutReadings()) { state.withoutReadings() }
    val content: @Composable (Modifier) -> Unit = { place ->
        AnimatedContent(
            targetState = panel,
            modifier = place,
            transitionSpec = { fadeIn(tween(160, delayMillis = 80)) togetherWith fadeOut(tween(80)) },
            label = "map panel",
        ) { page ->
            when (page) {
                MapPanel.LIVE -> LivePanel(state, settings, live, layer, { layer = it }, onStop = {
                    actions.toggleRecording()
                    newestBefore = state.trips.firstOrNull()?.file?.name.orEmpty()
                })
                MapPanel.LIST -> DriveList(calm.trips, calm.recording, settings.useMph, actions.toggleRecording) {
                    openDrive = it.file.name
                    exporting = false
                }
                MapPanel.DRIVE -> trip?.let {
                    DrivePanel(it, loaded, settings, { cursor }, selected, playing, layer, onLayer = { choice -> layer = choice }, onSeek = seek, onPlay = { playing = !playing }, onExport = {
                        playing = false
                        exporting = true
                    })
                }
                MapPanel.EXPORT -> trip?.let { ExportPanel(it, settings, actions, onBack = { exporting = false }) }
            }
        }
    }
    val controls: @Composable (Modifier) -> Unit = { place ->
        MapControls(
            title = trip?.let { tripTitle(context, it.summary) } ?: stringResource(R.string.map_title),
            notice = state.notice,
            noticeIsError = state.noticeIsError,
            canDelete = panel == MapPanel.DRIVE,
            showsList = panel == MapPanel.LIVE,
            recordingSeconds = state.recordingSeconds.takeIf { state.recording && panel != MapPanel.LIVE },
            showsRefit = moved && (target != null || follows),
            refit = if (follows) DashIcon.FOLLOW else DashIcon.FIT,
            onBack = back,
            onDelete = { deleting = true },
            onList = { listWhileRecording = true },
            onLive = {
                openDrive = null
                listWhileRecording = false
            },
            onRefit = {
                moved = false
                if (target != null) view.glideTo(target, padding, scope)
            },
            modifier = place,
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Background)) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    view.coveredTop = with(density) { 64.dp.toPx() }
                    map(Modifier.fillMaxSize())
                    controls(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)))
                }
                Box(
                    Modifier.width(PANEL_WIDTH).fillMaxHeight().background(Panel)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)),
                ) { content(Modifier.fillMaxSize()) }
            }
        } else {
            val panelHeight = maxHeight * PANEL_SHARE
            // The panel's rounded top lies over the map's lower edge.
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(-PANEL_CORNER)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val top = WindowInsets.safeDrawing.getTop(density)
                    view.coveredTop = top + with(density) { 56.dp.toPx() }
                    map(Modifier.fillMaxSize())
                    controls(Modifier.fillMaxSize().padding(bottom = PANEL_CORNER).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)))
                }
                Box(
                    Modifier.fillMaxWidth()
                        // Live, the map keeps all the room the readings don't need.
                        .then(if (panel == MapPanel.LIVE) Modifier else Modifier.height(panelHeight))
                        .clip(RoundedCornerShape(topStart = PANEL_CORNER, topEnd = PANEL_CORNER))
                        .background(Panel)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                ) { content(if (panel == MapPanel.LIVE) Modifier.fillMaxWidth() else Modifier.fillMaxSize()) }
            }
        }
    }

    if (deleting && trip != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.drive_delete_title)) },
            text = { Text(stringResource(R.string.drive_delete_body, tripTitle(context, trip.summary))) },
            confirmButton = {
                TextButton(onClick = {
                    actions.deleteTrip(trip)
                    deleting = false
                    openDrive = null
                }) { Text(stringResource(R.string.car_delete), color = Alert) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun readDrive(file: File, road: (List<TripPoint>) -> DriveRoad): LoadedDrive = try {
    val points = TripStore.read(file)
    if (points.size < 2) LoadedDrive.Unreadable else LoadedDrive.Ready(road(points))
} catch (_: IOException) {
    LoadedDrive.Unreadable
}

/** The newest drive with whatever roads lie around it. */
internal fun overview(roads: List<RoadOnSheet>): MapBox? {
    val newest = roads.firstOrNull()?.box ?: return null
    val around = newest.grown(OVERVIEW_REACH_M)
    var left = newest.left
    var top = newest.top
    var right = newest.right
    var bottom = newest.bottom
    for (road in roads) {
        if (!road.box.touches(around)) continue
        for (i in road.x.indices) {
            val x = road.x[i]
            val y = road.y[i]
            if (x < around.left || x > around.right || y < around.top || y > around.bottom) continue
            left = min(left, x)
            top = min(top, y)
            right = max(right, x)
            bottom = max(bottom, y)
        }
    }
    return MapBox(left, top, right, bottom)
}

/** GPS gives a place once a second; in between the car goes on the way it was going. */
private fun carNow(position: LivePosition, speedMps: Double, sheet: MapSheet): CarOnSheet {
    val x = sheet.x(position.longitude)
    val y = sheet.y(position.latitude)
    val heading = position.headingDegrees ?: return CarOnSheet(x, y, null)
    val seconds = ((SystemClock.elapsedRealtimeNanos() - position.atNanos) / 1e9).coerceIn(0.0, 1.5)
    val metres = speedMps * seconds
    val radians = Math.toRadians(heading.toDouble())
    return CarOnSheet((x + metres * sin(radians)).toFloat(), (y - metres * cos(radians)).toFloat(), heading)
}

/** How many times faster than the drive it is played: a short one in 12 s, a long one in a minute at most. */
private fun playPace(road: DriveRoad): Float {
    val seconds = road.clock.last() / 1000f
    return max(1f, seconds / (seconds / 14f).coerceIn(12f, 60f))
}

/** Moves the map along when the car being played back nears its edge. */
private fun keepInView(view: RoadView, road: DriveRoad, cursor: Float, padding: Float, glide: (Float, Float) -> Unit) {
    val i = cursor.toInt()
    val x = view.screenX(road.x[i])
    val y = view.screenY(road.y[i])
    if (x < padding || y < view.coveredTop + padding || x > view.size.width - padding || y > view.size.height - padding) glide(road.x[i], road.y[i])
}

/** What floats over the map: the way back, what is being looked at, and the few things to do with it. */
@Composable
private fun MapControls(
    title: String,
    notice: String?,
    noticeIsError: Boolean,
    canDelete: Boolean,
    showsList: Boolean,
    /** Set while a drive is recorded and something else is on the map. */
    recordingSeconds: Long?,
    showsRefit: Boolean,
    refit: DashIcon,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onList: () -> Unit,
    onLive: () -> Unit,
    onRefit: () -> Unit,
    modifier: Modifier,
) {
    val floating = Modifier.clip(CircleShape).background(Panel.copy(alpha = FLOATING_ALPHA))
    Box(modifier.padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DashIconButton(DashIcon.BACK, stringResource(R.string.back), onBack, floating)
            Box(Modifier.weight(1f)) {
                Text(
                    title,
                    Modifier.clip(FloatingShape).background(Panel.copy(alpha = FLOATING_ALPHA)).padding(horizontal = 16.dp, vertical = 9.dp).semantics { heading() },
                    color = Primary,
                    style = DashText.Item,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (recordingSeconds != null) {
                val label = stringResource(R.string.drives_recording)
                Row(
                    floating.clickable(role = Role.Button, onClick = onLive).semantics { contentDescription = label }.heightIn(min = TouchTarget).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusDot(Alert)
                    Text(recordingTime(recordingSeconds), color = Alert, style = DashText.Body.merge(TabularDigits), fontWeight = FontWeight.SemiBold)
                }
            }
            if (showsList) DashIconButton(DashIcon.LIST, stringResource(R.string.section_drives), onList, floating)
            if (canDelete) DashIconButton(DashIcon.DELETE, stringResource(R.string.drive_delete_title), onDelete, floating)
        }
        // What the dashboard says in place of the car's name: a drive saved, or why it couldn't be.
        notice?.let {
            Text(
                it,
                Modifier.align(Alignment.TopCenter).padding(top = 58.dp).clip(FloatingShape).background(Panel.copy(alpha = FLOATING_ALPHA))
                    .padding(horizontal = 16.dp, vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = if (noticeIsError) Alert else Good,
                style = DashText.Body,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
        if (showsRefit) {
            DashIconButton(
                refit,
                stringResource(if (refit == DashIcon.FOLLOW) R.string.map_follow else R.string.map_fit),
                onRefit,
                Modifier.align(Alignment.BottomEnd).padding(bottom = 8.dp).then(floating),
                tint = Accent,
            )
        }
    }
}

private const val FLOATING_ALPHA = 0.92f
private val FloatingShape = RoundedCornerShape(24.dp)

/** The drive being recorded: the readings that matter on the road, and the way to stop. */
@Composable
private fun LivePanel(state: TelemetryUiState, settings: ScreenSettings, road: DriveRoad?, layer: RoadLayer, onLayer: (RoadLayer) -> Unit, onStop: () -> Unit) {
    val s = state.snapshot
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Where the speed comes from and how good it is stays in sight in every view.
        val (status, statusColor) = speedStatus(state, settings.useMph)
        StatusLine(status, statusColor)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.speedMps?.takeIf { it.isFinite() }?.let { (it * speedFactor(settings.useMph)).roundToInt().toString() } ?: "--",
                Modifier.alignByBaseline(),
                color = Primary,
                fontSize = 56.sp,
                lineHeight = 60.sp,
                fontWeight = FontWeight.Bold,
                style = TabularDigits,
            )
            Text(unitLabel(settings.useMph), Modifier.alignByBaseline().padding(start = 6.dp).weight(1f), color = Secondary, style = DashText.Item)
            GReading(s.longitudinalG, s.lateralG, s.totalG, settings)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val context = LocalContext.current
            val unit = context.getString(if (settings.useMph) R.string.unit_mi else R.string.unit_km)
            val distance = (road?.lengthM ?: 0f) / if (settings.useMph) METERS_PER_MILE else METERS_PER_KM
            Fact(stringResource(R.string.trip_fact_distance), "%,.1f %s".format(Locale.US, distance, unit), Modifier.weight(1f))
            Fact(stringResource(R.string.trip_fact_duration), recordingTime(state.recordingSeconds), Modifier.weight(1f))
            val top = remember(road) { road?.points?.maxOfOrNull { it.speedMps ?: 0.0 } ?: 0.0 }
            Fact(stringResource(R.string.trip_top_speed), "%.0f %s".format(Locale.US, top * speedFactor(settings.useMph), unitLabel(settings.useMph)), Modifier.weight(1f))
        }
        LayerChoice(layer, onLayer)
        DashButton(stringResource(R.string.tool_stop_recording), onStop, Modifier.fillMaxWidth(), ButtonKind.DANGER, leading = { RecordIcon(true) })
    }
}

@Composable
private fun LayerChoice(layer: RoadLayer, onLayer: (RoadLayer) -> Unit) = ChoiceRow(
    listOf(RoadLayer.SPEED to stringResource(R.string.trip_speed_folder), RoadLayer.G_FORCE to stringResource(R.string.trip_g_folder)),
    layer,
    onLayer,
)

/** A small G circle with the push at one moment, and its strength. */
@Composable
private fun GReading(long: Double?, lat: Double?, total: Double?, settings: ScreenSettings) {
    val colors = LocalDash.current
    val sign = if (settings.gView == GView.DRIVER) -1.0 else 1.0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Left and right are the car's, so the circle never mirrors.
        Canvas(Modifier.size(44.dp)) {
            val line = 1.5.dp.toPx()
            val radius = size.minDimension / 2 - line
            drawCircle(colors.background.copy(alpha = 0.5f), radius)
            drawCircle(colors.secondary.copy(alpha = 0.7f), radius, style = Stroke(line))
            drawLine(colors.track, center - Offset(radius * 0.8f, 0f), center + Offset(radius * 0.8f, 0f), 1.dp.toPx())
            drawLine(colors.track, center - Offset(0f, radius * 0.8f), center + Offset(0f, radius * 0.8f), 1.dp.toPx())
            if (long != null && lat != null) {
                val at = center + meterPoint(sign * lat, sign * long, settings.gRange) * (radius - 4.dp.toPx())
                drawCircle(if ((total ?: 0.0) >= HIGH_G) colors.alert else colors.accent, 5.dp.toPx(), at)
            }
        }
        Row {
            Text(formatG(total), Modifier.alignByBaseline(), color = Primary, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, style = TabularDigits)
            Text(stringResource(R.string.unit_g), Modifier.alignByBaseline().padding(start = 3.dp), color = Secondary, style = DashText.Label)
        }
    }
}

/** One figure with its name under it. */
@Composable
private fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = Primary, style = DashText.Reading, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, color = Secondary, style = DashText.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The saved drives, newest first, each with a picture of its road. */
@Composable
private fun DriveList(trips: List<SavedTrip>, recording: Boolean, useMph: Boolean, onToggleRecording: () -> Unit, onOpen: (SavedTrip) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.section_drives), Modifier.weight(1f).semantics { heading() }, color = Primary, style = DashText.Title)
            DashButton(stringResource(if (recording) R.string.tool_stop_recording else R.string.tool_record), onToggleRecording, leading = { RecordIcon(recording) })
        }
        if (trips.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp).background(Accent.copy(alpha = ICON_WELL_ALPHA), CircleShape), contentAlignment = Alignment.Center) {
                    DashIconImage(DashIcon.MAP, Accent, Modifier.size(32.dp))
                }
                Text(stringResource(R.string.map_empty), color = Secondary, style = DashText.Body.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center)
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(trips, key = { it.file.name }) { trip ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(ControlShape)
                        .clickable(role = Role.Button) { onOpen(trip) }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RoadPicture(trip.road, Modifier.size(60.dp).clip(ControlShape).background(Background))
                    Column(Modifier.weight(1f)) {
                        Text(tripTitle(context, trip.summary), color = Primary, style = DashText.Item, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(tripDetailsWrapping(context, trip.summary, useMph), color = Secondary, style = DashText.Body, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item { Hint(stringResource(R.string.map_private), Modifier.padding(horizontal = 4.dp, vertical = 12.dp)) }
        }
    }
}

/** One drive: the reading at a place on it, its speed all along, what to colour it by, and its figures. */
@Composable
private fun DrivePanel(
    trip: SavedTrip,
    loaded: LoadedDrive?,
    settings: ScreenSettings,
    cursor: () -> Float,
    selected: RoadMark?,
    playing: Boolean,
    layer: RoadLayer,
    onLayer: (RoadLayer) -> Unit,
    onSeek: (Float) -> Unit,
    onPlay: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    val text = remember(trip, settings.useMph, context) { tripText(context, trip.summary, settings.useMph) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (loaded) {
            LoadedDrive.Unreadable -> Hint(stringResource(R.string.map_unreadable))
            // As tall as what's coming, so nothing jumps when the drive is read.
            null -> Spacer(Modifier.height(READING_HEIGHT + PROFILE_HEIGHT + 12.dp))
            is LoadedDrive.Ready -> {
                ReadingRow(loaded.road, text, settings, cursor, selected, playing, onPlay)
                RoadProfile(loaded.road, layer, settings.useMph, cursor, onSeek, Modifier.fillMaxWidth().height(PROFILE_HEIGHT))
            }
        }
        LayerChoice(layer, onLayer)
        DashButton(stringResource(R.string.map_export), onExport, Modifier.fillMaxWidth(), ButtonKind.PRIMARY, DashIcon.EXPORT, enabled = loaded is LoadedDrive.Ready)
        // All but the date, which is the map's title.
        text.facts.drop(1).chunked(FACTS_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (label, value) -> Fact(label, value, Modifier.weight(1f)) }
                repeat(FACTS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private const val FACTS_PER_ROW = 3
private val READING_HEIGHT = 76.dp
private val PROFILE_HEIGHT = 88.dp

/** What the car was doing at the place the arrow stands, and the button that sends it along the road. */
@Composable
private fun ReadingRow(road: DriveRoad, text: TripText, settings: ScreenSettings, cursor: () -> Float, selected: RoadMark?, playing: Boolean, onPlay: () -> Unit) {
    val i = cursor().toInt().coerceIn(0, road.points.lastIndex)
    val p = road.points[i]
    Column(Modifier.heightIn(min = READING_HEIGHT), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val label = stringResource(if (playing) R.string.map_pause else R.string.map_play)
            Box(
                Modifier.size(TouchTarget).clip(CircleShape).background(Accent).clickable(role = Role.Button, onClick = onPlay).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { DashIconImage(if (playing) DashIcon.PAUSE else DashIcon.PLAY, OnAccent) }
            Row(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(
                    p.speedMps?.let { (it * speedFactor(settings.useMph)).roundToInt().toString() } ?: "--",
                    Modifier.alignByBaseline(),
                    color = Primary,
                    fontSize = 40.sp,
                    lineHeight = 46.sp,
                    fontWeight = FontWeight.Bold,
                    style = TabularDigits,
                )
                Text(unitLabel(settings.useMph), Modifier.alignByBaseline().padding(start = 5.dp), color = Secondary, style = DashText.Body)
            }
            GReading(p.forwardG, p.sideG, Trips.combinedG(p), settings)
        }
        val where = listOfNotNull(text.clock(p.timeMs), text.distance(road.along[i].toDouble()), p.altitudeM?.let { "${text.heightLabel} ${text.metres(it)}" })
        Text(
            // A mark that was touched says what happened there.
            selected?.let { markText(it, text) } ?: where.joinToString(" · "),
            color = if (selected == null) Secondary else Primary,
            style = DashText.Body.merge(TabularDigits),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { if (selected != null) liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun markText(mark: RoadMark, text: TripText): String = when (mark.kind) {
    RoadMarkKind.START -> text.start
    RoadMarkKind.END -> text.end
    RoadMarkKind.TOP_SPEED -> "${text.topSpeed} ${text.speed(mark.value)}"
    RoadMarkKind.LAUNCH -> mark.launch!!.reached.joinToString(" · ") { (target, seconds) -> "${text.launchTarget(target)} ${text.seconds(seconds)}" }
    RoadMarkKind.SPEEDING_UP -> "%s %.2f G".format(Locale.US, text.speedingUp, mark.value)
    RoadMarkKind.LEFT_TURN -> "%s %.2f G".format(Locale.US, text.leftTurn, mark.value)
    RoadMarkKind.RIGHT_TURN -> "%s %.2f G".format(Locale.US, text.rightTurn, mark.value)
    RoadMarkKind.BRAKING -> {
        val what = "%s %.2f G".format(Locale.US, text.braking, mark.value)
        val from = mark.braking?.from?.speedMps
        val to = mark.braking?.to?.speedMps
        if (from == null || to == null) what else "$what · " + stringResource(R.string.map_braking, text.speed(from), text.speed(to), text.metres(mark.braking.distanceM))
    }
    RoadMarkKind.STOP -> "${text.stopped} ${text.duration(mark.value.toLong())}"
    RoadMarkKind.GPS_LOST -> "${text.gapName} ${text.duration(mark.value.toLong())}"
    RoadMarkKind.DISTANCE -> text.distance(mark.value)
}

/**
 * The drive's speed or G-force all along its road, as bars in the same colours as the road, so
 * the bars also say what each colour means. Touch or drag to read a place.
 */
@Composable
private fun RoadProfile(road: DriveRoad, layer: RoadLayer, useMph: Boolean, cursor: () -> Float, onSeek: (Float) -> Unit, modifier: Modifier) {
    val colors = LocalDash.current
    val measurer = rememberTextMeasurer()
    val seek by rememberUpdatedState(onSeek)
    val speedLabel = unitLabel(useMph)
    val description = stringResource(if (layer == RoadLayer.SPEED) R.string.trip_speed_folder else R.string.trip_g_folder)
    // Distance runs left to right in every language, as the numbers do.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Spacer(
            modifier
                .semantics {
                    contentDescription = description
                    val last = road.points.lastIndex.toFloat()
                    progressBarRangeInfo = ProgressBarRangeInfo(cursor(), 0f..last)
                    setProgress { seek(it.coerceIn(0f, last)); true }
                }
                .pointerInput(road) {
                    detectTapGestures { seek(road.indexAlong(it.x / size.width * road.lengthM).toFloat()) }
                }
                .pointerInput(road) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        seek(road.indexAlong((change.position.x / size.width).coerceIn(0f, 1f) * road.lengthM).toFloat())
                    }
                }
                .drawWithCache {
                    val inks = if (layer == RoadLayer.SPEED) SpeedInks else GInks
                    val step = 5.dp.toPx()
                    val bar = 3.6.dp.toPx()
                    val count = (size.width / step).toInt().coerceAtLeast(1)
                    val highest = profile(road, layer, count)
                    val top = if (layer == RoadLayer.SPEED) highest.max().coerceAtLeast((road.speedBands.step * SpeedColours.size).toFloat()) else highest.max().coerceAtLeast(MIN_G_SCALE)
                    val best = measurer.measure(
                        if (layer == RoadLayer.SPEED) "%.0f %s".format(Locale.US, highest.max() * speedFactor(useMph), speedLabel) else "%.2f G".format(Locale.US, highest.max()),
                        DashText.Label.copy(color = colors.primary, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    )
                    // The highest value stands over its own bar, in a strip kept free for it.
                    val high = size.height - best.size.height - 3.dp.toPx()
                    val pieces = RoadPieces()
                    highest.forEachIndexed { i, value ->
                        val h = max(value / top * high, bar + 1f)
                        val band = if (layer == RoadLayer.SPEED) road.speedBands.band(value.toDouble()) else RoadColours.G_STEPS.indexOfLast { value >= it }.coerceAtLeast(0)
                        val x = i * step + bar / 2
                        pieces.add(x, size.height - bar / 2, x, size.height - h + bar / 2, inks[band])
                    }
                    val bars = RoadMesh().apply { add(pieces, bar) }
                    val bestAt = highest.indices.maxBy { highest[it] } * step + bar / 2
                    val bestLeft = (bestAt - best.size.width / 2f).coerceIn(0f, max(size.width - best.size.width, 0f))
                    onDrawBehind {
                        drawLine(colors.track, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                        bars.draw(drawContext.canvas.nativeCanvas)
                        drawText(best, topLeft = Offset(bestLeft, 0f))
                        val i = cursor().toInt().coerceIn(0, road.points.lastIndex)
                        val x = if (road.lengthM > 0f) road.along[i] / road.lengthM * size.width else 0f
                        val from = best.size.height.toFloat()
                        drawLine(colors.panel, Offset(x, from), Offset(x, size.height), 6.dp.toPx())
                        drawLine(colors.primary, Offset(x, from), Offset(x, size.height), 2.dp.toPx(), StrokeCap.Round)
                        drawCircle(colors.primary, 4.dp.toPx(), Offset(x, from))
                    }
                },
        )
    }
}

/** A gentle drive isn't blown up to look like a race. */
private const val MIN_G_SCALE = 0.4f

/** The highest value in each of [count] equal lengths of the road. */
private fun profile(road: DriveRoad, layer: RoadLayer, count: Int): FloatArray {
    val out = FloatArray(count)
    val length = road.lengthM.takeIf { it > 0f } ?: return out
    fun value(i: Int) = ((if (layer == RoadLayer.SPEED) road.points[i].speedMps else Trips.combinedG(road.points[i])) ?: 0.0).toFloat()
    var before = 0
    for (i in road.points.indices) {
        val at = (road.along[i] / length * count).toInt().coerceIn(0, count - 1)
        // At speed one reading a second can skip a length; it takes the value it led to.
        for (k in before + 1..at) out[k] = max(out[k], value(i))
        out[at] = max(out[at], value(i))
        before = at
    }
    return out
}

/** Hands the drive to another map: opened there, or as a file to send or keep. */
@Composable
private fun ExportPanel(trip: SavedTrip, settings: ScreenSettings, actions: ScreenActions, onBack: () -> Unit) {
    val busy = settings.preparingTrip != null
    DisposableEffect(Unit) { onDispose(actions.forgetExportNotice) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp)) {
        PageBar(stringResource(R.string.export_title), onBack)
        val message = if (busy) R.string.drive_preparing else settings.exportNotice
        message?.let {
            Text(
                stringResource(it),
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = if (busy) Accent else Alert,
                style = DashText.Body,
            )
        }
        if (trip.file.name in settings.openedInEarth) {
            // Google Earth keeps every file it is given and won't open the same one again.
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportName(GOOGLE_EARTH, stringResource(R.string.export_earth_again))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DashButton(stringResource(R.string.drive_open_earth), actions.openEarthApp, Modifier.weight(1f), enabled = !busy)
                    DashButton(stringResource(R.string.drive_new_copy), { actions.openInEarth(trip, true) }, Modifier.weight(1f), enabled = !busy)
                }
            }
        } else {
            ExportRow(GOOGLE_EARTH, stringResource(R.string.export_earth_hint), !busy) { actions.openInEarth(trip, false) }
        }
        ExportRow(stringResource(R.string.export_google_maps), stringResource(R.string.export_google_maps_hint), !busy) { actions.openInGoogleMaps(trip) }
        ExportRow(stringResource(R.string.export_other), stringResource(R.string.export_other_hint), !busy) { actions.openInMapApp(trip) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExportName(stringResource(R.string.export_send), stringResource(R.string.export_send_hint))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TripFormat.entries.forEach { format -> DashButton(format.name, { actions.shareTrip(trip, format) }, Modifier.weight(1f), icon = DashIcon.EXPORT, enabled = !busy) }
            }
        }
    }
}

private const val GOOGLE_EARTH = "Google Earth"

@Composable
private fun ExportName(name: String, hint: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(name, color = Primary, style = DashText.Item, fontWeight = FontWeight.SemiBold)
        Text(hint, color = Secondary, style = DashText.Body)
    }
}

@Composable
private fun ExportRow(name: String, hint: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(ControlShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExportName(name, hint, Modifier.weight(1f))
        DashIconImage(DashIcon.FORWARD, Secondary, Modifier.size(20.dp))
    }
}
