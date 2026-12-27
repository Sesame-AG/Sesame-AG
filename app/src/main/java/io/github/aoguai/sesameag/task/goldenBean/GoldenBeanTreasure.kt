package io.github.aoguai.sesameag.task.goldenBean

import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ConfigPortScope
import io.github.aoguai.sesameag.hook.ExchangeOptionsRefreshBridge
import io.github.aoguai.sesameag.model.modelFieldExt.SelectAndCountModelField
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsCache
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionRow
import io.github.aoguai.sesameag.util.maps.UserMap
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.withPortScope
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.util.SerialTaskQueue
import io.github.aoguai.sesameag.util.Log
import kotlin.math.max

class GoldenBeanTreasure : ModelTask() {
    companion object {
        internal const val PERSISTENT_CHILD_KIND = "golden_bean_task"
    }

    private val goldenBeanQueue = SerialTaskQueue()
    internal var executeIntervalInt: Int = 0

    private lateinit var executeInterval: IntegerModelField
    internal lateinit var goldenBeanTreasure: BooleanModelField
    internal lateinit var goldenBeanManureExchangeDailyReserveAmount: IntegerModelField
    internal lateinit var goldenBeanManureRemainingAmount: IntegerModelField
    internal lateinit var goldenBeanSesameExchangeDailyBeanAmount: IntegerModelField
    internal lateinit var goldenBeanMallExchange: BooleanModelField
    internal lateinit var goldenBeanMallExchangeList: SelectAndCountModelField

    override fun getName(): String = "金豆夺宝"

    override fun getGroup(): ModelGroup = ModelGroup.GOLDEN_BEAN

