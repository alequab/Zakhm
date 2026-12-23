package app.zakhm

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zakhm.core.CarIdentity
import app.zakhm.core.CarRegistry
import app.zakhm.core.CarTheme
import app.zakhm.core.SpeedInput
import app.zakhm.core.UpdateChannel
import java.util.Locale
import kotlin.math.min

/**
 * Settings fill the screen: a list of groups, each showing what it's set to, and a page of
 * its own for each. The back arrow and Android's back gesture step back a page at a time.
 */
@Composable
internal fun SettingsScreen(
    state: TelemetryUiState,
    settings: ScreenSettings,
    actions: ScreenActions,
    onClose: () -> Unit,
    /** A page to start on, for previews and tests. */
    startPage: String? = null,
) {
    // Live readings change 20 times a second, and nothing in here shows them.
    val withoutReadings = state.copy(snapshot = NoReadings, satellitesUsed = null, recordingSeconds = 0)
    val state = remember(withoutReadings) { withoutReadings }
    var page by rememberSaveable { mutableStateOf(startPage) }
    val open = page?.let { name -> SettingsGroup.entries.firstOrNull { it.name == name } }
    // A page opened straight from the dashboard goes back to it, not through the list.
    val back = { if (open != null && page != startPage) page = null else onClose() }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        SettingsTopBar(stringResource(open?.title ?: R.string.settings), back)
        // Shared-axis motion: a page slides in from the reading direction's end and back out
        // towards it. Android's "remove animations" setting turns it into a cut.
        AnimatedContent(
            targetState = open,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val towards = if (targetState != null) {
                    AnimatedContentTransitionScope.SlideDirection.Start
                } else {
                    AnimatedContentTransitionScope.SlideDirection.End
                }
                val move = tween<IntOffset>(PAGE_MOVE_MS, easing = FastOutSlowInEasing)
                (slideIntoContainer(towards, move) { it / PAGE_SLIDE_SHARE } + fadeIn(tween(PAGE_MOVE_MS))) togetherWith
                    (slideOutOfContainer(towards, move) { it / PAGE_SLIDE_SHARE } + fadeOut(tween(PAGE_FADE_OUT_MS)))
            },
            label = "settings page",
        ) { shown ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // On a wide screen the list takes two columns, and a page keeps to a width that reads well.
                val wide = maxWidth >= SETTINGS_TWO_COLUMNS_FROM
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (shown == null) 16.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (shown == null) {
                        SettingsList(state, settings, wide) { page = it.name }
                    } else {
                        Column(Modifier.widthIn(max = SETTINGS_PAGE_MAX_WIDTH), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            SettingsPage(shown, state, settings, actions)
                        }
                    }
                }
            }
        }
    }
}

private const val PAGE_MOVE_MS = 220

/** From this width (landscape on a phone) the list takes two columns. */
private val SETTINGS_TWO_COLUMNS_FROM = 600.dp
private val SETTINGS_PAGE_MAX_WIDTH = 640.dp
private const val PAGE_FADE_OUT_MS = 120

/** A page slides a fifth of the width, enough to show direction without a long sweep. */
private const val PAGE_SLIDE_SHARE = 5

internal enum class SettingsGroup(@StringRes val title: Int, val icon: SettingsIcon) {
    CAR(R.string.section_car, SettingsIcon.CAR),
    SOURCE(R.string.section_source, SettingsIcon.SOURCE),
    DISPLAY(R.string.group_display, SettingsIcon.DISPLAY),
    G_FORCE(R.string.group_g, SettingsIcon.G_FORCE),
    DRIVES(R.string.group_drives, SettingsIcon.DRIVES),
    GUIDE(R.string.group_guide, SettingsIcon.GUIDE),
    TOOLS(R.string.section_tools, SettingsIcon.TOOLS),
}

