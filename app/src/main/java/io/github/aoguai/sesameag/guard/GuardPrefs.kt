package io.github.aoguai.sesameag.guard

import android.content.Context
import android.content.SharedPreferences

/**
 * 守护状态偏好文件。
 *
 * 只保存「运行态」——上次重启时刻、重启次数、连续失败轮数、维护窗口；
 * 开关与节奏的真相在模型配置里（[AlipayGuardSettings]），这里不做第二份配置。
 */
internal object GuardPrefs {
    private const val PREFS_NAME = "sesame-ag-guard"

    fun open(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
