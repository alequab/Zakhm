package app.zakhm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.LocaleManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager

import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import android.view.FrameMetrics
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope

import app.zakhm.core.MapLinks
import app.zakhm.core.SpeedInput
import app.zakhm.core.TripExport
import app.zakhm.core.UpdateChannel
import app.zakhm.core.UsageReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

class TelemetryViewModel(application: Application) : AndroidViewModel(application) {
    val controller = TelemetryController(application.also { DebugLog.init(it) })

    private val _update = MutableStateFlow<UpdateState>(UpdateState.None)
    val update: StateFlow<UpdateState> = _update

    private val _debugKeyRefused = MutableStateFlow(false)
    val debugKeyRefused: StateFlow<Boolean> = _debugKeyRefused

    fun chooseChannel(channel: UpdateChannel, key: String? = null) {
        Updater.choose(getApplication(), channel, key)
        _debugKeyRefused.value = false
        val current = _update.value
        if (current is UpdateState.Downloading || current is UpdateState.Installing) return
        _update.value = UpdateState.None
        checkForUpdate()
    }

    private val reports = UsageReports(application)
    private var usage: UsageReport? = null

    private val _sendReports = MutableStateFlow(if (reports.available) reports.on else null)
    val sendReports: StateFlow<Boolean?> = _sendReports

    fun setSendReports(on: Boolean) {
        reports.turn(on)
        _sendReports.value = on
        usage = if (on) usage ?: UsageReport(SystemClock.elapsedRealtime()) else null
    }

    fun opened() {
        if (usage == null && reports.on) usage = UsageReport(SystemClock.elapsedRealtime())
    }

    fun left() {
        val report = usage ?: return
        usage = null
        reports.add(report.values(SystemClock.elapsedRealtime()))
        reports.sendSoon()
    }

    init {
        checkForUpdate()
        reports.sendSoon()
        CrashNote.write = { error ->
            usage?.let { reports.add(it.values(SystemClock.elapsedRealtime()) + ("crash" to UsageReport.crash(error))) }
        }
        viewModelScope.launch {
            controller.state.collect { usage?.see(SystemClock.elapsedRealtime(), it) }
        }
        // The user can say no on Android's screen, which mustn't leave the banner stuck on "installing".
        viewModelScope.launch {
            InstallEvents.ended.collect { cancelled ->
                val current = _update.value
                if (current is UpdateState.Installing) {
                    val found = current.update ?: return@collect
                    _update.value = if (cancelled) UpdateState.Available(found) else UpdateState.Failed(found)
                }
            }
        }
    }

    /** Looks for a new release, unless one is already being handled. */
    fun checkForUpdate() {
        if (_update.value != UpdateState.None) return
        viewModelScope.launch(Dispatchers.IO) {
            DebugLog.log("UPDATE", "checking")
            val found = try {
                Updater.check(getApplication())
            } catch (_: Updater.KeyRefused) {
                DebugLog.log("UPDATE", "check refused: debug key")
                _debugKeyRefused.value = true
                null
            } catch (e: IOException) {
                DebugLog.log("UPDATE", "check failed: ${e.message}")
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                // Android's network code can throw others too, and an update check must not end the app.
                null
            }
            DebugLog.log("UPDATE", "found=${found?.versionName}")
            if (found != null && _update.value == UpdateState.None) _update.value = UpdateState.Available(found)
        }
    }