/** The list, in panels by what they're for: the car, the screen, drives, then help. */
private val SETTINGS_PANELS = listOf(
    listOf(SettingsGroup.CAR, SettingsGroup.SOURCE),
    listOf(SettingsGroup.DISPLAY, SettingsGroup.G_FORCE),
    listOf(SettingsGroup.DRIVES),
    listOf(SettingsGroup.GUIDE, SettingsGroup.TOOLS),
)

private val GUIDE_STEPS = listOf(
    R.string.guide_step_mount,
    R.string.guide_step_source,
    R.string.guide_step_drive,
    R.string.guide_step_focus,
    R.string.guide_step_record,
)

@Composable
private fun SettingsTopBar(title: String, onBack: () -> Unit) {
    val backLabel = stringResource(R.string.back)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = backLabel }) {
            SettingsIconImage(SettingsIcon.BACK, Primary)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            color = Primary,
            fontSize = DashType.Title,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun SettingsList(state: TelemetryUiState, settings: ScreenSettings, wide: Boolean, onOpen: (SettingsGroup) -> Unit) {
    @Composable
    fun panel(groups: List<SettingsGroup>) {
        Column(Modifier.fillMaxWidth().clip(PanelShape).panel()) {
            groups.forEachIndexed { index, group ->
                if (index > 0) {
                    // Starts under the text, so the icons read as one column.
                    Box(Modifier.fillMaxWidth().padding(start = 72.dp).height(1.dp).background(PanelEdge))
                }
                val (summary, dot) = groupSummary(group, state, settings)
                SettingsRow(group, summary, dot) { onOpen(group) }
            }
        }
    }
    if (!wide) {
        SETTINGS_PANELS.forEach { panel(it) }
        return
    }
    // Two columns: the car and the drives on one side, the screen and help on the other.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        listOf(SETTINGS_PANELS.filterIndexed { i, _ -> i % 2 == 0 }, SETTINGS_PANELS.filterIndexed { i, _ -> i % 2 == 1 }).forEach { side ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { side.forEach { panel(it) } }
        }
    }
}

