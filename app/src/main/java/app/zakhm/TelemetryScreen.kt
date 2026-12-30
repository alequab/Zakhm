package app.zakhm

import android.app.Activity
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.zakhm.core.CalibrationState
import app.zakhm.core.CarIdentity
import app.zakhm.core.CarProfile
import app.zakhm.core.CarRegistry
import app.zakhm.core.CarTheme
import app.zakhm.core.Peaks
import app.zakhm.core.SpeedInput
import app.zakhm.core.SpeedSource
import app.zakhm.core.TelemetrySnapshot
import app.zakhm.core.UpdateChannel
import java.io.File
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

enum class RotationMode(@StringRes val label: Int) {
    AUTO(R.string.rotation_auto),
    PORTRAIT(R.string.rotation_portrait),
    LANDSCAPE(R.string.rotation_landscape),
}

enum class AppLanguage(val tag: String, @StringRes val label: Int) {
    PHONE("", R.string.language_system),
    ARABIC("ar", R.string.language_arabic),
    ENGLISH("en", R.string.language_english),
}

data class ObdDevice(val name: String, val address: String)

/** Which way the G-force dot moves. */
enum class GView(@StringRes val label: Int) {
    /** With the car: speeding up moves it up, a left turn moves it left. */
    CAR(R.string.g_view_car),

    /** The push felt in the seat: braking moves it up, a left turn moves it right. */
    DRIVER(R.string.g_view_driver),
}

data class ScreenSettings(
    val useMph: Boolean,
    val rotation: RotationMode,
    val obdDevices: List<ObdDevice>,
    val scanningForAdapters: Boolean,
    val needsBluetoothPermission: Boolean,
    /** Null where the phone doesn't support choosing a language per app. */
    val language: AppLanguage?,
    val gView: GView = GView.CAR,
    /** What the G circle's outer ring stands for, in G. Smaller zooms in. */
    val gRange: Double = DEFAULT_G_RANGE,
    val gStyle: GStyle = GStyle.CIRCLE,
    /** The devices paired with this phone, to choose a car's own Bluetooth from. */
    val pairedDevices: List<ObdDevice> = emptyList(),
    /** Bluetooth is off, so Android lists no paired devices. */
    val bluetoothOff: Boolean = false,
    /** While driving, the dashboard keeps only the readings once it has been left untouched a while. */
    val driveMode: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val needsDebugKey: Boolean = false,
    val debugKeyRefused: Boolean = false,
    /** Null in a build with nowhere to send reports. */
    val sendReports: Boolean? = null,
    val thisBuild: String = "",
    /** The drive whose map file is being made right now. */
    val preparingTrip: File? = null,
    /** File names of the drives Google Earth already holds; it won't open the same one twice. */
    val openedInEarth: Set<String> = emptySet(),
    /** Why the last export didn't work, until the next one is tried. */
    @StringRes val exportNotice: Int? = null,
)

/** The zoom choices for the G circle; road cars rarely pass 1 G. */
val G_RANGES = listOf(0.5, 1.0, 1.5, 2.0)
const val DEFAULT_G_RANGE = 1.0

class ScreenActions(
    val requestPermission: () -> Unit,
    val calibrate: () -> Unit,
    val resetPeaks: () -> Unit,
    val setUseMph: (Boolean) -> Unit,
    val setRotation: (RotationMode) -> Unit,
    val setLanguage: (AppLanguage) -> Unit,
    /** The last value says whether the change is final and worth saving. */
    val setTheme: (String?, CarTheme, Boolean) -> Unit,
    val selectInput: (SpeedInput) -> Unit,
    val selectObdDevice: (String) -> Unit,
    val requestBluetooth: () -> Unit,
    val scanForAdapters: () -> Unit,
    val toggleObdConnection: () -> Unit,
    val selectCar: (String) -> Unit,
    val addCar: (String) -> Unit,
    val renameCar: (String, String) -> Unit,
    val deleteCar: (String) -> Unit,
    val saveUnknownCarToCurrent: () -> Unit,
    val saveUnknownCarAsNew: () -> Unit,
    val skipUnknownCar: () -> Unit,
    val toggleRecording: () -> Unit,
    val shareRecording: (File) -> Unit,
    val startUpdate: () -> Unit,
    val dismissUpdate: () -> Unit,
    val setGView: (GView) -> Unit = {},
    val setGRange: (Double) -> Unit = {},
    val setGStyle: (GStyle) -> Unit = {},
    val linkCarBluetooth: (address: String, name: String) -> Unit = { _, _ -> },
    val unlinkCarBluetooth: () -> Unit = {},
    val shareTrip: (SavedTrip, TripFormat) -> Unit = { _, _ -> },
    val deleteTrip: (SavedTrip) -> Unit = {},
    /** The last value asks for a new copy, for a drive Google Earth already holds. */
    val openInEarth: (SavedTrip, Boolean) -> Unit = { _, _ -> },
    val openEarthApp: () -> Unit = {},
    val openInGoogleMaps: (SavedTrip) -> Unit = {},
    val openInMapApp: (SavedTrip) -> Unit = {},
    /** The export page was left, and what it said about the last export with it. */
    val forgetExportNotice: () -> Unit = {},
    /** Asks Android to switch Bluetooth on, which the person confirms. */
    val enableBluetooth: () -> Unit = {},
    val openLocationSettings: () -> Unit = {},
    val setDriveMode: (Boolean) -> Unit = {},
    val setUpdateChannel: (UpdateChannel) -> Unit = {},
    val saveDebugKey: (String) -> Unit = {},
    val setSendReports: (Boolean) -> Unit = {},
    val openPrivacyPolicy: () -> Unit = {},
    /** The phone is in its place, so speed and G-force begin. */
    val beginReadings: () -> Unit = {},
)


/** Equal-width digits, so numbers don't jitter sideways as they change. */
internal val TabularDigits = TextStyle(fontFeatureSettings = "tnum", letterSpacing = 0.sp)

internal fun recordingTime(seconds: Long): String =
    if (seconds < 3600) "%d:%02d".format(Locale.US, seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)