    override fun getIcon(): String = "GoldenBeanTreasure.png"

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(
            IntegerModelField("executeInterval", "操作间隔(毫秒)", 500, 500, null)
                .withDesc("两次金豆操作之间至少等待 500 毫秒。调大会放慢操作速度。")
                .also { executeInterval = it },
        )
        modelFields.addField(
            BooleanModelField("goldenBeanTreasure", "签到、求签、任务、矿工与乐园奖励", false)
                .withDesc("自动签到、求签、做任务、参加金猫矿工和乐园抽奖。关闭后，单独设置的换豆和商城兑换仍会执行。")
                .also { goldenBeanTreasure = it },
        )
        modelFields.addField(
            IntegerModelField(
                "goldenBeanManureExchangeDailyReserveAmount",
                "肥料换豆每日额度",
                0,
                -1,
                null,
            )
                .withDesc(
                    "每天最多用多少农场肥料换金豆。填 0 关闭，填 -1 用完可兑换额度，仍会留下你设置的保留量。",
                )
                .also { goldenBeanManureExchangeDailyReserveAmount = it },
        )
        modelFields.addField(
            IntegerModelField("goldenBeanManureRemainingAmount", "肥料换豆后至少保留", 0, 0, null)
                .withPortScope(ConfigPortScope.GENERIC)
                .withDesc("换豆后至少留下多少肥料供农场使用。填 0 不额外保留，仍受每日换豆额度限制。")
                .also { goldenBeanManureRemainingAmount = it },
        )
        modelFields.addField(
            IntegerModelField(
                "goldenBeanSesameExchangeDailyBeanAmount",
                "芝麻粒换豆每日金豆额度",
                0,
                -1,
                10000,
            )
                .withDesc(
                    "按金豆数量设置每天从芝麻炼金兑换的目标，不是芝麻粒数量。填 0 关闭，填 -1 使用全部可兑换额度。",
                )
                .also { goldenBeanSesameExchangeDailyBeanAmount = it },
        )
        modelFields.addField(
            BooleanModelField("goldenBeanMallExchange", "金豆商城 | 兑换", false)
                .withDesc("用金豆罐里的金豆兑换下方选中的商品。关闭后不会按列表兑换。")
                .also { goldenBeanMallExchange = it },
        )
        modelFields.addField(
            SelectAndCountModelField(
                "goldenBeanMallExchangeList", "金豆商城 | 商品规格与每日次数", linkedMapOf(),
                SelectAndCountModelField.SelectListFunc {
                    ExchangeOptionsCache.loadForSettingsCache(UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_GOLDEN_BEAN_MALL)
                },
            ).withDesc("选择商品规格和每天最多兑换几次。选中后填 0 表示不限次数，仍受活动额度限制；不想兑换请取消勾选。")
                .also {
                    it.configPortScope = ConfigPortScope.ACCOUNT_PRIVATE
                    goldenBeanMallExchangeList = it
                },
        )
        return modelFields
    }

    fun refreshGoldenBeanMallOptionsForRemote(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        GoldenBeanTreasureSupport.queryMallItems(forceRefresh).rows

    override suspend fun runSuspend(): Unit = goldenBeanQueue.submit {
        try {
            Log.goldenBean("执行开始-${getName()}")
            executeIntervalInt = max(executeInterval.value ?: 0, 500)
            if (goldenBeanTreasure.value == true) {
                runGoldenBeanTreasure()
            } else {
                Log.goldenBean("${getName()}主流程未开启，本轮跳过签到、任务、矿工与乐园奖励")
            }
            if (goldenBeanTreasure.value != true) {
                runGoldenBeanManureExchangeIfNeeded()
                runGoldenBeanSesameExchangeIfNeeded()
            }
            runGoldenBeanMall()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
            Log.printStackTrace("GoldenBeanTreasure", "start.run err:", t)
        } finally {
            Log.goldenBean("执行结束-${getName()}")
        }
    }

    internal fun runGoldenBeanSesameExchangeIfNeeded(): Boolean {
        val configuredBeanAmount = goldenBeanSesameExchangeDailyBeanAmount.value ?: 0
        if (configuredBeanAmount == 0) {
            return false
        }
        val indexResponse =
            GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index(GoldenBeanRpcCall.ZHIMA_ENTRY))
        if (indexResponse == null || !GoldenBeanTreasureSupport.isSuccess(indexResponse)) {
            Log.error("GoldenBeanTreasure", "金豆夺宝芝麻粒换豆资格查询失败 raw=${indexResponse ?: "EMPTY"}")
            return false
        }
        val plan = GoldenBeanTreasureSupport.planSesameExchange(indexResponse, configuredBeanAmount) ?: return false
        return GoldenBeanTreasureSupport.exchangePlannedSesame(indexResponse, plan)
    }

    internal fun runGoldenBeanManureExchangeIfNeeded(): Boolean {
        val configuredReserveAmount = goldenBeanManureExchangeDailyReserveAmount.value ?: 0
        if (configuredReserveAmount == 0) {
            return false
        }
        val indexResponse =
            try {
                GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index())
            } catch (error: Exception) {
                Log.printStackTrace("GoldenBeanTreasure", "肥料换豆资格查询异常:", error)
                return false
            }
        if (indexResponse == null || !GoldenBeanTreasureSupport.isSuccess(indexResponse)) {
            Log.error("金豆夺宝", "金豆夺宝肥料换豆资格查询失败 raw=${indexResponse ?: "EMPTY"}")
            return false
        }
        val plan = GoldenBeanTreasureSupport.planManureExchange(
            indexResponse,
            configuredReserveAmount,
            goldenBeanManureRemainingAmount.value ?: 0,
        ) ?: return false
        val finalIndexResponse = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index())
        if (finalIndexResponse == null || !GoldenBeanTreasureSupport.isSuccess(finalIndexResponse)) {
            Log.error("金豆夺宝", "金豆夺宝肥料兑换最终查询失败 raw=${finalIndexResponse ?: "EMPTY"}")
            return false
        }
        return GoldenBeanTreasureSupport.exchangePlannedManure(finalIndexResponse, plan)
    }
}
