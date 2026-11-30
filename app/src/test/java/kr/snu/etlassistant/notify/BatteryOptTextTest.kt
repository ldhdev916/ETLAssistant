package kr.snu.etlassistant.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryOptTextTest {
    @Test fun directKeepsOriginalGuidance() {
        assertEquals(BatteryOpt.SAMSUNG_HINT, BatteryOpt.hint(play = false))
        assertEquals(BatteryOpt.SAMSUNG_HINT, BatteryOpt.caption(play = false))
        assertEquals("다음 창에서 '허용'을 눌러 주세요.", BatteryOpt.nextStep(play = false))
    }

    @Test fun playExplainsTheSystemList() {
        for (s in listOf(BatteryOpt.hint(play = true), BatteryOpt.caption(play = true), BatteryOpt.nextStep(play = true))) {
            assertTrue(s, s.contains("영민이") && s.contains("최적화하지 않음"))
            assertFalse(s, s.contains("'허용'"))
        }
        assertTrue(BatteryOpt.hint(play = true).contains("제한 없음"))
    }
}