/** How long drive mode waits after the last touch before it hides all but the readings. */
private const val DRIVE_MODE_IDLE_MS = 20_000L

private const val FOCUS_FADE_OUT_MS = 90
private const val FOCUS_FADE_IN_MS = 180

/** How many font sizes wide three bold tabular digits are, with a little room spare. */
private const val BIG_SPEED_DIGIT_WIDTHS = 1.85f

/** The speed dial's share of the height in portrait, against 1 for the G meter with its peaks. */
private const val PORTRAIT_DIAL_WEIGHT = 0.72f

private val PEAKS_HEIGHT = 52.dp
private val PEAKS_WIDTH = 84.dp
private val RAIL_WIDTH = 84.dp
internal const val HIGH_G = 0.6
private const val TRAIL_POINTS = 40
private const val GAUGE_START_DEGREES = 135f
private const val GAUGE_SWEEP_DEGREES = 270f
private const val MAX_INSTRUMENT_FONT_SCALE = 1.25f
internal val NoReadings = TelemetrySnapshot()

/** How much of the gauge's square its arc reaches down to. */
private const val GAUGE_DRAWN_HEIGHT = 0.87f

/** How faint the filled arc begins; it is at its full colour where the speed is. */
private const val GAUGE_FADE = 0.35f

/** Letter spacing for small labels. Arabic letters must stay joined, so it gets none. */
@Composable
internal fun labelSpacing(spacing: TextUnit): TextUnit =
    if (LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL) 0.sp else spacing

/** The name to show for a car. The untouched default follows the app's language. */
@Composable
internal fun carName(car: CarProfile): String =
    if (car.name == CarRegistry.DEFAULT_NAME) stringResource(R.string.car_default_name) else car.name

@Composable
fun TelemetryScreen(
    state: TelemetryUiState,
    update: UpdateState,
    hasPermission: Boolean,
    settings: ScreenSettings,
    actions: ScreenActions,
    /** An instrument to start with full screen, for previews and tests. */
    startFocus: Focus? = null,
    startScreen: Screen = Screen.DASHBOARD,
) {
    val theme = state.cars.firstOrNull { it.id == state.activeCarId }?.theme ?: CarTheme.DEFAULT
    DashTheme(theme) {
        val light = LocalDash.current.isLight
        val view = LocalView.current
        DisposableEffect(light) {
            (view.context as? Activity)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
            onDispose {}
        }
        Box(Modifier.fillMaxSize().background(Background)) {
            var screen by rememberSaveable { mutableStateOf(startScreen) }
            if (hasPermission && screen == Screen.MAP) {
                // The map runs to the edges of the screen, so it keeps clear of the system bars by itself.
                MapScreen(state, settings, actions, onClose = { screen = Screen.DASHBOARD })
                return@Box
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (update != UpdateState.None) UpdateBanner(update, actions)
                if (hasPermission) {
                    Dashboard(state, settings, actions, startFocus, onOpenMap = { screen = Screen.MAP })
                } else {
                    PermissionPrompt(actions.requestPermission)
                }
            }
        }
    }
}

/** What fills the screen. Settings open over the dashboard, and come back to it. */
enum class Screen { DASHBOARD, MAP }

@Composable
private fun UpdateBanner(state: UpdateState, actions: ScreenActions) {
    val version = state.update?.versionName.orEmpty()
    val message = when (state) {
        is UpdateState.Downloading -> stringResource(R.string.update_downloading, version, state.percent.toString())
        is UpdateState.Installing -> stringResource(R.string.update_installing, version)
        is UpdateState.NeedsPermission -> stringResource(R.string.update_permission)
        is UpdateState.Failed -> stringResource(R.string.update_failed)
        else -> stringResource(R.string.update_available, version)
    }
    val busy = state is UpdateState.Downloading || state is UpdateState.Installing
    val notes = state.update?.notes.orEmpty()
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).panel().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            DashIconImage(DashIcon.UPDATE, if (state is UpdateState.Failed) Alert else Accent)
            Column(Modifier.weight(1f)) {
                Text(
                    message,
                    color = if (state is UpdateState.Failed) Alert else Primary,
                    style = DashText.Body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state is UpdateState.Available && notes.isNotBlank()) {
                    Text(notes, color = Secondary, style = DashText.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (state is UpdateState.Downloading) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(LocalDash.current.track)) {
                Box(Modifier.fillMaxWidth(state.percent.coerceIn(0, 100) / 100f).fillMaxHeight().background(Accent))
            }
        }
        if (!busy) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DashButton(stringResource(R.string.update_later), actions.dismissUpdate, Modifier.weight(1f))
                val action = if (state is UpdateState.Failed) R.string.update_retry else R.string.update_install
                DashButton(stringResource(action), actions.startUpdate, Modifier.weight(1f), ButtonKind.PRIMARY)
            }
        }
    }
}

@Composable
private fun PermissionPrompt(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(80.dp).background(Accent.copy(alpha = ICON_WELL_ALPHA), CircleShape), contentAlignment = Alignment.Center) {
            DashIconImage(DashIcon.SOURCE, Accent, Modifier.size(40.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.location_title),
            color = Primary,
            style = DashText.Title,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.location_rationale, stringResource(R.string.app_name)),
            color = Secondary,
            style = DashText.Item.copy(lineBreak = LineBreak.Heading),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp).padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(28.dp))
        DashButton(stringResource(R.string.location_allow), onRequest, Modifier.widthIn(min = 240.dp), ButtonKind.PRIMARY)
    }
}

/** One instrument filling the screen. */
enum class Focus { SPEED, G }

