package io.github.aoguai.sesameag.task.antForest

import io.github.aoguai.sesameag.util.RandomUtil

import io.github.aoguai.sesameag.task.antFarm.AntFarmRpcCall

import android.annotation.SuppressLint
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.data.Statistics
import io.github.aoguai.sesameag.entity.CollectEnergyEntity
import io.github.aoguai.sesameag.entity.MapperEntity
import io.github.aoguai.sesameag.entity.friend.FriendCapabilityState
import io.github.aoguai.sesameag.entity.KVMap
import io.github.aoguai.sesameag.entity.OtherEntityProvider.listEcoLifeOptions
import io.github.aoguai.sesameag.entity.OtherEntityProvider.listHealthcareOptions
import io.github.aoguai.sesameag.entity.VitalityStore
import io.github.aoguai.sesameag.entity.VitalityStore.Companion.getNameById
import io.github.aoguai.sesameag.hook.ActiveAccountSession
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.AccountSessionIdentity
import io.github.aoguai.sesameag.util.UserDataStore
import io.github.aoguai.sesameag.util.UserDataStoreManager
import io.github.aoguai.sesameag.util.WorkflowRootGuard
import io.github.aoguai.sesameag.storage.StoreAccess
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleState
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.hook.ExchangeOptionsRefreshBridge
import io.github.aoguai.sesameag.hook.HookReadyChecker
import io.github.aoguai.sesameag.util.GameTask
import io.github.aoguai.sesameag.util.MiniGameVendorReporter
import io.github.aoguai.sesameag.hook.RequestManager.requestString
import io.github.aoguai.sesameag.hook.Toast
import io.github.aoguai.sesameag.hook.rpc.intervallimit.FixedOrRangeIntervalLimit
import io.github.aoguai.sesameag.hook.rpc.intervallimit.IntervalLimit
import io.github.aoguai.sesameag.hook.rpc.intervallimit.MinIntervalLimit
import io.github.aoguai.sesameag.hook.rpc.intervallimit.RpcIntervalLimit.addIntervalLimit
import io.github.aoguai.sesameag.model.BaseModel
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.ConfigPortScope
import io.github.aoguai.sesameag.model.withPortScope
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionCountModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionGramModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectAndCountModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectModelField
import io.github.aoguai.sesameag.model.modelFieldExt.StringModelField
import io.github.aoguai.sesameag.model.modelFieldExt.TimePointModelField
import io.github.aoguai.sesameag.model.modelFieldExt.TimeTriggerModelField
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskCommon
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.TaskStatus
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.LeyuanGameTask
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowDecision
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.antFarm.FarmGame
import io.github.aoguai.sesameag.task.exchange.ExchangeCost
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectCatalog
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectNeed
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectTag
import io.github.aoguai.sesameag.task.exchange.ExchangeItem
import io.github.aoguai.sesameag.task.exchange.ExchangeLimit
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionRow
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsCache
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenishResult
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenisher
import io.github.aoguai.sesameag.task.exchange.ExchangeSafety
import io.github.aoguai.sesameag.task.antForest.ForestUtil.hasBombCard
import io.github.aoguai.sesameag.task.antForest.ForestUtil.hasShield
import io.github.aoguai.sesameag.task.youthPrivilege.YouthPrivilege
import io.github.aoguai.sesameag.util.Average
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.GlobalThreadPools
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.Notify.updateRunningLastExec
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.TimeCounter
import io.github.aoguai.sesameag.util.TimeFormatter
import io.github.aoguai.sesameag.util.TimeTriggerDecision
import io.github.aoguai.sesameag.util.TimeTriggerEvaluator
import io.github.aoguai.sesameag.util.TimeTriggerParseOptions
import io.github.aoguai.sesameag.util.TimeWindow
import io.github.aoguai.sesameag.util.TimeUtil
import io.github.aoguai.sesameag.util.friend.FriendCapabilityRecorder
import io.github.aoguai.sesameag.util.friend.FriendRepository
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import io.github.aoguai.sesameag.util.SerialTaskQueue
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.Objects
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Consumer
import java.util.function.Supplier
import kotlin.math.abs
import kotlin.math.min

/**
 * 蚂蚁森林V2
 */
class AntForest : ModelTask(), EnergyCollectCallback {
    private val taskCount = AtomicInteger(0)
    private val forestTaskBlacklistModule = "蚂蚁森林"
    internal val plantTaskQueue = SerialTaskQueue()
    internal val forestReadQueue = SerialTaskQueue()
    private val forestGameQueue = SerialTaskQueue()

    internal fun triggerPersistentReadTask(payloadJson: String, scheduleId: String, source: String): Boolean {
        val payload = JSONObject(payloadJson)
        var nextRunAt: Long? = null
        return executePersistentChild(
            scheduleId = scheduleId, ownerUserId = payload.optString("owner_user_id"),
            sessionEpoch = payload.optLong("session_epoch"), source = source, workflowQueue = forestReadQueue,
            afterExecution = { nextRunAt?.let { scheduleForestRead(it) } },
        ) {
            if (!isEnable() || forestRead?.value != true ||
                !io.github.aoguai.sesameag.util.TimeUtil.isSameDay(payload.optLong("day"), System.currentTimeMillis())) {
                return@executePersistentChild TaskExecutionOutcome.SKIPPED
            }
            val result = ForestRead.run()
            nextRunAt = result.deferredUntil.takeIf { result.deferredReason == DeferredReason.TIME_WINDOW }
            when {
                result.submissionStarted == false -> TaskExecutionOutcome.SKIPPED
                result.success -> TaskExecutionOutcome.SUCCESS
                nextRunAt != null -> TaskExecutionOutcome.DEFERRED
                else -> TaskExecutionOutcome.FAILED
            }
        }
    }

    internal fun triggerPersistentPlantTask(payloadJson: String, scheduleId: String, source: String): Boolean {
        val payload = JSONObject(payloadJson)
        var nextRunAt: Long? = null
        return executePersistentChild(
            scheduleId = scheduleId,
            ownerUserId = payload.optString("owner_user_id"),
            sessionEpoch = payload.optLong("session_epoch"),
            source = source,
            workflowQueue = plantTaskQueue,
            afterExecution = {
                nextRunAt?.let { triggerAt ->
                    val previous = requireNotNull(PersistentScheduleRegistry.get(scheduleId))
                    val next = UnifiedScheduler.schedulePersistentTrigger(
                        context = requireNotNull(ApplicationHook.appContext),
                        name = previous.name,
                        kind = previous.kind,
                        triggerAtMs = triggerAt,
                        dedupeKey = previous.dedupeKey,
                        payloadJson = payloadJson,
                        ownerUserId = previous.ownerUserId,
                        sessionEpoch = previous.sessionEpoch,
                    )
                    check(next.state == PersistentScheduleState.SCHEDULED) { "绿植续接注册失败：${next.lastError}" }
                }
            },
        ) {
            if (!isEnable() || receiveForestTaskAward?.value != true) return@executePersistentChild TaskExecutionOutcome.SKIPPED
            TaskCommon.update()
            if (TaskCommon.IS_ENERGY_TIME) {
                val spec = BaseModel.energyTime.getTriggerSpec()
                nextRunAt = TimeTriggerEvaluator.nextTriggerAt(
                    spec.copy(allowWindows = listOf(TimeWindow(0, 86_400)), blockWindows = spec.allowWindows),
                ) ?: TimeUtil.getToday().apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                Log.forest("只收能量时间内保留绿植续接步骤，延后执行")
                return@executePersistentChild TaskExecutionOutcome.DEFERRED
            }
            val result = runMemberPlantTasks(payload)
            when {
                result.completed -> {
                    val watering = waterMemberPlant()
                    when {
                        watering.failureType != null -> TaskExecutionOutcome.FAILED
                        watering.deferredUntil != null -> TaskExecutionOutcome.DEFERRED
                        watering.deferredReason != null -> TaskExecutionOutcome.SKIPPED
                        else -> TaskExecutionOutcome.SUCCESS
                    }
                }
                result.interrupted -> TaskExecutionOutcome.CANCELLED
                result.failureCount > 0 -> TaskExecutionOutcome.FAILED
                result.deferredUntil != null -> TaskExecutionOutcome.DEFERRED
                else -> TaskExecutionOutcome.FAILED
            }
        }
    }

    private var selfId: String? = null

    private val rebornScanLimitReached = AtomicBoolean(false)
    private var tryCountInt: Int? = null
    private var retryIntervalInt: Int? = null
    private var collectIntervalEntity: IntervalLimit? = null
    private var doubleCollectIntervalEntity: IntervalLimit? = null

    /**
     * 双击卡结束时间
     */
    @Volatile
    private var doubleEndTime: Long = 0

    /**
     * 隐身卡结束时间
     */
    @Volatile
    private var stealthEndTime: Long = 0

    /**
     * 保护罩结束时间
     */
    @Volatile
    private var shieldEndTime: Long = 0

    /**
     * 炸弹卡结束时间
     */
    @Volatile
    private var energyBombCardEndTime: Long = 0

    /**
     * 收好友N倍卡结束时间
     */
    @Volatile
    private var robMultiplierCardEndTime: Long = 0

    @Volatile
    private var robMultiplierCardFactor: Double = 0.0

    @Volatile
    private var robMultiplierCardPropType: String = ""

    @Volatile
    private var robMultiplierCardPropName: String = ""

    @Volatile
    private var robMultiplierCardPropId: String = ""

    @Volatile
    private var robMultiplierCardEffectTime: Long = 0L

    private val delayTimeMath = Average(5)
    private val collectEnergyQueue = SerialTaskQueue()
    private var lastCollectEnergyTime = 0L
    private val propQueue = SerialTaskQueue()

    // 并发控制信号量，限制同时处理的好友数量，避免过多并发导致性能问题
    private var concurrencyLimiter = Semaphore(FRIEND_PROCESS_CONCURRENCY)
    private var friendProcessConcurrencyInt: Int = FRIEND_PROCESS_CONCURRENCY

    private var collectEnergy: BooleanModelField? = null // 收集能量开关
    internal var pkEnergy: BooleanModelField? = null // PK能量开关
    internal var energyPvpChallenge: BooleanModelField? = null // 1V1能量挑战赛开关
    private var energyPvpSwitchDefender: BooleanModelField? = null
    private var energyPvpSwitchDefenderTime: TimePointModelField? = null
    internal var energyPvpQuiz: BooleanModelField? = null
    internal var energyRain: BooleanModelField? = null // 能量雨开关
    private var tryCount: IntegerModelField? = null // 尝试收取次数
    private var retryInterval: IntegerModelField? = null // 重试间隔（毫秒）
    private var dontCollectList: FriendSelectionModelField? = null // 不收取能量的用户列表
    internal var collectWateringBubble: BooleanModelField? = null // 收取浇水金球开关
    private var batchRobEnergy: BooleanModelField? = null // 批量收取能量开关
    private var takeLookEnergy: BooleanModelField? = null // 找能量开关
    private var collectSelfEnergyType: ChoiceModelField? = null // 收自己能量方式
    private var collectSelfEnergyThreshold: IntegerModelField? = null // 收自己能量阈值
    private var robMultiplierCollectLimit: IntegerModelField? = null // 领取N倍卡能量阈值
    private var collectBombEnergyLimit: IntegerModelField? = null // 炸弹能量收取阈值
    private var balanceNetworkDelay: BooleanModelField? = null // 平衡网络延迟开关
    var whackMoleMode: ChoiceModelField? = null // 6秒拼手速开关
    var whackMoleTime: TimePointModelField? = null // 6秒拼手速执行时间

    val whackMoleModeNames = arrayOf("关闭", "开启")
    internal var collectProp: BooleanModelField? = null // 收集道具开关
    private var queryInterval: StringModelField? = null // 查询间隔时间
    private var collectInterval: StringModelField? = null // 收取间隔时间
    private var doubleCollectInterval: StringModelField? = null // 双击间隔时间
    private var friendProcessConcurrency: IntegerModelField? = null // 好友处理并发数
    private var doubleCard: ChoiceModelField? = null // 双击卡类型选择
    private var doubleCardTime: TimeTriggerModelField? = null // 双击卡使用时间列表
    var doubleCountLimit: IntegerModelField? = null // 双击卡使用次数限制
    private var doubleCardConstant: BooleanModelField? = null // 双击卡永动机开关

    private var stealthCard: ChoiceModelField? = null // 隐身卡
    private var stealthCardConstant: BooleanModelField? = null // 隐身卡永动机开关
    private var shieldCard: ChoiceModelField? = null // 保护罩
    private var shieldCardConstant: BooleanModelField? = null // 保护罩永动机开关
    private var shieldRenewThresholdHours: IntegerModelField? = null // 保护罩续用阈值（小时）
    private var helpFriendCollectType: ChoiceModelField? = null
    private var helpFriendCollectList: FriendSelectionModelField? = null
    private var helpFriendCollectListLimit: IntegerModelField? = null

    // 显示背包内容
    private var showBagList: BooleanModelField? = null

    private var vitalityExchangeList: SelectAndCountModelField? = null
    private var vitalityExchangeStockLimits: SelectAndCountModelField? = null
    private var continuousCarbonOffset: BooleanModelField? = null
    private var wateringEnabled: BooleanModelField? = null
    private var waterFriendEnergyFirst: BooleanModelField? = null
    @Volatile
    private var wateringExecutedThisRound: Boolean = false
    private var returnWater33: IntegerModelField? = null
    private var returnWater18: IntegerModelField? = null
    private var returnWater10: IntegerModelField? = null
    internal var receiveForestTaskAward: BooleanModelField? = null
    private var waterFriendList: FriendSelectionCountModelField? = null
    private var waterFriendCount: IntegerModelField? = null
    private var waterFriendGramList: FriendSelectionGramModelField? = null
    private var notifyFriend: BooleanModelField? = null
    internal var vitalityExchange: BooleanModelField? = null
    private var collectGiftBox: BooleanModelField? = null
    internal var medicalHealth: BooleanModelField? = null //医疗健康开关
    internal var forestMarket: BooleanModelField? = null
    private var whoYouWantToGiveTo: FriendSelectionModelField? = null
    private var bubbleBoostCard: ChoiceModelField? = null //加速卡
    internal var ecoLife: BooleanModelField? = null
    internal var ecoLifeTime: TimePointModelField? = null // 绿色行动执行时间
    internal var giveProp: BooleanModelField? = null

    private var robMultiplierCard: ChoiceModelField? = null // 收好友N倍卡
    private var robMultiplierCardGoal: ChoiceModelField? = null
    private var robMultiplierCardDowngrade: ChoiceModelField? = null
    private var robMultiplierCardTime: TimeTriggerModelField? = null // 收好友N倍卡时间
    private var robMultiplierCardReplaceRemainDays: IntegerModelField? = null // 提前用卡剩余天数
    private var robMultiplierCardForceReplaceExpireDays: IntegerModelField? = null // 临期优先天数

    internal var greenRent: BooleanModelField? = null

    internal var energyRainChance: BooleanModelField? = null
    internal var energyRainTime: TimePointModelField? = null // 能量雨执行时间

    /**
     * 能量炸弹卡
     */
    private var energyBombCardType: ChoiceModelField? = null

    /**
     * 用户名缓存：userId -> userName 的映射
     */
    private val userNameCache: ConcurrentHashMap<String, String> = ConcurrentHashMap()

    /**
     * 已处理用户缓存：记录本轮已处理过的用户ID，避免重复处理
     */
    private val processedUsersCache: ConcurrentHashMap.KeySetView<String, Boolean> = ConcurrentHashMap.newKeySet()

    /**
     * 空森林缓存，用于记录在本轮任务中已经确认没有能量的好友。
     * 在每轮蚂蚁森林任务开始时清空（见run方法finally块）。
     * “一轮任务”通常指由"执行间隔"触发的一次完整的好友遍历。
     */
    private val emptyForestCache: ConcurrentHashMap<String, Long> = ConcurrentHashMap<String, Long>()

    /**
     * 跳过用户缓存，用于记录有保护罩或其他需要跳过的用户
     * Key: 用户ID，Value: 跳过原因（如"baohuzhao"表示有保护罩）
     */
    private val skipUsersCache: ConcurrentHashMap<String, String> = ConcurrentHashMap<String, String>()

    /**
     * 好友主页缓存：记录本轮已查询到的好友主页，减少 takeLook / 排行榜 / 蹲点之间的重复请求
     */
    private val friendHomeCache: ConcurrentHashMap<String, JSONObject> = ConcurrentHashMap<String, JSONObject>()

    // 礼盒按所属用户和实例记录本轮尝试，避免旧主页重复提交，也允许同一用户出现新礼盒。
    private val attemptedGiftBoxes: ConcurrentHashMap.KeySetView<String, Boolean> = ConcurrentHashMap.newKeySet()
    private val handledProtectUsers: ConcurrentHashMap.KeySetView<String, Boolean> = ConcurrentHashMap.newKeySet()
    private val stoppedFriendActions = ConcurrentHashMap.newKeySet<String>()

    internal var forestChouChouLe: BooleanModelField? = null //森林抽抽乐
    internal var forestCharityWater: BooleanModelField? = null
    internal var forestDailyDress: BooleanModelField? = null
    internal var forestRead: BooleanModelField? = null

    /**
     * 加速器定时
     */
    private var bubbleBoostTime: TimeTriggerModelField? = null

    private val forestTaskTryCount: ConcurrentHashMap<String, AtomicInteger> = ConcurrentHashMap<String, AtomicInteger>()

    private var jsonCollectMap: Set<String> = emptySet()

    var emojiList: ArrayList<String> = ArrayList(
        listOf(
            "🍅", "🍓", "🥓", "🍂", "🍚", "🌰", "🟢", "🌴",
            "🥗", "🧀", "🥩", "🍍", "🌶️", "🍲", "🍆", "🥕",
            "✨", "🍑", "🍘", "🍀", "🥞", "🍈", "🥝", "🧅",
            "🌵", "🌾", "🥜", "🍇", "🌭", "🥑", "🥐", "🥖",
            "🍊", "🌽", "🍉", "🍖", "🍄", "🥚", "🥙", "🥦",
            "🍌", "🍱", "🍏", "🍎", "🌲", "🌿", "🍁", "🍒",
            "🥔", "🌯", "🌱", "🍐", "🍞", "🍳", "🍙", "🍋",
            "🍗", "🌮", "🍃", "🥘", "🥒", "🧄", "🍠", "🥥"
        )
    )
    private val random = Random()

    @Volatile private var propBagCache: Pair<Long, JSONObject>? = null
    private val propQueryQueue = SerialTaskQueue()
    private var lastUsePropCheckTime: Long = 0
    private var roundPropCheckState: PropCheckRoundState? = null
    private var robMultiplierCheckedThisRound = false
    private val forestGameCenterRecentAppRecords = java.util.concurrent.atomic.AtomicReference<Map<String, Long>>(emptyMap())

    private data class PropCheckRoundState(
        val latestHome: JSONObject?,
        val friendCollectChecked: Boolean,
    )

    private data class RobMultiplierCardState(
        val propName: String,
        val propType: String,
        val factor: Double,
        val endTime: Long
    )

    private data class RobMultiplierCandidate(
        val prop: JSONObject,
        val propName: String,
        val propType: String,
        val factor: Double,
        val durationMs: Long,
        val expireTime: Long
    )

    // {{ 新增接口定义：收自己能量的方式 }}
    interface CollectSelfType {
        companion object {
            const val ALL = 0
            const val OVER_THRESHOLD = 1
            const val BELOW_THRESHOLD = 2
            val nickNames = arrayOf("所有", "大于阈值", "小于阈值")
        }
    }

    override fun getName(): String {
        return "蚂蚁森林"
    }

    override fun getGroup(): ModelGroup {
        return ModelGroup.FOREST
    }

    override fun getIcon(): String {
        return "AntForest.png"
    }

    interface ApplyPropType {
        companion object {
            const val CLOSE: Int = 0
            const val ALL: Int = 1
            const val ONLY_LIMIT_TIME: Int = 2
            val nickNames: Array<String?> = arrayOf<String?>("关闭", "所有道具", "限时道具")
        }
    }

    interface HelpFriendCollectType {
        companion object {
            const val NONE: Int = 0
            const val HELP: Int = 1
            const val EXCLUDE: Int = 2
            val nickNames: Array<String?> = arrayOf("关闭", "选中复活", "选中不复活")
        }
    }

    internal fun isCollectEnergyEnabled(): Boolean {
        return collectEnergy?.value == true
    }

    internal fun isTakeLookEnergyEnabled(): Boolean {
        return isCollectEnergyEnabled() && takeLookEnergy?.value == true
    }

    internal fun isForestWateringEnabled(): Boolean {
        return wateringEnabled?.value == true
    }

    internal fun tryStartWaterFriendsForStage(beforeCollect: Boolean): Boolean {
        if (!isForestWateringEnabled() ||
            (waterFriendEnergyFirst?.value == true) != beforeCollect ||
            wateringExecutedThisRound
        ) {
            return false
        }
        // 开始执行即占用本轮，避免部分浇水后再次进入流程。
        wateringExecutedThisRound = true
        return true
    }

    internal fun hasFriendRankingWorkEnabled(): Boolean {
        return isCollectEnergyEnabled() ||
            (helpFriendCollectType?.value ?: HelpFriendCollectType.NONE) != HelpFriendCollectType.NONE
    }

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(
            BooleanModelField(
                "collectEnergy",
                "收集能量 | 开启",
                false
            ).withDesc("自动收取自己和好友的绿色能量球。PK 榜森友需另外开启，浇水和道具使用也分别设置。").also { collectEnergy = it })
        modelFields.addField(
            BooleanModelField(
                "batchRobEnergy",
                "收集能量 | 一键收取",
                false
            ).withDesc("好友或 PK 森友有多个成熟能量球时，优先一次收取。关闭后仍会按收能量设置逐个收取。").also { batchRobEnergy = it })
        modelFields.addField(
            BooleanModelField(
                "takeLookEnergy",
                "收集能量 | 是否启用找能量",
                false
            ).withDesc("收能量时额外使用“找能量”查找可收的好友。关闭后仍会查看好友榜和已开启的 PK 榜。").also { takeLookEnergy = it })
        modelFields.addField(
            BooleanModelField(
                "pkEnergy",
                "能量PK榜 | 开启",
                false
            ).withDesc("需开启“收集能量”。赛季期间还会访问 PK 榜上的森友，收取可见能量。").also { pkEnergy = it })
        modelFields.addField(
            BooleanModelField(
                "energyPvpChallenge",
                "能量挑战赛 | 开启",
                false
            ).withDesc("查看 1 对 1 挑战赛，领取已结算的能量和勋章。换对手和每日竞猜需分别开启。").also { energyPvpChallenge = it })
        modelFields.addField(
            BooleanModelField("energyPvpSwitchDefender", "能量挑战赛 | 落后时使用换对手卡", false)
                .withDesc("比赛还在进行且你落后时，消耗一张换对手卡。需开启挑战赛，每场最多尝试一次。")
                .also { energyPvpSwitchDefender = it })
        modelFields.addField(
            TimePointModelField("energyPvpSwitchDefenderTime", "能量挑战赛 | 换对手卡最早使用时间", "2200").withDesc("每天到这个时间后才允许使用换对手卡。例如 2200 表示晚上 10 点，领先或平局时不用卡。")
                .also { energyPvpSwitchDefenderTime = it })
        modelFields.addField(
            BooleanModelField("energyPvpQuiz", "能量挑战赛 | 每日竞猜", false)
                .withDesc("自动答题，并按题目要求花费森林能量浇公益林。此项独立于挑战赛领奖和好友浇水开关。")
                .also { energyPvpQuiz = it })
        modelFields.addField(
            ChoiceModelField(
                "whackMoleMode",
                "6秒拼手速 | 开启",
                0, // 默认值为 0 (关闭)
                whackMoleModeNames
            ).asSwitch().withDesc("使用可用的游戏机会参加一次“6 秒拼手速”。想自己玩时请关闭。").also { whackMoleMode = it }
        )
        modelFields.addField(
            TimePointModelField(
                "whackMoleTime",
                "6秒拼手速 | 执行时间",
                "-1",
                allowDisable = true
            ).withDesc("当天到这个时间才尝试玩拼手速。填 -1 只取消时间限制，要停玩请关闭上方开关。").also { whackMoleTime = it }
        )
        modelFields.addField(
            BooleanModelField(
                "energyRain",
                "能量雨 | 开启",
                false
            ).withDesc("使用当天的能量雨机会收集能量。正常运行时还会尝试做任务获取机会；只收能量时段不做游戏补机会。").also { energyRain = it })
        modelFields.addField(
            TimePointModelField(
                "energyRainTime",
                "能量雨 | 执行时间",
                "-1",
                allowDisable = true
            ).withDesc("当天到这个时间才开始玩能量雨。填 -1 取消时间限制，不会关闭能量雨。").also { energyRainTime = it })
        modelFields.addField(
            ChoiceModelField(
                "CollectSelfEnergyType",
                "收集能量 | 自家能量策略",
                CollectSelfType.ALL,
                CollectSelfType.nickNames
            ).withDesc("只筛选自己森林里的绿色能量球，可全部收取，或按每颗球的克数选择。").also { collectSelfEnergyType = it }
        )
        modelFields.addField(
            IntegerModelField(
                "CollectSelfEnergyThreshold",
                "收集能量 | 自家能量阈值(g)",
                0,
                0,
                10000
            ).withDesc("例如填 10，选择“大于阈值”时收取 10 克及以上的球，选择“小于阈值”时只收不足 10 克的球。").also { collectSelfEnergyThreshold = it }
        )
        modelFields.addField(
            IntegerModelField(
                "robExpandCardLimt",
                "收好友N倍卡 | 额外能量领取阈值(g)",
                1,
                1,
                100000
            ).withDesc("N 倍卡产生的额外能量累计到多少克再领。数值越大，等待领取的时间可能越长。").also { robMultiplierCollectLimit = it }
        )

        modelFields.addField(
            IntegerModelField(
                "CollectBombEnergyLimit",
                "能量炸弹卡 | 收取阈值(g)",
                0,
                0,
                100000
            ).withDesc("填 0 时遇到炸弹卡不强行收取。填正数后，只要有一颗可收的球达到该克数，就会尝试收取，可能触发炸弹。").also { collectBombEnergyLimit = it }
        )
        modelFields.addField(
            FriendSelectionModelField(
                "dontCollectList",
                "收集能量 | 不收好友列表"
            ).withDesc("不收取这些好友的能量。是否为好友浇水、赠送道具由各自的设置决定。").also {
                dontCollectList = it
            })
        modelFields.addField(
            FriendSelectionModelField(
                "giveEnergyRainList",
                "能量雨 | 赠送好友"
            ).withDesc("只把可赠送的能量雨机会送给选中的好友。留空不赠送。").also {
                giveEnergyRainList = it
            })
        modelFields.addField(
            BooleanModelField(
                "energyRainChance",
                "能量雨 | 使用机会道具",
                false
            ).withDesc("使用背包中的机会道具增加当天的能量雨次数。增加的机会当天有效，不能留到明天。").also { energyRainChance = it })
        modelFields.addField(
            BooleanModelField(
                "collectWateringBubble",
                "浇水金球 | 收取",
                false
            ).withDesc("收取浇水金球、复活金球和保护回赠能量。无需开启给好友浇水。").also { collectWateringBubble = it })
        modelFields.addField(
            ChoiceModelField(
                "doubleCard",
                "双击卡 | 消耗类型",
                ApplyPropType.CLOSE,
                ApplyPropType.nickNames
            ).withDesc("选择是否自动使用双击卡。“所有道具”也会用普通卡；“限时道具”会跳过距到期超过两天的限时卡。").also { doubleCard = it })
        modelFields.addField(
            IntegerModelField(
                "doubleCountLimit",
                "双击卡 | 使用次数",
                6
            ).withDesc("每天最多自动用几张双击卡。填 0 不用卡。").also { doubleCountLimit = it })
        modelFields.addField(
            TimeTriggerModelField(
                "doubleCardTime",
                "双击卡 | 使用时间/范围",
                "-1",
                TimeTriggerParseOptions(
                    allowCheckpoints = true,
                    allowWindows = true,
                    allowBlockedWindows = false,
                    tag = TAG
                )
            ).withDesc("设置普通双击卡的使用时间，例如 0700 或 0700-0800。填 -1 停用普通卡，限时卡仍可能使用。").also {
                doubleCardTime = it
            })
        modelFields.addField(
            BooleanModelField(
                "DoubleCardConstant", "双击卡 | 自动兑换限时卡", false
            ).withDesc("缺双击卡时可花活力值补货。还需开启活力值兑换并勾选对应双击卡。").also {
                doubleCardConstant = it
            })
        modelFields.addField(
            ChoiceModelField(
                "bubbleBoostCard",
                "时光加速器 | 消耗类型",
                ApplyPropType.CLOSE,
                ApplyPropType.nickNames
            ).withDesc("选择使用全部或仅限时的加速器。用卡后会立即尝试收取提前成熟的自家能量。").also { bubbleBoostCard = it })
        modelFields.addField(
            TimeTriggerModelField(
                "bubbleBoostTime",
                "时光加速器 | 使用时间/禁用时段",
                "-1",
                TimeTriggerParseOptions(
                    allowCheckpoints = true,
                    allowWindows = false,
                    allowBlockedWindows = true,
                    tag = TAG
                )
            ).withDesc("填写用卡时间，例如 0700；用 !0700-0800 排除早上 7 点到 8 点。未到时间时会安排稍后执行。").also {
                bubbleBoostTime = it
            })
        modelFields.addField(
            ChoiceModelField(
                "shieldCard",
                "能量保护罩 | 消耗类型",
                ApplyPropType.CLOSE,
                ApplyPropType.nickNames
            ).withDesc("选择自动使用全部或仅限时的保护罩。保护罩和炸弹卡不能同时自动使用，请只开启一种。").also { shieldCard = it })
        modelFields.addField(
            BooleanModelField(
                "shieldCardConstant",
                "能量保护罩 | 自动兑换限时卡",
                false
            ).withDesc("缺保护罩且到了续用时间时，可花活力值补货。还需开启活力值兑换并勾选对应保护罩。").also {
                shieldCardConstant = it
            })
        modelFields.addField(
            IntegerModelField(
                "shieldRenewThresholdHours",
                "能量保护罩 | 续用阈值(小时)",
                DEFAULT_SHIELD_RENEW_THRESHOLD_HOURS,
                1,
                168
            ).withDesc("保护罩剩余不足 7 天且低于所填小时数时续用。若库存会在续用前过期，可能提前使用临期卡。").also {
                shieldRenewThresholdHours = it
            })

        modelFields.addField(
            ChoiceModelField(
                "energyBombCardType", "能量炸弹卡 | 消耗类型", ApplyPropType.CLOSE,
                ApplyPropType.nickNames, "若开启了保护罩，则不会使用炸弹卡"
            ).withDesc("可使用全部或仅限时的炸弹卡。若同时开启保护罩，两种卡都不会自动使用。").also { energyBombCardType = it })
        modelFields.addField(
            ChoiceModelField(
                "robExpandCard",
                "收好友N倍卡 | 消耗类型",
                ApplyPropType.CLOSE,
                ApplyPropType.nickNames
            ).withDesc("选择是否使用收好友 N 倍卡。“限时道具”只用限时卡，不会使用或补兑普通卡。").also { robMultiplierCard = it })
        modelFields.addField(
            ChoiceModelField(
                "robExpandCardGoal",
                "收好友N倍卡 | 使用目标",
                0,
                arrayOf("倍率优先", "时长优先")
            ).withDesc("倍率优先时，同倍率选更长时间；时长优先时，同时长选更高倍率。效果相同时先减少过期损失，再尽量少用卡。仍受时间和降倍设置限制。").withPortScope(ConfigPortScope.GENERIC).also { robMultiplierCardGoal = it }
        )
        modelFields.addField(
            ChoiceModelField(
                "robExpandCardDowngrade",
                "收好友N倍卡 | 降倍限制",
                0,
                arrayOf("不允许降倍", "允许本轮中途降倍", "允许跨日低倍率")
            ).withDesc(
                "不允许降倍：每次用卡都不能降低当前倍率。\n\n允许本轮中途降倍：库存和今日次数足以恢复时，才允许暂时降倍。若后续用卡失败，倍率可能暂时低于原值。\n\n允许跨日低倍率：本轮结束时可以低于原倍率，之后再按库存选卡。"
            ).withPortScope(ConfigPortScope.GENERIC).also { robMultiplierCardDowngrade = it }
        )
        // 收好友N倍卡时间
        modelFields.addField(
            TimeTriggerModelField(
                "robExpandCardTime",
                "收好友N倍卡 | 使用时间/范围",
                "-1",
                TimeTriggerParseOptions(
                    allowCheckpoints = true,
                    allowWindows = true,
                    allowBlockedWindows = false,
                    tag = TAG
                )
            ).withDesc("设置普通 N 倍卡的使用时间，例如 0700 或 0700-0800。同一时间点可能连用多张，时段结束后停止。填 -1 停用普通卡。").also {
                robMultiplierCardTime = it
            }
        )
        modelFields.addField(
            IntegerModelField(
                "robExpandCardReplaceRemainDays",
                "收好友N倍卡 | 提前用卡剩余天数",
                0,
                0,
                365
            ).withDesc("当前效果剩余不超过这些天时，才提前用下一张普通卡。填 0 等效果结束。临期卡和本轮降倍后恢复倍率不受此限制，仍要符合时间及降倍设置。").also {
                robMultiplierCardReplaceRemainDays = it
            }
        )
        modelFields.addField(
            IntegerModelField(
                "robExpandCardForceReplaceExpireDays",
                "收好友N倍卡 | 临期优先天数",
                0,
                0,
                365
            ).withDesc("看的是背包里卡片的到期日，不是使用后的有效期。同款仅剩一张且到期日明确时，剩余天数不超过此值可提前选用，仍遵守使用目标和降倍限制。填 0 关闭。").also {
                robMultiplierCardForceReplaceExpireDays = it
            }
        )
        modelFields.addField(
            ChoiceModelField(
                "stealthCard",
                "隐身卡 | 消耗类型",
                ApplyPropType.CLOSE,
                ApplyPropType.nickNames
            ).withDesc("隐身效果结束后自动使用隐身卡。可用全部库存，也可只用限时卡。").also { stealthCard = it })
        modelFields.addField(
            BooleanModelField(
                "stealthCardConstant",
                "隐身卡 | 自动兑换限时卡",
                false
            ).withDesc("缺隐身卡时可花活力值补货。还需开启活力值兑换并勾选对应隐身卡。").also {
                stealthCardConstant = it
            })
        modelFields.addField(
            BooleanModelField(
                "wateringEnabled",
                "浇水 | 开启",
                false
            ).withDesc("允许给好友浇水、做随机浇水任务和回浇，都会消耗森林能量。关闭后仍可收金球、保护回赠和任务奖励。").also {
                wateringEnabled = it
            })
        modelFields.addField(
            BooleanModelField(
                "waterFriendEnergyFirst",
                "浇水 | 每轮收能量前先执行",
                false
            ).withDesc("正常运行时，先把能量用于好友浇水，再收取能量。只收能量时段不受影响。").also {
                waterFriendEnergyFirst = it
            })
        modelFields.addField(
            IntegerModelField(
                "returnWater10",
                "回浇 | 10g触发阈值(0关闭)",
                0
            ).withDesc("本次从好友处收取的能量达到所填克数时，回浇 10 克。填 0 关闭此档，同时满足多档时只浇最高档。").also { returnWater10 = it })
        modelFields.addField(
            IntegerModelField(
                "returnWater18",
                "回浇 | 18g触发阈值(0关闭)",
                0
            ).withDesc("本次从好友处收取的能量达到所填克数时，回浇 18 克。填 0 关闭此档，同时满足 33 克档时优先浇 33 克。").also { returnWater18 = it })
        modelFields.addField(
            IntegerModelField(
                "returnWater33",
                "回浇 | 33g触发阈值(0关闭)",
                0
            ).withDesc("本次从好友处收取的能量达到所填克数时，优先回浇 33 克。填 0 关闭此档。").also { returnWater33 = it })
        modelFields.addField(
            FriendSelectionCountModelField(
                "waterFriendList",
                "浇水 | 好友与次数"
            ).withDesc("选择要浇水的好友，并给每人填写每天浇几次。这里填的是次数，不是克数。").also { waterFriendList = it })
        modelFields.addField(
            IntegerModelField(
                "waterFriendCount",
                "浇水 | 单次克数(10/18/33/66)",
                66
            ).withDesc("未给好友单独设定克数时，每次浇这么多。请在 10、18、33、66 克中选择。").also { waterFriendCount = it })
        modelFields.addField(
            FriendSelectionGramModelField(
                "waterFriendGramList",
                "浇水 | 好友与克数"
            ).withDesc("为浇水名单中的好友单独设定每次浇多少克。未设置或填 0 时用上方的统一克数。").also { waterFriendGramList = it })
        modelFields.addField(
            BooleanModelField(
                "notifyFriend",
                "浇水 | 通知好友",
                false
            ).withDesc("给好友浇水或回浇时一并通知对方。关闭后仍会按设置浇水。").also { notifyFriend = it })
        modelFields.addField(
            BooleanModelField(
                "giveProp",
                "森林道具 | 赠送",
                false
            ).withDesc("将背包里可赠送的道具送给指定好友，可能连续送出多件。想保留道具时请关闭。").also { giveProp = it })
        modelFields.addField(
            FriendSelectionModelField(
                "whoYouWantToGiveTo",
                "森林道具 | 赠送好友"
            ).withDesc("仅向所选好友赠送森林道具。需开启“赠送”，留空不送。").also { whoYouWantToGiveTo = it })
        modelFields.addField(
            BooleanModelField(
                "collectProp",
                "森林道具 | 领取",
                false
            ).withDesc("领取森林活动或背包中的待领道具。是否用卡、送给好友由其他选项决定。").also { collectProp = it })
        modelFields.addField(
            ChoiceModelField(
                "helpFriendCollectType",
                "复活能量 | 方式",
                HelpFriendCollectType.NONE,
                HelpFriendCollectType.nickNames
            ).withDesc("选择不帮忙、只帮名单内好友，或帮名单外的好友复活过期能量。").also { helpFriendCollectType = it })
        modelFields.addField(
            FriendSelectionModelField(
                "helpFriendCollectList",
                "复活能量 | 好友列表"
            ).withDesc("按复活方式选择要帮助或跳过的好友。选择“选中不复活”时，留空将不排除任何好友。").also {
                helpFriendCollectList = it
            })
        modelFields.addField(
            IntegerModelField(
                "helpFriendCollectListLimit",
                "复活能量 | 好友能量下限(g)",
                0,
                0,
                100000
            ).withDesc("好友可复活的能量达到多少克才帮忙。填 0 不设最低克数，仍按复活方式和名单筛选。").also { helpFriendCollectListLimit = it }
        )
        modelFields.addField(BooleanModelField("vitalityExchange", "活力值 | 开启兑换", false).withDesc(
            "花森林活力值兑换列表中的道具或皮肤。开启自动补货后，也可能在用卡时兑换。"
        ).also { vitalityExchange = it })
        modelFields.addField(
            SelectAndCountModelField(
                "vitalityExchangeList", "活力值 | 兑换列表", LinkedHashMap<String?, Int?>(),
                this::refreshVitalityExchangeOptionsForSettings,
                "记得填兑换次数"
            ).withDesc("勾选愿意花活力值兑换的商品，并填写每项每天最多兑换几次。").also { vitalityExchangeList = it })
        modelFields.addField(
            SelectAndCountModelField(
                "vitalityExchangeStockLimits", "活力值 | 道具库存额度", LinkedHashMap<String?, Int?>(),
                this::refreshVitalityExchangeOptionsForSettings,
                "填写道具库存数量"
            ).withDesc("为各道具设置最多保留多少库存。达到数量就停止兑换；填 0 不兑换，留空或填 -1 不限库存，仍受每日次数限制。").also {
                vitalityExchangeStockLimits = it
            })
        modelFields.addField(BooleanModelField("continuousCarbonOffset", "连续减碳 | 自动参与证书", false).withDesc(
            "按项目要求花费森林能量参加连续减碳证书活动。想保留能量时请关闭。"
        ).also { continuousCarbonOffset = it })
        modelFields.addField(BooleanModelField("receiveForestTaskAward", "森林任务 | 开启", false).withDesc(
            "完成森林每日任务并领取奖励。涉及好友浇水的操作仍需开启浇水。"
        ).also { receiveForestTaskAward = it })

        modelFields.addField(BooleanModelField("forestChouChouLe", "森林寻宝 | 开启", false).withDesc(
            "参加森林寻宝，做活动任务并领取抽奖机会和奖励。公益林浇水需另行开启。"
        ).also { forestChouChouLe = it })
        modelFields.addField(BooleanModelField("forestCharityWater", "森林寻宝 | 公益林浇水15g", false)
            .withDesc("需同时开启森林寻宝和浇水。做寻宝浇水任务时，每次消耗 15 克森林能量。").also { forestCharityWater = it })
        modelFields.addField(BooleanModelField("forestDailyDress", "每日随机更换森林装扮", false).withDesc("每天随机更换森林装扮。想保留现在的搭配时请关闭。")
            .also { forestDailyDress = it })
        modelFields.addField(BooleanModelField("forestRead", "无纸阅读", false).withDesc("自动阅读免费书籍并记录章节进度，能量由活动每天 22 点结算。")
            .also { forestRead = it })

        modelFields.addField(BooleanModelField("collectGiftBox", "种树礼盒 | 领取", false).withDesc(
            "领取自己和好友种树后出现的礼盒奖励。"
        ).also { collectGiftBox = it })

        modelFields.addField(BooleanModelField("medicalHealth", "健康医疗 | 开启", false).withDesc(
            "按下方勾选的医疗健康项目领取森林能量。"
        ).also { medicalHealth = it })
        modelFields.addField(
            SelectModelField(
                "medicalHealthOption", "健康医疗 | 项目", LinkedHashSet<String?>(), listHealthcareOptions(),
                "选择绿色医疗、电子小票等能量来源。绿色医疗需先手动完成一次医疗打卡。"
            ).also { medicalHealthOption = it })

        modelFields.addField(BooleanModelField("forestMarket", "森林集市", false).withDesc(
            "领取集市逛街能量，并完成绿色知识打卡。"
        ).also { forestMarket = it })
        modelFields.addField(BooleanModelField("greenRent", "绿色租赁 | 浏览能量", false).withDesc("有浏览奖励时参加绿色租赁浏览活动，获取森林能量。")
            .also { greenRent = it })
        modelFields.addField(BooleanModelField("ecoLife", "绿色行动 | 开启", false).withDesc(
            "完成下方选中的绿色行动打卡。尚未开通时，可自行开通或另行允许自动开通。"
        ).also { ecoLife = it })
        modelFields.addField(
            TimePointModelField(
                "ecoLifeTime",
                "绿色行动 | 执行时间",
                "-1",
                allowDisable = true
            ).withDesc("每天到这个时间才做绿色行动。填 -1 取消时间限制，不会关闭打卡。").also { ecoLifeTime = it }
        )
        modelFields.addField(BooleanModelField("ecoLifeOpen", "绿色行动 | 自动开通", false).withDesc(
            "如果还没有开通绿色行动，允许代你开通并继续打卡。想自行决定是否参加时请关闭。"
        ).also { ecoLifeOpen = it })
        modelFields.addField(
            SelectModelField(
                "ecoLifeOption", "绿色行动 | 选项", LinkedHashSet<String?>(), listEcoLifeOptions(), "选择绿色打卡或光盘行动。光盘行动需先手动打卡一次，后续会使用已有照片打卡。"
            ).also { ecoLifeOption = it })

        modelFields.addField(StringModelField.IntervalStringModelField("queryInterval", "查询间隔(毫秒或毫秒范围)", "1000-2000", 10, 10000).withDesc(
            "查看森林主页、排行榜等信息时的等待时间。填 1000 表示 1 秒，填 1000-2000 表示在 1～2 秒之间变化。"
        ).also { queryInterval = it })
        modelFields.addField(StringModelField.IntervalStringModelField("collectInterval", "收取间隔(毫秒或毫秒范围)", "1000-1500", 50, 10000).withDesc(
            "两次收取能量之间等待多久。可填固定毫秒数或范围，例如 1000-1500 表示 1～1.5 秒。"
        ).also { collectInterval = it })
        modelFields.addField(StringModelField.IntervalStringModelField("doubleCollectInterval", "双击间隔(毫秒或毫秒范围)", "800-2400", 10, 5000).withDesc(
            "双击卡生效时，两次收取之间等待多久。可填固定毫秒数或范围，例如 800-2400。"
        ).also { doubleCollectInterval = it })
        modelFields.addField(IntegerModelField("friendProcessConcurrency", "好友处理并发数", FRIEND_PROCESS_CONCURRENCY, 1, 20).withDesc(
            "设为 1 时逐个查看好友。可设 1～20，同时处理的好友越多，短时间内发出的请求越多。"
        ).also { friendProcessConcurrency = it })
        modelFields.addField(BooleanModelField("balanceNetworkDelay", "平衡网络延迟", false).withDesc(
            "根据实际网络耗时调整收取节奏。关闭后按设置的间隔安排收取。"
        ).also { balanceNetworkDelay = it })
        modelFields.addField(IntegerModelField("tryCount", "尝试收取(次数)", 1, 0, 5).withDesc(
            "每次收取最多尝试几次，包含首次。填 0 或 1 时失败后不再尝试。"
        ).also { tryCount = it })
        modelFields.addField(IntegerModelField("retryInterval", "重试间隔(毫秒)", 1200, 0, 10000).withDesc(
            "收取失败且还有尝试次数时，等待多少毫秒再试。1000 毫秒等于 1 秒。"
        ).also { retryInterval = it })
        modelFields.addField(BooleanModelField("showBagList", "显示背包内容", false).withDesc(
            "每次森林任务开始时，在日志里列出背包中的道具。关闭不影响道具使用。"
        ).also { showBagList = it })
        return modelFields
    }

    /**
     * 创建区间限制对象
     *
     * @param intervalStr 区间字符串，如 "1000-2000"
     * @param defaultMin 默认最小值
     * @param defaultMax 默认最大值
     * @param description 描述，用于日志
     * @return 区间限制对象
     */
    private fun createSafeIntervalLimit(
        intervalStr: String?,
        defaultMin: Int,
        defaultMax: Int,
        description: String?
    ): FixedOrRangeIntervalLimit {
        // 记录原始输入值
        Log.forest(description + "原始设置值: [" + intervalStr + "]")

        // 使用自定义区间限制类，处理所有边界情况
        val limit = FixedOrRangeIntervalLimit(intervalStr, defaultMin, defaultMax)
        Log.forest(description + "成功创建区间限制")
        return limit
    }

    override fun boot(classLoader: ClassLoader?) {
        super.boot(classLoader)
        instance = this


        // 安全创建各种区间限制
        val queryHomeIntervalLimit = createSafeIntervalLimit(
            queryInterval!!.value, 10, 10000, "查询间隔"
        )
        val friendHomeIntervalLimit = MinIntervalLimit(
            createSafeIntervalLimit(queryInterval!!.value, 10, 10000, "好友主页查询间隔"),
            FRIEND_HOME_MIN_INTERVAL_MS,
            2000
        )

        // 添加RPC间隔限制
        addIntervalLimit("alipay.antforest.forest.h5.queryHomePage", queryHomeIntervalLimit)
        addIntervalLimit("alipay.antforest.forest.h5.queryFriendHomePage", friendHomeIntervalLimit)
        addIntervalLimit("alipay.antmember.forest.h5.collectEnergy", FixedOrRangeIntervalLimit("255-300", 255, 300))
        addIntervalLimit("alipay.antmember.forest.h5.queryEnergyRanking", FixedOrRangeIntervalLimit("255-300", 255, 300))
        addIntervalLimit("alipay.antforest.forest.h5.fillUserRobFlag", FixedOrRangeIntervalLimit("425-500", 425, 500))

        // 设置其他参数
        tryCountInt = tryCount!!.value
        retryIntervalInt = retryInterval!!.value
        friendProcessConcurrencyInt = (friendProcessConcurrency?.value ?: FRIEND_PROCESS_CONCURRENCY).coerceIn(1, 20)
        concurrencyLimiter = Semaphore(friendProcessConcurrencyInt)

        jsonCollectMap = dontCollectList?.resolvedIds() ?: emptySet()

        // 创建收取间隔实体
        collectIntervalEntity = createSafeIntervalLimit(
            collectInterval!!.value, 50, 10000, "收取间隔"
        )

        // 创建双击收取间隔实体
        doubleCollectIntervalEntity = createSafeIntervalLimit(
            doubleCollectInterval!!.value, 10, 5000, "双击间隔"
        )
        delayTimeMath.clear()


        AntForestRpcCall.init()

        // 设置蹲点管理器的回调
        EnergyWaitingManager.setEnergyCollectCallback(this)
    }

    private fun resetRebornScanStateForFriendRanking() {
        val uid = selfId
        val alreadyLimitReached = uid.isNullOrEmpty() || !Status.canProtectBubbleToday(uid)
        rebornScanLimitReached.set(alreadyLimitReached)
    }

    private fun markRebornLimitReachedToday() {
        val uid = selfId ?: return
        if (rebornScanLimitReached.compareAndSet(false, true)) {
            Status.protectBubbleToday(uid)
        }
    }

    private fun canTryRebornProtectNow(userId: String?): Boolean {
        val uid = selfId
        if (uid.isNullOrEmpty()) return false
        if (rebornScanLimitReached.get() || !Status.canProtectBubbleToday(uid)) return false
        if (!isIsProtected(userId)) return false
        return true
    }

    override suspend fun runSuspend() {
        val runStartTime = System.currentTimeMillis()
        Log.forest("🌲🌲🌲 森林主任务开始执行 🌲🌲🌲")
        try {
            // 每次运行时检查并更新计数器
            checkAndUpdateCounters()
            // 正常流程会自动处理所有收取任务，无需特殊处理
            errorWait = false
            // 计数器和时间记录
            val tc = TimeCounter(TAG)

            Log.forest("执行开始-蚂蚁${getName()}")
            taskCount.set(0)
            selfId = UserMap.currentUid
            lastUsePropCheckTime = 0
            invalidatePropBagCache()
            forestGameCenterRecentAppRecords.set(emptyMap())
            GreenLife.resetForestMarketRound()
            resetRebornScanStateForFriendRanking()
            stoppedFriendActions.clear()
        TaskBlacklist.getBlacklist(forestTaskBlacklistModule).filterTo(stoppedFriendActions) {
            it.startsWith("friendHome#") || it.startsWith("collectEnergy#")
        }
        wateringExecutedThisRound = false
            // 加载“今日统计”（按账号维度持久化），用于跨重启/多次运行累计
            selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                Statistics.load(uid)
                totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                totalHelpCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.HELPED)
                totalWatered = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.WATERED)
            }

            TaskCommon.update()
            if (TaskCommon.IS_ENERGY_TIME) {
                Log.forest("⏸ 当前为只收能量时间【${BaseModel.energyTime.value}】，执行本次只收能量链路")
                runEnergyOnlyCollectionWorkflow(tc)
                clearRoundCaches()
                Log.forest("✨ 本次只收能量链路完成，交回统一调度")
                tc.stop()
                return
            }
            if (showBagList?.value == true) showBag()
            val selfHomeObj = runForestPreparationAndCollectionWorkflow(tc)
            runForestHomeFollowUpWorkflow(selfHomeObj, tc)
        } catch (e: CancellationException) {
            // 协程被取消是正常行为，不记录错误日志
            Log.forest("蚂蚁森林任务协程被取消")
            throw e // 重新抛出，让协程系统处理
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "执行蚂蚁森林任务时发生错误: ", t)
        } finally {
            // 计算总耗时
            val totalTime = System.currentTimeMillis() - runStartTime
            val timeInSeconds = totalTime / 1000

            // 优化：不再等待蹲点任务完成，让主任务立即结束
            // 蹲点任务会在后台独立协程中继续运行，不影响其他模块
            val waitingTaskCount = EnergyWaitingManager.getWaitingTaskCount()

            Log.forest("=".repeat(50))
            Log.forest("🌲🌲🌲 森林主任务执行完毕 🌲🌲🌲")
            Log.forest("⏱️ 主任务耗时: ${timeInSeconds}秒 (${totalTime}ms)")
            // 保存统计文件（按账号维度）
            selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                Statistics.save(uid)
                // 保存后再刷新一次本地展示值（避免跨天重置导致展示不一致）
                totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                totalHelpCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.HELPED)
                totalWatered = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.WATERED)
            }

            Log.forest("📊 今日统计: 收${totalCollected}g 帮${totalHelpCollected}g 浇${totalWatered}g")
            if (waitingTaskCount > 0) {
                Log.forest("⏰ 后台蹲点任务: $waitingTaskCount 个 (将在指定时间自动收取)")
                // 输出详细的蹲点任务状态，帮助调试
                val taskStatus = EnergyWaitingManager.getWaitingTasksStatus()
                Log.forest("📋 $taskStatus")
            } else {
                Log.forest("✅ 无后台蹲点任务")
            }
            Log.forest("=".repeat(50))

            clearRoundCaches()
            val strTotalCollected =
                "今日总 收:" + totalCollected + "g 帮:" + totalHelpCollected + "g 浇:" + totalWatered + "g"
            updateRunningLastExec(strTotalCollected)
        }
    }

    private fun clearRoundCaches() {
        userNameCache.clear()
        processedUsersCache.clear()
        // 清空本轮的空森林缓存，以便下一轮（如下次"执行间隔"到达）重新检查所有好友
        emptyForestCache.clear()
        // 清空跳过用户缓存，下一轮重新检测保护罩状态
        skipUsersCache.clear()
        // 清空好友主页缓存
        friendHomeCache.clear()
        stoppedFriendActions.clear()
        attemptedGiftBoxes.clear()
        handledProtectUsers.clear()
        robMultiplierCheckedThisRound = false
        roundPropCheckState = null
        lastUsePropCheckTime = 0L
        wateringExecutedThisRound = false
        forestGameCenterRecentAppRecords.set(emptyMap())
        GreenLife.resetForestMarketRound()
    }

    internal fun hasPendingRobMultiplierEnergy(): Boolean {
        return robMultiplierCardEndTime > System.currentTimeMillis()
    }

    internal fun logForestEnergyInfo() {
        try {
            val uid = UserMap.currentUid
            if (uid.isNullOrBlank()) return

            val homeStr = AntForestRpcCall.queryHomePage()
            if (homeStr.isBlank()) return
            val homeJo = JSONObject(homeStr)
            if (!ResChecker.checkRes(TAG, "queryHomePage:", homeJo)) return
            updateSelfHomePage(homeJo)

            val currentEnergy = homeJo.optJSONObject("userBaseInfo")?.optInt("currentEnergy", 0) ?: 0

            val dynamicStr = AntForestRpcCall.queryDynamicsIndex()
            if (dynamicStr.isBlank()) return
            val dynamicJo = JSONObject(dynamicStr)
            if (!ResChecker.checkRes(TAG, "queryDynamicsIndex:", dynamicJo)) return

            val summary = dynamicJo.optJSONObject("todayEnergySummary") ?: return
            val obtainTotal = summary.optInt("obtainTotal", 0)
            val robbedTotal = summary.optInt("robbedTotal", 0)

            val selfName = UserMap.get(uid)?.showName ?: UserMap.getMaskName(uid) ?: uid
            Log.forest("森林能量🌳[$selfName]今日累计获得${obtainTotal}g;今日被收${robbedTotal}g;当前${currentEnergy}g（服务端今日汇总）")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "logForestEnergyInfo err", t)
        }
    }

    /**
     * 每日重置
     */
    // 上次检查的日期（用于判断是否跨天）
    private var lastCheckDate: String? = null

    private fun checkAndUpdateCounters() {
        val today = TimeUtil.getDateStr() // 获取当前日期，如 "2025-10-07"
        // 只在日期变化时重置计数器（跨天）
        if (lastCheckDate != today) {
            resetTaskCounters()
            lastCheckDate = today
            Log.forest("✅ 检测到新的一天[$today]，重置计数器")
        }
    }

    // 重置任务计数器（你需要根据具体任务的计数器来调整）
    private fun resetTaskCounters() {
        taskCount.set(0) // 重置任务计数
        // 每日重置时清空频率限制记录，让所有好友都有新的机会
        ForestUtil.clearAllFrequencyLimits()
        Log.forest("任务计数器已重置")
    }

    /**
     * 定义一个 处理器接口
     */
    private fun interface JsonArrayHandler {
        fun handle(array: JSONArray?)
    }

    private fun processJsonArray(
        initialObj: JSONObject?,
        arrayKey: String?,
        handler: JsonArrayHandler
    ) {
        var hasMore: Boolean
        var currentObj = initialObj
        do {
            val jsonArray = currentObj?.optJSONArray(arrayKey)
            if (jsonArray != null && jsonArray.length() > 0) {
                handler.handle(jsonArray)
                // 判断是否还有更多数据（比如返回满20个）
                hasMore = jsonArray.length() >= 20
            } else {
                hasMore = false
            }
            if (hasMore) {
                GlobalThreadPools.sleepCompat(RandomUtil.nextLong(1700, 2001)) // 防止请求过快被限制
                currentObj = querySelfHome() // 获取下一页数据
            }
        } while (hasMore)
    }

    internal fun wateringBubbles(selfHomeObj: JSONObject?) {
        processJsonArray(
            selfHomeObj,
            "wateringBubbles"
        ) { wateringBubbles: JSONArray? ->
            this.collectWateringBubbles(
                wateringBubbles!!
            )
        }
    }

    internal fun givenProps(selfHomeObj: JSONObject?) {
        processJsonArray(selfHomeObj, "givenProps") { givenProps: JSONArray? ->
            this.collectGivenProps(
                givenProps!!
            )
        }
    }

    /**
     * 收取回赠能量，好友浇水金秋，好友复活能量
     *
     * @param wateringBubbles 包含不同类型金球的对象数组
     */
    private fun collectWateringBubbles(wateringBubbles: JSONArray) {
        for (i in 0..<wateringBubbles.length()) {
            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
            try {
                val wateringBubble = wateringBubbles.getJSONObject(i)
                when (val bizType = wateringBubble.getString("bizType")) {
                    "jiaoshui" -> {
                        collectWater(wateringBubble)
                    }
                    "fuhuo" -> collectRebornEnergy()
                    "baohuhuizeng" -> collectReturnEnergy(wateringBubble)
                    else -> {
                        Log.forest("未知bizType: $bizType")
                        continue
                    }
                }
            } catch (e: JSONException) {
                Log.forest("浇水金球JSON解析错误: " + e.message)
            } catch (e: RuntimeException) {
                Log.forest("浇水金球处理异常: " + e.message)
            }
        }
    }

    private fun collectWater(wateringBubble: JSONObject) {
        try {
            val friendId = wateringBubble.optString("userId")
            val id = wateringBubble.getLong("id")
            val uid = selfId ?: return
            val response = AntForestRpcCall.collectEnergy("jiaoshui", uid, id)
            val friendName = getAndCacheUserName(friendId)
            val msg = if (!friendName.isNullOrEmpty()) "收取[$friendName]的金球🍯浇水" else "收取金球🍯浇水"
            val collected = processCollectResult(response, msg)
            if (collected != null && collected > 0 && friendId.isNotEmpty()) {
                Status.wateredFriendToday(friendId)
            }
        } catch (e: JSONException) {
            Log.forest("收取浇水JSON解析错误: " + e.message)
        }
    }

    private fun collectRebornEnergy() {
        try {
            val response = AntForestRpcCall.collectRebornEnergy()
            processCollectResult(response, "收取金球🍯复活")
        } catch (e: RuntimeException) {
            Log.forest("收取金球运行时异常: " + e.message)
        }
    }

    private fun collectReturnEnergy(wateringBubble: JSONObject) {
        try {
            val friendId = wateringBubble.getString("userId")
            val id = wateringBubble.getLong("id")
            val uid = selfId ?: return
            val response = AntForestRpcCall.collectEnergy("jiaoshui", uid, id)
            val friendName = getAndCacheUserName(friendId)
            val displayName = friendName ?: UserMap.getMaskName(friendId) ?: friendId
            processCollectResult(
                response,
                "收取金球🍯[$displayName]复活回赠"
            )
        } catch (e: JSONException) {
            Log.forest("收取金球回赠JSON解析错误: " + e.message)
        }
    }

    /**
     * 处理金球-浇水、收取结果
     *
     * @param response       收取结果
     * @param successMessage 成功提示信息
     */
    private fun processCollectResult(response: String, successMessage: String): Int? {
        try {
            val joEnergy = JSONObject(response)
            if (!ResChecker.checkRes(TAG, "收集能量失败:", joEnergy)) {
                Log.forest(successMessage + "失败:" + joEnergy.optString("resultDesc"))
                Log.forest(response)
                return null
            }

            val bubbles = joEnergy.optJSONArray("bubbles")
            if (bubbles == null || bubbles.length() == 0) {
                Log.forest(successMessage + "失败: 未找到金球信息")
                return 0
            }

            val collected = bubbles.optJSONObject(0)?.optInt("collectedEnergy", 0) ?: 0
            if (collected <= 0) {
                Log.forest(successMessage + "失败")
                return 0
            }

            selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                Statistics.addData(uid, Statistics.DataType.COLLECTED, collected)
                totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
            } ?: run {
                totalCollected += collected
            }
            val msg = successMessage + "[" + collected + "g]"
            Log.forest(msg)
            Toast.show(msg)
            return collected
        } catch (e: JSONException) {
            Log.forest("JSON解析错误: " + e.message)
        } catch (e: Exception) {
            Log.forest("处理收能量结果错误: " + e.message)
        }
        return null
    }

    /**
     * 领取道具
     *
     * @param givenProps 给的道具
     */
    private fun collectGivenProps(givenProps: JSONArray) {
        try {
            for (i in 0..<givenProps.length()) {
                val jo = givenProps.getJSONObject(i)
                val giveConfigId = jo.getString("giveConfigId")
                val giveId = jo.getString("giveId")
                val propConfig = jo.getJSONObject("propConfig")
                val propName = propConfig.getString("propName")
                try {
                    val response = AntForestRpcCall.collectProp(giveConfigId, giveId)
                    val responseObj = JSONObject(response)
                    if (ResChecker.checkRes(TAG, "领取道具失败:", responseObj)) {
                        val str = "领取道具🎭[$propName]"
                        Log.forest(str)
                        Toast.show(str)
                    } else {
                        Log.forest("领取道具🎭[" + propName + "]失败:" + responseObj.getString("resultDesc")
                        )
                        Log.forest(response)
                    }
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, "领取道具时发生错误: " + e.message, e)
                }
            }
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "givenProps JSON解析错误: " + e.message, e)
        }
    }

    /**
     * 收取能量炸弹卡炸落的能量
     * 基于抓包数据：alipay.antforest.forest.h5.collectBombCardEnergy
     *
     * @param selfHomeObj 用户主页信息的JSON对象
     */
    internal fun collectEnergyBomb(selfHomeObj: JSONObject) {
        try {
            val usingUserProps = if (isTeam(selfHomeObj)) {
                selfHomeObj.optJSONObject("teamHomeResult")
                    ?.optJSONObject("mainMember")
                    ?.optJSONArray("usingUserProps")
                    ?: JSONArray()
            } else {
                selfHomeObj.optJSONArray("usingUserPropsNew") ?: JSONArray()
            }

            if (usingUserProps.length() == 0) return

            for (i in 0..<usingUserProps.length()) {
                val jo = usingUserProps.getJSONObject(i)
                // 筛选能量炸弹卡
                if ("energyBombCard" != jo.getString("propGroup")) {
                    continue
                }

                // 检查是否有可收取的剩余能量
                val extInfoStr = jo.optString("extInfo")
                if (extInfoStr.isEmpty()) continue

                val extInfo = JSONObject(extInfoStr)
                val remainEnergy = extInfo.optInt("remainEnergy", 0)

                if (remainEnergy > 0) {
                    val propId = jo.getString("propId")
                    val propName = jo.getString("propName")

                    Log.forest("发现[$propName]有 $remainEnergy g能量待收取，尝试收取...")

                    // 调用 AntForestRpcCall 中的静态方法
                    if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
                    val response = AntForestRpcCall.collectBombCardEnergy(propId)

                    val responseObj = JSONObject(response)
                    if (ResChecker.checkRes(TAG, "收取炸弹卡能量失败:", responseObj)) {
                        val collected = responseObj.optInt("collectEnergy", 0)
                        if (collected > 0) {
                            selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                                Statistics.addData(uid, Statistics.DataType.COLLECTED, collected)
                                totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                            } ?: run {
                                totalCollected += collected
                            }
                        }
                        val str = "收取炸弹卡能量💥[$collected g]"
                        Toast.show(str)
                        Log.forest(str)

                        // 收取成功后更新主页数据，避免重复显示
                        updateSelfHomePage()
                    } else {
                        Log.forest("收取炸弹卡失败: " + responseObj.getString("resultDesc"))
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectEnergyBomb err", e)
        }
    }

    /**
     * 给好友浇水
     */
    internal fun waterFriends() {
        try {
            if (!isForestWateringEnabled()) {
                Log.forest("waterFriends: 浇水总开关关闭，跳过好友浇水")
                return
            }
            val taskUid = UserMap.currentUid
            if (taskUid.isNullOrBlank()) {
                Log.forest("waterFriends: 当前用户为空，跳过浇水")
                return
            }
            val friendMap = waterFriendList?.resolvedCountMap() ?: emptyMap()
            val notify = notifyFriend?.value == true // 获取通知开关状态
            val maxFriendWaterCount = waterFriendCount?.value ?: waterFriendCount?.defaultValue ?: 0
            val friendGramMap = waterFriendGramList?.resolvedCountMap() ?: emptyMap()

            for (friendEntry in friendMap.entries.shuffled()) {
                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
                // 避免切号后仍继续为旧账号执行浇水与标记
                if (taskUid != UserMap.currentUid) {
                    Log.forest("waterFriends: 检测到切号，终止浇水流程")
                    break
                }
                val uid = friendEntry.key
                if (selfId == uid) {
                    continue
                }
                var waterCount = friendEntry.value
                if (waterCount <= 0) {
                    continue
                }
                waterCount = min(waterCount, 3)

                val completedCount = Status.getWaterFriendTodayCount(uid, taskUid) ?: break
                val remainingCount = (waterCount - completedCount).coerceAtLeast(0)
                if (remainingCount > 0) {
                    try {
                        val jo = queryFriendHome(uid, "waterFriend") ?: continue
                        if (ResChecker.checkRes(TAG, jo)) {
                            val bizNo = jo.optString("bizNo")
                            if (bizNo.isBlank()) {
                                continue
                            }

                            val friendGram = friendGramMap[uid]?.takeIf { it > 0 } ?: maxFriendWaterCount
                            val waterCountKVNode = returnFriendWater(
                                uid, bizNo, remainingCount, friendGram, notify, taskUid
                            )

                            val actualWaterCount: Int = waterCountKVNode.key!!
                            if (actualWaterCount > 0) {
                                Status.waterFriendToday(uid, completedCount + actualWaterCount, taskUid)
                            }
                            if (java.lang.Boolean.FALSE == waterCountKVNode.value) {
                                break
                            }
                        } else {
                            Log.forest(jo.getString("resultDesc"))
                        }
                    } catch (e: JSONException) {
                        Log.forest("waterFriends JSON解析错误: " + e.message)
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, t)
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "未知错误: " + e.message, e)
        }
    }

    private data class EnergyPvpInfoSnapshot(
        val hasEntry: Boolean,
        val hasReward: Boolean,
        val battleStatus: String
    )

    internal fun handleEnergyPvpChallenge() {
        val claimRewards = energyPvpChallenge?.value == true &&
            !Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_ENERGY_PVP_CHALLENGE_DONE)
        val playQuiz = energyPvpQuiz?.value == true &&
            !Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_ENERGY_PVP_QUIZ_DONE)
        val switchDefender = energyPvpChallenge?.value == true && energyPvpSwitchDefender?.value == true &&
            energyPvpSwitchDefenderTime?.isReachedToday() == true
        if (!claimRewards && !playQuiz && !switchDefender) return
        val uid = UserMap.currentUid

        try {
            val pvpInfo = if (claimRewards) queryEnergyPvpInfoSnapshot() else null
            val homeResponse = AntForestRpcCall.queryPvpHomeInfo(queryWaitToReceive = true)
            if (homeResponse.isBlank()) {
                Log.error(TAG, "1V1能量挑战赛：查询主页响应为空")
                if (pvpInfo?.hasReward == true && receiveEnergyPvpRewards()) {
                    Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_ENERGY_PVP_CHALLENGE_DONE)
                }
                return
            }
            val homeObj = JSONObject(homeResponse).let { it.optJSONObject("resData") ?: it }
            if (!ResChecker.checkRes(TAG, "查询1V1能量挑战赛失败:", homeObj)) {
                Log.error(TAG, "1V1能量挑战赛查询失败 code=${homeObj.optString("resultCode")}")
                if (pvpInfo?.hasReward == true) {
                    Log.forest("1V1能量挑战赛：入口提示有待领奖励，主页查询失败后尝试直接领取")
                    if (receiveEnergyPvpRewards()) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_ENERGY_PVP_CHALLENGE_DONE)
                    }
                }
                return
            }

            if (claimRewards) {
                val currentRecord = homeObj.optJSONObject("currentEnergyPvpBattleRecord")
                val previousRecord = homeObj.optJSONObject("previousEnergyPvpBattleRecord")
                val waitRecordCount = homeObj.optInt("waitToReceiveRecordCount", 0)
                val waitRewardCount = homeObj.optInt("waitToReceiveRewardCount", 0)
                val hasUnreceivedReward = hasUnreceivedPvpReward(currentRecord) || hasUnreceivedPvpReward(previousRecord)
                logEnergyPvpRecord("当前场次", currentRecord)
                logEnergyPvpRecord("上一场次", previousRecord)

                when {
                    waitRewardCount > 0 || hasUnreceivedReward || pvpInfo?.hasReward == true -> {
                        Log.forest("1V1能量挑战赛：发现待领取奖励 record=$waitRecordCount reward=$waitRewardCount，开始领取")
                        if (receiveEnergyPvpRewards()) {
                            Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_ENERGY_PVP_CHALLENGE_DONE)
                        }
                    }
                    isPvpBattleActive(currentRecord) || isPvpBattleActive(previousRecord) ||
                        isPvpBattleStatusActive(pvpInfo?.battleStatus.orEmpty()) -> {
                        Log.forest("1V1能量挑战赛：仍在匹配/进行/结算中，保留后续重试")
                    }
                    else -> {
                        Log.forest("1V1能量挑战赛：暂无待领取奖励，今日无需继续处理")
                        Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_ENERGY_PVP_CHALLENGE_DONE)
                    }
                }
            }
            val battle = homeObj.optJSONObject("currentEnergyPvpBattleRecord")
            if (switchDefender && !uid.isNullOrBlank() && battle != null && homeObj.optBoolean("hasSwitchDefenderEntry") &&
                battle.optString("battleStatus") == "PROGRESSING" && battle.optLong("leftSeconds") > 0 &&
                battle.optString("attackerId") == uid && battle.optString("defenderId").isNotBlank() &&
                battle.optString("battleDay") == SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            ) {
                val own = battle.optLong("attackerEnergy", -1L)
                val other = battle.optLong("defenderEnergy", -1L)
                val battleId = battle.optString("battleId")
                if (own >= 0 && own < other && battleId.isNotBlank()) propQueue.execute {
                    val attempt = "energyPvpSwitchDefender:$battleId"
                    if (uid != UserMap.currentUid || Status.hasFlagToday(attempt)) return@execute
                    val card = findPropBag(queryPropList(forceRefresh = true), "pvpChangeDefenderCard") ?: return@execute
                    if (card.optJSONArray("propIdList")?.optString(0).isNullOrBlank()) return@execute
                    val latest = unwrapResData(JSONObject(AntForestRpcCall.queryPvpHomeInfo(queryWaitToReceive = true)))
                    val current = latest.optJSONObject("currentEnergyPvpBattleRecord") ?: return@execute
                    val score = current.optLong("attackerEnergy", -1L)
                    if (!ResChecker.checkRes(TAG, latest) || !latest.optBoolean("hasSwitchDefenderEntry") ||
                        current.optString("battleId") != battleId || current.optString("battleStatus") != "PROGRESSING" ||
                        current.optLong("leftSeconds") <= 0 || current.optString("attackerId") != uid ||
                        current.optString("defenderId") != battle.optString("defenderId") ||
                        score < 0 || score >= current.optLong("defenderEnergy", -1L) ||
                        energyPvpSwitchDefenderTime?.isReachedToday() != true ||
                        ApplicationHookConstants.isOffline() || uid != UserMap.currentUid
                    ) return@execute
                    // 超时也可能已经扣卡，发起前按场次记下尝试。
                    Status.setFlagToday(attempt, expectedUserId = uid)
                    if (!usePropBag(card, needRefreshHome = false)) {
                        Log.error(TAG, "1V1换对手卡使用未确认，本场不再尝试")
                        return@execute
                    }
                    if (uid != UserMap.currentUid || ApplicationHookConstants.isOffline()) return@execute
                    val refreshed = unwrapResData(JSONObject(AntForestRpcCall.queryPvpHomeInfo(queryWaitToReceive = true)))
                    val next = refreshed.optJSONObject("currentEnergyPvpBattleRecord")
                    when {
                        !ResChecker.checkRes(TAG, refreshed) || next == null || next.optString("battleId") != battleId ->
                            Log.error(TAG, "1V1换对手后未查到本场比赛")
                        next.optString("battleStatus") == "MATCHING" -> Log.forest("1V1能量挑战赛：正在重新匹配")
                        next.optString("battleStatus") == "PROGRESSING" && next.optString("defenderId").isNotBlank() &&
                            next.optString("defenderId") != current.optString("defenderId") -> logEnergyPvpRecord("已更换对手", next)
                        else -> Log.forest("1V1能量挑战赛：尚未确认新对手")
                    }
                }
            }
            if (playQuiz) ForestPvpQuiz.run(this, homeObj)
        } catch (t: Throwable) {
            handleException("handleEnergyPvpChallenge", t)
        }
    }

    private fun queryEnergyPvpInfoSnapshot(): EnergyPvpInfoSnapshot? {
        val response = AntForestRpcCall.queryEnergyPvpInfo(checkReward = true)
        if (response.isBlank()) {
            Log.forest("1V1能量挑战赛：查询入口响应为空")
            return null
        }
        val obj = JSONObject(response)
        if (!ResChecker.checkRes(TAG, "查询1V1能量挑战赛入口失败:", obj)) {
            Log.forest("1V1能量挑战赛入口查询失败: ${obj.optString("resultDesc", obj.optString("resultCode"))}")
            return null
        }
        val pvpInfo = obj.optJSONObject("combineHandlerVOMap")
            ?.optJSONObject("energyPvpInfo")
        if (pvpInfo == null) {
            Log.forest("1V1能量挑战赛：入口未返回能量挑战信息")
            return null
        }

        val battleStatus = pvpInfo.optString("battleStatus")
        val hasEntry = pvpInfo.optBoolean("hasEntry", false)
        val hasReward = pvpInfo.optBoolean("hasReward", false)
        val attackerEnergy = pvpInfo.optInt("attackerEnergy", 0)
        val defenderEnergy = pvpInfo.optInt("defenderEnergy", 0)
        Log.forest(
            "1V1能量挑战赛：入口 status[$battleStatus] entry[$hasEntry] reward[$hasReward] " +
                    "energy[$attackerEnergy:$defenderEnergy]"
        )
        return EnergyPvpInfoSnapshot(hasEntry, hasReward, battleStatus)
    }

    private fun receiveEnergyPvpRewards(): Boolean {
        val receiveResponse = AntForestRpcCall.receivePvpRewards()
        if (receiveResponse.isBlank()) {
            Log.forest("1V1能量挑战赛：领取奖励响应为空")
            return false
        }
        val receiveObj = JSONObject(receiveResponse)
        if (!ResChecker.checkRes(TAG, "领取1V1能量挑战赛奖励失败:", receiveObj)) {
            val resultCode = receiveObj.optString("resultCode")
            val resultDesc = receiveObj.optString("resultDesc", resultCode)
            if (isPvpRewardTerminalResult(resultCode, resultDesc)) {
                Log.forest("1V1能量挑战赛领取终态: $resultDesc")
                return true
            }
            Log.forest("1V1能量挑战赛领取失败: $resultDesc")
            return false
        }

        val rewards = receiveObj.optJSONArray("receivedRewards")
        Log.forest("1V1能量挑战赛奖励领取成功：${summarizePvpRewards(rewards)}")
        queryEnergyPvpRecordsAfterReceive()
        return true
    }

    private fun queryEnergyPvpRecordsAfterReceive() {
        try {
            val recordsResponse = AntForestRpcCall.queryPvpBattleRecords(pageSize = 5)
            if (recordsResponse.isBlank()) {
                return
            }
            val recordsObj = JSONObject(recordsResponse)
            if (ResChecker.checkRes(TAG, "复查1V1能量挑战赛记录失败:", recordsObj)) {
                Log.forest("1V1能量挑战赛奖励复查：hasRewards=${recordsObj.optBoolean("hasRewards", false)}")
            }
        } catch (t: Throwable) {
            Log.error(TAG, "1V1能量挑战赛奖励复查失败: ${t.message}")
        }
    }

    private fun hasUnreceivedPvpReward(record: JSONObject?): Boolean {
        val rewards = record?.optJSONArray("rewardDetailList") ?: return false
        for (i in 0 until rewards.length()) {
            val reward = rewards.optJSONObject(i) ?: continue
            val status = reward.optString("rewardStatus").uppercase(Locale.ROOT)
            if (status.equals("UNRECEIVED", ignoreCase = true) ||
                status.equals("WAIT_RECEIVE", ignoreCase = true) ||
                status.contains("WAIT") && status.contains("RECEIV")
            ) {
                return true
            }
        }
        return false
    }

    private fun isPvpBattleActive(record: JSONObject?): Boolean {
        return isPvpBattleStatusActive(record?.optString("battleStatus").orEmpty())
    }

    private fun isPvpBattleStatusActive(status: String): Boolean {
        return status.equals("MATCHING", ignoreCase = true) ||
                status.equals("PROGRESSING", ignoreCase = true) ||
                status.equals("SETTLING", ignoreCase = true)
    }

    private fun isPvpRewardTerminalResult(resultCode: String, resultDesc: String): Boolean {
        val text = "$resultCode $resultDesc"
        return text.contains("已领取") ||
                text.contains("已发放") ||
                text.contains("无可领取") ||
                text.contains("没有可领取") ||
                text.contains("重复领取")
    }

    private fun logEnergyPvpRecord(label: String, record: JSONObject?) {
        if (record == null) {
            Log.forest("1V1能量挑战赛：$label 无记录")
            return
        }
        val battleDay = record.optString("battleDay")
        val battleStatus = record.optString("battleStatus")
        val battleResult = record.optString("battleResult")
        val attackerName = record.optString("attackerDisplayName").ifBlank { "我方" }
        val defenderName = record.optString("defenderDisplayName").ifBlank { "对手" }
        val attackerEnergy = record.optInt("attackerEnergy", 0)
        val defenderEnergy = record.optInt("defenderEnergy", 0)
        val rewards = summarizePvpRewards(record.optJSONArray("rewardDetailList"))
        Log.forest(
            "1V1能量挑战赛：$label day[$battleDay] status[$battleStatus] result[$battleResult] " +
                    "$attackerName ${attackerEnergy}g : ${defenderEnergy}g $defenderName，奖励[$rewards]"
        )
    }

    private fun summarizePvpRewards(rewards: JSONArray?): String {
        if (rewards == null || rewards.length() == 0) {
            return "无"
        }
        val parts = ArrayList<String>()
        for (i in 0 until rewards.length()) {
            val reward = rewards.optJSONObject(i) ?: continue
            parts.add(describePvpReward(reward))
        }
        return if (parts.isEmpty()) "无" else parts.joinToString("；")
    }

    private fun describePvpReward(reward: JSONObject): String {
        val name = reward.optString("rewardName")
            .ifBlank { reward.optString("rewardId") }
            .ifBlank { "未知奖励" }
        val status = reward.optString("rewardStatus")
        val type = reward.optString("rewardType")
        val energy = reward.optInt("energy", 0)
        val extra = when {
            energy > 0 -> "${energy}g"
            type.isNotBlank() -> type
            else -> ""
        }
        return buildString {
            append(name)
            if (extra.isNotBlank()) append("($extra)")
            if (status.isNotBlank()) append("[$status]")
        }
    }

    private fun refreshVitalityExchangeOptionsForSettings(): List<MapperEntity> {
        val freshRows = ExchangeOptionsCache.loadTodaySnapshot(
            UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_FOREST_VITALITY
        )?.rows
        if (freshRows != null) {
            Log.forest("活力兑换🍃设置页使用新鲜缓存#${freshRows.size}")
            return freshRows
        }
        if (!HookReadyChecker.isCurrentProcessReadyForRpc(UserMap.currentUid)) {
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_FOREST_VITALITY
            )
            if (!HookReadyChecker.isTargetAppReadyForRpc(UserMap.currentUid)) {
                Log.forest("活力值兑换🎁目标应用未启动，设置页先展示上次缓存列表；请打开目标应用后再刷新#${cachedRows.size}")
                return cachedRows
            }
            val refreshResult = ExchangeOptionsRefreshBridge.requestRefreshOptions(
                ExchangeOptionsRefreshBridge.TARGET_FOREST_VITALITY,
                UserMap.currentUid
            )
            if (refreshResult.success) {
                Log.forest("活力值兑换🎁设置页使用目标应用刷新列表#${refreshResult.options.size}")
                return refreshResult.options
            }
            if (cachedRows.isNotEmpty()) {
                Log.forest("活力值兑换🎁远程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${refreshResult.message}")
                return cachedRows
            }
            Log.forest("活力值兑换🎁远程刷新失败，且无可用缓存快照#${refreshResult.message}")
            return emptyList()
        }
        val rowsResult = runCatching {
            refreshVitalityExchangeOptionsFromRpc()
        }.onFailure {
            Log.printStackTrace(TAG, "refreshVitalityExchangeOptionsForSettings.currentRpc err:", it)
        }
        val rows = rowsResult.getOrElse { throwable ->
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_FOREST_VITALITY
            )
            if (cachedRows.isNotEmpty()) {
                Log.forest("活力值兑换🎁当前进程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${throwable.message}")
                cachedRows
            } else {
                Log.forest("活力值兑换🎁当前进程刷新失败，且无可用缓存快照#${throwable.message}")
                emptyList()
            }
        }
        Log.forest("活力值兑换🎁设置页刷新结构化列表#${rows.size}")
        return rows
    }

    internal fun refreshVitalityExchangeOptionsForRemote(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        refreshVitalityExchangeOptionsFromRpc(forceRefresh)

    private fun refreshVitalityExchangeOptionsFromRpc(forceRefresh: Boolean = false): List<ExchangeOptionRow> {
        return runCatching {
            if (!Vitality.initVitality("", forceRefresh)) {
                throw IllegalStateException("活力兑换列表拉取失败")
            }
            buildVitalityExchangeOptionRows()
        }.onFailure {
            Log.printStackTrace(TAG, "refreshVitalityExchangeOptionsFromRpc err:", it)
        }.getOrElse {
            throw it
        }
    }

    internal fun buildVitalityExchangeOptionRows(skus: Map<String, JSONObject> = Vitality.skuInfo): List<ExchangeOptionRow> {
        return skus.entries
            .mapNotNull { (skuId, skuModel) -> buildVitalityExchangeItem(skuId, skuModel).toOptionRow() }
    }

    internal fun buildVitalityExchangeItem(
        skuId: String,
        skuModel: JSONObject,
        includeAvailability: Boolean = true,
    ): ExchangeItem {
        val skuName = skuModel.optString("skuName").ifBlank { skuId }
        val price = skuModel.optJSONObject("price")?.optString("amount").orEmpty()
            .ifBlank { skuModel.optString("price") }
        val statusText = formatVitalityStatusList(skuModel.optJSONArray("itemStatusList"))
        val unsafeByName = listOf("皮肤", "装扮", "主题", "挂件", "背景", "红包", "优惠券", "券")
            .any { skuName.contains(it) }
        val unavailable = includeAvailability && statusText.isNotBlank()
        val safety = when {
            unavailable -> ExchangeSafety.UNAVAILABLE
            unsafeByName -> ExchangeSafety.LOG_ONLY
            else -> ExchangeSafety.AUTO
        }
        val safetyReason = when {
            unavailable -> statusText
            unsafeByName -> "展示/券类权益不参与自动补兑"
            else -> ""
        }
        val effectTags = buildVitalityEffectTags(skuModel, skuName)
        return ExchangeItem(
            id = skuId,
            name = skuName,
            cost = ExchangeCost(pointText = price.takeIf { it.isNotBlank() }?.let { "${it}活力值" }.orEmpty()),
            limit = ExchangeLimit(statusText = statusText),
            safety = safety,
            safetyReason = safetyReason,
            effectTags = effectTags,
            displayMeta = ExchangeEffectCatalog.displayMeta(
                ExchangeEffectCatalog.SOURCE_FOREST_VITALITY,
                skuName,
                safety,
                safetyReason,
                effectTags
            )
        )
    }

    private fun buildVitalityEffectTags(skuModel: JSONObject, skuName: String): List<ExchangeEffectTag> {
        val tags = ExchangeEffectCatalog.tagsFor(ExchangeEffectCatalog.SOURCE_FOREST_VITALITY, skuName).toMutableList()
        if (isVitalityEnergyRainChanceSku(skuModel) && tags.none { it.need == ExchangeEffectNeed.FOREST_ENERGY_RAIN }) {
            tags.add(
                ExchangeEffectTag(
                    need = ExchangeEffectNeed.FOREST_ENERGY_RAIN,
                    targetModule = "蚂蚁森林",
                    priority = 5,
                    reason = "能量雨机会缺货补兑",
                    triggerText = "能量雨开启但当前无可玩机会时补兑"
                )
            )
        }
        return tags
    }

    private fun isVitalityEnergyRainChanceSku(skuModel: JSONObject): Boolean {
        if (skuModel.optString("rightsConfigId") == VITALITY_ENERGY_RAIN_RIGHTS_ID) {
            return true
        }
        val rightsBatch = skuModel.optJSONObject("rightsBatchConfigVO")
        if (rightsBatch?.optString("provideBatchId") == VITALITY_ENERGY_RAIN_RIGHTS_ID) {
            return true
        }
        val rightsList = rightsBatch?.optJSONArray("rightsConfigVOList")
        if (rightsList != null) {
            for (i in 0 until rightsList.length()) {
                val extend = rightsList.optJSONObject(i)?.opt("extend")
                val extendJson = when (extend) {
                    is JSONObject -> extend
                    is String -> runCatching { JSONObject(extend) }.getOrNull()
                    else -> null
                }
                if (extendJson?.optString("antiepScAssetsType") == LIMIT_TIME_ENERGY_RAIN_CHANCE_PROP_TYPE) {
                    return true
                }
            }
        }
        return listOf(
            skuModel.optString("skuName"),
            skuModel.optString("spuName"),
            skuModel.optString("subTitle")
        ).any { it.contains("能量雨") }
    }

    private fun formatVitalityStatusList(itemStatusList: JSONArray?): String {
        if (itemStatusList == null || itemStatusList.length() == 0) {
            return ""
        }
        val statuses = mutableListOf<String>()
        for (i in 0 until itemStatusList.length()) {
            val rawStatus = itemStatusList.optString(i)
            val status = runCatching { VitalityStore.ExchangeStatus.valueOf(rawStatus) }.getOrNull()
            statuses.add(status?.nickName ?: rawStatus)
        }
        return statuses.filter { it.isNotBlank() }.joinToString("、")
    }

    internal fun runContinuousCarbonOffset() {
        if (continuousCarbonOffset?.value != true) return
        val projectId = "OFFSHORE_LIANSHOU_2026_365"
        TaskFlowEngine(object : TaskFlowAdapter {
            override val moduleName = "蚂蚁森林"
            override val flowName = "连续收能量证书"
            override val stateScope = "continuousCarbonOffset:$projectId"

            override fun query(): JSONObject = JSONObject(AntForestRpcCall.queryContinuousCarbonOffsetDetail(projectId))

            override fun isQuerySuccess(response: JSONObject): Boolean =
                ResChecker.checkRes(TAG, "查询连续收能量证书失败:", response) &&
                    response.optJSONObject("project")?.optString("projectId") == projectId

            override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                val project = response.optJSONObject("project") ?: return emptyList()
                return listOf(TaskFlowItem(
                    id = projectId,
                    title = project.optString("projectName"),
                    status = project.optString("exchangeStatus"),
                    type = "CONTINUOUS_CARBON_OFFSET",
                    current = response.optInt("continuousDays"),
                    limit = project.optInt("continuousDays"),
                    progress = "${project.optString("exchangeStatus")}:${response.optLong("userCurrentEnergy")}",
                    raw = response,
                ))
            }

            override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
                if (item.status == "EXCHANGED") return TaskFlowPhase.TERMINAL
                val detail = item.raw ?: return TaskFlowPhase.UNKNOWN
                val project = detail.optJSONObject("project") ?: return TaskFlowPhase.UNKNOWN
                if (!project.optBoolean("qualified") || detail.optLong("userCurrentEnergy") < project.optLong("energy")) {
                    return TaskFlowPhase.UNSUPPORTED
                }
                return if (item.status == "CAN_EXCHANGE" && project.optLong("energy") > 0L) {
                    TaskFlowPhase.BUSINESS_ACTION
                } else {
                    TaskFlowPhase.UNKNOWN
                }
            }

            override fun shouldSkip(item: TaskFlowItem): Boolean = mapPhase(item) == TaskFlowPhase.UNSUPPORTED

            override fun isPendingActionResolved(
                item: TaskFlowItem, action: TaskFlowAction, response: JSONObject, items: List<TaskFlowItem>,
            ): Boolean {
                val confirmed = response.optJSONObject("project")?.optString("exchangeStatus") == "EXCHANGED"
                if (confirmed) {
                    val certificateName = item.raw?.optJSONObject("activityCertVO")?.optString("name").orEmpty()
                    if (certificateName.isNotBlank()) {
                        Log.forest("连续收能量证书📜[$certificateName]参与状态已确认")
                    } else {
                        Log.forest("连续收能量证书📜[参与状态已确认]")
                    }
                }
                return confirmed
            }

            override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                val rpc = "AntForestRpcCall.exchangeContinuousCarbonOffsetProject"
                val response = try {
                    JSONObject(AntForestRpcCall.exchangeContinuousCarbonOffsetProject(projectId))
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
                    Log.printStackTrace(TAG, "连续收能量证书参与失败", t)
                    return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "连续收能量证书参与失败：${t.message}",
                        rpc = rpc, detail = "projectId=$projectId",
                        stopCurrentRound = true,
                    )
                }
                if (!isForestTaskAlreadyHandled(response) && !ResChecker.checkRes(TAG, "参与连续收能量证书失败:", response)) {
                    return forestTaskActionFailureResult(response, rpc, "projectId=$projectId")
                }
                response.optJSONObject("activityCertVO")?.let { item.raw?.put("activityCertVO", it) }
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.STATE_CONFIRMATION,
                    message = "等待连续收能量证书参与状态确认",
                    rpc = rpc,
                    raw = response.toString(),
                )
            }

            override fun logInfo(message: String) { Log.forest(message) }
            override fun logError(message: String) { Log.error(TAG, message) }
        }).run()
    }

    internal fun handleVitalityExchange(itemFilter: ((String, String) -> Boolean)? = null): Boolean {
        var exchangedAny = false
        try {
            if (!Vitality.initVitality("")) {
                return false
            }
            val exchangeList = vitalityExchangeList?.value ?: emptyMap()
            //            Map<String, Integer> maxLimitList = vitalityExchangeMaxList.value;
            for (entry in exchangeList.entries) {
                val skuId = entry.key ?: continue
                val count = entry.value
                if (count == null || count <= 0) {
                    Log.forest("无效的count值: skuId=$skuId, count=$count")
                    continue
                }
                val skuName = Vitality.skuInfo[skuId]?.optString("skuName").orEmpty()
                if (itemFilter != null && !itemFilter(skuId, skuName)) {
                    continue
                }
                val exchangeItem = Vitality.skuInfo[skuId]?.let {
                    buildVitalityExchangeItem(skuId, it, includeAvailability = false)
                } ?: continue
                if (exchangeItem.safety != ExchangeSafety.AUTO) {
                    Log.forest("活力值兑换🍃跳过[${exchangeItem.displayName()}]#${exchangeItem.safetyReason}")
                    continue
                }
                val stockLimit = vitalityExchangeStockLimits?.get(skuId) ?: -1
                if (stockLimit == 0) continue
                val propGroups = exchangeItem.effectTags.mapNotNull { tag ->
                    when (tag.need) {
                        ExchangeEffectNeed.FOREST_DOUBLE_CLICK -> "doubleClick"
                        ExchangeEffectNeed.FOREST_SHIELD -> "shield"
                        ExchangeEffectNeed.FOREST_STEALTH -> "stealthCard"
                        ExchangeEffectNeed.FOREST_BUBBLE_BOOST -> "boost"
                        ExchangeEffectNeed.FOREST_ROB_MULTIPLIER -> "robExpandCard"
                        ExchangeEffectNeed.FOREST_ENERGY_BOMB -> "energyBombCard"
                        else -> null
                    }
                }.distinct()
                while (Status.canVitalityExchangeToday(skuId, count)) {
                    if (stockLimit > 0 && propGroups.isNotEmpty()) {
                        val bag = queryPropList(forceRefresh = true) ?: break
                        if (propGroups.all { group ->
                            collectAvailablePropsByGroup(bag, group).sumOf { it.optLong("holdsNum", 0L) } >= stockLimit
                        }) {
                            Log.forest("活力值兑换🍃[${getNameById(skuId)}]库存已达到配置额度[$stockLimit]，停止兑换")
                            break
                        }
                    }
                    if (Vitality.handleVitalityExchange(skuId) != ExchangeReplenishResult.EXCHANGED) break
                    exchangedAny = true
                }
            }
        } catch (t: Throwable) {
            handleException("handleVitalityExchange", t)
        }
        return exchangedAny
    }

    internal fun replenishExchangeByNeed(
        need: ExchangeEffectNeed,
        reason: String,
        maxCount: Int
    ): ExchangeReplenishResult {
        if (vitalityExchange?.value != true) {
            return ExchangeReplenishResult.NOT_SELECTED
        }
        val exchangeList = vitalityExchangeList?.value ?: emptyMap()
        if (exchangeList.isEmpty()) {
            return ExchangeReplenishResult.NOT_SELECTED
        }
        return runCatching {
            if (!Vitality.initVitality("")) {
                return@runCatching ExchangeReplenishResult.RETRY_LATER
            }
            val safeMaxCount = maxCount.coerceAtLeast(1)
            var matchedSelected = false
            var sawBusinessLimit = false
            var exchangedCount = 0
            val sortedEntries = exchangeList.entries.sortedBy { entry ->
                val skuId = entry.key
                val skuModel = if (skuId == null) null else Vitality.skuInfo[skuId]
                if (skuId == null || skuModel == null) {
                    Int.MAX_VALUE
                } else {
                    ExchangeEffectCatalog.priorityFor(buildVitalityExchangeItem(skuId, skuModel), need)
                }
            }
            for (entry in sortedEntries) {
                val skuId = entry.key ?: continue
                val count = entry.value?.takeIf { it > 0 } ?: continue
                val stockLimit = vitalityExchangeStockLimits?.get(skuId) ?: -1
                if (stockLimit == 0) continue
                val skuName = Vitality.skuInfo[skuId]?.optString("skuName").orEmpty()
                if (skuName.isBlank()) {
                    continue
                }
                val exchangeItem = Vitality.skuInfo[skuId]?.let {
                    buildVitalityExchangeItem(skuId, it, includeAvailability = false)
                } ?: continue
                if (exchangeItem.effectTags.none { it.need == need }) {
                    continue
                }
                matchedSelected = true
                if (exchangeItem.safety != ExchangeSafety.AUTO) {
                    continue
                }
                val propGroups = exchangeItem.effectTags.mapNotNull { tag ->
                    when (tag.need) {
                        ExchangeEffectNeed.FOREST_DOUBLE_CLICK -> "doubleClick"
                        ExchangeEffectNeed.FOREST_SHIELD -> "shield"
                        ExchangeEffectNeed.FOREST_STEALTH -> "stealthCard"
                        ExchangeEffectNeed.FOREST_BUBBLE_BOOST -> "boost"
                        ExchangeEffectNeed.FOREST_ROB_MULTIPLIER -> "robExpandCard"
                        ExchangeEffectNeed.FOREST_ENERGY_BOMB -> "energyBombCard"
                        else -> null
                    }
                }.distinct()
                while (exchangedCount < safeMaxCount && Status.canVitalityExchangeToday(skuId, count)) {
                    if (need == ExchangeEffectNeed.FOREST_ROB_MULTIPLIER &&
                        (robMultiplierCard?.value != ApplyPropType.ALL ||
                            evaluateTriggerDecision(robMultiplierCardTime, StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX)?.allowNow != true)
                    ) break
                    if (stockLimit > 0) {
                        if (propGroups.isEmpty()) break
                        val bag = queryPropList(forceRefresh = true) ?: break
                        if (propGroups.any { group ->
                            collectAvailablePropsByGroup(bag, group).sumOf { it.optLong("holdsNum", 0L) } >= stockLimit
                        }) break
                    }
                    val result = Vitality.handleVitalityExchange(skuId)
                    when (result) {
                        ExchangeReplenishResult.EXCHANGED -> {
                            exchangedCount += 1
                            Log.forest("缺货补兑🍃[$skuName]#${reason.ifBlank { need.name }}")
                        }
                        ExchangeReplenishResult.RETRY_LATER -> {
                            return@runCatching if (exchangedCount > 0) ExchangeReplenishResult.EXCHANGED else result
                        }
                        ExchangeReplenishResult.BUSINESS_LIMIT -> {
                            sawBusinessLimit = true
                            break
                        }
                        else -> break
                    }
                }
            }
            when {
                exchangedCount > 0 -> ExchangeReplenishResult.EXCHANGED
                sawBusinessLimit -> ExchangeReplenishResult.BUSINESS_LIMIT
                matchedSelected -> ExchangeReplenishResult.NOT_AVAILABLE
                else -> ExchangeReplenishResult.NOT_SELECTED
            }
        }.onFailure {
            Log.printStackTrace(TAG, "replenishVitalityExchangeByNeed err:", it)
        }.getOrDefault(ExchangeReplenishResult.RETRY_LATER)
    }

    private fun replenishSelectedRewardsForMissingProp(
        propName: String,
        allowPerpetualExchange: Boolean,
        need: ExchangeEffectNeed
    ): JSONObject? {
        if (!allowPerpetualExchange) {
            return null
        }
        Log.forest("背包中没有$propName，尝试按已勾选兑换列表补兑...")
        val result = ExchangeReplenisher.replenish(
            need = need,
            reason = "森林缺少$propName",
            maxCount = 1
        ) {
            queryPropList(true)
        }
        if (result != ExchangeReplenishResult.EXCHANGED) {
            Log.forest("缺货补兑[$propName]未完成#$result")
            return null
        }
        return queryPropList(true)
    }

    private fun notifyMain() {
        taskCount.decrementAndGet()
    }

    /**
     * 获取自己主页对象信息
     *
     * @return 用户的主页信息，如果发生错误则返回null。
     */
    internal fun querySelfHome(): JSONObject? {
        var userHomeObj: JSONObject? = null
        try {
            val start = System.currentTimeMillis()
            val response = AntForestRpcCall.queryHomePage()
            if (response.trim { it <= ' ' }.isEmpty()) {
                //               Log.error(TAG, "获取自己主页信息失败：响应为空$response")
                return null
            }
            userHomeObj = JSONObject(response)
            // 检查响应是否成功
            if (!ResChecker.checkRes(TAG, "查询自己主页失败:", userHomeObj)) {
                Log.error(TAG, "查询自己主页失败: " + userHomeObj.optString("resultDesc", "未知错误"))
                return null
            }

            updateSelfHomePage(userHomeObj)
            val end = System.currentTimeMillis()
            // 安全获取服务器时间，如果没有则使用当前时间
            val serverTime = userHomeObj.optLong("now", System.currentTimeMillis())
            val offsetTime = offsetTimeMath.nextInteger(((start + end) / 2 - serverTime).toInt())
            // Log.forest("服务器时间：$serverTime，本地与服务器时间差：$offsetTime")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "查询自己主页异常", t)
        }
        return userHomeObj
    }

    /**
     * 更新好友主页信息
     *
     * @param userId 好友ID
     * @return 更新后的好友主页信息，如果发生错误则返回null。
     */
    private fun queryFriendHome(
        userId: String?,
        fromAct: String?,
        forceRefresh: Boolean = false,
        source: String? = null,
        fallbackFromAct: String? = null
    ): JSONObject? {
        if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return null
        val safeUserId = FriendGuard.normalizeUserId(userId) ?: return null
        val actualFromAct = fromAct ?: "TAKE_LOOK_FRIEND"
        val allowPkRelation = actualFromAct == "PKContest" || fallbackFromAct == "PKContest"
        if (allowPkRelation) {
            if (FriendGuard.isSelf(safeUserId)) {
                Log.record(TAG, "查询好友森林主页[$actualFromAct] 跳过自己账号[$safeUserId]")
                return null
            }
            if (FriendRepository.isGlobalBlocked(safeUserId)) {
                val maskName = UserMap.getMaskName(safeUserId) ?: safeUserId
                Log.record(TAG, "查询好友森林主页[$actualFromAct] 跳过[$maskName]：好友中心全局黑名单")
                return null
            }
        } else {
            if (FriendGuard.shouldSkipFriend(safeUserId, TAG, "查询好友森林主页[$actualFromAct]")) {
                return null
            }
        }
        val cacheKey = "$safeUserId#$actualFromAct#${source ?: "default"}"
        val homeAction = "friendHome#$safeUserId#$actualFromAct"
        if (!forceRefresh) {
            if (homeAction in stoppedFriendActions) return null
            friendHomeCache[cacheKey]?.let { return it }
        }
        var friendHomeObj: JSONObject? = null
        try {
            val start = System.currentTimeMillis()
            val response = AntForestRpcCall.queryFriendHomePage(safeUserId, actualFromAct, source)
            if (response.trim { it <= ' ' }.isEmpty()) {
                //               Log.error( TAG, "获取好友主页信息失败：响应为空, userId: " + UserMap.getMaskName(userId) + response)
                return null
            }
            friendHomeObj = JSONObject(response)
            val resultCode = friendHomeObj.optString("resultCode")
            val resultDesc = friendHomeObj.optString("resultDesc")
            if (resultDesc.contains("暂时无法使用蚂蚁森林")) {
                TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                TaskExecutionReport.current()?.recordException()
                Log.error(TAG, "查询好友主页受限，停止当前好友/PK/浇水链路: $friendHomeObj")
                return friendHomeObj
            }
            if (resultDesc.contains("好友信息不存在") &&
                !fallbackFromAct.isNullOrBlank() &&
                fallbackFromAct != actualFromAct
            ) {
                Log.forest("查询好友森林主页[$actualFromAct]返回好友信息不存在，改用[$fallbackFromAct]补查[$safeUserId]")
                return queryFriendHome(safeUserId, fallbackFromAct, forceRefresh = true, source = source)
            }
            if (resultCode == "FRIEND_NOT_FOREST_USER" || resultCode == "TARGET_USER_QUIT_FOREST" || resultDesc.contains("未开通")) {
                if (resultCode in setOf("FRIEND_NOT_FOREST_USER", "TARGET_USER_QUIT_FOREST") &&
                    stoppedFriendActions.add(homeAction)
                ) {
                    TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, homeAction, "好友森林主页")
                }
                if (!allowPkRelation) {
                    FriendCapabilityRecorder.record(
                        safeUserId,
                        "FOREST",
                        FriendCapabilityState.NOT_OPEN,
                        "AntForest.queryFriendHomePage",
                        resultDesc.ifBlank { resultCode }
                    )
                }
                Log.forest("蚂蚁森林好友流程跳过[${UserMap.getMaskName(safeUserId) ?: safeUserId}]：对方未开通蚂蚁森林")
                return null
            }
            // 检查响应是否成功
            if (!ResChecker.checkRes(TAG, "查询好友主页失败:", friendHomeObj)) {
                // 检测并记录"手速太快"错误，避免日志刷屏
                ForestUtil.checkAndRecordFrequencyError(safeUserId, friendHomeObj)
                return null
            }
            if (!allowPkRelation) {
                FriendCapabilityRecorder.record(safeUserId, "FOREST", FriendCapabilityState.OPEN, "AntForest.queryFriendHomePage")
            }
            friendHomeCache[cacheKey] = friendHomeObj
            val end = System.currentTimeMillis()
            // 安全获取服务器时间，如果没有则使用当前时间
            val serverTime = friendHomeObj.optLong("now", System.currentTimeMillis())
            val offsetTime = offsetTimeMath.nextInteger(((start + end) / 2 - serverTime).toInt())
            //  Log.forest("服务器时间：$serverTime，本地与服务器时间差：$offsetTime")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "查询好友主页异常, userId: " + UserMap.getMaskName(userId), t)
        }
        return friendHomeObj // 返回用户主页对象
    }

    /**
     * 格式化时间差为人性化的字符串（保持向后兼容）
     * @param milliseconds 时差毫秒
     */
    private fun formatTimeDifference(milliseconds: Long): String {
        return TimeFormatter.formatTimeDifference(milliseconds)
    }

    /**
     * 检查并处理6秒拼手速逻辑（每天主动执行一次）
     */
    internal suspend fun checkAndHandleWhackMole() {
        try {
            val modeIndex = whackMoleMode?.value ?: 0

            if (modeIndex == 0) {
                Log.forest("🎮 拼手速未开启，跳过")
                return
            }

            val whackMoleTimeAllowed = whackMoleTime?.let { it.isDisabled() || it.isReachedToday() } ?: true
            if (!whackMoleTimeAllowed) {
                Log.forest("🎮 拼手速未到执行时间，跳过")
                return
            }

            val whackMoleFlag = StatusFlags.FLAG_ANTFOREST_WHACK_MOLE_EXECUTED
            if (Status.hasFlagToday(whackMoleFlag)) {
                Log.forest("🎮 拼手速今日已执行，跳过")
                return
            }

            Log.forest("🎮 触发拼手速任务")
            WhackMole.startSuspend()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
            Log.printStackTrace(TAG, t)
        }
    }

    /**
     * 收取用户的蚂蚁森林能量。
     *
     * @param userId      用户ID
     * @param userHomeObj 用户主页的JSON对象，包含用户的蚂蚁森林信息
     * @return 更新后的用户主页JSON对象，如果发生异常返回null
     */
    internal fun collectEnergy(
        userId: String?,
        userHomeObj: JSONObject?,
        fromTag: String?,
        rpcSource: String? = null
    ): JSONObject? {
        try {
            if (userHomeObj == null) {
                return null
            }
            // 1. 检查接口返回是否成功
            if (!ResChecker.checkRes(TAG, "载入用户主页失败:", userHomeObj)) {
                Log.forest("载入失败: " + userHomeObj.optString("resultDesc", "未知错误"))
                return userHomeObj
            }
            val serverTime = userHomeObj.optLong("now", System.currentTimeMillis())
            val isSelf = userId == UserMap.currentUid
            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return userHomeObj

            // 2. 自己的能量不受缓存限制，好友的能量检查缓存避免重复处理
            if (!isSelf && !userId.isNullOrEmpty() && processedUsersCache.contains(userId)) {
                return userHomeObj
            }

            // 标记用户为已处理（无论是否成功收取能量）
            if (!isSelf && !userId.isNullOrEmpty()) {
                processedUsersCache.add(userId)
            }
            val userName = getAndCacheUserName(userId, userHomeObj, fromTag)

            // 3. 判断是否允许收取能量 (开关关闭 或 在黑名单中)
            if (collectEnergy?.value != true || jsonCollectMap.contains(userId)) {
                Log.forest("[$userName] 不允许收取能量，跳过")
                return userHomeObj
            }

            // 4. 获取所有可收集的能量球 (extractBubbleInfo 内部已包含"收自己阈值"的逻辑)
            val availableBubbles: MutableList<Long> = ArrayList()
            extractBubbleInfo(userHomeObj, serverTime, availableBubbles, userId)

            if (availableBubbles.isEmpty()) {
                // 记录空森林的时间戳，避免本轮重复检查
                if (!userId.isNullOrEmpty()) {
                    emptyForestCache[userId] = System.currentTimeMillis()
                }
                return userHomeObj
            }

            // 5. 检查是否有能量罩或炸弹卡保护
            var hasProtection = false
            if (!isSelf) {
                // 检查保护罩
                if (hasShield(userHomeObj, serverTime)) {
                    hasProtection = true
                    Log.forest("[$userName]被能量罩❤️保护着哟，跳过收取")
                }

                // 仅按本次实际可收的能量球判断是否放宽炸弹卡阈值，避免等待中的大球误触发。
                if (!hasProtection && hasBombCard(userHomeObj, serverTime)) {
                    var bypassBomb = false
                    val bombLimit = collectBombEnergyLimit?.value ?: 0

                    if (bombLimit > 0) {
                        val availableBubbleIdSet = availableBubbles.toHashSet()
                        val bubbles = userHomeObj.optJSONArray("bubbles")
                        if (bubbles != null) {
                            for (i in 0 until bubbles.length()) {
                                val bubble = bubbles.getJSONObject(i)
                                val bubbleId = bubble.optLong("id")
                                if (!availableBubbleIdSet.contains(bubbleId)) {
                                    continue
                                }
                                val energy = bubble.optInt("fullEnergy", 0)
                                if (energy >= bombLimit) {
                                    bypassBomb = true
                                    Log.forest("[$userName] 发现大能量球($energy g) >= 炸弹阈值($bombLimit g)，无视炸弹卡强行收取！💥")
                                    break
                                }
                            }
                        }
                    }

                    if (!bypassBomb) {
                        hasProtection = true
                        Log.forest("[$userName]开着炸弹卡💣，跳过收取")
                    }
                }
            }

            // 6. 只有没有保护(或无视保护)时才收集当前可用能量
            if (!hasProtection) {
                collectVivaEnergy(userId, userHomeObj, availableBubbles, fromTag, rpcSource = rpcSource)
            }

            return userHomeObj
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "collectUserEnergy JSON解析错误", e)
            return null
        } catch (e: NullPointerException) {
            Log.printStackTrace(TAG, "collectUserEnergy 空指针异常", e)
            return null
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "collectUserEnergy 出现异常", t)
            return null
        }
    }

    /**
     * 检查保护罩是否覆盖能量成熟期
     *
     * @param userHomeObj 用户主页对象
     * @param produceTime 能量成熟时间
     * @param serverTime 服务器时间
     * @return true表示应该跳过蹲点（保护罩覆盖），false表示可以蹲点
     */
    private fun shouldSkipWaitingTaskDueToProtection(
        userHomeObj: JSONObject,
        produceTime: Long,
        serverTime: Long
    ): Boolean {
        val shieldEndTime = ForestUtil.getShieldEndTime(userHomeObj)
        val bombEndTime = ForestUtil.getBombCardEndTime(userHomeObj)
        val protectionEndTime = maxOf(shieldEndTime, bombEndTime)
        return protectionEndTime > produceTime
    }

    /**
     * 自家森林能量球的唯一策略判定入口；海洋返回的森林能量球也必须复用此规则。
     */
    internal fun shouldCollectSelfBubble(bubbleCount: Int): Boolean {
        if(collectEnergy?.value != true){
            return false;
        }
        val type = collectSelfEnergyType?.value ?: CollectSelfType.ALL
        val threshold = collectSelfEnergyThreshold?.value ?: 0

        return when (type) {
            CollectSelfType.OVER_THRESHOLD -> bubbleCount >= threshold
            CollectSelfType.BELOW_THRESHOLD -> bubbleCount < threshold
            else -> true
        }
    }

    /**
     * 提取能量球状态
     *
     * @param userHomeObj      用户主页的JSON对象
     * @param serverTime       服务器时间
     * @param availableBubbles 可收集的能量球ID列表
     * @param userId           用户ID
     * @throws JSONException JSON解析异常
     */
    @Throws(JSONException::class)
    private fun extractBubbleInfo(
        userHomeObj: JSONObject,
        serverTime: Long,
        availableBubbles: MutableList<Long>,
        userId: String?,
        collectWaitingTasks: Boolean = true,
        logSummary: Boolean = true
    ) {
        // 1. 获取能量球数组（兼容组队模式）
        val jaBubbles = if (isTeam(userHomeObj)) {
            userHomeObj.optJSONObject("teamHomeResult")
                ?.optJSONObject("mainMember")
                ?.optJSONArray("bubbles")
        } else {
            userHomeObj.optJSONArray("bubbles")
        } ?: JSONArray()

        if (jaBubbles.length() == 0) return

        // 2. 获取用户名（用于日志）
        val userName = getAndCacheUserName(userId, userHomeObj, null)
        var waitingBubblesCount = 0

        // 3. 保护罩/炸弹卡日志记录（仅针对好友，仅做显示，实际拦截在collectEnergy）
        val isSelf = selfId == userId
        var protectionLog = ""
        if (!isSelf) {
            val shieldEndTime = ForestUtil.getShieldEndTime(userHomeObj)
            val bombEndTime = ForestUtil.getBombCardEndTime(userHomeObj)
            val hasShield = shieldEndTime > serverTime
            val hasBomb = bombEndTime > serverTime
            if (hasShield || hasBomb) {
                if (hasShield) {
                    val remainingTime = formatTimeDifference(shieldEndTime - serverTime)
                    protectionLog += " 保护罩剩余: $remainingTime. "
                }
                if (hasBomb) {
                    val remainingTime = formatTimeDifference(bombEndTime - serverTime)
                    protectionLog += " 炸弹卡剩余: $remainingTime."
                }
            }
        }

        // 4. 遍历能量球
        for (i in 0..<jaBubbles.length()) {
            val bubble = jaBubbles.getJSONObject(i)
            val bubbleId = bubble.getLong("id")
            val statusStr = bubble.getString("collectStatus")
            val status = CollectStatus.valueOf(statusStr)
            val bubbleCount = bubble.getInt("fullEnergy")

            when (status) {
                CollectStatus.AVAILABLE -> {
                    if (isSelf) {
                        if (shouldCollectSelfBubble(bubbleCount)) {
                            availableBubbles.add(bubbleId)
                        }
                    } else {
                        // 好友的能量直接添加，不进行阈值判断
                        availableBubbles.add(bubbleId)
                    }
                }

                CollectStatus.WAITING -> {
                    if (!collectWaitingTasks) {
                        continue
                    }
                    if (bubbleCount <= 0) {
                        Log.forest("跳过数量为[$bubbleId]的等待能量球的蹲点任务")
                        continue
                    }

                    if (isSelf) {
                        if (!shouldCollectSelfBubble(bubbleCount)) {
                            continue
                        }
                    }

                    // 等待成熟的能量球，添加到蹲点队列
                    val produceTime = bubble.optLong("produceTime", 0L)
                    if (produceTime > 0 && produceTime > serverTime) {
                        // 检查保护罩时间（仅好友）：如果保护罩覆盖整个成熟期，跳过蹲点
                        // 自己的账号：无论是否有保护罩都要添加蹲点（到时间后直接收取）
                        if (!isSelf && shouldSkipWaitingTaskDueToProtection(userHomeObj, produceTime, serverTime)) {
                            val shieldEndTime = ForestUtil.getShieldEndTime(userHomeObj)
                            val bombEndTime = ForestUtil.getBombCardEndTime(userHomeObj)
                            val protectionEndTime = maxOf(shieldEndTime, bombEndTime)
                            val remainingHours = (protectionEndTime - serverTime) / (1000 * 60 * 60)
                            Log.forest("⏭️ 跳过好友蹲点[$userName]球[$bubbleId]：保护罩覆盖整个成熟期(保护还剩${remainingHours}h，能量${TimeUtil.getCommonDate(produceTime)}成熟)"
                            )
                            continue
                        }

                        val safeUserId = userId ?: ""
                        if (EnergyWaitingManager.hasWaitingTask(safeUserId, bubbleId, produceTime)) {
                            continue
                        }

                        waitingBubblesCount++
                        // 添加蹲点任务
                        EnergyWaitingManager.addWaitingTask(
                            userId = safeUserId,
                            userName = userName ?: "未知用户",
                            bubbleId = bubbleId,
                            produceTime = produceTime,
                            fromTag = "蹲点收取"
                        )
                        Log.forest("添加蹲点: [$userName] 能量球[$bubbleId] 将在[${TimeUtil.getCommonDate(produceTime)}]成熟$protectionLog"
                        )
                    }
                }

                else -> {
                    // 其他状态（INSUFFICIENT, ROBBED等）跳过
                    continue
                }
            }
        }

        // 5. 打印调试信息
        // 只有当有可收取的球，或者有等待的球时才打印，避免刷屏
        if (logSummary && (availableBubbles.isNotEmpty() || waitingBubblesCount > 0)) {
            Log.forest("[$userName] 可收集能量球: ${availableBubbles.size}个")
            if (waitingBubblesCount > 0) {
                Log.forest("[$userName] 等待成熟能量球: ${waitingBubblesCount}个")
            }
        }
    }

    /**
     * 批量或逐一收取能量
     *
     * @param userId      用户ID
     * @param userHomeObj 用户主页的JSON对象
     * @param bubbleIds   能量球ID列表
     * @param fromTag     收取来源标识
     */
    private data class CollectVivaResult(
        val failedBubbleIds: Set<Long>,
        val allFailedBubblesExpired: Boolean
    )

    /**
     * 收取活力能量
     * @param userId 用户ID
     * @param userHomeObj 用户主页对象
     * @param bubbleIds 能量球ID列表
     * @param fromTag 来源标识
     * @param skipPropCheck 是否跳过道具检查（用于蹲点收取快速通道）
     */
    @Throws(JSONException::class)
    private fun collectVivaEnergy(
        userId: String?,
        userHomeObj: JSONObject?,
        bubbleIds: MutableList<Long>,
        fromTag: String?,
        skipPropCheck: Boolean = false,
        rpcSource: String? = null
    ): CollectVivaResult {
        val bizType = "GREEN"
        val failedBubbleIds = linkedSetOf<Long>()
        val safeUserId = userId ?: return CollectVivaResult(emptySet(), false)
        if (bubbleIds.isEmpty()) return CollectVivaResult(emptySet(), false)
        var allFailedBubblesExpired = true
        val isBatchCollect = shouldUseBatchRobEnergyOnForestHomePage(fromTag, bubbleIds.size)
        if (isBatchCollect) {
            var i = 0
            while (i < bubbleIds.size) {
                val subList: MutableList<Long> =
                    bubbleIds.subList(i, min(i + MAX_BATCH_SIZE, bubbleIds.size))
                val collectEnergyEntity = CollectEnergyEntity(
                    userId = safeUserId,
                    userHome = userHomeObj,
                    rpcEntity = AntForestRpcCall.batchEnergyRpcEntity(bizType, safeUserId, subList, rpcSource),
                    fromTag = fromTag,
                    skipPropCheck = skipPropCheck,
                    bizType = bizType,
                    rpcSource = rpcSource
                )
                collectEnergy(collectEnergyEntity)
                failedBubbleIds.addAll(collectEnergyEntity.failedBubbleIds)
                if (collectEnergyEntity.failedBubbleIds.isNotEmpty()) {
                    allFailedBubblesExpired = allFailedBubblesExpired && collectEnergyEntity.areAllFailedBubblesExpired()
                }
                i += MAX_BATCH_SIZE
            }
        } else {
            for (id in bubbleIds) {
                val collectEnergyEntity = CollectEnergyEntity(
                    userId = safeUserId,
                    userHome = userHomeObj,
                    rpcEntity = AntForestRpcCall.energyRpcEntity(bizType, safeUserId, id, rpcSource),
                    fromTag = fromTag,
                    skipPropCheck = skipPropCheck,
                    bizType = bizType,
                    rpcSource = rpcSource
                )
                collectEnergy(collectEnergyEntity)
                failedBubbleIds.addAll(collectEnergyEntity.failedBubbleIds)
                if (collectEnergyEntity.failedBubbleIds.isNotEmpty()) {
                    allFailedBubblesExpired = allFailedBubblesExpired && collectEnergyEntity.areAllFailedBubblesExpired()
                }
            }
        }
        return CollectVivaResult(
            failedBubbleIds = failedBubbleIds,
            allFailedBubblesExpired = failedBubbleIds.isNotEmpty() && allFailedBubblesExpired
        )
    }

    // “一键收取”配置只对应好友/PK 好友主页的批量按钮语义，不能外溢到找能量或蹲点链路。
    private fun shouldUseBatchRobEnergyOnForestHomePage(fromTag: String?, bubbleCount: Int): Boolean {
        if (batchRobEnergy?.value != true || bubbleCount <= 1) {
            return false
        }
        return when (fromTag) {
            "friend", "pk" -> true
            else -> false
        }
    }

    /**
     * 函数式接口，用于提供RPC调用
     */
    private fun interface RpcSupplier<T> {
        @Throws(Exception::class)
        fun get(): T?
    }

    /**
     * 函数式接口，用于对JSON对象进行断言
     */
    private fun interface JsonPredicate<T> {
        @Throws(Exception::class)
        fun test(t: T?): Boolean
    }

    /**
     * 协程版本的排行榜收取方法
     */

    private suspend fun collectRankingsCoroutine(
        rankingName: String?,
        rpcCall: RpcSupplier<String?>,
        jsonArrayKey: String?,
        flag: String,
        preCondition: JsonPredicate<JSONObject?>?
    ) = withContext(Dispatchers.Default) {
        try {
            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return@withContext
            Log.forest("开始处理$rankingName...")
            val tc = TimeCounter(TAG)
            var rankingObject: JSONObject? = null
            for (i in 0..2) {
                var response: String? = null
                try {
                    response = rpcCall.get()
                    if (response != null && !response.isEmpty()) {
                        rankingObject = JSONObject(response)
                        break
                    }
                } catch (e: Exception) {
                    Log.printStackTrace(
                        TAG,
                        "collectRankings $rankingName, response: $response",
                        e
                    )
                }
                if (i < 2) {
                    Log.forest("获取" + rankingName + "失败，准备重试")
                }
            }

            if (rankingObject == null) {
                Log.error(TAG, "获取" + rankingName + "失败")
                return@withContext
            }
            if (!ResChecker.checkRes(TAG, "获取" + rankingName + "失败:", rankingObject)) {
                Log.error(
                    TAG,
                    "获取" + rankingName + "失败: " + rankingObject.optString("resultDesc")
                )
                return@withContext
            }
            val totalDatas = rankingObject.optJSONArray(jsonArrayKey)
            if (totalDatas == null) {
                Log.forest(rankingName + "数据为空，跳过处理。")
                return@withContext
            }
            Log.forest("成功获取" + rankingName + "数据，共发现" + totalDatas.length() + "位好友。"
            )
            tc.countDebug("获取$rankingName")
            if (preCondition != null && !preCondition.test(rankingObject)) {
                return@withContext
            }
            val candidateIds = linkedSetOf<String>()
            for (pos in 0 until totalDatas.length()) {
                val userId = totalDatas.getJSONObject(pos).getString("userId")
                if (userId.isNotBlank() && userId != selfId) {
                    candidateIds.add(userId)
                }
            }
            val knownFriends = mutableMapOf<String, JSONObject>()
            val friendRanking = rankingObject.optJSONArray("friendRanking")
            if (friendRanking != null) {
                for (index in 0 until friendRanking.length()) {
                    val friend = friendRanking.optJSONObject(index) ?: continue
                    val userId = friend.optString("userId")
                    if (userId.isBlank() || userId == selfId) continue
                    candidateIds.add(userId)
                    // 普通榜复用首屏详情；PK榜仍通过原有接口补全。
                    if (flag != "pk") {
                        knownFriends[userId] = friend
                    }
                }
            }

            // 全量随机后再分批，首屏好友不再固定先执行。
            val batches = candidateIds.shuffled().chunked(20)
            Log.forest("🌟 处理所有好友：${rankingName}共${candidateIds.size}位好友，共${batches.size}批")
            for ((index, batch) in batches.withIndex()) {
                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
                if (!isActive) {
                    Log.forest("协程被取消，停止处理${rankingName}批次")
                    return@withContext
                }
                val currentBatchNum = index + 1
                // 串行执行批次，保留批次内原有并发控制。
                Log.forest("[批次$currentBatchNum/${batches.size}] 开始处理...")
                try {
                    processFriendsEnergyCoroutine(
                        batch.toMutableList(), flag, "批次$currentBatchNum", knownFriends
                    )
                    Log.forest("[批次$currentBatchNum/${batches.size}] 处理完成")
                } catch (e: CancellationException) {
                    Log.forest("[批次$currentBatchNum/${batches.size}] 被取消")
                    throw e
                }
            }
            tc.countDebug("分批处理" + rankingName + "其他好友")
            Log.forest("收取" + rankingName + "能量完成！")
        } catch (e: CancellationException) {
            // 协程被取消是正常行为，不记录错误日志
            Log.forest("处理" + rankingName + "时协程被取消")
            throw e // 重新抛出，让协程系统处理
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectRankings 异常", e)
        }
    }

    /**
     * 协程版本：收取PK好友能量
     */
    internal suspend fun collectPKEnergyCoroutine() {
        if (!isCollectEnergyEnabled() || pkEnergy?.value != true) {
            Log.forest("收集能量或PK榜收取未开启，跳过PK排行榜扫描")
            return
        }
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_PK_SKIP_TODAY)) {
            Log.forest("PK排行榜：今日已标记跳过")
            return
        }

        collectRankingsCoroutine(
            "PK排行榜",
            { AntForestRpcCall.queryTopEnergyChallengeRanking() },
            "totalData",
            "pk",
            JsonPredicate { pkObject: JSONObject? ->
                val memberStatus = pkObject?.optString("rankMemberStatus").orEmpty()
                if (memberStatus == "JOIN") {
                    return@JsonPredicate true
                }
                if (memberStatus.isBlank()) {
                    Log.forest("PK排行榜状态为空，暂不写入今日跳过标记")
                    return@JsonPredicate false
                }
                Log.forest("未加入PK排行榜/赛季未开启[$memberStatus]，今日跳过PK补全以避免风控")
                Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_PK_SKIP_TODAY)
                false
            }
        )
    }

    /**
     * 使用找能量功能收取好友能量（协程版本）
     * 这是一个更高效的收取方式，可以直接找到有能量的好友
     */
    /**
     * 使用找能量功能收取好友能量（协程版本 - 修正版）
     * 逻辑：服务器自动轮询，返回空 friendId 代表无更多目标
     */
    internal fun collectEnergyByTakeLook(source: String? = null): JSONObject? {
        if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return null
        if (!isCollectEnergyEnabled()) {
            Log.forest("收集能量开关关闭，跳过找能量接口")
            return null
        }

        // 1. 冷却检查
        val currentTime = System.currentTimeMillis()
        if (currentTime < nextTakeLookTime) {
            val remaining = (nextTakeLookTime - currentTime) / 1000
            Log.forest("找能量冷却中，等待 ${remaining / 60}分${remaining % 60}秒")
            return null
        }

        val tc = TimeCounter(TAG)
        var foundCount = 0
        val maxAttempts = TAKE_LOOK_MAX_ATTEMPTS
        var consecutiveEmpty = 0
        var shouldCooldown = false
        var firstTakeLook = true
        var firstTakeLookExposedUserId = ""
        var feedsId = ""
        val resolvedTakeLookSource = source?.takeIf { it.isNotBlank() }
            ?: AntForestRpcCall.defaultTakeLookSource()
        var takeLookSessionStarted = false
        var takeLookEndRequested = false
        var takeLookEndPayload: JSONObject? = null

        // 本地去重集合：防止单次运行中服务器重复返回同一个有保护罩的人
        val visitedInSession = mutableSetOf<String>()

        Log.forest("开始找能量 (服务器自动轮询)")

        fun requestTakeLookEndIfNeeded(): JSONObject? {
            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return null
            if (takeLookEndRequested) {
                return takeLookEndPayload
            }
            takeLookEndRequested = true
            takeLookEndPayload = queryTakeLookEndPayload(resolvedTakeLookSource)
            return takeLookEndPayload
        }

        fun extractTakeLookExposeFriendId(combineBizObj: JSONObject): String? {
            val rootFriendId = combineBizObj
                .optJSONObject("combineHandlerVOMap")
                ?.optJSONObject("takeLookExpose")
                ?.optString("friendUserId")
                ?.takeIf { it.isNotBlank() }
            if (!rootFriendId.isNullOrBlank()) return rootFriendId

            return combineBizObj
                .optJSONObject("resData")
                ?.optJSONObject("combineHandlerVOMap")
                ?.optJSONObject("takeLookExpose")
                ?.optString("friendUserId")
                ?.takeIf { it.isNotBlank() }
        }

        try {
            try {
                val combineBizResult = AntForestRpcCall.queryTakeLookCombineBiz(
                    buildTakeLookSkipUsers(),
                    source,
                    takeLookExposedTimes = 0,
                    takeLookExposed = false
                )
                if (combineBizResult.isNotBlank()) {
                    val combineBizObj = JSONObject(combineBizResult)
                    if (combineBizObj.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) {
                        TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                        TaskExecutionReport.current()?.recordException()
                        Log.error(TAG, "找能量预曝光受限，停止当前好友/PK/浇水链路: $combineBizObj")
                        return null
                    }
                    val exposedFriendId = extractTakeLookExposeFriendId(combineBizObj)
                    if (!exposedFriendId.isNullOrBlank()) {
                        firstTakeLookExposedUserId = exposedFriendId
                        Log.forest("找能量预曝光目标已更新")
                    }
                }
            } catch (e: Exception) {
                Log.printStackTrace(TAG, "找能量预曝光接口异常", e)
            }

            loop@ for (attempt in 1..maxAttempts) {
                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break@loop
                // A. 调用接口
                val takeLookStartedThisRound = firstTakeLook
                val takeLookResult = try {
                    takeLookSessionStarted = true
                    val resStr = AntForestRpcCall.takeLookForFeeds(
                        skipUsers = buildTakeLookSkipUsers(),
                        visitedUserIds = JSONArray(visitedInSession.toList()),
                        feedsId = feedsId,
                        source = resolvedTakeLookSource,
                        exposedUserId = if (takeLookStartedThisRound) firstTakeLookExposedUserId else "",
                    )
                    firstTakeLook = false
                    JSONObject(resStr).let { it.optJSONObject("resData") ?: it }
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, "找能量接口异常", e)
                    shouldCooldown = true
                    break@loop
                }

                if (takeLookResult.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) {
                    TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                    TaskExecutionReport.current()?.recordException()
                    Log.error(TAG, "找能量受限，停止当前好友/PK/浇水链路: $takeLookResult")
                    break@loop
                }
                // B. 检查接口返回是否成功
                if (!ResChecker.checkRes("$TAG 接口业务失败:", takeLookResult)) {
                    break@loop
                }

                feedsId = takeLookResult.optString("feedsId").ifBlank { feedsId }
                val takeLookEnded = takeLookResult.optBoolean("takeLookEnd", false)
                val friendId = takeLookResult.optString("friendId")
                val feedsType = takeLookResult.optString("feedsType")
                if (feedsType != "FRIEND") {
                    Log.forest("找能量返回非好友推荐[$feedsType]，结束")
                    if (!takeLookEnded) {
                        requestTakeLookEndIfNeeded()
                    }
                    break@loop
                }
                if (friendId.isBlank()) {
                    Log.forest("找能量返回[$feedsType]无有效好友，结束")
                    if (!takeLookEnded) {
                        requestTakeLookEndIfNeeded()
                    }
                    break@loop
                }

                // D. 排除自己
                if (friendId == selfId) {
                    Log.forest("发现自己，跳过")
                    if (takeLookEnded) {
                        Log.forest("找能量已达到官方结束状态，结束")
                        break@loop
                    }
                    consecutiveEmpty++ // 某种意义上也是无效结果
                    continue@loop
                }

                // E. 本地重复检查 (防止死循环刷同一个有盾的人)
                val fromAct = if (takeLookStartedThisRound) "TAKE_LOOK" else "TAKE_LOOK_FRIEND"
                if (visitedInSession.contains(friendId)) {
                    Log.forest("本次已检查过用户($friendId)，跳过")
                    if (takeLookEnded) {
                        Log.forest("找能量已达到官方结束状态，结束")
                        break@loop
                    }
                    consecutiveEmpty++
                    if (consecutiveEmpty >= 3) break@loop // 如果一直重复返回已访问的人，也没必要继续了
                    continue@loop
                }

                // 标记已访问
                visitedInSession.add(friendId)

                if (processedUsersCache.contains(friendId)) {
                    consecutiveEmpty++
                    Log.forest("本轮已处理用户($friendId)，跳过")
                    if (takeLookEnded) {
                        Log.forest("找能量已达到官方结束状态，结束")
                        break@loop
                    }
                    continue@loop
                }

                // F. 检查全局黑名单 (如之前炸弹被记录的人)
                if (skipUsersCache.containsKey(friendId)) {
                    processedUsersCache.add(friendId)
                    consecutiveEmpty++
                    Log.forest("找能量返回已跳过用户($friendId)，跳过")
                    if (takeLookEnded) {
                        Log.forest("找能量已达到官方结束状态，结束")
                        break@loop
                    }
                    continue@loop
                }
                // G. 查询主页详情
                val friendHomeObj = queryTakeLookFriendHome(friendId, resolvedTakeLookSource, fromAct)
                if (friendHomeObj == null) {
                    if (takeLookEnded) {
                        Log.forest("找能量已达到官方结束状态，结束")
                        break@loop
                    }
                    continue@loop
                }

                // H. 检查保护罩/炸弹
                val now = System.currentTimeMillis()
                val hasShield = hasShield(friendHomeObj, now)
                val hasBomb = hasBombCard(friendHomeObj, now)

                if (hasShield || hasBomb) {
                    val friendName = UserMap.getMaskName(friendId) ?: "未知好友"
                    val type = if (hasShield) "保护罩" else "炸弹卡"
                    Log.forest("发现[$friendName]有$type，跳过")
                    // 记录到全局缓存，防止下次运行再次浪费时间查询
                    addToSkipUsers(friendId)
                    processedUsersCache.add(friendId)
                    // 后续推荐请求携带 skipUsers 和 visitedUserIds，排行榜沿用本轮已处理记录。
                } else {
                    // I. 收取能量
                    collectEnergy(friendId, friendHomeObj, "takeLook", rpcSource = resolvedTakeLookSource)
                    handleFriendExtraBenefits(friendId, friendHomeObj)
                    foundCount++
                    consecutiveEmpty = 0 // 重置空计数

                }
                if (hasShield || hasBomb) {
                    handleFriendExtraBenefits(friendId, friendHomeObj)
                }
                if (takeLookEnded) {
                    Log.forest("找能量已处理官方结束前最后一个目标，结束")
                    break@loop
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "找能量流程异常", e)
        } finally {
            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() != true) {
                if (takeLookSessionStarted && !takeLookEndRequested) {
                    takeLookEndPayload = requestTakeLookEndIfNeeded()
                }
                if (takeLookEndPayload != null) {
                    processTakeLookEndTaskList(resolvedTakeLookSource, takeLookEndPayload)
                }
            }
            // 逻辑结束后的状态处理
            if (shouldCooldown) {
                nextTakeLookTime = System.currentTimeMillis() + TAKE_LOOK_COOLDOWN_MS
            } else {
                // 正常结束，下次可立即执行（或者根据需求设置一个小间隔）
                nextTakeLookTime = 0
            }
            val msg = "找能量结束，本次收取: $foundCount 个"
            Log.forest(msg)
            tc.countDebug(msg)
        }
        return takeLookEndPayload
    }

    /**
     * 将用户添加到跳过列表（内存缓存）
     *
     * @param userId 用户ID
     */
    private fun addToSkipUsers(userId: String?) {
        try {
            if (!userId.isNullOrEmpty()) {
                skipUsersCache[userId] = "baohuzhao"
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "添加跳过用户失败", e)
        }
    }

    private fun buildTakeLookSkipUsers(): JSONObject {
        val skipUsers = JSONObject()
        try {
            skipUsersCache.forEach { (userId, reason) ->
                if (userId.isNotBlank()) {
                    skipUsers.put(userId, reason)
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "构建找能量跳过用户失败", e)
        }
        return skipUsers
    }

    private fun queryTakeLookFriendHome(
        userId: String,
        source: String? = null,
        fromAct: String = "TAKE_LOOK_FRIEND"
    ): JSONObject? {
        return queryFriendHome(userId, fromAct, source = source, fallbackFromAct = "PKContest")
    }

    /**
     * 协程版本：收取好友能量
     */
    internal suspend fun collectFriendEnergyCoroutine() {
        if (!hasFriendRankingWorkEnabled()) {
            Log.forest("收能量和复活能量均未开启，跳过好友主页扫描")
            return
        }
        collectRankingsCoroutine(
            "好友排行榜",
            { AntForestRpcCall.queryFriendsEnergyRanking() },
            "totalDatas",
            "普通好友",
            null
        )
    }

    /**
     * 统一的协程批量好友处理方法
     *
     * @param friendSource 好友数据源，可以是：
     *   - JSONArray: 直接的好友列表
     *   - MutableList<String?>: 用户ID列表，需要通过API获取
     * @param flag 标记（空字符串=普通好友，"pk"=PK好友）
     * @param sourceName 数据源名称（用于日志）
     */
    private suspend fun processFriendsEnergyCoroutine(
        friendSource: Any,
        flag: String,
        sourceName: String = "好友",
        knownFriends: Map<String, JSONObject> = emptyMap()
    ) = withContext(Dispatchers.Default) {
        try {
            if (errorWait) return@withContext

            val friendList: JSONArray? = when (friendSource) {
                is JSONArray -> {
                    // 直接的好友列表
                    friendSource
                }

                is MutableList<*> -> {
                    // 用户ID列表，需要通过API获取详细信息
                    @Suppress("UNCHECKED_CAST")
                    val userIds = friendSource as MutableList<String?>
                    val friendsById = knownFriends.toMutableMap()
                    val missingIds = userIds.filterNot { it != null && friendsById.containsKey(it) }
                    if (missingIds.isNotEmpty()) {
                        val jsonStr = if (flag == "pk") {
                            AntForestRpcCall.fillUserRobFlag(JSONArray(missingIds), true)
                        } else {
                            AntForestRpcCall.fillUserRobFlag(JSONArray(missingIds))
                        }
                        val batchObj = JSONObject(jsonStr)
                        val returnedFriends = batchObj.optJSONArray("friendRanking")
                        if (returnedFriends != null) {
                            for (index in 0 until returnedFriends.length()) {
                                val friend = returnedFriends.getJSONObject(index)
                                friendsById[friend.optString("userId")] = friend
                            }
                        }
                    }
                    // 服务端返回顺序不作为执行顺序，按本轮随机队列重建。
                    JSONArray(userIds.mapNotNull { userId -> userId?.let { friendsById[it] } })
                }

                else -> {
                    Log.error(TAG, "不支持的好友数据源类型: ${friendSource.javaClass.simpleName}")
                    return@withContext
                }
            }

            if (friendList == null) {
                Log.forest("${sourceName}数据为空，跳过处理")
                return@withContext
            }

            if (friendList.length() == 0) {
                Log.forest("${sourceName}列表为空，跳过处理")
                return@withContext
            }

            // 先收集并显示所有好友名单
            val friendNames = mutableListOf<String>()
            for (i in 0..<friendList.length()) {
                val friendObj = friendList.getJSONObject(i)
                val userId = friendObj.optString("userId", "")
                val displayName = friendObj.optString("displayName", UserMap.getMaskName(userId) ?: userId)
                friendNames.add(displayName)
            }

            Log.forest("📋 开始处理${friendList.length()}个${sourceName}（并发数:$friendProcessConcurrencyInt）")
            Log.forest("👥 ${friendNames.joinToString(" | ")}")
            val startTime = System.currentTimeMillis()

            // 使用协程并发处理每个好友（带并发控制）
            val friendJobs = mutableListOf<Deferred<Unit>>()
            for (i in 0..<friendList.length()) {
                val friendObj = friendList.getJSONObject(i)
                val job = async {
                    concurrencyLimiter.acquire()
                    try {
                        // 直接调用内部方法，减少一层包装以提高性能
                        processEnergyInternal(friendObj, flag)
                    } catch (e: Exception) {
                        Log.printStackTrace(TAG, "处理好友异常", e)
                    } finally {
                        concurrencyLimiter.release()
                    }
                }
                friendJobs.add(job)
            }

            // 等待所有好友处理完成
            friendJobs.awaitAll()
            val elapsed = System.currentTimeMillis() - startTime
            Log.forest("✅ ${sourceName}处理完成，耗时${elapsed}ms，平均${elapsed / friendList.length()}ms/人")

        } catch (e: CancellationException) {
            // 协程被取消是正常行为，不记录错误日志
            Log.forest("处理${sourceName}时协程被取消")
            throw e // 重新抛出，让协程系统处理
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "解析${sourceName}数据失败", e)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "处理${sourceName}出错", e)
        }
    }

    /**
     * 处理单个好友的核心逻辑（无锁）
     *
     * @param obj  好友/PK好友 的JSON对象
     * @param flag 标记是普通好友还是PK好友
     */
    @Throws(Exception::class)
    private fun processEnergyInternal(obj: JSONObject, flag: String?) {
        if (errorWait || TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return
        val userId = FriendGuard.normalizeUserId(obj.optString("userId"))
        val isPk = "pk" == flag
        val sceneName = if (isPk) "PK好友收能量" else "好友收能量"
        if (userId == null) {
            Log.record(TAG, "$sceneName 跳过：userId为空")
            return
        }
        if (isPk) {
            if (FriendGuard.isSelf(userId)) {
                Log.record(TAG, "$sceneName 跳过自己账号[$userId]")
                return
            }
        } else if (FriendGuard.shouldSkipFriend(userId, TAG, sceneName)) {
            return
        }
        // 检查是否在"手速太快"冷却期
        if (ForestUtil.isUserInFrequencyCooldown(userId)) {
            return  // 跳过处理
        }
        var userName = obj.optString("displayName", UserMap.getMaskName(userId) ?: userId)
        val shouldQueryForProtect = !handledProtectUsers.contains(userId) && canTryRebornProtectNow(userId)
        if (emptyForestCache.containsKey(userId) && !shouldQueryForProtect) {
            return
        }

        if (isPk) {
            userName = "PK榜好友|$userName"
        }
        //  Log.forest("  processEnergy 开始处理用户: [" + userName + "], 类型: " + (isPk ? "PK" : "普通"));
        if (isPk) {
            val needCollectEnergy = collectEnergy?.value == true && pkEnergy?.value == true
            val shouldQueryForEnergy = needCollectEnergy && !processedUsersCache.contains(userId)
            if (!shouldQueryForEnergy && !shouldQueryForProtect) return
            Log.forest("  正在查询PK好友 [$userName$userId] 的主页...")
            val home = queryFriendHome(userId, "PKContest")
            val userHomeObj = if (shouldQueryForEnergy) collectEnergy(userId, home, "pk") else home
            handleFriendExtraBenefits(userId, userHomeObj)
        } else { // 普通好友
            val needCollectEnergy = collectEnergy?.value == true && !jsonCollectMap.contains(userId)
            val energyAlreadyProcessed = processedUsersCache.contains(userId)
            val shouldQueryForEnergy = needCollectEnergy && !energyAlreadyProcessed
            if (!shouldQueryForEnergy && !shouldQueryForProtect) return
            val home = queryFriendHome(userId, null)
            val userHomeObj = if (shouldQueryForEnergy) collectEnergy(userId, home, "friend") else home
            handleFriendExtraBenefits(userId, userHomeObj)
        }
    }

    private fun isIsProtected(userId: String?): Boolean {
        if (userId.isNullOrEmpty()) return false
        val type = helpFriendCollectType?.value ?: HelpFriendCollectType.NONE
        if (type == HelpFriendCollectType.NONE) return false

        val selected = helpFriendCollectList?.contains(userId) == true
        return when (type) {
            HelpFriendCollectType.HELP -> selected
            HelpFriendCollectType.EXCLUDE -> !selected
            else -> !selected
        }
    }

    internal fun collectGiftBox(userHomeObj: JSONObject) {
        if (!shouldCollectGiftBoxFromHome(userHomeObj)) return
        try {
            val giftBoxInfo = userHomeObj.optJSONObject("giftBoxInfo")
            val safeUserId = userHomeObj.optJSONObject("userEnergy")?.optString("userId").orEmpty()
                .ifBlank { userHomeObj.optJSONObject("userBaseInfo")?.optString("userId").orEmpty() }
            if (safeUserId.isBlank()) {
                Log.error(TAG, "领取礼盒失败：主页缺少所属用户ID")
                return
            }
            if (giftBoxInfo != null) {
                val giftBoxList = giftBoxInfo.optJSONArray("giftBoxList")
                if (giftBoxList != null && giftBoxList.length() > 0) {
                    for (ii in 0..<giftBoxList.length()) {
                        try {
                            val giftBox = giftBoxList.getJSONObject(ii)
                            val giftBoxId = giftBox.getString("giftBoxId")
                            val title = giftBox.getString("title")
                            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
                            if (!attemptedGiftBoxes.add("$safeUserId:$giftBoxId")) continue
                            val giftBoxResult = JSONObject(
                                if (safeUserId == UserMap.currentUid) {
                                    AntForestRpcCall.collectGiftBox(giftBoxId, safeUserId)
                                } else {
                                    AntForestRpcCall.collectFriendGiftBox(giftBoxId, safeUserId)
                                }
                            )
                            if (!ResChecker.checkRes(TAG, "领取礼盒失败:", giftBoxResult)) {
                                Log.forest(giftBoxResult.getString("resultDesc"))
                                Log.forest(giftBoxResult.toString())
                                continue
                            }
                            val energy = giftBoxResult.optInt("energy", 0)
                            if (energy > 0) {
                                selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                                    Statistics.addData(uid, Statistics.DataType.COLLECTED, energy)
                                    totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                                } ?: run {
                                    totalCollected += energy
                                }
                            }
                            Log.forest("礼盒能量🎁[" + UserMap.getMaskName(safeUserId) + "-" + title + "]#" + energy + "g")
                        } catch (t: Throwable) {
                            Log.printStackTrace(t)
                            break
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    private fun protectFriendEnergy(userHomeObj: JSONObject) {
        try {
            val wateringBubbles = userHomeObj.optJSONArray("wateringBubbles")
            val userEnergy = userHomeObj.optJSONObject("userEnergy")
            val userId =
                if (userEnergy == null) UserMap.currentUid else userEnergy.optString("userId")
            val safeUserId = userId ?: return
            if (!canTryRebornProtectNow(safeUserId)) return
            if (wateringBubbles != null && wateringBubbles.length() > 0) {
                for (j in 0..<wateringBubbles.length()) {
                    try {
                        val wateringBubble = wateringBubbles.getJSONObject(j)
                        if ("fuhuo" != wateringBubble.getString("bizType")) {
                            continue
                        }
                        if (wateringBubble.optJSONObject("extInfo")?.optInt("restTimes", -1) == 0) {
                            markRebornLimitReachedToday()
                            break
                        }
                        if (!wateringBubble.getBoolean("canProtect")) {
                            continue
                        }
                        val fullEnergy = wateringBubble.optInt("fullEnergy", 0)
                        val limit = helpFriendCollectListLimit?.value ?: 0
                        if (fullEnergy < limit) continue
                        if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
                        val joProtect = JSONObject(AntForestRpcCall.protectBubble(safeUserId))
                        val protectResultCode = joProtect.optString("resultCode")
                        val protectResultDesc = joProtect.optString("resultDesc")
                            .ifBlank { joProtect.optString("memo") }
                        if (protectResultCode == "PROTECT_REBORN_TIRED" ||
                            protectResultDesc.contains("复活能量次数已用完")
                        ) {
                            markRebornLimitReachedToday()
                            Log.forest("复活能量今日次数已用完，已记录为当日限制")
                            break
                        }
                        if (!ResChecker.checkRes(TAG, "复活能量失败:", joProtect)) {
                            //Log.forest(joProtect.getString("resultDesc"))
                            //Log.runtime(joProtect.toString())
                            continue
                        }
                        val vitalityAmount = joProtect.optInt("vitalityAmount", 0)
                        val str =
                            "复活能量🚑[" + UserMap.getMaskName(safeUserId) + "-" + fullEnergy + "g]" + (if (vitalityAmount > 0) "#活力值+$vitalityAmount" else "")
                        Log.forest(str)
                        if (fullEnergy > 0) {
                            selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                                Statistics.addData(uid, Statistics.DataType.HELPED, fullEnergy)
                                totalHelpCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.HELPED)
                            } ?: run {
                                totalHelpCollected += fullEnergy
                            }
                        }
                        break
                    } catch (t: Throwable) {
                        Log.printStackTrace(t)
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    private fun shouldCollectGiftBoxFromHome(userHomeObj: JSONObject): Boolean {
        if (collectGiftBox?.value != true) {
            return false
        }
        val userEnergy = userHomeObj.optJSONObject("userEnergy")
        if (userEnergy?.optBoolean("canCollectGiftBox") == true) {
            return true
        }
        val giftBoxList = userHomeObj.optJSONObject("giftBoxInfo")?.optJSONArray("giftBoxList")
        return giftBoxList != null && giftBoxList.length() > 0
    }

    private fun shouldProtectFriendEnergyFromHome(userId: String?, userHomeObj: JSONObject): Boolean {
        if (!canTryRebornProtectNow(userId)) return false

        val limit = helpFriendCollectListLimit?.value ?: 0
        val wateringBubbles = userHomeObj.optJSONArray("wateringBubbles") ?: return false
        for (i in 0 until wateringBubbles.length()) {
            val wateringBubble = wateringBubbles.optJSONObject(i) ?: continue
            if ("fuhuo" != wateringBubble.optString("bizType")) continue

            val restTimes = wateringBubble.optJSONObject("extInfo")?.optInt("restTimes", -1) ?: -1
            if (restTimes == 0) {
                markRebornLimitReachedToday()
                return false
            }

            if (!wateringBubble.optBoolean("canProtect")) continue
            val fullEnergy = wateringBubble.optInt("fullEnergy", 0)
            if (fullEnergy < limit) continue

            return true
        }
        return false
    }

    private fun handleFriendExtraBenefits(userId: String?, userHomeObj: JSONObject?) {
        if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return
        val safeUserId = userId ?: return
        val safeUserHomeObj = userHomeObj ?: return
        if (shouldCollectGiftBoxFromHome(safeUserHomeObj)) {
            collectGiftBox(safeUserHomeObj)
        }
        if (shouldProtectFriendEnergyFromHome(safeUserId, safeUserHomeObj) && handledProtectUsers.add(safeUserId)) {
            protectFriendEnergy(safeUserHomeObj)
        }
    }

    private fun collectEnergy(collectEnergyEntity: CollectEnergyEntity) {
        if (errorWait) {
            Log.forest("异常⌛等待中...不收取能量")
            return
        }
        val runnable = Runnable {
            try {
                val userId = collectEnergyEntity.userId
                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return@Runnable
                val collectAction = "collectEnergy#$userId"
                if (userId != UserMap.currentUid && collectAction in stoppedFriendActions) return@Runnable
                // 从 CollectEnergyEntity 中读取是否跳过道具检查的标记
                val skipPropCheck = collectEnergyEntity.skipPropCheck
                usePropBeforeCollectEnergy(userId, skipPropCheck)
                val rpcEntity = collectEnergyEntity.rpcEntity ?: run {
                    Log.error(TAG, "collectEnergy: rpcEntity is null for userId=$userId")
                    return@Runnable
                }
                val needDouble = collectEnergyEntity.needDouble
                val needRetry = collectEnergyEntity.needRetry
                val tryCount = collectEnergyEntity.addTryCount()
                var collected = 0
                val startTime = collectEnergyQueue.execute {
                    val interval = when {
                        needDouble -> {
                            collectEnergyEntity.unsetNeedDouble()
                            doubleCollectIntervalEntity!!.interval ?: 1000
                        }
                        needRetry -> {
                            collectEnergyEntity.unsetNeedRetry()
                            retryIntervalInt!!
                        }
                        else -> collectIntervalEntity!!.interval ?: 1000
                    }
                    val sleep = interval - (System.currentTimeMillis() - lastCollectEnergyTime)
                    // 补足普通收取、双击或重试各自配置的请求间隔；已耗时会扣除，不再额外整段等待。
                    if (sleep > 0) GlobalThreadPools.sleepCompat(sleep)
                    if (BaseModel.modelSleepTime.isActive(System.currentTimeMillis())) {
                        Log.forest("💤 模块休眠时间【${BaseModel.modelSleepTime.value}】停止发送能量收取请求！")
                        return@execute null
                    }
                    if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return@execute null
                    val startedAt = System.currentTimeMillis()
                    lastCollectEnergyTime = startedAt
                    requestString(rpcEntity, 0, 0)
                    val response = JSONObject(rpcEntity.responseString.orEmpty().ifBlank { "{}" })
                    if (response.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) {
                        TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                        TaskExecutionReport.current()?.recordException()
                        Log.error(TAG, "收取能量受限，停止当前好友/PK/浇水链路: $response")
                    }
                    startedAt
                } ?: return@Runnable
                val spendTime = System.currentTimeMillis() - startTime
                if (balanceNetworkDelay?.value == true) {
                    delayTimeMath.nextInteger((spendTime / 3).toInt())
                }

                val responseString = rpcEntity.responseString.orEmpty()
                val jo = JSONObject(responseString.ifBlank { "{}" })
                val resultCode = jo.optString("resultCode")
                if (!jo.optBoolean("success") && !"SUCCESS".equals(resultCode, ignoreCase = true)) {
                    if (jo.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) return@Runnable
                    if ("TARGET_USER_QUIT_FOREST" == resultCode || resultCode == "FRIEND_NOT_FOREST_USER") {
                        if (userId != UserMap.currentUid && stoppedFriendActions.add(collectAction)) {
                            TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, collectAction, "收取好友能量")
                        }
                        Log.forest("[" + getAndCacheUserName(userId) + "]对方未开通蚂蚁森林，取消重试:" + jo.optString("resultDesc"))
                        return@Runnable
                    }
                    if ("PARAM_ILLEGAL2" == resultCode) {
                        Log.forest("[" + getAndCacheUserName(userId) + "]" + "能量已被收取,取消重试 错误:" + jo.optString("resultDesc"))
                        return@Runnable
                    }
                }
                val retryable = jo.opt("retryable") as? Boolean ?: jo.opt("retriable") as? Boolean
                if (rpcEntity.hasError) {
                    val errorCode = runCatching {
                        val responseObject = rpcEntity.responseObject ?: return@runCatching null
                        responseObject.javaClass.getMethod("getString", String::class.java)
                            .invoke(responseObject, "error") as? String
                    }.getOrNull()
                    if ("1004" == errorCode) {
                        val waitWhenExceptionMs = (BaseModel.waitWhenException.value ?: 0).toLong()
                        if (waitWhenExceptionMs > 0) {
                            val waitTime =
                                System.currentTimeMillis() + waitWhenExceptionMs
                            pauseSelfUntil(waitTime)
                            Log.forest("触发异常,等待至" + TimeUtil.getCommonDate(waitTime))
                            errorWait = true
                            return@Runnable
                        }
                    }
                    if (retryable == false) {
                        Log.error(TAG, "收取能量不可重试: $responseString")
                        return@Runnable
                    }
                    if (tryCount < tryCountInt!!) {
                        collectEnergyEntity.setNeedRetry()
                        collectEnergy(collectEnergyEntity)
                    }
                    return@Runnable
                }

                if (!jo.optBoolean("success") && !"SUCCESS".equals(resultCode, ignoreCase = true)) {
                    // 检测并记录"手速太快"错误
                    if (ForestUtil.checkAndRecordFrequencyError(userId, jo)) {
                        return@Runnable
                    }

                    if (retryable == false) {
                        Log.error(TAG, "收取能量不可重试: $responseString")
                        return@Runnable
                    }
                    Log.forest("[" + getAndCacheUserName(userId) + "]" + jo.optString("resultDesc", ""))
                    if (tryCount < tryCountInt!!) {
                        collectEnergyEntity.setNeedRetry()
                        collectEnergy(collectEnergyEntity)
                    }
                    return@Runnable
                }
                if ("PARTIAL_SUCCESS".equals(resultCode, ignoreCase = true)) {
                    val failedBubbleIds = jo.optJSONArray("failedBubbleIds")
                    if (failedBubbleIds != null && failedBubbleIds.length() > 0) {
                        collectEnergyEntity.recordFailedBubbleIds(failedBubbleIds)
                        collectEnergyEntity.recordFailedBubbleStates(jo)
                        Log.runtime(TAG, "[" + getAndCacheUserName(userId) + "]收取能量部分成功: " + jo.optString("resultDesc") + ", failedBubbleIds=" + failedBubbleIds)
                    }
                }

                // 炸弹卡效果：记录“被炸”掉的能量
                val explodeEnergy = jo.optJSONObject("bombCardEffect")?.optInt("explodeEnergy", 0) ?: 0
                val bombSuffix = if (explodeEnergy > 0) "被炸${explodeEnergy}g" else ""

                // --- 收能量逻辑保持原样 ---
                val jaBubbles = jo.getJSONArray("bubbles")
                val jaBubbleLength = jaBubbles.length()
                if (jaBubbleLength > 1) {
                    val newBubbleIdList = ArrayList<Long>()
                    for (i in 0..<jaBubbleLength) {
                        val bubble = jaBubbles.getJSONObject(i)
                        if (bubble.getBoolean("canBeRobbedAgain")) {
                            newBubbleIdList.add(bubble.getLong("id"))
                        }
                        collected += bubble.getInt("collectedEnergy")
                    }
                    if (collected > 0) {
                        val randomIndex = random.nextInt(emojiList.size)
                        val randomEmoji = emojiList[randomIndex]
                        val collectType = "一键收取️"
                        val str =
                            collectType + randomEmoji + collected + "g[" + getAndCacheUserName(
                                userId
                            ) + "]#" + bombSuffix
                        selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                            Statistics.addData(uid, Statistics.DataType.COLLECTED, collected)
                            totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                        } ?: run {
                            totalCollected += collected
                        }
                        if (needDouble) {
                            Log.forest(str + "耗时[" + spendTime + "]ms[双击]")
                            Toast.show("$str[双击]")
                        } else {
                            Log.forest(str + "耗时[" + spendTime + "]ms")
                            Toast.show(str)
                        }
                    }
                    if (!newBubbleIdList.isEmpty()) {
                        collectEnergyEntity.rpcEntity = AntForestRpcCall.batchEnergyRpcEntity(
                            collectEnergyEntity.bizType,
                            userId,
                            newBubbleIdList,
                            collectEnergyEntity.rpcSource
                        )
                        collectEnergyEntity.setNeedDouble()
                        collectEnergyEntity.resetTryCount()
                        collectEnergy(collectEnergyEntity)
                    }
                } else if (jaBubbleLength == 1) {
                    val bubble = jaBubbles.getJSONObject(0)
                    collected += bubble.getInt("collectedEnergy")
                    if (collected > 0) {
                        val randomIndex = random.nextInt(emojiList.size)
                        val randomEmoji = emojiList[randomIndex]
                        val collectType = when (collectEnergyEntity.fromTag) {
                            "takeLook" -> "找能量收取"
                            "蹲点收取" -> "蹲点收取"
                            else -> "普通收取"
                        }
                        val str =
                            collectType + randomEmoji + collected + "g[" + getAndCacheUserName(
                                userId
                            ) + "]" + if (bombSuffix.isNotEmpty()) "#$bombSuffix" else ""
                        selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                            Statistics.addData(uid, Statistics.DataType.COLLECTED, collected)
                            totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                        } ?: run {
                            totalCollected += collected
                        }
                        if (needDouble) {
                            Log.forest(str + "耗时[" + spendTime + "]ms[双击]")
                            Toast.show("$str[双击]")
                        } else {
                            Log.forest(str + "耗时[" + spendTime + "]ms")
                            Toast.show(str)
                        }
                    }
                    if (bubble.getBoolean("canBeRobbedAgain")) {
                        collectEnergyEntity.setNeedDouble()
                        collectEnergyEntity.resetTryCount()
                        collectEnergy(collectEnergyEntity)
                        return@Runnable
                    }

                    val userHome = collectEnergyEntity.userHome
                    if (userHome != null) {
                        val bizNo = userHome.optString("bizNo")
                        if (bizNo.isNotEmpty()) {
                            val returnCount = getReturnCount(collected)
                            if (returnCount > 0 && isForestWateringEnabled()) {
                                // ✅ 调用 returnFriendWater 增加通知好友开关
                                val shouldNotifyFriend = notifyFriend?.value == true
                                returnFriendWater(userId, bizNo, 1, returnCount, shouldNotifyFriend, selfId)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.printStackTrace(TAG, "collectEnergy err", e)
            } finally {
                val strTotalCollected =
                    "今日总 收:" + totalCollected + "g 帮:" + totalHelpCollected + "g 浇:" + totalWatered + "g"
                updateRunningLastExec(strTotalCollected)
                notifyMain()
            }
        }
        taskCount.incrementAndGet()
        runnable.run()
    }

    private fun getReturnCount(collected: Int): Int {
        var returnCount = 0
        val return33 = returnWater33?.value ?: 0
        val return18 = returnWater18?.value ?: 0
        val return10 = returnWater10?.value ?: 0
        if (return33 in 1..collected) {
            returnCount = 33
        } else if (return18 in 1..collected) {
            returnCount = 18
        } else if (return10 in 1..collected) {
            returnCount = 10
        }
        return returnCount
    }

    /**
     * 更新使用中的道具剩余时间
     *
     * @param joHomePage 首页 JSON 对象，如果为 null 则发起网络请求获取
     * @return 最新的主页对象
     */
    internal fun updateSelfHomePage(
        joHomePage: JSONObject? = null,
        collectRobMultiplierEnergy: Boolean = false,
        robMultiplierEnergySource: String? = null,
        silent: Boolean = false,
        homePageSource: String? = null
    ): JSONObject? {
        val homeObj = joHomePage ?: run {
            val s = AntForestRpcCall.queryHomePage(homePageSource)
            if (s.isBlank()) return null
            JSONObject(s)
        }
        try {
            val teamUsingUserProps = if (isTeam(homeObj)) {
                homeObj.optJSONObject("teamHomeResult")
                    ?.optJSONObject("mainMember")
                    ?.optJSONArray("usingUserProps")
            } else {
                null
            }
            val usingUserProps = JSONArray()
            val seenPropKeys = mutableSetOf<String>()
            fun appendUsingProps(props: JSONArray?) {
                if (props == null) return
                for (index in 0 until props.length()) {
                    val prop = props.optJSONObject(index) ?: continue
                    val key = prop.optString("propId")
                        .ifBlank { "${prop.optString("propGroup")}:${prop.optString("propType")}" }
                    if (seenPropKeys.add(key)) {
                        usingUserProps.put(prop)
                    }
                }
            }
            appendUsingProps(teamUsingUserProps)
            appendUsingProps(homeObj.optJSONArray("usingUserPropsNew"))
            appendUsingProps(homeObj.optJSONArray("loginUserUsingPropNew"))
            if (!ResChecker.checkRes(TAG, "刷新自己主页失败:", homeObj)) {
                return null
            }
            if (hasUsingPropStatePayload(homeObj)) {
                shieldEndTime = 0L
                robMultiplierCardEndTime = 0L
                robMultiplierCardFactor = 0.0
                robMultiplierCardPropType = ""
                robMultiplierCardPropName = ""
                robMultiplierCardPropId = ""
                robMultiplierCardEffectTime = 0L
            }
            for (i in 0 until usingUserProps.length()) {
                val userUsingProp = usingUserProps.getJSONObject(i)
                val propGroup = userUsingProp.getString("propGroup")
                val propName = userUsingProp.optString("propName")
                when (propGroup) {
                    "doubleClick" -> {
                        doubleEndTime = userUsingProp.getLong("endTime")
                        if (!silent) Log.forest("$propName 剩余时间⏰：" + formatTimeDifference(doubleEndTime - System.currentTimeMillis()))
                    }

                    "stealthCard" -> {
                        stealthEndTime = userUsingProp.getLong("endTime")
                        if (!silent) Log.forest("$propName 剩余时间⏰️：" + formatTimeDifference(stealthEndTime - System.currentTimeMillis()))
                    }

                    "shield" -> {
                        shieldEndTime = userUsingProp.getLong("endTime")
                        if (!silent) Log.forest("$propName 剩余时间⏰：" + formatTimeDifference(shieldEndTime - System.currentTimeMillis()))
                    }

                    "energyBombCard" -> {
                        energyBombCardEndTime = userUsingProp.getLong("endTime")
                        if (!silent) Log.forest("$propName 剩余时间⏰：" + formatTimeDifference(energyBombCardEndTime - System.currentTimeMillis()))
                    }

                    "robExpandCard" -> {
                        val extInfo = userUsingProp.optString("extInfo")
                        robMultiplierCardEndTime = userUsingProp.getLong("endTime")
                        robMultiplierCardPropName = propName
                        robMultiplierCardPropType = userUsingProp.optString("propType")
                        robMultiplierCardPropId = userUsingProp.optString("propId")
                        robMultiplierCardEffectTime = userUsingProp.optLong("effectTime")
                        robMultiplierCardFactor = parseRobMultiplierFactor(
                            robMultiplierCardPropType,
                            propName,
                            userUsingProp.optJSONObject("detail"),
                            userUsingProp.optString("description")
                        )
                        val factorSuffix = if (robMultiplierCardFactor > 0.0) {
                            "，倍率${formatRobMultiplierFactor(robMultiplierCardFactor)}倍"
                        } else {
                            ""
                        }
                        if (!silent) Log.forest("$propName 剩余时间⏰：" + formatTimeDifference(robMultiplierCardEndTime - System.currentTimeMillis()) + factorSuffix)
                        if (!extInfo.isEmpty()) {
                            val extInfoObj = runCatching { JSONObject(extInfo) }.getOrNull()
                            if (extInfoObj == null) {
                                Log.forest("$propName 附加信息解析失败，跳过N倍卡能量领取")
                                continue
                            }
                            val leftEnergy = extInfoObj.optString("leftEnergy", "0").toDoubleOrNull()
                                ?: extInfoObj.optDouble("leftEnergy", 0.0)
                            val collectableEnergy = extInfoObj.optString("collectableEnergy")
                                .toIntOrNull()
                                ?: leftEnergy.toInt()
                            val overLimitToday = extInfoObj.optBoolean("overLimitToday", false) ||
                                extInfoObj.optString("overLimitToday", "false").equals("true", true)
                            val robMultiplierLimit = (robMultiplierCollectLimit?.value ?: 0).coerceAtLeast(1).toDouble()
                            val shouldCollectRobMultiplierEnergy = collectableEnergy.toDouble() >= robMultiplierLimit ||
                                leftEnergy >= robMultiplierLimit
                            if (!collectRobMultiplierEnergy) {
                                continue
                            }
                            if (shouldCollectRobMultiplierEnergy) {
                                val propId = userUsingProp.optString("propId")
                                val propType = userUsingProp.optString("propType")
                                if (propId.isBlank() || propType.isBlank()) {
                                    Log.forest("$propName 缺少 propId/propType，跳过N倍卡能量领取")
                                    continue
                                }
                                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) break
                                val collectRobExpandEnergyResponse =
                                    if (robMultiplierEnergySource.isNullOrBlank()) {
                                        AntForestRpcCall.collectRobExpandEnergy(propId, propType)
                                    } else {
                                        AntForestRpcCall.collectRobExpandEnergy(
                                            propId,
                                            propType,
                                            robMultiplierEnergySource
                                        )
                                    }
                                val jo = JSONObject(collectRobExpandEnergyResponse)
                                if (ResChecker.checkRes(TAG, jo)) {
                                    val collectEnergy = jo.optInt("collectEnergy")
                                    if (collectEnergy > 0) {
                                        selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                                            Statistics.addData(uid, Statistics.DataType.COLLECTED, collectEnergy)
                                            totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
                                        } ?: run {
                                            totalCollected += collectEnergy
                                        }
                                    }
                                    val remainEnergy = jo.optString("leftEnergy")
                                    val remainSuffix = if (remainEnergy.isNotEmpty()) "#剩余${remainEnergy}g" else ""
                                    Log.forest("N倍卡能量🌳[" + collectEnergy + "g][$propName]$remainSuffix")
                                } else if (jo.optString("resultCode") == "COLLECT_EXPAND_ENERGY_NOT_ENOUGH") {
                                    Log.forest("$propName 剩余${jo.optString("leftEnergy", leftEnergy.toString())}g，不足1g无法领取")
                                }
                            } else {
                                if (overLimitToday) {
                                    Log.forest("$propName 今日翻倍能量已达服务端上限")
                                } else if (leftEnergy > 0.0) {
                                    if (leftEnergy >= 1.0) {
                                        Log.forest("$propName 剩余${leftEnergy}g，未达到领取阈值(${robMultiplierLimit.toInt()}g)，跳过领取")
                                    } else {
                                        Log.forest("$propName 剩余${leftEnergy}g，不足1g无法领取")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "updateDoubleTime err", th)
        }
        return homeObj
    }

    /**
     * 为好友浇水并返回浇水次数和是否可以继续浇水的状态。
     *
     * @param userId       好友的用户ID
     * @param bizNo        业务编号
     * @param count        需要浇水的次数
     * @param waterEnergy  每次浇水的能量值
     * @param notifyFriend 是否通知好友
     * @return KVMap 包含浇水次数和是否可以继续浇水的状态
     */
    private fun returnFriendWater(
        userId: String?,
        bizNo: String?,
        count: Int,
        waterEnergy: Int,
        notifyFriend: Boolean,
        taskUid: String?
    ): KVMap<Int?, Boolean?> {
        // bizNo为空直接返回默认
        if (bizNo == null || bizNo.isEmpty()) {
            return KVMap(0, true)
        }
        val safeUserId = userId ?: return KVMap(0, true)

        var wateredTimes = 0 // 已浇水次数
        var successTimes = 0 // SUCCESS 次数（用于统计）
        var isContinue = true // 是否可以继续浇水

        try {
            val energyId = getEnergyId(waterEnergy)

            var waterCount = 1
            label@ while (waterCount <= count) {
                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) {
                    isContinue = false
                    break
                }
                val waterLimitResponse = AntForestRpcCall.queryWaterLimit(safeUserId)
                if (waterLimitResponse.isBlank()) {
                    Log.error(
                        TAG,
                        "module=森林 action=friendWater rpc=AntForestRpcCall.queryWaterLimit " +
                            "code=EMPTY_RESPONSE msg=好友浇水额度查询返回空 classification=RETRYABLE_RPC " +
                            "decision=RETRY_LATER target=${UserMap.getMaskName(safeUserId)}"
                    )
                    isContinue = false
                    break
                }
                val waterLimitPayload = unwrapResData(JSONObject(waterLimitResponse))
                if (waterLimitPayload.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) {
                    TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                    TaskExecutionReport.current()?.recordException()
                    Log.error(TAG, "查询好友浇水额度受限，停止当前好友/PK/浇水链路: $waterLimitPayload")
                    isContinue = false
                    break
                }
                val waterLimit = waterLimitPayload.optJSONObject("combineHandlerVOMap")
                    ?.optJSONObject("waterLimit")
                if (!ResChecker.checkRes(TAG, "查询好友浇水额度失败:", waterLimitPayload) ||
                    waterLimit == null ||
                    !waterLimit.has("limit") ||
                    !waterLimit.has("todayTimes") ||
                    !waterLimit.has("totalTimes")
                ) {
                    Log.error(
                        TAG,
                        "module=森林 action=friendWater rpc=AntForestRpcCall.queryWaterLimit " +
                            "code=${waterLimitPayload.optString("resultCode", "MISSING_WATER_LIMIT")} " +
                            "msg=${waterLimitPayload.optString("resultDesc", "缺少浇水额度状态")} " +
                            "classification=UNKNOWN_NEEDS_REVIEW decision=STOP_CURRENT_CHAIN " +
                            "target=${UserMap.getMaskName(safeUserId)} raw=$waterLimitPayload"
                    )
                    isContinue = false
                    break
                }
                val todayTimes = waterLimit.optInt("todayTimes", -1)
                val totalTimes = waterLimit.optInt("totalTimes", -1)
                if (waterLimit.optBoolean("limit") || todayTimes < 0 || totalTimes <= 0 || todayTimes >= totalTimes) {
                    Log.forest("好友浇水🚿[${UserMap.getMaskName(safeUserId)}]服务端次数已达上限[$todayTimes/$totalTimes]")
                    break
                }

                if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) {
                    isContinue = false
                    break
                }
                val rpcResponse =
                    AntForestRpcCall.transferEnergy(safeUserId, bizNo, energyId, notifyFriend, waterCount)

                if (rpcResponse.isEmpty()) {
                    Log.error(
                        TAG,
                        "module=森林 action=friendWater rpc=AntForestRpcCall.transferEnergy " +
                            "code=EMPTY_RESPONSE msg=好友浇水返回空 classification=RETRYABLE_RPC " +
                            "decision=RETRY_LATER target=${UserMap.getMaskName(safeUserId)}"
                    )
                    isContinue = false
                    break
                }

                val jo = JSONObject(rpcResponse)
                if (jo.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) {
                    TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                    TaskExecutionReport.current()?.recordException()
                    Log.error(TAG, "好友浇水受限，停止当前好友/PK/浇水链路: $jo")
                    isContinue = false
                    break
                }
                val errorCode = jo.optString("error")
                if ("1009" == errorCode) {
                    Log.error(
                        TAG,
                        "module=森林 action=friendWater rpc=AntForestRpcCall.transferEnergy " +
                            "code=1009 msg=访问被拒绝 classification=BUSINESS_LIMIT " +
                            "decision=STOP_CURRENT_CHAIN target=${UserMap.getMaskName(userId)}"
                    )
                    isContinue = false
                    break
                } else if ("3000" == errorCode) {
                    Log.error(
                        TAG,
                        "module=森林 action=friendWater rpc=AntForestRpcCall.transferEnergy " +
                            "code=3000 msg=系统错误 classification=RETRYABLE_RPC " +
                            "decision=RETRY_LATER target=${UserMap.getMaskName(userId)}"
                    )
                    isContinue = false
                    break
                }

                val resultCode = jo.optString("resultCode")
                when (resultCode) {
                    "SUCCESS" -> {
                        val userBaseInfo = jo.optJSONObject("userBaseInfo")
                        val currentEnergy = userBaseInfo?.optInt(
                            "currentEnergy",
                            0
                        ) ?: "未知"
                        val totalEnergy = userBaseInfo?.optInt(
                            "totalEnergy",
                            0
                        ) ?: "未知"
                        Log.forest("好友浇水🚿[${UserMap.getMaskName(userId)}]#$waterEnergy g，当前能量状态 [$currentEnergy/$totalEnergy g]")
                        wateredTimes++
                        successTimes++
                    }

                    "WATERING_TIMES_LIMIT" -> {
                        Log.forest("好友浇水🚿今日已达上限: " + UserMap.getMaskName(userId))
                        break@label
                    }

                    "WATERING_USER_LIMIT" -> {
                        Log.forest("好友浇水🚿" + jo.optString("resultDesc"))
                        break@label
                    }

                    "WATER_NOT_GET_LOCK" -> {
                        Log.error(
                            TAG,
                            "module=森林 action=friendWater rpc=AntForestRpcCall.transferEnergy " +
                                "code=WATER_NOT_GET_LOCK msg=${jo.optString("resultDesc")} " +
                                "classification=RETRYABLE_RPC decision=RETRY_LATER " +
                                "target=${UserMap.getMaskName(safeUserId)} raw=$jo"
                        )
                        break@label
                    }

                    "ENERGY_INSUFFICIENT" -> {
                        Log.forest("好友浇水🚿" + jo.optString("resultDesc"))
                        isContinue = false
                        break@label
                    }

                    else -> {
                        Log.error(
                            TAG,
                            "module=森林 action=friendWater rpc=AntForestRpcCall.transferEnergy " +
                                "code=${resultCode.ifBlank { "UNKNOWN" }} msg=${jo.optString("resultDesc")} " +
                                "classification=UNKNOWN_NEEDS_REVIEW decision=LOG_ONLY " +
                                "target=${UserMap.getMaskName(userId)} raw=$jo"
                        )
                        isContinue = false
                        break@label
                    }
                }
                waterCount++
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "returnFriendWater err", t)
        }

        if (successTimes > 0 && waterEnergy > 0) {
            val wateredEnergy = successTimes * waterEnergy
            selfId?.takeIf { it.isNotBlank() }?.let { uid ->
                Statistics.addData(uid, Statistics.DataType.WATERED, wateredEnergy)
                totalWatered = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.WATERED)
            } ?: run {
                totalWatered += wateredEnergy
            }
        }

        return KVMap(wateredTimes, isContinue)
    }

    /**
     * 获取能量ID
     */
    private fun getEnergyId(waterEnergy: Int): Int {
        if (waterEnergy <= 0) return 0
        if (waterEnergy >= 66) return 42
        if (waterEnergy >= 33) return 41
        if (waterEnergy >= 18) return 40
        return 39
    }

    private fun isForestSignAlreadyHandled(response: JSONObject): Boolean {
        val code = response.optString("code")
        val desc = response.optString("desc")
        return code == "1400000001" || desc.contains("重复签到")
    }

    private fun isAntiepSuccess(response: JSONObject): Boolean {
        return response.optBoolean("success") ||
            response.optString("code") == "100000000" ||
            response.optString("resultCode").equals("SUCCESS", true)
    }

    private fun unwrapGift7thResponse(response: JSONObject): JSONObject {
        return response.optJSONObject("resData") ?: response
    }

    private fun extractGift7thAwardName(signResponse: JSONObject, signRecord: JSONObject?): String {
        val signAwardName = signResponse.optJSONObject("signModel")
            ?.optJSONObject("signAward")
            ?.optJSONObject("bizInfo")
            ?.optString("awardName")
            .orEmpty()
        if (signAwardName.isNotBlank()) {
            return signAwardName
        }
        return signRecord?.optJSONObject("extInfo")
            ?.optString("awardName")
            .orEmpty()
    }

    private fun hasGift7thActivity(homePage: JSONObject?): Boolean {
        val ext = homePage?.optJSONObject("properties")
            ?.optString("ext")
            .orEmpty()
        if (ext.isBlank()) {
            return false
        }
        val extObject = runCatching { JSONObject(ext) }.getOrNull() ?: return false
        return extObject.optString("sigh7thBizType").isNotBlank()
    }

    internal fun handleGift7thSign(
        homePage: JSONObject?,
        source: String = GIFT7TH_SIGN_SOURCE
    ) {
        try {
            if (!hasGift7thActivity(homePage)) {
                return
            }

            val currentUid = UserMap.currentUid
            if (currentUid.isNullOrBlank()) {
                Log.forest("森林七日礼包缺少用户ID，跳过自动领取")
                return
            }

            val entranceResponse = unwrapGift7thResponse(
                JSONObject(
                    AntForestRpcCall.signEntranceAccess(
                        GIFT7TH_SIGN_SCENE_CODE,
                        source,
                        source
                    )
                )
            )
            if (!isAntiepSuccess(entranceResponse)) {
                Log.forest("森林七日礼包入口查询失败：${entranceResponse.optString("desc")}")
                return
            }
            if (!entranceResponse.optBoolean("showEntrance", false)) {
                return
            }

            val commonSignResponse = unwrapGift7thResponse(
                JSONObject(
                    AntForestRpcCall.queryCommonSign(
                        GIFT7TH_SIGN_SCENE_CODE,
                        source,
                        true
                    )
                )
            )
            if (!ResChecker.checkRes(TAG, "森林七日礼包查询失败:", commonSignResponse)) {
                return
            }

            val forestSignVO = commonSignResponse.optJSONObject("forestSignVO") ?: return
            val currentSignKey = forestSignVO.optString("currentSignKey")
            val signRecords = forestSignVO.optJSONArray("signRecords") ?: return
            if (currentSignKey.isBlank()) {
                Log.forest("森林七日礼包缺少当前签到标识，跳过自动领取")
                return
            }

            var currentSignRecord: JSONObject? = null
            for (i in 0..<signRecords.length()) {
                val signRecord = signRecords.optJSONObject(i) ?: continue
                if (signRecord.optString("signKey") == currentSignKey) {
                    currentSignRecord = signRecord
                    break
                }
            }

            val todaySignRecord = currentSignRecord ?: run {
                Log.forest("森林七日礼包未找到今日签到记录，跳过自动领取")
                return
            }

            if (todaySignRecord.optBoolean("signed", false)) {
                return
            }

            val signResponse = unwrapGift7thResponse(
                JSONObject(
                    AntForestRpcCall.signCommon(
                        forestSignVO.optString("sceneCode", GIFT7TH_SIGN_SCENE_CODE),
                        currentUid
                    )
                )
            )
            if (isForestSignAlreadyHandled(signResponse)) {
                Log.forest("森林七日礼包已完成，跳过重复领取")
                return
            }
            if (!isAntiepSuccess(signResponse)) {
                Log.forest("森林七日礼包领取失败：${signResponse.optString("desc")}")
                return
            }

            val awardName = extractGift7thAwardName(signResponse, todaySignRecord)
            val awardSuffix = if (awardName.isNotBlank()) "[$awardName]" else ""
            val continuousCount = signResponse.optInt("continuousCount", 0)
            val continuousSuffix = if (continuousCount > 0) "#连签${continuousCount}天" else ""
            Log.forest("森林七日礼包🎁$awardSuffix$continuousSuffix")
        } catch (t: Throwable) {
            handleException("handleGift7thSign", t)
        }
    }

    private fun isForestTaskAlreadyHandled(response: JSONObject): Boolean {
        val code = response.optString("code")
        val desc = response.optString("desc")
        return code == "400000030" ||
            code == "B000000008" ||
            desc.contains("任务已完结") ||
            desc.contains("无状态转换处理")
    }

    private fun handleForestTaskRpcFailure(
        action: String,
        sceneCode: String,
        taskType: String,
        taskTitle: String,
        response: JSONObject,
        tryKey: String? = null,
        terminalResult: Boolean = true
    ): Boolean {
        val code = extractForestTaskFailureCode(response)
        val message = extractForestTaskFailureMessage(response)
        val rpc = when {
            action == "finishTaskopengreen" -> "com.alipay.antieptask.finishTaskopengreen"
            action.contains("opengreen", ignoreCase = true) -> "AntForestRpcCall.receiveTaskAwardopengreen"
            action.contains("receive", ignoreCase = true) -> "AntForestRpcCall.receiveTaskAward"
            else -> "AntForestRpcCall.finishTask"
        }
        val detail = "module=$forestTaskBlacklistModule taskId=$taskType taskType=$taskType taskName=$taskTitle " +
            "sceneCode=$sceneCode action=$action rpc=$rpc code=${code.ifBlank { "UNKNOWN" }} msg=$message"
        return when (classifyForestTaskFailure(response)) {
            TaskRpcFailureType.TERMINAL_DONE -> {
                tryKey?.let(forestTaskTryCount::remove)
                Log.forest("森林任务[$taskTitle] classification=TERMINAL_DONE decision=MARK_HANDLED $detail")
                terminalResult
            }

            TaskRpcFailureType.BUSINESS_LIMIT -> {
                Log.error(TAG, "森林任务[$taskTitle] classification=BUSINESS_LIMIT decision=STOP_TODAY_OR_CURRENT_CHAIN $detail")
                false
            }

            TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> {
                blacklistClassifiedForestTask(taskType, code)
                tryKey?.let(forestTaskTryCount::remove)
                Log.error(TAG, "森林任务[$taskTitle] classification=UNSUPPORTED_NO_CLOSURE decision=BLACKLIST reason=无法由当前业务动作完成 $detail")
                false
            }

            TaskRpcFailureType.NON_RETRYABLE_INVALID -> {
                blacklistClassifiedForestTask(taskType, code)
                tryKey?.let(forestTaskTryCount::remove)
                Log.error(TAG, "森林任务[$taskTitle] classification=NON_RETRYABLE_INVALID decision=BLACKLIST $detail")
                false
            }

            TaskRpcFailureType.RETRYABLE_RPC -> {
                Log.error(TAG, "森林任务[$taskTitle] classification=RETRYABLE_RPC decision=RETRY_LATER $detail")
                false
            }

            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW -> {
                Log.error(TAG, "森林任务[$taskTitle] classification=UNKNOWN_NEEDS_REVIEW decision=LOG_ONLY $detail")
                false
            }
        }
    }

    private fun blacklistClassifiedForestTask(taskType: String, code: String) {
        if (taskType.isBlank()) {
            return
        }
        if (code.isNotBlank()) {
            TaskBlacklist.autoAddToBlacklist(
                moduleName = forestTaskBlacklistModule,
                taskId = taskType,
                taskTitle = "",
                errorCode = code
            )
        }
        TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, taskType)
    }

    internal fun classifyForestTaskFailure(response: JSONObject): TaskRpcFailureType {
        val code = extractForestTaskFailureCode(response)
        val message = extractForestTaskFailureMessage(response)
        return when {
            code == "400000008" || // 完成任务幂等id重复，服务端已受理该次完成
            isForestTaskAlreadyHandled(response) ||
                containsAnyForest(message, "已领取", "已经领取", "重复领取", "重复领奖", "重复完成", "已完成", "任务已完结", "任务已结束") ->
                TaskRpcFailureType.TERMINAL_DONE

            code == "CAMP_TRIGGER_ERROR" ||
                code.contains("LIMIT", ignoreCase = true) ||
                containsAnyForest(message, "上限", "限制", "受限", "不可领取", "资格不足", "兑完", "风控", "风险") ->
                TaskRpcFailureType.BUSINESS_LIMIT

            code == "400000040" ||
                containsAnyForest(message, "不支持rpc调用", "不支持RPC完成") ->
                TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE

            code in setOf("20020012", "TASK_ID_INVALID", "ILLEGAL_ARGUMENT", "PROMISE_TEMPLATE_NOT_EXIST") ||
                containsAnyForest(message, "参数错误", "任务ID非法", "模板不存在") ->
                TaskRpcFailureType.NON_RETRYABLE_INVALID

            code in setOf("3000", "REMOTE_INVOKE_EXCEPTION", "OP_REPEAT_CHECK") ||
                containsAnyForest(message, "系统出错", "系统繁忙", "稍后", "繁忙", "频繁", "重试") ||
                isForestFailureMarkedRetryable(response) ->
                TaskRpcFailureType.RETRYABLE_RPC

            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
        }
    }

    private fun extractForestTaskFailureCode(response: JSONObject): String {
        return response.optString("code")
            .ifBlank { response.optString("resultCode") }
            .ifBlank { response.optString("errorCode") }
    }

    private fun extractForestTaskFailureMessage(response: JSONObject): String {
        return response.optString("desc")
            .ifBlank { response.optString("resultDesc") }
            .ifBlank { response.optString("resultView") }
            .ifBlank { response.optString("errorMsg") }
            .ifBlank { response.optString("errorMessage") }
            .ifBlank { response.optString("memo") }
            .ifBlank { "未返回错误信息" }
    }

    private fun isForestFailureMarkedRetryable(response: JSONObject): Boolean {
        return listOf("retryable", "retriable", "canRetry").any { key ->
            response.has(key) && response.optBoolean(key, false)
        }
    }

    private fun containsAnyForest(text: String, vararg keywords: String): Boolean {
        return keywords.any { keyword -> text.contains(keyword, ignoreCase = true) }
    }

    private data class ForestTaskCandidate(
        val item: TaskFlowItem,
        val sourceName: String
    )

    private fun isEnergyRainTaskCenterTaskType(taskType: String): Boolean {
        return taskType == "ENERGYRAIN"
    }

    private fun parseTaskBizInfo(taskBaseInfo: JSONObject): JSONObject {
        val rawBizInfo = taskBaseInfo.optString("bizInfo")
        if (rawBizInfo.isBlank()) {
            return JSONObject()
        }
        return runCatching { JSONObject(rawBizInfo) }.getOrElse { JSONObject() }
    }

    private fun parseTaskRights(taskInfo: JSONObject): JSONObject {
        return when (val rawTaskRights = taskInfo.opt("taskRights")) {
            is JSONObject -> rawTaskRights
            is String -> runCatching { JSONObject(rawTaskRights) }.getOrElse { JSONObject() }
            else -> JSONObject()
        }
    }

    /**
     * 领奖响应通常只有增量数字；只有快照或响应明确给出奖励类别时才显示单位，
     * 避免把不同权益统一误记为活力值。
     */
    private fun logForestTaskAward(
        taskTitle: String,
        snapshotAwardCount: Int,
        awardResponse: JSONObject,
        taskRights: JSONObject? = null
    ) {
        val increment = awardResponse.optInt("incAwardCount", snapshotAwardCount)
        val awardCount = if (increment > 0) increment else snapshotAwardCount
        val responseAward = awardResponse.optJSONObject("award") ?: JSONObject()
        val rightsAward = taskRights?.optJSONObject("award") ?: JSONObject()
        val awardLabel = sequenceOf(
            awardResponse.optString("awardName"),
            awardResponse.optString("awardType"),
            responseAward.optString("awardName"),
            responseAward.optString("awardType"),
            taskRights?.optString("awardName").orEmpty(),
            taskRights?.optString("awardType").orEmpty(),
            rightsAward.optString("awardName"),
            rightsAward.optString("awardType")
        ).firstOrNull { it.isNotBlank() }
        val labelSuffix = awardLabel?.let { " $it" }.orEmpty()
        if (awardCount > 0) {
            Log.forest("森林奖励🎖️[$taskTitle]# $awardCount$labelSuffix")
        } else {
            Log.forest("森林奖励🎖️[$taskTitle]领取成功$labelSuffix")
        }
    }

    private fun getForestTaskTitle(taskBaseInfo: JSONObject, taskType: String): String {
        val bizInfo = parseTaskBizInfo(taskBaseInfo)
        return sequenceOf(
            bizInfo.optString("taskTitle"),
            bizInfo.optString("title"),
            bizInfo.optString("taskDesc"),
            bizInfo.optString("taskContent"),
            taskType
        ).firstOrNull { it.isNotBlank() } ?: taskType
    }

    private fun isGreenPracticeParentTask(taskBaseInfo: JSONObject, taskType: String): Boolean {
        return taskType == "ENERGY_XUANJIAO" &&
            taskBaseInfo.optString("taskNode").equals("PARENT", true)
    }

    private fun isGreenPracticeChildTask(taskBaseInfo: JSONObject, taskType: String): Boolean {
        return taskType.startsWith("ENERGY_XUANJIAO_") &&
            taskBaseInfo.optString("taskNode").equals("CHILD", true)
    }

    private fun isGreenPracticeChildBlacklisted(taskType: String): Boolean =
        taskType.isNotBlank() && TaskBlacklist.isTaskInBlacklist(forestTaskBlacklistModule, taskType)

    private fun hasActionableGreenPracticeChild(taskInfo: JSONObject): Boolean {
        val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: return false
        val parentSceneCode = taskBaseInfo.optString("sceneCode")
        val childTaskTypeList = taskInfo.optJSONArray("childTaskTypeList") ?: return false
        for (i in 0 until childTaskTypeList.length()) {
            val childTask = childTaskTypeList.optJSONObject(i) ?: continue
            val childBaseInfo = childTask.optJSONObject("taskBaseInfo") ?: continue
            val childTaskType = childBaseInfo.optString("taskType")
            val childSceneCode = childBaseInfo.optString("sceneCode").ifBlank { parentSceneCode }
            val childStatus = childBaseInfo.optString("taskStatus")
            if (childTaskType.isBlank() ||
                childSceneCode.isBlank() ||
                childStatus != TaskStatus.TODO.name ||
                !isGreenPracticeChildTask(childBaseInfo, childTaskType)
            ) {
                continue
            }

            if (!isGreenPracticeChildBlacklisted(childTaskType)) {
                return true
            }
        }
        return false
    }

    private fun handleGreenPracticeTask(taskInfo: JSONObject): Boolean {
        val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: return false
        val taskType = taskBaseInfo.optString("taskType")
        val sceneCode = taskBaseInfo.optString("sceneCode")
        val taskStatus = taskBaseInfo.optString("taskStatus")
        if (taskType != "ENERGY_XUANJIAO" || sceneCode.isBlank()) {
            return false
        }

        if (handleForestTaskNodeRewardOnly(taskInfo, mutableSetOf())) return true
        if (taskStatus == TaskStatus.FINISHED.name || taskStatus == "COMPLETE") return false
        if (taskStatus != TaskStatus.TODO.name) {
            return false
        }

        val taskProgress = taskBaseInfo.optInt("taskProgress", 0)
        val taskRequire = taskBaseInfo.optInt("taskRequire", 5).takeIf { it > 0 } ?: 5
        val remainingCount = if (taskRequire > taskProgress) taskRequire - taskProgress else 0
        if (remainingCount <= 0) {
            return true
        }

        val childTaskTypeList = taskInfo.optJSONArray("childTaskTypeList")
        if (childTaskTypeList == null || childTaskTypeList.length() == 0) {
            Log.forest("绿色践行任务缺少子任务列表，等待下次刷新")
            return false
        }

        var changed = false
        var finishedCount = 0
        for (i in 0 until childTaskTypeList.length()) {
            if (finishedCount >= remainingCount || Thread.currentThread().isInterrupted) {
                break
            }
            val childTask = childTaskTypeList.optJSONObject(i) ?: continue
            val childBaseInfo = childTask.optJSONObject("taskBaseInfo") ?: continue
            val childTaskType = childBaseInfo.optString("taskType")
            val childSceneCode = childBaseInfo.optString("sceneCode").ifBlank { sceneCode }
            val childStatus = childBaseInfo.optString("taskStatus")
            if (childTaskType.isBlank() ||
                childSceneCode.isBlank() ||
                childStatus != TaskStatus.TODO.name ||
                !isGreenPracticeChildTask(childBaseInfo, childTaskType)
            ) {
                continue
            }

            val childTaskTitle = getForestTaskTitle(childBaseInfo, childTaskType)
            if (isGreenPracticeChildBlacklisted(childTaskType)) {
                continue
            }

            val bizKey = "${childSceneCode}_$childTaskType"
            forestTaskTryCount.computeIfAbsent(bizKey) { AtomicInteger(0) }.incrementAndGet()
            val finishTaskResponse = JSONObject(
                AntForestRpcCall.finishTask(
                    childSceneCode,
                    childTaskType,
                    AntForestRpcCall.FOREST_TASK_ACTION_SOURCE,
                ),
            )
            when {
                isForestTaskAlreadyHandled(finishTaskResponse) -> {
                    forestTaskTryCount.remove(bizKey)
                    Log.forest("绿色践行子任务已完结: $childTaskTitle")
                    changed = true
                    finishedCount++
                }

                ResChecker.checkRes(TAG, "完成绿色践行子任务失败:", finishTaskResponse) -> {
                    forestTaskTryCount.remove(bizKey)
                    Log.forest("森林任务🧾️[绿色践行-$childTaskTitle]")
                    changed = true
                    finishedCount++
                }

                else -> {
                    if (handleForestTaskRpcFailure(
                            action = "finishGreenPracticeChildTask",
                            sceneCode = childSceneCode,
                            taskType = childTaskType,
                            taskTitle = childTaskTitle,
                            response = finishTaskResponse,
                            tryKey = bizKey
                        )
                    ) {
                        changed = true
                        finishedCount++
                    }
                }
            }
        }
        return changed
    }

    private fun appendSignInfo(signInfo: JSONObject?, uniqueSigns: MutableMap<String, JSONObject>) {
        val safeSignInfo = signInfo ?: return
        val signId = safeSignInfo.optString("signId")
        val currentSignKey = safeSignInfo.optString("currentSignKey")
        val uniqueKey = "$signId#$currentSignKey"
        if (signId.isNotBlank() && currentSignKey.isNotBlank() && !uniqueSigns.containsKey(uniqueKey)) {
            uniqueSigns[uniqueKey] = safeSignInfo
        }
    }

    private fun appendSignInfo(signInfoList: JSONArray?, uniqueSigns: MutableMap<String, JSONObject>) {
        if (signInfoList == null) {
            return
        }
        for (i in 0 until signInfoList.length()) {
            appendSignInfo(signInfoList.optJSONObject(i), uniqueSigns)
        }
    }

    private fun collectTaskNodesRecursively(taskInfo: JSONObject, out: MutableList<JSONObject>) {
        val childTaskTypeList = taskInfo.optJSONArray("childTaskTypeList")
        if (childTaskTypeList != null && childTaskTypeList.length() > 0) {
            for (i in 0 until childTaskTypeList.length()) {
                val childTask = childTaskTypeList.optJSONObject(i) ?: continue
                collectTaskNodesRecursively(childTask, out)
            }
        }
        out.add(taskInfo)
    }

    private fun collectForestTaskNodes(taskResponse: JSONObject): MutableList<JSONObject> {
        val taskNodes = mutableListOf<JSONObject>()
        fun appendTaskInfoList(taskInfoList: JSONArray?) {
            if (taskInfoList == null) return
            for (j in 0 until taskInfoList.length()) {
                val taskInfo = taskInfoList.optJSONObject(j) ?: continue
                collectTaskNodesRecursively(taskInfo, taskNodes)
            }
        }

        appendTaskInfoList(taskResponse.optJSONArray("taskInfoList"))

        val forestTasksNew = taskResponse.optJSONArray("forestTasksNew")
        if (forestTasksNew != null) {
            for (i in 0 until forestTasksNew.length()) {
                val forestTask = forestTasksNew.optJSONObject(i) ?: continue
                appendTaskInfoList(forestTask.optJSONArray("taskInfoList"))
            }
        }
        val taskGroupInfoList = taskResponse.optJSONArray("taskGroupInfoList")
        if (taskGroupInfoList != null) {
            for (i in 0 until taskGroupInfoList.length()) {
                val taskGroup = taskGroupInfoList.optJSONObject(i) ?: continue
                appendTaskInfoList(taskGroup.optJSONArray("taskInfoList"))
            }
        }
        return taskNodes
    }

    private fun queryForestTaskSource(
        sourceName: String, failures: JSONArray? = null, query: () -> String,
    ): JSONObject? {
        var response = ""
        return try {
            response = query()
            if (response.isBlank()) {
                Log.error(TAG, "查询森林任务[$sourceName]响应为空")
                failures?.put(JSONObject().put("sourceName", sourceName).put("payload",
                    JSONObject().put("success", false).put("resultDesc", "响应为空")))
                return null
            }
            val responseObj = JSONObject(response)
            val payload = responseObj.optJSONObject("resData") ?: responseObj
            if (!ResChecker.checkRes(TAG, "查询森林任务[$sourceName]失败:", payload)) {
                Log.error(TAG, "查询森林任务[$sourceName]失败 raw=$payload")
                failures?.put(JSONObject().put("sourceName", sourceName).put("payload", payload))
                return null
            }
            payload
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "查询森林任务[$sourceName]异常", t)
            failures?.put(JSONObject().put("sourceName", sourceName).put("payload",
                JSONObject().put("success", false).put("resultDesc", t.toString()).put("raw", response)))
            null
        }
    }

    private fun handleForestTaskNodeRewardOnly(
        taskInfo: JSONObject,
        seenTaskKeys: MutableSet<String>
    ): Boolean {
        val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: return false
        val taskType = taskBaseInfo.optString("taskType")
        val sceneCode = taskBaseInfo.optString("sceneCode")
        val taskStatus = taskBaseInfo.optString("taskStatus")
        if (taskType.isBlank() || sceneCode.isBlank()) {
            return false
        }

        val uniqueTaskKey = "$sceneCode#$taskType"
        if (!seenTaskKeys.add(uniqueTaskKey)) {
            return false
        }

        val taskRights = parseTaskRights(taskInfo)
        val claimable = taskRights.optInt("rightsTimes", 0) > 0 &&
            taskRights.optInt("totalAwardCount", 0) > taskRights.optInt("alreadyReceiveAwardCount", 0)
        if (taskStatus != TaskStatus.FINISHED.name && taskStatus != "COMPLETE" && !claimable) return false

        val bizInfo = parseTaskBizInfo(taskBaseInfo)
        val awardCount = taskRights.optInt("awardCount", 0)
        val taskTitle = sequenceOf(
            bizInfo.optString("taskTitle"),
            bizInfo.optString("title"),
            bizInfo.optString("taskDesc"),
            bizInfo.optString("taskContent"),
            taskType
        ).firstOrNull { it.isNotBlank() } ?: taskType

        val awardResponse = JSONObject(
            AntForestRpcCall.receiveTaskAward(
                sceneCode,
                taskType,
                AntForestRpcCall.FOREST_TASK_ACTION_SOURCE,
            ),
        )
        return when {
            isForestTaskAlreadyHandled(awardResponse) -> {
                Log.forest("奖励已领取: $taskTitle")
                false
            }

            ResChecker.checkRes(TAG, "领取森林任务奖励失败:", awardResponse) -> {
                logForestTaskAward(taskTitle, awardCount, awardResponse, taskRights)
                true
            }

            else -> {
                handleForestTaskRpcFailure(
                    action = "receiveTaskAward",
                    sceneCode = sceneCode,
                    taskType = taskType,
                    taskTitle = taskTitle,
                    response = awardResponse,
                    terminalResult = false
                )
            }
        }
    }

    private fun completeForestSignTasks(signArray: JSONArray): TaskFlowActionResult {
        var pendingCount = 0
        var handledCount = 0
        var lastFailure: JSONObject? = null
        for (signIndex in 0 until signArray.length()) {
            val forestSignVO = signArray.optJSONObject(signIndex) ?: continue
            val currentSignKey = forestSignVO.optString("currentSignKey")
            val signId = forestSignVO.optString("signId")
            val sceneCode = forestSignVO.optString("sceneCode")
            val signRecords = forestSignVO.optJSONArray("signRecords") ?: continue
            if (currentSignKey.isBlank() || signId.isBlank() || sceneCode.isBlank()) {
                continue
            }
            for (recordIndex in 0 until signRecords.length()) {
                val signRecord = signRecords.optJSONObject(recordIndex) ?: continue
                if (signRecord.optString("signKey") != currentSignKey || signRecord.optBoolean("signed", true)) {
                    continue
                }
                pendingCount++
                val currentUid = UserMap.currentUid
                if (currentUid.isNullOrBlank()) {
                    return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        code = "MISSING_USER_ID",
                        message = "森林签到缺少用户ID",
                        rpc = "AntForestRpcCall.antiepSign",
                        detail = "action=forestSign signId=$signId sceneCode=$sceneCode"
                    )
                }
                val signRawResponse = AntForestRpcCall.antiepSign(signId, currentUid, sceneCode)
                if (signRawResponse.isBlank()) {
                    lastFailure = JSONObject()
                        .put("code", "EMPTY_RESPONSE")
                        .put("desc", "森林签到返回空")
                    break
                }
                val signResponse = JSONObject(signRawResponse)
                when {
                    isForestSignAlreadyHandled(signResponse) -> {
                        Log.forest("森林签到已完成，跳过重复签到")
                        Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_SIGN_DONE)
                        handledCount++
                    }

                    ResChecker.checkRes(TAG, "森林签到失败:", signResponse) -> {
                        val awardCount = signRecord.optInt("awardCount", 0)
                        val suffix = if (awardCount > 0) "# $awardCount" else ""
                        Log.forest("森林签到📆成功$suffix")
                        Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_SIGN_DONE)
                        handledCount++
                    }

                    else -> {
                        lastFailure = signResponse
                    }
                }
                break
            }
        }

        if (handledCount > 0) {
            return TaskFlowActionResult.success(refreshAfterAction = true)
        }
        if (pendingCount == 0) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.TERMINAL_DONE,
                code = "NO_PENDING_SIGN",
                message = "森林签到无待处理记录",
                rpc = "AntForestRpcCall.antiepSign",
                detail = "action=forestSign signCount=${signArray.length()}"
            )
        }

        val response = lastFailure ?: JSONObject()
            .put("code", "UNKNOWN_SIGN_FAILURE")
            .put("desc", "森林签到未完成")
        return forestTaskActionFailureResult(
            response = response,
            rpc = "AntForestRpcCall.antiepSign",
            detail = "action=forestSign pendingCount=$pendingCount"
        )
    }

    private fun receiveForestTaskReward(item: TaskFlowItem): TaskFlowActionResult {
        val awardText = item.raw?.optInt("awardCount", 0) ?: 0
        val response = AntForestRpcCall.receiveTaskAward(
            item.sceneCode,
            item.type,
            AntForestRpcCall.FOREST_TASK_ACTION_SOURCE,
        )
        if (response.isBlank()) {
            return emptyForestTaskActionResponse("AntForestRpcCall.receiveTaskAward", item, "receiveTaskAward")
        }
        val awardResponse = JSONObject(response)
        return when {
            isForestTaskAlreadyHandled(awardResponse) -> TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.TERMINAL_DONE,
                code = extractForestTaskFailureCode(awardResponse),
                message = extractForestTaskFailureMessage(awardResponse),
                rpc = "AntForestRpcCall.receiveTaskAward",
                raw = awardResponse.toString(),
                detail = forestTaskActionDetail(item, "receiveTaskAward")
            )

            ResChecker.checkRes(TAG, "领取森林任务奖励失败:", awardResponse) -> {
                logForestTaskAward(
                    item.title,
                    awardText,
                    awardResponse,
                    item.raw?.optJSONObject("taskRights")
                )
                TaskFlowActionResult.success()
            }

            else -> forestTaskActionFailureResult(
                response = awardResponse,
                rpc = "AntForestRpcCall.receiveTaskAward",
                detail = forestTaskActionDetail(item, "receiveTaskAward")
            )
        }
    }

    private fun completeLegacyForestGameTaskResult(item: TaskFlowItem): TaskFlowActionResult {
        val bizInfo = item.raw?.optJSONObject("bizInfo") ?: JSONObject()
        val awardCount = item.raw?.optInt("awardCount", 0) ?: 0
        val gameUrl = bizInfo.optString("taskJumpUrl")
        if (gameUrl.isNotBlank()) {
            Log.forest("跳转到游戏: $gameUrl")
        }
        Log.forest("森林任务🧾️[${item.title}] 直接提交完成RPC")
        val response = AntForestRpcCall.finishTask(
            item.sceneCode,
            item.type,
            AntForestRpcCall.FOREST_TASK_ACTION_SOURCE,
        )
        if (response.isBlank()) {
            return emptyForestTaskActionResponse("AntForestRpcCall.finishTask", item, "finishLegacyGameTask")
        }
        val finishTaskResponse = JSONObject(response)
        return if (ResChecker.checkRes(TAG, "完成游戏任务失败:", finishTaskResponse)) {
            val awardSuffix = if (awardCount > 0) "，奖励数量# $awardCount" else ""
            Log.forest("游戏任务完成 🎮️[${item.title}]$awardSuffix")
            TaskFlowActionResult.success()
        } else {
            forestTaskActionFailureResult(
                response = finishTaskResponse,
                rpc = "AntForestRpcCall.finishTask",
                detail = forestTaskActionDetail(item, "finishLegacyGameTask")
            )
        }
    }

    private fun extractForestTaskAppId(url: String): String? {
        return APP_ID_QUERY_REGEX.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun completeOrdinaryForestTask(item: TaskFlowItem): TaskFlowActionResult {
        val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
        if (descriptor.externalGameCenterUrl != null) {
            return GameCenterPlayRpcCall.advanceExternalBrowseTask("forestTaskBrowse:${item.sceneCode}:${item.id}", item.raw)
        }
        val bizKey = buildForestTaskKey(item.sceneCode, item.type)
        forestTaskTryCount.computeIfAbsent(bizKey) { AtomicInteger(0) }.incrementAndGet()
        val response = AntForestRpcCall.finishTask(
            item.sceneCode,
            item.type,
            AntForestRpcCall.FOREST_TASK_ACTION_SOURCE,
        )
        if (response.isBlank()) {
            return emptyForestTaskActionResponse("AntForestRpcCall.finishTask", item, "finishTask")
        }
        val finishTaskResponse = JSONObject(response)
        return when {
            isForestTaskAlreadyHandled(finishTaskResponse) -> TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.TERMINAL_DONE,
                code = extractForestTaskFailureCode(finishTaskResponse),
                message = extractForestTaskFailureMessage(finishTaskResponse),
                rpc = "AntForestRpcCall.finishTask",
                raw = finishTaskResponse.toString(),
                detail = forestTaskActionDetail(item, "finishTask")
            )

            ResChecker.checkRes(TAG, "完成森林任务失败:", finishTaskResponse) -> {
                forestTaskTryCount.remove(bizKey)
                Log.forest("森林任务🧾️[${item.title}]")
                TaskFlowActionResult.success()
            }

            else -> forestTaskActionFailureResult(
                response = finishTaskResponse,
                rpc = "AntForestRpcCall.finishTask",
                detail = forestTaskActionDetail(item, "finishTask")
            )
        }
    }

    private data class OneClickWateringTargetsResult(
        val targetUserIds: List<String> = emptyList(),
        val failure: TaskFlowActionResult? = null
    )

    private fun queryOneClickWateringTargets(item: TaskFlowItem): OneClickWateringTargetsResult {
        val response = AntForestRpcCall.queryRecommendFriendListByScene()
        if (response.isBlank()) {
            return OneClickWateringTargetsResult(
                failure = TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "推荐好友查询返回空",
                    rpc = "AntForestRpcCall.queryRecommendFriendListByScene",
                    detail = forestTaskActionDetail(item, "queryRecommendFriendListByScene"),
                    stopCurrentRound = true
                )
            )
        }
        val payload = unwrapResData(JSONObject(response))
        if (!ResChecker.checkRes(TAG, "查询随机浇水好友失败:", payload)) {
            return OneClickWateringTargetsResult(
                failure = forestTaskActionFailureResult(
                    response = payload,
                    rpc = "AntForestRpcCall.queryRecommendFriendListByScene",
                    detail = forestTaskActionDetail(item, "queryRecommendFriendListByScene")
                )
            )
        }
        val targetUserIds = linkedSetOf<String>()
        val friendInfoList = payload.optJSONArray("recommendFriendInfoVOList") ?: JSONArray()
        for (i in 0 until friendInfoList.length()) {
            val friendInfo = friendInfoList.optJSONObject(i) ?: continue
            val userId = friendInfo.optString("userId")
            if (userId.isNotBlank()) {
                targetUserIds.add(userId)
            }
        }
        if (targetUserIds.isEmpty()) {
            return OneClickWateringTargetsResult(
                failure = TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                    code = "NO_RECOMMEND_FRIEND",
                    message = "随机浇水任务无可用好友",
                    rpc = "AntForestRpcCall.queryRecommendFriendListByScene",
                    raw = payload.toString(),
                    detail = forestTaskActionDetail(item, "queryRecommendFriendListByScene")
                )
            )
        }
        return OneClickWateringTargetsResult(targetUserIds = targetUserIds.toList())
    }

    private fun completeOneClickWateringTask(item: TaskFlowItem): TaskFlowActionResult {
        val targetResult = queryOneClickWateringTargets(item)
        targetResult.failure?.let { return it }
        val shouldNotifyFriend = notifyFriend?.value == true
        var wateredCount = 0
        var totalCountByDay: Int? = null
        var firstFailure: TaskFlowActionResult? = null
        val partialFailureMessages = mutableListOf<String>()
        targetResult.targetUserIds.forEachIndexed { index, targetUserId ->
            if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) return@forEachIndexed
            val maskedName = UserMap.getMaskName(targetUserId)
            val response = AntForestRpcCall.transferEnergyForOneClickWatering(
                targetUser = targetUserId,
                notifyFriend = shouldNotifyFriend,
                orderIndex = index
            )
            if (response.isBlank()) {
                if (firstFailure == null) {
                    firstFailure = TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        message = "随机浇水返回空",
                        rpc = "AntForestRpcCall.transferEnergyForOneClickWatering",
                        detail = forestTaskActionDetail(item, "transferEnergyForOneClickWatering"),
                        stopCurrentRound = true
                    )
                }
                partialFailureMessages.add("$maskedName: 返回空")
                Log.error(TAG, "森林任务🚿[${item.title}]推荐好友浇水失败[$maskedName] 返回空")
                return@forEachIndexed
            }
            val payload = unwrapResData(JSONObject(response))
            if (ResChecker.checkRes(TAG, "随机浇水失败:", payload)) {
                wateredCount++
                if (payload.has("totalCountByDay")) {
                    totalCountByDay = payload.optInt("totalCountByDay")
                }
                val daySuffix = totalCountByDay?.let { " 今日总浇水${it}次" }.orEmpty()
                Log.forest("森林任务🚿[${item.title}]推荐好友浇水成功[$maskedName]$daySuffix")
            } else if (firstFailure == null) {
                val failure = forestTaskActionFailureResult(
                    response = payload,
                    rpc = "AntForestRpcCall.transferEnergyForOneClickWatering",
                    detail = forestTaskActionDetail(item, "transferEnergyForOneClickWatering")
                )
                firstFailure = failure
                partialFailureMessages.add("$maskedName: ${failure.message}")
                Log.error(TAG, "森林任务🚿[${item.title}]推荐好友浇水失败[$maskedName] ${failure.message}")
            } else {
                val failureMessage = extractForestTaskFailureMessage(payload)
                partialFailureMessages.add("$maskedName: $failureMessage")
                Log.error(TAG, "森林任务🚿[${item.title}]推荐好友浇水失败[$maskedName] $failureMessage")
            }
        }
        if (TaskExecutionReport.current()?.forestWritesRestricted?.get() == true) {
            return TaskFlowActionResult.failure(
                TaskRpcFailureType.BUSINESS_LIMIT, code = "FOREST_RESTRICTED_THIS_ROUND", message = "本轮森林浇水受限",
                detail = forestTaskActionDetail(item, "transferEnergyForOneClickWatering"),
            ).copy(submissionStarted = wateredCount > 0 || firstFailure != null)
        }
        if (wateredCount <= 0) {
            return firstFailure ?: TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                code = "ONE_CLICK_WATERING_NO_PROGRESS",
                message = "随机浇水任务未形成有效浇水",
                rpc = "AntForestRpcCall.transferEnergyForOneClickWatering",
                detail = forestTaskActionDetail(item, "transferEnergyForOneClickWatering")
            )
        }
        if (partialFailureMessages.isNotEmpty()) {
            Log.error(TAG, "森林任务🚿[${item.title}]部分好友浇水失败: ${partialFailureMessages.joinToString(" | ")}")
        }
        val response = AntForestRpcCall.finishTask(
            item.sceneCode,
            item.type,
            AntForestRpcCall.FOREST_TASK_ACTION_SOURCE,
        )
        if (response.isBlank()) {
            return emptyForestTaskActionResponse("AntForestRpcCall.finishTask", item, "oneClickWateringFinishTask")
        }
        val finishTaskResponse = JSONObject(response)
        return when {
            isForestTaskAlreadyHandled(finishTaskResponse) -> TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.TERMINAL_DONE,
                code = extractForestTaskFailureCode(finishTaskResponse),
                message = extractForestTaskFailureMessage(finishTaskResponse),
                rpc = "AntForestRpcCall.finishTask",
                raw = finishTaskResponse.toString(),
                detail = forestTaskActionDetail(item, "oneClickWateringFinishTask")
            )

            ResChecker.checkRes(TAG, "完成随机浇水任务失败:", finishTaskResponse) -> {
                val daySuffix = totalCountByDay?.let { " 今日总浇水${it}次" }.orEmpty()
                Log.forest("森林任务🧾️[${item.title}]随机浇水完成#好友${wateredCount}位$daySuffix")
                TaskFlowActionResult.success(refreshAfterAction = true)
            }

            else -> forestTaskActionFailureResult(
                response = finishTaskResponse,
                rpc = "AntForestRpcCall.finishTask",
                detail = forestTaskActionDetail(item, "oneClickWateringFinishTask")
            )
        }
    }

    private fun emptyForestTaskActionResponse(
        rpc: String,
        item: TaskFlowItem,
        action: String
    ): TaskFlowActionResult {
        return TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.RETRYABLE_RPC,
            message = "${action}返回空",
            rpc = rpc,
            detail = forestTaskActionDetail(item, action),
            stopCurrentRound = true
        )
    }

    private fun missingForestTaskRawResult(item: TaskFlowItem, action: String): TaskFlowActionResult {
        return TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            message = "缺少森林任务原始数据",
            rpc = "ForestTaskFlowAdapter.$action",
            detail = forestTaskActionDetail(item, action)
        )
    }

    private fun forestTaskActionFailureResult(
        response: JSONObject,
        rpc: String,
        detail: String
    ): TaskFlowActionResult {
        val code = extractForestTaskFailureCode(response)
        val message = extractForestTaskFailureMessage(response)
        return TaskFlowActionResult.failure(
            failureType = classifyForestTaskFailure(response),
            code = code,
            message = message,
            rpc = rpc,
            raw = response.toString(),
            detail = detail
        )
    }

    private fun forestTaskActionDetail(item: TaskFlowItem, action: String): String {
        return "taskType=${item.type} sceneCode=${item.sceneCode} action=$action"
    }

    private fun buildForestTaskKey(sceneCode: String, taskType: String): String {
        return "$sceneCode#$taskType"
    }

    private fun buildForestTaskCanonicalKey(
        taskInfo: JSONObject,
        taskBaseInfo: JSONObject,
        taskTitle: String
    ): String {
        val sceneCode = taskBaseInfo.optString("sceneCode")
        val taskType = taskBaseInfo.optString("taskType")
        if (sceneCode.isNotBlank() && taskType.isNotBlank()) {
            return buildForestTaskKey(sceneCode, taskType)
        }

        val bizInfo = parseTaskBizInfo(taskBaseInfo)
        val groupId = sequenceOf(
            taskBaseInfo.optString("groupId"),
            taskInfo.optString("groupId"),
            bizInfo.optString("groupId")
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        return listOf(groupId, taskType, taskTitle)
            .filter { it.isNotBlank() }
            .joinToString("#")
            .ifBlank { taskInfo.toString().hashCode().toString() }
    }

    private fun forestTaskItemKey(item: TaskFlowItem): String {
        return item.raw?.optString("taskKey")
            ?.takeIf { it.isNotBlank() }
            ?: buildForestTaskKey(item.sceneCode, item.type)
    }

    private fun hasForestTaskChildren(item: TaskFlowItem): Boolean {
        return item.raw?.optBoolean("hasChildren", false) == true
    }

    private fun hasEnergyRainCollectHint(takeLookEndPayload: JSONObject): Boolean {
        val extInfo = takeLookEndPayload.optJSONObject("extInfoInTakeLookEnd") ?: return false
        val hintTitles = listOf("energyGrant", "energyPlay").mapNotNull { key ->
            extInfo.optJSONObject(key)?.optString("title")?.takeIf { it.isNotBlank() }
        }
        return hintTitles.any { title ->
            title.contains("还能收取") || title.contains("还可收取")
        }
    }

    private fun queryTakeLookEndPayload(source: String? = null): JSONObject? {
        val actualSource = source?.takeIf { it.isNotBlank() }
        val sourceName = if (actualSource.isNullOrBlank()) {
            "takeLookEnd"
        } else {
            "takeLookEnd($actualSource)"
        }
        return queryForestTaskSource(sourceName) {
            if (actualSource.isNullOrBlank()) {
                AntForestRpcCall.takeLookEnd()
            } else {
                AntForestRpcCall.takeLookEnd(actualSource)
            }
        }
    }

    private fun processTakeLookEndTaskList(source: String? = null, takeLookEndPayload: JSONObject? = null) {
        try {
            if (receiveForestTaskAward?.value != true) {
                return
            }
            if (takeLookEndPayload?.optBoolean("showTaskList", false) != true) {
                return
            }
            val actualSource = source?.takeIf { it.isNotBlank() }
            val sourceName = if (actualSource.isNullOrBlank()) {
                "take_look_end_task_list"
            } else {
                "take_look_end_task_list($actualSource)"
            }
            val taskResponse = queryForestTaskSource(sourceName) {
                if (actualSource.isNullOrBlank()) {
                    AntForestRpcCall.queryTakeLookEndTaskList()
                } else {
                    AntForestRpcCall.queryTakeLookEndTaskList(actualSource)
                }
            } ?: return

            val seenTaskKeys = mutableSetOf<String>()
            val taskNodes = collectForestTaskNodes(taskResponse)
            for (taskNode in taskNodes) {
                handleForestTaskNodeRewardOnly(taskNode, seenTaskKeys)
            }
        } catch (t: Throwable) {
            handleException("processTakeLookEndTaskList", t)
        }
    }

    internal suspend fun handleEnergyRainPostFlow() {
        try {
            val takeLookEndPayload = queryTakeLookEndPayload(AntForestRpcCall.BACK_FROM_ENERGY_RAIN_SOURCE)
            if (takeLookEndPayload != null && hasEnergyRainCollectHint(takeLookEndPayload)) {
                Log.forest("能量雨收尾页提示仍有可收取机会，补做一次显式检查")
                val refreshedTakeLookEndPayload = collectEnergyByTakeLook(AntForestRpcCall.BACK_FROM_ENERGY_RAIN_SOURCE)
                if (refreshedTakeLookEndPayload == null) {
                    processTakeLookEndTaskList(AntForestRpcCall.BACK_FROM_ENERGY_RAIN_SOURCE, takeLookEndPayload)
                }
                return
            }
            processTakeLookEndTaskList(AntForestRpcCall.BACK_FROM_ENERGY_RAIN_SOURCE, takeLookEndPayload)
        } catch (t: Throwable) {
            handleException("handleEnergyRainPostFlow", t)
        }
    }

    internal fun expressTaskFlowAdapter(): TaskFlowAdapter {
        var entered = false
        return object : TaskFlowAdapter by ForestTaskFlowAdapter(
            taskSources = emptyList(), targetTaskTypes = setOf("KUAIDI_VITALITY"),
        ) {
            override val flowName = "快递森林活力值"
            override val stateScope: String = flowName

            override fun query(): JSONObject {
                if (!entered) {
                    val home = JSONObject(AntForestRpcCall.queryHomePage("kuaidivitality"))
                    if (!ResChecker.checkRes(TAG, home)) return home
                    entered = true
                }
                val tasks = JSONObject(AntForestRpcCall.queryTaskList(
                    "home_task_list", "kuaidivitality", JSONObject().put("firstTaskType", "KUAIDI_VITALITY"),
                ))
                if (!ResChecker.checkRes(TAG, tasks)) return tasks
                return JSONObject().put("success", true).put("responses", JSONArray().put(
                    JSONObject().put("sourceName", "kuaidivitality").put("payload", tasks),
                ))
            }

            override fun isQuerySuccess(response: JSONObject): Boolean =
                response.optBoolean("success") && response.optJSONArray("responses") != null
        }
    }

    private inner class ForestTaskFlowAdapter(
        private val taskSources: List<Pair<String, () -> String>>,
        private val targetTaskTypes: Set<String> = emptySet(),
        private val fallbackTaskSources: List<Pair<String, () -> String>> = emptyList()
    ) : TaskFlowAdapter {
        override val moduleName: String = forestTaskBlacklistModule
        override val flowName: String = "森林任务"
        private val greenPracticeManualOnlyLogged = mutableSetOf<String>()
        private val duplicateSkipLogged = mutableSetOf<String>()

        override fun query(): JSONObject {
            val responseArray = JSONArray()
            val failures = JSONArray()
            val uniqueSigns = linkedMapOf<String, JSONObject>()
            var queriedHomeTaskList = false
            var homeTaskListHasItems = false

            fun appendTaskResponse(sourceName: String, taskResponse: JSONObject): Boolean {
                responseArray.put(
                    JSONObject()
                        .put("sourceName", sourceName)
                        .put("payload", taskResponse)
                )
                if (!Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_SIGN_DONE)) {
                    if (sourceName == "popupTask") {
                        appendSignInfo(taskResponse.optJSONObject("energySignVO"), uniqueSigns)
                    }
                    appendSignInfo(taskResponse.optJSONArray("forestSignVOList"), uniqueSigns)
                }
                return collectForestTaskNodes(taskResponse).isNotEmpty()
            }

            for ((sourceName, request) in taskSources) {
                val taskResponse = queryForestTaskSource(sourceName, failures, request) ?: continue
                if (sourceName == "home_task_list") {
                    queriedHomeTaskList = true
                    homeTaskListHasItems = appendTaskResponse(sourceName, taskResponse)
                } else {
                    appendTaskResponse(sourceName, taskResponse)
                }
            }

            if (queriedHomeTaskList && !homeTaskListHasItems) {
                for ((sourceName, request) in fallbackTaskSources) {
                    val taskResponse = queryForestTaskSource(sourceName, failures, request) ?: continue
                    appendTaskResponse(sourceName, taskResponse)
                }
            }

            val signArray = JSONArray()
            uniqueSigns.values.forEach { signArray.put(it) }
            return JSONObject()
                .put("success", responseArray.length() > 0)
                .put("responses", responseArray)
                .put("failures", failures)
                .put("signs", signArray)
        }

        override fun isQuerySuccess(response: JSONObject): Boolean {
            return response.optBoolean("success") && response.optJSONArray("responses") != null
        }

        override fun isQueryComplete(response: JSONObject): Boolean {
            return isQuerySuccess(response) && (response.optJSONArray("failures")?.length() ?: 0) == 0
        }



        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val items = mutableListOf<TaskFlowItem>()
            val signs = response.optJSONArray("signs")
            if (targetTaskTypes.isEmpty() && signs != null && hasPendingForestSign(signs)) {
                items.add(
                    TaskFlowItem(
                        id = FOREST_SIGN_TASK_TYPE,
                        title = "森林签到",
                        status = TaskStatus.TODO.name,
                        type = FOREST_SIGN_TASK_TYPE,
                        actionType = "SIGN",
                        blacklistKeys = emptyList(),
                        raw = JSONObject().put("signs", signs),
                        progress = "signCount=${signs.length()}"
                    )
                )
            }

            val uniqueTasks = linkedMapOf<String, ForestTaskCandidate>()
            val duplicateSourceSkipCounts = linkedMapOf<String, Int>()
            fun recordDuplicateSource(taskKey: String, sourceName: String, item: TaskFlowItem) {
                duplicateSourceSkipCounts[sourceName] = (duplicateSourceSkipCounts[sourceName] ?: 0) + 1
                if (duplicateSkipLogged.add("$taskKey|$sourceName")) {
                    Log.debug(TAG, "森林任务[${item.title}] 已从更优来源收敛，跳过重复来源[$sourceName]")
                }
            }
            val responses = response.optJSONArray("responses") ?: return items
            for (i in 0 until responses.length()) {
                val responseItem = responses.optJSONObject(i) ?: continue
                val sourceName = responseItem.optString("sourceName")
                val payload = responseItem.optJSONObject("payload") ?: continue
                val taskNodes = collectForestTaskNodes(payload)
                for (taskInfo in taskNodes) {
                    val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: continue
                    val taskType = taskBaseInfo.optString("taskType")
                    val sceneCode = taskBaseInfo.optString("sceneCode")
                    if (taskType.isBlank() || sceneCode.isBlank()) {
                        continue
                    }
                    if (targetTaskTypes.isNotEmpty() && taskType !in targetTaskTypes) {
                        continue
                    }
                    if (taskBaseInfo.optString("taskMode") == "STATIC_GUIDE_SPACE") {
                        if (duplicateSkipLogged.add("$sceneCode|$taskType|STATIC_GUIDE_SPACE")) {
                            Log.forest("森林静态入口[${getForestTaskTitle(taskBaseInfo, taskType)}]不提交任务完成RPC")
                        }
                        continue
                    }
                    val bizInfo = parseTaskBizInfo(taskBaseInfo)
                    val taskRights = parseTaskRights(taskInfo)
                    val awardCount = taskRights.optInt("awardCount", 0)
                    val taskStatus = taskBaseInfo.optString("taskStatus")
                    val taskProgress = taskBaseInfo.optInt("taskProgress", 0)
                    val taskRequire = taskBaseInfo.optInt("taskRequire", 0).takeIf { it > 0 }
                    val hasChildren = taskInfo.optJSONArray("childTaskTypeList")?.length()?.let { it > 0 } ?: false
                    val taskTitle = getForestTaskTitle(taskBaseInfo, taskType)
                    val taskKey = buildForestTaskCanonicalKey(taskInfo, taskBaseInfo, taskTitle)
                    val raw = JSONObject()
                        .put("taskInfo", taskInfo)
                        .put("taskBaseInfo", taskBaseInfo)
                        .put("bizInfo", bizInfo)
                        .put("taskRights", taskRights)
                        .put("taskKey", taskKey)
                        .put("sourceName", sourceName)
                        .put("awardCount", awardCount)
                        .put("hasChildren", hasChildren)

                    val item = TaskFlowItem(
                        id = taskType,
                        title = taskTitle,
                        status = taskStatus,
                        type = taskType,
                        sceneCode = sceneCode,
                        actionType = taskBaseInfo.optString("actionType")
                            .ifBlank { bizInfo.optString("actionType") },
                        blacklistKeys = listOf(taskType),
                        raw = raw,
                        progress = "award=$awardCount claimed=${taskRights.optInt("alreadyReceiveAwardCount")} rights=${taskRights.optInt("rightsTimes")} progress=$taskProgress/${taskRequire ?: 0}",
                        current = taskProgress,
                        limit = taskRequire
                    )
                    val existing = uniqueTasks[taskKey]
                    if (existing == null) {
                        uniqueTasks[taskKey] = ForestTaskCandidate(item, sourceName)
                    } else if (shouldPreferForestTaskCandidate(item, sourceName, existing)) {
                        uniqueTasks[taskKey] = ForestTaskCandidate(item, sourceName)
                        recordDuplicateSource(taskKey, existing.sourceName, existing.item)
                    } else {
                        recordDuplicateSource(taskKey, sourceName, item)
                    }
                }
            }
            items.addAll(uniqueTasks.values.map { it.item })
            logDuplicateSourceSummary(duplicateSourceSkipCounts)
            return items
        }

        private fun logDuplicateSourceSummary(duplicateSourceSkipCounts: Map<String, Int>) {
            if (duplicateSourceSkipCounts.isEmpty()) {
                return
            }
            val total = duplicateSourceSkipCounts.values.sum()
            val sourceSummary = duplicateSourceSkipCounts.entries.joinToString(", ") { (source, count) ->
                "$source=$count"
            }
            Log.forest("森林任务来源收敛: 跳过重复来源${total}项（$sourceSummary）")
        }

        private fun shouldPreferForestTaskCandidate(
            candidate: TaskFlowItem,
            sourceName: String,
            existing: ForestTaskCandidate
        ): Boolean {
            val candidatePhasePriority = forestTaskPhasePriority(mapPhase(candidate))
            val existingPhasePriority = forestTaskPhasePriority(mapPhase(existing.item))
            if (candidatePhasePriority != existingPhasePriority) {
                return candidatePhasePriority < existingPhasePriority
            }
            return forestTaskSourcePriority(sourceName) < forestTaskSourcePriority(existing.sourceName)
        }

        private fun forestTaskPhasePriority(phase: TaskFlowPhase): Int {
            return when (phase) {
                TaskFlowPhase.REWARD_READY -> 0
                TaskFlowPhase.READY_TO_COMPLETE -> 1
                TaskFlowPhase.BUSINESS_ACTION -> 2
                TaskFlowPhase.UNSUPPORTED -> 3
                TaskFlowPhase.TERMINAL -> 4
                else -> 5
            }
        }

        private fun forestTaskSourcePriority(sourceName: String): Int {
            return when (sourceName) {
                "popupTask" -> 0
                "home_leaves_task_list" -> 1
                "take_look_end_task_list" -> 2
                "home_task_list" -> 3
                "open_green_home_task_list" -> 4
                else -> 5
            }
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            if (item.type == FOREST_SIGN_TASK_TYPE) {
                return TaskFlowPhase.READY_TO_COMPLETE
            }
            if (isEnergyRainTaskCenterTaskType(item.type)) {
                return TaskFlowPhase.TERMINAL
            }
            if (item.type == "ZHRW_HUIYUANjiaoshui_202608" &&
                item.status in setOf(TaskStatus.TODO.name, "WAIT_COMPLETE")
            ) return TaskFlowPhase.READY_TO_COMPLETE
            if (isAccumulatedEffectiveTask(item)) {
                return when (item.status.uppercase(Locale.ROOT)) {
                    TaskStatus.FINISHED.name,
                    "COMPLETE",
                    "WAIT_RECEIVE",
                    "TO_RECEIVE" -> TaskFlowPhase.REWARD_READY

                    TaskStatus.RECEIVED.name,
                    "HAS_RECEIVED",
                    "DONE",
                    "COMPLETED" -> TaskFlowPhase.TERMINAL

                    else -> TaskFlowPhase.BUSINESS_ACTION
                }
            }
            return when (item.status) {
                TaskStatus.FINISHED.name,
                "COMPLETE",
                "WAIT_RECEIVE",
                "TO_RECEIVE" -> TaskFlowPhase.REWARD_READY

                TaskStatus.TODO.name,
                "WAIT_COMPLETE" -> when {
                    isGreenPracticeRewardReady(item) -> TaskFlowPhase.REWARD_READY
                    isGreenPracticeChildItem(item) -> TaskFlowPhase.BUSINESS_ACTION
                    isGreenPracticeParentItem(item) -> {
                        if (isGreenPracticeParentWithoutAutoAction(item)) {
                            TaskFlowPhase.UNSUPPORTED
                        } else {
                            TaskFlowPhase.READY_TO_COMPLETE
                        }
                    }
                    hasForestTaskChildren(item) -> TaskFlowPhase.BUSINESS_ACTION
                    item.raw?.optJSONObject("taskBaseInfo")?.optString("taskProdPlayType") == "OTHER" &&
                        item.raw?.optJSONObject("bizInfo")?.opt("autoCompleteTask") == false &&
                        GameCenterPlayRpcCall.describeTask(item.raw).let { descriptor ->
                            descriptor.externalGameCenterUrl == null && descriptor.objects.none { it.optBoolean("isStrollTask") }
                        } -> TaskFlowPhase.BUSINESS_ACTION
                    else -> TaskFlowPhase.READY_TO_COMPLETE
                }

                TaskStatus.RECEIVED.name,
                "HAS_RECEIVED",
                "DONE",
                "COMPLETED" -> TaskFlowPhase.TERMINAL

                else -> TaskFlowPhase.UNKNOWN
            }
        }

        private fun isGreenPracticeRewardReady(item: TaskFlowItem): Boolean {
            if (!isGreenPracticeParentItem(item)) {
                return false
            }
            val rights = item.raw?.optJSONObject("taskRights")
            if (rights != null && rights.has("rightsTimes") && rights.has("totalAwardCount") && rights.has("alreadyReceiveAwardCount")) {
                return rights.optInt("rightsTimes") > 0 && rights.optInt("totalAwardCount") > rights.optInt("alreadyReceiveAwardCount")
            }
            val current = item.current ?: return false
            val limit = item.limit ?: return false
            return limit > 0 && current >= limit
        }

        private fun isAccumulatedEffectiveTask(item: TaskFlowItem): Boolean {
            val taskBaseInfo = item.raw?.optJSONObject("taskBaseInfo") ?: return false
            if (item.type == "FOREST_CONTINUOUS_COLLECT_ENERGY_7" &&
                taskBaseInfo.optString("taskMode") == "CONSECUTIVE_ANTIEP"
            ) {
                return true
            }
            if (taskBaseInfo.optString("taskMode") != "ACC_ANTIEP") {
                return false
            }
            return parseTaskBizInfo(taskBaseInfo).optString("taskAccEffectiveType") == "ACC_EFFECTIVE_TASK"
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            if (Thread.currentThread().isInterrupted || isGreenPracticeChildItem(item)) {
                return true
            }
            val taskKey = forestTaskItemKey(item)
            val phase = mapPhase(item)
            if (item.type == ONE_CLICK_WATERING_TASK_TYPE &&
                phase == TaskFlowPhase.READY_TO_COMPLETE &&
                !isForestWateringEnabled()
            ) {
                if (duplicateSkipLogged.add("$taskKey|watering-disabled")) {
                    Log.forest("森林任务[${item.title}] 浇水总开关关闭，跳过自动随机浇水完成")
                }
                return true
            }
            if (phase != TaskFlowPhase.REWARD_READY && isGreenPracticeParentWithoutAutoAction(item)) {
                val logKey = item.id.ifBlank { item.title }
                if (greenPracticeManualOnlyLogged.add(logKey)) {
                    Log.forest("森林任务[${item.title}] 绿色践行剩余任务需真实行为或已在黑名单，保留待手动完成后领奖")
                }
                return true
            }
            return false
        }

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean =
            mapPhase(item) != TaskFlowPhase.TERMINAL && !super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            return receiveForestTaskReward(item)
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            if (item.type == FOREST_SIGN_TASK_TYPE) {
                val signs = item.raw?.optJSONArray("signs") ?: JSONArray()
                return completeForestSignTasks(signs)
            }
            if (item.type == ONE_CLICK_WATERING_TASK_TYPE) {
                return completeOneClickWateringTask(item)
            }
            if (item.type == "ZHRW_HUIYUANjiaoshui_202608") {
                val result = waterMemberPlant()
                return if (result.success) {
                    TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION,
                        "绿植浇水已确认，回查森林任务并领奖", refreshAfterAction = true)
                } else result
            }
            if (isGreenPracticeParentItem(item)) {
                val taskInfo = item.raw?.optJSONObject("taskInfo")
                    ?: return missingForestTaskRawResult(item, "finishGreenPracticeTask")
                return if (handleGreenPracticeTask(taskInfo)) {
                    TaskFlowActionResult.success()
                } else {
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "绿色践行任务本轮未推进",
                        rpc = "AntForestRpcCall.finishTask",
                        detail = forestTaskActionDetail(item, "finishGreenPracticeTask")
                    )
                }
            }
            if (item.type == LEGACY_FOREST_GAME_TASK_TYPE) {
                return completeLegacyForestGameTaskResult(item)
            }
            return completeOrdinaryForestTask(item)
        }

        override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String {
            if (item.type == FOREST_SIGN_TASK_TYPE) {
                return "${action.logName}:$FOREST_SIGN_TASK_TYPE"
            }
            val taskKey = forestTaskItemKey(item)
            return when (action) {
                TaskFlowAction.RECEIVE -> "receive:$taskKey"
                TaskFlowAction.COMPLETE -> "complete:$taskKey"
                else -> super<TaskFlowAdapter>.actionKey(item, action)
            }
        }

        override fun afterSuccess(item: TaskFlowItem, action: TaskFlowAction, result: TaskFlowActionResult) {
            if (item.type != FOREST_SIGN_TASK_TYPE && action == TaskFlowAction.COMPLETE) {
                forestTaskTryCount.remove(buildForestTaskKey(item.sceneCode, item.type))
            }
        }

        override fun afterFailure(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
            decision: TaskFlowDecision
        ) {
            if (item.type != FOREST_SIGN_TASK_TYPE && action == TaskFlowAction.COMPLETE &&
                decision in setOf(TaskFlowDecision.MARK_HANDLED, TaskFlowDecision.BLACKLIST,
                    TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN)
            ) {
                forestTaskTryCount.remove(buildForestTaskKey(item.sceneCode, item.type))
            }
        }

        override fun logInfo(message: String) {
            Log.forest(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun hasPendingForestSign(signs: JSONArray): Boolean {
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_SIGN_DONE)) return false
            for (signIndex in 0 until signs.length()) {
                val forestSignVO = signs.optJSONObject(signIndex) ?: continue
                val currentSignKey = forestSignVO.optString("currentSignKey")
                val signRecords = forestSignVO.optJSONArray("signRecords") ?: continue
                for (recordIndex in 0 until signRecords.length()) {
                    val signRecord = signRecords.optJSONObject(recordIndex) ?: continue
                    if (signRecord.optString("signKey") == currentSignKey &&
                        !signRecord.optBoolean("signed", true)
                    ) {
                        return true
                    }
                }
            }
            return false
        }

        private fun isGreenPracticeParentItem(item: TaskFlowItem): Boolean {
            val taskBaseInfo = item.raw?.optJSONObject("taskBaseInfo") ?: return false
            return isGreenPracticeParentTask(taskBaseInfo, item.type)
        }

        private fun isGreenPracticeChildItem(item: TaskFlowItem): Boolean {
            val taskBaseInfo = item.raw?.optJSONObject("taskBaseInfo") ?: return false
            return isGreenPracticeChildTask(taskBaseInfo, item.type)
        }

        private fun isGreenPracticeParentWithoutAutoAction(item: TaskFlowItem): Boolean {
            val raw = item.raw ?: return false
            val taskBaseInfo = raw.optJSONObject("taskBaseInfo") ?: return false
            if (!isGreenPracticeParentTask(taskBaseInfo, item.type)) {
                return false
            }
            if (item.status != TaskStatus.TODO.name && item.status != "WAIT_COMPLETE") {
                return false
            }
            val taskInfo = raw.optJSONObject("taskInfo") ?: return false
            return !hasActionableGreenPracticeChild(taskInfo)
        }
    }

    /**
     * 森林任务:
     * 逛会员,去森林寻宝抽1t能量
     * 防治荒漠化和干旱日,给随机好友一键浇水
     * 开通高德活动领,去吉祥林许个愿
     * 逛森林集市得能量,逛一逛618会场
     * 逛一逛点淘得红包,去一淘签到领红包
     */
    internal fun receiveTaskAward() {
        try {
            val isSigned = Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_SIGN_DONE)
            val taskSources = mutableListOf(
                "popupTask" to { AntForestRpcCall.popupTask() },
                "home_leaves_task_list" to { AntForestRpcCall.queryLeafTaskList() },
                "take_look_end_task_list" to { AntForestRpcCall.queryTakeLookEndTaskList() },
                "open_green_home_task_list" to { AntForestRpcCall.queryOpenGreenHomeTaskList() },
                "open_green_project_task_list" to {
                    AntForestRpcCall.listTaskopengreen(
                        "ANTFOREST_PROJECT_TASK",
                        AntForestRpcCall.OPEN_GREEN_RIGHTS_SOURCE
                    )
                }
            )
            if (!isSigned) {
                taskSources.add("home_task_list" to { AntForestRpcCall.queryTaskList() })
            }
            TaskFlowEngine(
                ForestTaskFlowAdapter(taskSources = taskSources),
                roundSleepMs = 1275L
            ).run()
        } catch (t: Throwable) {
            handleException("receiveTaskAward", t)
        }
    }

    internal suspend fun closeEnergyRainGameDriveTask(
        request: EnergyRainCoroutine.EnergyRainGameDriveRequest
    ): EnergyRainCoroutine.EnergyRainGameDriveResult {
        return try {
            var gameCenterDriveResult: EnergyRainCoroutine.EnergyRainGameDriveResult? = null
            val attemptedSnapshots = mutableSetOf<String>()
            try {
                while (true) {
                    val context = syncEnergyRainGameCenterContext(request)
                    val tasks = linkedMapOf<String, EnergyRainGameCenterDeliveryTask>()
                    context.deliveryTasks.forEach { task ->
                        // 同一游戏的新手权益归森林乐园，不是能量雨的关联驱动。
                        if (task.sceneCode == FOREST_GAME_CENTER_NEW_USER_SCENE_CODE &&
                            task.sceneCode != request.sceneCode && task.taskType != request.driveTaskType &&
                            task.taskType != request.gameTaskType && task.status !in FOREST_LEYUAN_REWARD_READY_STATUSES
                        ) return@forEach
                        tasks["${task.sceneCode}#${task.taskType}#${task.appId}"] = task
                    }
                    context.triggerTasks.forEach { task ->
                        val key = "${task.sceneCode}#${task.taskType}#${task.appId.orEmpty()}"
                        val previous = tasks[key]
                        if (previous?.status in FOREST_LEYUAN_REWARD_READY_STATUSES &&
                            task.status !in FOREST_LEYUAN_REWARD_READY_STATUSES
                        ) return@forEach
                        tasks[key] = EnergyRainGameCenterDeliveryTask(
                            sourceName = "queryOptionalPlay",
                            sceneCode = task.sceneCode,
                            taskType = task.taskType,
                            status = task.status,
                            title = task.title,
                            appId = task.appId.orEmpty(),
                            awardCount = task.awardCount,
                            rightTimes = previous?.rightTimes ?: 0,
                            rightTimesLimit = previous?.rightTimesLimit ?: 0,
                            rawTasks = listOf(task.rawTask) + previous?.rawTasks.orEmpty(),
                        )
                    }
                    val pending = tasks.values
                        .sortedByDescending { it.status in FOREST_LEYUAN_REWARD_READY_STATUSES }
                        .associateBy { task ->
                            val progress = task.rawTasks.joinToString(";") { raw ->
                                val base = raw.optJSONObject("taskBaseInfo") ?: raw
                                "${base.optInt("taskProgress")}/${base.optInt("taskRequire")}"
                            }
                            "${task.sceneCode}#${task.taskType}#${task.appId}#${task.status}#" +
                                "${task.awardCount}#${task.rightTimes}/${task.rightTimesLimit}#$progress"
                        }.filterKeys { attemptedSnapshots.add(it) }
                    if (pending.isEmpty()) break
                    val result = closeEnergyRainGameCenterDeliveryTasks(request, pending) ?: break
                    if (result.status in setOf(
                            EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE,
                            EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED,
                            EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED,
                            EnergyRainCoroutine.EnergyRainGameDriveStatus.STOPPED,
                        )
                    ) return result
                    if (gameCenterDriveResult == null ||
                        result.status == EnergyRainCoroutine.EnergyRainGameDriveStatus.PROGRESSED
                    ) gameCenterDriveResult = result
                    delay(425)
                }
            } catch (e: Exception) {
                if (e is CancellationException || e is InterruptedException) throw e
                Log.printStackTrace(TAG, "能量雨游戏中心动作异常，停止对应机会任务及关联驱动", e)
                return EnergyRainCoroutine.EnergyRainGameDriveResult(
                    if (e is java.io.IOException) EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                    else EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE,
                    "游戏中心执行异常: ${e.message.orEmpty()}",
                )
            }
            val driveTaskType = request.driveTaskType.takeIf { it.isNotBlank() }
                ?: return gameCenterDriveResult ?: EnergyRainCoroutine.EnergyRainGameDriveResult(
                    EnergyRainCoroutine.EnergyRainGameDriveStatus.NOT_FOUND,
                    "缺少普通森林驱动任务类型"
                )
            if (TaskBlacklist.isTaskInBlacklist(forestTaskBlacklistModule, driveTaskType)) {
                return gameCenterDriveResult ?: EnergyRainCoroutine.EnergyRainGameDriveResult(
                    EnergyRainCoroutine.EnergyRainGameDriveStatus.SKIPPED_BLACKLISTED,
                    "普通森林驱动任务已在黑名单: $driveTaskType"
                )
            }
            val taskSources = listOf(
                "energy_rain_drive_listTaskByIds" to {
                    AntForestRpcCall.listTaskByIdsopengreen(
                        "ANTFOREST_VITALITY_TASK",
                        "antforest",
                        listOf(driveTaskType)
                    )
                },
                "energy_rain_drive_take_look_end" to {
                    AntForestRpcCall.queryTakeLookEndTaskList(AntForestRpcCall.BACK_FROM_ENERGY_RAIN_SOURCE)
                },
                "energy_rain_drive_home_task_list" to { AntForestRpcCall.queryTaskList() }
            )
            var driveTaskCompleted = false
            var driveFailure: TaskRpcFailureType? = null
            val ordinaryAdapter = ForestTaskFlowAdapter(
                taskSources = taskSources,
                targetTaskTypes = setOf(driveTaskType),
            )
            val driveAdapter = object : TaskFlowAdapter by ordinaryAdapter {
                override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                    val raw = item.raw
                    val base = raw?.optJSONObject("taskBaseInfo")
                    val prodPlayParam = when (val value = base?.opt("prodPlayParam")) {
                        is JSONObject -> value
                        is String -> runCatching { JSONObject(value) }.getOrNull()
                        else -> null
                    }
                    val decision = GameCenterPlayRpcCall.resolveTaskAction(
                        raw?.optJSONObject("taskInfo"), base, raw?.optJSONObject("bizInfo"),
                        prodPlayParam, directFinishSupported = true,
                    )
                    val contract = decision.contract
                    if (contract != null) {
                        val duration = GameCenterPlayRpcCall.advanceDuration(
                            "energyRainDuration:${item.sceneCode}:${item.type}", contract,
                        )
                        if (!duration.success) return duration
                    }
                    val result = ordinaryAdapter.complete(item)
                    return if (result.failureType == TaskRpcFailureType.TERMINAL_DONE &&
                        result.code !in setOf("400000030", "400000008", "B000000008")
                    ) result.copy(failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW) else result
                }

                override fun receive(item: TaskFlowItem): TaskFlowActionResult {
                    val result = ordinaryAdapter.receive(item)
                    return if (result.failureType == TaskRpcFailureType.TERMINAL_DONE &&
                        result.code !in setOf("400000030", "400000008", "B000000008")
                    ) result.copy(failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW) else result
                }

                override fun afterFailure(
                    item: TaskFlowItem,
                    action: TaskFlowAction,
                    result: TaskFlowActionResult,
                    decision: TaskFlowDecision,
                ) {
                    ordinaryAdapter.afterFailure(item, action, result, decision)
                    if (result.failureType != TaskRpcFailureType.TERMINAL_DONE &&
                        (driveFailure == null || driveFailure == TaskRpcFailureType.RETRYABLE_RPC)
                    ) driveFailure = result.failureType
                }

                override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
                    driveTaskCompleted = snapshot.totalTasks > 0
                }
            }
            val runResult = TaskFlowEngine(driveAdapter, roundSleepMs = 425L).run()

            val gameCenterMessage = gameCenterDriveResult?.message
                ?.takeIf { it.isNotBlank() }
                ?.let { " gameCenter=[$it]" }
                .orEmpty()
            val message = "gameTask=${request.gameTaskType}(${request.gameTaskStatus}) " +
                "driveTask=$driveTaskType$gameCenterMessage"
            val status = when {
                runResult.interrupted -> EnergyRainCoroutine.EnergyRainGameDriveStatus.STOPPED
                driveFailure == TaskRpcFailureType.RETRYABLE_RPC ||
                    driveFailure == null && runResult.stopped -> EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                runResult.failureCount > 0 -> EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                gameCenterDriveResult?.status == EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE ->
                    EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                gameCenterDriveResult?.status == EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED ->
                    EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED
                gameCenterDriveResult?.status == EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED ->
                    EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                runResult.stopped -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NO_PROGRESS
                runResult.completed && driveTaskCompleted -> EnergyRainCoroutine.EnergyRainGameDriveStatus.CONFIRMED_DONE
                runResult.progressed -> EnergyRainCoroutine.EnergyRainGameDriveStatus.PROGRESSED
                gameCenterDriveResult != null -> gameCenterDriveResult.status
                runResult.actionAttempted -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NO_PROGRESS
                else -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NOT_FOUND
            }
            EnergyRainCoroutine.EnergyRainGameDriveResult(status, message)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            handleException("closeEnergyRainGameDriveTask", t)
            EnergyRainCoroutine.EnergyRainGameDriveResult(
                if (t is java.io.IOException) EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                else EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE,
                "森林任务执行异常: ${t.message.orEmpty()}"
            )
        }
    }

    private data class EnergyRainGameCenterContext(
        val triggerTasks: List<ForestLeyuanOptionalTask> = emptyList(),
        val deliveryTasks: List<EnergyRainGameCenterDeliveryTask> = emptyList()
    )

    private data class EnergyRainGameCenterDeliveryTask(
        val sourceName: String,
        val sceneCode: String,
        val taskType: String,
        val status: String,
        val title: String,
        val appId: String,
        val awardCount: Int,
        val rightTimes: Int,
        val rightTimesLimit: Int,
        val rawTasks: List<JSONObject>,
    )

    private fun syncEnergyRainGameCenterContext(
        request: EnergyRainCoroutine.EnergyRainGameDriveRequest
    ): EnergyRainGameCenterContext {
        rememberForestGameCenterApp(request.appId)
        var triggerTasks = emptyList<ForestLeyuanOptionalTask>()
        val deliveryTasks = linkedMapOf<String, EnergyRainGameCenterDeliveryTask>()
        val appSuffix = request.appId?.takeIf { it.isNotBlank() }?.let { " appId=$it" }.orEmpty()
        val progressSuffix = " progress=${request.taskProgress}/${request.taskRequire}"
        Log.forest(
            "能量雨游戏任务[${request.gameTaskTitle}]同步森林游戏中心上下文" +
                "$appSuffix scene=${request.sceneCode}$progressSuffix"
        )
        syncEnergyRainGameCenterResponse("queryGameList") {
            AntForestRpcCall.queryGameList(currentForestGameCenterRecentAppRecords())
        }?.let { payload ->
            appendEnergyRainGameCenterDeliveryTasks("queryGameList", payload, request.appId, deliveryTasks)
        }
        syncEnergyRainGameCenterResponse("queryOptionalPlay") {
            AntForestRpcCall.queryOptionalPlay(currentForestGameCenterRecentAppRecords())
        }?.let { payload ->
            triggerTasks = extractEnergyRainGameCenterTriggerTasks(
                payload,
                request.appId,
                request.sceneCode
            )
            appendEnergyRainGameCenterDeliveryTasks("queryOptionalPlay", payload, request.appId, deliveryTasks)
        }
        return EnergyRainGameCenterContext(
            triggerTasks = triggerTasks,
            deliveryTasks = deliveryTasks.values.toList()
        )
    }

    private fun extractEnergyRainGameCenterTriggerTasks(
        payload: JSONObject,
        requestAppId: String?,
        sceneCode: String,
    ): List<ForestLeyuanOptionalTask> {
        if (requestAppId.isNullOrBlank()) {
            return emptyList()
        }
        return parseForestGameCenterOptionalTasks(payload).filter { task ->
            task.sceneCode == sceneCode &&
                (task.status in FOREST_LEYUAN_PROGRESS_PENDING_STATUSES ||
                    task.status in FOREST_LEYUAN_REWARD_READY_STATUSES) &&
                task.appId == requestAppId
        }
    }

    private fun syncEnergyRainGameCenterResponse(
        sourceName: String,
        request: () -> String
    ): JSONObject? {
        try {
            val response = request()
            if (response.isBlank()) {
                Log.error(TAG, "能量雨游戏中心上下文[$sourceName]返回空，本轮继续独立驱动")
                return null
            }
            val payload = JSONObject(response)
            rememberForestGameCenterAppIds(payload)
            if (!ResChecker.checkRes(TAG, payload)) {
                val msg = payload.optString("desc").ifBlank {
                    payload.optString("resultDesc").ifBlank { payload.optString("memo") }
                }
                Log.error(TAG, "能量雨游戏中心上下文[$sourceName]查询失败: $msg raw=$payload")
                return null
            }
            return payload
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            Log.printStackTrace(TAG, "能量雨游戏中心上下文[$sourceName]同步异常", t)
            return null
        }
    }

    private fun appendEnergyRainGameCenterDeliveryTasks(
        sourceName: String,
        source: Any?,
        requestAppId: String?,
        deliveryTasks: MutableMap<String, EnergyRainGameCenterDeliveryTask>
    ) {
        when (source) {
            is JSONObject -> {
                val appId = source.optString("appId")
                    .ifBlank { extractForestTaskAppId(source.optString("gameUrl")).orEmpty() }
                    .ifBlank { extractForestTaskAppId(source.optString("targetUrl")).orEmpty() }
                val deliveryBenefitList = source.optJSONArray("deliveryBenefitList")
                if (!requestAppId.isNullOrBlank() &&
                    appId == requestAppId &&
                    deliveryBenefitList != null
                ) {
                    val title = source.optString("title")
                        .ifBlank { source.optString("desc") }
                        .ifBlank { requestAppId }
                    for (i in 0 until deliveryBenefitList.length()) {
                        val deliveryBenefit = deliveryBenefitList.optJSONObject(i) ?: continue
                        if (!deliveryBenefit.optString("benefitType").equals("IEP_REQUEST", true)) {
                            continue
                        }
                        val tracer = deliveryBenefit.optString("iepTaskTracer")
                        val taskType = deliveryBenefit.optString("iepTaskId")
                            .ifBlank { extractForestGameCenterTracerField(tracer, "taskType") }
                        if (taskType.isBlank()) {
                            continue
                        }
                        val sceneCode = extractForestGameCenterTracerField(tracer, "sceneCode")
                            .ifBlank { FOREST_GAME_CENTER_NEW_USER_SCENE_CODE }
                        val taskStatus = extractForestGameCenterTracerField(tracer, "taskStatus")
                            .ifBlank { deliveryBenefit.optString("taskStatus") }
                            .ifBlank { "TODO" }
                        val rightTimes = optForestGameCenterInt(deliveryBenefit, "rightTimes")
                        val rightTimesLimit = optForestGameCenterInt(deliveryBenefit, "rightTimesLimit")
                        if (isForestGameCenterDeliveryTerminal(taskStatus) ||
                            (taskStatus !in FOREST_LEYUAN_REWARD_READY_STATUSES &&
                                rightTimesLimit > 0 && rightTimes >= rightTimesLimit)
                        ) {
                            continue
                        }
                        val key = "$sceneCode#$taskType#$appId"
                        val previous = deliveryTasks[key]
                        if (previous != null && (previous.status in FOREST_LEYUAN_REWARD_READY_STATUSES ||
                                taskStatus !in FOREST_LEYUAN_REWARD_READY_STATUSES)
                        ) continue
                        deliveryTasks[key] = EnergyRainGameCenterDeliveryTask(
                            sourceName = sourceName,
                            sceneCode = sceneCode,
                            taskType = taskType,
                            status = taskStatus,
                            title = title,
                            appId = appId,
                            awardCount = optForestGameCenterInt(deliveryBenefit, "awardCount"),
                            rightTimes = rightTimes,
                            rightTimesLimit = rightTimesLimit,
                            rawTasks = listOf(deliveryBenefit, source),
                        )
                    }
                }
                val keys = source.keys()
                while (keys.hasNext()) {
                    appendEnergyRainGameCenterDeliveryTasks(
                        sourceName,
                        source.opt(keys.next()),
                        requestAppId,
                        deliveryTasks
                    )
                }
            }

            is JSONArray -> {
                for (index in 0 until source.length()) {
                    appendEnergyRainGameCenterDeliveryTasks(
                        sourceName,
                        source.opt(index),
                        requestAppId,
                        deliveryTasks
                    )
                }
            }
        }
    }

    private suspend fun closeEnergyRainGameCenterDeliveryTasks(
        request: EnergyRainCoroutine.EnergyRainGameDriveRequest,
        deliveryTasks: Map<String, EnergyRainGameCenterDeliveryTask>
    ): EnergyRainCoroutine.EnergyRainGameDriveResult? {
        if (deliveryTasks.isEmpty()) return null
        var progressed = false
        var failure: EnergyRainCoroutine.EnergyRainGameDriveStatus? = null
        val failedStages = TaskBlacklist.getBlacklist(forestTaskBlacklistModule)
        for ((stage, task) in deliveryTasks) {
            if (stage in failedStages) continue
            if (task.status in FOREST_LEYUAN_REWARD_READY_STATUSES) {
                val awardStatus = receiveEnergyRainGameCenterDeliveryAward(task)
                if (awardStatus == EnergyRainCoroutine.EnergyRainGameDriveStatus.PROGRESSED) {
                    progressed = true
                } else {
                    if (awardStatus != EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED) {
                        TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, stage, task.title)
                    }
                    if (failure == null || failure == EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED) {
                        failure = awardStatus
                    }
                }
                continue
            }
            if (failure != null) break
            if (TaskBlacklist.isTaskInBlacklist(forestTaskBlacklistModule, task.taskType)) continue
            Log.forest("能量雨任务[${request.gameTaskTitle}]执行[${task.sourceName}][${task.sceneCode}/${task.taskType}] status=${task.status}")
            val decision = GameCenterPlayRpcCall.resolveTaskAction(*task.rawTasks.toTypedArray(), directFinishSupported = true)
            when (decision.action) {
                GameCenterPlayRpcCall.TaskAction.DURATION_ONLY,
                GameCenterPlayRpcCall.TaskAction.CLICK_THEN_DURATION -> {
                    val duration = GameCenterPlayRpcCall.advanceDuration(
                        "energyRainDuration:${task.sceneCode}:${task.taskType}", requireNotNull(decision.contract),
                    )
                    if (!duration.success) {
                        Log.error(TAG, "能量雨时长执行失败[${task.sceneCode}/${task.taskType}] rpc=${duration.rpc} code=${duration.code} msg=${duration.message} raw=${duration.raw}")
                        failure = when (duration.failureType) {
                            TaskRpcFailureType.RETRYABLE_RPC -> EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                            TaskRpcFailureType.BUSINESS_LIMIT, TaskRpcFailureType.NON_RETRYABLE_INVALID,
                            TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED
                            else -> EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                        }
                        if (failure != EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED) {
                            TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, stage, task.title)
                        }
                        break
                    }
                }
                GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT -> {
                    val reporter = decision.mappedTask
                    if (reporter == null) {
                        Log.error(TAG, "能量雨任务缺少固定动作[${task.sceneCode}/${task.taskType}]")
                        failure = EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                        TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, stage, task.title)
                        break
                    }
                    val report = NonDurationGameTask.advance(
                        reporter, *task.rawTasks.toTypedArray(), channel = GameTask.Forest_slxcc.channel,
                        detail = "taskId=${task.taskType} sceneCode=${task.sceneCode}", logger = Log::forest,
                    )
                    if (report.stopCurrentRound) return EnergyRainCoroutine.EnergyRainGameDriveResult(
                        EnergyRainCoroutine.EnergyRainGameDriveStatus.STOPPED, report.message,
                    )
                    if (report.deferredReason == DeferredReason.NO_PROGRESS_COOLDOWN) continue
                    if (!report.success && report.deferredReason != DeferredReason.STATE_CONFIRMATION &&
                        report.code != "GAME_ACTION_CONTRACT_MISSING" &&
                        report.deferredReason != DeferredReason.PREREQUISITE_PENDING
                    ) {
                        Log.error(TAG, "能量雨游戏上报失败[${task.sceneCode}/${task.taskType}] rpc=${report.rpc} code=${report.code} msg=${report.message} raw=${report.raw}")
                        failure = when (report.failureType) {
                            TaskRpcFailureType.RETRYABLE_RPC -> EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                            TaskRpcFailureType.BUSINESS_LIMIT -> if (report.code == MiniGameVendorReporter.ROLE_CONTEXT_MISSING) {
                                EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                            } else EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED
                            TaskRpcFailureType.NON_RETRYABLE_INVALID,
                            TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED
                            else -> EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                        }
                        if (failure != EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED) {
                            TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, stage, task.title)
                        }
                        break
                    }
                }
                else -> Unit // 保留已有 IEP 完成动作，不以缺少合同或映射替代业务执行。
            }
            val finishText = AntForestRpcCall.finishTaskopengreen(task.taskType, task.sceneCode, "task_entry")
            if (finishText.isBlank()) {
                Log.error(TAG, "能量雨 finishTaskopengreen 返回空[${task.sceneCode}/${task.taskType}]")
                failure = EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                break
            }
            val response = JSONObject(finishText)
            val code = extractForestTaskFailureCode(response)
            if (isAntiepSuccess(response) || code == "400000030" || code == "400000008" || code == "B000000008") {
                // 完成受理后由下一次列表确认是否可领，不对尚未就绪的奖励发起领取。
                progressed = true
            } else {
                Log.error(TAG, "能量雨 finishTaskopengreen 失败[${task.sceneCode}/${task.taskType}] code=${extractForestTaskFailureCode(response)} msg=${extractForestTaskFailureMessage(response)}")
                failure = when (classifyForestTaskFailure(response)) {
                    TaskRpcFailureType.RETRYABLE_RPC -> EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                    TaskRpcFailureType.BUSINESS_LIMIT, TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED
                    else -> EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                }
                if (failure != EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED) {
                    TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, stage, task.title)
                }
                break
            }
        }
        return EnergyRainCoroutine.EnergyRainGameDriveResult(
            failure ?: if (progressed) EnergyRainCoroutine.EnergyRainGameDriveStatus.PROGRESSED
                else EnergyRainCoroutine.EnergyRainGameDriveStatus.NO_PROGRESS,
            if (failure == null) "游戏中心已执行相关候选，回查原任务与机会"
                else "游戏中心关联驱动失败，停止对应机会任务及后续提交",
        )
    }

    private fun receiveEnergyRainGameCenterDeliveryAward(
        task: EnergyRainGameCenterDeliveryTask
    ): EnergyRainCoroutine.EnergyRainGameDriveStatus {
        val responseText = AntForestRpcCall.receiveTaskAwardopengreen(
            AntForestRpcCall.OPEN_GREEN_RIGHTS_SOURCE,
            task.sceneCode,
            task.taskType
        )
        if (responseText.isBlank()) {
            Log.error(TAG, "游戏中心IEP候选[${task.title}][${task.sceneCode}/${task.taskType}]receiveTaskAwardopengreen返回空")
            return EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
        }
        val response = JSONObject(responseText)
        return when {
            isAntiepSuccess(response) -> {
                Log.forest("游戏中心IEP领奖请求已受理[${task.title}]，回查任务状态")
                EnergyRainCoroutine.EnergyRainGameDriveStatus.PROGRESSED
            }

            extractForestTaskFailureCode(response) in setOf("400000030", "400000008", "B000000008") -> {
                Log.forest("游戏中心IEP候选[${task.title}]奖励已处理 code=${extractForestTaskFailureCode(response)}")
                EnergyRainCoroutine.EnergyRainGameDriveStatus.PROGRESSED
            }

            else -> {
                Log.error(TAG, "能量雨 receiveTaskAwardopengreen 失败[${task.sceneCode}/${task.taskType}] code=${extractForestTaskFailureCode(response)} msg=${extractForestTaskFailureMessage(response)}")
                when (classifyForestTaskFailure(response)) {
                    TaskRpcFailureType.RETRYABLE_RPC -> EnergyRainCoroutine.EnergyRainGameDriveStatus.RETRYABLE_FAILED
                    TaskRpcFailureType.BUSINESS_LIMIT, TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> EnergyRainCoroutine.EnergyRainGameDriveStatus.NON_RETRYABLE_FAILED
                    else -> EnergyRainCoroutine.EnergyRainGameDriveStatus.UNKNOWN_FAILURE
                }
            }
        }
    }

    private fun isForestGameCenterDeliveryTerminal(status: String): Boolean {
        return FOREST_GAME_CENTER_DELIVERY_TERMINAL_STATUSES.any { it.equals(status, true) }
    }

    private fun optForestGameCenterInt(source: JSONObject, key: String): Int {
        return when (val value = source.opt(key)) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull() ?: 0
            else -> 0
        }
    }

    /**
     * 在收集能量之前使用道具。
     * 这个方法检查是否需要使用增益卡
     * 并在需要时使用相应的道具。
     */
    /**
     * 在收集能量之前决定是否使用增益类道具卡
     * @param userId 用户ID
     * @param skipPropCheck 是否跳过道具检查（快速收取通道）
     * @return 最新的主页对象
     */
    internal fun usePropBeforeCollectEnergy(userId: String?, skipPropCheck: Boolean = false): JSONObject? {
        if (skipPropCheck) {
            Log.forest("⚡ 快速收取通道：跳过道具检查，加速蹲点收取")
            return null
        }
        return propQueue.execute { usePropBeforeCollectEnergyNow(userId) }
    }

    private fun usePropBeforeCollectEnergyNow(userId: String?): JSONObject? {
        var latestHome: JSONObject? = roundPropCheckState?.latestHome
        var checkedThisCall = false
        val isFriendCollectTarget = !userId.isNullOrBlank() && userId != UserMap.currentUid
        try {
            roundPropCheckState?.let { cachedState ->
                if (!isFriendCollectTarget || cachedState.friendCollectChecked) {
                    Log.debug(TAG, "本轮所需道具检查已完成，复用当前状态")
                    return cachedState.latestHome
                }
            }
            val now = System.currentTimeMillis()
            if (now - lastUsePropCheckTime < 5000 &&
                (!isFriendCollectTarget || roundPropCheckState?.friendCollectChecked != false)
            ) {
                Log.debug(TAG, "道具检查刚在5秒内完成，复用当前状态，跳过重复请求")
                return null
            }
            lastUsePropCheckTime = now
            checkedThisCall = true
            if (isFriendCollectTarget) {
                // 自身检查后的好友补查只尝试一次，失败也不逐好友重复请求。
                roundPropCheckState = roundPropCheckState?.copy(friendCollectChecked = true)
            }

            /*
             * 在收集能量之前决定是否使用增益类道具卡。
             *
             * 主要逻辑:
             * 1. 定义时间常量，用于判断道具剩余有效期。
             * 2. 获取当前时间及各类道具的到期时间，计算剩余时间。
             * 3. 根据以下条件判断是否需要使用特定道具:
             *    - needDouble: 双击卡开关已打开，且当前没有生效的双击卡。
             *    - needRobMultiplierCard: 收好友N倍卡开关已打开，且当前目标是好友能量；具体是否使用由倍率/延期策略决定。
             *    - needStealth: 隐身卡开关已打开，且当前没有生效的隐身卡。
             *    - needShield: 保护罩开关已打开，炸弹卡开关已关闭，且剩余时间不足七天；按续用阈值及库存到期时间选择。
             *    - needEnergyBombCard: 炸弹卡开关已打开，保护罩开关已关闭，且炸弹卡剩余时间不足三天。
             *    - needBubbleBoostCard: 加速卡开关已打开。
             * 4. 如果有任何一个道具需要使用，则同步查询背包信息，并调用相应的使用道具方法。
             */

            // 双击卡判断
            val needDouble =
                doubleCard!!.value != ApplyPropType.CLOSE && shouldRenewDoubleCard(
                    doubleEndTime,
                    now
                )

            val needRobMultiplierCard =
                isFriendCollectTarget && robMultiplierCard!!.value != ApplyPropType.CLOSE
            val needStealth =
                stealthCard!!.value != ApplyPropType.CLOSE && stealthEndTime < now

            // 保护罩判断
            val needShield =
                (shieldCard!!.value != ApplyPropType.CLOSE) && energyBombCardType!!.value == ApplyPropType.CLOSE
                        && shouldRenewShield(shieldEndTime, now)
            // 炸弹卡判断
            val needEnergyBombCard =
                (energyBombCardType!!.value != ApplyPropType.CLOSE) && shieldCard!!.value == ApplyPropType.CLOSE
                        && shouldRenewEnergyBomb(energyBombCardEndTime, now)

            val needBubbleBoostCard = bubbleBoostCard!!.value != ApplyPropType.CLOSE

            Log.forest("道具使用检查: needDouble=" + needDouble + ", needRobMultiplierCard=" + needRobMultiplierCard +
                        ", needStealth=" + needStealth + ", needShield=" + needShield +
                        ", needEnergyBombCard=" + needEnergyBombCard + ", needBubbleBoostCard=" + needBubbleBoostCard
            )
            if (needDouble || needStealth || needShield || needEnergyBombCard || needRobMultiplierCard || needBubbleBoostCard) {
                run {
                    val bagObject = queryPropList()
                    if (bagObject == null) {
                        Log.forest("背包查询为空，跳过本轮道具检查")
                        return null
                    }
                    // Log.runtime(TAG, "bagObject=" + (bagObject == null ? "null" : bagObject.toString()));
                    if (needDouble) useDoubleCard(bagObject) // 使用双击卡

                    if (needRobMultiplierCard) {
                        useRobMultiplierCard()
                        // 接替可能自动结算旧累计收益，不向后续收取传递旧主页余额。
                        latestHome = null
                    }

                    if (needStealth) useStealthCard(bagObject) // 使用隐身卡

                    if (needBubbleBoostCard) {
                        latestHome = handleBubbleBoostTrigger(bagObject)
                    }
                    if (needShield) {
                        Log.forest("尝试使用保护罩")
                        useShieldCard(bagObject)
                    } else if (needEnergyBombCard) {
                        Log.forest("准备使用能量炸弹卡")
                        useEnergyBombCard(bagObject)
                    }
                }
            } else {
                Log.forest("没有需要使用的道具")
            }
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(e)
        }
        if (checkedThisCall) {
            roundPropCheckState = PropCheckRoundState(latestHome, isFriendCollectTarget)
        }
        return latestHome
    }

    private fun handleBubbleBoostTrigger(bagObject: JSONObject?): JSONObject? {
        val spec = bubbleBoostTime?.getTriggerSpec() ?: return null
        if (spec.disabled) {
            Log.forest("加速器时间触发已关闭，跳过")
            return null
        }

        val consumedIndex = getTriggerIndex(StatusFlags.FLAG_ANTFOREST_BUBBLE_BOOST_TRIGGER_INDEX)
        val decision = TimeTriggerEvaluator.evaluateNow(spec, consumedIndex = consumedIndex)
        if (decision.allowNow) {
            consumeTriggerSlot(StatusFlags.FLAG_ANTFOREST_BUBBLE_BOOST_TRIGGER_INDEX, decision.matchedSlotIndex)
            return useBubbleBoostCard(bagObject)
        }

        if (!TimeTriggerEvaluator.scheduleNext(
                this,
                "bubbleBoost",
                spec,
                consumedIndex,
                Runnable { executeBubbleBoostTriggerFromSchedule() }
            )
        ) {
            logTriggerWaiting("加速器", decision)
        }
        return null
    }

    private fun executeBubbleBoostTriggerFromSchedule() {
        propQueue.execute {
            val bagObject = queryPropList()
            if (bagObject == null) {
                Log.forest("背包查询为空，跳过定时加速卡触发")
                return@execute
            }

            val spec = bubbleBoostTime?.getTriggerSpec() ?: return@execute
            val consumedIndex = getTriggerIndex(StatusFlags.FLAG_ANTFOREST_BUBBLE_BOOST_TRIGGER_INDEX)
            val decision = TimeTriggerEvaluator.evaluateNow(spec, consumedIndex = consumedIndex)
            if (!decision.allowNow) {
                logTriggerWaiting("加速器", decision)
                return@execute
            }

            consumeTriggerSlot(StatusFlags.FLAG_ANTFOREST_BUBBLE_BOOST_TRIGGER_INDEX, decision.matchedSlotIndex)
            useBubbleBoostCard(bagObject)
        }
    }

    private fun evaluateTriggerDecision(
        field: TimeTriggerModelField?,
        statusKey: String,
        consumedIndex: Int = getTriggerIndex(statusKey)
    ): TimeTriggerDecision? {
        val spec = field?.getTriggerSpec() ?: return null
        if (spec.disabled) {
            return null
        }
        return TimeTriggerEvaluator.evaluateNow(spec, consumedIndex = consumedIndex)
    }

    private fun getTriggerIndex(statusKey: String): Int {
        return Status.getIntFlagToday(statusKey) ?: 0
    }

    private fun consumeTriggerSlot(statusKey: String, matchedSlotIndex: Int) {
        if (matchedSlotIndex < 0) {
            return
        }
        val nextIndex = matchedSlotIndex + 1
        val currentIndex = getTriggerIndex(statusKey)
        if (nextIndex > currentIndex) {
            Status.setIntFlagToday(statusKey, nextIndex)
        }
    }

    private fun logTriggerWaiting(label: String, decision: TimeTriggerDecision?) {
        when {
            decision == null -> Log.forest("$label 时间触发已关闭，跳过")
            decision.blockedNow && decision.nextTriggerAt != null ->
                Log.forest("$label 当前命中禁止窗口，等待${TimeUtil.getCommonDate(decision.nextTriggerAt)}后再尝试")

            decision.nextTriggerAt != null ->
                Log.forest("$label 未到触发时机，下一次可尝试时间=${TimeUtil.getCommonDate(decision.nextTriggerAt)}")

            else -> Log.forest("$label 今日已无可用触发槽位，跳过")
        }
    }

    /**
     * 未指定库存到期时间时只判断官方延期窗口；选定库存后再检查续用阈值和临期条件。
     */
    private fun shouldRenewShield(
        shieldEnd: Long,
        nowMillis: Long,
        propExpireTime: Long? = null
    ): Boolean {
        if (shieldEnd <= nowMillis) {
            return true
        }
        val remain = shieldEnd - nowMillis
        if (remain >= 7 * TimeFormatter.ONE_DAY_MS) {
            return false
        }
        if (propExpireTime == null) {
            return true
        }
        val thresholdHours = (shieldRenewThresholdHours?.value ?: DEFAULT_SHIELD_RENEW_THRESHOLD_HOURS)
            .coerceIn(1, 168)
        val thresholdMillis = thresholdHours * TimeFormatter.ONE_HOUR_MS
        return remain < thresholdMillis || propExpireTime <= shieldEnd - thresholdMillis
    }

    /**
     * 炸弹卡剩余时间判断
     * 当炸弹卡剩余时间低于3天时，需要续用
     * 最多可续用到4天
     */
    @SuppressLint("DefaultLocale")
    private fun shouldRenewEnergyBomb(bombEnd: Long, nowMillis: Long): Boolean {
        // 炸弹卡最长有效期为4天
        val maxBombDuration = 4 * TimeFormatter.ONE_DAY_MS
        // 炸弹卡续用阈值为3天
        val bombRenewThreshold = 3 * TimeFormatter.ONE_DAY_MS
        // 检测异常数据
        if (bombEnd > 0 && bombEnd < nowMillis - 365 * TimeFormatter.ONE_DAY_MS) {
            Log.forest("[炸弹卡] ⚠️ 检测到异常时间数据(${TimeUtil.getCommonDate(bombEnd)})，跳过检查")
            return false
        }

        if (bombEnd in 1..nowMillis) { // 已过期
            Log.forest("[炸弹卡] 已过期，立即续写；end=" + TimeUtil.getCommonDate(bombEnd) + ", now=" + TimeUtil.getCommonDate(
                    nowMillis
                )
            )
            return true
        }

        if (bombEnd == 0L) { // 未生效
            Log.forest("[炸弹卡] 未生效，尝试使用")
            return true
        }
        val remain = bombEnd - nowMillis
        // 如果剩余时间小于阈值且续写后总时长未超过最大有效期，则需要续用
        // 续写后结束时间 = bombEnd + 1天，续写后总时长 = 续写后结束时间 - 现在时间
        val renewDuration = TimeFormatter.ONE_DAY_MS // 每次续写增加1天
        val afterRenewRemain = remain + renewDuration // 续写后的剩余时间
        val needRenew =
            remain <= bombRenewThreshold && afterRenewRemain <= maxBombDuration

        val remainTimeStr = TimeFormatter.formatRemainingTime(remain)
        val thresholdTimeStr = TimeFormatter.formatRemainingTime(bombRenewThreshold)

        if (needRenew) {
            Log.forest(String.format(
                    "[炸弹卡] 🔄 需要续写 - 剩余时间[%s] ≤ 续写阈值[%s]",
                    remainTimeStr, thresholdTimeStr
                )
            )
        } else {
            Log.forest(String.format(
                    "[炸弹卡] ✅ 无需续写 - 剩余时间[%s] > 续写阈值[%s]",
                    remainTimeStr, thresholdTimeStr
                )
            )
        }
        return needRenew
    }

    /**
     * 双击卡剩余时间判断
     * 当双击卡剩余时间低于31天时，需要续用
     * 最多可续用到31+31天，但不建议，因为平时有5分钟、3天、7天等短期双击卡
     */
    @SuppressLint("DefaultLocale")
    private fun shouldRenewDoubleCard(doubleEnd: Long, nowMillis: Long): Boolean {
        // 双击卡最长有效期为62天（31+31）
        // 双击卡续用阈值为31天
        val doubleRenewThreshold = 31 * TimeFormatter.ONE_DAY_MS  // 改为小写开头

        // 如果doubleEnd为0或很久以前的时间（超过1年），说明数据未初始化或有问题
        if (doubleEnd > 0 && doubleEnd < nowMillis - 365 * TimeFormatter.ONE_DAY_MS) {
            Log.forest("[双击卡] ⚠️ 检测到异常时间数据(${TimeUtil.getCommonDate(doubleEnd)})，跳过检查")
            return false // 数据异常，不续用
        }

        if (doubleEnd in 1..nowMillis) { // 已过期
            Log.forest("[双击卡] 已过期，立即续写；end=" + TimeUtil.getCommonDate(doubleEnd) + ", now=" + TimeUtil.getCommonDate(
                    nowMillis
                )
            )
            return true
        }

        if (doubleEnd == 0L) { // 未生效（初始值）
            Log.forest("[双击卡] 未生效，尝试使用")
            return true
        }

        val remain = doubleEnd - nowMillis
        // 如果剩余时间小于阈值，则需要续用
        val needRenew = remain <= doubleRenewThreshold  // 使用修正后的变量名
        val remainTimeStr = TimeFormatter.formatRemainingTime(remain)
        val thresholdTimeStr = TimeFormatter.formatRemainingTime(doubleRenewThreshold)  // 使用修正后的变量名

        if (needRenew) {
            Log.forest(String.format(
                    "[双击卡] 🔄 需要续写 - 剩余时间[%s] ≤ 续写阈值[%s]",
                    remainTimeStr, thresholdTimeStr
                )
            )
        } else {
            Log.forest(String.format(
                    "[双击卡] ✅ 无需续写 - 剩余时间[%s] > 续写阈值[%s]",
                    remainTimeStr, thresholdTimeStr
                )
            )
        }
        return needRenew
    }

    internal fun giveProp() {
        val set = whoYouWantToGiveTo?.resolvedIds() ?: emptySet()
        if (set.isNotEmpty()) {
            for (userId in set.shuffled()) {
                if (FriendGuard.shouldSkipFriend(userId, TAG, "赠送森林道具")) continue
                if (queryFriendHome(userId, "giveProp") == null) continue
                giveProp(userId)
                break
            }
        }
    }

    /**
     * 向指定用户赠送道具。 这个方法首先查询可用的道具列表，然后选择一个道具赠送给目标用户。 如果有多个道具可用，会尝试继续赠送，直到所有道具都赠送完毕。
     *
     * @param targetUserId 目标用户的ID。
     */
    private fun giveProp(targetUserId: String?) {
        val safeTargetUserId = targetUserId ?: return
        try {
            do {
                // 查询道具列表
                val propListJo = JSONObject(AntForestRpcCall.queryPropList(true))
                val propListPayload = unwrapResData(propListJo)
                if (ResChecker.checkRes(TAG, "查询道具列表失败:", propListPayload)) {
                    val forestPropVOList = propListPayload.optJSONArray("forestPropVOList")
                    if (forestPropVOList != null && forestPropVOList.length() > 0) {
                        val propJo = forestPropVOList.getJSONObject(0)
                        val giveConfigId =
                            propJo.getJSONObject("giveConfigVO").getString("giveConfigId")
                        val propName = propJo.getJSONObject("propConfigVO").getString("propName")
                        val propGroup = propJo.optString("propGroup")
                        val propId = propJo.getJSONArray("propIdList").getString(0)
                        if (propGroup.isBlank()) {
                            Log.error(TAG, "赠送道具失败: 缺少propGroup")
                            return
                        }
                        val giveResultPayload = unwrapResData(JSONObject(
                            AntForestRpcCall.giveProp(
                                giveConfigId,
                                propGroup,
                                propId,
                                safeTargetUserId
                            )
                        ))
                        if (ResChecker.checkRes(TAG, "赠送道具失败:", giveResultPayload)) {
                            Log.forest("赠送道具🎭[" + UserMap.getMaskName(safeTargetUserId) + "]#" + propName)
                            invalidatePropBagCache()
                        } else {
                            Log.error(
                                TAG,
                                "module=森林 action=giveProp code=${giveResultPayload.optString("resultCode", "UNKNOWN")} " +
                                    "msg=${giveResultPayload.optString("resultDesc")} " +
                                    "retriable=${giveResultPayload.optBoolean("retriable", false)} raw=$giveResultPayload"
                            )
                            return
                        }
                    } else {
                        return
                    }
                } else {
                    Log.error(TAG, "赠送道具查询结果${propListPayload.optString("resultDesc")}")
                    return
                }
            } while (!Thread.currentThread().isInterrupted)
        } catch (th: Throwable) {
            // 打印异常信息
            Log.printStackTrace(TAG, "giveProp err", th)
        }
    }

    /**
     * 获取背包信息
     */
    private fun queryPropList(): JSONObject? {
        return queryPropList(false)
    }

    internal fun invalidatePropBagCache() {
        propBagCache = null
        roundPropCheckState = null
        lastUsePropCheckTime = 0L
    }

    internal fun queryPropList(forceRefresh: Boolean): JSONObject? =
        propQueryQueue.execute { queryPropListNow(forceRefresh) }

    private fun queryPropListNow(forceRefresh: Boolean): JSONObject? {
        val now = System.currentTimeMillis()
        val cache = propBagCache
        if (!forceRefresh && cache != null && now - cache.first < 5000) {
            return cache.second
        }
        try {
            Log.forest("刷新背包...")
            val props = JSONArray()
            val seenTypes = linkedSetOf<String>()
            val seenCursors = mutableSetOf<String>()
            var cursor = ""
            repeat(100) {
                val response = AntForestRpcCall.queryPropList(false, nextCursor = cursor, excludePropTypes = seenTypes)
                if (response.isBlank()) return null
                val page = unwrapResData(JSONObject(response))
                if (!ResChecker.checkRes(TAG, "刷新背包失败:", page)) return null
                val pageProps = page.optJSONArray("forestPropVOList") ?: return null
                for (index in 0 until pageProps.length()) {
                    val prop = pageProps.optJSONObject(index) ?: return null
                    val type = getPropType(prop)
                    if (type.isBlank()) return null
                    if (seenTypes.add(type)) props.put(prop)
                }
                if (!page.has("hasMore")) return null
                if (!page.optBoolean("hasMore")) {
                    val bagObject = JSONObject().put("success", true).put("resultCode", "SUCCESS")
                        .put("hasMore", false).put("forestPropVOList", props)
                    propBagCache = System.currentTimeMillis() to bagObject
                    return bagObject
                }
                cursor = page.optString("nextCursor")
                if (cursor.isBlank() || !seenCursors.add(cursor)) {
                    Log.forest("背包分页游标缺失或重复，停止使用不完整库存")
                    return null
                }
            }
            Log.forest("背包分页超过读取上限，停止使用不完整库存")
        } catch (th: Throwable) {
            handleException("queryPropList", th)
        }
        return null
    }

    private fun getPropType(propObject: JSONObject?): String {
        if (propObject == null) {
            return ""
        }
        val configType = propObject.optJSONObject("propConfigVO")?.optString("propType")
        return configType?.takeIf { it.isNotBlank() } ?: propObject.optString("propType")
    }

    private fun getPropName(propObject: JSONObject?): String {
        if (propObject == null) {
            return ""
        }
        val configName = propObject.optJSONObject("propConfigVO")?.optString("propName")
        return configName?.takeIf { it.isNotBlank() } ?: getPropType(propObject)
    }

    private fun parseRobMultiplierFactor(
        propType: String?,
        propName: String? = null,
        detail: JSONObject? = null,
        desc: String? = null
    ): Double {
        detail?.optString("factor")
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() && it > 1.0 }
            ?.let { return it }

        val candidates = listOf(propType, propName, desc).filterNot { it.isNullOrBlank() }
        val patterns = arrayOf(
            Regex("""ROB_EXPAND_CARD_(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
            Regex("""(\d+(?:\.\d+)?)\s*倍""")
        )
        for (text in candidates) {
            for (pattern in patterns) {
                val factor = pattern.find(text.orEmpty())
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toDoubleOrNull()
                if (factor != null && factor.isFinite() && factor > 1.0) {
                    return factor
                }
            }
        }
        return 0.0
    }

    private fun getRobMultiplierFactor(propObject: JSONObject?): Double {
        val propConfig = propObject?.optJSONObject("propConfigVO")
        return parseRobMultiplierFactor(
            getPropType(propObject),
            getPropName(propObject),
            propConfig?.optJSONObject("detail"),
            propConfig?.optString("desc")
        )
    }

    private fun getRobMultiplierDurationMs(propObject: JSONObject?): Long {
        val durationSeconds = propObject?.optJSONObject("propConfigVO")?.optLong("durationTime", 0L) ?: 0L
        return if (durationSeconds in 1..Long.MAX_VALUE / 1000L) durationSeconds * 1000L else 0L
    }

    private fun isRobMultiplierProp(propType: String): Boolean {
        return propType.contains("EXPAND_CARD", ignoreCase = true)
    }

    private fun isLimitedRobMultiplierProp(prop: JSONObject): Boolean {
        return prop.optLong("recentExpireTime", 0L) > 0L
    }

    private fun isSameRobMultiplierFactor(a: Double, b: Double): Boolean {
        return abs(a - b) < ROB_MULTIPLIER_FACTOR_EPS
    }

    private fun formatRobMultiplierFactor(factor: Double): String {
        if (factor <= 0.0) {
            return "未知"
        }
        return String.format(Locale.US, "%.2f", factor).trimEnd('0').trimEnd('.')
    }

    private fun currentRobMultiplierState(now: Long = System.currentTimeMillis()): RobMultiplierCardState? {
        if (robMultiplierCardEndTime <= now) {
            return null
        }
        return RobMultiplierCardState(
            robMultiplierCardPropName.ifBlank { "生效中N倍卡" },
            robMultiplierCardPropType,
            robMultiplierCardFactor,
            robMultiplierCardEndTime
        )
    }

    private fun hasUsingPropStatePayload(homeObj: JSONObject): Boolean {
        if (homeObj.optJSONArray("usingUserPropsNew") != null ||
            homeObj.optJSONArray("loginUserUsingPropNew") != null
        ) {
            return true
        }
        return isTeam(homeObj) && homeObj.optJSONObject("teamHomeResult")
            ?.optJSONObject("mainMember")
            ?.optJSONArray("usingUserProps") != null
    }

    private fun hasPropStock(propObject: JSONObject?): Boolean {
        if (propObject == null) {
            return false
        }
        val holdsNum = propObject.optInt("holdsNum", 0)
        val propIdCount = propObject.optJSONArray("propIdList")?.length() ?: 0
        return holdsNum > 0 && propIdCount > 0
    }

    private fun collectAvailablePropsByGroup(bagObject: JSONObject?, propGroup: String): MutableList<JSONObject> {
        val props: MutableList<JSONObject> = ArrayList()
        val forestPropVOList = bagObject?.optJSONArray("forestPropVOList") ?: return props
        for (i in 0..<forestPropVOList.length()) {
            val prop = forestPropVOList.optJSONObject(i) ?: continue
            if (prop.optString("propGroup") == propGroup && hasPropStock(prop)) {
                props.add(prop)
            }
        }
        return props
    }

    private fun selectPreferredBoostProp(bagObject: JSONObject?): JSONObject? {
        val boostProps = collectAvailablePropsByGroup(bagObject, "boost")
        if (boostProps.isEmpty()) {
            return null
        }
        Collections.sort(
            boostProps,
            Comparator { p1: JSONObject?, p2: JSONObject? ->
                val typePriority1 = when (getPropType(p1)) {
                    "LIMIT_TIME_ENERGY_BUBBLE_BOOST" -> 0
                    "BUBBLE_BOOST" -> 1
                    else -> 2
                }
                val typePriority2 = when (getPropType(p2)) {
                    "LIMIT_TIME_ENERGY_BUBBLE_BOOST" -> 0
                    "BUBBLE_BOOST" -> 1
                    else -> 2
                }
                if (typePriority1 != typePriority2) {
                    typePriority1.compareTo(typePriority2)
                } else {
                    p1!!.optLong("recentExpireTime", Long.MAX_VALUE)
                        .compareTo(p2!!.optLong("recentExpireTime", Long.MAX_VALUE))
                }
            }
        )
        return boostProps.firstOrNull()
    }

    private fun collectRobMultiplierCandidates(bagObject: JSONObject?): MutableList<RobMultiplierCandidate> {
        val candidates: MutableList<RobMultiplierCandidate> = ArrayList()
        val choice = robMultiplierCard?.value ?: ApplyPropType.CLOSE
        if (choice == ApplyPropType.CLOSE) {
            return candidates
        }
        val now = System.currentTimeMillis()
        for (prop in collectAvailablePropsByGroup(bagObject, "robExpandCard")) {
            val propType = getPropType(prop)
            if (choice == ApplyPropType.ONLY_LIMIT_TIME && !isLimitedRobMultiplierProp(prop)) {
                continue
            }
            val expireTime = prop.optLong("recentExpireTime", 0L).takeIf { it > 0L } ?: Long.MAX_VALUE
            if (expireTime <= now) {
                continue
            }
            val factor = getRobMultiplierFactor(prop)
            val durationMs = getRobMultiplierDurationMs(prop)
            if (!factor.isFinite() || factor <= 1.0 || durationMs <= 0L) {
                Log.forest("跳过收好友N倍卡[${getPropName(prop)}]，倍率或生效时长不明，避免误用")
                continue
            }
            candidates.add(
                RobMultiplierCandidate(
                    prop = prop,
                    propName = getPropName(prop),
                    propType = propType,
                    factor = factor,
                    durationMs = durationMs,
                    expireTime = expireTime
                )
            )
        }
        return candidates
    }

    private fun selectPreferredRobMultiplierProp(
        bagObject: JSONObject?,
        initialState: RobMultiplierCardState? = currentRobMultiplierState(),
        triggerIndex: Int = getTriggerIndex(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX),
        roundStartedAt: Long = System.currentTimeMillis(),
        maxUses: Int = 1
    ): RobMultiplierCandidate? {
        val now = System.currentTimeMillis()
        val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        if (dayFormat.format(Date(now)) != dayFormat.format(Date(roundStartedAt))) return null
        val goal = robMultiplierCardGoal?.value ?: 0
        val downgrade = robMultiplierCardDowngrade?.value ?: 0
        if (goal !in 0..1 || downgrade !in 0..2) return null
        val active = currentRobMultiplierState(now)
        if (active != null && (!active.factor.isFinite() || active.factor <= 1.0)) return null
        val minimumFactor = initialState?.factor ?: 1.0
        if (!minimumFactor.isFinite() || minimumFactor < 1.0) return null
        val session = AccountSessionCoordinator.currentSession() ?: return null
        val remaining = StoreAccess.transaction {
            check(AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch))
            Status.load(session.userId, false)
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_STOPPED)) 0 else
                ROB_MULTIPLIER_DAILY_USE_LIMIT - (Status.getIntFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_USE_COUNT) ?: 0)
        }.coerceIn(0, ROB_MULTIPLIER_DAILY_USE_LIMIT).coerceAtMost(maxUses.coerceAtLeast(0))
        if (remaining == 0) return null
        // 只复用本批次的时间点资格；允许时间段仍按当前时间重新判断。
        val decision = evaluateTriggerDecision(
            robMultiplierCardTime, StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX, triggerIndex
        )
        val activeFactor = active?.factor ?: 1.0
        val activeDuration = active?.let { (it.endTime - now).toDouble() } ?: 0.0
        val activeEnergy = activeDuration * (activeFactor - 1.0)
        val candidates = collectRobMultiplierCandidates(bagObject).filter {
            isLimitedRobMultiplierProp(it.prop) || decision?.allowNow == true
        }.sortedWith(compareByDescending<RobMultiplierCandidate> {
            if (goal == 0) it.factor else (activeEnergy + (it.factor - 1.0) * it.durationMs) / (it.factor - 1.0)
        }.thenByDescending { (it.factor - 1.0) * it.durationMs }.thenBy { it.expireTime }.thenBy { it.propType })
        if (candidates.isEmpty()) return null
        val counts = candidates.map {
            minOf(it.prop.optInt("holdsNum"), it.prop.optJSONArray("propIdList")?.length() ?: 0, remaining).coerceAtLeast(0)
        }
        val replaceDays = (robMultiplierCardReplaceRemainDays?.value ?: 0).coerceAtLeast(0)
        val urgentDays = (robMultiplierCardForceReplaceExpireDays?.value ?: 0).coerceAtLeast(0)
        // 分组到期时间不能证明多张库存中具体哪一张临期。
        val urgent = candidates.map {
            urgentDays > 0 && it.prop.optInt("holdsNum") == 1 && it.prop.optJSONArray("propIdList")?.length() == 1 &&
                it.expireTime != Long.MAX_VALUE && it.expireTime - now <= urgentDays * TimeFormatter.ONE_DAY_MS
        }
        val used = IntArray(candidates.size)
        val route = mutableListOf<Int>()
        val visited = HashSet<Pair<List<Int>, Double>>()
        var searchLimited = false
        var bestRoute = emptyList<Int>()
        var bestFactor = activeFactor
        var bestDuration = activeDuration
        var bestUrgentEnergy = 0.0
        var bestCanFinish = downgrade != 1 || activeFactor + ROB_MULTIPLIER_FACTOR_EPS >= minimumFactor

        fun search(factor: Double, energy: Double, urgentEnergy: Double) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val duration = if (factor > 1.0) energy / (factor - 1.0) else 0.0
            if (!duration.isFinite() || duration >= Long.MAX_VALUE.toDouble()) return
            val canFinish = downgrade != 1 || factor + ROB_MULTIPLIER_FACTOR_EPS >= minimumFactor
            val factorOrder = if (isSameRobMultiplierFactor(factor, bestFactor)) 0 else factor.compareTo(bestFactor)
            val durationOrder = duration.toLong().compareTo(bestDuration.toLong())
            val objectiveOrder = if (goal == 0) {
                if (factorOrder != 0) factorOrder else durationOrder
            } else {
                if (durationOrder != 0) durationOrder else factorOrder
            }
            if (canFinish && (!bestCanFinish || objectiveOrder > 0 ||
                    objectiveOrder == 0 && (urgentEnergy > bestUrgentEnergy ||
                        urgentEnergy == bestUrgentEnergy && route.size < bestRoute.size))
            ) {
                bestCanFinish = true
                bestRoute = route.toList()
                bestFactor = factor
                bestDuration = duration
                bestUrgentEnergy = urgentEnergy
            }
            if (route.size >= remaining) return
            val state = used.toList() to factor
            if (state in visited) return
            // 搜索预算只限制计算量，不放宽次数、库存或恢复条件。
            if (visited.size >= 20_000) {
                searchLimited = true
                return
            }
            visited += state
            val ordinaryDue = factor <= 1.0 || replaceDays > 0 && duration <= replaceDays * TimeFormatter.ONE_DAY_MS
            for (index in candidates.indices) {
                if (used[index] >= counts[index]) continue
                val card = candidates[index]
                if (downgrade == 0 && card.factor + ROB_MULTIPLIER_FACTOR_EPS < factor) continue
                val restoring = downgrade == 1 && factor + ROB_MULTIPLIER_FACTOR_EPS < minimumFactor &&
                    card.factor + ROB_MULTIPLIER_FACTOR_EPS >= minimumFactor
                if (!ordinaryDue && !urgent[index] && !restoring) continue
                if (downgrade == 1 && route.size + 1 == remaining &&
                    card.factor + ROB_MULTIPLIER_FACTOR_EPS < minimumFactor
                ) continue
                val addedEnergy = (card.factor - 1.0) * card.durationMs
                used[index]++
                route += index
                search(card.factor, energy + addedEnergy, urgentEnergy + if (urgent[index]) addedEnergy else 0.0)
                route.removeAt(route.lastIndex)
                used[index]--
            }
        }

        // 不用卡也参与比较；只有满足收尾约束且优于保留现状的路线才会消费。
        search(activeFactor, activeEnergy, 0.0)
        if (searchLimited) Log.forest("倍卡候选路线较多，采用已计算路线中的最优可行方案，每张确认后重算")
        return bestRoute.firstOrNull()?.let { candidates[it] }
    }

    /**
     * 查找背包道具
     *
     * @param bagObject 背包对象
     * @param propType  道具类型 LIMIT_TIME_ENERGY_SHIELD_TREE,...
     */
    private fun findPropBag(bagObject: JSONObject?, propType: String): JSONObject? {
        if (Objects.isNull(bagObject)) {
            return null
        }
        try {
            val forestPropVOList = bagObject!!.getJSONArray("forestPropVOList")
            for (i in 0..<forestPropVOList.length()) {
                val forestPropVO = forestPropVOList.getJSONObject(i)
                val currentPropType = getPropType(forestPropVO)
                if (propType == currentPropType && hasPropStock(forestPropVO)) {
                    return forestPropVO // 找到后直接返回
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "findPropBag err", e)
        }

        return null // 未找到或出错时返回 null
    }

    /**
     * 返回背包道具信息
     */
    private fun showBag() {
        val bagObject = queryPropList()
        if (Objects.isNull(bagObject)) {
            return
        }
        try {
            val forestPropVOList = bagObject?.optJSONArray("forestPropVOList") ?: return

            val logBuilder = StringBuilder("\n======= 背包道具列表 =======\n")
            val availableProps = mutableListOf<String>()
            for (i in 0..<forestPropVOList.length()) {
                val prop = forestPropVOList.optJSONObject(i) ?: continue

                val propConfig = prop.optJSONObject("propConfigVO") ?: continue

                val propName = propConfig.optString("propName")
                val propType = prop.optString("propType")
                val holdsNum = prop.optInt("holdsNum")
                val expireTime = prop.optLong("recentExpireTime", 0)
                if (holdsNum > 0) {
                    availableProps.add("$propName*$holdsNum")
                }
                logBuilder.append("道具: ").append(propName)
                    .append(" | 数量: ").append(holdsNum)
                    .append(" | 类型: ").append(propType)
                if (expireTime > 0) {
                    val formattedDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        .format(Date(expireTime))
                    logBuilder.append(" | 过期时间: ").append(formattedDate)
                }
                logBuilder.append("\n")
            }
            logBuilder.append("==========================")
            val preview = availableProps.take(8).joinToString("，")
            val more = if (availableProps.size > 8) " 等${availableProps.size}类" else ""
            val summary = if (availableProps.isEmpty()) {
                "背包道具: 当前无可用道具"
            } else {
                "背包道具: 可用${availableProps.size}类：$preview$more"
            }
            Log.forest(summary)
            Log.debug(TAG, logBuilder.toString())
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "showBag err", e)
        }
    }

    /**
     * 使用背包道具
     *
     * @param propJsonObj 道具对象
     * @param needRefreshHome 是否需要刷新主页（默认true。加速卡等紧接着会查询主页的场景可设为false以优化延迟）
     */
    private fun unwrapResData(response: JSONObject): JSONObject {
        return response.optJSONObject("resData") ?: response
    }

    private fun usePropBag(
        propJsonObj: JSONObject?,
        needRefreshHome: Boolean = true,
        consumeContext: AntForestRpcCall.PropConsumeContext? = null
    ): Boolean {
        if (propJsonObj == null) {
            Log.forest("要使用的道具不存在！")
            return false
        }
        try {
            if (!hasPropStock(propJsonObj)) {
                Log.forest("道具[${getPropName(propJsonObj)}]数量不足，跳过使用")
                return false
            }
            if (propJsonObj.optString("propGroup") == "robExpandCard" || isRobMultiplierProp(getPropType(propJsonObj))) {
                return useRobMultiplierProp(propJsonObj)
            }
            val propId = propJsonObj.getJSONArray("propIdList").getString(0)
            val propConfigVO = propJsonObj.getJSONObject("propConfigVO")
            val propType = propConfigVO.getString("propType")
            val holdsNum = propJsonObj.optInt("holdsNum")
            val propName = propConfigVO.getString("propName")
            propEmoji(propName)
            val propGroup = propJsonObj.optString("propGroup")
                .ifBlank { AntForestRpcCall.getPropGroup(propType) }
            val propExpireTime = propJsonObj.optLong("recentExpireTime", 0L).takeIf { it > 0L } ?: Long.MAX_VALUE
            if (propExpireTime <= System.currentTimeMillis()) {
                Log.forest("道具[$propName]已过期，跳过使用")
                return false
            }
            var previousShieldEnd = shieldEndTime
            val jo: JSONObject?
            var usedPropName = propName
            val isRenewable = propGroup == "shield" || isRenewableProp(propType)
            Log.forest("道具 $propName (类型: $propType), 是否可续用: $isRenewable, 当前持有数量: $holdsNum"
            )
            val actualConsumeContext = consumeContext ?: when (propType) {
                "LIMIT_TIME_ENERGY_RAIN_CHANCE" -> AntForestRpcCall.vitalityEnergyRainPropConsumeContext()
                else -> null
            }
            if (isRenewable) {
                // 第一步：发送检查/尝试使用请求 (secondConfirm=false)
                val checkResponseStr = AntForestRpcCall.consumeProp(propGroup, propId, propType, false, actualConsumeContext)
                val checkResponse = JSONObject(checkResponseStr)
                // Log.forest("发送检查请求: " + checkResponse);
                var resData = checkResponse.optJSONObject("resData")
                if (resData == null) {
                    resData = checkResponse
                }
                val status = resData.optString("usePropStatus")
                if (status.startsWith("NEED_CONFIRM") ||
                    ("REPLACE" == status && resData.optJSONObject("userPropVO") == null)
                ) {
                    if (!ResChecker.checkRes(TAG, "道具确认前检查失败:", resData)) {
                        return false
                    }
                    if (propGroup == "shield") {
                        val home = querySelfHome()
                        if (home == null || !hasUsingPropStatePayload(home)) {
                            Log.error(TAG, "道具[$propName]使用中状态未确认，停止二次确认")
                            return false
                        }
                        previousShieldEnd = shieldEndTime
                        val now = System.currentTimeMillis()
                        if (propExpireTime <= now) {
                            return false
                        }
                        if (!shouldRenewShield(shieldEndTime, now, propExpireTime)) {
                            Log.forest("保护罩已不满足当前续用条件，停止二次确认")
                            return false
                        }
                    }
                    Log.forest(propName + "需要二次确认，发送确认请求...")
                    val confirmResponseStr =
                        AntForestRpcCall.consumeProp(propGroup, propId, propType, true, actualConsumeContext)
                    jo = JSONObject(confirmResponseStr)
                    // 成功日志统一延后到最终响应通过校验后输出，避免二次确认失败被误记为已使用。
                    val userPropVO = unwrapResData(jo).optJSONObject("userPropVO")
                    usedPropName = userPropVO?.optString("propName")?.takeIf { it.isNotBlank() } ?: propName

                } else {
                    // 其他所有情况都视为最终结果，通常是失败
                    // Log.forest("道具状态异常或使用失败12:"+ status)
                    jo = checkResponse
                }
            } else {
                // 非续用类道具，直接使用
                val consumeResponse = AntForestRpcCall.consumeProp2(propGroup, propId, propType, actualConsumeContext)
                jo = JSONObject(consumeResponse)
                // 成功日志统一延后到最终响应通过校验后输出。
                val userPropVO = unwrapResData(jo).optJSONObject("userPropVO")
                usedPropName = userPropVO?.optString("propName")?.takeIf { it.isNotBlank() } ?: propName
            }

            // 统一结果处理
            val resultData = unwrapResData(jo)
            if (ResChecker.checkRes(TAG, "使用道具失败:", resultData)) {
                invalidatePropBagCache()
                val userProp = resultData.optJSONObject("userPropVO")
                val reportedEndTime = userProp?.optLong("endTime", 0L) ?: 0L
                if (userProp?.optString("propGroup") == propGroup && reportedEndTime > System.currentTimeMillis()) {
                    usedPropName = userProp.optString("propName").ifBlank { propName }
                    if (propGroup == "shield") shieldEndTime = reportedEndTime
                }
                if (needRefreshHome) {
                    updateSelfHomePage()
                }
                val now = System.currentTimeMillis()
                val confirmed = propGroup != "shield" || shieldEndTime > maxOf(previousShieldEnd, now)
                if (!confirmed) {
                    Log.error(TAG, "道具[$propName]响应成功但生效状态未确认，停止本轮使用 raw=$jo")
                    return false
                }
                Log.forest("已使用$usedPropName")
                return true
            } else {
                val errorData = resultData
                val resultCode = errorData.optString("resultCode")
                    .ifBlank { jo.optString("resultCode") }
                val resultDesc = errorData.optString("resultDesc")
                    .ifBlank { errorData.optString("memo") }
                    .ifBlank { jo.optString("resultDesc") }
                    .ifBlank { jo.optString("memo") }
                    .ifBlank { "未知错误" }
                if (propGroup != "robExpandCard" && propGroup != "shield" &&
                    handleAlreadyActivePropUseFailure(propType, propName, resultCode, resultDesc, needRefreshHome)
                ) {
                    invalidatePropBagCache()
                    return true
                }
                invalidatePropBagCache()
                Log.forest("使用道具失败: $resultDesc")
                Toast.show(resultDesc)
                return false
            }
        } catch (th: Throwable) {
            if (th is CancellationException || th is InterruptedException) throw th
            invalidatePropBagCache()
            Log.printStackTrace(TAG, "usePropBag err", th)
            return false
        }
    }

    private fun handleAlreadyActivePropUseFailure(
        propType: String,
        propName: String,
        resultCode: String,
        resultDesc: String,
        needRefreshHome: Boolean
    ): Boolean {
        val supportsActiveState = isRenewableProp(propType) || propType.contains("EXPAND_CARD")
        if (!supportsActiveState) {
            return false
        }
        val alreadyActive = when {
            resultCode.contains("IN_USE") -> true
            resultDesc.contains("已经在用") -> true
            resultDesc.contains("已经在使用") -> true
            resultDesc.contains("当前已生效") -> true
            resultDesc.contains("已在生效") -> true
            else -> false
        }
        if (!alreadyActive) {
            return false
        }
        val now = System.currentTimeMillis()
        when {
            propType.contains("DOUBLE_CLICK") -> {
                doubleEndTime = maxOf(doubleEndTime, now + 5 * TimeFormatter.ONE_MINUTE_MS)
            }

            propType.contains("STEALTH") -> {
                stealthEndTime = maxOf(stealthEndTime, now + TimeFormatter.ONE_DAY_MS)
            }

            propType.contains("BOMB_CARD") -> {
                energyBombCardEndTime = maxOf(energyBombCardEndTime, now + TimeFormatter.ONE_DAY_MS)
            }
        }
        Log.forest("道具[$propName]已在生效中，跳过重复使用并同步状态")
        if (needRefreshHome) {
            runCatching { updateSelfHomePage() }
                .onFailure { Log.printStackTrace(TAG, "refresh prop state after in-use", it) }
        }
        return true
    }

    /**
     * 判断是否是可续用类道具
     */
    private fun isRenewableProp(propType: String): Boolean {
        return propType.contains("SHIELD") // 保护罩
                || propType.contains("BOMB_CARD") // 炸弹卡
                || propType.contains("DOUBLE_CLICK") // 双击卡
                || isRobMultiplierProp(propType) // 收好友N倍卡，支持延期/替换二次确认
    }

    /**
     * 使用双击卡道具
     * 功能：在指定时间内，使好友的一个能量球可以收取两次
     *
     * @param bagObject 背包的JSON对象
     */
    private fun useDoubleCard(bagObject: JSONObject, allowVitalityExchangeFallback: Boolean = true) {
        try {
            if (doubleEndTime > System.currentTimeMillis()) {
                Log.forest("双击卡已生效，剩余${formatTimeDifference(doubleEndTime - System.currentTimeMillis())}，跳过重复使用")
                return
            }
            // 前置检查1: 检查今日使用次数是否已达上限
            if (!Status.canDoubleToday()) {
                Log.forest("双击卡使用条件检查: 今日次数已达上限")
                return
            }
            // 前置检查2: 校验背包数据是否有效
            if (!bagObject.optBoolean("success")) {
                Log.forest("背包数据异常，无法使用双击卡$bagObject")
                return
            }

            val forestPropVOList = bagObject.optJSONArray("forestPropVOList") ?: return

            // 步骤1: 根据用户UI设置，筛选出需要使用的双击卡
            val doubleClickProps: MutableList<JSONObject> = ArrayList()
            val choice = doubleCard!!.value
            for (i in 0..<forestPropVOList.length()) {
                val prop = forestPropVOList.optJSONObject(i)
                if (prop != null && "doubleClick" == prop.optString("propGroup") && hasPropStock(prop)) {
                    if (choice == ApplyPropType.ALL) {
                        // 设置为"所有道具": 添加所有双击卡
                        doubleClickProps.add(prop)
                    } else if (choice == ApplyPropType.ONLY_LIMIT_TIME) {
                        // 设置为"限时道具": 只添加用于续期的卡 (名字含LIMIT_TIME或DAYS)
                        val propType = prop.optString("propType")
                        if (propType.contains("LIMIT_TIME") || propType.contains("DAYS")) {
                            doubleClickProps.add(prop)
                        }
                    }
                }
            }
            if (doubleClickProps.isEmpty()) {
                if (allowVitalityExchangeFallback) {
                    val refreshedBag = replenishSelectedRewardsForMissingProp(
                        "双击卡",
                        doubleCardConstant?.value == true,
                        ExchangeEffectNeed.FOREST_DOUBLE_CLICK
                    )
                    if (refreshedBag != null) {
                        useDoubleCard(refreshedBag, false)
                        return
                    }
                }
                Log.forest("根据设置，背包中没有需要使用的双击卡")
                return
            }

            // 步骤2: 按过期时间升序排序，，避免浪费
            Collections.sort(
                doubleClickProps,
                Comparator { p1: JSONObject?, p2: JSONObject? ->
                    val expireTime1 = p1!!.optLong("recentExpireTime", Long.MAX_VALUE)
                    val expireTime2 = p2!!.optLong("recentExpireTime", Long.MAX_VALUE)
                    expireTime1.compareTo(expireTime2)
                })

            Log.forest("扫描到" + doubleClickProps.size + "种双击卡，将按过期顺序尝试使用...")

            // 步骤3: 遍历筛选并排序后的列表，逐个尝试使用
            val normalDoubleDecision = evaluateTriggerDecision(doubleCardTime, StatusFlags.FLAG_ANTFOREST_DOUBLE_CARD_TRIGGER_INDEX)
            var loggedNormalDoubleSkip = false
            var normalDoubleTriggerConsumed = false
            var success = false
            for (propObj in doubleClickProps) {
                val propType = propObj.optString("propType")
                val propName =
                    propObj.optJSONObject("propConfigVO")?.optString("propName") ?: ""

                // 特定条件检查1: 如果是普通的5分钟卡，需要检查是否在指定时间段内
                if ("ENERGY_DOUBLE_CLICK" == propType) {
                    if (normalDoubleDecision?.allowNow != true) {
                        if (!loggedNormalDoubleSkip) {
                            logTriggerWaiting("双击卡", normalDoubleDecision)
                            loggedNormalDoubleSkip = true
                        }
                        continue
                    }
                    if (!normalDoubleTriggerConsumed) {
                        consumeTriggerSlot(StatusFlags.FLAG_ANTFOREST_DOUBLE_CARD_TRIGGER_INDEX, normalDoubleDecision.matchedSlotIndex)
                        normalDoubleTriggerConsumed = true
                    }
                }

                if ("LIMIT_TIME_ENERGY_DOUBLE_CLICK" == propType && choice == ApplyPropType.ONLY_LIMIT_TIME) {
                    val expireTime = propObj.optLong("recentExpireTime", 0)
                    // 修改：24 改为 48 小时，日志信息同步更新
                    if (expireTime > 0 && (expireTime - System.currentTimeMillis() > 2 * 24 * 60 * 60 * 1000L)) {
                        Log.forest("跳过[$propName]，该卡有效期剩余超过2天 (仅限时模式)")
                        continue  // 跳过，尝试下一张
                    }
                }

                // 尝试使用道具
                Log.forest("尝试使用卡: $propName")
                if (usePropBag(propObj)) {
                    // 使用成功，更新状态并结束循环
                    doubleEndTime = System.currentTimeMillis() + 5 * TimeFormatter.ONE_MINUTE_MS
                    Status.doubleToday()
                    success = true
                    break
                }
            }

            if (!success) {
                Log.forest("所有可用的双击卡均不满足使用条件")
            }
        } catch (th: Throwable) {
            handleException("useDoubleCard", th)
        }
    }

    /**
     * 使用隐身卡道具
     * 功能：隐藏收取行为，避免被好友发现偷取能量
     *
     * @param bagObject 背包的JSON对象
     */
    private fun useStealthCard(bagObject: JSONObject?) {
        val config = PropConfig(
            "隐身卡",
            arrayOf<String>("LIMIT_TIME_STEALTH_CARD", "STEALTH_CARD"),
            null,  // 无特殊条件
            { replenishSelectedRewardsForMissingProp("隐身卡", stealthCardConstant?.value == true, ExchangeEffectNeed.FOREST_STEALTH) != null },
            { time: Long? -> stealthEndTime = time!! + TimeFormatter.ONE_DAY_MS }
        )
        usePropTemplate(bagObject, config, stealthCardConstant?.value == true)
    }


    /**
     * 使用保护罩道具
     * 功能：保护自己的能量不被好友偷取，防止能量被收走。
     * 优先使用即将过期的限时保护罩，避免浪费。
     * 支持来源：
     *   - 背包中已有的多种类型保护罩
     *   - 青春特权自动领取（若开启）
     *   - 活力值兑换列表统一处理，不在道具使用路径旁路兑换
     *
     * @param bagObject 当前背包的 JSON 对象（可能为 null）
     */
    private fun useShieldCard(bagObject: JSONObject?) {
        try {
            val now = System.currentTimeMillis()
            val choice = shieldCard?.value ?: ApplyPropType.CLOSE
            if (choice == ApplyPropType.CLOSE || !shouldRenewShield(shieldEndTime, now)) {
                return
            }
            Log.forest("尝试使用保护罩...")

            // 说明：
            // 过去保护罩 propType 以 LIMIT_TIME_ENERGY_SHIELD / ENERGY_SHIELD 为主，
            // 但现在活动/节日保护罩会出现更多 *_ENERGY_SHIELD（如 DFYC_ENERGY_SHIELD / FMQK_ENERGY_SHIELD 等）。
            // 因此这里不再维护硬编码列表，改为依据 propGroup=shield（优先）或 propType 包含 ENERGY_SHIELD 判断。
            fun collectShieldsFromBag(bag: JSONObject?, out: MutableList<JSONObject>) {
                val forestPropVOList = bag?.optJSONArray("forestPropVOList") ?: return
                for (i in 0..<forestPropVOList.length()) {
                    val prop = forestPropVOList.optJSONObject(i) ?: continue
                    if (!hasPropStock(prop)) {
                        continue
                    }
                    val expireTime = prop.optLong("recentExpireTime", 0L).takeIf { it > 0L } ?: Long.MAX_VALUE
                    if (expireTime <= now ||
                        (choice == ApplyPropType.ONLY_LIMIT_TIME && expireTime == Long.MAX_VALUE) ||
                        !shouldRenewShield(shieldEndTime, now, expireTime)
                    ) {
                        continue
                    }
                    val propGroup = prop.optString("propGroup")
                    val propType = prop.optJSONObject("propConfigVO")?.optString("propType")
                        ?.takeIf { it.isNotBlank() }
                        ?: prop.optString("propType")

                    val isShield = propGroup.equals("shield", ignoreCase = true)
                            || propType.contains("ENERGY_SHIELD", ignoreCase = true)
                    if (isShield) {
                        out.add(prop)
                    }
                }
            }

            // 步骤1: 从背包中收集所有可用的保护罩
            val availableShields: MutableList<JSONObject> = ArrayList()
            collectShieldsFromBag(bagObject, availableShields)

            // 步骤2: 仅在正常续用时机补货，不为提前延期额外兑换道具。
            if (availableShields.isEmpty()) {
                if (!shouldRenewShield(shieldEndTime, now, Long.MAX_VALUE)) {
                    Log.forest("保护罩未到正常续用时机，且无需要提前使用的临期库存")
                    return
                }
                // 2.1 青春特权模块已开启森林道具时，按其服务端回查闭环补货。
                if (YouthPrivilege.claimForestPropsFromForest()) {
                    Log.forest("青春特权道具已确认，刷新背包检查保护罩")
                    collectShieldsFromBag(queryPropList(true), availableShields)
                }

                // 2.2 使用统一活力值兑换列表补货，不再维护保护罩专用兑换开关或硬编码 SKU。
                if (availableShields.isEmpty()) {
                    val refreshedBag = replenishSelectedRewardsForMissingProp(
                        "保护罩",
                        shieldCardConstant?.value == true,
                        ExchangeEffectNeed.FOREST_SHIELD
                    )
                    collectShieldsFromBag(refreshedBag, availableShields)
                }
            }

            // 仅尝试最早到期的一张；结果不明时不继续消耗其他库存。
            val shieldObj = availableShields.minByOrNull {
                it.optLong("recentExpireTime", 0L).takeIf { expiry -> expiry > 0L } ?: Long.MAX_VALUE
            }
            if (shieldObj != null) {
                val propName = getPropName(shieldObj)
                Log.forest("尝试使用保护罩: $propName")
                if (usePropBag(shieldObj)) {
                    Log.forest("保护罩使用成功: $propName")
                } else {
                    Log.forest("保护罩使用未确认: $propName，等待下轮状态回查")
                }
                return
            }
            Log.forest("背包中未找到符合设置的可用保护罩")

        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useShieldCard err", th)
        }
    }

    /**
     * 使用加速卡道具
     * 功能：加速能量球成熟时间，让等待中的能量球提前成熟，并立即收取自己的能量
     */
    private fun useBubbleBoostCard(bag: JSONObject? = queryPropList()): JSONObject? {
        var latestHome: JSONObject? = null
        try {
            // 先检查自己是否有未成熟的能量球
            val selfHomeObj = querySelfHome()
            if (selfHomeObj == null) {
                Log.forest("无法获取自己主页信息，跳过使用加速卡")
                return null
            }
            // 检查是否有未来才会成熟的能量球（bubbleCount > 0且produceTime > serverTime）
            val serverTime = selfHomeObj.optLong("now", System.currentTimeMillis())
            val bubbles = selfHomeObj.optJSONArray("bubbles")
            var hasWaitingBubbles = false
            if (bubbles != null && bubbles.length() > 0) {
                for (i in 0..<bubbles.length()) {
                    val bubble = bubbles.getJSONObject(i)
                    val bubbleCount = bubble.getInt("fullEnergy")
                    if (bubbleCount <= 0) {
                        continue // 跳过能量为0的能量球
                    }
                    val produceTime = bubble.optLong("produceTime", 0L)
                    // 判断是否有未来才会成熟的能量球（produceTime > 0 且 > serverTime）
                    if (produceTime > 0 && produceTime > serverTime) {
                        hasWaitingBubbles = true
                        break
                    }
                }
            }
            if (!hasWaitingBubbles) {
                Log.forest("自己当前没有未来才会成熟的能量球，不使用加速卡")
                return selfHomeObj
            }

            var jo = selectPreferredBoostProp(bag)
            if (jo == null && YouthPrivilege.claimForestPropsFromForest()) {
                jo = selectPreferredBoostProp(queryPropList(true))
            }
            if (jo != null) {
                val propName = getPropName(jo)
                // ⚡ 优化点：传入 needRefreshHome = false，避免重复请求和等待
                // 因为紧接着调用的 collectSelfEnergyImmediately 会再次查询主页，那次查询会包含最新的道具状态和能量球状态
                if (usePropBag(jo, needRefreshHome = false)) {
                    Log.forest("使用加速卡🌪[$propName]")
                    latestHome = collectSelfEnergyImmediately("加速卡")
                }
            } else {
                val refreshedBag = replenishSelectedRewardsForMissingProp(
                    "时光加速器",
                    bubbleBoostCard?.value != ApplyPropType.CLOSE,
                    ExchangeEffectNeed.FOREST_BUBBLE_BOOST
                )
                val exchangedProp = selectPreferredBoostProp(refreshedBag)
                if (exchangedProp != null && usePropBag(exchangedProp, needRefreshHome = false)) {
                    Log.forest("使用补兑加速卡🌪[${getPropName(exchangedProp)}]")
                    latestHome = collectSelfEnergyImmediately("补兑加速卡")
                } else {
                    Log.forest("背包中无可用加速卡")
                    latestHome = selfHomeObj
                }
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useBubbleBoostCard err", th)
        }
        return latestHome
    }

    /**
     * 立即收取自己能量（专用方法）
     */
    private fun collectSelfEnergyImmediately(tag: String = "立即收取"): JSONObject? {
        var refreshedHome: JSONObject? = null
        try {
            // querySelfHome 内部会处理 updateSelfHomePage 逻辑，确保道具倒计时等状态同步
            val selfHomeObj = querySelfHome()
            refreshedHome = selfHomeObj
            if (selfHomeObj != null) {
                Log.forest("🎯 $tag：开始收取自己能量...")
                val availableBubbles: MutableList<Long> = ArrayList()
                val serverTime = selfHomeObj.optLong("now", System.currentTimeMillis())

                // ✅ 核心逻辑点：
                // 调用 extractBubbleInfo，该方法内部统一执行收自己能量的阈值判断。
                // 从而严格执行了【收自己单个能量球方式】和【阈值】的判断逻辑。
                // 只有符合条件的 bubbleId 才会加入 availableBubbles
                extractBubbleInfo(selfHomeObj, serverTime, availableBubbles, UserMap.currentUid)

                if (availableBubbles.isNotEmpty()) {
                    Log.forest("🎯 $tag：找到${availableBubbles.size}个符合阈值条件的可收能量球")
                    // 即使 batchRobEnergy 为 true，collectVivaEnergy 也是对传入的 list 进行操作
                    // 因此【一键收取】、【找能量】、【普通收取】都复用了这个逻辑，保证了统一性
                    collectVivaEnergy(UserMap.currentUid, selfHomeObj, availableBubbles, "加速卡$tag", skipPropCheck = true)
                } else {
                    Log.forest("🎯 $tag：未找到满足条件的能量球 (可能是被阈值过滤或无能量)")
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectSelfEnergyImmediately err", e)
        }
        return refreshedHome
    }

    /**
     * 使用收好友N倍卡
     * 功能：增加收好友能量倍率，适配 1.1 / 1.3 / 1.5 / 1.8 等倍率卡
     */
    private fun reconcileRobMultiplierUse(store: UserDataStore, session: ActiveAccountSession): Boolean {
        val encoded = store.get(ROB_MULTIPLIER_PENDING_KEY, String::class.java) ?: return true
        val pending = JSONObject(encoded)
        if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
            !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
        ) return false
        val phase = pending.optString("phase")
        if (phase == "awaitingConfirmation") {
            // 已收到明确的确认提示，但尚未发送确认请求，未发生消费。
            store.remove(ROB_MULTIPLIER_PENDING_KEY)
            return true
        }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (phase == "rejected") {
            StoreAccess.transaction {
                check(AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch))
                Status.load(session.userId, false)
                if (pending.optString("day") == today) {
                    Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_STOPPED)
                }
                store.remove(ROB_MULTIPLIER_PENDING_KEY)
            }
            return false
        }
        val home = querySelfHome() ?: return false
        if (!hasUsingPropStatePayload(home)) return false
        queryPropList(true) ?: return false
        if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) return false
        val active = currentRobMultiplierState()
        val activeMatches = active != null && robMultiplierCardPropId == pending.optString("propId") &&
            active.propType == pending.optString("propType") &&
            isSameRobMultiplierFactor(active.factor, pending.optDouble("factor"))
        if (!pending.optBoolean("confirmed") && !activeMatches) {
            Log.forest("收好友N倍卡请求仍待确认，仅回查，不重复用卡；库存减少不能单独证明消费成功")
            return false
        }
        if (!pending.optBoolean("confirmed")) {
            pending.put("confirmed", true).put("usedAt", robMultiplierCardEffectTime)
            store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
        }
        val usedAt = pending.optLong("usedAt")
        val usedDay = if (usedAt > 0L) SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(usedAt)) else today
        StoreAccess.transaction {
            check(AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch))
            Status.load(session.userId, false)
            if (usedDay == today) {
                val count = Status.getIntFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_USE_COUNT) ?: 0
                if (pending.optString("day") != today) {
                    pending.put("day", today).put("targetCount", count + 1).put("slotIndex", -1)
                    store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
                }
                Status.setIntFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_USE_COUNT,
                    maxOf(count, pending.getInt("targetCount")))
                consumeTriggerSlot(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX,
                    pending.optInt("slotIndex", -1))
            }
            // targetCount 在请求前持久化；写次数后崩溃，重启仍覆盖相同目标而非再次累加。
            store.remove(ROB_MULTIPLIER_PENDING_KEY)
        }
        Log.forest("收好友N倍卡消费已确认，当前${formatRobMultiplierFactor(robMultiplierCardFactor)}倍；旧累计收益以刷新后的服务端余额为准")
        return true
    }

    private fun useRobMultiplierProp(
        prop: JSONObject,
        initialState: RobMultiplierCardState? = currentRobMultiplierState(),
        triggerIndex: Int = getTriggerIndex(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX),
        roundStartedAt: Long = System.currentTimeMillis(),
        maxUses: Int = 1
    ): Boolean {
        val session = AccountSessionCoordinator.currentSession() ?: return false
        if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
            !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
        ) return false
        val store = UserDataStoreManager.getInstance(session.userId) ?: return false
        if (store.get(ROB_MULTIPLIER_PENDING_KEY, String::class.java) != null) return false
        val home = querySelfHome() ?: return false
        if (!hasUsingPropStatePayload(home)) return false
        val bag = queryPropList(true) ?: return false
        val selected = selectPreferredRobMultiplierProp(bag, initialState, triggerIndex, roundStartedAt, maxUses) ?: return false
        val propId = prop.optJSONArray("propIdList")?.optString(0).orEmpty()
        if (propId.isBlank() || selected.prop.optJSONArray("propIdList")?.optString(0) != propId ||
            selected.propType != getPropType(prop) || propId == robMultiplierCardPropId
        ) return false
        val now = System.currentTimeMillis()
        val active = currentRobMultiplierState(now)
        val projectedMs = (active?.let { (it.endTime - now) * (it.factor - 1.0) / (selected.factor - 1.0) } ?: 0.0) + selected.durationMs
        if (!projectedMs.isFinite() || projectedMs <= 0.0 || projectedMs >= Long.MAX_VALUE.toDouble()) return false
        val decision = if (isLimitedRobMultiplierProp(selected.prop)) null else
            evaluateTriggerDecision(robMultiplierCardTime, StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX, triggerIndex)
        if (!isLimitedRobMultiplierProp(selected.prop) && decision?.allowNow != true) return false
        val pending = JSONObject().put("propId", propId).put("propType", selected.propType)
            .put("factor", selected.factor).put("phase", "submitted")
            .put("day", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now)))
            .put("slotIndex", decision?.matchedSlotIndex ?: -1)
        val saved = StoreAccess.transaction {
            if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) return@transaction false
            Status.load(session.userId, false)
            val count = Status.getIntFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_USE_COUNT) ?: 0
            if (count >= ROB_MULTIPLIER_DAILY_USE_LIMIT ||
                Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_STOPPED)
            ) return@transaction false
            pending.put("targetCount", count + 1)
            store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
            true
        }
        if (!saved) return false
        Log.forest("使用[${selected.propName}]，折算后预计剩余${formatTimeDifference(projectedMs.toLong())}，以服务端生效状态为准")
        if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
            !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
        ) {
            store.remove(ROB_MULTIPLIER_PENDING_KEY)
            return false
        }
        var result = unwrapResData(JSONObject(AntForestRpcCall.consumeProp("robExpandCard", propId, selected.propType, false)))
        if (result.optString("resultCode") == "SUCCESS" && result.optString("usePropStatus").startsWith("NEED_CONFIRM")) {
            pending.put("phase", "awaitingConfirmation")
            store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
            if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
                !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
            ) return false
            val refreshedHome = querySelfHome() ?: return false
            if (!hasUsingPropStatePayload(refreshedHome)) return false
            val refreshedBag = queryPropList(true) ?: return false
            val refreshed = selectPreferredRobMultiplierProp(refreshedBag, initialState, triggerIndex, roundStartedAt, maxUses)
            if (refreshed == null || refreshed.propType != selected.propType ||
                refreshed.prop.optJSONArray("propIdList")?.optString(0) != propId
            ) {
                store.remove(ROB_MULTIPLIER_PENDING_KEY)
                Log.forest("收好友N倍卡完整库存或使用时机已变化，取消二次确认")
                return false
            }
            val serverSeconds = result.optLong("prolongTimeSeconds")
            if (serverSeconds > 0L && serverSeconds <= Long.MAX_VALUE / 1000L) {
                Log.forest("服务端接替提示剩余${formatTimeDifference(serverSeconds * 1000L)}，未将提示写入生效状态")
            }
            if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
                !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
            ) return false
            val ready = StoreAccess.transaction {
                check(AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch))
                Status.load(session.userId, false)
                val count = Status.getIntFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_USE_COUNT) ?: 0
                if (count >= ROB_MULTIPLIER_DAILY_USE_LIMIT ||
                    Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_STOPPED)
                ) return@transaction false
                pending.put("phase", "submitted").put("targetCount", count + 1)
                    .put("day", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
                store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
                true
            }
            if (!ready) return false
            result = unwrapResData(JSONObject(AntForestRpcCall.consumeProp("robExpandCard", propId, selected.propType, true)))
        }
        val userProp = result.optJSONObject("userPropVO")
        if (result.optString("resultCode") == "SUCCESS" && userProp != null && userProp.optString("propId") == propId &&
            userProp.optString("propGroup") == "robExpandCard" && userProp.optString("propType") == selected.propType &&
            userProp.optLong("endTime") > System.currentTimeMillis() &&
            isSameRobMultiplierFactor(parseRobMultiplierFactor(selected.propType, selected.propName,
                userProp.optJSONObject("detail")), selected.factor)
        ) {
            pending.put("confirmed", true).put("usedAt", userProp.optLong("effectTime", System.currentTimeMillis()))
            store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
        } else if (result.optString("resultCode").isNotBlank() && result.optString("resultCode") != "SUCCESS") {
            val failure = classifyForestTaskFailure(result)
            if (failure == TaskRpcFailureType.BUSINESS_LIMIT) {
                pending.put("phase", "rejected")
                store.put(ROB_MULTIPLIER_PENDING_KEY, pending.toString())
                Log.forest("收好友N倍卡达到业务限制，本日停止用卡：${result.optString("resultCode")} ${result.optString("resultDesc")}")
            } else {
                Log.forest("收好友N倍卡失败，保留待确认并停止本轮：${result.optString("resultCode")} ${result.optString("resultDesc")}")
            }
        }
        invalidatePropBagCache()
        return reconcileRobMultiplierUse(store, session)
    }

    private fun useRobMultiplierCard() {
        if (robMultiplierCheckedThisRound) return
        robMultiplierCheckedThisRound = true
        try {
            val session = AccountSessionCoordinator.currentSession() ?: return
            if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
                !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
            ) return
            val store = UserDataStoreManager.getInstance(session.userId) ?: return
            if (!reconcileRobMultiplierUse(store, session)) return
            var currentBag = queryPropList(true) ?: return
            val triggerIndex = getTriggerIndex(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX)
            val roundStartedAt = System.currentTimeMillis()
            var initialState: RobMultiplierCardState? = null
            repeat(ROB_MULTIPLIER_DAILY_USE_LIMIT) { step ->
                if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
                    !WorkflowRootGuard.isExecutionAllowed() || !canRunWaitingCollection() || ApplicationHookConstants.isOffline()
                ) return
                val remaining = StoreAccess.transaction {
                    check(AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch))
                    Status.load(session.userId, false)
                    if (Status.hasFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_STOPPED)) 0 else
                        ROB_MULTIPLIER_DAILY_USE_LIMIT - (Status.getIntFlagToday(StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_USE_COUNT) ?: 0)
                }
                if (remaining <= 0) return
                val home = querySelfHome() ?: return
                if (!hasUsingPropStatePayload(home)) return
                if (step == 0) initialState = currentRobMultiplierState()
                val candidates = collectRobMultiplierCandidates(currentBag)
                if (candidates.isEmpty() && currentRobMultiplierState() == null) {
                    val decision = evaluateTriggerDecision(robMultiplierCardTime, StatusFlags.FLAG_ANTFOREST_ROB_MULTIPLIER_CARD_TRIGGER_INDEX)
                    currentBag = replenishSelectedRewardsForMissingProp("收好友N倍卡",
                        robMultiplierCard?.value == ApplyPropType.ALL && decision?.allowNow == true,
                        ExchangeEffectNeed.FOREST_ROB_MULTIPLIER) ?: return
                }
                val selected = selectPreferredRobMultiplierProp(currentBag, initialState, triggerIndex, roundStartedAt, remaining)
                if (selected == null) {
                    val activeFactor = currentRobMultiplierState()?.factor ?: 1.0
                    if (robMultiplierCardDowngrade?.value == 1 && activeFactor + ROB_MULTIPLIER_FACTOR_EPS < (initialState?.factor ?: 1.0)) {
                        Log.error(TAG, "收好友N倍卡无符合当前条件的恢复路线，停止本轮；当前倍率=${formatRobMultiplierFactor(activeFactor)}")
                    }
                    return
                }
                if (!useRobMultiplierProp(selected.prop, initialState, triggerIndex, roundStartedAt, remaining)) {
                    Log.error(TAG, "收好友N倍卡使用未确认或条件已变化，停止本轮；当前已知倍率=${formatRobMultiplierFactor(currentRobMultiplierState()?.factor ?: 1.0)}")
                    return
                }
                currentBag = queryPropList(true) ?: return
            }
        } catch (th: Throwable) {
            if (th is CancellationException || th is InterruptedException) throw th
            invalidatePropBagCache()
            Log.printStackTrace(TAG, "收好友N倍卡使用中断，保留待确认并停止本轮", th)
        }
    }

    private fun queryVitalityEnergyRainPropList(): JSONObject? {
        return try {
            val response = AntForestRpcCall.queryVitalityEnergyRainPropList()
            if (response.isBlank()) {
                return null
            }
            val jo = JSONObject(response)
            val data = unwrapResData(jo)
            if (ResChecker.checkRes(TAG, "查询活力来源能量雨道具失败:", data)) {
                data
            } else {
                null
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "queryVitalityEnergyRainPropList err", th)
            null
        }
    }

    private fun queryEnergyRainChanceBag(forceRefresh: Boolean = true): JSONObject? {
        return queryVitalityEnergyRainPropList() ?: queryPropList(forceRefresh)
    }

    internal suspend fun useEnergyRainChanceCard(attemptedPropIds: MutableSet<String>): Boolean {
        try {
            val home = JSONObject(AntForestRpcCall.queryEnergyRainHome())
            if (!ResChecker.checkRes(TAG, home)) {
                Log.error(TAG, "用卡前查询能量雨机会失败，停止本次激活与补兑 raw=$home")
                return false
            }
            if (home.optBoolean("canPlayToday", false)) return true

            val propTypes = arrayOf(LIMIT_TIME_ENERGY_RAIN_CHANCE_PROP_TYPE, "ENERGY_RAIN_CHANCE")
            // 先消费现有库存；补兑成功后只重新查询一次，不连续兑换。
            for (pass in 0..1) {
                for (propType in propTypes) {
                    val bag = if (propType == LIMIT_TIME_ENERGY_RAIN_CHANCE_PROP_TYPE) {
                        queryEnergyRainChanceBag(true)
                    } else {
                        queryPropList(true)
                    } ?: return false
                    val props = bag.optJSONArray("forestPropVOList") ?: return false
                    for (i in 0 until props.length()) {
                        val prop = props.optJSONObject(i) ?: continue
                        if (getPropType(prop) != propType || !hasPropStock(prop)) continue
                        val ids = prop.optJSONArray("propIdList") ?: continue
                        for (j in 0 until ids.length()) {
                            val propId = ids.optString(j)
                            if (propId.isBlank()) continue
                            val todayFlag = StatusFlags.FLAG_FOREST_RAIN_LIMIT_TIME_CHANCE_PREFIX + propId
                            if (propType == LIMIT_TIME_ENERGY_RAIN_CHANCE_PROP_TYPE && Status.hasFlagToday(todayFlag)) continue
                            if (!attemptedPropIds.add(propId)) continue
                            val selected = JSONObject(prop.toString()).put("propIdList", JSONArray().put(propId))
                            if (!usePropBag(selected)) {
                                Log.error(TAG, "能量雨道具激活未确认[$propType][$propId]，停止本次用卡")
                                return false
                            }
                            if (propType == LIMIT_TIME_ENERGY_RAIN_CHANCE_PROP_TYPE) Status.setFlagToday(todayFlag)
                            Log.forest("成功使用一个能量雨道具: $propType，回查并消费机会")
                            delay(2000)
                            return true
                        }
                    }
                }
                if (pass == 1) break
                val latestHome = JSONObject(AntForestRpcCall.queryEnergyRainHome())
                if (!ResChecker.checkRes(TAG, latestHome)) {
                    Log.error(TAG, "补兑前查询能量雨机会失败，停止本次补兑 raw=$latestHome")
                    return false
                }
                if (latestHome.optBoolean("canPlayToday", false)) return true
                val replenishResult = ExchangeReplenisher.replenish(
                    need = ExchangeEffectNeed.FOREST_ENERGY_RAIN,
                    reason = "森林能量雨机会不足",
                    maxCount = 1,
                ) { queryPropList(true) }
                if (replenishResult != ExchangeReplenishResult.EXCHANGED) {
                    if (replenishResult == ExchangeReplenishResult.BUSINESS_LIMIT) {
                        Log.forest("能量雨次卡今日已达兑换上限")
                    }
                    return false
                }
                delay(1000)
            }
            Log.forest("当前无可激活的能量雨道具")
            return false
        } catch (e: CancellationException) {
            throw e
        } catch (th: Throwable) {
            if (th is InterruptedException) throw th
            Log.printStackTrace(TAG, "useEnergyRainChanceCard err", th)
            return false
        }
    }

    /**
     * 使用炸弹卡道具
     * 功能：对有保护罩的好友使用，可以破坏其保护罩并收取能量
     * 注意：与保护罩功能冲突，通常二选一使用
     *
     * @param bagObject 背包的JSON对象
     */
    private fun useEnergyBombCard(bagObject: JSONObject?) {
        try {
            Log.forest("尝试使用炸弹卡...")
            var jo = findPropBag(bagObject, "ENERGY_BOMB_CARD")
            if (jo == null) {
                Log.forest("背包中没有炸弹卡，尝试兑换...")
                val replenishResult = ExchangeReplenisher.replenish(
                    need = ExchangeEffectNeed.FOREST_ENERGY_BOMB,
                    reason = "森林能量炸弹卡缺货",
                    maxCount = 1
                ) {
                    queryPropList(true)
                }
                if (replenishResult == ExchangeReplenishResult.EXCHANGED) {
                    jo = findPropBag(queryPropList(true), "ENERGY_BOMB_CARD")
                } else {
                    Log.forest("能量炸弹卡补兑未完成#$replenishResult")
                }
            }

            if (jo != null) {
                Log.forest("找到炸弹卡，准备使用: $jo")
                if (usePropBag(jo)) {
                    // 使用成功后刷新真实结束时间
                    updateSelfHomePage()
                    Log.forest("能量炸弹卡使用成功，已刷新结束时间")
                }
            } else {
                Log.forest("背包中未找到任何可用炸弹卡。")
                updateSelfHomePage()
            }
        } catch (th: Throwable) {
            Log.printStackTrace(TAG, "useEnergyBombCard err", th)
        }
    }


    private fun currentForestGameCenterRecentAppRecords(): List<AntForestRpcCall.ForestGameCenterRecentAppRecord> {
        return forestGameCenterRecentAppRecords.get().entries
            .sortedByDescending { it.value }
            .take(60)
            .map { AntForestRpcCall.ForestGameCenterRecentAppRecord(it.key, it.value) }
    }

    private fun rememberForestGameCenterApp(appId: String?) {
        val normalizedAppId = appId?.takeIf { it.isNotBlank() } ?: return
        val usedAt = System.currentTimeMillis() / 1000
        forestGameCenterRecentAppRecords.updateAndGet { it + (normalizedAppId to usedAt) }
    }

    private fun rememberForestGameCenterAppIds(source: Any?) {
        when (source) {
            is JSONObject -> {
                rememberForestGameCenterApp(source.optString("appId"))
                rememberForestGameCenterApp(source.optString("game_id"))
                val keys = source.keys()
                while (keys.hasNext()) {
                    rememberForestGameCenterAppIds(source.opt(keys.next()))
                }
            }

            is JSONArray -> {
                for (i in 0 until source.length()) {
                    rememberForestGameCenterAppIds(source.opt(i))
                }
            }

            is String -> rememberForestGameCenterApp(extractForestTaskAppId(source))
        }
    }

    suspend fun doforestgame() {
        forestGameQueue.submit {
            if (runForestGameCenter() == TaskExecutionOutcome.FAILED) {
                TaskExecutionReport.current()?.recordFlow(
                    TaskFlowExecutionState(), forestTaskBlacklistModule, "森林乐园",
                    TaskFlowRunResult(false, false, false, 1, failureCount = 1),
                )
            }
        }
    }

    private suspend fun runForestGameCenter(): TaskExecutionOutcome {
        val session = AccountSessionCoordinator.currentSession() ?: return TaskExecutionOutcome.SKIPPED
        val identity = AccountSessionIdentity(session.userId, session.sessionEpoch)
        val day = System.currentTimeMillis()
        val drawKey = "gameCenter:draw"
        val attempted = mutableSetOf<String>()
        val failures = mutableSetOf<String>()
        var drawBlocked = drawKey in TaskBlacklist.getBlacklist(forestTaskBlacklistModule)
        var previousDraw: Triple<String, Int, Int>? = null
        var pendingAction: Pair<ForestGameCenterProgressCandidate, TaskFlowActionResult>? = null
        var previousGameQuota: Int? = null
        try {
            AccountSessionCoordinator.withCurrentSession(identity) {
                UserDataStoreManager.getInstance(session.userId)?.remove("forestGameCenterAttempts")
            }
            while (true) {
                currentCoroutineContext().ensureActive()
                if (ApplicationHookConstants.isOffline() ||
                    !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
                    !TimeUtil.isSameDay(day, System.currentTimeMillis())
                ) return TaskExecutionOutcome.CANCELLED

                val response = JSONObject(AntForestRpcCall.queryGameList(currentForestGameCenterRecentAppRecords()))
                rememberForestGameCenterAppIds(response)
                val querySuccess = ResChecker.checkRes(TAG, response)
                val rightsSource = resolveForestDrawRights(response, querySuccess)
                val rights = rightsSource?.drawRights
                val quota = rights?.let(::getForestDrawQuotaCanUse)
                val used = rights?.let(::getForestDrawUsedCount)
                val limit = rights?.let(::getForestDrawQuotaLimit) ?: 0
                previousDraw?.let { (source, oldQuota, oldUsed) ->
                    if (rightsSource?.sourceName != source ||
                        (quota == null || quota < 0 || quota >= oldQuota) && (used == null || used <= oldUsed)
                    ) {
                        drawBlocked = true
                        failures += drawKey
                        Log.error(TAG, "森林乐园开启宝箱后本轮权益回查未推进")
                        AccountSessionCoordinator.withCurrentSession(identity) {
                            TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, drawKey, "森林乐园开宝箱")
                        }
                    }
                }
                previousDraw = null

                val optionalTasks = queryForestLeyuanOptionalTasks()
                val candidates = buildForestGameCenterProgressCandidates(optionalTasks.orEmpty(), response)
                rememberForestGameCenterAppIdsFromCandidates(candidates)
                pendingAction?.let { (candidate, result) ->
                    val current = candidates.firstOrNull { it.key == candidate.key }
                    val priorQuota = previousGameQuota
                    val confirmed = result.progressChanged ||
                        (quota != null && priorQuota != null && quota > priorQuota) ||
                        current != null && (current.rightTimes > candidate.rightTimes ||
                            current.status != candidate.status && (current.status in FOREST_LEYUAN_REWARD_READY_STATUSES ||
                                isForestGameCenterDeliveryTerminal(current.status)))
                    if (!confirmed) {
                        val key = "gameCenter:${candidate.key}"
                        failures += key
                        Log.error(TAG, "森林乐园任务本轮回查未确认 taskId=${candidate.taskType} ${result.message} raw=${result.raw}")
                        AccountSessionCoordinator.withCurrentSession(identity) {
                            TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, key, candidate.title)
                        }
                    }
                }
                pendingAction = null

                val rewarded = receiveForestLeyuanOptionalRewards(optionalTasks.orEmpty(), attempted, failures, identity)
                if (!querySuccess || optionalTasks == null) failures += "query"
                if (ApplicationHookConstants.isOffline()) return TaskExecutionOutcome.CANCELLED
                if (!drawBlocked && quota != null && quota > 0) {
                    val count = quota.coerceAtMost(10)
                    val raw = try {
                        AntForestRpcCall.drawGameCenterAward(count)
                    } catch (t: Exception) {
                        if (t is CancellationException || t is InterruptedException) throw t
                        Log.printStackTrace(TAG, "森林乐园开启宝箱调用失败", t)
                        ""
                    }
                    val draw = runCatching { JSONObject(raw) }.getOrNull()
                    if (ApplicationHookConstants.isOffline()) return TaskExecutionOutcome.CANCELLED
                    if (draw == null || !ResChecker.checkRes(TAG, draw)) {
                        drawBlocked = true
                        failures += drawKey
                        Log.error(TAG, "森林乐园开启宝箱失败 raw=$raw")
                        AccountSessionCoordinator.withCurrentSession(identity) {
                            TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, drawKey, "森林乐园开宝箱")
                        }
                    } else {
                        previousDraw = Triple(rightsSource.sourceName, quota, used ?: -1)
                        val awards = findForestDrawAwardList(draw.optJSONObject("resData") ?: draw)
                        var energy = 0
                        val others = mutableListOf<String>()
                        if (awards != null) {
                            for (i in 0 until awards.length()) {
                                val award = awards.optJSONObject(i) ?: continue
                                val awardCount = award.optInt("awardCount")
                                if (award.optString("awardType") == "ENERGY") energy += awardCount
                                else others += "${award.optString("awardName")}x$awardCount"
                            }
                        }
                        Log.forest("森林乐园[开宝箱] 数量=$count 能量=${energy}g 其他=${others.joinToString("/")}")
                        continue
                    }
                }
                if (rewarded > 0) continue

                val remainingDraws = if (drawBlocked || quota == null || used == null) 0
                else (limit - used - quota).coerceAtLeast(0)
                val blacklist = TaskBlacklist.getBlacklist(forestTaskBlacklistModule)
                val (candidate, result) = advanceForestGameCenterCandidate(
                    candidates.filterNot { "gameCenter:${it.key}" in failures || "gameCenter:${it.key}" in blacklist },
                    attempted, remainingDraws, quota,
                ) ?: return if (failures.isEmpty()) TaskExecutionOutcome.SUCCESS else TaskExecutionOutcome.FAILED
                if (ApplicationHookConstants.isOffline()) return TaskExecutionOutcome.CANCELLED
                if (result.failureType != null) {
                    val key = "gameCenter:${candidate.key}"
                    failures += key
                    Log.error(TAG, "森林乐园任务失败 taskId=${candidate.taskType} code=${result.code} ${result.message} raw=${result.raw}")
                    AccountSessionCoordinator.withCurrentSession(identity) {
                        TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, key, candidate.title)
                    }
                } else if (result.deferredReason == DeferredReason.STATE_CONFIRMATION && result.submissionStarted != false) {
                    pendingAction = candidate to result
                    previousGameQuota = quota
                }
                if (result.stopCurrentRound && pendingAction == null) return TaskExecutionOutcome.FAILED
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            Log.printStackTrace(TAG, "森林乐园流程失败", t)
            if (ApplicationHookConstants.isOffline() ||
                !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) ||
                !TimeUtil.isSameDay(day, System.currentTimeMillis())
            ) return TaskExecutionOutcome.CANCELLED
            AccountSessionCoordinator.withCurrentSession(identity) {
                if (previousDraw != null) TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, drawKey, "森林乐园开宝箱")
                pendingAction?.let { (candidate, _) ->
                    TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, "gameCenter:${candidate.key}", candidate.title)
                }
            }
            return TaskExecutionOutcome.FAILED
        }
    }

    private data class ForestDrawRightsSource(
        val drawRights: JSONObject,
        val sourceName: String
    )

    private data class ForestLeyuanOptionalTask(
        val rawTask: JSONObject,
        val sceneCode: String,
        val taskType: String,
        val status: String,
        val title: String,
        val appId: String?,
        val awardCount: Int
    )

    private data class ForestGameCenterProgressCandidate(
        val key: String,
        val sourceName: String,
        val taskType: String,
        val title: String,
        val status: String,
        val appId: String?,
        val rightTimes: Int = 0,
        val rightTimesLimit: Int = 0,
        val rawTask: JSONObject? = null,
        val rawGame: JSONObject? = null,
        val rawBenefit: JSONObject? = null,
    )

    private fun parseForestGameCenterOptionalTasks(payload: JSONObject): List<ForestLeyuanOptionalTask> {
        val taskList = payload.optJSONObject("taskTriggerPlayInfo")?.optJSONArray("taskList") ?: return emptyList()
        return buildList {
            for (i in 0 until taskList.length()) {
                val rawTask = taskList.optJSONObject(i) ?: continue
                val sceneCode = rawTask.optString("sceneCode")
                val taskType = rawTask.optString("taskType")
                if (sceneCode.isBlank() || taskType.isBlank()) {
                    continue
                }
                val bizInfo = rawTask.optJSONObject("bizInfo") ?: JSONObject()
                val title = sequenceOf(
                    bizInfo.optString("title"),
                    bizInfo.optString("taskTitle"),
                    bizInfo.optString("desc"),
                    rawTask.optString("taskType")
                ).firstOrNull { it.isNotBlank() } ?: taskType
                val targetUrl = bizInfo.optString("targetUrl")
                val appId = extractForestTaskAppId(targetUrl)
                val awardCount = rawTask.optInt("awardCount")
                    .takeIf { it > 0 }
                    ?: rawTask.optInt("nextStageAwardCount").takeIf { it > 0 }
                    ?: rawTask.optInt("totalAwardCount")
                add(
                    ForestLeyuanOptionalTask(
                        rawTask = rawTask,
                        sceneCode = sceneCode,
                        taskType = taskType,
                        status = rawTask.optString("taskStatus"),
                        title = title,
                        appId = appId,
                        awardCount = awardCount
                    )
                )
            }
        }
    }

    private fun queryForestLeyuanOptionalTasks(): List<ForestLeyuanOptionalTask>? {
        return try {
            val response = AntForestRpcCall.queryOptionalPlay(currentForestGameCenterRecentAppRecords())
            if (response.isBlank()) {
                Log.error(TAG, "森林乐园 queryOptionalPlay 返回空")
                return null
            }
            val payload = JSONObject(response)
            rememberForestGameCenterAppIds(payload)
            if (!ResChecker.checkRes(TAG, payload)) {
                val msg = payload.optString("desc").ifBlank { payload.optString("resultDesc").ifBlank { payload.optString("memo") } }
                Log.error(TAG, "森林乐园 queryOptionalPlay 失败: $msg")
                return null
            }
            parseForestGameCenterOptionalTasks(payload)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryForestLeyuanOptionalTasks 异常", t)
            null
        }
    }

    private fun receiveForestLeyuanOptionalRewards(
        tasks: List<ForestLeyuanOptionalTask>,
        attempted: MutableSet<String>,
        failures: MutableSet<String>,
        identity: AccountSessionIdentity,
    ): Int {
        var rewardedCount = 0
        val blacklist = TaskBlacklist.getBlacklist(forestTaskBlacklistModule)
        for (task in tasks) {
            if (task.sceneCode != FOREST_LEYUAN_DAILY_TASK_SCENE_CODE ||
                task.status !in FOREST_LEYUAN_REWARD_READY_STATUSES
            ) continue
            val key = "reward:${task.sceneCode}:${task.taskType}"
            if (key in failures || key in blacklist || !attempted.add("$key:${task.awardCount}")) continue
            val request = JSONObject(task.rawTask.toString()).put("source", AntForestRpcCall.OPEN_GREEN_RIGHTS_SOURCE)
            val raw = try {
                AntForestRpcCall.receiveTaskAwardopengreen(request)
            } catch (t: Exception) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "森林乐园任务[${task.title}]领奖调用失败", t)
                ""
            }
            if (ApplicationHookConstants.isOffline()) break
            val award = runCatching { unwrapResData(JSONObject(raw)) }.getOrNull()
            when {
                award != null && isForestTaskAlreadyHandled(award) -> Log.forest("森林乐园任务[${task.title}]已领取")
                award != null && isAntiepSuccess(award) -> {
                    val suffix = task.awardCount.takeIf { it > 0 }?.let { "#$it" }.orEmpty()
                    Log.forest("森林乐园奖励🎁[${task.title}]$suffix")
                    rewardedCount++
                }
                else -> {
                    failures += key
                    if (award == null) Log.error(TAG, "森林乐园任务[${task.title}]领奖响应无效 raw=$raw")
                    else handleForestTaskRpcFailure(
                        action = "receiveTaskAwardopengreen", sceneCode = task.sceneCode, taskType = task.taskType,
                        taskTitle = task.title, response = award, terminalResult = false,
                    )
                    AccountSessionCoordinator.withCurrentSession(identity) {
                        TaskBlacklist.addToBlacklist(forestTaskBlacklistModule, key, task.title)
                    }
                }
            }
        }
        return rewardedCount
    }

    private fun buildForestGameCenterProgressCandidates(
        optionalPlayTasks: List<ForestLeyuanOptionalTask>,
        queryGameListResponse: JSONObject
    ): List<ForestGameCenterProgressCandidate> {
        val candidateMap = linkedMapOf<String, ForestGameCenterProgressCandidate>()
        optionalPlayTasks.forEach { task ->
            if (task.sceneCode != FOREST_LEYUAN_DAILY_TASK_SCENE_CODE ||
                task.status !in FOREST_LEYUAN_PROGRESS_PENDING_STATUSES
            ) {
                return@forEach
            }
            val key = "optionalPlay#${task.sceneCode}#${task.taskType}"
            candidateMap.putIfAbsent(
                key,
                ForestGameCenterProgressCandidate(
                    key = key,
                    sourceName = "queryOptionalPlay",
                    taskType = task.taskType,
                    title = task.title,
                    status = task.status,
                    appId = task.appId,
                    rawTask = task.rawTask,
                )
            )
        }
        appendForestGameCenterDeliveryCandidates(
            queryGameListResponse.optJSONObject("resData") ?: queryGameListResponse,
            candidateMap
        )
        return candidateMap.values.toList()
    }

    private fun rememberForestGameCenterAppIdsFromCandidates(candidates: List<ForestGameCenterProgressCandidate>) {
        candidates.forEach { candidate ->
            rememberForestGameCenterApp(candidate.appId)
        }
    }

    private fun forestGameCenterDecision(
        candidate: ForestGameCenterProgressCandidate,
    ): GameCenterPlayRpcCall.TaskActionDecision {
        val descriptor = GameCenterPlayRpcCall.describeTask(candidate.rawTask, candidate.rawBenefit, candidate.rawGame, leyuan = true)
        val decision =
            GameCenterPlayRpcCall.resolveTaskAction(
                candidate.rawTask,
                candidate.rawBenefit,
                candidate.rawGame,
                leyuan = true,
                clickBeforeDuration = candidate.sourceName == "queryOptionalPlay",
                directFinishSupported = candidate.sourceName == "queryOptionalPlay" &&
                    descriptor.objects.any { it.optString("actionType") in setOf("VIEW", "COUNT_DOWN") },
            )
        return if (candidate.rawTask?.optString("sceneCode") == "ANTFOREST_ENERGY_RAIN_TASK" ||
            candidate.taskType == "GAME_DONE_SLJYD") {
            GameCenterPlayRpcCall.ownerBusinessDecision("energy-rain candidate is owned by EnergyRainCoroutine")
        } else {
            decision
        }
    }

    private suspend fun advanceForestGameCenterCandidate(
        candidates: List<ForestGameCenterProgressCandidate>,
        attemptedCandidates: MutableSet<String>,
        remainingDraws: Int,
        beforeQuota: Int?,
    ): Pair<ForestGameCenterProgressCandidate, TaskFlowActionResult>? {
        val candidate = candidates.firstOrNull { item ->
            val decision = forestGameCenterDecision(item)
            val snapshotKey = "${item.key}:${item.status}:${item.rightTimes}:${item.rightTimesLimit}"
            val hasPendingReward = item.rawBenefit == null ||
                (item.rightTimesLimit > 0 && item.rightTimes < item.rightTimesLimit)
            snapshotKey !in attemptedCandidates &&
                (hasPendingReward ||
                    (remainingDraws > 0 && decision.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT)) &&
                decision.action !in setOf(
                    GameCenterPlayRpcCall.TaskAction.DEFERRED,
                    GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                )
        } ?: return null
        val snapshotKey = "${candidate.key}:${candidate.status}:${candidate.rightTimes}:${candidate.rightTimesLimit}"
        attemptedCandidates += snapshotKey
        val decision = forestGameCenterDecision(candidate)
        val sceneCode = candidate.rawTask?.optString("sceneCode").orEmpty()
        Log.forest(
            "森林乐园候选[${candidate.title}] remainingDraws=$remainingDraws " +
                GameCenterPlayRpcCall.auditDetail(
                    decision,
                    candidate.taskType,
                    candidate.appId.orEmpty(),
                    sceneCode,
                    candidate.rightTimes,
                    candidate.rightTimesLimit,
                ),
        )
        val result = try {
            when (decision.action) {
                GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT -> {
                    LeyuanGameTask.advance(
                        requireNotNull(decision.mappedTask), candidate.rawTask, candidate.rawBenefit, candidate.rawGame,
                        channel = GameTask.Forest_slxcc.channel,
                        detail = "taskId=${candidate.taskType} sceneCode=$sceneCode", logger = Log::forest,
                        confirmProgress = {
                            val response = JSONObject(AntForestRpcCall.queryGameList(currentForestGameCenterRecentAppRecords()))
                            if (!ResChecker.checkRes(TAG, "森林游戏上报后列表查询失败:", response)) {
                                null
                            } else {
                                val rights = resolveForestDrawRights(response, true)?.drawRights
                                val quota = rights?.let(::getForestDrawQuotaCanUse)
                                if (beforeQuota != null && quota != null && quota > beforeQuota) {
                                    true
                                } else if (candidate.rawBenefit != null) {
                                    val current = GameCenterPlayRpcCall.collectDeliveryBenefitCandidates(response)
                                        .firstOrNull { it.appId == candidate.appId && it.taskId == candidate.taskType }
                                    if (current == null) {
                                        Log.error(TAG, "森林游戏候选消失且权益未确认增加[${candidate.key}]")
                                        null
                                    } else {
                                        current.rightTimes > candidate.rightTimes ||
                                            current.taskStatus != candidate.status &&
                                            (current.taskStatus in FOREST_LEYUAN_REWARD_READY_STATUSES ||
                                                isForestGameCenterDeliveryTerminal(current.taskStatus))
                                    }
                                } else {
                                    val current = queryForestLeyuanOptionalTasks()?.firstOrNull {
                                        it.sceneCode == sceneCode && it.taskType == candidate.taskType
                                    }
                                    if (current == null) {
                                        Log.error(TAG, "森林游戏任务缺失且权益未确认增加[${candidate.key}]")
                                        null
                                    } else current.status in FOREST_LEYUAN_REWARD_READY_STATUSES ||
                                        isForestGameCenterDeliveryTerminal(current.status)
                                }
                            }
                        },
                    )
                }

                GameCenterPlayRpcCall.TaskAction.DIRECT_FINISH,
                GameCenterPlayRpcCall.TaskAction.CLICK_THEN_DURATION,
                GameCenterPlayRpcCall.TaskAction.DURATION_ONLY -> run {
                    if (decision.action == GameCenterPlayRpcCall.TaskAction.CLICK_THEN_DURATION) {
                        val entered = GameCenterPlayRpcCall.enterGame(requireNotNull(decision.contract).gameAppId)
                        if (!entered.accepted) return@run TaskFlowActionResult.failure(
                            entered.failureType, message = "森林乐园进入游戏失败", raw = entered.raw,
                            continueCurrentRoundOnFailure = true,
                        )
                    }
                    if (decision.action != GameCenterPlayRpcCall.TaskAction.DIRECT_FINISH) {
                        val duration = GameCenterPlayRpcCall.advanceDuration(
                            "forestLeyuanDuration:${candidate.key}", requireNotNull(decision.contract),
                        )
                        if (!duration.success || duration.deferredReason != null) return@run duration
                    }
                    if (candidate.sourceName != "queryOptionalPlay" || sceneCode.isBlank()) {
                        return@run TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, refreshAfterAction = true)
                    }
                    val finishResponseText = AntForestRpcCall.finishTaskopengreen(
                        candidate.taskType,
                        sceneCode,
                        "task_entry",
                    )
                    if (finishResponseText.isBlank()) {
                        Log.error(TAG, "森林乐园候选[${candidate.title}]完成 RPC 返回空")
                        return@run TaskFlowActionResult.failure(
                            TaskRpcFailureType.RETRYABLE_RPC, message = "完成 RPC 返回空", continueCurrentRoundOnFailure = true,
                            stopCurrentRound = ApplicationHookConstants.isOffline(),
                        ).copy(refreshAfterAction = true, progressChanged = false)
                    }
                    val finishResponse = JSONObject(finishResponseText)
                    if (isAntiepSuccess(finishResponse) || isForestTaskAlreadyHandled(finishResponse)) {
                        TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, refreshAfterAction = true)
                    } else {
                        Log.error(TAG, "森林乐园候选[${candidate.title}]完成 RPC 失败 raw=$finishResponse")
                        forestTaskActionFailureResult(
                            finishResponse, "AntForestRpcCall.finishTaskopengreen", "taskId=${candidate.taskType} sceneCode=$sceneCode",
                        ).copy(refreshAfterAction = true, progressChanged = false)
                    }
                }

                GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                GameCenterPlayRpcCall.TaskAction.EXTERNAL_BROWSE,
                GameCenterPlayRpcCall.TaskAction.DEFERRED -> TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, decision.reason)
            }
        } catch (t: Exception) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "森林乐园任务[${candidate.title}]调用失败", t)
            TaskFlowActionResult.failure(
                TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = t.message.orEmpty(),
            )
        }
        return candidate to result
    }

    private fun appendForestGameCenterDeliveryCandidates(
        source: Any?,
        candidateMap: MutableMap<String, ForestGameCenterProgressCandidate>,
    ) {
        // Keep exhausted new-user rewards available for verified daily draw replenishment.
        GameCenterPlayRpcCall.collectDeliveryBenefitCandidates(source)
            .forEach { deliveryCandidate ->
                val key = "queryGameList#${deliveryCandidate.key}"
                candidateMap.putIfAbsent(
                    key,
                    ForestGameCenterProgressCandidate(
                        key = key,
                        sourceName = "queryGameList",
                        taskType = deliveryCandidate.taskId,
                        title = deliveryCandidate.title,
                        status = deliveryCandidate.taskStatus,
                        appId = deliveryCandidate.appId,
                        rightTimes = deliveryCandidate.rightTimes,
                        rightTimesLimit = deliveryCandidate.rightTimesLimit,
                        rawGame = deliveryCandidate.rawGame,
                        rawBenefit = deliveryCandidate.rawBenefit,
                    ),
                )
            }
    }

    private fun extractForestGameCenterTracerField(tracer: String, field: String): String {
        if (tracer.isBlank()) {
            return ""
        }
        return tracer.split('~')
            .firstOrNull { it.startsWith("$field:") }
            ?.substringAfter(':')
            .orEmpty()
    }

    private fun resolveForestDrawRights(queryResponse: JSONObject, querySucceeded: Boolean): ForestDrawRightsSource? {
        if (querySucceeded) {
            val queryResData = queryResponse.optJSONObject("resData") ?: queryResponse
            findForestGameCenterRights(queryResData)?.let {
                return ForestDrawRightsSource(it, "queryGameList")
            }
        }
        return probeForestPlaygroundDrawRights(querySucceeded)
    }

    private fun findForestGameCenterRights(source: Any?): JSONObject? {
        return findForestObjectByKey(source, "gameCenterDrawRights", ::isUsableForestDrawRights)
            ?: findForestObjectByKey(source, "gameDrawAwardActivity", ::isUsableForestDrawRights)
            ?: findForestObjectByKey(source, "gameEntryInfo", ::isUsableForestDrawRights)
    }

    private fun findForestDrawAwardList(source: Any?): JSONArray? {
        return FarmGame.findFirstArrayByKey(source, "gameCenterDrawAwardList")
            ?: FarmGame.findFirstArrayByKey(source, "drawAwardList")
    }

    private fun findForestObjectByKey(
        source: Any?,
        targetKey: String,
        predicate: (JSONObject) -> Boolean
    ): JSONObject? {
        return when (source) {
            is JSONObject -> {
                source.optJSONObject(targetKey)?.takeIf(predicate)?.let { return it }
                val keys = source.keys()
                while (keys.hasNext()) {
                    val child = source.opt(keys.next())
                    findForestObjectByKey(child, targetKey, predicate)?.let { return it }
                }
                null
            }

            is JSONArray -> {
                for (index in 0 until source.length()) {
                    findForestObjectByKey(source.opt(index), targetKey, predicate)?.let { return it }
                }
                null
            }

            else -> null
        }
    }

    private fun isUsableForestDrawRights(candidate: JSONObject): Boolean {
        if (findForestDrawAwardList(candidate) != null) {
            return true
        }
        return listOf(
            "quotaCanUse",
            "quotaLimit",
            "usedQuota",
            "canUseTimes",
            "drawRightsTimes",
            "limit",
            "usedTimes"
        ).any(candidate::has)
    }

    private fun getForestDrawQuotaCanUse(drawRights: JSONObject): Int {
        if (drawRights.has("quotaCanUse")) {
            return normalizeForestDrawQuotaCount(
                drawRights.optInt("quotaCanUse"),
                drawRights.optInt("quotaPerTime")
            )
        }
        return drawRights.optInt("canUseTimes", drawRights.optInt("drawRightsTimes", 0)).coerceAtLeast(0)
    }

    private fun getForestDrawQuotaLimit(drawRights: JSONObject): Int {
        if (drawRights.has("quotaLimit")) {
            return normalizeForestDrawQuotaCount(
                drawRights.optInt("quotaLimit"),
                drawRights.optInt("quotaPerTime")
            )
        }
        return drawRights.optInt("limit", 0).coerceAtLeast(0)
    }

    private fun getForestDrawUsedCount(drawRights: JSONObject): Int {
        if (drawRights.has("usedQuota")) {
            return normalizeForestDrawQuotaCount(
                drawRights.optInt("usedQuota"),
                drawRights.optInt("quotaPerTime")
            )
        }
        return drawRights.optInt("usedTimes", 0).coerceAtLeast(0)
    }

    private fun normalizeForestDrawQuotaCount(rawQuota: Int, quotaPerTime: Int): Int {
        if (rawQuota <= 0) {
            return 0
        }
        if (quotaPerTime <= 1) {
            return rawQuota
        }
        return rawQuota / quotaPerTime
    }

    private fun probeForestPlaygroundDrawRights(querySucceeded: Boolean): ForestDrawRightsSource? {
        val flowHubResponse = runCatching {
            JSONObject(AntForestRpcCall.flowHubEntrance("FOREST_PLAY_GROUND"))
        }.getOrNull()

        if (flowHubResponse == null) {
            Log.forest("森林乐园未找到开宝箱权益，且 FOREST_PLAY_GROUND 探测返回为空")
            return null
        }

        if (!ResChecker.checkRes(TAG, flowHubResponse)) {
            val msg = flowHubResponse.optString("desc")
                .ifBlank { flowHubResponse.optString("resultDesc").ifBlank { flowHubResponse.optString("memo") } }
            Log.forest("森林乐园未找到开宝箱权益，FOREST_PLAY_GROUND 探测失败: $msg")
            return null
        }

        val resData = flowHubResponse.optJSONObject("resData") ?: flowHubResponse
        val drawRights = findForestGameCenterRights(resData)
        if (drawRights != null) {
            Log.forest("森林乐园权益已从 FOREST_PLAY_GROUND 分流返回，按新入口继续处理")
            return ForestDrawRightsSource(drawRights, "FOREST_PLAY_GROUND")
        }

        val unitList = resData.optJSONArray("unitList")
        val unitCount = unitList?.length() ?: 0
        val creativeCount = countForestPlaygroundCreatives(unitList)
        val queryPrefix = if (querySucceeded) "queryGameList 未返回权益" else "queryGameList 调用失败"
        if (creativeCount > 0) {
            Log.forest("$queryPrefix；FOREST_PLAY_GROUND 仅返回 $unitCount 组导航入口/$creativeCount 个 creative，当前无可开奖权益对象")
        } else {
            Log.forest("$queryPrefix；FOREST_PLAY_GROUND 也未返回可用权益或导航入口")
        }
        return null
    }

    private fun countForestPlaygroundCreatives(unitList: JSONArray?): Int {
        if (unitList == null) {
            return 0
        }
        var creativeCount = 0
        for (i in 0 until unitList.length()) {
            creativeCount += unitList.optJSONObject(i)?.optJSONArray("creativeList")?.length() ?: 0
        }
        return creativeCount
    }
    /**
     * 收取状态的枚举类型
     */
    enum class CollectStatus {
        AVAILABLE, WAITING, INSUFFICIENT, ROBBED
    }

    /**
     * 统一获取和缓存用户名的方法
     * @param userId 用户ID
     * @param userHomeObj 用户主页对象（可选）
     * @param fromTag 来源标记（可选）
     * @return 用户名
     */
    private fun getAndCacheUserName(userId: String?, userHomeObj: JSONObject?, fromTag: String?): String? {
        // 输入验证：userId为空时直接返回
        if (userId.isNullOrEmpty()) {
            return null
        }

        // 1. 尝试从缓存获取
        val cachedUserName = userNameCache.get(userId)
        if (!cachedUserName.isNullOrEmpty() && cachedUserName != userId) {
            // 如果缓存的不是userId本身，且不为空，则返回缓存值
            return cachedUserName
        }

        // 2. 根据上下文解析用户名
        var userName = resolveUserNameFromContext(userId, userHomeObj, fromTag)

        // 3. Fallback处理：如果解析失败，使用userId作为显示名
        if (userName.isNullOrEmpty()) {
            userName = userId
        }

        // 4. 存入缓存（只缓存有效的用户名）
        if (userName.isNotEmpty()) {
            userNameCache[userId] = userName
        }

        return userName
    }

    /**
     * 统一获取用户名的简化方法（无上下文）
     */
    private fun getAndCacheUserName(userId: String?): String? {
        return getAndCacheUserName(userId, null, null)
    }

    /**
     * 通用错误处理器
     * @param operation 操作名称
     * @param throwable 异常对象
     */
    private fun handleException(operation: String?, throwable: Throwable) {
        if (throwable is JSONException) {
            // JSON解析错误通常是网络响应问题，只记录错误信息不打印堆栈，避免刷屏
            Log.error(TAG, operation + " JSON解析错误: " + throwable.message)
        } else {
            Log.error(TAG, operation + " 错误: " + throwable.message)
            Log.printStackTrace(TAG, throwable)
        }
    }

    /**
     * 道具使用配置类
     */
    @JvmRecord
    private data class PropConfig(
        val propName: String?, val propTypes: Array<String>?,
        val condition: Supplier<Boolean?>?,
        val exchangeFunction: Supplier<Boolean?>?,
        val endTimeUpdater: Consumer<Long?>?
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as PropConfig
            if (propName != other.propName) return false
            if (!propTypes.contentEquals(other.propTypes)) return false
            if (condition != other.condition) return false
            if (exchangeFunction != other.exchangeFunction) return false
            if (endTimeUpdater != other.endTimeUpdater) return false
            return true
        }

        override fun hashCode(): Int {
            var result = propName?.hashCode() ?: 0
            result = 31 * result + (propTypes?.contentHashCode() ?: 0)
            result = 31 * result + (condition?.hashCode() ?: 0)
            result = 31 * result + (exchangeFunction?.hashCode() ?: 0)
            result = 31 * result + (endTimeUpdater?.hashCode() ?: 0)
            return result
        }
    }

    /**
     * 通用道具使用模板方法
     *
     * @param bagObject    背包对象
     * @param config       道具配置
     * @param constantMode 是否开启永动机模式
     */
    private fun usePropTemplate(bagObject: JSONObject?, config: PropConfig, constantMode: Boolean) {
        try {
            if (config.condition != null && !config.condition.get()!!) {
                Log.forest("不满足使用" + config.propName + "的条件")
                return
            }
            Log.forest("尝试使用" + config.propName + "...")
            // 按优先级查找道具
            var propObj: JSONObject? = null
            for (propType in config.propTypes!!) {
                propObj = findPropBag(bagObject, propType)
                if (propObj != null) break
            }
            // 如果背包中没有道具且开启永动机，尝试兑换
            if (propObj == null && constantMode && config.exchangeFunction != null) {
                Log.forest("背包中没有" + config.propName + "，尝试兑换...")
                if (config.exchangeFunction.get() == true) {
                    // 重新查找兑换后的道具
                    for (propType in config.propTypes) {
                        propObj = findPropBag(queryPropList(), propType)
                        if (propObj != null) break
                    }
                }
            }
            if (propObj != null) {
                // 针对限时双击卡的时间检查
                if ("双击卡" == config.propName) {
                    val propType = propObj.optString("propType")
                    if ("ENERGY_DOUBLE_CLICK" == propType) {
                        val decision = evaluateTriggerDecision(doubleCardTime, StatusFlags.FLAG_ANTFOREST_DOUBLE_CARD_TRIGGER_INDEX)
                        if (decision?.allowNow != true) {
                            logTriggerWaiting("双击卡", decision)
                            return
                        }
                        consumeTriggerSlot(StatusFlags.FLAG_ANTFOREST_DOUBLE_CARD_TRIGGER_INDEX, decision.matchedSlotIndex)
                    }
                }
                Log.forest("找到" + config.propName + "，准备使用: " + propObj)
                if (usePropBag(propObj)) {
                    config.endTimeUpdater?.accept(System.currentTimeMillis())
                }
            } else {
                Log.forest("背包中未找到任何可用的" + config.propName + "，本次不额外刷新主页")
            }
        } catch (th: Throwable) {
            handleException("use" + config.propName, th)
        }
    }

    /**
     * 从上下文中解析用户名
     */
    private fun resolveUserNameFromContext(
        userId: String?,
        userHomeObj: JSONObject?,
        fromTag: String?
    ): String? {
        var userName: String? = null

        if ("pk" == fromTag && userHomeObj != null) {
            val userEnergy = userHomeObj.optJSONObject("userEnergy")
            if (userEnergy != null) {
                userName = "PK榜好友|" + userEnergy.optString("displayName")
            }
        } else {
            userName = UserMap.getMaskName(userId)
            if ((userName == null || userName == userId) && userHomeObj != null) {
                val userEnergy = userHomeObj.optJSONObject("userEnergy")
                if (userEnergy != null) {
                    val displayName = userEnergy.optString("displayName")
                    if (!displayName.isEmpty()) {
                        userName = displayName
                    }
                }
            }
        }
        return userName
    }

    companion object {
        val TAG: String = AntForest::class.java.getSimpleName()

        // 访问好友主页过快容易触发风控；这里在并发和最小间隔上做保守兜底（仍可通过配置调大查询间隔）。
        private const val FRIEND_PROCESS_CONCURRENCY = 1
        private const val FRIEND_HOME_MIN_INTERVAL_MS = 1700
        private const val GIFT7TH_SIGN_SCENE_CODE = "ANTFOREST_GIFT7TH_SIGN_202506"
        private const val GIFT7TH_SIGN_SOURCE = "chInfo_ch_appcenter__chsub_9patch"
        private const val FOREST_SIGN_TASK_TYPE = "__FOREST_SIGN__"
        private const val FOREST_LEYUAN_DAILY_TASK_SCENE_CODE = "ANTFOREST_LEYUAN_DAILY_TASK"
        private const val FOREST_GAME_CENTER_NEW_USER_SCENE_CODE = "ANTFOREST_GAME_CENTER_NEW_USER"
        private const val ONE_CLICK_WATERING_TASK_TYPE = "ONE_CLICK_WATERING_V1"
        private const val LEGACY_FOREST_GAME_TASK_TYPE = "mokuai_senlin_hlz"
        private const val VITALITY_ENERGY_RAIN_RIGHTS_ID = "VITALITY_ENERGYRAIN_3DAYS"
        private const val LIMIT_TIME_ENERGY_RAIN_CHANCE_PROP_TYPE = "LIMIT_TIME_ENERGY_RAIN_CHANCE"
        private const val ROB_MULTIPLIER_DAILY_USE_LIMIT = 10
        private const val ROB_MULTIPLIER_PENDING_KEY = "forestRobMultiplierPending"
        private const val ROB_MULTIPLIER_FACTOR_EPS = 0.0001
        private val FOREST_LEYUAN_REWARD_READY_STATUSES = setOf("FINISHED", "WAIT_RECEIVE", "TO_RECEIVE")
        private val FOREST_LEYUAN_PROGRESS_PENDING_STATUSES = setOf("TODO", "WAIT_COMPLETE", "NOT_TRIGGER")
        private val FOREST_GAME_CENTER_DELIVERY_TERMINAL_STATUSES = setOf(
            "RECEIVED",
            "HAS_RECEIVED",
            "DONE",
            "SUCCESS",
            "COMPLETED"
        )
        private val APP_ID_QUERY_REGEX = Regex("""(?:^|[?&])appId=([0-9]+)""")

        @JvmField
        var instance: AntForest? = null


        private val offsetTimeMath = Average(5)

        /** 保护罩默认在剩余 24 小时时尝试续用。 */
        private const val DEFAULT_SHIELD_RENEW_THRESHOLD_HOURS = 24
        var giveEnergyRainList: FriendSelectionModelField? = null //能量雨赠送列表
        var medicalHealthOption: SelectModelField? = null //医疗健康选项
        var ecoLifeOption: SelectModelField? = null

        /**
         * 异常返回检测开关
         */
        private var errorWait = false
        var ecoLifeOpen: BooleanModelField? = null
        private var totalCollected = 0
        private var totalHelpCollected = 0
        private var totalWatered = 0
        private const val MAX_BATCH_SIZE = 6

        // 找能量功能的冷却时间（毫秒），15分钟
        private const val TAKE_LOOK_COOLDOWN_MS = 15 * 60 * 1000L
        private const val TAKE_LOOK_MAX_ATTEMPTS = 80

        /**
         * 下次可以执行找能量的时间戳
         * 使用 @Volatile 确保多线程环境下的可见性
         */
        @Volatile
        private var nextTakeLookTime: Long = 0

        private fun propEmoji(propName: String): String {
            val tag: String = if (propName.contains("保")) {
                "🛡️"
            } else if (propName.contains("双")) {
                "👥"
            } else if (propName.contains("加")) {
                "🌪"
            } else if (propName.contains("雨")) {
                "🌧️"
            } else if (propName.contains("炸")) {
                "💥"
            } else {
                "🥳"
            }
            return tag
        }
    }

    /**
     * 检查用户是否有保护罩或炸弹（按照原有逻辑）
     */
    private fun checkUserShieldAndBomb(userHomeObj: JSONObject, userName: String?, userId: String, serverTime: Long): Boolean {
        var hasProtection = false
        val isSelf = userId == UserMap.currentUid

        if (!isSelf) {
            val shieldEndTime = ForestUtil.getShieldEndTime(userHomeObj)
            val bombEndTime = ForestUtil.getBombCardEndTime(userHomeObj)
            maxOf(shieldEndTime, bombEndTime)

            if (shieldEndTime > serverTime) {
                hasProtection = true
                val remainingHours = (shieldEndTime - serverTime) / (1000 * 60 * 60)
                Log.forest("[$userName]被能量罩❤️保护着哟(还剩${remainingHours}h)，跳过收取")
            }
            if (bombEndTime > serverTime) {
                hasProtection = true
                val remainingHours = (bombEndTime - serverTime) / (1000 * 60 * 60)
                Log.forest("[$userName]开着炸弹卡💣(还剩${remainingHours}h)，跳过收取")
            }
        }

        return hasProtection
    }

    /**
     * 专门用于蹲点的能量收取方法
     */
    @SuppressLint("SimpleDateFormat")
    private fun collectEnergyForWaiting(
        task: EnergyWaitingManager.WaitingTask,
        userHomeObj: JSONObject,
        userName: String?,
    ): CollectResult {
        try {
            val userId = task.userId
            val fromTag = task.fromTag
            val targetBubbleId = task.bubbleId
            Log.forest("蹲点收取开始：用户[${userName}] userId[${userId}] targetBubbleId[$targetBubbleId] fromTag[${fromTag}]")
            if (userHomeObj.optString("resultDesc").contains("暂时无法使用蚂蚁森林")) {
                TaskExecutionReport.current()?.forestWritesRestricted?.set(true)
                TaskExecutionReport.current()?.recordException()
                return CollectResult(
                    success = false, userName = userName, message = userHomeObj.optString("resultDesc"),
                    waitingOutcome = WaitingCollectOutcome.HARD_FAIL,
                )
            }
            if (!ResChecker.checkRes(TAG, "蹲点用户主页查询失败:", userHomeObj)) {
                return CollectResult(
                    success = false,
                    userName = userName,
                    message = "无法查询用户能量信息",
                    waitingOutcome = WaitingCollectOutcome.HOME_UNAVAILABLE,
                )
            }
            if (EnergyWaitingManager.isBubbleInCooldown(userId, targetBubbleId)) {
                return CollectResult(
                    success = false,
                    userName = userName,
                    message = "目标能量球仍在冷却期",
                    waitingOutcome = WaitingCollectOutcome.TARGET_UNAVAILABLE,
                )
            }

            // 获取服务器时间
            val serverTime = userHomeObj.optLong("now", System.currentTimeMillis())
            // 判断是否是自己的账号
            val isSelf = userId == UserMap.currentUid

            // 先检查保护罩和炸弹（仅对好友检查）
            val shieldEndTime = ForestUtil.getShieldEndTime(userHomeObj)
            val bombEndTime = ForestUtil.getBombCardEndTime(userHomeObj)
            val hasShield = shieldEndTime > serverTime
            val hasBomb = bombEndTime > serverTime
            val hasProtection = hasShield || hasBomb

            Log.forest("蹲点收取保护检查详情：")
            Log.forest("  是否是主号: $isSelf")
            Log.forest("  服务器时间: $serverTime (${
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(
                        Date(serverTime)
                    )
                })"
            )
            Log.forest("  保护罩结束时间: $shieldEndTime (${
                    if (shieldEndTime > 0) SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(
                        Date(shieldEndTime)
                    ) else "无保护罩"
                })"
            )
            Log.forest("  炸弹卡结束时间: $bombEndTime (${
                    if (bombEndTime > 0) SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(
                        Date(bombEndTime)
                    ) else "无炸弹卡"
                })"
            )
            Log.forest("  是否有保护罩: $hasShield")
            Log.forest("  是否有炸弹卡: $hasBomb")
            Log.forest("  总体保护状态: $hasProtection")

            // 只对好友账号进行保护检查，主号无视保护罩
            if (!isSelf && hasProtection) {
                // 调用原有的日志输出方法
                checkUserShieldAndBomb(userHomeObj, userName, userId, serverTime)
                return CollectResult(
                    success = false,
                    userName = userName,
                    message = "有保护，已跳过",
                    hasShield = hasShield,
                    hasBomb = hasBomb,
                    waitingOutcome = WaitingCollectOutcome.HARD_FAIL
                )
            }

            // 主号的保护罩不影响收取自己的能量
            if (isSelf && hasProtection) {
                Log.forest("  ⭐ 主号有保护罩，但可以收取自己的能量")
            }

            // 只读取本次主页，通用 collectEnergy 会提前收取整页能量。
            val availableBubbles: MutableList<Long> = ArrayList()
            extractBubbleInfo(
                userHomeObj,
                serverTime,
                availableBubbles,
                userId,
                collectWaitingTasks = false,
                logSummary = false
            )

            if (targetBubbleId !in availableBubbles) {
                return CollectResult(
                    success = false,
                    userName = userName,
                    message = "目标能量球当前不可收",
                    waitingOutcome = WaitingCollectOutcome.TARGET_UNAVAILABLE,
                )
            }

            val targetBubbleIds = mutableListOf(targetBubbleId)
            Log.forest("蹲点收取确认目标能量球[$targetBubbleId]可收；同页其他${availableBubbles.size - 1}个气泡不随本任务提交")

            // 记录收取前的总能量
            val beforeTotal = totalCollected

            if (!canRunWaitingCollection()) {
                return CollectResult(
                    success = false,
                    userName = userName,
                    message = "收集能量关闭或模块休眠，暂停蹲点收取",
                    paused = true,
                )
            }
            // 蹲点任务只允许提交自身目标，不能携带同主页的其他气泡。
            val collectVivaResult = collectVivaEnergy(
                userId,
                userHomeObj,
                targetBubbleIds,
                fromTag,
                skipPropCheck = true,
            )
            val failedBubbleIds = collectVivaResult.failedBubbleIds

            // 计算收取的能量数量
            val collectedEnergy = totalCollected - beforeTotal
            val requestedBubbleIds = targetBubbleIds.toSet()
            val allRequestedFailed = failedBubbleIds.isNotEmpty() && failedBubbleIds.containsAll(requestedBubbleIds)

            return if (collectedEnergy > 0) {
                CollectResult(
                    success = true,
                    userName = userName,
                    energyCount = collectedEnergy,
                    totalCollected = totalCollected,
                    message = "收取目标能量球[$targetBubbleId]成功，${collectedEnergy}g能量",
                    failedBubbleIds = failedBubbleIds,
                    waitingOutcome = WaitingCollectOutcome.SUCCESS
                )
            } else if (!canRunWaitingCollection()) {
                CollectResult(
                    success = false,
                    userName = userName,
                    message = "收集能量关闭或模块休眠，暂停蹲点收取",
                    paused = true,
                )
            } else if (allRequestedFailed) {
                CollectResult(
                    success = false,
                    userName = userName,
                    message = "服务端标记目标能量球收取失败",
                    failedBubbleIds = failedBubbleIds,
                    allRequestedBubblesFailed = true,
                    waitingOutcome = if (collectVivaResult.allFailedBubblesExpired) {
                        WaitingCollectOutcome.SOFT_EXPIRED
                    } else {
                        WaitingCollectOutcome.HARD_FAIL
                    }
                )
            } else {
                CollectResult(
                    success = false,
                    userName = userName,
                    message = "未收取到任何能量",
                    waitingOutcome = WaitingCollectOutcome.HARD_FAIL
                )
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectEnergyForWaiting err", e)
            return CollectResult(
                success = false,
                userName = userName,
                message = "收取异常：${e.message}",
                waitingOutcome = WaitingCollectOutcome.HARD_FAIL
            )
        }
    }

    private fun queryWaitingTargetHome(task: EnergyWaitingManager.WaitingTask): JSONObject? {
        val fromAct = if (task.isPkContest()) "PKContest" else "TAKE_LOOK_FRIEND"
        return if (task.isSelf()) {
            querySelfHome()
        } else {
            queryFriendHome(task.userId, fromAct, forceRefresh = true)
        }
    }

    private data class WaitingFailedCollectRecheckResult(
        val message: String,
        val outcome: WaitingCollectOutcome
    )

    private fun recheckWaitingBubblesAfterFailedCollect(
        task: EnergyWaitingManager.WaitingTask,
        userName: String?,
        failedBubbleIds: Set<Long>,
        initialOutcome: WaitingCollectOutcome
    ): WaitingFailedCollectRecheckResult {
        val latestHome = queryWaitingTargetHome(task)
            ?: return WaitingFailedCollectRecheckResult(
                message = if (initialOutcome == WaitingCollectOutcome.SOFT_EXPIRED) {
                    "目标能量球已竞态失效，主页复核失败"
                } else {
                    "服务端标记目标能量球收取失败，主页复核失败"
                },
                outcome = initialOutcome
            )
        val latestUserName = getAndCacheUserName(task.userId, latestHome, task.fromTag)
            ?: userName
            ?: task.userName
        val finalOutcome = classifyWaitingFailedBubbleOutcome(latestHome, failedBubbleIds, initialOutcome)
        val rebuiltCount = rebuildWaitingTasksAfterFailedCollect(
            task,
            latestHome,
            latestUserName,
            failedBubbleIds
        )
        val messagePrefix = if (finalOutcome == WaitingCollectOutcome.SOFT_EXPIRED) {
            "目标能量球已竞态失效"
        } else {
            "服务端标记目标能量球收取失败"
        }
        val message = if (rebuiltCount > 0) {
            "$messagePrefix，已复核并重建${rebuiltCount}个新蹲点任务"
        } else {
            "$messagePrefix，已复核未发现新的可蹲点能量球"
        }
        return WaitingFailedCollectRecheckResult(message, finalOutcome)
    }

    private fun classifyWaitingFailedBubbleOutcome(
        latestHome: JSONObject,
        failedBubbleIds: Set<Long>,
        initialOutcome: WaitingCollectOutcome
    ): WaitingCollectOutcome {
        if (initialOutcome == WaitingCollectOutcome.SOFT_EXPIRED) {
            return WaitingCollectOutcome.SOFT_EXPIRED
        }
        if (failedBubbleIds.isEmpty()) {
            return initialOutcome
        }
        val bubbles = if (isTeam(latestHome)) {
            latestHome.optJSONObject("teamHomeResult")
                ?.optJSONObject("mainMember")
                ?.optJSONArray("bubbles")
        } else {
            latestHome.optJSONArray("bubbles")
        } ?: return initialOutcome

        val bubbleStateMap = HashMap<Long, JSONObject>()
        for (i in 0 until bubbles.length()) {
            val bubble = bubbles.optJSONObject(i) ?: continue
            val bubbleId = bubble.optLong("id", 0L)
            if (bubbleId > 0L) {
                bubbleStateMap[bubbleId] = bubble
            }
        }
        val allExpired = failedBubbleIds.all { bubbleId ->
            val bubble = bubbleStateMap[bubbleId] ?: return@all true
            val collectStatus = bubble.optString("collectStatus")
            bubble.optBoolean("robbedToday") ||
                bubble.optBoolean("unavailable") ||
                collectStatus.equals(CollectStatus.ROBBED.name, ignoreCase = true) ||
                collectStatus.equals("COLLECTED", ignoreCase = true)
        }
        return if (allExpired) {
            WaitingCollectOutcome.SOFT_EXPIRED
        } else {
            WaitingCollectOutcome.HARD_FAIL
        }
    }

    private fun rebuildWaitingTasksAfterFailedCollect(
        task: EnergyWaitingManager.WaitingTask,
        userHomeObj: JSONObject,
        userName: String?,
        failedBubbleIds: Set<Long>
    ): Int {
        val serverTime = userHomeObj.optLong("now", System.currentTimeMillis())
        val effectiveNow = maxOf(serverTime, System.currentTimeMillis())
        val isSelf = task.isSelf()
        val excludedBubbleIds = failedBubbleIds + task.bubbleId
        val bubbles = if (isTeam(userHomeObj)) {
            userHomeObj.optJSONObject("teamHomeResult")
                ?.optJSONObject("mainMember")
                ?.optJSONArray("bubbles")
        } else {
            userHomeObj.optJSONArray("bubbles")
        } ?: return 0

        var rebuiltCount = 0
        for (i in 0 until bubbles.length()) {
            val bubble = bubbles.optJSONObject(i) ?: continue
            if (bubble.optString("collectStatus") != CollectStatus.WAITING.name) {
                continue
            }

            val bubbleId = bubble.optLong("id", 0L)
            if (bubbleId <= 0L || bubbleId in excludedBubbleIds) {
                continue
            }

            val bubbleCount = bubble.optInt("fullEnergy", 0)
            if (bubbleCount <= 0) {
                continue
            }
            if (isSelf && !shouldCollectSelfBubble(bubbleCount)) {
                continue
            }

            val produceTime = bubble.optLong("produceTime", 0L)
            if (produceTime <= effectiveNow) {
                continue
            }
            if (!isSelf && shouldSkipWaitingTaskDueToProtection(userHomeObj, produceTime, effectiveNow)) {
                continue
            }
            if (EnergyWaitingManager.hasWaitingTask(task.userId, bubbleId, produceTime)) {
                continue
            }

            EnergyWaitingManager.addWaitingTask(
                userId = task.userId,
                userName = userName ?: task.userName,
                bubbleId = bubbleId,
                produceTime = produceTime,
                fromTag = task.fromTag.ifBlank { "蹲点收取" },
                userHomeObj = userHomeObj
            )
            rebuiltCount++
        }

        val safeUserName = userName ?: task.userName
        if (rebuiltCount > 0) {
            Log.forest("蹲点复核[$safeUserName]：跳过 failedBubbleIds=$excludedBubbleIds，已重建${rebuiltCount}个新蹲点任务")
        } else {
            Log.forest("蹲点复核[$safeUserName]：跳过 failedBubbleIds=$excludedBubbleIds，未发现新的可蹲点能量球")
        }
        return rebuiltCount
    }

    /**
     * 实现EnergyCollectCallback接口
     * 为蹲点管理器提供能量收取功能（增强版）
     */
    override fun addToTotalCollected(energyCount: Int) {
        if (energyCount <= 0) return
        selfId?.takeIf { it.isNotBlank() }?.let { uid ->
            Statistics.addData(uid, Statistics.DataType.COLLECTED, energyCount)
            totalCollected = Statistics.getData(uid, Statistics.TimeType.DAY, Statistics.DataType.COLLECTED)
        } ?: run {
            totalCollected += energyCount
        }
    }

    override fun getWaitingCollectDelay(): Long {
        return 0L // 立即收取，无延迟
    }

    override fun canRunWaitingCollection(): Boolean {
        // 蹲点独立于主任务运行，必须按执行时刻判断，不能依赖轮询更新的缓存状态。
        return isCollectEnergyEnabled() && !BaseModel.modelSleepTime.isActive(System.currentTimeMillis())
    }

    override suspend fun collectUserEnergyForWaiting(task: EnergyWaitingManager.WaitingTask): CollectResult {
        if (jsonCollectMap.contains(task.userId)) {
            Log.forest("蹲点收取[${task.userName}]在不收能量名单中，已暂停")
            return CollectResult(
                success = false,
                userName = task.userName,
                message = "当前用户禁止收取能量",
                paused = true,
                waitingOutcome = WaitingCollectOutcome.SUCCESS
            )
        }
        return try {
            withContext(Dispatchers.Default) {
                val pausedResult = CollectResult(
                    success = false,
                    userName = task.userName,
                    message = "收集能量关闭或模块休眠，暂停蹲点收取",
                    paused = true,
                )
                if (!canRunWaitingCollection()) return@withContext pausedResult
                val friendHomeObj = queryWaitingTargetHome(task)
                if (!canRunWaitingCollection()) return@withContext pausedResult
                if (friendHomeObj != null) {
                    // 获取真实用户名
                    val realUserName = getAndCacheUserName(task.userId, friendHomeObj, task.fromTag)
                    val isSelf = task.userId == UserMap.currentUid
                    Log.forest("蹲点收取：用户[${realUserName}] userId=${task.userId} currentUid=${UserMap.currentUid} isSelf=${isSelf}")
                    // 蹲点路径独立检查保护状态，并且只提交当前任务的目标能量球。
                    val result = collectEnergyForWaiting(task, friendHomeObj, realUserName)
                    if (result.success && result.energyCount > 0 && canRunWaitingCollection()) {
                        runCatching {
                            updateSelfHomePage(collectRobMultiplierEnergy = true)
                        }.onFailure {
                            Log.printStackTrace(TAG, "蹲点后领取N倍卡能量失败", it)
                        }
                    }
                    val finalResult = if (result.allRequestedBubblesFailed && canRunWaitingCollection()) {
                        val recheckResult = recheckWaitingBubblesAfterFailedCollect(
                            task,
                            realUserName,
                            result.failedBubbleIds,
                            result.waitingOutcome
                        )
                        result.copy(
                            userName = realUserName,
                            message = recheckResult.message,
                            waitingOutcome = recheckResult.outcome
                        )
                    } else {
                        result.copy(userName = realUserName)
                    }
                    finalResult
                } else {
                    CollectResult(
                        success = false,
                        userName = task.userName,
                        message = "无法获取用户主页信息",
                        waitingOutcome = WaitingCollectOutcome.HOME_UNAVAILABLE
                    )
                }
            }
        } catch (e: CancellationException) {
            // 协程取消是正常现象，不记录为错误
            Log.forest("collectUserEnergyForWaiting 协程被取消")
            throw e  // 必须重新抛出以保证取消机制正常工作
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectUserEnergyForWaiting err", e)
            CollectResult(
                success = false,
                userName = task.userName,
                message = "异常：${e.message}",
                waitingOutcome = WaitingCollectOutcome.HARD_FAIL
            )
        }
    }

    /**
     * 判断是否为团队
     *
     * @param homeObj 用户主页的JSON对象
     * @return 是否为团队
     */
    internal fun isTeam(homeObj: JSONObject): Boolean {
        return homeObj.optString("nextAction", "") == "Team"
    }

    /**
     * 手动触发森林打地鼠
     */
    suspend fun manualWhackMole() {
        try {
            val obj = querySelfHome()
            if (obj != null) {
                Log.forest("🎮 手动触发拼手速任务")
                WhackMole.startSuspend()
            } else {
                Log.forest("无法获取自己主页信息")
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.printStackTrace(TAG, t)
        }
    }

    /**
     * 手动运行能量雨逻辑
     * @param exchange 是否在机会耗尽后使用库存卡并按配置补兑
     */
    suspend fun manualUseEnergyRain(exchange: Boolean) {
        try {
            Log.forest("🚀 开始执行手动能量雨任务...")
            val obj = querySelfHome()
            if (obj != null) {

                if (EnergyRainCoroutine.execEnergyRain(
                        isManual = true,
                        chanceCardUser = { attemptedPropIds ->
                            exchange && useEnergyRainChanceCard(attemptedPropIds)
                        },
                        gameTaskCloser = EnergyRainCoroutine.EnergyRainGameDriveCloser { request ->
                            closeEnergyRainGameDriveTask(request)
                        }
                    )
                ) {
                    handleEnergyRainPostFlow()
                    if (!hasPendingRobMultiplierEnergy()) {
                        updateSelfHomePage(homePageSource = AntForestRpcCall.BACK_FROM_ENERGY_RAIN_SOURCE)
                    }
                    if (hasPendingRobMultiplierEnergy()) {
                        updateSelfHomePage(
                            collectRobMultiplierEnergy = true
                        )
                    }
                }
                Log.forest("✅ 手动能量雨任务处理完毕")
            } else {
                Log.forest("无法获取自己主页信息")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "manualUseEnergyRain 异常:", t)
        }
    }
}
