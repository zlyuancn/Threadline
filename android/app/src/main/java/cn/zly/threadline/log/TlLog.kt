package cn.zly.threadline.log

import android.util.Log
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicReference

/**
 * App 侧日志：一行同时写 `mobile-YYYY-MM-DD.log` 与 logcat。
 *
 * 时序：`TlApp.onCreate` 调 [init]（比任何 Activity / Service 都早），
 * 之后 `CoreService` / `CoreRepository` / `LogScreen` 都用这里的入口。
 *
 * 两条纪律（与核心同一口径）：
 * - **写失败一律吞掉**：日志是旁路，不能反过来坏 App；logcat 那条仍然会出来。
 * - **不记敏感信息**：口令、凭据明文、分享 token 永不入日志。
 */
object TlLog {

    private val logsDir = AtomicReference<File?>(null)
    private val lastCleanup = AtomicReference<LocalDate?>(null)

    /** 装上日志目录并清一次 7 天前的文件；可重复调用（只改目录）。 */
    fun init(dir: File) {
        logsDir.set(dir)
        cleanup(LocalDate.now())
    }

    fun i(tag: String, message: String) = write(Log.INFO, tag, message, null)

    fun w(tag: String, message: String) = write(Log.WARN, tag, message, null)

    fun e(tag: String, message: String, throwable: Throwable? = null) =
        write(Log.ERROR, tag, message, throwable)

    /**
     * 写一行。`@Synchronized` 是为了让同一天的文件追加串行：
     * 每天几十行，锁的代价可以忽略，换来的是不会交叉出半行。
     */
    @Synchronized
    private fun write(priority: Int, tag: String, message: String, throwable: Throwable?) {
        when (priority) {
            Log.ERROR -> Log.e(tag, message, throwable)
            Log.WARN -> Log.w(tag, message, throwable)
            else -> Log.i(tag, message)
        }

        val dir = logsDir.get() ?: return
        val now = LocalDateTime.now()
        // 跨天时顺手清一次过期文件：长期不杀进程也不会把日志堆到 7 天以上。
        cleanup(now.toLocalDate())

        val text = if (throwable == null) {
            "[$tag] $message"
        } else {
            "[$tag] $message\n${throwable.stackTraceToString().trimEnd()}"
        }
        LogFiles.appendLine(dir, now, text)
    }

    private fun cleanup(today: LocalDate) {
        if (lastCleanup.get() == today) return
        val dir = logsDir.get() ?: return
        lastCleanup.set(today)
        runCatching { LogFiles.cleanup(dir, today) }
    }
}
