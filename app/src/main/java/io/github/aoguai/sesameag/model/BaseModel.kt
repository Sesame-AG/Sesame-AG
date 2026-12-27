package io.github.aoguai.sesameag.model

import io.github.aoguai.sesameag.entity.MapperEntity
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField.MultiplyIntegerModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectAndCountModelField
import io.github.aoguai.sesameag.model.modelFieldExt.StringModelField
import io.github.aoguai.sesameag.model.modelFieldExt.TimePointListModelField
import io.github.aoguai.sesameag.model.modelFieldExt.TimeWindowListModelField
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.antStall.AntStall
import io.github.aoguai.sesameag.task.customTasks.ManualTaskModel
import io.github.aoguai.sesameag.task.greenFinance.GreenFinance
import io.github.aoguai.sesameag.task.myBankWelfare.MyBankWelfare
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.maps.BeachMap
import io.github.aoguai.sesameag.util.maps.IdMapManager

/**
 * 基础配置模块
 */
class BaseModel : Model() {
    override fun getName(): String = "基础"

    override fun getGroup(): ModelGroup = ModelGroup.BASE

    override fun getIcon(): String = "BaseModel.png"

    override val enableFieldName: String
        get() = "启用模块"

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(stayAwake) // 是否保持唤醒状态
        modelFields.addField(manualTriggerAutoSchedule) // 手动触发是否自动安排下次执行
        modelFields.addField(checkInterval) // 执行间隔时间
        modelFields.addField(offlineCooldown) // 离线冷却时间
        modelFields.addField(taskExecutionRounds) // 轮数
        modelFields.addField(taskMaxConcurrency) // 任务并发数
        modelFields.addField(taskOrderMode)
        modelFields.addField(taskOrderPriority)
        modelFields.addField(taskTimeout) // 单任务超时时间
        modelFields.addField(modelSleepTime) // 模块休眠时间范围
        modelFields.addField(execAtTimeList) // 定时执行的时间点列表
        modelFields.addField(wakenAtTimeList) // 定时唤醒的时间点列表
        modelFields.addField(allowPersistentForegroundLaunch) // 是否允许持久调度前台拉起目标应用
        modelFields.addField(energyTime) // 能量收集的时间范围
        modelFields.addField(timedTaskModel) // 辅助等待模式选择
        modelFields.addField(timeoutRestart) // 超时是否重启
        modelFields.addField(waitWhenException) // 异常发生时的等待时间
        modelFields.addField(exceptionPauseThreshold) // 连续失败自动挂起阈值
        modelFields.addField(errNotify) // 异常通知开关
        modelFields.addField(setMaxErrorCount) // 异常次数阈值
        modelFields.addField(customRpcScheduleEnable) // 自定义RPC(配置文件+定时执行)
        modelFields.addField(debugMode) // 是否开启抓包调试模式
        modelFields.addField(logTotalSizeCapMb) // 日志归档总容量上限
        modelFields.addField(sendHookData) // 启用Hook数据转发
        modelFields.addField(sendHookDataUrl) // Hook数据转发地址

