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

/**
 * 核心的前台服务：把 Rust 侧 `Services` 的装配与常驻交给系统托管。
 *
 * A1.4 只做「起得来、装得上、状态能被界面投影」；常驻通知的实时摘要、Doze 引导、
 * 进程被杀恢复属于 A4，这里先把通道与前台身份立住。
 *
 * 装配顺序（与设计一致）：`TlApp` 装 Keystore 桥 → 这里 `init(dataDir)` → `subscribe`。
 */
class CoreService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        TlLog.i(TAG, "核心前台服务启动")
        // 数据目录落在 App 私有空间：卸载即删，且不需要任何存储权限。
        CoreRepository.start(AppDirs.dataDir(this).absolutePath)
    }

    override fun onDestroy() {
        TlLog.i(TAG, "核心前台服务销毁")
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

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

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Threadline 正在运行")
            .setContentText("隧道与本地端口由核心维持")
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val TAG = "Threadline"
        private const val CHANNEL_ID = "threadline.core"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, CoreService::class.java),
            )
        }
    }
}