@Composable
private fun Dashboard(state: TelemetryUiState, settings: ScreenSettings, actions: ScreenActions, startFocus: Focus?, onOpenMap: () -> Unit) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // Opened from the car's name or the status line, settings start on that page and Back returns here.
    var settingsPage by rememberSaveable { mutableStateOf<String?>(null) }
    var askResetPeaks by rememberSaveable { mutableStateOf(false) }
    val openSettings = { page: SettingsGroup? ->
        settingsPage = page?.name
        showSettings = true
    }
    var focus by rememberSaveable { mutableStateOf(startFocus) }

    // Drive mode: once the screen has been left untouched a while, only the readings stay, with
    // the status and the record button. Any touch brings the rest back for another while. Not before
    // the swipe that starts the readings: it would be the touch that only brings the rest back.
    val waiting = state.waitingForSwipe
    var clean by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(touches, settings.driveMode, showSettings, waiting) {
        if (!settings.driveMode || showSettings || waiting) {
            clean = false
            return@LaunchedEffect
        }
        if (!clean) {
            delay(DRIVE_MODE_IDLE_MS)
            clean = true
        }
    }
    val enterDriveMode = {
        actions.setDriveMode(true)
        // Straight to the clean view, so the button visibly does something.
        clean = !waiting
    }

    if (showSettings) {
        // Settings take the whole screen, so the instruments stop drawing while they're open.
        SettingsScreen(state, settings, actions, onClose = { showSettings = false }, startPage = settingsPage)
        state.unknownCar?.let { UnknownCarDialog(it, state, actions) }
        return
    }
    val s = state.snapshot
    // The back gesture leaves the full-screen view before it leaves the app.
    BackHandler(enabled = focus != null) { focus = null }

    // Tapping an instrument fills the screen with it; tapping again brings both back.
    @Composable
    fun tapToFocus(target: Focus) = Modifier.clickable(
        onClickLabel = stringResource(if (focus == target) R.string.focus_back else R.string.focus_full),
        role = Role.Button,
    ) { focus = if (focus == target) null else target }

    // These are instruments with fixed room, so very large system text would only clip them.
    val density = LocalDensity.current
    val instrumentDensity = remember(density) { Density(density.density, min(density.fontScale, MAX_INSTRUMENT_FONT_SCALE)) }
    CompositionLocalProvider(LocalDensity provides instrumentDensity) {
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // Every touch counts, wherever it lands. In the clean view the first touch only
            // brings the rest back, rather than also pressing whatever is under it.
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type != PointerEventType.Press) continue
                    if (clean) event.changes.forEach { it.consume() }
                    clean = false
                    touches++
                }
            }
        },
    ) {
        val landscape = maxWidth > maxHeight
        // The best peaks are for after the drive, so the clean view leaves them out.
        val peaks = if (clean) null else PeaksShown(s.peaks) { askResetPeaks = true }
        val whole = focus == null && !clean
        val controls: @Composable (Modifier) -> Unit = { place ->
            Dock(
                vertical = landscape,
                recording = state.recording,
                recordingSeconds = state.recordingSeconds,
                driveMode = settings.driveMode,
                onToggleRecording = actions.toggleRecording,
                onOpenMap = onOpenMap,
                onToggleDriveMode = if (settings.driveMode) ({ actions.setDriveMode(false) }) else enterDriveMode,
                onOpenSettings = { openSettings(null) },
                modifier = place,
            )
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Full screen and the clean view give the controls' room to the instruments, but keep
                // the status line and the record button.
                val (statusText, statusColor) = speedStatus(state, settings.useMph)
                val shownNotice = state.notice?.let { Notice(it, state.noticeIsError) }
                // Only what each part shows is handed to it, so the readings, which change 20 times a
                // second, don't redraw the parts that don't.
                if (whole) {
                    Header(
                        car = state.cars.firstOrNull { it.id == state.activeCarId }?.let { carName(it) }.orEmpty(),
                        notice = shownNotice,
                        status = statusText,
                        statusColor = statusColor,
                        oneLine = landscape,
                        onOpenSettings = openSettings,
                    )
                } else {
                    FocusStatus(shownNotice, statusText, statusColor, state.recording, state.recordingSeconds, actions.toggleRecording)
                }
                // A short fade through, so the change of view reads as one move. Android's
                // "remove animations" setting turns it into a cut.
                AnimatedContent(
                    targetState = waiting to focus,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        fadeIn(tween(FOCUS_FADE_IN_MS, delayMillis = FOCUS_FADE_OUT_MS)) togetherWith fadeOut(tween(FOCUS_FADE_OUT_MS))
                    },
                    label = "focus",
                ) { (waits, shown) ->
                    @Composable
                    fun meter(modifier: Modifier, large: Boolean) =
                        GPanel(s, settings, peaks, landscape, modifier, tapToFocus(Focus.G), large)
                    val gap = Arrangement.spacedBy(8.dp)
                    when {
                        // Words to read and one control, with room for the phone's own text size.
                        waits -> CompositionLocalProvider(LocalDensity provides density) { WaitingPanel(actions.beginReadings, Modifier.fillMaxSize()) }
                        shown == Focus.SPEED -> BigSpeed(s, settings.useMph, Modifier.fillMaxSize(), tapToFocus(Focus.SPEED))
                        shown == Focus.G -> meter(Modifier.fillMaxSize(), large = true)
                        landscape ->
                            Row(Modifier.fillMaxSize(), horizontalArrangement = gap) {
                                SpeedDial(s, settings.useMph, Modifier.weight(1f).fillMaxHeight(), tapToFocus(Focus.SPEED))
                                meter(Modifier.weight(if (peaks == null) 1f else 1.25f).fillMaxHeight(), large = false)
                            }
                        else ->
                            Column(Modifier.fillMaxSize(), verticalArrangement = gap) {
                                // The G circle is limited by its panel's height on a phone, while the speed dial
                                // leaves room under its arc, so the circle gets the larger share.
                                SpeedDial(s, settings.useMph, Modifier.fillMaxWidth().weight(PORTRAIT_DIAL_WEIGHT), tapToFocus(Focus.SPEED))
                                meter(Modifier.fillMaxWidth().weight(1f), large = false)
                            }
                    }
                }
                if (whole && !landscape) controls(Modifier.fillMaxWidth())
            }
            if (whole && landscape) controls(Modifier.width(RAIL_WIDTH).fillMaxHeight())
        }
    }
    }

    state.unknownCar?.let { UnknownCarDialog(it, state, actions) }
    if (askResetPeaks) ResetPeaksDialog(actions.resetPeaks) { askResetPeaks = false }
}

