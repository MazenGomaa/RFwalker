package com.rfwalker.app.time

import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton

/** Every reading is stamped with both clocks. Behind an interface so tests can script time. */
interface TimeSource {
    fun elapsedNs(): Long
    fun wallMs(): Long
}

@Singleton
class SystemTimeSource @Inject constructor() : TimeSource {
    override fun elapsedNs(): Long = SystemClock.elapsedRealtimeNanos()
    override fun wallMs(): Long = System.currentTimeMillis()
}
