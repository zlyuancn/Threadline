package cn.zly.threadline.ui.forward

/**
 * 应用转发表单的纯规则（不 import Android / UniFFI，可跑 JVM 单测）。
 *
 * 真正的判定（名称重复、端口冲突、协议与远端协议组合、域名格式）仍在核心模型；
 * 这里只做表单层的必填 / 端口数值检查，避免明显无效的输入白跑一次核心调用。
 */
data class ForwardFormInput(
    val serverId: String,
    val name: String,
    val scheme: String,
    val localPort: String,
    val remoteHost: String,
    val remotePort: String,
    val domain: String,
    val remoteScheme: String,
)

object ForwardRules {

    val SCHEMES = listOf("http", "https", "tcp", "rdp", "ssh")

    fun schemeLabel(scheme: String): String = when (scheme) {
        "http" -> "网页（HTTP）"
        "https" -> "加密网页（HTTPS）"
        "tcp" -> "端口转发（TCP）"
        "rdp" -> "远程桌面（RDP）"
        "ssh" -> "SSH 端口（SSH）"
        else -> scheme
    }

    fun parsePort(raw: String): Int? {
        val n = raw.trim().toIntOrNull() ?: return null
        return n.takeIf { it in 1..65535 }
    }

    /** 界面回填时用的实际远端协议：显式配置优先，否则由 `scheme` 推导。 */
    fun effectiveRemoteScheme(tunnelScheme: String, stored: String): String = when {
        stored == "http" || stored == "https" -> stored
        tunnelScheme == "https" -> "https"
        else -> "http"
    }

    /** 返回第一条可读错误；全部通过返回 null。 */
    fun validate(input: ForwardFormInput): String? {
        val scheme = input.scheme.trim().lowercase()
        if (input.serverId.isBlank()) return "请先选择所属服务器"
        if (input.name.trim().isEmpty()) return "名称不能为空"
        if (input.name.trim().length > 80) return "名称最多 80 个字符"
        if (!SCHEMES.contains(scheme)) return "不支持的协议：${input.scheme}"
        if (parsePort(input.localPort) == null) return "本地端口需为 1–65535 的整数"
        if (input.remoteHost.trim().isEmpty()) return "远端地址不能为空"
        if (parsePort(input.remotePort) == null) return "远端端口需为 1–65535 的整数"
        if (scheme == "https") {
            if (input.domain.trim().isEmpty()) {
                return "HTTPS 入口需要填写域名（写入本地证书 SAN，不需要能解析）"
            }
            if (input.remoteScheme != "http" && input.remoteScheme != "https") {
                return "请选择远端协议"
            }
        }
        return null
    }
}
