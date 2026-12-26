package io.github.aoguai.sesameag

import android.app.Application
import android.content.Context
import io.github.aoguai.sesameag.ui.theme.ThemeManager
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.ToastUtil

/**
 * 芝麻粒应用主类
 *
 * 负责应用初始化
 */
class SesameApplication : Application() {

    companion object {
        const val PREFERENCES_KEY = "sesame-ag"
        var hasPermissions: Boolean = false
        @JvmStatic
        @Volatile
        var appContext: Context? = null
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        ToastUtil.init(this)
        io.github.aoguai.sesameag.storage.PrivateStorage.initialize(this)
        Log.init(this)
        io.github.aoguai.sesameag.util.ModuleDiagnostics.event("application", "created")
        ThemeManager.init(this)
        // 进程守护：进程启动时按已持久化的生效值恢复失活检查调度；
        // 开机 / 时间变更 / 换包后的恢复统一由上游 ScheduleReconcileReceiver 触发，此处只补进程冷启动一条。
        runCatching { io.github.aoguai.sesameag.guard.AlipayGuardScheduler.ensureScheduled(this) }
            .onFailure { Log.printStackTrace("SesameApplication", "恢复进程守护调度失败", it) }
    }
}
