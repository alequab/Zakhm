package app.zakhm

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import app.zakhm.core.DebugText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * A log of what the app does, for finding problems, in the private build for one
 * phone. It saves to the phone and uploads to the update server, catching up later
 * if there's no signal. Never pass it a location: [DebugText] removes VINs and
 * Bluetooth addresses, but nothing else.
 */
object DebugLog {
    data class State(
        val enabled: Boolean = false,
        val deviceId: String = "",
        val lastSentAt: Long? = null,
        val lastSendFailed: Boolean = false,
    )

    private const val PREFERENCES = "debug_log"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_SENT_BYTES = "sent_bytes"
    private const val UPLOAD_INTERVAL_MS = 2 * 60 * 1000L
    private const val MAX_UPLOAD_BYTES = 200 * 1024
    private const val MAX_FILE_BYTES = 20L * 1024 * 1024
    private const val MAX_CHUNKS_PER_UPLOAD = 5
    private const val TIMEOUT_MS = 20_000

    private val thread = HandlerThread("debuglog").apply { start() }
    private val handler = Handler(thread.looper)
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var preferences: SharedPreferences? = null
    private var file: File? = null
    @Volatile private var enabled = false

    /** Counted by the screen, and read by the regular performance line. */
    @Volatile var frames = 0
    @Volatile var slowFrames = 0
    @Volatile var verySlowFrames = 0

    private val uploader = object : Runnable {
        override fun run() {
            mirror()
            uploadAll()
            if (enabled) handler.postDelayed(this, UPLOAD_INTERVAL_MS)
        }
    }

    /** Safe to call from anywhere the app can start. */
    @Synchronized
    fun init(context: Context) {
        if (!BuildConfig.DEBUG_BUILD || preferences != null) return
        val app = context.applicationContext
        val saved = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        preferences = saved
        file = File(app.filesDir, "debug.log")
        // A copy where adb can read it (Android/data/app.zakhm/files), for days the server can't be reached.
        mirrorFile = app.getExternalFilesDir(null)?.let { File(it, "debug.log") }
        var id = saved.getString(KEY_DEVICE_ID, null)
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "").take(12)
            saved.edit().putString(KEY_DEVICE_ID, id).apply()
        }
        enabled = saved.getBoolean(KEY_ENABLED, true)
        _state.value = State(enabled = enabled, deviceId = id)

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { crashed, error ->
            if (enabled) writeNow("CRASH", "${crashed.name}: ${error.stackTraceToString()}")
            previous?.uncaughtException(crashed, error)
        }
        if (enabled) {
            logStart()
            handler.post(uploader)
        }
    }

    fun log(tag: String, message: String) {
        if (!enabled) return
        val line = line(tag, message)
        handler.post { append(line) }
    }

    fun setEnabled(on: Boolean) = handler.post {
        if (!BuildConfig.DEBUG_BUILD || on == enabled) return@post
        enabled = on
        preferences?.edit()?.putBoolean(KEY_ENABLED, on)?.putLong(KEY_SENT_BYTES, 0)?.apply()
        // Nothing is kept once it's off.
        file?.delete()
        _state.value = _state.value.copy(enabled = on, lastSentAt = null, lastSendFailed = false)
        handler.removeCallbacks(uploader)
        if (on) {
            logStart()
            handler.post(uploader)
        }
    }

    fun sendNow() = handler.post { if (BuildConfig.DEBUG_BUILD) { mirror(); uploadAll() } }

    /** A raw capture is much bigger than a normal line, and already holds its own line breaks. */
    fun logBlock(block: String) {
        if (!enabled) return
        val header = line("RAW", "capture of ${block.length} characters")
        handler.post {
            append(header)
            append(block)
        }
    }

    private var mirrorFile: File? = null

    /** Copies the log for adb. A failed copy only means waiting for the next one. */
    private fun mirror() {
        val from = file ?: return
        val to = mirrorFile ?: return
        try {
            if (from.exists()) from.copyTo(to, overwrite = true)
        } catch (_: java.io.IOException) {
        }
    }

    /** One upload is limited in size, so a long drive with no signal takes a few. */
    private fun uploadAll() {
        repeat(MAX_CHUNKS_PER_UPLOAD) {
            if (!upload()) return
        }
    }

    private fun logStart() {
        log("APP", "version=${BuildConfig.VERSION_NAME} android=${Build.VERSION.RELEASE} phone=${Build.MODEL}")
    }

    private fun line(tag: String, message: String): String {
        val stamp = synchronized(time) { time.format(Date()) }
        return DebugText.clean("$stamp $tag $message\n")
    }

    private fun append(text: String) {
        val target = file ?: return
        try {
            target.appendText(text)
        } catch (_: IOException) {
            // A full disk shouldn't get in the way of the app.
        }
    }

    /** For a crash: the process is about to die, so this can't wait for the log's own thread. */
    private fun writeNow(tag: String, message: String) = append(line(tag, message))

    /** Sends the next part. False when there's nothing more to send, or it can't be sent now. */
    private fun upload(): Boolean {
        if (!enabled) return false
        val target = file ?: return false
        val saved = preferences ?: return false
        val server = BuildConfig.UPDATE_URL.trim().trimEnd('/')
        if (!server.startsWith("https://") || BuildConfig.DEBUG_KEY.isEmpty() || !target.exists()) return false

        val sent = saved.getLong(KEY_SENT_BYTES, 0)
        val length = target.length()
        if (length <= sent) return false
        val chunk = ByteArray(minOf(length - sent, MAX_UPLOAD_BYTES.toLong()).toInt())
        try {
            RandomAccessFile(target, "r").use {
                it.seek(sent)
                it.readFully(chunk)
            }
            post("$server/debug/${_state.value.deviceId}", chunk)
        } catch (_: IOException) {
            _state.value = _state.value.copy(lastSendFailed = true)
            return false
        }
        val total = sent + chunk.size
        if (total >= length && length > MAX_FILE_BYTES) {
            target.delete()
            saved.edit().putLong(KEY_SENT_BYTES, 0).apply()
        } else {
            saved.edit().putLong(KEY_SENT_BYTES, total).apply()
        }
        _state.value = _state.value.copy(lastSentAt = System.currentTimeMillis(), lastSendFailed = false)
        return true
    }

    private fun post(url: String, body: ByteArray) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("content-type", "text/plain; charset=utf-8")
            connection.setRequestProperty("x-debug-key", BuildConfig.DEBUG_KEY)
            connection.outputStream.use { it.write(body) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Server answered ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }
}
