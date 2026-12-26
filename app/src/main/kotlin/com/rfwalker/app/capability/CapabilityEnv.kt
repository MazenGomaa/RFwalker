package com.rfwalker.app.capability

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Where a capability check ran: stored with the report, compared on later starts ("phone software changed"). */
interface CapabilityEnv {
    fun wallMs(): Long
    val appVersion: String
    val sdkInt: Int
    val model: String
}

@Singleton
class AndroidCapabilityEnv @Inject constructor(@ApplicationContext context: Context) : CapabilityEnv {
    override fun wallMs(): Long = System.currentTimeMillis()
    override val appVersion: String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("unknown")
    override val sdkInt: Int = Build.VERSION.SDK_INT
    override val model: String = "${Build.MANUFACTURER} ${Build.MODEL}"
}
