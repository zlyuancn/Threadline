package cn.zly.threadline

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.zly.threadline.core.CoreRepository
import cn.zly.threadline.log.TlLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 真机自动化广播入口（仅 debug）。
 *
 * 无障碍通道（`ControlServer`）在 MIUI 上可能被系统收回授权，而 shell 的 `input` / `uiautomator`
 * 又被 `INJECT_EVENTS` 拦死；这里用显式广播直接驱动核心动作，结果写到
 * `files/automation-result.txt` 供 `run-as` 读取：
 * ```
 * adb shell am broadcast -n cn.zly.threadline/.DebugAutomationReceiver \
 *   --es action import --es file /data/user/0/cn.zly.threadline/files/pkg.tlmobile --es pass xxx
 * ```
 * 动作：`import` / `toggleServer`（按 name）/ `stopAll` / `dump`（核心状态快照）。
 * 只在 debug 包存在（`src/debug`），release 不包含。
 */
class DebugAutomationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.getStringExtra("action") ?: return
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val result = JSONObject().put("action", action)
            try {
                when (action) {
                    "import" -> {
                        val path = intent.getStringExtra("file") ?: error("missing file")
                        val pass = intent.getStringExtra("pass") ?: ""
                        val info = CoreRepository.applyBundle(File(path).readBytes(), pass)
                        result.put("ok", true)
                            .put("added", info.added.toInt())
                            .put("replaced", info.replaced.toInt())
                            .put("kept", info.kept.toInt())
                            .put("renamed", JSONArray(info.renamed))
                    }

                    "toggleServer" -> {
                        val name = intent.getStringExtra("name") ?: error("missing name")
                        val server = CoreRepository.state.value.servers.firstOrNull { it.name == name }
                            ?: error("server not found: $name")
                        CoreRepository.toggleServer(server.id)
                        result.put("ok", true).put("serverId", server.id)
                    }

                    "stopAll" -> {
                        val stopped = CoreRepository.stopAll()
                        result.put("ok", true).put("stopped", stopped)
                    }

                    "dump" -> {
                        val snapshot = CoreRepository.state.value
                        val servers = JSONArray()
                        snapshot.servers.forEach { server ->
                            servers.put(
                                JSONObject()
                                    .put("id", server.id)
                                    .put("name", server.name)
                                    .put("enabled", server.enabled)
                                    .put("sessionError", server.sessionError ?: "")
                            )
                        }
                        val tunnels = JSONArray()
                        snapshot.tunnels.forEach { tunnel ->
                            tunnels.put(
                                JSONObject()
                                    .put("id", tunnel.id)
                                    .put("name", tunnel.name)
                                    .put("localHost", tunnel.localHost)
                                    .put("localPort", tunnel.localPort.toInt())
                                    .put("state", tunnel.state)
                                    .put("inApp", tunnel.inApp)
                                    .put("autoStart", tunnel.autoStart)
                                    .put("lastError", tunnel.lastError ?: "")
                            )
                        }
                        result.put("ok", true)
                            .put("ready", snapshot.ready)
                            .put("error", snapshot.error ?: "")
                            .put("servers", servers)
                            .put("tunnels", tunnels)
                    }

                    else -> error("unknown action: $action")
                }
            } catch (t: Throwable) {
                result.put("ok", false).put("error", t.message ?: t.javaClass.simpleName)
                TlLog.w(TAG, "自动化命令失败：$action（${t.message}）")
            }
            runCatching {
                File(appContext.filesDir, "automation-result.txt").writeText(result.toString())
            }
            pending.finish()
        }
    }

    private companion object {
        const val TAG = "Threadline"
    }
}
