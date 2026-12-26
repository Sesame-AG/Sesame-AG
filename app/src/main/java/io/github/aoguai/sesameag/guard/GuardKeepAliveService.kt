package io.github.aoguai.sesameag.guard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.aoguai.sesameag.R
import io.github.aoguai.sesameag.ui.MainActivity
import io.github.aoguai.sesameag.util.Log

/**
 * 模块常驻前台服务。
 *
 * 进程守护的失活检查依赖系统闹钟唤醒模块进程，但 MIUI / HyperOS 的「神隐模式」会在熄屏后
 * 直接冻结、清理普通后台进程，闹钟广播因此被延后甚至丢弃。这里用一个常驻前台服务把模块进程
 * 提升到前台优先级：只要守护开关打开，服务就一直挂着；用户划掉任务列表也不退出（START_STICKY
 * + onTaskRemoved 不自杀），被系统回收后由系统重建。
 *
 * 注意：这与 [io.github.aoguai.sesameag.service.CommandService] 的 START_NOT_STICKY 策略相反，
 * 两者职责不同——命令服务只服务前台交互，守护服务只为失活检查续命。
 */
class GuardKeepAliveService : Service() {

    companion object {
        private const val TAG = "GuardKeepAliveService"
        private const val CHANNEL_ID = "sesame_guard_keepalive"
        private const val LEGACY_CHANNEL_ID = "mods_guard_keepalive"
        private const val CHANNEL_NAME = "Sesame-AG 常驻服务"
        private const val NOTIFICATION_ID = 1002

        /** 启动常驻服务；前台限制或通知权限缺失等场景下静默失败，不打断调用方。 */
        @JvmStatic
        fun start(context: Context) {
            try {
                val intent = Intent(context, GuardKeepAliveService::class.java)
                ContextCompat.startForegroundService(context.applicationContext, intent)
            } catch (t: Throwable) {
                Log.keepaliveError(TAG, "启动常驻服务失败（可能被前台服务限制拦截）", t)
            }
        }

        @JvmStatic
        fun stop(context: Context) {
            runCatching { context.applicationContext.stopService(Intent(context, GuardKeepAliveService::class.java)) }
                .onFailure { Log.printStackTrace(TAG, "停止常驻服务失败", it) }
        }

        /** 守护开关为开时确保常驻服务在跑，关闭时收回。 */
        @JvmStatic
        fun syncWithConfig(context: Context, enabled: Boolean) {
            if (enabled) start(context) else stop(context)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannelIfNeeded()
        startForeground(NOTIFICATION_ID, buildNotification())
        Log.keepalive(TAG, "常驻服务已启动，进程进入前台优先级")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 被系统回收后由系统重建，重建后仍按时钟链路继续守护
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 用户划掉任务列表时保持常驻，避免守护链路整体失效
        Log.keepalive(TAG, "任务被划掉，常驻服务继续运行")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        Log.keepalive(TAG, "常驻服务已停止")
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannelIfNeeded() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        // 渠道改名后旧 id 会一直挂在系统通知设置里，这里顺手清掉历史条目。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
                .onSuccess { Log.keepalive(TAG, "已删除旧守护渠道：$LEGACY_CHANNEL_ID") }
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "保持模块进程存活，避免系统在熄屏后冻结守护链路"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setContentTitle("Sesame-AG 守护中")
        .setContentText("进程守护常驻运行，请勿清理后台")
        .setSmallIcon(R.drawable.ic_notification_small)
        .setContentIntent(openAppIntent())
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setShowWhen(false)
        .setOngoing(true)
        .setSilent(true)
        .build()

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
