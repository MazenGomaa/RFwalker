package com.rfwalker.app.radio.cellular

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.Settings
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.os.Build
import android.os.Looper
import android.telephony.CellIdentityNr
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthWcdma
import android.telephony.ClosedSubscriberGroupInfo
import android.telephony.NetworkRegistrationInfo
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.rfwalker.core.cellular.Rssnr
import com.rfwalker.core.cellular.ServiceValues
import com.rfwalker.core.cellular.SignalExtras
import com.rfwalker.core.cellular.Unavailable
import com.rfwalker.core.model.CellIdentity
import com.rfwalker.core.model.CellObservation
import com.rfwalker.core.model.CellSignal
import com.rfwalker.core.model.CellSignalLeg
import com.rfwalker.core.model.CsgInfo
import com.rfwalker.core.model.DataEvent
import com.rfwalker.core.model.DisplayOverride
import com.rfwalker.core.model.Plmn
import com.rfwalker.core.model.Rat
import com.rfwalker.core.model.RegistrationEntry
import com.rfwalker.core.model.ServiceInfo
import com.rfwalker.core.units.Db
import com.rfwalker.core.units.Dbm
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import javax.inject.Inject
import javax.inject.Singleton

/** Public SDK only. Maps platform classes to the plain types in `:core`; `UNAVAILABLE` becomes null. */
@Singleton
class AndroidTelephonyGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : TelephonyGateway {
    private val executor: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "rfw-telephony").apply { isDaemon = true } }
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private val subscriptions = context.getSystemService(SubscriptionManager::class.java)

    override fun missingPermissions(): List<String> =
        listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ACCESS_FINE_LOCATION).filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }

    override fun isAirplaneMode(): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0

    override fun isLocationEnabled(): Boolean =
        context.getSystemService(LocationManager::class.java)?.isLocationEnabled ?: false

    @Suppress("MissingPermission")
    override fun activeSims(): List<SimInfo> =
        subscriptions.activeSubscriptionInfoList.orEmpty().map { s ->
            val mcc = s.mccString
            val mnc = s.mncString
            SimInfo(
                subscriptionId = s.subscriptionId,
                slotIndex = s.simSlotIndex,
                carrier = (s.carrierName ?: s.displayName)?.toString(),
                plmn = if (mcc != null && mnc != null) Plmn(mcc, mnc) else null,
                isEmbedded = s.isEmbedded,
            )
        }

    override fun defaultDataSubscriptionId(): Int = SubscriptionManager.getDefaultDataSubscriptionId()

    override fun observeSubscriptions(onChange: () -> Unit): AutoCloseable {
        // The listener's constructor makes a Handler, which needs a thread with a Looper; the caller's thread has none.
        val create = FutureTask {
            object : SubscriptionManager.OnSubscriptionsChangedListener() {
                override fun onSubscriptionsChanged() = onChange()
            }
        }
        if (Looper.myLooper() != null) create.run() else context.mainExecutor.execute(create)
        val listener = create.get()
        subscriptions.addOnSubscriptionsChangedListener(executor, listener)
        return AutoCloseable { subscriptions.removeOnSubscriptionsChangedListener(listener) }
    }

    /**
     * `TelephonyCallback` is API 31 (Android 12). minSdk is 30, so Android 11 gets the same events from the
     * older `PhoneStateListener`. Both paths feed [Dispatch], so the mapping is shared. See
     * `docs/02-architecture.md` "API level rule".
     */
    override fun listen(subscriptionId: Int, listener: SimListener): AutoCloseable {
        val tm = telephony.createForSubscriptionId(subscriptionId)
        val dispatch = Dispatch(tm, listener)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listenApi31(tm, dispatch) else listenLegacy(tm, dispatch)
    }

    /** The events one SIM listener receives, whichever platform callback delivered them. */
    private inner class Dispatch(private val tm: TelephonyManager, private val listener: SimListener) {
        fun cellInfo(cellInfo: List<CellInfo>) = listener.onCellInfo(cellInfo.mapNotNull { mapCell(it) })

        fun signal(signalStrength: SignalStrength) = listener.onSignalStrength(
            mapLegs(signalStrength),
            safe { SignalExtras.timestampMillis(signalStrength.timestampMillis) },
            signalStrength.toString(),
        )

        fun displayInfo(info: TelephonyDisplayInfo) = listener.onDisplayOverride(
            mapOverride(info.overrideNetworkType),
            safe { info.networkType },
        )

        fun service(serviceState: ServiceState) {
            listener.onService(mapService(serviceState))
            listener.onData(snapshot(tm))
        }

        fun dataConnection(state: Int, networkType: Int) {
            listener.onData(DataEvent.Connection(state, networkType))
            listener.onData(snapshot(tm))
        }

        fun dataActivity(direction: Int) = listener.onData(DataEvent.Activity(direction))
        fun callState(state: Int) = listener.onData(DataEvent.Call(state))
        fun activeDataSub(subId: Int) = listener.onData(DataEvent.ActiveDataSub(subId))
        fun userMobileData(enabled: Boolean) = listener.onData(DataEvent.UserMobileData(enabled))
    }

    @Suppress("MissingPermission")
    @RequiresApi(Build.VERSION_CODES.S)
    private fun listenApi31(tm: TelephonyManager, d: Dispatch): AutoCloseable {
        val callback = object : TelephonyCallback(),
            TelephonyCallback.CellInfoListener,
            TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.ServiceStateListener,
            TelephonyCallback.DataConnectionStateListener,
            TelephonyCallback.DataActivityListener,
            TelephonyCallback.CallStateListener,
            TelephonyCallback.ActiveDataSubscriptionIdListener,
            TelephonyCallback.UserMobileDataStateListener {
            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) = d.cellInfo(cellInfo)
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) = d.signal(signalStrength)
            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) = d.displayInfo(telephonyDisplayInfo)
            override fun onServiceStateChanged(serviceState: ServiceState) = d.service(serviceState)
            override fun onDataConnectionStateChanged(state: Int, networkType: Int) = d.dataConnection(state, networkType)
            override fun onDataActivity(direction: Int) = d.dataActivity(direction)
            override fun onCallStateChanged(state: Int) = d.callState(state)
            override fun onActiveDataSubscriptionIdChanged(subId: Int) = d.activeDataSub(subId)
            override fun onUserMobileDataStateChanged(enabled: Boolean) = d.userMobileData(enabled)
        }
        tm.registerTelephonyCallback(executor, callback)
        return AutoCloseable { tm.unregisterTelephonyCallback(callback) }
    }

    /** Android 11 (API 30). Same events as [listenApi31]; `PhoneStateListener(Executor)` is API 29. */
    @Suppress("MissingPermission", "DEPRECATION")
    private fun listenLegacy(tm: TelephonyManager, d: Dispatch): AutoCloseable {
        val psl = object : PhoneStateListener(executor) {
            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>?) = d.cellInfo(cellInfo.orEmpty())
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) { signalStrength?.let(d::signal) }
            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) = d.displayInfo(telephonyDisplayInfo)
            override fun onServiceStateChanged(serviceState: ServiceState?) { serviceState?.let(d::service) }
            override fun onDataConnectionStateChanged(state: Int, networkType: Int) = d.dataConnection(state, networkType)
            override fun onDataActivity(direction: Int) = d.dataActivity(direction)
            override fun onCallStateChanged(state: Int, phoneNumber: String?) = d.callState(state)
            override fun onActiveDataSubscriptionIdChanged(subId: Int) = d.activeDataSub(subId)
            override fun onUserMobileDataStateChanged(enabled: Boolean) = d.userMobileData(enabled)
        }
        val events = PhoneStateListener.LISTEN_CELL_INFO or
            PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or
            PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED or
            PhoneStateListener.LISTEN_SERVICE_STATE or
            PhoneStateListener.LISTEN_DATA_CONNECTION_STATE or
            PhoneStateListener.LISTEN_DATA_ACTIVITY or
            PhoneStateListener.LISTEN_CALL_STATE or
            PhoneStateListener.LISTEN_ACTIVE_DATA_SUBSCRIPTION_ID_CHANGE or
            PhoneStateListener.LISTEN_USER_MOBILE_DATA_STATE
        tm.listen(psl, events)
        return AutoCloseable { tm.listen(psl, PhoneStateListener.LISTEN_NONE) }
    }

    @Suppress("MissingPermission")
    override fun requestCellInfoUpdate(subscriptionId: Int, onResult: (List<CellObservation>?) -> Unit) {
        telephony.createForSubscriptionId(subscriptionId).requestCellInfoUpdate(
            executor,
            object : TelephonyManager.CellInfoCallback() {
                override fun onCellInfo(cellInfo: MutableList<CellInfo>) = onResult(cellInfo.mapNotNull { mapCell(it) })
                override fun onError(errorCode: Int, detail: Throwable?) = onResult(null)
            },
        )
    }

    /** Getter values read when a service or data callback fires (not polled). A refusal keeps the earlier value. */
    @Suppress("MissingPermission")
    private fun snapshot(tm: TelephonyManager) = DataEvent.Snapshot(
        voiceNetworkType = safe { tm.voiceNetworkType },
        dataNetworkType = safe { tm.dataNetworkType },
        dataEnabled = safe { tm.isDataEnabled },
    )

    // ---- mapping ----

    private fun dbm(raw: Int): Dbm? = Unavailable.int(raw)?.let { Dbm(it) }
    private fun db(raw: Int): Db? = Unavailable.int(raw)?.let { Db(it.toDouble()) }

    private fun mapOverride(type: Int): DisplayOverride = when (type) {
        TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> DisplayOverride.LTE_CA
        TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> DisplayOverride.LTE_ADVANCED_PRO
        TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> DisplayOverride.NR_NSA
        4, 5 -> DisplayOverride.NR_ADVANCED // NR_NSA_MMWAVE (deprecated, 4) and NR_ADVANCED (5)
        else -> DisplayOverride.NONE
    }

    /** One getter; a refusal or a missing method gives null ("—") and never drops the cell or the SIM. */
    private inline fun <T> safe(f: () -> T): T? = try { f() } catch (_: Throwable) { null }

    @Suppress("MissingPermission") // Lint does not see that safe {} catches the SecurityException
    private fun mapService(ss: ServiceState) = ServiceInfo(
        inService = ss.state == ServiceState.STATE_IN_SERVICE,
        // Never refused in practice: the listener that delivers ss only runs with the permission granted.
        roaming = safe { ss.roaming } ?: false,
        operatorName = safe { ss.operatorAlphaLong }?.takeIf { it.isNotBlank() },
        state = safe { ss.state },
        operatorShort = safe { ss.operatorAlphaShort }?.takeIf { it.isNotBlank() },
        operatorNumeric = safe { ss.operatorNumeric }?.takeIf { it.isNotBlank() },
        isManualSelection = safe { ss.isManualSelection },
        isSearching = safe { ss.isSearching },
        channelNumber = safe { ServiceValues.channelNumber(ss.channelNumber) },
        duplexMode = safe { ss.duplexMode },
        cellBandwidthsKhz = safe { ServiceValues.cellBandwidthsKhz(ss.cellBandwidths) }.orEmpty(),
        nonTerrestrial = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            safe { ss.isUsingNonTerrestrialNetwork }
        } else null,
        registrations = safe { ss.networkRegistrationInfoList.map { mapRegistration(it) } }.orEmpty(),
        rawDump = safe { ss.toString() },
    )

    @Suppress("DEPRECATION") // isRegistered / isRoaming / isSearching are kept next to the API 34 isNetwork* values
    private fun mapRegistration(n: NetworkRegistrationInfo) = RegistrationEntry(
        domain = safe { n.domain },
        transport = safe { n.transportType },
        accessNetworkTech = safe { n.accessNetworkTechnology },
        availableServices = safe { n.availableServices.toList() }.orEmpty(),
        registeredPlmn = safe { n.registeredPlmn }?.takeIf { it.isNotBlank() },
        isRegistered = safe { n.isRegistered },
        isRoaming = safe { n.isRoaming },
        isSearching = safe { n.isSearching },
        networkRegistered = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) safe { n.isNetworkRegistered } else null,
        networkRoaming = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) safe { n.isNetworkRoaming } else null,
        networkSearching = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) safe { n.isNetworkSearching } else null,
        rejectCause = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) safe { n.rejectCause } else null,
        nonTerrestrial = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) safe { n.isNonTerrestrialNetwork } else null,
        rawDump = safe { n.toString() } ?: "",
    )

    private fun mapLegs(ss: SignalStrength): List<CellSignalLeg> = ss.cellSignalStrengths.mapNotNull { leg ->
        when (leg) {
            is CellSignalStrengthGsm -> CellSignalLeg(Rat.GSM, mapGsmSignal(leg))
            is CellSignalStrengthWcdma -> CellSignalLeg(Rat.UMTS, mapWcdmaSignal(leg))
            is CellSignalStrengthLte -> CellSignalLeg(Rat.LTE, mapLteSignal(leg))
            is CellSignalStrengthNr -> CellSignalLeg(Rat.NR, mapNrSignal(leg))
            else -> null // CDMA, TD-SCDMA: not in scope
        }
    }

    private fun bars(s: CellSignalStrength) = safe { SignalExtras.level(s.level) }
    private fun asu(rat: Rat, s: CellSignalStrength) = safe { SignalExtras.asu(rat, s.asuLevel) }

    private fun mapGsmSignal(s: CellSignalStrengthGsm) = CellSignal(
        rssiDbm = dbm(safe { s.rssi } ?: s.dbm), ber = Unavailable.int(s.bitErrorRate),
        timingAdvance = Unavailable.int(s.timingAdvance), level = bars(s), asu = asu(Rat.GSM, s),
    )

    private fun mapWcdmaSignal(s: CellSignalStrengthWcdma) = CellSignal(
        rscpDbm = dbm(s.dbm), ecNoDb = db(s.ecNo), level = bars(s), asu = asu(Rat.UMTS, s),
    )

    private fun mapLteSignal(s: CellSignalStrengthLte) = CellSignal(
        rsrpDbm = dbm(s.rsrp), rsrqDb = db(s.rsrq), sinrDb = Rssnr.normalize(s.rssnr)?.db,
        rssiDbm = dbm(s.rssi), cqi = Unavailable.int(s.cqi), timingAdvance = Unavailable.int(s.timingAdvance),
        level = bars(s), asu = asu(Rat.LTE, s),
        cqiTableIndex = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            safe { SignalExtras.lteCqiTableIndex(s.cqiTableIndex) }
        } else null,
    )

    private fun mapNrSignal(s: CellSignalStrengthNr) = CellSignal(
        rsrpDbm = dbm(s.ssRsrp), rsrqDb = db(s.ssRsrq), sinrDb = db(s.ssSinr),
        csiRsrpDbm = dbm(s.csiRsrp), csiRsrqDb = db(s.csiRsrq), csiSinrDb = db(s.csiSinr),
        level = bars(s), asu = asu(Rat.NR, s),
        csiCqiReport = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            safe { SignalExtras.csiCqiReport(s.csiCqiReport.toList()) }.orEmpty()
        } else emptyList(),
        csiCqiTableIndex = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            safe { SignalExtras.nrCsiCqiTableIndex(s.csiCqiTableIndex) }
        } else null,
        timingAdvanceMicros = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            safe { SignalExtras.nrTimingAdvanceMicros(s.timingAdvanceMicros) }
        } else null,
    )

    private fun operatorLong(id: android.telephony.CellIdentity) = safe { id.operatorAlphaLong?.toString() }?.takeIf { it.isNotBlank() }
    private fun operatorShort(id: android.telephony.CellIdentity) = safe { id.operatorAlphaShort?.toString() }?.takeIf { it.isNotBlank() }

    private fun csg(info: ClosedSubscriberGroupInfo?): CsgInfo? = info?.let {
        CsgInfo(
            indicator = it.csgIndicator,
            homeNodeBName = safe { it.homeNodebName }?.takeIf { n -> n.isNotBlank() },
            csgId = safe { Unavailable.int(it.csgIdentity) },
        )
    }

    private fun mapCell(info: CellInfo): CellObservation? {
        val measuredNs = info.timestampMillis.takeIf { it > 0 }?.let { it * 1_000_000L }
        val raw = info.toString()
        val status = safe { SignalExtras.connectionStatus(info.cellConnectionStatus) }
        return when (info) {
            is CellInfoGsm -> {
                val id = info.cellIdentity
                CellObservation(
                    CellIdentity(
                        Rat.GSM, id.mccString, id.mncString, Unavailable.int(id.lac), Unavailable.int(id.cid)?.toLong(),
                        pci = null, channel = Unavailable.int(id.arfcn), bsic = Unavailable.int(id.bsic),
                        operatorLong = operatorLong(id), operatorShort = operatorShort(id),
                        additionalPlmns = safe { id.additionalPlmns.sorted() }.orEmpty(),
                    ),
                    mapGsmSignal(info.cellSignalStrength),
                    info.isRegistered, measuredNs, raw, status,
                )
            }
            is CellInfoWcdma -> {
                val id = info.cellIdentity
                CellObservation(
                    CellIdentity(
                        Rat.UMTS, id.mccString, id.mncString, Unavailable.int(id.lac), Unavailable.int(id.cid)?.toLong(),
                        pci = Unavailable.int(id.psc), channel = Unavailable.int(id.uarfcn),
                        operatorLong = operatorLong(id), operatorShort = operatorShort(id),
                        additionalPlmns = safe { id.additionalPlmns.sorted() }.orEmpty(),
                        csg = safe { csg(id.closedSubscriberGroupInfo) },
                    ),
                    mapWcdmaSignal(info.cellSignalStrength),
                    info.isRegistered, measuredNs, raw, status,
                )
            }
            is CellInfoLte -> {
                val id = info.cellIdentity
                CellObservation(
                    CellIdentity(
                        Rat.LTE, id.mccString, id.mncString, Unavailable.int(id.tac), Unavailable.int(id.ci)?.toLong(),
                        pci = Unavailable.int(id.pci), channel = Unavailable.int(id.earfcn),
                        bands = id.bands.toList(), bandwidthKhz = Unavailable.int(id.bandwidth),
                        operatorLong = operatorLong(id), operatorShort = operatorShort(id),
                        additionalPlmns = safe { id.additionalPlmns.sorted() }.orEmpty(),
                        csg = safe { csg(id.closedSubscriberGroupInfo) },
                    ),
                    mapLteSignal(info.cellSignalStrength),
                    info.isRegistered, measuredNs, raw, status,
                )
            }
            is CellInfoNr -> {
                val id = info.cellIdentity as? CellIdentityNr ?: return null
                val s = info.cellSignalStrength as? CellSignalStrengthNr ?: return null
                CellObservation(
                    CellIdentity(
                        Rat.NR, id.mccString, id.mncString, Unavailable.int(id.tac), Unavailable.long(id.nci),
                        pci = Unavailable.int(id.pci), channel = Unavailable.int(id.nrarfcn), bands = id.bands.toList(),
                        operatorLong = operatorLong(id), operatorShort = operatorShort(id),
                        additionalPlmns = safe { id.additionalPlmns.sorted() }.orEmpty(),
                    ),
                    mapNrSignal(s),
                    info.isRegistered, measuredNs, raw, status,
                )
            }
            else -> null // CDMA, TD-SCDMA: not in scope
        }
    }
}
