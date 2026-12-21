package cn.zly.threadline.ui.forward

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForwardRulesTest {

    private fun input(
        serverId: String = "srv_home",
        name: String = "面板",
        scheme: String = "http",
        localPort: String = "8123",
        remoteHost: String = "192.168.1.20",
        remotePort: String = "80",
        domain: String = "",
        remoteScheme: String = "auto",
    ) = ForwardFormInput(serverId, name, scheme, localPort, remoteHost, remotePort, domain, remoteScheme)

    @Test
    fun parsePortAcceptsOnlyOneTo65535() {
        assertEquals(80, ForwardRules.parsePort("80"))
        assertEquals(65535, ForwardRules.parsePort(" 65535 "))
        assertNull(ForwardRules.parsePort("0"))
        assertNull(ForwardRules.parsePort("65536"))
        assertNull(ForwardRules.parsePort("-1"))
        assertNull(ForwardRules.parsePort("abc"))
        assertNull(ForwardRules.parsePort(""))
    }

    @Test
    fun httpDraftNeedsServerNameHostAndPorts() {
        assertNull(ForwardRules.validate(input()))
        assertEquals("请先选择所属服务器", ForwardRules.validate(input(serverId = "")))
        assertEquals("名称不能为空", ForwardRules.validate(input(name = "  ")))
        assertEquals("本地端口需为 1–65535 的整数", ForwardRules.validate(input(localPort = "0")))
        assertEquals("远端地址不能为空", ForwardRules.validate(input(remoteHost = "")))
        assertEquals("远端端口需为 1–65535 的整数", ForwardRules.validate(input(remotePort = "70000")))
    }

    @Test
    fun httpsRequiresDomainAndRemoteScheme() {
        assertEquals(
            "HTTPS 入口需要填写域名（写入本地证书 SAN，不需要能解析）",
            ForwardRules.validate(input(scheme = "https", domain = "", remoteScheme = "http")),
        )
        assertEquals(
            "请选择远端协议",
            ForwardRules.validate(input(scheme = "https", domain = "home.example.com", remoteScheme = "auto")),
        )
        assertNull(
            ForwardRules.validate(
                input(scheme = "https", domain = "home.example.com", remoteScheme = "http"),
            ),
        )
        assertNull(
            ForwardRules.validate(
                input(scheme = "https", domain = "home.example.com", remoteScheme = "https"),
            ),
        )
    }

    @Test
    fun unsupportedSchemeIsRejected() {
        assertEquals("不支持的协议：ftp", ForwardRules.validate(input(scheme = "ftp")))
    }

    @Test
    fun effectiveRemoteSchemeFollowsStoredOrDefaultsByScheme() {
        assertEquals("http", ForwardRules.effectiveRemoteScheme("https", "http"))
        assertEquals("https", ForwardRules.effectiveRemoteScheme("https", "https"))
        assertEquals("https", ForwardRules.effectiveRemoteScheme("https", ""))
        assertEquals("http", ForwardRules.effectiveRemoteScheme("http", ""))
    }
}
