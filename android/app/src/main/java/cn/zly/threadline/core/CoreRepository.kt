package cn.zly.threadline.core

import android.content.Context
import cn.zly.threadline.log.TlLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.tl_mobile.BundleAppliedInfo
import uniffi.tl_mobile.BundlePreviewInfo
import uniffi.tl_mobile.CoreListener
import uniffi.tl_mobile.EndpointSwitch
import uniffi.tl_mobile.ForwardDraft
import uniffi.tl_mobile.ServerInfo
import uniffi.tl_mobile.TunnelInfo
import uniffi.tl_mobile.createForward as coreCreateForward
import uniffi.tl_mobile.dataDir
import uniffi.tl_mobile.gatewayRootPem as coreGatewayRootPem
import uniffi.tl_mobile.listAppGroups
import uniffi.tl_mobile.listServers
import uniffi.tl_mobile.listTunnels
import uniffi.tl_mobile.removeForward as coreRemoveForward
import uniffi.tl_mobile.removeServer as coreRemoveServer
import uniffi.tl_mobile.setEndpointMode
import uniffi.tl_mobile.setServerEnabled
import uniffi.tl_mobile.startTunnel
import uniffi.tl_mobile.startupRestore
import uniffi.tl_mobile.stopTunnel
import uniffi.tl_mobile.subscribe
import uniffi.tl_mobile.updateForward as coreUpdateForward
import java.util.concurrent.atomic.AtomicBoolean

/** 网络位置：手机本地偏好（核心只在内存里记着，不落盘）。 */
enum class EndpointMode(val wire: String, val label: String) {
    Lan("lan", "内网"),
    Wan("wan", "外网");

    companion object {
        fun fromWire(wire: String?): EndpointMode = entries.firstOrNull { it.wire == wire } ?: Lan
    }
}

/**
 * 界面看到的整体状态。
 *
 * 全部数据都来自核心（`listServers` / `listTunnels`），UI 不读文件、不建 SSH 会话——
 * 这是设计里「手机只消费、状态由核心独占」的落点。
 */
data class CoreSnapshot(
    val ready: Boolean = false,
    val loading: Boolean = false,
    val servers: List<ServerInfo> = emptyList(),
    val tunnels: List<TunnelInfo> = emptyList(),
    /** 应用分组顺序（桌面端排好的清单）；没列到的组按首次出现排。 */
    val appGroups: List<String> = emptyList(),
    val endpointMode: EndpointMode = EndpointMode.Lan,
    val dataDir: String = "",
    val error: String? = null,
    val note: String? = null,
)

/**
 * 核心状态的唯一投影源。
 *
 * 生命周期：`TlApp` 调 [bind]（拿偏好存储）→ `CoreService` 调 [start]（`init` + 订阅）→
 * 之后所有变化由核心的 `changed()` 推送，这里整体重拉一次（不做增量，契约就这么定的）。
 */
object CoreRepository {

    private const val TAG = "Threadline"
    private const val PREFS = "threadline"
    private const val KEY_ENDPOINT_MODE = "endpoint_mode"

