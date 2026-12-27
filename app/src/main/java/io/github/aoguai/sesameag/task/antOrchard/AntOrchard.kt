package io.github.aoguai.sesameag.task.antOrchard

import io.github.aoguai.sesameag.task.antFarm.AntFarmRpcCall

import android.util.Base64
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleState
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.hook.internal.SecurityBodyHelper
import io.github.aoguai.sesameag.model.Model
import io.github.aoguai.sesameag.model.ConfigPortScope
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.withPortScope
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import kotlin.coroutines.EmptyCoroutineContext
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.LeyuanGameTask
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectNeed
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenishResult
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenisher
import io.github.aoguai.sesameag.task.goldenBean.GoldenBeanRpcCall
import io.github.aoguai.sesameag.task.goldenBean.GoldenBeanTreasure
import io.github.aoguai.sesameag.task.goldenBean.GoldenBeanTreasureSupport
import io.github.aoguai.sesameag.util.CoroutineUtils
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.RandomUtil
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.maps.UserMap
import io.github.aoguai.sesameag.util.SerialTaskQueue

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

class AntOrchard : ModelTask() {
    companion object {
        private val TAG = AntOrchard::class.java.simpleName
        internal const val PERSISTENT_CHILD_KIND = "orchard_continuation"
        private const val ENTRY_SOURCE = "ch_appcenter__chsub_9patch"
        private const val ACTION_SOURCE = "gonggexiguan"
        private const val YEB_SOURCE = "yaoqianshu_qiehuan"
        private const val XLIGHT_PAGE_FROM = "ch_url-https://render.alipay.com/p/yuyan/180020010001263018/game.html"
        private const val ORCHARD_TASK_BLACKLIST_MODULE = "芭芭农场"
        private const val LEYUAN_DAILY_TASK_SCENE_CODE = "ANTORCHARD_LEYUAN_DAILY_TASK"
        private const val TASK_JINDOU_TREASURE = "ORCHARD_NORMAL_JINDOUDUOBAO"
        private const val TASK_FORTUNE_TREE = "ORCHARD_NORMAL_FACAISHU_NEW"
        private const val RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD_ACTION = "RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD"
        private val ORCHARD_BUSINESS_LIMIT_CODES =
            setOf(
                "CAMP_TRIGGER_ERROR",
                "PROMISE_TODAY_FINISH_TIMES_LIMIT",
            )
        private val ORCHARD_UNSUPPORTED_RPC_CODES =
            setOf(
                "400000040",
            )
        private val ORCHARD_NON_RETRYABLE_INVALID_CODES =
            setOf(
                "20020012",
                "400000001",
                "TASK_ID_INVALID",
                "ILLEGAL_ARGUMENT",
            )
        private val ORCHARD_RETRYABLE_RPC_CODES =
            setOf(
                "3000",
                "REMOTE_INVOKE_EXCEPTION",
                "OP_REPEAT_CHECK",
            )
    }

    internal var userId: String? = UserMap.currentUid
    internal var treeLevel: String? = null
    internal var currentPlantScene: String = "main"
    internal var executeIntervalInt: Int = 0
    internal var skipManurePotCollectThisRound: Boolean = false

    private lateinit var orchardAutoPlant: BooleanModelField
    private lateinit var orchardGrownRecords: BooleanModelField
    private lateinit var executeInterval: IntegerModelField
    internal lateinit var receiveSevenDayGift: BooleanModelField
    internal lateinit var receiveOrchardTaskAward: BooleanModelField
    internal lateinit var orchardChouChouLe: BooleanModelField
    internal lateinit var orchardSpreadManureCountMain: IntegerModelField
    internal lateinit var orchardSpreadManureCountYeb: IntegerModelField
    internal lateinit var orchardRabbitGain: BooleanModelField
    internal lateinit var orchardTeamIntimacy: BooleanModelField
    internal lateinit var orchardLinkCuisine: BooleanModelField
    internal lateinit var orchardBreakthrough219: BooleanModelField
    internal lateinit var orchardChangeSeed: BooleanModelField
    internal lateinit var orchardAdFertilizer: BooleanModelField

    private lateinit var assistFriendList: FriendSelectionModelField

    // 模式选择
    private lateinit var plantModeField: ChoiceModelField

    override fun getName(): String = "农场"

    override fun getGroup(): ModelGroup = ModelGroup.ORCHARD

    override fun getIcon(): String = "AntOrchard.png"

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()

        modelFields.addField(
            ChoiceModelField(
                "plantMode",
                "种植模式 | 芭芭农场",
                PlantModeType.MAIN,
                PlantModeType.nickNames,
                "选择只给果树施肥、只给摇钱树施肥，或先摇钱树后果树。还需分别设置每日施肥次数。",
            ).also { plantModeField = it },
        )

        modelFields.addField(
            BooleanModelField("orchardAutoPlant", "果树 | 自动播种", false)
                .withPortScope(ConfigPortScope.GENERIC)
                .withDesc("果树地块未选种时，从本地区有库存的种子中选择。价值都能比较时选最高的，否则选第一个可用的。")
                .also { orchardAutoPlant = it },
        )
        modelFields.addField(
            BooleanModelField("orchardGrownRecords", "果树 | 查询种成记录", false)
                .withPortScope(ConfigPortScope.GENERIC)
                .withDesc("查看已种成和待兑换的水果数量。不会替你兑换水果。")
                .also { orchardGrownRecords = it },
        )
        modelFields.addField(
            IntegerModelField("executeInterval", "操作间隔(毫秒)", 500, 500, null)
                .withDesc(
                    "两次农场操作之间至少等待 500 毫秒。调大会放慢操作速度。",
                ).also { executeInterval = it },
        )
        modelFields.addField(
            BooleanModelField("receiveSevenDayGift", "七日礼包 | 领取", false)
                .withDesc(
                    "领取七日礼包中当天可领的奖励。",
                ).also { receiveSevenDayGift = it },
        )
        modelFields.addField(
            BooleanModelField("receiveOrchardTaskAward", "农场任务 | 领奖", false)
                .withDesc(
                    "做农场日常、首页游戏和营地任务，领取肥料、乐园奖励并参加助农刮卡。关闭此项不影响单独设置的活动。",
                ).also { receiveOrchardTaskAward = it },
        )
        modelFields.addField(
            BooleanModelField("orchardChouChouLe", "抽抽乐 | 自动完成与抽奖", false)
                .withDesc("完成抽抽乐任务，领取并使用抽奖机会。想留着手动抽奖时请关闭。")
                .also { orchardChouChouLe = it },
        )
        modelFields.addField(
            IntegerModelField("orchardSpreadManureCount", "果树 | 每日施肥次数", 0, -1, null)
                .withDesc(
                    "每天给果树常规施肥的次数。填 0 关闭，填 -1 施肥到当日上限。道具施肥单独控制。",
                ).also { orchardSpreadManureCountMain = it },
        )
        modelFields.addField(
            IntegerModelField("orchardSpreadManureCountYeb", "摇钱树 | 每日施肥次数", 0, -1, null)
                .withDesc(
                    "选择摇钱树或混合模式后生效。填 0 关闭，填 -1 施肥到当日上限。施肥会消耗农场肥料。",
                ).also { orchardSpreadManureCountYeb = it },
        )

        modelFields.addField(
            BooleanModelField("orchardRabbitGain", "兔子自产肥料 | 收取", false)
                .withDesc("每天 6 点后，兔子自产的肥料存满才收取，每天最多收 8 次。")
                .also { orchardRabbitGain = it },
        )
        modelFields.addField(
            BooleanModelField("orchardTeamIntimacy", "小队亲密度 | 领取", false)
                .withDesc("每天 6 点后领取小队已解锁的亲密度礼包，未达到领取条件的留到以后。")
                .also { orchardTeamIntimacy = it },
        )
        modelFields.addField(
            BooleanModelField("orchardLinkCuisine", "庄园互通美食 | 领取", false)
                .withDesc("果树每日施肥次数不为 0 时，领取庄园联动美食。若任务尚未完成，会为此给果树施肥一次。")
                .also { orchardLinkCuisine = it },
        )
        modelFields.addField(
            BooleanModelField("orchardBreakthrough219", "道具施肥 | 自动兑换使用", false)
                .withDesc("果树剩余施肥机会不超过 1 次时，使用一次 20 次施肥道具，没有就尝试兑换。即使常规施肥设为 0，也会单独执行。")
                .also { orchardBreakthrough219 = it },
        )
        modelFields.addField(
            BooleanModelField("orchardChangeSeed", "队长换种 | 自动", false)
                .withDesc("你是队长时，20 元档果树达到 12 级且当前进度至少 30% 后，尝试换成 10 元档中价值最高的可用种子。会改变小队种植目标。")
                .also { orchardChangeSeed = it },
        )

        modelFields.addField(
            BooleanModelField("orchardAdFertilizer", "农场任务 | 广告肥料", false)
                .withDesc("自动参加扩展广告和施肥礼包广告活动，领取肥料奖励，会占用当天的广告奖励次数。")
                .also { orchardAdFertilizer = it },
        )

        modelFields.addField(
            FriendSelectionModelField("assistFriendList", "助力 | 好友列表")
                .withDesc(
                    "只为选中的好友助力。留空不助力，达到当天上限后停止。",
                ).also { assistFriendList = it },
        )

