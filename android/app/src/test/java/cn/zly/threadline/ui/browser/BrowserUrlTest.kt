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
    fun nonHttpEntriesAreRejectedWithAReason() {
        assertNull(BrowserUrl.entryUrl("https", "127.0.0.2", 443, ""))
        assertNull(BrowserUrl.entryUrl("tcp", "127.0.0.2", 2222, ""))
        assertNull(BrowserUrl.unsupportedReason("http"))
        assertNotNull(BrowserUrl.unsupportedReason("https"))
        assertNotNull(BrowserUrl.unsupportedReason("ssh"))
    }
}
