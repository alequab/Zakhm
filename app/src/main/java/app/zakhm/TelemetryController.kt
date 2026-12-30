package app.zakhm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.zakhm.car.AndroidAutoSpeed
import app.zakhm.core.CarIdentity
import app.zakhm.core.CarProfile
import app.zakhm.core.CarRegistry
import app.zakhm.core.CarTheme
import app.zakhm.core.DebugCapture
import app.zakhm.core.DriveLog
import app.zakhm.core.FixSource
import app.zakhm.core.GpsTrust
import app.zakhm.core.SpeedFix
import app.zakhm.core.SpeedInput
import app.zakhm.core.SpeedRouter
import app.zakhm.core.SpeedSource
import app.zakhm.core.TelemetryEngine
import app.zakhm.core.TelemetrySnapshot
import app.zakhm.core.TripFile
import app.zakhm.core.TripPoint
import app.zakhm.core.TripRecorder
import app.zakhm.core.Vec3
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class TelemetryUiState(
    val snapshot: TelemetrySnapshot = TelemetrySnapshot(),
    val selectedInput: SpeedInput = SpeedInput.PHONE,
    /** Where speed is coming from right now. Differs from [selectedInput] after falling back to GPS. */
    val activeInput: SpeedInput = SpeedInput.PHONE,
    val obdState: ObdState = ObdState.IDLE,
    val obdAddress: String? = null,
    val cars: List<CarProfile> = emptyList(),
    val activeCarId: String? = null,
    /** Briefly set after something worth telling: a car recognized, a drive saved, a recording that failed. */
    val notice: String? = null,
    val noticeIsError: Boolean = false,
    /** A car that identified itself but isn't saved, waiting for the user to decide. */
    val unknownCar: CarIdentity? = null,
    val satellitesUsed: Int? = null,
    val gpsEnabled: Boolean = true,
    val recording: Boolean = false,
    val recordingSeconds: Long = 0,
    val lastRecording: File? = null,
    val recordingError: String? = null,
    /** The drives saved on this phone, newest first. */
    val trips: List<SavedTrip> = emptyList(),
    /** Where the car is now, for the map on this phone. Kept only in memory. */
    val position: LivePosition? = null,
    /** The points of the drive being recorded so far; empty when none is. */
    val road: List<TripPoint> = emptyList(),
    /** The phone isn't in its place yet: speed, G-force and peaks begin with a swipe. */
    val waitingForSwipe: Boolean = false,
)

/** The latest GPS position, with the way the car was going. */
data class LivePosition(val latitude: Double, val longitude: Double, val headingDegrees: Float?, val atNanos: Long)

/**
 * Connects the phone's sensors and any car source to [TelemetryEngine]. Everything
 * except the public entry points runs on one background thread, so the engine
 * needs no locking and the UI thread can't delay a sensor reading.
 */
class TelemetryController(private val context: Context) {
    private val thread = HandlerThread("telemetry").apply { start() }
    private val handler = Handler(thread.looper)

    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val locationManager = context.getSystemService(LocationManager::class.java)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    private val engine = TelemetryEngine()
    private val router = SpeedRouter()
    private val _state = MutableStateFlow(TelemetryUiState())
    val state: StateFlow<TelemetryUiState> = _state

    private var running = false

    /** Until the swipe that says the phone is in its place, nothing it feels is used. */
    private var waiting = true
    private var stoppedAt = 0L

    /** Since when the phone has been in a hand with the car standing still, or 0. */
    private var heldSince = 0L
    private var satellitesUsed: Int? = null
    private var gpsEnabled = true

    private val carStore = CarProfileStore(context)
    private lateinit var cars: CarRegistry
    private var notice: String? = null
    private var noticeIsError = false
    private var noticeUntil = 0L
    private var unknownCar: CarIdentity? = null
    private var unknownCarViaObd = false

    /** Cars the user said "not now" to. The adapter repeats the VIN on every reconnect, so don't ask again this run. */
    private val skippedCars = mutableSetOf<String>()

    private var obdAddress: String? = null
    private var obdConnection: ObdConnection? = null
    private var obdState = ObdState.IDLE
    private var obdSession = 0

    private var recorder: BufferedWriter? = null
    private var recordingFile: File? = null
    private var recordingStart = 0L
    private var lastRecorderFlush = 0L
    private var lastRecording: File? = null
    private var recordingError: String? = null

    /** The drive being saved for the map, alongside the raw recording. */
    private val tripStore = TripStore(File(context.filesDir, "drives"))
    private val tripRecorder = TripRecorder()
    private var tripWriter: BufferedWriter? = null
    private var tripFile: File? = null
    private var road = emptyList<TripPoint>()
    private var position: LivePosition? = null
    private var trips = emptyList<SavedTrip>()

    /** Reads the saved drives. A hundred long ones take seconds, which would hold up every sensor reading. */
    private val tripReader = Executors.newSingleThreadExecutor()

    /** The app was left while recording, which ended the drive; said when it's opened again. */
    private var stoppedByLeaving = false