        modelFields.addField(batteryPerm) // 是否检查模块电池优化豁免
        modelFields.addField(recordLog) // 是否记录record日志
        modelFields.addField(runtimeLog) // 是否记录runtime日志
        modelFields.addField(showToast) // 是否显示气泡提示
        modelFields.addField(enableOnGoing) // 是否开启状态栏禁删
        modelFields.addField(languageSimplifiedChinese) // 是否只显示中文并设置时区
        modelFields.addField(toastPerfix) // 气泡提示的前缀
        modelFields.addField(defaultCityCode) // 城市定位失败时的默认城市代码
        return modelFields
    }

    interface TimedTaskModel {
        companion object {
            const val SYSTEM: Int = 0
            const val PROGRAM: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("🤖系统计时", "📦程序计时")
        }
    }

    interface TaskOrderMode {
        companion object {
            const val RANDOM = 0
            const val MANUAL = 1
            val nickNames = arrayOf("默认排序（独立模块随机）", "手动优先级")
        }
    }

    companion object {
        private const val TAG = "BaseModel"

        /**
         * 是否保持唤醒状态
         */
        val stayAwake: BooleanModelField =
            BooleanModelField("stayAwake", "保持唤醒", false).withDesc(
                "运行任务时保持 CPU 唤醒，屏幕仍可熄灭。开启后可能增加耗电。",
            )

        /**
         * //手动触发是否自动安排下次执行
         */
        val manualTriggerAutoSchedule: BooleanModelField =
            BooleanModelField("manualTriggerAutoSchedule", "手动触发目标应用运行", false).withDesc(
                "手动返回目标应用时触发一次任务，无需等到下次定时执行。",
            ) // 一般人不开这个

        /**
         * 执行间隔时间（分钟）
         */
        val checkInterval: MultiplyIntegerModelField =
            MultiplyIntegerModelField("checkInterval", "执行间隔(分钟)", 50, 1, 12 * 60, 60000).withDesc(
                "设置自动任务通常隔多久运行一次，单位为分钟。间隔越短，运行越频繁。",
            ) // 此处调整至30分钟执行一次，可能会比平常耗电一点。。

        /**
         * 离线冷却时间（分钟）
         * 0 表示跟随执行间隔（checkInterval）
         */
        val offlineCooldown: MultiplyIntegerModelField =
            MultiplyIntegerModelField(
                "offlineCooldown",
                "离线冷却(分钟,0=随执行间隔)",
                0,
                0,
                24 * 60,
                60000,
            ).withDesc("离线后等待多久再检查能否恢复。填 0 跟随执行间隔，最少等 3 分钟。请先处理异常或完成验证，再返回目标应用。")

        /**
         * 任务执行轮数配置
         */
        val taskExecutionRounds: IntegerModelField =
            IntegerModelField("taskExecutionRounds", "任务执行轮数", 1, 1, 99).withDesc(
                "每次自动运行时重复多少轮。通常 1 轮即可，增加轮数会延长耗时并增加请求次数。",
            ) // 1轮就好，没必要2轮

        /**
         * 任务并发数配置
         */
        val taskMaxConcurrency: IntegerModelField =
            IntegerModelField("taskMaxConcurrency", "任务并发数", 1, 1, 3).withDesc(
                "设为 1 时逐个运行模块。设为 2 或 3 时，允许互不依赖的模块同时运行。",
            )

        // 仅这些独立模块允许默认同批随机和跨批补位；全模块手动排序不扩大此并发许可。
        internal val taskOrderModelClasses: Set<Class<out Model>> = setOf(
            AntStall::class.java,
            GreenFinance::class.java,
            MyBankWelfare::class.java,
        )

        val taskOrderMode: ChoiceModelField = ChoiceModelField(
            "taskOrderMode", "模块执行顺序", TaskOrderMode.RANDOM, TaskOrderMode.nickNames,
        ).withDesc("默认按任务之间的先后关系运行，独立模块随机排序。手动调整顺序可能影响需要其他模块先完成的任务。")

        val taskOrderPriority: SelectAndCountModelField = SelectAndCountModelField(
            "taskOrderPriority",
            "模块顺序",
            linkedMapOf(),
            SelectAndCountModelField.SelectListFunc {
                Model.modelArray.filterIsInstance<ModelTask>()
                    .filterNot { it is ManualTaskModel }
                    .map { model ->
                        object : MapperEntity() {
                            init {
                                id = model.javaClass.simpleName
                                name = model.getName().orEmpty()
                            }
                        }
                    }
            },
        ).withDesc("仅在手动排序时生效。数字越小越先运行，同一数字按默认顺序，未设置的排在最后。要严格按序运行，请将并发数设为 1。")

        /**
         * 模块连续无执行活动的超时时间（分钟）
         */
        val taskTimeout: MultiplyIntegerModelField =
            MultiplyIntegerModelField("taskTimeout", "连续无活动超时(分钟)", 10, 1, 24 * 60, 60000).withDesc(
                "模块连续这么多分钟没有进展时停止本次运行。任务安排的等待时间不计入。",
            )

        /**
         * 定时执行的时间点列表
         */
        val execAtTimeList: TimePointListModelField =
            TimePointListModelField(
                "execAtTimeList",
                "定时执行",
                "-1",
                allowDisable = true,
            ).withDesc("额外指定每天运行任务的时间。关闭后仍按执行间隔运行。")

        /**
         * 定时唤醒的时间点列表
         */
        val wakenAtTimeList: TimePointListModelField =
            TimePointListModelField(
                "wakenAtTimeList",
                "定时唤醒",
                "-1",
                allowDisable = true,
            ).withDesc("指定每天唤醒目标应用的时间。若需要自动打开应用，还要允许系统调度在前台拉起应用。")

        /**
         * 是否允许系统持久调度前台拉起目标应用
         */
        val allowPersistentForegroundLaunch: BooleanModelField =
            BooleanModelField(
                "allowPersistentForegroundLaunch",
                "允许系统调度前台拉起目标应用",
                false,
            ).withDesc(
                "允许定时任务把目标应用打开到前台，可能打断当前操作。关闭后，应用退出时需手动打开才能恢复任务。",
            )

        /**
         * 能量收集的时间范围
         */
        val energyTime: TimeWindowListModelField =
            TimeWindowListModelField(
                "energyTime",
                "只收能量时间",
                "-1",
                allowDisable = true,
            ).withDesc("在这些时段只运行收能量等相关任务，其他任务留到时段外再做。")

        /**
         * 模块休眠时间范围
         */
        val modelSleepTime: TimeWindowListModelField =
            TimeWindowListModelField(
                "modelSleepTime",
                "模块休眠时间",
                "-1",
                allowDisable = true,
            ).withDesc("在这些时段暂停常规自动任务。关闭此项不再按时段暂停。")

        /**
         * 辅助等待模式选择
         */
        val timedTaskModel: ChoiceModelField =
            ChoiceModelField(
                "timedTaskModel",
                "辅助等待模式",
                TimedTaskModel.Companion.SYSTEM,
                TimedTaskModel.Companion.nickNames,
            ).withDesc("选择任务等待时的计时方式。一般用系统计时即可，程序计时可配合“保持唤醒”使用。")

        /**
         * 超时是否重启
         */
        val timeoutRestart: BooleanModelField =
            BooleanModelField("timeoutRestart", "超时重启", false).withDesc(
                "请求或关键操作超时后尝试重启目标应用并恢复任务，可能中断你正在进行的操作。",
            )

        /**
         * 连续失败自动挂起阈值（次），0 表示关闭自动挂起
         */
        val exceptionPauseThreshold: IntegerModelField =
            IntegerModelField(
                "exceptionPauseThreshold",
                "连续失败挂起阈值(次)",
                3,
                0,
                10,
            ).withDesc("连续失败达到指定次数后，暂停任务一段“异常等待时间”。填 0 关闭这项保护。")

        /**
         * 异常发生时的等待时间（分钟）
         */
        val waitWhenException: MultiplyIntegerModelField =
            MultiplyIntegerModelField(
                "waitWhenException",
                "异常等待时间(分钟)",
                60,
                0,
                24 * 60,
                60000,
            ).withDesc("遇到请求过于频繁或连续失败时暂停多少分钟。填 0 不额外等待。")

        /**
         * 异常通知开关
         */
        val errNotify: BooleanModelField =
            BooleanModelField("errNotify", "开启异常通知", false).withDesc(
                "连续网络异常或任务进入离线状态时，在通知栏提醒你检查。",
            )

        val setMaxErrorCount: IntegerModelField =
            IntegerModelField("setMaxErrorCount", "异常次数阈值", 8).withDesc(
                "网络或请求连续出错达到这个次数后进入离线冷却。需要提醒时请一并开启异常通知。",
            )

        /**
         * 是否开启抓包调试模式
         */
        val debugMode: BooleanModelField =
            BooleanModelField("debugMode", "开启RPC抓包", false).withDesc(
                "记录任务和浏览页面时的请求与响应，并开启本地调试服务。日志可能包含个人信息，用完请关闭。关闭后也停止转发。",
            )

        /**
         * 所有日志归档文件的总容量上限
         */
        val logTotalSizeCapMb: IntegerModelField =
            IntegerModelField(
                "logTotalSizeCapMb",
                "日志归档总容量上限(MB)",
                256,
                1,
                null,
            ).withDesc(
                "设置普通归档日志最多占用多少 MB。抓包日志不计入此上限，需单独导出或清空。",
            )

        /**
         * 是否检查模块自身的电池优化豁免
         */
        val batteryPerm: BooleanModelField =
            BooleanModelField("batteryPerm", "检查模块电池优化豁免", false).withDesc(
                "启动时检查是否已允许本应用不受电池优化限制。未授权时只记日志，可在首页权限卡中手动申请。",
            )

        /**
         * 是否记录record日志
         */
        val recordLog: BooleanModelField =
            BooleanModelField("recordLog", "总览 | 记录 record 日志", false).withDesc(
                "在总览中保留任务何时运行、做了什么以及执行结果。",
            )

        /**
         * 是否记录runtime日志
         */
        val runtimeLog: BooleanModelField =
            BooleanModelField("runtimeLog", "记录 runtime 日志", false).withDesc(
                "记录更详细的运行过程，便于排查问题。日志会占用存储空间，排查后可关闭。",
            )

        /**
         * 是否显示气泡提示
         */
        val showToast: BooleanModelField =
            BooleanModelField("showToast", "气泡提示", false).withDesc("运行时用短暂弹出的气泡显示提示。关闭后不再显示这些提示。")

        val toastPerfix: StringModelField =
            StringModelField("toastPerfix", "气泡前缀", "").withDesc(
                "在每条气泡提示前加上这段文字，例如账号别名。留空不加前缀。",
            )

        /**
         * 默认城市代码（城市定位失败时的兑底）
         */
        val defaultCityCode: StringModelField =
            StringModelField("defaultCityCode", "默认城市代码", "").withDesc(
                "定位失败时使用这个城市代码，例如杭州填 330100。留空则尝试上次定位的城市，仍无法确定时跳过相关任务。",
            )

        /**
         * 只显示中文并设置时区
         */
        val languageSimplifiedChinese: BooleanModelField =
            BooleanModelField("languageSimplifiedChinese", "只显示中文并设置时区", false).withDesc(
                "启动时切换到简体中文并设置对应时区，可能影响日期和时间显示。",
            )

        /**
         * 是否开启状态栏禁删
         */
        val enableOnGoing: BooleanModelField =
            BooleanModelField("enableOnGoing", "运行通知不可左滑删除", false).withDesc(
                "将运行通知设为常驻，减少误滑清除。实际能否划掉取决于手机系统。",
            )

        val sendHookData: BooleanModelField =
            BooleanModelField("sendHookData", "启用Hook数据转发", false).withDesc(
                "开启抓包后，将请求和响应发送到指定地址。内容可能包含个人信息，请仅转发到你信任的设备。",
            )

        val sendHookDataUrl: StringModelField =
            StringModelField("sendHookDataUrl", "Hook数据转发地址", "http://127.0.0.1:9527/hook").withDesc(
                "填写接收抓包数据的完整地址。默认指向本机，只有同时开启抓包和转发才会发送。",
            )

        /**
         * 自定义 RPC（配置文件 + 定时执行）
         *
         * - 配置文件路径：`Android/media/.../sesame-AG/rpcRequest.json`（与「RPC 调试」同一份 JSON）
         * - 定时执行开关与每日次数在「RPC 调试」条目内设置
         * - 执行日志输出到“抓包日志(capture)”
         */
        val customRpcScheduleEnable: BooleanModelField =
            BooleanModelField("customRpcScheduleEnable", "自定义RPC | 配置文件定时执行(慎用)", false).withDesc(
                "按“RPC 调试”中设定的时间和次数自动发送请求，可能直接改变账号数据。开启前请逐项确认。",
            )

        /**
         * 清理数据，在模块销毁时调用，清空 Reserve 和 Beach 数据。
         */
        @JvmStatic
        fun destroyData() {
            try {
                Log.record(TAG, "🧹清理所有数据")
                IdMapManager.getInstance(BeachMap::class.java).clear()
                //            IdMapManager.getInstance(ReserveaMap.class).clear();
//            IdMapManager.getInstance(CooperateMap.class).clear();
//            IdMapManager.getInstance(MemberBenefitsMap.class).clear();
//            IdMapManager.getInstance(ParadiseCoinBenefitIdMap.class).clear();
//            IdMapManager.getInstance(VitalityRewardsMap.class).clear();
                // 其他也可以清理清理
            } catch (e: Exception) {
                Log.printStackTrace(e)
            }
        }
    }
}
