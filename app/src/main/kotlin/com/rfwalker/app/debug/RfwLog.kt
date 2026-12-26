package com.rfwalker.app.debug

import android.util.Log
import com.rfwalker.app.BuildConfig

/**
 * Every app log line goes through here. While [enabled] is false the line is dropped, so the
 * Settings "Keep a debug log" switch stops the app writing to logcat. The crash recorder does not
 * use this and keeps working either way.
 */
object RfwLog {
    /** Build-type default until the stored setting arrives (release off, debug on). */
    @Volatile var enabled: Boolean = BuildConfig.DEBUG

    /** Where lines go; tests swap it. */
    internal var sink: (Int, String, Throwable?) -> Unit = { priority, msg, t ->
        when (priority) {
            Log.ERROR -> Log.e(LOG_TAG, msg, t)
            Log.WARN -> Log.w(LOG_TAG, msg, t)
            else -> Log.i(LOG_TAG, msg)
        }
    }

    fun i(msg: String) { if (enabled) sink(Log.INFO, msg, null) }
    fun w(msg: String, t: Throwable? = null) { if (enabled) sink(Log.WARN, msg, t) }
    fun e(msg: String, t: Throwable? = null) { if (enabled) sink(Log.ERROR, msg, t) }
}
