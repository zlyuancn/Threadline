package cn.zly.threadline.ui.keepalive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.zly.threadline.ui.Hint
import cn.zly.threadline.ui.theme.TlColors

/**
 * 后台保活引导（设置页检查清单 + 各页提醒横幅）。
 *
 * 解决「用户记不住要去系统里改省电策略 / 自启动 / 上锁」：把需要的步骤列成清单，
 * 能查的（电池优化白名单）自动打勾，查不到的（MIUI 私有项）给出直达按钮与「我已设置」勾选，
 * 未完成时在应用页与隧道页顶部持续提醒，完成后自动消失。
 */
private data class KeepAliveSnapshot(
    val steps: List<KeepAliveStep>,
    val batteryExempt: Boolean,
    val confirmed: Set<String>,
) {
    val done: Boolean get() = isKeepAliveDone(steps, batteryExempt, confirmed)
    val remaining: Int get() = keepAliveRemaining(steps, batteryExempt, confirmed)
    fun isDone(step: KeepAliveStep): Boolean = isKeepAliveStepDone(step, batteryExempt, confirmed)
}

/** 勾选记录存 SharedPreferences（与 `CoreRepository` 同一个 `threadline` 偏好文件）。 */
private object KeepAliveStore {
    private const val PREFS = "threadline"
    private const val PREFIX = "keepalive_"

    fun confirmed(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return KeepAliveStep.entries
            .filter { prefs.getBoolean(PREFIX + it.key, false) }
            .map { it.key }
            .toSet()
    }

    fun set(context: Context, step: KeepAliveStep, done: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREFIX + step.key, done)
            .apply()
    }
}

private class KeepAliveUi(snapshot: KeepAliveSnapshot) {
    var snapshot by mutableStateOf(snapshot)

    fun reload(context: Context) {
        snapshot = snapshot.copy(
            batteryExempt = isBatteryOptimizationExempt(context),
            confirmed = KeepAliveStore.confirmed(context),
        )
    }

    fun setConfirmed(context: Context, step: KeepAliveStep, done: Boolean) {
        KeepAliveStore.set(context, step, done)
        snapshot = snapshot.copy(confirmed = KeepAliveStore.confirmed(context))
    }
}

@Composable
private fun rememberKeepAliveUi(): KeepAliveUi {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val xiaomi = remember { isXiaomiDevice(Build.MANUFACTURER, Build.BRAND) }
    val steps = remember(xiaomi) { keepAliveSteps(xiaomi) }
    val ui = remember(steps) {
        KeepAliveUi(
            KeepAliveSnapshot(
                steps = steps,
                batteryExempt = isBatteryOptimizationExempt(context),
                confirmed = KeepAliveStore.confirmed(context),
            ),
        )
    }
    // 从系统设置回来时重新检查（电池优化可能刚被打开，或用户刚改完省电策略）。
    DisposableEffect(lifecycleOwner, ui) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) ui.reload(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return ui
}

/** 未完成保活引导时显示在应用页 / 隧道页顶部的提醒横幅。 */
@Composable
fun KeepAliveBanner(onOpenGuide: () -> Unit, modifier: Modifier = Modifier) {
    val ui = rememberKeepAliveUi()
    val snap = ui.snapshot
    if (snap.done) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TlColors.Warn.copy(alpha = 0.10f))
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "后台保活还没设置好（还差 ${snap.remaining} 项）",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TlColors.Warn,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "切后台或息屏时，系统可能限制联网把隧道断开。",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = TlColors.Muted,
            )
        }
        TextButton(onClick = onOpenGuide) {
            Text("去设置", fontSize = 13.sp, color = TlColors.Brand)
        }
    }
}

