package com.rfwalker.app.radio.gnss

import com.rfwalker.core.model.GnssFixReading
import com.rfwalker.core.model.GnssSatReading

/** What the GNSS engine reports. Called on the gateway's executor; the source moves work to its own coroutine. */
interface GnssListener {
    fun onSatellites(sats: List<GnssSatReading>)
    fun onFix(fix: GnssFixReading)
    fun onEngine(running: Boolean)
    fun onFirstFix(ttffMs: Int)
}

/**
 * The Android location APIs behind an interface with plain types, so [RealGnssSource] can be tested with a fake.
 * The real one is [AndroidGnssGateway].
 */
interface GnssGateway {
    fun missingPermissions(): List<String>
    fun isLocationEnabled(): Boolean

    /** False when the phone has no GPS provider at all. */
    fun hasGps(): Boolean

    /**
     * Registers the satellite status callback and a 1 s GPS location request (the engine only runs while a request
     * is active). Closing the handle removes both at once. Throws SecurityException without permission.
     */
    fun start(listener: GnssListener): AutoCloseable
}
