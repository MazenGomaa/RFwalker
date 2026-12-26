package com.rfwalker.app.radio.cellular

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class SubscriptionListenerTest {
    /**
     * The cellular source runs on a background thread without a Looper. Without a
     * SIM since boot Android makes no first callback, so only registering and closing is checked.
     */
    @Test fun registersFromAThreadWithoutLooper() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission("com.rfwalker.app", android.Manifest.permission.READ_PHONE_STATE)
        val gateway = AndroidTelephonyGateway(ApplicationProvider.getApplicationContext())
        var error: Throwable? = null
        thread {
            error = runCatching {
                assertNull(Looper.myLooper())
                gateway.observeSubscriptions { }.close()
            }.exceptionOrNull()
        }.join()
        assertNull(error?.stackTraceToString(), error)
    }
}
