package com.rfwalker.app.demo

import android.os.SystemClock
import com.rfwalker.app.di.AppScope
import com.rfwalker.app.radio.gnss.GnssExtrasGateway
import com.rfwalker.core.gnss.GnssRawLabels
import com.rfwalker.core.gnss.GnssRawMath
import com.rfwalker.core.gnss.NavMessageLabels
import com.rfwalker.core.model.NavMessageReading
import com.rfwalker.core.model.NmeaSentence
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.GnssAgcReading
import com.rfwalker.core.model.GnssAntenna
import com.rfwalker.core.model.GnssCapabilityRow
import com.rfwalker.core.model.GnssClockReading
import com.rfwalker.core.model.GnssMeasurementEvent
import com.rfwalker.core.model.GnssMeasurementReading
import com.rfwalker.core.model.GnssPhoneInfo
import com.rfwalker.core.model.GnssSignalTypeInfo
import com.rfwalker.core.model.GnssSphericalGrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** Fake raw measurements and phone GNSS info for demo mode (values are made up, labelled demo by the screen). */
@Singleton
class DemoGnssExtrasGateway @Inject constructor(
    @AppScope private val scope: CoroutineScope,
) : GnssExtrasGateway {
    private class Sig(val svid: Int, val c: Constellation, val hz: Double, val rangeM: Double, var prr: Double, var adr: Double)

    private val sigs = (1..14).map { i ->
        val c = when (i % 4) { 0 -> Constellation.GALILEO; 1 -> Constellation.GPS; 2 -> Constellation.GLONASS; else -> Constellation.BEIDOU }
        val hz = when {
            c == Constellation.GLONASS -> (1602.0 + (i % 13 - 7) * 0.5625) * 1e6
            c == Constellation.BEIDOU -> 1561.098e6
            i % 2 == 0 -> 1176.45e6
            else -> 1575.42e6
        }
        Sig(i, c, hz, 20_200_000.0 + i * 310_000.0, Random.nextDouble(-700.0, 700.0), 0.0)
    }

    override fun startMeasurements(fullTracking: Boolean, onEvent: (GnssMeasurementEvent) -> Unit): AutoCloseable {
        val job = scope.launch {
            // Demo GPS time: a fixed week, advancing with the phone's clock.
            val startNs = SystemClock.elapsedRealtimeNanos()
            val fullBias = -(2_390L * GnssRawMath.WEEK_NS + 200_000_000_000_000L)
            while (isActive) {
                val nowNs = SystemClock.elapsedRealtimeNanos()
                val timeNanos = nowNs - startNs
                val clock = GnssClockReading(
                    timeNanos = timeNanos, hardwareClockDiscontinuityCount = 1, timeUncertaintyNs = 0.0,
                    fullBiasNanos = fullBias, biasNs = 0.31, biasUncertaintyNs = 12.0, driftNsPerS = 41.2,
                    driftUncertaintyNsPerS = 2.1, elapsedRealtimeNs = nowNs, elapsedRealtimeUncertaintyNs = 1_200.0,
                )
                val rxGps = timeNanos - fullBias
                val ms = sigs.map { s ->
                    s.prr = (s.prr + Random.nextDouble(-2.0, 2.0)).coerceIn(-800.0, 800.0)
                    s.adr += s.prr
                    val rx = if (s.c == Constellation.GLONASS) (rxGps + 3 * 3_600_000_000_000L - 18_000_000_000L).mod(GnssRawMath.DAY_NS)
                    else if (s.c == Constellation.BEIDOU) (rxGps - 14_000_000_000L).mod(GnssRawMath.WEEK_NS)
                    else rxGps.mod(GnssRawMath.WEEK_NS)
                    val tow = s.svid % 5 != 0
                    val state = if (s.c == Constellation.GLONASS) {
                        GnssRawLabels.STATE_CODE_LOCK or GnssRawLabels.STATE_BIT_SYNC or GnssRawLabels.STATE_GLO_STRING_SYNC or
                            (if (tow) GnssRawLabels.STATE_GLO_TOD_DECODED else 0)
                    } else {
                        GnssRawLabels.STATE_CODE_LOCK or GnssRawLabels.STATE_BIT_SYNC or GnssRawLabels.STATE_SUBFRAME_SYNC or
                            (if (tow) GnssRawLabels.STATE_TOW_DECODED else 0)
                    }
                    GnssMeasurementReading(
                        svid = s.svid, constellationCode = s.c.code, timeOffsetNs = 0.0, state = state,
                        receivedSvTimeNs = rx - (s.rangeM / GnssRawMath.C_MPS * 1e9).toLong(),
                        receivedSvTimeUncertaintyNs = 15, cn0DbHz = 22.0 + s.svid + Random.nextDouble(-1.0, 1.0),
                        pseudorangeRateMps = s.prr, pseudorangeRateUncertaintyMps = 0.05,
                        adrState = if (s.svid % 3 == 0) GnssRawLabels.ADR_STATE_VALID else 0,
                        adrM = if (s.svid % 3 == 0) s.adr else 0.0, adrUncertaintyM = if (s.svid % 3 == 0) 0.002 else 0.0,
                        multipathIndicator = s.svid % 3, carrierFreqHz = s.hz,
                        basebandCn0DbHz = 17.0 + s.svid, codeType = if (s.hz < 1.2e9) "Q" else "C",
                        fullIsbNs = if (s.c != Constellation.GPS) 12.5 * s.svid else null,
                    )
                }
                onEvent(
                    GnssMeasurementEvent(
                        elapsedNs = nowNs, wallMs = System.currentTimeMillis(), clock = clock, measurements = ms,
                        agcs = listOf(
                            GnssAgcReading(1, 1_575_420_000L, 2.8), GnssAgcReading(1, 1_176_450_000L, -1.4),
                            GnssAgcReading(3, 1_602_000_000L, 3.1), GnssAgcReading(5, 1_561_098_000L, 1.9),
                        ),
                        isFullTracking = fullTracking,
                        raw = "DEMO GnssMeasurementsEvent (fake)",
                    ),
                )
                delay(1_000)
            }
        }
        return AutoCloseable { job.cancel() }
    }

    override fun phoneInfo() = GnssPhoneInfo(
        hardwareModel = "Demo GNSS chip 1.0",
        hardwareYear = 2024,
        capabilities = listOf(
            GnssCapabilityRow("Raw measurements", 31, true),
            GnssCapabilityRow("Navigation messages", 31, true),
            GnssCapabilityRow("Antenna info", 31, true),
            GnssCapabilityRow("Accumulated delta range", 34, true, code = 1),
            GnssCapabilityRow("Satellite PVT", 34, false),
            GnssCapabilityRow("Low power mode", 34, true),
        ),
        signalTypes = listOf(
            GnssSignalTypeInfo(1, 1_575_420_000.0, "C"), GnssSignalTypeInfo(1, 1_176_450_000.0, "Q"),
            GnssSignalTypeInfo(6, 1_575_420_000.0, "C"), GnssSignalTypeInfo(3, 1_602_000_000.0, "C"),
        ),
        antennas = listOf(DEMO_ANTENNA),
    )

    override fun startAntennaInfo(onAntennas: (List<GnssAntenna>) -> Unit): AutoCloseable {
        onAntennas(listOf(DEMO_ANTENNA))
        return AutoCloseable { }
    }

    private fun withSum(body: String) = "$" + body + "*" + String.format("%02X", body.fold(0) { a, c -> a xor c.code })

    override fun startNmea(onSentence: (NmeaSentence) -> Unit): AutoCloseable {
        val job = scope.launch {
            var t = 0
            while (isActive) {
                val now = SystemClock.elapsedRealtimeNanos()
                val wall = System.currentTimeMillis()
                val hhmmss = String.format("%06d.00", 120000 + t % 60)
                listOf(
                    withSum("GNGGA,$hhmmss,5128.674,N,00000.090,W,1,14,0.8,47.0,M,45.5,M,,"),
                    withSum("GNGSA,A,3,01,05,09,13,17,,,,,,,,1.4,0.8,1.1,1"),
                    withSum("GNGSA,A,3,66,70,74,,,,,,,,,,1.4,0.8,1.1,2"),
                    withSum("GPGSV,2,1,05,01,09,047,23,05,25,235,27,09,41,063,31,13,57,251,35,1"),
                    withSum("GNRMC,$hhmmss,A,5128.674,N,00000.090,W,0.4,,051126,,,A,V"),
                    withSum("PQVERNO,DEMO,1.0"),
                ).forEach { onSentence(NmeaSentence(now, wall, wall, it)) }
                t++
                delay(1_000)
            }
        }
        return AutoCloseable { job.cancel() }
    }

    override fun startNavMessages(onMessage: (NavMessageReading) -> Unit): AutoCloseable {
        val job = scope.launch {
            var tow = 40_000
            var sub = 1
            while (isActive) {
                val words = IntArray(10)
                words[0] = 0x8B shl 22
                words[1] = (tow shl 13) or (sub shl 8)
                val data = ByteArray(40) { i -> (words[i / 4] ushr (24 - 8 * (i % 4))).toByte() }
                val now = SystemClock.elapsedRealtimeNanos()
                onMessage(NavMessageReading(now, System.currentTimeMillis(), NavMessageLabels.TYPE_GPS_L1CA, 5, 1 + (tow / 5) % 25, sub, NavMessageLabels.STATUS_PARITY_PASSED, data))
                onMessage(NavMessageReading(now, System.currentTimeMillis(), NavMessageLabels.TYPE_GAL_I, 9, tow % 24, sub, NavMessageLabels.STATUS_PARITY_REBUILT, ByteArray(16) { (it * 17).toByte() }))
                tow++; sub = sub % 5 + 1
                delay(6_000)
            }
        }
        return AutoCloseable { job.cancel() }
    }

    private companion object {
        val DEMO_ANTENNA = GnssAntenna(
            carrierFreqMhz = 1575.42, pcoXMm = 1.2, pcoXUncMm = 0.1, pcoYMm = -3.4, pcoYUncMm = 0.1, pcoZMm = 0.0,
            pcoZUncMm = 0.2, phaseCenterVariation = null,
            signalGain = GnssSphericalGrid(30.0, 30.0, List(12) { List(7) { 0.0 } }, List(12) { List(7) { 0.5 } }),
        )
    }
}
