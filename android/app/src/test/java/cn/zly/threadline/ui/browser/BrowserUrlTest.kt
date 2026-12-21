package cn.zly.threadline.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserUrlTest {

    @Test
    fun httpEntryIsBuiltFromLocalAddressAndOpenPath() {
        assertEquals(
            "http://127.0.0.2:8123",
            BrowserUrl.entryUrl("http", "127.0.0.2", 8123, ""),
        )
        assertEquals(
            "http://127.0.0.3:9300/admin",
            BrowserUrl.entryUrl("http", "127.0.0.3", 9300, "/admin"),
        )
        assertEquals(
            "http://127.0.0.3:9300/admin",
            BrowserUrl.entryUrl("HTTP", "127.0.0.3", 9300, "admin"),
        )
    }

    @Test
    fun nonWebEntriesAreRejectedWithAReason() {
        assertNull(BrowserUrl.entryUrl("tcp", "127.0.0.2", 2222, ""))
        assertNull(BrowserUrl.unsupportedReason("http"))
        assertNotNull(BrowserUrl.unsupportedReason("ssh"))
        assertNotNull(BrowserUrl.unsupportedReason("rdp"))
    }

    @Test
    fun httpsEntryIsBuiltFromLocalAddress() {
        assertEquals(
            "https://127.0.0.2:8443",
            BrowserUrl.entryUrl("https", "127.0.0.2", 8443, ""),
        )
        assertEquals(
            "https://127.0.0.3:443/admin",
            BrowserUrl.entryUrl("HTTPS", "127.0.0.3", 443, "admin"),
        )
        assertNull(BrowserUrl.unsupportedReason("https"))
    }
}
