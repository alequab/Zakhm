package app.zakhm

import android.content.Context
import android.os.Build
import app.zakhm.core.UsageReport
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Keeps [UsageReport]s until the developer's server has them. Nothing is collected, kept or sent before the
 * person turns this on, and turning it off deletes what is waiting.
 */
class UsageReports(
    context: Context,
    private val url: String = BuildConfig.REPORTS_URL,
    private val post: (url: String, body: ByteArray) -> Int = ::postJson,
) {
    private val preferences = context.getSharedPreferences("usage_reports", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "usage-reports.txt")
    private val sender = Executors.newSingleThreadExecutor()

    /** False in a build made without a server, such as one from the public source. */
    val available: Boolean get() = url.startsWith("https://")

    /** A random number, so that reports from one phone can be told from another's. It exists only while this is on. */
    private val id: String? get() = preferences.getString(KEY_ID, null)

    val on: Boolean get() = available && id != null

    @Synchronized
    fun turn(on: Boolean) {
        if (on == (id != null)) return
        if (on) {
            preferences.edit().putString(KEY_ID, UUID.randomUUID().toString().replace("-", "")).apply()
        } else {
            preferences.edit().remove(KEY_ID).apply()
            file.delete()
        }
    }

    @Synchronized
    fun add(values: Map<String, Any>) {
        if (!on) return
        val report = JSONObject(values).put("day", LocalDate.now(ZoneOffset.UTC).toString())
        try {
            file.writeText((waiting() + report.toString()).takeLast(MAX_REPORTS).joinToString("\n"))
        } catch (_: IOException) {
            // A full disk shouldn't get in the way of the app.
        }
    }

    fun sendSoon() {
        if (on) sender.execute(::send)
    }

    /** Blocks on the network. The lock isn't held meanwhile, so a crash can still be written down. */
    internal fun send() {
        val phone = id
        var size = 0
        val reports = synchronized(this) { waiting() }.takeWhile { size += it.length; size <= MAX_BATCH }
        if (!on || phone == null || reports.isEmpty()) return
        val body = JSONObject()
            .put("v", 1)
            .put("id", phone)
            .put("app", BuildConfig.VERSION_NAME)
            .put("code", BuildConfig.VERSION_CODE)
            .put("store", if (BuildConfig.PLAY_BUILD) "play" else "github")
            .put("android", Build.VERSION.SDK_INT)
            .put("phone", "${Build.MANUFACTURER} ${Build.MODEL}".take(MAX_TEXT))
            .put("reports", JSONArray(reports.map { JSONObject(it) }))
        val answer = try {
            post(url, body.toString().toByteArray())
        } catch (_: IOException) {
            return
        } catch (_: RuntimeException) {
            // Android's network code can throw others too; on this bare thread one would end the app.
            return
        }
        // Refused for good is deleted as well, because it would be refused again.
        if (answer != HttpURLConnection.HTTP_OK && answer != HttpURLConnection.HTTP_BAD_REQUEST && answer != HttpURLConnection.HTTP_ENTITY_TOO_LARGE) return
        synchronized(this) {
            val left = waiting().toMutableList().apply { reports.forEach { remove(it) } }
            if (left.isEmpty()) file.delete() else file.writeText(left.joinToString("\n"))
        }
    }

    /** A line cut short as the app ended is left out. */
    private fun waiting(): List<String> = try {
        file.readLines().filter { it.endsWith("}") }
    } catch (_: IOException) {
        emptyList()
    }

    private companion object {
        const val KEY_ID = "id"
        const val MAX_REPORTS = 20

        /** The server refuses more than 32 KB at once. The rest goes the next time. */
        const val MAX_BATCH = 28 * 1024
        const val MAX_TEXT = 64
    }
}

/** One for the whole process, because the screen, and its reports with it, can be made more than once. */
internal object CrashNote {
    @Volatile var write: ((Throwable) -> Unit)? = null

    init {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                write?.invoke(error)
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }
}

internal fun UsageReport.see(nowMs: Long, state: TelemetryUiState) = see(
    nowMs,
    state.snapshot,
    waiting = state.waitingForSwipe,
    source = state.selectedInput,
    recording = state.recording,
    obdConnected = if (state.obdState == ObdState.IDLE) null else state.obdState == ObdState.CONNECTED,
    obdFailed = state.obdState == ObdState.FAILED || state.obdState == ObdState.CAR_NOT_RESPONDING,
)

private const val TIMEOUT_MS = 15_000

private fun postJson(url: String, body: ByteArray): Int {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(body.size)
        connection.setRequestProperty("content-type", "application/json")
        connection.outputStream.use { it.write(body) }
        return connection.responseCode
    } finally {
        connection.disconnect()
    }
}
