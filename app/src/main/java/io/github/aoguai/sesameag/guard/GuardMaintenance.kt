package io.github.aoguai.sesameag.guard

import android.content.Context

/**
 * 守护的维护窗口。
 *
 * 上游在做「不可被打断」的进程级操作（如 `StorageBackup.restore` 先 force-stop 目标应用再装快照）时，
 * 会开一个窗口；窗口内守护不探测、不重启，避免把刚被有意停掉的目标应用又拉起来。
 *
 * 窗口只写在运行态偏好里并带过期时间：调用方中途崩溃也不会让守护永久静默。
 */
object GuardMaintenance {
    private const val TAG = "GuardMaintenance"
    private const val KEY_UNTIL = "maintenance_until"
    private const val KEY_REASON = "maintenance_reason"

    /** 默认窗口：覆盖一次完整备份恢复的最长耗时。 */
    const val DEFAULT_WINDOW_MS = 15 * 60_000L

    fun begin(context: Context, reason: String, durationMs: Long = DEFAULT_WINDOW_MS) {
        val until = System.currentTimeMillis() + durationMs.coerceAtLeast(0L)
        GuardPrefs.open(context).edit()
            .putLong(KEY_UNTIL, until)
            .putString(KEY_REASON, reason)
            .commit()
        io.github.aoguai.sesameag.util.Log.keepalive(TAG, "维护窗口已开启：$reason，至 $until")
    }

    fun end(context: Context) {
        GuardPrefs.open(context).edit()
            .remove(KEY_UNTIL)
            .remove(KEY_REASON)
            .commit()
        io.github.aoguai.sesameag.util.Log.keepalive(TAG, "维护窗口已结束")
    }

    /** 是否处于维护窗口内；过期即视为结束并顺手清掉记录。 */
    fun active(context: Context): Boolean {
        val until = GuardPrefs.open(context).getLong(KEY_UNTIL, 0L)
        if (until <= 0L) return false
        if (System.currentTimeMillis() < until) return true
        end(context)
        return false
    }

    fun reason(context: Context): String =
        GuardPrefs.open(context).getString(KEY_REASON, null).orEmpty()
}