        return modelFields
    }

    private val continuationQueue = SerialTaskQueue()

    internal fun resumeTasksAfterGoldenBeanProgress() {
        if (!isEnable()) return
        if (receiveOrchardTaskAward.value == true) {
            scheduleOrchardContinuation("golden_bean", System.currentTimeMillis())
            scheduleOrchardContinuation("star", System.currentTimeMillis())
        }
        if (orchardChouChouLe.value == true) {
            scheduleOrchardContinuation("chouchoule", System.currentTimeMillis())
        }
    }

    private fun scheduleOrchardContinuation(action: String, triggerAtMs: Long): Boolean {
        val context = ApplicationHook.appContext
        val owner = AccountSessionCoordinator.currentUserId().orEmpty()
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        if (context == null || owner.isBlank() || epoch <= 0L) {
            Log.error(TAG, "农场续接缺少应用或账号会话 action=$action")
            return false
        }
        val key = "orchard_${owner}::$action"
        val date = Calendar.getInstance()
        val day = "${date[Calendar.YEAR]}-${date[Calendar.DAY_OF_YEAR]}"
        date.add(Calendar.DAY_OF_YEAR, 1)
        date.set(Calendar.HOUR_OF_DAY, 0)
        date.set(Calendar.MINUTE, 0)
        date.set(Calendar.SECOND, 0)
        date.set(Calendar.MILLISECOND, 0)
        val payload = JSONObject().put("child_kind", PERSISTENT_CHILD_KIND)
            .put("owner_user_id", owner).put("session_epoch", epoch)
            .put("action", action).put("day", day)
        if (PersistentScheduleRegistry.listFresh().any {
                it.dedupeKey == key && it.ownerUserId == owner && it.sessionEpoch == epoch &&
                    it.state in setOf(PersistentScheduleState.SCHEDULED, PersistentScheduleState.QUEUED, PersistentScheduleState.RUNNING) &&
                    JSONObject(it.payloadJson).optString("day") == day
            }) return true
        val schedule = UnifiedScheduler.schedulePersistentTrigger(
            context = context, name = "芭芭农场续接:$action", kind = PersistentScheduleKind.MODULE_CHILD,
            triggerAtMs = triggerAtMs, dedupeKey = key, payloadJson = payload.toString(),
            toleranceMs = (date.timeInMillis - triggerAtMs).coerceAtLeast(1L),
            ownerUserId = owner, sessionEpoch = epoch,
        )
        if (schedule.state != PersistentScheduleState.SCHEDULED) {
            Log.error(TAG, "农场续接注册失败 action=$action error=${schedule.lastError}")
            return false
        }
        val triggerTime = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(triggerAtMs))
        Log.orchard("农场已注册持久续接[$action]，预计执行时间 $triggerTime")
        return true
    }

    internal fun triggerPersistentContinuation(payloadJson: String, scheduleId: String, source: String): Boolean {
        val payload = JSONObject(payloadJson)
        var nextAt: Long? = null
        return executePersistentChild(
            scheduleId = scheduleId, ownerUserId = payload.optString("owner_user_id"),
            sessionEpoch = payload.optLong("session_epoch"), source = source, workflowQueue = continuationQueue,
            afterExecution = { nextAt?.let { scheduleOrchardContinuation(payload.getString("action"), it) } },
        ) {
            val date = Calendar.getInstance()
            if (!isEnable() || payload.optString("day") != "${date[Calendar.YEAR]}-${date[Calendar.DAY_OF_YEAR]}") {
                return@executePersistentChild TaskExecutionOutcome.SKIPPED
            }
            userId = payload.optString("owner_user_id")
            executeIntervalInt = maxOf(executeInterval.value ?: 0, 500)
            val action = payload.optString("action")
            if (action == "money_tree") {
                return@executePersistentChild if (receiveMoneyTreeReward()) TaskExecutionOutcome.SUCCESS else TaskExecutionOutcome.FAILED
            }
            if (action == "chouchoule") {
                if (orchardChouChouLe.value != true) return@executePersistentChild TaskExecutionOutcome.SKIPPED
                return@executePersistentChild runOrchardChouChouLe(payload.getString("owner_user_id"), rewardsOnly = true)
            }
            if (receiveOrchardTaskAward.value != true) return@executePersistentChild TaskExecutionOutcome.SKIPPED
            val adapter = when (action) {
                "daily", "golden_bean", "water_awards", "star" ->
                    OrchardDailyTaskFlowAdapter(starTasks = action == "star", continuation = action)
                "home_games" -> OrchardHomeGameTaskFlowAdapter(this)
                else -> {
                    Log.error(TAG, "农场续接动作无效 action=$action")
                    return@executePersistentChild TaskExecutionOutcome.FAILED
                }
            }
            val result = TaskFlowEngine(adapter, roundSleepMs = executeIntervalInt.toLong()).run()
            if (!result.interrupted) nextAt = result.deferredUntil
            when {
                result.interrupted -> TaskExecutionOutcome.CANCELLED
                result.failureCount > 0 -> TaskExecutionOutcome.FAILED
                nextAt != null -> TaskExecutionOutcome.DEFERRED
                result.completed -> TaskExecutionOutcome.SUCCESS
                else -> TaskExecutionOutcome.SKIPPED
            }
        }
    }

    override suspend fun runSuspend() = continuationQueue.submit {
        try {
            Log.orchard("执行开始-${getName()}")
            skipManurePotCollectThisRound = false
            executeIntervalInt = maxOf(executeInterval.value ?: 0, 500)

            val indexResponse = AntOrchardRpcCall.orchardIndex()
            var indexJson = JSONObject(indexResponse)

            if (indexJson.optString("resultCode") != "100") {
                Log.orchard(indexJson.optString("resultDesc", "orchardIndex 调用失败"))
                return@submit
            }

            if (!indexJson.optBoolean("userOpenOrchard", false)) {
                Log.orchard("芭芭农场🍎[未开通，本轮跳过]")
                return@submit
            }

            if (orchardGrownRecords.value == true) {
                try {
                    val records = AntOrchardRpcCall.orchardGrownRecords()
                    val data = records?.optJSONObject("data")
                    val model = data?.optJSONObject("model")
                    val grownRecords = model?.optJSONArray("grownUpRecords")
                    if (data?.optString("code") == "OK" && grownRecords != null) {
                        val counts = model?.optJSONObject("accumulateTimes")
                        Log.orchard("种成记录[累计${counts?.optInt("grownUpTimes", -1)}次，待兑换${counts?.optInt("unExchangeTimes", -1)}次]")
                        if ((counts?.optInt("unExchangeTimes", 0) ?: 0) > 0) {
                            Log.orchard("果树存在待兑换记录，请前往农场手动兑换")
                        }
                    } else {
                        Log.error(TAG, "农场种成记录查询未完成 raw=$records")
                    }
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
                    Log.printStackTrace(TAG, "种成记录查询失败", t)
                }
            }
            if (orchardAutoPlant.value == true && !ApplicationHookConstants.shouldBlockRpc()) {
                val plantingData = indexJson.optString("taobaoData").takeIf { it.isNotBlank() }?.let(::JSONObject)
                if (plantingData != null && isPlantSelectionExplicitlyMissing(plantingData, "main")) {
                    val seedsResponse = JSONObject(AntOrchardRpcCall.orchardSeedList())
                    if (ResChecker.checkRes(TAG, seedsResponse)) {
                        val seedList = seedsResponse.optString("taobaoData").takeIf { it.isNotBlank() }
                            ?.let(::JSONObject)?.optJSONArray("seedList")
                        val seed = seedList?.let { list ->
                            val available = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                                .filter { it.optBoolean("hasInventory") && !it.optBoolean("areaRestrict") &&
                                    it.optString("seedCode").isNotBlank() }
                            if (available.all { it.optDouble("seedValueNum", -1.0) >= 0.0 }) {
                                available.maxByOrNull { it.getDouble("seedValueNum") }
                            } else available.firstOrNull()
                        }
                        if (seed != null) {
                            val seedCode = seed.getString("seedCode")
                            val planted = JSONObject(AntOrchardRpcCall.orchardSelectSeed(seedCode))
                            if (ResChecker.checkRes(TAG, planted)) {
                                val refreshed = JSONObject(AntOrchardRpcCall.orchardIndex())
                                val plantInfo = refreshed.optString("taobaoData").takeIf { it.isNotBlank() }
                                    ?.let(::JSONObject)?.optJSONObject("gameInfo")?.optJSONObject("plantInfo")
                                if (ResChecker.checkRes(TAG, refreshed) && plantInfo?.optJSONObject("seedStage")?.optString("seedCode") == seedCode) {
                                    indexJson = refreshed
                                    Log.orchard("播种已确认[${seed.optString("seedTitle", seedCode)}]")
                                } else {
                                    Log.error(TAG, "播种后首页未确认选种 raw=$refreshed")
                                }
                            }
                        } else if (seedList != null) {
                            Log.orchard("农场暂无可用种子")
                        } else {
                            Log.error(TAG, "农场种子列表不完整 raw=$seedsResponse")
                        }
                    }
                }
            }
            val taobaoDataStr = indexJson.optString("taobaoData")
            if (taobaoDataStr.isNotEmpty()) {
                val taobaoData = JSONObject(taobaoDataStr)
                treeLevel =
                    taobaoData
                        .optJSONObject("gameInfo")
                        ?.optJSONObject("plantInfo")
                        ?.optJSONObject("seedStage")
                        ?.optInt("stageLevel")
                        ?.toString()
            }
            currentPlantScene = indexJson.optString("currentPlantScene", currentPlantScene)

            if (userId == null) {
                userId = UserMap.currentUid
            }

            val dailyState = TaskFlowExecutionState()
            runOrchardRewardWorkflow(indexJson, userId!!, dailyState)
            runOrchardCultivationWorkflow(dailyState)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "start.run err:", t)
        } finally {
            Log.orchard("执行结束-${getName()}")
        }
    }

    internal fun orchardSpreadManure(
        dailyState: TaskFlowExecutionState,
        useExistingManureOnly: Boolean = false,
    ) {
        try {
            val modeSet = plantModeField.value
            val targetLimitMain = orchardSpreadManureCountMain.value ?: 0
            val targetLimitYeb = orchardSpreadManureCountYeb.value ?: 0
            val yebEnabled = targetLimitYeb != 0 && (modeSet == PlantModeType.YEB || modeSet == PlantModeType.HYBRID)
            val mainEnabled = targetLimitMain != 0 && (modeSet == PlantModeType.MAIN || modeSet == PlantModeType.HYBRID)
            while (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                val waterYeb = yebEnabled && StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT_YEB !in dailyState.executedActionKeys
                val waterMain = mainEnabled && StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT !in dailyState.executedActionKeys
                if (!waterYeb && !waterMain) return

                TaskExecutionReport.current()?.ensureSessionActive()
                val goldenBeanReserve = goldenBeanManureReserveAmount()
                var progressed = false
                if (waterYeb) {
                    progressed = waterTree("yeb", targetLimitYeb, goldenBeanReserve, dailyState, useExistingManureOnly)
                }
                if (waterMain) {
                    progressed = waterTree("main", targetLimitMain, goldenBeanReserve, dailyState, useExistingManureOnly) || progressed
                }
                if (useExistingManureOnly || !progressed || receiveOrchardTaskAward.value != true ||
                    Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_TASKS_DONE) ||
                    ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted
                ) break

                val before = JSONObject(AntOrchardRpcCall.orchardSyncIndex(
                    wua = SecurityBodyHelper.getSecurityBodyData(4).toString(),
                    syncIndexTypes = "QUERY_MAIN_ACCOUNT_INFO",
                    source = ENTRY_SOURCE,
                ))
                val rewards = TaskFlowEngine(
                    OrchardDailyTaskFlowAdapter(continuation = "water_awards"),
                    roundSleepMs = executeIntervalInt.toLong(),
                    executionState = dailyState,
                ).run()
                if (rewards.interrupted || !rewards.progressed) break
                if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return
                val after = JSONObject(AntOrchardRpcCall.orchardSyncIndex(
                    wua = SecurityBodyHelper.getSecurityBodyData(4).toString(),
                    syncIndexTypes = "QUERY_MAIN_ACCOUNT_INFO",
                    source = ENTRY_SOURCE,
                ))
                val balanceBefore = before.optJSONObject("farmMainAccountInfo")?.optLong("happyPoint", -1L) ?: -1L
                val balanceAfter = after.optJSONObject("farmMainAccountInfo")?.optLong("happyPoint", -1L) ?: -1L
                if (!isOrchardRpcSuccessResponse(before) || !isOrchardRpcSuccessResponse(after) ||
                    balanceBefore < 0L || balanceAfter < 0L
                ) {
                    Log.error(TAG, "农场补领奖肥料回查未确认，保留后续调度 before=$before after=$after")
                    return
                }
                if (balanceAfter <= balanceBefore) break
                Log.orchard("农场补领奖肥料已增加: $balanceBefore → $balanceAfter，继续施肥")
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "orchardSpreadManure err:", t)
        }
    }

    private fun goldenBeanManureReserveAmount(): Int {
        val goldenBean = Model.getModel(GoldenBeanTreasure::class.java) ?: return 0
        if (!goldenBean.isEnable()) return 0

        val configuredAmount = goldenBean.goldenBeanManureExchangeDailyReserveAmount.value ?: 0
        if (configuredAmount == 0) return 0
        val exchangedToday =
            if (configuredAmount > 0) {
                Status.getIntFlagToday(StatusFlags.FLAG_GOLDEN_BEAN_MANURE_EXCHANGE_AMOUNT) ?: 0
            } else {
                0
            }
        val configuredRemaining =
            if (configuredAmount > 0) {
                (configuredAmount - exchangedToday).coerceAtLeast(0)
            } else {
                0
            }
        if (configuredAmount < -1 ||
            (configuredAmount > 0 && configuredRemaining <= 0)
        ) return 0

        val indexResponse =
            try {
                GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index())
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException || error is InterruptedException) throw error
                Log.printStackTrace("GoldenBeanTreasure", "农场读取金豆预留额度异常:", error)
                return 0
            }
        if (indexResponse == null || !GoldenBeanTreasureSupport.isSuccess(indexResponse)) {
            Log.goldenBean("金豆夺宝预留额度查询失败，农场本轮不设置预留")
            return 0
        }

        val plan = GoldenBeanTreasureSupport.planManureExchange(
            indexResponse, configuredAmount, goldenBean.goldenBeanManureRemainingAmount.value ?: 0,
        ) ?: return 0
        val reserveAmount = plan.reservedManure + plan.minimumRemainingManure
        Log.orchard("农场为金豆夺宝预留肥料额度: $reserveAmount")
        return reserveAmount
    }

    internal fun spreadManureForSesame(): Boolean {
        if (!isEnable() || plantModeField.value == PlantModeType.YEB) return false
        val targetLimit = orchardSpreadManureCountMain.value ?: 0
        if (targetLimit == 0) return false
        val progressed = waterTree(
            targetScene = "main",
            targetLimit = targetLimit,
            goldenBeanReserve = goldenBeanManureReserveAmount(),
            source = "DNHZ_NC_zhimajingnangSF",
            maxActions = 1,
        )
        if (progressed && receiveOrchardTaskAward.value == true &&
            !Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_TASKS_DONE)
        ) {
            scheduleOrchardContinuation("water_awards", System.currentTimeMillis())
        }
        return progressed
    }

    private fun waterTree(
        targetScene: String,
        targetLimit: Int,
        goldenBeanReserve: Int,
        dailyState: TaskFlowExecutionState? = null,
        useExistingManureOnly: Boolean = false,
        source: String = ACTION_SOURCE,
        maxActions: Int = Int.MAX_VALUE,
    ): Boolean {
        TaskExecutionReport.current()?.ensureSessionActive()
        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return false
        var wateredThisCall = 0
        val isMain = targetScene == "main"
        val waterToLimit = targetLimit == -1
        val sceneName = if (isMain) "种果树" else "种摇钱树"
        // 独立计数：果树使用原Flag，摇钱树使用新Key
        val statusKey = if (isMain) StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT else StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT_YEB

        var totalWatered = Status.getIntFlagToday(statusKey) ?: 0
        var fertilizerReplenishTried = false

        Log.orchard(
            if (waterToLimit) {
                "开始 $sceneName 任务，当前进度: $totalWatered，目标: 施肥到当日上限"
            } else {
                "开始 $sceneName 任务，当前进度: $totalWatered"
            },
        )

        // 切换场景
        try {
            AntOrchardRpcCall.switchPlantScene(targetScene, getSceneSource(targetScene))
            currentPlantScene = targetScene
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        }

        do {
            TaskExecutionReport.current()?.ensureSessionActive()
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return wateredThisCall > 0
            try {
                // 检查肥料余额
                val orchardIndexData =
                    JSONObject(
                        AntOrchardRpcCall.orchardIndex(
                            source = getSceneSource(targetScene),
                            wua = buildIndexWua(targetScene),
                        ),
                    )
                if (orchardIndexData.optString("resultCode") != "100") break

                val taobaoDataStr = orchardIndexData.optString("taobaoData")
                if (taobaoDataStr.isEmpty()) break
                val batchSpreadInfo = orchardIndexData.optJSONObject("batchSpreadInfo")

                val taobaoData = JSONObject(taobaoDataStr)
                if (isPlantSelectionExplicitlyMissing(taobaoData, targetScene)) {
                    Log.orchard("$sceneName 前置状态不足: 服务端未返回已选种状态，本轮跳过施肥")
                    return wateredThisCall > 0
                }
                val accountInfo = taobaoData.optJSONObject("gameInfo")?.optJSONObject("accountInfo")
                val beforeDaily = if (isMain) taobaoData.optJSONObject("statistics")
                    ?.optInt("dailyAppWateringCount", -1)?.takeIf { it >= 0 } else null
                if (beforeDaily != null) {
                    if (beforeDaily < totalWatered) {
                        Log.error(TAG, "$sceneName 首页日累计回退 $totalWatered -> $beforeDaily，本轮停止施肥")
                        dailyState?.executedActionKeys?.add(statusKey)
                        return wateredThisCall > 0
                    }
                    totalWatered = beforeDaily
                    Status.setIntFlagToday(statusKey, totalWatered)
                }
                if (!waterToLimit && totalWatered >= targetLimit) {
                    dailyState?.executedActionKeys?.add(statusKey)
                    Log.orchard("$sceneName: 服务端已完成施肥目标 $totalWatered/$targetLimit")
                    return wateredThisCall > 0
                }

                val primaryBalance = accountInfo?.optLong("happyPoint", -1L)?.takeIf { it >= 0L }
                val primaryCost = accountInfo?.optLong("wateringCost", -1L)?.takeIf { it > 0L }
                val syncedAccount = if (primaryBalance == null || primaryCost == null) {
                    val sync = JSONObject(AntOrchardRpcCall.orchardSyncIndex(
                        wua = SecurityBodyHelper.getSecurityBodyData(4).toString(),
                        syncIndexTypes = "QUERY_MAIN_ACCOUNT_INFO",
                        source = ENTRY_SOURCE,
                    ))
                    if (!isOrchardRpcSuccessResponse(sync)) {
                        Log.error(TAG, "$sceneName 肥料账户同步失败 raw=$sync")
                        return wateredThisCall > 0
                    }
                    sync.optJSONObject("farmMainAccountInfo")
                } else null
                val happyPoint = primaryBalance ?: syncedAccount?.optLong("happyPoint", -1L)?.takeIf { it >= 0L }
                val singleWateringCost = primaryCost ?: syncedAccount?.optLong("wateringCost", -1L)?.takeIf { it > 0L }
                if (happyPoint == null || singleWateringCost == null) {
                    Log.error(TAG, "$sceneName 未取得有效肥料余额或单次成本，本轮不提交施肥")
                    return wateredThisCall > 0
                }
                val effectiveGoldenBeanReserve = if (happyPoint >= goldenBeanReserve) goldenBeanReserve else 0
                val availableManureForWatering = (happyPoint - effectiveGoldenBeanReserve).coerceAtLeast(0L)
                val batchSpreadTimes = batchSpreadInfo?.optInt("batchSpreadTimes", 1)?.takeIf { it > 1 } ?: 1
                val batchSpreadValid = batchSpreadInfo?.optBoolean("batchSpreadValid", false) == true

                if (goldenBeanReserve > 0 && happyPoint < goldenBeanReserve) {
                    Log.orchard(
                        "$sceneName 当前肥料 $happyPoint 不足以满足金豆夺宝预留 $goldenBeanReserve，" +
                            "本轮取消预留并继续使用完整余额",
                    )
                }
                if (happyPoint < singleWateringCost) {
                    if (!useExistingManureOnly && !fertilizerReplenishTried) {
                        fertilizerReplenishTried = true
                        val replenishResult = ExchangeReplenisher.replenish(
                            need = ExchangeEffectNeed.ORCHARD_FERTILIZER,
                            reason = "$sceneName 肥料不足",
                            maxCount = 1,
                        ) {
                            AntOrchardRpcCall.orchardIndex(
                                source = getSceneSource(targetScene),
                                wua = buildIndexWua(targetScene),
                            )
                        }
                        if (replenishResult == ExchangeReplenishResult.EXCHANGED) {
                            Log.orchard("$sceneName 肥料不足已触发会员积分补兑，重新查询库存")
                            continue
                        }
                        if (replenishResult == ExchangeReplenishResult.RETRY_LATER) {
                            Log.orchard("$sceneName 肥料补兑暂不可用，保留后续调度重试")
                        }
                    }
                    Log.orchard("$sceneName 肥料不足: 当前 $happyPoint < 消耗 $singleWateringCost")
                    return wateredThisCall > 0
                }
                if (availableManureForWatering < singleWateringCost) {
                    Log.orchard(
                        "$sceneName 保留金豆夺宝肥料额度 $effectiveGoldenBeanReserve 后可用 " +
                            "$availableManureForWatering < 消耗 $singleWateringCost，停止施肥",
                    )
                    return wateredThisCall > 0
                }

                val remainingTarget = if (waterToLimit) Int.MAX_VALUE else (targetLimit - totalWatered).coerceAtLeast(0)
                val useBatchSpread = batchSpreadValid && batchSpreadTimes > 1 &&
                    remainingTarget >= batchSpreadTimes && maxActions - wateredThisCall >= batchSpreadTimes &&
                    availableManureForWatering / singleWateringCost >= batchSpreadTimes

                val wua = SecurityBodyHelper.getSecurityBodyData(4).toString()

                // 已提交但未确认成功时，同轮不再通过营地、挑战或补施重复提交。
                dailyState?.executedActionKeys?.add(statusKey)
                val spreadResponse =
                    AntOrchardRpcCall.orchardSpreadManure(
                        wua,
                        source,
                        useBatchSpread,
                        targetScene,
                    )
                val spreadJson = JSONObject(spreadResponse)
                val resultCode = spreadJson.optString("resultCode")

                if (resultCode == "P14" || resultCode == "P13") {
                    Log.orchard("$sceneName 服务端已达当日次数或余额终态，停止施肥")
                    return wateredThisCall > 0
                }

                if (resultCode == "H06" || resultCode == "H09") {
                    Log.error(TAG, "$sceneName 施肥受限[classification=BUSINESS_LIMIT resultCode=$resultCode] raw=$spreadJson")
                    return wateredThisCall > 0
                }
                if (resultCode != "100" || spreadJson.opt("success") == false) {
                    Log.error(TAG, "$sceneName 施肥失败[resultCode=$resultCode] raw=$spreadJson")
                    return wateredThisCall > 0
                }

                val spreadData = spreadJson.optString("taobaoData").takeIf { it.isNotBlank() }?.let(::JSONObject)
                val afterDaily = if (isMain) spreadData?.optJSONObject("statistics")
                    ?.optInt("dailyAppWateringCount", -1)?.takeIf { it >= 0 } else null
                val yebResult = if (isMain) null else spreadJson.optJSONObject("yebSceneSpreadResult")
                val batch = spreadJson.optJSONObject("batchSpreadInfo")
                // 日累计包含本次调用外的施肥，优先使用回包中的单次结果。
                val actualWaterTimes = when {
                    yebResult?.has("spreadTimesOnce") == true -> yebResult.optInt("spreadTimesOnce", -1)
                    batch?.opt("useBatchSpread") == true -> batch.optInt("batchSpreadTimes", -1)
                    batch?.opt("useBatchSpread") == false -> 1
                    afterDaily != null && beforeDaily != null -> afterDaily - beforeDaily
                    !useBatchSpread && spreadData?.optLong("currentCost") == singleWateringCost -> 1
                    else -> 0
                }
                if (actualWaterTimes <= 0 || afterDaily != null && afterDaily <= totalWatered ||
                    spreadJson.optString("currentPlantScene", targetScene) != targetScene
                ) {
                    Log.error(TAG, "$sceneName 施肥实际次数未确认，停止本轮重复提交 raw=$spreadJson")
                    TaskExecutionReport.current()?.recordException()
                    return wateredThisCall > 0
                }
                wateredThisCall += actualWaterTimes
                totalWatered = afterDaily ?: (totalWatered + actualWaterTimes)
                Status.setIntFlagToday(statusKey, totalWatered)
                val stageText = if (isMain) {
                    spreadData?.optJSONObject("currentStage")?.optString("stageText").orEmpty()
                } else {
                    yebResult?.optJSONObject("plantProgressInfo")?.optString("levelProgress")
                        ?.takeIf { it.isNotBlank() }?.let { "当前进度:${it.removeSuffix("%")}%" }.orEmpty()
                }
                Log.orchard("施肥💩[$sceneName] $stageText|本次:$actualWaterTimes|累计:$totalWatered")

                if (waterToLimit || totalWatered < targetLimit) {
                    dailyState?.executedActionKeys?.remove(statusKey)
                }

                // 检查施肥后礼盒
                extraInfoGet(from = "water")
                tryReceiveSpreadManureActivityAwardByQueryIndex()
            } finally {
                // 连续施肥遵守 executeInterval 配置；失败或提前退出本轮也保留相同请求间隔。
                CoroutineUtils.sleepCompat(executeIntervalInt.toLong())
            }
        } while (wateredThisCall < maxActions && (waterToLimit || totalWatered < targetLimit))

        Log.orchard(
            if (waterToLimit) {
                "$sceneName 施肥结束，已按当日上限模式停止，最终累计: $totalWatered"
            } else {
                "$sceneName 施肥结束，最终累计: $totalWatered"
            },
        )
        return wateredThisCall > 0
    }

    private fun isPlantSelectionExplicitlyMissing(
        taobaoData: JSONObject,
        targetScene: String,
    ): Boolean =
        if (targetScene == "main") {
            taobaoData.optJSONObject("gameInfo")?.let { gameInfo ->
                gameInfo.optJSONObject("plantInfo")?.optJSONObject("seedStage") == null
            } ?: false
        } else {
            taobaoData.optJSONObject("yebScenePlantInfo")?.has("plantProgressInfo") == false
        }

    internal fun receiveMoneyTreeReward(): Boolean {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_MONEY_TREE_COLLECTED)) return true
        try {
            val cal = Calendar.getInstance()
            if (cal.get(Calendar.HOUR_OF_DAY) < 7) {
                cal.set(Calendar.HOUR_OF_DAY, 7)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                scheduleOrchardContinuation("money_tree", cal.timeInMillis)
                return false
            }
            val json = JSONObject(AntOrchardRpcCall.moneyTreeTrigger())
            val result = json.optJSONObject("result")
            if ((json.has("success") && !json.optBoolean("success")) ||
                (result?.has("success") == true && !result.optBoolean("success"))
            ) {
                Log.error(TAG, "摇钱树奖励领取失败: $json")
                return false
            }
            if (result?.optString("errCode") == "03000021" && result.optString("errKey") == "emptyAwardList") {
                Log.orchard("摇钱树💰[奖励已领取，本轮无需重复领取]")
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_MONEY_TREE_COLLECTED)
                return true
            }
            val amount = result?.optJSONObject("awardInfo")?.optString("totalAmount")?.toBigDecimalOrNull()
            if (amount == null || amount.signum() < 0) {
                Log.error(TAG, "摇钱树领奖结果未确认，保留后续回查: $json")
                return false
            }
            if (amount.signum() > 0) Log.orchard("摇钱树💰[获得余额]#${amount.toPlainString()} 元")
            else Log.orchard("摇钱树暂无奖励可领")
            Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_MONEY_TREE_COLLECTED)
            return true
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "receiveMoneyTreeReward err:", t)
            return false
        }
    }

    /**
     * 获取额外信息（包含每日肥料、施肥礼盒）
     * @param from "entry" 或 "water"
     */
    internal fun extraInfoGet(from: String = "entry") {
        try {
            val source = if (from == "entry") ENTRY_SOURCE else ACTION_SOURCE
            val response = AntOrchardRpcCall.extraInfoGet(from, source)
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val data = jo.optJSONObject("data") ?: return
                val extraData = data.optJSONObject("extraData") ?: return
                val fertilizerPacket = extraData.optJSONObject("fertilizerPacket") ?: return

                // 状态为 waitTake 时领取
                if (fertilizerPacket.optString("status") == "todayFertilizerWaitTake") {
                    val num = fertilizerPacket.optInt("todayFertilizerNum")
                    val setResponse = JSONObject(AntOrchardRpcCall.extraInfoSet(source))
                    if (setResponse.getString("resultCode") == "100") {
                        val typeName = if (from == "water") "礼盒" else "每日"
                        Log.orchard("领取${typeName}肥料💩[${num}g]")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "extraInfoGet err:", t)
        }
    }

    internal fun checkLotteryPlus() {
        try {
            if (treeLevel == null) return
            val response = AntOrchardRpcCall.querySubplotsActivity(treeLevel!!)
            val json = JSONObject(response)
            if (!ResChecker.checkRes(TAG, json)) return

            val subplots = json.optJSONArray("subplotsActivityList") ?: return
            for (i in 0 until subplots.length()) {
                val activity = subplots.getJSONObject(i)
                if (activity.optString("activityType") == "LOTTERY_PLUS") {
                    val extendStr = activity.optString("extend")
                    if (extendStr.isNotEmpty()) {
                        val lotteryPlusInfo = JSONObject(extendStr)
                        drawLotteryPlus(lotteryPlusInfo)
                    }
                    break
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "checkLotteryPlus err", t)
        }
    }

    internal fun drawLotteryPlus(lotteryPlusInfo: JSONObject) {
        try {
            if (!lotteryPlusInfo.has("userSevenDaysGiftsItem")) return

            val itemId = lotteryPlusInfo.getString("itemId")
            val jo = lotteryPlusInfo.getJSONObject("userSevenDaysGiftsItem")
            val ja = jo.getJSONArray("userEverydayGiftItems")

            for (i in 0 until ja.length()) {
                val jo2 = ja.getJSONObject(i)
                if (jo2.getString("itemId") == itemId) {
                    if (!jo2.getBoolean("received")) {
                        Log.orchard("七日礼包: 发现未领取奖励 (itemId=$itemId)")
                        val jo3 = JSONObject(AntOrchardRpcCall.drawLottery())
                        if (jo3.getString("resultCode") == "100") {
                            val userEverydayGiftItems =
                                jo3
                                    .getJSONObject("lotteryPlusInfo")
                                    .getJSONObject("userSevenDaysGiftsItem")
                                    .getJSONArray("userEverydayGiftItems")

                            for (j in 0 until userEverydayGiftItems.length()) {
                                val jo4 = userEverydayGiftItems.getJSONObject(j)
                                if (jo4.getString("itemId") == itemId) {
                                    val awardCount = jo4.optInt("awardCount", 1)
                                    Log.orchard("七日礼包🎁[获得肥料]#${awardCount}g")
                                    break
                                }
                            }
                        } else {
                            Log.orchard(jo3.toString())
                        }
                    } else {
                        Log.orchard("七日礼包: 今日已领取")
                    }
                    break
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "drawLotteryPlus err:", t)
        }
    }

    internal fun doOrchardDailyTask(userId: String, dailyState: TaskFlowExecutionState) {
        try {
            if (userId.isNotBlank()) {
                this.userId = userId
            }
            val daily = TaskFlowEngine(
                OrchardDailyTaskFlowAdapter(), roundSleepMs = executeIntervalInt.toLong(), executionState = dailyState,
            ).run()
            if (!daily.interrupted) {
                PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "orchard_${this.userId}::daily")
                daily.deferredUntil?.let { scheduleOrchardContinuation("daily", it) }
            }
            val star = TaskFlowEngine(OrchardDailyTaskFlowAdapter(starTasks = true), roundSleepMs = 0L).run()
            if (!star.interrupted) {
                PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "orchard_${this.userId}::star")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doOrchardDailyTask err:", t)
        }
    }

    internal fun doOrchardHomeGameTasks() {
        val result = TaskFlowEngine(OrchardHomeGameTaskFlowAdapter(this), roundSleepMs = executeIntervalInt.toLong()).run()
        if (result.interrupted) return
        val next = result.deferredUntil
        if (next == null) {
            PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "orchard_${userId}::home_games")
        } else if (!scheduleOrchardContinuation("home_games", next)) {
            Log.error(TAG, "农场首页游戏计时未能登记续接")
        }
    }

    internal fun doOrchardGameCenterTasks() {
        PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "orchard_${userId}::game_center")
        TaskFlowEngine(OrchardGameCenterTaskFlowAdapter(), roundSleepMs = executeIntervalInt.toLong()).run()
    }

    private inner class OrchardGameCenterTaskFlowAdapter : TaskFlowAdapter {
        private val dailyTasks = OrchardDailyTaskFlowAdapter()
        override val moduleName: String = ORCHARD_TASK_BLACKLIST_MODULE
        override val flowName: String = "农场乐园"
        private var eggActionPending = false
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun query(): JSONObject = JSONObject(AntOrchardRpcCall.queryGameCenter())

        override fun isQuerySuccess(response: JSONObject): Boolean =
            isOrchardRpcSuccessResponse(response) && response.optJSONArray("gameInfoVOS") != null

        override fun extractItems(response: JSONObject): List<TaskFlowItem> = buildList {
            val eggs = response.optJSONObject("goldenEggInfoVO")
            val available = eggs?.optInt("unsmashedGoldenEggs", -1) ?: -1
            val used = eggs?.optInt("smashedGoldenEggs", -1) ?: -1
            val eggLimit = eggs?.optInt("goldenEggLimit", -1) ?: -1
            if (available > 0 && used >= 0) {
                add(TaskFlowItem(
                    id = "smashedGoldenEgg", title = "农场砸金蛋", status = "TODO", type = "smashedGoldenEgg",
                    sceneCode = "ORCHARD", raw = eggs, current = used, progress = available.toString(),
                ))
            }
            val games = response.optJSONArray("gameInfoVOS") ?: return@buildList
            for (gameIndex in 0 until games.length()) {
                val game = games.optJSONObject(gameIndex) ?: continue
                val eggGameId = game.optString("gameId")
                // 取蛋按游戏去重，不依赖单款奖励是否已领或是否存在任务列表。
                if (available == 0 && used >= 0 && used < eggLimit && eggGameId.isNotBlank()) {
                    add(TaskFlowItem(
                        id = "goldenEgg:$eggGameId", title = game.optString("title").ifBlank { eggGameId },
                        status = "TODO", type = "goldenEgg", sceneCode = "ORCHARD", raw = game,
                    ))
                }
                if (receiveOrchardTaskAward.value != true) continue
                val tasks = game.optJSONArray("taskInfoList") ?: continue
                for (taskIndex in 0 until tasks.length()) {
                    val task = tasks.optJSONObject(taskIndex) ?: continue
                    val raw = JSONObject(task.toString()).apply {
                        if (optString("gameId").isBlank()) put("gameId", game.optString("gameId"))
                        if (optString("gameUrl").isBlank()) put("gameUrl", game.optString("gameUrl"))
                    }
                    val gameId = raw.optString("gameId")
                    val taskId = raw.optString("taskId")
                    val status = raw.optString("taskStatus")
                    val current = raw.optInt("rightsTimes", 0)
                    val limit = raw.optInt("rightsTimesLimit", 0)
                    add(TaskFlowItem(
                        id = "$gameId:$taskId", title = resolveOrchardTaskTitle(raw),
                        status = status, type = taskId, sceneCode = raw.optString("sceneCode"),
                        actionType = raw.optString("actionType"),
                        blacklistKeys = listOf("$gameId:$taskId", taskId, gameId).filter { it.isNotBlank() },
                        raw = raw, progress = "$status:$current:$limit", current = current, limit = limit,
                    ))
                }
            }
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean =
            item.type == "goldenEgg" && eggActionPending

        override fun isPendingActionResolved(
            item: TaskFlowItem,
            action: TaskFlowAction,
            response: JSONObject,
            items: List<TaskFlowItem>,
            submitted: JSONObject?,
        ): Boolean? {
            if (item.type != "goldenEgg" && item.type != "smashedGoldenEgg") return null
            eggActionPending = false
            val eggs = response.optJSONObject("goldenEggInfoVO") ?: return false
            val available = eggs.optInt("unsmashedGoldenEggs", -1)
            if (item.type == "goldenEgg") return available > 0
            val before = item.raw?.optInt("unsmashedGoldenEggs", -1) ?: return false
            val used = item.current ?: return false
            return available in 0 until before && eggs.optInt("smashedGoldenEggs", -1) - used >= minOf(before, 10)
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            if (item.type == "smashedGoldenEgg") return TaskFlowPhase.READY_TO_COMPLETE
            if (item.type == "goldenEgg") return when (GameCenterPlayRpcCall.resolveTaskAction(item.raw).action) {
                GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT,
                GameCenterPlayRpcCall.TaskAction.DURATION_ONLY,
                GameCenterPlayRpcCall.TaskAction.CLICK_THEN_DURATION,
                GameCenterPlayRpcCall.TaskAction.EXTERNAL_BROWSE -> TaskFlowPhase.READY_TO_COMPLETE
                else -> TaskFlowPhase.BUSINESS_ACTION
            }
            val status = item.status.uppercase()
            if (status in setOf("FINISHED", "COMPLETE", "WAIT_RECEIVE", "TO_RECEIVE")) return TaskFlowPhase.REWARD_READY
            if (item.limit != null && item.limit > 0 && (item.current ?: 0) >= item.limit) return TaskFlowPhase.TERMINAL
            val repeatable = item.limit != null && item.limit > 0 && (item.current ?: 0) < item.limit
            return when {
                status in setOf("TODO", "WAIT_COMPLETE") || status == "RECEIVED" && repeatable -> when (GameCenterPlayRpcCall.resolveTaskAction(item.raw, leyuan = true).action) {
                    GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT,
                    GameCenterPlayRpcCall.TaskAction.DURATION_ONLY,
                    -> TaskFlowPhase.READY_TO_COMPLETE
                    GameCenterPlayRpcCall.TaskAction.DEFERRED -> TaskFlowPhase.BUSINESS_ACTION
                    else -> TaskFlowPhase.UNKNOWN
                }
                status in setOf("RECEIVED", "HAS_RECEIVED", "DONE", "COMPLETED", "SUCCESS") -> TaskFlowPhase.TERMINAL
                else -> TaskFlowPhase.UNKNOWN
            }
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            if (item.type == "smashedGoldenEgg") {
                return smashedGoldenEgg(item, minOf(item.progress.toInt(), 10))
            }
            if (item.type == "goldenEgg") {
                val result = kotlinx.coroutines.runBlocking(
                    TaskExecutionReport.current()?.let { it.context + (it.executionJob ?: EmptyCoroutineContext) }
                        ?: EmptyCoroutineContext,
                ) {
                    GameCenterPlayRpcCall.advanceTask(
                        "orchard_game_center:${item.sceneCode}:${item.id}", GameCenterPlayRpcCall.resolveTaskAction(item.raw),
                        item.raw, channel = "nongchangleyuan", detail = orchardActionDetail(item, "gameCenterReport"),
                        logger = Log::orchard, confirmProgress = {
                            val response = query()
                            if (!isQuerySuccess(response)) null
                            else response.optJSONObject("goldenEggInfoVO")?.optInt("unsmashedGoldenEggs", -1)
                                ?.takeIf { it >= 0 }?.let { it > 0 }
                        },
                    )
                }
                if (result.failureType == null && result.submissionStarted != false &&
                    (result.success || result.deferredReason == DeferredReason.STATE_CONFIRMATION)
                ) {
                    eggActionPending = true
                    return result.copy(progressChanged = false)
                }
                return result
            }
            val decision = GameCenterPlayRpcCall.resolveTaskAction(item.raw, leyuan = true)
            return when (decision.action) {
                GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT -> kotlinx.coroutines.runBlocking(
                    TaskExecutionReport.current()?.let { it.context + (it.executionJob ?: EmptyCoroutineContext) }
                        ?: EmptyCoroutineContext,
                ) {
                    LeyuanGameTask.advance(requireNotNull(decision.mappedTask), item.raw,
                        channel = "nongchangleyuan", detail = orchardActionDetail(item, "gameCenterReport"),
                        logger = Log::orchard, confirmProgress = {
                            val response = query()
                            if (!isQuerySuccess(response)) {
                                Log.error(TAG, "农场独立游戏上报后查询失败:$response")
                                null
                            } else {
                                val current = extractItems(response).firstOrNull { it.id == item.id }
                                if (current == null) {
                                    Log.error(TAG, "农场独立游戏任务缺失，尚未确认权益:${item.id}")
                                    null
                                } else (current.current ?: 0) > (item.current ?: 0) ||
                                    current.status != item.status && current.status in setOf("FINISHED", "RECEIVED")
                            }
                        })
                }
                GameCenterPlayRpcCall.TaskAction.DURATION_ONLY -> GameCenterPlayRpcCall.advanceDuration(
                    "orchard_game_center:${item.sceneCode}:${item.id}:${item.progress}", requireNotNull(decision.contract),
                )
                else -> TaskFlowActionResult.failure(
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE, message = decision.reason,
                    detail = orchardActionDetail(item, "gameCenterReport"),
                )
            }
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult =
            if (!item.raw?.optString("taskPlantType").isNullOrBlank()) dailyTasks.receive(item)
            else TaskFlowActionResult.defer(
                io.github.aoguai.sesameag.task.common.DeferredReason.PREREQUISITE_PENDING,
                message = "游戏权益由服务端下发，本轮跳过",
                detail = orchardActionDetail(item, "gameCenterReceive"),
            )

        override fun logInfo(message: String) = Log.orchard(message)
        override fun logError(message: String) = Log.error(TAG, message)
    }

    private inner class OrchardDailyTaskFlowAdapter(
        private val starTasks: Boolean = false,
        private val continuation: String? = null,
    ) : TaskFlowAdapter {
        private val activeStages = mutableSetOf<Pair<String, String>>()
        private val loggedSkipKeys = mutableSetOf<String>()
        private var latestListTaskResponse = JSONObject()
        private var listModeLogged = false
        private var signHandled = false
        private var linkedHintsLogged = false

        override val moduleName: String = ORCHARD_TASK_BLACKLIST_MODULE
        override val flowName: String = if (starTasks) "农场努力流星任务" else "农场任务"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun isFlowHandledToday(): Boolean =
            continuation == null && !starTasks && Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_TASKS_DONE)

        override fun query(): JSONObject {
            val response = if (starTasks) AntOrchardRpcCall.listStarTasks() else AntOrchardRpcCall.orchardListTask()
            if (response.isBlank()) {
                return JSONObject()
                    .put("resultCode", "")
                    .put("resultDesc", "orchardListTask返回空")
            }
            val result = JSONObject(response)
            if (!starTasks && (continuation == null || continuation == "daily") && isOrchardRpcSuccessResponse(result)) {
                val tasks = result.optJSONArray("taskList")
                val staged = (0 until (tasks?.length() ?: 0)).mapNotNull { tasks?.optJSONObject(it) }
                    .filter { it.optString("actionType") == "MULTI_STAGE" && it.optString("taskPlantType") == "ANTIEP" }
                for ((scene, entries) in staged.groupBy { it.getString("sceneCode") }) {
                    val detail = JSONObject(AntOrchardRpcCall.listTaskByIds(entries.map { it.getString("taskId") }, scene))
                    if (!isOrchardRpcSuccessResponse(detail)) return detail
                    val groups = detail.getJSONArray("taskGroupInfoList")
                    for (groupIndex in 0 until groups.length()) {
                        val infos = groups.getJSONObject(groupIndex).getJSONArray("taskInfoList")
                        for (index in 0 until infos.length()) {
                            val info = infos.getJSONObject(index)
                            val base = info.getJSONObject("taskBaseInfo")
                            val task = entries.firstOrNull { it.optString("taskId") == base.optString("taskType") } ?: continue
                            val rights = info.getJSONObject("taskRights")
                            task.put("taskBaseInfo", base).put("taskRights", rights)
                                .put("taskStatus", base.getString("taskStatus"))
                            for (key in listOf("rightsTimes", "rightsTimesLimit", "alreadyReceiveAwardCount", "totalAwardCount")) {
                                if (rights.has(key)) task.put(key, rights.get(key))
                            }
                        }
                    }
                }
            }
            return result
        }

        override fun isQuerySuccess(response: JSONObject): Boolean =
            isOrchardRpcSuccessResponse(response) &&
                response.optJSONArray(if (starTasks) "taskInfos" else "taskList") != null

        override fun isQueryComplete(response: JSONObject): Boolean =
            isQuerySuccess(response) && (continuation != null || starTasks || !response.has("signTaskInfo") || signHandled)

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            latestListTaskResponse = response
            if (continuation == null && !starTasks) handleListMetadata(response)
            val taskList = response.optJSONArray(if (starTasks) "taskInfos" else "taskList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until taskList.length()) {
                val task = taskList.optJSONObject(i) ?: continue
                if (starTasks) {
                    val biz = JSONObject(task.optString("bizInfo").ifBlank { "{}" })
                    task.put("taskId", task.optString("taskType")).put("taskDisplayConfig", biz)
                        .put("actionType", biz.optString("actionType")).put("taskPlantType", "ANTIEP")
                }
                val title = resolveOrchardTaskTitle(task)
                val taskId = task.optString("taskId").trim()
                if (continuation == "daily") {
                    if (task.optJSONObject("taskBaseInfo")?.optString("taskProdPlayType") !=
                        "MINI_GAME_MULTI_STAGE_VISIT_FLOAT_BALL"
                    ) continue
                    val scene = task.optString("sceneCode")
                    // 只续接已有计时的实例；尚未到期的实例仍由原计时返回下一次唤醒时间。
                    if ((scene to taskId) !in activeStages) {
                        val stage = task.optInt("rightsTimes", -1)
                        val timer = io.github.aoguai.sesameag.util.UserDataStoreManager.getInstance(userId.orEmpty())
                            ?.get("orchard_stage:$scene:$taskId:$stage", Long::class.javaObjectType) ?: continue
                        if (!io.github.aoguai.sesameag.util.TimeUtil.isSameDay(timer, System.currentTimeMillis())) continue
                        activeStages.add(scene to taskId)
                    }
                }
                val groupId = task.optString("groupId").trim()
                val rightsTimesLimit = task.optInt("rightsTimesLimit", 0)
                val rightsTimes = task.optInt("rightsTimes", 0)
                val taskRequire = task.optInt("taskRequire", 0)
                val taskProgress = task.optInt("taskProgress", 0)
                val currentProgress: Int? =
                    when {
                        rightsTimesLimit > 0 -> rightsTimes
                        taskRequire > 0 -> taskProgress
                        else -> null
                    }
                val progressLimit: Int? =
                    when {
                        rightsTimesLimit > 0 -> rightsTimesLimit
                        taskRequire > 0 -> taskRequire
                        else -> null
                    }

                if (task.optString("taskStatus") == "RECEIVED" && task.optString("actionType") == "VISIT" &&
                    task.optJSONObject("taobaoTaskParams") != null && taskId.isNotBlank() &&
                    rightsTimesLimit > 0 && rightsTimes >= rightsTimesLimit &&
                    loggedSkipKeys.add("received:$groupId:$taskId:$rightsTimes")
                ) {
                    Log.orchard("农场任务[$title]已领取 $rightsTimes/$rightsTimesLimit")
                }
                items.add(
                    TaskFlowItem(
                        id = taskId,
                        title = title,
                        status = task.optString("taskStatus").trim(),
                        type = taskId,
                        sceneCode = task.optString("sceneCode").trim(),
                        actionType = task.optString("actionType").trim(),
                        blacklistKeys = listOf(groupId, taskId).filter { it.isNotBlank() },
                        raw = task,
                        progress = if (task.optString("actionType") == "ANTFARM_COLLECT_MANURE") {
                            val factory = response.optJSONObject("manureFactory")
                            val manure = factory?.optJSONObject("manure")
                            val pots = manure?.optJSONArray("manurePotList")
                            val resources = (0 until (pots?.length() ?: 0)).mapNotNull { index ->
                                pots?.optJSONObject(index)?.let { pot ->
                                    "${pot.optString("manurePotNO")}:${pot.optString("calculateTime")}:${pot.optString("manurePotNum")}"
                                }
                            }.sorted().joinToString("|")
                            "${buildOrchardTaskProgress(task)}:${factory?.optBoolean("canCollect")}:${manure?.optString("tempManurePot")}:$resources"
                        } else buildOrchardTaskProgress(task),
                        current = currentProgress,
                        limit = progressLimit,
                    ),
                )
            }
            return items
        }

        override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            val before = previous.raw ?: return false
            val after = current.raw ?: return false
            val counters = if (mapPhase(previous) == TaskFlowPhase.REWARD_READY) {
                listOf("alreadyReceiveAwardCount", "receiveTimes")
            } else listOf("rightsTimes", "taskProgress", "alreadyReceiveAwardCount")
            return counters.any { key ->
                val value = before.optInt(key, -1)
                value >= 0 && after.optInt(key, -1) > value
            }
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase =
            if (item.status.uppercase() in setOf("FINISHED", "COMPLETE", "WAIT_RECEIVE", "TO_RECEIVE", "UNLOCKED")) {
                TaskFlowPhase.REWARD_READY
            } else if (item.raw?.optJSONObject("taskBaseInfo")?.optString("taskProdPlayType") == "MINI_GAME_MULTI_STAGE_VISIT_FLOAT_BALL") {
                if (item.current != null && item.limit != null && item.current >= item.limit) TaskFlowPhase.TERMINAL
                else TaskFlowPhase.READY_TO_COMPLETE
            } else when (item.status.uppercase()) {

                "ACCEPTED", "AWARDING" -> TaskFlowPhase.BUSINESS_ACTION
                "TODO",
                "WAIT_COMPLETE",
                -> {
                    when {
                        item.actionType == "VISIT" && item.raw?.optJSONObject("taobaoTaskParams") != null ->
                            TaskFlowPhase.BUSINESS_ACTION
                        item.actionType == "ANTFOREST_DEFOLIATION" ||
                            item.id == "goldenbean_receive3000bean" || item.id == "ORCHARD_NCLY_ZADAN2_500" ->
                            TaskFlowPhase.BUSINESS_ACTION

                        // 这组访问任务依赖各自的业务入口，不接受普通 finishTask。TRIGGER 仍按原规则执行。
                        item.sceneCode == "ANTFARM_ORCHARD_TASK_V2" &&
                            item.raw?.optString("taskPlantType") == "ANTIEP" &&
                            (item.actionType == "COMMON_USED_VISIT" && item.id == "ORCHARD_NORMAL_JINDOU_CHANGYONG" ||
                                item.actionType == "VISIT" && item.id in setOf(
                                    "ORCHARD_NORMAL_TAOJINBI_VISIT", "GKQDRW_1201", "ORCHARD_NORMAL_TAB2",
                                )) -> TaskFlowPhase.BUSINESS_ACTION

                        item.raw?.let(::isSupportedTaobaoVisitTask) == true -> TaskFlowPhase.READY_TO_COMPLETE

                        item.actionType == "ANTFARM_COLLECT_MANURE" ||
                            item.actionType == "XLIGHT" ||
                            item.raw?.let(::orchardGamePlayContract) != null ||
                            GameCenterPlayRpcCall.resolveTaskAction(item.raw).action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT ||
                            (!userId.isNullOrBlank() && item.sceneCode.isNotBlank() && item.type.isNotBlank()) ->
                            TaskFlowPhase.READY_TO_COMPLETE

                        else -> TaskFlowPhase.UNKNOWN
                    }
                }

                "RECEIVED",
                "HAS_RECEIVED",
                "DONE",
                "COMPLETED",
                "SUCCESS",
                -> {
                    TaskFlowPhase.TERMINAL
                }

                else -> {
                    TaskFlowPhase.UNKNOWN
                }
            }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            val phase = mapPhase(item)
            if (phase != TaskFlowPhase.REWARD_READY) {
                when (continuation) {
                    "star" -> return true
                    "water_awards" -> if (item.actionType != "ANTFARM_COLLECT_MANURE") return true
                    "golden_bean" -> if (item.id != TASK_JINDOU_TREASURE) return true
                }
            }
            if (shouldSkipOrchardManurePot(item)) {
                return true
            }
            when (phase) {
                TaskFlowPhase.BUSINESS_ACTION -> {
                    logTaskSkipOnce(item, "等待业务条件满足 action=${item.actionType}，本轮不提交完成请求")
                    return true
                }

                else -> {
                    Unit
                }
            }

            return false
        }

        override fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>?): Boolean {
            val blacklisted = super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)
            if (blacklisted) {
                logTaskSkipOnce(item, "已在黑名单中，跳过处理")
            }
            return blacklisted
        }

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean =
            !isBlacklisted(item, autoBlacklist) && mapPhase(item) != TaskFlowPhase.TERMINAL

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val task = item.raw ?: return missingOrchardRawResult(item, "triggerTbTask")
            if (starTasks && task.optBoolean("directReceiveAward", false)) {
                return TaskFlowActionResult.defer(
                    DeferredReason.PREREQUISITE_PENDING, "努力流星由业务自动发奖",
                ).copy(submissionStarted = false)
            }
            val taskId = task.optString("taskId")
            val taskPlantType = task.optString("taskPlantType")
            if (taskId.isBlank() || taskPlantType.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "缺少 taskId/taskPlantType",
                    rpc = "AntOrchardRpcCall.triggerTbTask",
                    detail = orchardActionDetail(item, "receive"),
                )
            }

            val source = resolveTaskActionSource(task) ?: ACTION_SOURCE
            val response = JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType, source))
            if (isOrchardRpcSuccessResponse(response)) {
                val awardCount = response.optInt("incAwardCount", 0)
                if (response.opt("provideRightsSuccess") == false) {
                    return buildOrchardTaskFailureResult(
                        response, item.id, item.title, "receive", "AntOrchardRpcCall.triggerTbTask", item,
                    ).copy(submissionStarted = true)
                }
                if (awardCount <= 0) {
                    return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
                        .copy(rpc = "AntOrchardRpcCall.triggerTbTask", raw = response.toString())
                }
                Log.orchard("领取奖励🎖️[${item.title}]#${awardCount}g肥料")
                return TaskFlowActionResult.success()
            }
            return buildOrchardTaskFailureResult(
                response = response,
                taskId = item.id,
                title = item.title,
                action = "receive",
                rpc = "AntOrchardRpcCall.triggerTbTask",
                item = item,
            )
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val task = item.raw ?: return missingOrchardRawResult(item, "complete")
            if (item.id == "ANTFARM_ORCHARD_NORMAL_GONGGEFANGWEN") {
                val source = resolveTaskActionSource(task)
                if (source.isNullOrBlank()) return missingOrchardRawResult(item, "orchardIndex.source")
                val visited = JSONObject(AntOrchardRpcCall.orchardIndex(source))
                if (!isOrchardRpcSuccessResponse(visited)) return buildOrchardTaskFailureResult(
                    visited, item.id, item.title, "visit", "AntOrchardRpcCall.orchardIndex", item,
                )
                return TaskFlowActionResult.success(refreshAfterAction = true)
            }
            val base = task.optJSONObject("taskBaseInfo")
            if (base?.optString("taskProdPlayType") == "MINI_GAME_MULTI_STAGE_VISIT_FLOAT_BALL") {
                val stage = task.getInt("rightsTimes")
                val params = when (val value = base.get("prodPlayParam")) {
                    is JSONObject -> value
                    is String -> JSONObject(value)
                    else -> throw IllegalArgumentException("农场阶段配置无法解析: $base")
                }
                val seconds = params.getJSONArray("miniGameMultiVisitFloatBallConfigList")
                    .getJSONObject(stage).getInt("timeCount")
                require(seconds >= 0) { "农场阶段时长无效: $seconds" }
                val store = io.github.aoguai.sesameag.util.UserDataStoreManager.getInstance(userId.orEmpty())
                    ?: return TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "无法保存农场阶段计时", detail = orchardActionDetail(item, "multiStage"))
                val timerKey = "orchard_stage:${item.sceneCode}:${item.id}:$stage"
                if (seconds > 0) {
                    val now = System.currentTimeMillis()
                    val readyAt = store.get(timerKey, Long::class.javaObjectType)?.takeIf {
                        io.github.aoguai.sesameag.util.TimeUtil.isSameDay(it, now)
                    } ?: (now + seconds * 1000L).also { store.put(timerKey, it, requirePersistence = true) }
                    if (now < readyAt) return TaskFlowActionResult.defer(
                        DeferredReason.TIME_WINDOW, "农场阶段浏览计时", deferredUntil = readyAt,
                    )
                }
                val response = JSONObject(AntOrchardRpcCall.finishTask(
                    userId = if (stage == 0) userId.orEmpty() else "", sceneCode = item.sceneCode, taskType = item.type,
                    source = if (stage == 0) ENTRY_SOURCE else "H5", requestType = if (stage == 0) "NORMAL" else "H5",
                    outBizNo = "${item.type}_${stage}_${System.currentTimeMillis()}",
                ))
                if (!isOrchardRpcSuccessResponse(response)) return buildOrchardTaskFailureResult(
                    response, item.id, item.title, "multiStage", "AntOrchardRpcCall.finishTask", item,
                )
                val award = response.optJSONObject("finishAwardResultVO")
                if (award == null || award.optInt("stage", -1) != stage + 1 || award.optInt("deltaAwardCount", 0) <= 0) {
                    return TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "农场阶段完成未确认发奖", rpc = "AntOrchardRpcCall.finishTask", raw = response.toString())
                }
                store.remove(timerKey)
                Log.orchard("农场阶段任务[${item.title}] 第${stage + 1}阶段获得${award.optInt("deltaAwardCount")}g肥料")
                return TaskFlowActionResult.success()
            }
            val gameAction = GameCenterPlayRpcCall.resolveTaskAction(task)
            if (gameAction.action == GameCenterPlayRpcCall.TaskAction.EXTERNAL_BROWSE) {
                return GameCenterPlayRpcCall.advanceExternalBrowseTask("orchardBrowse:${item.sceneCode}:${item.id}:${item.progress}", task)
            }
            if (gameAction.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT) {
                return kotlinx.coroutines.runBlocking(
                    TaskExecutionReport.current()?.let { it.context + (it.executionJob ?: EmptyCoroutineContext) }
                        ?: EmptyCoroutineContext,
                ) {
                    NonDurationGameTask.advance(requireNotNull(gameAction.mappedTask), task,
                        channel = "nongchangleyuan", detail = orchardActionDetail(item, "gameReport"),
                        logger = Log::orchard)
                }
            }
            orchardGamePlayContract(task)?.let { contract ->
                val result = GameCenterPlayRpcCall.advanceDuration(
                    "orchard_game:${item.sceneCode}:${item.id}:${item.progress}", contract,
                )
                if (!result.success || result.deferredReason != null) return result
                if (result.submissionStarted == true) Log.orchard("农场乐园任务[${item.title}]时长请求已受理")
                if (starTasks) return completeStarTask(item)
                return executeOrchardFinishTask(
                    action = "GAME_PLAY",
                    sceneCode = item.sceneCode,
                    taskId = task.optString("taskId"),
                    groupId = task.optString("groupId"),
                    title = item.title,
                    task = task,
                )
            }
            if (item.actionType != "TRIGGER" && GameCenterPlayRpcCall.describeTask(task).isGameTask &&
                gameAction.action in setOf(
                    GameCenterPlayRpcCall.TaskAction.DEFERRED, GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                )) return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, gameAction.reason)
                    .copy(submissionStarted = false)
            if (starTasks) return completeStarTask(item)
            if (isSupportedTaobaoVisitTask(task)) {
                return executeTaobaoVisitTask(task, item)
            }
            return when (item.actionType) {
                "XLIGHT" -> {
                    completeOrchardXLightTask(item, task)
                }

                "VISIT" -> {
                    executeOrchardFinishTask(
                        action = "VISIT",
                        sceneCode = item.sceneCode,
                        taskId = task.optString("taskId"),
                        groupId = task.optString("groupId"),
                        title = item.title,
                        task = task,
                    )
                }

                "ANTFARM_COLLECT_MANURE" -> {
                    collectOrchardManurePotIfNeeded(item, latestListTaskResponse)
                }

                else -> {
                    executeOrchardFinishTask(
                        action = item.actionType,
                        sceneCode = item.sceneCode,
                        taskId = task.optString("taskId"),
                        groupId = task.optString("groupId"),
                        title = item.title,
                        task = task,
                    )
                }
            }
        }

        override fun actionKey(
            item: TaskFlowItem,
            action: TaskFlowAction,
        ): String = "${action.logName}:${item.id}:${item.raw?.optString("taskId")}:${item.actionType}:${item.status}:${item.progress.ifBlank { "NO_PROGRESS" }}"

        override fun onAllTasksDone(snapshot: io.github.aoguai.sesameag.task.common.TaskFlowSnapshot) {
            if (continuation != null) return
            if (!starTasks) {
                val tasks = latestListTaskResponse.optJSONArray("taskList")
                val dailyQuotaExhausted = tasks != null && tasks.length() > 0 && (0 until tasks.length()).all { index ->
                    val task = tasks.optJSONObject(index) ?: return@all false
                    val limit = task.optInt("rightsTimesLimit", 0)
                    val status = task.optString("taskStatus").uppercase()
                    task.optString("actionType") != "ANTFARM_COLLECT_MANURE" &&
                        status !in setOf("FINISHED", "COMPLETE", "WAIT_RECEIVE", "TO_RECEIVE", "UNLOCKED") &&
                        if (limit > 0) task.optInt("rightsTimes", -1) >= limit
                        else status in setOf("DONE", "COMPLETED", "SUCCESS")
                }
                val goldenBean = Model.getModel(GoldenBeanTreasure::class.java)
                val linkedTasksDone = goldenBean?.isEnable() != true || goldenBean.goldenBeanTreasure.value != true ||
                    Status.hasFlagToday(StatusFlags.FLAG_GOLDEN_BEAN_TASKS_DONE)
                // 本次列表处理完不等于全天完成；等日奖励额度及后置金豆任务均结束后再落标。
                if (dailyQuotaExhausted && linkedTasksDone) {
                    Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_TASKS_DONE)
                }
            }
            Log.orchard("农场本次任务列表已无待处理任务")
        }

        override fun logInfo(message: String) {
            Log.orchard(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun handleListMetadata(response: JSONObject) {
            if (!listModeLogged) {
                val inTeam = response.optBoolean("inTeam", false)
                Log.orchard(if (inTeam) "当前为农场 team 模式（合种/帮帮种已开启）" else "当前为普通单人农场模式")
                listModeLogged = true
            }
            if (!signHandled && response.has("signTaskInfo")) {
                signHandled = orchardSign(response.getJSONObject("signTaskInfo"))
            }
            if (!linkedHintsLogged) {
                linkedHintsLogged = true
                logLinkedTaskHints(response)
            }
        }

        private fun orchardGamePlayContract(task: JSONObject): GameCenterPlayRpcCall.Contract? {
            val display = task.optJSONObject("taskDisplayConfig") ?: return null
            if (display.optString("type").trim() != "nongchangleyuan") return null
            val duration = display.optJSONObject("floatBallConfig")?.optInt("floatBallDuration", 0) ?: 0
            if (duration <= 0) return null
            val contract = GameCenterPlayRpcCall.resolveContract(task, display) ?: return null
            return contract.copy(playTime = duration)
        }

        private fun completeStarTask(item: TaskFlowItem): TaskFlowActionResult {
            val response = JSONObject(AntOrchardRpcCall.finishTask(
                "", item.sceneCode, item.id, "h5", outBizNo = "${item.id}_${System.currentTimeMillis()}",
            ))
            if (!isOrchardRpcSuccessResponse(response)) {
                val failure = buildOrchardTaskFailureResult(
                    response, item.id, item.title, "complete", "AntOrchardRpcCall.finishTask", item,
                )
                // 当前完成接口拒绝不能证明整条游戏链路无闭环，不据此自动拉黑。
                return if (failure.failureType == TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE) {
                    failure.copy(failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW)
                } else failure
            }
            return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
        }

        private fun completeOrchardXLightTask(
            item: TaskFlowItem,
            task: JSONObject,
        ): TaskFlowActionResult = executeXLightTask(task, item)

        private fun missingOrchardRawResult(
            item: TaskFlowItem,
            action: String,
        ): TaskFlowActionResult =
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少原始任务数据",
                rpc = "OrchardDailyTaskFlowAdapter.$action",
                detail = orchardActionDetail(item, action),
            )

        private fun logTaskSkipOnce(
            item: TaskFlowItem,
            reason: String,
        ) {
            val key = "${item.id}:${item.actionType}:$reason"
            if (loggedSkipKeys.add(key)) {
                Log.orchard("农场任务⏭️[${item.title}] $reason")
            }
        }

        private fun shouldSkipOrchardManurePot(item: TaskFlowItem): Boolean {
            if (item.actionType != "ANTFARM_COLLECT_MANURE") {
                return false
            }
            if (skipManurePotCollectThisRound) {
                logTaskSkipOnce(item, "本轮已触发肥料太少保护，跳过重复收取")
                return true
            }
            val manureFactory = latestListTaskResponse.optJSONObject("manureFactory") ?: return false
            if (!manureFactory.optBoolean("canCollect", false)) {
                // orchardListTask can keep this task as TODO after the pot has already been collected.
                logTaskSkipOnce(item, "肥料池前置条件未满足，本轮明确延后")
                return true
            }
            return false
        }
    }

    internal fun receiveLeyuanDailyTaskAwards() {
        try {
            TaskFlowEngine(
                OrchardLeyuanAwardFlowAdapter(),
                roundSleepMs = executeIntervalInt.toLong(),
            ).run()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveLeyuanDailyTaskAwards err:", t)
        }
    }

    private inner class OrchardLeyuanAwardFlowAdapter : TaskFlowAdapter {
        override val moduleName: String = ORCHARD_TASK_BLACKLIST_MODULE
        override val flowName: String = "农场乐园奖励"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun query(): JSONObject = JSONObject(AntOrchardRpcCall.queryOptionalPlay())

        override fun isQuerySuccess(response: JSONObject): Boolean = isOrchardRpcSuccessResponse(response)

        override fun isQueryComplete(response: JSONObject): Boolean =
            response.optJSONObject("taskTriggerPlayInfo")?.optJSONArray("taskList") != null

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val tasks = response.optJSONObject("taskTriggerPlayInfo")?.optJSONArray("taskList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (index in 0 until tasks.length()) {
                val task = tasks.getJSONObject(index)
                if (task.optString("sceneCode") != LEYUAN_DAILY_TASK_SCENE_CODE) continue
                val taskType = task.getString("taskType")
                require(taskType.isNotBlank()) { "农场乐园奖励缺少 taskType: $task" }
                items.add(
                    TaskFlowItem(
                        id = taskType,
                        title = resolveLeyuanTaskTitle(task),
                        status = task.optString("taskStatus"),
                        type = taskType,
                        sceneCode = LEYUAN_DAILY_TASK_SCENE_CODE,
                        raw = task,
                        progress = "rights=${task.optInt("rightsTimes")} task=${task.optInt("taskProgress")} " +
                            "received=${task.optInt("receiveTimes")} rewards=${task.optInt("rewardTimes")} " +
                            "award=${resolveLeyuanAwardCount(task)}",
                    ),
                )
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
            "FINISHED" -> TaskFlowPhase.REWARD_READY
            "RECEIVED", "DONE" -> TaskFlowPhase.TERMINAL
            "TODO" -> TaskFlowPhase.BUSINESS_ACTION
            else -> TaskFlowPhase.UNKNOWN
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val task = requireNotNull(item.raw)
            val count = resolveLeyuanAwardCount(task)
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "乐园奖励缺少有效 awardCount",
                    rpc = "AntOrchardRpcCall.receiveTaskAwardAntOrchard",
                    raw = task.toString(),
                    detail = orchardActionDetail(item, "receive"),
                )
            val response = JSONObject(AntOrchardRpcCall.receiveTaskAwardAntOrchard(item.sceneCode, item.type, count))
            if (isOrchardRpcSuccessResponse(response)) {
                Log.orchard("农场乐园[${item.title}] 领取${count}g肥料")
                return TaskFlowActionResult.success()
            }
            return buildOrchardTaskFailureResult(
                response = response,
                taskId = item.id,
                title = item.title,
                action = "receive",
                rpc = "AntOrchardRpcCall.receiveTaskAwardAntOrchard",
                item = item,
            )
        }

        override fun logInfo(message: String) = Log.orchard(message)

        override fun logError(message: String) = Log.error(TAG, message)
    }

    private fun resolveLeyuanAwardCount(task: JSONObject): Int? =
        sequenceOf("awardCount", "totalAwardCount", "nextStageAwardCount")
            .map { task.optInt(it) }
            .firstOrNull { it > 0 }

    private fun resolveLeyuanTaskTitle(task: JSONObject): String =
        task.optJSONObject("bizInfo")?.optString("title")?.takeIf { it.isNotBlank() }
            ?: task.optString("taskType")

    private fun extractManurePotNos(potList: JSONArray?): LinkedHashSet<String> {
        val potNos = LinkedHashSet<String>()
        if (potList == null) {
            return potNos
        }
        for (i in 0 until potList.length()) {
            potList
                .optJSONObject(i)
                ?.optString("manurePotNO")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { potNos.add(it) }
        }
        return potNos
    }

    private fun collectOrchardManurePotIfNeeded(
        item: TaskFlowItem,
        listTaskJson: JSONObject,
    ): TaskFlowActionResult {
        try {
            if (skipManurePotCollectThisRound) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.PREREQUISITE_PENDING,
                    message = "本轮已触发肥料太少保护，等待后续前置动作推进",
                    rpc = "AntOrchardRpcCall.collectManurePot",
                    detail = orchardActionDetail(item, "collectManurePot"),
                )
            }
            val manureFactory =
                listTaskJson.optJSONObject("manureFactory") ?: run {
                    return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "缺少 manureFactory 字段",
                        rpc = "AntOrchardRpcCall.collectManurePot",
                        raw = listTaskJson.toString(),
                        detail = orchardActionDetail(item, "collectManurePot"),
                    )
                }
            if (!manureFactory.optBoolean("canCollect", false)) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.PREREQUISITE_PENDING,
                    message = "当前不可收取（canCollect=false），等待后续前置动作推进",
                    rpc = "AntOrchardRpcCall.collectManurePot",
                    detail = orchardActionDetail(item, "collectManurePot"),
                )
            }

            val collectTargets = LinkedHashSet<String>()
            val currentUserId = userId ?: UserMap.currentUid
            if (!currentUserId.isNullOrBlank()) {
                val latestAnimalShow = JSONObject(AntOrchardRpcCall.queryAnimalShowInfo(currentUserId))
                if (ResChecker.checkRes(TAG, latestAnimalShow)) {
                    collectTargets.addAll(extractManurePotNos(latestAnimalShow.optJSONArray("manurePotList")))
                }
            }
            if (collectTargets.isEmpty()) {
                val fallbackPotList = manureFactory.optJSONObject("manure")?.optJSONArray("manurePotList")
                collectTargets.addAll(extractManurePotNos(fallbackPotList))
            }
            if (collectTargets.isEmpty()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "缺少可收取的 manurePotNO",
                    rpc = "AntOrchardRpcCall.collectManurePot",
                    raw = listTaskJson.toString(),
                    detail = orchardActionDetail(item, "collectManurePot"),
                )
            }

            val collectResp =
                JSONObject(
                    AntOrchardRpcCall.collectManurePot(collectTargets.joinToString(","), ACTION_SOURCE),
                )
            if (ResChecker.checkRes(TAG, collectResp)) {
                val collected = collectResp.optInt("collectManurePotNum", 0)
                if (collected <= 0) {
                    skipManurePotCollectThisRound = true
                    return TaskFlowActionResult.failure(
                        TaskRpcFailureType.BUSINESS_LIMIT, message = "收取肥料未获得增量",
                        rpc = "AntOrchardRpcCall.collectManurePot", raw = collectResp.toString(),
                    )
                }
                Log.orchard("庄园鸡屎💩[收取肥料]#${collected}g")
                return TaskFlowActionResult.success()
            } else {
                val resultCode = collectResp.optString("resultCode").ifBlank { collectResp.optString("code") }
                val desc =
                    collectResp
                        .optString("memo")
                        .ifBlank { collectResp.optString("desc", collectResp.optString("resultDesc")) }
                if (resultCode == "G03" || desc.contains("肥料太少")) {
                    skipManurePotCollectThisRound = true
                    return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                        code = resultCode,
                        message = desc.ifBlank { "肥料太少，等待后续前置动作推进" },
                        rpc = "AntOrchardRpcCall.collectManurePot",
                        raw = collectResp.toString(),
                        detail = orchardActionDetail(item, "collectManurePot"),
                    )
                }
                return buildOrchardTaskFailureResult(
                    response = collectResp,
                    taskId = item.id,
                    title = item.title,
                    action = "collectManurePot",
                    rpc = "AntOrchardRpcCall.collectManurePot",
                    item = item,
                )
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "collectOrchardManurePotIfNeeded err:", t)
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = t.message.orEmpty(),
                rpc = "AntOrchardRpcCall.collectManurePot",
                raw = t.toString(),
                detail = orchardActionDetail(item, "collectManurePot"),
            )
        }
    }

    internal fun executeXLightTask(
        task: JSONObject,
        item: TaskFlowItem,
    ): TaskFlowActionResult {
        try {
            val title = item.title
            val browseConfig =
                buildOrchardBrowseTaskConfig(task, title)
                    ?: return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "无法构建XLight浏览配置",
                        rpc = "XLightRpcCall.xlightPlugin",
                        raw = task.toString(),
                        detail = orchardActionDetail(item, "xlight"),
                    )
            var finishedCount = 0
            var remainingRounds = browseConfig.rounds
            var round = 1
            var lastFailure: TaskFlowActionResult? = null

            while (remainingRounds > 0) {
                val roundResult = executeOrchardBrowseRound(browseConfig, item, round)
                if (roundResult.finishedCount <= 0) {
                    lastFailure = roundResult.failure
                    break
                }
                finishedCount += roundResult.finishedCount
                remainingRounds = (remainingRounds - roundResult.finishedCount).coerceAtLeast(0)
                if (roundResult.failure != null) {
                    lastFailure = roundResult.failure
                    break
                }
                if (remainingRounds > 0) {
                    round++
                }
            }

            if (finishedCount > 0) {
                Log.orchard("农场浏览任务📺[$title] 完成${finishedCount}次浏览奖励")
            }
            if (lastFailure != null) {
                return lastFailure
            }
            if (finishedCount > 0) {
                return TaskFlowActionResult.success()
            }
            return lastFailure ?: TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "XLight浏览任务未完成",
                rpc = "XLightRpcCall.finishTask",
                raw = task.toString(),
                detail = orchardActionDetail(item, "xlight"),
            )
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "executeXLightTask err:", t)
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = t.message.orEmpty(),
                rpc = "XLightRpcCall.finishTask",
                raw = t.toString(),
                detail = orchardActionDetail(item, "xlight"),
            )
        }
    }

    private fun executeOrchardFinishTask(
        action: String,
        sceneCode: String,
        taskId: String,
        groupId: String,
        title: String,
        task: JSONObject,
    ): TaskFlowActionResult {
        val currentUserId = userId
        if (currentUserId.isNullOrBlank()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少 userId",
                rpc = "AntOrchardRpcCall.finishTask",
                detail = "taskId=$taskId groupId=$groupId taskName=$title action=$action sceneCode=$sceneCode",
            )
        }
        if (sceneCode.isBlank() || taskId.isBlank()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少 sceneCode/taskId",
                rpc = "AntOrchardRpcCall.finishTask",
                raw = task.toString(),
                detail = "taskId=$taskId groupId=$groupId taskName=$title action=$action sceneCode=$sceneCode",
            )
        }
        val source = resolveTaskActionSource(task) ?: ACTION_SOURCE
        val responseText = AntOrchardRpcCall.finishTask(currentUserId, sceneCode, taskId, source)
        if (responseText.isBlank()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "finishTask返回空",
                rpc = "AntOrchardRpcCall.finishTask",
                detail = "taskId=$taskId groupId=$groupId taskName=$title action=$action sceneCode=$sceneCode",
                continueCurrentRoundOnFailure = true,
            )
        }
        val finishResponse = JSONObject(responseText)
        if (isOrchardRpcSuccessResponse(finishResponse)) {
            Log.orchard("农场任务完成请求已接受[$title]")
            return TaskFlowActionResult.success(progressChanged = false)
        }
        val failure = buildOrchardTaskFailureResult(
            response = finishResponse,
            taskId = taskId,
            title = title,
            action = action,
            rpc = "AntOrchardRpcCall.finishTask",
            task = task,
        )
        return failure
    }

    internal fun isOrchardRpcSuccessResponse(response: JSONObject): Boolean {
        if (!response.isNull("success")) return response.optBoolean("success")
        if (!response.isNull("isSuccess")) return response.optBoolean("isSuccess")

        when (val resultCode = response.opt("resultCode")) {
            is Number -> {
                if (resultCode.toInt() == 100 || resultCode.toInt() == 200) {
                    return true
                }
            }

            is String -> {
                if (resultCode.equals("SUCCESS", ignoreCase = true) ||
                    resultCode == "100" ||
                    resultCode == "200"
                ) {
                    return true
                }
            }
        }

        return response.optString("memo").equals("SUCCESS", ignoreCase = true)
    }

    private fun classifyOrchardTaskFailure(response: JSONObject): TaskRpcFailureType {
        val errorCode = extractOrchardRpcErrorCode(response)
        return when {
            errorCode in ORCHARD_BUSINESS_LIMIT_CODES -> TaskRpcFailureType.BUSINESS_LIMIT
            errorCode in ORCHARD_UNSUPPORTED_RPC_CODES -> TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
            errorCode in ORCHARD_NON_RETRYABLE_INVALID_CODES -> TaskRpcFailureType.NON_RETRYABLE_INVALID
            errorCode in ORCHARD_RETRYABLE_RPC_CODES || isMarkedRetryable(response) -> TaskRpcFailureType.RETRYABLE_RPC
            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
        }
    }

    private fun resolveOrchardTaskTitle(task: JSONObject): String {
        val displayConfig = task.optJSONObject("taskDisplayConfig")
        return displayConfig
            ?.optString("title")
            .orEmpty()
            .trim()
            .ifBlank { task.optString("title").trim() }
            .ifBlank { task.optString("taskName").trim() }
            .ifBlank { task.optString("taskId").trim() }
            .ifBlank { task.optString("groupId").trim() }
            .ifBlank { "未知任务" }
    }

    private fun buildOrchardTaskProgress(task: JSONObject): String {
        val parts = mutableListOf<String>()
        val rightsTimesLimit = task.optInt("rightsTimesLimit", 0)
        if (rightsTimesLimit > 0) {
            parts.add("rights=${task.optInt("rightsTimes", 0)}/$rightsTimesLimit")
        }
        val taskRequire = task.optInt("taskRequire", 0)
        if (taskRequire > 0) {
            parts.add("task=${task.optInt("taskProgress", 0)}/$taskRequire")
        }
        if (task.has("alreadyReceiveAwardCount")) {
            parts.add("received=${task.optInt("alreadyReceiveAwardCount")}")
        }
        return parts.joinToString(" ")
    }

    private fun orchardActionDetail(
        item: TaskFlowItem,
        action: String,
    ): String {
        val task = item.raw
        return buildString {
            append("taskId=")
            append(item.id.ifBlank { item.type })
            append(" taskName=")
            append(item.title)
            append(" action=")
            append(action)
            append(" actionType=")
            append(item.actionType.ifBlank { "UNKNOWN" })
            append(" sceneCode=")
            append(item.sceneCode.ifBlank { "UNKNOWN" })
            if (item.progress.isNotBlank()) {
                append(" progress=")
                append(item.progress)
            }
            task
                ?.optString("taskPlantType")
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    append(" taskPlantType=")
                    append(it)
                }
            task
                ?.optString("groupId")
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    append(" groupId=")
                    append(it)
                }
        }
    }

    internal fun buildOrchardTaskFailureResult(
        response: JSONObject,
        taskId: String,
        title: String,
        action: String,
        rpc: String,
        item: TaskFlowItem? = null,
        task: JSONObject? = null,
    ): TaskFlowActionResult {
        val code = extractOrchardRpcErrorCode(response)
        val failureType = when {
            rpc == "AntOrchardRpcCall.triggerTbTask" && code == "392" -> TaskRpcFailureType.TERMINAL_DONE
            rpc in setOf("AntOrchardRpcCall.receiveDrawTaskAward", "AntOrchardRpcCall.receiveTaskAwardAntOrchard") &&
                code == "400000030" -> TaskRpcFailureType.TERMINAL_DONE
            rpc == "AntOrchardRpcCall.finishDrawTask" && code == "2600000016" -> TaskRpcFailureType.TERMINAL_DONE
            else -> classifyOrchardTaskFailure(response)
        }
        val rawTask = item?.raw ?: task
        val detail =
            buildString {
                append("taskId=")
                append(taskId.ifBlank { rawTask?.optString("taskId").orEmpty().ifBlank { "UNKNOWN" } })
                append(" taskName=")
                append(title.ifBlank { "UNKNOWN" })
                append(" action=")
                append(action)
                rawTask
                    ?.optString("actionType")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        append(" actionType=")
                        append(it)
                    }
                rawTask
                    ?.optString("sceneCode")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        append(" sceneCode=")
                        append(it)
                    }
                rawTask
                    ?.optString("taskPlantType")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        append(" taskPlantType=")
                        append(it)
                    }
                rawTask
                    ?.optString("groupId")
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        append(" groupId=")
                        append(it)
                    }
                item
                    ?.progress
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        append(" progress=")
                        append(it)
                    }
            }
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = extractOrchardFailureCode(response),
            message = extractOrchardRpcMessage(response),
            rpc = rpc,
            raw = response.toString(),
            detail = detail,
            continueCurrentRoundOnFailure =
                failureType == TaskRpcFailureType.RETRYABLE_RPC ||
                    failureType == TaskRpcFailureType.BUSINESS_LIMIT,
        )
    }

    private fun buildOrchardBrowseFailureResult(
        item: TaskFlowItem,
        message: String,
        rpc: String,
        raw: String = "",
        failureType: TaskRpcFailureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
    ): TaskFlowActionResult =
        TaskFlowActionResult.failure(
            failureType = failureType,
            message = message,
            rpc = rpc,
            raw = raw,
            detail = orchardActionDetail(item, "xlight"),
            continueCurrentRoundOnFailure =
                failureType == TaskRpcFailureType.RETRYABLE_RPC ||
                    failureType == TaskRpcFailureType.BUSINESS_LIMIT,
        )

    private fun buildOrchardXLightRestriction(
        item: TaskFlowItem,
        response: JSONObject,
    ): TaskFlowActionResult? {
        if (!RpcOfflineRisk.isAdTrafficRisk(response)) {
            return null
        }
        return TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.BUSINESS_LIMIT,
            code = extractOrchardFailureCode(response).ifBlank { "AD_TRAFFIC_RISK" },
            message = extractOrchardRpcMessage(response),
            rpc = "XLightRpcCall.xlightPlugin",
            raw = response.toString(),
            detail = orchardActionDetail(item, "xlight"),
            continueCurrentRoundOnFailure = true,
        )
    }

    private fun extractOrchardFailureCode(response: JSONObject): String {
        val code = extractOrchardRpcErrorCode(response)
        return if (code.isBlank() && RpcOfflineRisk.isAdTrafficRisk(response)) {
            "AD_TRAFFIC_RISK"
        } else {
            code
        }
    }

    private fun extractOrchardRpcErrorCode(response: JSONObject): String =
        response
            .optString("resultCode")
            .ifBlank { response.optString("errorCode") }
            .ifBlank { response.optString("code") }
            .ifBlank { response.optString("resultStatus") }
            .ifBlank { response.optString("retCode") }
            .ifBlank { response.optString("sspErrorCode") }
            .ifBlank { response.optString("errCode") }

    private fun extractOrchardRpcMessage(response: JSONObject): String =
        response
            .optString("memo")
            .ifBlank { response.optString("desc") }
            .ifBlank { response.optString("resultDesc") }
            .ifBlank { response.optString("errorMsg") }
            .ifBlank { response.optString("sspErrorMsg") }
            .ifBlank { response.optString("resultMsg") }
            .ifBlank { response.optString("errorMessage") }
            .ifBlank { response.optString("errMsg") }
            .ifBlank { response.toString() }

    private fun isMarkedRetryable(response: JSONObject): Boolean =
        listOf("retryable", "retriable", "canRetry").any { key ->
            response.has(key) && response.optBoolean(key, false)
        }

    private fun isTaobaoVisitTask(task: JSONObject): Boolean =
        (task.optString("taskPlantType") == "TAOBAO" || task.optJSONObject("taobaoTaskParams") != null) &&
            task.optString("actionType") in setOf("VISIT", "SYSTEM_SWITCH")

    private fun resolveTaskActionSource(task: JSONObject): String? {
        if (task.optString("taskId") in setOf(TASK_JINDOU_TREASURE, TASK_FORTUNE_TREE)) {
            return ENTRY_SOURCE
        }
        if (isTaobaoVisitTask(task)) {
            return resolveTaobaoVisitSource(task)
        }
        return resolveTaskUrlSource(task, listOf("source", "chInfo", "alipayFarmSource"))
    }

    private fun resolveTaobaoVisitSource(task: JSONObject): String? {
        resolveTaskUrlSource(task, listOf("alipayFarmSource", "source", "chInfo"))?.let { return it }
        return "h5".takeIf { isTaobaoVisitTask(task) }
    }

    private fun resolveTaskUrlSource(
        task: JSONObject,
        parameterNames: List<String>,
    ): String? {
        val targetUrl = task.optJSONObject("taskDisplayConfig")?.optString("targetUrl").orEmpty()
        if (targetUrl.isBlank()) {
            return null
        }
        val carriers = linkedSetOf(targetUrl)
        val pendingCarriers = mutableListOf(targetUrl)
        var carrierIndex = 0
        while (carrierIndex < pendingCarriers.size) {
            val carrier = pendingCarriers[carrierIndex++]
            listOf("url", "sourceUrl", "schema", "targetUrl").forEach { key ->
                UrlUtil.getFullNestedUrl(carrier, key)
                    ?.takeIf { it.isNotBlank() && carriers.add(it) }
                    ?.let(pendingCarriers::add)
            }
        }
        return parameterNames.asSequence()
            .flatMap { parameter -> carriers.asSequence().map { UrlUtil.getParamValue(it, parameter) } }
            .firstOrNull { !it.isNullOrBlank() }
    }

    private fun isSupportedTaobaoVisitTask(task: JSONObject): Boolean =
        isTaobaoVisitTask(task) && !resolveTaobaoVisitSource(task).isNullOrBlank()

    private fun executeTaobaoVisitTask(
        task: JSONObject,
        item: TaskFlowItem,
    ): TaskFlowActionResult {
        val actualSource = resolveTaobaoVisitSource(task)
        if (actualSource.isNullOrBlank() || task.optString("taskId").isBlank() || !isTaobaoVisitTask(task)) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "TAOBAO浏览任务缺少 source/taskId 或任务类型不符",
                rpc = "AntOrchardRpcCall.orchardSimple",
                raw = task.toString(),
                detail = orchardActionDetail(item, "taobaoVisit"),
            )
        }

        val simpleResp = JSONObject(AntOrchardRpcCall.orchardSimple(actualSource))
        val simpleResult = simpleResp.optJSONObject("resData") ?: simpleResp
        if (!isOrchardRpcSuccessResponse(simpleResult)) {
            return buildOrchardTaskFailureResult(
                response = simpleResult,
                taskId = item.id,
                title = item.title,
                action = "taobaoVisit",
                rpc = "AntOrchardRpcCall.orchardSimple",
                item = item,
            ).copy(raw = simpleResp.toString())
        }
        Log.orchard("农场淘宝浏览请求已接受[${item.title}]")
        return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false).copy(
            rpc = "AntOrchardRpcCall.orchardSimple", submissionStarted = true,
        )
    }

    private fun executeOrchardBrowseRound(
        config: OrchardBrowseTaskConfig,
        item: TaskFlowItem,
        round: Int,
    ): OrchardBrowseRoundResult {
        val title = item.title
        val session = buildXLightSession()
        val processedEventKeys = mutableSetOf<String>()
        var playingPageInfo: String? = null
        var pageNo = 1
        var finishedCount = 0

        while (pageNo <= 5) {
            val response =
                XLightRpcCall.xlightPlugin(
                    pageUrl = config.pageUrl,
                    pageFrom = XLIGHT_PAGE_FROM,
                    session = session,
                    spaceCode = config.spaceCode,
                    referToken = config.referToken,
                    searchInfo = if (config.usePagedSearchInfo) buildOrchardBrowseSearchInfo(pageNo) else null,
                    playingPageInfo = playingPageInfo,
                    pageNo = pageNo,
                    positionExtMap = config.positionExtMap,
                )
            if (response.isBlank()) {
                Log.orchard("农场浏览任务⏭️[$title] 第${round}轮第${pageNo}页 xlightPlugin 无响应")
                return OrchardBrowseRoundResult(
                    finishedCount,
                    buildOrchardBrowseFailureResult(
                        item = item,
                        message = "xlightPlugin无响应",
                        rpc = "XLightRpcCall.xlightPlugin",
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    ),
                )
            }

            val responseJson = JSONObject(response)
            val xlightRestriction = buildOrchardXLightRestriction(item, responseJson)
            if (xlightRestriction != null) {
                Log.orchard(
                    "农场浏览任务⏭️[$title] 第${round}轮第${pageNo}页广告业务受限: " +
                        xlightRestriction.message.ifBlank { xlightRestriction.code },
                )
                return OrchardBrowseRoundResult(finishedCount, xlightRestriction)
            }
            val playingResult =
                responseJson.optJSONObject("resData")?.optJSONObject("playingResult")
                    ?: responseJson.optJSONObject("playingResult")
            if (playingResult == null) {
                Log.orchard("农场浏览任务⏭️[$title] 第${round}轮第${pageNo}页未返回 playingResult")
                return OrchardBrowseRoundResult(
                    finishedCount,
                    buildOrchardTaskFailureResult(
                        response = responseJson,
                        taskId = item.id,
                        title = item.title,
                        action = "xlightPlugin",
                        rpc = "XLightRpcCall.xlightPlugin",
                        item = item,
                    ),
                )
            }

            val playingBizId = playingResult.optString("playingBizId")
            val nextPlayingPageInfo = playingResult.optString("playingPageInfo").takeIf { it.isNotBlank() }
            val eventRewardInfoList =
                playingResult
                    .optJSONObject("eventRewardDetail")
                    ?.optJSONArray("eventRewardInfoList")
            if (playingBizId.isBlank() || eventRewardInfoList == null || eventRewardInfoList.length() == 0) {
                if (pageNo == 1 && finishedCount == 0) {
                    Log.orchard("农场浏览任务⏭️[$title] 第${round}轮未返回可完成事件")
                }
                if (nextPlayingPageInfo.isNullOrBlank()) {
                    return OrchardBrowseRoundResult(
                        finishedCount,
                        buildOrchardBrowseFailureResult(
                            item = item,
                            message = "未返回可完成浏览事件",
                            rpc = "XLightRpcCall.xlightPlugin",
                            raw = responseJson.toString(),
                        ),
                    )
                }
                playingPageInfo = nextPlayingPageInfo
                pageNo++
                continue
            }

            val browseEvents = mutableListOf<Pair<String, JSONObject>>()
            val queuedEventKeys = mutableSetOf<String>()
            for (i in 0 until eventRewardInfoList.length()) {
                val playEventInfo = eventRewardInfoList.optJSONObject(i) ?: continue
                if (playEventInfo.optString("playingEventType") != "BROWSE") {
                    continue
                }
                val eventKey = buildBrowseEventKey(playingBizId, playEventInfo)
                if (!processedEventKeys.contains(eventKey) && queuedEventKeys.add(eventKey)) {
                    browseEvents.add(eventKey to playEventInfo)
                }
            }
            if (browseEvents.isEmpty()) {
                if (nextPlayingPageInfo.isNullOrBlank()) {
                    return OrchardBrowseRoundResult(
                        finishedCount,
                        buildOrchardBrowseFailureResult(
                            item = item,
                            message = "未返回BROWSE事件",
                            rpc = "XLightRpcCall.xlightPlugin",
                            raw = responseJson.toString(),
                        ),
                    )
                }
                playingPageInfo = nextPlayingPageInfo
                pageNo++
                continue
            }

            browseEvents.sortBy { it.second.optInt("order", Int.MAX_VALUE) }
            var advancedToNextPage = false
            for ((eventKey, browseEvent) in browseEvents) {
                val eventStep = browseEvent.optInt("eventStep", 15).coerceAtLeast(1)
                Log.orchard(
                    "农场浏览任务▶[$title] 第$round/${config.rounds}轮 order=${browseEvent.optInt("order", 0)} 直接提交完成RPC(eventStep=${eventStep}s)",
                )

                val finishResponse =
                    XLightRpcCall.finishTask(
                        playBizId = playingBizId,
                        playEventInfo = browseEvent,
                        iepTaskSceneCode = config.iepTaskSceneCode,
                        iepTaskType = config.iepTaskType,
                    )
                if (finishResponse.isBlank()) {
                    Log.orchard("农场浏览任务❌[$title] 第$round/${config.rounds}轮完成失败: finishTask 无响应")
                    return OrchardBrowseRoundResult(
                        finishedCount,
                        buildOrchardBrowseFailureResult(
                            item = item,
                            message = "finishTask无响应",
                            rpc = "XLightRpcCall.finishTask",
                            failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        ),
                    )
                }
                val finishEnvelope = JSONObject(finishResponse)
                val finishResult = finishEnvelope.optJSONObject("resData") ?: finishEnvelope
                if (!isOrchardRpcSuccessResponse(finishResult)) {
                    Log.error(TAG, "农场浏览任务[$title] 第$round/${config.rounds}轮完成失败 raw=$finishEnvelope")
                    return OrchardBrowseRoundResult(
                        finishedCount,
                        buildOrchardTaskFailureResult(
                            response = finishResult,
                            taskId = item.id,
                            title = item.title,
                            action = "xlightFinishTask",
                            rpc = "XLightRpcCall.finishTask",
                            item = item,
                        ).copy(raw = finishResponse),
                    )
                }
                processedEventKeys.add(eventKey)
                finishedCount++
                if (config.stopAfterFirstRewardInRound) {
                    return OrchardBrowseRoundResult(finishedCount)
                }
                if (!nextPlayingPageInfo.isNullOrBlank()) {
                    // 抓包显示分页浏览链路是一页一奖，完成当前奖励后需继续翻页刷新状态。
                    playingPageInfo = nextPlayingPageInfo
                    pageNo++
                    advancedToNextPage = true
                    break
                }
            }

            if (advancedToNextPage) {
                continue
            }
            if (nextPlayingPageInfo.isNullOrBlank()) {
                break
            }
            playingPageInfo = nextPlayingPageInfo
            pageNo++
        }

        return OrchardBrowseRoundResult(finishedCount)
    }

    private fun buildOrchardBrowseTaskConfig(
        task: JSONObject,
        title: String,
    ): OrchardBrowseTaskConfig? {
        val taskDisplayConfig = task.optJSONObject("taskDisplayConfig") ?: return null
        val targetUrl = taskDisplayConfig.optString("targetUrl")
        if (targetUrl.isEmpty()) {
            Log.orchard("农场浏览任务⏭️[$title] 缺少 targetUrl")
            return null
        }

        val pageUrl =
            UrlUtil.getFullNestedUrl(targetUrl, "url")
                ?: UrlUtil.getParamValue(targetUrl, "url")
                ?: targetUrl.takeIf { it.startsWith("http") }
        if (pageUrl.isNullOrEmpty()) {
            Log.orchard("农场浏览任务⏭️[$title] 无法解析 pageUrl")
            return null
        }

        val spaceCode =
            UrlUtil.extractParamFromUrl(pageUrl, "spaceCodeFeeds")
                ?: UrlUtil.getParamValue(targetUrl, "spaceCodeFeeds")
        if (spaceCode.isNullOrEmpty()) {
            Log.orchard("农场浏览任务⏭️[$title] 无法解析 spaceCodeFeeds")
            return null
        }

        val referToken =
            UrlUtil.extractParamFromUrl(pageUrl, "tokenFeeds")
                ?: UrlUtil.getParamValue(targetUrl, "tokenFeeds")
        val actionType = task.optString("actionType")
        val iepTaskSceneCode =
            UrlUtil.getParamValue(targetUrl, "iepTaskSceneCode")
                ?: task.optString("sceneCode").takeIf { actionType == "VISIT" && it.isNotBlank() }
        val iepTaskType =
            UrlUtil.getParamValue(targetUrl, "iepTaskType")
                ?: task.optString("taskId").takeIf { actionType == "VISIT" && it.isNotBlank() }
        val rightsTimes = task.optInt("rightsTimes", 0)
        val canDoTaskTimesLimit =
            UrlUtil.getParamValue(targetUrl, "canDoTaskTimesLimit")?.toIntOrNull()
                ?: task.optInt("rightsTimesLimit", 0).takeIf { it > 0 && actionType == "VISIT" }
                ?: task.optInt("rightsTimesLimit", 0).takeIf { it > 0 }
        val rounds = canDoTaskTimesLimit?.let { (it - rightsTimes).coerceAtLeast(0) } ?: 1
        if (canDoTaskTimesLimit != null && rounds <= 0) {
            Log.orchard("农场浏览任务⏭️[$title] 剩余次数不足 rightsTimes=$rightsTimes rightsTimesLimit=$canDoTaskTimesLimit")
            return null
        }
        val positionExtMap = JSONObject()
        if (canDoTaskTimesLimit != null && referToken.isNullOrBlank()) {
            positionExtMap.put("canDoTaskTimesLimit", canDoTaskTimesLimit.toString())
        }

        return OrchardBrowseTaskConfig(
            pageUrl = pageUrl,
            spaceCode = spaceCode,
            referToken = referToken,
            iepTaskSceneCode = iepTaskSceneCode,
            iepTaskType = iepTaskType,
            rounds = rounds,
            positionExtMap = positionExtMap,
            usePagedSearchInfo =
                referToken.isNullOrBlank() &&
                    pageUrl.contains("multi-stage-task.html") &&
                    iepTaskSceneCode != null &&
                    iepTaskType != null,
            stopAfterFirstRewardInRound =
                rounds == 1 &&
                    referToken.isNullOrBlank() &&
                    pageUrl.contains("multi-stage-task.html"),
        )
    }

    private fun buildBrowseEventKey(
        playBizId: String,
        playEventInfo: JSONObject,
    ): String =
        "$playBizId#${playEventInfo.optInt("order", -1)}#${playEventInfo.optInt("rewardId", -1)}#${playEventInfo.optInt("eventStep", 0)}"

    private fun buildOrchardBrowseSearchInfo(pageNo: Int): JSONObject? {
        if (pageNo <= 1) {
            return null
        }
        return JSONObject().apply {
            put("rangeFilter", "goodsPrice:-")
            put("tabKey", "all")
        }
    }

    private data class OrchardBrowseTaskConfig(
        val pageUrl: String,
        val spaceCode: String,
        val referToken: String?,
        val iepTaskSceneCode: String?,
        val iepTaskType: String?,
        val rounds: Int,
        val positionExtMap: JSONObject,
        val usePagedSearchInfo: Boolean,
        val stopAfterFirstRewardInRound: Boolean,
    )

    private data class OrchardBrowseRoundResult(
        val finishedCount: Int,
        val failure: TaskFlowActionResult? = null,
    )

    private fun logLinkedTaskHints(responseJson: JSONObject) {
        val convertToManureTask = responseJson.optJSONObject("convertToManureTask")
        if (convertToManureTask != null && convertToManureTask.optBoolean("showTask", false)) {
            val taskStatus = convertToManureTask.optString("taskStatus")
            if (taskStatus == "TODO") {
                Log.orchard("农场联动任务⏭️[${convertToManureTask.optString("title")}] 需由森林模块完成")
            }
        }
    }

    private fun getSceneSource(scene: String = currentPlantScene): String = if (scene == "yeb") YEB_SOURCE else ENTRY_SOURCE

    private fun buildIndexWua(scene: String = currentPlantScene): String =
        if (scene == "yeb") SecurityBodyHelper.getSecurityBodyData(4).toString() else ""

    internal fun tryReceiveSpreadManureActivityAward(indexJson: JSONObject) {
        try {
            // 领奖状态由阶段终态决定；缺失 manureTaskAwardReceive 时不能推定已经领取。
            val alreadyReceived =
                indexJson.has("manureTaskAwardReceive") && indexJson.optBoolean("manureTaskAwardReceive", false)
            val stage =
                indexJson
                    .optJSONObject("spreadManureActivity")
                    ?.optJSONObject("spreadManureStage")
                    ?: return
            val status = stage.optString("status")
            if (alreadyReceived || status != "FINISHED") {
                return
            }
            val sceneCode = stage.optString("sceneCode")
            val taskType = stage.optString("taskType")
            if (sceneCode.isBlank() || taskType.isBlank()) {
                Log.error(TAG, "丰收奖励字段缺失: sceneCode=$sceneCode taskType=$taskType")
                return
            }
            val awardCount = stage.optInt("awardCount", 0)
            val awardResp =
                JSONObject(
                    AntOrchardRpcCall.receiveTaskAward(sceneCode, taskType, ACTION_SOURCE),
                )
            if (isOrchardRpcSuccessResponse(awardResp)) {
                Log.orchard("丰收奖励🎁[领取成功]#${awardCount}g肥料")
                completeSpreadManureActivityTaskIfPresent()
            } else {
                Log.error(TAG, "丰收奖励领取失败[classification=${classifyOrchardTaskFailure(awardResp)}] raw=$awardResp")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "tryReceiveSpreadManureActivityAward err:", t)
        }
    }

    private fun completeSpreadManureActivityTaskIfPresent() {
        val response = JSONObject(AntOrchardRpcCall.refinedOperation(RECEIVE_SPREAD_MANURE_ACTIVITY_AWARD_ACTION))
        if (!ResChecker.checkRes(TAG, response)) {
            Log.error(TAG, "丰收奖励任务刷新失败: $response")
            return
        }

        val taskInfo =
            response.optJSONObject("taskInfo")
                ?: response.optJSONObject("spreadManureActivity")?.optJSONObject("taskInfo")
                ?: return
        val task = taskInfo.optJSONObject("taskBaseInfo") ?: taskInfo
        if (task.optString("taskStatus") !in setOf("TODO", "WAIT_COMPLETE")) {
            return
        }

        val sceneCode = task.optString("sceneCode")
        val taskType = task.optString("taskType")
        if (sceneCode.isBlank() || taskType.isBlank() || userId.isNullOrBlank()) {
            Log.error(TAG, "丰收奖励任务缺少 sceneCode/taskType/userId raw=$taskInfo")
            return
        }

        val title = resolveSpreadManureActivityTaskTitle(task)
        val action = task.optString("finishTaskActionType").ifBlank { task.optString("actionType") }
        val result =
            executeOrchardFinishTask(
                action = action,
                sceneCode = sceneCode,
                taskId = taskType,
                groupId = task.optString("groupId"),
                title = title,
                task = task,
            )
        if (result.success) {
            Log.orchard("丰收奖励任务[$title] 完成请求已接受")
        } else {
            Log.error(TAG, "丰收奖励任务[$title] 完成失败[classification=${result.failureType}] ${result.message} raw=${result.raw}")
        }
    }

    private fun resolveSpreadManureActivityTaskTitle(task: JSONObject): String {
        val bizInfo = task.opt("bizInfo")
        val biz =
            when (bizInfo) {
                is JSONObject -> bizInfo
                is String -> runCatching { JSONObject(bizInfo) }.getOrNull()
                else -> null
            }
        return sequenceOf(
            biz?.optString("taskTitle"),
            biz?.optString("title"),
            task.optString("taskType"),
        ).firstOrNull { !it.isNullOrBlank() } ?: "UNKNOWN"
    }

    internal fun tryReceiveSpreadManureActivityAwardByQueryIndex() {
        try {
            val refreshed =
                JSONObject(
                    AntOrchardRpcCall.orchardSyncIndex(
                        wua = SecurityBodyHelper.getSecurityBodyData(4).toString(),
                        syncIndexTypes = "QUERY_SPREAD_MANURE_ACTIVITY",
                        source = ACTION_SOURCE,
                    ),
                )
            if (!ResChecker.checkRes(TAG, refreshed)) {
                return
            }
            tryReceiveSpreadManureActivityAward(refreshed)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "tryReceiveSpreadManureActivityAwardByQueryIndex err:", t)
        }
    }

    private fun buildXLightSession(): String = "u_${RandomUtil.getRandomString(5)}_${RandomUtil.getRandomString(5)}"

    private fun orchardSign(signTaskInfo: JSONObject): Boolean {
        try {
            val currentSignItem = signTaskInfo.getJSONObject("currentSignItem")
            if (!currentSignItem.getBoolean("signed")) {
                val joSign = JSONObject(AntOrchardRpcCall.orchardSign())
                if (joSign.getString("resultCode") == "100") {
                    val awardCount =
                        joSign
                            .getJSONObject("signTaskInfo")
                            .getJSONObject("currentSignItem")
                            .getInt("awardCount")
                    Log.orchard("农场签到📅[获得肥料]#${awardCount}g")
                    return joSign.optJSONObject("signTaskInfo")?.optJSONObject("currentSignItem")?.optBoolean("signed") == true
                } else {
                    Log.error(TAG, "农场签到失败 raw=$joSign")
                }
            } else {
                Log.orchard("农场今日已签到")
                return true
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "orchardSign err:", t)
        }
        return false
    }

    private fun smashedGoldenEgg(item: TaskFlowItem, count: Int): TaskFlowActionResult {
        return try {
            // 每批交回原任务流，用同一乐园回包同时确认已砸量和库存。
            val response = JSONObject(AntOrchardRpcCall.smashedGoldenEgg(count))
            if (!ResChecker.checkRes(TAG, response)) {
                return buildOrchardTaskFailureResult(
                    response, item.id, item.title, "smashedGoldenEgg", "AntOrchardRpcCall.smashedGoldenEgg", item,
                )
            }
            val batchSmashedList = response.optJSONArray("batchSmashedList") ?: JSONArray()
            for (i in 0 until batchSmashedList.length()) {
                val smashedItem = batchSmashedList.optJSONObject(i) ?: continue
                val manureCount = smashedItem.optInt("manureCount", -1)
                if (manureCount <= 0) continue
                val jackpot = smashedItem.optBoolean("jackpot", false)
                Log.orchard("砸出肥料 🎖️: $manureCount g" + if (jackpot) "（触发大奖）" else "")
            }
            TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = true)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "smashedGoldenEgg err:", t)
            TaskFlowActionResult.failure(
                if (t is java.io.IOException) TaskRpcFailureType.RETRYABLE_RPC else TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = t.message.orEmpty(), rpc = "AntOrchardRpcCall.smashedGoldenEgg", raw = t.toString(),
            )
        }
    }

    internal fun syncTaobaoLimitBalloon() {
        try {
            val lazyIndexResp =
                JSONObject(
                    AntOrchardRpcCall.orchardLazyIndex(currentPlantScene.ifBlank { "main" }, ENTRY_SOURCE),
                )
            if (!ResChecker.checkRes(TAG, lazyIndexResp)) {
                Log.orchard("农场限时福利🎈查询失败: $lazyIndexResp")
                return
            }

            val balloonCooper = lazyIndexResp.optJSONObject("balloonCooper") ?: return
            val activityId = balloonCooper.optString("activityId")
            val activityType = balloonCooper.optString("activityType")
            val status = balloonCooper.optString("status")
            val extendJson =
                balloonCooper
                    .optString("extend")
                    .takeIf { it.isNotBlank() }
                    ?.let { JSONObject(it) }
            val balloonScene = extendJson?.optString("balloonScene").orEmpty()
            if (activityType != "BALLOON") return
            if (status != "INIT" && status != "TODO") return

            val startResp =
                JSONObject(
                    AntOrchardRpcCall.triggerSubplotsActivity(activityId, activityType, "START"),
                )
            if (!ResChecker.checkRes(TAG, startResp)) {
                Log.orchard("农场限时福利🎈触发失败: $startResp")
                return
            }

            val wua = SecurityBodyHelper.getSecurityBodyData(4).toString()
            val syncBalloonScene = balloonScene.ifBlank { activityId }
            val syncResp =
                JSONObject(
                    AntOrchardRpcCall.orchardSyncIndex(
                        wua = wua,
                        syncIndexTypes = "QUERY_BALLOON_COOPER",
                        balloonScene = syncBalloonScene,
                        source = ACTION_SOURCE,
                    ),
                )
            if (!ResChecker.checkRes(TAG, syncResp)) {
                Log.orchard("农场限时福利🎈状态同步失败: $syncResp")
                return
            }

            val syncedStatus = syncResp.optJSONObject("balloonCooper")?.optString("status")
            if (syncedStatus.isNullOrBlank()) {
                Log.orchard("农场限时福利🎈已触发并同步 QUERY_BALLOON_COOPER")
            } else {
                Log.orchard("农场限时福利🎈状态同步: $status -> $syncedStatus")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "syncTaobaoLimitBalloon err:", t)
        }
    }

    internal fun receiveOrchardVisitAward() {
        try {
            val initialResponse =
                JSONObject(
                    AntOrchardRpcCall.receiveOrchardVisitAward(
                        diversionSource = "patch9Visit",
                        source = ENTRY_SOURCE,
                    ),
                )
            if (!isOrchardRpcSuccessResponse(initialResponse)) {
                Log.error(TAG, "回访奖励查询失败 raw=$initialResponse")
                return
            }

            val awardResponse =
                if (initialResponse.optBoolean("needManualReceive") && initialResponse.opt("canCollect") != false) {
                    JSONObject(
                        AntOrchardRpcCall.receiveOrchardVisitAward(
                            diversionSource = "patch9Visit",
                            source = ENTRY_SOURCE,
                            manualReceive = true,
                        ),
                    )
                } else {
                    initialResponse
                }
            if (!isOrchardRpcSuccessResponse(awardResponse)) {
                Log.error(TAG, "回访奖励领取失败 raw=$awardResponse")
                return
            }

            val awardList = awardResponse.optJSONArray("orchardVisitAwardList") ?: JSONArray()
            var confirmed = 0
            for (i in 0 until awardList.length()) {
                val award = awardList.optJSONObject(i) ?: continue
                val awardCount = award.optInt("awardCount")
                if (awardCount <= 0 || award.opt("success") == false ||
                    awardResponse.optBoolean("needManualReceive") || awardResponse.optBoolean("canCollect")
                ) continue
                Log.orchard("回访奖励[${award.optString("awardDesc")}] $awardCount g肥料")
                confirmed++
            }
            if (confirmed > 0 && confirmed == awardList.length()) {
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_WIDGET_DAILY_AWARD)
                Log.orchard("回访奖励领取完成")
            } else if (awardList.length() == 0 && awardResponse.opt("canCollect") == false &&
                awardResponse.opt("needManualReceive") == false &&
                awardResponse.has("manureCount") && awardResponse.optInt("manureCount", -1) == 0) {
                Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_WIDGET_DAILY_AWARD)
                Log.orchard("回访奖励已无待领取余额")
            } else {
                Log.error(TAG, "回访奖励状态未确认 raw=$awardResponse")
                TaskExecutionReport.current()?.recordException()
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "receiveOrchardVisitAward err:", t)
        }
    }

    private fun resolveLimitedChallengeGameAppId(child: JSONObject): String {
        val taskDisplayConfig = child.optJSONObject("taskDisplayConfig")
        val targetUrl = taskDisplayConfig?.optString("targetUrl").orEmpty()
        if (targetUrl.isNotBlank()) {
            UrlUtil
                .getParamValue(targetUrl, "appId")
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }

            val nestedUrl =
                UrlUtil.getFullNestedUrl(targetUrl, "url")
                    ?: UrlUtil.getParamValue(targetUrl, "url")
            if (!nestedUrl.isNullOrBlank()) {
                UrlUtil
                    .extractParamFromUrl(nestedUrl, "appId")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
                UrlUtil
                    .getParamValue(nestedUrl, "appId")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
        }
        return listOf(
            child.optString("appId"),
            child.optString("contentId"),
            taskDisplayConfig?.optString("appId").orEmpty(),
            taskDisplayConfig?.optString("contentId").orEmpty(),
        ).firstOrNull { it.isNotBlank() }.orEmpty()
    }

    internal fun limitedTimeChallenge(dailyState: TaskFlowExecutionState) {
        try {
            TaskFlowEngine(
                OrchardLimitedChallengeFlowAdapter(dailyState),
                roundSleepMs = executeIntervalInt.toLong(),
            ).run()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "limitedTimeChallenge err:", t)
        }
    }

    private inner class OrchardLimitedChallengeFlowAdapter(
        private val dailyState: TaskFlowExecutionState,
    ) : TaskFlowAdapter {
        private val dailyTasks = OrchardDailyTaskFlowAdapter()

        override val moduleName: String = ORCHARD_TASK_BLACKLIST_MODULE
        override val flowName: String = "农场限时挑战"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun query(): JSONObject = JSONObject(
            AntOrchardRpcCall.orchardSyncIndex(
                wua = SecurityBodyHelper.getSecurityBodyData(4).toString(),
                source = ACTION_SOURCE,
            ),
        )

        override fun isQuerySuccess(response: JSONObject): Boolean = isOrchardRpcSuccessResponse(response)

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val challenge = response.optJSONObject("limitedTimeChallenge") ?: return emptyList()
            val currentRound = challenge.optInt("currentRound")
            if (currentRound <= 0) return emptyList()
            val rounds = challenge.getJSONArray("limitedTimeChallengeTasks")
            val roundTask = rounds.getJSONObject(currentRound - 1)
            if (roundTask.optString("taskStatus") == "FINISHED" && roundTask.optBoolean("ongoing")) {
                val taskId = roundTask.getString("taskId")
                require(taskId.isNotBlank()) { "限时挑战奖励缺少 taskId: $roundTask" }
                return listOf(
                    TaskFlowItem(
                        id = taskId,
                        title = "第${currentRound}轮限时挑战",
                        status = "FINISHED",
                        type = taskId,
                        sceneCode = "ORCHARD_LIMITED_TIME_CHALLENGE",
                        raw = roundTask,
                        progress = "round=$currentRound ${buildOrchardTaskProgress(roundTask)}",
                    ),
                )
            }
            if (roundTask.optString("taskStatus") != "TODO") return emptyList()
            val children = roundTask.getJSONArray("childTaskList")
            val items = mutableListOf<TaskFlowItem>()
            for (index in 0 until children.length()) {
                val child = children.getJSONObject(index)
                if (child.optString("taskStatus") != "TODO") continue
                val taskId = child.getString("taskId")
                require(taskId.isNotBlank()) { "限时挑战子任务缺少 taskId: $child" }
                val title = resolveOrchardTaskTitle(child)
                items.add(
                    TaskFlowItem(
                        id = taskId,
                        title = title,
                        status = "TODO",
                        type = taskId,
                        sceneCode = child.optString("sceneCode"),
                        actionType = child.optString("actionType"),
                        blacklistKeys = listOf(taskId, child.optString("groupId"), title).filter { it.isNotBlank() },
                        raw = child,
                        progress = "round=$currentRound ${buildOrchardTaskProgress(child)}",
                        current = child.optInt("taskProgress"),
                        limit = child.optInt("taskRequire"),
                    ),
                )
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase =
            if (item.status == "FINISHED") TaskFlowPhase.REWARD_READY else TaskFlowPhase.READY_TO_COMPLETE

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val response = JSONObject(AntOrchardRpcCall.receiveTaskAward(item.sceneCode, item.type))
            if (isOrchardRpcSuccessResponse(response)) {
                Log.orchard("${item.title}领取肥料: ${item.raw?.optInt("awardCount") ?: 0}")
                return TaskFlowActionResult.success()
            }
            return buildOrchardTaskFailureResult(
                response = response,
                taskId = item.id,
                title = item.title,
                action = "receive",
                rpc = "AntOrchardRpcCall.receiveTaskAward",
                item = item,
            )
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val task = requireNotNull(item.raw)
            when (item.actionType) {
                "SPREAD_MANURE" -> {
                    val mainBefore = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
                    val yebBefore = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT_YEB) ?: 0
                    orchardSpreadManure(dailyState)
                    val mainAfter = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
                    val yebAfter = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT_YEB) ?: 0
                    if (mainAfter > mainBefore || yebAfter > yebBefore) {
                        return TaskFlowActionResult.success()
                    }
                    return TaskFlowActionResult.defer(
                        deferredReason = DeferredReason.PREREQUISITE_PENDING,
                        message = "限时挑战施肥未增加，保留现有种植配置与资源约束",
                        rpc = "AntOrchard.orchardSpreadManure",
                        raw = task.toString(),
                        detail = orchardActionDetail(item, "spreadManure"),
                        refreshAfterAction = true,
                    )
                }

                "GAME_CENTER" -> {
                    val appId = resolveLimitedChallengeGameAppId(task)
                    if (appId.isBlank()) {
                        return TaskFlowActionResult.failure(
                            failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                            message = "限时挑战游戏任务缺少 appId",
                            rpc = "AntOrchardRpcCall.noticeGame",
                            raw = task.toString(),
                            detail = orchardActionDetail(item, "noticeGame"),
                        )
                    }
                    val response = JSONObject(AntOrchardRpcCall.noticeGame(appId))
                    if (isOrchardRpcSuccessResponse(response)) return TaskFlowActionResult.success()
                    return buildOrchardTaskFailureResult(
                        response = response,
                        taskId = item.id,
                        title = item.title,
                        action = "noticeGame",
                        rpc = "AntOrchardRpcCall.noticeGame",
                        item = item,
                    )
                }

                "VISIT" -> {
                    val targetUrl = task.optJSONObject("taskDisplayConfig")?.optString("targetUrl").orEmpty()
                    val pageUrl = UrlUtil.getFullNestedUrl(targetUrl, "url") ?: targetUrl
                    val spaceCode = UrlUtil.getParamValue(pageUrl, "spaceCodeFeeds")
                        ?: UrlUtil.getParamValue(targetUrl, "spaceCodeFeeds")
                    if (!spaceCode.isNullOrBlank()) return executeXLightTask(task, item)
                }
            }
            return dailyTasks.complete(item)
        }

        override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String = dailyTasks.actionKey(item, action)

        override fun logInfo(message: String) = Log.orchard(message)

        override fun logError(message: String) = Log.error(TAG, message)
    }

    internal fun runCampTakeover(dailyState: TaskFlowExecutionState) {
        val level = treeLevel?.takeIf { it.isNotBlank() && it != "0" } ?: return
        try {
            PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "orchard_${userId}::camp")
            TaskFlowEngine(CampTakeoverTaskFlowAdapter(level, dailyState), roundSleepMs = executeIntervalInt.toLong()).run()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "农场营地接管失败", t)
        }
    }

    private inner class CampTakeoverTaskFlowAdapter(
        private val level: String,
        private val dailyState: TaskFlowExecutionState,
    ) : TaskFlowAdapter {
        private val dailyTasks = OrchardDailyTaskFlowAdapter()
        override val moduleName = ORCHARD_TASK_BLACKLIST_MODULE
        override val flowName = "农场营地接管"
        override val continueCurrentRoundOnRetryableFailure = true
        override fun query(): JSONObject = JSONObject(AntOrchardRpcCall.querySubplotsActivity(level))
        override fun isQuerySuccess(response: JSONObject): Boolean = isOrchardRpcSuccessResponse(response)
        override fun isQueryComplete(response: JSONObject): Boolean = response.optJSONArray("subplotsActivityList") != null

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val activities = response.optJSONArray("subplotsActivityList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until activities.length()) {
                val activity = activities.optJSONObject(i) ?: continue
                if (activity.optString("activityType") != "CAMP_TAKEOVER") continue
                val extend = activity.optJSONObject("extend")
                    ?: activity.optString("extend").takeIf { it.isNotBlank() }?.let(::JSONObject)
                if (extend != null && extend.length() == 0) continue
                val current = extend?.optJSONObject("currentActivityInfo")
                val status = current?.optString("activityStatus").orEmpty()
                if (status != "TO_DO_TASK") {
                    items.add(TaskFlowItem(activity.optString("activityId"), "营地接管选择肥料", status,
                        type = "CAMP_TAKEOVER", raw = current, progress = status))
                    continue
                }
                val tasks = current?.optJSONArray("taskList")
                if (tasks == null) {
                    items.add(TaskFlowItem(activity.optString("activityId"), "营地接管任务", "UNKNOWN", type = "CAMP_TAKEOVER"))
                    continue
                }
                for (j in 0 until tasks.length()) {
                    val task = tasks.optJSONObject(j) ?: continue
                    val id = task.optString("taskId")
                    val required = task.optInt("taskRequire")
                    items.add(TaskFlowItem(
                        id = id, title = resolveOrchardTaskTitle(task), status = task.optString("taskStatus"),
                        type = id, sceneCode = task.optString("sceneCode"), actionType = task.optString("actionType"),
                        blacklistKeys = listOf(id, task.optString("groupId")).filter { it.isNotBlank() },
                        raw = task, progress = buildOrchardTaskProgress(task),
                        current = task.optInt("taskProgress").takeIf { required > 0 }, limit = required.takeIf { it > 0 },
                    ))
                }
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when {
            item.type == "CAMP_TAKEOVER" && item.status == "TO_CHOOSE_PRIZE" -> TaskFlowPhase.READY_TO_COMPLETE
            item.type == "CAMP_TAKEOVER" -> TaskFlowPhase.UNKNOWN
            item.status == "TODO" && item.actionType == "SPREAD_MANURE" -> TaskFlowPhase.READY_TO_COMPLETE
            else -> dailyTasks.mapPhase(item)
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean = item.type != "CAMP_TAKEOVER" && dailyTasks.shouldSkip(item)
        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean = dailyTasks.isUnresolvedWhenSkipped(item, autoBlacklist)
        override fun receive(item: TaskFlowItem): TaskFlowActionResult = dailyTasks.receive(item)

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            if (item.type == "CAMP_TAKEOVER") {
                val prizes = item.raw?.optJSONArray("recommendPrizeList")
                val prize = (0 until (prizes?.length() ?: 0)).mapNotNull { prizes?.optJSONObject(it) }
                    .firstOrNull { it.optString("prizeType") == "FEILIAO" && it.optString("sendOrderId").isNotBlank() }
                    ?: return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, "营地当前没有可选肥料奖励")
                val response = JSONObject(AntOrchardRpcCall.choosePrize(prize.getString("sendOrderId")))
                if (!isOrchardRpcSuccessResponse(response)) return buildOrchardTaskFailureResult(
                    response = response, taskId = item.id, title = item.title, action = "choosePrize",
                    rpc = "AntOrchardRpcCall.choosePrize", item = item,
                )
                Log.orchard("营地接管✨已提交肥料选奖，回查并继续任务")
                return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, "回查营地选奖", refreshAfterAction = true)
            }
            if (item.actionType == "SPREAD_MANURE") {
                val mainBefore = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
                val yebBefore = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT_YEB) ?: 0
                orchardSpreadManure(dailyState)
                if ((Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0) <= mainBefore &&
                    (Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT_YEB) ?: 0) <= yebBefore
                ) return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, "营地施肥条件未满足")
                return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
            }
            return dailyTasks.complete(item)
        }

        override fun logInfo(message: String) = Log.orchard(message)
        override fun logError(message: String) = Log.error(TAG, message)
    }

    internal fun querySubplotsActivity(taskRequire: Int, submittedBattles: MutableSet<String> = mutableSetOf()) {
        try {
            val level = treeLevel
            if (level.isNullOrEmpty() || level == "0") return

            val response = AntOrchardRpcCall.querySubplotsActivity(level)
            val jo = JSONObject(response)

            if (jo.getString("resultCode") == "100") {
                val subplotsActivityList = jo.getJSONArray("subplotsActivityList")
                for (i in 0 until subplotsActivityList.length()) {
                    val jo2 = subplotsActivityList.getJSONObject(i)
                    if (jo2.optString("activityType") == "BATTLE_V2") {
                        val activityId = jo2.optString("activityId")
                        val extend = JSONObject(jo2.optString("extend", "{}"))
                        val resultInfo = extend.optJSONObject("result") ?: continue
                        val reward = extend.optJSONObject("reward") ?: continue
                        if (activityId.isBlank() || !reward.optBoolean("hasReward") || reward.optBoolean("issued") ||
                            !submittedBattles.add(activityId)) continue
                        val confirmation = JSONObject(AntOrchardRpcCall.triggerSubplotsActivity(activityId, "BATTLE_V2", "CONFIRM_RESULT"))
                        if (!isOrchardRpcSuccessResponse(confirmation)) {
                            Log.error(TAG, "农场对战结果确认失败: $confirmation")
                            continue
                        }
                        val confirmedReward = JSONObject(confirmation.optString("extend", "{}")).optJSONObject("reward")
                        val settledAmount = confirmedReward?.optInt("settledAmount") ?: 0
                        val resultText = when (val battleResult = resultInfo.optString("result")) {
                            "WIN" -> "胜利"
                            "LOSE" -> "失败"
                            else -> battleResult
                        }
                        Log.orchard("农场对战🥊[$resultText]结果已确认" +
                            if (settledAmount > 0) "，领取肥料${settledAmount}g" else "")
                        val refreshed = JSONObject(AntOrchardRpcCall.querySubplotsActivity(level))
                        if (!isOrchardRpcSuccessResponse(refreshed)) {
                            Log.error(TAG, "农场对战奖励状态回查失败: $refreshed")
                            continue
                        }
                        val activities = refreshed.optJSONArray("subplotsActivityList")
                        for (index in 0 until (activities?.length() ?: 0)) {
                            val activity = activities?.optJSONObject(index) ?: continue
                            if (activity.optString("activityId") != activityId || activity.optString("activityType") != "BATTLE_V2") continue
                            val currentReward = JSONObject(activity.optString("extend", "{}")).optJSONObject("reward")
                            if (currentReward?.optBoolean("hasReward") == true && !currentReward.optBoolean("issued")) {
                                Log.orchard("农场对战奖励发放状态尚未更新，本轮不重复确认[$activityId]")
                            }
                        }
                        continue
                    }
                    if (jo2.getString("activityType") != "WISH") continue

                    val activityId = jo2.getString("activityId")
                    when (jo2.getString("status")) {
                        "NOT_STARTED" -> {
                            val extend = jo2.getString("extend")
                            val jo3 = JSONObject(extend)
                            val wishActivityOptionList = jo3.getJSONArray("wishActivityOptionList")
                            var optionKey: String? = null

                            for (j in 0 until wishActivityOptionList.length()) {
                                val jo4 = wishActivityOptionList.getJSONObject(j)
                                if (taskRequire == jo4.getInt("taskRequire")) {
                                    optionKey = jo4.getString("optionKey")
                                    break
                                }
                            }

                            if (optionKey != null) {
                                val jo5 = JSONObject(AntOrchardRpcCall.triggerSubplotsActivity(activityId, "WISH", optionKey))
                                if (jo5.getString("resultCode") == "100") {
                                    Log.orchard("农场许愿✨[每日施肥$taskRequire 次]")
                                } else {
                                    Log.orchard(jo5.getString("resultDesc"))
                                }
                            }
                        }

                        "FINISHED" -> {
                            val jo3 = JSONObject(AntOrchardRpcCall.receiveOrchardRights(activityId, "WISH"))
                            if (jo3.getString("resultCode") == "100") {
                                Log.orchard("许愿奖励✨[肥料${jo3.getInt("amount")}g]")
                                querySubplotsActivity(taskRequire, submittedBattles)
                                return
                            } else {
                                Log.orchard(jo3.getString("resultDesc"))
                            }
                        }
                    }
                }
            } else {
                Log.orchard(jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "querySubplotsActivity err:", t)
        }
    }

    internal fun orchardAssistFriend() {
        try {
            if (!Status.canAntOrchardAssistFriendToday()) {
                Log.orchard("今日已助力，跳过农场助力")
                return
            }

            val friendSet = assistFriendList.resolvedIds()
            if (friendSet.isEmpty()) {
                Log.orchard("未设置农场助力好友列表，跳过农场助力")
                return
            }
            for (uid in friendSet.shuffled()) {
                if (FriendGuard.shouldSkipFriend(uid, TAG, "农场助力")) {
                    continue
                }
                if (Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_ASSIST_RELATION_INVALID_PREFIX + uid)) {
                    Log.orchard("农场助力⏭️[${UserMap.getMaskName(uid)}]今日关系已判定无效，跳过")
                    continue
                }
                val name = UserMap.getMaskName(uid)
                try {
                    val shareId =
                        Base64.encodeToString(
                            ("$uid-${RandomUtil.getRandomInt(5)}ANTFARM_ORCHARD_SHARE_P2P").toByteArray(),
                            Base64.NO_WRAP,
                        )
                    val str = AntOrchardRpcCall.achieveBeShareP2P(shareId)
                    val jsonObject = JSONObject(str)

                    if (!ResChecker.checkRes(TAG, str)) {
                        val code = jsonObject.optString("code")
                        if (code == "600000027") {
                            Log.orchard("农场助力💪今日助力他人次数上限")
                            Status.antOrchardAssistFriendToday()
                            return
                        }
                        if (code == "600000031") {
                            Log.orchard("农场助力💪邀请过于频繁，停止今日助力以避免风控")
                            Status.antOrchardAssistFriendToday()
                            return
                        }
                        if (code == "600000010") {
                            Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_ASSIST_RELATION_INVALID_PREFIX + uid)
                            Log.orchard("农场助力⏭️[$name]人传人邀请关系不存在，已记录为今日跳过")
                            continue
                        }
                        TaskExecutionReport.current()?.recordException()
                        Log.error(TAG, "农场助力😔失败[$name]${jsonObject.optString("desc")}")
                        continue
                    }
                    Log.orchard("农场助力💪[助力:$name]")
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
                    TaskExecutionReport.current()?.recordException()
                    Log.error(TAG, "农场助力😔异常[$name]${t.message ?: t.javaClass.simpleName}")
                    Log.printStackTrace(TAG, "orchardAssistFriend err:", t)
                }
            }
            // 本轮没有明确达到上限或触发频繁限制，不写入当日完成；好友当天后续发来求助时仍可在下一轮处理。
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "orchardAssistFriend err:", t)
        }
    }

    object PlantModeType {
        const val MAIN = 0
        const val YEB = 1
        const val HYBRID = 2

        @JvmField
        val nickNames =
            arrayOf(
                "种果树(Main)",
                "种摇钱树(Yeb)",
                "混合模式(先摇钱树后果树)",
            )
    }
}
