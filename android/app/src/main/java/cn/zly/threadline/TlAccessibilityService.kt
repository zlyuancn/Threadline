package cn.zly.threadline

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * 仅用于真机自动化调试的无障碍服务（debug 包）。
 *
 * 为什么需要它：小米/HyperOS 的「USB 调试（安全设置）」要 SIM 卡才能打开，缺了它 `adb shell input`
 * 会被 `INJECT_EVENTS` 拦死。无障碍服务是**免 root 的替代通道**：能 `performAction` 点击/输入，
 * 也能读界面树（比截图猜坐标可靠）。生产包里不该出现——见 TODO「A5 门禁：debug-only 检查」。
 */
class TlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ControlServer.start(this)
        Log.i(TAG, "accessibility connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        Log.i(TAG, "accessibility destroyed")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ThreadlineCtl"

        @Volatile
        var instance: TlAccessibilityService? = null
            private set
    }
}
