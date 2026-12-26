package com.rfwalker.app.recording

import android.content.Context
import android.os.PowerManager
import com.rfwalker.core.survey.PowerSaveNote

/** F20b-1: reads Power saving and its location mode (public API 28) and gives the note, or null. */
object PowerSaveState {
    fun note(context: Context, gnssSelected: Boolean): PowerSaveNote.Note? {
        val pm = context.getSystemService(PowerManager::class.java) ?: return null
        return runCatching { PowerSaveNote.of(pm.isPowerSaveMode, pm.locationPowerSaveMode, gnssSelected) }.getOrNull()
    }
}
