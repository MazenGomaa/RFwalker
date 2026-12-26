package com.rfwalker.app.demo

import android.os.SystemClock
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.wifi.P2pEvent
import com.rfwalker.app.radio.wifi.P2pGateway
import com.rfwalker.app.radio.wifi.RttGateway
import com.rfwalker.core.model.P2pPeer
import com.rfwalker.core.model.P2pWfd
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.rfwalker.app.radio.wifi.RttOutcome
import com.rfwalker.core.model.RttResult
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Fake RTT for demo mode: each responder sits at a fixed distance with some noise and an occasional failure. */
@Singleton
class DemoRttGateway @Inject constructor() : RttGateway {
    override fun isAvailable() = true
    override fun maxPeers() = 10

    override suspend fun range(bssids: List<String>): RttOutcome {
        delay(150)
        return RttOutcome.Results(bssids.map { b ->
            val base = 2_000 + Math.floorMod(b.hashCode(), 9_000)
            val ok = Random.nextInt(10) != 0
            RttResult(
                bssid = b,
                status = if (ok) RttResult.STATUS_SUCCESS else RttResult.STATUS_FAIL,
                distanceMm = if (ok) base + Random.nextInt(-600, 600) else null,
                distanceStdDevMm = if (ok) Random.nextInt(200, 900) else null,
                rssiDbm = if (ok) Random.nextInt(-75, -45) else null,
                attempted = if (ok) 8 else null,
                successful = if (ok) Random.nextInt(5, 9) else null,
                elapsedNs = SystemClock.elapsedRealtimeNanos(),
                wallClockMs = System.currentTimeMillis(),
                is80211mc = if (ok) true else null,
            )
        })
    }
}

/** Fake Wi-Fi Direct for demo mode: a TV, a printer and a phone show up over a few seconds. */
@Singleton
class DemoP2pGateway @Inject constructor(@AppScope private val scope: CoroutineScope) : P2pGateway {
    override fun isSupported() = true
    override fun isLocationOn() = true

    override fun discover(onPeers: (List<P2pPeer>) -> Unit, onEvent: (P2pEvent) -> Unit): AutoCloseable {
        val tv = P2pPeer(
            "02:00:00:00:10:01", "[TV] Demo Living Room", "7-0050F204-1", null, 3, false, true, false, true, true,
            wfd = P2pWfd(enabled = true, deviceType = 1, sessionAvailable = true, contentProtection = true,
                controlPort = 7236, maxThroughputMbps = 300, deviceInfoRaw = 0x0111, r2Supported = false),
        )
        val printer = P2pPeer("02:00:00:00:10:02", "DIRECT-42-Demo Printer", "3-0050F204-5", null, 3, true, true, true, false, false)
        val phone = P2pPeer("02:00:00:00:10:03", "Demo Phone", "10-0050F204-5", "1-0050F204-9", 3, false, true, true, true, true)
        val job = scope.launch {
            onEvent(P2pEvent.Started)
            delay(1_000); onPeers(listOf(tv))
            delay(2_000); onPeers(listOf(tv, printer))
            delay(3_000); onPeers(listOf(tv, printer, phone))
        }
        return AutoCloseable { job.cancel() }
    }
}
