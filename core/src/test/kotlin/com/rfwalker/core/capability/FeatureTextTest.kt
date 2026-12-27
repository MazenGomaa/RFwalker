package com.rfwalker.core.capability

import com.rfwalker.core.capability.ProbeKeys as K
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureTextTest {
    @Test fun everyFeatureHasTitleAndMeaning() {
        Feature.entries.forEach {
            assertTrue(it.name, FeatureText.title(it).isNotBlank())
            assertTrue(it.name, FeatureText.meaning(it).isNotBlank())
        }
        val titles = Feature.entries.map { FeatureText.title(it) }
        assertEquals(titles.size, titles.toSet().size)
    }

    @Test fun dualSimValue() {
        assertEquals(
            "2 slots, 1 modem active",
            FeatureText.value(Feature.DUAL_SIM, mapOf(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(2), K.TM_ACTIVE_MODEMS to ProbeValue.Num(1))),
        )
        assertEquals("2 slots", FeatureText.value(Feature.DUAL_SIM, mapOf(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(2))))
        assertNull(FeatureText.value(Feature.DUAL_SIM, mapOf(K.TM_SUPPORTED_MODEMS to ProbeValue.NotCheckable("x"))))
        assertNull(FeatureText.value(Feature.WIFI, mapOf(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(2))))
    }

    @Test fun singleSlotIsSingular() = assertEquals(
        "1 slot, 1 modem active",
        FeatureText.value(Feature.DUAL_SIM, mapOf(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(1), K.TM_ACTIVE_MODEMS to ProbeValue.Num(1))),
    )

    @Test fun twoModemsActiveIsPlural() = assertEquals(
        "2 slots, 2 modems active",
        FeatureText.value(Feature.DUAL_SIM, mapOf(K.TM_SUPPORTED_MODEMS to ProbeValue.Num(2), K.TM_ACTIVE_MODEMS to ProbeValue.Num(2))),
    )

    @Test fun gnssChipWithYear() = assertEquals(
        "Qualcomm GNSS GEN9 (2023)",
        FeatureText.gnssChip(mapOf(K.GNSS_HW_MODEL to ProbeValue.Text("Qualcomm GNSS GEN9"), K.GNSS_HW_YEAR to ProbeValue.Num(2023))),
    )

    @Test fun gnssChipWithoutYear() = assertEquals(
        "Qualcomm GNSS GEN9",
        FeatureText.gnssChip(mapOf(K.GNSS_HW_MODEL to ProbeValue.Text("Qualcomm GNSS GEN9"))),
    )

    @Test fun gnssChipBlankIsNull() {
        assertNull(FeatureText.gnssChip(mapOf(K.GNSS_HW_MODEL to ProbeValue.Text("  "), K.GNSS_HW_YEAR to ProbeValue.Num(2023))))
        assertNull(FeatureText.gnssChip(emptyMap()))
    }
}