/** The peaks can't be brought back, so clearing them asks first. */
@Composable
internal fun ResetPeaksDialog(onReset: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reset_peaks_title)) },
        text = { Text(stringResource(R.string.reset_peaks_body)) },
        confirmButton = {
            TextButton(onClick = {
                onReset()
                onDismiss()
            }) { Text(stringResource(R.string.tool_reset_peaks), color = Alert) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun UnknownCarDialog(identity: CarIdentity, state: TelemetryUiState, actions: ScreenActions) {
    val current = state.cars.firstOrNull { it.id == state.activeCarId } ?: return
    val currentName = carName(current)
    val vin = identity.vin
    AlertDialog(
        onDismissRequest = actions.skipUnknownCar,
        title = { Text(stringResource(R.string.unknown_car_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (vin != null) {
                        stringResource(R.string.unknown_car_vin, vin)
                    } else {
                        stringResource(R.string.unknown_car_model, identity.suggestedName)
                    },
                )
                Text(stringResource(R.string.unknown_car_question, currentName))
                if (current.identityKey != null) {
                    Text(stringResource(R.string.unknown_car_replaces, currentName), color = Accent)
                }
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = actions.saveUnknownCarToCurrent) {
                    Text(stringResource(R.string.unknown_car_save_current, currentName))
                }
                TextButton(onClick = actions.saveUnknownCarAsNew) {
                    Text(stringResource(R.string.unknown_car_save_new))
                }
                TextButton(onClick = actions.skipUnknownCar) {
                    Text(stringResource(R.string.unknown_car_skip))
                }
            }
        },
    )
}

/** A short message shown for a few seconds where the car's name stands. */
private data class Notice(val text: String, val isError: Boolean)

/** The car in use and where its speed comes from. Each opens its own page of the settings. */
@Composable
private fun Header(car: String, notice: Notice?, status: String, statusColor: Color, oneLine: Boolean, onOpenSettings: (SettingsGroup?) -> Unit) {
    val name: @Composable (Modifier) -> Unit = { place ->
        Row(
            place
                .clip(ControlShape)
                .clickable(onClickLabel = stringResource(R.string.section_cars), role = Role.Button) { onOpenSettings(SettingsGroup.CAR) }
                .heightIn(min = 32.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                notice?.text ?: car,
                Modifier.weight(1f, fill = false),
                color = if (notice == null) Primary else noticeColor(notice),
                style = DashText.Item,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (notice == null || oneLine) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            DashIconImage(DashIcon.FORWARD, Secondary, Modifier.size(18.dp))
        }
    }
    val source: @Composable (Modifier) -> Unit = { place ->
        StatusLine(
            status,
            statusColor,
            place
                .clip(ControlShape)
                .clickable(onClickLabel = stringResource(R.string.section_source), role = Role.Button) { onOpenSettings(SettingsGroup.SOURCE) }
                .heightIn(min = 28.dp)
                .padding(horizontal = 4.dp),
        )
    }
    if (oneLine) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            name(Modifier.weight(1f, fill = false))
            source(Modifier.weight(2f))
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            name(Modifier)
            source(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun noticeColor(notice: Notice) = if (notice.isError) Alert else Good

/** Where the speed comes from and how good it is: the one line that must stay visible in every view. */
@Composable
internal fun StatusLine(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color)
        Spacer(Modifier.width(8.dp))
        // Wraps rather than scrolls: a warning has to be read at a glance, and moving text redraws the screen.
        Text(text, color = Primary, style = DashText.Body, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A red dot to start recording; while it runs, a stop square. */
@Composable
internal fun RecordIcon(recording: Boolean) {
    val red = Alert
    val ring = Secondary
    Canvas(Modifier.size(24.dp)) {
        val edge = 2.dp.toPx()
        drawCircle(if (recording) red else ring, size.minDimension / 2 - edge, style = Stroke(edge))
        if (recording) {
            val side = size.width * RECORD_STOP_SHARE
            drawRoundRect(red, Offset((size.width - side) / 2, (size.height - side) / 2), Size(side, side), CornerRadius(2.dp.toPx()))
        } else {
            drawCircle(red, size.minDimension * RECORD_DOT_SHARE)
        }
    }
}

/** Starts and stops recording from the full-screen views, with the time while it runs. */
@Composable
internal fun RecordButton(recording: Boolean, seconds: Long, onToggle: () -> Unit) {
    val label = stringResource(if (recording) R.string.tool_stop_recording else R.string.tool_record)
    Row(
        Modifier
            .clip(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = label }
            .heightIn(min = TouchTarget)
            .widthIn(min = TouchTarget)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        RecordIcon(recording)
        if (recording) Text(recordingTime(seconds), color = Alert, style = DashText.Body.merge(TabularDigits))
    }
}

/**
 * The main controls, each with its name: along the bottom where a thumb reaches, or down the side
 * in landscape, where height is short.
 */
@Composable
private fun Dock(
    vertical: Boolean,
    recording: Boolean,
    recordingSeconds: Long,
    driveMode: Boolean,
    onToggleRecording: () -> Unit,
    onOpenMap: () -> Unit,
    onToggleDriveMode: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
) {
    val buttons: @Composable (Modifier) -> Unit = { place ->
        DockButton(
            if (recording) recordingTime(recordingSeconds) else stringResource(R.string.dock_record),
            stringResource(if (recording) R.string.tool_stop_recording else R.string.tool_record),
            onToggleRecording,
            place,
            color = if (recording) Alert else Primary,
        ) { RecordIcon(recording) }
        val map = stringResource(R.string.map_title)
        DockButton(map, map, onOpenMap, place) { DashIconImage(DashIcon.MAP, Primary) }
        val wheel = if (driveMode) Accent else Primary
        DockButton(
            stringResource(R.string.dock_drive_mode),
            stringResource(if (driveMode) R.string.drive_mode_off else R.string.drive_mode_on),
            onToggleDriveMode,
            place,
            color = wheel,
        ) { DashIconImage(DashIcon.WHEEL, wheel) }
        val more = stringResource(R.string.settings)
        DockButton(more, more, onOpenSettings, place) { DashIconImage(DashIcon.SETTINGS, Primary) }
    }
    if (vertical) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) { buttons(Modifier.weight(1f).fillMaxWidth()) }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) { buttons(Modifier.weight(1f)) }
    }
}

private const val RECORD_STOP_SHARE = 0.4f
private const val RECORD_DOT_SHARE = 0.27f

/**
 * The status and the record button, for full screen: an estimated or lost speed must never go
 * unexplained, and a drive can be started or stopped without leaving the full view.
 */
@Composable
private fun FocusStatus(
    notice: Notice?,
    status: String,
    statusColor: Color,
    recording: Boolean,
    recordingSeconds: Long,
    onToggleRecording: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            notice?.let { Text(it.text, color = noticeColor(it), style = DashText.Label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            StatusLine(status, statusColor)
        }
        RecordButton(recording, recordingSeconds, onToggleRecording)
    }
}

@Composable
internal fun speedStatus(state: TelemetryUiState, useMph: Boolean): Pair<String, Color> {
    val s = state.snapshot
    val fallback = when {
        state.selectedInput == SpeedInput.PHONE || state.activeInput != SpeedInput.PHONE -> null
        state.selectedInput == SpeedInput.ANDROID_AUTO -> stringResource(R.string.status_auto_no_speed)
        else -> stringResource(
            when (state.obdState) {
                ObdState.IDLE -> R.string.status_obd_choose
                ObdState.CONNECTING -> R.string.status_obd_connecting
                ObdState.CONNECTED -> R.string.status_obd_waiting
                ObdState.CAR_NOT_RESPONDING -> R.string.status_obd_no_answer
                ObdState.FAILED -> R.string.status_obd_failed
                ObdState.DISCONNECTED -> R.string.status_obd_disconnected
                ObdState.BLUETOOTH_OFF -> R.string.status_obd_bluetooth_off
            },
        )
    }
    if (fallback != null && s.speedSource != SpeedSource.NO_SIGNAL) {
        return stringResource(R.string.status_using_gps, fallback) to Accent
    }
    return when {
        state.activeInput == SpeedInput.OBD -> stringResource(R.string.status_obd_live) to Good
        state.activeInput == SpeedInput.ANDROID_AUTO -> stringResource(R.string.status_auto_live) to Good
        !state.gpsEnabled -> stringResource(R.string.status_location_off) to Alert
        s.speedSource == SpeedSource.ACQUIRING -> stringResource(R.string.status_waiting_gps) to Accent
        s.speedSource == SpeedSource.NO_SIGNAL -> stringResource(R.string.status_no_signal) to Alert
        s.speedSource == SpeedSource.ESTIMATED -> stringResource(R.string.status_gps_lost) to Accent
        else -> gpsQuality(state, useMph) to Good
    }
}

@Composable
private fun gpsQuality(state: TelemetryUiState, useMph: Boolean): String {
    val parts = mutableListOf(stringResource(R.string.status_gps))
    state.snapshot.speedSigmaMps?.let {
        val value = "%.1f".format(Locale.US, it * speedFactor(useMph))
        parts += stringResource(R.string.status_accuracy, value, unitLabel(useMph))
    }
    state.satellitesUsed?.let { parts += stringResource(R.string.status_satellites, it.toString()) }
    return parts.joinToString(" · ")
}

@Composable
private fun calibrationHint(s: TelemetrySnapshot): String? = when (s.calibration) {
    CalibrationState.WAITING_FOR_STOP -> stringResource(R.string.calibrate_stop)
    CalibrationState.LEARNING_FORWARD ->
        stringResource(R.string.calibrate_learning, (s.learningProgress * 100).roundToInt().toString())
    CalibrationState.READY -> null
}

@Composable
internal fun unitLabel(useMph: Boolean) = stringResource(if (useMph) R.string.unit_mph else R.string.unit_kmh)

internal fun formatG(value: Double?) = value?.takeIf { it.isFinite() }?.let { "%.2f".format(Locale.US, it) } ?: "--"

@Composable
private fun SpeedDial(s: TelemetrySnapshot, useMph: Boolean, modifier: Modifier, tap: Modifier) {
    val maxSpeed = if (useMph) 160 else 240
    val labelStep = if (useMph) 20 else 40
    val displayed = s.speedMps?.takeIf { it.isFinite() }?.let { it * speedFactor(useMph) }
    // Already filtered and arriving 20 times a second, so it looks smooth without animating every screen refresh.
    val fraction = ((displayed ?: 0.0) / maxSpeed).coerceIn(0.0, 1.0).toFloat()
    val currentFraction by rememberUpdatedState(fraction)
    val colors = LocalDash.current
    val measurer = rememberTextMeasurer()
    val face = Modifier.drawWithCache {
        val stroke = size.minDimension * 0.045f
        val radius = size.minDimension / 2 - stroke
        val center = Offset(size.width / 2, size.height / 2)
        val arcTopLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2, radius * 2)
        val labelStyle = TextStyle(color = colors.secondary, fontSize = (size.minDimension * 0.038f).toSp(), fontFeatureSettings = "tnum")
        val ticks = (0..maxSpeed step labelStep / 2).map { value ->
            val direction = gaugeDirection(value.toFloat() / maxSpeed)
            val major = value % labelStep == 0
            GaugeTick(
                from = center + direction * (radius - stroke * 1.1f),
                to = center + direction * (radius - stroke * (if (major) 2.0f else 1.6f)),
                major = major,
                label = if (major) measurer.measure(value.toString(), labelStyle) else null,
                labelCenter = center + direction * (radius - stroke * 3.2f),
            )
        }
        val arcStroke = Stroke(stroke, cap = StrokeCap.Round)
        val majorWidth = 2.dp.toPx()
        val minorWidth = 1.dp.toPx()
        val tipWidth = 4.dp.toPx()

        onDrawBehind {
            drawArc(colors.track, GAUGE_START_DEGREES, GAUGE_SWEEP_DEGREES, false, arcTopLeft, arcSize, style = arcStroke)
            if (currentFraction > 0f) {
                val sweep = GAUGE_SWEEP_DEGREES * currentFraction
                // Fills up toward the speed. A sweep gradient begins to the right, so it's turned to begin with the arc,
                // and its last part, before it comes round, colours the arc's rounded beginning.
                val end = sweep / 360f
                val faint = colors.accent.copy(alpha = GAUGE_FADE)
                val brush = Brush.sweepGradient(0f to faint, end to colors.accent, (end + 0.05f) to colors.accent, 0.9f to faint, 1f to faint, center = center)
                rotate(GAUGE_START_DEGREES, center) { drawArc(brush, 0f, sweep, false, arcTopLeft, arcSize, style = arcStroke) }
                val direction = gaugeDirection(currentFraction)
                drawLine(colors.primary, center + direction * (radius - stroke * 0.95f), center + direction * (radius + stroke * 0.75f), tipWidth, StrokeCap.Round)
            }
            ticks.forEach { tick ->
                drawLine(if (tick.major) colors.secondary else colors.track, tick.from, tick.to, if (tick.major) majorWidth else minorWidth, StrokeCap.Round)
                tick.label?.let { label ->
                    drawText(label, topLeft = Offset(tick.labelCenter.x - label.size.width / 2f, tick.labelCenter.y - label.size.height / 2f))
                }
            }
        }
    }

    BoxWithConstraints(modifier.panel().then(tap).padding(4.dp), contentAlignment = Alignment.Center) {
        // The circle is open at the bottom, so it can be larger than the room and let that empty part overhang.
        val side = min(maxWidth.value, maxHeight.value / GAUGE_DRAWN_HEIGHT)
        val overhang = (side - maxHeight.value).coerceAtLeast(0f) / 2
        Box(
            Modifier.offset(y = overhang.dp).requiredSize(side.dp).then(face),
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            val (big, small) = with(density) { (side * 0.27f).dp.toSp() to (side * 0.15f).dp.toSp() }
            SpeedNumber(displayed, speedColor(s), big, small, unitLabel(useMph))
        }
    }
}

/** From the gauge's middle toward a share of its scale. */
private fun gaugeDirection(share: Float): Offset {
    val radians = Math.toRadians((GAUGE_START_DEGREES + GAUGE_SWEEP_DEGREES * share).toDouble())
    return Offset(cos(radians).toFloat(), sin(radians).toFloat())
}

private class GaugeTick(
    val from: Offset,
    val to: Offset,
    val major: Boolean,
    val label: TextLayoutResult?,
    val labelCenter: Offset,
)

/** An estimate shows in the theme colour and a missing speed fades, so neither passes for a live reading. */
@Composable
private fun speedColor(s: TelemetrySnapshot) = when (s.speedSource) {
    SpeedSource.ESTIMATED -> Accent
    SpeedSource.ACQUIRING, SpeedSource.NO_SIGNAL -> Secondary
    SpeedSource.LIVE, SpeedSource.STOPPED -> Primary
}

@Composable
private fun SpeedNumber(value: Double?, color: Color, size: TextUnit, emptySize: TextUnit, unit: String, unitSize: TextUnit = 14.sp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value?.takeIf { it.isFinite() }?.roundToInt()?.toString() ?: "--",
            color = color,
            fontSize = if (value != null) size else emptySize,
            lineHeight = size,
            fontWeight = if (value != null) FontWeight.Bold else FontWeight.Normal,
            style = TabularDigits,
            maxLines = 1,
        )
        Text(unit, color = Secondary, fontSize = unitSize, lineHeight = unitSize * 1.3f)
    }
}

