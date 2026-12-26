package com.rfwalker.app.ui

import androidx.lifecycle.SavedStateHandle
import com.rfwalker.app.settings.TrackPrefs
import com.rfwalker.app.time.TimeSource
import com.rfwalker.core.gnss.GnssBand
import com.rfwalker.core.model.BtReading
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.Constellation
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.GnssReading
import com.rfwalker.core.model.GnssSatReading
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.SimCellReading
import com.rfwalker.core.model.WifiApReading
import com.rfwalker.core.model.WifiLinkLost
import com.rfwalker.core.model.WifiLinkReading
import com.rfwalker.core.model.WifiReading
import com.rfwalker.core.source.RadioSource
import com.rfwalker.core.source.Reading
import com.rfwalker.core.source.ReadingBatch
import com.rfwalker.core.source.SourceId
import com.rfwalker.core.source.SourceOwner
import com.rfwalker.core.source.SourceStatus
import com.rfwalker.core.track.TrackMode
import com.rfwalker.core.track.TrackTarget
import com.rfwalker.core.units.DbHz
import com.rfwalker.core.units.Dbm
import com.rfwalker.core.units.Mhz
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val S = 1_000_000_000L

@OptIn(ExperimentalCoroutinesApi::class)
class TrackViewModelTest {
    private class FakeSource<T : Reading>(override val id: SourceId) : RadioSource<T> {
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Running)
        override val readings = MutableSharedFlow<ReadingBatch<T>>(extraBufferCapacity = 16)
        override fun start(owner: SourceOwner) = Unit
        override fun stop(owner: SourceOwner) = Unit
        fun send(atNs: Long, items: List<T>) { check(readings.tryEmit(ReadingBatch(atNs, 0, items))) }
    }

    private class Fakes : TrackSources {
        override val cellular = FakeSource<SimCellReading>(SourceId.CELLULAR)
        override val wifi = FakeSource<WifiReading>(SourceId.WIFI)
        override val ble = FakeSource<BtReading>(SourceId.BLE)
        override val gnss = FakeSource<GnssReading>(SourceId.GNSS)
        override val demoMode = MutableStateFlow(false)
    }

    private class Clock(var ns: Long = 0) : TimeSource {
        override fun elapsedNs() = ns
        override fun wallMs() = 0L
    }

    private class FakePrefs(mode: TrackMode) : TrackPrefs {
        override val trackMode = MutableStateFlow(mode)
        override suspend fun setTrackMode(mode: TrackMode) { trackMode.value = mode }
    }

    private val src = Fakes()
    private val clock = Clock()

    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun reset() = Dispatchers.resetMain()

    private fun vm(text: String, prefs: TrackPrefs = FakePrefs(TrackMode.SMOOTH)) =
        TrackViewModel(SavedStateHandle(mapOf("target" to text)), src, clock, prefs)

    private val bssid = "aa:bb:cc:dd:ee:ff"
    private fun ap(rssi: Int, tsS: Long) = WifiApReading("Home", bssid, Dbm(rssi), Mhz(2412.0), scanTimestampUs = tsS * 1_000_000)

    @Test fun holdsTheTargetsSource() {
        assertSame(src.wifi, vm(TrackTarget.WifiAp(bssid).text).source)
        assertSame(src.gnss, vm(TrackTarget.GnssSat(1, 3, GnssBand.L1).text).source)
    }

    @Test fun wifiValueAndSmoothing() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        clock.ns = 1 * S; src.wifi.send(1 * S, listOf(ap(-80, 1)))
        clock.ns = 2 * S; src.wifi.send(2 * S, listOf(ap(-70, 2)))
        val ui = v.ui.value
        assertEquals(-70.0, ui.value!!.raw, 0.0)
        assertEquals(2, ui.samples.size)
        assertEquals(-77.0, ui.samples.last().smoothed, 1e-9)
        assertFalse(ui.stale)
        assertTrue(ui.statusLine!!, ui.statusLine!!.contains("scan"))
    }

    private fun link(rssi: Int, ap: String = bssid) = WifiLinkReading("Home", ap, Dbm(rssi), Mhz(2412.0))

    /** The link and the scan arrive in separate batches; a scan must not take over while the link value is fresh. */
    @Test fun scanBatchKeepsTheConnectedLink() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        clock.ns = 10 * S; src.wifi.send(10 * S, listOf(link(-50)))
        clock.ns = 11 * S; src.wifi.send(11 * S, listOf(ap(-60, 9)))
        val ui = v.ui.value
        assertTrue(ui.connected)
        assertEquals("Home · ch 1 · connected", ui.value!!.label)
        assertEquals(-50.0, ui.value!!.raw, 0.0)
        assertEquals(1, ui.samples.size)
        assertTrue(ui.statusLine!!, ui.statusLine!!.startsWith("Connected AP"))
    }

    @Test fun scanTakesOverWhenTheLinkIsStale() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        clock.ns = 10 * S; src.wifi.send(10 * S, listOf(link(-50)))
        clock.ns = 14 * S; src.wifi.send(14 * S, listOf(ap(-60, 14)))
        assertFalse(v.ui.value.connected)
        assertEquals("Home · ch 1", v.ui.value.value!!.label)
    }

    @Test fun scanTakesOverAtOnceWhenTheLinkIsLostOrRoams() {
        for (gone in listOf(WifiLinkLost, link(-40, "00:11:22:33:44:55"))) {
            val v = vm(TrackTarget.WifiAp(bssid).text)
            clock.ns = 10 * S; src.wifi.send(10 * S, listOf(link(-50)))
            clock.ns = 11 * S; src.wifi.send(11 * S, listOf(gone))
            clock.ns = 12 * S; src.wifi.send(12 * S, listOf(ap(-60, 12)))
            assertFalse(v.ui.value.connected)
            assertEquals(-60.0, v.ui.value.value!!.raw, 0.0)
        }
    }

    /** Scans seen while connected still set the scan gap, or the first scan after a long link would never go stale. */
    @Test fun scanGapIsMeasuredWhileConnected() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        for (t in 1L..100L) {
            clock.ns = t * S; src.wifi.send(t * S, listOf(link(-50)))
            if (t % 10 == 0L) src.wifi.send(t * S, listOf(ap(-60, t)))
        }
        clock.ns = 110 * S; src.wifi.send(110 * S, listOf(WifiLinkLost)); src.wifi.send(110 * S, listOf(ap(-70, 110)))
        clock.ns = 131 * S; v.refresh()
        assertTrue(v.ui.value.stale)
    }

    private fun sendTwo() {
        clock.ns = 1 * S; src.wifi.send(1 * S, listOf(ap(-80, 1)))
        clock.ns = 2 * S; src.wifi.send(2 * S, listOf(ap(-70, 2)))
    }

    @Test fun startsFast() {
        assertEquals(TrackMode.FAST, TrackUi(null).mode)
        val v = vm(TrackTarget.WifiAp(bssid).text, FakePrefs(TrackMode.FAST))
        sendTwo()
        assertEquals(TrackMode.FAST, v.ui.value.mode)
        assertEquals(-73.0, v.ui.value.samples.last().smoothed, 1e-9)
    }

    @Test fun storedSmoothIsUsed() {
        val v = vm(TrackTarget.WifiAp(bssid).text, FakePrefs(TrackMode.SMOOTH))
        sendTwo()
        assertEquals(TrackMode.SMOOTH, v.ui.value.mode)
        assertEquals(-77.0, v.ui.value.samples.last().smoothed, 1e-9)
    }

    @Test fun modeChangeKeepsStale() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        sendTwo()
        clock.ns = 60 * S; v.refresh()
        assertTrue(v.ui.value.stale)
        v.setMode(TrackMode.FAST)
        assertTrue(v.ui.value.stale)
        assertEquals(-73.0, v.ui.value.samples.last().smoothed, 1e-9)
    }

    /** DataStore emits after every settings edit; the same mode again must not move a value nobody measured. */
    @Test fun sameModeAgainKeepsTheValue() {
        val emissions = MutableSharedFlow<TrackMode>(replay = 1, extraBufferCapacity = 4)
        check(emissions.tryEmit(TrackMode.SMOOTH))
        val v = vm(TrackTarget.WifiAp(bssid).text, object : TrackPrefs {
            override val trackMode = emissions
            override suspend fun setTrackMode(mode: TrackMode) = emissions.emit(mode)
        })
        clock.ns = 1 * S; src.wifi.send(1 * S, listOf(ap(-40, 1)))
        clock.ns = 100 * S; src.wifi.send(100 * S, listOf(ap(-80, 100)))
        clock.ns = 130 * S; src.wifi.send(130 * S, listOf(ap(-80, 130))) // the first point leaves the 2-minute history
        val before = v.ui.value.samples.last().smoothed
        check(emissions.tryEmit(TrackMode.SMOOTH))
        assertEquals(before, v.ui.value.samples.last().smoothed, 1e-9)
    }

    @Test fun setModeIsStored() {
        val prefs = FakePrefs(TrackMode.FAST)
        val v = vm(TrackTarget.WifiAp(bssid).text, prefs)
        v.setMode(TrackMode.SMOOTH)
        assertEquals(TrackMode.SMOOTH, prefs.trackMode.value)
        assertEquals(TrackMode.SMOOTH, v.ui.value.mode)
    }

    @Test fun staleCellAfterTwentySeconds() {
        val t = TrackTarget.Cell(1, Rat.LTE, 10, 1300, null)
        val v = vm(t.text)
        val obs = CellObservation(CellIdentity(Rat.LTE, null, null, null, null, 10, 1300), CellSignal(rsrpDbm = Dbm(-90)), true, 5 * S, "")
        val r = SimCellReading(1, 0, "op", null, true, null, DisplayOverride.NONE, listOf(obs), emptyList(), null)
        clock.ns = 6 * S; src.cellular.send(6 * S, listOf(r))
        clock.ns = 20 * S; v.refresh()
        assertFalse(v.ui.value.stale)
        clock.ns = 26 * S; v.refresh()
        assertTrue(v.ui.value.stale)
        assertEquals(21L, v.ui.value.notSeenS)
        assertEquals(-90.0, v.ui.value.value!!.raw, 0.0) // last value kept, shown greyed
    }

    @Test fun gnssStaleAfterThreeSeconds() {
        val v = vm(TrackTarget.GnssSat(1, 7, GnssBand.L1).text)
        val sat = GnssSatReading(7, Constellation.GPS, DbHz(35.0), true, 40f, 10f, carrierFreqHz = 1575.42e6)
        clock.ns = 10 * S; src.gnss.send(10 * S, listOf(sat))
        clock.ns = 12 * S; v.refresh()
        assertFalse(v.ui.value.stale)
        clock.ns = 14 * S; v.refresh()
        assertTrue(v.ui.value.stale)
    }

    @Test fun demoToggleClearsHistory() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        clock.ns = 1 * S; src.wifi.send(1 * S, listOf(ap(-80, 1)))
        src.demoMode.value = true
        assertNull(v.ui.value.value)
        assertTrue(v.ui.value.samples.isEmpty())
    }

    @Test fun unknownTargetShowsDash() {
        val v = vm(TrackTarget.WifiAp(bssid).text)
        clock.ns = 1 * S; src.wifi.send(1 * S, listOf(ap(-80, 1).copy(bssid = "00:11:22:33:44:55")))
        assertNull(v.ui.value.value)
        assertTrue(v.ui.value.samples.isEmpty())
        assertFalse(v.ui.value.stale)
        assertNull(v.ui.value.notSeenS)
    }

    @Test fun invalidRouteTextHasNoTarget() {
        val v = vm("nonsense")
        assertNull(v.ui.value.target)
        assertNull(v.source)
    }
}
