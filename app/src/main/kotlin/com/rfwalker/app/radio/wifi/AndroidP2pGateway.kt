package com.rfwalker.app.radio.wifi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.rfwalker.core.model.P2pPeer
import com.rfwalker.core.model.P2pWfd
import com.rfwalker.core.model.RawIe
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Public SDK only: `WifiP2pManager.discoverPeers` and the peer list, nothing is connected or advertised. */
@Singleton
class AndroidP2pGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : P2pGateway {
    private val mgr: WifiP2pManager? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)) {
            context.getSystemService(WifiP2pManager::class.java)
        } else null

    override fun isSupported() = mgr != null

    override fun isLocationOn(): Boolean =
        context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    override fun discover(onPeers: (List<P2pPeer>) -> Unit, onEvent: (P2pEvent) -> Unit): AutoCloseable {
        val closed = AtomicBoolean(false)
        return open(
            closed,
            onPeers = { if (!closed.get()) onPeers(it) },
            onEvent = { if (!closed.get()) onEvent(it) },
        )
    }

    /** Both callbacks are silent once [closed] is set, which is the first thing closing the handle does. */
    private fun open(closed: AtomicBoolean, onPeers: (List<P2pPeer>) -> Unit, onEvent: (P2pEvent) -> Unit): AutoCloseable {
        val m = mgr ?: run { onEvent(P2pEvent.Failed("This phone has no Wi-Fi Direct")); return AutoCloseable { } }
        val channel = runCatching {
            m.initialize(context, Looper.getMainLooper()) { onEvent(P2pEvent.Failed("Wi-Fi Direct channel lost")) }
        }.getOrNull() ?: run { onEvent(P2pEvent.Failed("Wi-Fi Direct could not start")); return AutoCloseable { } }

        fun requestPeers() = try {
            m.requestPeers(channel) { list -> onPeers(list?.deviceList.orEmpty().map { it.toPeer() }) }
        } catch (e: SecurityException) {
            onEvent(P2pEvent.Failed("Permission refused by the platform"))
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                    // Skip the sticky value replayed on register: it may be another app's old state.
                    WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION -> if (!isInitialStickyBroadcast)
                        when (intent.getIntExtra(WifiP2pManager.EXTRA_DISCOVERY_STATE, -1)) {
                            WifiP2pManager.WIFI_P2P_DISCOVERY_STARTED -> onEvent(P2pEvent.Started)
                            WifiP2pManager.WIFI_P2P_DISCOVERY_STOPPED -> onEvent(P2pEvent.Stopped)
                        }
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION ->
                        if (intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1) == WifiP2pManager.WIFI_P2P_STATE_DISABLED) {
                            onEvent(P2pEvent.Failed("Wi-Fi Direct is off (is Wi-Fi on?)"))
                        }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            m.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() = requestPeers()
                override fun onFailure(reason: Int) = onEvent(P2pEvent.Failed("Discovery refused: ${failureLabel(reason)}"))
            })
        } catch (e: SecurityException) {
            onEvent(P2pEvent.Failed("Permission refused by the platform"))
        }
        return AutoCloseable {
            closed.set(true)
            runCatching { m.stopPeerDiscovery(channel, null) }
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { channel.close() }
        }
    }

    private fun WifiP2pDevice.toPeer(): P2pPeer {
        val wfd = runCatching { wfdInfo }.getOrNull()?.let { w ->
            P2pWfd(
                enabled = w.isEnabled,
                deviceType = w.deviceType,
                sessionAvailable = w.isSessionAvailable,
                contentProtection = w.isContentProtectionSupported,
                controlPort = w.controlPort,
                maxThroughputMbps = w.maxThroughput,
                deviceInfoRaw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { w.deviceInfo }.getOrNull() else null,
                r2Supported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { w.isR2Supported }.getOrNull() else null,
            )
        }
        val vendor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching {
            vendorElements.orEmpty().mapNotNull { e ->
                runCatching {
                    val copy = e.bytes.duplicate()
                    RawIe(e.id, e.idExt, ByteArray(copy.remaining()).also { copy.get(it) })
                }.getOrNull()
            }
        }.getOrDefault(emptyList()) else emptyList()
        return P2pPeer(
            mac = deviceAddress.orEmpty(),
            name = deviceName?.takeIf { it.isNotBlank() },
            primaryType = primaryDeviceType?.takeIf { it.isNotBlank() },
            secondaryType = secondaryDeviceType?.takeIf { it.isNotBlank() },
            status = status,
            isGroupOwner = isGroupOwner,
            wpsPbc = wpsPbcSupported(),
            wpsKeypad = wpsKeypadSupported(),
            wpsDisplay = wpsDisplaySupported(),
            serviceDiscovery = isServiceDiscoveryCapable,
            wfd = wfd,
            vendorIes = vendor,
            ipAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) runCatching { ipAddress?.hostAddress }.getOrNull() else null,
        )
    }

    private companion object {
        fun failureLabel(reason: Int) = when (reason) {
            WifiP2pManager.ERROR -> "internal error"
            WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
            WifiP2pManager.BUSY -> "busy"
            WifiP2pManager.NO_SERVICE_REQUESTS -> "no service requests"
            else -> "code $reason"
        }
    }
}