    /** 点磁贴后最多等多久让转发进入 `running`（超时就把原因展示给用户）。 */
    private const val READY_TIMEOUT_MS = 2500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CoreSnapshot())
    val state: StateFlow<CoreSnapshot> = _state.asStateFlow()

    private val started = AtomicBoolean(false)
    private val refreshing = AtomicBoolean(false)
    private var prefs: android.content.SharedPreferences? = null

    /** 把核心的 `changed()` 变成一次整体重拉。可能来自任意 Rust 工作线程。 */
    private val listener = object : CoreListener {
        override fun changed() = refresh()
    }

    fun bind(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val mode = EndpointMode.fromWire(prefs?.getString(KEY_ENDPOINT_MODE, null))
        _state.update { it.copy(endpointMode = mode) }
    }

    /** 本地网关根证书（PEM）；核心未就绪或 CA 不可用时返回 null。 */
    fun gatewayRootPem(): String? = runCatching { coreGatewayRootPem() }.getOrNull()

    /**
     * 起核心并订阅状态。**幂等**：重复调用只做一次；失败会把闸门放回去，允许下次重试
     * （典型失败：Keystore 桥没装好、数据目录不可写）。
     */
    fun start(dataDir: String) {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                // Kotlin 里 `init` 是软关键字，调用要用反引号。
                uniffi.tl_mobile.`init`(dataDir)
                // 位置是客户端偏好：核心只在内存里记，进程每次起来都要推一次。
                val mode = _state.value.endpointMode
                if (mode != EndpointMode.Lan) {
                    val switched = setEndpointMode(mode.wire)
                    _state.update { it.copy(note = switchNote(switched)) }
                }
                subscribe(listener)
                val snapshot = readCore(dataDir)
                _state.update {
                    it.copy(loading = false, ready = true, error = null).merge(snapshot)
                }
                TlLog.i(TAG, "核心就绪：${snapshot.servers.size} 台服务器 / ${snapshot.tunnels.size} 条服务")
                // 进程重启后按用户意图恢复：接上核心的状态广播桥，并拉起已启用的会话与
                // auto_start 服务（异步执行，首次连接超时不阻塞首屏）。
                runCatching { startupRestore() }
                    .onFailure { TlLog.w(TAG, "启动恢复没有起来：${describe(it)}") }
            } catch (e: Throwable) {
                started.set(false)
                _state.update {
                    it.copy(loading = false, ready = false, error = describe(e))
                }
                TlLog.e(TAG, "核心启动失败：${describe(e)}", e)
            }
        }
    }

    /** 重新拉一遍核心列表（`changed()` 与界面下拉/切位置后都会走到）。 */
    fun refresh() {
        if (!started.get() || !refreshing.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (_state.value.ready) {
                    val snapshot = readCore(_state.value.dataDir)
                    _state.update { it.merge(snapshot) }
                }
            } catch (e: Throwable) {
                TlLog.w(TAG, "刷新核心状态失败：${describe(e)}")
                _state.update { it.copy(error = describe(e)) }
            } finally {
                refreshing.set(false)
            }
        }
    }

    /**
     * 切内网 / 外网。位置先落本地（下次冷启动仍从这里推给核心），再让核心按新入口重连。
     * 核心还没就绪时只记偏好，下次启动生效。
     */
    fun switchEndpoint(mode: EndpointMode) {
        if (mode == _state.value.endpointMode) return
        _state.update { it.copy(endpointMode = mode, note = null) }
        prefs?.edit()?.putString(KEY_ENDPOINT_MODE, mode.wire)?.apply()
        if (!_state.value.ready) return
        scope.launch {
            try {
                val switched = setEndpointMode(mode.wire)
                val failed = if (switched.failures.isEmpty()) "" else "，失败 ${switched.failures.size} 条"
                TlLog.i(TAG, "切到「${mode.label}」：重连 ${switched.reconnected} 条$failed")
                _state.update { it.copy(note = switchNote(switched)) }
                refreshNow()
            } catch (e: Throwable) {
                TlLog.w(TAG, "切换网络位置到「${mode.label}」失败：${describe(e)}")
                _state.update { it.copy(error = describe(e)) }
            }
        }
    }

    /**
     * 单条服务启停。
     *
     * 导入后的服务器 `enabled=false`（A-27 不自动拨号）；核心拒绝在建会话前起转发，
     * 所以这里先把会话启用再启动，用户点「这条服务」就能连上，不用先去卡头开会话。
     */
    fun setTunnelRunning(id: String, running: Boolean) {
        scope.launch {
            try {
                if (running) {
                    val tunnel = _state.value.tunnels.firstOrNull { it.id == id }
                    val server = tunnel?.let { t ->
                        _state.value.servers.firstOrNull { it.id == t.serverId }
                    }
                    if (server != null && !server.enabled) {
                        try {
                            setServerEnabled(server.id, true)
                        } catch (e: Throwable) {
                            // 意图已落盘、keeper 在退避重试：界面要按核心真实状态（会话已启用）显示。
                            TlLog.w(TAG, "会话启用后首次连接失败：${server.id}（${describe(e)}）")
                            _state.update { it.copy(error = describe(e)) }
                            runCatching { refreshNow() }
                            return@launch
                        }
                    }
                    startTunnel(id)
                } else {
                    stopTunnel(id)
                }
                TlLog.i(TAG, "服务 ${if (running) "启动" else "停止"}：$id")
                refreshNow()
            } catch (e: Throwable) {
                TlLog.w(TAG, "服务 ${if (running) "启动" else "停止"}失败：$id（${describe(e)}）")
                _state.update { it.copy(error = describe(e)) }
                runCatching { refreshNow() }
            }
        }
    }

    /**
     * 隧道卡头的会话级开关（= 桌面「隧道」的启用开关）。
     *
     * 开：`setServerEnabled(true)` 落意图、建会话（核心连带恢复 `auto_start` 的转发），
     * 再把组内全部服务拉起（`start_tunnel` 幂等）；关：先停组内全部服务，再
     * `setServerEnabled(false)` 断开会话。这样导入后 `enabled=false` 的配置点一下就能用，
     * 组内每条服务也都会收到启停（A-05 / A-27）。
     */
    fun toggleServer(serverId: String) {
        val server = _state.value.servers.firstOrNull { it.id == serverId } ?: return
        val group = _state.value.tunnels.filter { it.serverId == serverId }
        val turnOn = !server.enabled
        scope.launch {
            try {
                if (turnOn) {
                    try {
                        setServerEnabled(serverId, true)
                    } catch (e: Throwable) {
                        // 启用意图已经落盘（keeper 会继续退避重试），只是第一次没连上：
                        // 刷新快照让开关保持「开」，别让用户以为没点上，下次点击才是关。
                        TlLog.w(TAG, "会话已启用，首次连接失败：$serverId（${describe(e)}）")
                        _state.update { it.copy(error = describe(e)) }
                        runCatching { refreshNow() }
                        return@launch
                    }
                    group.forEach { tunnel -> startTunnel(tunnel.id) }
                    TlLog.i(TAG, "会话启动：$serverId（${group.size} 条服务）")
                } else {
                    group.forEach { tunnel -> stopTunnel(tunnel.id) }
                    setServerEnabled(serverId, false)
                    TlLog.i(TAG, "会话停止：$serverId（${group.size} 条服务）")
                }
                refreshNow()
            } catch (e: Throwable) {
                TlLog.w(TAG, "会话开关失败：$serverId（${describe(e)}）")
                _state.update { it.copy(error = describe(e)) }
                runCatching { refreshNow() }
            }
        }
    }

    /**
     * 点应用磁贴后确保服务在跑：会话没开先开会话，再起这条服务，等它进入 `running`。
     *
     * 返回 null 表示可以打开内置浏览器；否则返回给用户看的原因（不静默失败）。
     * 必须从主线程之外调用（内部是阻塞式门面调用 + 轮询）。
     */
    suspend fun ensureRunning(tunnelId: String): String? = withContext(Dispatchers.IO) {
        try {
            val snapshot = _state.value
            val tunnel = snapshot.tunnels.firstOrNull { it.id == tunnelId }
                ?: return@withContext "服务不存在：$tunnelId"
            if (tunnel.state == "running") return@withContext null

            val server = snapshot.servers.firstOrNull { it.id == tunnel.serverId }
            if (server != null && !server.enabled) {
                try {
                    setServerEnabled(server.id, true)
                } catch (e: Throwable) {
                    TlLog.w(TAG, "打开应用前启用会话失败：${server.id}（${describe(e)}）")
                    runCatching { refreshNow() }
                    return@withContext describe(e)
                }
            }

            if (tunnel.state != "connecting") {
                try {
                    startTunnel(tunnelId)
                } catch (e: Throwable) {
                    TlLog.w(TAG, "打开应用前启动服务失败：$tunnelId（${describe(e)}）")
                    runCatching { refreshNow() }
                    return@withContext describe(e)
                }
            }

            // 监听任务在后台进入 running，轮询一小段时间等它就绪再打开浏览器。
            val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
            var last: TunnelInfo? = null
            while (true) {
                runCatching { refreshNow() }
                last = _state.value.tunnels.firstOrNull { it.id == tunnelId }
                when (last?.state) {
                    "running" -> return@withContext null
                    "error", "needs_trust" -> {
                        return@withContext last?.lastError ?: "服务没有就绪（${last?.state}）"
                    }
                }
                if (System.currentTimeMillis() >= deadline) break
                delay(100)
            }
            last?.lastError ?: "服务还没就绪（${last?.state ?: "未知"}）"
        } catch (e: Throwable) {
            TlLog.w(TAG, "打开应用失败：$tunnelId（${describe(e)}）")
            describe(e)
        }
    }

    /**
     * 通知栏「停止全部」：停掉所有在跑的服务并关掉已启用的会话。
     *
     * 返回停掉的服务器条数（用于日志）。尽力而为：单条失败不阻断其余条目。
     */
    suspend fun stopAll(): Int = withContext(Dispatchers.IO) {
        var stopped = 0
        try {
            val snapshot = _state.value
            for (tunnel in snapshot.tunnels) {
                if (tunnel.state != "stopped") {
                    runCatching { stopTunnel(tunnel.id) }
                }
            }
            for (server in snapshot.servers) {
                if (server.enabled) {
                    runCatching { setServerEnabled(server.id, false) }
                    stopped++
                }
            }
            runCatching { refreshNow() }
            TlLog.i(TAG, "通知栏停止全部：停了 $stopped 个会话")
        } catch (e: Throwable) {
            TlLog.w(TAG, "停止全部失败：${describe(e)}")
            _state.update { it.copy(error = describe(e)) }
        }
        stopped
    }

    /**
     * 解除导入：删掉一台服务器，连同它名下的服务与只被它引用的本地凭据。
     *
     * 删除不可撤销（二次确认在界面层）。
     */
    fun removeServer(serverId: String) {
        scope.launch {
            try {
                coreRemoveServer(serverId)
                TlLog.i(TAG, "解除导入：$serverId")
                refreshNow()
            } catch (e: Throwable) {
                TlLog.w(TAG, "解除导入失败：$serverId（${describe(e)}）")
                _state.update { it.copy(error = describe(e)) }
                runCatching { refreshNow() }
            }
        }
    }

    /** 在已有服务器下新建一条应用转发；失败把核心原文抛给表单展示。 */
    suspend fun createForward(draft: ForwardDraft): String = withContext(Dispatchers.IO) {
        try {
            coreCreateForward(draft).also { id ->
                TlLog.i(TAG, "新建应用转发：${draft.name}（$id）")
                refreshNow()
            }
        } catch (e: Throwable) {
            TlLog.w(TAG, "新建应用转发失败：${draft.name}（${describe(e)}）")
            throw e
        }
    }

    /** 编辑一条应用转发；核心会按配置变化停掉在跑监听并回到 stopped。 */
    suspend fun updateForward(id: String, draft: ForwardDraft) = withContext(Dispatchers.IO) {
        try {
            coreUpdateForward(id, draft)
            TlLog.i(TAG, "更新应用转发：${draft.name}（$id）")
            refreshNow()
        } catch (e: Throwable) {
            TlLog.w(TAG, "更新应用转发失败：$id（${describe(e)}）")
            throw e
        }
    }

    /** 删除一条应用转发（不动服务器与其它服务）。 */
    suspend fun removeForward(id: String) = withContext(Dispatchers.IO) {
        try {
            coreRemoveForward(id)
            TlLog.i(TAG, "删除应用转发：$id")
            refreshNow()
        } catch (e: Throwable) {
            TlLog.w(TAG, "删除应用转发失败：$id（${describe(e)}）")
            throw e
        }
    }

    fun clearNote() {
        _state.update { it.copy(note = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /**
     * 解开配置包并算差异（**只读**，不落盘）。
     *
     * 解密与合并都在核心：口令规范化、包格式、作用域替换各只有一份实现。
     * 这里只负责挪到 IO 线程——Argon2id 在手机上要几百毫秒，放主线程会卡界面。
     */
    suspend fun previewBundle(bytes: ByteArray, passphrase: String): BundlePreviewInfo =
        withContext(Dispatchers.IO) {
            try {
                uniffi.tl_mobile.previewBundle(bytes, passphrase)
            } catch (e: Throwable) {
                // 错的只是包/口令；日志里只记结论，不记口令本身。
                TlLog.w(TAG, "配置包预览失败：${describe(e)}")
                throw e
            }
        }

    /** 确认后落盘。成功后核心自己会推 `changed()`，列表随之重拉。 */
    suspend fun applyBundle(bytes: ByteArray, passphrase: String): BundleAppliedInfo =
        withContext(Dispatchers.IO) {
            try {
                uniffi.tl_mobile.applyBundle(bytes, passphrase).also {
                    TlLog.i(
                        TAG,
                        "配置包落盘：新增 ${it.added} / 覆盖 ${it.replaced} / 保留 ${it.kept}",
                    )
                }
            } catch (e: Throwable) {
                TlLog.w(TAG, "配置包落盘失败：${describe(e)}")
                throw e
            }
        }

    /**
     * 从电脑给的局域网地址取配置包（扫码通道）。
     *
     * 所有判据都在核心：只认私网 IPv4、路径 `/s/…`、5 秒超时、4 MB 上限、
     * 只收 `application/octet-stream`、开头必须是 `TLMB`。这里只挪到 IO 线程。
     */
    suspend fun fetchShareBundle(address: String): ByteArray =
        withContext(Dispatchers.IO) {
            try {
                uniffi.tl_mobile.fetchShareBundle(address).also {
                    // 地址带一次性 token，绝不进日志（与核心同一红线）。
                    TlLog.i(TAG, "局域网取包成功：${it.size} 字节")
                }
            } catch (e: Throwable) {
                TlLog.w(TAG, "局域网取包失败：${describe(e)}")
                throw e
            }
        }

    private suspend fun refreshNow() {
        val snapshot = readCore(_state.value.dataDir)
        _state.update { it.merge(snapshot) }
    }

    private fun CoreSnapshot.merge(snapshot: CoreSnapshot): CoreSnapshot = copy(
        servers = snapshot.servers,
        tunnels = snapshot.tunnels,
        appGroups = snapshot.appGroups,
        dataDir = snapshot.dataDir,
    )

    /** 读列表；核心有什么就显示什么，没有就是空列表（不再注入演示数据）。 */
    private suspend fun readCore(dataDir: String): CoreSnapshot = withContext(Dispatchers.IO) {
        val servers = listServers()
        val tunnels = listTunnels()
        val appGroups = listAppGroups().sortedBy { it.order }.map { it.name }
        val dir = runCatching { dataDir() }.getOrDefault(dataDir)
        CoreSnapshot(servers = servers, tunnels = tunnels, appGroups = appGroups, dataDir = dir)
    }

    private fun switchNote(switched: EndpointSwitch): String? {
        if (switched.failures.isEmpty()) return null
        return "有 ${switched.failures.size} 条没换过来：${switched.failures.joinToString("；")}"
    }

    private fun describe(e: Throwable): String =
        e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