    private val capture = DebugCapture()
    private var lastGpsSpeed: Float? = null
    private var lastObdKmh: Double? = null
    private var lastTrace = 0L
    private var lastPublish = 0L
    private var worstPublishLag = 0L
    private var loggedSummary = ""
    private var lastPeriodicLog = 0L
    private var accelSamples = 0
    private var gpsFixes = 0

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (waiting) return
            val v = event.values
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    accelSamples++
                    engine.onAccel(event.timestamp / 1e9, Vec3(v[0].toDouble(), v[1].toDouble(), v[2].toDouble()))
                    if (BuildConfig.DEBUG_BUILD) capture.accel(event.timestamp, v[0], v[1], v[2])
                    // Hundreds of readings a second, so only build the text when it's wanted.
                    if (recorder != null) record(DriveLog.accel(event.timestamp, v[0], v[1], v[2]))
                }
                Sensor.TYPE_GYROSCOPE -> {
                    engine.onGyro(event.timestamp / 1e9, Vec3(v[0].toDouble(), v[1].toDouble(), v[2].toDouble()))
                    if (BuildConfig.DEBUG_BUILD) capture.gyro(event.timestamp, v[0], v[1], v[2])
                    if (recorder != null) record(DriveLog.gyro(event.timestamp, v[0], v[1], v[2]))
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            // GPS keeps running behind a car source, ready to take over if it goes quiet.
            gpsFixes++
            // Kept even behind a car source, so GPS and the car's speed can be compared afterwards.
            lastGpsSpeed = if (location.hasSpeed()) location.speed else null
            val speed = if (location.hasSpeed()) location.speed else null
            val speedAccuracy = if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond else null
            val horizontalAccuracy = if (location.hasAccuracy()) location.accuracy else null
            // Always given to the engine: behind a car source it's compared and learned from, not shown.
            engine.onSpeedFix(
                SpeedFix(
                    time = location.elapsedRealtimeNanos / 1e9,
                    speed = speed?.toDouble(),
                    speedAccuracy = speedAccuracy?.toDouble(),
                    horizontalAccuracy = horizontalAccuracy?.toDouble(),
                    source = FixSource.GPS,
                ),
            )
            if (BuildConfig.DEBUG_BUILD) logGpsReading(location)
            val line = DriveLog.gps(location.elapsedRealtimeNanos, speed, speedAccuracy, horizontalAccuracy)
            if (BuildConfig.DEBUG_BUILD && !waiting) capture.fix(line)
            record(line)
            position = LivePosition(
                location.latitude,
                location.longitude,
                // Standing still, GPS makes a direction up; the last real one stays.
                if (location.hasBearing() && (speed ?: 0f) > MIN_HEADING_MPS) location.bearing else position?.headingDegrees,
                location.elapsedRealtimeNanos,
            )
            recordPosition(location)
        }

        override fun onProviderEnabled(provider: String) {
            gpsEnabled = true
        }

        override fun onProviderDisabled(provider: String) {
            gpsEnabled = false
        }

        // Android 8 to 10 require this one even though it is never meaningful now.
        @Deprecated("Required on older Android versions")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val used = (0 until status.satelliteCount).filter { status.usedInFix(it) }
            satellitesUsed = used.size
            satellitesInView = status.satelliteCount
            // Signal strength (dB-Hz) of the satellites in use: weak signals make GPS speed noisier.
            val strengths = used.map { status.getCn0DbHz(it) }.sortedDescending()
            signalMean = strengths.takeIf { it.isNotEmpty() }?.average()
            signalTop4 = strengths.take(4).takeIf { it.isNotEmpty() }?.average()
            constellations = used.map { status.getConstellationType(it) }.distinct().size
            dualBand = used.any { status.hasCarrierFrequencyHz(it) && status.getCarrierFrequencyHz(it) < L5_BELOW_HZ }
        }
    }

    private var satellitesInView: Int? = null
    private var signalMean: Double? = null
    private var signalTop4: Double? = null
    private var constellations: Int? = null
    private var dualBand = false
    private var obdRequests = 0
    private var obdStreamed = 0
    private var obdRoundTripTotal = 0L
    private var obdRoundTripWorst = 0L
    private var obdReplyCountHint: Boolean? = null
    private var obdWheels: DoubleArray? = null

    /**
     * One line per GPS reading, next to the car's speed at the same moment when OBD is
     * connected. Over many drives these show where and when GPS goes wrong.
     */
    private fun logGpsReading(location: Location) {
        val check = engine.lastGpsCheck ?: return
        fun kmh(v: Double?) = v?.let { "%.1f".format(Locale.US, it * 3.6) } ?: "-"
        val error = check.carSpeed?.let { kmh(check.gpsSpeed - it) } ?: "-"
        DebugLog.log(
            "G",
            "gps=${kmh(check.gpsSpeed)} car=${kmh(check.carSpeed)} err=$error est=${kmh(check.estimate)} " +
                "spdAcc=${kmh(check.gpsAccuracy)} hAcc=${location.takeIf { it.hasAccuracy() }?.accuracy?.let { "%.0f".format(Locale.US, it) } ?: "-"} " +
                "lag=${check.gpsLag?.let { "%.2f".format(Locale.US, it) } ?: "-"} " +
                "sat=${satellitesUsed ?: "-"}/${satellitesInView ?: "-"} cn0=${signalMean?.let { "%.0f".format(Locale.US, it) } ?: "-"}" +
                "/${signalTop4?.let { "%.0f".format(Locale.US, it) } ?: "-"} gnss=${constellations ?: "-"} l5=${if (dualBand) 1 else 0} " +
                "still=${engine.lastStillness.name.take(1)} hand=${if (engine.snapshot().phoneInHand) 1 else 0}",
        )
    }

    private val publisher = object : Runnable {
        override fun run() {
            publish()
            if (running) handler.postDelayed(this, PUBLISH_INTERVAL_MS)
        }
    }

    /** Requires precise location permission to have been granted. */
    @SuppressLint("MissingPermission")
    fun start() = handler.post {
        if (running) return@post
        running = true
        val awayMs = SystemClock.elapsedRealtime() - stoppedAt
        if (!waiting && awayMs > MAX_AWAY_MS) waitForSwipe("the app was left for ${awayMs / 60_000} min") else engine.resume()
        DebugLog.log("APP", "started, accelerometer=${sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null} gyroscope=${sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null}")
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(sensorListener, it, SENSOR_PERIOD_US, handler)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
            sensorManager.registerListener(sensorListener, it, SENSOR_PERIOD_US, handler)
        }
        // The GPS provider directly: the fused provider smooths and delays speed.
        gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                locationListener,
                thread.looper,
            )
            locationManager.registerGnssStatusCallback(gnssCallback, handler)
        } catch (_: IllegalArgumentException) {
            // A device with no GPS. A car source can still give speed.
            gpsEnabled = false
        }
        AndroidAutoSpeed.listener = { speed -> handler.post { onAndroidAutoSpeed(speed) } }
        AndroidAutoSpeed.identityListener = { car -> handler.post { onCarIdentified(car, viaObd = false) } }
        AndroidAutoSpeed.identity?.let { onCarIdentified(it, viaObd = false) }
        listenForCarBluetooth()
        startObdIfSelected()
        if (stoppedByLeaving) {
            stoppedByLeaving = false
            showNotice(R.string.notice_recording_left)
        }
        handler.post(publisher)
    }

    fun stop() = handler.post {
        if (!running) return@post
        running = false
        stoppedAt = SystemClock.elapsedRealtime()
        heldSince = 0
        DebugLog.log("APP", "stopped")
        lastPublish = 0
        DebugLog.sendNow()
        sensorManager.unregisterListener(sensorListener)
        locationManager.removeUpdates(locationListener)
        locationManager.unregisterGnssStatusCallback(gnssCallback)
        AndroidAutoSpeed.listener = null
        AndroidAutoSpeed.identityListener = null
        stopListeningForCarBluetooth()
        stopObd()
        handler.removeCallbacks(publisher)
        satellitesUsed = null
        position = null
        stoppedByLeaving = recorder != null
        stopRecordingNow()
        saveCars()
        publish()
    }

    fun shutdown() {
        stop()
        handler.post { tripReader.shutdown() }
        thread.quitSafely()
    }

    /** Chooses the active car's speed source. */
    fun selectInput(input: SpeedInput) = handler.post {
        cars.updateActive { it.copy(input = input) }
        applyActiveSource()
        saveCars()
        publish()
    }

    /** Chooses the paired adapter the active car connects through. */
    fun selectObdDevice(address: String) = handler.post {
        obdDisconnected = false
        cars.updateActive { it.copy(input = SpeedInput.OBD, obdAddress = address) }
        applyActiveSource()
        // Choosing the adapter it was already set to still means "connect", after a disconnect.
        if (running && obdConnection == null) startObdIfSelected()
        saveCars()
        publish()
    }

    /**
     * Lets go of the adapter, or connects again. Lasts until the app is next started,
     * so a forgotten disconnect can't leave the car's speed off for good.
     */
    fun toggleObdConnection() = handler.post {
        if (obdDisconnected) {
            obdDisconnected = false
            DebugLog.log("OBD", "user connected")
            if (running) startObdIfSelected()
        } else {
            obdDisconnected = true
            DebugLog.log("OBD", "user disconnected")
            stopObd()
            obdState = ObdState.DISCONNECTED
        }
        publish()
    }

    private var obdDisconnected = false
    private var loggedCalibrationLosses = 0

    fun selectCar(id: String) = handler.post {
        leaveActiveCar()
        if (cars.select(id)) applyActiveCar()
        DebugLog.log("CAR", "user chose ${cars.active.name}")
        saveCars()
        publish()
    }

    fun addCar(name: String) = handler.post {
        captureActiveCar()
        cars.add(name)
        applyActiveCar()
        saveCars()
        publish()
    }

    fun renameCar(id: String, name: String) = handler.post {
        cars.rename(id, name)
        saveCars()
        publish()
    }

    fun deleteCar(id: String) = handler.post {
        captureActiveCar()
        if (cars.delete(id)) applyActiveCar()
        saveCars()
        publish()
    }

    /** Sliders call this constantly, so only final changes are written to storage. */
    fun setTheme(carId: String?, theme: CarTheme, final: Boolean) = handler.post {
        cars.update(carId ?: cars.active.id) { it.copy(theme = theme) }
        if (final) saveCars()
        publish()
    }

    /** The phone is in its place: speed and G-force begin. */
    fun beginReadings() = handler.post {
        if (!waiting) return@post
        waiting = false
        if (notice == context.getString(R.string.notice_swipe_first)) noticeUntil = 0
        DebugLog.log("SWIPE", "readings begin")
        publish()
    }

    private fun waitForSwipe(why: String) {
        waiting = true
        heldSince = 0
        engine.setAside()
        DebugLog.log("SWIPE", "waiting again: $why")
    }

    /**
     * Notices the phone being taken out of its place, but only while the car surely stands still: on the move
     * the speed must never go away.
     */
    private fun checkPickedUp(s: TelemetrySnapshot) {
        val standing = s.speedSource != SpeedSource.ESTIMATED && s.speedMps.let { it != null && it <= STANDING_MPS }
        val time = SystemClock.elapsedRealtime()
        when {
            !s.phoneInHand || !standing || recorder != null -> heldSince = 0
            heldSince == 0L -> heldSince = time
            time - heldSince >= PICKED_UP_MS -> waitForSwipe("the phone was picked up while the car stood still")
        }
    }

    fun calibrate() = handler.post { engine.requestCalibration() }

    fun resetPeaks() = handler.post { engine.resetPeaks() }

    fun toggleRecording() = handler.post {
        when {
            recorder != null -> stopRecordingNow()
            waiting -> showNotice(R.string.notice_swipe_first)
            else -> startRecordingNow()
        }
        publish()
    }

    fun deleteTrip(trip: SavedTrip) = handler.post {
        trips = trips.filter { it.file != trip.file }
        publish()
        reloadTrips { tripStore.delete(trip.file) }
    }

    /** Lists the saved drives again on their own thread, after [change]. */
    private fun reloadTrips(change: () -> Unit = {}) {
        try {
            tripReader.execute {
                change()
                val found = tripStore.list()
                handler.post {
                    // The one being recorded isn't a saved drive yet, and mustn't be offered for deleting.
                    trips = found.filter { it.file != tripFile }
                    publish()
                }
            }
        } catch (_: RejectedExecutionException) {
            // The app is closing; the drives are listed at its next start.
        }
    }

    /** Says something for a few seconds where the car's name stands. */
    private fun showNotice(text: String, error: Boolean = false) {
        notice = text
        noticeIsError = error
        noticeUntil = SystemClock.elapsedRealtime() + NOTICE_MS
    }

    private fun showNotice(text: Int) = showNotice(context.getString(text))

    private fun recordingFailed(text: Int) {
        recordingError = context.getString(text).also { showNotice(it, error = true) }
    }

    /** What was learned about this phone's GPS. It belongs to the phone, so it is kept apart from the cars. */
    private val gpsTrustStore = context.getSharedPreferences("gps_trust", Context.MODE_PRIVATE)

    private fun loadGpsTrust() {
        if (!gpsTrustStore.contains(KEY_TRUST_SAMPLES)) return
        engine.loadGpsTrust(
            GpsTrust.Saved(
                errorSquares = gpsTrustStore.getFloat(KEY_TRUST_ERRORS, 0f).toDouble(),
                reportedSquares = gpsTrustStore.getFloat(KEY_TRUST_REPORTED, 0f).toDouble(),
                samples = gpsTrustStore.getInt(KEY_TRUST_SAMPLES, 0),
            ),
        )
    }

    private fun saveGpsTrust() {
        val trust = engine.gpsTrust()
        gpsTrustStore.edit()
            .putFloat(KEY_TRUST_ERRORS, trust.errorSquares.toFloat())
            .putFloat(KEY_TRUST_REPORTED, trust.reportedSquares.toFloat())
            .putInt(KEY_TRUST_SAMPLES, trust.samples)
            .apply()
    }

    private fun loadCars() {
        loadGpsTrust()
        val saved = carStore.load()
        cars = if (saved != null) {
            CarRegistry(saved.cars, saved.activeId, ::newCarId)
        } else {
            // Before saved cars existed, the source and adapter were plain settings.
            val old = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val input = SpeedInput.entries.firstOrNull { it.name == old.getString("speed_input", null) }
            val first = CarProfile(
                id = newCarId(),
                name = CarRegistry.DEFAULT_NAME,
                input = input ?: SpeedInput.PHONE,
                obdAddress = old.getString("obd_address", null),
            )
            CarRegistry(listOf(first), first.id, ::newCarId)
        }
        applyActiveCar()
        publish()
    }

    private fun newCarId() = UUID.randomUUID().toString()

    /** Copies what the engine has learned about the active car into its profile. */
    private fun captureActiveCar() {
        cars.updateActive { it.copy(mount = engine.mountCalibration(), peaks = engine.currentPeaks(), learned = engine.learnedCar()) }
    }

    /** The car in use as it was when it took over. */
    private var carBefore: CarProfile? = null

    /**
     * Before another car takes over. With the phone's angle worked out on this drive, the phone
     * hasn't moved, so this was never the car it is in: it gets back what it had, and the
     * angle goes on with the right one.
     */
    private fun leaveActiveCar() {
        val before = carBefore?.takeIf { it.id == cars.active.id && engine.angleFromThisDrive }
        if (before == null) captureActiveCar() else cars.updateActive { it.copy(mount = before.mount, peaks = before.peaks, learned = before.learned) }
    }

    private fun saveCars() {
        captureActiveCar()
        saveGpsTrust()
        carStore.save(cars.cars, cars.active.id)
    }

    private fun applyActiveCar() {
        val car = cars.active
        carBefore = car
        engine.loadCar(car.mount, car.peaks, car.learned)
        applyActiveSource()
    }

    private fun applyActiveSource() {
        val car = cars.active
        if (router.selected == car.input && obdAddress == car.obdAddress) return
        stopObd()
        router.select(car.input)
        obdAddress = car.obdAddress
        if (running) startObdIfSelected()
    }

    private fun onCarIdentified(identity: CarIdentity, viaObd: Boolean) {
        val another = cars.cars.any { it.identityKey == identity.key && it.id != cars.active.id }
        if (another) leaveActiveCar() else captureActiveCar()
        val before = cars.active
        if (cars.selectKnown(identity) != null) {
            DebugLog.log("CAR", "known car ${identity.key}, now using ${cars.active.name}")
            unknownCar = null
            finishIdentifying(before, viaObd, R.string.car_notice_recognized)
            return
        }
        DebugLog.log("CAR", "unknown car ${identity.key}, asking=${identity.key !in skippedCars}")
        if (identity.key !in skippedCars) {
            unknownCar = identity
            unknownCarViaObd = viaObd
        }
        publish()
    }

    /** Saves the car that's waiting to the car in use. */
    fun saveUnknownCarToCurrent() = handler.post {
        val identity = unknownCar ?: return@post
        DebugLog.log("CAR", "user saved ${identity.key} to ${cars.active.name}")
        captureActiveCar()
        val before = cars.active
        unknownCar = null
        cars.saveToActive(identity)
        finishIdentifying(before, unknownCarViaObd, R.string.car_notice_saved)
    }

    /** Saves the car that's waiting as a new car and switches to it. */
    fun saveUnknownCarAsNew() = handler.post {
        val identity = unknownCar ?: return@post
        DebugLog.log("CAR", "user saved ${identity.key} as a new car")
        leaveActiveCar()
        val before = cars.active
        unknownCar = null
        cars.saveAsNew(identity)
        finishIdentifying(before, unknownCarViaObd, R.string.car_notice_new)
    }

    fun skipUnknownCar() = handler.post {
        unknownCar?.let {
            DebugLog.log("CAR", "user skipped ${it.key}")
            skippedCars += it.key
        }
        unknownCar = null
        publish()
    }

    /** Links the car's own Bluetooth (its stereo) to the car in use, so connecting to it brings this car back. */
    fun linkCarBluetooth(address: String, name: String) = handler.post {
        cars.linkBluetooth(address, name)
        saveCars()
        publish()
    }

    fun unlinkCarBluetooth() = handler.post {
        cars.unlinkBluetooth()
        saveCars()
        publish()
    }

    private val carBluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            handler.post { onCarBluetoothConnected(device.address) }
        }
    }

    /**
     * Watches for the phone connecting to a car's Bluetooth, for cars with neither OBD nor
     * Android Auto, and checks the devices it's already connected to as the app starts.
     */
    private fun listenForCarBluetooth() {
        ContextCompat.registerReceiver(
            context,
            carBluetoothReceiver,
            IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED),
            ContextCompat.RECEIVER_EXPORTED,
        )
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        // A car's stereo connects for calls (headset) or music (A2DP), or both.
        for (profile in listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)) {
            try {
                adapter.getProfileProxy(
                    context,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(kind: Int, proxy: BluetoothProfile) {
                            val connected = try {
                                proxy.connectedDevices.map { it.address }
                            } catch (_: SecurityException) {
                                emptyList()
                            }
                            adapter.closeProfileProxy(kind, proxy)
                            handler.post { connected.forEach(::onCarBluetoothConnected) }
                        }

                        override fun onServiceDisconnected(kind: Int) = Unit
                    },
                    profile,
                )
            } catch (_: SecurityException) {
                // Without Bluetooth permission there's nothing to check; linking asks for it.
            }
        }
    }

    private fun stopListeningForCarBluetooth() {
        try {
            context.unregisterReceiver(carBluetoothReceiver)
        } catch (_: IllegalArgumentException) {
            // It wasn't registered.
        }
    }

    /** The phone connected to a Bluetooth device. If a saved car is linked to it, that's the car in use. */
    private fun onCarBluetoothConnected(address: String) {
        if (!running || cars.active.bluetoothAddress.equals(address, ignoreCase = true)) return
        if (cars.cars.none { it.bluetoothAddress.equals(address, ignoreCase = true) }) return
        leaveActiveCar()
        val before = cars.active
        cars.selectByBluetooth(address)
        finishIdentifying(before, viaObd = false, R.string.car_notice_bluetooth)
    }

    private fun finishIdentifying(before: CarProfile, viaObd: Boolean, noticeText: Int) {
        // The car answered over this adapter, so that's how to reach it from now on.
        if (viaObd) cars.updateActive { it.copy(input = SpeedInput.OBD, obdAddress = obdAddress) }
        val car = cars.active
        if (car.id != before.id) applyActiveCar() else applyActiveSource()
        if (car.id != before.id || car.identityKey != before.identityKey) {
            showNotice(context.getString(noticeText, car.name))
        }
        saveCars()
        publish()
    }

    private fun startObdIfSelected() {
        val adapter = bluetoothManager?.adapter ?: return
        if (obdDisconnected) {
            if (router.selected == SpeedInput.OBD) obdState = ObdState.DISCONNECTED
            return
        }
        // This car's own adapter, when it gets its speed from OBD-II.
        val own = obdAddress?.takeIf { router.selected == SpeedInput.OBD }
        // The other saved cars' adapters, tried in turn after this car's own: the adapter in the car
        // the phone is really in answers, and its VIN brings that car back.
        val others = cars.cars.mapNotNull { it.obdAddress }.filterNot { it.equals(own, ignoreCase = true) }.distinct()
        val addresses = listOfNotNull(own) + others
        if (addresses.isEmpty()) return
        // Without an adapter of its own, this car only listens for the others now and then, to recognise them.
        val probing = own == null
        // A stopped connection's last messages can still be on their way, and must not act on the new choice.
        val session = ++obdSession
        fun current(action: () -> Unit) = handler.post { if (session == obdSession) action() }
        linkedObd = null
        obdConnection = ObdConnection(
            context = context,
            adapter = adapter,
            addresses = addresses,
            // A background search shows nothing: this car's speed comes from elsewhere.
            onState = { state -> current { if (!probing) obdState = state } },
            onSpeed = { kmh, nanos, reading -> current { onObdSpeed(kmh, nanos, reading) } },
            onVin = { vin ->
                val name = context.getString(R.string.car_vin_name, vin.takeLast(CarIdentity.VIN_NAME_LENGTH))
                current { onObdVin(CarIdentity.fromVin(vin, name), probing) }
            },
            onLinked = { address -> current { linkedObd = address } },
            retryDelayMs = if (probing) { _ -> OBD_PROBE_RETRY_MS } else ::obdRetryDelayMs,
            onModuleReply = { probe, bytes, nanos -> current { logModuleReply(probe, bytes, nanos) } },
        ).also { it.start() }
    }

    /** The adapter that answered, which may be another saved car's. */
    private var linkedObd: String? = null

    /**
     * A VIN came in. Over this car's own adapter it's the usual check. Over another car's,
     * only a saved car counts: the phone is in that car, so it becomes the car in use.
     */
    private fun onObdVin(identity: CarIdentity, probing: Boolean) {
        if (!probing && linkedObd.equals(obdAddress, ignoreCase = true)) {
            onCarIdentified(identity, viaObd = true)
            return
        }
        val car = cars.cars.firstOrNull { it.identityKey == identity.key }
        if (car == null || car.id == cars.active.id) {
            // Nothing to switch to. A background search has done its job, and stops to spare the battery.
            if (probing) stopObd()
            return
        }
        DebugLog.log("CAR", "another saved car answered over adapter $linkedObd, switching (probing=$probing)")
        leaveActiveCar()
        val before = cars.active
        cars.selectKnown(identity)
        finishIdentifying(before, viaObd = false, R.string.car_notice_recognized)
    }

    private fun stopObd() {
        obdSession++
        obdConnection?.stop()
        obdConnection = null
        obdState = ObdState.IDLE
    }

    /**
     * One line per module reply, next to the car's speed and what the app shows, so the
     * byte that follows the dashboard's speed can be found by comparing with what it showed.
     */
    private fun logModuleReply(probe: String, bytes: ByteArray, nanos: Long) {
        fun kmh(v: Double?) = v?.let { "%.1f".format(Locale.US, it) } ?: "-"
        DebugLog.log(
            "DASH",
            "probe=$probe obd=${kmh(lastObdKmh)} shown=${kmh(engine.snapshot().speedMps?.times(3.6))} " +
                "gps=${kmh(lastGpsSpeed?.toDouble()?.times(3.6))} n=${bytes.size} raw=" +
                bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) },
        )
    }

    private fun onObdSpeed(kmh: Double, nanos: Long, reading: ObdReading) {
        lastObdKmh = kmh
        when (reading.kind) {
            ObdReading.Kind.REQUEST -> {
                obdRequests++
                obdRoundTripTotal += reading.roundTripMs
                obdRoundTripWorst = maxOf(obdRoundTripWorst, reading.roundTripMs)
                obdReplyCountHint = reading.replyCountHint
            }
            ObdReading.Kind.STREAM -> {
                obdStreamed++
                obdWheels = reading.wheels
            }
        }
        // Wheel speeds are far finer than the request's whole km/h.
        val sigma = if (reading.kind == ObdReading.Kind.STREAM) OBD_STREAM_SIGMA else OBD_SPEED_SIGMA
        useCarSpeed(SpeedInput.OBD, (kmh / 3.6).toFloat(), sigma, nanos)
    }

    private fun onAndroidAutoSpeed(metersPerSecond: Float) {
        useCarSpeed(SpeedInput.ANDROID_AUTO, metersPerSecond, ANDROID_AUTO_SPEED_SIGMA, SystemClock.elapsedRealtimeNanos())
    }

    private fun useCarSpeed(source: SpeedInput, metersPerSecond: Float, sigma: Float, nanos: Long) {
        if (!router.onCarFix(source, nanos / 1e9)) return
        engine.onSpeedFix(SpeedFix(nanos / 1e9, metersPerSecond.toDouble(), sigma.toDouble(), null, FixSource.CAR))
        val line = DriveLog.car(nanos, metersPerSecond, sigma)
        if (BuildConfig.DEBUG_BUILD && !waiting) capture.fix(line)
        record(line)
    }

    /** Records what the app is doing whenever it changes, plus a regular reading. Never a position. */
    private fun logState(state: TelemetryUiState) {
        val s = state.snapshot
        val summary = "source=${state.selectedInput} active=${state.activeInput} obd=${state.obdState} " +
            "speedStatus=${s.speedSource} calibration=${s.calibration} stopped=${s.stopped} " +
            "gpsOn=${state.gpsEnabled} car=${cars.active.name} recording=${state.recording}"
        if (summary != loggedSummary) {
            loggedSummary = summary
            DebugLog.log("STATE", summary)
        }
        if (engine.calibrationLosses != loggedCalibrationLosses) {
            loggedCalibrationLosses = engine.calibrationLosses
            DebugLog.log("CAL", "lost: ${engine.lastCalibrationLoss}")
        }
        val now = SystemClock.elapsedRealtime()
        if (!waiting) capture.check(s, now)?.let { DebugLog.logBlock(it) }
        logTrace(state, now)
        if (now - lastPeriodicLog < PERIODIC_LOG_MS) return
        val seconds = (now - lastPeriodicLog) / 1000.0
        DebugLog.log(
            "READ",
            "speed=${s.speedMps} sigma=${s.speedSigmaMps} learning=${s.learningProgress} " +
                "g=${s.totalG} long=${s.longitudinalG} lat=${s.lateralG} peaks=${s.peaks} " +
                "accelRate=${(accelSamples / seconds).toInt()}/s gpsFixes=$gpsFixes satellites=$satellitesUsed " +
                "gpsAccuracy=${s.gpsHorizontalAccuracyM}",
        )
        DebugLog.log(
            "OBDRATE",
            "requests=$obdRequests (%.1f/s) streamed=$obdStreamed (%.1f/s) roundTripAvgMs=%s worstMs=$obdRoundTripWorst replyCountHint=$obdReplyCountHint wheels=%s".format(
                Locale.US,
                obdRequests / seconds,
                obdStreamed / seconds,
                if (obdRequests > 0) (obdRoundTripTotal / obdRequests).toString() else "-",
                obdWheels?.joinToString("/") { "%.1f".format(Locale.US, it) } ?: "-",
            ),
        )
        DebugLog.log("LEARN", engine.learningSummary())
        logPerformance()
        lastPeriodicLog = now
        accelSamples = 0
        gpsFixes = 0
        obdRequests = 0
        obdStreamed = 0
        obdRoundTripTotal = 0
        obdRoundTripWorst = 0
    }

    /** A compact reading every second while moving, for following a whole drive afterwards. */
    private fun logTrace(state: TelemetryUiState, now: Long) {
        val s = state.snapshot
        val moving = (s.speedMps ?: 0.0) > TRACE_MOVING_MPS
        if (now - lastTrace < if (moving) TRACE_MOVING_MS else TRACE_PARKED_MS) return
        lastTrace = now
        DebugLog.log(
            "T",
            String.format(
                Locale.US,
                "v=%s gps=%s acc=%s obd=%s sig=%s g=%s lo=%s la=%s src=%s act=%s cal=%s stop=%d hand=%d feel=%d sat=%s wait=%d",
                // "-" means no speed yet, so it can't be mistaken for a real reading.
                s.speedMps?.let { "%.1f".format(Locale.US, it * 3.6) } ?: "-",
                lastGpsSpeed?.let { "%.1f".format(Locale.US, it * 3.6f) } ?: "-",
                // How sure GPS is of its speed, to tell a wrong GPS from a wrong estimate.
                s.gpsSpeedAccuracyMps?.let { "%.1f".format(Locale.US, it * 3.6) } ?: "-",
                lastObdKmh?.let { "%.1f".format(Locale.US, it) } ?: "-",
                s.speedSigmaMps?.let { "%.2f".format(Locale.US, it) } ?: "-",
                s.totalG?.let { "%.3f".format(Locale.US, it) } ?: "-",
                s.longitudinalG?.let { "%.3f".format(Locale.US, it) } ?: "-",
                s.lateralG?.let { "%.3f".format(Locale.US, it) } ?: "-",
                s.speedSource.name.take(4),
                state.activeInput.name.take(3),
                s.calibration.name.take(1),
                if (s.stopped) 1 else 0,
                if (s.phoneInHand) 1 else 0,
                if (engine.moveFelt) 1 else 0,
                satellitesUsed?.toString() ?: "-",
                if (waiting) 1 else 0,
            ),
        )
    }

    /** Whether the app is keeping up, and how the phone is coping, since a hot phone in a car slows down. */
    private fun logPerformance() {
        val runtime = Runtime.getRuntime()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(PowerManager::class.java).currentThermalStatus
        } else {
            -1
        }
        DebugLog.log(
            "PERF",
            "heapMb=${(runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)} " +
                "worstPublishLagMs=$worstPublishLag " +
                "frames=${DebugLog.frames} slow=${DebugLog.slowFrames} verySlow=${DebugLog.verySlowFrames} " +
                "battery=${battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)} " +
                "batteryTenthsC=${battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)} " +
                "plugged=${battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)} thermal=$thermal",
        )
        worstPublishLag = 0
        DebugLog.frames = 0
        DebugLog.slowFrames = 0
        DebugLog.verySlowFrames = 0
    }

    private fun publish() {
        val startedAt = SystemClock.elapsedRealtime()
        if (running && lastPublish != 0L) {
            worstPublishLag = maxOf(worstPublishLag, startedAt - lastPublish - PUBLISH_INTERVAL_MS)
        }
        lastPublish = startedAt
        if (running && !waiting) checkPickedUp(engine.snapshot())
        if (running && waiting) engine.passTime(SystemClock.elapsedRealtimeNanos() / 1e9)
        // While it's being put in its place the phone counts as held, so the screen turns with it.
        val snapshot = engine.snapshot().let { if (waiting) it.copy(speedMps = null, phoneInHand = true) else it }
        if (tripWriter != null) tripRecorder.onG(snapshot.longitudinalG, snapshot.lateralG)
        val current = TelemetryUiState(
            snapshot = snapshot,
            selectedInput = router.selected,
            activeInput = router.active(SystemClock.elapsedRealtimeNanos() / 1e9),
            obdState = obdState,
            obdAddress = obdAddress,
            cars = cars.cars,
            activeCarId = cars.active.id,
            notice = notice.takeIf { SystemClock.elapsedRealtime() < noticeUntil },
            noticeIsError = noticeIsError,
            unknownCar = unknownCar,
            satellitesUsed = satellitesUsed,
            gpsEnabled = gpsEnabled,
            recording = recorder != null,
            recordingSeconds = if (recorder != null) (SystemClock.elapsedRealtime() - recordingStart) / 1000 else 0,
            lastRecording = lastRecording,
            recordingError = recordingError,
            trips = trips,
            position = position,
            road = road,
            waitingForSwipe = waiting,
        )
        _state.value = current
        if (BuildConfig.DEBUG_BUILD) logState(current)
    }

    private fun startRecordingNow() {
        recordingError = null
        try {
            val dir = context.getExternalFilesDir("recordings") ?: throw IOException()
            removeOldRecordings(dir)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "drive-$stamp.csv.gz")
            val out = GZIPOutputStream(FileOutputStream(file), 64 * 1024, true).bufferedWriter()
            out.write(DriveLog.HEADER)
            out.newLine()
            recorder = out
            recordingFile = file
            recordingStart = SystemClock.elapsedRealtime()
            lastRecorderFlush = recordingStart
            try {
                startTrip(stamp)
            } catch (_: IOException) {
                // The raw recording still runs; only the drive for the map is missing.
                recordingFailed(R.string.recording_error_trip)
            }
        } catch (_: IOException) {
            recordingFailed(R.string.recording_error_start)
        }
    }

    @Throws(IOException::class)
    private fun startTrip(stamp: String) {
        val file = tripStore.newFile(stamp)
        val out = file.bufferedWriter()
        out.write(TripFile.HEADER)
        out.newLine()
        tripWriter = out
        tripFile = file
        road = emptyList()
        tripRecorder.reset()
    }

    /** Adds where the car is now to the drive being saved. */
    private fun recordPosition(location: Location) {
        val out = tripWriter ?: return
        // A position this vague would draw the path through buildings.
        if (location.hasAccuracy() && location.accuracy > MAX_TRIP_POSITION_ERROR_M) return
        // Height above sea level where Android gives it (Android 14 and later); otherwise GPS height, a few metres off but fine for climbs.
        val altitude = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude() -> location.mslAltitudeMeters
            location.hasAltitude() -> location.altitude
            else -> null
        }
        val point = tripRecorder.onPosition(
            location.time, location.latitude, location.longitude, engine.snapshot().speedMps,
            altitudeM = altitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            speedFrom = router.active(SystemClock.elapsedRealtimeNanos() / 1e9),
        )
        try {
            out.write(TripFile.line(point))
            out.newLine()
            // About one a second, so nothing is lost if the app is closed mid-drive.
            out.flush()
            road = road + point
        } catch (_: IOException) {
            recordingFailed(R.string.recording_error_write)
            stopTrip()
        }
    }

    private fun stopTrip() {
        val out = tripWriter ?: return
        tripWriter = null
        val saved = try {
            out.close()
            true
        } catch (_: IOException) {
            recordingFailed(R.string.recording_error_finish)
            false
        }
        // Without at least two places there is no path to show.
        val empty = road.size < 2
        if (empty) tripFile?.delete()
        tripFile = null
        road = emptyList()
        if (saved && recordingError == null) showNotice(if (empty) R.string.notice_drive_empty else R.string.notice_drive_saved)
        reloadTrips()
    }

    /** Raw sensor recordings are large, so only the newest are kept. */
    private fun removeOldRecordings(dir: File) {
        dir.listFiles().orEmpty()
            .sortedByDescending { it.lastModified() }
            .drop(MAX_RECORDINGS - 1)
            .forEach { it.delete() }
    }

    private fun stopRecordingNow() {
        stopTrip()
        val out = recorder ?: return
        recorder = null
        try {
            out.close()
            lastRecording = recordingFile
        } catch (_: IOException) {
            recordingFailed(R.string.recording_error_finish)
        }
        recordingFile = null
    }

    private fun record(line: String) {
        val out = recorder ?: return
        try {
            out.write(line)
            out.newLine()
            // Limits what a crash can lose without flushing on every sample.
            val time = SystemClock.elapsedRealtime()
            if (time - lastRecorderFlush >= RECORDER_FLUSH_INTERVAL_MS) {
                lastRecorderFlush = time
                out.flush()
            }
        } catch (_: IOException) {
            recordingFailed(R.string.recording_error_write)
            stopRecordingNow()
        }
    }

    // Last in the class: the background thread starts at once, and any field set below here would still be null for it.
    init {
        handler.post {
            loadCars()
            reloadTrips()
        }
    }

    private companion object {
        const val PUBLISH_INTERVAL_MS = 50L

        /** 200 readings a second is far more than a car's motion needs, and half the work of the fastest rate. */
        const val SENSOR_PERIOD_US = 5000
        const val MAX_RECORDINGS = 20
        const val RECORDER_FLUSH_INTERVAL_MS = 5000L
        /** A background search for other cars' adapters tries once a minute: it only recognises the car. */
        const val OBD_PROBE_RETRY_MS = 60_000L
        const val MAX_TRIP_POSITION_ERROR_M = 50f
        const val NOTICE_MS = 6000L

        /** Longer away than this, the phone has probably been out of its place. */
        const val MAX_AWAY_MS = 5 * 60_000L

        /**
         * In the logs a press on a standing phone counts as a hand for up to 3.7 s. A hand on it for 5 s, with the car
         * standing all along, came 34 times, and never within 10 s of driving off.
         */
        const val PICKED_UP_MS = 5_000L

        /** GPS says less than this at a stop. */
        const val STANDING_MPS = 0.8

        /** Under walking pace GPS direction is noise. */
        const val MIN_HEADING_MPS = 1.5f
        const val KEY_TRUST_ERRORS = "error_squares"
        const val KEY_TRUST_REPORTED = "reported_squares"
        const val KEY_TRUST_SAMPLES = "samples"
        const val PERIODIC_LOG_MS = 30_000L
        const val TRACE_MOVING_MS = 1_000L
        const val TRACE_PARKED_MS = 10_000L
        const val TRACE_MOVING_MPS = 0.5

        /** OBD reports whole km/h, and wheel speed carries some error of its own. */
        const val OBD_SPEED_SIGMA = 0.3f
        const val OBD_STREAM_SIGMA = 0.15f

        /** L5/E5a satellites send below this; L1 is about 1575 MHz. */
        const val L5_BELOW_HZ = 1.3e9
        const val ANDROID_AUTO_SPEED_SIGMA = 0.2f
    }
}
