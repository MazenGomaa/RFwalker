package com.rfwalker.core.capability

import com.rfwalker.core.format.JsonText

/** One stored capability check: raw probe answers plus when and where it ran. Decisions are recomputed from it. */
data class CapabilityReport(
    val schema: Int,
    val wallMs: Long,
    val appVersion: String,
    val sdkInt: Int,
    val model: String,
    val answers: ProbeAnswers,
    /** Answers kept from an earlier check (F22-4): key → wall-clock ms of the check that measured them. */
    val carriedFromMs: Map<String, Long> = emptyMap(),
) {
    fun toJson(): String = JsonText.obj(
        *listOfNotNull(
            "schema" to schema, "wallMs" to wallMs, "appVersion" to appVersion, "sdkInt" to sdkInt, "model" to model,
            "answers" to answers.mapValues { (_, v) -> encode(v) },
            // Only when something was carried, so a plain report keeps the original JSON form.
            if (carriedFromMs.isEmpty()) null else "carried" to carriedFromMs.mapValues { it.value.toString() },
        ).toTypedArray(),
    )

    /**
     * This check with its "Bluetooth was off" answers replaced by [previous]'s real answers for the same keys (owner,
     * F22-4: a recheck with Bluetooth off must not forget what an earlier check found). Only from a check on the same
     * phone model and Android version; a carried answer keeps the date of the check that measured it.
     */
    fun keepingBluetoothAnswersFrom(previous: CapabilityReport?): CapabilityReport {
        if (previous == null || previous.model != model || previous.sdkInt != sdkInt) return this
        val carried = answers.filter { (k, v) ->
            v == ProbeValue.NotCheckable(BLUETOOTH_OFF) && previous.answers[k].let {
                it is ProbeValue.Bool || it is ProbeValue.Num || it is ProbeValue.Text
            }
        }.keys
        if (carried.isEmpty()) return this
        return copy(
            answers = answers + carried.associateWith { previous.answers.getValue(it) },
            carriedFromMs = carriedFromMs + carried.associateWith { previous.carriedFromMs[it] ?: previous.wallMs },
        )
    }

    companion object {
        const val SCHEMA = 1

        /** The probe's [ProbeValue.NotCheckable] reason for Bluetooth checks made while the adapter was off. */
        const val BLUETOOTH_OFF = "Bluetooth was off"

        private fun encode(v: ProbeValue): Map<String, Any?> = when (v) {
            is ProbeValue.Bool -> mapOf("t" to "bool", "v" to v.v)
            // As text: a JSON number is read back as a Double, which loses precision above 2^53.
            is ProbeValue.Num -> mapOf("t" to "num", "v" to v.v.toString())
            is ProbeValue.Text -> mapOf("t" to "text", "v" to v.v)
            is ProbeValue.NotCheckable -> mapOf("t" to "nc", "v" to v.reason)
            is ProbeValue.Threw -> mapOf("t" to "threw", "v" to v.message)
        }

        private fun decode(o: Any?): ProbeValue? {
            val m = o as? Map<*, *> ?: return null
            val v = m["v"]
            return when (m["t"]) {
                "bool" -> (v as? Boolean)?.let { ProbeValue.Bool(it) }
                "num" -> (v as? String)?.toLongOrNull()?.let { ProbeValue.Num(it) }
                "text" -> (v as? String)?.let { ProbeValue.Text(it) }
                "nc" -> (v as? String)?.let { ProbeValue.NotCheckable(it) }
                "threw" -> (v as? String)?.let { ProbeValue.Threw(it) }
                else -> null
            }
        }

        /** Null for anything that is not a complete report of this [SCHEMA]. */
        fun parse(json: String): CapabilityReport? {
            val m = JsonText.parseObject(json) ?: return null
            if ((m["schema"] as? Double)?.toInt() != SCHEMA) return null
            val answers = (m["answers"] as? Map<*, *>) ?: return null
            val decoded = answers.entries.associate { (k, v) -> k.toString() to (decode(v) ?: return null) }
            return CapabilityReport(
                schema = SCHEMA,
                wallMs = (m["wallMs"] as? Double)?.toLong() ?: return null,
                appVersion = m["appVersion"] as? String ?: return null,
                sdkInt = (m["sdkInt"] as? Double)?.toInt() ?: return null,
                model = m["model"] as? String ?: return null,
                answers = decoded,
                carriedFromMs = (m["carried"] as? Map<*, *>).orEmpty().entries.associate { (k, v) ->
                    k.toString() to ((v as? String)?.toLongOrNull() ?: return null)
                },
            )
        }
    }
}
