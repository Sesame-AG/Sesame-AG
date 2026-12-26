package io.github.aoguai.sesameag.guard

import android.content.Context
import io.github.aoguai.sesameag.data.General
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.HookReadyChecker
import io.github.aoguai.sesameag.hook.keepalive.PersistentLaunchPolicy
import io.github.aoguai.sesameag.hook.keepalive.SystemWakeScheduler
import io.github.aoguai.sesameag.util.CommandUtil
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 进程的失活检测与重启。
 *
 * 失活判定复用上游统一的目标就绪探测 [HookReadyChecker]（向目标应用发 HOOK_READY 广播），
 * 拉起复用上游唯一的拉起实现 [SystemWakeScheduler.launchTargetApp]。本类只保留守护自己的业务判断：
 * 失活阈值、观察期、维护窗口与「是否允许前台拉起」的前置校验。
 */
object AlipayProcessGuard {
    private const val TAG = "AlipayProcessGuard"

    /**
     * 两次重启之间的最小间隔不在此单独判定：失活重启由 [POST_RESTART_GRACE_MS] 观察期拦截，
     * 定时重启要求距上次重启不小于配置周期（最短 15 分钟），两者都严格大于 3 分钟，
     * 因此原先的 3 分钟节流分支永远不可达，已移除；重启节奏统一由调用方判定。
     */
    private const val PROBE_TIMEOUT_MS = 1_200L

    /** 单轮失活判定内的探测次数：任意一次回包即视为存活，避免后台放行抖动误判 */
    private const val PROBE_ATTEMPTS = 2
    private const val PROBE_RETRY_DELAY_MS = 500L

    /** 连续多少轮探测都失败才允许判定失活，避免「刚就绪又被判死」的反复重启 */
    const val FAIL_STREAK_THRESHOLD = 3

    /** 重启成功后的一段观察期，期间即使探测失败也不再次重启 */
    private const val POST_RESTART_GRACE_MS = 8 * 60_000L
    private const val FORCE_STOP_SETTLE_MS = 700L
    private const val KEY_LAST_RESTART = "last_restart_at"
    private const val KEY_RESTART_COUNT = "restart_count"
    private const val KEY_LAST_READY = "last_ready_at"
    private const val KEY_FAIL_STREAK = "fail_streak"

    private fun prefs(context: Context) = GuardPrefs.open(context)

    @JvmStatic
    fun lastRestartAt(context: Context): Long = prefs(context).getLong(KEY_LAST_RESTART, 0L)

    @JvmStatic
    fun restartCount(context: Context): Int = prefs(context).getInt(KEY_RESTART_COUNT, 0)