/** 设置页「后台保活」卡片：分步清单 + 直达按钮 + 手动确认勾选。 */
@Composable
fun KeepAliveSection() {
    val context = LocalContext.current
    val ui = rememberKeepAliveUi()
    val snap = ui.snapshot
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TlColors.Card),
    ) {
        Column {
            Column(modifier = Modifier.padding(14.dp)) {
                if (snap.done) {
                    Hint("后台保活已设置好：切后台或息屏时系统不会限制隧道连接。")
                } else {
                    Text(
                        text = "还有 ${snap.remaining} 项没设置：切后台或息屏时，系统可能限制联网把隧道断开。",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = TlColors.Warn,
                    )
                }
                if (snap.steps.any { !it.autoDetected }) {
                    Spacer(Modifier.height(6.dp))
                    Hint("带勾选的步骤系统没有查询接口，设完后请手动确认；带按钮的可以一键跳到对应设置页。")
                }
            }
            snap.steps.forEach { step ->
                HorizontalDivider(color = TlColors.Line)
                when (step) {
                    KeepAliveStep.BatteryOptimization -> StepRow(
                        title = "电池优化设为「不优化」",
                        detail = "系统省电会在后台限制联网；设为不优化后隧道才能稳定保持（此项自动检测）。",
                        done = snap.isDone(step),
                        autoDetected = true,
                        actionLabel = "去系统设置",
                        onAction = { openBatteryOptimizationSettings(context) },
                    )

                    KeepAliveStep.MiuiBatteryPolicy -> StepRow(
                        title = "省电策略设为「无限制」",
                        detail = "应用信息 → 省电策略 → 无限制。小米/红米系统还会单独按省电策略限制后台。",
                        done = snap.isDone(step),
                        autoDetected = false,
                        actionLabel = "打开应用信息",
                        onAction = { openAppDetails(context) },
                        toggleLabel = "我已在系统里设为无限制",
                        onToggle = { ui.setConfirmed(context, step, it) },
                    )

                    KeepAliveStep.MiuiAutoStart -> StepRow(
                        title = "允许自启动",
                        detail = "应用信息 → 自启动 → 允许。被系统清理后还能被拉起。",
                        done = snap.isDone(step),
                        autoDetected = false,
                        actionLabel = "打开应用信息",
                        onAction = { openAppDetails(context) },
                        toggleLabel = "我已在系统里允许自启动",
                        onToggle = { ui.setConfirmed(context, step, it) },
                    )
                }
            }
            HorizontalDivider(color = TlColors.Line)
            Column(modifier = Modifier.padding(14.dp)) {
                Hint("另外建议：在最近任务里把 Threadline 卡片下拉或长按上锁，避免一键清理时被关掉。")
            }
        }
    }
}

@Composable
private fun StepRow(
    title: String,
    detail: String,
    done: Boolean,
    autoDetected: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    toggleLabel: String? = null,
    onToggle: ((Boolean) -> Unit)? = null,
) {
    val status = when {
        autoDetected && done -> "已开启"
        autoDetected -> "未开启"
        done -> "已确认"
        else -> "待确认"
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 14.5.sp, color = TlColors.Ink)
                Spacer(Modifier.height(2.dp))
                Text(text = detail, fontSize = 12.sp, lineHeight = 17.sp, color = TlColors.Muted)
            }
            Text(
                text = status,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (done) TlColors.Ok else TlColors.Warn,
                modifier = Modifier.padding(start = 8.dp, top = 2.dp),
            )
        }
        if (actionLabel != null || onToggle != null) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (actionLabel != null && onAction != null) {
                    TextButton(onClick = onAction) {
                        Text(actionLabel, fontSize = 13.sp, color = TlColors.Brand)
                    }
                }
                if (onToggle != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggle(!done) }
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = done,
                            onCheckedChange = onToggle,
                            colors = CheckboxDefaults.colors(checkedColor = TlColors.Brand),
                        )
                        Text(text = toggleLabel ?: "我已设置", fontSize = 13.sp, color = TlColors.Ink)
                    }
                }
            }
        }
    }
}

/** 系统是否已把本应用列入电池优化白名单（不静默申请，只在设置页给出可点入口）。 */
private fun isBatteryOptimizationExempt(context: Context): Boolean {
    val pm = context.getSystemService(PowerManager::class.java) ?: return true
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun openBatteryOptimizationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun openAppDetails(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
