package io.github.aoguai.sesameag.guard

import android.content.Context
import io.github.aoguai.sesameag.util.CommandUtil
import io.github.aoguai.sesameag.util.Log
import kotlinx.coroutines.CancellationException

/**
 * 模块自身的系统级保活白名单（Root 通道）。
 *
 * 常驻前台服务只能把进程抬到前台优先级，MIUI / HyperOS 的省电策略仍可能按「后台耗电」清理。
 * 这里在守护开关打开时，用 Root 把模块同步进系统的几份白名单：
 *  - Doze 白名单：熄屏打盹时不被冻结，精确闹钟照常触发；
 *  - RUN_IN_BACKGROUND / START_FOREGROUND 允许：系统不拦截后台运行与前台服务启动；
 *  - SYNC 后台策略：不因省电策略被限制；
 *  - MIUI 自启动（AppOps 10021）：部分 MIUI / HyperOS 版本用它记录自启动授权。
 * 全部为尽力而为，失败只记日志，不影响守护主流程。
 */
object GuardWhitelist {
    private const val TAG = "GuardWhitelist"

    /** 依次下发白名单命令，返回是否至少有一条成功。 */
    suspend fun apply(context: Context): Boolean {
        val pkg = context.packageName
        val commands = listOf(
            "dumpsys deviceidle whitelist +$pkg",
            "cmd appops set $pkg RUN_IN_BACKGROUND allow",
            "cmd appops set $pkg START_FOREGROUND allow",
            "cmd appops set $pkg 10021 allow",
            "am set-standby-bucket $pkg active",
        )
        var anySuccess = false
        for (command in commands) {
            val output = try {
                CommandUtil.executeCommand(context, command)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "白名单命令执行异常: $command", t)
                null
            }
            if (output != null) {
                anySuccess = true
                Log.keepalive(TAG, "已下发 $command")
            } else {
                Log.keepaliveError(TAG, "白名单命令失败（命令通道不可用）: $command", null)
            }
        }
        Log.keepalive(TAG, "保活白名单同步完成：成功=$anySuccess")
        return anySuccess
    }
}