    fun startUpdate() {
        if (BuildConfig.PLAY_BUILD) return
        val current = _update.value
        if (current is UpdateState.Downloading || current is UpdateState.Installing) return
        val found = current.update ?: return
        val context = getApplication<Application>()
        if (!Updater.canInstall(context)) {
            _update.value = UpdateState.NeedsPermission(found)
            Updater.openInstallPermission(context)
            return
        }
        _update.value = UpdateState.Downloading(found, 0)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val apk = Updater.download(context, found) { percent ->
                    _update.value = UpdateState.Downloading(found, percent)
                }
                DebugLog.log("UPDATE", "downloaded ${apk.length()} bytes, installing")
                _update.value = UpdateState.Installing(found)
                Updater.install(context, apk)
            } catch (e: IOException) {
                DebugLog.log("UPDATE", "failed: ${e.message}")
                _update.value = UpdateState.Failed(found)
            } catch (_: RuntimeException) {
                // Android's installer can refuse a session this way.
                _update.value = UpdateState.Failed(found)
            }
        }
    }

    fun dismissUpdate() {
        _update.value = UpdateState.None
    }

    override fun onCleared() = controller.shutdown()
}

class MainActivity : ComponentActivity() {
    private val viewModel: TelemetryViewModel by viewModels()

    private var hasPermission by mutableStateOf(false)
    private var useMph by mutableStateOf(false)
    private var rotation by mutableStateOf(RotationMode.AUTO)

    /** True from the moment the phone is picked up until it has been left alone a while. */
    private var heldInHand = false
    private var pairedDevices by mutableStateOf(emptyList<ObdDevice>())
    private var bluetoothOff by mutableStateOf(false)
    private var scannedDevices by mutableStateOf(emptyList<ObdDevice>())
    private var scanning by mutableStateOf(false)
    private var needsBluetoothPermission by mutableStateOf(false)
    private var chosenLanguage by mutableStateOf<AppLanguage?>(null)
    private var gView by mutableStateOf(GView.CAR)
    private var gRange by mutableStateOf(DEFAULT_G_RANGE)
    private var gStyle by mutableStateOf(GStyle.CIRCLE)
    private var driveMode by mutableStateOf(false)
    private var updateChannel by mutableStateOf(UpdateChannel.STABLE)
    private var hasDebugKey by mutableStateOf(false)

    /** The drive whose map file is being made. A long one takes seconds, and one at a time is enough. */
    private var preparingTrip by mutableStateOf<File?>(null)

    /** File names of the drives Google Earth was given. */
    private var openedInEarth by mutableStateOf(emptySet<String>())

    /** Why the last export didn't work. */
    private var exportNotice by mutableStateOf<Int?>(null)

