package com.rfwalker.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Database v3 (v1 = build 17; v2 adds `session.endReason` and `cell_sample`, build 18; v3 adds
 * `cell_sample.measuredElapsedNs`, build 18b; Phase 4 design). Raw values are stored as the platform gave them; band, frequency class, quality,
 * width in MHz and security labels are derived on read. Every reading row has elapsedNs + wallMs, and every child
 * table is deleted with its session (foreign key, CASCADE).
 */

/**
 * A recording session. [kind] is a `SessionKind` name; [enabledSources] a comma list of `SourceId` names. [endReason]
 * is an `EndReason` name, null while recording (and for build-17 sessions).
 */
@Entity(tableName = "session", indices = [Index("startWallMs")])
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val notes: String,
    val kind: String,
    val startWallMs: Long,
    val startElapsedNs: Long,
    val endWallMs: Long?,
    val endElapsedNs: Long?,
    val plannedLengthS: Int?,
    val lowPower: Boolean,
    val enabledSources: String,
    val deviceModel: String,
    val androidVersion: String,
    val sim1Operator: String?,
    val sim2Operator: String?,
    val settingsSnapshotJson: String,
    val endReason: String? = null,
)

private const val SID = "sessionId"

@Entity(
    tableName = "marker",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class MarkerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val number: Int,
    val elapsedNs: Long,
    val wallMs: Long,
    val note: String?,
)

/** Derived statistics of one (session, target, metric), computed at stop. */
@Entity(
    tableName = "metric_stat",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID)],
)
data class MetricStatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val targetKey: String,
    val metric: String,
    val unit: String,
    val n: Int,
    val median: Double?,
    val mean: Double?,
    val min: Double?,
    val max: Double?,
    val p10: Double?,
    val p90: Double?,
    val stdev: Double?,
    val extraJson: String?,
)

/** One summary value (`SummaryRow`): the raw value of one metric of one target. [simSlot] is the slot index 0/1. */
@Entity(
    tableName = "reading",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val measuredElapsedNs: Long?,
    val wallMs: Long,
    val source: String,
    val simSlot: Int?,
    val rat: String?,
    val targetKey: String,
    val metric: String,
    val value: Double,
    val unit: String,
)

@Entity(
    tableName = "cell_snapshot",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class CellSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val measuredElapsedNs: Long?,
    val wallMs: Long,
    val simSlot: Int,
    val registered: Boolean,
    val rat: String,
    val mcc: String?,
    val mnc: String?,
    val area: Int?,
    val cellId: Long?,
    val pci: Int?,
    val channel: Int?,
    val bandwidthKhz: Int?,
    val rawJson: String,
)

/** One AP of one scan. Width and standard are the raw `ScanResult` codes; [capabilities] the raw string. */
@Entity(
    tableName = "wifi_ap",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class WifiApEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val measuredElapsedNs: Long?,
    val wallMs: Long,
    val bssid: String,
    val ssid: String?,
    val freqMhz: Int,
    val center0Mhz: Int,
    val center1Mhz: Int,
    val channelWidthCode: Int,
    val standardCode: Int,
    val capabilities: String,
    val rssiDbm: Int,
)

/** One device per 1 s batch: the latest advert's RSSI with its own timestamp, and adverts in that second. */
@Entity(
    tableName = "ble_seen",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class BleSeenEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val measuredElapsedNs: Long?,
    val wallMs: Long,
    val address: String,
    val name: String?,
    val rssiDbm: Int,
    val txPowerDbm: Int?,
    val companyId: Int?,
    val advertsInSecond: Int,
)

@Entity(
    tableName = "gnss_sat",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class GnssSatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val wallMs: Long,
    val constellationCode: Int,
    val svid: Int,
    val cn0DbHz: Double?,
    val usedInFix: Boolean,
    val elevationDeg: Float?,
    val azimuthDeg: Float?,
    val carrierHz: Double?,
)

/** Written only when Settings > "Store GNSS position" is on (default off). */
@Entity(
    tableName = "gnss_fix",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class GnssFixEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val wallMs: Long,
    val fixElapsedNs: Long,
    val latitudeDeg: Double,
    val longitudeDeg: Double,
    val accuracyM: Float?,
)

/** Handover, RAT change, service lost/regained, SIM added/removed, data/call, pause/resume, source status. */
@Entity(
    tableName = "event",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val wallMs: Long,
    val type: String,
    val detailJson: String,
)

/**
 * One cellular sample of one SIM per second (v2; per second since v3, build 18b): the headline RAT and serving
 * identity, derived from the raw `cell_snapshot` rows (which stay stored). [rat] null = no service, which has no other
 * row, so no-service time and handovers survive an interrupted session. [simSlot] is the slot index 0/1.
 * [measuredElapsedNs] (v3) is the SIM's newest platform measurement time (null for no service or v2 rows); a value
 * repeated from an earlier second keeps the same time.
 */
@Entity(
    tableName = "cell_sample",
    foreignKeys = [ForeignKey(SessionEntity::class, ["id"], [SID], onDelete = ForeignKey.CASCADE)],
    indices = [Index(SID, "elapsedNs")],
)
data class CellSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val elapsedNs: Long,
    val wallMs: Long,
    val simSlot: Int,
    val rat: String?,
    val pci: Int?,
    val channel: Int?,
    val cellId: Long?,
    val measuredElapsedNs: Long? = null,
)
