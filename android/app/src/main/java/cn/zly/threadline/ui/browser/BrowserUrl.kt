package cn.zly.threadline.ui.browser

/**
 * 内置浏览器入口地址的纯规则（不 import 任何 Android 类，可跑 JVM 单测）。
 *
 * 与设计一致：直接加载真实 TCP 地址 `http://127.0.0.x:port`，不做请求代理；
 * `open_path` 只在首次加载时拼进地址，之后由 WebView 自己导航。
 */
object BrowserUrl {

    /**
     * 这条服务能不能在手机内置浏览器里打开；能则返回入口地址，不能返回 null。
     *
     * 入口地址就是 `local_host:local_port`：`http` 直通、`https` 走核心的本地 TLS 终止
     * （远端 http）或透传（远端 https，证书不匹配属预期）；tcp/rdp/ssh 不是网页服务。
     */
    fun entryUrl(scheme: String, host: String, port: Int, openPath: String): String? {
        val normalized = scheme.trim().lowercase()
        if (normalized != "http" && normalized != "https") return null
        val path = normalizePath(openPath)
        return "$normalized://$host:$port$path"
    }

    /** 打不开时给用户看的原因（能打开时返回 null）。 */
    fun unsupportedReason(scheme: String): String? = when (scheme.trim().lowercase()) {
        "http", "https" -> null
        else -> "这不是网页服务（${scheme.trim()}），不能在浏览器里打开"
    }

    /** `open_path` 归一成以 `/` 开头（空串保持空）；核心已归一，这里防手写配置带歪。 */
    fun normalizePath(openPath: String): String {
        val trimmed = openPath.trim()
        return when {
            trimmed.isEmpty() -> ""
            trimmed.startsWith("/") -> trimmed
            else -> "/$trimmed"
        }
    }
}
