package cn.zly.threadline.log

import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 日志来源：核心（Rust 的 tracing）与 App（Kotlin）。 */
enum class LogKind(val label: String) {
    Core("核心"),
    Mobile("App"),
}

/**
 * 日志文件的纯规则：命名、形状白名单、7 天保留、追加写、尾部读取、合并导出。
 *
 * **不 import 任何 Android 类**（只用 java.io / java.time）：这些规则能跑 JVM 单测，
 * 与 Context、logcat、Compose 都无关。Android 那两件事（logcat、目录初始化）在 `TlLog`。
 *
 * 与桌面同一口径：`core-YYYY-MM-DD.log` / 本地日期 / 保留 7 个自然日 / 读尾部 256 KB /
 * 导出一份 txt（核心在前、App 在后，单文件超 4 MB 截断）。
 */
object LogFiles {

    const val CORE_PREFIX = "core-"
    const val MOBILE_PREFIX = "mobile-"
    const val SUFFIX = ".log"

    /** 保留最近多少个自然日（含今天），与桌面 `logging::KEEP_DAYS` 一致。 */
    const val KEEP_DAYS = 7L

    /** 每次只读文件尾部这么多字节：日志没有体积上限，3 秒轮询不能是 O(文件大小)。 */
    const val TAIL_BYTES = 256 * 1024

    /** 导出时单个文件的读取上限。 */
    const val EXPORT_MAX_BYTES = 4L * 1024 * 1024

    const val DEFAULT_LINES = 200
    const val MAX_LINES = 2000

    private val STAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val EXPORT_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private val NAME_PATTERN = Regex("^(core|mobile)-(\\d{4})-(\\d{2})-(\\d{2})\\.log$")

    /** 名字是不是本模块认得的日志（定宽日期 + 两个前缀之一，不含任何路径分隔符）。 */
    fun kindOf(name: String): LogKind? {
        val match = NAME_PATTERN.matchEntire(name) ?: return null
        return if (match.groupValues[1] == "core") LogKind.Core else LogKind.Mobile
    }

    fun dateOf(name: String): LocalDate? {
        val match = NAME_PATTERN.matchEntire(name) ?: return null
        return runCatching {
            LocalDate.of(
                match.groupValues[2].toInt(),
                match.groupValues[3].toInt(),
                match.groupValues[4].toInt(),
            )
        }.getOrNull()
    }

    fun name(kind: LogKind, date: LocalDate): String {
        val prefix = if (kind == LogKind.Core) CORE_PREFIX else MOBILE_PREFIX
        return prefix + date.toString() + SUFFIX
    }

    /** 日志行首的时间戳：`2026-11-24 13:05:12`（本地时间）。 */
    fun stamp(now: LocalDateTime = LocalDateTime.now()): String = now.format(STAMP_FORMAT)

    /** 目录里该来源的日志文件，**旧 → 新**；形状不认识的一律忽略。 */
    fun files(dir: File, kind: LogKind): List<File> =
        (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && kindOf(it.name) == kind && dateOf(it.name) != null }
            .sortedBy { dateOf(it.name) }

    /** 该来源的文件名，**新 → 旧**（界面下拉的顺序）。 */
    fun names(dir: File, kind: LogKind): List<String> =
        files(dir, kind).map { it.name }.reversed()

    /** 文件标签：今天 / MM-DD / 跨年用完整日期。 */
    fun label(name: String, today: LocalDate = LocalDate.now()): String {
        val date = dateOf(name) ?: return name
        return when {
            date == today -> "今天"
            date.year == today.year -> "%02d-%02d".format(date.monthValue, date.dayOfMonth)
            else -> date.toString()
        }
    }

    /** 删除超过保留期的日志；返回真正删掉的文件名。 */
    fun cleanup(
        dir: File,
        today: LocalDate = LocalDate.now(),
        keepDays: Long = KEEP_DAYS,
    ): List<String> =
        (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && kindOf(it.name) != null }
            .filter { file ->
                val date = dateOf(file.name) ?: return@filter false
                // 未来日期（时钟回拨）不删，与桌面 `expired_files` 同判据。
                ChronoUnit.DAYS.between(date, today) >= keepDays
            }
            .mapNotNull { file -> file.name.takeIf { file.delete() } }

    /**
     * 追加一行到当天的 App 日志。
     *
     * 任何 IO 失败都返回 false、绝不抛：日志是旁路，坏了不能反过来坏 App。
     */
    fun appendLine(dir: File, now: LocalDateTime, message: String): Boolean {
        return try {
            if (!dir.isDirectory && !dir.mkdirs()) return false
            val file = File(dir, name(LogKind.Mobile, now.toLocalDate()))
            file.appendText("${stamp(now)} $message\n", StandardCharsets.UTF_8)
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * 读文件尾部（最多 [TAIL_BYTES]）再取最后 [lines] 行；名字不认识或读失败返回空。
     *
     * 名字必须过形状白名单：界面/导出只在这一个目录里拼路径，不接受任意文件名。
     */
    fun tail(dir: File, name: String, lines: Int = DEFAULT_LINES): List<String> {
        if (kindOf(name) == null) return emptyList()
        val file = File(dir, name)
        if (!file.isFile) return emptyList()
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                val start = (length - TAIL_BYTES).coerceAtLeast(0L)
                raf.seek(start)
                val buffer = ByteArray((length - start).toInt())
                raf.readFully(buffer)
                var text = String(buffer, StandardCharsets.UTF_8)
                if (start > 0) {
                    // 从中间截断的第一行可能是半行，丢掉；找不到换行说明尾部只有半行。
                    val cut = text.indexOf('\n')
                    text = if (cut >= 0) text.substring(cut + 1) else ""
                }
                text.lines()
                    .filter { it.isNotEmpty() }
                    .takeLast(lines.coerceIn(1, MAX_LINES))
            }
        } catch (_: IOException) {
            emptyList()
        }
    }

    fun exportName(now: LocalDateTime = LocalDateTime.now()): String =
        "threadline-logs-${now.format(EXPORT_FORMAT)}.txt"

    /**
     * 合并全部保留日志成一个 txt：核心（旧→新）在前，App（旧→新）在后，
     * 每段前一行 `===== 文件名 =====`。
     *
     * 返回写进去的段数；一份日志都没有时**不建文件**、返回 0（界面上报「没有可导出的日志」）。
     */
    fun export(dir: File, dest: File, maxBytes: Long = EXPORT_MAX_BYTES): Int {
        val sections = files(dir, LogKind.Core) + files(dir, LogKind.Mobile)
        if (sections.isEmpty()) return 0
        dest.parentFile?.mkdirs()
        dest.bufferedWriter(StandardCharsets.UTF_8).use { out ->
            sections.forEachIndexed { index, file ->
                if (index > 0) out.write("\n")
                out.write("===== ${file.name} =====\n")
                writeLimited(out, file, maxBytes)
            }
        }
        return sections.size
    }

    private fun writeLimited(out: BufferedWriter, file: File, maxBytes: Long) {
        if (file.length() <= maxBytes) {
            file.bufferedReader(StandardCharsets.UTF_8).use { it.copyTo(out) }
            return
        }
        // 不用 InputStreamReader 的 readNBytes：那是 Java 9 API，minSdk 26 上没有。
        val buffer = ByteArray(maxBytes.toInt())
        var read = 0
        file.inputStream().use { input ->
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n <= 0) break
                read += n
            }
        }
        out.write(String(buffer, 0, read, StandardCharsets.UTF_8))
        out.write("\n（已截断：超过 4 MB，只保留开头部分）\n")
    }
}