/**
 * The speed alone, as big as the screen allows: a dial can never be wider than the
 * phone, but a number can grow into the height too. A bar underneath keeps the sense
 * of how far along the scale it is.
 */
@Composable
private fun BigSpeed(s: TelemetrySnapshot, useMph: Boolean, modifier: Modifier, tap: Modifier) {
    val maxSpeed = if (useMph) 160 else 240
    val displayed = s.speedMps?.takeIf { it.isFinite() }?.let { it * speedFactor(useMph) }
    val colors = LocalDash.current
    val fraction = ((displayed ?: 0.0) / maxSpeed).coerceIn(0.0, 1.0).toFloat()
    BoxWithConstraints(modifier.panel().then(tap).padding(16.dp), contentAlignment = Alignment.Center) {
        // Three bold digits must fit across, and leave room under them for the unit and bar.
        val sizeDp = min(maxWidth.value / BIG_SPEED_DIGIT_WIDTHS, maxHeight.value * 0.55f)
        val density = LocalDensity.current
        val big = with(density) { sizeDp.dp.toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SpeedNumber(displayed, speedColor(s), big, big * 0.5f, unitLabel(useMph), unitSize = 22.sp)
            Spacer(Modifier.height(24.dp))
            // Numbers read left to right in every language, like the dial.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(Modifier.fillMaxWidth(0.92f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                        val thick = 12.dp.toPx()
                        val y = size.height / 2
                        val from = thick / 2
                        val to = size.width - thick / 2
                        drawLine(colors.track, Offset(from, y), Offset(to, y), thick, StrokeCap.Round)
                        if (fraction > 0f) {
                            val at = from + (to - from) * fraction
                            val brush = Brush.horizontalGradient(listOf(colors.accent.copy(alpha = GAUGE_FADE), colors.accent), startX = 0f, endX = at)
                            drawLine(brush, Offset(from, y), Offset(at, y), thick, StrokeCap.Round)
                            drawLine(colors.primary, Offset(at, 1.dp.toPx()), Offset(at, size.height - 1.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    // The ends and the middle of the scale, the same range as the dial, so the bar means something.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf(0, maxSpeed / 2, maxSpeed).forEach { Text(it.toString(), color = Secondary, style = DashText.Label.merge(TabularDigits)) }
                    }
                }
            }
        }
    }
}

