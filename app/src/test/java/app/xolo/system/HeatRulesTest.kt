package app.xolo.system

import org.junit.Assert.assertEquals
import org.junit.Test

class HeatRulesTest {
    @Test fun coolStaysCool() = assertEquals(Heat.COOL, HeatRules.next(Heat.COOL, 0, 35f))

    @Test fun unknownBatteryUsesThermalOnly() {
        assertEquals(Heat.COOL, HeatRules.next(Heat.COOL, HeatRules.LIGHT, null))
        assertEquals(Heat.WARM, HeatRules.next(Heat.COOL, HeatRules.MODERATE, null))
        assertEquals(Heat.HOT, HeatRules.next(Heat.COOL, HeatRules.SEVERE, null))
    }

    @Test fun batteryLimits() {
        assertEquals(Heat.WARM, HeatRules.next(Heat.COOL, 0, 42f))
        assertEquals(Heat.HOT, HeatRules.next(Heat.COOL, 0, 46f))
        assertEquals(Heat.HOT, HeatRules.next(Heat.WARM, 0, 46.5f))
    }

    @Test fun coolingNeedsAGap() {
        // Hot until below 44 °C, warm until below 40 °C.
        assertEquals(Heat.HOT, HeatRules.next(Heat.HOT, 0, 44.5f))
        assertEquals(Heat.WARM, HeatRules.next(Heat.HOT, 0, 43f))
        assertEquals(Heat.WARM, HeatRules.next(Heat.WARM, 0, 40.5f))
        assertEquals(Heat.COOL, HeatRules.next(Heat.WARM, 0, 39.5f))
        assertEquals(Heat.COOL, HeatRules.next(Heat.HOT, 0, 38f))
    }

    @Test fun thermalStatusAloneCoolsDownWhenItDrops() =
        assertEquals(Heat.COOL, HeatRules.next(Heat.HOT, HeatRules.LIGHT, null))
}
