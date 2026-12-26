package com.rfwalker.app.radio.wifi

import android.content.Context
import com.rfwalker.app.debug.RfwLog
import com.rfwalker.app.di.AppScope
import com.rfwalker.core.wifi.OuiTable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The bundled IEEE vendor list (`assets/oui.txt.gzip`), loaded once in the background. Empty until loaded.
 * Not `.gz`: the Android build unpacks such assets and drops the ending, so the file was never found (F24-8).
 */
@Singleton
class OuiRepository @Inject constructor(
    @ApplicationContext context: Context,
    @AppScope scope: CoroutineScope,
) {
    private val _table = MutableStateFlow(OuiTable.EMPTY)
    val table: StateFlow<OuiTable> = _table.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val text = GZIPInputStream(context.assets.open("oui.txt.gzip")).bufferedReader().use { it.readText() }
                _table.value = OuiTable.parse(text)
                RfwLog.i("OUI table loaded: ${_table.value.size} prefixes")
            }.onFailure { RfwLog.w("OUI table not loaded: ${it.message}") }
        }
    }
}
