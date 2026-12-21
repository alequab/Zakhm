package app.zakhm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.SystemClock
import app.zakhm.core.ObdClient
import app.zakhm.core.ObdTransport
import app.zakhm.core.WheelSpeedMessage
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

enum class ObdState { IDLE, CONNECTING, CONNECTED, CAR_NOT_RESPONDING, FAILED, DISCONNECTED, BLUETOOTH_OFF }

/** Retries come quickly at first, as after a short drop on the road, then slow down while the adapter stays out of reach. */
internal fun obdRetryDelayMs(failures: Int): Long = if (failures <= OBD_QUICK_RETRIES) OBD_QUICK_RETRY_MS else OBD_SLOW_RETRY_MS

internal const val OBD_QUICK_RETRIES = 10
internal const val OBD_QUICK_RETRY_MS = 3_000L

/** With the car off, the adapter stays out of reach; trying less often saves the battery. */
internal const val OBD_SLOW_RETRY_MS = 15_000L

/**
 * Keeps a Bluetooth link to an ELM327 adapter and polls the car's speed,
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
    /** A module's raw reply to one of [SPEED_PROBES], for finding the speed the dashboard shows. */
    private val onModuleReply: (probe: String, bytes: ByteArray, nanos: Long) -> Unit = { _, _, _ -> },
    /** Which adapter answered, before its VIN is read. */
    private val onLinked: (address: String) -> Unit = {},
    /** How long to wait after [failures] failures in a row. */
    private val retryDelayMs: (failures: Int) -> Long = ::obdRetryDelayMs,
) {
    /** Read-only requests that may hold a speed: module, its reply address, request, and name for the log. */
    private data class Probe(val header: String, val replyFrom: String, val request: String) {
        val name get() = "$header:$request"
    }

    /**
     * Off: on the car it was tried on, the engine and gearbox answered "not supported" and the body,
     * ABS and dashboard modules weren't reachable, on 6 connections in a row. The list
     * is kept for trying another car.
     */
    private val probes = if (!PROBE_MODULES) mutableListOf() else mutableListOf(
        // The engine and gearbox are the modules this car's OBD port is known to reach.
        Probe("7E0", "7E8", "2102"),
        Probe("7E0", "7E8", "21A0"),
        Probe("7E0", "7E8", "2101"),
        Probe("7E1", "7E9", "2102"),
        Probe("7E1", "7E9", "21A0"),
        Probe("7E1", "7E9", "2101"),
        Probe("7B3", "7BB", "220100"),
        Probe("7D1", "7D9", "2101"),
        Probe("7D1", "7D9", "220104"),
        Probe("7D1", "7D9", "224000"),
        Probe("7C6", "7CE", "22B002"),
        Probe("7C6", "7CE", "22B001"),
        Probe("7C6", "7CE", "22B003"),
        Probe("7C6", "7CE", "22B004"),
    )
    private val probeRefusals = mutableMapOf<String, Int>()
    private var nextProbe = 0
    private var lastProbeAt = 0L

    /** Asks the next module on the list, about once a second, between speed requests. */
    private fun probeIfDue(client: ObdClient) {
        val now = SystemClock.elapsedRealtime()
        if (probes.isEmpty() || now - lastProbeAt < PROBE_EVERY_MS) return
        lastProbeAt = now
        val probe = probes[nextProbe % probes.size]
        nextProbe++
        val bytes = client.readFromModule(probe.header, probe.replyFrom, probe.request)
        val nanos = SystemClock.elapsedRealtimeNanos()
        if (bytes.isEmpty()) {
            val refusals = (probeRefusals[probe.name] ?: 0) + 1
            probeRefusals[probe.name] = refusals
            if (refusals == 1) DebugLog.log("DASH", "refused ${probe.name}: ${client.lastModuleReply.trim().replace('\r', '|')}")
            if (refusals >= MAX_PROBE_REFUSALS) {
                probes.remove(probe)
                DebugLog.log("DASH", "dropped ${probe.name}: no answer $refusals times")
            }
            return
        }
        probeRefusals[probe.name] = 0
        onModuleReply(probe.name, bytes, nanos)
    }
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
                DebugLog.log("OBD", "Bluetooth is off, waiting for it")
                if (!waitForBluetooth()) return
                DebugLog.log("OBD", "Bluetooth is back on")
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
                DebugLog.log("OBD", "attempt=${attempts[address] ?: 0} using=$type failures=$failures adapter=$address of ${addresses.size}")
                val client = ObdClient(LoggedTransport(open(device, type)))
                DebugLog.log("OBD", "link open, setting up the adapter")
                if (!client.initialize()) throw IOException("Adapter rejected setup")
                worked[address] = type
                failures = 0
                forgetStreamUnless(address)
                onLinked(address)
                val vin = client.readVin()
                DebugLog.log("OBD", if (vin != null) "car shared its VIN: $vin" else "car didn't share a VIN")
                vin?.let(onVin)
                poll(client)
            } catch (e: IOException) {
                // Some failures carry no message; the kind of error still says something.
                DebugLog.log("OBD", "failed: ${e.message ?: e.javaClass.simpleName}")
                failed()
                if (running) onState(ObdState.FAILED)
            } catch (e: SecurityException) {
                DebugLog.log("OBD", "no permission: ${e.message}")
                failed()
                if (running) onState(ObdState.FAILED)
            } catch (e: IllegalArgumentException) {
                DebugLog.log("OBD", "bad adapter address: ${e.message}")
                failed()
                if (running) onState(ObdState.FAILED)
            } catch (_: InterruptedException) {
                return
            } catch (e: RuntimeException) {
                // Android's Bluetooth code can throw almost anything, and this thread must not take the app down.
                DebugLog.log("OBD", "failed: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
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
    private var streamCheckedOnAdapter: String? = null

    private fun forgetStreamUnless(address: String) {
        if (address == streamCheckedOnAdapter) return
        streamCheckedOnAdapter = address
        stream = Stream.UNTRIED
        streamMatches = 0
        streamMismatches = 0
        silentListens = 0
        lastRequested = null
        surveyed = false
    }

    private fun poll(client: ObdClient) {
        reported = null
        while (running) {
            // Once per connection, after the car answers: which of its messages can the port hear?
            if (!surveyed && reported == ObdState.CONNECTED) {
                surveyed = true
                survey(client)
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

    private fun survey(client: ObdClient) {
        val heard = client.survey(SURVEY_MS)
        val total = heard.values.sum()
        DebugLog.log(
            "OBD",
            "survey: heard $total messages, ${heard.size} kinds in ${SURVEY_MS / 1000.0} s: " +
                heard.entries.sortedByDescending { it.value }.take(SURVEY_SHOWN).joinToString(" ") { "%03X=%d".format(it.key, it.value) },
        )
        if (WheelSpeedMessage.CAN_ID !in heard) {
            stream = Stream.UNAVAILABLE
            DebugLog.log("OBD", "stream: wheel speeds not heard here, asking only")
        }
    }

    private var misses = 0
    private var lastAnswer = 0L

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
                    report(ObdState.CAR_NOT_RESPONDING, null)
                    Thread.sleep(RETRY_DELAY_MS)
                }
                continue
            }
            misses = 0
            lastAnswer = SystemClock.elapsedRealtime()
            probeIfDue(client)
            report(ObdState.CONNECTED, kmh)
            last = kmh.toDouble()
            val reading = ObdReading(ObdReading.Kind.REQUEST, (after - before) / 1_000_000, client.usingReplyCount)
            onSpeed(kmh.toDouble(), before + (after - before) / 2, reading)
        } while (running && SystemClock.elapsedRealtime() < until)
        lastRequested = last
        return last
    }

    /**
     * Listens to the car's broadcast wheel speeds for [forMs]. Until they've matched
     * the requested speed a few times, they're only compared and logged.
     */
    private fun listen(client: ObdClient, forMs: Long, useForSpeed: Boolean) {
        val before = lastRequested
        if (!client.startListening(WheelSpeedMessage.CAN_ID)) {
            DebugLog.log("OBD", "stream: adapter can't listen")
            stream = Stream.UNAVAILABLE
            return
        }
        var frames = 0
        var decoded = 0
        var lastSpeed: Double? = null
        var lastWheels: DoubleArray? = null
        var lastSent = 0L
        val started = SystemClock.elapsedRealtime()
        try {
            while (running && SystemClock.elapsedRealtime() - started < forMs) {
                val frame = client.nextFrame(FRAME_TIMEOUT_MS) ?: break
                val nanos = SystemClock.elapsedRealtimeNanos()
                frames++
                val wheels = WheelSpeedMessage.decode(frame.data) ?: continue
                decoded++
                val kmh = WheelSpeedMessage.carSpeedKmh(wheels)
                lastSpeed = kmh
                lastWheels = wheels
                // 50 a second is far more than needed, so pass on every few.
                if (useForSpeed && nanos - lastSent >= STREAM_SPACING_NANOS) {
                    lastSent = nanos
                    report(ObdState.CONNECTED, kmh.toInt())
                    onSpeed(kmh, nanos, ObdReading(ObdReading.Kind.STREAM, 0, false, wheels))
                }
            }
        } catch (_: IOException) {
            DebugLog.log("OBD", "stream: adapter stopped listening after $frames frames")
        }
        client.stopListening()
        val seconds = (SystemClock.elapsedRealtime() - started) / 1000.0
        DebugLog.log(
            "OBD",
            "stream: $frames frames (%.0f/s), $decoded look like wheel speeds, mode=$stream wheels=%s".format(
                Locale.US,
                frames / seconds.coerceAtLeast(0.001),
                lastWheels?.joinToString("/") { "%.1f".format(Locale.US, it) } ?: "-",
            ),
        )
        if (decoded == 0) {
            // Not heard where the adapter is plugged in, or a different layout on this car.
            if (++silentListens >= MAX_SILENT_LISTENS) {
                stream = Stream.UNAVAILABLE
                DebugLog.log("OBD", "stream: not available on this car, asking only")
            }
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
        DebugLog.log("OBD", "stream check: streamed=%.1f requested=%.1f agrees=$agrees".format(Locale.US, streamed, requested))
        if (agrees) {
            streamMismatches = 0
            if (stream == Stream.UNCONFIRMED && ++streamMatches >= MATCHES_NEEDED) {
                stream = Stream.CONFIRMED
                DebugLog.log("OBD", "stream: confirmed, now the speed source")
            }
        } else if (++streamMismatches >= MAX_MISMATCHES) {
            stream = Stream.UNAVAILABLE
            DebugLog.log("OBD", "stream: doesn't match the car's speed, asking only")
        }
    }

    private fun report(state: ObdState, kmh: Int?) {
        if (state != reported) {
            reported = state
            DebugLog.log("OBD", "state=$state speed=$kmh")
            onState(state)
        }
    }

    private fun closeLink() {
        link?.close()
        link = null
    }

    /** Records commands and replies, skipping a reply that only repeats the last one for that command. */
    private class LoggedTransport(private val link: ObdLink) : ObdTransport {
        private var command = ""
        private var lastReplies = mutableMapOf<String, String?>()

        override fun send(command: String) {
            this.command = command
            link.send(command)
        }

        override fun readResponse(): String? {
            val reply = link.readResponse()
            // Module reads are logged in full as DASH lines, with the speeds next to them.
            if (command.startsWith("21") || command.startsWith("22")) return reply
            if (lastReplies[command] != reply || !lastReplies.containsKey(command)) {
                lastReplies[command] = reply
                // The VIN comes back as hex, which the log's cleaning can't spot, so keep it out.
                val shown = if (command == VIN_COMMAND) "${reply?.length ?: 0} characters" else reply?.trim()
                DebugLog.log("OBD", "$command -> $shown")
            }
            return reply
        }

        // A stream sends dozens of lines a second; they're summarised instead of logged one by one.
        override fun readLine(timeoutMs: Long): String? = link.readLine(timeoutMs)
    }

    private companion object {
        const val RETRY_DELAY_MS = 3000L
        const val BLUETOOTH_CHECK_MS = 1_000L
        const val VIN_COMMAND = "0902"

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
        const val PROBE_EVERY_MS = 1_000L
        const val PROBE_MODULES = false
        const val MAX_PROBE_REFUSALS = 3
        const val SURVEY_MS = 2_000L
        const val SURVEY_SHOWN = 40
    }
}

/** How one OBD speed arrived, for the log. */
data class ObdReading(
    val kind: Kind,
    /** Round trip of the request in ms, 0 for the stream. */
    val roundTripMs: Long,
    val replyCountHint: Boolean,
    val wheels: DoubleArray? = null,
) {
    enum class Kind { REQUEST, STREAM }
}