/** The highest G each way for this car, with what tapping them does. */
private class PeaksShown(val peaks: Peaks, val onReset: () -> Unit)

/** The G meter and the highest values it has shown, which belong together, on one panel. */
@Composable
private fun GPanel(s: TelemetrySnapshot, settings: ScreenSettings, peaks: PeaksShown?, landscape: Boolean, modifier: Modifier, tap: Modifier, large: Boolean) {
    @Composable
    fun meter(place: Modifier) = GMeter(s, settings.gView, settings.gRange, settings.gStyle, place.then(tap), large)
    if (landscape) {
        Row(modifier.panel()) {
            meter(Modifier.weight(1f).fillMaxHeight())
            peaks?.let {
                Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 16.dp).background(PanelEdge))
                Column(Modifier.width(PEAKS_WIDTH).fillMaxHeight().peakReset(it.onReset).padding(vertical = 8.dp)) { PeakCells(it.peaks) { cell -> cell(Modifier.weight(1f).fillMaxWidth()) } }
            }
        }
    } else {
        Column(modifier.panel()) {
            meter(Modifier.weight(1f).fillMaxWidth())
            peaks?.let {
                Box(Modifier.fillMaxWidth().height(1.dp).padding(horizontal = 16.dp).background(PanelEdge))
                Row(Modifier.fillMaxWidth().height(PEAKS_HEIGHT).peakReset(it.onReset)) { PeakCells(it.peaks) { cell -> cell(Modifier.weight(1f).fillMaxHeight()) } }
            }
        }
    }
}

