package cn.zly.threadline

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.security.KeyChain
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import cn.zly.threadline.ui.forward.ForwardFormScreen
import cn.zly.threadline.ui.import.ImportScreen
import cn.zly.threadline.ui.logs.LogScreen
import cn.zly.threadline.ui.theme.TlTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 导出到系统「下载」的网关根证书文件名（Android 11+ 只能由用户在设置里手动选择安装）。 */
private const val ROOT_CA_FILE_NAME = "threadline-root-ca.crt"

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
                // 应用转发表单：`new` / `new:<serverId>` 新建，`edit:<tunnelId>` 编辑。
                var forwardEditorKey by rememberSaveable { mutableStateOf<String?>(null) }
                var rootCaGuide by rememberSaveable { mutableStateOf(false) }

                // 子页面（导入 / 日志 / 转发表单）按返回键先回主界面，而不是直接退出 App；
                // 内置浏览器的返回键在 BrowserScreen 里处理（先 goBack 再关闭）。
                BackHandler(enabled = importing || logsOpen || forwardEditorKey != null) {
                    when {
                        importing -> importing = false
                        logsOpen -> logsOpen = false
                        else -> forwardEditorKey = null
                    }
                }

                val browserTunnel = snapshot.tunnels.firstOrNull { it.id == browserTunnelId }
                val editorKey = forwardEditorKey
                val editingTunnel = editorKey
                    ?.takeIf { it.startsWith("edit:") }
                    ?.removePrefix("edit:")
                    ?.let { id -> snapshot.tunnels.firstOrNull { it.id == id } }
                val addServerId = editorKey
                    ?.takeIf { it.startsWith("new:") }
                    ?.removePrefix("new:")
                    ?.takeIf { it.isNotBlank() }
                val editorOpen = editorKey != null && (editorKey.startsWith("new") || editingTunnel != null)
                when {
                    importing -> ImportScreen(
                        onClose = { importing = false },
                        onImported = {
                            importing = false
                            CoreRepository.refresh()
                        },
                    )

                    logsOpen -> LogScreen(onClose = { logsOpen = false })

                    editorOpen -> ForwardFormScreen(
                        snapshot = snapshot,
                        serverId = addServerId,
                        editing = editingTunnel,
                        onClose = { forwardEditorKey = null },
                        onSaved = {
                            forwardEditorKey = null
                            if (editorKey.startsWith("edit:")) {
                                toast("已保存，点磁贴重新连接")
                            }
                            CoreRepository.refresh()
                        },
                    )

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
                        onInstallRootCa = {
                            val pem = CoreRepository.gatewayRootPem()
                            when {
                                pem == null -> toast("核心还没起来，稍后再试")
                                Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> startLegacyCertInstall(pem)
                                else -> scope.launch {
                                    // Android 11+ 系统禁止应用调起 CA 安装：导出文件并指引用户去设置手动装。
                                    runCatching {
                                        withContext(Dispatchers.IO) { exportRootCaToDownloads(pem) }
                                    }.onSuccess {
                                        rootCaGuide = true
                                    }.onFailure {
                                        toast(it.message ?: "导出根证书失败")
                                    }
                                }
                            }
                        },
                        onAddForward = { serverId ->
                            forwardEditorKey = if (serverId.isNullOrBlank()) "new" else "new:$serverId"
                        },
                        onEditForward = { tunnel -> forwardEditorKey = "edit:${tunnel.id}" },
                        onRemoveForward = { id ->
                            scope.launch {
                                runCatching { CoreRepository.removeForward(id) }
                                    .onFailure { toast(it.message ?: "删除失败") }
                            }
                        },
                        // 仅 debug 自动化入口：adb shell am start ... --es tl_tab settings。
                        initialTab = if (BuildConfig.DEBUG) intent?.getStringExtra("tl_tab") else null,
                    )
                }
                if (rootCaGuide) {
                    AlertDialog(
                        onDismissRequest = { rootCaGuide = false },
                        title = { Text("在系统设置里安装根证书") },
                        text = {
                            Text(
                                "证书已导出到「下载/$ROOT_CA_FILE_NAME」。\n\n" +
                                    "Android 11 起系统不允许应用直接调起 CA 证书安装，请手动完成：\n" +
                                    "1. 打开系统设置 → 安全 → 更多安全设置 → 加密与凭据 → 安装证书（不同机型名称略有差异）\n" +
                                    "2. 选择「CA 证书」\n" +
                                    "3. 选中下载里的 $ROOT_CA_FILE_NAME 并确认\n\n" +
                                    "只有 Chrome 等第三方 App 访问 https://127.0.0.x 的本地 TLS 终止转发时才需要，内置浏览器不用安装。",
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                rootCaGuide = false
                                openSecuritySettings()
                            }) { Text("打开系统设置") }
                        },
                        dismissButton = {
                            TextButton(onClick = { rootCaGuide = false }) { Text("知道了") }
                        },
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

    /**
     * 引导用户安装本机网关根证书（用户主动点、系统再确认，不静默安装）。
     *
     * 内置 WebView 用核心导出的根自行验链，不依赖这里；第三方 App（如 Chrome）访问
     * `https://127.0.0.x` 转发时需要信任这张根。清空应用数据会重建根，需要重新安装。
     *
     * Android 11（API 30）起系统禁止普通应用通过 `KeyChain.createInstallIntent` 安装 CA：
     * 该入口只会弹「必须在设置中安装」的死页面（实测 Android 17）。所以 R+ 改为把根导出到
     * 系统「下载」，再引导用户到系统设置里手动选择安装；旧系统保留系统确认弹窗。
     */
    private fun startLegacyCertInstall(pem: String) {
        runCatching {
            val intent = KeyChain.createInstallIntent().apply {
                putExtra(KeyChain.EXTRA_NAME, "Threadline 本地网关根证书")
                putExtra(KeyChain.EXTRA_CERTIFICATE, pem.toByteArray(Charsets.UTF_8))
            }
            startActivity(intent)
        }.onFailure {
            toast(it.message ?: "无法打开证书安装界面")
        }
    }

    /** 把根证书 PEM 写入系统「下载」（MediaStore），供用户在系统设置的 CA 安装页选择。 */
    private fun exportRootCaToDownloads(pem: String) {
        val resolver = contentResolver
        // 重复点击只保留一份：清掉同前缀的旧导出（含历史遗留的「threadline-root-ca (1).crt」副本）。
        runCatching {
            resolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("threadline-root-ca%.crt", "${Environment.DIRECTORY_DOWNLOADS}%"),
            )
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, ROOT_CA_FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/x-x509-ca-cert")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("无法在下载目录创建证书文件")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(pem.toByteArray(Charsets.UTF_8))
            } ?: error("无法写入证书文件")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun openSecuritySettings() {
        val opened = runCatching {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        }.isSuccess
        if (!opened) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                .onFailure { toast("打不开系统设置，请手动打开") }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
