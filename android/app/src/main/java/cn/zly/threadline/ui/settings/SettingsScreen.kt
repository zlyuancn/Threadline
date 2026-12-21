package cn.zly.threadline.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.BuildConfig
import cn.zly.threadline.core.CoreSnapshot
import cn.zly.threadline.core.EndpointMode
import cn.zly.threadline.ui.Hint
import cn.zly.threadline.ui.ScreenHeader
import cn.zly.threadline.ui.SectionTitle
import cn.zly.threadline.ui.keepalive.KeepAliveSection
import cn.zly.threadline.ui.theme.TlColors
import uniffi.tl_mobile.buildInfo

/**
 * 设置页：网络位置、配置导入入口、诊断信息。
 *
 * 只摆出真实可用的项并如实反映状态；还没做的模块（内置浏览器、后台保活）在「关于」里
 * 写明阶段，不做点了没反应的假按钮。
 */
@Composable
fun SettingsScreen(
    snapshot: CoreSnapshot,
    onSwitchMode: (EndpointMode) -> Unit,
    onOpenImport: () -> Unit,
    onOpenLogs: () -> Unit,
    onRefresh: () -> Unit,
    onInstallRootCa: () -> Unit,
    scrollToKeepAlive: Boolean = false,
    onKeepAliveScrolled: () -> Unit = {},
) {
    val coreVersion = remember { runCatching { buildInfo() }.getOrDefault("核心未加载") }
    // 没有 https 本地 TLS 终止转发时不显示装根入口，避免误以为必须安装。
    val showRootCa = RootCaRules.needsInstallEntry(
        snapshot.tunnels.map { RootCaCandidate(it.scheme, it.domain, it.remoteScheme) },
    )
    val scroll = rememberScrollState()
    // 从提醒横幅点「去设置」进来时，等首帧布局完成再滚到底部，让「后台保活」清单露出来。
    LaunchedEffect(scrollToKeepAlive) {
        if (!scrollToKeepAlive) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (scroll.maxValue > 0) scroll.animateScrollTo(scroll.maxValue)
        onKeepAliveScrolled()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = "设置",
            subtitle = "网络位置 · 配置 · 关于",
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            if (snapshot.error != null || snapshot.note != null) {
                Notice(text = snapshot.error ?: snapshot.note!!, error = snapshot.error != null)
                Spacer(Modifier.height(12.dp))
            }

            SectionTitle("网络位置")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                Column {
                    ModeRow(
                        title = "内网",
                        detail = "连家里的 WiFi 时走内网入口",
                        selected = snapshot.endpointMode == EndpointMode.Lan,
                        onClick = { onSwitchMode(EndpointMode.Lan) },
                    )
                    HorizontalDivider(color = TlColors.Line)
                    ModeRow(
                        title = "外网",
                        detail = "在外面用流量时走外网入口",
                        selected = snapshot.endpointMode == EndpointMode.Wan,
                        onClick = { onSwitchMode(EndpointMode.Wan) },
                    )
                    HorizontalDivider(color = TlColors.Line)
                    Column(modifier = Modifier.padding(14.dp)) {
                        Hint(
                            "位置只决定「用哪条入口」，不代表连没连上。切换时核心会重连正在跑的服务；" +
                                "没有对应入口的服务器会明确报错，不会悄悄回退。",
                        )
                    }
                }
            }

            SectionTitle("配置")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                Column {
                    SettingItem(
                        title = "导入配置",
                        detail = "扫电脑上的二维码，或选 .tlmobile 文件 → 输口令 → 看差异再确认",
                        onClick = onOpenImport,
                    )
                    HorizontalDivider(color = TlColors.Line)
                    SettingItem(
                        title = "刷新核心状态",
                        detail = "重新拉一次服务器与服务列表",
                        onClick = onRefresh,
                    )
                }
            }

            if (showRootCa) {
                SectionTitle("HTTPS 转发证书（按需）")
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = TlColors.Card),
                ) {
                    Column {
                        SettingItem(
                            title = "安装本地根证书（通常不需要）",
                            detail = "只有用 Chrome 等第三方 App 打开 https://127.0.0.x 的本地 TLS 终止转发时，才需要让系统信任本机网关根；" +
                                "内置浏览器直接信任核心的根，不需要安装。" +
                                "点了会把根导出到「下载」并说明在系统设置里安装 CA 证书的步骤（Android 11 起只能手动安装）。",
                            onClick = onInstallRootCa,
                        )
                        HorizontalDivider(color = TlColors.Line)
                        Column(modifier = Modifier.padding(14.dp)) {
                            Hint(
                                "本入口只在存在「https 入口 + 远端 http」转发时出现；" +
                                    "不装根不影响内置浏览器、http 转发和 tcp 端口转发。" +
                                    "清空应用数据后核心会重建根，届时需要重新安装。",
                            )
                        }
                    }
                }
            }

            SectionTitle("后台保活")
            KeepAliveSection()

            SectionTitle("诊断")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                Column {
                    SettingItem(
                        title = "日志",
                        detail = "核心与 App 的运行记录，可查看、可导出成一个 txt",
                        onClick = onOpenLogs,
                    )
                    HorizontalDivider(color = TlColors.Line)
                    SettingItem(
                        title = "数据目录",
                        detail = snapshot.dataDir.ifBlank { "核心还没起来" },
                    )
                }
            }

            SectionTitle("关于")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = TlColors.Card),
            ) {
                Column {
                    SettingItem(title = "Threadline", detail = "版本 ${BuildConfig.VERSION_NAME}")
                    HorizontalDivider(color = TlColors.Line)
                    SettingItem(title = "核心", detail = coreVersion)
                    HorizontalDivider(color = TlColors.Line)
                    Column(modifier = Modifier.padding(14.dp)) {
                        Hint("手机端只消费电脑端下发的服务器与凭据：不新建服务器、不改凭据；应用转发可在手机上增删改。")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ModeRow(
    title: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = TlColors.Brand),
        )
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = TlColors.Ink,
            )
            Text(text = detail, fontSize = 12.sp, color = TlColors.Muted)
        }
    }
}

@Composable
private fun SettingItem(title: String, detail: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            color = if (onClick != null) TlColors.Brand else TlColors.Ink,
        )
        if (detail != null) {
            Spacer(Modifier.height(2.dp))
            Text(text = detail, fontSize = 12.sp, lineHeight = 17.sp, color = TlColors.Muted)
        }
    }
}

@Composable
private fun Notice(text: String, error: Boolean) {
    val color = if (error) TlColors.Err else TlColors.Warn
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.08f))
            .padding(12.dp),
        horizontalArrangement = Arrangement.Start,
    ) {
        Text(text = text, fontSize = 12.5.sp, lineHeight = 18.sp, color = color)
    }
}
