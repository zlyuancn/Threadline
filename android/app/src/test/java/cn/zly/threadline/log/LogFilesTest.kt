package cn.zly.threadline.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 日志纯件的规则测试（JVM，不需要设备 / 模拟器）。
 *
 * 这些规则与桌面同一口径：本地日期文件名、形状白名单、7 天保留、尾部读取、
 * 合并顺序与 4 MB 截断。界面与 logcat 不在这里测。
 */
class LogFilesTest {

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("tl-log-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun write(dir: File, name: String, text: String) {
        File(dir, name).writeText(text)
    }

    @Test
    fun namesAreLocalDated() {
        val day = LocalDate.of(2026, 11, 24)
        assertEquals("core-2026-11-24.log", LogFiles.name(LogKind.Core, day))
        assertEquals("mobile-2026-11-24.log", LogFiles.name(LogKind.Mobile, day))
        assertEquals("core-2026-01-05.log", LogFiles.name(LogKind.Core, LocalDate.of(2026, 1, 5)))
    }

    @Test
    fun onlyDatedKnownNamesAreAccepted() {
        assertEquals(LogKind.Core, LogFiles.kindOf("core-2026-11-24.log"))
        assertEquals(LogKind.Mobile, LogFiles.kindOf("mobile-2026-11-24.log"))
        // 桌面的 agent.log 与轮转后缀、非定宽日期、路径、空名都不认。
        listOf(
            "agent.log",
            "agent.log.1",
            "core-2026-1-5.log",
            "core-broken.log",
            "core-2026-11-24.log.1",
            "../core-2026-11-24.log",
            "mobile/2026-11-24.log",
            "",
        ).forEach { name ->
            assertNull("不该认这个名字：$name", LogFiles.kindOf(name))
        }
        assertNull(LogFiles.dateOf("core-2026-99-99.log"))
    }

    @Test
    fun cleanupKeepsTheLastSevenDays() = withTempDir { dir ->
        val today = LocalDate.of(2026, 11, 24)
        (17..25).forEach { day ->
            write(dir, LogFiles.name(LogKind.Core, LocalDate.of(2026, 11, day)), "x\n")
        }
        write(dir, "agent.log", "别人的日志\n")
        write(dir, "core-broken.log", "形状不对\n")

        val removed = LogFiles.cleanup(dir, today)

        assertEquals(listOf("core-2026-11-17.log"), removed)
        assertFalse(File(dir, "core-2026-11-17.log").exists())
        assertTrue(File(dir, "core-2026-11-18.log").exists())
        assertTrue(File(dir, "core-2026-11-24.log").exists())
        assertTrue("非本模块的文件不碰", File(dir, "agent.log").exists())
        assertTrue(File(dir, "core-broken.log").exists())
    }

    @Test
    fun futureDatedFilesAreNotDeleted() = withTempDir { dir ->
        write(dir, "core-2027-01-01.log", "时钟回拨\n")
        assertTrue(LogFiles.cleanup(dir, LocalDate.of(2026, 11, 24)).isEmpty())
    }

    @Test
    fun appendLineWritesTodaysFileWithLocalStamp() = withTempDir { dir ->
        val now = LocalDateTime.of(2026, 11, 24, 13, 5, 12)
        assertTrue(LogFiles.appendLine(dir, now, "[Threadline] 核心就绪"))

        val file = File(dir, "mobile-2026-11-24.log")
        assertTrue("当天的文件要生成", file.exists())
        val text = file.readText()
        assertTrue(text, text.startsWith("2026-11-24 13:05:12 [Threadline] 核心就绪"))
    }

    @Test
    fun tailReturnsOnlyTheLastLines() = withTempDir { dir ->
        val name = "core-2026-11-24.log"
        val text = (1..300).joinToString("\n") { "line $it" } + "\n"
        write(dir, name, text)

        val tail = LogFiles.tail(dir, name, lines = 200)

        assertEquals(200, tail.size)
        assertEquals("line 101", tail.first())
        assertEquals("line 300", tail.last())
    }

    @Test
    fun tailDoesNotEmitAHalfFirstLine() = withTempDir { dir ->
        val name = "core-2026-11-24.log"
        // 每行 ~100 字节、共 3000 行，超过 256 KB 尾部窗口，保证从中间截断。
        val line = "2026-11-24 13:05:12 " + "x".repeat(80) + "\n"
        File(dir, name).writeText(line.repeat(4000))

        val tail = LogFiles.tail(dir, name, lines = 5)

        assertEquals(5, tail.size)
        tail.forEach { assertTrue("每行都应是完整行：$it", it.startsWith("2026-11-24 13:05:12 xxx")) }
    }

    @Test
    fun tailIgnoresUnknownOrTraversalNames() = withTempDir { dir ->
        write(dir, "agent.log", "secret\n")
        assertTrue(LogFiles.tail(dir, "agent.log").isEmpty())
        assertTrue(LogFiles.tail(dir, "../core-2026-11-24.log").isEmpty())
    }

    @Test
    fun exportOrdersCoreThenMobile() = withTempDir { dir ->
        write(dir, "core-2026-11-23.log", "core 23\n")
        write(dir, "core-2026-11-24.log", "core 24\n")
        write(dir, "mobile-2026-11-24.log", "mobile 24\n")
        write(dir, "agent.log", "not ours\n")

        val dest = File(dir, "out-export.txt")
        assertEquals(3, LogFiles.export(dir, dest))

        val text = dest.readText()
        val core23 = text.indexOf("===== core-2026-11-23.log =====")
        val core24 = text.indexOf("===== core-2026-11-24.log =====")
        val mobile = text.indexOf("===== mobile-2026-11-24.log =====")
        assertTrue("核心日志按日期升序：$text", core23 in 0 until core24)
        assertTrue("App 日志排在核心之后：$text", core24 < mobile)
        assertFalse("别人的日志不混进来：$text", text.contains("not ours"))
    }

    @Test
    fun exportTruncatesOversizedSections() = withTempDir { dir ->
        write(dir, "mobile-2026-11-24.log", "y".repeat(5000))

        val dest = File(dir, "out-export.txt")
        assertEquals(1, LogFiles.export(dir, dest, maxBytes = 1000))

        val text = dest.readText()
        assertTrue("超过上限要截断并标注：$text", text.contains("已截断"))
        assertTrue("只保留开头部分：${text.length}", text.length < 2000)
    }

    @Test
    fun exportWithNoLogsDoesNotCreateAFile() = withTempDir { dir ->
        val dest = File(dir, "out-export.txt")
        assertEquals(0, LogFiles.export(dir, dest))
        assertFalse("没有日志时不能产生空文件", dest.exists())
    }

    @Test
    fun exportNameHasTimestampShape() {
        val name = LogFiles.exportName(LocalDateTime.of(2026, 11, 24, 13, 5, 12))
        assertEquals("threadline-logs-20261124-130512.txt", name)
    }
}
