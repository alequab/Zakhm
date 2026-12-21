package app.zakhm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.SystemClock
import app.zakhm.core.ObdClient
import app.zakhm.core.WheelSpeedMessage
import java.io.IOException
import kotlin.math.abs

enum class ObdState { IDLE, CONNECTING, CONNECTED, CAR_NOT_RESPONDING, FAILED, DISCONNECTED, BLUETOOTH_OFF }

/** Retries come quickly at first, as after a short drop on the road, then slow down while the adapter stays out of reach. */
internal fun obdRetryDelayMs(failures: Int): Long = if (failures <= OBD_QUICK_RETRIES) OBD_QUICK_RETRY_MS else OBD_SLOW_RETRY_MS

internal const val OBD_QUICK_RETRIES = 10
internal const val OBD_QUICK_RETRY_MS = 3_000L

/** With the car off, the adapter stays out of reach; trying less often saves the battery. */
internal const val OBD_SLOW_RETRY_MS = 15_000L

/**
 * Keeps a Bluetooth link to an ELM327 adapter and reads the car's speed,
 * reconnecting for as long as it runs. Callbacks arrive on its own thread.
 */
class ObdConnection(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    /**
     * The adapters to try, in turn after each failure: the car's own first, then the other saved
     * cars' adapters, so the one in the car the phone is in answers even if a different car is chosen.
     */
    private val addresses: List<String>,
    private val onState: (ObdState) -> Unit,
    /** Speed in km/h, stamped with the middle of the request (or the moment heard) on the elapsedRealtime clock. */
    private val onSpeed: (kmh: Double, nanos: Long, reading: ObdReading) -> Unit,
    private val onVin: (String) -> Unit,
    /** Which adapter answered, before its VIN is read. */
    private val onLinked: (address: String) -> Unit = {},
    /** How long to wait after [failures] failures in a row. */
    private val retryDelayMs: (failures: Int) -> Long = ::obdRetryDelayMs,
) {
    private enum class LinkType { CLASSIC_SECURE, CLASSIC_INSECURE, BLE }

    @Volatile private var running = false
    @Volatile private var link: ObdLink? = null
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread({ run() }, "obd").apply { start() }
    }

    fun stop() {
        running = false
        closeLink()
        thread?.interrupt()
        thread = null
    }

    private fun run() {
        // Cheap adapters often accept only one way of connecting, so keep trying each, per adapter.
        val attempts = HashMap<String, Int>()
        // Failures since the last good connection, which slow the retries down and move on to the next adapter.
        var failures = 0
        // Once a way of connecting has worked, only that one is tried again: with Bluetooth
        // just switched back on, Android may not know the adapter is Bluetooth LE.
        val worked = HashMap<String, LinkType>()
        while (running) {
            if (!adapter.isEnabled) {
                // Nothing can connect, so wait quietly instead of failing every few seconds.
                if (!waitForBluetooth()) return
                attempts.clear()
                failures = 0
                continue
            }
            // After a failure, keep saying so during retries instead of flicking back to "connecting".
            if (failures == 0) onState(ObdState.CONNECTING)
            val address = addresses[failures % addresses.size]
            fun failed() {
                attempts[address] = (attempts[address] ?: 0) + 1
                failures++
            }
            try {
                val device = adapter.getRemoteDevice(address)
                val types = worked[address]?.let { listOf(it) } ?: linkTypesFor(device)
                val type = types[(attempts[address] ?: 0) % types.size]
                val client = ObdClient(open(device, type))
                if (!client.initialize()) throw IOException("Adapter rejected setup")
                worked[address] = type
                failures = 0
                forgetStreamUnless(address)
                onLinked(address)
                client.readVin()?.let(onVin)
                poll(client)
            } catch (_: IOException) {
                failed()
                if (running) onState(ObdState.FAILED)
            } catch (_: SecurityException) {
                failed()
                if (running) onState(ObdState.FAILED)
            } catch (_: IllegalArgumentException) {
                failed()
                if (running) onState(ObdState.FAILED)
            } catch (_: InterruptedException) {
                return
            } catch (_: RuntimeException) {
                // Android's Bluetooth code can throw almost anything, and this thread must not take the app down.
                failed()
                if (running) onState(ObdState.FAILED)
            } finally {
                closeLink()
            }
            if (running && !pause(retryDelayMs(failures))) return
        }
    }

    /**
     * Says Bluetooth is off and waits until it's back on, checking once a second; a check costs
     * nothing and needs no permission. False when stopped meanwhile.
     */
    private fun waitForBluetooth(): Boolean {
        onState(ObdState.BLUETOOTH_OFF)
        while (running && !adapter.isEnabled) {
            if (!pause(BLUETOOTH_CHECK_MS)) return false
        }
        return running
    }

    private fun pause(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (_: InterruptedException) {
        false
    }

    @SuppressLint("MissingPermission")
    private fun linkTypesFor(device: BluetoothDevice) = when (device.type) {
        BluetoothDevice.DEVICE_TYPE_LE -> listOf(LinkType.BLE)
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> listOf(LinkType.CLASSIC_SECURE, LinkType.CLASSIC_INSECURE)
        else -> LinkType.entries.toList()
    }

    private fun open(device: BluetoothDevice, type: LinkType): ObdLink = when (type) {
        LinkType.BLE -> BleObdLink(context, device).also {
            link = it
            it.open()
        }
        LinkType.CLASSIC_SECURE, LinkType.CLASSIC_INSECURE ->
            ClassicObdLink(device, secure = type == LinkType.CLASSIC_SECURE).also {
                link = it
                it.open()
            }
    }

    private var reported: ObdState? = null

    /** How far the car's broadcast wheel speeds have been checked against the standard request. */
    private enum class Stream { UNTRIED, UNCONFIRMED, CONFIRMED, UNAVAILABLE }

    private var stream = Stream.UNTRIED
    private var streamMatches = 0
    private var streamMismatches = 0
    private var silentListens = 0
    private var lastRequested: Double? = null
    private var surveyed = false
    /** The adapter the stream checks above were made on. Another car's adapter starts them again. */
    private var streamAddress: String? = null

    private fun forgetStreamUnless(address: String) {
        if (address == streamAddress) return
        streamAddress = address
        stream = Stream.UNTRIED
        streamMatches = 0
        streamMismatches = 0
        silentListens = 0
        lastRequested = null
        surveyed = false
    }
    private var misses = 0
    private var lastAnswer = 0L

    private fun poll(client: ObdClient) {
        reported = null
        while (running) {
            // Once per connection, after the car answers: can the port hear the car's own messages at all?
            if (!surveyed && reported == ObdState.CONNECTED) {
                surveyed = true
                if (WheelSpeedMessage.CAN_ID !in client.survey(SURVEY_MS)) stream = Stream.UNAVAILABLE
                continue
            }
            when (stream) {
                // Asking keeps the speed coming while the stream is checked, a moment at a time.
                Stream.UNTRIED, Stream.UNCONFIRMED -> {
                    request(client, CHECK_EVERY_MS)
                    if (running) listen(client, PROBE_MS, useForSpeed = false)
                }
                Stream.CONFIRMED -> {
                    listen(client, STREAM_WINDOW_MS, useForSpeed = true)
                    if (running) request(client, 0)
                }
                Stream.UNAVAILABLE -> request(client, Long.MAX_VALUE)
            }
        }
    }

    /** Asks for the speed again and again for [forMs], at least once. Returns the last answer. */
    private fun request(client: ObdClient, forMs: Long): Double? {
        val until = SystemClock.elapsedRealtime() + forMs
        var last: Double? = null
        do {
            val before = SystemClock.elapsedRealtimeNanos()
            val kmh = client.readSpeedKmh()
            val after = SystemClock.elapsedRealtimeNanos()
            if (kmh == null) {
                // Right after connecting, a car can miss several replies in a row while still answering
                // most. Only a car that has gone quiet for a while, as with the ignition off, is waited on.
                val quiet = SystemClock.elapsedRealtime() - lastAnswer > QUIET_BEFORE_PAUSE_MS
                if (++misses >= MISSES_BEFORE_PAUSE && quiet) {
                    report(ObdState.CAR_NOT_RESPONDING)
                    Thread.sleep(RETRY_DELAY_MS)
                }
                continue
            }
            misses = 0
            lastAnswer = SystemClock.elapsedRealtime()
            report(ObdState.CONNECTED)
            last = kmh.toDouble()
            val reading = ObdReading(ObdReading.Kind.REQUEST, (after - before) / 1_000_000, client.usingReplyCount)
            onSpeed(kmh.toDouble(), before + (after - before) / 2, reading)
        } while (running && SystemClock.elapsedRealtime() < until)
        lastRequested = last
        return last
    }

    /**
     * Listens to the car's broadcast wheel speeds for [forMs]. Until they've matched
     * the requested speed a few times, they're only compared, never shown.
     */
    private fun listen(client: ObdClient, forMs: Long, useForSpeed: Boolean) {
        val before = lastRequested
        if (!client.startListening(WheelSpeedMessage.CAN_ID)) {
            stream = Stream.UNAVAILABLE
            return
        }
        var decoded = 0
        var lastSpeed: Double? = null
        var lastSent = 0L
        val started = SystemClock.elapsedRealtime()
        try {
            while (running && SystemClock.elapsedRealtime() - started < forMs) {
                val frame = client.nextFrame(FRAME_TIMEOUT_MS) ?: break
                val nanos = SystemClock.elapsedRealtimeNanos()
                val wheels = WheelSpeedMessage.decode(frame.data) ?: continue
                decoded++
                val kmh = WheelSpeedMessage.carSpeedKmh(wheels)
                lastSpeed = kmh
                // 50 a second is far more than needed, so pass on every few.
                if (useForSpeed && nanos - lastSent >= STREAM_SPACING_NANOS) {
                    lastSent = nanos
                    report(ObdState.CONNECTED)
                    onSpeed(kmh, nanos, ObdReading(ObdReading.Kind.STREAM, 0, false, wheels))
                }
            }
        } catch (_: IOException) {
            // Cheap adapters stop listening when their buffer fills; asking takes over below.
        }
        client.stopListening()
        if (decoded == 0) {
            // Not heard where the adapter is plugged in, or a different layout on this car.
            if (++silentListens >= MAX_SILENT_LISTENS) stream = Stream.UNAVAILABLE
            return
        }
        silentListens = 0
        if (stream == Stream.UNTRIED) stream = Stream.UNCONFIRMED
        val after = request(client, 0)
        checkStream(lastSpeed, before, after)
    }

    /** Compares the stream with the standard speed taken just before and after it. */
    private fun checkStream(streamed: Double?, before: Double?, after: Double?) {
        if (streamed == null || before == null || after == null) return
        val requested = (before + after) / 2
        // Only meaningful while moving at a steady speed, where both should agree closely.
        if (requested < MIN_CHECK_KMH || abs(before - after) > MAX_CHANGE_KMH) return
        val agrees = abs(streamed - requested) <= maxOf(3.0, requested * 0.06)
        if (agrees) {
            streamMismatches = 0
            if (stream == Stream.UNCONFIRMED && ++streamMatches >= MATCHES_NEEDED) stream = Stream.CONFIRMED
        } else if (++streamMismatches >= MAX_MISMATCHES) {
            stream = Stream.UNAVAILABLE
        }
    }

    private fun report(state: ObdState) {
        if (state != reported) {
            reported = state
            onState(state)
        }
    }

    private fun closeLink() {
        link?.close()
        link = null
    }

    private companion object {
        const val RETRY_DELAY_MS = 3000L
        const val BLUETOOTH_CHECK_MS = 1_000L

        /** How long to keep asking between short tries of the stream while it's unconfirmed. */
        const val CHECK_EVERY_MS = 8_000L

        /** Short, so the gap in asked-for speeds stays under the 2 s before GPS takes over. */
        const val PROBE_MS = 1_000L
        const val STREAM_WINDOW_MS = 30_000L
        const val FRAME_TIMEOUT_MS = 1_000L
        const val STREAM_SPACING_NANOS = 50_000_000L
        const val MIN_CHECK_KMH = 15.0
        const val MAX_CHANGE_KMH = 4.0
        const val MATCHES_NEEDED = 3
        const val MAX_MISMATCHES = 2
        const val MAX_SILENT_LISTENS = 3
        const val MISSES_BEFORE_PAUSE = 3

        /** In the first minutes of a real drive, the car missed up to a third of replies while answering the rest. */
        const val QUIET_BEFORE_PAUSE_MS = 5_000L
        const val SURVEY_MS = 2_000L
    }
}

/** How one OBD speed arrived. */
data class ObdReading(
    val kind: Kind,
    /** Round trip of the request in ms, 0 for the stream. */
    val roundTripMs: Long,
    val replyCountHint: Boolean,
    val wheels: DoubleArray? = null,
) {
    enum class Kind { REQUEST, STREAM }
}
