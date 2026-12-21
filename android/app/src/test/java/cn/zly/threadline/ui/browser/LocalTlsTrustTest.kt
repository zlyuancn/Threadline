package cn.zly.threadline.ui.browser

import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTlsTrustTest {

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("tls/$name")) { "missing tls/$name" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private fun cert(name: String): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(resource(name).toByteArray(Charsets.UTF_8)))
            as X509Certificate

    @Test
    fun loopbackPoolHostRules() {
        assertTrue(LocalTlsTrust.isLoopbackPoolHost("127.0.0.1"))
        assertTrue(LocalTlsTrust.isLoopbackPoolHost("127.0.0.2"))
        assertTrue(LocalTlsTrust.isLoopbackPoolHost("127.0.0.254"))
        assertFalse(LocalTlsTrust.isLoopbackPoolHost("127.0.0.0"))
        assertFalse(LocalTlsTrust.isLoopbackPoolHost("127.0.0.255"))
        assertFalse(LocalTlsTrust.isLoopbackPoolHost("127.0.1.1"))
        assertFalse(LocalTlsTrust.isLoopbackPoolHost("10.0.0.1"))
        assertFalse(LocalTlsTrust.isLoopbackPoolHost("localhost"))
        assertFalse(LocalTlsTrust.isLoopbackPoolHost(""))
    }

    @Test
    fun fromPemRejectsEmptyAndGarbage() {
        assertNull(LocalTlsTrust.fromPem(null))
        assertNull(LocalTlsTrust.fromPem(""))
        assertNull(LocalTlsTrust.fromPem("not a certificate"))
    }

    @Test
    fun trustsLeafSignedByGatewayRootForMatchingLoopbackAddress() {
        val trust = LocalTlsTrust.fromPem(resource("root.crt"))
        assertNotNull(trust)
        val leaf = cert("leaf.crt")
        assertTrue(
            "由网关根签发、SAN 含 127.0.0.2 的叶子应放行",
            trust!!.shouldProceed("127.0.0.2", LocalTlsTrust.SSL_UNTRUSTED, leaf),
        )
    }

    @Test
    fun rejectsNonUntrustedErrorsAndWrongHosts() {
        val trust = LocalTlsTrust.fromPem(resource("root.crt"))!!
        val leaf = cert("leaf.crt")
        assertFalse(
            "过期 / 域名不匹配等其它错误一律拒绝",
            trust.shouldProceed("127.0.0.2", LocalTlsTrust.SSL_UNTRUSTED + 1, leaf),
        )
        assertFalse(
            "SAN 不含 127.0.0.3",
            trust.shouldProceed("127.0.0.3", LocalTlsTrust.SSL_UNTRUSTED, leaf),
        )
        assertFalse(
            "非回环池地址",
            trust.shouldProceed("10.0.0.2", LocalTlsTrust.SSL_UNTRUSTED, leaf),
        )
    }

    @Test
    fun rejectsLeafSignedByAnotherRoot() {
        val trust = LocalTlsTrust.fromPem(resource("root.crt"))!!
        val rogueLeaf = cert("rogueleaf.crt")
        assertFalse(
            "同名但由别的根签发的叶子不能放行",
            trust.shouldProceed("127.0.0.2", LocalTlsTrust.SSL_UNTRUSTED, rogueLeaf),
        )
    }

    @Test
    fun missingLeafOrRootNeverProceeds() {
        val trust = LocalTlsTrust.fromPem(resource("root.crt"))!!
        assertFalse(trust.shouldProceed("127.0.0.2", LocalTlsTrust.SSL_UNTRUSTED, null))
        assertNull(LocalTlsTrust.fromPem("garbage"))
    }
}
