package cn.zly.threadline.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.zly.threadline.core.CoreSnapshot
import cn.zly.threadline.core.EndpointMode
import cn.zly.threadline.ui.apps.AppsScreen
import cn.zly.threadline.ui.settings.SettingsScreen
import cn.zly.threadline.ui.theme.TlColors
import cn.zly.threadline.ui.tunnels.TunnelsScreen
import uniffi.tl_mobile.TunnelInfo

private enum class Tab(val label: String, val icon: ImageVector) {
    Apps("应用", Icons.Filled.Home),
    Tunnels("隧道", Icons.AutoMirrored.Filled.List),
    Settings("设置", Icons.Filled.Settings),
}

/**
 * 三个 tab 的壳子。选中项用 `rememberSaveable` 保存——旋转、进程被系统回收后都还停在原页。
 */
@Composable
fun AppScaffold(
    snapshot: CoreSnapshot,
    connectingId: String?,
    onSwitchMode: (EndpointMode) -> Unit,
    onToggleServer: (String) -> Unit,
    onRemoveServer: (String) -> Unit,
    onToggleTunnel: (TunnelInfo, Boolean) -> Unit,
    onOpenImport: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenApp: (TunnelInfo) -> Unit,
    onRefresh: () -> Unit,
    onInstallRootCa: () -> Unit,
    onAddForward: (String?) -> Unit,
    onEditForward: (TunnelInfo) -> Unit,
    onRemoveForward: (String) -> Unit,
    /** 仅 debug 自动化入口使用（`MainActivity` 读 `tl_tab` extra）；release 恒为 null。 */
    initialTab: String? = null,
) {
    var tabIndex by rememberSaveable {
        mutableIntStateOf(
            when (initialTab) {
                "tunnels" -> 1
                "settings" -> 2
                else -> 0
            }
        )
    }
    // 提醒横幅点「去设置」：切到设置 tab 并滚到「后台保活」清单。
    var scrollToKeepAlive by rememberSaveable { mutableStateOf(false) }
    val openKeepAliveGuide: () -> Unit = {
        tabIndex = 2
        scrollToKeepAlive = true
    }

    Scaffold(
        containerColor = TlColors.Bg,
        bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                Tab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = tabIndex == index,
                        onClick = { tabIndex = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 12.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = TlColors.Brand,
                            selectedTextColor = TlColors.Brand,
                            indicatorColor = TlColors.BrandSoft,
                            unselectedIconColor = TlColors.Off,
                            unselectedTextColor = TlColors.Muted,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (Tab.entries.getOrElse(tabIndex) { Tab.Apps }) {
                Tab.Apps -> AppsScreen(
                    snapshot = snapshot,
                    connectingId = connectingId,
                    onSwitchMode = onSwitchMode,
                    onOpenImport = onOpenImport,
                    onOpenApp = onOpenApp,
                    onOpenKeepAlive = openKeepAliveGuide,
                    onAddForward = { onAddForward(null) },
                )

                Tab.Tunnels -> TunnelsScreen(
                    snapshot = snapshot,
                    onSwitchMode = onSwitchMode,
                    onToggleServer = onToggleServer,
                    onRemoveServer = onRemoveServer,
                    onToggleTunnel = onToggleTunnel,
                    onOpenImport = onOpenImport,
                    onOpenKeepAlive = openKeepAliveGuide,
                    onAddForward = { serverId -> onAddForward(serverId) },
                    onEditForward = onEditForward,
                    onRemoveForward = onRemoveForward,
                )

                Tab.Settings -> SettingsScreen(
                    snapshot = snapshot,
                    onSwitchMode = onSwitchMode,
                    onOpenImport = onOpenImport,
                    onOpenLogs = onOpenLogs,
                    onRefresh = onRefresh,
                    onInstallRootCa = onInstallRootCa,
                    scrollToKeepAlive = scrollToKeepAlive,
                    onKeepAliveScrolled = { scrollToKeepAlive = false },
                )
            }
        }
    }
}
