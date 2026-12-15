package app.xolo.setup

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceCheckTest {
    @Test fun galaxyS23GetsE2B() {
        val a = DeviceCheck.advise(7_480, "SM8550")
        assertEquals(Fit.GOOD, a.fit)
        assertEquals("gemma4-e2b", a.modelId)
    }

    @Test fun twelveGbGetsE4B() = assertEquals("gemma4-e4b", DeviceCheck.advise(11_200, "SM8650").modelId)

    @Test fun sixGbGetsQwen() {
        val a = DeviceCheck.advise(5_600, "")
        assertEquals(Fit.OK, a.fit)
        assertEquals("qwen3-1.7b", a.modelId)
    }

    @Test fun fourGbIsWeak() = assertEquals(Fit.WEAK, DeviceCheck.advise(3_700, "x").fit)

    @Test fun threeGbIsTooWeak() = assertEquals(Fit.TOO_WEAK, DeviceCheck.advise(2_800, "x").fit)
}
