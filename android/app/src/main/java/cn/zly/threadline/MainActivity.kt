package cn.zly.threadline

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cn.zly.threadline.core.CoreRepository
import cn.zly.threadline.core.CoreService
import cn.zly.threadline.ui.AppScaffold
import cn.zly.threadline.ui.browser.BrowserScreen
import cn.zly.threadline.ui.import.ImportScreen
import cn.zly.threadline.ui.logs.LogScreen
import cn.zly.threadline.ui.theme.TlTheme
import kotlinx.coroutines.launch

/**
 * 产品入口：只做三件事——拉起核心前台服务、订阅核心状态、把状态交给三 tab 壳子。
 *
 * 界面不读文件、不建 SSH 会话；所有动作都转成 `CoreRepository` 的调用。
 */
class MainActivity : ComponentActivity() {

    /** 前台服务的常驻通知需要它；拒绝了服务照跑，只是通知栏看不到。 */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 14 对 dataSync 类型的前台服务有启动时机要求：由可见的 Activity 拉起。
        CoreService.start(this)
        askNotificationPermission()

        setContent {
            TlTheme {
                val snapshot by CoreRepository.state.collectAsState()
                val scope = rememberCoroutineScope()
                var importing by rememberSaveable { mutableStateOf(false) }
                var logsOpen by rememberSaveable { mutableStateOf(false) }
                var browserTunnelId by rememberSaveable { mutableStateOf<String?>(null) }
                var connectingId by rememberSaveable { mutableStateOf<String?>(null) }

                // 子页面（导入 / 日志）按返回键先回主界面，而不是直接退出 App；
                // 内置浏览器的返回键在 BrowserScreen 里处理（先 goBack 再关闭）。
                BackHandler(enabled = importing || logsOpen) {
                    if (importing) importing = false else logsOpen = false
                }

                val browserTunnel = snapshot.tunnels.firstOrNull { it.id == browserTunnelId }
                when {
                    importing -> ImportScreen(
                        onClose = { importing = false },
                        onImported = {
                            importing = false
                            CoreRepository.refresh()
                        },
                    )

                    logsOpen -> LogScreen(onClose = { logsOpen = false })

                    browserTunnel != null -> BrowserScreen(
                        tunnel = browserTunnel,
                        onClose = { browserTunnelId = null },
                    )

                    else -> AppScaffold(
                        snapshot = snapshot,
                        connectingId = connectingId,
                        onSwitchMode = CoreRepository::switchEndpoint,
                        onToggleServer = CoreRepository::toggleServer,
                        onRemoveServer = CoreRepository::removeServer,
                        onToggleTunnel = { tunnel, running ->
                            CoreRepository.setTunnelRunning(tunnel.id, running)
                        },
                        onOpenImport = { importing = true },
                        onOpenLogs = { logsOpen = true },
                        onOpenApp = { tunnel ->
                            if (tunnel.state == "running") {
                                browserTunnelId = tunnel.id
                            } else {
                                scope.launch {
                                    connectingId = tunnel.id
                                    val error = CoreRepository.ensureRunning(tunnel.id)
                                    connectingId = null
                                    if (error == null) {
                                        browserTunnelId = tunnel.id
                                    } else {
                                        toast(error)
                                    }
                                }
                            }
                        },
                        onRefresh = CoreRepository::refresh,
                        // 仅 debug 自动化入口：adb shell am start ... --es tl_tab settings。
                        initialTab = if (BuildConfig.DEBUG) intent?.getStringExtra("tl_tab") else null,
                    )
                }
            }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
