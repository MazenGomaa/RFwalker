package com.rfwalker.app.recording

import com.rfwalker.core.source.SourceId
import com.rfwalker.core.survey.SessionKind
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingNotificationTest {
    private fun active(filtered: Int?, lowPower: Boolean = false) = RecordingState.Active(
        sessionId = 1, kind = SessionKind.LOG, name = "x", lowPower = lowPower, startWallMs = 0, lengthS = null,
        remainingS = null, paused = false, markers = emptyList(), live = RecorderLive(), sources = setOf(SourceId.BLE),
        bleFilteredTo = filtered,
    )

    @Test fun filteredScanIsNamed() {
        assertEquals("Bluetooth: starred only (2)", RecordingNotification.liveText(active(2)))
        assertEquals("low-power · Bluetooth: starred only (1)", RecordingNotification.liveText(active(1, lowPower = true)))
    }

    @Test fun unfilteredSaysNothingExtra() {
        assertEquals("Waiting for the first values…", RecordingNotification.liveText(active(null)))
    }
}
