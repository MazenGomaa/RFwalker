package com.rfwalker.core.units

/** Power in dBm. Raw radio value, whole dB as the platform reports it. */
@JvmInline
value class Dbm(val value: Int) {
    override fun toString() = "$value dBm"
}

/** Ratio in dB (RSRQ, SINR, Ec/No). Finite by construction. */
@JvmInline
value class Db(val value: Double) {
    init { require(value.isFinite()) { "Db must be finite, was $value" } }
    override fun toString() = "$value dB"
}

/** Frequency in MHz. Must be finite and positive. */
@JvmInline
value class Mhz(val value: Double) {
    init { require(value.isFinite() && value > 0.0) { "Mhz must be finite and > 0, was $value" } }
    override fun toString() = "$value MHz"
}

/** GNSS carrier-to-noise density in dB-Hz. Finite and not negative. */
@JvmInline
value class DbHz(val value: Double) {
    init { require(value.isFinite() && value >= 0.0) { "DbHz must be finite and >= 0, was $value" } }
    override fun toString() = "$value dB-Hz"
}
