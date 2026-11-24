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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cn.zly.threadline.core.CoreRepository
import cn.zly.threadline.core.CoreService
import cn.zly.threadline.ui.AppScaffold
import cn.zly.threadline.ui.import.ImportScreen
import cn.zly.threadline.ui.logs.LogScreen
import cn.zly.threadline.ui.theme.TlTheme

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
                var importing by rememberSaveable { mutableStateOf(false) }
                var logsOpen by rememberSaveable { mutableStateOf(false) }

                // 子页面（导入 / 日志）按返回键先回主界面，而不是直接退出 App。
                BackHandler(enabled = importing || logsOpen) {
                    if (importing) importing = false else logsOpen = false
                }

                when {
                    importing -> ImportScreen(
                        onClose = { importing = false },
                        onImported = {
                            importing = false
                            CoreRepository.refresh()
                        },
                    )

                    logsOpen -> LogScreen(onClose = { logsOpen = false })

                    else -> AppScaffold(
                        snapshot = snapshot,
                        onSwitchMode = CoreRepository::switchEndpoint,
                        onToggleServer = CoreRepository::toggleServer,
                        onToggleTunnel = { tunnel, running ->
                            CoreRepository.setTunnelRunning(tunnel.id, running)
                        },
                        onOpenImport = { importing = true },
                        onOpenLogs = { logsOpen = true },
                        onOpenApp = { toast("内置浏览器在 A3：点磁贴自动连隧道再进 WebView") },
                        onRefresh = CoreRepository::refresh,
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
