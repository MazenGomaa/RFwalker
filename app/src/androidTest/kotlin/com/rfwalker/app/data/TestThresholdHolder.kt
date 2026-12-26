package com.rfwalker.app.data

import com.rfwalker.app.settings.ThresholdHolder
import com.rfwalker.app.settings.ThresholdStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** A holder with the default thresholds, for loaders built by hand in tests. */
fun testThresholdHolder(): ThresholdHolder = ThresholdHolder(
    object : ThresholdStore {
        override val thresholdsJson: Flow<String?> = flowOf(null)
        override suspend fun setThresholdsJson(json: String) = Unit
    },
    CoroutineScope(Dispatchers.Unconfined),
)
