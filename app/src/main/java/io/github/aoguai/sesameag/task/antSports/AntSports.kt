package io.github.aoguai.sesameag.task.antSports

import io.github.aoguai.sesameag.task.antFarm.AntFarmRpcCall

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Base64
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.entity.MapperEntity
import io.github.aoguai.sesameag.entity.friend.FriendCapabilityState
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.ExchangeOptionsRefreshBridge
import io.github.aoguai.sesameag.hook.HookReadyChecker
import io.github.aoguai.sesameag.hook.internal.LocationHelper
import io.github.aoguai.sesameag.hook.keepalive.PersistentLaunchPolicy
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleDefaults
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleState
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.model.BaseModel
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.HourOfDayModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectModelField
import io.github.aoguai.sesameag.model.modelFieldExt.StringModelField
import io.github.aoguai.sesameag.task.AnswerAI.AnswerAI
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskCommon
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowDecision
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.exchange.ExchangeCost
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectCatalog
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectNeed
import io.github.aoguai.sesameag.task.exchange.ExchangeFetchPacing
import io.github.aoguai.sesameag.task.exchange.ExchangeItem
import io.github.aoguai.sesameag.task.exchange.ExchangeLimit
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionRow
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsCache
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsSnapshot
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenishResult
import io.github.aoguai.sesameag.task.exchange.ExchangeSafety
import io.github.aoguai.sesameag.task.exchange.ExchangeSafetyRules
import io.github.aoguai.sesameag.util.*
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.friend.FriendCapabilityRecorder
import io.github.aoguai.sesameag.util.maps.IdMapManager
import io.github.aoguai.sesameag.util.maps.SportsEnergyExchangeMap
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean

import kotlin.math.max
import kotlin.math.min

/**
 * @file AntSports.kt
 * @brief 目标应用蚂蚁运动主任务逻辑（Kotlin 重构版）。
 *
 * @details
 * 负责统一调度蚂蚁运动相关的所有自动化逻辑，包括：
 * - 步数同步与新版行走路线
 * - 运动任务面板任务、首页能量球任务
 * - 首页金币收集、慈善捐步
 * - 文体中心任务 / 走路挑战赛
 * - 抢好友大战（训练好友 + 抢购好友）
 * - 健康岛（Neverland）任务、泡泡、走路建造
 *
 * 所有 RPC 调用均通过 {@link AntSportsRpcCall} 与 {@link AntSportsRpcCall.NeverlandRpcCall} 完成。
 */
@SuppressLint("DefaultLocale")
class AntSports : ModelTask() {
    private val taskWorkflowQueue = SerialTaskQueue()

    companion object {
        /** @brief 日志 TAG */
        private val TAG: String = AntSports::class.java.simpleName

        /** @brief 运动任务黑名单模块名 */
        private const val SPORTS_TASK_BLACKLIST_MODULE = "运动"
        private const val SPORTS_CHECK_IN_TITLE = "运动签到"
        private const val SPORTS_DOLPHIN_ACTIVITY_TITLE = "海豚活动"
        private const val SPORTS_WALK_CHALLENGE_TITLE = "走路挑战赛"

        /** @brief 训练好友目标变更重试上限 */
        private const val MAX_TRAIN_MEMBER_CHANGED_RETRIES = 5

        /** @brief 步数同步子任务 ID，用于避免同一天重复排队 */
        private const val SYNC_STEP_CHILD_TASK_ID = "syncStep"
        private const val SYNC_STEP_CONFIRM_CHILD_TASK_ID = "syncStepConfirm"
        private const val SYNC_STEP_CONFIRM_TARGET_STEP_KEY = "target_step"
        const val PERSISTENT_CHILD_KIND = "sports_child_task"
        private const val MOTION_DAILY_QUIZ_REWARD_TASK_ID = "QUIZ_ANSWER_ENERGY_BALL_TASK"

        private const val WALK_CHALLENGE_SPORTS_TYPE = "walk"
        private const val WALK_CHALLENGE_MIN_STEP_COUNT = 150
        private const val WALK_CHALLENGE_STEP_LENGTH_METER = 0.75
        private const val WALK_CHALLENGE_MIN_DISTANCE_METER = 100.0
        private const val WALK_CHALLENGE_WALK_CALORIE_FACTOR = 0.8214
        private const val USER_PATH_PAGE_SIZE = 7
        private const val NEVERLAND_SOURCE_SPORT_HOME = "ch_toufang__yundongshouye"
        private val NEVERLAND_SOURCE_CANDIDATES = listOf(NEVERLAND_SOURCE_SPORT_HOME)

    }

    private data class SportsHomeRewardCandidate(
        val recordId: String,
        val sourceName: String,
        val taskId: String,
        val completedTaskId: String?,
        val coinAmount: Int
    )

    private data class SportsHomeRewardScanResult(
        val candidates: LinkedHashMap<String, SportsHomeRewardCandidate> = LinkedHashMap(),
        var missingRecordIdCount: Int = 0
    )

    private data class SportsHomeTaskCompletionResult(
        val response: JSONObject,
        val action: String,
        val rpc: String,
        val source: String
    )

    private enum class SportsHomeBubbleClosure {
        SUPPORTED,
        COMMERCIAL_AD_CONTEXT_REQUIRED,
        SETTLEMENT_NO_CLOSURE,
        SIGNUP_REQUIRED,
        AD_BIZ_ID_MISSING,
        UNKNOWN_ACTION,
    }


    private data class WalkChallengeGame(
        val gameId: String,
        val name: String,
        val userGameId: String = "",
        val totalProgressValue: Double = 0.0,
        val userProgressGameValue: Double = 0.0,
        val progressUnit: String = "",
        val sportsDataType: String = "",
        val status: String = ""
    )

    private data class WalkChallengeEvent(
        val gameEventId: String,
        val rightsPackageId: String,
        val title: String,
        val progressValue: Double,
        val progressUnit: String,
        val defaultSelected: Boolean
    )

    private data class WalkChallengeJoinQuery(
        val success: Boolean,
        val game: WalkChallengeGame? = null
    )

    private data class WalkChallengeSportRecord(
        val recordId: String,
        val sportsType: String,
        val stepCount: Int,
        val distance: Double,
        val durationSeconds: Int,
        val calories: Double,
        val averageSpeed: Double,
        val startTime: Long,
        val finishTime: Long,
        val geoPoints: String,
        val goalValue: String
    )

    private data class SportsTrainTarget(
        val memberId: String,
        val originBossId: String,
        val userName: String
    )

    private data class SportsTrainItemSelection(
        val bizId: String,
        val itemType: String,
        val itemName: String,
        val taskId: String
    )

    private data class ClubMemberCandidate(
        val currentBossId: String,
        val memberId: String,
        val originBossId: String,
        val price: Int
    )

    private data class NeverlandRewardCandidate(
        val rewardId: String,
        val name: String,
        val status: String,
        val prizeStatus: String
    )

    private data class SportsEnergyExchangeCandidate(
        val item: ExchangeItem,
        val benefitId: String,
        val itemId: String,
        val materialType: String,
        val cityCode: String
    )

    private data class RouteConfig(
        val themeIds: List<String>,
        val pathIds: List<String>,
        val themeLoop: Boolean,
        val routeLoop: Boolean,
        val reviveSteps: Boolean,
        val reviveTask: Boolean
    )

    private data class RouteCandidate(
        val pathId: String,
        val name: String = "",
        val themeId: String? = null,
        val cityId: String? = null,
        val status: String = ""
    )

    /** 当前运行中从用户路线历史获得的结构化快照，不与路线详情混用。 */
    private data class UserPathSnapshot(
        val pathId: String,
        val pathCompleteStatus: String,
        val dayLimit: Boolean?,
        val pathOnlineStatus: String?,
        val pathProgress: Int?,
        val lastGoTime: String?,
    )

    private data class RouteKnowledgeCity(
        val cityId: String,
        val cityName: String,
        val total: Int,
        val received: Int,
        val status: String = "",
        val themeId: String? = null
    )

    private data class RouteKnowledgeEntry(
        val knowledgeId: String,
        val pathId: String,
        val name: String,
        val status: String
    )

    private data class RouteDecision(
        val candidate: RouteCandidate,
        val reason: String
    )

    private data class ReviveCandidate(
        val date: String,
        val count: Int
    )

    private enum class RouteWalkOutcome {
        MOVED,
        COMPLETED,
        NO_STEPS,
        STOP
    }

    /** @brief 临时步数缓存（-1 表示未初始化） */
    private var tmpStepCount: Int = -1
    private var cachedOriginDailyStep: Int = -1
    private var cachedTargetDailyStep: Int = -1
    private var syncStepHookLogged: Boolean = false
    private val syncStepInProgress = AtomicBoolean(false)

    // 配置字段
    internal lateinit var walk: BooleanModelField
    private lateinit var walkPathTheme: ChoiceModelField
    private var walkPathThemeId: String? = null
    private lateinit var walkCustomPath: BooleanModelField
    private lateinit var walkCustomPathId: StringModelField
    private lateinit var walkThemeIds: StringModelField
    private lateinit var walkPathIds: StringModelField
    private lateinit var walkThemeLoop: BooleanModelField
    private lateinit var walkRouteLoop: BooleanModelField
    private lateinit var walkReviveSteps: BooleanModelField
    private lateinit var walkReviveTask: BooleanModelField
    private lateinit var receiveCoinAssetField: BooleanModelField
    internal lateinit var threeHoursDonate: BooleanModelField
    internal lateinit var threeHoursDonateTier: ChoiceModelField
    internal lateinit var threeHoursDonateCount: IntegerModelField
    internal lateinit var threeHoursVote: BooleanModelField
    internal lateinit var threeHoursVoteStrategy: ChoiceModelField
    internal lateinit var threeHoursWish: BooleanModelField
    internal lateinit var threeHoursSteps: BooleanModelField
    internal lateinit var minExchangeCount: IntegerModelField
    internal lateinit var earliestSyncStepTime: HourOfDayModelField
    private lateinit var latestExchangeTime: HourOfDayModelField
    private lateinit var syncStepCount: IntegerModelField
    internal lateinit var tiyubiz: BooleanModelField
    internal lateinit var battleForFriends: BooleanModelField
    private lateinit var battleAutoUnlockRoom: BooleanModelField
    private lateinit var battleForFriendType: ChoiceModelField
    private lateinit var originBossIdList: FriendSelectionModelField
    private lateinit var sportsTasksField: BooleanModelField
    private lateinit var sportsEnergyBubble: BooleanModelField
    internal lateinit var sportsEnergyExchange: BooleanModelField
    private lateinit var sportsEnergyExchangeList: SelectModelField

    // 训练好友相关配置
    internal lateinit var trainFriend: BooleanModelField
    private lateinit var zeroCoinLimit: IntegerModelField

    private val handledClubBubbleRecordIds = mutableSetOf<String>()

    // 健康岛任务
    internal lateinit var neverlandTask: BooleanModelField
    internal lateinit var neverlandGrid: BooleanModelField
    private lateinit var neverlandAutoReward: BooleanModelField
    private lateinit var neverlandPreferMedal: BooleanModelField
    private lateinit var neverlandGridStepCount: IntegerModelField


    /**
     * @brief 任务名称
     */
    override fun getName(): String = "运动"

    /**
     * @brief 所属任务分组
     */
    override fun getGroup(): ModelGroup = ModelGroup.SPORTS

    /**
     * @brief 图标文件名
     */
    override fun getIcon(): String = "AntSports.png"

    /**
     * @brief 定义本任务所需的所有配置字段
     */
    override fun getFields(): ModelFields {
        val modelFields = ModelFields()

        // 行走路线
        modelFields.addField(BooleanModelField("walk", "行走路线 | 开启", false).withDesc(
            "使用可用步数沿路线行走并领奖。选哪条路线、是否重复走，由下方设置决定。"
        ).also { walk = it })
        modelFields.addField(
            ChoiceModelField(
                "walkPathTheme",
                "行走路线 | 主题",
                WalkPathTheme.DA_MEI_ZHONG_GUO,
                WalkPathTheme.nickNames
            ).withDesc("普通主题在已走过的路线中选择；自动主题优先加入完成次数少的路线。指定路线时优先用指定路线。").also { walkPathTheme = it }
        )
        modelFields.addField(
            BooleanModelField("walkCustomPath", "行走路线 | 开启自定义路线", false).withDesc(
                "允许使用下方的单条路线代码。若还填写了自定义路线 ID 列表，以列表为准。"
            ).also { walkCustomPath = it }
        )
        modelFields.addField(
            StringModelField(
                "walkCustomPathId",
                "行走路线 | 自定义路线代码",
                "p0002023122214520001"
            ).withDesc("填写想走的路线代码。需开启行走路线和自定义路线，并留空自定义路线 ID 列表。").also { walkCustomPathId = it }
        )
        modelFields.addField(
            StringModelField(
                "walkThemeIds",
                "行走路线 | 自定义主题ID列表",
                ""
            ).withDesc("填写后优先使用这些主题。普通模式只选已走过的路线，自动模式只在这些主题中选。多个 ID 用逗号、空格或换行分隔。").also { walkThemeIds = it }
        )
        modelFields.addField(
            StringModelField(
                "walkPathIds",
                "行走路线 | 自定义路线ID列表",
                ""
            ).withDesc("只选择或加入这些路线，优先于单条路线代码。多个 ID 用逗号、空格或换行分隔，留空则按其他路线设置选择。").also { walkPathIds = it }
        )
        modelFields.addField(
            BooleanModelField("walkThemeLoop", "行走路线 | 主题循环", false).withDesc(
                "在当前主题内循环走已走过的路线。若同时开启路线循环，优先重复当前路线。"
            ).also { walkThemeLoop = it }
        )
        modelFields.addField(
            BooleanModelField("walkRouteLoop", "行走路线 | 路线循环", false).withDesc(
                "走完后重复当前路线；没有当前路线时尝试使用已配置的路线。优先于主题循环。"
            ).also { walkRouteLoop = it }
        )
        modelFields.addField(
            BooleanModelField("walkReviveSteps", "行走路线 | 复活步数", false).withDesc(
                "当天没有可用步数时，使用复活机会找回以往步数继续行走。当天机会用完后停止。"
            ).also { walkReviveSteps = it }
        )
        modelFields.addField(
            BooleanModelField("walkReviveTask", "行走路线 | 复活任务", false).withDesc(
                "开启“复活步数”后，尝试通过做任务补充复活机会。"
            ).also { walkReviveTask = it }
        )

        // 运动任务 & 能量球
        modelFields.addField(
            BooleanModelField("sportsTasks", "运动任务 | 开启", false).withDesc(
                "在运动任务页签到，完成可做的日常任务并领取奖励。"
            ).also { sportsTasksField = it }
        )
        modelFields.addField(
            BooleanModelField(
                "sportsEnergyBubble",
                "运动球 | 开启",
                false
            ).withDesc("参加运动首页推荐的运动球任务。若出现滑块验证，请在应用中手动完成。").also { sportsEnergyBubble = it }
        )
        modelFields.addField(
            BooleanModelField(
                "sportsEnergyExchange",
                "运动 | 能量兑换",
                false
            ).withDesc("用运动能量兑换已选的虚拟权益，需要实付或下单的商品仍由你手动处理。").also { sportsEnergyExchange = it }
        )
        modelFields.addField(
            SelectModelField(
                "sportsEnergyExchangeList",
                "运动 | 能量兑换列表",
                LinkedHashSet<String?>()
            ) {
                refreshSportsEnergyExchangeOptionsForSettings()
            }.withDesc("只勾选愿意用运动能量兑换的权益。需开启“能量兑换”，留空不兑换。").also { sportsEnergyExchangeList = it }
        )

        // 首页金币 & 捐步
        modelFields.addField(
            BooleanModelField("receiveCoinAsset", "能量气球 | 收取", false).withDesc(
                "收取运动首页可领的能量气球和运动币。"
            ).also { receiveCoinAssetField = it }
        )
        modelFields.addField(BooleanModelField("threeHoursDonate", "人人3小时 | 健康能量捐赠", false).withDesc("将健康能量捐给符合条件的公益项目。每次扣多少取决于项目和所选档位。")
            .also { threeHoursDonate = it })
        modelFields.addField(ChoiceModelField("threeHoursDonateTier", "人人3小时 | 捐赠档位", 0,
            arrayOf("第一档", "第二档", "第三档")).withDesc("选择每次捐赠的档位。同一档在不同项目中可能消耗不同数量的健康能量。")
            .also { threeHoursDonateTier = it })
        modelFields.addField(IntegerModelField("threeHoursDonateCount", "人人3小时 | 每日捐赠次数", 1, -1, 10_000_000)
            .withDesc("填正数限制每天捐几次，填 0 不捐。填 -1 会持续捐赠，直到成功捐赠不再获得公益时奖励或无法继续。")
            .also { threeHoursDonateCount = it })
        modelFields.addField(BooleanModelField("threeHoursVote", "人人3小时 | 今日热议投票", false).withDesc("以你的账号为当天的热议话题投票。想自己选择立场时请关闭。")
            .also { threeHoursVote = it })
        modelFields.addField(ChoiceModelField("threeHoursVoteStrategy", "人人3小时 | 投票策略", 0,
            arrayOf("随机", "选择人数最多", "第一项", "第二项")).withDesc("可固定投第一项或第二项，也可随机投票。选“人数最多”时，票数相同或无法比较就随机选。").also { threeHoursVoteStrategy = it })
        modelFields.addField(BooleanModelField("threeHoursWish", "人人3小时 | 天天正能量心愿助力", false).withDesc("为“天天正能量”中的心愿点赞助力，已确认助力的心愿不再重复提交。")
            .also { threeHoursWish = it })
        modelFields.addField(BooleanModelField("threeHoursSteps", "人人3小时 | 捐步", false).withDesc("将今天尚可捐出的步数捐给“人人3小时”。这项捐步与下方的旧版捐步分开设置。")
            .also { threeHoursSteps = it })

        // 健康岛任务
        modelFields.addField(
            BooleanModelField("neverlandTask", "健康岛 | 任务", false).withDesc(
                "在健康岛签到，完成任务大厅和浏览任务，并收取泡泡。走路建造需单独开启。"
            ).also { neverlandTask = it }
        )
        modelFields.addField(
            BooleanModelField("neverlandGrid", "健康岛 | 自动走路建造", false).withDesc(
                "用健康岛能量走路建造，按当前可用的最大倍数消耗能量。可在下方限制每日建造次数。"
            ).also { neverlandGrid = it }
        )
        modelFields.addField(
            BooleanModelField("neverlandAutoReward", "健康岛 | 自动领奖", false).withDesc(
                "岛屿建造完成后替你选择奖励。若首选明确无法领取，可能改领其他奖励。想自己挑选时请关闭。"
            ).also { neverlandAutoReward = it }
        )
        modelFields.addField(
            BooleanModelField("neverlandPreferMedal", "健康岛 | 优先奖牌", false).withDesc(
                "自动领奖时优先选择名称中有“奖牌”的奖励。关闭或没有奖牌时按页面顺序选择。"
            ).also { neverlandPreferMedal = it }
        )
        modelFields.addField(
            IntegerModelField("neverlandGridStepCount", "健康岛 | 今日建造安全上限", 20).withDesc(
                "限制健康岛每天建造的次数，不是能量总量。填 0 不限次数，能量不足或活动不允许时才停止。"
            )
                .also { neverlandGridStepCount = it }
        )

        // 抢好友相关
        modelFields.addField(
            BooleanModelField("battleForFriends", "抢好友 | 开启", false).withDesc(
                "参加抢好友大战，收取收益并按下方名单规则抢购好友。"
            ).also { battleForFriends = it }
        )
        modelFields.addField(
            BooleanModelField("battleAutoUnlockRoom", "抢好友 | 自动解锁场地", false).withDesc(
                "抢购好友前，能量足够时会先花能量解锁新的训练室。"
            ).also { battleAutoUnlockRoom = it }
        )
        modelFields.addField(
            ChoiceModelField(
                "battleForFriendType",
                "抢好友 | 动作",
                BattleForFriendType.ROB,
                BattleForFriendType.nickNames
            ).withDesc("“选中抢”只抢购名单内的好友；“选中不抢”会抢购名单以外的好友。").also { battleForFriendType = it }
        )
        modelFields.addField(
            FriendSelectionModelField(
                "originBossIdList",
                "抢好友 | 好友列表"
            ).withDesc("按上方动作选择要抢购或跳过的好友。使用排除名单时，留空将不排除任何好友。").also { originBossIdList = it }
        )

        // 训练好友相关
        modelFields.addField(
            BooleanModelField("trainFriend", "抢好友 | 训练好友", false).withDesc(
                "开启抢好友后，自动安排空闲好友参加训练。"
            ).also { trainFriend = it }
        )
        modelFields.addField(
            IntegerModelField("zeroCoinLimit", "抢好友 | 训练0金币止损次数", 5, 0, 100).withDesc(
                "连续这么多次训练收取到 0 金币后，当天停止训练。填 0 取消这项限制。"
            )
                .also { zeroCoinLimit = it }
        )

        // 文体中心 & 捐步 & 步数同步
        modelFields.addField(BooleanModelField("tiyubiz", "文体中心 | 开启", false).withDesc(
            "在文体中心签到、做任务、领奖，并参加走路挑战赛线上赛。"
        ).also { tiyubiz = it })
        modelFields.addField(
            IntegerModelField("minExchangeCount", "旧版捐步 | 最小步数", 0, 0, 100000).withDesc(
                "累计到多少步才参加旧版捐步兑换。填 0 关闭；步数不足时是否仍捐，由最晚时间决定。"
            ).also { minExchangeCount = it }
        )
        modelFields.addField(
            HourOfDayModelField("earliestSyncStepTime", "同步步数 | 最早同步时间", "-1", allowDisable = true).withDesc(
                "仅当自定义步数大于 0 时生效。填 -1 取消开始时间限制，不会关闭步数同步。"
            )
                .also { earliestSyncStepTime = it }
        )
        modelFields.addField(
            HourOfDayModelField("latestExchangeTime", "旧版捐步 | 最晚时间", "-1", allowDisable = true, allowDayEnd = true).withDesc(
                "到此时间时，即使未达到最小步数也会尝试旧版捐步。可选 24:00；填 -1 则只在步数达标时捐。"
            )
                .also { latestExchangeTime = it }
        )
        modelFields.addField(
            IntegerModelField("syncStepCount", "同步步数 | 自定义步数", 0, 0, 100000).withDesc(
                "在实际步数上额外增加的步数，还会随机多加 0～1999 步。会改变同步到账号的步数，填 0 关闭。"
            ).also { syncStepCount = it }
        )

        return modelFields
    }

    /**
     * @brief Xposed 启动时 hook 步数读取逻辑，实现自定义步数同步
     */
    override fun boot(classLoader: ClassLoader?) {
        if (classLoader == null) {
            Log.error(TAG, "ClassLoader is null, skip hook readDailyStep")
            return
        }
        try {
            val pedometerAgentClass = Class.forName(
                "com.alibaba.health.pedometer.core.datasource.PedometerAgent",
                false,
                classLoader
            )
            val readDailyStepMethod = pedometerAgentClass.getDeclaredMethod("readDailyStep").apply {
                isAccessible = true
            }
            ApplicationHook.requireXposedInterface().hook(readDailyStepMethod).intercept { chain ->
                val originStep = chain.proceed() as Int
                rememberCurrentDailyStep(originStep)
                val targetStep = resolveTargetDailyStep(originStep)
                if (shouldOverrideDailyStep(originStep, targetStep) && canOverrideDailyStepByHook()) {
                    if (!syncStepHookLogged) {
                        syncStepHookLogged = true
                        Log.sports(
                            "同步步数🏃🏻‍♂️[Hook][原始${originStep}步 + 自定义${targetStep - originStep}步 = ${targetStep}步]"
                        )
                    }
                    targetStep
                } else {
                    originStep
                }
            }
            Log.sports("hook readDailyStep successfully")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "hook readDailyStep err:", t)
        }
    }

    override suspend fun runSuspend() {
        taskWorkflowQueue.submit { super.runSuspend() }
    }

    /**
     * @brief 任务主入口
     */
    override fun runJava() {
        Log.sports("执行开始-${getName()}")

        try {
            if (isEnergyOnlyModeNow()) {
                Log.sports("⏸ 当前为只收能量时间【${BaseModel.energyTime.value}】，跳过运动任务")
                return
            }

            val loader = ApplicationHook.classLoader
            if (loader == null) {
                Log.error(TAG, "ClassLoader is null, 跳过运动任务")
                return
            }

            if (ApplicationHookConstants.isOffline()) return
            registerPersistentSyncStepTask()
            runStepSyncWorkflow()
            if (ApplicationHookConstants.isOffline()) return

            // 运动任务面板必须以当前服务端快照为准；签到和问答各自维护确定的日状态。
            if (sportsTasksField.value == true) {
                sportsTasks()
            }
            if (ApplicationHookConstants.isOffline()) return

            // 运动球任务
            if (sportsEnergyBubble.value == true) {
                sportsEnergyBubbleTask()
            }
            if (ApplicationHookConstants.isOffline()) return

            runNeverlandWorkflow()
            if (ApplicationHookConstants.isOffline()) return

            runRouteWorkflow()
            if (ApplicationHookConstants.isOffline()) return

            ThreeHours.run(this)
            if (ApplicationHookConstants.isOffline()) return

            // 文体中心
            runSportsCenterWorkflow()
            if (ApplicationHookConstants.isOffline()) return

            // 抢好友大战
            runBattleForFriendsWorkflow()
            if (ApplicationHookConstants.isOffline()) return

            // 首页金币
            if (receiveCoinAssetField.value == true) {
                receiveCoinAsset()
            }

        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (t: Throwable) {
            Log.sports("runJava error:")
            Log.printStackTrace(TAG, t)
        } finally {
            Log.sports("执行结束-${getName()}")
        }
    }

    private fun refreshSportsEnergyExchangeCandidatesFromRpc(
        forceRefresh: Boolean = false
    ): List<SportsEnergyExchangeCandidate> {
        fun parse(payload: JSONObject): List<SportsEnergyExchangeCandidate> {
            val candidates = LinkedHashMap<String, SportsEnergyExchangeCandidate>()
            val items = payload.getJSONArray("items")
            val cityCode = payload.getString("cityCode")
            for (i in 0 until items.length()) {
                val candidate = buildSportsEnergyExchangeCandidate(items.getJSONObject(i), cityCode) ?: continue
                candidates.putIfAbsent(candidate.item.id, candidate)
            }
            return candidates.values.toList()
        }
        val snapshot = ExchangeOptionsCache.getOrFetch(
            UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_SPORTS_ENERGY, forceRefresh,
            context = { JSONObject().put("cityCode", LocationHelper.requireCityCode()) }
        ) { session ->
            val cityCode = session.header.getJSONObject("context").getString("cityCode")
            val categoryTypes = linkedSetOf("")
            val categoryResp = session.read("categories", JSONObject(), "分类列表") {
                JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryItemCategoryList())
            }
            if (RpcDailyCircuit.isStopResponse(categoryResp) || RpcOfflineRisk.isHardBlocked(categoryResp) ||
                !ResChecker.checkRes(TAG, "运动能量兑换分类查询失败:", categoryResp)
            ) {
                throw IOException("运动能量兑换分类查询未完成: ${RpcOfflineRisk.extractCode(categoryResp)} ${RpcOfflineRisk.extractMessage(categoryResp)}")
            }
            val categoryList = extractSportsItemMallData(categoryResp).getJSONArray("itemCategoryVOList")
            for (i in 0 until categoryList.length()) {
                val code = categoryList.getJSONObject(i).optString("categoryCode")
                if (code.isNotBlank()) categoryTypes.add(code)
            }
            session.commit(JSONObject().put("categoryIndex", 0).put("pageNum", 1), nextLabel = "全部商品第 1 页")
            val items = JSONArray()
            for ((categoryIndex, categoryType) in categoryTypes.withIndex()) {
                val seenItemIds = linkedSetOf<String>()
                var pageNum = 1
                var adSession = ""
                while (true) {
                    val response = session.read("items", JSONObject().put("categoryType", categoryType)
                        .put("pageNum", pageNum).put("pageSize", 15).put("adSession", adSession),
                        "${categoryType.ifBlank { "全部商品" }}第 $pageNum 页") {
                        JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryItemList(
                            categoryType = categoryType, pageNum = pageNum, pageSize = 15, cityCode = cityCode, adSession = adSession
                        ))
                    }
                    if (RpcDailyCircuit.isStopResponse(response) || RpcOfflineRisk.isHardBlocked(response) ||
                        !ResChecker.checkRes(TAG, "运动能量兑换列表查询失败:", response)
                    ) {
                        throw IOException("运动能量兑换列表查询未完成: ${RpcOfflineRisk.extractCode(response)} ${RpcOfflineRisk.extractMessage(response)}")
                    }
                    val data = extractSportsItemMallData(response)
                    val hasMore = data.opt("hasMore") as? Boolean
                        ?: error("运动能量兑换分页标识无效: categoryType=$categoryType pageNum=$pageNum")
                    val itemList = if (!data.has("itemVOList") || data.isNull("itemVOList")) {
                        JSONArray()
                    } else {
                        data.getJSONArray("itemVOList")
                    }
                    val seenCount = seenItemIds.size
                    for (i in 0 until itemList.length()) {
                        val item = itemList.getJSONObject(i)
                        items.put(item)
                        val itemId = listOf(item.optString("benefitId").trim(), item.optString("itemId").trim())
                            .filter { it.isNotBlank() }.joinToString("|")
                        if (itemId.isNotBlank()) seenItemIds.add(itemId)
                    }
                    if (!hasMore) {
                        session.commit(JSONObject().put("categoryIndex", categoryIndex + 1).put("pageNum", 1),
                            itemList.length(), "当前分类结束，继续后续分类或保存完整列表")
                        break
                    }
                    check(itemList.length() == 0 || seenItemIds.size > seenCount) {
                        "运动能量兑换分页未前进: categoryType=$categoryType pageNum=$pageNum count=${itemList.length()} hasMore=true"
                    }
                    adSession = data.optString("adSession", adSession)
                    session.commit(JSONObject().put("categoryIndex", categoryIndex).put("pageNum", pageNum + 1)
                        .put("adSession", adSession), itemList.length(), "${categoryType.ifBlank { "全部商品" }}第 ${pageNum + 1} 页")
                    pageNum++
                    session.pageTurnDelay()
                }
            }
            val payload = JSONObject().put("items", items).put("cityCode", cityCode)
            ExchangeOptionsSnapshot(parse(payload).map { it.item.toOptionRow() }, payload)
        }
        val candidates = parse(snapshot.payload)
        val exchangeMap = IdMapManager.getInstance(SportsEnergyExchangeMap::class.java)
        candidates.forEach { exchangeMap.add(it.item.id, it.item.displayName()) }
        exchangeMap.save(UserMap.currentUid)
        return candidates
    }

    private fun refreshSportsEnergyExchangeOptionsFromRpc(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        refreshSportsEnergyExchangeCandidatesFromRpc(forceRefresh).map { it.item.toOptionRow() }

    private fun refreshSportsEnergyExchangeOptionsForSettings(): List<MapperEntity> {
        val freshRows = ExchangeOptionsCache.loadTodaySnapshot(
            UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_SPORTS_ENERGY
        )?.rows
        if (freshRows != null) {
            Log.sports("运动能量兑换🎁设置页使用新鲜缓存#${freshRows.size}")
            return freshRows
        }
        if (!HookReadyChecker.isCurrentProcessReadyForRpc(UserMap.currentUid)) {
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_SPORTS_ENERGY
            )
            if (!HookReadyChecker.isTargetAppReadyForRpc(UserMap.currentUid)) {
                Log.sports("运动能量兑换🎁目标应用未就绪，设置页先展示上次缓存列表；请打开目标应用后再刷新#${cachedRows.size}")
                return cachedRows
            }
            val refreshResult = ExchangeOptionsRefreshBridge.requestRefreshOptions(
                ExchangeOptionsRefreshBridge.TARGET_SPORTS_ENERGY,
                UserMap.currentUid
            )
            if (refreshResult.success) {
                Log.sports("运动能量兑换🎁设置页使用目标应用刷新列表#${refreshResult.options.size}")
                return refreshResult.options
            }
            Log.error(TAG, "运动能量兑换远程刷新失败: ${refreshResult.message}")
            if (cachedRows.isNotEmpty()) {
                Log.sports("运动能量兑换🎁远程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${refreshResult.message}")
                return cachedRows
            }
            Log.sports("运动能量兑换🎁远程刷新失败，且无可用缓存快照#${refreshResult.message}")
            return emptyList()
        }
        val rowsResult = runCatching {
            refreshSportsEnergyExchangeOptionsFromRpc()
        }.onFailure {
            when (it) {
                is CancellationException -> throw it
                is InterruptedException -> throw it
                is IOException -> {
                    if (!ApplicationHookConstants.isOffline() &&
                        !RpcDailyCircuit.isBlockedToday(UserMap.currentUid, "com.alipay.neverland.biz.rpc.queryItemList")
                    ) Log.error(TAG, "运动能量兑换设置页查询失败: ${it.message}")
                }
                else -> Log.printStackTrace(TAG, "refreshSportsEnergyExchangeOptionsForSettings.currentRpc err:", it)
            }
        }
        val rows = rowsResult.getOrElse { throwable ->
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_SPORTS_ENERGY
            )
            if (cachedRows.isNotEmpty()) {
                Log.sports("运动能量兑换🎁当前进程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${throwable.message}")
                cachedRows
            } else {
                Log.sports("运动能量兑换🎁当前进程刷新失败，且无可用缓存快照#${throwable.message}")
                emptyList()
            }
        }
        if (rowsResult.isSuccess) Log.sports("运动能量兑换🎁设置页刷新结构化列表#${rows.size}")
        return rows
    }

    private fun sportsEnergyExchange() {
        try {
            val selectedIds: Set<String> = sportsEnergyExchangeList.value
                ?.filterNotNull()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet()
            if (selectedIds.isEmpty()) {
                Log.sports("运动能量兑换🎁未勾选目标，跳过列表拉取")
                return
            }
            if (RpcDailyCircuit.isBlockedToday(UserMap.currentUid, "com.alipay.neverland.biz.rpc.queryItemList")) {
                Log.sports("运动能量兑换🎁命中 RPC 今日停止标识，跳过自动查询与兑换")
                return
            }
            val candidates = refreshSportsEnergyExchangeCandidatesFromRpc()
            if (candidates.isEmpty()) {
                return
            }
            val remainingSelectedIds: MutableSet<String>? = if (selectedIds.isNotEmpty()) selectedIds.toMutableSet() else null
            for (candidate in candidates) {
                if (!selectedIds.contains(candidate.item.id)) {
                    continue
                }
                remainingSelectedIds?.remove(candidate.item.id)
                if (candidate.item.safety == ExchangeSafety.UNAVAILABLE) {
                    Log.sports("运动能量兑换🎁跳过[${candidate.item.displayName()}]#${candidate.item.safetyReason}")
                } else {
                    if (candidate.item.safety == ExchangeSafety.LOG_ONLY) {
                        Log.sports("运动能量兑换🎁已勾选[${candidate.item.displayName()}]#仅提醒，不自动兑换")
                    } else {
                        exchangeSportsEnergyCandidate(candidate)
                    }
                }
            }
            remainingSelectedIds
                ?.forEach { Log.sports("运动能量兑换🎁已勾选[$it]#本次列表未返回，保留配置不删除") }
            Log.sports("运动能量兑换🎁列表刷新完成#${candidates.size}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: IOException) {
            if (!ApplicationHookConstants.isOffline() &&
                !RpcDailyCircuit.isBlockedToday(UserMap.currentUid, "com.alipay.neverland.biz.rpc.queryItemList")
            ) Log.error(TAG, "运动能量兑换本轮查询失败: ${e.message}")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "sportsEnergyExchange err:", t)
        }
    }

    internal fun refreshSportsEnergyExchangeOptionsForRemote(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        refreshSportsEnergyExchangeOptionsFromRpc(forceRefresh)

    internal fun replenishExchangeByNeed(
        need: ExchangeEffectNeed,
        reason: String,
        maxCount: Int
    ): ExchangeReplenishResult {
        if (sportsEnergyExchange.value != true) {
            return ExchangeReplenishResult.NOT_SELECTED
        }
        val selectedIds = sportsEnergyExchangeList.value
            ?.filterNotNull()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        if (selectedIds.isEmpty()) {
            return ExchangeReplenishResult.NOT_SELECTED
        }
        if (RpcDailyCircuit.isBlockedToday(UserMap.currentUid, "com.alipay.neverland.biz.rpc.queryItemList")) {
            Log.sports("运动能量缺货补兑🎁命中 RPC 今日停止标识，跳过自动查询与兑换")
            return ExchangeReplenishResult.BUSINESS_LIMIT
        }
        return runCatching {
            val candidates = refreshSportsEnergyExchangeCandidatesFromRpc()
            var matchedSelected = false
            var attempted = false
            var exchangedCount = 0
            for (candidate in candidates.sortedBy { ExchangeEffectCatalog.priorityFor(it.item, need) }) {
                if (exchangedCount >= maxCount.coerceAtLeast(1)) {
                    break
                }
                if (!selectedIds.contains(candidate.item.id) ||
                    candidate.item.effectTags.none { it.need == need }
                ) {
                    continue
                }
                matchedSelected = true
                if (candidate.item.safety != ExchangeSafety.AUTO) {
                    continue
                }
                attempted = true
                if (exchangeSportsEnergyCandidate(candidate)) {
                    exchangedCount += 1
                    Log.sports("运动能量缺货补兑🎁[${candidate.item.name}]#${reason.ifBlank { need.name }}")
                }
            }
            when {
                exchangedCount > 0 -> ExchangeReplenishResult.EXCHANGED
                matchedSelected && attempted -> ExchangeReplenishResult.BUSINESS_LIMIT
                matchedSelected -> ExchangeReplenishResult.NOT_AVAILABLE
                else -> ExchangeReplenishResult.NOT_SELECTED
            }
        }.getOrElse {
            when (it) {
                is CancellationException -> throw it
                is InterruptedException -> throw it
                is IOException -> {
                    if (!ApplicationHookConstants.isOffline() &&
                        !RpcDailyCircuit.isBlockedToday(UserMap.currentUid, "com.alipay.neverland.biz.rpc.queryItemList")
                    ) Log.error(TAG, "运动能量缺货补兑查询失败: ${it.message}")
                    if (RpcDailyCircuit.isBlockedToday(UserMap.currentUid, "com.alipay.neverland.biz.rpc.queryItemList")) {
                        ExchangeReplenishResult.BUSINESS_LIMIT
                    } else {
                        ExchangeReplenishResult.RETRY_LATER
                    }
                }
                else -> {
                    Log.printStackTrace(TAG, "replenishSportsExchangeByNeed err:", it)
                    ExchangeReplenishResult.RETRY_LATER
                }
            }
        }
    }

    private fun exchangeSportsEnergyCandidate(candidate: SportsEnergyExchangeCandidate): Boolean {
        runCatching {
            AntSportsRpcCall.NeverlandRpcCall.deliverSportsItemMallPage("@alipay/health-island/goodsDetail")
        }.onFailure {
            Log.printStackTrace(TAG, "exchangeSportsEnergyCandidate.deliverGoodsDetail err:", it)
        }
        val detailResp = JSONObject(
            AntSportsRpcCall.NeverlandRpcCall.queryItemDetail(
                benefitId = candidate.benefitId,
                itemId = candidate.itemId,
                materialType = candidate.materialType,
                cityCode = candidate.cityCode
            )
        )
        if (!ExchangeSafetyRules.isSuccessResponse(detailResp) &&
            !ResChecker.checkRes(TAG, "运动能量兑换详情查询失败:", detailResp)
        ) {
            Log.sports("运动能量兑换🎁兑换前详情校验失败[${candidate.item.name}]")
            return false
        }
        val detail = extractSportsItemMallData(detailResp).optJSONObject("itemDetailVO")
        val verifiedCandidate = detail?.let { buildSportsEnergyExchangeCandidate(it, candidate.cityCode) } ?: candidate
        if (verifiedCandidate.item.safety != ExchangeSafety.AUTO) {
            Log.sports("运动能量兑换🎁跳过[${verifiedCandidate.item.displayName()}]#${verifiedCandidate.item.safetyReason}")
            return false
        }
        val orderResp = JSONObject(
            AntSportsRpcCall.NeverlandRpcCall.createOrder(
                benefitId = verifiedCandidate.benefitId,
                itemId = verifiedCandidate.itemId,
                cityCode = verifiedCandidate.cityCode
            )
        )
        if (ExchangeSafetyRules.isSuccessResponse(orderResp) ||
            ResChecker.checkRes(TAG, "运动能量兑换下单失败:", orderResp)
        ) {
            val purchaseType = extractSportsItemMallData(orderResp).optString("purchaseType").ifBlank { "purePoint" }
            Log.sports("运动能量兑换🎁兑换[${verifiedCandidate.item.name}]#$purchaseType")
            runCatching {
                AntSportsRpcCall.NeverlandRpcCall.collectExchangeData(cityCode = verifiedCandidate.cityCode)
            }.onFailure {
                Log.printStackTrace(TAG, "exchangeSportsEnergyCandidate.collectData err:", it)
            }
            runCatching {
                AntSportsRpcCall.NeverlandRpcCall.queryItemDetail(
                    benefitId = verifiedCandidate.benefitId,
                    itemId = verifiedCandidate.itemId,
                    materialType = verifiedCandidate.materialType,
                    cityCode = verifiedCandidate.cityCode
                )
            }.onFailure {
                Log.printStackTrace(TAG, "exchangeSportsEnergyCandidate.postDetail err:", it)
            }
            return true
        } else {
            Log.sports("运动能量兑换🎁兑换失败[${verifiedCandidate.item.name}]#$orderResp")
        }
        return false
    }

    private fun buildSportsEnergyExchangeCandidate(raw: JSONObject, cityCode: String): SportsEnergyExchangeCandidate? {
        val benefitId = raw.optString("benefitId").trim()
        val itemId = raw.optString("itemId").trim()
        if (benefitId.isEmpty() && itemId.isEmpty()) {
            return null
        }
        val stableId = listOf(benefitId, itemId).filter { it.isNotBlank() }.joinToString("|")
        val name = raw.optString("itemName", raw.optString("benefitName", stableId))
        val status = raw.optString("status")
        val remainCount = raw.optInt("remainCount", -1)
        val tagText = collectSportsEnergyExchangeTags(raw.optJSONArray("tagValues"))
        val salePoint = raw.optString("salePoint")
        val displayPrice = raw.optString("displayPrice")
        val displaySalePrice = raw.optString("displaySalePrice")
        val materialType = raw.optString("materialType")
        val itemSpecialType = raw.optString("itemSpecialType")
        val unavailable = status.isNotBlank() && !status.equals("ITEM_SALE", true) ||
            remainCount == 0
        val hasCashPrice = hasPositiveSportsCash(displaySalePrice, raw.optString("salePrice")) ||
            displayPrice.contains("元")
        val manualMaterial = materialType.isBlank() || !materialType.equals("benefitItem", true)
        val manualSpecialType = itemSpecialType.equals("goods", true) ||
            itemSpecialType.equals("physical", true) ||
            itemSpecialType.equals("platformPhysicalItem", true)
        val orderLike = containsSportsOrderKeyword(
            name,
            materialType,
            itemSpecialType,
            raw.optString("displayDesc"),
            raw.optString("lMItemVO"),
            raw.optString("externJumpUrl")
        )
        val safety = when {
            unavailable -> ExchangeSafety.UNAVAILABLE
            hasCashPrice || manualMaterial || manualSpecialType || orderLike -> ExchangeSafety.LOG_ONLY
            else -> ExchangeSafety.AUTO
        }
        val safetyReason = when {
            unavailable -> when {
                remainCount == 0 -> "库存不足"
                status.isNotBlank() -> status
                else -> "服务端状态不可兑换"
            }
            hasCashPrice -> "涉及实付金额"
            manualMaterial || manualSpecialType || orderLike -> "商品/下单链路需手动处理"
            else -> ""
        }
        val effectTags = ExchangeEffectCatalog.tagsFor(ExchangeEffectCatalog.SOURCE_SPORTS_ENERGY, name)
        return SportsEnergyExchangeCandidate(
            ExchangeItem(
                id = stableId,
                name = name,
                cost = ExchangeCost(
                    pointText = displayPrice.ifBlank { salePoint.takeIf { it.isNotBlank() }?.let { "${it}能量" }.orEmpty() },
                    cashText = displaySalePrice.takeIf { hasPositiveSportsCash(it) }?.let { "${it}元" }.orEmpty()
                ),
                limit = ExchangeLimit(
                    stockText = remainCount.takeIf { it >= 0 }?.let { "库存$it" }.orEmpty(),
                    validText = raw.optString("strInvalidDate"),
                    statusText = listOf(status, tagText).filter { it.isNotBlank() }.joinToString("、")
                ),
                safety = safety,
                safetyReason = safetyReason,
                effectTags = effectTags,
                displayMeta = ExchangeEffectCatalog.displayMeta(
                    ExchangeEffectCatalog.SOURCE_SPORTS_ENERGY,
                    name,
                    safety,
                    safetyReason,
                    effectTags
                )
            ),
            benefitId = benefitId,
            itemId = itemId,
            materialType = materialType,
            cityCode = cityCode
        )
    }

    private fun extractSportsItemMallData(response: JSONObject): JSONObject {
        return response.optJSONObject("data")
            ?: response.optJSONObject("result")
            ?: response
    }

    private fun hasPositiveSportsCash(vararg rawValues: String?): Boolean {
        return rawValues.any { value ->
            value?.trim().orEmpty().toBigDecimalOrNull()?.signum() == 1
        }
    }

    private fun containsSportsOrderKeyword(vararg textValues: String?): Boolean {
        val text = textValues.joinToString(" ").lowercase(Locale.getDefault())
        return listOf("收货", "发货", "下单", "商品详情", "邮寄", "快递", "付邮", "邮费", "订单", "goods")
            .any { text.contains(it.lowercase(Locale.getDefault())) }
    }

    private fun collectSportsEnergyExchangeTags(tags: JSONArray?): String {
        if (tags == null || tags.length() == 0) {
            return ""
        }
        val values = mutableListOf<String>()
        for (i in 0 until tags.length()) {
            val value = tags.optJSONObject(i)?.optString("value").orEmpty()
            if (value.isNotBlank()) {
                values.add(value)
            }
        }
        return values.joinToString("、")
    }

    private fun tryBeginSyncStepTask(): Boolean {
        if (!syncStepInProgress.compareAndSet(false, true)) return false
        try {
            if (!hasChildTask(SYNC_STEP_CHILD_TASK_ID) &&
                !Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE)
            ) return true
        } catch (t: Throwable) {
            syncStepInProgress.set(false)
            throw t
        }
        syncStepInProgress.set(false)
        return false
    }

    private fun finishSyncStepTask() {
        syncStepInProgress.set(false)
    }

    private fun markSyncStepDone() {
        Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE)
    }

    private fun canOverrideDailyStepByHook(): Boolean =
        !Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE)

    internal fun isEnergyOnlyModeNow(): Boolean {
        TaskCommon.update()
        return TaskCommon.IS_ENERGY_TIME
    }

    private fun persistentSportsDedupeKey(childId: String): String {
        val owner = AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
            ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
            ?: "default"
        return "sports_child_${owner}::$childId"
    }

    internal fun registerPersistentChildTask(
        childId: String,
        group: String,
        triggerAtMs: Long,
        extraPayload: JSONObject = JSONObject()
    ): Boolean {
        val context = ApplicationHook.appContext ?: return false
        // 同步确认在提交后立即登记，到期窗口由持久调度按原触发时间与容差处理。
        if (group != SYNC_STEP_CONFIRM_CHILD_TASK_ID && triggerAtMs <= System.currentTimeMillis()) return false
        return try {
            val ownerUserId = AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
                ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
            val payload = JSONObject(extraPayload.toString())
                .put("child_kind", PERSISTENT_CHILD_KIND)
                .put("child_id", childId)
                .put("group", group)
            ownerUserId?.let { payload.put("owner_user_id", it) }
            payload.put("session_epoch", AccountSessionCoordinator.currentSessionEpoch())

            val schedule = UnifiedScheduler.schedulePersistentTrigger(
                context = context,
                name = "运动子任务:$group",
                kind = PersistentScheduleKind.MODULE_CHILD,
                triggerAtMs = triggerAtMs,
                dedupeKey = persistentSportsDedupeKey(childId),
                payloadJson = payload.toString(),
                toleranceMs = PersistentScheduleDefaults.DEFAULT_TOLERANCE_MS,
                ownerUserId = ownerUserId,
                sessionEpoch = AccountSessionCoordinator.currentSessionEpoch()
            )
            if (PersistentLaunchPolicy.isFrontLaunchDisabled(schedule.lastError)) {
                Log.sports("运动持久子任务[$group][$childId]已因禁止系统调度前台拉起目标应用降级为仅进程存活时等待，需手动打开目标应用后恢复")
            }
            schedule.state == PersistentScheduleState.SCHEDULED
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "注册运动持久子任务失败[$group][$childId]", t)
            false
        }
    }

    internal fun cancelPersistentChildTask(childId: String) {
        UnifiedScheduler.cancelPersistentByDedupeKey(ApplicationHook.appContext, persistentSportsDedupeKey(childId))
    }

    internal fun triggerPersistentChildTask(
        childId: String,
        group: String,
        payloadJson: String,
        source: String,
        scheduleId: String,
    ): Boolean {
        val payload = runCatching { JSONObject(payloadJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val ownerUserId = payload.optString("owner_user_id").trim()
        val payloadSessionEpoch = payload.optLong("session_epoch", 0L)
        val currentOwnerUserId = (AccountSessionCoordinator.currentUserId() ?: UserMap.currentUid).orEmpty()
        if (ownerUserId.isNotBlank() && ownerUserId != currentOwnerUserId) {
            Log.sports("运动持久子任务[$group][$childId]账号不匹配，跳过: owner=$ownerUserId current=$currentOwnerUserId")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "sports_owner_mismatch:$source",
            )
            return true
        }
        if (!isPersistentChildSessionCurrent(currentOwnerUserId, payloadSessionEpoch)) {
            Log.sports("运动持久子任务[$group][$childId]会话无效，跳过触发: owner=$currentOwnerUserId session=$payloadSessionEpoch")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "sports_invalid_session:$source",
            )
            return true
        }
        if (!isEnable()) {
            Log.sports("运动持久子任务[$group][$childId]触发时模块已关闭，跳过")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "sports_disabled:$source",
            )
            return true
        }
        if (group == "threeHours") {
            if (BaseModel.modelSleepTime.isActive(System.currentTimeMillis()) || isEnergyOnlyModeNow()) {
                val deferred = PersistentScheduleRegistry.rescheduleDeferred(ApplicationHook.appContext, scheduleId,
                    "sports_three_hours_time_window")
                Log.sports(if (deferred) "人人3小时当前处于休眠或只收能量时段，已延后投递"
                    else "人人3小时投递等待已结束，保留业务状态等待下次运动任务")
                return true
            }
            return executePersistentChild(
                scheduleId = scheduleId,
                ownerUserId = currentOwnerUserId,
                sessionEpoch = payloadSessionEpoch,
                source = "sports_three_hours:$source",
                workflowQueue = taskWorkflowQueue,
            ) {
                if (!isEnable()) return@executePersistentChild TaskExecutionOutcome.SKIPPED
                if (isEnergyOnlyModeNow()) {
                    ThreeHours.resumeLater(this, "公益流程等待只收能量时段结束")
                    return@executePersistentChild TaskExecutionOutcome.DEFERRED
                }
                runInterruptible(Dispatchers.IO) { ThreeHours.run(this@AntSports) }
            }
        }
        val worker =
            runCatching {
                GlobalThreadPools.execute {
                    PersistentScheduleRegistry.markRunning(scheduleId, source = "sports_worker_start:$source")
                    if (BaseModel.modelSleepTime.isActive(System.currentTimeMillis())) {
                        Log.sports("💤 模块休眠时间【${BaseModel.modelSleepTime.value}】停止执行运动持久子任务[$group][$childId]！")
                        PersistentScheduleRegistry.markFired(
                            ApplicationHook.appContext,
                            scheduleId,
                            source = "sports_module_sleep:$source",
                        )
                        return@execute
                    }
                    val executionLease = ApplicationHook.appContext?.let { context ->
                        WakeLockManager.acquire(
                            context = context,
                            timeoutMs = PersistentScheduleDefaults.TASK_EXECUTION_WAKELOCK_MS,
                            source = "sports_persistent_child",
                            scheduleId = scheduleId,
                        )
                    }
                    try {
                        runPersistentChildTask(childId, group, payload, source, currentOwnerUserId.orEmpty(), payloadSessionEpoch)
                        PersistentScheduleRegistry.markFired(
                            ApplicationHook.appContext,
                            scheduleId,
                            source = "sports_worker_success:$source",
                        )
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, "运动持久子任务执行失败[$group][$childId]", t)
                        PersistentScheduleRegistry.markFailed(
                            ApplicationHook.appContext,
                            scheduleId,
                            t.message ?: t.javaClass.simpleName,
                            source = "sports_worker_exception:$source",
                        )
                    } finally {
                        executionLease?.close()
                    }
                }
            }.onFailure { error ->
                Log.printStackTrace(TAG, "运动持久子任务提交失败[$group][$childId]", error)
                PersistentScheduleRegistry.markFailed(
                    ApplicationHook.appContext,
                    scheduleId,
                    "worker_submit_failed:${error.javaClass.simpleName}",
                    source = "sports_worker_submit:$source",
                )
            }.getOrNull() ?: return false
        worker.invokeOnCompletion { error ->
            PersistentScheduleRegistry.markWorkerFailedIfActive(
                ApplicationHook.appContext,
                scheduleId,
                "worker_completed_without_terminal_state:${error?.javaClass?.simpleName ?: "none"}",
                source = "sports_worker_completion:$source",
            )
        }
        return true
    }

    private fun isPersistentChildSessionCurrent(ownerUserId: String, sessionEpoch: Long): Boolean {
        return ownerUserId.isNotBlank() &&
            sessionEpoch > 0L &&
            AccountSessionCoordinator.isCurrentSession(ownerUserId, sessionEpoch)
    }

    private fun runPersistentChildTask(
        childId: String,
        group: String,
        payload: JSONObject,
        source: String,
        ownerUserId: String,
        sessionEpoch: Long
    ) {
        if (!isPersistentChildSessionCurrent(ownerUserId, sessionEpoch)) {
            Log.sports("运动持久子任务[$group][$childId]会话已切换，取消执行: owner=$ownerUserId session=$sessionEpoch")
            return
        }
        Log.sports("运动持久子任务触发[$group][$childId] source=$source")
        when (group) {
            "syncStep" -> runPersistentSyncStepTask(childId)
            SYNC_STEP_CONFIRM_CHILD_TASK_ID -> runPersistentSyncStepConfirmTask(payload)
            else -> Log.sports("未知运动持久子任务[$group][$childId]，跳过")
        }
    }

    /**
     * 步数同步任务
     */
    internal fun syncStepTask() {
        if (isEnergyOnlyModeNow()) {
            return
        }

        if (!tryBeginSyncStepTask()) {
            return
        }

        addChildTask(
            ChildModelTask(
                SYNC_STEP_CHILD_TASK_ID,
                Runnable {
                    try {
                        cancelPersistentChildTask(SYNC_STEP_CHILD_TASK_ID)
                        val customStep = tmpStepCount()
                        if (customStep <= 0) {
                            Log.sports("同步步数已关闭，跳过主动同步")
                            markSyncStepDone()
                            return@Runnable
                        }

                        val loader = ApplicationHook.classLoader
                        if (loader == null) {
                            Log.error(TAG, "ClassLoader is null, 跳过同步步数")
                            return@Runnable
                        }

                        val originStep = queryCurrentWalkStepCount()
                            ?: cachedOriginDailyStep.takeIf { it >= 0 }
                            ?: 0
                        val targetStep = resolveTargetDailyStep(originStep)
                        if (targetStep <= originStep) {
                            Log.sports("同步步数无需处理[原始=${originStep}步, 自定义=${customStep}步, 目标=${targetStep}步]"
                            )
                            markSyncStepDone()
                            return@Runnable
                        }

                        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE)) {
                            Log.sports("今日步数已由其他入口同步，跳过主动提交")
                            return@Runnable
                        }

                        if (syncStepByRpcManager(loader, targetStep)) {
                            val confirmedStep = queryCurrentWalkStepCount()
                            if (confirmedStep != null && confirmedStep >= targetStep) {
                                Log.sports("同步步数🏃🏻‍♂️[原始${originStep}步 + 自定义${targetStep - originStep}步 = ${targetStep}步]")
                                markSyncStepDone()
                            } else {
                                val confirmationRegistered = registerPersistentChildTask(
                                    childId = SYNC_STEP_CONFIRM_CHILD_TASK_ID,
                                    group = SYNC_STEP_CONFIRM_CHILD_TASK_ID,
                                    triggerAtMs = System.currentTimeMillis(),
                                    extraPayload = JSONObject().put(SYNC_STEP_CONFIRM_TARGET_STEP_KEY, targetStep),
                                )
                                val confirmationStatus = if (confirmationRegistered) "已登记一次持久确认" else "持久确认注册失败"
                                Log.sports("同步步数提交返回成功但查询未确认[当前=${confirmedStep ?: "未知"}步, 目标=${targetStep}步]，$confirmationStatus，暂不标记今日已同步"
                                )
                            }
                        } else {
                            Log.sports("主动同步未成功，保留 readDailyStep Hook 等待运动页读取[原始=${originStep}步, 目标=${targetStep}步]"
                            )
                        }
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, t)
                    } finally {
                        finishSyncStepTask()
                    }
                }
            )
        )
    }

    private fun runPersistentSyncStepTask(childId: String) {
        if (isEnergyOnlyModeNow()) {
            if (!isSyncStepEnabled() || Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE)) {
                return
            }
            val token = if (::earliestSyncStepTime.isInitialized) {
                earliestSyncStepTime.getHourToken() ?: "delayed"
            } else {
                "delayed"
            }
            registerPersistentSyncStepTask(
                System.currentTimeMillis() + PersistentScheduleDefaults.DEFAULT_TOLERANCE_MS,
                token
            )
            Log.sports("⏸ 当前为只收能量时间，延后运动持久同步步数[$childId]")
            return
        }
        syncStepTask()
    }

    private fun runPersistentSyncStepConfirmTask(payload: JSONObject) {
        val targetStep = payload.optInt(SYNC_STEP_CONFIRM_TARGET_STEP_KEY)
        require(targetStep > 0) { "同步步数持久确认任务缺少有效目标步数" }

        val confirmedStep = queryCurrentWalkStepCount()
            ?: throw IllegalStateException("同步步数持久确认查询未返回有效结果")
        if (confirmedStep < targetStep) {
            Log.sports("同步步数已提交但服务端仍未确认[当前=${confirmedStep}步, 目标=${targetStep}步]，本次仅查询回查结束")
            return
        }

        Log.sports("同步步数持久回查确认[当前=${confirmedStep}步, 目标=${targetStep}步]")
        markSyncStepDone()
    }

    /**
     * @brief 计算今日用于同步的随机步数
     *
     * @return 步数值（最大 100000）
     */
    fun tmpStepCount(): Int {
        if (tmpStepCount >= 0) {
            return tmpStepCount
        }
        tmpStepCount = (syncStepCount.value ?: 0).coerceIn(0, 100_000)
        if (tmpStepCount > 0) {
            tmpStepCount = RandomUtil.nextInt(tmpStepCount, tmpStepCount + 2000)
            if (tmpStepCount > 100_000) {
                tmpStepCount = 100_000
            }
        }
        return tmpStepCount
    }

    private fun rememberCurrentDailyStep(originStep: Int) {
        if (originStep < 0) {
            return
        }
        val safeOriginStep = originStep.coerceAtLeast(0)
        if (cachedTargetDailyStep > 0 && safeOriginStep >= cachedTargetDailyStep) {
            return
        }
        if (safeOriginStep > cachedOriginDailyStep) {
            cachedOriginDailyStep = safeOriginStep
            cachedTargetDailyStep = -1
        }
    }

    private fun resolveTargetDailyStep(originStep: Int): Int {
        val customStep = tmpStepCount()
        val safeOriginStep = originStep.coerceAtLeast(0)
        if (customStep <= 0) {
            return safeOriginStep
        }
        if (cachedTargetDailyStep > 0 && safeOriginStep >= cachedTargetDailyStep) {
            return safeOriginStep
        }
        if (cachedOriginDailyStep < 0 || safeOriginStep > cachedOriginDailyStep) {
            cachedOriginDailyStep = safeOriginStep
            cachedTargetDailyStep = -1
        }
        if (cachedTargetDailyStep < 0) {
            cachedTargetDailyStep = (cachedOriginDailyStep + customStep).coerceAtMost(100_000)
        }
        return cachedTargetDailyStep.coerceAtLeast(safeOriginStep)
    }

    internal fun isSyncStepEnabled(): Boolean {
        return (syncStepCount.value ?: 0) > 0
    }

    internal fun isEarliestSyncStepTimeAllowed(): Boolean {
        return if (::earliestSyncStepTime.isInitialized) {
            earliestSyncStepTime.isDisabled() || earliestSyncStepTime.hasReachedToday()
        } else {
            val defaultField = HourOfDayModelField("defaultEarliestSyncStepTime", "默认最早同步时间", "-1", allowDisable = true)
            defaultField.isDisabled() || defaultField.hasReachedToday()
        }
    }

    internal fun registerPersistentSyncStepTask() {
        if (!isSyncStepEnabled() ||
            Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_SYNC_STEP_DONE) ||
            !::earliestSyncStepTime.isInitialized
        ) {
            cancelPersistentChildTask(SYNC_STEP_CHILD_TASK_ID)
            return
        }
        val token = earliestSyncStepTime.getHourToken() ?: run {
            cancelPersistentChildTask(SYNC_STEP_CHILD_TASK_ID)
            return
        }
        if (token == "2400") {
            cancelPersistentChildTask(SYNC_STEP_CHILD_TASK_ID)
            return
        }
        val triggerAtMs = TimeUtil.getTodayCalendarByTimeStr(token)?.timeInMillis ?: return
        if (triggerAtMs <= System.currentTimeMillis()) {
            return
        }
        registerPersistentSyncStepTask(triggerAtMs, token)
    }

    private fun registerPersistentSyncStepTask(triggerAtMs: Long, token: String) {
        registerPersistentChildTask(
            SYNC_STEP_CHILD_TASK_ID,
            "syncStep",
            triggerAtMs,
            JSONObject().put("sync_step_time", token)
        )
    }

    private fun getTrainFriendZeroCoinLimit(): Int? {
        if (trainFriend.value != true) {
            return null
        }
        val maxCount = zeroCoinLimit.value ?: return null
        return maxCount.takeIf { it > 0 }
    }

    private fun hasReachedTrainFriendZeroCoinLimit(): Boolean {
        val maxCount = getTrainFriendZeroCoinLimit() ?: return false
        return (Status.getIntFlagToday(StatusFlags.FLAG_ANTSPORTS_TRAIN_FRIEND_ZERO_COIN_COUNT) ?: 0) >= maxCount
    }

    private fun shouldOverrideDailyStep(originStep: Int, targetStep: Int): Boolean {
        if (targetStep <= 0 ||
            originStep >= targetStep
        ) {
            return false
        }
        if (isEnergyOnlyModeNow()) {
            return false
        }

        return isEarliestSyncStepTimeAllowed()
    }

    private fun queryCurrentWalkStepCount(): Int? {
        return try {
            val response = JSONObject(AntSportsRpcCall.queryWalkStep())
            if (!ResChecker.checkRes(TAG, response)) {
                Log.sports("查询当前步数失败，回退到 Hook 实时步数")
                null
            } else {
                val currentStep = extractCurrentWalkStepCount(response)
                if (currentStep == null) {
                    Log.sports("查询当前步数响应缺少有效步数字段，回退到 Hook 实时步数")
                    null
                } else {
                    rememberCurrentDailyStep(currentStep)
                    currentStep
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryCurrentWalkStepCount err:", t)
            null
        }
    }

    private fun extractCurrentWalkStepCount(response: JSONObject): Int? {
        val dailyStepModel = response.optJSONObject("dailyStepModel")
        val rawStepCount = when {
            response.has("stepCount") -> response.opt("stepCount")
            dailyStepModel?.has("produceQuantity") == true -> dailyStepModel.opt("produceQuantity")
            dailyStepModel?.has("stepCount") == true -> dailyStepModel.opt("stepCount")
            else -> return null
        }
        return when (rawStepCount) {
            is Number -> rawStepCount.toString().toIntOrNull()?.takeIf { it >= 0 }
            is String -> rawStepCount.toIntOrNull()?.takeIf { it >= 0 }
            else -> null
        }
    }

    private fun syncStepByRpcManager(loader: ClassLoader, step: Int): Boolean {
        val candidateClassNames = listOf(
            "com.alibaba.health.pedometer.intergation.rpc.RpcManager",
            "com.alibaba.health.pedometer.integration.rpc.RpcManager"
        )

        for (className in candidateClassNames) {
            val rpcManagerClass = runCatching { loader.loadClass(className) }
                .onFailure { Log.printStackTrace(TAG, "主动同步类加载失败[class=$className]", it) }
                .getOrNull() ?: continue
            val syncMethods = findSyncStepMethods(rpcManagerClass)
            if (syncMethods.isEmpty()) {
                Log.sports("主动同步方法未匹配[class=$className]")
                continue
            }

            for (method in syncMethods) {
                val targets = if (Modifier.isStatic(method.modifiers)) {
                    listOf<Any?>(null)
                } else {
                    collectRpcManagerInstances(rpcManagerClass)
                }
                if (targets.isEmpty()) {
                    Log.sports("主动同步未取得可用实例[method=$method]")
                    continue
                }

                for (target in targets) {
                    if (invokeSyncStepMethod(method, target, step)) {
                        Log.sports("主动同步调用返回成功[method=$method, 目标=${step}步]，等待服务端确认")
                        return true
                    }
                }
            }
        }

        return false
    }

    private fun findSyncStepMethods(clazz: Class<*>): List<Method> {
        return (clazz.declaredMethods.toList() + clazz.methods.toList())
            .distinctBy { method ->
                buildString {
                    append(method.name)
                    append('#')
                    append(method.parameterTypes.joinToString(",") { it.name })
                }
            }
            .filter { method ->
                val parameterTypes = method.parameterTypes
                if (parameterTypes.size != 3) {
                    return@filter false
                }

                val firstArgMatches = parameterTypes[0] == Int::class.javaPrimitiveType ||
                    parameterTypes[0] == Int::class.javaObjectType ||
                    parameterTypes[0] == Long::class.javaPrimitiveType ||
                    parameterTypes[0] == Long::class.javaObjectType
                val secondArgMatches = parameterTypes[1] == Boolean::class.javaPrimitiveType ||
                    parameterTypes[1] == Boolean::class.javaObjectType
                val thirdArgMatches = parameterTypes[2] == String::class.java ||
                    CharSequence::class.java.isAssignableFrom(parameterTypes[2]) ||
                    parameterTypes[2] == Any::class.java

                firstArgMatches && secondArgMatches && thirdArgMatches
            }
            .sortedByDescending(::scoreSyncStepMethod)
    }

    private fun scoreSyncStepMethod(method: Method): Int {
        var score = 0
        if (method.returnType == Boolean::class.javaPrimitiveType ||
            method.returnType == Boolean::class.javaObjectType
        ) {
            score += 4
        }
        if (method.name == "a") {
            score += 2
        }
        if (Modifier.isPublic(method.modifiers)) {
            score += 1
        }
        return score
    }

    private fun collectRpcManagerInstances(clazz: Class<*>): List<Any?> {
        val instances = LinkedHashSet<Any?>()

        runCatching {
            val instanceField = clazz.getDeclaredField("INSTANCE")
            if (Modifier.isStatic(instanceField.modifiers)) {
                instanceField.isAccessible = true
                val instance = instanceField.get(null)
                instances.add(instance)
                if (instance == null) Log.sports("主动同步实例字段为空[class=${clazz.name}, field=INSTANCE]")
            }
        }.onFailure {
            if (it !is NoSuchFieldException) {
                Log.printStackTrace(TAG, "主动同步实例字段读取失败[class=${clazz.name}, field=INSTANCE]", it)
            }
        }

        val singletonMethodNames = setOf("a", "getInstance", "instance")
        (clazz.declaredMethods.toList() + clazz.methods.toList())
            .filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.parameterCount == 0 &&
                    method.returnType != Void.TYPE &&
                    (method.name in singletonMethodNames || clazz.isAssignableFrom(method.returnType))
            }
            .forEach { method ->
                runCatching {
                    method.isAccessible = true
                    val instance = method.invoke(null)
                    instances.add(instance)
                    if (instance == null) Log.sports("主动同步实例工厂返回空值[method=$method]")
                }.onFailure {
                    Log.printStackTrace(TAG, "主动同步实例工厂调用失败[method=$method]",
                        (it as? InvocationTargetException)?.targetException ?: it)
                }
            }

        runCatching {
            val holderClass = clazz.classLoader?.loadClass("com.alipay.mobile.healthcommon.obfuscated.c.a")
                ?: return@runCatching
            for (fieldName in listOf("a", "f198771a")) {
                val field = try {
                    holderClass.getDeclaredField(fieldName)
                } catch (_: NoSuchFieldException) {
                    continue
                }
                if (!Modifier.isStatic(field.modifiers)) continue
                field.isAccessible = true
                val instance = field.get(null)
                if (clazz.isInstance(instance)) instances.add(instance)
            }
        }.onFailure {
            if (it !is ClassNotFoundException) {
                Log.printStackTrace(TAG, "主动同步持有类实例读取失败[class=${clazz.name}]", it)
            }
        }

        runCatching {
            val constructor = clazz.getDeclaredConstructor()
            constructor.isAccessible = true
            instances.add(constructor.newInstance())
        }.onFailure {
            if (it !is NoSuchMethodException) {
                Log.printStackTrace(TAG, "主动同步实例构造失败[class=${clazz.name}]",
                    (it as? InvocationTargetException)?.targetException ?: it)
            }
        }

        return instances.filterNotNull()
    }

    private fun invokeSyncStepMethod(method: Method, target: Any?, step: Int): Boolean {
        return runCatching {
            method.isAccessible = true
            val stepArg: Any = when (method.parameterTypes[0]) {
                Long::class.javaPrimitiveType, Long::class.javaObjectType -> step.toLong()
                else -> step
            }
            val result = method.invoke(target, stepArg, false, "system")
            when (result) {
                is Boolean -> result.also {
                    if (!it) Log.sports("主动同步调用返回 false[method=$method, 目标=${step}步]")
                }
                null -> (method.returnType == Void.TYPE).also {
                    if (!it) Log.sports("主动同步调用返回空结果[method=$method, 目标=${step}步]")
                }
                else -> true
            }
        }.onFailure {
            Log.printStackTrace(TAG, "主动同步调用异常[method=$method, 目标=${step}步]",
                (it as? InvocationTargetException)?.targetException ?: it)
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------------
    // 运动任务面板
    // ---------------------------------------------------------------------

    /**
     * @brief 处理运动任务面板中的任务（含签到、完成、领奖）
     */
    private fun sportsTasks() {
        try {
            sportsTaskPanel()
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(e)
        }
        if (ApplicationHookConstants.isOffline()) return
        motionDailyQuiz()
    }

    private fun sportsTaskPanel() {
        sportsCheckIn()
        if (ApplicationHookConstants.isOffline()) return
        TaskFlowEngine(SportsPanelTaskFlowAdapter()).run()
    }

    private inner class SportsPanelTaskFlowAdapter : TaskFlowAdapter {
        override val moduleName: String = SPORTS_TASK_BLACKLIST_MODULE
        override val flowName: String = "运动任务面板"
        private val unsupportedLoggedKeys = mutableSetOf<String>()
        private val receivedItems = linkedMapOf<String, TaskFlowItem>()

        override fun query(): JSONObject {
            return JSONObject(AntSportsRpcCall.queryCoinTaskPanel())
        }

        override fun isQuerySuccess(response: JSONObject): Boolean {
            return ResChecker.checkRes(TAG, response)
        }

        override fun isQueryComplete(response: JSONObject): Boolean =
            response.optJSONObject("data")?.optJSONArray("taskList") != null

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val taskList = response.optJSONObject("data")?.optJSONArray("taskList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until taskList.length()) {
                val taskDetail = taskList.optJSONObject(i) ?: continue
                val taskId = taskDetail.optString("taskId", "").trim()
                if (taskId.isBlank()) {
                    Log.error(TAG, "运动任务面板任务缺少 taskId，保留后续服务端查询 raw=$taskDetail")
                    continue
                }
                val taskName = taskDetail.optString("taskName", taskId).trim()
                val currentNum = taskDetail.optInt("currentNum", 0)
                val limitConfigNum = taskDetail.optInt("limitConfigNum", currentNum + 1)
                items.add(
                    TaskFlowItem(
                        id = taskId,
                        title = taskName.ifBlank { taskId },
                        status = taskDetail.optString("taskStatus", ""),
                        type = taskDetail.optString("taskType", ""),
                        sceneCode = taskDetail.optString("sceneCode", ""),
                        actionType = taskDetail.optString("taskAction", ""),
                        blacklistKeys = listOf(taskId),
                        raw = taskDetail,
                        progress = "$currentNum/$limitConfigNum",
                        current = currentNum,
                        limit = limitConfigNum
                    )
                )
            }
            // 只有具体资产的到账结果才能补足领奖后被面板移除或尚未刷新的任务。
            for (index in items.indices) {
                val item = items[index]
                val received = receivedItems[actionKey(item, TaskFlowAction.RECEIVE)] ?: continue
                if (item.status == "WAIT_RECEIVE" && item.progress == received.progress &&
                    item.raw?.optString("assetId") == received.raw?.optString("assetId")
                ) items[index] = received
            }
            receivedItems.values.filterTo(items) { received ->
                items.none { it.id == received.id && it.type == received.type && it.sceneCode == received.sceneCode }
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            return when (item.status) {
                "HAS_RECEIVED" -> TaskFlowPhase.TERMINAL
                "WAIT_RECEIVE" -> TaskFlowPhase.REWARD_READY
                "WAIT_COMPLETE" -> if (item.raw?.optBoolean("needSignUp", false) == true) {
                    TaskFlowPhase.SIGNUP_REQUIRED
                } else {
                    TaskFlowPhase.READY_TO_COMPLETE
                }
                else -> TaskFlowPhase.UNKNOWN
            }
        }

        override fun isSameTask(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            if (!super<TaskFlowAdapter>.isSameTask(previous, current)) return false
            if (previous.status != "WAIT_RECEIVE") return true
            val assetId = previous.raw?.optString("assetId").orEmpty()
            val currentAssetId = current.raw?.optString("assetId").orEmpty()
            return assetId.isBlank() || currentAssetId == assetId ||
                (currentAssetId.isBlank() && current.status == "HAS_RECEIVED" && current.current == previous.current)
        }

        override fun isPendingActionResolved(
            item: TaskFlowItem,
            action: TaskFlowAction,
            response: JSONObject,
            items: List<TaskFlowItem>,
        ): Boolean {
            if (action != TaskFlowAction.RECEIVE) return false
            if (receivedItems.containsKey(actionKey(item, action))) return true
            return items.any { current ->
                current.status == "HAS_RECEIVED" && (
                    isSameTask(item, current) ||
                        (super<TaskFlowAdapter>.isSameTask(item, current) &&
                            item.limit != null && item.limit > 0 && current.limit == item.limit &&
                            current.current == current.limit && item.current != null &&
                            item.current in 0..item.limit)
                    )
            }
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            val taskDetail = item.raw ?: return false
            val unsupportedReason = resolveSportsPanelUnsupportedReason(taskDetail, item.status) ?: return false
            val taskId = item.id.trim()
            if (taskId.isBlank()) {
                Log.error(TAG, "运动任务面板缺少稳定 taskId，无法写入自动跳过列表 raw=$taskDetail")
                return true
            }
            if (unsupportedLoggedKeys.add("${item.status}:$taskId:$unsupportedReason")) {
                Log.sports(
                    "运动任务面板[执行参数不足，跳过] ${item.title}" +
                        "(taskId=$taskId, status=${item.status}, reason=$unsupportedReason)",
                )
            }
            return true
        }

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean =
            mapPhase(item) != TaskFlowPhase.TERMINAL && !super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val taskDetail = item.raw ?: return missingRawResult(item, "receive")
            val result = receiveTaskReward(taskDetail, item.title)
            val changeAmount = result.raw.takeIf { it.isNotBlank() }?.let(::JSONObject)
                ?.optJSONObject("data")?.optString("changeAmount")?.toBigDecimalOrNull()
            val prizeAmount = taskDetail.optString("prizeAmount").toBigDecimalOrNull()
            if (result.failureType == TaskRpcFailureType.TERMINAL_DONE ||
                (result.success && prizeAmount != null && prizeAmount.signum() > 0 &&
                    changeAmount != null && changeAmount >= prizeAmount)
            ) {
                receivedItems[actionKey(item, TaskFlowAction.RECEIVE)] = item.copy(status = "HAS_RECEIVED")
                if (result.success) return result.copy(progressChanged = true)
            }
            return result
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val taskDetail = item.raw ?: return missingRawResult(item, "complete")
            return completeTask(taskDetail, item.title)
        }

        override fun signup(item: TaskFlowItem): TaskFlowActionResult {
            return if (signUpForTask(item.id, item.title)) {
                TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
            } else {
                TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "任务报名失败",
                    rpc = "AntSportsRpcCall.signUpTask",
                    detail = "taskId=${item.id} taskName=${item.title}",
                    stopCurrentRound = true
                )
            }
        }

        override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String {
            val taskDetail = item.raw ?: return super<TaskFlowAdapter>.actionKey(item, action)
            return when (action) {
                TaskFlowAction.RECEIVE -> "receive:${buildSportsPanelReceiveKey(taskDetail, item.id)}"
                TaskFlowAction.COMPLETE -> "complete:${buildSportsPanelCompleteKey(taskDetail, item.id)}"
                else -> super<TaskFlowAdapter>.actionKey(item, action)
            }
        }

        override fun isFlowHandledToday(): Boolean =
            Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_DAILY_TASKS_DONE)

        override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
            if (ApplicationHookConstants.isOffline()) {
                Log.sports("⏸ 检测到离线模式，不设置运动任务今日完成标识")
                return
            }
            if (!snapshot.isComplete) return
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_DAILY_TASKS_DONE)
            Log.sports("✅ 当前运动任务面板已确认今日无可处理项")
        }

        override fun afterFailure(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
            decision: TaskFlowDecision
        ) {
            if (result.stopCurrentRound) {
                Log.sports("运动任务面板[本轮止损：检测到离线/验证类错误，停止继续执行剩余浏览任务]")
            }
        }

        override fun logInfo(message: String) {
            Log.sports(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun missingRawResult(item: TaskFlowItem, action: String): TaskFlowActionResult {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少任务原始数据",
                rpc = "SportsPanelTaskFlowAdapter.$action",
                detail = "taskId=${item.id} taskName=${item.title} status=${item.status}"
            )
        }

    }

    private fun motionDailyQuiz() {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_DAILY_QUIZ_DONE)) return
        try {
            val gmtStartAnswer = System.currentTimeMillis()
            val queryResponse = JSONObject(AntSportsRpcCall.queryMotionQuizBlockDetail(gmtStartAnswer))
            if (!ResChecker.checkRes(TAG, queryResponse)) {
                Log.error(TAG, "运动问答查询失败 raw=$queryResponse")
                return
            }

            val quizActivityList = findFirstJsonArrayByKey(queryResponse, "quizActivityList")
            if (quizActivityList == null) {
                Log.error(TAG, "运动问答查询响应缺少 quizActivityList raw=$queryResponse")
                return
            }
            if (quizActivityList.length() == 0) {
                Log.sports("运动问答当前没有题目，保留后续查询")
                return
            }

            val quiz = quizActivityList.optJSONObject(0)
            if (quiz == null) {
                Log.error(TAG, "运动问答题目结构异常 raw=${quizActivityList.opt(0)}")
                return
            }

            val quizId = extractMotionQuizId(quiz)
            val title = quiz.optString("title", "").trim()
            val answerList = parseMotionQuizAnswerList(quiz.optJSONArray("answerList"))
            if (quizId.isBlank() || title.isBlank() || answerList.isEmpty()) {
                Log.error(
                    TAG,
                    "运动问答题目解析失败[quizId=$quizId][title=$title][answers=${answerList.size}] raw=$quiz"
                )
                return
            }

            when (extractMotionQuizUseRecordBizResult(quiz)) {
                true -> {
                    Log.sports("运动问答已答对[$title]，继续确认奖励")
                    handleMotionQuizAward(quizId)
                    return
                }

                false -> {
                    markMotionDailyQuizDone("已答过但结果非正确/未命中奖励")
                    return
                }

                null -> Unit
            }

            val answer = chooseMotionQuizAnswer(title, answerList, quiz.optString("answerResult", ""))
            if (answer.isBlank()) {
                Log.error(TAG, "运动问答无可提交答案[quizId=$quizId][title=$title]")
                return
            }

            val answerResponse = JSONObject(AntSportsRpcCall.answerMotionQuiz(quizId, answer, gmtStartAnswer))
            if (!ResChecker.checkRes(TAG, answerResponse)) {
                Log.error(TAG, "运动问答答题失败[quizId=$quizId][answer=$answer] raw=$answerResponse")
                return
            }

            when (extractMotionQuizUseRecordBizResult(answerResponse)) {
                true -> {
                    AnswerAI.rememberAnswer(title, answerList, answer, LogChannel.SPORTS.loggerName)
                    Log.sports("运动问答答题成功[$title][$answer]")
                    handleMotionQuizAward(quizId)
                }

                false -> {
                    AnswerAI.removeCachedAnswer(title, LogChannel.SPORTS.loggerName)
                    markMotionDailyQuizDone("答题结果非正确/未命中奖励")
                }

                null -> {
                    Log.error(TAG, "运动问答答题响应缺少 useRecord.bizResult raw=$answerResponse")
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "motionDailyQuiz err:", t)
        }
    }

    private fun markMotionDailyQuizDone(reason: String) {
        Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_DAILY_QUIZ_DONE)
        Log.sports("运动问答[$reason]，已记录今日确认结果")
    }

    private fun extractMotionQuizId(quiz: JSONObject): String {
        return quiz.optString("quizId", "").trim().ifBlank {
            quiz.optString("id", "").trim()
        }
    }

    private fun parseMotionQuizAnswerList(answerArray: JSONArray?): List<String> {
        if (answerArray == null) {
            return emptyList()
        }
        val answers = mutableListOf<String>()
        for (i in 0 until answerArray.length()) {
            val answerText = when (val item = answerArray.opt(i)) {
                is JSONObject -> extractMotionQuizAnswerText(item)
                null -> ""
                else -> item.toString()
            }.trim()
            if (answerText.isNotBlank()) {
                answers.add(answerText)
            }
        }
        return answers.distinct()
    }

    private fun extractMotionQuizAnswerText(answer: JSONObject): String {
        return sequenceOf("answer", "content", "title", "name", "label", "value", "text")
            .map { answer.optString(it, "").trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
    }

    private fun chooseMotionQuizAnswer(title: String, answerList: List<String>, answerResult: String): String {
        val serverAnswer = matchMotionQuizAnswer(answerResult, answerList)
        if (serverAnswer.isNotBlank()) {
            Log.sports("运动问答使用服务端答案[$title][$serverAnswer]")
            return serverAnswer
        }
        if (answerResult.isNotBlank()) {
            Log.error(TAG, "运动问答服务端答案未匹配选项[$title][answerResult=$answerResult][answerList=$answerList]")
        }

        val aiAnswer = AnswerAI.getAnswer(title, answerList, LogChannel.SPORTS.loggerName)
        return matchMotionQuizAnswer(aiAnswer, answerList).ifBlank {
            answerList.firstOrNull().orEmpty()
        }
    }

    private fun matchMotionQuizAnswer(answer: String, answerList: List<String>): String {
        val normalizedAnswer = normalizeMotionQuizAnswer(answer)
        if (normalizedAnswer.isBlank()) {
            return ""
        }
        return answerList.firstOrNull {
            normalizeMotionQuizAnswer(it).equals(normalizedAnswer, ignoreCase = true)
        }.orEmpty()
    }

    private fun normalizeMotionQuizAnswer(answer: String): String {
        return answer.trim().replace(Regex("\\s+"), "")
    }

    private fun handleMotionQuizAward(quizId: String) {
        try {
            val awardResponse = JSONObject(AntSportsRpcCall.queryMotionQuizAward(quizId))
            if (!ResChecker.checkRes(TAG, awardResponse)) {
                Log.error(TAG, "运动问答奖励查询失败[quizId=$quizId] raw=$awardResponse")
                return
            }
            val prizes = awardResponse.optJSONObject("data")?.optJSONObject("response")
                ?.optJSONObject("prizes")?.optJSONArray("prizes")
            if (prizes == null || prizes.length() == 0) {
                Log.error(TAG, "运动问答奖励列表为空或缺失，保留后续查询[quizId=$quizId]")
                return
            }
            var healthConfirmed = Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_HEALTH_CONFIRMED)
            var healthFound = false
            var greenConfirmed = Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_GREEN_CONFIRMED)
            var greenFound = false
            var welfareConfirmed = Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_WELFARE_CONFIRMED)
            var welfareLimited = Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_WELFARE_LIMITED)
            var welfareFound = false
            var failed = false
            val attempted = mutableSetOf<String>()
            for (index in 0 until prizes.length()) {
                if (ApplicationHookConstants.isOffline()) return
                val prize = prizes.optJSONObject(index) ?: continue
                val taskId = prize.optString("taskId")
                val jumpUri = Uri.parse(prize.optString("toUseJumpUrl")).takeIf { it.isHierarchical }
                val appId = jumpUri?.getQueryParameter("appId")
                val isHealth = taskId == MOTION_DAILY_QUIZ_REWARD_TASK_ID
                val isGreen = appId == "2060090000376980"
                val isWelfare = appId == "77700207"
                if (!isHealth && !isGreen && !isWelfare) continue
                if (isHealth) healthFound = true
                if (isGreen) greenFound = true
                if (isWelfare) welfareFound = true
                if (isHealth && healthConfirmed || isGreen && greenConfirmed ||
                    isWelfare && (welfareConfirmed || welfareLimited)
                ) continue
                val creativityId = prize.optString("id")
                if (creativityId.isBlank()) {
                    Log.error(TAG, "运动问答奖励缺少id taskId=$taskId appId=$appId")
                    failed = true
                    continue
                }
                if (!attempted.add(creativityId)) continue
                try {
                    val clicked = JSONObject(AntSportsRpcCall.clickMotionQuizReceiveSort(quizId, creativityId))
                    if (!ResChecker.checkRes(TAG, clicked) && classifySportsTaskFailure(clicked) != TaskRpcFailureType.TERMINAL_DONE) {
                        Log.error(TAG, "运动问答奖励入口处理失败[quizId=$quizId][creativityId=$creativityId] raw=$clicked")
                        failed = true
                        continue
                    }
                    if (ApplicationHookConstants.isOffline()) return
                    if (isHealth) {
                        healthConfirmed = NeverlandTaskHandler().neverlandPickAllBubble(null)
                        if (healthConfirmed) {
                            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_HEALTH_CONFIRMED)
                        }
                    }
                    if (isGreen) greenConfirmed = collectMotionFactcheckEnergy()
                    if (isWelfare) {
                        val query = Uri.parse("https://localhost/?" + jumpUri?.getQueryParameter("query").orEmpty())
                        val campId = query.getQueryParameter("campId").orEmpty()
                        val prizeId = query.getQueryParameter("prizeId").orEmpty()
                        check(campId.isNotBlank() && prizeId.isNotBlank()) { "福利金奖励缺少campId或prizeId" }
                        val received = JSONObject(AntSportsRpcCall.receiveMotionQuizWelfare(campId, prizeId))
                        if (received.optString("errorCode") == "10001011") {
                            welfareLimited = true
                            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_WELFARE_LIMITED,
                                Status.TodayFlagState.NO_MORE_ACTION_TODAY)
                            Log.error(TAG, "运动问答福利金今日领取达限，停止本项领奖[quizId=$quizId] classification=BUSINESS_LIMIT code=10001011 raw=$received")
                        } else if (ResChecker.checkRes(TAG, received)) {
                            val receipts = received.optJSONObject("result")?.optJSONArray("prizes")
                            welfareConfirmed = (0 until (receipts?.length() ?: 0)).any { i ->
                                receipts?.optJSONObject(i)?.let {
                                    it.optString("campId") == campId && it.optString("prizeId") == prizeId &&
                                        it.optString("sendStatus") == "SUCCESS"
                                } == true
                            }
                        }
                        if (welfareConfirmed) {
                            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_WELFARE_CONFIRMED)
                            Log.sports("运动问答福利金已确认领取")
                        } else if (!welfareLimited) {
                            failed = true
                            Log.error(TAG, "运动问答福利金尚未确认发放[quizId=$quizId] raw=$received")
                        }
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException || t is InterruptedException) throw t
                    failed = true
                    Log.printStackTrace(TAG, "运动问答单项奖励处理失败[creativityId=$creativityId]", t)
                }
            }
            if (ApplicationHookConstants.isOffline()) return
            // 列表中的 useStatus 和按钮文案是投放信息，不代表能量已经入账。
            val refreshed = JSONObject(AntSportsRpcCall.queryMotionQuizBlockDetail(System.currentTimeMillis()))
            if (!ResChecker.checkRes(TAG, refreshed)) {
                Log.error(TAG, "运动问答领奖后回查失败[quizId=$quizId] raw=$refreshed")
                return
            }
            val quizList = findFirstJsonArrayByKey(refreshed, "quizActivityList")
            val sameQuiz = quizList?.let { list ->
                (0 until list.length()).mapNotNull { list.optJSONObject(it) }.firstOrNull { extractMotionQuizId(it) == quizId }
            }
            if (sameQuiz == null) {
                Log.error(TAG, "运动问答领奖后未回查到同一题目[quizId=$quizId]，保留后续确认")
                return
            }
            if ((healthFound || greenFound || welfareFound) && (!healthFound || healthConfirmed) &&
                (!greenFound || greenConfirmed) && (!welfareFound || welfareConfirmed || welfareLimited) && !failed
            ) {
                markMotionDailyQuizDone(if (welfareLimited) "福利金今日达限，其余可领取奖励已确认" else "可领取奖励已确认")
            } else {
                Log.error(TAG, "运动问答奖励尚未全部确认[quizId=$quizId][health=$healthConfirmed][green=$greenConfirmed][welfare=$welfareConfirmed][welfareLimited=$welfareLimited]，保留后续处理")
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "handleMotionQuizAward err:", t)
        }
    }

    private fun collectMotionFactcheckEnergy(): Boolean {
        try {
            val lifecycleId = UUID.randomUUID().toString()
            val indexResponse = JSONObject(AntSportsRpcCall.queryFactcheckQuestionnaireIndex(lifecycleId))
            check(ResChecker.checkRes(TAG, indexResponse)) { "绿色能量题目入口查询失败: $indexResponse" }
            val entry = indexResponse.getJSONObject("data")
            check(entry.has("energy")) { "绿色能量题目缺少奖励状态" }
            if (!entry.getBoolean("energy")) {
                Log.sports("绿色能量当前没有可答题奖励，未取得收取回执，保留后续查询")
                return false
            }
            val questionnaire = JSONObject(AntSportsRpcCall.startFactcheckQuestionnaire(entry, lifecycleId))
            check(ResChecker.checkRes(TAG, questionnaire)) { "绿色能量问卷查询失败: $questionnaire" }
            val context = questionnaire.getJSONObject("data")
            val packets = context.getJSONObject("messageInfo").getJSONArray("contents")
            val packet = (0 until packets.length()).mapNotNull { packets.optJSONObject(it) }
                .first { it.optString("contentType") == "question" }
            val questions = JSONObject(String(Base64.decode(packet.getString("content"), Base64.DEFAULT), Charsets.UTF_8))
            val questionList = questions.getJSONArray("questionList")
            val questionNo = questions.getInt("currentQuestionNo")
            check(questionNo in 1..questionList.length()) { "绿色能量问卷题号无效: $questionNo" }
            val question = questionList.getJSONObject(questionNo - 1)
            check(question.optBoolean("energy") && question.optString("contentId").isNotBlank() &&
                question.optString("certType").isNotBlank()) { "绿色能量题目缺少可用奖励、内容标识或服务端答案" }
            val answer = JSONObject(AntSportsRpcCall.submitFactcheckAnswer(question, context, questionNo, lifecycleId))
            check(ResChecker.checkRes(TAG, answer)) { "绿色能量答题失败: $answer" }
            val answerContext = answer.getJSONObject("data")
            val answerPackets = answerContext.getJSONObject("messageInfo").getJSONArray("contents")
            val answerPacket = (0 until answerPackets.length()).mapNotNull { answerPackets.optJSONObject(it) }
                .first { it.optString("contentType") == "longJson" }
            val result = JSONObject(answerPacket.getJSONObject("extParams").getString("longContent"))
            check(result.optBoolean("answerCorrect")) { "绿色能量答案未被确认正确" }
            val detail = result.getJSONObject("answerDetail")
            val bubbleId = detail.optString("bubbleId")
            check(detail.optBoolean("energySent") && bubbleId.isNotBlank()) { "绿色能量未返回已发放的气泡" }
            val collected = JSONObject(AntSportsRpcCall.collectFactcheckEnergy(question, answerContext, bubbleId, lifecycleId))
            check(ResChecker.checkRes(TAG, collected)) { "绿色能量收取失败: $collected" }
            val collectedPackets = collected.getJSONObject("data").getJSONObject("messageInfo").getJSONArray("contents")
            val collectedPacket = (0 until collectedPackets.length()).mapNotNull { collectedPackets.optJSONObject(it) }
                .first { it.optString("contentType") == "energy" }
            val receipt = JSONObject(String(Base64.decode(collectedPacket.getString("content"), Base64.DEFAULT), Charsets.UTF_8))
            check(receipt.optBoolean("collectEnergy")) { "绿色能量收取未确认: $receipt" }
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_MOTION_QUIZ_GREEN_CONFIRMED)
            Log.sports("运动问答绿色能量已领取[${detail.optInt("energy")}g][bubbleId=$bubbleId]")
            return true
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "运动问答绿色能量领取未完成", t)
            return false
        }
    }

    private fun extractMotionQuizUseRecordBizResult(root: JSONObject): Boolean? {
        root.optJSONObject("useRecord")?.let { useRecord ->
            if (useRecord.has("bizResult")) {
                return useRecord.optBoolean("bizResult", false)
            }
        }
        if (root.has("bizResult")) {
            return root.optBoolean("bizResult", false)
        }
        findFirstJsonObjectByKey(root, "useRecord")?.let { useRecord ->
            if (useRecord.has("bizResult")) {
                return useRecord.optBoolean("bizResult", false)
            }
        }
        return null
    }


    private fun findFirstJsonObjectByKey(root: JSONObject, key: String): JSONObject? {
        val direct = root.opt(key)
        if (direct is JSONObject) {
            return direct
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            when (val value = root.opt(keys.next())) {
                is JSONObject -> findFirstJsonObjectByKey(value, key)?.let { return it }
                is JSONArray -> {
                    for (i in 0 until value.length()) {
                        value.optJSONObject(i)?.let { child ->
                            findFirstJsonObjectByKey(child, key)?.let { return it }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun findFirstJsonArrayByKey(root: JSONObject, key: String): JSONArray? {
        val direct = root.opt(key)
        if (direct is JSONArray) {
            return direct
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            when (val value = root.opt(keys.next())) {
                is JSONObject -> findFirstJsonArrayByKey(value, key)?.let { return it }
                is JSONArray -> {
                    for (i in 0 until value.length()) {
                        value.optJSONObject(i)?.let { child ->
                            findFirstJsonArrayByKey(child, key)?.let { return it }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun buildSportsPanelReceiveKey(taskDetail: JSONObject, taskId: String): String {
        val assetId = taskDetail.optString("assetId", "").trim()
        return "$taskId:${assetId.ifBlank { "NO_ASSET" }}"
    }

    private fun buildSportsPanelCompleteKey(taskDetail: JSONObject, taskId: String): String {
        val currentNum = taskDetail.optInt("currentNum", 0)
        val bizId = resolveSportsPanelAdTaskBizId(taskDetail).ifBlank { taskDetail.optString("taskAction", "") }
        return "$taskId:$currentNum:$bizId"
    }

    private fun resolveSportsPanelUnsupportedReason(taskDetail: JSONObject, status: String): String? {
        val taskAction = taskDetail.optString("taskAction", "JUMP").ifBlank { "JUMP" }
        val taskType = taskDetail.optString("taskType", "")
        val assetId = taskDetail.optString("assetId", "").trim()

        if (status == "WAIT_RECEIVE") {
            return if (assetId.isBlank()) "WAIT_RECEIVE缺少assetId" else null
        }
        if (status != "WAIT_COMPLETE") {
            return null
        }
        if (taskType == "SETTLEMENT") {
            return "SETTLEMENT 结算任务需手动完成"
        }
        if (taskAction.equals("SHOW_AD", ignoreCase = true)) {
            val hasCompleteTaskClosure = !resolveSportsPanelCompleteRequestTaskType(taskDetail, taskAction).isNullOrBlank()
            val hasAdFinishClosure = taskDetail.optBoolean("adTask", false) &&
                resolveSportsPanelAdTaskBizId(taskDetail).isNotBlank()
            return if (hasCompleteTaskClosure || hasAdFinishClosure) null else "SHOW_AD 缺少taskType或bizId参数"
        }
        if (!taskAction.equals("JUMP", ignoreCase = true)) {
            return "未知taskAction=$taskAction"
        }
        if (taskDetail.optBoolean("adTask", false)) {
            return if (resolveSportsPanelAdTaskBizId(taskDetail).isBlank()) {
                "广告任务缺少bizId参数"
            } else {
                null
            }
        }
        return null
    }

    /**
     * @brief 领取单个任务奖励
     *
     * @param taskDetail 任务详情 JSON
     * @param taskName   任务名称
     * @return 任务流动作结果
     */
    private fun receiveTaskReward(taskDetail: JSONObject, taskName: String): TaskFlowActionResult {
        return try {
            val assetId = taskDetail.getString("assetId")
            val prizeAmount = taskDetail.getInt("prizeAmount").toString()

            val result = AntSportsRpcCall.pickBubbleTaskEnergy(assetId)
            val resultData = JSONObject(result)

            if (isSportsRpcSuccess(resultData)) {
                Log.sports("做任务得能量🎈[$taskName] +$prizeAmount 能量")
                TaskFlowActionResult.success(
                    refreshAfterAction = true,
                    progressChanged = false,
                ).copy(raw = resultData.toString())
            } else {
                val errorMsg = extractSportsRpcErrorMessage(resultData)
                val errorCode = extractSportsRpcErrorCode(resultData)
                if (errorCode == "RECEIVE_REWARD_REPEATED") {
                    Log.sports("做任务得能量🎈[奖励已领取：$taskName，按完成处理：${errorCode.ifEmpty { "UNKNOWN" }} - $errorMsg}]"
                    )
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.TERMINAL_DONE,
                        code = errorCode,
                        message = errorMsg,
                        rpc = "AntSportsRpcCall.pickBubbleTaskEnergy",
                        raw = resultData.toString()
                    )
                } else if (errorCode == "CAMP_TRIGGER_ERROR") {
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                        code = errorCode,
                        message = errorMsg,
                        rpc = "AntSportsRpcCall.pickBubbleTaskEnergy",
                        raw = resultData.toString()
                    )
                } else {
                    TaskFlowActionResult.failure(
                        failureType = classifySportsTaskFailure(resultData),
                        code = errorCode,
                        message = errorMsg,
                        rpc = "AntSportsRpcCall.pickBubbleTaskEnergy",
                        raw = resultData.toString()
                    )
                }
            }
        } catch (e: Exception) {
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = e.message.orEmpty(),
                rpc = "AntSportsRpcCall.pickBubbleTaskEnergy",
                detail = "taskName=$taskName"
            )
        }
    }

    /**
     * @brief 推进一次任务完成状态
     */
    private fun completeTask(taskDetail: JSONObject, taskName: String): TaskFlowActionResult {
        return try {
            val taskId = taskDetail.getString("taskId")
            val prizeAmount = taskDetail.getString("prizeAmount")
            val currentNum = taskDetail.getInt("currentNum")
            val limitConfigNum = taskDetail.getInt("limitConfigNum")
            val remainingNum = limitConfigNum - currentNum
            val taskAction = taskDetail.optString("taskAction", "JUMP").ifBlank { "JUMP" }
            val requestTaskType = resolveSportsPanelCompleteRequestTaskType(taskDetail, taskAction)
            val adTaskBizId = resolveSportsPanelAdTaskBizId(taskDetail)

            if (remainingNum <= 0) {
                return TaskFlowActionResult.success(
                    refreshAfterAction = true,
                    progressChanged = false,
                )
            }

            val unsupportedReason = resolveSportsPanelUnsupportedReason(taskDetail, "WAIT_COMPLETE")
            if (unsupportedReason != null) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "MISSING_STRUCTURED_CLOSURE_PARAMETER",
                    message = "暂不支持自动完成该任务",
                    rpc = "SportsPanelTaskFlowAdapter.complete",
                    detail = "taskId=$taskId taskName=$taskName reason=$unsupportedReason"
                )
            }

            val useVerifiedNewCompleteRpc =
                taskAction.equals("SHOW_AD", ignoreCase = true) &&
                    !requestTaskType.isNullOrBlank()
            val useAdTaskFinishRpc =
                taskAction.equals("JUMP", ignoreCase = true) &&
                    taskDetail.optBoolean("adTask", false) &&
                    adTaskBizId.isNotBlank()
            val useJumpCompleteRpc = taskAction.equals("JUMP", ignoreCase = true) && !useAdTaskFinishRpc
            val result = when {
                useVerifiedNewCompleteRpc -> JSONObject(
                    AntSportsRpcCall.completeAdTask(
                        taskId = taskId,
                        taskAction = taskAction,
                        taskType = requestTaskType ?: "AD_TASK"
                    )
                )
                useAdTaskFinishRpc -> JSONObject(
                    AntSportsRpcCall.finishAdTask(
                        JSONObject().put("bizId", adTaskBizId),
                    ),
                )
                useJumpCompleteRpc -> JSONObject(
                    AntSportsRpcCall.completeJumpTask(
                        taskId = taskId,
                        taskAction = taskAction
                    )
                )
                else -> JSONObject()
            }

            val progressText = "#(${min(currentNum + 1, limitConfigNum)}/$limitConfigNum)"
            if (isSportsRpcSuccess(result)) {
                val completeSource = when {
                    useVerifiedNewCompleteRpc -> "completeTask"
                    useAdTaskFinishRpc -> "adtask.finish"
                    useJumpCompleteRpc -> "completeTask(JUMP)"
                    else -> "unsupported"
                }
                Log.sports("做任务得能量🎈[完成任务：$taskName，得$prizeAmount💰，方式：$completeSource]$progressText"
                )
                TaskFlowActionResult.success(
                    refreshAfterAction = true,
                    progressChanged = false,
                )
            } else {
                val errorCode = extractSportsRpcErrorCode(result)
                val errorMsg = extractSportsRpcErrorMessage(result)
                // 原 RPC 失败即按失败收尾，不能换场景接口重新提交。
                val completeSource = when {
                    useVerifiedNewCompleteRpc -> "AntSportsRpcCall.completeTask"
                    useAdTaskFinishRpc -> "AntSportsRpcCall.finishAdTask"
                    useJumpCompleteRpc -> "AntSportsRpcCall.completeTask"
                    else -> "SportsPanelTaskFlowAdapter.complete"
                }
                if (shouldTemporarilyStopSportsTask(errorCode)) {
                    return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "progress=$progressText",
                        stopCurrentRound = true
                    )
                }

                return when (classifySportsTaskFailure(result)) {
                    TaskRpcFailureType.TERMINAL_DONE -> TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.TERMINAL_DONE,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "progress=$progressText"
                    )
                    TaskRpcFailureType.BUSINESS_LIMIT -> TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "progress=$progressText"
                    )
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "reason=未抓到稳定完成RPC progress=$progressText"
                    )
                    TaskRpcFailureType.NON_RETRYABLE_INVALID -> TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "progress=$progressText"
                    )
                    TaskRpcFailureType.RETRYABLE_RPC -> TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "progress=$progressText"
                    )
                    TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW -> TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        code = errorCode,
                        message = errorMsg,
                        rpc = completeSource,
                        raw = result.toString(),
                        detail = "progress=$progressText"
                    )
                }
            }
        } catch (e: Exception) {
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = e.message.orEmpty(),
                rpc = "SportsPanelTaskFlowAdapter.complete",
                detail = "taskName=$taskName"
            )
        }
    }

    private fun resolveSportsPanelCompleteRequestTaskType(taskDetail: JSONObject, taskAction: String): String? {
        if (taskAction.equals("SHOW_AD", ignoreCase = true) && taskDetail.optBoolean("adTask", false)) {
            return "AD_TASK"
        }
        return null
    }

    private fun resolveSportsPanelAdTaskBizId(taskDetail: JSONObject): String {
        return taskDetail.optJSONObject("bizExtMap")
            ?.optString("bizId", "")
            ?.trim()
            .orEmpty()
    }

    /**
     * @brief 为任务执行报名
     */
    private fun signUpForTask(taskId: String, taskName: String): Boolean {
        return try {
            val result = AntSportsRpcCall.signUpTask(taskId)
            val resultData = JSONObject(result)

            if (ResChecker.checkRes(TAG, resultData)) {
                val data = resultData.optJSONObject("data")
                val taskOrderId = data?.optString("taskOrderId", "") ?: ""
                Log.sports("做任务得能量🎈[签到成功：$taskName，订单：$taskOrderId]")
                true
            } else {
                val errorMsg = resultData.optString("errorMsg", "未知错误")
                Log.error(TAG, "做任务得能量🎈[签到失败：$taskName，错误：$errorMsg]")
                false
            }
        } catch (e: Exception) {
            Log.error(TAG, "做任务得能量🎈[签到异常：$taskName，错误：${e.message}]")
            false
        }
    }

    /**
     * @brief 运动首页推荐能量球任务
     *
     * @details
     * - 使用 {@link AntSportsRpcCall#queryEnergyBubbleModule} 获取首页 recBubbleList
     * - 区分待完成 task_bubble 与待领取 receive_coin_bubble
     * - task_bubble 按结构化任务字段完成；首页商业广告壳仅做结构化跳过
     * - 待领取气泡按记录 ID 走 pickBubbleTaskEnergy 收取
     */
    private fun buildSportsHomeBubbleCooldownFlag(taskId: String): String =
        StatusFlags.FLAG_ANTSPORTS_HOME_BUBBLE_COOLDOWN_PREFIX + taskId

    private fun buildSportsHomeBubbleSubmittedFlag(taskId: String): String =
        StatusFlags.FLAG_ANTSPORTS_HOME_BUBBLE_SUBMITTED_PREFIX + taskId

    private fun buildSportsHomeBubbleDoneFlag(taskId: String): String =
        StatusFlags.FLAG_ANTSPORTS_HOME_BUBBLE_DONE_PREFIX + taskId

    private fun buildSportsHomeBubbleRewardReceivedFlag(recordId: String): String =
        StatusFlags.FLAG_ANTSPORTS_HOME_BUBBLE_REWARD_RECEIVED_PREFIX + recordId

    private fun isSportsHomeBubbleSubmittedToday(taskId: String): Boolean =
        taskId.isNotBlank() && Status.hasFlagToday(buildSportsHomeBubbleSubmittedFlag(taskId))

    private fun isSportsHomeBubbleDoneToday(taskId: String): Boolean =
        taskId.isNotBlank() && Status.hasFlagToday(buildSportsHomeBubbleDoneFlag(taskId))

    private fun isSportsHomeBubbleRewardReceivedToday(recordId: String): Boolean =
        recordId.isNotBlank() && Status.hasFlagToday(buildSportsHomeBubbleRewardReceivedFlag(recordId))

    private fun markSportsHomeBubbleSubmittedToday(taskId: String) {
        if (taskId.isNotBlank()) {
            Status.setFlagToday(buildSportsHomeBubbleSubmittedFlag(taskId))
        }
    }

    private fun markSportsHomeBubbleDoneToday(taskId: String) {
        if (taskId.isNotBlank()) {
            Status.setFlagToday(buildSportsHomeBubbleDoneFlag(taskId))
        }
    }

    private fun markSportsHomeBubbleRewardReceivedToday(recordId: String) {
        if (recordId.isNotBlank()) {
            Status.setFlagToday(buildSportsHomeBubbleRewardReceivedFlag(recordId))
        }
    }

    private fun completeSportsHomeBubbleTask(
        task: JSONObject,
        taskId: String
    ): SportsHomeTaskCompletionResult? {
        val taskType = task.optString("taskType", "")
        val isAdTask = taskType.equals("AD_TASK", ignoreCase = true) || task.optBoolean("adTask", false)
        if (isAdTask) {
            val adTaskBizId = resolveSportsPanelAdTaskBizId(task)
            if (adTaskBizId.isNotBlank()) {
                return SportsHomeTaskCompletionResult(
                    response = JSONObject(
                        AntSportsRpcCall.finishAdTask(
                            JSONObject().put("bizId", adTaskBizId),
                        ),
                    ),
                    action = "finishAdTask",
                    rpc = "AntSportsRpcCall.finishAdTask",
                    source = "adtask.finish"
                )
            }
            Log.sports("运动首页任务[广告参数缺失，跳过：taskId=$taskId，taskType=$taskType]")
            return null
        }
        return SportsHomeTaskCompletionResult(
            response = JSONObject(AntSportsRpcCall.completeHomeBubbleTask(taskId)),
            action = "completeHomeBubbleTask",
            rpc = "AntSportsRpcCall.completeHomeBubbleTask",
            source = "completeHomeBubbleTask"
        )
    }

    private fun isSportsRpcSuccess(result: JSONObject): Boolean {
        result.optJSONObject("resData")?.let {
            return isSportsRpcSuccess(it)
        }
        if (result.has("success")) {
            return result.optBoolean("success", false)
        }
        if (result.has("isSuccess")) {
            return result.optBoolean("isSuccess", false)
        }

        val resultCode = result.opt("resultCode")
        when (resultCode) {
            is Number -> {
                val code = resultCode.toInt()
                if (code == 200 || code == 100) {
                    return true
                }
                return false
            }

            is String -> {
                if (
                    resultCode.equals("SUCCESS", ignoreCase = true) ||
                    resultCode == "100" ||
                    resultCode == "200"
                ) {
                    return true
                }
                if (resultCode.isNotBlank()) {
                    return false
                }
            }
        }

        val directErrorCode = result.optString("errorCode", "").trim()
        if (directErrorCode.isNotEmpty()) {
            return false
        }
        val errorValue = result.opt("error")?.toString()?.trim().orEmpty()
        if (errorValue.isNotEmpty() && errorValue != "0") {
            return false
        }

        return false
    }

    private fun unwrapSportsRpcPayload(result: JSONObject): JSONObject {
        return result.optJSONObject("resData") ?: result
    }

    private fun isSportsRpcRetryable(result: JSONObject): Boolean {
        result.optJSONObject("resData")?.let {
            return isSportsRpcRetryable(it)
        }
        if (result.has("retryable")) {
            return result.optBoolean("retryable", true)
        }
        if (result.has("retriable")) {
            return result.optBoolean("retriable", true)
        }
        return true
    }

    private fun extractSportsRpcErrorCode(result: JSONObject): String {
        result.optJSONObject("resData")?.let {
            return extractSportsRpcErrorCode(it)
        }
        val directErrorCode = result.optString("errorCode", "").trim()
        if (directErrorCode.isNotEmpty()) {
            return directErrorCode
        }

        val resultCode = result.optString("resultCode", "").trim()
        if (resultCode.isNotEmpty() && !"SUCCESS".equals(resultCode, ignoreCase = true)) {
            return resultCode
        }

        val errorValue = result.opt("error")?.toString()?.trim().orEmpty()
        if (errorValue.isNotEmpty() && errorValue != "0") {
            return errorValue
        }

        val errorTip = result.optString("errorTip", "").trim()
        if (errorTip.isNotEmpty()) {
            return errorTip
        }

        val errorNo = result.opt("errorNo")?.toString()?.trim().orEmpty()
        if (errorNo.isNotEmpty() && errorNo != "0") {
            return errorNo
        }

        return ""
    }

    private fun extractSportsRpcErrorMessage(result: JSONObject): String {
        result.optJSONObject("resData")?.let {
            return extractSportsRpcErrorMessage(it)
        }
        return sequenceOf(
            result.optString("errorMsg", "").trim(),
            result.optString("errorDesc", "").trim(),
            result.optString("resultDesc", "").trim(),
            result.optString("resultMessage", "").trim(),
            result.optString("resultMsg", "").trim(),
            result.optString("errorMessage", "").trim(),
            result.optString("desc", "").trim(),
            result.optString("errorTip", "").trim()
        ).firstOrNull { it.isNotEmpty() } ?: "未知错误"
    }

    private fun classifySportsTaskFailure(result: JSONObject): TaskRpcFailureType {
        val code = extractSportsRpcErrorCode(result)
        return when {
            code in setOf("RECEIVE_REWARD_REPEATED", "TASK_ALREADY_FINISHED", "TASK_HAS_FINISHED", "REPEAT_FINISH", "REPEAT_REWARD") ->
                TaskRpcFailureType.TERMINAL_DONE

            code == "CAMP_TRIGGER_ERROR" ->
                TaskRpcFailureType.BUSINESS_LIMIT

            code == "400000040" ->
                TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE

            code in setOf("20020012", "TASK_ID_INVALID", "ILLEGAL_ARGUMENT", "PROMISE_TEMPLATE_NOT_EXIST") ->
                TaskRpcFailureType.NON_RETRYABLE_INVALID

            code in setOf("3000", "REMOTE_INVOKE_EXCEPTION", "OP_REPEAT_CHECK", "SYSTEM_BUSY", "NETWORK_ERROR", "1009", "I07", "USER_FREQUENTLY_LOCK") ||
                isSportsFailureMarkedRetryable(result) ->
                TaskRpcFailureType.RETRYABLE_RPC

            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
        }
    }

    private fun blacklistClassifiedSportsTask(taskId: String, errorCode: String) {
        if (taskId.isBlank() || ApplicationHookConstants.isOffline()) {
            return
        }
        TaskExecutionReport.current()?.ensureCurrent()
        if (errorCode.isNotBlank()) {
            TaskBlacklist.autoAddToBlacklist(
                SPORTS_TASK_BLACKLIST_MODULE,
                taskId,
                errorCode = errorCode,
            )
        }
        TaskBlacklist.addToBlacklist(SPORTS_TASK_BLACKLIST_MODULE, taskId)
    }

    private fun isSportsFailureMarkedRetryable(result: JSONObject): Boolean {
        result.optJSONObject("resData")?.let {
            return isSportsFailureMarkedRetryable(it)
        }
        return listOf("retryable", "retriable", "canRetry").any { key ->
            result.has(key) && result.optBoolean(key, false)
        }
    }

    private fun extractSportsHomeBubbleErrorCode(result: JSONObject): String {
        return extractSportsRpcErrorCode(result)
    }

    private fun extractSportsHomeBubbleErrorMessage(result: JSONObject): String {
        return extractSportsRpcErrorMessage(result)
    }

    private fun shouldTemporarilyStopSportsTask(errorCode: String): Boolean =
        errorCode in setOf("1009", "I07", "USER_FREQUENTLY_LOCK")

    private fun shouldCooldownSportsHomeBubbleTask(result: JSONObject): Boolean {
        val errorCode = extractSportsHomeBubbleErrorCode(result)
        return errorCode in setOf("CAMP_TRIGGER_ERROR", "1009", "I07")
    }

    private fun buildSportsHomeBubbleCandidates(data: JSONObject): JSONArray {
        val combined = JSONArray()
        val seenTaskIds = LinkedHashSet<String>()
        val recBubbleList = data.optJSONArray("recBubbleList") ?: JSONArray()
        for (i in 0 until recBubbleList.length()) {
            val bubble = recBubbleList.optJSONObject(i) ?: continue
            combined.put(bubble)
            val taskId = bubble.optJSONObject("task")?.optString("taskId").orEmpty()
                .ifBlank { bubble.optString("channel") }
            if (taskId.isNotBlank()) {
                seenTaskIds.add(taskId)
            }
        }

        val bigBubbleTask = data.optJSONObject("bigBubbleTaskVo")
        if (bigBubbleTask != null) {
            val taskId = bigBubbleTask.optString("taskId")
            if (taskId.isNotBlank() && seenTaskIds.add(taskId)) {
                combined.put(
                    JSONObject()
                        .put("bubbleType", "task_bubble")
                        .put("simpleSourceName", bigBubbleTask.optString("taskName", "运动首页"))
                        .put("channel", taskId)
                        .put("coinAmount", bigBubbleTask.optInt("prizeAmount", 0))
                        .put("assetId", bigBubbleTask.optString("assetId"))
                        .put("medEnergyBallInfoRecordId", bigBubbleTask.optString("medEnergyBallInfoRecordId"))
                        .put("task", bigBubbleTask)
                )
            }
        }
        return combined
    }

    private fun resolveSportsHomeRewardRecordId(bubble: JSONObject, task: JSONObject?): String? {
        return sequenceOf(
            bubble.optString("assetId", ""),
            task?.optString("assetId", "").orEmpty(),
            bubble.optString("medEnergyBallInfoRecordId", ""),
            task?.optString("medEnergyBallInfoRecordId", "").orEmpty()
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }
    }

    private fun isSportsHomeCommercialAdBubble(
        bubble: JSONObject,
        task: JSONObject
    ): Boolean {
        if (!bubble.optString("bubbleType", "").equals("task_bubble", ignoreCase = true)) {
            return false
        }
        if (!bubble.optString("bubbleTarget", "").equals("COMMERCIALIZATION", ignoreCase = true)) {
            return false
        }
        return bubble.optString("id", "").equals("sports_bubble_ad_task", ignoreCase = true) ||
            task.optString("spaceCode", "").equals("SPORTS_BALL", ignoreCase = true) ||
            task.optString("bizUniqueKey", "").equals("SPORTS_BUBBLE_AD_TASK", ignoreCase = true)
    }

    private fun collectSportsHomeRewardScanResult(
        recBubbleList: JSONArray,
        countMissingRecordId: Boolean = false
    ): SportsHomeRewardScanResult {
        val scanResult = SportsHomeRewardScanResult()
        for (i in 0 until recBubbleList.length()) {
            val bubble = recBubbleList.optJSONObject(i) ?: continue
            val task = bubble.optJSONObject("task")
            val bubbleType = bubble.optString("bubbleType", "")
            val taskStatus = task?.optString("taskStatus", "").orEmpty()
            if (bubbleType != "receive_coin_bubble" && taskStatus != "WAIT_RECEIVE") {
                continue
            }

            val sourceName = task?.optString(
                "taskName",
                bubble.optString("simpleSourceName", "运动首页")
            ) ?: bubble.optString("simpleSourceName", "运动首页")
            val taskId = task?.optString("taskId", bubble.optString("channel", "")) ?: bubble.optString("channel", "")
            val recordId = resolveSportsHomeRewardRecordId(bubble, task)

            if (recordId == null) {
                if (countMissingRecordId) {
                    scanResult.missingRecordIdCount++
                    Log.sports("运动首页任务[待领取缺少记录ID：$sourceName，taskId=$taskId，bubbleType=$bubbleType]")
                }
                continue
            }

            val coinAmount = if (bubble.optInt("coinAmount", 0) > 0) {
                bubble.optInt("coinAmount", 0)
            } else {
                task?.optInt("prizeAmount", 0) ?: 0
            }

            if (!scanResult.candidates.containsKey(recordId)) {
                scanResult.candidates[recordId] = SportsHomeRewardCandidate(
                    recordId = recordId,
                    sourceName = sourceName,
                    taskId = taskId,
                    completedTaskId = task
                        ?.takeIf { taskStatus == "WAIT_RECEIVE" }
                        ?.optString("taskId", "")
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() },
                    coinAmount = coinAmount
                )
            }
        }
        return scanResult
    }

    private fun mergeSportsHomeRewardScanResults(
        base: SportsHomeRewardScanResult,
        extra: SportsHomeRewardScanResult
    ): SportsHomeRewardScanResult {
        val merged = SportsHomeRewardScanResult(
            candidates = LinkedHashMap(base.candidates),
            missingRecordIdCount = base.missingRecordIdCount + extra.missingRecordIdCount
        )
        for ((recordId, candidate) in extra.candidates) {
            if (!merged.candidates.containsKey(recordId)) {
                merged.candidates[recordId] = candidate
            }
        }
        return merged
    }

    private fun querySportsHomeRewardScanResult(
        countMissingRecordId: Boolean = false
    ): SportsHomeRewardScanResult? {
        val response = JSONObject(AntSportsRpcCall.queryEnergyBubbleModule())
        if (!ResChecker.checkRes(TAG, response)) {
            Log.error(TAG, "运动首页任务[刷新奖励气泡失败] raw=$response")
            return null
        }
        val data = response.optJSONObject("data") ?: return SportsHomeRewardScanResult()
        return collectSportsHomeRewardScanResult(
            buildSportsHomeBubbleCandidates(data),
            countMissingRecordId = countMissingRecordId
        )
    }

    private fun resolveSportsHomeBubbleClosure(
        bubble: JSONObject,
        task: JSONObject,
        taskStatus: String
    ): SportsHomeBubbleClosure {
        if (taskStatus != "WAIT_COMPLETE") {
            return SportsHomeBubbleClosure.SUPPORTED
        }
        if (isSportsHomeCommercialAdBubble(bubble, task)) {
            return SportsHomeBubbleClosure.COMMERCIAL_AD_CONTEXT_REQUIRED
        }

        val taskType = task.optString("taskType", "")
        val taskAction = task.optString("taskAction", "JUMP").ifBlank { "JUMP" }
        val isAdTask = taskType.equals("AD_TASK", ignoreCase = true) || task.optBoolean("adTask", false)
        if (taskType.equals("SETTLEMENT", ignoreCase = true)) {
            return SportsHomeBubbleClosure.SETTLEMENT_NO_CLOSURE
        }
        if (task.optBoolean("needSignUp", false)) {
            return SportsHomeBubbleClosure.SIGNUP_REQUIRED
        }
        if (taskAction.equals("SHOW_AD", ignoreCase = true)) {
            return if (isAdTask && resolveSportsPanelAdTaskBizId(task).isNotBlank()) {
                SportsHomeBubbleClosure.SUPPORTED
            } else {
                SportsHomeBubbleClosure.AD_BIZ_ID_MISSING
            }
        }
        if (!taskAction.equals("JUMP", ignoreCase = true)) {
            return SportsHomeBubbleClosure.UNKNOWN_ACTION
        }
        return if (isAdTask && resolveSportsPanelAdTaskBizId(task).isBlank()) {
            SportsHomeBubbleClosure.AD_BIZ_ID_MISSING
        } else {
            SportsHomeBubbleClosure.SUPPORTED
        }
    }

    private fun receiveSportsHomeRewardCandidates(
        scanResult: SportsHomeRewardScanResult,
        handledRecordIds: MutableSet<String>
    ): Boolean {
        var receivedAny = false
        for (candidate in scanResult.candidates.values) {
            if (candidate.recordId in handledRecordIds ||
                isSportsHomeBubbleRewardReceivedToday(candidate.recordId)
            ) {
                Log.sports(
                    "运动首页任务[跳过已领取奖励：${candidate.sourceName}，taskId=${candidate.taskId}，recordId=${candidate.recordId}]"
                )
                continue
            }

            val response = JSONObject(AntSportsRpcCall.pickBubbleTaskEnergy(candidate.recordId, false))
            if (isSportsRpcSuccess(response)) {
                receivedAny = true
                handledRecordIds.add(candidate.recordId)
                markSportsHomeBubbleRewardReceivedToday(candidate.recordId)
                candidate.completedTaskId?.let(::markSportsHomeBubbleDoneToday)
                val dataObj = unwrapSportsRpcPayload(response).optJSONObject("data")
                val changeAmount =
                    dataObj?.optString("changeAmount", candidate.coinAmount.toString()) ?: candidate.coinAmount.toString()
                val balance = dataObj?.optString("balance", "") ?: ""
                Log.sports(
                    "运动首页任务[领取奖励：${candidate.sourceName}，taskId=${candidate.taskId}，recordId=${candidate.recordId}，coin=$changeAmount，balance=${balance.ifBlank { "unknown" }}]"
                )
                continue
            }

            val errorCode = extractSportsRpcErrorCode(response)
            val errorMsg = extractSportsRpcErrorMessage(response)
            if (classifySportsTaskFailure(response) == TaskRpcFailureType.TERMINAL_DONE) {
                handledRecordIds.add(candidate.recordId)
                markSportsHomeBubbleRewardReceivedToday(candidate.recordId)
                candidate.completedTaskId?.let(::markSportsHomeBubbleDoneToday)
                Log.sports(
                    "运动首页任务[奖励已处于终态：${candidate.sourceName}，taskId=${candidate.taskId}，recordId=${candidate.recordId}，code=${errorCode.ifEmpty { "UNKNOWN" }}，msg=$errorMsg]"
                )
                continue
            }

            Log.error(
                TAG,
                "运动首页任务[领取奖励失败：${candidate.sourceName}，taskId=${candidate.taskId}，recordId=${candidate.recordId}，code=${errorCode.ifEmpty { "UNKNOWN" }}，msg=$errorMsg] raw=$response"
            )
        }
        return receivedAny
    }

    private fun collectClubBubbleRewards(clubHomeSnapshot: JSONObject) {
        collectClubBubbleRewardsFromRoom(clubHomeSnapshot.optJSONObject("mainRoom"))
        if (hasReachedTrainFriendZeroCoinLimit()) {
            return
        }
        val roomList = clubHomeSnapshot.optJSONArray("roomList") ?: return
        for (i in 0 until roomList.length()) {
            val room = roomList.optJSONObject(i)
            collectClubBubbleRewardsFromRoom(room)
            if (hasReachedTrainFriendZeroCoinLimit()) {
                return
            }
        }
    }

    private fun queryClubHomeForTraining(): JSONObject? {
        val clubHomeData = JSONObject(AntSportsRpcCall.queryClubHome())
        if (!isSportsRpcSuccess(clubHomeData)) {
            val errorCode = extractSportsRpcErrorCode(clubHomeData)
            val errorMsg = extractSportsRpcErrorMessage(clubHomeData)
            Log.error(
                TAG,
                "训练好友主页快照查询失败[code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$clubHomeData"
            )
            return null
        }
        return clubHomeData
    }

    private fun findNextTrainTarget(
        clubHomeData: JSONObject,
        skippedOriginBossIds: MutableSet<String>
    ): SportsTrainTarget? {
        val mainRoomTarget = findTrainTargetInRoom(
            clubHomeData.optJSONObject("mainRoom"),
            skippedOriginBossIds
        )
        if (mainRoomTarget != null) {
            return mainRoomTarget
        }

        val roomList = clubHomeData.optJSONArray("roomList") ?: return null
        for (i in 0 until roomList.length()) {
            val room = roomList.optJSONObject(i) ?: continue
            val target = findTrainTargetInRoom(room, skippedOriginBossIds)
            if (target != null) {
                return target
            }
        }
        return null
    }

    private fun findTrainTargetInRoom(
        room: JSONObject?,
        skippedOriginBossIds: MutableSet<String>
    ): SportsTrainTarget? {
        val memberList = room?.optJSONArray("memberList") ?: return null
        for (j in 0 until memberList.length()) {
            val member = memberList.optJSONObject(j) ?: continue
            val trainInfo = member.optJSONObject("trainInfo") ?: continue
            if (trainInfo.optBoolean("training", false)) {
                continue
            }

            val memberId = member.optString("memberId", "")
            val originBossId = member.optString("originBossId", "")
            if (memberId.isBlank() || originBossId.isBlank()) {
                continue
            }
            if (originBossId in skippedOriginBossIds) {
                continue
            }
            if (FriendGuard.shouldSkipFriend(originBossId, TAG, "训练好友")) {
                skippedOriginBossIds.add(originBossId)
                continue
            }
            val userName = UserMap.getMaskName(originBossId) ?: originBossId
            return SportsTrainTarget(
                memberId = memberId,
                originBossId = originBossId,
                userName = userName
            )
        }
        return null
    }

    private fun queryBestTrainItemSelection(): SportsTrainItemSelection? {
        val responseJson = JSONObject(AntSportsRpcCall.queryTrainItem())
        if (!isSportsRpcSuccess(responseJson)) {
            val errorCode = extractSportsRpcErrorCode(responseJson)
            val errorMsg = extractSportsRpcErrorMessage(responseJson)
            Log.error(
                TAG,
                "训练好友[queryTrainItem失败][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$responseJson"
            )
            return null
        }

        val bizId = responseJson.optString("bizId", "")
        val taskId = responseJson.optJSONObject("taskDetail")?.optString("taskId", "").orEmpty()
        val trainItemList = responseJson.optJSONArray("trainItemList")
        if (bizId.isBlank() || trainItemList == null || trainItemList.length() == 0) {
            Log.error(TAG, "训练好友[queryTrainItem缺少bizId或trainItemList] raw=$responseJson")
            return null
        }

        var bestItem: JSONObject? = null
        var bestProduction = -1
        for (i in 0 until trainItemList.length()) {
            val item = trainItemList.optJSONObject(i) ?: continue
            val production = item.optInt("production", 0)
            if (production > bestProduction) {
                bestProduction = production
                bestItem = item
            }
        }

        val selected = bestItem ?: return null
        return SportsTrainItemSelection(
            bizId = bizId,
            itemType = selected.optString("itemType", ""),
            itemName = selected.optString("name", ""),
            taskId = taskId
        ).takeIf { it.itemType.isNotBlank() && it.itemName.isNotBlank() }
    }

    private fun shouldSkipTrainTargetAfterFailure(result: JSONObject, errorCode: String, errorMsg: String): Boolean {
        return classifySportsTaskFailure(result) in setOf(
            TaskRpcFailureType.TERMINAL_DONE,
            TaskRpcFailureType.BUSINESS_LIMIT,
            TaskRpcFailureType.NON_RETRYABLE_INVALID,
        )
    }

    private fun isSportsRouteBusinessTerminal(errorCode: String): Boolean =
        errorCode in setOf("AE950002", "AE960231")

    private fun sportsEnergyBubbleTask() {
        try {
            val identity = RpcDailyCircuit.captureIdentity()
            var round = 1
            val handledSportsHomeRewardRecordIds = mutableSetOf<String>()
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("运动首页气泡处理已中断")
                if (ApplicationHookConstants.isOffline() || !RpcDailyCircuit.isCurrent(identity)) return
                val jo = JSONObject(AntSportsRpcCall.queryEnergyBubbleModule())
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error(TAG, "queryEnergyBubbleModule fail: $jo")
                    return
                }

                val data = jo.optJSONObject("data") ?: return
                val recBubbleList = buildSportsHomeBubbleCandidates(data)
                if (recBubbleList.length() == 0) return

                var hasCompletedTask = false
                var hasPendingRewardBubble = false
                var receivedRewardThisRound = false
                var rewardScanResult = collectSportsHomeRewardScanResult(recBubbleList)

                for (i in 0 until recBubbleList.length()) {
                    val bubble = recBubbleList.optJSONObject(i) ?: continue

                    val bubbleType = bubble.optString("bubbleType", "")
                    val sourceName = bubble.optString("simpleSourceName", "运动首页")

                    if (bubbleType == "guide_bubble") {
                        val bubbleId = bubble.optString("id", bubble.optString("channel", ""))
                        val actionType = bubble.optJSONObject("guideAction")?.optString("actionType", "").orEmpty()
                        Log.sports("运动首页任务[引导气泡跳过：$sourceName，id=$bubbleId，action=$actionType]")
                        continue
                    }

                    if (bubbleType == "receive_coin_bubble") {
                        val pendingTaskId = bubble.optString("channel", "")
                        val pendingRecordId = resolveSportsHomeRewardRecordId(bubble, null)
                        val coinAmount = bubble.optInt("coinAmount", 0)
                        if (pendingRecordId == null) {
                            Log.sports("运动首页任务[待领取气泡缺少记录ID：$sourceName，taskId=$pendingTaskId，coin=$coinAmount]")
                        } else if (isSportsHomeBubbleRewardReceivedToday(pendingRecordId)) {
                            Log.sports("运动首页任务[奖励今日已领取：$sourceName，taskId=$pendingTaskId，recordId=$pendingRecordId]")
                        } else {
                            hasPendingRewardBubble = true
                            Log.sports("运动首页任务[待领取气泡：$sourceName，taskId=$pendingTaskId，recordId=$pendingRecordId，coin=$coinAmount]")
                        }
                        continue
                    }

                    if (bubbleType != "task_bubble") {
                        Log.sports("运动首页任务[非任务气泡跳过：$sourceName，bubbleType=${bubbleType.ifBlank { "unknown" }}]")
                        continue
                    }

                    val task = bubble.optJSONObject("task")
                    if (task == null) {
                        Log.sports("运动首页任务[跳过：$sourceName，无task载荷]")
                        continue
                    }

                    val taskId = task.optString("taskId", "")
                    val taskName = task.optString("taskName", sourceName.ifBlank { taskId })
                    if (taskId.isBlank()) {
                        Log.sports("运动首页任务[跳过：$taskName，taskId为空]")
                        continue
                    }

                    val taskStatus = task.optString("taskStatus", "")
                    val closure = resolveSportsHomeBubbleClosure(bubble, task, taskStatus)
                    val isBlacklisted =
                        TaskBlacklist.isTaskInBlacklist(SPORTS_TASK_BLACKLIST_MODULE, taskId)
                    if (isBlacklisted && taskStatus != "WAIT_RECEIVE") {
                        Log.sports("运动首页任务[自动跳过列表(黑名单)：$taskName，taskId=$taskId]")
                        continue
                    }

                    val cooldownFlag = buildSportsHomeBubbleCooldownFlag(taskId)
                    if (Status.hasFlagToday(cooldownFlag) && taskStatus != "WAIT_RECEIVE") {
                        Log.sports("运动首页任务[今日冷却跳过：$taskName，taskId=$taskId]")
                        continue
                    }

                    if (taskStatus == "WAIT_RECEIVE") {
                        val rewardRecordId = resolveSportsHomeRewardRecordId(bubble, task)
                        if (rewardRecordId == null) {
                            Log.sports("运动首页任务[待领取奖励缺少记录ID：$taskName，taskId=$taskId]")
                        } else if (isSportsHomeBubbleRewardReceivedToday(rewardRecordId)) {
                            Log.sports("运动首页任务[奖励今日已领取：$taskName，taskId=$taskId，recordId=$rewardRecordId]")
                        } else {
                            hasPendingRewardBubble = true
                            Log.sports("运动首页任务[待领取奖励：$taskName，taskId=$taskId，recordId=$rewardRecordId]")
                        }
                        continue
                    }
                    if (taskStatus != "WAIT_COMPLETE") {
                        Log.sports("运动首页任务[状态跳过：$taskName，taskId=$taskId，status=$taskStatus]")
                        continue
                    }

                    if (closure != SportsHomeBubbleClosure.SUPPORTED) {
                        blacklistClassifiedSportsTask(taskId, "UNSUPPORTED_NO_CLOSURE")
                        Log.sports("运动首页任务[已加入跳过列表：$taskName，taskId=$taskId，reason=$closure]")
                        continue
                    }

                    if (isSportsHomeBubbleDoneToday(taskId)) {
                        Log.sports("运动首页任务[今日已完成，跳过重复完成：$taskName，taskId=$taskId]")
                        continue
                    }
                    if (isSportsHomeBubbleSubmittedToday(taskId)) {
                        Log.sports("运动首页任务[完成动作已提交，等待服务端状态推进：$taskName，taskId=$taskId]")
                        continue
                    }

                    Log.sports("运动首页任务[直完成开始：$taskName，taskId=$taskId，taskType=${task.optString("taskType", "")}]"
                    )
                    val completion = completeSportsHomeBubbleTask(task, taskId) ?: continue
                    val completeRes = completion.response

                    if (isSportsRpcSuccess(completeRes)) {
                        markSportsHomeBubbleSubmittedToday(taskId)
                        hasCompletedTask = true
                        hasPendingRewardBubble = true
                        val dataObj = unwrapSportsRpcPayload(completeRes).optJSONObject("data")
                        val assetCoinAmount =
                            dataObj?.optInt("assetCoinAmount", task.optInt("prizeAmount", 0))
                                ?: task.optInt("prizeAmount", 0)
                        Log.sports("运动球任务✅[$taskName]#奖励$assetCoinAmount💰，方式=${completion.source}，等待奖励记录确认")
                        continue
                    }

                    val errorCode = extractSportsHomeBubbleErrorCode(completeRes)
                    val errorMsg = extractSportsHomeBubbleErrorMessage(completeRes)
                    val detail = "module=$SPORTS_TASK_BLACKLIST_MODULE taskId=$taskId taskName=$taskName " +
                        "action=${completion.action} rpc=${completion.rpc} " +
                        "code=${errorCode.ifEmpty { "UNKNOWN" }} msg=$errorMsg raw=$completeRes"
                    if (shouldCooldownSportsHomeBubbleTask(completeRes)) {
                        Status.setFlagToday(cooldownFlag)
                        Log.error(
                            TAG,
                            "运动首页任务[$taskName] classification=${classifySportsTaskFailure(completeRes)} decision=STOP_TODAY_OR_CURRENT_CHAIN $detail"
                        )
                    } else {
                        when (classifySportsTaskFailure(completeRes)) {
                            TaskRpcFailureType.TERMINAL_DONE -> {
                                markSportsHomeBubbleDoneToday(taskId)
                                hasCompletedTask = true
                                hasPendingRewardBubble = true
                                Log.sports("运动首页任务[$taskName] classification=TERMINAL_DONE decision=MARK_HANDLED $detail")
                            }
                            TaskRpcFailureType.BUSINESS_LIMIT -> {
                                Log.error(TAG, "运动首页任务[$taskName] classification=BUSINESS_LIMIT decision=STOP_TODAY_OR_CURRENT_CHAIN $detail")
                            }
                            TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> {
                                blacklistClassifiedSportsTask(taskId, errorCode)
                                Log.error(TAG, "运动首页任务[$taskName] classification=UNSUPPORTED_NO_CLOSURE decision=BLACKLIST reason=未抓到稳定完成RPC $detail")
                            }
                            TaskRpcFailureType.NON_RETRYABLE_INVALID -> {
                                blacklistClassifiedSportsTask(taskId, errorCode)
                                Log.error(TAG, "运动首页任务[$taskName] classification=NON_RETRYABLE_INVALID decision=BLACKLIST $detail")
                            }
                            TaskRpcFailureType.RETRYABLE_RPC -> {
                                Log.error(TAG, "运动首页任务[$taskName] classification=RETRYABLE_RPC decision=RETRY_LATER $detail")
                            }
                            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW -> {
                                Log.error(TAG, "运动首页任务[$taskName] classification=UNKNOWN_NEEDS_REVIEW decision=LOG_ONLY $detail")
                            }
                        }
                    }
                }

                if (hasCompletedTask || hasPendingRewardBubble) {
                    if (hasCompletedTask) {
                        val refreshedRewardScanResult = querySportsHomeRewardScanResult(
                            countMissingRecordId = true
                        )
                        if (refreshedRewardScanResult != null) {
                            rewardScanResult = mergeSportsHomeRewardScanResults(rewardScanResult, refreshedRewardScanResult)
                        } else {
                            rewardScanResult.missingRecordIdCount++
                        }
                    }

                    val receivedByRecordId = receiveSportsHomeRewardCandidates(
                        rewardScanResult,
                        handledSportsHomeRewardRecordIds
                    )
                    if (receivedByRecordId) {
                        receivedRewardThisRound = true
                    }
                    if (!receivedByRecordId && hasCompletedTask &&
                        (rewardScanResult.missingRecordIdCount > 0 || rewardScanResult.candidates.isEmpty())
                    ) {
                        Log.sports(
                            "运动首页任务[完成动作已提交，等待服务端奖励记录：knownRecordIds=${rewardScanResult.candidates.size}，missingRecordIds=${rewardScanResult.missingRecordIdCount}]"
                        )
                    }
                } else if (round == 1) {
                    Log.sports("未完成任何任务，跳过领取能量球")
                }

                if (!hasCompletedTask && !receivedRewardThisRound) {
                    break
                }
                round++
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is kotlinx.coroutines.CancellationException) throw t
            Log.printStackTrace(TAG, "sportsEnergyBubbleTask err:", t)
        }
    }

    /**
     * @brief 运动签到：先 query 再 signIn
     */
    private fun sportsCheckIn() {
        if (
            TaskBlacklist.isTaskInBlacklist(SPORTS_TASK_BLACKLIST_MODULE, SPORTS_CHECK_IN_TITLE) ||
            TaskBlacklist.isTaskInBlacklist(SPORTS_TASK_BLACKLIST_MODULE, SPORTS_DOLPHIN_ACTIVITY_TITLE)
        ) {
            Log.sports("运动签到[自动跳过列表(黑名单)]")
            return
        }
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_CHECK_IN_HANDLED_TODAY)) {
            Log.sports("运动签到今日已处理，跳过重复触发")
            return
        }

        try {
            val queryJo = JSONObject(AntSportsRpcCall.signInCoinTask("query"))
            if (!isSportsRpcSuccess(queryJo)) {
                handleSportsCheckInFailure("查询签到状态", queryJo)
                return
            }

            val data = queryJo.optJSONObject("data")
            if (data == null) {
                Log.error(TAG, "运动签到查询返回缺少 data：$queryJo")
                return
            }

            val isSigned = data.optBoolean("signed", false)
            if (isSigned) {
                Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_CHECK_IN_HANDLED_TODAY)
                Log.sports("运动签到今日已签到")
                return
            }

            val signConfigList = data.optJSONArray("signConfigList")
            if (signConfigList == null) {
                Log.error(TAG, "运动签到查询返回缺少 signConfigList：$queryJo")
                return
            }

            var foundToday = false
            for (i in 0 until signConfigList.length()) {
                val configItem = signConfigList.optJSONObject(i) ?: continue
                val toDay = configItem.optBoolean("toDay", false)
                val itemSigned = configItem.optBoolean("signed", false)

                if (toDay) {
                    foundToday = true
                    if (itemSigned) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_CHECK_IN_HANDLED_TODAY)
                        Log.sports("运动签到今日已签到")
                        return
                    }

                    val coinAmount = configItem.optInt("coinAmount", 0)
                    val signJo = JSONObject(AntSportsRpcCall.signInCoinTask("signIn"))
                    if (isSportsRpcSuccess(signJo)) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_CHECK_IN_HANDLED_TODAY)
                        val signData = signJo.optJSONObject("data") ?: JSONObject()
                        val subscribeConfig = signData.optJSONObject("subscribeConfig") ?: JSONObject()
                        val expireDays = subscribeConfig.optString("subscribeExpireDays", "未知")
                        val toast = signData.optString("toast", "")

                        Log.sports(
                            "做任务得能量🎈[签到${expireDays}天|" +
                                coinAmount + "能量，" + toast + "💰]"
                        )
                    } else {
                        handleSportsCheckInFailure("执行签到", signJo)
                    }
                    return
                }
            }

            if (!foundToday) {
                Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_CHECK_IN_HANDLED_TODAY)
                Log.sports("运动签到未找到今日签到配置，今日不再重复触发")
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "sportsCheck_in err", e)
        }
    }

    private fun handleSportsCheckInFailure(stage: String, result: JSONObject) {
        val errorCode = extractSportsRpcErrorCode(result)
        val errorMsg = extractSportsRpcErrorMessage(result)
        val nonRetryable = !isSportsRpcRetryable(result)
        val terminalBusinessError = errorCode == "CAMP_TRIGGER_ERROR" || nonRetryable
        val codeText = errorCode.ifEmpty { "UNKNOWN" }

        if (terminalBusinessError) {
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_CHECK_IN_HANDLED_TODAY)
            Log.sports(
                "运动签到[$stage 业务受限：$codeText - $errorMsg]，今日不再重复触发 raw=$result"
            )
            return
        }

        Log.error(TAG, "运动签到[$stage 失败：$codeText - $errorMsg] raw=$result")
    }

    /**
     * @brief 首页金币收集逻辑
     */
    private fun receiveCoinAsset() {
        if (receiveCoinAssetField.value != true) {
            return
        }
        try {
            val s = AntSportsRpcCall.queryCoinBubbleModule()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                if (!data.has("receiveCoinBubbleList")) return

                val ja = data.getJSONArray("receiveCoinBubbleList")
                for (i in 0 until ja.length()) {
                    jo = ja.getJSONObject(i)
                    val assetId = jo.getString("assetId")
                    val coinAmount = jo.getInt("coinAmount")
                    val res = JSONObject(AntSportsRpcCall.receiveCoinAsset(assetId, coinAmount))
                    if (ResChecker.checkRes(TAG, res)) {
                        Log.sports("收集金币💰[$coinAmount 个]")
                    } else {
                        Log.sports("首页收集金币 $res")
                    }
                }
            } else {
                Log.sports(s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveCoinAsset err:", t)
        }
    }

    // ---------------------------------------------------------------------
    // 新版行走路线（SportsPlay）
    // ---------------------------------------------------------------------

    /**
     * @brief 新版行走路线主流程 主入口
     */
    internal fun walk() {
        try {
            val config = buildRouteConfig()
            val userPathSnapshots = queryUserPathSnapshots() ?: run {
                Log.sports("行走路线🚶🏻‍♂️历史查询失败，使用路线详情")
                linkedMapOf<String, UserPathSnapshot>()
            }
            var lastTerminalJoinRouteKey: String? = null
            var repeatedTerminalJoinCount = 0

            while (true) {
                val userData = queryRouteUserData() ?: return
                val joinedPathId = resolveCurrentJoinedPathId(userData)
                val currentPathData = joinedPathId.takeIf { it.isNotBlank() }?.let { queryPath(it) }
                val currentStep = currentPathData?.optJSONObject("userPathStep")
                val currentStatus = currentStep?.optString("pathCompleteStatus", "").orEmpty()
                val currentRouteTerminal = isRouteTerminal(currentPathData, currentStatus)

                if (currentPathData != null && isActiveRouteStatus(currentStatus)) {
                    when (executeCurrentRouteWalk(currentPathData)) {
                        RouteWalkOutcome.MOVED,
                        RouteWalkOutcome.COMPLETED -> {
                            continue
                        }

                        RouteWalkOutcome.NO_STEPS -> {
                            if (tryReviveRouteSteps(config, currentPathData)) {
                                continue
                            }
                            Log.sports("行走路线🚶🏻‍♂️今日无可用步数，结束本轮路线流程")
                            return
                        }

                        RouteWalkOutcome.STOP -> return
                    }
                }

                val decision = chooseNextRoute(
                    config = config,
                    currentPathData = currentPathData,
                    joinedPathId = joinedPathId,
                    userPathSnapshots = userPathSnapshots,
                )
                if (decision == null) {
                    Log.sports("行走路线🚶🏻‍♂️暂无可继续行走的路线")
                    return
                }

                Log.sports("行走路线🚶🏻‍♂️选择路线[${decision.candidate.name.ifBlank { decision.candidate.pathId }}]#${decision.reason}"
                )
                val shouldGuardTerminalLoop =
                    currentRouteTerminal || !isActiveRouteStatus(currentStatus)
                if (shouldGuardTerminalLoop) {
                    val currentRouteKey = decision.candidate.pathId
                    repeatedTerminalJoinCount = if (lastTerminalJoinRouteKey == currentRouteKey) {
                        repeatedTerminalJoinCount + 1
                    } else {
                        lastTerminalJoinRouteKey = currentRouteKey
                        1
                    }
                    if (repeatedTerminalJoinCount >= 2) {
                        val shouldTryReviveAfterRepeat =
                            isRouteStepUnavailable(currentPathData, currentStep)
                        if (shouldTryReviveAfterRepeat && tryReviveRouteSteps(config, currentPathData)) {
                            repeatedTerminalJoinCount = 0
                            lastTerminalJoinRouteKey = null
                            continue
                        }
                        Log.sports("行走路线🚶🏻‍♂️终态路线重复加入仍未切换[${decision.candidate.name.ifBlank { decision.candidate.pathId }}]，结束本轮以避免无效循环"
                        )
                        return
                    }
                } else {
                    repeatedTerminalJoinCount = 0
                    lastTerminalJoinRouteKey = null
                }
                if (!joinPath(decision.candidate.pathId)) {
                    return
                }
                val joinedPathData = fetchRoutePathData(decision.candidate.pathId) ?: return
                if (joinedPathData.optJSONObject("userPathStep")?.optString("pathId") != decision.candidate.pathId) {
                    Log.error(TAG, "加入后返回不同路线[pathId=${decision.candidate.pathId}] raw=$joinedPathData")
                    return
                }
                when (executeCurrentRouteWalk(joinedPathData)) {
                    RouteWalkOutcome.MOVED, RouteWalkOutcome.COMPLETED -> {
                        repeatedTerminalJoinCount = 0
                        lastTerminalJoinRouteKey = null
                    }
                    RouteWalkOutcome.NO_STEPS -> if (!tryReviveRouteSteps(config, joinedPathData)) return
                    RouteWalkOutcome.STOP -> return
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "walk err:", t)
        }
    }

    /**
     * @brief 新版路线行走一步
     */
    private fun walkGo(
        pathId: String,
        useStepCount: Int,
        pathName: String,
        beforePathData: JSONObject,
    ): RouteWalkOutcome {
        return try {
            val date = Date()
            @SuppressLint("SimpleDateFormat") val sdf = SimpleDateFormat("yyyy-MM-dd")
            val jo = JSONObject(AntSportsRpcCall.walkGo(sdf.format(date), pathId, useStepCount))
            if (isSportsRpcSuccess(jo)) {
                val latestPath = fetchRoutePathData(pathId) ?: return RouteWalkOutcome.STOP
                val latestStep = latestPath.optJSONObject("userPathStep") ?: return RouteWalkOutcome.STOP
                if (latestStep.optString("pathId", "").trim() != pathId) {
                    Log.error(TAG, "walkGo刷新返回不同路线[pathId=$pathId, refreshed=${latestStep.optString("pathId", "")}]")
                    return RouteWalkOutcome.STOP
                }
                if (hasRouteWalkProgress(beforePathData, latestPath) ||
                    latestStep.optString("pathCompleteStatus") == "COMPLETED" &&
                    beforePathData.optJSONObject("userPathStep")?.optString("pathCompleteStatus") != "COMPLETED"
                ) {
                    Log.sports("行走路线🚶🏻‍♂️路线[$pathName]#前进了${useStepCount}步")
                    if (latestStep.optString("pathCompleteStatus") == "COMPLETED") {
                        RouteWalkOutcome.COMPLETED
                    } else {
                        RouteWalkOutcome.MOVED
                    }
                } else {
                    Log.error(TAG, "行走路线前进后未确认步数消耗或路线进展[pathId=$pathId] raw=$jo")
                    RouteWalkOutcome.STOP
                }
            } else {
                val errorCode = extractSportsRpcErrorCode(jo)
                val errorMsg = extractSportsRpcErrorMessage(jo)
                Log.error(
                    TAG,
                    "walkGo失败[pathId=$pathId][useStepCount=$useStepCount][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
                )
                val refreshedPath = fetchRoutePathData(pathId)
                if (isRouteStepUnavailable(refreshedPath, refreshedPath?.optJSONObject("userPathStep"))) {
                    RouteWalkOutcome.NO_STEPS
                } else {
                    RouteWalkOutcome.STOP
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "walkGo err:", t)
            RouteWalkOutcome.STOP
        }
    }

    private fun buildRouteConfig(): RouteConfig {
        val configuredThemeIds = parseRouteIds(if (::walkThemeIds.isInitialized) walkThemeIds.value else null)
        val fallbackThemeId = walkPathThemeId?.takeIf { it.isNotBlank() }
            ?: WalkPathTheme.themeIds[WalkPathTheme.DA_MEI_ZHONG_GUO]
        val themeIds = configuredThemeIds.ifEmpty {
            if (walkPathTheme.value == WalkPathTheme.LOWEST_COMPLETION) emptyList() else listOf(fallbackThemeId)
        }

        val configuredPathIds = parseRouteIds(if (::walkPathIds.isInitialized) walkPathIds.value else null)
        val legacyPathIds = if (::walkCustomPath.isInitialized && walkCustomPath.value == true) {
            parseRouteIds(walkCustomPathId.value)
        } else {
            emptyList()
        }

        return RouteConfig(
            themeIds = themeIds,
            pathIds = configuredPathIds.ifEmpty { legacyPathIds },
            themeLoop = ::walkThemeLoop.isInitialized && walkThemeLoop.value == true,
            routeLoop = ::walkRouteLoop.isInitialized && walkRouteLoop.value == true,
            reviveSteps = ::walkReviveSteps.isInitialized && walkReviveSteps.value == true,
            reviveTask = ::walkReviveTask.isInitialized && walkReviveTask.value == true
        )
    }

    private fun parseRouteIds(rawValue: String?): List<String> {
        return rawValue.orEmpty()
            .split(Regex("[,，;；\\s]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun queryRouteUserData(): JSONObject? {
        val response = JSONObject(AntSportsRpcCall.queryUser())
        if (!isSportsRpcSuccess(response)) {
            Log.error(TAG, "查询路线用户失败: $response")
            return null
        }
        return unwrapSportsRpcPayload(response).optJSONObject("data") ?: run {
            Log.error(TAG, "查询路线用户成功但 data 为空: $response")
            null
        }
    }

    /**
     * 查询本轮可用的用户路线历史。分页不能信任 totalPage，只以实际内容和页号确认结束。
     */
    private fun queryUserPathSnapshots(): LinkedHashMap<String, UserPathSnapshot>? {
        val snapshots = linkedMapOf<String, UserPathSnapshot>()
        var requestPageNo: Int? = null
        while (true) {
            val expectedPageNo = requestPageNo ?: 1
            val response = JSONObject(AntSportsRpcCall.queryUserPathList(requestPageNo))
            if (!isSportsRpcSuccess(response)) {
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️用户路线历史查询失败[page=$expectedPageNo][code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response",
                )
                return null
            }

            val data = unwrapSportsRpcPayload(response).optJSONObject("data")
            val content = data?.optJSONArray("content")
            if (data == null || content == null) {
                Log.error(TAG, "行走路线🚶🏻‍♂️用户路线历史响应缺少 data.content[page=$expectedPageNo] raw=$response")
                return null
            }
            if (data.has("pageNo") && data.optInt("pageNo", expectedPageNo) != expectedPageNo) {
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️用户路线历史页码不匹配[request=$expectedPageNo,response=${data.optInt("pageNo")}]，停止本轮分页",
                )
                break
            }

            for (index in 0 until content.length()) {
                val item = content.optJSONObject(index) ?: continue
                val pathId = item.optString("pathId", "").trim()
                if (pathId.isBlank()) {
                    Log.error(TAG, "行走路线🚶🏻‍♂️用户路线历史项缺少 pathId，跳过 raw=$item")
                    continue
                }
                if (snapshots.containsKey(pathId)) {
                    continue
                }
                snapshots[pathId] = UserPathSnapshot(
                    pathId = pathId,
                    pathCompleteStatus = item.optString("pathCompleteStatus", "").trim(),
                    dayLimit = item.optionalBoolean("dayLimit"),
                    pathOnlineStatus = item.optString("pathOnlineStatus", "").trim().takeIf { it.isNotBlank() },
                    pathProgress = item.optionalInt("pathProgress"),
                    lastGoTime = item.optString("lastGoTime", "").trim().takeIf { it.isNotBlank() },
                )
            }

            if (content.length() == 0 || content.length() < USER_PATH_PAGE_SIZE) {
                break
            }
            requestPageNo = expectedPageNo + 1
        }
        return snapshots
    }

    private fun JSONObject.optionalBoolean(key: String): Boolean? =
        if (!has(key) || isNull(key)) {
            null
        } else {
            opt(key) as? Boolean
        }

    private fun JSONObject.optionalInt(key: String): Int? =
        if (!has(key) || isNull(key)) {
            null
        } else {
            when (val value = opt(key)) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull()
                else -> null
            }
        }

    private fun resolveCurrentJoinedPathId(userData: JSONObject): String {
        return sequenceOf(
            userData.optString("joinedPathId", "").trim(),
            userData.optString("goingPathId", "").trim(),
            userData.optJSONObject("userPathStep")?.optString("pathId", "")?.trim().orEmpty(),
            userData.optJSONObject("path")?.optString("pathId", "")?.trim().orEmpty()
        ).firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    private fun isActiveRouteStatus(status: String): Boolean {
        return status == "JOIN" || status == "NOT_COMPLETED"
    }

    private fun isRouteCompleted(status: String): Boolean {
        return status.equals("COMPLETED", ignoreCase = true)
    }

    private fun isRouteTerminal(pathData: JSONObject?, status: String): Boolean {
        if (isRouteCompleted(status)) {
            return true
        }
        val userPathStep = pathData?.optJSONObject("userPathStep") ?: return false
        if (userPathStep.optInt("pathProgress", 0) >= 100) {
            return true
        }
        val pathStepCount = pathData.optJSONObject("path")?.optInt("pathStepCount", 0) ?: 0
        val forwardStepCount = userPathStep.optInt("forwardStepCount", 0)
        val remainStepCount = userPathStep.optInt("remainStepCount", -1)
        return pathStepCount > 0 &&
            forwardStepCount >= pathStepCount &&
            (userPathStep.optBoolean("dayLimit", false) || remainStepCount <= 0)
    }

    private fun isRouteStepUnavailable(pathData: JSONObject?, userPathStep: JSONObject?): Boolean {
        if (userPathStep == null) {
            return false
        }
        val minGoStepCount =
            pathData?.optJSONObject("path")?.optInt("minGoStepCount", 1)?.coerceAtLeast(1) ?: 1
        val remainStepCount = userPathStep.optInt("remainStepCount", 0)
        return userPathStep.optBoolean("dayLimit", false) || remainStepCount < minGoStepCount
    }

    private fun executeCurrentRouteWalk(pathData: JSONObject): RouteWalkOutcome {
        val userPathStep = pathData.optJSONObject("userPathStep")
        val pathObj = pathData.optJSONObject("path")
        if (userPathStep == null || pathObj == null) {
            Log.error(TAG, "行走路线🚶🏻‍♂️路线详情缺少 userPathStep/path: $pathData")
            return RouteWalkOutcome.STOP
        }

        val pathId = userPathStep.optString("pathId", pathObj.optString("pathId", ""))
        val pathName = userPathStep.optString("pathName", pathObj.optString("name", pathId))
        val minGoStepCount = pathObj.optInt("minGoStepCount", 1).coerceAtLeast(1)
        val remainStepCount = userPathStep.optInt("remainStepCount", 0)
        if (userPathStep.optBoolean("dayLimit", false) || remainStepCount < minGoStepCount) {
            Log.sports("行走路线🚶🏻‍♂️路线[$pathName]今日步数不足[remain=$remainStepCount,min=$minGoStepCount,dayLimit=${userPathStep.optBoolean("dayLimit", false)}]"
            )
            return RouteWalkOutcome.NO_STEPS
        }

        val pathStepCount = pathObj.optInt("pathStepCount", 0)
        val forwardStepCount = userPathStep.optInt("forwardStepCount", 0)
        val needStepCount = if (pathStepCount > 0) {
            val remainToFinish = pathStepCount - (forwardStepCount % pathStepCount)
            remainToFinish.takeIf { it > 0 } ?: pathStepCount
        } else {
            minGoStepCount
        }
        val useStepCount = min(remainStepCount, max(needStepCount, minGoStepCount))
        if (useStepCount < minGoStepCount) {
            return RouteWalkOutcome.NO_STEPS
        }
        return walkGo(pathId, useStepCount, pathName, pathData)
    }

    private fun hasRouteWalkProgress(beforePathData: JSONObject, refreshedPathData: JSONObject): Boolean {
        val beforeStep = beforePathData.optJSONObject("userPathStep") ?: return false
        val refreshedStep = refreshedPathData.optJSONObject("userPathStep") ?: return false
        val beforeForwardStepCount = beforeStep.optionalInt("forwardStepCount")
        val refreshedForwardStepCount = refreshedStep.optionalInt("forwardStepCount")
        if (
            beforeForwardStepCount != null &&
            refreshedForwardStepCount != null &&
            refreshedForwardStepCount > beforeForwardStepCount
        ) {
            return true
        }
        val beforePathProgress = beforeStep.optionalInt("pathProgress")
        val refreshedPathProgress = refreshedStep.optionalInt("pathProgress")
        if (
            beforePathProgress != null &&
            refreshedPathProgress != null &&
            refreshedPathProgress > beforePathProgress
        ) {
            return true
        }
        val beforeRemainStepCount = beforeStep.optionalInt("remainStepCount")
        val refreshedRemainStepCount = refreshedStep.optionalInt("remainStepCount")
        return beforeRemainStepCount != null &&
            refreshedRemainStepCount != null &&
            refreshedRemainStepCount < beforeRemainStepCount
    }

    private fun chooseNextRoute(
        config: RouteConfig,
        currentPathData: JSONObject?,
        joinedPathId: String,
        userPathSnapshots: Map<String, UserPathSnapshot>,
    ): RouteDecision? {
        val currentCandidate = buildRouteCandidateFromPathData(currentPathData)
            ?: joinedPathId.takeIf { it.isNotBlank() }?.let { RouteCandidate(pathId = it) }
        val currentPathId = currentCandidate?.pathId
        val currentStatus = currentPathData?.optJSONObject("userPathStep")?.optString("pathCompleteStatus", "").orEmpty()
        val currentRouteTerminal = isRouteTerminal(currentPathData, currentStatus)

        if (config.routeLoop) {
            currentCandidate?.let {
                return RouteDecision(it, "路线循环")
            }
            return selectConfiguredRoute(config.pathIds, currentPathId, allowCurrentPath = true)
                ?.let { RouteDecision(it, "路线循环显式配置") }
        }

        if (config.pathIds.isNotEmpty()) {
            return selectConfiguredRoute(config.pathIds, currentPathId, allowCurrentPath = false)
                ?.let { RouteDecision(it, "显式配置路线") }
        }

        val currentTheme = currentCandidate?.themeId
        val themes = if (config.themeLoop && !currentTheme.isNullOrBlank() &&
            (config.themeIds.isEmpty() || currentTheme in config.themeIds)
        ) listOf(currentTheme) else config.themeIds
        if (walkPathTheme.value == WalkPathTheme.LOWEST_COMPLETION) {
            return selectThemeRoute(themes, currentPathId, userPathSnapshots = userPathSnapshots)
        }

        findMissingKnowledgeRoute(
            allowedThemes = themes,
            userPathSnapshots = userPathSnapshots,
            excludePathId = currentPathId.takeIf { currentRouteTerminal },
            excludePathName = currentCandidate?.name?.takeIf {
                it.isNotBlank() && currentRouteTerminal
            },
        )?.let { return it }

        selectRecommendedRoute(currentPathData, currentPathId, themes, userPathSnapshots)?.let {
            return RouteDecision(it, "服务端推荐路线未完成优先")
        }

        val historyCandidates = userPathSnapshots.values
            .asSequence()
            .filter { snapshot ->
                snapshot.pathCompleteStatus in setOf("JOIN", "NOT_COMPLETED", "INTERRUPT", "NOT_JOIN") &&
                    snapshot.dayLimit != true &&
                    snapshot.pathOnlineStatus?.equals("ONLINE", ignoreCase = true) != false &&
                    snapshot.pathId != currentPathId
            }
            .mapNotNull { snapshot ->
                val pathData = fetchRoutePathData(snapshot.pathId) ?: return@mapNotNull null
                val candidate = buildRouteCandidateFromPathData(pathData) ?: return@mapNotNull null
                if (candidate.pathId != snapshot.pathId ||
                    !isRouteCandidateActionable(pathData, snapshot)) {
                    return@mapNotNull null
                }
                if (themes.isNotEmpty() && candidate.themeId !in themes) {
                    return@mapNotNull null
                }
                candidate
            }
            .toList()

        val currentThemeId = currentCandidate?.themeId
        if (config.themeLoop && !currentThemeId.isNullOrBlank()) {
            historyCandidates.firstOrNull { it.themeId == currentThemeId }?.let {
                return RouteDecision(it, "主题循环中的已走路线")
            }
        }
        return historyCandidates.firstOrNull()?.let { RouteDecision(it, "用户已走路线未完成优先") }
            ?: selectThemeRoute(themes, currentPathId, preferLeastCompleted = false, userPathSnapshots = userPathSnapshots)
    }

    private fun selectThemeRoute(
        restrictedThemes: List<String>,
        currentPathId: String?,
        preferLeastCompleted: Boolean = true,
        userPathSnapshots: Map<String, UserPathSnapshot>,
    ): RouteDecision? {
        val themes = if (restrictedThemes.isNotEmpty()) restrictedThemes else {
            val response = JSONObject(AntSportsRpcCall.queryThemeList())
            if (!ResChecker.checkRes(TAG, "查询路线主题失败:", response)) return null
            val list = unwrapSportsRpcPayload(response).optJSONObject("data")?.optJSONArray("themeList") ?: return null
            (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("themeId") }
                .filter { it.isNotBlank() }.distinct()
        }
        val candidates = mutableListOf<Pair<RouteCandidate, Int>>()
        for (themeId in themes) {
            if (ApplicationHookConstants.isOffline()) return null
            val world = JSONObject(AntSportsRpcCall.queryWorldMap(themeId))
            if (!ResChecker.checkRes(TAG, "查询主题城市失败:", world)) continue
            val cities = unwrapSportsRpcPayload(world).optJSONObject("data")?.optJSONArray("cityList") ?: continue
            for (i in 0 until cities.length()) {
                if (ApplicationHookConstants.isOffline()) return null
                val city = cities.optJSONObject(i) ?: continue
                val cityId = city.optString("cityId").takeIf { it.isNotBlank() } ?: continue
                val response = JSONObject(AntSportsRpcCall.queryCityPath(cityId))
                if (!ResChecker.checkRes(TAG, "查询城市路线失败:", response)) continue
                val paths = unwrapSportsRpcPayload(response).optJSONObject("data")?.optJSONArray("cityPathList") ?: continue
                for (j in 0 until paths.length()) {
                    val path = paths.optJSONObject(j) ?: continue
                    val pathId = path.optString("pathId")
                    if (pathId.isBlank() || path.optBoolean("locked", true)) continue
                    candidates.add(RouteCandidate(pathId, path.optString("name"), themeId, cityId) to
                        path.optInt("completeCount", 0).coerceAtLeast(0))
                }
            }
        }
        val unique = candidates.distinctBy { it.first.pathId }
        val ordered = if (preferLeastCompleted) unique
            .sortedWith(compareBy<Pair<RouteCandidate, Int>> { it.second }.thenBy { it.first.pathId == currentPathId })
            else unique.sortedBy { it.first.pathId == currentPathId }
        var completedRoute: RouteDecision? = null
        var completedCount = Int.MAX_VALUE
        for ((candidate, count) in ordered) {
            if (ApplicationHookConstants.isOffline()) return null
            val data = fetchRoutePathData(candidate.pathId) ?: continue
            val verified = buildRouteCandidateFromPathData(data) ?: continue
            if (verified.pathId != candidate.pathId) continue
            if (restrictedThemes.isNotEmpty() && !verified.themeId.isNullOrBlank() && verified.themeId !in restrictedThemes) continue
            val step = data.optJSONObject("userPathStep")
            if (userPathSnapshots[verified.pathId]?.pathOnlineStatus?.equals("ONLINE", ignoreCase = true) == false) continue
            if (step?.optBoolean("dayLimit", false) == true) continue
            if (!preferLeastCompleted && isRouteCompleted(verified.status)) {
                if (count < completedCount) {
                    completedCount = count
                    completedRoute = RouteDecision(
                        verified.copy(name = verified.name.ifBlank { candidate.name }, themeId = verified.themeId ?: candidate.themeId,
                            cityId = verified.cityId ?: candidate.cityId),
                        "未完成路线已耗尽，复走低完成次数路线，当前${count}次",
                    )
                }
                continue
            }
            if (!preferLeastCompleted && verified.pathId == currentPathId) continue
            if (!isRouteCandidateActionable(data, userPathSnapshots[verified.pathId]) &&
                !(preferLeastCompleted && isRouteCompleted(verified.status))) continue
            return RouteDecision(
                verified.copy(name = verified.name.ifBlank { candidate.name }, themeId = verified.themeId ?: candidate.themeId,
                    cityId = verified.cityId ?: candidate.cityId),
                if (preferLeastCompleted) "优先低完成次数路线，当前${count}次" else "主题内可加入路线",
            )
        }
        return completedRoute
    }

    private fun selectConfiguredRoute(
        pathIds: List<String>,
        currentPathId: String?,
        allowCurrentPath: Boolean,
    ): RouteCandidate? {
        for (pathId in pathIds) {
            if (!allowCurrentPath && pathId == currentPathId) {
                continue
            }
            val candidate = queryRouteCandidateByPathId(pathId) ?: continue
            if (candidate.pathId == pathId) {
                return candidate
            }
        }
        return null
    }

    private fun queryRouteCandidateByPathId(pathId: String): RouteCandidate? {
        return buildRouteCandidateFromPathData(fetchRoutePathData(pathId))
    }

    private fun buildRouteCandidateFromPathData(pathData: JSONObject?): RouteCandidate? {
        if (pathData == null) return null
        val pathObj = pathData.optJSONObject("path")
        val userPathStep = pathData.optJSONObject("userPathStep")
        val pathId = userPathStep?.optString("pathId", "")
            ?.takeIf { it.isNotBlank() }
            ?: pathObj?.optString("pathId", "").orEmpty()
        if (pathId.isBlank()) return null
        return RouteCandidate(
            pathId = pathId,
            name = userPathStep?.optString("pathName", "")
                ?.takeIf { it.isNotBlank() }
                ?: pathObj?.optString("name", "").orEmpty(),
            themeId = pathObj?.optString("themeId", "")?.takeIf { it.isNotBlank() },
            cityId = pathObj?.optString("cityId", "")?.takeIf { it.isNotBlank() },
            status = userPathStep?.optString("pathCompleteStatus", "").orEmpty()
        )
    }

    private fun isRouteCandidateActionable(pathData: JSONObject, snapshot: UserPathSnapshot? = null): Boolean {
        if (ApplicationHookConstants.isOffline() ||
            snapshot?.pathOnlineStatus?.equals("ONLINE", ignoreCase = true) == false) return false
        val userPathStep = pathData.optJSONObject("userPathStep") ?: return false
        if (userPathStep.optBoolean("dayLimit", false)) return false
        val status = userPathStep.optString("pathCompleteStatus", "")
        return status == "NOT_JOIN" || status == "INTERRUPT" || (
            isActiveRouteStatus(status) &&
                !isRouteStepUnavailable(pathData, userPathStep)
            )
    }

    private fun selectRecommendedRoute(
        currentPathData: JSONObject?,
        currentPathId: String?,
        allowedThemes: List<String>,
        userPathSnapshots: Map<String, UserPathSnapshot>,
    ): RouteCandidate? {
        val recommendPath = currentPathData?.optJSONObject("recommendPath")
        val recommendPathId = recommendPath?.optString("pathId", "")?.trim().orEmpty()
        if (recommendPathId.isNotBlank() && recommendPathId != currentPathId) {
            val pathData = fetchRoutePathData(recommendPathId)
            val candidate = pathData?.let(::buildRouteCandidateFromPathData)
            if (
                candidate != null &&
                candidate.pathId == recommendPathId &&
                !isRouteCompleted(candidate.status) &&
                (allowedThemes.isEmpty() || candidate.themeId in allowedThemes) &&
                isRouteCandidateActionable(pathData, userPathSnapshots[candidate.pathId])
            ) {
                return candidate.copy(
                    name = candidate.name.ifBlank { recommendPath?.optString("name", recommendPathId) ?: recommendPathId },
                    themeId = candidate.themeId ?: recommendPath?.optString("themeId", "")?.takeIf { it.isNotBlank() },
                    cityId = candidate.cityId ?: recommendPath?.optString("cityId", "")?.takeIf { it.isNotBlank() },
                )
            }
        }
        // 路线完成后 queryPath 的 recommendPath 会指向自身或缺失，回退到真实页面的推荐列表接口选下一条未加入路线
        return selectRecommendPathListRoute(currentPathId, allowedThemes, userPathSnapshots)
    }

    /**
     * 通过推荐列表接口选取未加入的新路线，返回第一条可加入候选。
     */
    private fun selectRecommendPathListRoute(
        currentPathId: String?,
        allowedThemes: List<String>,
        userPathSnapshots: Map<String, UserPathSnapshot>,
    ): RouteCandidate? {
        if (currentPathId.isNullOrBlank()) {
            return null
        }
        val recommendList = try {
            val response = JSONObject(AntSportsRpcCall.queryRecommendPathList(currentPathId))
            if (!isSportsRpcSuccess(response)) {
                Log.error(TAG, "queryRecommendPathList 请求失败: $response")
                return null
            }
            response.optJSONObject("data")?.optJSONArray("recommendPathList") ?: return null
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
            return null
        }
        for (index in 0 until recommendList.length()) {
            val item = recommendList.optJSONObject(index) ?: continue
            val pathId = item.optString("pathId", "").trim()
            if (pathId.isBlank() || pathId == currentPathId) {
                continue
            }
            val pathData = fetchRoutePathData(pathId) ?: continue
            val candidate = buildRouteCandidateFromPathData(pathData) ?: continue
            if (candidate.pathId != pathId || isRouteCompleted(candidate.status) ||
                allowedThemes.isNotEmpty() && candidate.themeId !in allowedThemes ||
                !isRouteCandidateActionable(pathData, userPathSnapshots[pathId])) continue
            return candidate.copy(name = candidate.name.ifBlank { item.optString("name", pathId) })
        }
        return null
    }

    private fun findMissingKnowledgeRoute(
        allowedThemes: List<String>,
        userPathSnapshots: Map<String, UserPathSnapshot>,
        excludePathId: String? = null,
        excludePathName: String? = null,
    ): RouteDecision? {
        val cityList = queryRouteKnowledgeCities()
        for (city in cityList) {
            if (city.cityId.isBlank() || city.total <= 0 || city.received >= city.total ||
                allowedThemes.isNotEmpty() && city.themeId != null && city.themeId !in allowedThemes) {
                continue
            }
            val knowledgeEntries = queryRouteKnowledgeEntries(city.cityId) ?: continue
            val pendingKnowledge = knowledgeEntries.filter {
                it.status.equals("NOT_RECEIVE", ignoreCase = true)
            }
            if (pendingKnowledge.isEmpty()) {
                continue
            }

            val cityPathCandidates = collectCityPathCandidates(city)
            for (knowledge in pendingKnowledge) {
                if (knowledge.pathId.isBlank() || knowledge.knowledgeId.isBlank()) {
                    Log.sports("行走路线📍城市见闻缺少稳定路线或见闻标识，保留后续查询[cityId=${city.cityId}]")
                    continue
                }

                val pathData = fetchRoutePathData(knowledge.pathId) ?: continue
                val path = buildRouteCandidateFromPathData(pathData) ?: continue
                if (path.pathId != knowledge.pathId || path.cityId != city.cityId) {
                    Log.sports("行走路线📍城市见闻路线身份不匹配，停止当前候选[pathId=${knowledge.pathId}, cityId=${city.cityId}]")
                    continue
                }
                if (city.themeId != null && path.themeId != city.themeId) {
                    Log.sports("行走路线📍城市见闻主题身份不匹配，停止当前候选[pathId=${knowledge.pathId}, themeId=${city.themeId}]")
                    continue
                }

                if (allowedThemes.isNotEmpty() && path.themeId !in allowedThemes) continue
                if (userPathSnapshots[path.pathId]?.pathOnlineStatus?.equals("ONLINE", ignoreCase = true) == false) continue
                if (receiveRouteKnowledgeEventIfAvailable(pathData, knowledge)) {
                    continue
                }
                if (isRouteCompleted(path.status) || !isRouteCandidateActionable(pathData, userPathSnapshots[path.pathId])) {
                    continue
                }

                val cityPathCandidate = cityPathCandidates[path.pathId]
                val candidate = path.copy(
                    name = path.name.ifBlank { cityPathCandidate?.name.orEmpty().ifBlank { knowledge.pathId } },
                    themeId = path.themeId ?: cityPathCandidate?.themeId ?: city.themeId,
                    cityId = path.cityId ?: cityPathCandidate?.cityId ?: city.cityId,
                )
                if (
                    (!excludePathId.isNullOrBlank() && candidate.pathId == excludePathId) ||
                    (!excludePathName.isNullOrBlank() &&
                        candidate.name.isNotBlank() &&
                        candidate.name == excludePathName)
                ) {
                    continue
                }
                Log.sports(
                    "行走路线📍城市见闻优先[${city.cityName.ifBlank { city.cityId }}:${city.received}/${city.total} status=${city.status.ifBlank { "UNKNOWN" }}]" +
                        " -> [${candidate.name.ifBlank { candidate.pathId }}]#待收见闻[${knowledge.name.ifBlank { knowledge.knowledgeId }}]"
                )
                return RouteDecision(
                    candidate,
                    "城市见闻未完成[${city.cityName.ifBlank { city.cityId }}:${city.received}/${city.total}]#待收见闻[${knowledge.name.ifBlank { knowledge.knowledgeId }}]"
                )
            }
        }
        return null
    }

    private fun receiveRouteKnowledgeEventIfAvailable(
        pathData: JSONObject,
        knowledge: RouteKnowledgeEntry,
    ): Boolean {
        val eventBillNo = findRouteKnowledgeEventBillNo(pathData, knowledge.knowledgeId)
        if (eventBillNo.isBlank()) {
            Log.sports("行走路线📍城市见闻当前路线未返回同对象 eventBillNo，保留加入或行走闭环[pathId=${knowledge.pathId}, knowledgeId=${knowledge.knowledgeId}]")
            return false
        }
        receiveEvent(knowledge.pathId, eventBillNo)
        return true
    }

    private fun collectCityPathCandidates(city: RouteKnowledgeCity): Map<String, RouteCandidate> {
        val cityPathData = queryCityPath(city.cityId) ?: return emptyMap()
        val cityPathList = cityPathData.optJSONArray("cityPathList") ?: return emptyMap()
        val candidates = linkedMapOf<String, RouteCandidate>()
        for (index in 0 until cityPathList.length()) {
            val cityPath = cityPathList.optJSONObject(index) ?: continue
            val pathId = cityPath.optString("pathId", "").trim()
            if (pathId.isBlank() || candidates.containsKey(pathId)) {
                continue
            }
            candidates[pathId] = RouteCandidate(
                pathId = pathId,
                name = cityPath.optString("name", cityPath.optString("pathName", pathId)),
                themeId = cityPath.optString("themeId", "")
                    .ifBlank { city.themeId.orEmpty() }
                    .takeIf { it.isNotBlank() },
                cityId = cityPath.optString("cityId", city.cityId).ifBlank { city.cityId },
                status = cityPath.optString("pathCompleteStatus", "")
            )
        }
        return candidates
    }

    private fun queryCityPath(cityId: String): JSONObject? {
        return try {
            val response = JSONObject(AntSportsRpcCall.queryCityPath(cityId))
            if (!isSportsRpcSuccess(response)) {
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️查询城市路线失败[cityId=$cityId][code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response"
                )
                null
            } else {
                unwrapSportsRpcPayload(response).optJSONObject("data") ?: run {
                    Log.sports("行走路线🚶🏻‍♂️查询城市路线成功但 data 为空，继续使用路线详情确认[cityId=$cityId]")
                    null
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryCityPath err", t)
            null
        }
    }

    private fun findRouteKnowledgeEventBillNo(pathData: JSONObject, knowledgeId: String): String {
        for (knowledge in routeKnowledgeEvents(pathData)) {
            if (knowledge.optString("knowledgeId", "").trim() != knowledgeId) {
                continue
            }
            return knowledge.optString("eventBillNo", "").trim()
        }
        return ""
    }

    private fun queryRouteKnowledgeEntries(cityId: String): List<RouteKnowledgeEntry>? {
        return try {
            val response = JSONObject(AntSportsRpcCall.queryCityKnowledgeDetail(cityId))
            if (!isSportsRpcSuccess(response)) {
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️查询城市见闻详情失败[cityId=$cityId][code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response"
                )
                null
            } else {
                val knowledgeList = unwrapSportsRpcPayload(response)
                    .optJSONObject("data")
                    ?.optJSONArray("cityKnowledgeList")
                if (knowledgeList == null) {
                    Log.error(TAG, "行走路线🚶🏻‍♂️查询城市见闻详情成功但 cityKnowledgeList 为空[cityId=$cityId] raw=$response")
                    null
                } else {
                    buildList {
                        for (i in 0 until knowledgeList.length()) {
                            val knowledge = knowledgeList.optJSONObject(i) ?: continue
                            add(
                                RouteKnowledgeEntry(
                                    knowledgeId = knowledge.optString("knowledgeId", ""),
                                    pathId = knowledge.optString("pathId", ""),
                                    name = knowledge.optString("name", ""),
                                    status = knowledge.optString("status", "")
                                )
                            )
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryRouteKnowledgeEntries err", t)
            null
        }
    }

    private fun queryRouteKnowledgeCities(): List<RouteKnowledgeCity> {
        val citiesById = linkedMapOf<String, RouteKnowledgeCity>()
        queryRouteMedalKnowledgeCities()?.forEach { city ->
            citiesById[city.cityId] = city
        }
        queryRouteLegacyKnowledgeCities()?.forEach { summaryCity ->
            val medalCity = citiesById[summaryCity.cityId]
            citiesById[summaryCity.cityId] = summaryCity.copy(
                themeId = summaryCity.themeId ?: medalCity?.themeId,
            )
        }
        return citiesById.values.toList()
    }

    private fun queryRouteMedalKnowledgeCities(): List<RouteKnowledgeCity>? {
        return try {
            val response = JSONObject(AntSportsRpcCall.queryMedalDetail())
            if (!isSportsRpcSuccess(response)) {
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️查询城市勋章详情失败[code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response"
                )
                null
            } else {
                val medals = unwrapSportsRpcPayload(response)
                    .optJSONObject("data")
                    ?.optJSONArray("medals") ?: return null
                val result = mutableListOf<RouteKnowledgeCity>()
                for (i in 0 until medals.length()) {
                    val medal = medals.optJSONObject(i) ?: continue
                    val cityId = medal.optString("cityId", "")
                    if (cityId.isBlank()) continue
                    val lockNum = medal.optInt("lockNum", 0).coerceAtLeast(0)
                    val unlockNum = medal.optInt("unlockNum", 0).coerceAtLeast(0)
                    val total = lockNum + unlockNum
                    result.add(
                        RouteKnowledgeCity(
                            cityId = cityId,
                            cityName = medal.optString("cityName", cityId),
                            total = total,
                            received = unlockNum.coerceAtMost(total),
                            status = medal.optString("status", ""),
                            themeId = medal.optString("themeId", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
                result
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryRouteMedalKnowledgeCities err", t)
            null
        }
    }

    private fun queryRouteLegacyKnowledgeCities(): List<RouteKnowledgeCity>? {
        return try {
            val summary = JSONObject(AntSportsRpcCall.queryCityKnowledgeSummary())
            if (!isSportsRpcSuccess(summary)) {
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️查询城市见闻汇总失败[code=${extractSportsRpcErrorCode(summary).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(summary)}] raw=$summary"
                )
                null
            } else {
                val cityList = unwrapSportsRpcPayload(summary)
                    .optJSONObject("data")
                    ?.optJSONArray("cityKnowledgeSummaryList") ?: return null
                val result = mutableListOf<RouteKnowledgeCity>()
                for (i in 0 until cityList.length()) {
                    val city = cityList.optJSONObject(i) ?: continue
                    val cityId = city.optString("cityId", "")
                    if (cityId.isBlank()) continue
                    result.add(
                        RouteKnowledgeCity(
                            cityId = cityId,
                            cityName = city.optString("cityName", cityId),
                            total = city.optInt("totalKnowledgeCount", 0).coerceAtLeast(0),
                            received = city.optInt("receiveKnowledgeCount", 0).coerceAtLeast(0),
                            status = city.optString("status", "")
                        )
                    )
                }
                result
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryRouteLegacyKnowledgeCities err", t)
            null
        }
    }

    private fun tryReviveRouteSteps(config: RouteConfig, currentPathData: JSONObject? = null): Boolean {
        if (!config.reviveSteps) {
            Log.sports("行走路线复活步数已关闭")
            return false
        }
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_ROUTE_REVIVE_TRIED)) {
            Log.sports("行走路线复活步数今日已尝试且不可继续，跳过")
            return false
        }

        val beforePathData = currentPathData ?: return false
        val beforePathStep = beforePathData.optJSONObject("userPathStep") ?: return false
        val pathObj = beforePathData.optJSONObject("path")
        val pathId = beforePathStep.optString("pathId", pathObj?.optString("pathId", "").orEmpty())
            .trim()
            .takeIf { it.isNotBlank() }
            ?: return false
        val beforeCanReviveStepCount = beforePathStep.optionalInt("canReviveStepCount")

        if (beforeCanReviveStepCount != null && beforeCanReviveStepCount > 0) {
            val beforeReviveData = queryRouteReviveData()
            val response = JSONObject(AntSportsRpcCall.reviveSteps())
            if (!isSportsRpcSuccess(response)) {
                val errorCode = extractSportsRpcErrorCode(response)
                Log.error(
                    TAG,
                    "行走路线复活当前路线步数失败[pathId=$pathId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response",
                )
                return false
            }
            val refreshedReviveData = queryRouteReviveData() ?: return false
            val refreshedPathData = fetchRoutePathData(pathId) ?: return false
            if (
                hasCurrentRouteReviveProgress(
                    beforePathData = beforePathData,
                    beforeCanReviveStepCount = beforeCanReviveStepCount,
                    beforeReviveData = beforeReviveData,
                    refreshedPathData = refreshedPathData,
                    refreshedReviveData = refreshedReviveData,
                )
            ) {
                Log.sports("行走路线复活当前路线步数已由同对象刷新确认[pathId=$pathId]")
                return true
            }
            Log.sports("行走路线复活当前路线步数动作已返回，但同对象刷新未确认进展[pathId=$pathId]，等待下轮查询")
            return false
        }

        if (config.reviveTask && !completeRouteReviveTasks()) {
            return false
        }
        val reviveData = queryRouteReviveData()
        if (reviveData == null) {
            return false
        }

        if (hasUsableRouteReviveSteps(currentPathData, reviveData)) {
            return true
        }

        val remainTimes = reviveData.optionalInt("remainReviveTimes")
        if (remainTimes != null && remainTimes <= 0) {
            Log.sports("行走路线复活次数不足，今日不再重复尝试")
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_ROUTE_REVIVE_TRIED)
            return false
        }

        val candidates = collectReviveCandidates(reviveData)
        if (candidates.isEmpty()) {
            if (reviveData.has("stepRevives") && !reviveData.isNull("stepRevives")) {
                Log.sports("行走路线没有可复活历史步数，今日不再重复尝试")
                Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_ROUTE_REVIVE_TRIED)
            } else {
                Log.sports("行走路线复活明细缺少 stepRevives，保留后续查询机会")
            }
            return false
        }

        var attempted = 0
        for (candidate in candidates) {
            if (remainTimes != null && attempted >= remainTimes) break
            attempted++
            val resp = JSONObject(AntSportsRpcCall.reviveSteps(candidate.date))
            if (!isSportsRpcSuccess(resp)) {
                val errorCode = extractSportsRpcErrorCode(resp)
                Log.error(
                    TAG,
                    "行走路线复活步数失败[date=${candidate.date}, count=${candidate.count}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(resp)}] raw=$resp",
                )
                return false
            }

            val refreshedReviveData = queryRouteReviveData() ?: return false
            val refreshedPathData = fetchRoutePathData(pathId) ?: return false
            if (hasHistoricalReviveProgress(beforePathData, reviveData, refreshedPathData, refreshedReviveData, candidate)) {
                Log.sports("行走路线复活步数已由同对象刷新确认[date=${candidate.date}, count=${candidate.count}]")
                return true
            }
            Log.sports("行走路线复活历史步数动作已返回，但同对象刷新未确认进展[date=${candidate.date}]，等待下轮查询")
            return false
        }

        if (remainTimes != null && attempted >= remainTimes) {
            Log.sports("行走路线复活次数已耗尽，今日不再重复尝试")
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_ROUTE_REVIVE_TRIED)
        }
        return false
    }

    private fun hasUsableRouteReviveSteps(currentPathData: JSONObject?, reviveData: JSONObject): Boolean {
        val reviveRemainStepCount = reviveData.optInt("remainStepCount", 0)
        if (reviveRemainStepCount <= 0 || currentPathData == null) {
            return false
        }

        val currentStep = currentPathData.optJSONObject("userPathStep")
        val pathObj = currentPathData.optJSONObject("path")
        val pathId = currentStep?.optString("pathId", pathObj?.optString("pathId", "").orEmpty())
            ?.takeIf { it.isNotBlank() }
            ?: return false
        val minGoStepCount = pathObj?.optInt("minGoStepCount", 1)?.coerceAtLeast(1) ?: 1
        if (reviveRemainStepCount < minGoStepCount) {
            return false
        }

        val refreshedPathData = fetchRoutePathData(pathId) ?: return false
        val refreshedStep = refreshedPathData.optJSONObject("userPathStep") ?: return false
        val refreshedRemainStepCount = refreshedStep.optInt("remainStepCount", 0)
        val dayLimit = refreshedStep.optBoolean("dayLimit", false)
        if (!dayLimit && refreshedRemainStepCount >= minGoStepCount) {
            Log.sports("行走路线检测到已复活步数[count=$reviveRemainStepCount, routeRemain=$refreshedRemainStepCount]，继续行走"
            )
            return true
        }

        Log.sports("行走路线复活明细存在可用步数但当前路线仍不可行走[reviveRemain=$reviveRemainStepCount, routeRemain=$refreshedRemainStepCount, min=$minGoStepCount, dayLimit=$dayLimit]"
        )
        return false
    }

    private fun hasCurrentRouteReviveProgress(
        beforePathData: JSONObject,
        beforeCanReviveStepCount: Int,
        beforeReviveData: JSONObject?,
        refreshedPathData: JSONObject,
        refreshedReviveData: JSONObject,
    ): Boolean {
        val refreshedStep = refreshedPathData.optJSONObject("userPathStep") ?: return false
        val refreshedCanReviveStepCount = refreshedStep.optionalInt("canReviveStepCount")
        if (refreshedCanReviveStepCount == null || refreshedCanReviveStepCount < beforeCanReviveStepCount) {
            return true
        }
        val beforeRemainStepCount = beforePathData.optJSONObject("userPathStep")?.optionalInt("remainStepCount")
        val refreshedRemainStepCount = refreshedStep.optionalInt("remainStepCount")
        if (beforeRemainStepCount != null && refreshedRemainStepCount != null && refreshedRemainStepCount > beforeRemainStepCount) {
            return true
        }
        val beforeReviveRemainStepCount = beforeReviveData?.optionalInt("remainStepCount")
        val refreshedReviveRemainStepCount = refreshedReviveData.optionalInt("remainStepCount")
        if (
            beforeReviveRemainStepCount != null &&
            refreshedReviveRemainStepCount != null &&
            refreshedReviveRemainStepCount > beforeReviveRemainStepCount
        ) {
            return true
        }
        return isRouteStepUnavailable(beforePathData, beforePathData.optJSONObject("userPathStep")) &&
            !isRouteStepUnavailable(refreshedPathData, refreshedStep)
    }

    private fun hasHistoricalReviveProgress(
        beforePathData: JSONObject,
        beforeReviveData: JSONObject,
        refreshedPathData: JSONObject,
        refreshedReviveData: JSONObject,
        candidate: ReviveCandidate,
    ): Boolean {
        val refreshedCandidates = collectReviveCandidates(refreshedReviveData)
        if (refreshedCandidates.none { it.date == candidate.date }) {
            return true
        }
        val beforeRemainReviveTimes = beforeReviveData.optionalInt("remainReviveTimes")
        val refreshedRemainReviveTimes = refreshedReviveData.optionalInt("remainReviveTimes")
        if (
            beforeRemainReviveTimes != null &&
            refreshedRemainReviveTimes != null &&
            refreshedRemainReviveTimes < beforeRemainReviveTimes
        ) {
            return true
        }
        val beforeReviveRemainStepCount = beforeReviveData.optionalInt("remainStepCount")
        val refreshedReviveRemainStepCount = refreshedReviveData.optionalInt("remainStepCount")
        if (
            beforeReviveRemainStepCount != null &&
            refreshedReviveRemainStepCount != null &&
            refreshedReviveRemainStepCount > beforeReviveRemainStepCount
        ) {
            return true
        }
        val beforePathStep = beforePathData.optJSONObject("userPathStep")
        val refreshedPathStep = refreshedPathData.optJSONObject("userPathStep")
        val beforeRemainStepCount = beforePathStep?.optionalInt("remainStepCount")
        val refreshedRemainStepCount = refreshedPathStep?.optionalInt("remainStepCount")
        if (beforeRemainStepCount != null && refreshedRemainStepCount != null && refreshedRemainStepCount > beforeRemainStepCount) {
            return true
        }
        return beforePathStep != null &&
            refreshedPathStep != null &&
            isRouteStepUnavailable(beforePathData, beforePathStep) &&
            !isRouteStepUnavailable(refreshedPathData, refreshedPathStep)
    }

    private fun completeRouteReviveTasks(): Boolean {
        runCatching {
            val finishStatus = JSONObject(AntSportsRpcCall.queryReviveTaskFinishStatus())
            if (!isSportsRpcSuccess(finishStatus)) {
                Log.error(
                    TAG,
                    "行走路线复活任务状态查询失败[code=${extractSportsRpcErrorCode(finishStatus).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(finishStatus)}] raw=$finishStatus"
                )
            }
        }.onFailure {
            Log.printStackTrace(TAG, "queryReviveTaskFinishStatus err", it)
        }

        val taskListResp = JSONObject(AntSportsRpcCall.queryReviveTaskList())
        if (!isSportsRpcSuccess(taskListResp)) {
            Log.error(
                TAG,
                "行走路线复活任务列表查询失败[code=${extractSportsRpcErrorCode(taskListResp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(taskListResp)}] raw=$taskListResp"
            )
            return true
        }

        val tasks = taskListResp.optJSONObject("data")?.optJSONArray("reviveTaskLists") ?: return true
        for (i in 0 until tasks.length()) {
            val task = tasks.optJSONObject(i) ?: continue
            val taskId = task.optString("taskId", "")
            val taskName = task.optString("taskName", taskId)
            val taskStatus = task.optString("taskStatus", "")
            val taskType = task.optString("taskType", "")
            val taskBizId = task.optJSONObject("bizExtMap")?.optString("bizId", "").orEmpty()
            val isAdTask = task.optBoolean("adTask", false) || taskType == "AD_TASK"
            if (taskId.isBlank() || taskStatus != "WAIT_COMPLETE") {
                continue
            }
            if (task.optBoolean("needSignUp", false)) {
                Log.sports("行走路线复活任务[需要报名，跳过：$taskName，taskId=$taskId]")
                continue
            }
            if (!isAdTask && taskType != "BROWSER") {
                Log.sports("行走路线复活任务[非浏览任务跳过：$taskName，taskId=$taskId，type=$taskType]")
                continue
            }
            if (isAdTask && taskBizId.isBlank()) {
                Log.error(TAG, "行走路线复活任务[广告任务缺少bizId，跳过：$taskName，taskId=$taskId]")
                continue
            }

            val triggerResp = JSONObject(
                AntSportsRpcCall.triggerReviveTask(
                    taskId,
                    taskBizId.takeIf { it.isNotBlank() }
                )
            )
            if (!isSportsRpcSuccess(triggerResp)) {
                Log.error(
                    TAG,
                    "行走路线复活任务触发失败[$taskName][taskId=$taskId][code=${extractSportsRpcErrorCode(triggerResp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(triggerResp)}] raw=$triggerResp"
                )
                continue
            }
            if (isAdTask) {
                val adFinishResp = JSONObject(AntSportsRpcCall.finishAdTask(taskBizId))
                if (isSportsRpcSuccess(adFinishResp)) {
                    Log.sports("行走路线复活广告任务完成[$taskName][taskId=$taskId][bizId=$taskBizId]")
                    refreshRouteReviveTaskFinishStatus(taskName, taskId)
                } else {
                    Log.error(
                        TAG,
                        "行走路线复活广告任务完成失败[$taskName][taskId=$taskId][bizId=$taskBizId][code=${extractSportsRpcErrorCode(adFinishResp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(adFinishResp)}] raw=$adFinishResp"
                    )
                }
                continue
            }
            val completeResp = JSONObject(AntSportsRpcCall.completeReviveTask(taskId))
            if (isSportsRpcSuccess(completeResp)) {
                Log.sports("行走路线复活任务完成[$taskName][taskId=$taskId]")
                refreshRouteReviveTaskFinishStatus(taskName, taskId)
            } else {
                val errorCode = extractSportsRpcErrorCode(completeResp)
                val errorMsg = extractSportsRpcErrorMessage(completeResp)
                if (errorCode == "CAMP_TRIGGER_ERROR") {
                    Log.sports(
                        "行走路线复活任务[$taskName][taskId=$taskId]命中业务止损[$errorCode] $errorMsg，停止本轮路线复活链路并保留后续查询"
                    )
                    return false
                }
                Log.error(
                    TAG,
                    "行走路线复活任务完成失败[$taskName][taskId=$taskId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$completeResp"
                )
            }
        }
        return true
    }

    private fun refreshRouteReviveTaskFinishStatus(taskName: String, taskId: String) {
        runCatching {
            val finishStatus = JSONObject(AntSportsRpcCall.queryReviveTaskFinishStatus())
            if (!isSportsRpcSuccess(finishStatus)) {
                Log.error(
                    TAG,
                    "行走路线复活任务完成状态刷新失败[$taskName][taskId=$taskId][code=${extractSportsRpcErrorCode(finishStatus).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(finishStatus)}] raw=$finishStatus"
                )
                return
            }
            val data = finishStatus.optJSONObject("data")
            if (data?.optBoolean("complete", false) == true) {
                val confirmedTaskId = data.optString("taskId", taskId).ifBlank { taskId }
                Log.sports("行走路线复活任务完成状态已确认[$taskName][taskId=$confirmedTaskId]")
            } else {
                Log.sports("行走路线复活任务完成状态未确认[$taskName][taskId=$taskId]")
            }
        }.onFailure {
            Log.printStackTrace(TAG, "queryReviveTaskFinishStatus err", it)
        }
    }

    private fun queryRouteReviveData(): JSONObject? {
        val resp = JSONObject(AntSportsRpcCall.queryUserReviveStepT2())
        if (!isSportsRpcSuccess(resp)) {
            Log.error(
                TAG,
                "行走路线复活步数明细查询失败[code=${extractSportsRpcErrorCode(resp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(resp)}] raw=$resp"
            )
            return null
        }
        return unwrapSportsRpcPayload(resp).optJSONObject("data")
    }

    private fun collectReviveCandidates(reviveData: JSONObject): List<ReviveCandidate> {
        val result = mutableListOf<ReviveCandidate>()
        val stepRevives = reviveData.optJSONArray("stepRevives") ?: return result
        for (i in 0 until stepRevives.length()) {
            val item = stepRevives.optJSONObject(i) ?: continue
            val date = item.optString("date", "")
            val count = item.optInt("count", 0)
            if (date.isNotBlank() && count > 0) {
                result.add(ReviveCandidate(date, count))
            }
        }
        return result.sortedByDescending { it.count }
    }

    /** 仅查询路线详情；动作后的确认不能复用带领取副作用的路径。 */
    private fun fetchRoutePathData(pathId: String): JSONObject? {
        if (pathId.isBlank()) {
            return null
        }
        try {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            val response = AntSportsRpcCall.queryPath(dateStr, pathId)
            val result = JSONObject(response)

            if (!isSportsRpcSuccess(result)) {
                Log.error(TAG, "queryPath 请求失败: $response")
                return null
            }

            val data = unwrapSportsRpcPayload(result).optJSONObject("data")
            if (data == null) {
                Log.error(TAG, "queryPath 响应成功但 data 节点为空: $response")
                return null
            }
            val responsePathIds =
                listOf(
                    data.optJSONObject("userPathStep")?.optString("pathId").orEmpty().trim(),
                    data.optJSONObject("path")?.optString("pathId").orEmpty().trim(),
                ).filter { it.isNotBlank() }
            if (responsePathIds.isEmpty() || responsePathIds.any { it != pathId }) {
                Log.error(TAG, "queryPath 同对象刷新身份不匹配[requestedPathId=$pathId,responsePathIds=$responsePathIds]")
                return null
            }
            return data
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "fetchRoutePathData 过程中发生崩溃", t)
        }
        return null
    }

    //这里会返回路线详情并处理当前已进入路线上的事件。
    private fun queryPath(pathId: String): JSONObject? {
        val data = fetchRoutePathData(pathId) ?: return null
        val userPath = data.optJSONObject("userPathStep")
        Log.sports("路线: ${userPath?.optString("pathName")}, 进度: ${userPath?.optInt("pathProgress")}%")
        processRouteEvents(pathId, data)
        return data
    }

    private fun processRouteEvents(pathId: String, data: JSONObject?) {
        if (data == null) return

        val boxList = data.optJSONArray("treasureBoxList")
        if (boxList != null && boxList.length() > 0) {
            for (i in 0 until boxList.length()) {
                val box = boxList.optJSONObject(i) ?: continue
                val eventBillNo = box.optString("eventBillNo", "")
                    .ifBlank { box.optString("boxNo", "") }
                if (eventBillNo.isNotBlank()) {
                    receiveEvent(pathId, eventBillNo)
                }
            }
        }

        val processedKnowledgeEventBillNos = mutableSetOf<String>()
        for (knowledge in routeKnowledgeEvents(data)) {
            val eventBillNo = knowledge.optString("eventBillNo", "").trim()
            if (eventBillNo.isNotBlank() && processedKnowledgeEventBillNos.add(eventBillNo)) {
                Log.sports("行走路线📍领取城市见闻[${knowledge.optString("name", knowledge.optString("knowledgeId", eventBillNo))}]"
                )
                receiveEvent(pathId, eventBillNo)
            }
        }
    }

    /**
     * @brief 新版路线开启宝箱并打印奖励
     */
    private fun receiveEvent(pathId: String, eventBillNo: String) {
        try {
            val jo = JSONObject(AntSportsRpcCall.receiveEvent(eventBillNo))
            if (!isSportsRpcSuccess(jo)) {
                val errorCode = extractSportsRpcErrorCode(jo)
                val errorMsg = extractSportsRpcErrorMessage(jo)
                if (!isRouteEventDuplicate(errorCode)) {
                    Log.error(
                        TAG,
                        "行走路线🎁领取事件失败[pathId=$pathId][eventBillNo=$eventBillNo][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
                    )
                    return
                }
            }

            val refreshedPathData = fetchRoutePathData(pathId)
            if (refreshedPathData == null) {
                Log.sports("行走路线🎁事件动作已返回，但路线刷新失败[pathId=$pathId,eventBillNo=$eventBillNo]")
                return
            }
            if (containsRouteEvent(refreshedPathData, eventBillNo)) {
                Log.sports("行走路线🎁事件动作已返回，但同对象仍存在，等待下轮查询[pathId=$pathId,eventBillNo=$eventBillNo]")
                return
            }
            Log.sports("行走路线🎁事件领取已由同对象刷新确认[pathId=$pathId,eventBillNo=$eventBillNo]")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveEvent err:", t)
        }
    }

    private fun containsRouteEvent(pathData: JSONObject, eventBillNo: String): Boolean {
        val treasureBoxes = pathData.optJSONArray("treasureBoxList")
        if (treasureBoxes != null) {
            for (index in 0 until treasureBoxes.length()) {
                val treasureBox = treasureBoxes.optJSONObject(index) ?: continue
                if (
                    treasureBox.optString("eventBillNo", "").trim() == eventBillNo ||
                    treasureBox.optString("boxNo", "").trim() == eventBillNo
                ) {
                    return true
                }
            }
        }
        return routeKnowledgeEvents(pathData).any { knowledge ->
            knowledge.optString("eventBillNo", "").trim() == eventBillNo
        }
    }

    private fun routeKnowledgeEvents(pathData: JSONObject): Sequence<JSONObject> =
        sequence {
            for (listKey in listOf("cityKnowledgeList", "knowledgeList")) {
                val knowledgeList = pathData.optJSONArray(listKey) ?: continue
                for (index in 0 until knowledgeList.length()) {
                    knowledgeList.optJSONObject(index)?.let { yield(it) }
                }
            }
        }

    private fun isRouteEventDuplicate(errorCode: String): Boolean =
        errorCode == "RECEIVE_REWARD_REPEATED"

    /**
     * @brief 加入新版路线
     */
    private fun joinPath(pathId: String): Boolean {
        if (pathId.isBlank()) {
            return false
        }
        try {
            val jo = JSONObject(AntSportsRpcCall.joinPath(pathId))
            if (isSportsRpcSuccess(jo)) {
                Log.sports("行走路线🚶🏻‍♂️加入路线请求成功[pathId=$pathId]，继续提交可用步数并确认进展")
                return true
            } else {
                val errorCode = extractSportsRpcErrorCode(jo)
                val errorMsg = extractSportsRpcErrorMessage(jo)
                if (isSportsRouteBusinessTerminal(errorCode)) {
                    Log.sports("行走路线🚶🏻‍♂️加入路线业务终态[pathId=$pathId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                    )
                    return false
                }
                Log.error(
                    TAG,
                    "行走路线🚶🏻‍♂️加入路线失败[pathId=$pathId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
                )
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "joinPath err:", t)
        }
        return false
    }

    /**
     * @brief 根据配置索引同步更新路线主题 ID
     */
    internal fun getWalkPathThemeIdOnConfig() {
        val index = walkPathTheme.value ?: WalkPathTheme.DA_MEI_ZHONG_GUO
        if (index in 0 until WalkPathTheme.themeIds.size) {
            walkPathThemeId = WalkPathTheme.themeIds[index]
        } else {
            Log.error(TAG, "非法的路线主题索引: $index，已回退至默认主题")
            walkPathThemeId = WalkPathTheme.themeIds[WalkPathTheme.DA_MEI_ZHONG_GUO]
        }
    }

    // ---------------------------------------------------------------------
    // 旧版捐步 & 慈善
    // ---------------------------------------------------------------------



    /**
     * @brief 查询行走步数，并根据条件自动捐步
     */
    internal fun queryWalkStep() {
        try {
            var s = AntSportsRpcCall.queryWalkStep()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val produceQuantity = AntSportsRpcCall.extractWalkStepCount(jo)
                val minExchange = minExchangeCount.value ?: 0
                if (produceQuantity <= 0) {
                    Log.sports("当前暂无可捐步数")
                    return
                }
                if (produceQuantity < minExchange && (latestExchangeTime.isDisabled() || latestExchangeTime.isBeforeCutoff())) {
                    return
                }

                AntSportsRpcCall.walkDonateSignInfo(produceQuantity)
                s = AntSportsRpcCall.donateWalkHome(produceQuantity)
                jo = JSONObject(s)
                if (!jo.optBoolean("isSuccess", false)) {
                    Log.error(TAG, "捐步首页查询失败，保留后续服务端查询 raw=$jo")
                    return
                }

                val walkDonateHomeModel = jo.optJSONObject("walkDonateHomeModel") ?: return
                val walkUserInfoModel = walkDonateHomeModel.optJSONObject("walkUserInfoModel")
                if (isWalkDonationConfirmed(walkUserInfoModel)) {
                    Status.exchangeToday(UserMap.currentUid ?: return)
                    return
                }

                val donateToken = walkDonateHomeModel.optString("donateToken")
                val activityId = walkDonateHomeModel.optJSONObject("walkCharityActivityModel")
                    ?.optString("activityId")
                    .orEmpty()
                if (donateToken.isBlank() || activityId.isBlank()) {
                    Log.sports("捐步兑换缺少 donateToken 或 activityId，跳过")
                    return
                }

                s = AntSportsRpcCall.exchange(activityId, produceQuantity, donateToken)
                jo = JSONObject(s)
                if (jo.optBoolean("isSuccess", false)) {
                    val donateExchangeResultModel = jo.optJSONObject("donateExchangeResultModel")
                    val userCount = donateExchangeResultModel?.optInt("userCount", produceQuantity) ?: produceQuantity
                    val amount = donateExchangeResultModel?.optJSONObject("userAmount")?.optDouble("amount", 0.0) ?: 0.0
                    val refreshedHome = JSONObject(AntSportsRpcCall.donateWalkHome(produceQuantity))
                    val refreshedUserInfo = refreshedHome
                        .takeIf { it.optBoolean("isSuccess", false) }
                        ?.optJSONObject("walkDonateHomeModel")
                        ?.optJSONObject("walkUserInfoModel")
                    if (isWalkDonationConfirmed(refreshedUserInfo)) {
                        Log.sports("捐出活动❤️[$userCount 步]#兑换$amount 元公益金，已由首页刷新确认")
                        Status.exchangeToday(UserMap.currentUid ?: return)
                    } else {
                        Log.sports("捐步兑换动作已返回，但首页刷新未确认 exchangeFlag/alreadyDonate，等待下轮查询")
                    }
                } else {
                    Log.error(TAG, "捐步兑换失败，保留后续服务端查询 raw=$jo")
                }
            } else {
                Log.sports(jo.optString("resultDesc", s))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryWalkStep err:", t)
        }
    }

    private fun isWalkDonationConfirmed(walkUserInfoModel: JSONObject?): Boolean {
        if (walkUserInfoModel == null) {
            return false
        }
        return (walkUserInfoModel.has("exchangeFlag") && walkUserInfoModel.optBoolean("exchangeFlag", false)) ||
            (walkUserInfoModel.has("alreadyDonate") && walkUserInfoModel.optBoolean("alreadyDonate", false))
    }

    // ---------------------------------------------------------------------
    // 文体中心
    // ---------------------------------------------------------------------

    /**
     * @brief 文体中心任务组查询并自动完成 TODO 状态任务
     */
    internal fun userTaskGroupQuery(groupId: String) {
        try {
            val jo = JSONObject(AntSportsRpcCall.userTaskGroupQuery(groupId))
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(TAG, "文体每日任务查询失败[groupId=$groupId] raw=$jo")
                return
            }
            val userTaskList = jo.optJSONObject("group")?.optJSONArray("userTaskList")
            if (userTaskList == null) {
                Log.error(TAG, "文体每日任务缺少完整列表[groupId=$groupId] raw=$jo")
                return
            }
            for (i in 0 until userTaskList.length()) {
                try {
                    val task = userTaskList.optJSONObject(i)
                    val status = task?.optString("status").orEmpty()
                    if (status.isBlank()) {
                        Log.error(TAG, "文体每日任务条目缺少状态[index=$i] raw=${userTaskList.opt(i)}")
                        continue
                    }
                    if (status != "TODO") continue
                    val taskInfo = task?.optJSONObject("taskInfo")
                    val bizType = taskInfo?.optString("bizType").orEmpty()
                    val taskId = taskInfo?.optString("taskId").orEmpty()
                    if (taskInfo == null || bizType.isBlank() || taskId.isBlank()) {
                        Log.error(TAG, "文体每日任务缺少bizType/taskId raw=$task")
                        continue
                    }
                    val res = JSONObject(AntSportsRpcCall.userTaskComplete(bizType, taskId))
                    if (ResChecker.checkRes(TAG, res)) {
                        val taskName = taskInfo.optString("taskName", taskId)
                        Log.sports("完成任务🧾[$taskName]")
                    } else {
                        Log.error(TAG, "文体每日任务执行失败[taskId=$taskId] raw=$res")
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException || t is InterruptedException) throw t
                    Log.printStackTrace(TAG, "userTaskGroupQuery item err[index=$i]", t)
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "userTaskGroupQuery err:", t)
        }
    }

    /**
     * @brief 文体中心走路挑战报名
     */
    internal fun participate() {
        try {
            if (TaskBlacklist.isTaskInBlacklist(SPORTS_TASK_BLACKLIST_MODULE, SPORTS_WALK_CHALLENGE_TITLE)) {
                Log.sports("走路挑战赛线上赛[自动跳过列表(黑名单)]")
                return
            }
            val joinedQuery = queryJoinedWalkChallenge()
            if (!joinedQuery.success) {
                TaskExecutionReport.current()?.recordException()
                return
            }
            var joinedGame = joinedQuery.game

            if (joinedGame == null) {
                val game = findAvailableWalkChallengeGame()
                if (game == null) {
                    Log.sports("走路挑战赛线上赛[未找到可报名比赛]")
                    return
                }

                val detailQuery = queryWalkChallengeDetail(game)
                if (!detailQuery.success) {
                    blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
                    TaskExecutionReport.current()?.recordException()
                    return
                }
                val currentGame = detailQuery.game
                if (currentGame != null && (currentGame.status == "JOIN" || currentGame.status == "COMPLETED")) {
                    submitWalkChallengeDailyProgress(currentGame)
                    return
                }
                if (game.status == "JOIN" || game.status == "COMPLETED") {
                    blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
                    TaskExecutionReport.current()?.recordException()
                    Log.error(TAG, "走路挑战赛线上赛[列表已有参赛记录但详情未确认][${game.gameId}]，本次失败，当天停止提交")
                    return
                }

                val event = selectWalkChallengeEvent(game)
                if (event == null) {
                    Log.sports("走路挑战赛线上赛[未找到可报名目标][${game.name}]")
                    return
                }

                val res = JSONObject(
                    AntSportsRpcCall.userOnlineGameSignup(
                        game.gameId,
                        event.gameEventId,
                        event.rightsPackageId
                    )
                )
                if (isSportsRpcSuccess(res)) {
                    val data = unwrapSportsRpcPayload(res).optJSONObject("data")
                    val targetValue = data?.optDouble("totalProgressValue", event.progressValue) ?: event.progressValue
                    val targetUnit = data?.optString("userProgressGameUnit", event.progressUnit) ?: event.progressUnit
                    val target = formatWalkChallengeTarget(targetValue, targetUnit)
                    Log.sports("走路挑战赛线上赛🚶🏻‍♂️报名[${game.name}][${event.title}]#$target")
                    joinedGame = parseWalkChallengeGameFromUserOnlineGame(
                        onlineGame = null,
                        userOnlineGame = data,
                        fallbackName = game.name
                    ) ?: queryWalkChallengeDetail(game).game
                } else {
                    val errorCode = extractSportsRpcErrorCode(res)
                    val errorMsg = extractSportsRpcErrorMessage(res)
                    if (isWalkChallengeAlreadyJoinedError(errorCode, errorMsg)) {
                        Log.sports("走路挑战赛线上赛[已报名或不可重复][${game.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                        )
                        joinedGame = queryWalkChallengeDetail(game).game
                    } else {
                        blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, errorCode)
                        TaskExecutionReport.current()?.recordException()
                        Log.error(
                            TAG,
                            "走路挑战赛线上赛报名失败[${game.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$res"
                        )
                        return
                    }
                }
            }

            if (joinedGame == null) {
                blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
                TaskExecutionReport.current()?.recordException()
                Log.error(TAG, "走路挑战赛线上赛[报名状态确认失败，当天停止报名和运动提交]")
                return
            }

            submitWalkChallengeDailyProgress(joinedGame)
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
            TaskExecutionReport.current()?.recordException()
            Log.printStackTrace(TAG, "participate err:", t)
        }
    }

    private fun queryJoinedWalkChallenge(): WalkChallengeJoinQuery {
        val jo = JSONObject(AntSportsRpcCall.userOnlineGameListQuery("JOIN"))
        if (!isSportsRpcSuccess(jo)) {
            val errorCode = extractSportsRpcErrorCode(jo)
            val errorMsg = extractSportsRpcErrorMessage(jo)
            Log.error(TAG, "走路挑战赛线上赛[查询已报名失败][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
            )
            return WalkChallengeJoinQuery(success = false)
        }

        val userDetailList = jo.optJSONArray("userDetailList") ?: return WalkChallengeJoinQuery(success = true)
        for (i in 0 until userDetailList.length()) {
            val detail = userDetailList.optJSONObject(i) ?: continue
            val onlineGame = detail.optJSONObject("onlineGame") ?: continue
            if (!isWalkChallengeOnlineGame(onlineGame)) continue
            val userOnlineGame = detail.optJSONObject("userOnlineGame") ?: continue
            val status = userOnlineGame.optString("status", "")
            if (!status.equals("JOIN", ignoreCase = true) &&
                !status.equals("COMPLETED", ignoreCase = true)
            ) continue
            val game = parseWalkChallengeGameFromUserOnlineGame(onlineGame, userOnlineGame) ?: continue
            if (status.equals("COMPLETED", ignoreCase = true)) {
                Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_WALK_CHALLENGE_PROGRESS_DONE)
                Log.sports("走路挑战赛线上赛[已完成][${game.name}]")
                return WalkChallengeJoinQuery(success = true, game = game)
            }
            Log.sports(
                "走路挑战赛线上赛🚶🏻‍♂️[已报名][${game.name}]#" +
                    formatWalkChallengeTarget(game.totalProgressValue, game.progressUnit)
            )
            return WalkChallengeJoinQuery(success = true, game = game)
        }
        return WalkChallengeJoinQuery(success = true)
    }

    private fun parseWalkChallengeGameFromUserOnlineGame(
        onlineGame: JSONObject?,
        userOnlineGame: JSONObject?,
        fallbackName: String = ""
    ): WalkChallengeGame? {
        if (userOnlineGame == null) {
            return null
        }
        val gameId = userOnlineGame.optString("gameId", onlineGame?.optString("gameId", "").orEmpty())
        if (gameId.isBlank()) {
            return null
        }
        return WalkChallengeGame(
            gameId = gameId,
            name = onlineGame?.optString("name", fallbackName)?.ifBlank { gameId } ?: fallbackName.ifBlank { gameId },
            userGameId = userOnlineGame.optString("userGameId", userOnlineGame.optString("outUserGameNo", "")),
            totalProgressValue = userOnlineGame.optDouble("totalProgressValue", 0.0),
            userProgressGameValue = userOnlineGame.optDouble("userProgressGameValue", 0.0),
            progressUnit = userOnlineGame.optString("userProgressGameUnit", ""),
            sportsDataType = onlineGame?.optString("sportsDataType", "").orEmpty(),
            status = userOnlineGame.optString("status").uppercase(Locale.ROOT)
        )
    }

    private fun queryWalkChallengeDetail(game: WalkChallengeGame): WalkChallengeJoinQuery {
        val jo = JSONObject(AntSportsRpcCall.userOnlineGameDetailQuery(game.gameId))
        if (!isSportsRpcSuccess(jo)) {
            val errorCode = extractSportsRpcErrorCode(jo)
            val errorMsg = extractSportsRpcErrorMessage(jo)
            Log.error(TAG, "走路挑战赛线上赛[详情查询失败][${game.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
            )
            return WalkChallengeJoinQuery(success = false)
        }
        val payload = unwrapSportsRpcPayload(jo)
        val onlineGame = payload.optJSONObject("onlineGame")
        if (onlineGame?.optString("gameId") != game.gameId) {
            Log.error(TAG, "走路挑战赛线上赛[详情缺少对应比赛][${game.gameId}] raw=$jo")
            return WalkChallengeJoinQuery(success = false)
        }
        return WalkChallengeJoinQuery(
            success = true,
            game = parseWalkChallengeGameFromUserOnlineGame(
                onlineGame = onlineGame,
                userOnlineGame = payload.optJSONObject("userOnlineGame"),
                fallbackName = game.name
            )
        )
    }

    private fun submitWalkChallengeDailyProgress(game: WalkChallengeGame) {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_WALK_CHALLENGE_PROGRESS_DONE)) {
            Log.sports("走路挑战赛线上赛[今日运动进展已确认，跳过]")
            return
        }

        val detailQuery = queryWalkChallengeDetail(game)
        if (!detailQuery.success) {
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
            TaskExecutionReport.current()?.recordException()
            return
        }
        val latestGame = detailQuery.game ?: run {
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
            TaskExecutionReport.current()?.recordException()
            Log.error(TAG, "走路挑战赛线上赛[详情未返回本人参赛记录][${game.gameId}]，本次失败，当天停止提交")
            return
        }
        if (isWalkChallengeProgressCompleted(latestGame)) {
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_WALK_CHALLENGE_PROGRESS_DONE)
            Log.sports(
                "走路挑战赛线上赛🚶🏻‍♂️[已达成][${latestGame.name}]#" +
                    "${formatWalkChallengeTarget(latestGame.userProgressGameValue, latestGame.progressUnit)}/" +
                    formatWalkChallengeTarget(latestGame.totalProgressValue, latestGame.progressUnit)
            )
            return
        }

        if (hasWalkChallengeSubmittedToday(latestGame)) {
            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_WALK_CHALLENGE_PROGRESS_DONE)
            return
        }

        if (syncStepInProgress.get()) {
            Log.sports("走路挑战赛线上赛[等待同步步数完成，跳过本轮]")
            return
        }

        val stepCount = resolveWalkChallengeDailyStepCount()
        if (stepCount < WALK_CHALLENGE_MIN_STEP_COUNT) {
            Log.sports("走路挑战赛线上赛[今日步数不足，跳过提交][当前=${stepCount}步][最低=${WALK_CHALLENGE_MIN_STEP_COUNT}步]"
            )
            return
        }

        val sportsType = selectWalkChallengeSportsType(latestGame)
        val toolPageRes = JSONObject(AntSportsRpcCall.querySportsToolPage(latestGame.gameId, sportsType))
        if (!isSportsRpcSuccess(toolPageRes)) {
            val errorCode = extractSportsRpcErrorCode(toolPageRes)
            val errorMsg = extractSportsRpcErrorMessage(toolPageRes)
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, errorCode)
            TaskExecutionReport.current()?.recordException()
            Log.error(
                TAG,
                "走路挑战赛线上赛运动工具页查询失败[${latestGame.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$toolPageRes"
            )
            return
        }

        for (request in listOf(
            AntSportsRpcCall::querySportsToolConfig,
            AntSportsRpcCall::queryUserMovingRecord,
            AntSportsRpcCall::queryAudioConfig,
            AntSportsRpcCall::syncSportsDeviceAuthInfo,
        )) {
            val response = JSONObject(request())
            if (!isSportsRpcSuccess(response)) {
                blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, extractSportsRpcErrorCode(response))
                TaskExecutionReport.current()?.recordException()
                Log.error(TAG, "走路挑战赛线上赛[${request.name}失败] raw=$response")
                return
            }
        }

        val startRes = JSONObject(AntSportsRpcCall.startSports(latestGame.gameId, sportsType))
        if (!isSportsRpcSuccess(startRes)) {
            val errorCode = extractSportsRpcErrorCode(startRes)
            val errorMsg = extractSportsRpcErrorMessage(startRes)
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, errorCode)
            TaskExecutionReport.current()?.recordException()
            Log.error(
                TAG,
                "走路挑战赛线上赛开始运动失败[${latestGame.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$startRes"
            )
            return
        }
        val recordId = unwrapSportsRpcPayload(startRes).optJSONObject("data")?.optString("recordId", "").orEmpty()
        if (recordId.isBlank()) {
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
            TaskExecutionReport.current()?.recordException()
            Log.error(TAG, "走路挑战赛线上赛开始运动成功但缺少 recordId raw=$startRes")
            return
        }

        val record = buildWalkChallengeSportRecord(recordId, sportsType, stepCount, latestGame)
        val finishRes = JSONObject(AntSportsRpcCall.finishSports(buildWalkChallengeFinishRecord(record), true))
        if (!isSportsRpcSuccess(finishRes)) {
            val errorCode = extractSportsRpcErrorCode(finishRes)
            val errorMsg = extractSportsRpcErrorMessage(finishRes)
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, errorCode)
            TaskExecutionReport.current()?.recordException()
            Log.error(
                TAG,
                "走路挑战赛线上赛结束运动失败[${latestGame.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$finishRes"
            )
            return
        }

        val recordDetail = JSONObject(AntSportsRpcCall.querySportsRecordDetail(latestGame.gameId, record.recordId))
        if (!isSportsRpcSuccess(recordDetail)) {
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, extractSportsRpcErrorCode(recordDetail))
            TaskExecutionReport.current()?.recordException()
            Log.error(TAG, "走路挑战赛线上赛[运动记录详情查询失败][recordId=${record.recordId}] raw=$recordDetail")
            return
        }
        val particleRes = runCatching {
            JSONObject(
                AntSportsRpcCall.finishSyncParticles(
                    recordId = record.recordId,
                    sportsType = record.sportsType,
                    stepCount = record.stepCount,
                    distance = record.distance,
                    durationMillis = record.durationSeconds * 1000L,
                    startTime = record.startTime,
                    endTime = record.finishTime,
                    index = (record.durationSeconds / 3).coerceAtLeast(1)
                )
            )
        }.getOrElse { t ->
            if (t is CancellationException || t is InterruptedException) throw t
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
            TaskExecutionReport.current()?.recordException()
            Log.printStackTrace(TAG, "走路挑战赛线上赛粒子统计同步异常，不再回查或重提", t)
            return
        }
        if (!isSportsRpcSuccess(particleRes)) {
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, extractSportsRpcErrorCode(particleRes))
            TaskExecutionReport.current()?.recordException()
            Log.error(TAG, "走路挑战赛线上赛粒子统计同步失败[code=${extractSportsRpcErrorCode(particleRes).ifEmpty { "UNKNOWN" }}]" +
                    "[msg=${extractSportsRpcErrorMessage(particleRes)}] raw=$particleRes"
            )
            return
        }

        val confirmed = confirmWalkChallengeProgressRecorded(latestGame, record)
        // 未达到本次应确认的业务进度就是失败，不得写完成、继续回查或跨轮恢复。
        if (!confirmed) {
            blacklistClassifiedSportsTask(SPORTS_WALK_CHALLENGE_TITLE, "")
            TaskExecutionReport.current()?.recordException()
            Log.error(TAG, "走路挑战赛线上赛运动进展确认失败[${latestGame.name}][recordId=${record.recordId}]，当天停止提交")
            return
        }
        Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_WALK_CHALLENGE_PROGRESS_DONE)
        Log.sports(
            "走路挑战赛线上赛🚶🏻‍♂️运动提交[已确认][${latestGame.name}]" +
                "[${record.stepCount}步][${formatWalkChallengeNumber(record.distance)}m]"
        )
    }

    private fun isWalkChallengeProgressCompleted(game: WalkChallengeGame): Boolean {
        return game.status == "COMPLETED" ||
            (game.totalProgressValue > 0.0 && game.userProgressGameValue >= game.totalProgressValue)
    }

    private fun hasWalkChallengeSubmittedToday(game: WalkChallengeGame): Boolean {
        if (game.userGameId.isBlank()) {
            return false
        }
        val jo = JSONObject(AntSportsRpcCall.userOnlineGameDataQuery(game.gameId, game.userGameId))
        if (!isSportsRpcSuccess(jo)) {
            val errorCode = extractSportsRpcErrorCode(jo)
            val errorMsg = extractSportsRpcErrorMessage(jo)
            throw IllegalStateException(
                "走路挑战赛线上赛[运动数据查询失败][${game.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
            )
        }
        val list = unwrapSportsRpcPayload(jo).optJSONArray("userGameDataList") ?: return false
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val source = item.optString("userDataOriginSource", "")
            if (!source.equals("SPORT_UTILS", ignoreCase = true)) continue
            val end = item.optLong("gmtEnd", item.optLong("gmtStart", 0L))
            if (end > 0L && !TimeUtil.isToday(end)) continue
            val count = item.optDouble("userGameDataCount", 0.0)
            if (count <= 0.0) continue
            val unit = item.optString("userGameDataUnit", game.progressUnit)
            Log.sports(
                "走路挑战赛线上赛🚶🏻‍♂️[今日已提交][${game.name}]#" +
                    formatWalkChallengeTarget(count, unit)
            )
            return true
        }
        return false
    }

    private fun confirmWalkChallengeProgressRecorded(
        game: WalkChallengeGame,
        record: WalkChallengeSportRecord
    ): Boolean {
        if (hasWalkChallengeSubmittedToday(game)) {
            return true
        }
        val latest = queryWalkChallengeDetail(game).game ?: return false
        return latest.userProgressGameValue >= game.userProgressGameValue + min(record.distance, 1.0)
    }

    private fun resolveWalkChallengeDailyStepCount(): Int {
        val currentStep = queryCurrentWalkStepCount()
        if (currentStep != null && currentStep > 0) {
            return currentStep
        }
        if (cachedTargetDailyStep > 0) {
            return cachedTargetDailyStep
        }
        if (cachedOriginDailyStep > 0) {
            return cachedOriginDailyStep
        }
        return 0
    }

    private fun selectWalkChallengeSportsType(game: WalkChallengeGame): String {
        val sportsDataType = game.sportsDataType.lowercase(Locale.ROOT)
        return when {
            sportsDataType.contains("walk") -> WALK_CHALLENGE_SPORTS_TYPE
            sportsDataType.contains("run") -> "run"
            else -> WALK_CHALLENGE_SPORTS_TYPE
        }
    }

    private fun buildWalkChallengeSportRecord(
        recordId: String,
        sportsType: String,
        stepCount: Int,
        game: WalkChallengeGame
    ): WalkChallengeSportRecord {
        val distance = max(
            WALK_CHALLENGE_MIN_DISTANCE_METER,
            stepCount * WALK_CHALLENGE_STEP_LENGTH_METER
        )
        val durationSeconds = max(90, (stepCount * 60 / 55).coerceAtLeast(90))
        val finishTime = System.currentTimeMillis()
        val startTime = finishTime - durationSeconds * 1000L
        val averageSpeed = if (distance > 0.0) {
            durationSeconds / (distance / 1000.0) / 60.0
        } else {
            0.0
        }
        val calories = 60.0 * distance * WALK_CHALLENGE_WALK_CALORIE_FACTOR / 1000.0
        val goalValue = formatWalkChallengeGoalValue(game.totalProgressValue, game.progressUnit)
        return WalkChallengeSportRecord(
            recordId = recordId,
            sportsType = sportsType,
            stepCount = stepCount,
            distance = distance,
            durationSeconds = durationSeconds,
            calories = calories,
            averageSpeed = averageSpeed,
            startTime = startTime,
            finishTime = finishTime,
            geoPoints = buildWalkChallengeGeoPoints(distance),
            goalValue = goalValue
        )
    }

    private fun buildWalkChallengeFinishRecord(record: WalkChallengeSportRecord): JSONObject {
        return JSONObject().apply {
            put("averageSpeed", record.averageSpeed)
            put("calories", record.calories)
            put("distance", record.distance)
            put("duration", record.durationSeconds)
            put("extraInfo", JSONObject().apply {
                put("goalType", "DISTANCE")
                put("value", record.goalValue)
            })
            put("finishTime", record.finishTime)
            put("geoPoints", record.geoPoints)
            put("maxSpeed", 0)
            put("minSpeed", 0)
            put("recordId", record.recordId)
            put("sportStatus", "FINISH")
            put("sportsType", record.sportsType)
            put("startTime", record.startTime)
        }
    }

    private fun formatWalkChallengeGoalValue(totalProgressValue: Double, progressUnit: String): String {
        if (totalProgressValue <= 0.0) {
            return ""
        }
        return when (progressUnit.uppercase(Locale.ROOT)) {
            "M", "METER", "METERS" -> formatWalkChallengeNumber(totalProgressValue / 1000.0)
            else -> formatWalkChallengeNumber(totalProgressValue)
        }
    }

    private fun buildWalkChallengeGeoPoints(distance: Double): String {
        val dayOffset = (System.currentTimeMillis() / 86_400_000L % 1000).toDouble()
        val baseLat = 30.274150 + dayOffset * 0.000001
        val baseLng = 120.155150 + dayOffset * 0.000001
        val segmentCount = (distance / 100.0).toInt().coerceIn(2, 16)
        val lngDelta = distance / (111_320.0 * 0.86)
        val points = mutableListOf<Pair<Double, Double>>()
        for (i in 0..segmentCount) {
            val ratio = i.toDouble() / segmentCount
            val lat = baseLat + if (i % 2 == 0) 0.0 else 0.00002
            val lng = baseLng + lngDelta * ratio
            points.add(lat to lng)
        }
        return encodePolyline(points)
    }

    private fun encodePolyline(points: List<Pair<Double, Double>>): String {
        val result = StringBuilder()
        var lastLat = 0
        var lastLng = 0
        for ((lat, lng) in points) {
            val latValue = Math.round(lat * 100000).toInt()
            val lngValue = Math.round(lng * 100000).toInt()
            appendEncodedPolylineValue(result, latValue - lastLat)
            appendEncodedPolylineValue(result, lngValue - lastLng)
            lastLat = latValue
            lastLng = lngValue
        }
        return result.toString()
    }

    private fun appendEncodedPolylineValue(builder: StringBuilder, diff: Int) {
        var value = diff shl 1
        if (diff < 0) {
            value = value.inv()
        }
        while (value >= 0x20) {
            builder.append(((0x20 or (value and 0x1f)) + 63).toChar())
            value = value shr 5
        }
        builder.append((value + 63).toChar())
    }

    private fun findAvailableWalkChallengeGame(): WalkChallengeGame? {
        val bizTypes = listOf("RECOMMEND_GAME", "NEW_ONLINE_GAME", "STEP_GAME", "ONLINE_GAME")
        for (bizType in bizTypes) {
            val jo = JSONObject(
                AntSportsRpcCall.onlineGameSportsListQuery(
                    bizType = bizType,
                    notInWufu = bizType == "RECOMMEND_GAME"
                )
            )
            if (!isSportsRpcSuccess(jo)) {
                val errorCode = extractSportsRpcErrorCode(jo)
                val errorMsg = extractSportsRpcErrorMessage(jo)
                Log.sports("走路挑战赛线上赛[列表查询失败][$bizType][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                )
                continue
            }
            val userDetailList = jo.optJSONArray("userDetailList") ?: continue
            for (i in 0 until userDetailList.length()) {
                val detail = userDetailList.optJSONObject(i) ?: continue
                val onlineGame = detail.optJSONObject("onlineGame") ?: continue
                if (!isWalkChallengeOnlineGame(onlineGame)) continue
                val userOnlineGame = detail.optJSONObject("userOnlineGame")
                val status = userOnlineGame?.optString("status").orEmpty().uppercase(Locale.ROOT)
                if (status == "JOIN" || status == "COMPLETED") {
                    parseWalkChallengeGameFromUserOnlineGame(onlineGame, userOnlineGame)?.let { return it }
                    continue
                }
                if (!isWalkChallengeJoinWindowOpen(onlineGame)) continue
                val gameId = onlineGame.optString("gameId", "")
                if (gameId.isBlank()) continue
                return WalkChallengeGame(
                    gameId = gameId,
                    name = onlineGame.optString("name", gameId)
                )
            }
        }
        return null
    }

    private fun selectWalkChallengeEvent(game: WalkChallengeGame): WalkChallengeEvent? {
        val jo = JSONObject(AntSportsRpcCall.onlineGameEventQuery(game.gameId))
        if (!isSportsRpcSuccess(jo)) {
            val errorCode = extractSportsRpcErrorCode(jo)
            val errorMsg = extractSportsRpcErrorMessage(jo)
            Log.sports("走路挑战赛线上赛[目标查询失败][${game.name}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$jo"
            )
            return null
        }
        val gameEventList = jo.optJSONArray("gameEventList") ?: return null
        val candidates = mutableListOf<WalkChallengeEvent>()
        for (i in 0 until gameEventList.length()) {
            val event = gameEventList.optJSONObject(i) ?: continue
            if (!event.optString("status", "").equals("ONLINE", ignoreCase = true)) continue
            val gameEventId = event.optString("gameEventId", "")
            val rightsPackageId = firstRightsPackageId(event.opt("rightPackageIdList"))
                .ifBlank { firstRightsPackageId(event.opt("rightsPackageId")) }
                .ifBlank { firstRightsPackageId(event.opt("rightPackageId")) }
            if (gameEventId.isBlank() || rightsPackageId.isBlank()) continue
            val candidate = WalkChallengeEvent(
                gameEventId = gameEventId,
                rightsPackageId = rightsPackageId,
                title = event.optString("title", gameEventId),
                progressValue = event.optDouble("progressValue", Double.MAX_VALUE),
                progressUnit = event.optString("progressUnit", ""),
                defaultSelected = event.optBoolean("defaultEventSelectFlag", false)
            )
            candidates.add(candidate)
        }
        if (candidates.isEmpty()) return null

        val budgetMeters = resolveWalkChallengeMonthlyBudgetMeters()
        if (budgetMeters != null) {
            val parsedCandidates = candidates.mapNotNull { candidate ->
                normalizeWalkChallengeTargetMeters(candidate)?.let { meters -> candidate to meters }
            }
            if (parsedCandidates.isNotEmpty()) {
                val selected = parsedCandidates
                    .filter { it.second <= budgetMeters }
                    .maxByOrNull { it.second }
                    ?: parsedCandidates.minByOrNull { it.second }
                    ?: return null
                val downgraded = selected.second > budgetMeters
                Log.sports(
                    "走路挑战赛线上赛目标选择" +
                        "[月预算=${formatWalkChallengeNumber(budgetMeters)}m]" +
                        "[选中=${selected.first.title}#${formatWalkChallengeTarget(selected.first.progressValue, selected.first.progressUnit)}]" +
                        if (downgraded) "[预算不足降级]" else ""
                )
                return selected.first
            }
            Log.sports("走路挑战赛线上赛目标单位无法解析，回退旧策略")
        }

        return selectWalkChallengeEventByLegacyStrategy(candidates)
    }

    private fun resolveWalkChallengeMonthlyBudgetMeters(): Double? {
        if (!::syncStepCount.isInitialized) return null
        val configuredDailyStep = (syncStepCount.value ?: 0).takeIf { it > 0 } ?: return null
        return configuredDailyStep * 30.0 * WALK_CHALLENGE_STEP_LENGTH_METER
    }

    private fun selectWalkChallengeEventByLegacyStrategy(candidates: List<WalkChallengeEvent>): WalkChallengeEvent? {
        candidates.firstOrNull { it.defaultSelected }?.let { return it }
        return candidates.minByOrNull { it.progressValue }
    }

    private fun normalizeWalkChallengeTargetMeters(event: WalkChallengeEvent): Double? {
        if (event.progressValue <= 0.0 || event.progressValue == Double.MAX_VALUE) {
            return null
        }
        val unit = event.progressUnit.uppercase(Locale.ROOT).trim()
        return when (unit) {
            "M", "METER", "METERS" -> event.progressValue
            "KM", "KILOMETER", "KILOMETERS" -> event.progressValue * 1000.0
            "STEP", "STEPS" -> event.progressValue * WALK_CHALLENGE_STEP_LENGTH_METER
            else -> parseWalkChallengeTargetMetersFromTitle(event.title)
                ?: inferWalkChallengeTargetMeters(event.progressValue, event.progressUnit, event.title)
        }
    }

    private fun parseWalkChallengeTargetMetersFromTitle(title: String): Double? {
        val match = Regex("""(\d+(?:\.\d+)?)\s*(公里|千米|km|KM|m|M|米|步)""").find(title) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return when (match.groupValues[2].lowercase(Locale.ROOT)) {
            "公里", "千米", "km" -> value * 1000.0
            "m", "米" -> value
            "步" -> value * WALK_CHALLENGE_STEP_LENGTH_METER
            else -> null
        }
    }

    private fun inferWalkChallengeTargetMeters(progressValue: Double, progressUnit: String, title: String): Double? {
        val text = (progressUnit + title).lowercase(Locale.ROOT)
        return when {
            text.contains("公里") || text.contains("千米") || text.contains("km") -> progressValue * 1000.0
            text.contains("米") || Regex("""(^|[^a-z])m([^a-z]|$)""").containsMatchIn(text) -> progressValue
            text.contains("步") || text.contains("step") -> progressValue * WALK_CHALLENGE_STEP_LENGTH_METER
            else -> null
        }
    }

    private fun isWalkChallengeOnlineGame(onlineGame: JSONObject): Boolean {
        if (!onlineGame.optString("bizType", "").equals("REGULAR_CHALLENGE", ignoreCase = true)) {
            return false
        }
        val sportsDataType = onlineGame.optString("sportsDataType", "").lowercase(Locale.ROOT)
        if (
            sportsDataType.contains("walk") ||
            sportsDataType.contains("step") ||
            sportsDataType.contains("run")
        ) {
            return true
        }

        val text = onlineGame.optString("name", "") +
            onlineGame.optString("gameDesc", "") +
            onlineGame.optString("content", "")
        return text.contains("走") ||
            text.contains("步") ||
            text.contains("跑") ||
            text.contains("挑战")
    }

    private fun isWalkChallengeJoinWindowOpen(onlineGame: JSONObject): Boolean {
        val now = System.currentTimeMillis()
        val start = onlineGame.optLong("userJoinStartTime", 0L)
        val end = onlineGame.optLong("userJoinEndTime", 0L)
        return (start <= 0L || now >= start) && (end <= 0L || now <= end)
    }

    private fun firstRightsPackageId(value: Any?): String {
        return when (value) {
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    val item = value.optString(i, "").trim()
                    if (item.isNotEmpty()) return item
                }
                ""
            }
            is String -> value.split(',', ';').firstOrNull { it.trim().isNotEmpty() }?.trim().orEmpty()
            else -> value?.toString()?.trim().orEmpty()
        }
    }

    private fun isWalkChallengeAlreadyJoinedError(errorCode: String, errorMsg: String): Boolean {
        val text = "$errorCode $errorMsg"
        return text.contains("已报名") ||
            text.contains("已参加") ||
            text.contains("不可重复") ||
            text.contains("重复报名") ||
            text.contains("REPEAT", ignoreCase = true)
    }

    private fun formatWalkChallengeTarget(progressValue: Double, progressUnit: String): String {
        if (progressValue <= 0.0 || progressValue == Double.MAX_VALUE) {
            return "未知目标"
        }
        val unit = progressUnit.uppercase(Locale.ROOT)
        return when (unit) {
            "M", "METER", "METERS" -> {
                if (progressValue >= 1000.0) {
                    "${formatWalkChallengeNumber(progressValue / 1000)}km"
                } else {
                    "${formatWalkChallengeNumber(progressValue)}m"
                }
            }
            "KM", "KILOMETER", "KILOMETERS" -> "${formatWalkChallengeNumber(progressValue)}km"
            "STEP", "STEPS" -> "${formatWalkChallengeNumber(progressValue)}步"
            else -> "${formatWalkChallengeNumber(progressValue)}${progressUnit.ifBlank { "" }}"
        }
    }

    private fun formatWalkChallengeNumber(value: Double): String {
        val formatted = String.format(Locale.US, "%.2f", value)
        return formatted.trimEnd('0').trimEnd('.')
    }

    /**
     * @brief 文体中心奖励领取
     */
    internal fun userTaskRightsReceive() {
        try {
            val jo = JSONObject(AntSportsRpcCall.userTaskGroupQuery("SPORTS_DAILY_GROUP"))
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(TAG, "文体中心领奖列表查询失败 raw=$jo")
                return
            }
            val userTaskList = jo.optJSONObject("group")?.optJSONArray("userTaskList")
            if (userTaskList == null) {
                Log.error(TAG, "文体中心领奖缺少完整列表 raw=$jo")
                return
            }
            for (i in 0 until userTaskList.length()) {
                try {
                    val task = userTaskList.optJSONObject(i)
                    val status = task?.optString("status").orEmpty()
                    if (status.isBlank()) {
                        Log.error(TAG, "文体中心领奖条目缺少状态[index=$i] raw=${userTaskList.opt(i)}")
                        continue
                    }
                    if (status != "COMPLETED") continue
                    val userTaskId = task?.optString("userTaskId").orEmpty()
                    val taskInfo = task?.optJSONObject("taskInfo")
                    val taskId = taskInfo?.optString("taskId").orEmpty()
                    if (taskInfo == null || userTaskId.isBlank() || taskId.isBlank()) {
                        Log.error(TAG, "文体中心领奖缺少taskId/userTaskId raw=$task")
                        continue
                    }
                    val res = JSONObject(AntSportsRpcCall.userTaskRightsReceive(taskId, userTaskId))
                    if (ResChecker.checkRes(TAG, res)) {
                        val taskName = taskInfo.optString("taskName", taskId)
                        val rightsRuleList = taskInfo.optJSONArray("rightsRuleList")
                        val award = StringBuilder()
                        if (rightsRuleList != null) {
                            for (j in 0 until rightsRuleList.length()) {
                                val rule = rightsRuleList.optJSONObject(j)
                                if (rule == null) {
                                    Log.error(TAG, "文体中心奖励展示条目格式错误[index=$j] raw=${rightsRuleList.opt(j)}")
                                    continue
                                }
                                val name = rule.optString("rightsName")
                                if (name.isBlank()) continue
                                if (award.isNotEmpty()) award.append("、")
                                award.append(name)
                                rule.opt("baseAwardCount")?.toString()?.toIntOrNull()?.let { count ->
                                    award.append("*").append(count)
                                }
                            }
                        }
                        Log.sports("领取奖励🎖️[$taskName]${if (award.isEmpty()) "" else "#$award"}")
                    } else {
                        Log.error(TAG, "文体中心领取奖励失败[taskId=$taskId] raw=$res")
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException || t is InterruptedException) throw t
                    Log.printStackTrace(TAG, "userTaskRightsReceive item err[index=$i]", t)
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "userTaskRightsReceive err:", t)
        }
    }

    // ---------------------------------------------------------------------
    // 抢好友大战
    // ---------------------------------------------------------------------

    private fun collectClubBubbleRewardsFromRoom(roomSnapshot: JSONObject?) {
        if (roomSnapshot == null || !roomSnapshot.has("bubbleList")) return
        try {
            val bubbleList = roomSnapshot.optJSONArray("bubbleList") ?: return
            for (j in 0 until bubbleList.length()) {
                val bubble = bubbleList.optJSONObject(j) ?: continue
                val recordId = resolveClubBubbleRecordId(bubble)
                if (recordId.isBlank()) {
                    Log.error(TAG, "club泡泡处理[缺少可领取ID] raw=$bubble")
                    continue
                }
                if (recordId in handledClubBubbleRecordIds) {
                    continue
                }

                val responseStr = AntSportsRpcCall.pickBubbleTaskEnergy(recordId, false)
                val responseJson = JSONObject(responseStr)

                if (!isSportsRpcSuccess(responseJson)) {
                    val errorCode = extractSportsRpcErrorCode(responseJson)
                    val errorMsg = extractSportsRpcErrorMessage(responseJson)
                    if (isClubBubbleAlreadyHandled(errorCode, errorMsg)) {
                        handledClubBubbleRecordIds.add(recordId)
                        Log.sports("club泡泡已处理[recordId=$recordId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                        )
                        continue
                    }
                    if (isClubBubbleInvalid(errorCode, errorMsg)) {
                        handledClubBubbleRecordIds.add(recordId)
                        Log.sports("club泡泡已失效[recordId=$recordId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                        )
                        continue
                    }
                    if (errorCode == "CAMP_TRIGGER_ERROR") {
                        Log.error(
                            TAG,
                            "收取club泡泡失败-业务RPC受限[recordId=$recordId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$responseStr"
                        )
                        continue
                    }
                    if (!isSportsRpcRetryable(responseJson)) {
                        Log.error(
                            TAG,
                            "收取club泡泡失败-非重试RPC[recordId=$recordId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$responseStr"
                        )
                        continue
                    }
                    Log.error(
                        TAG,
                        "收取club泡泡失败[recordId=$recordId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$responseStr"
                    )
                    continue
                }

                val amount = responseJson.optJSONObject("data")
                    ?.optString("changeAmount", "0")
                    ?.toIntOrNull()
                    ?: 0
                handledClubBubbleRecordIds.add(recordId)
                Log.sports("club泡泡💰️ [获得:$amount 金币]")

                if (amount <= 0) {
                    val zeroTrainCoinCount =
                        (Status.getIntFlagToday(StatusFlags.FLAG_ANTSPORTS_TRAIN_FRIEND_ZERO_COIN_COUNT) ?: 0) + 1
                    Status.setIntFlagToday(StatusFlags.FLAG_ANTSPORTS_TRAIN_FRIEND_ZERO_COIN_COUNT, zeroTrainCoinCount)
                    val maxCount = getTrainFriendZeroCoinLimit()
                    if (maxCount != null && hasReachedTrainFriendZeroCoinLimit()) {
                        Log.sports("✅ 连续获得0金币已达${maxCount}次，今日停止执行")
                        return
                    } else if (maxCount != null) {
                        Log.sports("训练好友0金币计数: $zeroTrainCoinCount/$maxCount")
                    }
                }

            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "collectClubBubbleRewardsFromRoom 异常:", t)
        }
    }

    private fun resolveClubBubbleRecordId(bubble: JSONObject): String {
        return sequenceOf(
            bubble.optString("medEnergyBallInfoRecordId", ""),
            bubble.optString("recordId", ""),
            bubble.optString("assetId", ""),
            bubble.optString("bubbleId", "")
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    private fun isClubBubbleAlreadyHandled(errorCode: String, errorMsg: String): Boolean {
        val errorText = "$errorCode $errorMsg"
        return errorCode == "RECEIVE_REWARD_REPEATED" ||
            errorText.contains("已领取") ||
            errorText.contains("已经领取") ||
            errorText.contains("重复领取")
    }

    private fun isClubBubbleInvalid(errorCode: String, errorMsg: String): Boolean {
        val errorText = "$errorCode $errorMsg"
        return errorCode == "ENERGY_BALL_STATUS_IS_INVALID_ERROR" ||
            errorText.contains("能量球数据状态校验错误") ||
            errorText.contains("已失效") ||
            errorText.contains("已过期")
    }

    /**
     * @brief 训练好友：选取可训练好友并执行一次训练
     */
    internal fun queryTrainItem() {
        if (trainFriend.value != true) {
            return
        }
        val maxCount = getTrainFriendZeroCoinLimit()
        if (maxCount != null && hasReachedTrainFriendZeroCoinLimit()) {
            Log.sports("训练好友🥋0金币次数已达上限，跳过继续训练")
            return
        }
        try {
            var trainedAny = false
            val skippedOriginBossIds = mutableSetOf<String>()
            var memberChangedRetryCount = 0
            var refreshedClubHome: JSONObject? = null
            while (true) {
                if (maxCount != null && hasReachedTrainFriendZeroCoinLimit()) {
                    Log.sports("训练好友🥋0金币次数已达上限，停止继续训练")
                    return
                }

                val clubHomeData = refreshedClubHome ?: queryClubHomeForTraining() ?: return
                refreshedClubHome = null
                collectClubBubbleRewards(clubHomeData)
                if (maxCount != null && hasReachedTrainFriendZeroCoinLimit()) {
                    Log.sports("训练好友🥋0金币次数已达上限，停止继续训练")
                    return
                }

                val trainTarget = findNextTrainTarget(clubHomeData, skippedOriginBossIds)
                if (trainTarget == null) {
                    if (!trainedAny) {
                        Log.sports("训练好友🥋当前没有可训练好友")
                    }
                    return
                }

                val trainItemSelection = queryBestTrainItemSelection()
                if (trainItemSelection == null) {
                    Log.sports("训练好友🥋无可用训练道具或训练道具查询失败，停止本轮训练")
                    return
                }
                val trainMemberJson = JSONObject(
                    AntSportsRpcCall.trainMember(
                        trainItemSelection.bizId,
                        trainItemSelection.itemType,
                        trainTarget.memberId,
                        trainTarget.originBossId
                    )
                )
                if (!isSportsRpcSuccess(trainMemberJson)) {
                    val errorCode = extractSportsRpcErrorCode(trainMemberJson)
                    val errorMsg = extractSportsRpcErrorMessage(trainMemberJson)
                    if (errorCode == "CLUB_MEMBER_CHANGED") {
                        skippedOriginBossIds.add(trainTarget.originBossId)
                        memberChangedRetryCount++
                        Log.sports("训练好友[目标已变化，跳过本轮目标并重试][friend=${trainTarget.userName}][retry=$memberChangedRetryCount/$MAX_TRAIN_MEMBER_CHANGED_RETRIES]"
                        )
                        if (memberChangedRetryCount >= MAX_TRAIN_MEMBER_CHANGED_RETRIES) {
                            Log.sports("训练好友[CLUB_MEMBER_CHANGED重试已达上限，结束本轮训练]")
                            return
                        }
                        // 保留此间隔，避免目标变化后密集重试触发风控限流。
                        GlobalThreadPools.sleepCompat(500)
                        continue
                    }
                    if (shouldSkipTrainTargetAfterFailure(trainMemberJson, errorCode, errorMsg)) {
                        skippedOriginBossIds.add(trainTarget.originBossId)
                        Log.sports(
                            "训练好友[当前目标不可训练，跳过继续寻找][friend=${trainTarget.userName}]" +
                                "[code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                        )
                        // 保留此间隔，避免连续切换训练目标过快触发风控限流。
                        GlobalThreadPools.sleepCompat(500)
                        continue
                    }
                    Log.error(
                        TAG,
                        "训练好友[trainMember失败][friend=${trainTarget.userName}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$trainMemberJson"
                    )
                    return
                }

                trainedAny = true
                Log.sports("训练好友🥋[训练:${trainTarget.userName} ${trainItemSelection.itemName}]")
                var associatedTaskFailed = false
                if (trainItemSelection.taskId.isNotBlank()) {
                    val taskResponse = JSONObject(AntSportsRpcCall.completeAdTask(
                        taskId = trainItemSelection.taskId,
                        bizNo = trainItemSelection.bizId,
                        chInfo = "healthstep"
                    ))
                    if (isSportsRpcSuccess(taskResponse)) {
                        val reward = unwrapSportsRpcPayload(taskResponse).optJSONObject("data")
                        val assetId = reward?.optString("assetId").orEmpty()
                        val amount = reward?.optString("assetCoinAmount").orEmpty()
                        Log.sports("训练好友[关联任务已上报][taskId=${trainItemSelection.taskId}]" +
                            "[奖励记录=${assetId.ifBlank { "未返回" }}][数量=${amount.ifBlank { "未返回" }}]，到账状态待回查")
                    } else {
                        val failureType = classifySportsTaskFailure(taskResponse)
                        if (failureType == TaskRpcFailureType.TERMINAL_DONE) {
                            Log.sports("训练好友[关联任务已处于终态][taskId=${trainItemSelection.taskId}]" +
                                "[code=${extractSportsRpcErrorCode(taskResponse)}]")
                        } else {
                            associatedTaskFailed = true
                            TaskExecutionReport.current()?.recordFlow(
                                TaskFlowExecutionState(), SPORTS_TASK_BLACKLIST_MODULE, "训练好友关联任务",
                                TaskFlowRunResult(
                                    completed = false, progressed = false, stopped = true, rounds = 1,
                                    actionAttempted = true, failureCount = 1,
                                ),
                            )
                            Log.error(TAG, "训练好友[关联任务失败，停止本轮训练]" +
                                "[taskId=${trainItemSelection.taskId}][bizId=${trainItemSelection.bizId}]" +
                                "[classification=$failureType][code=${extractSportsRpcErrorCode(taskResponse)}]" +
                                "[msg=${extractSportsRpcErrorMessage(taskResponse)}] raw=$taskResponse")
                        }
                    }
                }
                // 保留此间隔，避免连续训练及关联领奖过快触发“手速过快”风控。
                GlobalThreadPools.sleepCompat(1000)
                val refreshedHome = queryClubHomeForTraining() ?: return
                refreshedClubHome = refreshedHome
                val rooms = buildList {
                    refreshedHome.optJSONObject("mainRoom")?.let { add(it) }
                    val list = refreshedHome.optJSONArray("roomList") ?: JSONArray()
                    for (index in 0 until list.length()) list.optJSONObject(index)?.let { add(it) }
                }
                val refreshedMember = rooms.firstNotNullOfOrNull { room ->
                    val members = room.optJSONArray("memberList") ?: return@firstNotNullOfOrNull null
                    (0 until members.length()).asSequence().mapNotNull { members.optJSONObject(it) }
                        .firstOrNull { it.optString("memberId") == trainTarget.memberId &&
                            it.optString("originBossId") == trainTarget.originBossId }
                }
                val trainInfo = refreshedMember?.optJSONObject("trainInfo")
                if (trainInfo?.optBoolean("training", false) == true) {
                    Log.sports("训练好友[训练状态已回查][friend=${trainTarget.userName}]" +
                        "[production=${trainInfo.optString("production", "未返回")}]")
                } else {
                    skippedOriginBossIds.add(trainTarget.originBossId)
                    Log.error(TAG, "训练好友[状态尚未确认，本轮不重复训练][friend=${trainTarget.userName}] raw=$trainInfo")
                }
                if (associatedTaskFailed) return
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (t: Throwable) {
            TaskExecutionReport.current()?.recordException()
            Log.printStackTrace(TAG, "queryTrainItem err:", t)
        }
    }

    /**
     * @brief 抢好友大战：抢购好友逻辑
     */
    internal fun buyMember() {
        try {
            var clubHomeJson = queryClubHomeForBattle() ?: return
            collectClubBubbleRewards(clubHomeJson)
            if (!isClubHomeEnabled(clubHomeJson)) return
            clubHomeJson = unlockNextRoomsIfPossible(clubHomeJson)

            var boughtAny = false
            roomLoop@ while (true) {
                if (!isClubHomeEnabled(clubHomeJson)) return

                val coinBalance = clubHomeJson.optJSONObject("assetsInfo")?.optInt("energyBalance", 0) ?: 0
                if (coinBalance <= 0) {
                    Log.sports("抢好友大战🧑‍🤝‍🧑当前能量为0，跳过抢好友")
                    return
                }

                val room = findEmptyClubRoom(clubHomeJson)
                if (room == null) {
                    Log.sports(if (boughtAny) "抢好友大战🧑‍🤝‍🧑空场地已处理完" else "抢好友大战🧑‍🤝‍🧑暂无空场地")
                    return
                }
                val roomId = room.optString("roomId", "")
                if (roomId.isBlank()) {
                    Log.error(TAG, "抢好友大战🧑‍🤝‍🧑空场地缺少roomId raw=$room")
                    return
                }

                val memberPriceJson = queryMemberPriceRankingForBattle(coinBalance) ?: return
                val candidates = collectClubMemberCandidates(memberPriceJson).shuffled().sortedBy { it.price }
                if (candidates.isEmpty()) {
                    Log.sports("抢好友大战🧑‍🤝‍🧑暂无可抢好友")
                    return
                }

                var matchedTarget = false
                for (candidate in candidates) {
                    if (!shouldRobClubMember(candidate.originBossId)) {
                        continue
                    }
                    matchedTarget = true
                    if (candidate.price > coinBalance) {
                        continue
                    }
                    if (FriendGuard.shouldSkipFriend(candidate.originBossId, TAG, "抢好友")) {
                        continue
                    }

                    val memberObj = queryClubMemberForBattle(candidate) ?: continue
                    val currentBossId = memberObj.optString("currentBossId", candidate.currentBossId)
                    val memberId = memberObj.optString("memberId", candidate.memberId)
                    val priceInfo = memberObj.optJSONObject("priceInfo")
                    if (currentBossId.isBlank() || memberId.isBlank() || priceInfo == null) {
                        Log.error(TAG, "抢好友大战🧑‍🤝‍🧑成员详情缺少必要字段[originBossId=${candidate.originBossId}] raw=$memberObj")
                        continue
                    }
                    val realPrice = priceInfo.optInt("price", candidate.price)
                    if (realPrice > coinBalance) {
                        continue
                    }

                    val buyMemberResponse = JSONObject(
                        AntSportsRpcCall.buyMember(
                            currentBossId,
                            memberId,
                            candidate.originBossId,
                            priceInfo.toString(),
                            roomId
                        )
                    )

                    if (isSportsRpcSuccess(buyMemberResponse)) {
                        boughtAny = true
                        val userName = UserMap.getMaskName(candidate.originBossId) ?: candidate.originBossId
                        Log.sports("抢购好友🥋[成功:将 $userName 抢回来，消耗${realPrice}能量]")
                        clubHomeJson = queryClubHomeForBattle() ?: return
                        if (trainFriend.value == true) {
                            queryTrainItem()
                            clubHomeJson = queryClubHomeForBattle() ?: return
                        }
                        clubHomeJson = unlockNextRoomsIfPossible(clubHomeJson)
                        continue@roomLoop
                    }

                    val errorCode = extractSportsRpcErrorCode(buyMemberResponse)
                    val errorMsg = extractSportsRpcErrorMessage(buyMemberResponse)
                    when {
                        errorCode == "CLUB_AMOUNT_NOT_ENOUGH" -> {
                            Log.sports("抢好友大战🧑‍🤝‍🧑能量不足，停止抢购[code=$errorCode][msg=$errorMsg]")
                            return
                        }

                        isClubRetryableConflict(errorCode, errorMsg) -> {
                            Log.sports("抢好友大战🧑‍🤝‍🧑成员或房间状态变化，刷新主页后重试[code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                            )
                            clubHomeJson = queryClubHomeForBattle() ?: return
                            continue@roomLoop
                        }

                        else -> {
                            Log.error(
                                TAG,
                                "抢好友大战🧑‍🤝‍🧑抢购失败[originBossId=${candidate.originBossId}][roomId=$roomId][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$buyMemberResponse"
                            )
                            return
                        }
                    }
                }

                Log.sports(if (matchedTarget) "抢好友大战🧑‍🤝‍🧑可抢目标能量不足或不可交易" else "抢好友大战🧑‍🤝‍🧑未匹配到配置中的可抢好友"
                )
                return
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "buyMember err:", t)
        }
    }

    /**
     * 使用主页快照中的动态价格买回被其他 boss 雇佣的自身成员。
     * buyBackMember 不需要 roomId、currentBossId 或 originBossId，不能沿用抢购参数。
     */
    internal fun buyBackSoldSelfMember() {
        try {
            val home = queryClubHomeForBattle() ?: return
            if (!isClubHomeEnabled(home)) return
            val memberList = home.optJSONObject("mainRoom")?.optJSONArray("memberList") ?: return
            val soldMember = (0 until memberList.length())
                .mapNotNull { memberList.optJSONObject(it) }
                .firstOrNull { member ->
                    member.optString("memberStatus").equals("SOLD", ignoreCase = true) &&
                        member.optString("memberId").isNotBlank()
                } ?: return
            val memberId = soldMember.optString("memberId")
            val priceInfo = soldMember.optJSONObject("priceInfo") ?: run {
                Log.error(TAG, "抢好友大战🧑‍🤝‍🧑买回成员缺少priceInfo[memberId=$memberId] raw=$soldMember")
                return
            }
            val price = priceInfo.optInt("price", -1)
            val energyBalance = home.optJSONObject("assetsInfo")?.optInt("energyBalance", 0) ?: 0
            if (price < 0 || price > energyBalance) {
                Log.sports("抢好友大战🧑‍🤝‍🧑买回成员能量不足或价格无效[price=$price,balance=$energyBalance]")
                return
            }

            val response = JSONObject(AntSportsRpcCall.buyBackMember(memberId, JSONObject(priceInfo.toString())))
            if (!isSportsRpcSuccess(response)) {
                Log.error(
                    TAG,
                    "抢好友大战🧑‍🤝‍🧑买回成员失败[memberId=$memberId]" +
                        "[code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}]" +
                        "[msg=${extractSportsRpcErrorMessage(response)}] raw=$response",
                )
                return
            }

            val refreshedHome = queryClubHomeForBattle() ?: return
            val stillSold = refreshedHome.optJSONObject("mainRoom")
                ?.optJSONArray("memberList")
                ?.let { refreshedMembers ->
                    (0 until refreshedMembers.length())
                        .mapNotNull { refreshedMembers.optJSONObject(it) }
                        .any { member ->
                            member.optString("memberId") == memberId &&
                                member.optString("memberStatus").equals("SOLD", ignoreCase = true)
                        }
                } == true
            if (stillSold) {
                Log.error(TAG, "抢好友大战🧑‍🤝‍🧑买回成员提交成功但主页仍显示SOLD[memberId=$memberId]")
            } else {
                Log.sports("抢好友大战🧑‍🤝‍🧑买回自身成员成功[消耗${price}能量]")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "buyBackSoldSelfMember err:", t)
        }
    }

    private fun queryClubHomeForBattle(): JSONObject? {
        val clubHomeJson = JSONObject(AntSportsRpcCall.queryClubHome())
        if (!isSportsRpcSuccess(clubHomeJson)) {
            Log.error(
                TAG,
                "抢好友主页快照查询失败[code=${extractSportsRpcErrorCode(clubHomeJson).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(clubHomeJson)}] raw=$clubHomeJson"
            )
            return null
        }
        return clubHomeJson
    }

    private fun isClubHomeEnabled(clubHomeJson: JSONObject): Boolean {
        if (clubHomeJson.optString("clubAuth", "") == "ENABLE") {
            return true
        }
        Log.sports("抢好友大战🧑‍🤝‍🧑未授权开启[clubAuth=${clubHomeJson.optString("clubAuth", "UNKNOWN")}]")
        return false
    }

    private fun unlockNextRoomsIfPossible(clubHomeJson: JSONObject): JSONObject {
        if (!::battleAutoUnlockRoom.isInitialized || battleAutoUnlockRoom.value != true) {
            return clubHomeJson
        }

        var latestHome = clubHomeJson
        var unlockCount = 0
        while (unlockCount < 10) {
            val unlockPrice = latestHome.optInt("nextRoomUnlockPrice", 0)
            if (unlockPrice <= 0) {
                return latestHome
            }
            val energyBalance = latestHome.optJSONObject("assetsInfo")?.optInt("energyBalance", 0) ?: 0
            if (energyBalance < unlockPrice) {
                Log.sports("抢好友大战🧑‍🤝‍🧑解锁新场地能量不足[balance=$energyBalance, price=$unlockPrice]")
                return latestHome
            }

            val unlockResp = JSONObject(AntSportsRpcCall.unlockNextRoom(energyBalance))
            if (isSportsRpcSuccess(unlockResp)) {
                unlockCount++
                Log.sports("抢好友大战🧑‍🤝‍🧑解锁新场地成功[price=$unlockPrice,balanceBefore=$energyBalance,nextPrice=${unlockResp.optInt("nextRoomUnlockPrice", 0)}]"
                )
                latestHome = queryClubHomeForBattle() ?: return latestHome
                continue
            }

            val errorCode = extractSportsRpcErrorCode(unlockResp)
            val errorMsg = extractSportsRpcErrorMessage(unlockResp)
            if (errorCode == "CLUB_AMOUNT_NOT_ENOUGH") {
                Log.sports("抢好友大战🧑‍🤝‍🧑解锁新场地能量不足[code=$errorCode][msg=$errorMsg]")
                return latestHome
            }
            if (isClubRetryableConflict(errorCode, errorMsg)) {
                Log.sports("抢好友大战🧑‍🤝‍🧑解锁场地遇到状态变化，刷新主页[code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                )
                return queryClubHomeForBattle() ?: latestHome
            }

            Log.error(
                TAG,
                "抢好友大战🧑‍🤝‍🧑解锁新场地失败[price=$unlockPrice,balance=$energyBalance][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$unlockResp"
            )
            return latestHome
        }
        Log.error(TAG, "抢好友大战🧑‍🤝‍🧑解锁新场地达到保护上限，停止解锁")
        return latestHome
    }

    private fun findEmptyClubRoom(clubHomeJson: JSONObject): JSONObject? {
        val roomList = clubHomeJson.optJSONArray("roomList") ?: return null
        for (i in 0 until roomList.length()) {
            val room = roomList.optJSONObject(i) ?: continue
            val memberList = room.optJSONArray("memberList")
            if (memberList == null || memberList.length() == 0) {
                return room
            }
        }
        return null
    }

    private fun queryMemberPriceRankingForBattle(coinBalance: Int): JSONObject? {
        val memberPriceJson = JSONObject(AntSportsRpcCall.queryMemberPriceRanking(coinBalance))
        if (!isSportsRpcSuccess(memberPriceJson)) {
            Log.error(
                TAG,
                "抢好友大战🧑‍🤝‍🧑queryMemberPriceRanking失败[coinBalance=$coinBalance][code=${extractSportsRpcErrorCode(memberPriceJson).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(memberPriceJson)}] raw=$memberPriceJson"
            )
            return null
        }
        return memberPriceJson
    }

    private fun collectClubMemberCandidates(memberPriceJson: JSONObject): List<ClubMemberCandidate> {
        val candidates = mutableListOf<ClubMemberCandidate>()

        val memberDetailList = memberPriceJson.optJSONArray("memberDetailList")
        if (memberDetailList != null) {
            for (i in 0 until memberDetailList.length()) {
                val memberModel = memberDetailList.optJSONObject(i)?.optJSONObject("memberModel") ?: continue
                val memberId = memberModel.optString("memberId", "")
                val originBossId = memberModel.optString("originBossId", "")
                if (memberId.isBlank() || originBossId.isBlank()) continue
                candidates.add(
                    ClubMemberCandidate(
                        currentBossId = memberModel.optString("currentBossId", ""),
                        memberId = memberId,
                        originBossId = originBossId,
                        price = memberModel.optJSONObject("priceInfo")?.optInt("price", Int.MAX_VALUE)
                            ?: memberModel.optInt("price", Int.MAX_VALUE)
                    )
                )
            }
        }

        val rankData = memberPriceJson.optJSONObject("rank")?.optJSONArray("data")
        if (rankData != null) {
            for (i in 0 until rankData.length()) {
                val item = rankData.optJSONObject(i) ?: continue
                val memberId = item.optString("memberId", "")
                val originBossId = item.optString("originBossId", "")
                if (memberId.isBlank() || originBossId.isBlank()) continue
                candidates.add(
                    ClubMemberCandidate(
                        currentBossId = item.optString("currentBossId", ""),
                        memberId = memberId,
                        originBossId = originBossId,
                        price = item.optInt("price", Int.MAX_VALUE)
                    )
                )
            }
        }

        return candidates.distinctBy { "${it.memberId}#${it.originBossId}" }
    }

    private fun shouldRobClubMember(originBossId: String): Boolean {
        var isTarget = originBossIdList.contains(originBossId)
        if (battleForFriendType.value == BattleForFriendType.DONT_ROB) {
            isTarget = !isTarget
        }
        return isTarget
    }

    private fun queryClubMemberForBattle(candidate: ClubMemberCandidate): JSONObject? {
        val clubMemberDetailJson = JSONObject(
            AntSportsRpcCall.queryClubMember(candidate.memberId, candidate.originBossId)
        )
        if (!isSportsRpcSuccess(clubMemberDetailJson) || !clubMemberDetailJson.has("member")) {
            Log.error(
                TAG,
                "抢好友大战🧑‍🤝‍🧑queryClubMember失败[memberId=${candidate.memberId}][originBossId=${candidate.originBossId}][code=${extractSportsRpcErrorCode(clubMemberDetailJson).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(clubMemberDetailJson)}] raw=$clubMemberDetailJson"
            )
            return null
        }
        FriendCapabilityRecorder.record(
            candidate.originBossId,
            "SPORTS",
            FriendCapabilityState.OPEN,
            "AntSports.queryClubMember"
        )
        return clubMemberDetailJson.optJSONObject("member")
    }

    private fun isClubRetryableConflict(errorCode: String, errorMsg: String): Boolean {
        val text = "$errorCode $errorMsg"
        return errorCode == "CLUB_MEMBER_TRADE_PROTECT" ||
            errorCode == "CLUB_MEMBER_CHANGED" ||
            text.contains("独处") ||
            text.contains("保护") ||
            text.contains("变化") ||
            text.contains("已被抢")
    }

    // ---------------------------------------------------------------------
    // 健康岛任务处理器（内部类）
    // ---------------------------------------------------------------------

    private data class RightsCenterDropdownRewardSnapshot(
        val encryptValue: String,
        val energyNum: Int?,
        val taskId: String,
        val showGlideReward: Boolean?,
    )

    private data class RightsCenterDropdownQuery(
        val queried: Boolean,
        val rewardObjectPresent: Boolean,
        val reward: RightsCenterDropdownRewardSnapshot?,
    )

    private data class NeverlandTaskCenterQuery(
        val queried: Boolean,
        val task: JSONObject?,
        val rewardBubble: JSONObject? = null,
    )

    /**
     * @brief 健康岛任务处理器
     *
     * <p>整体流程：</p>
     * <ol>
     *   <li>签到（querySign + takeSign）</li>
     *   <li>任务大厅循环处理（queryTaskCenter + taskSend / adtask.finish）</li>
     *   <li>健康岛浏览任务（queryTaskInfo + energyReceive）</li>
     *   <li>捡泡泡（queryBubbleTask + pickBubbleTaskEnergy）</li>
     *   <li>走路建造 / 旧版行走（queryBaseinfo + queryMapInfo/Build/WalkGrid 等）</li>
     * </ol>
     */
    @Suppress("GrazieInspection")
    inner class NeverlandTaskHandler {

        private val TAG = "Neverland"

        // 任务大厅/签到/建造按最新抓包固定运动首页 source；泡泡可独立记忆可用辅助 source。
        private var activeNeverlandSource: String = NEVERLAND_SOURCE_SPORT_HOME
        private var activeNeverlandAuxSource: String = NEVERLAND_SOURCE_SPORT_HOME
        private val strategyBubbleState = TaskFlowExecutionState()

        private fun neverlandRewardUnavailableFlag(mapId: String): String {
            return StatusFlags.FLAG_NEVERLAND_REWARD_UNAVAILABLE_PREFIX + mapId
        }

        private fun isNeverlandRewardUnavailableToday(mapId: String): Boolean {
            return mapId.isNotBlank() && Status.hasFlagToday(neverlandRewardUnavailableFlag(mapId))
        }

        private fun markNeverlandRewardUnavailableToday(mapId: String) {
            if (mapId.isNotBlank()) {
                Status.setFlagToday(neverlandRewardUnavailableFlag(mapId))
            }
        }

        private fun neverlandBubbleRewardReceivedFlag(recordId: String): String =
            StatusFlags.FLAG_NEVERLAND_BUBBLE_REWARD_RECEIVED_PREFIX + recordId

        private fun neverlandBubbleEncryptReceivedFlag(encryptValue: String): String =
            StatusFlags.FLAG_NEVERLAND_BUBBLE_ENCRYPT_RECEIVED_PREFIX + encryptValue

        private fun neverlandRightsCenterDropdownReceivedFlag(encryptValue: String): String =
            StatusFlags.FLAG_NEVERLAND_RIGHTS_CENTER_DROPDOWN_RECEIVED_PREFIX + encryptValue

        private fun neverlandTaskDoneFlag(taskId: String): String =
            StatusFlags.FLAG_NEVERLAND_TASK_DONE_PREFIX + taskId

        private fun isNeverlandBubbleRewardReceivedToday(recordId: String): Boolean =
            recordId.isNotBlank() && Status.hasFlagToday(neverlandBubbleRewardReceivedFlag(recordId))

        private fun markNeverlandBubbleRewardReceivedToday(recordId: String) {
            if (recordId.isNotBlank()) {
                Status.setFlagToday(neverlandBubbleRewardReceivedFlag(recordId))
            }
        }

        private fun isNeverlandBubbleEncryptReceivedToday(encryptValue: String): Boolean =
            encryptValue.isNotBlank() && Status.hasFlagToday(neverlandBubbleEncryptReceivedFlag(encryptValue))

        private fun markNeverlandBubbleEncryptReceivedToday(encryptValue: String) {
            if (encryptValue.isNotBlank()) {
                Status.setFlagToday(neverlandBubbleEncryptReceivedFlag(encryptValue))
            }
        }

        private fun isNeverlandRightsCenterDropdownReceivedToday(encryptValue: String): Boolean =
            encryptValue.isNotBlank() && Status.hasFlagToday(neverlandRightsCenterDropdownReceivedFlag(encryptValue))

        private fun markNeverlandRightsCenterDropdownReceivedToday(encryptValue: String) {
            if (encryptValue.isNotBlank()) {
                Status.setFlagToday(neverlandRightsCenterDropdownReceivedFlag(encryptValue))
            }
        }

        private fun isNeverlandTaskDoneToday(taskId: String): Boolean =
            taskId.isNotBlank() && Status.hasFlagToday(neverlandTaskDoneFlag(taskId))

        private fun markNeverlandTaskDoneToday(taskId: String) {
            if (taskId.isNotBlank()) {
                Status.setFlagToday(neverlandTaskDoneFlag(taskId))
            }
        }

        private fun candidateNeverlandSources(): List<String> {
            return (listOf(activeNeverlandAuxSource, activeNeverlandSource) + NEVERLAND_SOURCE_CANDIDATES)
                .distinct()
        }

        private fun rememberNeverlandAuxSource(source: String) {
            activeNeverlandAuxSource = source
        }

        private fun extractNeverlandViewSeconds(task: JSONObject, defaultSeconds: Int = 15): Int {
            val direct = task.optInt("viewSec", 0)
            val floating = task.optJSONObject("floatingBallVO")?.optInt("timeSeconds", 0) ?: 0
            val nestedFloating = task.optJSONObject("taskCenterTaskVO")
                ?.optJSONObject("floatingBallVO")
                ?.optInt("timeSeconds", 0) ?: 0
            return max(max(direct, floating), nestedFloating).takeIf { it > 0 } ?: defaultSeconds
        }

        /**
         * @brief 健康岛任务入口
         */
        fun runNeverland() {
            try {
                if (ApplicationHookConstants.isOffline()) return
                activeNeverlandSource = NEVERLAND_SOURCE_SPORT_HOME
                activeNeverlandAuxSource = activeNeverlandSource
                Log.sports("开始执行健康岛任务")
                if (neverlandTask.value == true) {
                    receiveNeverlandOfflineAwards()
                    if (ApplicationHookConstants.isOffline()) return
                    // 1. 签到
                    neverlandDoSign()
                    if (ApplicationHookConstants.isOffline()) return
                    // 2. 任务大厅循环处理
                    loopHandleTaskCenter()
                    if (ApplicationHookConstants.isOffline()) return
                    // 3. 浏览任务
                    handleHealthIslandTask()
                    if (ApplicationHookConstants.isOffline()) return
                    // 4. 权益中心下拉奖励
                    receiveRightsCenterDropdownReward()
                    if (ApplicationHookConstants.isOffline()) return
                    // 5. 捡泡泡
                    neverlandPickAllBubble()
                }
                if (ApplicationHookConstants.isOffline()) return

                if (sportsEnergyExchange.value == true) {
                    sportsEnergyExchange()
                }
                if (ApplicationHookConstants.isOffline()) return

                if (neverlandGrid.value == true) {
                    // 先兑换已选权益，再用剩余能量建造。
                    neverlandAutoTask()
                }

                Log.sports("健康岛任务结束")
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "runNeverland err:", t)
            }
        }

        // ---------------------------------------------------------------
        // 1. 健康岛签到
        // ---------------------------------------------------------------

        /**
         * @brief 健康岛签到流程
         */
        private fun neverlandDoSign() {
            try {
                if (Status.hasFlagToday(StatusFlags.FLAG_NEVERLAND_SIGN_DONE)) return

                Log.sports("健康岛 · 检查签到状态")
                val source = activeNeverlandSource
                val jo = JSONObject(AntSportsRpcCall.NeverlandRpcCall.querySign(3, source))

                if (!ResChecker.checkRes(TAG, "查询签到失败:", jo) ||
                    !ResChecker.checkRes(TAG, jo) ||
                    jo.optJSONObject("data") == null
                ) {
                    val errorCode = jo.optString("errorCode", "")
                    if ("ALREADY_SIGN_IN" == errorCode) {
                        Status.setFlagToday(StatusFlags.FLAG_NEVERLAND_SIGN_DONE)
                    }
                    return
                }

                val data = jo.getJSONObject("data")
                val signInfo = data.optJSONObject("continuousSignInfo")
                if (signInfo != null && signInfo.optBoolean("signedToday", false)) {
                    Log.sports("今日已签到 ✔ 连续：${signInfo.optInt("continuitySignedDayCount")} 天"
                    )
                    Status.setFlagToday(StatusFlags.FLAG_NEVERLAND_SIGN_DONE)
                    return
                }

                Log.sports("健康岛 · 正在签到…")
                val signRes = JSONObject(AntSportsRpcCall.NeverlandRpcCall.takeSign(3, source))

                if (!ResChecker.checkRes(TAG, "签到失败:", signRes) ||
                    !ResChecker.checkRes(TAG, signRes) ||
                    signRes.optJSONObject("data") == null
                ) {
                    val errorCode = signRes.optString("errorCode", "")
                    if ("ALREADY_SIGN_IN" == errorCode) {
                        Status.setFlagToday(StatusFlags.FLAG_NEVERLAND_SIGN_DONE)
                    }
                    Log.error(TAG, "takeSign raw=$signRes")
                    return
                }

                val signData = signRes.getJSONObject("data")
                val reward = signData.optJSONObject("continuousDoSignInVO")
                val rewardAmount = reward?.optInt("rewardAmount", 0) ?: 0
                val rewardType = reward?.optString("rewardType", "") ?: ""
                val signInfoAfter = signData.optJSONObject("continuousSignInfo")
                val newContinuity = signInfoAfter?.optInt("continuitySignedDayCount", -1) ?: -1

                Log.sports(
                    "健康岛签到成功 🎉 +" + rewardAmount + rewardType +
                        " 连续：" + newContinuity + " 天"
                )
                Status.setFlagToday(StatusFlags.FLAG_NEVERLAND_SIGN_DONE)
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "neverlandDoSign err:$t", t)
            }
        }

        // ---------------------------------------------------------------
        // 2. 任务大厅循环处理
        // ---------------------------------------------------------------

        /**
         * @brief 循环处理健康岛任务大厅中的健康岛自有任务
         */
        fun loopHandleTaskCenter() {
            if (ApplicationHookConstants.isOffline() || neverlandTask.value != true) return
            cancelPersistentChildTask("healthIslandCenter")
            TaskFlowEngine(object : TaskFlowAdapter {
                override val moduleName = SPORTS_TASK_BLACKLIST_MODULE
                override val flowName = "健康岛任务大厅"
                override val continueCurrentRoundOnRetryableFailure = true
                override fun query() = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryTaskCenter(
                    activeNeverlandSource, LocationHelper.requireCityCode()))
                override fun isQuerySuccess(response: JSONObject) = isSportsRpcSuccess(response)
                override fun isQueryComplete(response: JSONObject) = response.optJSONObject("data")?.let {
                    extractNeverlandTaskCenterTasks(it, activeNeverlandSource) != null
                } == true
                override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                    val tasks = response.optJSONObject("data")?.let {
                        extractNeverlandTaskCenterTasks(it, activeNeverlandSource)
                    } ?: return emptyList()
                    return tasks.map { task ->
                        val id = neverlandTaskIdAliases(task).firstOrNull().orEmpty()
                        val status = task.optString("taskStatus")
                        if (isNeverlandTaskTerminalStatus(status)) {
                            markNeverlandTaskDoneToday(id)
                        }
                        TaskFlowItem(id, task.optString("title", task.optString("taskName", id)), status,
                            type = task.optString("taskType"), sceneCode = "MED_TASK_HALL", raw = task,
                            blacklistKeys = listOf(id), progress = status)
                    }
                }
                override fun mapPhase(item: TaskFlowItem) = when {
                    item.id.isBlank() -> TaskFlowPhase.UNKNOWN
                    isNeverlandTaskDoneToday(item.id) || isNeverlandTaskTerminalStatus(item.status) -> TaskFlowPhase.TERMINAL
                    item.status == "TO_RECEIVE" -> TaskFlowPhase.REWARD_READY
                    item.status == "NOT_SIGNUP" -> TaskFlowPhase.BUSINESS_ACTION
                    item.type in setOf("PROMOKERNEL_TASK", "LIGHT_TASK") &&
                        item.status in setOf("INIT", "SIGNUP_COMPLETE") -> TaskFlowPhase.READY_TO_COMPLETE
                    else -> TaskFlowPhase.UNKNOWN
                }
                override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                    val task = checkNotNull(item.raw).put("scene", "MED_TASK_HALL")
                    if (task.optString("source").isBlank()) task.put("source", activeNeverlandSource)
                    val rpc: String
                    val response: JSONObject
                    if (item.type == "LIGHT_TASK") {
                        val bizId = task.optString("bizId").ifBlank {
                            task.optJSONObject("logExtMap")?.optString("bizId").orEmpty()
                        }
                        if (bizId.isBlank()) return TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                            rpc = "finish", message = "LIGHT_TASK缺少bizId", raw = task.toString())
                        rpc = "finish"
                        response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.finish(bizId))
                    } else {
                        rpc = "taskSend"
                        response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.taskSend(task))
                    }
                    val accepted = isSportsRpcSuccess(response) ||
                        (item.type == "LIGHT_TASK" && response.optString("errCode") == "0") ||
                        classifySportsTaskFailure(response) == TaskRpcFailureType.TERMINAL_DONE
                    if (!accepted) return TaskFlowActionResult.failure(classifySportsTaskFailure(response),
                        code = extractSportsRpcErrorCode(response), message = extractSportsRpcErrorMessage(response),
                        rpc = rpc, raw = response.toString(), detail = "taskId=${item.id}",
                        continueCurrentRoundOnFailure = true)
                    return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION,
                        message = "本轮回查任务状态", rpc = rpc, raw = response.toString()).copy(submissionStarted = true)
                }
                override fun receive(item: TaskFlowItem): TaskFlowActionResult {
                    val task = checkNotNull(item.raw).put("scene", "MED_TASK_HALL")
                    if (task.optString("source").isBlank()) task.put("source", activeNeverlandSource)
                    val response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.taskReceive(task))
                    if (!isSportsRpcSuccess(response) && classifySportsTaskFailure(response) != TaskRpcFailureType.TERMINAL_DONE)
                        return TaskFlowActionResult.failure(classifySportsTaskFailure(response),
                            code = extractSportsRpcErrorCode(response), message = extractSportsRpcErrorMessage(response),
                            rpc = "taskReceive", raw = response.toString(), detail = "taskId=${item.id}",
                            continueCurrentRoundOnFailure = true)
                    return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION,
                        message = "本轮回查领奖状态", rpc = "taskReceive", raw = response.toString()).copy(submissionStarted = true)
                }
                override fun isPendingActionResolved(item: TaskFlowItem, action: TaskFlowAction,
                    response: JSONObject, items: List<TaskFlowItem>): Boolean {
                    if (!isQuerySuccess(response) || !isQueryComplete(response)) return false
                    if (isNeverlandTaskDoneToday(item.id)) return true
                    val current = items.firstOrNull { candidate ->
                        candidate.raw?.let { isSameNeverlandTask(it, checkNotNull(item.raw)) } == true
                    }
                    if (action == TaskFlowAction.COMPLETE && current?.status == "TO_RECEIVE") return true
                    val confirmed = current?.let { isNeverlandTaskTerminalStatus(it.status) } == true ||
                        (current == null && (action == TaskFlowAction.RECEIVE || item.type == "LIGHT_TASK"))
                    if (confirmed) {
                        markNeverlandTaskDoneToday(item.id)
                    }
                    return confirmed
                }
                override fun logInfo(message: String) = Log.sports(message)
                override fun logError(message: String) = Log.error(TAG, message)
            }).run()
        }

        /**
         * 从服务端已知任务容器提取任务；容器缺失属于查询失败，不视为空列表。
         */
        private fun extractNeverlandTaskCenterTasks(data: JSONObject, source: String): List<JSONObject>? {
            var hasTaskContainer = false
            val tasksByKey = linkedMapOf<String, JSONObject>()

            fun appendTasks(taskArray: JSONArray?) {
                if (taskArray == null) {
                    return
                }
                hasTaskContainer = true
                for (index in 0 until taskArray.length()) {
                    val rawTask = taskArray.optJSONObject(index) ?: continue
                    val task = normalizeNeverlandCenterTask(rawTask, source)
                    val key = neverlandTaskKey(task).ifBlank { "raw:${rawTask}" }
                    tasksByKey.putIfAbsent(key, task)
                }
            }

            listOf("taskCenterTaskVOS", "taskCenterTaskList", "taskList").forEach { key ->
                if (data.has(key)) {
                    appendTasks(data.optJSONArray(key))
                }
            }
            listOf("taskCenterTaskGroups", "taskGroupList", "taskCenterTaskGroupVOS").forEach { groupKey ->
                val groups = data.optJSONArray(groupKey) ?: return@forEach
                hasTaskContainer = true
                for (index in 0 until groups.length()) {
                    val group = groups.optJSONObject(index) ?: continue
                    listOf("taskCenterTaskVOS", "taskCenterTaskList", "taskList").forEach { taskKey ->
                        if (group.has(taskKey)) {
                            appendTasks(group.optJSONArray(taskKey))
                        }
                    }
                }
            }
            return if (hasTaskContainer) tasksByKey.values.toList() else null
        }

        /**
         * @brief 处理单个大厅任务
         */
        private fun normalizeNeverlandCenterTask(
            task: JSONObject,
            source: String,
            fallbackTaskId: String = "",
            fallbackTitle: String = ""
        ): JSONObject {
            return JSONObject(task.toString()).apply {
                val normalizedTaskId = sequenceOf(
                    optString("taskId"),
                    optString("id"),
                    optString("taskCenterTaskId"),
                    optString("taskRecordId"),
                    optString("bizId"),
                    optString("bizNo"),
                    fallbackTaskId,
                ).firstOrNull { it.isNotBlank() }.orEmpty()
                if (normalizedTaskId.isNotBlank() && optString("taskId").isBlank()) {
                    put("taskId", normalizedTaskId)
                }
                if (optString("id").isBlank() && normalizedTaskId.isNotBlank()) {
                    put("id", normalizedTaskId)
                }
                if (optString("title").isBlank() && fallbackTitle.isNotBlank()) {
                    put("title", fallbackTitle)
                }
                put("scene", "MED_TASK_HALL")
                if (optString("source").isBlank()) {
                    put("source", source)
                }
            }
        }

        private fun handleSingleTask(
            task: JSONObject,
            queryTask: (JSONObject) -> NeverlandTaskCenterQuery,
        ): Boolean {
            val taskKey = neverlandTaskIdAliases(task).firstOrNull().orEmpty()
            val receive = task.optString("taskStatus") == "TO_RECEIVE"
            val failureKey = JSONArray(listOf("健康岛任务大厅", "MED_TASK_HALL", task.optString("taskType"),
                taskKey, task.optString("recordId"), receive, if (receive) task.optString("assetId") else "")).toString()
            if (taskKey.isNotBlank() && failureKey in TaskBlacklist.getBlacklist(SPORTS_TASK_BLACKLIST_MODULE)) {
                Log.sports("健康岛任务当日已失败，跳过同一动作[taskId=$taskKey]")
                return true
            }
            val completed = run {
                try {
                    val title = task.optString("title", "未知任务")
                    val type = task.optString("taskType", "")
                    val status = task.optString("taskStatus", "")

                    if (taskKey.isBlank()) {
                        Log.error(TAG, "健康岛任务缺少稳定 taskId raw=$task")
                        return@run false
                    }

                    Log.sports("任务：[$title] 状态：$status 类型：$type")

                    if (isNeverlandTaskDoneToday(taskKey)) {
                        Log.sports("健康岛任务[$title]今日已完成，跳过重复动作[taskId=$taskKey]")
                        return@run true
                    }

                    if ("TO_RECEIVE" == status) {
                        try {
                            task.put("scene", "MED_TASK_HALL")
                            if (!task.has("source")) {
                                task.put("source", activeNeverlandSource)
                            }

                            val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.taskReceive(task))
                            val actionAcknowledged = isSportsRpcSuccess(res) ||
                                classifySportsTaskFailure(res) == TaskRpcFailureType.TERMINAL_DONE
                            if (actionAcknowledged) {
                                val data = unwrapSportsRpcPayload(res).optJSONObject("data")
                                var rewardDetail = ""
                                val items = data?.optJSONArray("userItems")
                                if (items != null) {
                                    val sb = StringBuilder()
                                    for (i in 0 until items.length()) {
                                        val item = items.optJSONObject(i)
                                        if (item == null) {
                                            Log.error(TAG, "健康岛奖励展示条目格式错误[index=$i] raw=${items.opt(i)}")
                                            continue
                                        }
                                        val name = item.optString("name", "未知奖励")
                                        sb.append("[").append(name)
                                        item.opt("modifyCount")?.toString()?.toIntOrNull()?.let { amount ->
                                            sb.append(" +").append(amount)
                                        }
                                        item.opt("count")?.toString()?.toIntOrNull()?.let { total ->
                                            sb.append(" (余:").append(total).append(")")
                                        }
                                        sb.append("] ")
                                    }
                                    rewardDetail = sb.toString()
                                }
                                if (!confirmNeverlandTaskTerminalAfterAction(task, "领取奖励", queryTask)) {
                                    Log.error(TAG, "健康岛任务奖励领取未确认成功：$title[taskId=$taskKey]")
                                    return@run false
                                }
                                Log.sports("完成[$title]✔$rewardDetail")
                                return@run true
                            }

                            val errorCode = extractSportsRpcErrorCode(res)
                            val errorMsg = extractSportsRpcErrorMessage(res)
                            Log.error(TAG, "❌ 奖励领取失败 [$errorCode]: $errorMsg")
                            return@run false
                        } catch (e: Exception) {
                            if (e is CancellationException || e is InterruptedException) throw e
                            Log.error(TAG, "领取流程异常: ${e.message}")
                            return@run false
                        }
                    }

                    if ("SIGNUP_COMPLETE" == status || "INIT" == status) {
                        return@run when (type) {
                            "PROMOKERNEL_TASK" -> handlePromoKernelTask(task, title, queryTask)
                            "LIGHT_TASK" -> handleLightTask(task, title, queryTask)
                            else -> {
                                Log.error(TAG, "未处理的任务类型：$type")
                                false
                            }
                        }
                    }

                    if (isNeverlandTaskTerminalStatus(status)) {
                        markNeverlandTaskDoneToday(taskKey)
                        Log.sports("健康岛任务已处于终态[$title][taskId=$taskKey][status=$status]")
                        return@run true
                    }

                    Log.sports("任务状态为 $status，跳过执行")
                    true
                } catch (e: Exception) {
                    if (e is CancellationException || e is InterruptedException) throw e
                    Log.printStackTrace(TAG, "handleSingleTask 异常", e)
                    false
                }
            }
            if (!completed && taskKey.isNotBlank()) {
                TaskExecutionReport.current()?.ensureCurrent()
                TaskBlacklist.addToBlacklist(SPORTS_TASK_BLACKLIST_MODULE, failureKey, task.optString("title", taskKey))
            }
            return completed
        }

        // ---------------------------------------------------------------
        // 3. PROMOKERNEL_TASK / LIGHT_TASK 处理
        // ---------------------------------------------------------------

        private fun handlePromoKernelTask(
            task: JSONObject,
            title: String,
            queryTask: (JSONObject) -> NeverlandTaskCenterQuery,
        ): Boolean {
            return try {
                task.put("scene", "MED_TASK_HALL")
                if (task.optString("source", "").isBlank()) {
                    task.put("source", activeNeverlandSource)
                }
                val taskId = neverlandTaskIdAliases(task).firstOrNull().orEmpty()
                if (taskId.isBlank()) {
                    Log.error(TAG, "健康岛活动任务缺少稳定 taskId raw=$task")
                    return false
                }
                val taskKey = taskId
                val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.taskSend(task))
                if (!ResChecker.checkRes(TAG, res)) {
                    Log.error(TAG, "taskSend 失败: $task 响应：$res")
                    return false
                }

                val refreshed = queryTask(task)
                if (!refreshed.queried) {
                    Log.error(TAG, "活动任务完成确认查询失败：$title[taskId=$taskId]")
                    return false
                }
                val rewardBubble = refreshed.rewardBubble
                if (rewardBubble != null) {
                    val recordId = rewardBubble.optString("medEnergyBallInfoRecordId").trim()
                    val rewardStatus = rewardBubble.optString("bubbleTaskStatus")
                    if (recordId.isBlank()) {
                        Log.error(TAG, "活动任务奖励泡泡缺少领取记录：$title[taskId=$taskId]")
                        return false
                    }
                    if (isNeverlandBubbleTerminal(rewardStatus)) {
                        markNeverlandBubbleRewardReceivedToday(recordId)
                        markNeverlandTaskDoneToday(taskKey)
                        Log.sports("活动任务奖励已处于终态：$title[taskId=$taskId][recordId=$recordId]")
                        return true
                    }
                    if (!isNeverlandBubbleReceivable(rewardStatus)) {
                        Log.error(TAG, "活动任务未完成：$title[taskId=$taskId][status=$rewardStatus]")
                        return false
                    }
                    val source = task.getString("source")
                    val pick = JSONObject(
                        AntSportsRpcCall.NeverlandRpcCall.pickBubbleTaskEnergy(
                            listOf(recordId), source, pickAllEnergyBall = false,
                        )
                    )
                    val actionAcknowledged = isSportsRpcSuccess(pick) ||
                        classifySportsTaskFailure(pick) == TaskRpcFailureType.TERMINAL_DONE
                    if (!actionAcknowledged) {
                        Log.error(TAG, "活动任务奖励泡泡领取失败：$title[taskId=$taskId][recordId=$recordId] raw=$pick")
                        return false
                    }
                    val receipt = queryTask(task)
                    val remaining = receipt.rewardBubble
                    if (!receipt.queried || (remaining != null &&
                        remaining.optString("medEnergyBallInfoRecordId") == recordId &&
                        !isNeverlandBubbleTerminal(remaining.optString("bubbleTaskStatus")))) {
                        Log.error(TAG, "活动任务奖励领取未确认成功：$title[taskId=$taskId][recordId=$recordId]")
                        return false
                    }
                    markNeverlandBubbleRewardReceivedToday(recordId)
                    markNeverlandTaskDoneToday(taskKey)
                    val data = unwrapSportsRpcPayload(pick).optJSONObject("data")
                    Log.sports("活动任务奖励领取已确认：$title[taskId=$taskId][recordId=$recordId] 能量+${data?.optString("changeAmount", "0") ?: "0"}")
                    return true
                }
                val refreshedTask = refreshed.task
                if (refreshedTask == null) {
                    Log.error(TAG, "活动任务完成后未查到对应任务或奖励：$title[taskId=$taskId]")
                    return false
                }
                val refreshedStatus = refreshedTask.optString("taskStatus", "")
                return when {
                    isNeverlandTaskRewardReadyStatus(refreshedStatus) -> {
                        handleSingleTask(refreshedTask, queryTask)
                    }

                    isNeverlandTaskTerminalStatus(refreshedStatus) -> {
                        markNeverlandTaskDoneToday(taskKey)
                        Log.sports("活动任务状态已刷新：$title[taskId=$taskId] -> $refreshedStatus")
                        true
                    }

                    else -> {
                        Log.error(TAG, "活动任务完成失败：$title[taskId=$taskId][status=$refreshedStatus]")
                        false
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException || e is InterruptedException) throw e
                Log.printStackTrace(TAG, "handlePromoKernelTask 处理 PROMOKERNEL_TASK 异常（$title）", e)
                false
            }
        }

        private fun neverlandTaskIdAliases(task: JSONObject): Set<String> =
            listOf("id", "taskId", "taskCenterTaskId", "taskRecordId", "bizId", "bizNo", "outBizNo")
                .map { key -> task.optString(key).trim() }
                .filter { it.isNotBlank() }
                .toSet()

        private fun neverlandTaskKey(task: JSONObject): String {
            val taskId = neverlandTaskIdAliases(task).firstOrNull()
            if (!taskId.isNullOrBlank()) {
                return taskId
            }
            return listOf(
                task.optString("taskType"),
                task.optString("taskAction"),
                task.optString("source"),
            ).filter { it.isNotBlank() }.joinToString("::")
        }

        private fun isSameNeverlandTask(candidate: JSONObject, targetTask: JSONObject): Boolean {
            val targetIds = neverlandTaskIdAliases(targetTask)
            return targetIds.isNotEmpty() &&
                neverlandTaskIdAliases(candidate).intersect(targetIds).isNotEmpty()
        }

        private fun confirmNeverlandTaskTerminalAfterAction(
            task: JSONObject,
            action: String,
            queryTask: (JSONObject) -> NeverlandTaskCenterQuery,
        ): Boolean {
            val taskId = neverlandTaskIdAliases(task).firstOrNull().orEmpty()
            if (taskId.isBlank()) {
                Log.error(TAG, "健康岛任务${action}缺少稳定 taskId，无法确认状态 raw=$task")
                return false
            }
            val refreshed = queryTask(task)
            if (!refreshed.queried) {
                Log.sports("健康岛任务${action}动作已返回，但任务中心刷新失败[taskId=$taskId]")
                return false
            }
            if (refreshed.rewardBubble != null) {
                Log.sports("健康岛任务${action}动作已返回，但同任务仍有关联奖励泡泡[taskId=$taskId]，保留泡泡领取确认")
                return false
            }
            val refreshedTask = refreshed.task
            if (refreshedTask != null &&
                isNeverlandTaskTerminalStatus(refreshedTask.optString("taskStatus", ""))
            ) {
                markNeverlandTaskDoneToday(taskId)
                return true
            }
            if (refreshedTask == null) {
                markNeverlandTaskDoneToday(taskId)
                Log.sports(
                    "健康岛任务${action}请求已返回，任务列表中已无该任务" +
                        "[taskId=$taskId]",
                )
                return true
            }
            Log.sports(
                "健康岛任务${action}动作已返回，但同任务仍未终态" +
                    "[taskId=$taskId,status=${refreshedTask.optString("taskStatus", "UNKNOWN")}]",
            )
            return false
        }

        private fun isNeverlandTaskRewardReadyStatus(status: String): Boolean {
            return status == "TO_RECEIVE"
        }

        private fun isNeverlandTaskTerminalStatus(status: String): Boolean {
            return when (status.uppercase(Locale.ROOT)) {
                "RECEIVED", "RECEIVE_SUCCESS", "FINISHED", "DONE", "COMPLETED" -> true
                else -> false
            }
        }

        // ---------------------------------------------------------------
        // 3. 健康岛浏览任务
        // ---------------------------------------------------------------

        /**
         * @brief 处理健康岛浏览任务（LIGHT_FEEDS_TASK）
         */
        fun handleHealthIslandTask() {
            if (ApplicationHookConstants.isOffline() || neverlandTask.value != true) return
            cancelPersistentChildTask("healthIsland")
            TaskFlowEngine(object : TaskFlowAdapter {
                override val moduleName = SPORTS_TASK_BLACKLIST_MODULE
                override val flowName = "健康岛浏览任务"
                override val continueCurrentRoundOnRetryableFailure = true
                override fun query(): JSONObject {
                    val tasks = queryHealthIslandFeedTaskInfos() ?: return JSONObject().put("success", false)
                    return JSONObject().put("success", true).put("taskInfos", JSONArray(tasks))
                }
                override fun isQuerySuccess(response: JSONObject) = response.optBoolean("success")
                override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                    val tasks = response.getJSONArray("taskInfos")
                    return (0 until tasks.length()).map { index ->
                        val task = tasks.getJSONObject(index)
                        val id = task.optString("encryptValue")
                        TaskFlowItem(id, task.optString("title", task.optString("taskName", "浏览任务")),
                            if (isHealthIslandFeedTaskTerminal(task)) "RECEIVED" else "READY",
                            type = "LIGHT_FEEDS_TASK", sceneCode = "health-island", raw = task,
                            blacklistKeys = listOf(id, task.optString("lightTaskId")).filter { it.isNotBlank() })
                    }.distinctBy { it.id }
                }
                override fun mapPhase(item: TaskFlowItem) = when {
                    item.id.isBlank() -> TaskFlowPhase.UNKNOWN
                    item.status == "RECEIVED" || isNeverlandBubbleEncryptReceivedToday(item.id) -> TaskFlowPhase.TERMINAL
                    else -> TaskFlowPhase.REWARD_READY
                }
                override fun receive(item: TaskFlowItem): TaskFlowActionResult {
                    val task = checkNotNull(item.raw)
                    val response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.energyReceive(
                        item.id, task.optInt("energyNum"), "LIGHT_FEEDS_TASK",
                        task.optString("lightTaskId").takeIf { it.isNotBlank() }, activeNeverlandSource))
                    if (!isSportsRpcSuccess(response) &&
                        classifySportsTaskFailure(response) != TaskRpcFailureType.TERMINAL_DONE) {
                        return TaskFlowActionResult.failure(classifySportsTaskFailure(response),
                            code = extractSportsRpcErrorCode(response), message = extractSportsRpcErrorMessage(response),
                            rpc = "energyReceive", raw = response.toString(), detail = "encryptValue=${item.id}",
                            continueCurrentRoundOnFailure = true)
                    }
                    return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION,
                        message = "等待本批次浏览领奖回查", rpc = "energyReceive", raw = response.toString())
                        .copy(submissionStarted = true)
                }
                override fun isPendingActionResolved(item: TaskFlowItem, action: TaskFlowAction,
                    response: JSONObject, items: List<TaskFlowItem>): Boolean {
                    if (action != TaskFlowAction.RECEIVE || !isQuerySuccess(response)) return false
                    val matching = items.filter { it.id == item.id }
                    val confirmed = matching.isEmpty() || matching.all { it.status == "RECEIVED" }
                    if (confirmed) markNeverlandBubbleEncryptReceivedToday(item.id)
                    return confirmed
                }
                override fun logInfo(message: String) = Log.sports(message)
                override fun logError(message: String) = Log.error(TAG, message)
            }).run()
        }

        private fun queryHealthIslandFeedTaskInfos(): List<JSONObject>? {
            val response = JSONObject(
                AntSportsRpcCall.NeverlandRpcCall.queryTaskInfo(
                    "health-island",
                    "LIGHT_FEEDS_TASK",
                ),
            )
            if (!ResChecker.checkRes(TAG, "查询健康岛浏览任务失败:", response)) {
                Log.error(TAG, "健康岛浏览任务查询失败 raw=$response")
                return null
            }
            val taskInfos = response.optJSONObject("data")?.let { data ->
                if (data.length() == 0) JSONArray() else data.optJSONArray("taskInfos")
            } ?: run {
                Log.error(TAG, "健康岛浏览任务查询缺少taskInfos raw=$response")
                return null
            }
            val tasks = mutableListOf<JSONObject>()
            for (index in 0 until taskInfos.length()) {
                taskInfos.optJSONObject(index)?.let(tasks::add)
            }
            return tasks
        }

        private fun isHealthIslandFeedTaskTerminal(task: JSONObject): Boolean =
            sequenceOf(
                task.optString("taskStatus", ""),
                task.optString("status", ""),
                task.optString("bubbleTaskStatus", ""),
            ).any { status ->
                isNeverlandTaskTerminalStatus(status) || isNeverlandBubbleTerminal(status)
            }

        /**
         * 权益中心下拉奖励的 ACK 不能直接写本地标识，必须用同一权益中心快照确认对象已消失或不可领取。
         */
        private fun receiveRightsCenterDropdownReward(): Boolean {
            val beforeQuery = queryRightsCenterDropdownReward()
            if (!beforeQuery.queried) {
                return false
            }
            val before = beforeQuery.reward ?: return false
            if (before.showGlideReward != true) {
                return before.showGlideReward == false
            }
            val energyNum = before.energyNum
            if (before.encryptValue.isBlank() || before.taskId.isBlank() || energyNum == null) {
                Log.error(TAG, "健康岛权益中心下拉奖励缺少稳定领取字段，保留后续查询")
                return false
            }
            if (isNeverlandRightsCenterDropdownReceivedToday(before.encryptValue)) {
                Log.sports("健康岛权益中心下拉奖励今日已由刷新确认，跳过重复领取")
                return true
            }

            val response = JSONObject(
                AntSportsRpcCall.NeverlandRpcCall.receiveRightsCenterDropdownReward(
                    encryptValue = before.encryptValue,
                    energyNum = energyNum,
                    taskId = before.taskId,
                ),
            )
            val actionAcknowledged = isSportsRpcSuccess(response) ||
                classifySportsTaskFailure(response) == TaskRpcFailureType.TERMINAL_DONE
            if (!actionAcknowledged) {
                Log.error(
                    TAG,
                    "健康岛权益中心下拉奖励领取失败[taskId=${before.taskId}][code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response",
                )
                return false
            }

            val afterQuery = queryRightsCenterDropdownReward()
            if (!afterQuery.queried) {
                Log.sports("健康岛权益中心下拉奖励动作已返回，但权益中心刷新失败，等待下轮查询")
                return false
            }
            if (hasRightsCenterDropdownRewardProgress(before, afterQuery)) {
                markNeverlandRightsCenterDropdownReceivedToday(before.encryptValue)
                Log.sports("健康岛权益中心下拉奖励已由同对象刷新确认[taskId=${before.taskId}, energy=$energyNum]")
                return true
            }
            Log.error(TAG, "健康岛权益中心下拉奖励动作已返回，但同对象仍可领取，等待下轮查询[taskId=${before.taskId}]")
            return false
        }

        private fun queryRightsCenterDropdownReward(): RightsCenterDropdownQuery {
            val response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryRightsCenterItemList(LocationHelper.requireCityCode()))
            if (RpcDailyCircuit.isStopResponse(response)) {
                return RightsCenterDropdownQuery(queried = false, rewardObjectPresent = false, reward = null)
            }
            if (!isSportsRpcSuccess(response)) {
                Log.error(
                    TAG,
                    "健康岛权益中心查询失败[code=${extractSportsRpcErrorCode(response).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(response)}] raw=$response",
                )
                return RightsCenterDropdownQuery(queried = false, rewardObjectPresent = false, reward = null)
            }
            val data = unwrapSportsRpcPayload(response).optJSONObject("data") ?: run {
                Log.error(TAG, "健康岛权益中心查询缺少 data，保留后续查询 raw=$response")
                return RightsCenterDropdownQuery(queried = false, rewardObjectPresent = false, reward = null)
            }
            if (!data.has("dropdownRewardTaskVO") || data.isNull("dropdownRewardTaskVO")) {
                return RightsCenterDropdownQuery(queried = true, rewardObjectPresent = false, reward = null)
            }
            val dropdownReward = data.optJSONObject("dropdownRewardTaskVO") ?: run {
                Log.error(TAG, "健康岛权益中心下拉奖励对象结构异常，保留后续查询 raw=$response")
                return RightsCenterDropdownQuery(queried = false, rewardObjectPresent = false, reward = null)
            }
            val rawEnergyNum = dropdownReward.opt("energyNum")
            val energyNum = (rawEnergyNum as? Number)?.toInt()
            return RightsCenterDropdownQuery(
                queried = true,
                rewardObjectPresent = true,
                reward = RightsCenterDropdownRewardSnapshot(
                    encryptValue = dropdownReward.optString("encryptValue", "").trim(),
                    energyNum = energyNum,
                    taskId = dropdownReward.optString("taskId", "").trim(),
                    showGlideReward =
                        dropdownReward
                            .takeIf { it.has("showGlideReward") && !it.isNull("showGlideReward") }
                            ?.optBoolean("showGlideReward", false),
                ),
            )
        }

        private fun hasRightsCenterDropdownRewardProgress(
            before: RightsCenterDropdownRewardSnapshot,
            afterQuery: RightsCenterDropdownQuery,
        ): Boolean {
            if (!afterQuery.queried || !afterQuery.rewardObjectPresent) {
                return afterQuery.queried && !afterQuery.rewardObjectPresent
            }
            val after = afterQuery.reward ?: return false
            return (after.encryptValue.isNotBlank() && after.encryptValue != before.encryptValue) ||
                after.showGlideReward == false
        }

        // ---------------------------------------------------------------
        // 4. LIGHT_TASK 处理
        // ---------------------------------------------------------------

        /**
         * @brief 处理 LIGHT_TASK（浏览类任务）
         */
        private fun handleLightTask(
            task: JSONObject,
            title: String,
            queryTask: (JSONObject) -> NeverlandTaskCenterQuery,
        ): Boolean {
            return try {
                val taskId = neverlandTaskIdAliases(task).firstOrNull().orEmpty()
                if (taskId.isBlank()) {
                    Log.error(TAG, "LIGHT_TASK 缺少稳定 taskId，保留后续服务端查询 raw=$task")
                    return false
                }
                var bizId = task.optString("bizId", "")
                if (bizId.isEmpty()) {
                    val logExtMap = task.optJSONObject("logExtMap")
                    if (logExtMap != null) {
                        bizId = logExtMap.optString("bizId", "")
                    }
                }

                if (bizId.isEmpty()) {
                    Log.error(TAG, "LIGHT_TASK 未找到 bizId：$title[taskId=$taskId]")
                    return false
                }

                val res = JSONObject(AntSportsRpcCall.NeverlandRpcCall.finish(bizId))
                val actionAcknowledged = isSportsRpcSuccess(res) ||
                    res.optString("errCode", "") == "0" ||
                    classifySportsTaskFailure(res) == TaskRpcFailureType.TERMINAL_DONE
                if (!actionAcknowledged) {
                    Log.error(TAG, "完成 LIGHT_TASK 失败: $title 返回: $res")
                    return false
                }
                if (!confirmNeverlandTaskTerminalAfterAction(task, "完成 LIGHT_TASK", queryTask)) {
                    Log.error(TAG, "LIGHT_TASK 完成后未确认业务终态：$title[taskId=$taskId]")
                    return false
                }
                val rewardAmount = res.optJSONObject("extendInfo")
                    ?.optJSONObject("rewardInfo")
                    ?.optString("rewardAmount", "0")
                    .orEmpty()
                val rewardMsg = rewardAmount.takeIf { it.isNotBlank() }?.let { " (获得奖励: $it 能量)" }.orEmpty()
                Log.sports("✔ 浏览任务完成：$title$rewardMsg")
                true
            } catch (e: Exception) {
                if (e is CancellationException || e is InterruptedException) throw e
                Log.printStackTrace(TAG, "handleLightTask 处理 LIGHT_TASK 异常（$title）", e)
                false
            }
        }

        // ---------------------------------------------------------------
        // 5. 捡泡泡
        // ---------------------------------------------------------------

        private fun isNeverlandBubbleReceivable(status: String): Boolean {
            return status.equals("TO_RECEIVE", ignoreCase = true)
        }

        private fun isNeverlandBubbleTerminal(status: String): Boolean {
            return when (status.uppercase(Locale.ROOT)) {
                "RECEIVE_SUCCESS", "RECEIVED", "FINISHED", "DONE", "COMPLETED" -> true
                else -> false
            }
        }

        private fun queryNeverlandBubbleTasks(source: String?): List<JSONObject>? {
            if (ApplicationHookConstants.isOffline()) return null
            val response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryBubbleTask(source))
            if (!ResChecker.checkRes(TAG, "查询泡泡失败:", response) ||
                response.optJSONObject("data") == null
            ) {
                Log.error(TAG, "queryBubbleTask source=$source raw=$response")
                return null
            }
            if (source != null) rememberNeverlandAuxSource(source)
            val data = response.optJSONObject("data") ?: return null
            if (!data.has("bubbleTaskVOS") || data.isNull("bubbleTaskVOS")) {
                Log.error(TAG, "queryBubbleTask source=$source 缺少 bubbleTaskVOS，保留后续查询 raw=$response")
                return null
            }
            val bubbles = data.optJSONArray("bubbleTaskVOS") ?: return null
            val tasks = mutableListOf<JSONObject>()
            for (index in 0 until bubbles.length()) {
                val task = bubbles.optJSONObject(index) ?: run {
                    Log.error(TAG, "queryBubbleTask source=$source 泡泡记录结构异常 raw=${bubbles.opt(index)}")
                    return null
                }
                tasks.add(task)
            }
            return tasks
        }

        private fun isNeverlandBubbleRewardConfirmed(
            recordId: String,
            refreshedTasks: List<JSONObject>,
        ): Boolean {
            val matchingTasks = refreshedTasks.filter {
                it.optString("medEnergyBallInfoRecordId", "").trim() == recordId
            }
            return matchingTasks.isEmpty() || matchingTasks.all {
                isNeverlandBubbleTerminal(it.optString("bubbleTaskStatus", ""))
            }
        }

        private fun isNeverlandBubbleEncryptRewardConfirmed(
            encryptValue: String,
            refreshedTasks: List<JSONObject>,
        ): Boolean {
            val matchingTasks = refreshedTasks.filter {
                it.optString("encryptValue", "").trim() == encryptValue
            }
            return matchingTasks.isEmpty() || matchingTasks.all(::isNeverlandBubbleEncryptTaskTerminal)
        }

        private fun isNeverlandBubbleEncryptTaskTerminal(task: JSONObject): Boolean {
            return isNeverlandBubbleTerminal(task.optString("bubbleTaskStatus", ""))
        }

        /**
         * @brief 健康岛捡泡泡 + 浏览类泡泡任务
         */
        private fun receiveNeverlandOfflineAwards() {
            TaskFlowEngine(object : TaskFlowAdapter {
                override val moduleName = SPORTS_TASK_BLACKLIST_MODULE
                override val flowName = "健康岛离线奖励"
                override fun query(): JSONObject = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryBaseinfo(activeNeverlandSource))
                override fun isQuerySuccess(response: JSONObject): Boolean = isSportsRpcSuccess(response)
                override fun isQueryComplete(response: JSONObject): Boolean = response.optJSONObject("data")?.optJSONArray("offlineAwards") != null
                override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                    val awards = response.optJSONObject("data")?.optJSONArray("offlineAwards") ?: return emptyList()
                    return listOf(TaskFlowItem("offlineAwards", "离线奖励",
                        if (awards.length() == 0) "RECEIVED" else "READY", progress = awards.length().toString()))
                }
                override fun mapPhase(item: TaskFlowItem) =
                    if (item.status == "RECEIVED") TaskFlowPhase.TERMINAL else TaskFlowPhase.REWARD_READY
                override fun receive(item: TaskFlowItem): TaskFlowActionResult {
                    val response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.offlineAward())
                    if (!ResChecker.checkRes(TAG, "离线奖励领取失败:", response)) return TaskFlowActionResult.failure(
                        classifySportsTaskFailure(response), code = extractSportsRpcErrorCode(response),
                        message = extractSportsRpcErrorMessage(response), raw = response.toString(),
                    )
                    val awards = response.optJSONObject("data")?.optJSONArray("userItems")
                    val rewards = (0 until (awards?.length() ?: 0)).mapNotNull { awards?.optJSONObject(it) }
                        .filter { it.optInt("modifyCount") > 0 }
                    Log.sports("健康岛离线奖励已受理 " + rewards.joinToString("、") {
                        "${it.optString("name").ifBlank { it.optString("itemId") }}+${it.optInt("modifyCount")}" })
                    return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, "回查离线奖励", refreshAfterAction = true)
                }
                override fun logInfo(message: String) = Log.sports(message)
                override fun logError(message: String) = Log.error(TAG, message)
            }).run()
        }

        private fun receiveStrategyBubble(
            source: String,
            initialTasks: List<JSONObject>,
            onRefresh: (List<JSONObject>) -> Unit,
        ): Boolean {
            var firstQuery = true
            return TaskFlowEngine(object : TaskFlowAdapter {
                override val moduleName = SPORTS_TASK_BLACKLIST_MODULE
                override val flowName = "健康岛策略气泡"
                override fun query(): JSONObject {
                    val tasks = if (firstQuery) {
                        firstQuery = false
                        initialTasks
                    } else queryNeverlandBubbleTasks(source) ?: return JSONObject().put("success", false)
                    onRefresh(tasks)
                    return JSONObject().put("success", true)
                        .put("data", JSONObject().put("bubbleTaskVOS", JSONArray(tasks)))
                }
                override fun isQuerySuccess(response: JSONObject): Boolean = isSportsRpcSuccess(response)
                override fun isQueryComplete(response: JSONObject): Boolean = response.optJSONObject("data")?.optJSONArray("bubbleTaskVOS") != null
                override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                    val bubbles = response.optJSONObject("data")?.optJSONArray("bubbleTaskVOS") ?: return emptyList()
                    val matched = (0 until bubbles.length()).mapNotNull { bubbles.optJSONObject(it) }
                        .filter { it.optString("taskId") == "STRATEGY_BALL" }
                    if (matched.isNotEmpty() && matched.all { isNeverlandBubbleTerminal(it.optString("bubbleTaskStatus")) }) {
                        markNeverlandTaskDoneToday("STRATEGY_BALL")
                    }
                    if (isNeverlandTaskDoneToday("STRATEGY_BALL")) {
                        return listOf(TaskFlowItem("STRATEGY_BALL", "策略气泡", "RECEIVED"))
                    }
                    return matched.map {
                        TaskFlowItem("STRATEGY_BALL", it.optString("title", "策略气泡"), it.optString("bubbleTaskStatus"), raw = it,
                            progress = it.optString("medEnergyBallInfoRecordId"))
                    }
                }
                override fun mapPhase(item: TaskFlowItem) = when {
                    item.status == "RECEIVED" || isNeverlandBubbleTerminal(item.status) -> TaskFlowPhase.TERMINAL
                    item.status == "INIT" -> TaskFlowPhase.READY_TO_COMPLETE
                    else -> TaskFlowPhase.UNKNOWN
                }
                override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                    val response = JSONObject(AntSportsRpcCall.NeverlandRpcCall.receiveSpecialPrize("STRATEGY_BALL_ACTIVITY"))
                    if (!ResChecker.checkRes(TAG, "策略气泡奖励领取失败:", response)) return TaskFlowActionResult.failure(
                        classifySportsTaskFailure(response), code = extractSportsRpcErrorCode(response),
                        message = extractSportsRpcErrorMessage(response), raw = response.toString(),
                    )
                    Log.sports("健康岛[${item.title}]领取成功，刷新气泡状态")
                    return TaskFlowActionResult.success(progressChanged = false, refreshAfterAction = true)
                }
                override fun logInfo(message: String) = Log.sports(message)
                override fun logError(message: String) = Log.error(TAG, message)
            }, executionState = strategyBubbleState).run().completed
        }

        fun neverlandPickAllBubble(vararg sources: String?): Boolean {
            var activeActionIds: List<String> = emptyList()
            try {
                val querySources = if (sources.isEmpty()) candidateNeverlandSources() else sources.toList()
                var queriedAny = false
                var foundActionable = false

                for (source in querySources) {
                    if (ApplicationHookConstants.isOffline()) return false
                    Log.sports("健康岛 · 检查可领取泡泡[source=$source]")
                    val initialTasks = queryNeverlandBubbleTasks(source)
                    if (initialTasks == null) return false
                    var bubbleTasks: List<JSONObject> = initialTasks
                    queriedAny = true
                    if (bubbleTasks.isEmpty()) {
                        continue
                    }

                    while (!ApplicationHookConstants.isOffline()) {
                        var roundConfirmed = true
                        var nextTasks: List<JSONObject>? = null
                        if (source != null && bubbleTasks.any {
                                it.optString("taskId") == "STRATEGY_BALL" && it.optString("bubbleTaskStatus") == "INIT"
                            }
                        ) {
                            foundActionable = true
                            if (receiveStrategyBubble(source, bubbleTasks) { nextTasks = it }) {
                                nextTasks?.let { bubbleTasks = it }
                            } else {
                                roundConfirmed = false
                            }
                        }

                        val ids = mutableListOf<String>()
                        val encryptTasks = mutableListOf<JSONObject>()
                        val centerTaskItems = mutableListOf<JSONObject>()

                        for (item in bubbleTasks) {
                            val bubbleTaskStatus = item.optString("bubbleTaskStatus")
                            val encryptValue = item.optString("encryptValue")
                            val energyNum = item.optInt("energyNum", 0)
                            val viewSec = extractNeverlandViewSeconds(item)
                            val title = item.optString("title", item.optString("taskId", "未知泡泡任务"))
                            val centerTask = item.optJSONObject("taskCenterTaskVO")

                            if (item.optString("taskId") == "STRATEGY_BALL" && bubbleTaskStatus == "INIT") {
                                if (!isNeverlandTaskDoneToday("STRATEGY_BALL")) roundConfirmed = false
                                continue
                            }
                            if (centerTask != null) {
                                // 无来源的问答入口只收取已有奖励，任务动作仍由其所属来源处理。
                                if (source == null) continue
                                val normalizedCenterTask = normalizeNeverlandCenterTask(
                                    centerTask,
                                    source,
                                    item.optString("taskId", ""),
                                    title
                                )
                                val taskKey = neverlandTaskIdAliases(normalizedCenterTask).firstOrNull().orEmpty()
                                val taskStatus = normalizedCenterTask.optString("taskStatus", "")
                                if (taskKey.isBlank()) {
                                    roundConfirmed = false
                                    Log.error(TAG, "健康岛泡泡任务中心任务缺少稳定 taskId raw=$normalizedCenterTask")
                                } else if (isNeverlandTaskTerminalStatus(taskStatus)) {
                                    markNeverlandTaskDoneToday(taskKey)
                                } else if (taskKey.isNotBlank() &&
                                    !isNeverlandTaskDoneToday(taskKey)
                                ) {
                                    centerTaskItems.add(normalizedCenterTask)
                                    Log.sports("找到健康岛泡泡任务中心任务：$title(viewSec=${viewSec}s)")
                                }
                                continue
                            }

                            if ("INIT" == bubbleTaskStatus && encryptValue.isNotEmpty()) {
                                if (source == null) continue
                                if (isNeverlandBubbleEncryptReceivedToday(encryptValue)) {
                                    Log.sports("浏览任务今日已领取，跳过重复提交：$title")
                                    continue
                                }
                                if (TaskBlacklist.isTaskInBlacklist(SPORTS_TASK_BLACKLIST_MODULE, encryptValue)) continue
                                encryptTasks.add(item)
                                Log.sports("找到可浏览任务：$title，能量+$energyNum，直接提交领取RPC(viewSec=${viewSec}s)")
                            } else if (!item.optBoolean("initState") &&
                                item.optString("medEnergyBallInfoRecordId").isNotEmpty()
                            ) {
                                val recordId = item.getString("medEnergyBallInfoRecordId")
                                if (isNeverlandBubbleRewardReceivedToday(recordId) ||
                                    isNeverlandBubbleTerminal(bubbleTaskStatus)
                                ) {
                                    markNeverlandBubbleRewardReceivedToday(recordId)
                                    if (!isNeverlandBubbleTerminal(bubbleTaskStatus)) roundConfirmed = false
                                    Log.sports("泡泡奖励已确认领取，跳过重复领取[recordId=$recordId]")
                                    continue
                                }
                                if (!isNeverlandBubbleReceivable(bubbleTaskStatus)) {
                                    roundConfirmed = false
                                    Log.sports(
                                        "健康岛泡泡状态不可领取，跳过[$title]" +
                                            "[status=${bubbleTaskStatus.ifBlank { "UNKNOWN" }}][recordId=$recordId]"
                                    )
                                    continue
                                }
                                if (recordId in TaskBlacklist.getBlacklist(SPORTS_TASK_BLACKLIST_MODULE)) continue
                                ids.add(recordId)
                            } else if (isNeverlandBubbleReceivable(bubbleTaskStatus)) {
                                roundConfirmed = false
                                Log.error(TAG, "待领取泡泡缺少可用记录ID[source=$source] raw=$item")
                            }
                        }

                        if (ids.isEmpty() && encryptTasks.isEmpty() && centerTaskItems.isEmpty()) {
                            if (!roundConfirmed) return false
                            break
                        }
                        foundActionable = true

                        if (ids.isNotEmpty()) {
                            if (ApplicationHookConstants.isOffline()) return false
                            Log.sports("健康岛 · 正在领取 ${ids.size} 个泡泡[source=$source]…")
                            activeActionIds = ids.toList()
                            val pick = JSONObject(
                                AntSportsRpcCall.NeverlandRpcCall.pickBubbleTaskEnergy(
                                    ids,
                                    source,
                                    pickAllEnergyBall = true
                                )
                            )

                            val actionAcknowledged = isSportsRpcSuccess(pick) ||
                                classifySportsTaskFailure(pick) == TaskRpcFailureType.TERMINAL_DONE
                            if (actionAcknowledged) {
                                val data = unwrapSportsRpcPayload(pick).optJSONObject("data")
                                val changeAmount = data?.optString("changeAmount", "0") ?: "0"
                                val balance = data?.optString("balance", "0") ?: "0"
                                if (changeAmount == "0") {
                                    Log.sports("健康岛 · 本次未获得任何能量")
                                } else {
                                    Log.sports("捡泡泡成功 🎈 +$changeAmount 余额：$balance")
                                }
                                val refreshedTasks = queryNeverlandBubbleTasks(source)
                                if (refreshedTasks == null) {
                                    roundConfirmed = false
                                    ids.forEach { blacklistClassifiedSportsTask(it, "") }
                                    Log.error(TAG, "健康岛泡泡领取确认失败[source=$source]，当日停止同一领取动作")
                                } else {
                                    nextTasks = refreshedTasks
                                    val confirmedIds = ids.filter {
                                        isNeverlandBubbleRewardConfirmed(it, refreshedTasks)
                                    }
                                    confirmedIds.forEach(::markNeverlandBubbleRewardReceivedToday)
                                    val pendingIds = ids - confirmedIds.toSet()
                                    if (pendingIds.isNotEmpty()) {
                                        roundConfirmed = false
                                        pendingIds.forEach { blacklistClassifiedSportsTask(it, "") }
                                        Log.error(TAG,
                                            "健康岛泡泡领取失败，部分记录未确认消费" +
                                                "[source=$source,count=${pendingIds.size}]",
                                        )
                                    }
                                }
                            } else {
                                roundConfirmed = false
                                ids.forEach { blacklistClassifiedSportsTask(it, extractSportsRpcErrorCode(pick)) }
                                Log.error(TAG, "pickBubbleTaskEnergy source=$source raw=$pick")
                            }
                            activeActionIds = emptyList()
                        }

                        for (task in centerTaskItems) {
                            if (source == null) continue
                            if (ApplicationHookConstants.isOffline()) return false
                            val completed = handleSingleTask(task) { target ->
                                val refreshed = queryNeverlandBubbleTasks(source)
                                    ?: return@handleSingleTask NeverlandTaskCenterQuery(queried = false, task = null)
                                nextTasks = refreshed
                                val matching = refreshed.asSequence().mapNotNull { bubble ->
                                    bubble.optJSONObject("taskCenterTaskVO")?.let { center ->
                                        normalizeNeverlandCenterTask(
                                            center, source, bubble.optString("taskId"), bubble.optString("title"),
                                        )
                                    }
                                }.firstOrNull { isSameNeverlandTask(it, target) }
                                val targetIds = neverlandTaskIdAliases(target)
                                val rewardBubble = refreshed.firstOrNull { bubble ->
                                    bubble.optJSONObject("taskCenterTaskVO") == null &&
                                        bubble.optString("taskId").trim() in targetIds
                                }
                                NeverlandTaskCenterQuery(queried = true, task = matching, rewardBubble = rewardBubble)
                            }
                            if (!completed) roundConfirmed = false
                        }

                        for (item in encryptTasks) {
                            if (source == null) continue
                            if (ApplicationHookConstants.isOffline()) return false
                            val encryptValue = item.optString("encryptValue")
                            val energyNum = item.optInt("energyNum", 0)
                            val title = item.optString("title", encryptValue)
                            val viewSec = extractNeverlandViewSeconds(item)

                            Log.sports("开始浏览任务[$title]，任务 encryptValue: $encryptValue")
                            activeActionIds = listOf(encryptValue)
                            val receiveResp = JSONObject(
                                AntSportsRpcCall.NeverlandRpcCall.energyReceive(
                                    encryptValue,
                                    energyNum,
                                    "LIGHT_FEEDS_TASK",
                                    "adBubble",
                                    source
                                )
                            )

                            val actionAcknowledged = isSportsRpcSuccess(receiveResp) ||
                                classifySportsTaskFailure(receiveResp) == TaskRpcFailureType.TERMINAL_DONE
                            if (actionAcknowledged) {
                                val refreshedTasks = queryNeverlandBubbleTasks(source)
                                if (refreshedTasks != null &&
                                    isNeverlandBubbleEncryptRewardConfirmed(encryptValue, refreshedTasks)
                                ) {
                                    nextTasks = refreshedTasks
                                    markNeverlandBubbleEncryptReceivedToday(encryptValue)
                                    Log.sports("✅ 浏览任务[$title]完成，获得能量+$energyNum")
                                } else {
                                    roundConfirmed = false
                                    blacklistClassifiedSportsTask(encryptValue, "")
                                    Log.error(TAG,
                                        "健康岛浏览泡泡领取未确认成功" +
                                            "[source=$source,encryptValue=$encryptValue]",
                                    )
                                }
                            } else {
                                roundConfirmed = false
                                blacklistClassifiedSportsTask(encryptValue, extractSportsRpcErrorCode(receiveResp))
                                Log.error(TAG, "浏览任务领取失败[source=$source]: $receiveResp")
                            }
                            activeActionIds = emptyList()
                        }
                        if (!roundConfirmed) return false
                        bubbleTasks = nextTasks ?: break
                    }
                }

                if (!queriedAny) {
                    Log.error(TAG, "健康岛泡泡所有 source 查询失败")
                } else if (!foundActionable) {
                    Log.sports("没有可领取的泡泡任务")
                }
                return queriedAny && !ApplicationHookConstants.isOffline()
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                activeActionIds.forEach { blacklistClassifiedSportsTask(it, "") }
                Log.printStackTrace(TAG, "neverlandPickAllBubble err:", t)
                return false
            }
        }

        // ---------------------------------------------------------------
        // 6. 自动走路建造（步数限制 + 能量限制）
        // ---------------------------------------------------------------

        /**
         * @brief 检查今日建造次数是否达到本地安全上限
         * @return 剩余可建造次数（<=0 表示已达上限；null 表示不按次数限制）
         */
        private fun checkDailyStepLimit(): Int? {
            val buildCount = Status.getIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT) ?: 0
            val maxBuildLimit = configuredNeverlandBuildLimit()
            if (maxBuildLimit <= 0) {
                Log.sports("今日建造次数统计: 已执行 $buildCount 次，本地上限 不限制")
                return null
            }

            val remainBuildCount = maxBuildLimit - buildCount
            Log.sports(
                String.format(
                    "今日建造次数统计: 已执行 %d/%d 次, 剩余 %d 次",
                    buildCount,
                    maxBuildLimit,
                    max(0, remainBuildCount)
                )
            )
            return remainBuildCount
        }

        /**
         * @brief 记录建造次数增加
         * @param addedSteps 本次增加的建造次数
         * @return 更新后的总建造次数
         */
        private fun recordStepIncrease(addedSteps: Int): Int {
            if (addedSteps <= 0) {
                return Status.getIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT) ?: 0
            }
            var currentSteps = Status.getIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT) ?: 0
            val newSteps = currentSteps + addedSteps
            Status.setIntFlagToday(StatusFlags.FLAG_NEVERLAND_STEP_COUNT, newSteps)
            Log.sports(
                String.format(
                    "建造次数增加: +%d 次, 当前总计 %d/%s 次",
                    addedSteps,
                    newSteps,
                    formatNeverlandBuildLimit()
                )
            )
            return newSteps
        }

        private fun configuredNeverlandBuildLimit(): Int {
            return (neverlandGridStepCount.value ?: 0).coerceAtLeast(0)
        }

        private fun formatNeverlandBuildLimit(): String {
            val limit = configuredNeverlandBuildLimit()
            return if (limit > 0) limit.toString() else "不限"
        }

        /**
         * @brief 健康岛走路建造任务入口
         */
        private fun warmNeverlandQuickGameList(source: String) {
            if (source != NEVERLAND_SOURCE_SPORT_HOME || ApplicationHookConstants.isOffline()) return
            runCatching {
                val quickGame = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryQuickGameList(source, LocationHelper.requireCityCode()))
                if (!ResChecker.checkRes(TAG, " 查询健康岛快捷入口失败:", quickGame)) {
                    Log.error(
                        TAG,
                        "queryQuickGameList 失败[source=$source][code=${extractSportsRpcErrorCode(quickGame).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(quickGame)}] raw=$quickGame"
                    )
                }
            }.onFailure {
                if (it is CancellationException || it is InterruptedException) throw it
                Log.printStackTrace(TAG, "queryQuickGameList err", it)
            }
        }

        private fun queryNeverlandBaseInfo(source: String = activeNeverlandSource): JSONObject? {
            if (ApplicationHookConstants.isOffline()) return null
            warmNeverlandQuickGameList(source)
            if (ApplicationHookConstants.isOffline()) return null
            val baseInfo = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryBaseinfo(source))
            val baseData = baseInfo.optJSONObject("data")
            if (ResChecker.checkRes(TAG, " 查询基础信息失败:", baseInfo) && baseData != null &&
                (!baseData.optBoolean("newGame", false) || baseData.optString("mapId", "").isNotBlank())
            ) {
                return baseInfo
            }
            Log.error(TAG, "queryBaseinfo 失败[source=$source], 响应数据: $baseInfo")
            if (ApplicationHookConstants.isOffline()) return null

            val mapListBaseInfo = queryNeverlandBaseInfoFromMapList(source)
            if (mapListBaseInfo != null) {
                return mapListBaseInfo
            }
            return null
        }

        private fun queryNeverlandBaseInfoFromMapList(source: String): JSONObject? {
            val mapList = queryNeverlandMapList(source) ?: return null
            val selected = selectNeverlandBuildMap(mapList) ?: return null
            val data = JSONObject().apply {
                put("newGame", selected.optBoolean("newIsLandFlg", true))
                put("branchId", selected.optString("branchId", "MASTER").ifBlank { "MASTER" })
                put("mapId", selected.optString("mapId", ""))
                put("mapName", selected.optString("mapName", selected.optString("mapId", "")))
            }
            return JSONObject().put("data", data)
        }

        private fun neverlandAutoTask() {
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTSPORTS_NEVERLAND_ENERGY_LIMIT)) {
                Log.sports("健康岛 · 今日已判定能量不足以单倍建造，跳过自动建造")
                return
            }
            try {
                Log.sports("健康岛 · 启动走路建造任务")

                val source = activeNeverlandSource
                val initialMapList = queryNeverlandMapList(source)
                val selectedBuildMap = if (initialMapList != null) {
                    handlePendingMapRewards(source, initialMapList)
                    val refreshedMapList = queryNeverlandMapList(source) ?: initialMapList
                    selectNeverlandBuildMap(refreshedMapList) ?: run {
                        Log.sports("健康岛全部岛屿已完成，等待新岛屿")
                        return
                    }
                } else {
                    null
                }

                val baseInfo = queryNeverlandBaseInfo(source) ?: return

                val baseData = baseInfo.getJSONObject("data")
                val isNewGame = baseData.optBoolean("newGame", false)
                var branchId = baseData.optString("branchId", "MASTER")
                var mapId = baseData.optString("mapId", "")
                var mapName = baseData.optString("mapName", "未知地图")
                if (isNewGame) {
                    val selectedMap = selectedBuildMap ?: queryNeverlandMapList(source)?.let {
                        selectNeverlandBuildMap(it)
                    }
                    if (selectedMap == null) {
                        Log.sports("健康岛全部岛屿已完成，等待新岛屿")
                        return
                    }
                    val activeMap = if (selectedMap.optString("mapId", "") != mapId) {
                        chooseMap(selectedMap, source, mapId) ?: return
                    } else {
                        selectedMap
                    }
                    if (activeMap.optBoolean("newIsLandFlg", true)) {
                        branchId = activeMap.optString("branchId", branchId).ifBlank { branchId }
                        mapId = activeMap.optString("mapId", mapId).ifBlank { mapId }
                        mapName = activeMap.optString("mapName", mapName).ifBlank { mapName }
                    }
                }

                Log.sports(String.format(
                        "当前地图: [%s](%s) | 模式: %s",
                        mapName,
                        mapId,
                        if (isNewGame) "新游戏建造" else "旧版行走"
                    )
                )

                val remainSteps = checkDailyStepLimit()
                if (remainSteps != null && remainSteps <= 0) {
                    Log.sports("今日健康岛建造次数已达本地上限, 任务结束")
                    return
                }

                var leftEnergy = queryUserEnergy(source)
                if (leftEnergy < 0) {
                    Log.error(TAG, "健康岛 · 查询用户能量失败，停止本轮自动建造")
                    return
                }
                if (isNewGame) {
                    neverlandPickAllBubble(source)
                    val refreshedEnergy = queryUserEnergy(source)
                    if (refreshedEnergy >= 0) {
                        leftEnergy = refreshedEnergy
                    } else {
                        Log.error(TAG, "健康岛 · 领取泡泡后刷新能量失败，停止本轮自动建造")
                        return
                    }
                }
                if (!isNewGame && leftEnergy < 5) {
                    Log.sports("剩余能量不足(< 5), 无法执行任务")
                    return
                }

                if (isNewGame) {
                    executeAutoBuild(branchId, mapId, remainSteps, leftEnergy, mapName, source)
                    neverlandPickAllBubble(source)
                } else {
                    executeAutoWalk(branchId, mapId, remainSteps, leftEnergy, mapName, source)
                }

                Log.sports("健康岛自动走路建造执行完成 ✓")
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "neverlandAutoTask 发生异常$t", t)
            }
        }

        /**
         * @brief 查询用户剩余能量
         */
        private fun queryUserEnergy(source: String = activeNeverlandSource): Int {
            return try {
                val energyResp = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryUserEnergy(source))
                if (!ResChecker.checkRes(TAG, " 查询用户能量失败:", energyResp) ||
                    energyResp.optJSONObject("data") == null
                ) {
                    Log.error(TAG, "queryUserEnergy 失败[source=$source], 响应数据: $energyResp")
                    -1
                } else {
                    val balance = energyResp.getJSONObject("data").optInt("balance", 0)
                    Log.sports("当前剩余能量: $balance")
                    balance
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "queryUserEnergy err", t)
                -1
            }
        }

        /**
         * @brief 执行旧版行走任务（能量泵走路模式）
         */
        private fun executeAutoWalk(
            branchId: String,
            mapId: String,
            remainSteps: Int?,
            leftEnergyInit: Int,
            mapName: String,
            source: String
        ) {
            var leftEnergy = leftEnergyInit
            try {
                Log.sports("开始执行旧版行走任务")
                val mapInfoResp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.queryMapInfo(mapId, branchId, source)
                )

                if (!ResChecker.checkRes(TAG, " queryMapInfo 失败:", mapInfoResp) ||
                    mapInfoResp.optJSONObject("data") == null
                ) {
                    Log.error(TAG, "queryMapInfo 失败，终止走路任务")
                    return
                }

                val mapInfo = mapInfoResp.getJSONObject("data")
                if (!mapInfo.optBoolean("canWalk", false)) {
                    Log.sports("当前地图不可走(canWalk=false)，跳过走路任务")
                    return
                }

                val mapStarData = mapInfo.optJSONObject("starData")
                var lastCurrStar = mapStarData?.optInt("curr", 0) ?: 0

                var remainingWalkCount = remainSteps
                while (remainingWalkCount == null || remainingWalkCount > 0) {
                    if (leftEnergy < 5) {
                        Log.sports("[$mapName] 能量不足(< 5), 停止走路任务")
                        break
                    }

                    val walkResp = JSONObject(
                        AntSportsRpcCall.NeverlandRpcCall.walkGrid(branchId, mapId, false, source)
                    )

                    if (!ResChecker.checkRes(TAG, " walkGrid 失败:", walkResp) ||
                        walkResp.optJSONObject("data") == null
                    ) {
                        val errorCode = walkResp.optString("errorCode", "")
                        Log.error(
                            TAG,
                            String.format(
                                "walkGrid 失败, 错误码: %s, 响应数据: %s",
                                errorCode,
                                walkResp
                            )
                        )
                        break
                    }

                    val walkData = walkResp.getJSONObject("data")
                    leftEnergy = walkData.optInt("leftCount", leftEnergy)

                    recordStepIncrease(1)
                    remainingWalkCount = remainingWalkCount?.minus(1)
                    val stepThisTime = extractStepIncrease(walkData)

                    val starData = walkData.optJSONObject("starData")
                    val currStar = starData?.optInt("curr", lastCurrStar) ?: lastCurrStar
                    val maxStar = starData?.optInt("count", 0) ?: Int.MAX_VALUE
                    val starIncreased = currStar > lastCurrStar
                    lastCurrStar = currStar

                    var redPocketAdd = 0
                    val userItems = walkData.optJSONArray("userItems")
                    if (userItems != null && userItems.length() > 0) {
                        val item = userItems.optJSONObject(0)
                        if (item != null) {
                            redPocketAdd = item.optInt("modifyCount", item.optInt("count", 0))
                        }
                    }

                    val sb = StringBuilder()
                    sb.append("[").append(mapName).append("] 前进 ")
                        .append(stepThisTime).append(" 步，")

                    if (starIncreased) {
                        sb.append("获得 🌟")
                    } else if (redPocketAdd > 0) {
                        sb.append("获得 🧧 +").append(redPocketAdd)
                    } else {
                        sb.append("啥也没有")
                    }

                    Log.sports(sb.toString())

                    tryReceiveStageReward(branchId, mapId, starData, source)

                    if (currStar >= maxStar) {
                        Log.sports("[$mapName] 当前地图已完成星星，准备切换地图")
                        chooseAvailableMap(source = source)
                        break
                    }
                }
                Log.sports("自动走路任务完成 ✓")
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "executeAutoWalk err", t)
            }
        }

        /**
         * @brief 若有未领取的关卡奖励则尝试领取
         */
        private fun tryReceiveStageReward(
            branchId: String,
            mapId: String,
            starData: JSONObject?,
            source: String = activeNeverlandSource
        ) {
            if (starData == null) return

            val rewardLevel = starData.optInt("rewardLevel", -1)
            if (rewardLevel <= 0) return

            val recordArr = starData.optJSONArray("stageRewardRecord")
            if (recordArr != null) {
                for (i in 0 until recordArr.length()) {
                    if (recordArr.optInt(i, -1) == rewardLevel) return
                }
            }

            Log.sports(String.format("检测到未领取关卡奖励 🎁 map=%s 等级: %d，尝试领取…", mapId, rewardLevel))

            val rewardStr = try {
                AntSportsRpcCall.NeverlandRpcCall.mapStageReward(branchId, rewardLevel, mapId, source)
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "mapStageReward RPC 调用异常", t)
                return
            }.trim()

            if (rewardStr.isEmpty()) {
                Log.error(TAG, "mapStageReward 返回空字符串")
                return
            }
            if (!rewardStr.startsWith("{")) {
                Log.error(TAG, "mapStageReward 返回非 JSON: $rewardStr")
                return
            }

            val rewardResp = try {
                JSONObject(rewardStr)
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "mapStageReward JSON 解析失败", t)
                return
            }

            if (!ResChecker.checkRes(TAG, rewardResp)) {
                val errCode = rewardResp.optString("errorCode", "")
                if ("ASSET_ITEM_NOT_EXISTED" == errCode) {
                    Log.sports("关卡奖励已被领取或不存在（可忽略）")
                } else {
                    Log.error(TAG, "领取关卡奖励失败: $rewardResp")
                }
                return
            }

            val data = rewardResp.optJSONObject("data")
            val receiveResult = data?.optJSONObject("receiveResult")
            if (receiveResult == null) {
                Log.sports("关卡奖励领取成功 🎉（无奖励详情）")
                return
            }

            val prizes = receiveResult.optJSONArray("prizes")
            val balance = receiveResult.optString("balance", "")

            if (prizes != null && prizes.length() > 0) {
                val sb = StringBuilder()
                for (i in 0 until prizes.length()) {
                    val p = prizes.optJSONObject(i) ?: continue
                    sb.append(p.optString("title", "未知奖励"))
                        .append(" x")
                        .append(p.optString("modifyCount", "1"))
                    if (i != prizes.length() - 1) sb.append("，")
                }
                Log.sports(
                    String.format(
                        "Lv.%s 奖励领取成功 🎉 %s | 当前余额: %s",
                        rewardLevel,
                        sb.toString(),
                        balance
                    )
                )
            } else {
                Log.sports("关卡奖励领取成功 🎉（无可展示奖励）")
            }
        }

        /**
         * @brief 查询地图列表，按服务端顺序选择可处理的新游戏岛屿
         */
        private fun queryNeverlandMapList(source: String = activeNeverlandSource): JSONArray? {
            return try {
                val mapResp = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryMapList(source))
                if (!ResChecker.checkRes(TAG, " 查询地图失败:", mapResp)) {
                    Log.error(
                        TAG,
                        "queryMapList 失败[code=${extractSportsRpcErrorCode(mapResp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(mapResp)}] raw=$mapResp"
                    )
                    return null
                }

                val mapList = mapResp.optJSONObject("data")?.optJSONArray("mapList")
                if (mapList == null || mapList.length() == 0) {
                    Log.error(TAG, "地图列表为空")
                    return null
                }
                mapList
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "queryNeverlandMapList err", t)
                null
            }
        }

        private fun isNeverlandBuildableMap(map: JSONObject): Boolean {
            val status = map.optString("status")
            val currentPercent = map.optInt("currentPercent", 0)
            return map.optString("mapId", "").isNotBlank() &&
                map.optBoolean("newIsLandFlg", true) &&
                status != "FINISH" &&
                status != "FINISH_NOT_REWARD" &&
                status != "OFFLINE" &&
                (status == "DOING" || currentPercent < 100)
        }

        private fun selectNeverlandBuildMap(
            mapList: JSONArray,
            skipMapId: String? = null
        ): JSONObject? {
            var doingMap: JSONObject? = null
            var firstUnfinishedMap: JSONObject? = null
            var firstUnfinishedOrder = Long.MAX_VALUE
            for (i in 0 until mapList.length()) {
                val map = mapList.optJSONObject(i) ?: continue
                val mapId = map.optString("mapId", "")
                if (skipMapId != null && mapId == skipMapId) {
                    continue
                }
                if (!isNeverlandBuildableMap(map)) {
                    continue
                }
                val order = map.optLong("order", Long.MIN_VALUE)
                val status = map.optString("status")
                if ("DOING" == status && doingMap == null) {
                    doingMap = map
                }
                val shouldUse = firstUnfinishedMap == null ||
                    (order != Long.MIN_VALUE &&
                        (firstUnfinishedOrder == Long.MIN_VALUE || order < firstUnfinishedOrder))
                if (shouldUse) {
                    firstUnfinishedMap = map
                    firstUnfinishedOrder = order
                }
            }
            return doingMap ?: firstUnfinishedMap
        }

        private fun selectNeverlandRewardMap(
            mapList: JSONArray,
            skippedMapIds: Set<String> = emptySet()
        ): JSONObject? {
            for (i in 0 until mapList.length()) {
                val map = mapList.optJSONObject(i) ?: continue
                val mapId = map.optString("mapId", "")
                if (mapId.isBlank() || mapId in skippedMapIds) {
                    continue
                }
                if (map.optString("status", "") == "FINISH_NOT_REWARD" &&
                    !isNeverlandRewardUnavailableToday(mapId)
                ) {
                    return map
                }
            }
            return null
        }

        private fun handlePendingMapRewards(
            source: String = activeNeverlandSource,
            mapList: JSONArray? = null
        ) {
            val availableMaps = mapList ?: queryNeverlandMapList(source) ?: return
            val handledMapIds = mutableSetOf<String>()
            while (true) {
                val map = selectNeverlandRewardMap(availableMaps, handledMapIds) ?: return
                val mapId = map.optString("mapId", "")
                handledMapIds.add(mapId)
                val branchId = map.optString("branchId", "MASTER").ifBlank { "MASTER" }
                val mapName = map.optString("mapName", mapId)
                if (::neverlandAutoReward.isInitialized && neverlandAutoReward.value == true) {
                    Log.sports("健康岛[$mapName]已完成待领奖，尝试优先领取奖励")
                    tryChooseMapReward(branchId, mapId, source)
                } else {
                    Log.sports("健康岛自动领奖已关闭，跳过待领奖岛屿[$mapName]")
                }
            }
        }

        private fun chooseAvailableMap(
            skipMapId: String? = null,
            source: String = activeNeverlandSource
        ): JSONObject? {
            return try {
                val mapList = queryNeverlandMapList(source) ?: return null
                val selected = selectNeverlandBuildMap(mapList, skipMapId)
                if (selected == null) {
                    Log.sports("健康岛全部岛屿已完成，等待新岛屿")
                    return null
                }
                Log.sports("健康岛选择岛屿[${selected.optString("mapName", selected.optString("mapId"))}][status=${selected.optString("status", "")}]"
                )
                chooseMap(selected, source, skipMapId)
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "chooseAvailableMap err", t)
                null
            }
        }

        /**
         * @brief 切换当前地图
         */
        private fun chooseMap(
            map: JSONObject,
            source: String = activeNeverlandSource,
            fromMapId: String? = null
        ): JSONObject? {
            return try {
                val mapId = map.optString("mapId")
                val branchId = map.optString("branchId", "MASTER").ifBlank { "MASTER" }
                val resp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.chooseMap(branchId, mapId, source)
                )
                if (ResChecker.checkRes(TAG, resp)) {
                    syncChosenMapBaseInfo(branchId, mapId, fromMapId, source)
                    Log.sports("切换地图成功: $mapId")
                    map
                } else {
                    Log.error(
                        TAG,
                        "切换地图失败[mapId=$mapId][branchId=$branchId][code=${extractSportsRpcErrorCode(resp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(resp)}] raw=$resp"
                    )
                    null
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "chooseMap err", t)
                null
            }
        }

        private fun syncChosenMapBaseInfo(
            branchId: String,
            mapId: String,
            fromMapId: String?,
            source: String = activeNeverlandSource
        ) {
            try {
                val resp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.queryBaseinfo(branchId, mapId, fromMapId, source)
                )
                if (!ResChecker.checkRes(TAG, " 切岛后同步基础信息失败:", resp)) {
                    Log.error(
                        TAG,
                        "切岛后同步基础信息失败[mapId=$mapId][fromMapId=${fromMapId.orEmpty()}]" +
                            "[code=${extractSportsRpcErrorCode(resp).ifEmpty { "UNKNOWN" }}]" +
                            "[msg=${extractSportsRpcErrorMessage(resp)}] raw=$resp"
                    )
                    return
                }
                val syncedMapId = resp.optJSONObject("data")?.optString("mapId", "").orEmpty()
                if (syncedMapId.isNotBlank() && syncedMapId != mapId) {
                    Log.error(TAG, "切岛后基础信息仍指向[$syncedMapId]，目标地图[$mapId]")
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "syncChosenMapBaseInfo err", t)
            }
        }

        /**
         * @brief 从 walkData 中提取步数增量
         */
        private fun extractStepIncrease(walkData: JSONObject): Int {
            return try {
                val mapAwards = walkData.optJSONArray("mapAwards")
                if (mapAwards != null && mapAwards.length() > 0) {
                    mapAwards.getJSONObject(0).optInt("step", 0)
                } else {
                    0
                }
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
                0
            }
        }

        /**
         * @brief 执行自动建造任务（新游戏模式）
         */
        private fun executeAutoBuild(
            branchIdInit: String,
            mapIdInit: String,
            remainStepsInit: Int?,
            leftEnergyInit: Int,
            mapName: String,
            source: String
        ) {
            var branchId = branchIdInit.ifBlank { "MASTER" }
            var mapId = mapIdInit
            var remainSteps = remainStepsInit
            var leftEnergy = leftEnergyInit
            var currentMapName = mapName
            val blockedMultis = mutableSetOf<Int>()
            try {
                Log.sports(String.format("开始执行建造任务, 地图: %s", mapId))

                while (remainSteps == null || remainSteps > 0) {
                    neverlandPickAllBubble(source)
                    val refreshedEnergy = queryUserEnergy(source)
                    if (refreshedEnergy >= 0) {
                        leftEnergy = refreshedEnergy
                    } else if (leftEnergy <= 0) {
                        Log.error(TAG, "健康岛[$currentMapName]刷新能量失败，停止本轮建造")
                        return
                    }

                    val mapInfo = JSONObject(
                        AntSportsRpcCall.NeverlandRpcCall.queryMapInfoNew(mapId, branchId, source)
                    )
                    if (!ResChecker.checkRes(TAG, " 查询建造地图失败", mapInfo)) {
                        Log.error(
                            TAG,
                            "查询建造地图失败[mapId=$mapId][branchId=$branchId][code=${extractSportsRpcErrorCode(mapInfo).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(mapInfo)}] raw=$mapInfo"
                        )
                        return
                    }
                    val data = mapInfo.optJSONObject("data")
                    if (data == null) {
                        Log.error(TAG, "地图Data 为空，无法解析 raw=$mapInfo")
                        return
                    }

                    branchId = data.optString("branchId", branchId).ifBlank { branchId }
                    mapId = data.optString("mapId", mapId).ifBlank { mapId }
                    currentMapName = data.optString("mapName", currentMapName).ifBlank { currentMapName }
                    val mapEnergyFinal = data.optInt("mapEnergyFinal", 0)
                    val mapEnergyProcess = data.optInt("mapEnergyProcess", 0)
                    val mapStatus = data.optString("mapStatus", "")
                    if (isNeverlandMapFinished(mapStatus, mapEnergyProcess, mapEnergyFinal)) {
                        Log.sports("健康岛[$currentMapName]已完成，准备领奖与切换岛屿")
                        neverlandPickAllBubble(source)
                        if (::neverlandAutoReward.isInitialized && neverlandAutoReward.value == true) {
                            tryChooseMapReward(branchId, mapId, source)
                        } else {
                            Log.sports("健康岛自动领奖已关闭，跳过[$currentMapName]")
                        }
                        val nextMap = chooseAvailableMap(mapId, source) ?: return
                        if (!nextMap.optBoolean("newIsLandFlg", true)) {
                            Log.sports("已切换至旧版走路地图[${nextMap.optString("mapId")}], 本轮新游戏建造结束")
                            return
                        }
                        branchId = nextMap.optString("branchId", "MASTER").ifBlank { "MASTER" }
                        mapId = nextMap.optString("mapId", "")
                        currentMapName = nextMap.optString("mapName", mapId)
                        blockedMultis.clear()
                        if (mapId.isBlank()) {
                            Log.error(TAG, "健康岛切换后 mapId 为空 raw=$nextMap")
                            return
                        }
                        continue
                    }

                    val mapConfig = data.optJSONObject("mapConfig")
                    val oneBuildEnergy = mapConfig?.optInt("oneBuildEnergy", 5)?.takeIf { it > 0 } ?: 5
                    val buildMultis = extractBuildMultis(mapConfig)
                    val multiNum = buildMultis.firstOrNull { multi ->
                        val withinLocalLimit = remainSteps?.let { multi <= it } ?: true
                        multi !in blockedMultis && withinLocalLimit && leftEnergy >= oneBuildEnergy * multi
                    }

                    if (multiNum == null) {
                        if (leftEnergy < oneBuildEnergy) {
                            Log.sports("健康岛[$currentMapName]单倍能量不足[balance=$leftEnergy, oneBuildEnergy=$oneBuildEnergy]，今日停止建造"
                            )
                            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_NEVERLAND_ENERGY_LIMIT)
                        } else if (remainSteps == null) {
                            Log.sports("健康岛[$currentMapName]无可用建造倍数，停止本轮建造")
                        } else {
                            Log.sports("健康岛[$currentMapName]今日建造次数不足以执行最小倍数[remainSteps=${remainSteps ?: "不限"}]")
                        }
                        return
                    }

                    val buildResp = JSONObject(
                        AntSportsRpcCall.NeverlandRpcCall.build(mapId, multiNum, branchId, source)
                    )
                    if (!ResChecker.checkRes(TAG, " build 失败:", buildResp)) {
                        val errorCode = extractSportsRpcErrorCode(buildResp)
                        val errorMsg = extractSportsRpcErrorMessage(buildResp)
                        if (isNeverlandEnergyLimit(errorCode, errorMsg)) {
                            if (multiNum > 1) {
                                blockedMultis.add(multiNum)
                                leftEnergy = queryUserEnergy(source)
                                if (leftEnergy < 0) {
                                    Log.error(TAG, "健康岛[$currentMapName]刷新能量失败，停止降级重试")
                                    return
                                }
                                Log.sports("健康岛[$currentMapName]x$multiNum 能量不足，刷新能量后降级重试[balance=$leftEnergy]")
                                continue
                            }
                            Log.sports("健康岛[$currentMapName]单倍建造受限[code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]")
                            Status.setFlagToday(StatusFlags.FLAG_ANTSPORTS_NEVERLAND_ENERGY_LIMIT)
                            return
                        }
                        if (isNeverlandBuildTimesLimit(errorCode, errorMsg)) {
                            Log.sports("健康岛[$currentMapName]建造受限[code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]，停止当前岛屿建造"
                            )
                            return
                        }
                        Log.error(
                            TAG,
                            "build 失败[mapId=$mapId][branchId=$branchId][multiNum=$multiNum][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$buildResp"
                        )
                        return
                    }

                    val buildData = buildResp.optJSONObject("data")
                    if (buildData == null || buildData.length() == 0) {
                        Log.sports("build响应数据为空，刷新地图状态后继续判断")
                        continue
                    }

                    val stepIncrease = calculateBuildSteps(buildData, multiNum)
                    val totalSteps = recordStepIncrease(stepIncrease)
                    remainSteps = remainSteps?.minus(stepIncrease)
                    leftEnergy = (leftEnergy - oneBuildEnergy * stepIncrease).coerceAtLeast(0)

                    val awardInfo = extractAwardInfo(buildData)
                    Log.sports(
                        String.format(
                            "建造进度 🏗️ [%s] 倍数: x%d | 能量: %d | 本次: +%d | 今日: %d/%s%s",
                            currentMapName,
                            multiNum,
                            leftEnergy,
                            stepIncrease,
                            totalSteps,
                            formatNeverlandBuildLimit(),
                            awardInfo
                        )
                    )
                    if (isBuildDataMapFinished(buildData)) {
                        neverlandPickAllBubble(source)
                    }
                }
                handleFinishedMapAfterBuildLimit(branchId, mapId, currentMapName, source)
                Log.sports("自动建造任务完成 ✓")
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "executeAutoBuild err", t)
            }
        }

        private fun handleFinishedMapAfterBuildLimit(
            branchId: String,
            mapId: String,
            mapName: String,
            source: String = activeNeverlandSource
        ) {
            try {
                val mapInfo = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.queryMapInfoNew(mapId, branchId, source)
                )
                if (!ResChecker.checkRes(TAG, " 查询建造地图失败", mapInfo)) {
                    Log.error(
                        TAG,
                        "健康岛结束前查询地图失败[mapId=$mapId][branchId=$branchId][code=${extractSportsRpcErrorCode(mapInfo).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(mapInfo)}] raw=$mapInfo"
                    )
                    return
                }
                val data = mapInfo.optJSONObject("data") ?: return
                val latestMapId = data.optString("mapId", mapId).ifBlank { mapId }
                val latestBranchId = data.optString("branchId", branchId).ifBlank { branchId }
                val latestMapName = data.optString("mapName", mapName).ifBlank { mapName }
                if (!isNeverlandMapFinished(
                        data.optString("mapStatus", ""),
                        data.optInt("mapEnergyProcess", 0),
                        data.optInt("mapEnergyFinal", 0)
                    )
                ) {
                    return
                }
                Log.sports("健康岛[$latestMapName]建造已完成，结束前尝试领奖与切换岛屿")
                neverlandPickAllBubble(source)
                if (::neverlandAutoReward.isInitialized && neverlandAutoReward.value == true) {
                    tryChooseMapReward(latestBranchId, latestMapId, source)
                } else {
                    Log.sports("健康岛自动领奖已关闭，跳过[$latestMapName]")
                }
                chooseAvailableMap(latestMapId, source)
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "handleFinishedMapAfterBuildLimit err", t)
            }
        }

        private fun isNeverlandMapFinished(mapStatus: String, process: Int, final: Int): Boolean {
            return mapStatus == "FINISH_NOT_REWARD" ||
                mapStatus == "FINISH" ||
                (final > 0 && process >= final)
        }

        private fun isBuildDataMapFinished(buildData: JSONObject): Boolean {
            val end = buildData.optJSONObject("endStageInfo") ?: return false
            val final = end.optInt("buildingEnergyFinal", 0)
            val process = end.optInt("buildingEnergyProcess", 0)
            val rewardCount = buildData.optJSONArray("rewards")?.length() ?: 0
            return final > 0 && process >= final && rewardCount > 0
        }

        private fun extractBuildMultis(mapConfig: JSONObject?): List<Int> {
            val arr = mapConfig?.optJSONArray("buildMulti")
            val result = mutableListOf<Int>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val multi = arr.optInt(i, 0)
                    if (multi > 0) result.add(multi)
                }
            }
            return result.ifEmpty { listOf(1) }.distinct().sortedDescending()
        }

        private fun tryChooseMapReward(
            branchId: String,
            mapId: String,
            source: String = activeNeverlandSource
        ): Boolean {
            if (isNeverlandRewardUnavailableToday(mapId)) {
                Log.sports("健康岛[$mapId]今日已确认奖励不可领取，跳过重复领奖")
                return false
            }
            val detailResp = JSONObject(AntSportsRpcCall.NeverlandRpcCall.queryMapDetail(mapId, source))
            if (!ResChecker.checkRes(TAG, " queryMapDetail 失败:", detailResp)) {
                Log.error(
                    TAG,
                    "健康岛查询领奖详情失败[mapId=$mapId][code=${extractSportsRpcErrorCode(detailResp).ifEmpty { "UNKNOWN" }}][msg=${extractSportsRpcErrorMessage(detailResp)}] raw=$detailResp"
                )
                return false
            }
            val baseMapInfo = detailResp.optJSONObject("data")?.optJSONObject("baseMapInfo")
            val rewards = collectNeverlandRewardCandidates(baseMapInfo)
            if (rewards.isEmpty()) {
                Log.sports("健康岛[$mapId]没有可选奖励")
                return false
            }
            val orderedRewards = orderNeverlandRewards(rewards)
            var detailUnavailableCount = 0
            var rpcUnavailableCount = 0
            for (reward in orderedRewards) {
                if (isNeverlandRewardUnavailableByDetail(reward)) {
                    detailUnavailableCount++
                    Log.sports(
                        "健康岛奖励详情显示不可领取，跳过[reward=${reward.name}][rewardId=${reward.rewardId}]" +
                            "[status=${reward.status.ifEmpty { "UNKNOWN" }}][prizeStatus=${reward.prizeStatus}]"
                    )
                    continue
                }
                val chooseResp = JSONObject(
                    AntSportsRpcCall.NeverlandRpcCall.chooseReward(branchId, mapId, reward.rewardId, source)
                )
                if (isSportsRpcSuccess(chooseResp)) {
                    Log.sports("健康岛领奖成功[mapId=$mapId][reward=${reward.name}][rewardId=${reward.rewardId}]")
                    return true
                }
                val errorCode = extractSportsRpcErrorCode(chooseResp)
                val errorMsg = extractSportsRpcErrorMessage(chooseResp)
                if (isNeverlandRewardNonRetryable(errorCode, errorMsg)) {
                    rpcUnavailableCount++
                    Log.sports("健康岛奖励不可领取，尝试下一个[reward=${reward.name}][rewardId=${reward.rewardId}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                    )
                    continue
                }
                if (isNeverlandDuplicateReward(errorCode, errorMsg)) {
                    Log.sports("健康岛奖励已处理[reward=${reward.name}][rewardId=${reward.rewardId}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg]"
                    )
                    return true
                }
                Log.error(
                    TAG,
                    "健康岛领奖失败[mapId=$mapId][reward=${reward.name}][rewardId=${reward.rewardId}][code=${errorCode.ifEmpty { "UNKNOWN" }}][msg=$errorMsg] raw=$chooseResp"
                )
                return false
            }
            val unavailableCount = detailUnavailableCount + rpcUnavailableCount
            if (unavailableCount == orderedRewards.size) {
                markNeverlandRewardUnavailableToday(mapId)
                Log.sports(
                    "健康岛[$mapId]所有奖励均为明确业务不可领取，今日跳过后续领奖" +
                        "[detail=$detailUnavailableCount][rpc=$rpcUnavailableCount]"
                )
            } else {
                Log.error(TAG, "健康岛[$mapId]所有奖励均领取失败或不可领取")
            }
            return false
        }

        private fun collectNeverlandRewardCandidates(baseMapInfo: JSONObject?): List<NeverlandRewardCandidate> {
            if (baseMapInfo == null) return emptyList()
            val rewardArray = baseMapInfo.optJSONArray("rewards") ?: baseMapInfo.optJSONArray("reward") ?: return emptyList()
            val candidates = mutableListOf<NeverlandRewardCandidate>()
            for (i in 0 until rewardArray.length()) {
                val reward = rewardArray.optJSONObject(i) ?: continue
                val rewardId = reward.optString("itemId", reward.optString("rewardId", ""))
                if (rewardId.isBlank()) continue
                candidates.add(
                    NeverlandRewardCandidate(
                        rewardId = rewardId,
                        name = reward.optString("name", rewardId),
                        status = reward.opt("status")?.toString().orEmpty(),
                        prizeStatus = reward.optString("prizeStatus", "")
                    )
                )
            }
            return candidates
        }

        private fun orderNeverlandRewards(rewards: List<NeverlandRewardCandidate>): List<NeverlandRewardCandidate> {
            if (::neverlandPreferMedal.isInitialized && neverlandPreferMedal.value == true) {
                val medal = rewards.firstOrNull { it.name.contains("奖牌") }
                if (medal != null) {
                    return listOf(medal) + rewards.filterNot { it.rewardId == medal.rewardId }
                }
            }
            return rewards
        }

        private fun isNeverlandRewardUnavailableByDetail(reward: NeverlandRewardCandidate): Boolean {
            val prizeStatus = reward.prizeStatus
            return prizeStatus.isNotBlank() && isNeverlandRewardNonRetryable("", prizeStatus)
        }

        private fun isNeverlandEnergyLimit(errorCode: String, errorMsg: String): Boolean {
            val text = "$errorCode $errorMsg"
            return text.contains("能量") ||
                text.contains("体力") ||
                text.contains("體力") ||
                text.contains("ENERGY", ignoreCase = true) ||
                text.contains("NOT_ENOUGH", ignoreCase = true)
        }

        private fun isNeverlandBuildTimesLimit(errorCode: String, errorMsg: String): Boolean {
            val text = "$errorCode $errorMsg"
            return text.contains("次数") ||
                text.contains("上限") ||
                text.contains("今日")
        }

        private fun isNeverlandRewardNonRetryable(errorCode: String, errorMsg: String): Boolean {
            val text = "$errorCode $errorMsg"
            return errorCode == "PROMO_PRIZE_NOT_RETRY_ERROR" ||
                text.contains("奖品已抢完") ||
                text.contains("不可重试") ||
                text.contains("今日已兑完") ||
                text.contains("已兑完")
        }

        private fun isNeverlandDuplicateReward(errorCode: String, errorMsg: String): Boolean {
            val text = "$errorCode $errorMsg"
            return text.contains("已领取") || text.contains("重复领取")
        }

        /**
         * @brief 计算建造实际产生的步数
         */
        private fun calculateBuildSteps(buildData: JSONObject?, defaultMulti: Int): Int {
            return try {
                val buildResults = buildData?.optJSONArray("buildResults")
                if (buildResults != null && buildResults.length() > 0) {
                    buildResults.length()
                } else {
                    defaultMulti
                }
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
                defaultMulti
            }
        }

        /**
         * @brief 从建造数据中提取奖励信息
         */
        private fun extractAwardInfo(buildData: JSONObject?): String {
            return try {
                val awards = buildData?.optJSONArray("awards") ?: buildData?.optJSONArray("rewards")
                if (awards != null && awards.length() > 0) {
                    String.format(" | 获得奖励: %d 项", awards.length())
                } else {
                    ""
                }
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
                ""
            }
        }
    }

    // ---------------------------------------------------------------------
    // 配置用枚举/常量
    // ---------------------------------------------------------------------

    /**
     * @brief 蚂蚁运动路线主题常量与映射表
     */
    interface WalkPathTheme {
        companion object {
            const val DA_MEI_ZHONG_GUO = 0  ///< 大美中国 (默认)
            const val LOWEST_COMPLETION = 6

            /** @brief 界面显示的名称列表 */
            val nickNames = arrayOf(
                "大美中国",
                "公益一小步",
                "登顶芝麻山",
                "维C大挑战",
                "龙年祈福",
                "守护体育梦",
                "自动（全主题完成次数最少）"
            )

            /**
             * @brief 对应目标应用接口的 ThemeID 映射表
             * @note 数组顺序必须与名称列表保持严格一致
             */
            val themeIds = arrayOf(
                "M202308082226",  ///< [0] 大美中国
                "M202401042147",  ///< [1] 公益一小步
                "V202405271625",  ///< [2] 登顶芝麻山
                "202404221422",   ///< [3] 维C大挑战
                "WF202312050200", ///< [4] 龙年祈福
                "V202409061650",  ///< [5] 守护体育梦
                ""               ///< [6] 自动查询主题列表
            )
        }
    }

    /**
     * @brief 抢好友模式
     */
    interface BattleForFriendType {
        companion object {
            const val ROB = 0
            const val DONT_ROB = 1
            val nickNames = arrayOf("选中抢", "选中不抢")
        }
    }
}

