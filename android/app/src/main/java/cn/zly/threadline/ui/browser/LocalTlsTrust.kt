package cn.zly.threadline.ui.browser

import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date

/**
 * 内置浏览器对「本地 TLS 终止」叶子证书的信任判定（纯 JVM 逻辑，可跑单测）。
 *
 * 本地网关根是核心首次启动时生成、用 Keystore 封存私钥的**运行时**证书，没法静态
 * 打包进 `network_security_config`；WebView 报 SSL 错误时，这里用核心导出的根证书
 * 亲自验一遍：只放行「回环入口地址 + 仅未受信任错误 + 叶子确实由这张根签发且 SAN 含该 IP」。
 */
class LocalTlsTrust private constructor(private val root: X509Certificate?) {

    /**
     * WebView 报证书错误时是否允许继续加载。
     *
     * [primaryError] 用 `SslError.getPrimaryError()` 的数值（纯件不引 Android 类）；
     * 只接受「签发者不受信任」，过期、域名不匹配等错误一律拒绝。
     */
    fun shouldProceed(host: String, primaryError: Int, leaf: X509Certificate?): Boolean {
        if (primaryError != SSL_UNTRUSTED) return false
        if (!isLoopbackPoolHost(host)) return false
        val root = root ?: return false
        if (leaf == null) return false
        return runCatching {
            if (!isSelfSignedCa(root)) return false
            if (leaf.issuerX500Principal != root.subjectX500Principal) return false
            leaf.checkValidity(Date())
            root.checkValidity(Date())
            leaf.verify(root.publicKey)
            hasIpSan(leaf, host)
        }.getOrDefault(false)
    }

    companion object {
        /** 与 `android.net.http.SslError.SSL_UNTRUSTED` 同值。 */
        const val SSL_UNTRUSTED = 3

        /** 解析核心导出的根证书 PEM；空串 / 解析失败返回 null（此时一律不放行）。 */
        fun fromPem(pem: String?): LocalTlsTrust? {
            val text = pem?.trim().orEmpty()
            if (text.isEmpty()) return null
            val cert = runCatching {
                CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
                    as X509Certificate
            }.getOrNull() ?: return null
            return LocalTlsTrust(cert)
        }

        /** 转发入口池：`127.0.0.1`–`127.0.0.254`（与核心回环池一致）。 */
        fun isLoopbackPoolHost(host: String): Boolean {
            val parts = host.trim().split('.')
            if (parts.size != 4) return false
            val nums = parts.map { it.toIntOrNull() ?: return false }
            return nums[0] == 127 && nums[1] == 0 && nums[2] == 0 && nums[3] in 1..254
        }

        private fun isSelfSignedCa(root: X509Certificate): Boolean =
            root.basicConstraints >= 0 &&
                root.subjectX500Principal == root.issuerX500Principal &&
                runCatching { root.verify(root.publicKey) }.isSuccess

        private fun hasIpSan(leaf: X509Certificate, host: String): Boolean {
            val expected = InetAddress.getByName(host).address
            val sans = leaf.subjectAlternativeNames ?: return false
            for (entry in sans) {
                val type = entry.getOrNull(0) as? Int ?: continue
                if (type != 7) continue // 7 = iPAddress
                when (val value = entry.getOrNull(1)) {
                    is ByteArray -> if (value.contentEquals(expected)) return true
                    is String -> if (value == host) return true
                }
            }
            return false
        }
    }
}
