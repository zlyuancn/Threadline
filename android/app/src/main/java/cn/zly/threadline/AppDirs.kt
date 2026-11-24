package cn.zly.threadline

import android.content.Context
import java.io.File

/**
 * App 私有目录的唯一口径。
 *
 * 核心的数据目录原来是 `CoreService` 里就地拼的 `filesDir/core`；App 侧日志、日志页与导出
 * 也要用同一个路径，散着写迟早会分叉（一处 `core`、一处 `core/logs`）。
 *
 * 注意：这些目录都在 App 私有空间，卸载即删，不需要任何存储权限。
 */
object AppDirs {

    /** 核心数据目录：`servers.json` / `tunnels.json` / `credentials.dat` 与 `logs/`。 */
    fun dataDir(context: Context): File = File(context.filesDir, "core")

    /** 日志目录：核心写 `core-*.log`，App 写 `mobile-*.log`（与桌面同一布局）。 */
    fun logsDir(context: Context): File = File(dataDir(context), "logs")

    /** 导出日志的落点：`cacheDir` 可随时清理，经 FileProvider 分享出去。 */
    fun exportDir(context: Context): File = File(context.cacheDir, "log-export")
}
