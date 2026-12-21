package cn.zly.threadline.ui.settings

/**
 * 「安装本地根证书」入口的显示规则（纯件，可跑 JVM 单测）。
 *
 * 与核心 `entry_mode` 对齐：只有 `scheme=https`、实际远端协议为 `http`（本地 TLS 终止）且带域名的转发
 * 才会在回环入口终止 TLS；这时 Chrome 等第三方 App 访问 `https://127.0.0.x` 才需要系统信任核心的根。
 * 内置 WebView 自行验链，不依赖这个入口。
 */
data class RootCaCandidate(
    val scheme: String,
    val domain: String,
    val remoteScheme: String,
)

object RootCaRules {

    /**
     * 该转发是否存在本地 TLS 终止入口（第三方 App 访问 https 回环时需要装根）。
     *
     * 远端协议缺省推导与核心 `effective_remote_scheme` 一致：显式 `http`/`https` 优先，
     * 否则 `scheme=https` 按 `https`，其余按 `http`。
     */
    fun usesLocalTls(scheme: String, domain: String, remoteScheme: String): Boolean {
        val s = scheme.trim().lowercase()
        val r = remoteScheme.trim().lowercase()
        val effectiveRemote = if (r == "http" || r == "https") r else if (s == "https") "https" else "http"
        return s == "https" && effectiveRemote == "http" && domain.isNotBlank()
    }

    /** 只有至少一条本地 TLS 终止转发时才显示安装入口。 */
    fun needsInstallEntry(candidates: List<RootCaCandidate>): Boolean =
        candidates.any { usesLocalTls(it.scheme, it.domain, it.remoteScheme) }
}
