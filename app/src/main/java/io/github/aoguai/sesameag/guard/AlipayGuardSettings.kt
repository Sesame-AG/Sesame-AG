package io.github.aoguai.sesameag.guard

import android.content.Context
import io.github.aoguai.sesameag.data.Config
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.task.guard.AlipayGuard
import io.github.aoguai.sesameag.util.Files

/**
 * 进程守护的运行时配置。
 *
 * 配置来源为模型字段（[AlipayGuard]），模块进程可随时读取；为避免接收器冷启动时模型尚未初始化，
 * 同时把生效值持久化到 SharedPreferences，供后台定时检查使用。
 */
data class AlipayGuardConfig(
    val enabled: Boolean = false,
    val autoRestart: Boolean = true,
    val forceStopBeforeRestart: Boolean = true,
    val checkIntervalSec: Int = 30,
    val periodicRestart: Boolean = false,
    val periodicRestartMinutes: Int = 120,
    val requireScreenOff: Boolean = false,
) {
    val checkIntervalMs: Long
        get() = checkIntervalSec.coerceIn(10, 3600) * 1000L

    val periodicRestartMs: Long
        get() = periodicRestartMinutes.coerceIn(15, 1440) * 60_000L

    /** 是否设置了任一执行条件。 */
    val hasConditions: Boolean
        get() = requireScreenOff
}

object AlipayGuardSettings {
    const val MODEL_CODE = "AlipayGuard"

    private const val KEY_ENABLED = "enabled"
    private const val KEY_AUTO_RESTART = "auto_restart"
    private const val KEY_FORCE_STOP = "force_stop"
    private const val KEY_CHECK_INTERVAL_SEC = "check_interval_sec"
    private const val KEY_PERIODIC_RESTART = "periodic_restart"
    private const val KEY_PERIODIC_MINUTES = "periodic_minutes"
    private const val KEY_REQUIRE_SCREEN_OFF = "require_screen_off"

    private fun prefs(context: Context) = GuardPrefs.open(context)

    /** 从已加载的配置模型中读取守护配置；模型尚未初始化时返回 null。 */
    @JvmStatic
    fun readFromConfig(): AlipayGuardConfig? {
        val fields = Config.INSTANCE.getModelFieldsMap()[MODEL_CODE] ?: return null
        val enabled = (fields["enable"] as? BooleanModelField)?.value ?: return null
        return AlipayGuardConfig(
            enabled = enabled,
            autoRestart = (fields[AlipayGuard.autoRestartAfterDead.code] as? BooleanModelField)?.value
                ?: AlipayGuard.autoRestartAfterDead.value
                ?: true,
            forceStopBeforeRestart = (fields[AlipayGuard.forceStopBeforeRestart.code] as? BooleanModelField)?.value
                ?: AlipayGuard.forceStopBeforeRestart.value
                ?: true,
            checkIntervalSec = (fields[AlipayGuard.checkIntervalSec.code] as? IntegerModelField)?.value
                ?: AlipayGuard.checkIntervalSec.value
                ?: 30,
            periodicRestart = (fields[AlipayGuard.periodicRestartEnabled.code] as? BooleanModelField)?.value
                ?: AlipayGuard.periodicRestartEnabled.value
                ?: false,
            periodicRestartMinutes = (fields[AlipayGuard.periodicRestartMinutes.code] as? IntegerModelField)?.value
                ?: AlipayGuard.periodicRestartMinutes.value
                ?: 120,
            requireScreenOff = (fields[AlipayGuard.requireScreenOff.code] as? BooleanModelField)?.value
                ?: AlipayGuard.requireScreenOff.value
                ?: false,
        )
    }

    @JvmStatic
    fun persisted(context: Context): AlipayGuardConfig {
        val p = prefs(context)
        return AlipayGuardConfig(
            enabled = p.getBoolean(KEY_ENABLED, false),
            autoRestart = p.getBoolean(KEY_AUTO_RESTART, true),
            forceStopBeforeRestart = p.getBoolean(KEY_FORCE_STOP, true),
            checkIntervalSec = p.getInt(KEY_CHECK_INTERVAL_SEC, 30),
            periodicRestart = p.getBoolean(KEY_PERIODIC_RESTART, false),
            periodicRestartMinutes = p.getInt(KEY_PERIODIC_MINUTES, 120),
            requireScreenOff = p.getBoolean(KEY_REQUIRE_SCREEN_OFF, false),
        )
    }

    @JvmStatic
    fun persist(context: Context, config: AlipayGuardConfig) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putBoolean(KEY_AUTO_RESTART, config.autoRestart)
            .putBoolean(KEY_FORCE_STOP, config.forceStopBeforeRestart)
            .putInt(KEY_CHECK_INTERVAL_SEC, config.checkIntervalSec)
            .putBoolean(KEY_PERIODIC_RESTART, config.periodicRestart)
            .putInt(KEY_PERIODIC_MINUTES, config.periodicRestartMinutes)
            .putBoolean(KEY_REQUIRE_SCREEN_OFF, config.requireScreenOff)
            .commit()
    }

    /**
     * 仅在生效值真的变化时落盘。
     *
     * 每轮失活检查都会读取模型；若无脑回写，默认 30 秒一次 commit 会把 SharedPreferences
     * 当成高频写通道。配置的唯一真相是模型，prefs 只是冷启动时的缓存。
     */
    @JvmStatic
    fun persistIfChanged(context: Context, config: AlipayGuardConfig) {
        if (persisted(context) == config) return
        persist(context, config)
    }

    /** 优先使用当前模型值，模型不可用时保留上次生效值。 */
    @JvmStatic
    fun resolve(context: Context): AlipayGuardConfig {
        val fromConfig = readFromConfig() ?: return persisted(context)
        persistIfChanged(context, fromConfig)
        return fromConfig
    }

    /**
     * 账号配置里还没有守护模型数据时，用持久化的真实状态回填模型字段。
     * 否则页面草稿会以默认值（开关=false）参与保存，把已经开启的守护写回关闭。
     */
    @JvmStatic
    fun seedModelFromPersistedIfUnset(context: Context, userId: String) {
        val configured = runCatching {
            Files.getConfigV2File(userId).readText().contains("\"$MODEL_CODE\"")
        }.getOrDefault(true)
        if (configured) return
        val effective = persisted(context)
        val fields = Config.INSTANCE.getModelFieldsMap()[MODEL_CODE] ?: return
        (fields["enable"] as? BooleanModelField)?.value = effective.enabled
        (fields[AlipayGuard.autoRestartAfterDead.code] as? BooleanModelField)?.value = effective.autoRestart
        (fields[AlipayGuard.forceStopBeforeRestart.code] as? BooleanModelField)?.value =
            effective.forceStopBeforeRestart
        (fields[AlipayGuard.checkIntervalSec.code] as? IntegerModelField)?.value = effective.checkIntervalSec
        (fields[AlipayGuard.periodicRestartEnabled.code] as? BooleanModelField)?.value = effective.periodicRestart
        (fields[AlipayGuard.periodicRestartMinutes.code] as? IntegerModelField)?.value =
            effective.periodicRestartMinutes
        (fields[AlipayGuard.requireScreenOff.code] as? BooleanModelField)?.value = effective.requireScreenOff
    }
}