@Composable
private fun PeakCells(peaks: Peaks, place: @Composable (@Composable (Modifier) -> Unit) -> Unit) {
    listOf(R.string.peak_accel to peaks.accel, R.string.peak_brake to peaks.brake, R.string.peak_left to peaks.left, R.string.peak_right to peaks.right)
        .forEach { (label, value) -> place { PeakCell(label, value, it) } }
}

@Composable
private fun Modifier.peakReset(onReset: () -> Unit) =
    clickable(onClickLabel = stringResource(R.string.tool_reset_peaks), role = Role.Button, onClick = onReset)

@Composable
private fun PeakCell(@StringRes label: Int, value: Double, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatG(value), color = if (value >= HIGH_G) Alert else Primary, style = DashText.Reading, maxLines = 1)
        Text(stringResource(label), color = Secondary, style = DashText.Label, letterSpacing = labelSpacing(0.6.sp), maxLines = 1)
    }
}

/** The G-force instrument in the chosen style. */
@Composable
internal fun GMeter(s: TelemetrySnapshot, view: GView, range: Double, style: GStyle, modifier: Modifier, large: Boolean = false) {
    // Until forward is known there's no G-force to show, only why.
    val waiting = if (s.longitudinalG != null) {
        null
    } else if (s.phoneInHand) {
        stringResource(R.string.phone_in_hand)
    } else {
        calibrationHint(s) ?: stringResource(R.string.calibrating)
    }
    when (style) {
        GStyle.CIRCLE -> GCircle(s, view, range, waiting, modifier, large)
        GStyle.RING -> GRing(s, range, waiting, modifier, large)
        GStyle.WINDOW -> GWindow(s, view, range, waiting, modifier, large)
    }
}

