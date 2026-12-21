package app.zakhm

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Options only the private debug build has, to try things out before they go public. */
object DebugOptions {
    /** The Window G style's lit bars keep one width and only move with the way of the push. */
    var fixedWindowBar by mutableStateOf(false)

    private const val KEY_FIXED_WINDOW_BAR = "debug_fixed_window_bar"

    fun load(context: Context) {
        fixedWindowBar = prefs(context).getBoolean(KEY_FIXED_WINDOW_BAR, false)
    }

    fun setFixedWindowBar(context: Context, on: Boolean) {
        fixedWindowBar = on
        prefs(context).edit().putBoolean(KEY_FIXED_WINDOW_BAR, on).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}
