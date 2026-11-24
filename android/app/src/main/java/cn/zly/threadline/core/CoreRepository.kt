package cn.zly.threadline.core

import android.content.Context
import cn.zly.threadline.BuildConfig
import cn.zly.threadline.log.TlLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import uniffi.tl_mobile.ServerInfo
import uniffi.tl_mobile.TunnelInfo
import uniffi.tl_mobile.dataDir
import uniffi.tl_mobile.listServers
import uniffi.tl_mobile.listTunnels
import uniffi.tl_mobile.setEndpointMode
import uniffi.tl_mobile.startTunnel
import uniffi.tl_mobile.stopTunnel
import uniffi.tl_mobile.subscribe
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
    val endpointMode: EndpointMode = EndpointMode.Lan,
    val dataDir: String = "",
    /** 当前列表是不是演示数据（只有 debug 且核心还没有任何配置时才为 true）。 */
    val demo: Boolean = false,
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

    /** 单条服务启停。 */
    fun setTunnelRunning(id: String, running: Boolean) {
        scope.launch {
            try {
                if (running) startTunnel(id) else stopTunnel(id)
                TlLog.i(TAG, "服务 ${if (running) "启动" else "停止"}：$id")
                refreshNow()
            } catch (e: Throwable) {
                TlLog.w(TAG, "服务 ${if (running) "启动" else "停止"}失败：$id（${describe(e)}）")
                _state.update { it.copy(error = describe(e)) }
            }
        }
    }

    /**
     * 隧道卡上那把「总开关」：组内全部在跑就全停，否则全起。
     *
     * 门面目前没有「会话总开关」这个接口（A2 才接会话级管理），这里先按组内服务逐条映射，
     * **不是**假装能用的按钮——每一次点击都真的调到了核心。
     */
    fun toggleServer(serverId: String) {
        val group = _state.value.tunnels.filter { it.serverId == serverId }
        if (group.isEmpty()) return
        val allRunning = group.all { it.state == "running" }
        scope.launch {
            try {
                group.forEach { tunnel ->
                    if (allRunning) stopTunnel(tunnel.id) else startTunnel(tunnel.id)
                }
                TlLog.i(TAG, "会话批量${if (allRunning) "停止" else "启动"}：$serverId（${group.size} 条）")
                refreshNow()
            } catch (e: Throwable) {
                TlLog.w(TAG, "会话批量启停失败：$serverId（${describe(e)}）")
                _state.update { it.copy(error = describe(e)) }
            }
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
        dataDir = snapshot.dataDir,
        demo = snapshot.demo,
    )

    /** 读列表；debug 包且核心一片空白时，用演示数据把界面形态撑起来。 */
    private suspend fun readCore(dataDir: String): CoreSnapshot = withContext(Dispatchers.IO) {
        val servers = listServers()
        val tunnels = listTunnels()
        val dir = runCatching { dataDir() }.getOrDefault(dataDir)
        if (BuildConfig.DEBUG && servers.isEmpty() && tunnels.isEmpty()) {
            // 演示数据只在 debug 出现，界面上会明确标注；release 必须拿到空列表。
            CoreSnapshot(
                servers = DemoData.servers(),
                tunnels = DemoData.tunnels(),
                dataDir = dir,
                demo = true,
            )
        } else {
            CoreSnapshot(servers = servers, tunnels = tunnels, dataDir = dir, demo = false)
        }
    }

    private fun switchNote(switched: EndpointSwitch): String? {
        if (switched.failures.isEmpty()) return null
        return "有 ${switched.failures.size} 条没换过来：${switched.failures.joinToString("；")}"
    }

    private fun describe(e: Throwable): String =
        e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