    private val preferences by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val mainHandler = Handler(Looper.getMainLooper())

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasPermission = checkPermission()
            if (hasPermission) viewModel.controller.start()
        }

    private val bluetoothRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshObdDevices() }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.device.name ?: result.scanRecord?.deviceName ?: return
            val address = result.device.address
            if (scannedDevices.none { it.address == address }) {
                scannedDevices = scannedDevices + ObdDevice(name, address)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (BuildConfig.DEBUG_BUILD) window.addOnFrameMetricsAvailableListener(
            { _, metrics, _ ->
                val ms = metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000
                DebugLog.frames++
                if (ms > 32) DebugLog.slowFrames++
                if (ms > 100) DebugLog.verySlowFrames++
            },
            mainHandler,
        )

        useMph = preferences.getBoolean(KEY_MPH, false)
        rotation = RotationMode.entries.firstOrNull { it.name == preferences.getString(KEY_ROTATION, null) }
            ?: RotationMode.AUTO
        applyRotation()
        gView = GView.entries.firstOrNull { it.name == preferences.getString(KEY_G_VIEW, null) } ?: GView.CAR
        gRange = preferences.getFloat(KEY_G_RANGE, DEFAULT_G_RANGE.toFloat()).toDouble().takeIf { it in G_RANGES } ?: DEFAULT_G_RANGE
        gStyle = GStyle.entries.firstOrNull { it.name == preferences.getString(KEY_G_STYLE, null) } ?: GStyle.CIRCLE
        if (BuildConfig.DEBUG_BUILD) DebugOptions.load(this)
        driveMode = preferences.getBoolean(KEY_DRIVE_MODE, false)
        updateChannel = Updater.channel(this)
        hasDebugKey = Updater.hasDebugKey(this)
        openedInEarth = preferences.getStringSet(KEY_OPENED_TRIPS, null).orEmpty()

        // Reading this asks a system service, so it can't be done on every frame.
        chosenLanguage = currentLanguage()

        hasPermission = checkPermission()
        if (!hasPermission) requestPermission() else askForNotificationsOnce()
        Updater.schedule(this)

        val controller = viewModel.controller
        val actions = screenActions()
        setContent {
            val state by controller.state.collectAsStateWithLifecycle()
            val update by viewModel.update.collectAsStateWithLifecycle()
            val debugKeyRefused by viewModel.debugKeyRefused.collectAsStateWithLifecycle()
            val sendReports by viewModel.sendReports.collectAsStateWithLifecycle()
            // Portrait while the phone is handled; the mount's way round again once it's left alone.
            val inHand = state.snapshot.phoneInHand
            LaunchedEffect(inHand) {
                if (!inHand) delay(HAND_RELEASE_MS)
                if (heldInHand != inHand) {
                    heldInHand = inHand
                    applyRotation()
                }
            }
            // The dashboard redraws many times a second, and none of this changes with it.
            val settings = remember(useMph, rotation, pairedDevices, scannedDevices, scanning, needsBluetoothPermission, chosenLanguage, gView, gRange, gStyle, bluetoothOff, driveMode, updateChannel, hasDebugKey, debugKeyRefused, sendReports, preparingTrip, openedInEarth, exportNotice) {
                ScreenSettings(
                    useMph = useMph,
                    rotation = rotation,
                    obdDevices = (pairedDevices + scannedDevices).distinctBy { it.address },
                    scanningForAdapters = scanning,
                    needsBluetoothPermission = needsBluetoothPermission,
                    language = chosenLanguage,
                    gView = gView,
                    gRange = gRange,
                    gStyle = gStyle,
                    pairedDevices = pairedDevices,
                    bluetoothOff = bluetoothOff,
                    driveMode = driveMode,
                    updateChannel = updateChannel,
                    needsDebugKey = updateChannel == UpdateChannel.DEBUG && (!hasDebugKey || debugKeyRefused),
                    debugKeyRefused = debugKeyRefused,
                    sendReports = sendReports,
                    preparingTrip = preparingTrip,
                    openedInEarth = openedInEarth,
                    exportNotice = exportNotice,
                    thisBuild = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                )
            }
            TelemetryScreen(state, update, hasPermission, settings, actions)
        }
    }

    private fun screenActions(): ScreenActions {
        val controller = viewModel.controller
        return ScreenActions(
            requestPermission = ::requestPermission,
            beginReadings = { controller.beginReadings() },
            calibrate = { controller.calibrate() },
            resetPeaks = { controller.resetPeaks() },
            setUseMph = ::setUnits,
            setRotation = ::setRotationMode,
            setDriveMode = ::setDriveModeChoice,
            setLanguage = ::setLanguage,
            setTheme = { carId, theme, final -> controller.setTheme(carId, theme, final) },
            selectInput = ::selectInput,
            selectObdDevice = { controller.selectObdDevice(it) },
            requestBluetooth = ::requestBluetooth,
            enableBluetooth = ::enableBluetooth,
            openLocationSettings = ::openLocationSettings,
            scanForAdapters = ::scanForAdapters,
            toggleObdConnection = { controller.toggleObdConnection() },
            selectCar = { controller.selectCar(it) },
            addCar = { controller.addCar(it) },
            renameCar = { id, name -> controller.renameCar(id, name) },
            deleteCar = { controller.deleteCar(it) },
            saveUnknownCarToCurrent = { controller.saveUnknownCarToCurrent() },
            saveUnknownCarAsNew = { controller.saveUnknownCarAsNew() },
            skipUnknownCar = { controller.skipUnknownCar() },
            toggleRecording = { controller.toggleRecording() },
            shareRecording = ::shareRecording,
            startUpdate = viewModel::startUpdate,
            dismissUpdate = viewModel::dismissUpdate,
            setGView = ::setGViewMode,
            setGRange = ::setGRangeChoice,
            setGStyle = ::setGStyleChoice,
            linkCarBluetooth = { address, name -> controller.linkCarBluetooth(address, name) },
            unlinkCarBluetooth = { controller.unlinkCarBluetooth() },
            shareTrip = ::shareTrip,
            openInEarth = ::openInEarth,
            openEarthApp = ::openEarthApp,
            openInGoogleMaps = ::openInGoogleMaps,
            openInMapApp = ::openInMapApp,
            forgetExportNotice = { exportNotice = null },
            deleteTrip = { controller.deleteTrip(it) },
            setUpdateChannel = { channel ->
                updateChannel = channel
                viewModel.chooseChannel(channel)
            },
            saveDebugKey = { key ->
                updateChannel = UpdateChannel.DEBUG
                hasDebugKey = key.isNotBlank()
                viewModel.chooseChannel(UpdateChannel.DEBUG, key)
            },
            setSendReports = viewModel::setSendReports,
            openPrivacyPolicy = ::openPrivacyPolicy,
        )
    }

    /** Tapping the update notification while the app is already open arrives here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(Updater.EXTRA_SHOW_UPDATE, false)) viewModel.checkForUpdate()
    }

    override fun onResume() {
        super.onResume()
        // Back from Android's "turn on Bluetooth" dialog or its settings, the paired list may have changed.
        refreshObdDevices()
    }

    override fun onStart() {
        super.onStart()
        viewModel.opened()
        hasPermission = checkPermission()
        if (hasPermission) viewModel.controller.start()
    }

    override fun onStop() {
        super.onStop()
        stopScan()
        if (!isChangingConfigurations) {
            viewModel.controller.stop()
            viewModel.left()
        }
    }

    private fun checkPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestPermission() {
        // After being refused twice, Android silently ignores the request, so the button must go to settings instead.
        val alreadyAsked = preferences.getBoolean(KEY_ASKED_LOCATION, false)
        if (alreadyAsked && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                return
            } catch (_: ActivityNotFoundException) {
                // Fall through and ask anyway.
            }
        }
        preferences.edit().putBoolean(KEY_ASKED_LOCATION, true).apply()
        val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!BuildConfig.PLAY_BUILD && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permissions += Manifest.permission.POST_NOTIFICATIONS
        permissionRequest.launch(permissions.toTypedArray())
    }

    /** For people who allowed location before update notifications existed. Asks only once. */
    private fun askForNotificationsOnce() {
        if (BuildConfig.PLAY_BUILD || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (preferences.getBoolean(KEY_ASKED_NOTIFICATIONS, false)) return
        preferences.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
        permissionRequest.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    private fun openLocationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun openPrivacyPolicy() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.privacy_url))))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.privacy_no_browser, Toast.LENGTH_LONG).show()
        }
    }

    private fun hasBluetoothPermission() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            BLUETOOTH_PERMISSIONS.all {
                ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
            }

    private fun requestBluetooth() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) bluetoothRequest.launch(BLUETOOTH_PERMISSIONS)
    }

    /** Asks Android to switch Bluetooth on; the person confirms in Android's own dialog. */
    @SuppressLint("MissingPermission")
    private fun enableBluetooth() {
        if (!hasBluetoothPermission()) return requestBluetooth()
        try {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: SecurityException) {
            requestBluetooth()
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshObdDevices() {
        val allowed = hasBluetoothPermission()
        needsBluetoothPermission = !allowed
        if (!allowed) {
            pairedDevices = emptyList()
            return
        }
        // Android lists no paired devices while Bluetooth is off, so the screen says why.
        bluetoothOff = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == false
        val bonded = getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
        pairedDevices = bonded.map { ObdDevice(it.name ?: it.address, it.address) }.sortedBy { it.name }
    }

    @SuppressLint("MissingPermission")
    private fun scanForAdapters() {
        if (scanning) return
        if (!hasBluetoothPermission()) return requestBluetooth()
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) {
            try {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: ActivityNotFoundException) {
                // Nothing on this phone can turn it on from here.
            }
            return
        }
        val scanner = adapter.bluetoothLeScanner ?: return
        scannedDevices = emptyList()
        try {
            scanner.startScan(scanCallback)
        } catch (_: IllegalStateException) {
            return // Bluetooth was turned off in that moment.
        }
        scanning = true
        mainHandler.postDelayed(::stopScan, SCAN_DURATION_MS)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        mainHandler.removeCallbacksAndMessages(null)
        try {
            getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: IllegalStateException) {
            // Bluetooth is off, which ended the scan already.
        }
    }

    private fun selectInput(input: SpeedInput) {
        viewModel.controller.selectInput(input)
        if (input == SpeedInput.OBD) {
            if (hasBluetoothPermission()) refreshObdDevices() else requestBluetooth()
        }
    }

    private fun setUnits(mph: Boolean) {
        useMph = mph
        preferences.edit().putBoolean(KEY_MPH, mph).apply()
    }

    private fun setGViewMode(view: GView) {
        gView = view
        preferences.edit().putString(KEY_G_VIEW, view.name).apply()
    }

    private fun setGRangeChoice(range: Double) {
        gRange = range
        preferences.edit().putFloat(KEY_G_RANGE, range.toFloat()).apply()
    }

    private fun setGStyleChoice(style: GStyle) {
        gStyle = style
        preferences.edit().putString(KEY_G_STYLE, style.name).apply()
    }

    private fun setDriveModeChoice(on: Boolean) {
        driveMode = on
        preferences.edit().putBoolean(KEY_DRIVE_MODE, on).apply()
    }

    private fun setRotationMode(mode: RotationMode) {
        rotation = mode
        preferences.edit().putString(KEY_ROTATION, mode.name).apply()
        applyRotation()
    }

    private fun applyRotation() {
        // The sensor variants still allow either way up, to suit how the phone is mounted.
        requestedOrientation = screenOrientation(rotation, heldInHand)
        DebugLog.log("ROTATE", "mode=$rotation held=$heldInHand orientation=$requestedOrientation")
    }

    /** Null below Android 13, which has no per-app language; the app then follows the phone. */
    private fun currentLanguage(): AppLanguage? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val tags = getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
        return AppLanguage.entries.firstOrNull { it.tag.isNotEmpty() && tags.startsWith(it.tag) } ?: AppLanguage.PHONE
    }

    private fun setLanguage(choice: AppLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        chosenLanguage = choice
        getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(choice.tag)
    }

    private fun shareRecording(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/gzip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        startActivity(Intent.createChooser(send, getString(R.string.share_title)))
    }

    /** Makes the drive's map file off the screen's thread, then hands it to [use]. */
    private fun withExport(trip: SavedTrip, format: TripFormat, fresh: Boolean = false, use: (Uri) -> Unit) =
        prepare(trip, { exportTrip(trip, format, fresh) }, use)

    /** Works something out from a drive off the screen's thread, one drive at a time. */
    private fun <T> prepare(trip: SavedTrip, make: () -> T, use: (T) -> Unit) {
        if (preparingTrip != null) return
        preparingTrip = trip.file
        exportNotice = null
        lifecycleScope.launch {
            try {
                use(withContext(Dispatchers.IO) { make() })
            } catch (_: IOException) {
                exportNotice = R.string.drive_export_error
            } finally {
                preparingTrip = null
            }
        }
    }

    /**
     * Opens the drive in Google Earth. Earth keeps each file it opens and won't show the same
     * one again, so the screen offers its saved list, or a [fresh] copy, for a drive sent before.
     */
    private fun openInEarth(trip: SavedTrip, fresh: Boolean) = withExport(trip, TripFormat.KMZ, fresh) { uri ->
        try {
            startActivity(viewFile(uri, TripFormat.KMZ))
            openedInEarth = openedInEarth + trip.file.name
            preferences.edit().putStringSet(KEY_OPENED_TRIPS, openedInEarth).apply()
        } catch (_: ActivityNotFoundException) {
            exportNotice = R.string.drive_no_map_app
        }
    }

    private fun viewFile(uri: Uri, format: TripFormat) = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, format.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** Opens the app that takes drive files at its own start, where it lists the files it saved. */
    private fun openEarthApp() {
        val probe = viewFile(Uri.parse("content://$packageName.files/drive.kmz"), TripFormat.KMZ)
        val app = packageManager.queryIntentActivities(probe, 0).firstOrNull()?.activityInfo?.packageName
        val launch = app?.let { packageManager.getLaunchIntentForPackage(it) }
        if (launch != null) startActivity(launch) else exportNotice = R.string.drive_no_map_app
    }

    /** Google Maps opens no files, so it gets the drive as a link to a route along the same road. */
    private fun openInGoogleMaps(trip: SavedTrip) = prepare(trip, { MapLinks.googleMaps(TripStore.read(trip.file)) }) { link ->
        if (link == null) {
            exportNotice = R.string.map_unreadable
            return@prepare
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
        } catch (_: ActivityNotFoundException) {
            exportNotice = R.string.export_no_maps
        }
    }

    /** Lets the person pick among the apps on the phone that open a GPX track. */
    private fun openInMapApp(trip: SavedTrip) = withExport(trip, TripFormat.GPX) { uri ->
        val open = viewFile(uri, TripFormat.GPX)
        // Android's chooser opens even with nothing in it, so look first.
        if (packageManager.queryIntentActivities(open, 0).isEmpty()) exportNotice = R.string.export_no_gpx else startActivity(Intent.createChooser(open, getString(R.string.export_other)))
    }

    /** Offers the drive's map file to other apps, to send or save it. */
    private fun shareTrip(trip: SavedTrip, format: TripFormat) = withExport(trip, format) { uri ->
        val send = Intent(Intent.ACTION_SEND)
            .setType(format.mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Without this the share sheet itself may not read the file, and shows no name for it.
        send.clipData = ClipData.newRawUri(null, uri)
        startActivity(Intent.createChooser(send, getString(R.string.share_trip_title)))
    }

    /**
     * Writes the drive as a map file that other apps may read. Google Earth keeps every
     * file it is given and won't show one it has seen before, so a file to open gets a
     * name of its own each time ([fresh]).
     */
    @Throws(IOException::class)
    private fun exportTrip(trip: SavedTrip, format: TripFormat, fresh: Boolean = false): Uri {
        val points = TripStore.read(trip.file)
        val text = tripText(this, trip.summary, useMph)
        val dir = File(cacheDir, "export")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
        // Only the newest is kept: each holds a whole drive's path.
        dir.listFiles()?.forEach { it.delete() }
        val opened = if (fresh) SimpleDateFormat("-HHmmss", Locale.US).format(Date()) else ""
        val file = File(dir, trip.file.nameWithoutExtension + opened + format.extension)
        when (format) {
            TripFormat.KMZ -> file.outputStream().use { out ->
                TripExport.kmz(points, text, TripPictures.all(TripExport.legend(points, text), text.rightToLeft), out)
            }
            TripFormat.GPX -> file.writeText(TripExport.gpx(points, text))
        }
        return FileProvider.getUriForFile(this, "$packageName.files", file)
    }

    private companion object {
        const val KEY_MPH = "use_mph"
        const val KEY_ROTATION = "rotation"
        const val KEY_G_VIEW = "g_view"
        const val KEY_G_RANGE = "g_range"
        const val KEY_G_STYLE = "g_style"
        const val KEY_DRIVE_MODE = "drive_mode"
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
        const val KEY_ASKED_LOCATION = "asked_location"
        const val KEY_OPENED_TRIPS = "opened_trips"
        const val SCAN_DURATION_MS = 10_000L
        val BLUETOOTH_PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    }
}