@Composable
private fun GCircle(s: TelemetrySnapshot, view: GView, range: Double, waiting: String?, modifier: Modifier, large: Boolean = false) {
    val long = s.longitudinalG
    val lat = s.lateralG
    // The push on the driver is the car's acceleration turned around.
    val sign = if (view == GView.DRIVER) -1.0 else 1.0
    // The dot sits next to the label for what put it there, in either view.
    val trail = remember(view, range) { Trail() }.after(s, if (long != null && lat != null) meterPoint(sign * lat, sign * long, range) else null)
    val total = s.totalG ?: 0.0
    val colors = LocalDash.current
    val dotColor = if (total >= HIGH_G) colors.alert else colors.accent
    val measurer = rememberTextMeasurer()
    val ringLabelStyle = DashText.Label.copy(color = colors.secondary)

    Box(modifier.padding(6.dp), contentAlignment = Alignment.Center) {
        // Left and right here are the car's real directions, so they never mirror for Arabic.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.aspectRatio(1f, matchHeightConstraintsFirst = true), contentAlignment = Alignment.Center) {
                // Only the dot moves; the rings and their numbers are worked out once per size.
                val face = Modifier.drawWithCache {
                    val line = 1.dp.toPx()
                    val radius = size.minDimension / 2 - line
                    val center = Offset(size.width / 2, size.height / 2)
                    // Rings on round values, so each can say what it stands for.
                    val rings = ringValues(range)
                    val pad = 3.dp.toPx()
                    // Each ring's value where it crosses the upper-right diagonal, clear of the axis labels.
                    val diagonal = Offset(0.7071f, -0.7071f)
                    val labels = rings.dropLast(1).map { g ->
                        val text = measurer.measure(formatRange(g), ringLabelStyle)
                        val at = center + diagonal * (radius * g / range).toFloat()
                        text to Offset(at.x - text.size.width / 2f, at.y - text.size.height / 2f)
                    }
                    // The lines across stop short of the words at their ends.
                    val across = radius - ACROSS_GAP.toPx()
                    val upDown = radius - UP_DOWN_GAP.toPx()
                    onDrawBehind {
                        // The face lies a little deeper than its panel, so the meter reads as one thing.
                        drawCircle(colors.background.copy(alpha = FACE_ALPHA), radius, center)
                        rings.forEach { g ->
                            val outer = g == rings.last()
                            drawCircle(if (outer) colors.secondary.copy(alpha = 0.7f) else colors.track, (radius * g / range).toFloat(), center, style = Stroke(if (outer) line * 1.5f else line))
                        }
                        drawLine(colors.track, center - Offset(across, 0f), center + Offset(across, 0f), line)
                        drawLine(colors.track, center - Offset(0f, upDown), center + Offset(0f, upDown), line)
                        labels.forEach { (text, topLeft) ->
                            drawRect(colors.panel, topLeft - Offset(pad, 0f), Size(text.size.width + 2 * pad, text.size.height.toFloat()))
                            drawRect(colors.background.copy(alpha = FACE_ALPHA), topLeft - Offset(pad, 0f), Size(text.size.width + 2 * pad, text.size.height.toFloat()))
                            drawText(text, topLeft = topLeft)
                        }
                    }
                }
                Canvas(Modifier.fillMaxSize().then(face)) {
                    val radius = size.minDimension / 2 - 1.dp.toPx()
                    peakMarks(s.peaks, sign.toFloat(), range, radius, colors)
                    trail.forEachIndexed { i, point ->
                        val age = (i + 1f) / trail.size
                        drawCircle(dotColor.copy(alpha = 0.35f * age), (2.dp + 3.dp * age).toPx(), center + point * radius)
                    }
                    trail.lastOrNull()?.let {
                        // Its own edge keeps it clear of the rings and the trail.
                        drawCircle(colors.panel, 11.dp.toPx(), center + it * radius)
                        drawCircle(dotColor, 8.5.dp.toPx(), center + it * radius)
                    }
                }
                val driver = view == GView.DRIVER
                MeterLabel(if (driver) R.string.meter_brake else R.string.meter_accel, Alignment.TopCenter)
                MeterLabel(if (driver) R.string.meter_accel else R.string.meter_brake, Alignment.BottomCenter)
                MeterLabel(if (driver) R.string.meter_right else R.string.meter_left, Alignment.CenterStart)
                MeterLabel(if (driver) R.string.meter_left else R.string.meter_right, Alignment.CenterEnd)
                // In the circle's empty middle, so the gauges keep their size when it comes and goes.
                waiting?.let {
                    Text(
                        it,
                        Modifier.padding(horizontal = 48.dp).clip(ControlShape).background(Panel).padding(horizontal = 10.dp, vertical = 6.dp),
                        color = Accent,
                        // The meter is laid out left to right, but a sentence must keep its own language's direction.
                        style = DashText.Body.copy(textDirection = TextDirection.Content),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        // The corner beside the circle holds the number. Full screen has room there for one readable at a glance.
        Row(Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 2.dp)) {
            Text(formatG(s.totalG), Modifier.alignByBaseline(), color = Primary, fontSize = if (large) 52.sp else 26.sp, lineHeight = if (large) 60.sp else 32.sp, fontWeight = FontWeight.Bold, style = TabularDigits)
            Spacer(Modifier.width(if (large) 6.dp else 3.dp))
            Text(stringResource(R.string.unit_g), Modifier.alignByBaseline(), color = Secondary, fontSize = if (large) 20.sp else 13.sp)
        }
    }
}

private const val FACE_ALPHA = 0.5f
private val ACROSS_GAP = 40.dp
private val UP_DOWN_GAP = 30.dp

/** A short line across each axis at the highest G that way, so the best is seen where the dot reached it. */
private fun DrawScope.peakMarks(peaks: Peaks, sign: Float, range: Double, radius: Float, colors: DashColors) {
    val half = 7.dp.toPx()
    val thick = 3.dp.toPx()
    fun mark(g: Double, towards: Offset) {
        if (g < MIN_PEAK_MARK) return
        val at = center + towards * sign * (radius * (g / range).coerceAtMost(1.0)).toFloat()
        val side = Offset(towards.y, towards.x) * half
        drawLine(if (g >= HIGH_G) colors.alert else colors.secondary, at - side, at + side, thick, StrokeCap.Round)
    }
    mark(peaks.accel, Offset(0f, -1f))
    mark(peaks.brake, Offset(0f, 1f))
    mark(peaks.left, Offset(-1f, 0f))
    mark(peaks.right, Offset(1f, 0f))
}

/** Lower than this is the car's ordinary sway. */
private const val MIN_PEAK_MARK = 0.05

/** The dot's last places, one per reading, oldest first. */
private class Trail {
    private var points = emptyList<Offset>()
    private var last: TelemetrySnapshot? = null

    /** The trail with [reading]'s [point] added, once however often it's drawn; no point clears it. */
    fun after(reading: TelemetrySnapshot, point: Offset?): List<Offset> {
        if (reading !== last) {
            last = reading
            points = if (point == null) emptyList() else points.takeLast(TRAIL_POINTS - 1) + point
        }
        return points
    }
}

/** Round ring values for a zoom: steps of 0.1, 0.25 or 0.5 G, ending at the outer ring. */
private fun ringValues(range: Double): List<Double> {
    val step = when {
        range <= 0.5 -> 0.1
        range <= 1.0 -> 0.25
        else -> 0.5
    }
    val count = Math.round(range / step).toInt()
    return (1..count).map { Math.round(it * step * 100) / 100.0 }
}

/** 0.1, 0.25, 0.5, 1, 1.5: as short as the value allows. */
internal fun formatRange(range: Double): String =
    java.math.BigDecimal.valueOf(range).stripTrailingZeros().toPlainString()

internal fun meterPoint(lateralG: Double, longitudinalG: Double, range: Double): Offset {
    var x = -lateralG / range
    var y = -longitudinalG / range
    val distance = hypot(x, y)
    if (distance > 1.0) {
        x /= distance
        y /= distance
    }
    return Offset(x.toFloat(), y.toFloat())
}

@Composable
private fun BoxScope.MeterLabel(@StringRes text: Int, alignment: Alignment) {
    Text(
        stringResource(text),
        // Just inside the outer ring, where the dot seldom goes.
        Modifier.align(alignment).padding(horizontal = 10.dp, vertical = 8.dp),
        color = Secondary,
        // Read at a glance from the driver's seat.
        style = DashText.Label,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = labelSpacing(0.6.sp),
    )
}
