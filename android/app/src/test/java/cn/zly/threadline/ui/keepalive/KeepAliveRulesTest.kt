package cn.zly.threadline.ui.keepalive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAliveRulesTest {

    @Test
    fun xiaomiFamilyIsDetectedFromManufacturerOrBrand() {
        assertTrue(isXiaomiDevice("Xiaomi", "Xiaomi"))
        assertTrue(isXiaomiDevice("Xiaomi", "Redmi"))
        assertTrue(isXiaomiDevice("Xiaomi", "POCO"))
        assertTrue(isXiaomiDevice("xiaomi", "unknown"))
        assertFalse(isXiaomiDevice("Google", "google"))
        assertFalse(isXiaomiDevice("samsung", "samsung"))
    }

    @Test
    fun xiaomiNeedsBatteryOptimizationPlusTwoManualSteps() {
        assertEquals(
            listOf(
                KeepAliveStep.BatteryOptimization,
                KeepAliveStep.MiuiBatteryPolicy,
                KeepAliveStep.MiuiAutoStart,
            ),
            keepAliveSteps(xiaomi = true),
        )
    }

    @Test
    fun otherDevicesOnlyNeedBatteryOptimization() {
        assertEquals(listOf(KeepAliveStep.BatteryOptimization), keepAliveSteps(xiaomi = false))
    }

    @Test
    fun onlyBatteryOptimizationIsAutoDetected() {
        assertTrue(KeepAliveStep.BatteryOptimization.autoDetected)
        assertFalse(KeepAliveStep.MiuiBatteryPolicy.autoDetected)
        assertFalse(KeepAliveStep.MiuiAutoStart.autoDetected)
    }

    @Test
    fun batteryOptimizationIsCheckedFromSystemState() {
        assertTrue(isKeepAliveStepDone(KeepAliveStep.BatteryOptimization, batteryExempt = true, confirmed = emptySet()))
        assertFalse(isKeepAliveStepDone(KeepAliveStep.BatteryOptimization, batteryExempt = false, confirmed = setOf("battery_optimization")))
    }

    @Test
    fun manualStepsAreCheckedFromConfirmedRecords() {
        val steps = keepAliveSteps(xiaomi = true)
        assertFalse(isKeepAliveDone(steps, batteryExempt = true, confirmed = emptySet()))
        assertEquals(2, keepAliveRemaining(steps, batteryExempt = true, confirmed = emptySet()))

        val confirmed = setOf("miui_battery_policy", "miui_autostart")
        assertTrue(isKeepAliveDone(steps, batteryExempt = true, confirmed = confirmed))
        assertEquals(0, keepAliveRemaining(steps, batteryExempt = true, confirmed = confirmed))
        // 电池优化仍未开时不算完成
        assertFalse(isKeepAliveDone(steps, batteryExempt = false, confirmed = confirmed))
        assertEquals(1, keepAliveRemaining(steps, batteryExempt = false, confirmed = confirmed))
    }
}
