package io.github.aoguai.sesameag.task.guard

import io.github.aoguai.sesameag.model.BaseModel
import io.github.aoguai.sesameag.model.Model
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.withDesc

/**
 * 进程守护模块。
 *
 * 负责失活检测与进程重启的开关与节奏配置，实际检测与重启由 [io.github.aoguai.sesameag.guard]
 * 包内的调度器在模块进程中执行。默认关闭，开关说明见 [enableFieldDesc]。
 */
class AlipayGuard : Model() {

    override fun getName(): String = "进程守护"

    override fun getGroup(): ModelGroup = ModelGroup.GUARD

    override fun getIcon(): String = "svg/group/other.svg"

    /** 开关显示为「开启进程守护」，与界面文案保持一致 */
    override val enableFieldName: String
        get() = "开启进程守护"

    /**
     * 开关下的功能与操作说明。
     *
     * 这里交代三件事：守护做什么（探测 + 重启 + 可选定时重启）、开启前要满足什么、
     * 什么时候守护会主动让路，避免用户开了开关却因为缺权限或与上游调度打对撞而误判「不生效」。
     */
    override val enableFieldDesc: String
        get() = """
        开启后由模块进程在后台定时探测支付宝的 Hook 是否还有响应：连续 3 次无响应即结束并重新拉起进程（是否先结束进程由下方「重启前先结束进程」决定）；也可以按固定周期主动重启，规避长时间运行后的异常。已持久化的任务进度会继续，不会从头重跑流程。

        操作要点：
        1. 开启后会出现「进程守护中」常驻通知，并尽量保持模块进程存活，请不要清理本应用后台；
        2. 请在系统设置里给本应用自启动 / 后台运行权限并加入电池优化白名单，否则熄屏后检查用的闹钟可能被系统吞掉；
        3. 后台拉起目标应用需要「${BaseModel.allowPersistentForegroundLaunch.name}」保持开启，或给本应用 Root / Shizuku 授权；两者都不满足时守护只报警不重启；
        4. 定时任务正在执行时守护会让路，本轮不重启；恢复备份期间同样暂停重启，避免把恢复中的进程打断；
        5. 手动验证：在「手动任务」里执行一次守护检查，结果会写进「守护」日志。
        """.trimIndent()

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(autoRestartAfterDead)
        modelFields.addField(forceStopBeforeRestart)
        modelFields.addField(checkIntervalSec)
        modelFields.addField(periodicRestartEnabled)
        modelFields.addField(periodicRestartMinutes)
        modelFields.addField(requireScreenOff)
        return modelFields
    }

    companion object {
        /** 检测到 Hook 失活后是否自动结束并重新拉起进程 */
        val autoRestartAfterDead: BooleanModelField =
            BooleanModelField("guardAutoRestart", "失活后自动重启进程", true)
                .withDesc("后台探测进程 Hook 无响应时，自动结束进程并重新拉起；已持久化的任务进度会继续，不从头重跑流程。")

        /** 重启前是否先结束进程（关闭则只做拉起，不发送 force-stop） */
        val forceStopBeforeRestart: BooleanModelField =
            BooleanModelField("guardForceStop", "重启前先结束进程", true)
                .withDesc("开启时先结束目标进程再拉起，确保从初始状态启动；关闭后只发送拉起命令，适合进程已被系统回收、不想额外打断的场景。")

        /** 失活探测的最小间隔 */
        val checkIntervalSec: IntegerModelField =
            IntegerModelField("guardCheckIntervalSec", "失活检查间隔（秒）", 30, 10, 3600)
                .withDesc("后台两次失活探测之间的间隔；间隔越短发现越快，耗电与唤醒次数相应增加。")

        /** 是否按固定周期主动重启进程 */
        val periodicRestartEnabled: BooleanModelField =
            BooleanModelField("guardPeriodicRestart", "定时重启进程", false)
                .withDesc("按固定周期主动重启进程，用于规避长时间运行后模块工作异常。")

        /** 定时重启间隔（分钟） */
        val periodicRestartMinutes: IntegerModelField =
            IntegerModelField("guardPeriodicRestartMinutes", "定时重启间隔（分钟）", 120, 15, 1440)
                .withDesc("开启定时重启后，相邻两次进程重启之间的最小间隔。")

        /** 执行条件：仅熄屏时才执行检测与重启 */
        val requireScreenOff: BooleanModelField =
            BooleanModelField("guardRequireScreenOff", "仅在熄屏时执行", false)
                .withDesc("开启后，屏幕亮着时本轮检查只记录跳过，避免重启打断正在进行的操作。")
    }
}
