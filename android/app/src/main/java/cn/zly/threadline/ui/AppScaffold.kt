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
    onSwitchMode: (EndpointMode) -> Unit,
    onToggleServer: (String) -> Unit,
    onToggleTunnel: (TunnelInfo, Boolean) -> Unit,
    onOpenImport: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenApp: (TunnelInfo) -> Unit,
    onRefresh: () -> Unit,
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }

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
                    onSwitchMode = onSwitchMode,
                    onOpenImport = onOpenImport,
                    onOpenApp = onOpenApp,
                )

                Tab.Tunnels -> TunnelsScreen(
                    snapshot = snapshot,
                    onSwitchMode = onSwitchMode,
                    onToggleServer = onToggleServer,
                    onToggleTunnel = onToggleTunnel,
                    onOpenImport = onOpenImport,
                )

                Tab.Settings -> SettingsScreen(
                    snapshot = snapshot,
                    onSwitchMode = onSwitchMode,
                    onOpenImport = onOpenImport,
                    onOpenLogs = onOpenLogs,
                    onRefresh = onRefresh,
                )
            }
        }
    }
}
