package io.github.aoguai.sesameag.guard

import android.content.Context
import android.os.PowerManager

/**
 * 进程守护的执行条件判定。
 *
 * 当前只提供一种条件：仅在熄屏时执行。条件不满足时本轮只记录跳过，不做重启，
 * 避免在亮屏使用期间把目标进程杀掉。
 *
 * 读取失败一律按「条件满足」处理：读不到屏幕状态时宁可不拦，避免守护在异常机型上被永久静默。
 */
object GuardConditions {

    /** 返回未满足条件的中文描述；全部满足或未设置条件时返回 null。 */
    @JvmStatic
    fun unmetReason(context: Context, config: AlipayGuardConfig): String? {
        if (!config.hasConditions) return null
        if (config.requireScreenOff && isScreenOn(context) == true) {
            return "屏幕未熄灭"
        }
        return null
    }

    /** 屏幕是否亮着（可交互）；读取失败返回 null。 */
    @JvmStatic
    fun isScreenOn(context: Context): Boolean? {
        val appContext = context.applicationContext ?: context
        return runCatching {
            (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive
        }.getOrNull()
    }
}
