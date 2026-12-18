package cn.zly.threadline.ui.keepalive

/**
 * 后台保活引导的纯规则（不碰 Android API，便于 JVM 单测）。
 *
 * 步骤分两类：
 * - 电池优化：系统可查（`PowerManager.isIgnoringBatteryOptimizations`），自动打勾；
 * - 厂商私有项（MIUI / HyperOS 的省电策略、自启动）：Android 与 MIUI 都没有公开查询接口，
 *   只能由用户照着说明设完后手动确认（文案写「待确认 / 已确认」，不冒充自动检测）。
 *
 * 「最近任务上锁」不是必需项，也不可探测，只作为卡片里的建议提示，不计入进度。
 */
enum class KeepAliveStep(val key: String, val autoDetected: Boolean) {
    BatteryOptimization("battery_optimization", autoDetected = true),
    MiuiBatteryPolicy("miui_battery_policy", autoDetected = false),
    MiuiAutoStart("miui_autostart", autoDetected = false),
}

/** 是否小米系（MIUI / HyperOS，含 Redmi / POCO）。 */
fun isXiaomiDevice(manufacturer: String, brand: String): Boolean {
    val names = listOf(manufacturer, brand)
    return names.any { name ->
        name.contains("xiaomi", ignoreCase = true) ||
            name.contains("redmi", ignoreCase = true) ||
            name.contains("poco", ignoreCase = true)
    }
}

/** 当前设备需要完成的保活步骤：电池优化是通用的；小米系另加两项系统私有设置。 */
fun keepAliveSteps(xiaomi: Boolean): List<KeepAliveStep> = buildList {
    add(KeepAliveStep.BatteryOptimization)
    if (xiaomi) {
        add(KeepAliveStep.MiuiBatteryPolicy)
        add(KeepAliveStep.MiuiAutoStart)
    }
}

/** 某个步骤是否已完成：电池优化看系统状态，其余看用户的确认记录。 */
fun isKeepAliveStepDone(step: KeepAliveStep, batteryExempt: Boolean, confirmed: Set<String>): Boolean =
    if (step == KeepAliveStep.BatteryOptimization) batteryExempt else step.key in confirmed

/** 是否全部完成。 */
fun isKeepAliveDone(steps: List<KeepAliveStep>, batteryExempt: Boolean, confirmed: Set<String>): Boolean =
    steps.all { isKeepAliveStepDone(it, batteryExempt, confirmed) }

/** 还差几步没完成（横幅/摘要用）。 */
fun keepAliveRemaining(steps: List<KeepAliveStep>, batteryExempt: Boolean, confirmed: Set<String>): Int =
    steps.count { !isKeepAliveStepDone(it, batteryExempt, confirmed) }
