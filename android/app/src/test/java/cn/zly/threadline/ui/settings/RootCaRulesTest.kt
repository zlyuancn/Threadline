package cn.zly.threadline.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootCaRulesTest {

    @Test
    fun local_tls_termination_needs_ca() {
        assertTrue(RootCaRules.usesLocalTls("https", "home.example.com", "http"))
    }

    @Test
    fun passthrough_https_does_not_need_ca() {
        assertFalse(RootCaRules.usesLocalTls("https", "home.example.com", "https"))
    }

    @Test
    fun https_without_domain_falls_back_to_plain() {
        assertFalse(RootCaRules.usesLocalTls("https", "", "http"))
        assertFalse(RootCaRules.usesLocalTls("https", "   ", "http"))
    }

    @Test
    fun non_https_schemes_do_not_need_ca() {
        assertFalse(RootCaRules.usesLocalTls("http", "home.example.com", "http"))
        assertFalse(RootCaRules.usesLocalTls("tcp", "home.example.com", "http"))
        assertFalse(RootCaRules.usesLocalTls("rdp", "home.example.com", "http"))
        assertFalse(RootCaRules.usesLocalTls("ssh", "home.example.com", "http"))
    }

    @Test
    fun blank_remote_scheme_follows_core_default() {
        assertFalse(RootCaRules.usesLocalTls("https", "home.example.com", ""))
        assertTrue(RootCaRules.usesLocalTls("HTTPS", "Home.Example.com", " HTTP "))
    }

    @Test
    fun entry_shows_only_when_any_forward_uses_local_tls() {
        assertFalse(
            RootCaRules.needsInstallEntry(
                listOf(
                    RootCaCandidate("http", "", "http"),
                    RootCaCandidate("https", "home.example.com", "https"),
                ),
            ),
        )
        assertTrue(
            RootCaRules.needsInstallEntry(
                listOf(
                    RootCaCandidate("http", "", "http"),
                    RootCaCandidate("https", "home.example.com", "http"),
                ),
            ),
        )
    }
}
