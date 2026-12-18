package cn.zly.threadline.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import cn.zly.threadline.AppDirs
import cn.zly.threadline.MainActivity
import cn.zly.threadline.log.TlLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 核心的前台服务：把 Rust 侧 `Services` 的装配与常驻交给系统托管。
 *
 * - 常驻通知实时摘要（在跑 / 总数）与「停止全部」动作；
 * - `START_STICKY`：进程被回收后由系统重建，`CoreRepository.start` 就绪后会调
 *   `startup_restore` 恢复已启用的会话与 `auto_start` 服务（A2/A4）。
 *
 * 装配顺序（与设计一致）：`TlApp` 装 Keystore 桥 → 这里 `init(dataDir)` → `subscribe`。
 */
class CoreService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForeground(NOTIFICATION_ID, buildNotification("隧道与本地端口由核心维持"))
        TlLog.i(TAG, "核心前台服务启动")
        // 数据目录落在 App 私有空间：卸载即删，且不需要任何存储权限。
        CoreRepository.start(AppDirs.dataDir(this).absolutePath)
        scope.launch {
            CoreRepository.state.collect { snapshot ->
                if (!snapshot.ready) return@collect
                val summary = summaryOf(snapshot)
                getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, buildNotification(summary))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            scope.launch {
                CoreRepository.stopAll()
                getSystemService(NotificationManager::class.java)?.notify(
                    NOTIFICATION_ID,
                    buildNotification(summaryOf(CoreRepository.state.value)),
                )
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        TlLog.i(TAG, "核心前台服务销毁")
        scope.cancel()
        super.onDestroy()
    }

    private fun summaryOf(snapshot: CoreSnapshot): String {
        val total = snapshot.tunnels.size
        if (total == 0) return "还没有导入服务"
        val running = snapshot.tunnels.count { it.state == "running" }
        return "正在运行 $running / $total 条服务"
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "核心运行状态", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Threadline 核心在后台维持 SSH 会话时显示"
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification(summary: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAll = PendingIntent.getService(
            this,
            1,
            Intent(this, CoreService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Threadline 正在运行")
            .setContentText(summary)
            // 小米（MIUI / HyperOS）默认只渲染标准视图、标准视图不显示 Actions；不加 BigTextStyle
            // 就没有展开箭头，「停止全部」永远出不来（实测 Android 16 / Redmi K70E，界面树无按钮也无箭头）。
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止全部", stopAll)
            .build()
    }

    companion object {
        private const val TAG = "Threadline"
        private const val CHANNEL_ID = "threadline.core"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP_ALL = "cn.zly.threadline.STOP_ALL"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CoreService::class.java),
            )
        }
    }
}