    /** 把「上次重启时刻」重置为当前时间，用于开启定时重启时建立计时基线，避免立即触发一次重启。 */
    @JvmStatic
    fun markBaseline(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_RESTART, System.currentTimeMillis()).apply()
    }

    @JvmStatic
    fun lastReadyAt(context: Context): Long = prefs(context).getLong(KEY_LAST_READY, 0L)

    /** 重启成功、Hook 重新就绪后记录时间，作为观察期基线。 */
    @JvmStatic
    fun markReady(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_READY, System.currentTimeMillis()).commit()
    }

    /** 是否处于「刚重启完成」的观察期内。 */
    @JvmStatic
    fun inPostRestartGrace(context: Context): Boolean {
        // 以「最近一次重启」与「最近一次就绪」中较晚者为基线：重启后即使还没等到回包，
        // 也不会因为基线过旧而立刻被再次判死重启。
        val baseline = maxOf(lastReadyAt(context), lastRestartAt(context))
        if (baseline <= 0L) return false
        return System.currentTimeMillis() - baseline < POST_RESTART_GRACE_MS
    }

    @JvmStatic
    fun failStreak(context: Context): Int = prefs(context).getInt(KEY_FAIL_STREAK, 0)

    @JvmStatic
    fun bumpFailStreak(context: Context): Int {
        val next = failStreak(context) + 1
        prefs(context).edit().putInt(KEY_FAIL_STREAK, next).commit()
        return next
    }

    @JvmStatic
    fun resetFailStreak(context: Context) {
        if (failStreak(context) == 0) return
        prefs(context).edit().putInt(KEY_FAIL_STREAK, 0).commit()
    }

    /** Hook 侧是否有回包，用于判断进程内的模块是否仍然工作。 */
    @JvmStatic
    suspend fun isAlive(context: Context, timeoutMs: Long = PROBE_TIMEOUT_MS): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                HookReadyChecker.probe(context, "", timeoutMs).replied
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "进程失活探测异常", t)
                false
            }
        }
    }

    /**
     * 带重试的存活判定。
     *
     * 判定顺序为「先看进程、再看 Hook」：pidof 查不到进程才是真失活；进程在、Hook 广播只是
     * 没回包（后台冻结 / 广播被延迟）时按存活处理，避免刚就绪又被判死导致反复重启。
     */
    @JvmStatic
    suspend fun isAliveWithRetry(context: Context): Boolean {
        val processRunning = isProcessRunning(context)
        if (processRunning == false) {
            Log.keepalive(TAG, "目标进程不存在（pidof 无输出）")
            return false
        }
        repeat(PROBE_ATTEMPTS) { attempt ->
            if (isAlive(context)) {
                ensureReadyMarked(context)
                return true
            }
            if (attempt < PROBE_ATTEMPTS - 1) delay(PROBE_RETRY_DELAY_MS)
        }
        if (processRunning == true) {
            Log.keepalive(TAG, "进程存在但 Hook 无回包（可能处于后台冻结），按存活处理，不重启")
            return true
        }
        return false
    }

    /** 进程是否存在；命令通道不可用时返回 null（判定为未知，交给 Hook 探测兜底）。 */
    private suspend fun isProcessRunning(context: Context): Boolean? {
        val output = try {
            CommandUtil.executeCommand(context, "pidof ${General.PACKAGE_NAME}")
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            null
        }
        if (output == null) return null
        val text = output.trim()
        return when {
            text.isEmpty() -> false
            text.any { it.isDigit() } -> true
            else -> null
        }
    }

    /** 重启后第一次确认已就绪时补记就绪时间，让观察期从「真正恢复」起算。 */
    private fun ensureReadyMarked(context: Context) {
        if (lastReadyAt(context) < lastRestartAt(context)) {
            markReady(context)
        }
    }

    /**
     * 重启的前置条件：维护窗口内不动手，基础设置不允许前台拉起时也不动手。
     *
     * @return null 表示允许，否则返回拒绝原因（写入守护日志）
     */
    @JvmStatic
    fun restartBlockedReason(context: Context): String? {
        if (GuardMaintenance.active(context)) {
            return "处于维护窗口（${GuardMaintenance.reason(context)}）"
        }
        val userId = AccountSessionCoordinator.currentUserId() ?: UserMap.currentUid
        if (!PersistentLaunchPolicy.isForegroundLaunchEnabled(userId)) {
            return "基础设置未允许「系统调度前台拉起目标应用」或当前账号不可执行"
        }
        return null
    }

    /**
     * 结束进程并重新拉起，随后立即返回（不阻塞等待 Hook 就绪）。
     *
     * @param reason 触发原因，写入守护日志用于区分「失活重启」与「定时重启」
     * @param forceStop 是否先结束进程；为 false 时只下发拉起命令
     * @return 已成功下发结束与拉起命令返回 true
     */
    @JvmStatic
    suspend fun restart(
        context: Context,
        reason: String,
        forceStop: Boolean = true,
    ): Boolean = withContext(Dispatchers.IO) {
        val blocked = restartBlockedReason(context)
        if (blocked != null) {
            Log.keepalive(TAG, "跳过重启（$blocked）：$reason")
            return@withContext false
        }
        val now = System.currentTimeMillis()

        Log.keepalive(TAG, "检测到进程异常，开始重启：$reason")
        if (forceStop) {
            val stopResult = try {
                CommandUtil.executeCommand(context, "am force-stop --user 0 ${General.PACKAGE_NAME}")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "结束进程失败", t)
                null
            }
            if (stopResult == null) {
                Log.keepaliveError(TAG, "结束进程失败：Root 或 Shizuku 命令通道不可用", null)
                return@withContext false
            }
            Log.keepalive(TAG, "已结束进程，准备重新拉起")
        } else {
            Log.keepalive(TAG, "已关闭「重启前先结束进程」，直接下发拉起命令")
        }

        prefs(context).edit()
            .putLong(KEY_LAST_RESTART, now)
            .putInt(KEY_RESTART_COUNT, restartCount(context) + 1)
            .commit()

        delay(FORCE_STOP_SETTLE_MS)

        // 拉起统一走上游 SystemWakeScheduler.launchTargetApp，与持久调度的定向启动同一份实现。
        val launched = runCatching { SystemWakeScheduler.launchTargetApp(context) }
            .onFailure { Log.printStackTrace(TAG, "拉起进程失败", it) }
            .getOrDefault(false)
        if (!launched) {
            Log.keepaliveError(TAG, "拉起进程失败：命令通道不可用或找不到启动组件", null)
            return@withContext false
        }
        Log.keepalive(TAG, "已下发拉起命令（累计重启 ${restartCount(context)} 次），就绪由下一次检查确认，不在此阻塞等待")
        // 广播内不再长等待：拉起后立即返回，避免 goAsync 超过广播时限触发 ANR 并占住本进程广播队列；
        // 是否真正恢复由下一次定时检查（isAliveWithRetry）确认，观察期内不会重复重启。
        resetFailStreak(context)
        true
    }
}