/** One group in the list: its icon, its name, and what it's set to now. */
@Composable
private fun SettingsRow(group: SettingsGroup, summary: String, dot: Color?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(40.dp).background(Accent.copy(alpha = ICON_WELL_ALPHA), CircleShape), contentAlignment = Alignment.Center) {
            SettingsIconImage(group.icon, Accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(group.title), color = Primary, fontSize = DashType.Item, fontWeight = FontWeight.SemiBold)
            if (summary.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (dot != null) {
                        Box(Modifier.size(8.dp).background(dot, CircleShape))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(summary, color = Secondary, fontSize = DashType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        SettingsIconImage(SettingsIcon.FORWARD, Secondary, Modifier.size(20.dp))
    }
}

internal const val ICON_WELL_ALPHA = 0.14f

/**
 * What a group shows in the list. The speed source carries the connection's state with
 * the dashboard's coloured dot, so a problem there is seen before the page is opened.
 */
@Composable
private fun groupSummary(group: SettingsGroup, state: TelemetryUiState, settings: ScreenSettings): Pair<String, Color?> = when (group) {
    SettingsGroup.GUIDE -> stringResource(R.string.group_guide_summary) to null
    SettingsGroup.CAR -> state.cars.firstOrNull { it.id == state.activeCarId }?.let { carName(it) }.orEmpty() to null
    SettingsGroup.SOURCE -> sourceSummary(state)
    SettingsGroup.DISPLAY -> {
        val unit = stringResource(if (settings.useMph) R.string.unit_mph else R.string.unit_kmh)
        "$unit · ${stringResource(settings.rotation.label)}" to null
    }
    SettingsGroup.G_FORCE ->
        listOfNotNull(
            stringResource(settings.gStyle.label),
            if (settings.gStyle.followsView) stringResource(settings.gView.label) else null,
            stringResource(R.string.g_range_choice, formatRange(settings.gRange)),
        ).joinToString(" · ") to null
    SettingsGroup.DRIVES ->
        if (state.recording) stringResource(R.string.drives_recording) to Alert else stringResource(R.string.drives_count, state.trips.size.toString()) to null
    SettingsGroup.TOOLS -> stringResource(R.string.tools_summary) to null
}

@Composable
private fun sourceSummary(state: TelemetryUiState): Pair<String, Color?> = when (state.selectedInput) {
    SpeedInput.PHONE -> stringResource(R.string.source_phone) to null
    SpeedInput.ANDROID_AUTO -> if (state.activeInput == SpeedInput.ANDROID_AUTO) {
        stringResource(R.string.status_auto_live) to Good
    } else {
        stringResource(R.string.status_auto_no_speed) to Accent
    }
    SpeedInput.OBD -> when (state.obdState) {
        ObdState.CONNECTED -> if (state.activeInput == SpeedInput.OBD) {
            stringResource(R.string.status_obd_live) to Good
        } else {
            stringResource(R.string.status_obd_waiting) to Accent
        }
        ObdState.IDLE -> stringResource(R.string.status_obd_choose) to Accent
        ObdState.CONNECTING -> stringResource(R.string.status_obd_connecting) to Accent
        ObdState.CAR_NOT_RESPONDING -> stringResource(R.string.status_obd_no_answer) to Accent
        ObdState.FAILED -> stringResource(R.string.status_obd_failed) to Alert
        ObdState.BLUETOOTH_OFF -> stringResource(R.string.status_obd_bluetooth_off) to Alert
        ObdState.DISCONNECTED -> stringResource(R.string.status_obd_disconnected) to Secondary
    }
}

/**
 * One part of a settings page: a small title, a panel holding its controls, and a short
 * hint under the panel. Every page is made of these, so they all read the same way.
 */
@Composable
private fun SettingsSection(
    @StringRes title: Int? = null,
    hint: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        title?.let {
            Text(
                stringResource(it).uppercase(Locale.US),
                color = Secondary,
                fontSize = DashType.Label,
                letterSpacing = labelSpacing(1.5.sp),
                modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(PanelShape).panel().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        hint?.let { Text(it, color = Secondary, fontSize = DashType.Body, modifier = Modifier.padding(horizontal = 4.dp)) }
    }
}

/** A group's own page. */
@Composable
private fun ColumnScope.SettingsPage(group: SettingsGroup, state: TelemetryUiState, settings: ScreenSettings, actions: ScreenActions) {
    when (group) {
        SettingsGroup.GUIDE -> SettingsSection(hint = stringResource(R.string.guide_note)) {
            GUIDE_STEPS.forEachIndexed { index, step -> GuideStep(index + 1, stringResource(step)) }
        }
        SettingsGroup.CAR -> {
            SettingsSection(R.string.section_cars, carHint(state)) { CarSettings(state, actions) }
            SettingsSection(R.string.section_car_bluetooth, stringResource(R.string.car_bluetooth_hint)) { CarBluetoothSettings(state, settings, actions) }
            SettingsSection(R.string.section_theme, stringResource(R.string.theme_hint)) {
                val carId = state.activeCarId
                key(carId) {
                    ThemeSettings(state.cars.firstOrNull { it.id == carId }?.theme ?: CarTheme.DEFAULT, withHeading = false) { theme, final ->
                        actions.setTheme(carId, theme, final)
                    }
                }
            }
        }
        SettingsGroup.SOURCE -> {
            val sources = listOf(
                SpeedInput.PHONE to stringResource(R.string.source_phone),
                SpeedInput.OBD to stringResource(R.string.source_obd),
                SpeedInput.ANDROID_AUTO to stringResource(R.string.source_auto),
            )
            val sourceHint = when (state.selectedInput) {
                SpeedInput.PHONE -> stringResource(R.string.source_hint_phone)
                SpeedInput.OBD -> null
                SpeedInput.ANDROID_AUTO -> stringResource(R.string.source_hint_auto)
            }
            if (!state.gpsEnabled) {
                SettingsSection {
                    Hint(stringResource(R.string.location_off_hint))
                    CompactButton(stringResource(R.string.location_turn_on), actions.openLocationSettings, Modifier.fillMaxWidth())
                }
            }
            SettingsSection(hint = listOfNotNull(sourceHint, stringResource(R.string.source_hint_general)).joinToString(" ")) {
                ChoiceRow(sources, state.selectedInput, actions.selectInput)
            }
            if (state.selectedInput == SpeedInput.OBD) {
                SettingsSection(R.string.section_adapter, stringResource(R.string.obd_hint)) { ObdSettings(state, settings, actions) }
            }
        }
        SettingsGroup.DISPLAY -> {
            SettingsSection(R.string.section_units) {
                ChoiceRow(
                    listOf(false to stringResource(R.string.unit_kmh), true to stringResource(R.string.unit_mph)),
                    settings.useMph,
                    actions.setUseMph,
                )
            }
            SettingsSection(R.string.section_screen) {
                ChoiceRow(RotationMode.entries.map { it to stringResource(it.label) }, settings.rotation, actions.setRotation)
            }
            settings.language?.let { language ->
                SettingsSection(R.string.section_language) {
                    ChoiceRow(AppLanguage.entries.map { it to stringResource(it.label) }, language, actions.setLanguage)
                }
            }
        }
        SettingsGroup.G_FORCE -> {
            SettingsSection(R.string.section_g_style) {
                ChoiceRow(GStyle.entries.map { it to stringResource(it.label) }, settings.gStyle, actions.setGStyle)
            }
            if (BuildConfig.DEBUG_BUILD && settings.gStyle == GStyle.WINDOW) {
                val context = LocalContext.current
                SettingsSection(hint = "Debug: fixed keeps the lit bars one width; they only move with the push.") {
                    ChoiceRow(listOf(false to "Bars grow", true to "Bars fixed"), DebugOptions.fixedWindowBar) {
                        DebugOptions.setFixedWindowBar(context, it)
                    }
                }
            }
            if (settings.gStyle.followsView) {
                SettingsSection(R.string.section_g_view, stringResource(R.string.g_view_hint)) {
                    ChoiceRow(GView.entries.map { it to stringResource(it.label) }, settings.gView, actions.setGView)
                }
            }
            SettingsSection(R.string.section_g_range, stringResource(R.string.g_range_hint)) {
                ChoiceRow(G_RANGES.map { it to stringResource(R.string.g_range_choice, formatRange(it)) }, settings.gRange, actions.setGRange)
            }
            Box(Modifier.padding(horizontal = 4.dp)) { Hint(stringResource(R.string.focus_hint)) }
        }
        SettingsGroup.DRIVES -> {
            SettingsSection(hint = state.recordingError) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactButton(
                        stringResource(if (state.recording) R.string.tool_stop_recording else R.string.tool_record),
                        actions.toggleRecording,
                        Modifier.weight(1f),
                    )
                    val file = state.lastRecording
                    if (file != null && !state.recording) {
                        CompactButton(stringResource(R.string.tool_share_recording), { actions.shareRecording(file) }, Modifier.weight(1f))
                    }
                }
            }
            SettingsSection(R.string.section_drives, stringResource(R.string.drives_hint)) {
                TripsSection(state.trips, settings.useMph, actions.shareTrip, actions.deleteTrip, actions.openTrip, withHeading = false, preparing = settings.preparingTrip)
            }
        }
        SettingsGroup.TOOLS -> {
            var askReset by remember { mutableStateOf(false) }
            // What the last button did, as neither changes anything on this page.
            var done by remember { mutableStateOf<Int?>(null) }
            if (askReset) ResetPeaksDialog({
                actions.resetPeaks()
                done = R.string.peaks_reset_done
            }) { askReset = false }
            SettingsSection(hint = stringResource(R.string.tools_hint)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactButton(stringResource(R.string.tool_calibrate), {
                        actions.calibrate()
                        done = R.string.calibrate_started
                    }, Modifier.weight(1f).fillMaxHeight())
                    CompactButton(stringResource(R.string.tool_reset_peaks), { askReset = true }, Modifier.weight(1f).fillMaxHeight())
                }
                done?.let { Text(stringResource(it), color = Good, fontSize = DashType.Body, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            }
            SettingsSection(R.string.section_updates, stringResource(R.string.update_channel_hint)) {
                UpdateChannelSettings(settings, actions)
            }
        }
    }
}

@Composable
private fun UpdateChannelSettings(settings: ScreenSettings, actions: ScreenActions) {
    ChoiceRow(
        listOf(UpdateChannel.STABLE to stringResource(R.string.channel_stable), UpdateChannel.DEBUG to stringResource(R.string.channel_debug)),
        settings.updateChannel,
        actions.setUpdateChannel,
    )
    // Isolated left to right, or Arabic text shows "1.6.5-debug" as "debug-1.6.5".
    if (settings.thisBuild.isNotEmpty()) Hint(stringResource(R.string.update_this_build, "\u2066${settings.thisBuild}\u2069"))
    if (!settings.needsDebugKey) return
    var key by rememberSaveable { mutableStateOf("") }
    if (settings.debugKeyRefused) Hint(stringResource(R.string.debug_key_refused))
    OutlinedTextField(
        value = key,
        onValueChange = { key = it.trim() },
        label = { Text(stringResource(R.string.debug_key_label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    CompactButton(stringResource(R.string.save), { if (key.isNotEmpty()) actions.saveDebugKey(key) }, Modifier.fillMaxWidth())
}

/** Links the car's own Bluetooth, or shows the one linked, so the car is recognised without OBD or Android Auto. */
@Composable
private fun CarBluetoothSettings(state: TelemetryUiState, settings: ScreenSettings, actions: ScreenActions) {
    val active = state.cars.firstOrNull { it.id == state.activeCarId } ?: return
    val linked = active.bluetoothAddress
    if (linked != null) {
        Text(stringResource(R.string.car_bluetooth_linked, active.bluetoothName ?: linked), color = Primary, fontSize = DashType.Body)
        CompactButton(stringResource(R.string.car_bluetooth_unlink), actions.unlinkCarBluetooth, Modifier.fillMaxWidth())
        return
    }
    if (settings.needsBluetoothPermission) {
        Hint(stringResource(R.string.obd_needs_permission))
        CompactButton(stringResource(R.string.obd_allow_bluetooth), actions.requestBluetooth, Modifier.fillMaxWidth())
        return
    }
    if (settings.bluetoothOff) {
        Hint(stringResource(R.string.car_bluetooth_off))
        CompactButton(stringResource(R.string.obd_turn_on_bluetooth), actions.enableBluetooth, Modifier.fillMaxWidth())
        return
    }
    if (settings.pairedDevices.isEmpty()) {
        Hint(stringResource(R.string.car_bluetooth_none))
        return
    }
    Hint(stringResource(R.string.car_bluetooth_choose))
    settings.pairedDevices.forEach { device ->
        ChoiceChip(device.name, false, Modifier.fillMaxWidth()) { actions.linkCarBluetooth(device.address, device.name) }
    }
}

/** What the car list needs saying: cars keep their own settings, and how this one is recognised. */
@Composable
private fun carHint(state: TelemetryUiState): String {
    val active = state.cars.firstOrNull { it.id == state.activeCarId }
    val how = stringResource(
        when {
            active == null -> R.string.car_hint_unknown
            CarIdentity.vinOf(active.identityKey) != null -> R.string.car_hint_vin
            active.identityKey != null -> R.string.car_hint_model
            else -> R.string.car_hint_unknown
        },
    )
    return "${stringResource(R.string.car_hint_saved)} $how"
}

@Composable
private fun GuideStep(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(number.toString(), color = Accent, fontSize = DashType.Body, fontWeight = FontWeight.SemiBold, style = TabularDigits)
        Text(text, color = Primary, fontSize = DashType.Body, modifier = Modifier.weight(1f))
    }
}

private enum class CarDialog { ADD, RENAME, DELETE }

@Composable
private fun CarSettings(state: TelemetryUiState, actions: ScreenActions) {
    var dialog by remember { mutableStateOf<CarDialog?>(null) }
    val active = state.cars.firstOrNull { it.id == state.activeCarId } ?: return
    val activeName = carName(active)

    state.cars.forEach { car ->
        ChoiceChip(carName(car), car.id == active.id, Modifier.fillMaxWidth()) { actions.selectCar(car.id) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CompactButton(stringResource(R.string.car_add), { dialog = CarDialog.ADD }, Modifier.weight(1f))
        CompactButton(stringResource(R.string.car_rename), { dialog = CarDialog.RENAME }, Modifier.weight(1f))
        if (state.cars.size > 1) {
            CompactButton(stringResource(R.string.car_delete), { dialog = CarDialog.DELETE }, Modifier.weight(1f))
        }
    }
    CarIdentity.vinOf(active.identityKey)?.let { Hint(stringResource(R.string.car_vin, it)) }

    when (dialog) {
        CarDialog.ADD -> CarNameDialog(stringResource(R.string.car_add_title), "", { dialog = null }, actions.addCar)
        CarDialog.RENAME -> CarNameDialog(stringResource(R.string.car_rename_title), activeName, { dialog = null }) { name ->
            actions.renameCar(active.id, name)
        }
        CarDialog.DELETE -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.car_delete_title, activeName)) },
            text = { Text(stringResource(R.string.car_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    actions.deleteCar(active.id)
                    dialog = null
                }) { Text(stringResource(R.string.car_delete), color = Alert) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
        null -> Unit
    }
}

@Composable
private fun CarNameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(CarRegistry.MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.car_name_label)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    onConfirm(name)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ObdSettings(state: TelemetryUiState, settings: ScreenSettings, actions: ScreenActions) {
    if (settings.needsBluetoothPermission) {
        Hint(stringResource(R.string.obd_needs_permission))
        CompactButton(stringResource(R.string.obd_allow_bluetooth), actions.requestBluetooth, Modifier.fillMaxWidth())
        return
    }
    if (state.obdState == ObdState.BLUETOOTH_OFF) {
        Hint(stringResource(R.string.obd_bluetooth_off))
        CompactButton(stringResource(R.string.obd_turn_on_bluetooth), actions.enableBluetooth, Modifier.fillMaxWidth())
    }
    CompactButton(
        stringResource(if (settings.scanningForAdapters) R.string.obd_scanning else R.string.obd_scan),
        actions.scanForAdapters,
        Modifier.fillMaxWidth(),
    )
    // A Bluetooth LE adapter isn't paired, so it's only listed during a scan. Still show the one in use.
    val saved = state.obdAddress
    val savedIsListed = settings.obdDevices.any { it.address == saved }
    if (settings.obdDevices.isEmpty() && saved == null && !settings.scanningForAdapters) {
        Hint(stringResource(R.string.obd_none_found))
    }
    if (saved != null && !savedIsListed) {
        ChoiceChip(stringResource(R.string.obd_saved_adapter), true, Modifier.fillMaxWidth()) {}
    }
    settings.obdDevices.forEach { device ->
        ChoiceChip(device.name, device.address == state.obdAddress, Modifier.fillMaxWidth()) {
            actions.selectObdDevice(device.address)
        }
    }
    // Lets go of the adapter, as when another app needs it, until asked to connect again.
    if (saved != null) {
        val disconnected = state.obdState == ObdState.DISCONNECTED
        CompactButton(
            stringResource(if (disconnected) R.string.obd_connect else R.string.obd_disconnect),
            actions.toggleObdConnection,
            Modifier.fillMaxWidth(),
        )
    }
}
