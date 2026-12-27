@file:Suppress("ClassName")

package io.github.aoguai.sesameag.task.antFarm

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import io.github.aoguai.sesameag.entity.AntFarmIPChouChouLeBenefit
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.entity.friend.FriendCapabilityState
import io.github.aoguai.sesameag.entity.MapperEntity
import io.github.aoguai.sesameag.entity.OtherEntityProvider.farmFamilyOption
import io.github.aoguai.sesameag.hook.ExchangeOptionsRefreshBridge
import io.github.aoguai.sesameag.hook.HookReadyChecker
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.AccountSessionIdentity
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.Toast
import io.github.aoguai.sesameag.hook.keepalive.PersistentLaunchPolicy
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleDefaults
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.hook.rpc.intervallimit.FixedOrRangeIntervalLimit
import io.github.aoguai.sesameag.hook.rpc.intervallimit.RpcIntervalLimit.addIntervalLimit
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionCountModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectAndCountModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectModelField
import io.github.aoguai.sesameag.model.modelFieldExt.StringModelField
import io.github.aoguai.sesameag.model.modelFieldExt.TimePointModelField
import io.github.aoguai.sesameag.storage.StoreAccess
import io.github.aoguai.sesameag.task.AnswerAI.AnswerAI
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.TaskStatus
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowDecision
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.exchange.ExchangeCost
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectCatalog
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectNeed
import io.github.aoguai.sesameag.task.exchange.ExchangeItem
import io.github.aoguai.sesameag.task.exchange.ExchangeLimit
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionRow
import io.github.aoguai.sesameag.task.exchange.ExchangeFetchPacing
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsCache
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsSnapshot
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenishResult
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenisher
import io.github.aoguai.sesameag.task.exchange.ExchangeSafety
import io.github.aoguai.sesameag.task.exchange.ExchangeSafetyRules
import io.github.aoguai.sesameag.util.CoroutineUtils
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.GameTask
import io.github.aoguai.sesameag.util.GlobalThreadPools
import io.github.aoguai.sesameag.util.LogChannel
import io.github.aoguai.sesameag.util.JsonUtil
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.RandomUtil
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.TimeCounter
import io.github.aoguai.sesameag.util.TimeUtil
import io.github.aoguai.sesameag.util.UserDataStoreManager
import io.github.aoguai.sesameag.util.WakeLockManager
import io.github.aoguai.sesameag.util.friend.FriendCapabilityRecorder
import io.github.aoguai.sesameag.util.friend.FriendRepository
import io.github.aoguai.sesameag.util.maps.IdMapManager
import io.github.aoguai.sesameag.util.maps.ParadiseCoinBenefitIdMap
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import io.github.aoguai.sesameag.util.SerialTaskQueue

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.util.Calendar
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.min

private const val SPECIAL_FOOD_USE_FARM_FOOD_RPC = "com.alipay.antfarm.useFarmFood"

@Suppress("unused", "EnumEntryName", "EnumEntryName", "EnumEntryName", "EnumEntryName")
class AntFarm : ModelTask() {
    internal var ownerFarmId: String? = null
    private val farmTaskBlacklistModule = "蚂蚁庄园"
    private val farmWorkflowQueue = SerialTaskQueue()
    internal var farmTaskExecutionState = TaskFlowExecutionState()
        private set
    internal val farmWorkAttempted = mutableSetOf<String>()
    private val farmAwardNoProgressIds = mutableSetOf<String>()

    private var animals: Array<Animal>? = null
    private var ownerAnimal = Animal()
    private var rewardProductNum: String? = null
    private var rewardList: Array<RewardFriend>? = null
    private var countdown: Long? = null
    /**
     * 慈善评分
     */
    internal var benevolenceScore = 0.0
    internal var harvestBenevolenceScore = 0.0

    /**
     * 未领取的饲料奖励
     */
    internal var unreceiveTaskAward = 0

    /**
     * 小鸡心情值
     */
    private var finalScore = 0.0
    private var farmTools: Array<FarmTool> = emptyArray()

    // 服务端返回的“是否已使用加饭卡”状态（从 subFarmVO.useBigEaterTool 解析）
    private var serverUseBigEaterTool: Boolean = false

    // 当前食槽上限（从 subFarmVO.foodInTroughLimit 解析，默认 180；使用加饭卡后为 360）
    private var foodInTroughLimitCurrent: Int = 180
    private val invalidToolTypesThisRound: MutableSet<ToolType> = linkedSetOf()
    private var manurePotCollectionBlockedThisRound: Boolean = false
    private val manurePotBelowThresholdReported: MutableSet<String> = linkedSetOf()
    internal var lastDonationActivityIds: Set<String> = emptySet()
        private set
    internal var lastDonationNoMoreActivities: Boolean = false
        private set
    private val specialFoodUnitProduce: MutableMap<String, Double> = linkedMapOf()
    internal var specialFoodCuisineSnapshot: JSONArray? = null

    /**
     * 标记农场是否已满（用于雇佣小鸡逻辑）
     */

    /**
     * 将服务端的饲喂状态代码转换为可读中文
     */
    private fun toFeedStatusName(status: String?): String {
        return when (status) {
            AnimalFeedStatus.HUNGRY.name -> "饥饿"
            AnimalFeedStatus.EATING.name -> "进食中"
            AnimalFeedStatus.SLEEPY.name -> "睡觉中"
            else -> status ?: "未知"
        }
    }

    override fun getName(): String {
        return "蚂蚁庄园"
    }

    override fun getGroup(): ModelGroup {
        return ModelGroup.FARM
    }

    override fun getIcon(): String {
        return "AntFarm.png"
    }

    /**
     * 小鸡睡觉时间
     */
    private var sleepTime: TimePointModelField? = null

    // 起床时间
    private var wakeUpTime: TimePointModelField? = null

    /**
     * 自动喂鸡
     */
    internal var feedAnimal: BooleanModelField? = null

    /**
     * 打赏好友
     */
    internal var rewardFriend: BooleanModelField? = null

    /**
     * 遣返小鸡
     */
    internal var sendBackAnimal: BooleanModelField? = null
    private var timeSendBack: IntegerModelField? = null

    /**
     * 遣返方式
     */
    private var sendBackAnimalWay: ChoiceModelField? = null

    /**
     * 遣返动作
     */
    private var sendBackAnimalType: ChoiceModelField? = null

    /**
     * 遣返好友列表
     */
    private var sendBackAnimalList: FriendSelectionModelField? = null

    /**
     * 召回小鸡
     */
    private var recallAnimalType: ChoiceModelField? = null

    /**
     * 游戏改分
     */
    internal var recordFarmGame: BooleanModelField? = null

    /**
     * 小鸡厨房
     */
    internal var kitchen: BooleanModelField? = null
    private var aiKitchen: BooleanModelField? = null
    private var aiKitchenStrategy: ChoiceModelField? = null
    private var aiKitchenFoodReserve: IntegerModelField? = null
    private var aiKitchenShareFriendList: FriendSelectionCountModelField? = null

    /**
     * 使用特殊食品
     */
    private var useSpecialFood: BooleanModelField? = null
    private var useSpecialFoodCount: IntegerModelField? = null
    private var activitySpecialFoodCount: IntegerModelField? = null
    internal var useNewEggCard: BooleanModelField? = null
    internal var useFenceTool: BooleanModelField? = null
    internal var useDollTool: BooleanModelField? = null
    internal var dollSupplementOrder: ChoiceModelField? = null
    internal var harvestProduce: BooleanModelField? = null
    internal var donation: BooleanModelField? = null
    internal var donationMode: ChoiceModelField? = null
    internal var donationAmount: IntegerModelField? = null

    internal var loveChickenChildTask: ChildModelTask? = null
    internal var loveChickenGathering: BooleanModelField? = null
    internal var loveChickenMode: ChoiceModelField? = null
    internal var loveChickenAnytimeCheck: BooleanModelField? = null
    internal var loveChickenWatchMode: ChoiceModelField? = null
    internal var loveChickenTime: StringModelField? = null
    internal var loveChickenRefreshInterval: IntegerModelField? = null
    internal var loveChickenOvertakeAmount: IntegerModelField? = null
    internal var loveChickenContributionMargin: IntegerModelField? = null
    internal var loveChickenTrySpecialFood: BooleanModelField? = null
    internal var maxDailyDonationCompetitionCount: IntegerModelField? = null

    /**
     * 饲料任务
     */
    internal var doFarmTask: BooleanModelField? = null // 做饲料任务
    internal var useAccelerateTool: BooleanModelField? = null
    private var useFullRewardTool: BooleanModelField? = null
    private var useFeedToMakeSnack: BooleanModelField? = null
    internal var snackExchangeTiming: ChoiceModelField? = null
    internal var specialFoodSelection: ChoiceModelField? = null
    internal var useBigEaterTool: BooleanModelField? = null // ✅ 新增加饭卡

    /**
     * 喂鸡列表
     */
    private var feedFriendAnimalList: FriendSelectionCountModelField? = null
    internal var notifyFriend: BooleanModelField? = null
    private var notifyFriendType: ChoiceModelField? = null
    private var notifyFriendList: FriendSelectionModelField? = null
    private var acceptGift: BooleanModelField? = null
    private var visitFriendList: FriendSelectionCountModelField? = null
    internal var diaryTietie: BooleanModelField? = null
    internal var collectChickenDiary: ChoiceModelField? = null
    private lateinit var remainingTime: IntegerModelField
    private lateinit var accelerateToolDailyLimit: IntegerModelField
    internal var enableChouchoule: BooleanModelField? = null
    var autoExchange: BooleanModelField? = null
    internal var exchangeDaysBeforeEndIp: IntegerModelField? = null  // IP 抽抽乐活动结束前兑换天数
    internal var autoExchangeList: SelectAndCountModelField? = null  // IP 抽抽乐自定义兑换列表
    private var listOrnaments: BooleanModelField? = null
    internal var hireAnimal: BooleanModelField? = null
    private var hireAnimalType: ChoiceModelField? = null
    private var hireAnimalList: FriendSelectionModelField? = null
    internal var enableDdrawGameCenterAward: BooleanModelField? = null
    internal var getFeed: BooleanModelField? = null
    private var getFeedlList: FriendSelectionModelField? = null
    private var getFeedType: ChoiceModelField? = null
    internal var family: BooleanModelField? = null
    internal var familyOptions: SelectModelField? = null
    internal var familyAssignStrategy: ChoiceModelField? = null
    internal var familyShareMode: ChoiceModelField? = null
    internal var familyShareList: FriendSelectionModelField? = null
    internal var paradiseCoinExchangeBenefit: BooleanModelField? = null
    private var paradiseCoinExchangeBenefitList: SelectModelField? = null
    private var paradiseCoinExchangeStockLimits: SelectAndCountModelField? = null

    internal var queryOrnamentMall: BooleanModelField? = null // 查询装扮商城开关
    internal var autoExchangeOrnamentLevel: ChoiceModelField? = null // 自动兑换装扮等级

    internal var visitAnimal: BooleanModelField? = null
    private var hasFence: Boolean = false       // 是否正在使用篱笆
    private var fenceCountDown: Int = 0
    // 雇佣NPC
    internal var npcAnimalType: ChoiceModelField? = null
    // NPC配置定义
    private enum class NpcConfig(
        val animalId: String,
        val source: String,
        val nickName: String,
        val taskSceneCode: String = "",
    ) {
        NONE("", "", "关闭"),
        ZHIMA_PIGEON("20250901105101013088000000000006", "zhimaxiaoji_lianjin", "芝麻大表鸽", "ANTFARM_ZHIMA_NPC_TASK"),
        GOLD_CHICKEN("20250725105101013088000000000004", "licaixiaoji_2025_1", "黄金鸡", "ANTFARM_CAIFU_NPC_TASK"),
        FARM_CHICKEN("20250613105101013088000000000002", "feiliaoji_202507", "农场小鸡", "feiliaoji_202507"),
        TAOJINBI_CHICKEN("202609201051013088000000000018", "H5", "淘金币小鸡", "ANTFARM_TAOJINBI_NPC_TASK");

        companion object {
            val nickNames: Array<String> by lazy {
                entries.map { it.nickName }.toTypedArray()
            }

            fun getByIndex(index: Int): NpcConfig {
                return entries.toTypedArray().getOrElse(index) { NONE }
            }
        }
    }

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(
            ChoiceModelField(
                "recallAnimalType",
                "召回小鸡 | 方式",
                RecallAnimalType.NEVER,
                RecallAnimalType.nickNames
            ).withDesc("小鸡外出时，可选择总是召回、只在偷吃或饥饿时召回，或不主动召回。").also { recallAnimalType = it })
        modelFields.addField(
            BooleanModelField(
                "feedAnimal",
                "喂小鸡 | 开启",
                false
            ).withDesc("小鸡需要进食时使用你的饲料喂养。饲料不足且已允许兑换补给时，还可能消耗乐园币或会员积分。").also { feedAnimal = it })
        modelFields.addField(
            BooleanModelField(
                "harvestProduce",
                "收获爱心鸡蛋",
                false
            ).withDesc("爱心鸡蛋累积到可以收获时自动收取。捐蛋需另行开启。").also { harvestProduce = it })
        modelFields.addField(
            TimePointModelField(
                "sleepTime",
                "小鸡作息 | 睡觉时间",
                "-1",
                true
            ).withDesc("每天到点安排小鸡睡觉。填 -1 关闭个人定时睡觉，家庭睡觉仍按家庭设置执行。").also { sleepTime = it })
        modelFields.addField(
            TimePointModelField(
                "wakeupTime",
                "小鸡作息 | 起床时间",
                "-1",
                true
            ).withDesc("每天到点叫醒小鸡。填 -1 关闭自动叫醒，不影响睡觉时间。").also { wakeUpTime = it })
        modelFields.addField(
            BooleanModelField(
                "doFarmTask",
                "饲料任务 | 开启",
                false
            ).withDesc("做庄园日常任务获取饲料。关闭后不主动做这些任务，但有空位时仍会补领已完成的基础奖励。").also { doFarmTask = it })
        modelFields.addField(BooleanModelField("kitchen", "小鸡厨房", false).withDesc(
            "完成小鸡厨房任务，并用可用材料制作美食。小鸡大厨的制作另行设置。"
        ).also { kitchen = it })
        modelFields.addField(BooleanModelField("aiKitchen", "小鸡大厨 | 制作", false)
            .withDesc("消耗食材和饲料做菜，先为喂养和雇佣留足饲料。关闭后仍可按任务设置领食材或按名单赠送。")
            .also { aiKitchen = it })
        modelFields.addField(ChoiceModelField("aiKitchenStrategy", "小鸡大厨 | 制作策略", 0,
            arrayOf("优先收集", "优先提分", "随机制作")).withDesc("优先收集会先尝试做得少的菜；优先提分会优先改进计入前 50 名且提分空间大的菜；随机制作从可做的搭配中随机选。").also { aiKitchenStrategy = it })
        modelFields.addField(IntegerModelField("aiKitchenFoodReserve", "饲料管理 | 额外保留饲料(g)", 0, 0, null)
            .withDesc("做面包、做菜、帮喂和雇佣好友时，除已安排的照料用量外，再留下多少克饲料。自家小鸡需要进食时仍可使用。")
            .also { aiKitchenFoodReserve = it })
        modelFields.addField(FriendSelectionCountModelField("aiKitchenShareFriendList", "小鸡大厨 | 赠送好友与次数")
            .withDesc("填写每位好友每天获赠几份食材，每次 1 份，合计最多 3 次。先送再做菜，即使关闭制作仍会赠送；清空名单可停送。")
            .also { aiKitchenShareFriendList = it })
        modelFields.addField(
            BooleanModelField(
                "recordFarmGame",
                "庄园小游戏 | 改分",
                false
            ).withDesc("自动提交庄园小游戏成绩，会使用游戏机会。飞行赛会根据剩余饲料容量逐局进行。").also { recordFarmGame = it })
        modelFields.addField(
            BooleanModelField(
                "enableChouchoule",
                "装扮抽抽乐 | 开启",
                false
            ).withDesc("领取庄园装扮抽奖机会并自动抽奖。想留着手动抽奖时请关闭。").also { enableChouchoule = it })
        modelFields.addField(
            BooleanModelField(
                "enableDdrawGameCenterAward",
                "小鸡乐园 | 开宝箱",
                false
            ).withDesc("打开小鸡乐园中已满足条件的宝箱，领取里面的奖励。").also { enableDdrawGameCenterAward = it })
        modelFields.addField(
            BooleanModelField(
                "diaryTietze",
                "小鸡日记 | 贴贴",
                false
            ).withDesc("为小鸡日记贴贴。贴贴和点赞都关闭时，不再查看日记。").also { diaryTietie = it })
        modelFields.addField(
            ChoiceModelField(
                "collectChickenDiary",
                "小鸡日记 | 点赞",
                collectChickenDiaryType.CLOSE,
                collectChickenDiaryType.nickNames
            ).withDesc("选择给今天、本月或全部小鸡日记点赞。关闭后不点赞，贴贴仍按单独设置执行。").also {
                collectChickenDiary = it
            })
        modelFields.addField(
            BooleanModelField(
                "listOrnaments",
                "小鸡每日换装",
                false
            ).withDesc("每天从已有装扮中随机选一套给小鸡换上。关闭后保留当前搭配。").also { listOrnaments = it })
        modelFields.addField(
            ChoiceModelField(
                "npcAnimalType",
                "雇佣NPC小鸡(满产自动重雇)",
                NpcConfig.NONE.ordinal,
                NpcConfig.nickNames
            ).withDesc("自动雇佣选中的 NPC 小鸡，满产后重新雇佣。关闭只停止新雇佣和重雇，已在场小鸡的任务与奖励仍会处理。").also {
                npcAnimalType = it
            })
        modelFields.addField(BooleanModelField(
            "useFullRewardTool", "道具满时自动使用一次后领奖", false,
        ).withDesc("领奖时若同类道具已满，会先用掉一张腾出空位再领。想自己决定用卡时机时请关闭。").also { useFullRewardTool = it })
        modelFields.addField(BooleanModelField(
            "useFeedToMakeSnack", "饲料兑换面包", false,
        ).withDesc("领奖时饲料放不下，才用多余饲料换面包腾出空间。会保留设置的饲料和雇佣用量。").also { useFeedToMakeSnack = it })
        modelFields.addField(ChoiceModelField(
            "snackExchangeTiming", "面包兑换时机", 0, arrayOf("每轮消耗处理后", "仅睡眠确认后"),
        ).withDesc("开启饲料兑换面包后，可选每轮其他消耗完成后再换，或只在确认小鸡睡着后换。没有待领奖励需要腾位时不换。").also { snackExchangeTiming = it })
        modelFields.addField(ChoiceModelField(
            "specialFoodSelection", "美食选择策略（自己与家庭）", 0, arrayOf("原有逻辑", "库存最多优先"),
        ).withDesc("自己和家庭共用此选择。选“库存最多优先”时每批先用存量最多的美食，补蛋进度可能超过目标。").also { specialFoodSelection = it })
        modelFields.addField(
            BooleanModelField(
                "useBigEaterTool",
                "加饭卡 | 使用",
                false
            ).withDesc("自动消耗加饭卡，延长小鸡这一次的进食时间。").also { useBigEaterTool = it })
        modelFields.addField(
            BooleanModelField(
                "useAccelerateTool",
                "加速卡 | 使用",
                false
            ).withDesc("消耗加速卡缩短进食时间。一次进食中可能连用多张，受剩余时间和每日上限限制。").also { useAccelerateTool = it })
        modelFields.addField(
            IntegerModelField("remainingTime", "加速卡 | 防浪费阈值(分钟)(-1按60分钟)", 40, -1, null).withDesc(
                "剩余饲料够自家小鸡再吃多少分钟才用卡。填 -1 按 60 分钟判断，填 0 只要还有进食时间就能用。"
            ).also { remainingTime = it }
        )
        modelFields.addField(
            IntegerModelField(
                "accelerateToolDailyLimit",
                "加速卡 | 每日最多使用张数(-1为不限)",
                1,
                -1,
                null
            ).withDesc("每天自动使用加速卡的张数上限。填 0 不用，填 -1 不限制张数。").also {
                accelerateToolDailyLimit = it
            }
        )
        modelFields.addField(
            BooleanModelField(
                "useSpecialFood",
                "使用特殊食品 | 开启",
                false
            ).withDesc("消耗库存中的特殊食品加快产蛋。日常和爱心鸡结号使用次数分开计算。").also { useSpecialFood = it })
        modelFields.addField(
            IntegerModelField(
                "useSpecialFoodCount",
                "使用特殊食品 | 日常每日次数限制(-1为无限制)",
                1,
                -1,
                null
            ).withDesc("日常投喂、普通公益补蛋和手动使用共用此上限。达到 10 个及以上时可能连续投喂。填 0 不用，填 -1 不限。").also {
                useSpecialFoodCount = it
            })
        modelFields.addField(
            IntegerModelField(
                "activitySpecialFoodCount",
                "使用特殊食品 | 活动每日次数限制(-1为无限制)",
                1,
                -1,
                null
            ).withDesc("只限制爱心鸡结号每天补蛋几次，不占日常次数。还需开启特殊食品和活动补蛋。填 0 不用，填 -1 不限。").also {
                activitySpecialFoodCount = it
            })
        modelFields.addField(
            BooleanModelField(
                "useNewEggCard",
                "新蛋卡 | 使用",
                false
            ).withDesc("自动消耗新蛋卡，立即增加爱心鸡蛋。想留到需要时再用请关闭。").also { useNewEggCard = it })
modelFields.addField(
    BooleanModelField(
        "useFenceTool",
        "篱笆卡 | 使用",
        false
    ).withDesc("自动消耗篱笆卡，让自家小鸡留在家中，防止好友小鸡来偷吃。").also { useFenceTool = it })
        modelFields.addField(
            BooleanModelField(
                "useDollTool",
                "数字公仔补签卡 | 自动补签",
                false
            ).withDesc("消耗数字公仔补签卡，按下方顺序补齐往月缺失的成就公仔。")
                .also { useDollTool = it })
        modelFields.addField(
            ChoiceModelField(
                "dollSupplementOrder",
                "数字公仔补签 | 补签顺序",
                DollSupplementOrder.OLD_TO_NEW,
                DollSupplementOrder.nickNames
            ).withDesc("补签卡有限时，选择先补最早缺少的月份，还是先补最近缺少的月份。")
                .also { dollSupplementOrder = it })
        modelFields.addField(
            BooleanModelField(
                "hireAnimal",
                "雇佣小鸡 | 开启",
                false
            ).withDesc("用饲料雇佣符合名单规则的好友小鸡来打工。NPC 小鸡另行设置。").also { hireAnimal = it })
        modelFields.addField(
            ChoiceModelField(
                "hireAnimalType",
                "雇佣小鸡 | 动作",
                HireAnimalType.HIRE,
                HireAnimalType.nickNames
            ).withDesc("“选中雇佣”只雇佣名单内的好友小鸡；“选中不雇佣”会雇佣名单外的好友小鸡。").also {
                hireAnimalType = it
            })
        modelFields.addField(
            FriendSelectionModelField(
                "hireAnimalList",
                "雇佣小鸡 | 好友列表"
            ).withDesc("选择要雇佣或排除的好友。使用排除名单时，留空将不排除任何好友。").also {
                hireAnimalList = it
            })
        modelFields.addField(
            BooleanModelField(
                "sendBackAnimal",
                "遣返 | 开启",
                false
            ).withDesc("按下方设置，把来你家偷吃或做客的小鸡送回好友庄园。").also { sendBackAnimal = it })
        modelFields.addField(
            ChoiceModelField(
                "sendBackAnimalWay",
                "遣返 | 方式",
                SendBackAnimalWay.NORMAL,
                SendBackAnimalWay.nickNames
            ).withDesc("选择常规赶回还是攻击后遣返。只想送回小鸡时选“常规”。").also {
                sendBackAnimalWay = it
            })
        modelFields.addField(
            ChoiceModelField(
                "sendBackAnimalType",
                "遣返 | 动作",
                SendBackAnimalType.BACK,
                SendBackAnimalType.nickNames
            ).withDesc("“选中遣返”只赶走名单内好友的小鸡；“选中不遣返”会赶走名单外好友的小鸡。").also {
                sendBackAnimalType = it
            })
        modelFields.addField(
            FriendSelectionModelField(
                "dontSendFriendList",
                "遣返 | 好友列表"
            ).withDesc("选择要遣返或要留下的好友小鸡。使用排除名单时，留空将不排除任何好友。").also {
                sendBackAnimalList = it
            })
        modelFields.addField(
            IntegerModelField("timeSendBack", "遣返 | 投喂后追加赶鸡检查(分钟,<10关闭)", 0, 0, 12 * 60).withDesc(
                "给自家小鸡喂食后再过多少分钟检查一次遣返。填小于 10 的数关闭这次额外检查，常规遣返不受影响。"
            ).also { timeSendBack = it }
        )
        modelFields.addField(
            FriendSelectionCountModelField(
                "feedFriendAnimalList",
                "帮喂小鸡 | 好友列表"
            ).withDesc("填写每天为每位好友帮喂几次。普通帮喂每次用你的饲料 180 克，家庭成员按家庭设置处理。").also {
                feedFriendAnimalList = it
            })
        modelFields.addField(
            BooleanModelField(
                "rewardFriend",
                "帮喂小鸡 | 打赏好友",
                false
            ).withDesc("用自己的爱心鸡蛋打赏帮你喂鸡的好友，会减少可用的爱心鸡蛋。").also { rewardFriend = it })
        modelFields.addField(BooleanModelField("getFeed", "一起拿饲料 | 开启", false).withDesc(
            "参加“一起拿饲料”，向好友发送赠送邀请。可在下方指定好友或允许随机赠送。"
        ).also {
            getFeed = it
        })
        modelFields.addField(
            ChoiceModelField(
                "getFeedType",
                "一起拿饲料 | 动作",
                GetFeedType.GIVE,
                GetFeedType.nickNames
            ).withDesc("“选中赠送”只发给名单内好友；“随机赠送”会从活动提供的好友中随机选，不受下方名单限制。").also { getFeedType = it })
        modelFields.addField(
            FriendSelectionModelField(
                "getFeedlList",
                "一起拿饲料 | 好友列表"
            ).withDesc("仅在选择“选中赠送”时生效。留空不向指定好友赠送，随机赠送不会使用这份名单。").also {
                getFeedlList = it
            })
        modelFields.addField(BooleanModelField("acceptGift", "好友麦子 | 收取", false).withDesc(
            "自动收下好友送来的麦子，不会因此向好友回赠。"
        ).also {
            acceptGift = it
        })
        modelFields.addField(
            BooleanModelField(
                "visitAnimal",
                "到访小鸡送礼 | 开启",
                false
            ).withDesc("处理到访小鸡的送礼互动，并按下方名单给好友送麦子。").also { visitAnimal = it })
        modelFields.addField(
            FriendSelectionCountModelField(
                "visitFriendList",
                "到访小鸡送礼 | 好友与次数"
            ).withDesc("为每位好友设置每天送几次麦子。需开启到访送礼，留空不按名单赠送。").also {
                visitFriendList = it
            })
        modelFields.addField(
            BooleanModelField(
                "notifyFriend",
                "通知赶鸡 | 开启",
                false
            ).withDesc("发现好友庄园有小鸡偷吃时，提醒好友赶鸡。不会替好友直接遣返。").also { notifyFriend = it })
        modelFields.addField(
            ChoiceModelField(
                "notifyFriendType",
                "通知赶鸡 | 动作",
                NotifyFriendType.NOTIFY,
                NotifyFriendType.nickNames
            ).withDesc("“选中通知”只提醒名单内好友；“选中不通知”会提醒名单外的好友。").also {
                notifyFriendType = it
            })
        modelFields.addField(
            FriendSelectionModelField(
                "notifyFriendList",
                "通知赶鸡 | 好友列表"
            ).withDesc("选择要提醒或免打扰的好友。使用排除名单时，留空将不排除任何好友。").also {
                notifyFriendList = it
            })
        modelFields.addField(BooleanModelField("family", "家庭 | 开启", false).withDesc(
            "在家庭中签到、领奖，并执行下方勾选的家庭互动。请吃美食、分享等操作需在选项中勾选。"
        ).also { family = it })
        modelFields.addField(
            SelectModelField(
                "familyOptions",
                "家庭 | 选项",
                LinkedHashSet<String?>(),
                farmFamilyOption()
            ).withDesc("请吃美食会按参与人数消耗同一种美食，不占补蛋次数。家庭睡觉优先用个人睡觉时间；未设置时，20:00 后在允许时安排。").also { familyOptions = it })
        modelFields.addField(
            ChoiceModelField(
                "familyAssignStrategy",
                "家庭 | 顶梁柱安排策略",
                FamilyAssignStrategy.RANDOM,
                FamilyAssignStrategy.nickNames
            ).withDesc("使用顶梁柱特权安排成员时，可随机安排，也可优先选择今天亲密值最低的成员。").also {
                familyAssignStrategy = it
            })
        modelFields.addField(
            ChoiceModelField(
                "familyShareMode",
                "家庭 | 好友分享动作",
                FamilyShareMode.INVITE_SELECTED,
                FamilyShareMode.nickNames,
            ).withDesc("勾选家庭好友分享后，“选中邀请”只邀请名单内好友；“选中不邀请”从其他好友中选择。").also {
                familyShareMode = it
            })
        modelFields.addField(
            FriendSelectionModelField(
                "familyShareList",
                "家庭 | 好友分享名单"
            ).withDesc("选择要邀请或排除的好友，可按分组选择。使用排除名单时，留空将不排除任何好友。").also {
                familyShareList = it
            })
        modelFields.addField(
            BooleanModelField(
                "donation",
                "每日捐蛋 | 开启",
                false
            ).withDesc("向公益项目捐爱心鸡蛋，同时会捐出可用的葵花籽。每日捐蛋上限只限制鸡蛋，不限制葵花籽。").also { donation = it })
        modelFields.addField(
            ChoiceModelField(
                "donationMode",
                "每日捐蛋 | 模式",
                DonationMode.ONE_AVAILABLE_PROJECT,
                DonationMode.nickNames
            ).withDesc("可只捐一个项目、捐所有可捐项目，或只捐尚未捐过的项目。选择多个项目可能多次扣除爱心鸡蛋。").also { donationMode = it })
        modelFields.addField(
            IntegerModelField(
                "donationAmount",
                "每日捐蛋 | 单次数量",
                1,
                1,
                20000
            ).withDesc("每次给一个普通公益项目捐多少颗蛋。当天剩余额度不足这个数量时跳过，不会改成少捐。").also { donationAmount = it })
        modelFields.addField(
            IntegerModelField(
                "maxDailyDonationCompetitionCount",
                "捐蛋 | 每日总上限",
                10,
                -1,
                20000
            ).withDesc("普通公益和爱心鸡结号每天合计最多捐多少颗蛋，普通公益优先。填 0 不捐蛋，填 -1 不限。").also {
                maxDailyDonationCompetitionCount = it
            })
        modelFields.addField(
            BooleanModelField(
                "loveChickenGathering",
                "爱心鸡结号 | 开启",
                false
            ).withDesc("自动报名、做活动任务并向指定项目捐蛋。与普通公益共用每日捐蛋额度，先扣普通公益用量。")
                .also { loveChickenGathering = it })
        modelFields.addField(ChoiceModelField(
            "loveChickenMode", "爱心鸡结号 | 模式", 1, arrayOf("激进", "稳定")
        ).withDesc("稳定模式按剩余周数和奖励门槛安排捐蛋，达标后仍会查看排名。激进模式会持续积累爱心值，并在周结算前争取第一，可能用掉更多鸡蛋。")
            .also { loveChickenMode = it })
        modelFields.addField(BooleanModelField(
            "loveChickenAnytimeCheck", "爱心鸡结号 | 稳定模式非蹲点评估", false
        ).withDesc("稳定模式下，允许在周日蹲点时段以外也为排名补捐。关闭后仍会做日常爱心任务。")
            .also { loveChickenAnytimeCheck = it })
        modelFields.addField(ChoiceModelField(
            "loveChickenWatchMode", "爱心鸡结号 | 蹲点模式", 0, arrayOf("单次", "持续")
        ).withDesc("单次模式只尝试完成一次排名目标；持续模式会在周结算前反复查看排名，必要时继续捐蛋。")
            .also { loveChickenWatchMode = it })
        modelFields.addField(StringModelField(
            "loveChickenTime", "爱心鸡结号 | 周日蹲点开始时间", "1958"
        ).withDesc("按北京时间填写四位时间，例如 1958 表示周日 19:58。也可填结算前几分钟开始，例如 2。")
            .also { loveChickenTime = it })
        modelFields.addField(IntegerModelField(
            "loveChickenRefreshInterval", "爱心鸡结号 | 持续蹲点间隔(秒)", 10, 1, 60
        ).withDesc("仅持续蹲点时生效。每隔这么多秒查看一次排名，间隔越短请求越频繁。周结算后停止。")
            .also { loveChickenRefreshInterval = it })
        modelFields.addField(IntegerModelField(
            "loveChickenOvertakeAmount", "爱心鸡结号 | 反超额外捐蛋数", 1, 1, 10000
        ).withDesc("反超时，目标是累计比对手多捐这么多颗蛋。平手不算反超。")
            .also { loveChickenOvertakeAmount = it })
        modelFields.addField(IntegerModelField(
            "loveChickenContributionMargin", "爱心鸡结号 | 一等奖爱心值余量", 10, 1, 10000
        ).withDesc("在一等奖末位爱心值的基础上再多争取多少爱心值。若最高成就要求更高，则按更高的目标计算。")
            .also { loveChickenContributionMargin = it })
        modelFields.addField(BooleanModelField(
            "loveChickenTrySpecialFood", "爱心鸡结号 | 蛋不足使用特殊食品", false
        ).withDesc("活动补捐时，蛋不够就消耗特殊食品加快产蛋。需开启“使用特殊食品”，受活动每日次数限制。")
            .also { loveChickenTrySpecialFood = it })
        modelFields.addField(
            BooleanModelField(
                "autoExchange",
                "装扮抽抽乐 | 最优兑换",
                false
            ).withDesc("开启装扮抽抽乐后，用活动余额优先兑换价值较高的奖励。未指定列表时也会自动兑换。").also { autoExchange = it })
        modelFields.addField(
            IntegerModelField("exchangeDaysBeforeEndIp", "装扮抽抽乐 | 活动结束前兑换天数(0每天)", 0, 0, 30).withDesc(
                "距活动结束还有多少天时开始兑换。填 0 表示每天都尝试兑换，不是关闭。需开启“最优兑换”。"
            ).also { exchangeDaysBeforeEndIp = it }
        )
        modelFields.addField(
            SelectAndCountModelField(
                "autoExchangeList",
                "装扮抽抽乐 | 自定义兑换列表",
                LinkedHashMap()
            ) { refreshIpChouChouLeExchangeOptionsForSettings() }.withDesc(
                "填写后只兑换列表内的奖励。留空仍会按价值自动选，想停止兑换请关闭“最优兑换”。"
            ).also {
                autoExchangeList = it
            })
        modelFields.addField(
            BooleanModelField(
                "paradiseCoinExchangeBenefit",
                "小鸡乐园 | 兑换权益",
                false
            ).withDesc("使用小鸡乐园币兑换已选权益。需要补充饲料时也可能使用相应兑换项。").also { paradiseCoinExchangeBenefit = it })
        modelFields.addField(
            SelectModelField(
                "paradiseCoinExchangeBenefitList",
                "小鸡乐园 | 权益列表",
                LinkedHashSet<String?>()
            ) {
                refreshParadiseCoinExchangeOptionsForSettings()
            }.withDesc("只勾选愿意花乐园币兑换的权益。需启用小鸡乐园兑换，留空不兑换。").also {
                paradiseCoinExchangeBenefitList = it
            })
        modelFields.addField(
            SelectAndCountModelField(
                "paradiseCoinExchangeStockLimits", "小鸡乐园 | 库存额度", LinkedHashMap<String?, Int?>(),
                this::refreshParadiseCoinExchangeOptionsForSettings,
                "填写库存额度"
            ).withDesc("道具按张、饲料按克设置库存上限。达到上限后不再兑换。填 0 不兑换，留空或填 -1 不限库存。").also {
                paradiseCoinExchangeStockLimits = it
            })
        modelFields.addField(
            BooleanModelField(
                "queryOrnamentMall",
                "装扮商城 | 开启",
                false
            ).withDesc("查看装扮币余额和可兑换的装扮。下方若选了装扮等级，还会花装扮币兑换。").also { queryOrnamentMall = it })
        modelFields.addField(
            ChoiceModelField(
                "autoExchangeOrnamentLevel",
                "装扮商城 | 自动兑换等级",
                OrnamentLevel.NONE,
                OrnamentLevel.nickNames
            ).withDesc("选“仅查询，不兑换”可保留装扮币。选择等级后会自动兑换该等级未拥有的装扮，选“全部”则不限等级。").also { autoExchangeOrnamentLevel = it })
        return modelFields
    }

    override fun boot(classLoader: ClassLoader?) {
        super.boot(classLoader)
        instance = this
        // 排位赛已退出支持，启动时撤销升级前保存的蹲点计划。
        UnifiedScheduler.cancelPersistentByName(ApplicationHook.appContext, "庄园子任务:DR")
        addIntervalLimit("com.alipay.antfarm.enterFarm", FixedOrRangeIntervalLimit("1700-2000", 1700, 2000))
    }

    override suspend fun runSuspend() = farmWorkflowQueue.submit {
        try {
            val tc = TimeCounter(TAG)
            val userId = UserMap.currentUid
            Log.farm("执行开始-${getName()}")
            invalidToolTypesThisRound.clear()
            farmTaskExecutionState = TaskFlowExecutionState()
            farmAwardNoProgressIds.clear()
            farmWorkAttempted.clear()
            manurePotCollectionBlockedThisRound = false
            manurePotBelowThresholdReported.clear()

            if (!runFarmLifecycleWorkflow(tc)) {
                return@submit
            }
            val pendingFarmTaskFinalization = runFarmTaskWorkflow(tc, userId)
            val pendingFarmTaskFinalizationAfterSocial = runFarmSocialWorkflow(tc, pendingFarmTaskFinalization)
            runFarmFinalizeWorkflow(tc, pendingFarmTaskFinalizationAfterSocial)
        } catch (e: CancellationException) {
            // 协程取消是正常现象，不记录为错误
             Log.farm("AntFarm 协程被取消")
            throw e  // 必须重新抛出以保证取消机制正常工作
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "AntFarm.start.run err:",t)
        } finally {
            Log.farm("执行结束-${getName()}")
        }
    }

    internal fun shouldHireAnimalNow(): Boolean {
        return hireAnimal?.value == true && AnimalFeedStatus.SLEEPY.name != ownerAnimal.animalFeedStatus
    }

    internal fun shouldRunNpcAnimalLogic(): Boolean {
        return npcAnimalType?.value != NpcConfig.NONE.ordinal
    }

    internal fun isOwnerAnimalSleeping(): Boolean {
        return AnimalFeedStatus.SLEEPY.name == ownerAnimal.animalFeedStatus
    }

    internal fun isOwnerAnimalAtHome(): Boolean {
        return AnimalInteractStatus.HOME.name == ownerAnimal.animalInteractStatus
    }

    internal fun ensureOwnerAnimalAtHome(actionName: String): Boolean {
        if (AnimalInteractStatus.HOME.name == ownerAnimal.animalInteractStatus) {
            return true
        }

        Log.farm("$actionName 前检测到小鸡不在庄园，尝试召回")
        recallAnimal()
        if (!ownerFarmId.isNullOrBlank()) {
            syncAnimalStatus(ownerFarmId)
        }
        if (AnimalInteractStatus.HOME.name == ownerAnimal.animalInteractStatus) {
            return true
        }

        Log.farm("$actionName 跳过：小鸡仍不在庄园[互动状态=${ownerAnimal.animalInteractStatus ?: "未知"}]")
        return false
    }

    internal fun shouldHarvestProduceNow(): Boolean {
        return harvestProduce?.value == true && benevolenceScore >= 1
    }

    internal fun shouldDonateEggNow(userId: String?): Boolean {
        if (donation?.value != true || userId.isNullOrBlank()) {
            return false
        }
        val amount = donationAmount?.value ?: 1
        val dailyLimit = maxDailyDonationCompetitionCount?.value ?: -1
        if (dailyLimit >= 0) {
            val remainingQuota = dailyLimit - Status.getDailyDonationTotal(userId)
            if (remainingQuota < amount) {
                return false
            }
        }
        if (Status.hasFlagToday(StatusFlags.FLAG_FARM_DAILY_DONATION_DONE_PREFIX + userId)) {
            return false
        }
        if (harvestBenevolenceScore >= amount) {
            return true
        }
        if (benevolenceScore >= 1.0) {
            return true
        }
        if (useNewEggCard?.value == true) return true
        if (!isAutoUseSpecialFoodEnabled() || isOwnerAnimalSleeping() || !isOwnerAnimalAtHome()) {
            return false
        }
        val specialFoodDailyLimit = useSpecialFoodCount?.value ?: -1
        val specialFoodUsedToday = Status.getIntFlagToday(StatusFlags.FLAG_FARM_SPECIAL_FOOD_DAILY_COUNT) ?: 0
        if (specialFoodDailyLimit >= 0 &&
            specialFoodUsedToday >= specialFoodDailyLimit
        ) {
            return false
        }
        return true
    }

    internal fun isAutoUseSpecialFoodEnabled(): Boolean {
        return useSpecialFood?.value == true
    }

    /**
     * 返回已由 useFarmFood 回查学习到的单份产蛋进度；未知时不猜测。
     */
    internal fun getKnownSpecialFoodProduce(cuisineId: String): Double? =
        specialFoodUnitProduce[cuisineId]

    private fun rememberSpecialFoodCuisineSnapshot(cuisineList: JSONArray?) {
        if (cuisineList == null) {
            return
        }
        specialFoodCuisineSnapshot = JSONArray(cuisineList.toString())
    }

    private fun copySpecialFoodCuisineSnapshot(): JSONArray? {
        return specialFoodCuisineSnapshot?.let { JSONArray(it.toString()) }
    }

    internal fun useDailySpecialFoodIfNeeded(): Int {
        if (!isAutoUseSpecialFoodEnabled()) {
            return 0
        }
        if (isOwnerAnimalSleeping()) {
            Log.farm("小鸡正在睡觉，跳过特殊食品")
            return 0
        }
        if (!isOwnerAnimalAtHome()) {
            Log.farm("小鸡当前不在庄园，暂不使用特殊食品，等待召回后再试")
            return 0
        }

        val dailyLimit = useSpecialFoodCount?.value ?: -1
        val usedToday = Status.getIntFlagToday(StatusFlags.FLAG_FARM_SPECIAL_FOOD_DAILY_COUNT) ?: 0
        if (dailyLimit >= 0 && usedToday >= dailyLimit) {
            Status.setFlagToday(StatusFlags.FLAG_FARM_SPECIAL_FOOD_LIMIT)
            Log.farm("特殊食品今日已使用${usedToday}个，达到每日上限${dailyLimit}个，跳过")
            return 0
        }

        var cuisineList = copySpecialFoodCuisineSnapshot()
        if (cuisineList == null) {
            if (ownerFarmId.isNullOrBlank()) {
                Log.farm("特殊食品读取库存快照失败：ownerFarmId为空，跳过本轮")
                return 0
            }
            syncAnimalStatus(ownerFarmId)
            cuisineList = copySpecialFoodCuisineSnapshot()
        }
        if (cuisineList == null) {
            Log.farm("特殊食品读取库存快照失败：cuisineList为空，跳过本轮")
            return 0
        }

        val remainingDailyQuota = if (dailyLimit > 0) dailyLimit - usedToday else -1
        val usedCount = useSpecialFood(
            cuisineList = cuisineList,
            maxUsage = remainingDailyQuota,
            guardScene = "庄园自动链路"
        )
        if (usedCount > 0) {
            specialFoodCuisineSnapshot = null
        }
        return usedCount
    }

    private fun persistentFarmDedupeKey(childId: String): String {
        val owner = AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
            ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
            ?: "default"
        return "farm_child_${owner}::$childId"
    }

    private fun currentUserDataStore() = UserDataStoreManager.getInstance(
        AccountSessionCoordinator.currentUserId() ?: UserMap.currentUid
    )

    private fun getBigEaterUsedCount(): Int {
        return Status.getIntFlagToday(StatusFlags.FLAG_FARM_BIG_EATER_USED_COUNT) ?: 0
    }

    private fun putBigEaterUsedCount(count: Int) {
        Status.setIntFlagToday(StatusFlags.FLAG_FARM_BIG_EATER_USED_COUNT, count)
    }

    private fun getFarmAnswerCache(): MutableMap<String, String> {
        return currentUserDataStore()
            ?.getOrCreate<MutableMap<String, String>>(FARM_ANSWER_CACHE_KEY)
            ?: mutableMapOf()
    }

    private fun putFarmAnswerCache(cache: Map<String, String>) {
        currentUserDataStore()?.put(FARM_ANSWER_CACHE_KEY, cache)
    }

    /**
     * 大表鸽满产遣返前保存待收事实；收取反馈前先确认离场，支持遣返和奖励生成分别恢复。
     * 空字符串表示反馈尚未被首次观察到，非空值是已绑定、必须回查消失的 creditFeedbackId。
     */
    internal fun hasPendingZhimaPigeonRewardReceipt(): Boolean =
        currentUserDataStore()?.get(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, String::class.java) != null

    internal fun pendingZhimaPigeonRewardFeedbackId(): String? =
        currentUserDataStore()?.get(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, String::class.java)

    private fun markZhimaPigeonRewardReceiptPending(): Boolean {
        val userDataStore = currentUserDataStore() ?: run {
            Log.error(TAG, "芝麻大表鸽🤖[无法取得账号私有存储，未登记芝麻粒待收状态]")
            return false
        }
        if (!hasPendingZhimaPigeonRewardReceipt()) {
            userDataStore.put(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, "")
        }
        return userDataStore.get(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, String::class.java) != null
    }

    internal suspend fun confirmZhimaPigeonDeparture(): Boolean = farmWorkflowQueue.submit {
        if (ownerFarmId.isNullOrBlank() && enterFarm() == null) return@submit false
        val config = NpcConfig.ZHIMA_PIGEON
        val current = syncNpcAnimalStatus(config.source, "SYNC_PIGEON_REWARD") ?: return@submit false
        val pigeon = current.find(config.animalId) ?: return@submit true
        checkNpcReward(pigeon, config)
        val refreshed = syncNpcAnimalStatus(config.source, "SYNC_PIGEON_DEPARTURE") ?: return@submit false
        refreshed.find(config.animalId) == null
    }

    internal fun bindZhimaPigeonRewardFeedbackId(creditFeedbackId: String): Boolean {
        if (creditFeedbackId.isBlank() || !hasPendingZhimaPigeonRewardReceipt()) {
            return false
        }
        val userDataStore = currentUserDataStore() ?: return false
        userDataStore.put(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, creditFeedbackId)
        return userDataStore.get(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, String::class.java) == creditFeedbackId
    }

    internal fun confirmZhimaPigeonRewardReceipt(rewardReceived: Boolean = true): Boolean {
        val userDataStore = currentUserDataStore() ?: return false
        if (userDataStore.get(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, String::class.java) == null) {
            return false
        }
        userDataStore.remove(ZHIMA_PIGEON_REWARD_RECEIPT_KEY)
        if (userDataStore.get(ZHIMA_PIGEON_REWARD_RECEIPT_KEY, String::class.java) != null) {
            Log.error(TAG, "芝麻大表鸽🤖[清除芝麻粒待收状态失败，保留后续重试]")
            return false
        }
        // 产出轮次结束只清理该轮待收记录，不改变炼金日任务和雇佣任务的完成事实。
        if (isZhimaPigeonConfigured()) {
            deferFarmWork("zhimaPigeon", System.currentTimeMillis() + 1000L)
            scheduleFarmPendingWork()
            Log.farm(if (rewardReceived) "芝麻大表鸽🤖[反馈收取已回查确认，已交由庄园调度续雇]"
                else "芝麻大表鸽🤖[无对应业务对象的待收记录已清理，已交由庄园调度续雇]")
        } else {
            Log.farm(if (rewardReceived) "芝麻大表鸽🤖[反馈收取已回查确认]"
                else "芝麻大表鸽🤖[无对应业务对象的待收记录已清理]")
        }
        return true
    }

    internal fun registerPersistentChildTask(
        childId: String,
        group: String,
        triggerAtMs: Long,
        extraPayload: JSONObject = JSONObject()
    ) {
        val context = ApplicationHook.appContext ?: return
        if (triggerAtMs <= System.currentTimeMillis()) return
        try {
            val ownerUserId = AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() } ?: return
            val farmId = ownerFarmId?.takeIf { it.isNotBlank() }
                ?: extraPayload.optString("farm_id").takeIf { group == "LC" && it.isNotBlank() } ?: return
            val payload = JSONObject(extraPayload.toString())
                .put("child_kind", PERSISTENT_CHILD_KIND)
                .put("child_id", childId)
                .put("group", group)
                .put("farm_id", farmId)
                .put("owner_user_id", ownerUserId)
                .put("session_epoch", AccountSessionCoordinator.currentSessionEpoch())

            val schedule = UnifiedScheduler.schedulePersistentTrigger(
                context = context,
                name = "庄园子任务:$group",
                kind = PersistentScheduleKind.MODULE_CHILD,
                triggerAtMs = triggerAtMs,
                dedupeKey = persistentFarmDedupeKey(childId),
                payloadJson = payload.toString(),
                toleranceMs = PersistentScheduleDefaults.DEFAULT_TOLERANCE_MS,
                ownerUserId = ownerUserId,
                sessionEpoch = AccountSessionCoordinator.currentSessionEpoch()
            )
            if (PersistentLaunchPolicy.isFrontLaunchDisabled(schedule.lastError)) {
                Log.farm("庄园持久子任务[$group][$childId]已因禁止系统调度前台拉起目标应用降级为仅进程存活时等待，需手动打开目标应用后恢复")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "注册庄园持久子任务失败[$group][$childId]", t)
        }
    }

    internal fun cancelPersistentChildTask(childId: String) {
        UnifiedScheduler.cancelPersistentByDedupeKey(ApplicationHook.appContext, persistentFarmDedupeKey(childId))
    }

    internal fun triggerPersistentChildTask(
        childId: String,
        group: String,
        payloadJson: String,
        source: String,
        scheduleId: String,
    ): Boolean {
        val payload = runCatching { JSONObject(payloadJson) }.getOrElse {
            Log.printStackTrace(TAG, "庄园持久子任务载荷无效[$group][$childId]", it)
            return false
        }
        val ownerUserId = payload.optString("owner_user_id").trim()
        val payloadSessionEpoch = payload.optLong("session_epoch", 0L)
        val currentOwnerUserId = AccountSessionCoordinator.currentUserId().orEmpty()
        if (ownerUserId.isBlank() || ownerUserId != currentOwnerUserId) {
            Log.farm("庄园持久子任务[$group][$childId]账号不匹配，跳过: owner=$ownerUserId current=$currentOwnerUserId")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "farm_owner_mismatch:$source",
            )
            return true
        }
        if (!isPersistentChildSessionCurrent(currentOwnerUserId, payloadSessionEpoch)) {
            Log.farm("庄园持久子任务[$group][$childId]会话无效，跳过触发: owner=$currentOwnerUserId session=$payloadSessionEpoch")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "farm_invalid_session:$source",
            )
            return true
        }
        if (!isEnable()) {
            Log.farm("庄园持久子任务[$group][$childId]触发时模块已关闭，跳过")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "farm_disabled:$source",
            )
            return true
        }
        val worker =
            runCatching {
                GlobalThreadPools.execute(GlobalThreadPools.computeDispatcher) {
                    if (!PersistentScheduleRegistry.markRunning(scheduleId, source = "farm_worker_start:$source")) return@execute
                    try {
                        runPersistentChildTask(childId, group, payload, source, currentOwnerUserId.orEmpty(), payloadSessionEpoch)
                        PersistentScheduleRegistry.markFired(
                            ApplicationHook.appContext,
                            scheduleId,
                            source = "farm_worker_success:$source",
                        )
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, "庄园持久子任务执行失败[$group][$childId]", t)
                        PersistentScheduleRegistry.markFailed(
                            ApplicationHook.appContext,
                            scheduleId,
                            t.message ?: t.javaClass.name,
                            source = "farm_worker_exception:$source",
                        )
                    }
                }
            }.onFailure { error ->
                Log.printStackTrace(TAG, "庄园持久子任务提交失败[$group][$childId]", error)
                PersistentScheduleRegistry.markFailed(
                    ApplicationHook.appContext,
                    scheduleId,
                    "worker_submit_failed:${error.javaClass.simpleName}",
                    source = "farm_worker_submit:$source",
                )
            }.getOrNull() ?: return false
        worker.invokeOnCompletion { error ->
            PersistentScheduleRegistry.markWorkerFailedIfActive(
                ApplicationHook.appContext,
                scheduleId,
                "worker_completed_without_terminal_state:${error?.javaClass?.simpleName ?: "none"}",
                source = "farm_worker_completion:$source",
            )
        }
        return true
    }

    private fun isPersistentChildSessionCurrent(ownerUserId: String, sessionEpoch: Long): Boolean {
        return ownerUserId.isNotBlank() &&
            sessionEpoch > 0L &&
            AccountSessionCoordinator.isCurrentSession(ownerUserId, sessionEpoch)
    }

    internal suspend fun runPersistentChildTask(
        childId: String,
        group: String,
        payload: JSONObject,
        source: String,
        ownerUserId: String,
        sessionEpoch: Long
    ) {
        farmWorkflowQueue.submit {
            val executionLease = ApplicationHook.appContext?.let {
                WakeLockManager.acquire(it, PersistentScheduleDefaults.TASK_EXECUTION_WAKELOCK_MS, source = "farm_child:$source")
            }
            try {
        if (!isPersistentChildSessionCurrent(ownerUserId, sessionEpoch)) {
            Log.farm("庄园持久子任务[$group][$childId]会话已切换，取消执行: owner=$ownerUserId session=$sessionEpoch")
            return@submit
        }
        if (!isEnable() || !check() || ApplicationHookConstants.isOffline()) {
            Log.farm("庄园子任务[$group]当前受全局执行限制，留待自然调度")
            return@submit
        }
        if (group == "LC") {
            val current = PersistentScheduleRegistry.list().firstOrNull {
                it.dedupeKey == persistentFarmDedupeKey(childId)
            } ?: return@submit
            if (current.triggerAtMs != payload.optLong("trigger_at")) return@submit
            // 内存与持久唤醒可能同时到期；在庄园互斥锁内消费这一个计划。
            loveChickenChildTask?.cancel()
            loveChickenChildTask = null
            cancelPersistentChildTask(childId)
        }
        farmTaskExecutionState = TaskFlowExecutionState()
        farmAwardNoProgressIds.clear()
        farmWorkAttempted.clear()
        invalidToolTypesThisRound.clear()
        val entered = enterFarm()
        currentCoroutineContext().ensureActive()
        if (!isPersistentChildSessionCurrent(ownerUserId, sessionEpoch)) return@submit
        if (entered == null) {
            if (group == "LC" && !ApplicationHookConstants.isOffline()) {
                // 爱心鸡任务进入庄园失败后延后十分钟重新唤醒，避免入口异常时立即反复请求；不阻塞当前流程。
                val retryAt = System.currentTimeMillis() + 10 * 60_000L
                registerPersistentChildTask(childId, group, retryAt, JSONObject(payload.toString()).put("trigger_at", retryAt))
            }
            return@submit
        }
        val farmId = payload.optString("farm_id")
        if (farmId.isBlank() || farmId != ownerFarmId) return@submit
        Log.farm("庄园持久子任务触发[$group][$childId] source=$source")
        when (group) {
            "AS" -> runSleepChildTask()
            "AW" -> runWakeUpChildTask()
            "FA" -> runFeedChildTask()
            "KC" -> runSendBackChildTask()
            "HIRE" -> runHireChildTask()
            "LC" -> if (loveChickenGathering?.value == true) runLoveChickenGatheringPersistentTask(payload)
            "FD" -> runDueFarmWork()
            else -> Log.farm("未知庄园持久子任务[$group][$childId]，跳过")
        }
        if (!isPersistentChildSessionCurrent(ownerUserId, sessionEpoch)) return@submit
        refreshFarmFeedingSchedule()
        scheduleFarmPendingWork()
            } finally {
                executionLease?.close()
            }
        }
    }

    private suspend fun runSleepChildTask() {
        val sleepAt = configuredFarmSleepTime() ?: return
        if (System.currentTimeMillis() < sleepAt) return
        if (!isOwnerAnimalSleeping()) {
            animalSleepNow()
        }
        syncAnimalStatus(ownerFarmId)
        receiveFarmAwards()
    }

    internal fun wakeFarmIfDue() {
        val wakeAt = farmConfiguredTime(wakeUpTime) ?: return
        val now = System.currentTimeMillis()
        if (now < wakeAt || now >= (configuredFarmSleepTime() ?: Long.MAX_VALUE)) return
        animalWakeUpNow()
        syncAnimalStatus(ownerFarmId)
    }

    private suspend fun runWakeUpChildTask() {
        if (wakeUpTime?.isDisabled() != false) return
        val wakeAt = farmConfiguredTime(wakeUpTime) ?: return
        val now = System.currentTimeMillis()
        if (now < wakeAt || now >= (configuredFarmSleepTime() ?: Long.MAX_VALUE)) return
        animalWakeUpNow()
        syncAnimalStatus(ownerFarmId)
        if (!isOwnerAnimalSleeping()) {
            handleAutoFeedAnimal()
            runFarmResourceWork(allowSnackExchangeAtEnd = snackExchangeTiming?.value == 0)
            runDueFarmWork()
        }
    }

    private suspend fun runFeedChildTask() {
        if (feedAnimal?.value != true && useAccelerateTool?.value != true && useBigEaterTool?.value != true) return
        Log.farm("🔔 蹲点投喂任务触发")
        if (sendBackAnimal?.value == true) {
            sendBackAnimal()
        }
        recallAnimal()
        if (shouldRunNpcAnimalLogic()) handleNpcAnimalLogic()
        val stockBefore = foodStock
        handleAutoFeedAnimal(true)
        if (!ApplicationHookConstants.isOffline() && (foodStock < stockBefore || unreceiveTaskAward > 0)) {
            val exchange = snackExchangeTiming?.value == 0
            receiveFarmAwards(allowSnackExchange = exchange, includeKitchen = false)
            runHireAnimalFeedTaskFlow(allowSnackExchange = exchange, receiveOnly = true)
        }
        runDueFarmWork()
        Log.farm("🔄 下一次蹲点任务已创建")
    }

    private fun runSendBackChildTask() {
        if (sendBackAnimal?.value != true) return
        Log.farm("🔔 蹲点赶鸡任务触发")
        sendBackAnimal()
    }

    private suspend fun runHireChildTask() {
        if (shouldRunNpcAnimalLogic()) handleNpcAnimalLogic()
        if (!shouldHireAnimalNow()) return
        runFarmResourceWork(includeGames = false, allowSnackExchangeAtEnd = snackExchangeTiming?.value == 0)
    }

    internal fun preloadFarmTools() {
        listFarmTool()
    }

    internal fun refreshFarmFeedingSchedule() {
        if (ApplicationHookConstants.isOffline()) return
        syncAnimalStatus(ownerFarmId)
        if (isOwnerAnimalSleeping() || !isOwnerAnimalAtHome()) return
        if (feedAnimal?.value != true && useAccelerateTool?.value != true && useBigEaterTool?.value != true) return
        val remaining = countdown?.takeIf { it > 0 } ?: return
        scheduleFarmChildTask("FA|$ownerFarmId", "FA", System.currentTimeMillis() + remaining * 1000L)
    }

    /**
     * 召回小鸡
     */
    internal fun recallAnimal() {
        try {
            //召回小鸡相关操作
            if (AnimalInteractStatus.HOME.name != ownerAnimal.animalInteractStatus) { //如果小鸡不在家
                if ("ORCHARD" == ownerAnimal.locationType) {
                    Log.farm("庄园通知📣[你家的小鸡给拉去除草了！]")
                    val joRecallAnimal = JSONObject(
                        AntFarmRpcCall.orchardRecallAnimal(
                            ownerAnimal.animalId,
                            ownerAnimal.currentFarmMasterUserId
                        )
                    )
                    val manureCount = joRecallAnimal.getInt("manureCount")
                    Log.farm("召回小鸡📣[收获:肥料" + manureCount + "g]")
                } else {
                    Log.farm("DEBUG:$ownerAnimal")

                    syncAnimalStatus(ownerFarmId)
                    val subAnimalType = SubAnimalType.values().firstOrNull { it.name == ownerAnimal.subAnimalType }
                    when (subAnimalType) {
                        SubAnimalType.GUEST -> Log.farm("小鸡到好友家去做客了")
                        SubAnimalType.NORMAL -> Log.farm("小鸡太饿，离家出走了")
                        SubAnimalType.PIRATE -> Log.farm("小鸡外出探险了")
                        SubAnimalType.WORK -> Log.farm("小鸡出去工作啦")
                        null -> Log.error(TAG, "小鸡外出类型未知：${ownerAnimal.subAnimalType}")
                    }
                    val userName =
                        UserMap.getMaskName(AntFarmRpcCall.farmId2UserId(ownerAnimal.currentFarmId))
                    val feedStatus = AnimalFeedStatus.values().firstOrNull { it.name == ownerAnimal.animalFeedStatus }
                    when (feedStatus) {
                        AnimalFeedStatus.HUNGRY -> Log.farm("小鸡在[$userName]的庄园里挨饿")
                        AnimalFeedStatus.EATING -> Log.farm("小鸡在[$userName]的庄园里吃得津津有味")
                        AnimalFeedStatus.SLEEPY -> Log.farm("小鸡在[$userName]的庄园里睡觉")
                        AnimalFeedStatus.NONE -> Log.farm("小鸡在[$userName]的庄园里状态未知")
                        null -> Log.error(TAG, "小鸡进食状态未知：${ownerAnimal.animalFeedStatus}")
                    }
                    val recall = when (recallAnimalType!!.value) {
                        RecallAnimalType.ALWAYS -> true
                        RecallAnimalType.WHEN_THIEF -> subAnimalType != null && subAnimalType != SubAnimalType.GUEST
                        RecallAnimalType.WHEN_HUNGRY -> feedStatus == AnimalFeedStatus.HUNGRY
                        else -> false
                    }
                    if (recall) {
                        recallAnimal(
                            ownerAnimal.animalId,
                            ownerAnimal.currentFarmId,
                            ownerFarmId,
                            userName
                        )
                        syncAnimalStatus(ownerFarmId)
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "recallAnimal err:", e)
        }
    }

    private data class OrnamentMallSnapshot(
        val balance: Double,
        val items: List<OrnamentMallItem>
    )

    private data class OrnamentMallItem(
        val spuId: String,
        val skuId: String,
        val name: String,
        val level: String,
        val price: Double,
        val offlineTime: Long,
        val itemStatus: String,
        val itemStatusList: JSONArray?
    )

    /**
     * 处理装扮币商城逻辑
     */
    internal suspend fun handleOrnamentMall() {
        try {
            syncOrnamentCoinForMall()

            var snapshot = queryOrnamentMallSnapshot() ?: return
            val configLevelIdx = normalizeOrnamentLevelIndex(autoExchangeOrnamentLevel?.value)
            val configLevelStr = OrnamentLevel.levels[configLevelIdx]
            val isQueryOnly = configLevelIdx == OrnamentLevel.NONE

            Log.farm("装扮商城💸[当前余额: ${snapshot.balance} 装扮币 | 设定等级: ${OrnamentLevel.nickNames[configLevelIdx]}${if (isQueryOnly) " (仅查询模式)" else ""}]")

            if (isQueryOnly) {
                val unownedItems = snapshot.items.filterNot { isOwnedOrnament(it) }
                unownedItems.forEach { item ->
                    Log.farm(
                        "装扮商城🔍[发现未拥有: ${item.name} | 等级: ${item.level} | 价格: ${item.price} | " +
                            "过期时间: ${formatOrnamentExpireTime(item.offlineTime)} | 状态: ${formatOrnamentStatus(item).ifBlank { "可兑换/待确认" }}]"
                    )
                }
                if (unownedItems.isEmpty()) {
                    Log.farm("装扮商城🔍[未发现新的未拥有装扮]")
                }
                return
            }

            val processedSpuIds = linkedSetOf<String>()
            var foundMatch = false
            while (true) {
                val item = snapshot.items.firstOrNull {
                    it.spuId !in processedSpuIds &&
                        !isOwnedOrnament(it) &&
                        matchesOrnamentLevel(it, configLevelStr)
                } ?: break
                processedSpuIds.add(item.spuId)
                foundMatch = true

                val blockedReason = blockedOrnamentExchangeReason(item)
                if (blockedReason.isNotBlank()) {
                    Log.farm("装扮商城💸[${item.name}]跳过：$blockedReason")
                    continue
                }
                if (item.skuId.isBlank()) {
                    Log.farm("装扮商城💸[${item.name}]跳过：缺少 skuId")
                    continue
                }
                if (snapshot.balance < item.price) {
                    Log.farm("装扮商城💸[${item.name}]余额不足 (需要: ${item.price}, 当前: ${snapshot.balance})")
                    continue
                }
                if (!verifyOrnamentDetailBeforeExchange(item)) {
                    continue
                }

                Log.farm("装扮商城💸[准备兑换 ${item.name} (${item.level}), 价格: ${item.price}]")

                val exchangeJo = runCatching {
                    JSONObject(AntFarmRpcCall.exchangeOrnamentBenefit(item.spuId, item.skuId))
                }.onFailure {
                    Log.printStackTrace(TAG, "exchangeOrnamentBenefit err:", it)
                }.getOrNull() ?: continue
                if (isOrnamentRpcSuccess(exchangeJo)) {
                    val refreshedSnapshot = queryOrnamentMallSnapshot()
                    if (refreshedSnapshot == null) {
                        Log.farm("装扮商城💸[已调用兑换但未回查确认: ${item.name} | ${formatOrnamentRpcResult(exchangeJo)}]")
                        continue
                    }
                    val refreshedItem = refreshedSnapshot.items.firstOrNull { it.spuId == item.spuId }
                    if (refreshedItem == null || isOwnedOrnament(refreshedItem)) {
                        Log.farm("装扮商城💸[兑换成功并回查确认: ${item.name} | 当前余额: ${refreshedSnapshot.balance}]")
                    } else {
                        Log.farm(
                            "装扮商城💸[已调用兑换但未回查确认: ${item.name} | " +
                                "回查状态: ${formatOrnamentStatus(refreshedItem).ifBlank { refreshedItem.itemStatus.ifBlank { "UNKNOWN" } }}]"
                        )
                    }
                    snapshot = refreshedSnapshot
                } else {
                    Log.farm("装扮商城💸[兑换失败: ${item.name} | ${formatOrnamentRpcResult(exchangeJo)}]")
                }
            }

            if (!foundMatch) {
                Log.farm("装扮商城💸[当前选择等级(${OrnamentLevel.nickNames[configLevelIdx]})中没有发现未兑换的装扮]")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "handleOrnamentMall err:", t)
        }
    }

    private fun syncOrnamentCoinForMall() {
        runCatching {
            JSONObject(AntFarmRpcCall.syncOrnamentCoin())
        }.onSuccess { jo ->
            if (!isOrnamentRpcSuccess(jo)) {
                Log.farm("装扮商城💸[同步装扮币失败，继续尝试查询商城: ${formatOrnamentRpcResult(jo)}]")
            }
        }.onFailure {
            Log.printStackTrace(TAG, "syncOrnamentCoinForMall err:", it)
        }
    }

    private fun queryOrnamentMallSnapshot(pageSize: Int = 10): OrnamentMallSnapshot? {
        val items = mutableListOf<OrnamentMallItem>()
        val seenSpuIds = linkedSetOf<String>()
        var balance = 0.0
        var startIndex = 0

        while (true) {
            val jo = runCatching {
                JSONObject(AntFarmRpcCall.getOrnamentItemList(pageSize, startIndex))
            }.onFailure {
                Log.printStackTrace(TAG, "queryOrnamentMallSnapshot err:", it)
            }.getOrNull() ?: return null

            if (!isOrnamentRpcSuccess(jo)) {
                Log.farm("装扮商城💸[获取列表失败: startIndex=$startIndex | ${formatOrnamentRpcResult(jo)}]")
                return null
            }

            jo.optJSONObject("mallAccountInfoVO")
                ?.optJSONObject("holdingCount")
                ?.takeIf { it.has("amount") }
                ?.let { balance = it.optDouble("amount", balance) }

            val itemInfoVOList = jo.optJSONArray("itemInfoVOList")
            if (itemInfoVOList == null) {
                Log.farm("装扮商城💸[列表缺少 itemInfoVOList: startIndex=$startIndex]")
                return null
            }

            var newItemCount = 0
            for (i in 0 until itemInfoVOList.length()) {
                val itemJo = itemInfoVOList.optJSONObject(i) ?: return null
                val spuId = itemJo.optString("spuId").trim()
                if (spuId.isBlank() || !seenSpuIds.add(spuId)) continue
                newItemCount++
                val item = parseOrnamentMallItem(itemJo) ?: continue
                items.add(item)
            }

            val hasMore = if (jo.has("hasMore")) jo.optBoolean("hasMore", false) else itemInfoVOList.length() >= pageSize
            if (!hasMore) break
            val nextStartIndex = if (jo.has("nextStartIndex")) jo.optInt("nextStartIndex", -1) else startIndex + itemInfoVOList.length()
            if (itemInfoVOList.length() == 0 || newItemCount == 0 || nextStartIndex <= startIndex) {
                Log.farm("装扮商城💸[列表分页未前进: startIndex=$startIndex count=${itemInfoVOList.length()} hasMore=$hasMore nextStartIndex=$nextStartIndex]")
                return null
            }
            startIndex = nextStartIndex
        }

        return OrnamentMallSnapshot(balance, items)
    }

    private fun parseOrnamentMallItem(itemJo: JSONObject): OrnamentMallItem? {
        val spuId = itemJo.optString("spuId").trim()
        if (spuId.isBlank()) {
            return null
        }
        val spuExtendInfo = runCatching {
            itemJo.optString("spuExtendInfo")
                .takeIf { it.isNotBlank() }
                ?.let { JSONObject(it) }
        }.getOrNull()
        val skuModelList = itemJo.optJSONArray("skuModelList")
        return OrnamentMallItem(
            spuId = spuId,
            skuId = skuModelList?.optJSONObject(0)?.optString("skuId")?.trim().orEmpty(),
            name = itemJo.optString("spuName").trim().ifBlank { spuId },
            level = spuExtendInfo?.optString("dressUpLevel")?.trim().orEmpty().ifBlank { "UNKNOWN" },
            price = itemJo.optJSONObject("minPrice")?.optDouble("amount", 0.0) ?: 0.0,
            offlineTime = itemJo.optLong("offlineTime", 0L),
            itemStatus = itemJo.optString("itemStatus").trim(),
            itemStatusList = itemJo.optJSONArray("itemStatusList")
        )
    }

    private fun normalizeOrnamentLevelIndex(rawIndex: Int?): Int {
        val index = rawIndex ?: OrnamentLevel.NONE
        return if (index in OrnamentLevel.levels.indices) index else OrnamentLevel.NONE
    }

    private fun matchesOrnamentLevel(item: OrnamentMallItem, configLevel: String): Boolean {
        return configLevel == "ALL" || item.level == configLevel
    }

    private fun isOwnedOrnament(item: OrnamentMallItem): Boolean {
        return item.itemStatus == PropStatus.REACH_USER_HOLD_LIMIT.name ||
            ornamentStatusListContains(item, PropStatus.REACH_USER_HOLD_LIMIT.name)
    }

    private fun blockedOrnamentExchangeReason(item: OrnamentMallItem): String {
        val blockedStatuses = listOf(
            PropStatus.REACH_LIMIT.name,
            PropStatus.REACH_USER_HOLD_LIMIT.name,
            PropStatus.NO_ENOUGH_POINT.name
        )
        val status = blockedStatuses.firstOrNull {
            item.itemStatus == it || ornamentStatusListContains(item, it)
        } ?: return ""
        return runCatching { PropStatus.valueOf(status).nickName()?.toString() }
            .getOrNull()
            ?: status
    }

    private fun ornamentStatusListContains(item: OrnamentMallItem, status: String): Boolean {
        val list = item.itemStatusList ?: return false
        for (i in 0 until list.length()) {
            if (list.optString(i) == status) {
                return true
            }
        }
        return false
    }

    private fun verifyOrnamentDetailBeforeExchange(item: OrnamentMallItem): Boolean {
        val detailJo = runCatching {
            JSONObject(AntFarmRpcCall.getOrnamentItemDetail(item.spuId))
        }.onFailure {
            Log.printStackTrace(TAG, "verifyOrnamentDetailBeforeExchange err:", it)
        }.getOrNull() ?: return false
        if (!isOrnamentRpcSuccess(detailJo)) {
            Log.farm(
                "装扮商城💸[详情复核失败: ${item.name} | spuId=${item.spuId} | 等级=${item.level} | " +
                    "价格=${item.price} | 状态=${formatOrnamentStatus(item).ifBlank { item.itemStatus.ifBlank { "UNKNOWN" } }} | " +
                    formatOrnamentRpcResult(detailJo) + "]"
            )
            return false
        }
        return true
    }

    private fun isOrnamentRpcSuccess(jo: JSONObject): Boolean {
        return ExchangeSafetyRules.isSuccessResponse(jo) || ResChecker.checkRes(TAG, jo)
    }

    private fun formatOrnamentExpireTime(offlineTime: Long): String {
        return if (offlineTime > 0) TimeUtil.getFormatTime(offlineTime, "yyyy-MM-dd HH:mm:ss") else "无"
    }

    private fun formatOrnamentStatus(item: OrnamentMallItem): String {
        val statuses = linkedSetOf<String>()
        item.itemStatus.takeIf { it.isNotBlank() }?.let { statuses.add(it) }
        val list = item.itemStatusList
        if (list != null) {
            for (i in 0 until list.length()) {
                list.optString(i).takeIf { it.isNotBlank() }?.let { statuses.add(it) }
            }
        }
        return statuses.map { status ->
            runCatching { PropStatus.valueOf(status).nickName()?.toString() }
                .getOrNull()
                ?: status
        }.joinToString("、")
    }

    private fun formatOrnamentRpcResult(jo: JSONObject): String {
        val parts = mutableListOf<String>()
        if (jo.has("success")) {
            parts.add("success=${jo.optBoolean("success")}")
        }
        listOf("resultCode", "code", "memo", "resultDesc", "desc").forEach { key ->
            jo.optString(key).takeIf { it.isNotBlank() }?.let { parts.add("$key=$it") }
        }
        return parts.joinToString(" | ").ifBlank { jo.toString() }
    }

    private fun refreshIpChouChouLeExchangeOptionsForSettings(): List<MapperEntity> {
        val legacyRows = AntFarmIPChouChouLeBenefit.getList()
        val freshRows = ExchangeOptionsCache.loadTodaySnapshot(
            UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_FARM_IP_CHOUCHOULE
        )?.rows
        if (freshRows != null) {
            Log.farm("IP抽抽乐商店💸设置页使用新鲜缓存#${freshRows.size}")
            return freshRows
        }
        if (!HookReadyChecker.isCurrentProcessReadyForRpc(UserMap.currentUid)) {
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_FARM_IP_CHOUCHOULE
            )
            if (!HookReadyChecker.isTargetAppReadyForRpc(UserMap.currentUid)) {
                if (cachedRows.isNotEmpty()) {
                    Log.farm("IP抽抽乐商店💸目标应用未就绪，设置页先展示上次缓存列表；请打开目标应用后再刷新#${cachedRows.size}")
                    return cachedRows
                }
                Log.farm("IP抽抽乐商店💸目标应用未就绪，设置页使用本地旧快照列表#${legacyRows.size}")
                return legacyRows
            }
            val refreshResult = ExchangeOptionsRefreshBridge.requestRefreshOptions(
                ExchangeOptionsRefreshBridge.TARGET_FARM_IP_CHOUCHOULE,
                UserMap.currentUid
            )
            if (refreshResult.success) {
                Log.farm("IP抽抽乐商店💸设置页使用目标应用刷新列表#${refreshResult.options.size}")
                return refreshResult.options
            }
            if (cachedRows.isNotEmpty()) {
                Log.farm("IP抽抽乐商店💸远程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${refreshResult.message}")
                return cachedRows
            }
            if (legacyRows.isNotEmpty()) {
                Log.farm("IP抽抽乐商店💸远程刷新失败，设置页回退本地旧快照列表#${legacyRows.size}#${refreshResult.message}")
                return legacyRows
            }
            Log.farm("IP抽抽乐商店💸远程刷新失败，且无可用缓存快照#${refreshResult.message}")
            return emptyList()
        }
        val rowsResult = runCatching {
            ChouChouLe().refreshIpChouChouLeExchangeOptionsFromRpc()
        }.onFailure {
            Log.printStackTrace(TAG, "refreshIpChouChouLeExchangeOptionsForSettings.currentRpc err:", it)
        }
        val rows = rowsResult.getOrElse { throwable ->
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_FARM_IP_CHOUCHOULE
            )
            if (cachedRows.isNotEmpty()) {
                Log.farm("IP抽抽乐商店💸当前进程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${throwable.message}")
                cachedRows
            } else if (legacyRows.isNotEmpty()) {
                Log.farm("IP抽抽乐商店💸当前进程刷新失败，设置页回退本地旧快照列表#${legacyRows.size}#${throwable.message}")
                legacyRows
            } else {
                Log.farm("IP抽抽乐商店💸当前进程刷新失败，且无可用缓存快照#${throwable.message}")
                emptyList()
            }
        }
        Log.farm("IP抽抽乐商店💸设置页刷新结构化列表#${rows.size}")
        return rows
    }

    internal fun refreshIpChouChouLeExchangeOptionsForRemote(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        ChouChouLe().refreshIpChouChouLeExchangeOptionsFromRpc(forceRefresh)


    private fun buildParadiseCoinExchangeItem(
        spuId: String,
        spuName: String,
        minPrice: Int,
        moneyPrice: Int,
        outSpuId: String,
        controlTag: String,
        itemStatusList: JSONArray?
    ): ExchangeItem {
        val statusText = formatFarmPropStatusList(itemStatusList)
        val blocked = hasBlockingFarmPropStatus(itemStatusList)
        val mixedPayment = moneyPrice > 0 || outSpuId.isNotBlank()
        val safety = when {
            mixedPayment -> ExchangeSafety.LOG_ONLY
            blocked -> ExchangeSafety.UNAVAILABLE
            else -> ExchangeSafety.AUTO
        }
        val safetyReason = when {
            mixedPayment -> "乐园币+现金混合支付"
            blocked -> statusText
            else -> ""
        }
        val effectTags = ExchangeEffectCatalog.tagsFor(ExchangeEffectCatalog.SOURCE_FARM_PARADISE, spuName)
        return ExchangeItem(
            id = spuId,
            name = spuName.ifBlank { spuId },
            cost = ExchangeCost(
                pointText = "${minPrice}乐园币",
                cashText = if (moneyPrice > 0) "${String.format(Locale.US, "%.2f", moneyPrice / 100.0)}元" else ""
            ),
            limit = ExchangeLimit(statusText = listOf(controlTag, statusText).filter { it.isNotBlank() }.joinToString("、")),
            safety = safety,
            safetyReason = safetyReason,
            effectTags = effectTags,
            displayMeta = ExchangeEffectCatalog.displayMeta(
                ExchangeEffectCatalog.SOURCE_FARM_PARADISE,
                spuName,
                safety,
                safetyReason,
                effectTags
            )
        )
    }

    private fun refreshParadiseCoinExchangeOptionsForSettings(): List<MapperEntity> {
        val freshRows = ExchangeOptionsCache.loadTodaySnapshot(
            UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_FARM_PARADISE
        )?.rows
        if (freshRows != null) {
            Log.farm("小鸡乐园币💸设置页使用新鲜缓存#${freshRows.size}")
            return freshRows
        }
        if (!HookReadyChecker.isCurrentProcessReadyForRpc(UserMap.currentUid)) {
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_FARM_PARADISE
            )
            if (!HookReadyChecker.isTargetAppReadyForRpc(UserMap.currentUid)) {
                Log.farm("小鸡乐园币💸目标应用未就绪，设置页先展示上次缓存列表；请打开目标应用后再刷新#${cachedRows.size}")
                return cachedRows
            }
            val refreshResult = ExchangeOptionsRefreshBridge.requestRefreshOptions(
                ExchangeOptionsRefreshBridge.TARGET_FARM_PARADISE,
                UserMap.currentUid
            )
            if (refreshResult.success) {
                Log.farm("小鸡乐园币💸设置页使用目标应用刷新列表#${refreshResult.options.size}")
                return refreshResult.options
            }
            if (cachedRows.isNotEmpty()) {
                Log.farm("小鸡乐园币💸远程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${refreshResult.message}")
                return cachedRows
            }
            Log.farm("小鸡乐园币💸远程刷新失败，且无可用缓存快照#${refreshResult.message}")
            return emptyList()
        }
        val rowsResult = runCatching {
            refreshParadiseCoinExchangeOptionsFromRpc()
        }.onFailure {
            Log.printStackTrace(TAG, "refreshParadiseCoinExchangeOptionsForSettings.currentRpc err:", it)
        }
        val rows = rowsResult.getOrElse { throwable ->
            val cachedRows = ExchangeOptionsCache.loadForSettingsCache(
                UserMap.currentUid,
                ExchangeOptionsRefreshBridge.TARGET_FARM_PARADISE
            )
            if (cachedRows.isNotEmpty()) {
                Log.farm("小鸡乐园币💸当前进程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${throwable.message}")
                cachedRows
            } else {
                Log.farm("小鸡乐园币💸当前进程刷新失败，且无可用缓存快照#${throwable.message}")
                emptyList()
            }
        }
        Log.farm("小鸡乐园币💸设置页刷新结构化列表#${rows.size}")
        return rows
    }

    private fun refreshParadiseCoinExchangeOptionsFromRpc(): List<ExchangeOptionRow> =
        queryParadiseCoinExchangeSnapshot().rows

    private fun queryParadiseCoinExchangeSnapshot(
        forceRefresh: Boolean = false,
        onFailure: ((TaskFlowActionResult) -> Unit)? = null
    ): ExchangeOptionsSnapshot = ExchangeOptionsCache.getOrFetch(
        UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_FARM_PARADISE, forceRefresh
    ) { session ->
        try {
            val mallItemSimpleList = JSONArray()
            val seenIds = mutableSetOf<String>()
            var startIndex = 0
            var jo = JSONObject()
            while (true) {
                jo = session.read("mallHome", JSONObject().put("startIndex", startIndex), "乐园商城列表偏移 $startIndex") {
                    JSONObject(AntFarmRpcCall.getMallHome(startIndex))
                }
                if (!ResChecker.checkRes(TAG, jo)) {
                    onFailure?.invoke(farmResourceFailure("getMallHome", jo))
                    throw IllegalStateException("小鸡乐园币刷新权益列表失败: startIndex=$startIndex raw=$jo")
                }
                val page = jo.getJSONArray("mallItemSimpleList")
                val previousCount = seenIds.size
                for (index in 0 until page.length()) {
                    val item = page.getJSONObject(index)
                    val spuId = item.getString("spuId")
                    check(spuId.isNotBlank()) { "小鸡乐园币兑换商品缺少 spuId: $item" }
                    if (seenIds.add(spuId)) mallItemSimpleList.put(item)
                }
                val hasMore = jo.getBoolean("hasMore")
                check(page.length() == 0 || seenIds.size > previousCount) { "小鸡乐园币兑换列表重复页: startIndex=$startIndex" }
                if (!hasMore) {
                    session.commit(JSONObject().put("done", true), page.length(), "生成完整选项并保存")
                    break
                }
                val nextStartIndex = jo.getInt("nextStartIndex")
                check(page.length() > 0 && nextStartIndex > startIndex) {
                    "小鸡乐园币兑换列表分页未前进: startIndex=$startIndex nextStartIndex=$nextStartIndex"
                }
                session.commit(JSONObject().put("startIndex", nextStartIndex), page.length(), "乐园商城列表偏移 $nextStartIndex")
                startIndex = nextStartIndex
                session.pageTurnDelay()
            }
            jo.put("mallItemSimpleList", mallItemSimpleList)
            val rows = mutableListOf<ExchangeOptionRow>()
            for (i in 0..<mallItemSimpleList.length()) {
                val mallItemInfo = mallItemSimpleList.optJSONObject(i) ?: continue
                val spuName = mallItemInfo.optString("spuName")
                val minPrice = mallItemInfo.optInt("minPrice")
                val controlTag = mallItemInfo.optString("controlTag")
                val spuId = mallItemInfo.optString("spuId")
                if (spuId.isBlank()) {
                    continue
                }
                val itemStatusList = mallItemInfo.optJSONArray("itemStatusList")
                val exchangeItem = buildParadiseCoinExchangeItem(spuId, spuName.ifBlank { spuId }, minPrice, mallItemInfo.optInt("moneyPrice"), mallItemInfo.optString("outSpuId"), controlTag, itemStatusList)
                rows.add(exchangeItem.toOptionRow())
            }
            ExchangeOptionsSnapshot(rows, jo)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "refreshParadiseCoinExchangeOptionsFromRpc err:", t)
            throw t
        }
    }.also { snapshot ->
        val benefitMap = IdMapManager.getInstance(ParadiseCoinBenefitIdMap::class.java)
        snapshot.rows.forEach { benefitMap.add(it.id, it.name) }
        benefitMap.save(UserMap.currentUid)
    }

    internal fun refreshParadiseCoinExchangeOptionsForRemote(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        queryParadiseCoinExchangeSnapshot(forceRefresh).rows

    internal fun replenishExchangeByNeed(
        need: ExchangeEffectNeed,
        reason: String,
        maxCount: Int,
        onFailure: ((TaskFlowActionResult) -> Unit)? = null,
    ): ExchangeReplenishResult {
        if (paradiseCoinExchangeBenefit?.value != true) {
            return ExchangeReplenishResult.NOT_SELECTED
        }
        val selectedIds = ExchangeReplenisher.remainingSelectedIds(
            paradiseCoinExchangeBenefitList?.value, Status.Companion::canParadiseCoinExchangeBenefitToday
        )
        if (selectedIds.isEmpty()) return ExchangeReplenishResult.NOT_AVAILABLE
        var queryFailure: TaskFlowActionResult? = null
        return runCatching {
            val jo = queryParadiseCoinExchangeSnapshot(onFailure = {
                queryFailure = it
                onFailure?.invoke(it)
            }).payload
            if (!ResChecker.checkRes(TAG, jo)) {
                onFailure?.invoke(farmResourceFailure("getMallHome", jo))
                return@runCatching ExchangeReplenishResult.RETRY_LATER
            }
            val mallItemSimpleList = jo.optJSONArray("mallItemSimpleList") ?: return@runCatching ExchangeReplenishResult.NOT_AVAILABLE
            val mallItems = mutableListOf<Pair<JSONObject, ExchangeItem>>()
            for (i in 0 until mallItemSimpleList.length()) {
                val mallItemInfo = mallItemSimpleList.optJSONObject(i) ?: continue
                val exchangeItem = buildParadiseCoinExchangeItem(
                    spuId = mallItemInfo.optString("spuId"),
                    spuName = mallItemInfo.optString("spuName"),
                    minPrice = mallItemInfo.optInt("minPrice"),
                    moneyPrice = mallItemInfo.optInt("moneyPrice"),
                    outSpuId = mallItemInfo.optString("outSpuId"),
                    controlTag = mallItemInfo.optString("controlTag"),
                    itemStatusList = mallItemInfo.optJSONArray("itemStatusList")
                )
                mallItems.add(mallItemInfo to exchangeItem)
            }
            var matchedSelected = false
            var failureResult = ExchangeReplenishResult.NOT_AVAILABLE
            var exchangedCount = 0
            for ((mallItemInfo, exchangeItem) in mallItems.sortedBy { ExchangeEffectCatalog.priorityFor(it.second, need) }) {
                if (exchangedCount >= maxCount.coerceAtLeast(1)) {
                    break
                }
                val spuId = mallItemInfo.optString("spuId")
                if (!selectedIds.contains(spuId)) {
                    continue
                }
                if ((paradiseCoinExchangeStockLimits?.get(spuId) ?: -1) == 0) continue
                val spuName = mallItemInfo.optString("spuName")
                if (exchangeItem.effectTags.none { it.need == need }) {
                    continue
                }
                matchedSelected = true
                if (exchangeItem.safety == ExchangeSafety.LOG_ONLY) continue
                if (!Status.canParadiseCoinExchangeBenefitToday(spuId)) continue
                val result = exchangeBenefit(spuId, onFailure)
                if (result == ExchangeReplenishResult.EXCHANGED) {
                    exchangedCount += 1
                    Log.farm("乐园币缺货补兑💸[$spuName]#${reason.ifBlank { need.name }}")
                } else if (result == ExchangeReplenishResult.RETRY_LATER ||
                    failureResult == ExchangeReplenishResult.NOT_AVAILABLE
                ) {
                    failureResult = result
                }
                if (onFailure != null && result !in setOf(ExchangeReplenishResult.EXCHANGED, ExchangeReplenishResult.NOT_AVAILABLE)) return@runCatching result
            }
            when {
                exchangedCount > 0 -> ExchangeReplenishResult.EXCHANGED
                matchedSelected -> failureResult
                else -> ExchangeReplenishResult.NOT_SELECTED
            }
        }.onFailure {
            if (it is CancellationException) throw it
            if (queryFailure == null) onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "replenishParadiseExchangeByNeed", message = it.message.orEmpty(), raw = it.toString()))
            Log.printStackTrace(TAG, "replenishParadiseExchangeByNeed err:", it)
        }.getOrDefault(ExchangeReplenishResult.RETRY_LATER)
    }

    internal suspend fun paradiseCoinExchangeBenefit() {
        val selectedIds = ExchangeReplenisher.remainingSelectedIds(
            paradiseCoinExchangeBenefitList?.value, Status.Companion::canParadiseCoinExchangeBenefitToday
        )
        if (selectedIds.isEmpty()) return
        try {
            val jo = queryParadiseCoinExchangeSnapshot().payload

            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(TAG, "小鸡乐园币💸[未获取到可兑换权益]")
                return
            }
            val mallItemSimpleList = jo.getJSONArray("mallItemSimpleList")
            for (i in 0..<mallItemSimpleList.length()) {
                val mallItemInfo = mallItemSimpleList.getJSONObject(i)
                if (mallItemInfo.optString("spuId") !in selectedIds) continue
                val oderInfo: String?
                val spuName = mallItemInfo.getString("spuName")
                val minPrice = mallItemInfo.getInt("minPrice")
                val controlTag = mallItemInfo.getString("controlTag")
                val spuId = mallItemInfo.getString("spuId")
                val itemStatusList = mallItemInfo.optJSONArray("itemStatusList")
                val exchangeItem = buildParadiseCoinExchangeItem(spuId, spuName, minPrice, mallItemInfo.optInt("moneyPrice"), mallItemInfo.optString("outSpuId"), controlTag, itemStatusList)
                oderInfo = exchangeItem.displayName()
                IdMapManager.getInstance(ParadiseCoinBenefitIdMap::class.java)
                    .add(spuId, oderInfo)
                if (exchangeItem.safety == ExchangeSafety.LOG_ONLY) {
                    Log.farm("乐园币兑换💸跳过[${exchangeItem.displayName()}]#${exchangeItem.safetyReason.ifBlank { exchangeItem.safety.name }}")
                    continue
                }
                val stockLimit = paradiseCoinExchangeStockLimits?.get(spuId) ?: -1
                if (stockLimit == 0) continue
                val needs = exchangeItem.effectTags.map { it.need }.filter { need ->
                    need == ExchangeEffectNeed.FARM_FEED ||
                        ToolType.entries.any { farmToolReplenishNeed(it) == need }
                }
                var exchangedCount = 0
                while (!ApplicationHookConstants.isOffline() && Status.canParadiseCoinExchangeBenefitToday(spuId)) {
                    if (stockLimit > 0 && needs.isNotEmpty()) {
                        val tools = if (needs.any { it != ExchangeEffectNeed.FARM_FEED }) {
                            listFarmTool() ?: return
                        } else emptyList()
                        if (ExchangeEffectNeed.FARM_FEED in needs) {
                            val status = syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL") ?: return
                            if (!ResChecker.checkRes(TAG, status)) return
                            parseSyncAnimalStatusResponse(status)
                            foodStock = status.getJSONObject("subFarmVO").getInt("foodStock")
                        }
                        val supplied = needs.all { need ->
                            if (need == ExchangeEffectNeed.FARM_FEED) foodStock >= stockLimit
                            else tools.sumOf { tool ->
                                val toolType = tool.toolType
                                if (tool.toolCount > 0 && toolType != null && farmToolReplenishNeed(toolType) == need) {
                                    tool.toolCount.toLong()
                                } else 0L
                            } >= stockLimit
                        }
                        if (supplied) {
                            Log.farm("乐园币兑换💸[$spuName]库存已达到配置额度，停止兑换")
                            break
                        }
                    }
                    if (exchangeBenefit(spuId) != ExchangeReplenishResult.EXCHANGED) break
                    exchangedCount += 1
                    Log.farm("乐园币兑换💸#花费[" + minPrice + "乐园币]" + "#第" + exchangedCount + "次兑换" + "[" + spuName + "]")
                }
            }
            IdMapManager.getInstance(ParadiseCoinBenefitIdMap::class.java)
                .save(UserMap.currentUid)
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("paradiseCoinExchangeBenefit 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "paradiseCoinExchangeBenefit err:",t)
        }
    }

    private fun exchangeBenefit(spuId: String?, onFailure: ((TaskFlowActionResult) -> Unit)? = null): ExchangeReplenishResult {
        return try {
            val detail = JSONObject(AntFarmRpcCall.getMallItemDetail(spuId))
            if (!ResChecker.checkRes(TAG, detail)) {
                onFailure?.invoke(farmResourceFailure("getMallItemDetail", detail))
                Log.error(TAG, formatFarmHighRiskFailure("getMallItemDetail", detail))
                return when (classifyFarmRpcFailure(detail)) {
                    TaskRpcFailureType.BUSINESS_LIMIT -> ExchangeReplenishResult.BUSINESS_LIMIT
                    TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> ExchangeReplenishResult.UNSUPPORTED
                    TaskRpcFailureType.TERMINAL_DONE -> ExchangeReplenishResult.NOT_AVAILABLE
                    else -> ExchangeReplenishResult.RETRY_LATER
                }
            }
            val items = detail.getJSONObject("mallItemDetail").getJSONArray("mallSubItemDetailList")
            var result = ExchangeReplenishResult.NOT_AVAILABLE
            for (i in 0 until items.length()) {
                if (ApplicationHookConstants.isOffline()) return ExchangeReplenishResult.RETRY_LATER
                val item = items.getJSONObject(i)
                if (isExchange(item.getJSONArray("itemStatusList"), spuId, item.getString("skuName"))) {
                    continue
                }
                val response = JSONObject(AntFarmRpcCall.exchangeBenefit(spuId, item.getString("skuId")))
                if (ExchangeSafetyRules.isSuccessResponse(response) || ResChecker.checkRes(TAG, response)) {
                    return ExchangeReplenishResult.EXCHANGED
                }
                val failureType = classifyFarmRpcFailure(response)
                Log.error(TAG, formatFarmHighRiskFailure("exchangeBenefit", response, failureType))
                val failure = when (failureType) {
                    TaskRpcFailureType.BUSINESS_LIMIT -> ExchangeReplenishResult.BUSINESS_LIMIT
                    TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE -> ExchangeReplenishResult.UNSUPPORTED
                    TaskRpcFailureType.TERMINAL_DONE -> ExchangeReplenishResult.NOT_AVAILABLE
                    else -> ExchangeReplenishResult.RETRY_LATER
                }
                if (onFailure != null) {
                    onFailure(farmResourceFailure("exchangeBenefit", response))
                    return failure
                }
                if (result != ExchangeReplenishResult.RETRY_LATER) result = failure
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "exchangeBenefit", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "exchangeBenefit err:", t)
            ExchangeReplenishResult.RETRY_LATER
        }
    }

    private fun formatFarmPropStatusList(itemStatusList: JSONArray?): String {
        if (itemStatusList == null || itemStatusList.length() == 0) {
            return ""
        }
        val statuses = mutableListOf<String>()
        for (j in 0..<itemStatusList.length()) {
            val itemStatus = itemStatusList.optString(j)
            if (itemStatus.isBlank()) {
                continue
            }
            val statusName = runCatching { PropStatus.valueOf(itemStatus).nickName()?.toString() }
                .getOrNull()
                ?: itemStatus
            statuses.add(statusName)
        }
        return statuses.joinToString("、")
    }

    private fun hasBlockingFarmPropStatus(itemStatusList: JSONArray?): Boolean {
        if (itemStatusList == null || itemStatusList.length() == 0) {
            return false
        }
        for (j in 0..<itemStatusList.length()) {
            when (itemStatusList.optString(j)) {
                PropStatus.REACH_LIMIT.name,
                PropStatus.REACH_USER_HOLD_LIMIT.name,
                PropStatus.NO_ENOUGH_POINT.name -> return true
            }
        }
        return false
    }

    private fun isExchange(itemStatusList: JSONArray, spuId: String?, spuName: String?): Boolean {
        try {
            for (j in 0..<itemStatusList.length()) {
                val itemStatus = itemStatusList.getString(j)
                if (PropStatus.REACH_LIMIT.name == itemStatus
                    || PropStatus.REACH_USER_HOLD_LIMIT.name == itemStatus
                    || PropStatus.NO_ENOUGH_POINT.name == itemStatus
                ) {
                    Log.farm("乐园兑换💸[$spuName]停止:" + PropStatus.valueOf(itemStatus)
                            .nickName()
                    )
                    if (PropStatus.REACH_LIMIT.name == itemStatus) {
                        Status.setFlagToday(StatusFlags.FLAG_FARM_PARADISE_COIN_EXCHANGE_LIMIT_PREFIX + spuId)
                    }
                    return true
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "isItemExchange err:",t)
        }
        return false
    }

    private fun farmConfiguredTime(field: TimePointModelField?): Long? {
        val time = field?.getTodayPointAt() ?: return null
        val local = Calendar.getInstance().apply { timeInMillis = time }
        return farmTimeToday(local.get(Calendar.HOUR_OF_DAY), local.get(Calendar.MINUTE)) +
            local.get(Calendar.SECOND) * 1000L
    }

    private fun configuredFarmSleepTime(): Long? = farmConfiguredTime(sleepTime) ?: if (
        sleepTime?.isDisabled() == true && family?.value == true && familyOptions?.value?.contains("sleepTogether") == true
    ) farmTimeToday(20, 0) else null

    internal suspend fun animalSleepAndWake() {
        if (ApplicationHookConstants.isOffline()) return
        val now = System.currentTimeMillis()
        val sleepAt = configuredFarmSleepTime()
        val wakeAt = farmConfiguredTime(wakeUpTime)
        if (sleepAt != null) {
            if (now < sleepAt) {
                scheduleFarmChildTask("AS|$ownerFarmId", "AS", sleepAt)
            } else if (!isOwnerAnimalSleeping()) {
                runSleepChildTask()
            }
        }
        if (wakeAt != null) {
            val beforeSleep = sleepAt == null || now < sleepAt
            if (now >= wakeAt && beforeSleep && isOwnerAnimalSleeping()) runWakeUpChildTask()
            val nextWake = if (now >= wakeAt) wakeAt + 24 * 60 * 60 * 1000L else wakeAt
            scheduleFarmChildTask("AW|$ownerFarmId", "AW", nextWake)
        }
    }

    /**
     * 初始化庄园
     *
     * @return 庄园信息
     */
    internal fun enterFarm(): JSONObject? {
        try {
            val userId = UserMap.currentUid
            val jo = JSONObject(AntFarmRpcCall.enterFarm(userId, userId))
            if (ResChecker.checkRes(TAG, jo)) {
                rewardProductNum =
                    jo.getJSONObject("dynamicGlobalConfig").getString("rewardProductNum")
                val joFarmVO = jo.getJSONObject("farmVO")
                val subFarmVO = joFarmVO.getJSONObject("subFarmVO")
                foodStock = joFarmVO.getInt("foodStock")
                foodStockLimit = joFarmVO.getInt("foodStockLimit")
                harvestBenevolenceScore = joFarmVO.getDouble("harvestBenevolenceScore")

                parseSyncAnimalStatusResponse(joFarmVO)
                rememberSpecialFoodCuisineSnapshot(jo.optJSONArray("cuisineList"))

                joFarmVO.getJSONObject("masterUserInfoVO").getString("userId")
                // 领取活动食物
                val activityData = jo.optJSONObject("activityData")
                if (activityData != null) {
                    val it = activityData.keys()
                    while (it.hasNext()) {
                        val key = it.next()
                        if (key.contains("Gifts")) {
                            val gifts = activityData.optJSONArray(key) ?: continue
                            for (i in 0..<gifts.length()) {
                                val gift = gifts.optJSONObject(i)
                                clickForGiftV2(gift)
                            }
                        }
                    }
                }

                if (acceptGift?.value == true &&
                    foodStockLimit - foodStock >= 10 &&
                    shouldAcceptGift(subFarmVO)
                ) {
                    acceptGift()
                }
                return jo
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
        return null
    }

    /**
     * 自动喂鸡
     */
    internal suspend fun handleAutoFeedAnimal(isChildTask: Boolean = false, sleepPreparation: Boolean = false) {
        if (!ownerFarmId.isNullOrBlank()) {
            syncAnimalStatus(ownerFarmId)
        }

        if (!ensureOwnerAnimalAtHome("喂食")) {
            return
        }

        if (AnimalFeedStatus.SLEEPY.name == ownerAnimal.animalFeedStatus) {
            Log.farm("投喂小鸡🥣[小鸡正在睡觉中，暂停投喂]")
            return
        }

        // 1. 如果不够一次喂食180g时尝试领取奖励，首次运行时unreceiveTaskAward=0
        if (feedAnimal?.value == true && foodStock < 180) {
            Log.farm("饲料小于180g，尝试领取饲料奖励")
            receiveFarmAwards() // 该步骤会自动计算饲料数量，不需要重复刷新状态
        }

        // 2. 判断是否需要喂食
        if (AnimalFeedStatus.HUNGRY.name == ownerAnimal.animalFeedStatus) {
            if (feedAnimal?.value == true) {
                if (foodStock < 180) {
                    val replenishResult = ExchangeReplenisher.replenish(
                        need = ExchangeEffectNeed.FARM_FEED,
                        reason = "庄园饲料不足",
                        maxCount = 1
                    ) {
                        syncAnimalStatus(ownerFarmId)
                    }
                    if (replenishResult == ExchangeReplenishResult.EXCHANGED) {
                        Log.farm("饲料不足已触发乐园币/会员权益补兑，重新按最新库存判断投喂")
                    }
                }
                Log.farm("小鸡在挨饿, 尝试为你自动喂食")
                if (feedAnimal(ownerFarmId)) {
                    // 刷新状态
                    syncAnimalStatus(ownerFarmId)
                }
            }
        }

        if (sleepPreparation) {
            val status = checkNotNull(syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL")) {
                "睡前用卡未取得最新庄园状态"
            }
            check(ResChecker.checkRes(TAG, status)) { "睡前用卡状态查询失败" }
            parseSyncAnimalStatusResponse(status)
            foodStock = status.getJSONObject("subFarmVO").getInt("foodStock")
        }

        // 3. 使用加饭卡（仅当正在吃饭且开启配置）
        if (useBigEaterTool?.value == true && AnimalFeedStatus.EATING.name == ownerAnimal.animalFeedStatus) {
            // 若服务端已标记今日使用过（或当前有效），本地直接跳过
            if (serverUseBigEaterTool) {
                Log.farm("服务端标记已使用加饭卡，跳过使用")
                // 这里可选：尝试与本地计数对齐（仅在计数为0时+1，避免重复累加）
                val usedCount = getBigEaterUsedCount()
                if (usedCount == 0) {
                    putBigEaterUsedCount(1)
                }
            } else {
                // 使用每日标识记录当日已用次数，每日上限为 2 次（按账号维度，跨日自动重置）
                val usedCount = getBigEaterUsedCount()

                if (usedCount >= 2) {
                    Log.farm("今日加饭卡已使用${usedCount}/2，跳过使用")
                } else if (sleepPreparation && foodStock < 180) {
                    Log.farm("睡前加饭：当前${foodStock}g，不足额外一份饲料，保留加饭卡")
                } else {
                    when (useFarmToolDetailed(ownerFarmId, ToolType.BIG_EATER_TOOL)) {
                        FarmToolUseResult.SUCCESS -> {
                            Log.farm("使用道具🎭[加饭卡]！")
                            putBigEaterUsedCount(usedCount + 1)
                            // 刷新状态
                            syncAnimalStatus(ownerFarmId)
                        }

                        FarmToolUseResult.SKIPPED -> Unit
                        FarmToolUseResult.FAILED -> {
                            Log.farm("⚠️使用道具🎭[加饭卡]失败，可能卡片不足或状态异常~")
                        }
                    }
                }
            }
        }

        // 4. 判断是否需要使用加速道具（仅在正在吃饭时尝试）
        if (useAccelerateTool?.value == true && AnimalFeedStatus.EATING.name == ownerAnimal.animalFeedStatus) {
            // 记录调试日志：加速卡判定前的关键状态
            Log.farm("加速卡判断⏩[动物状态=" + toFeedStatusName(ownerAnimal.animalFeedStatus) +
                        ", " + getAccelerateToolUsageSummary() +
                        ", 今日封顶=" + (detectAccelerateToolLimit(syncFlag = false) != null) + "]"
            )
            val accelerated = useAccelerateTool(sleepPreparation = sleepPreparation)
            if (accelerated) {
                Log.farm("使用道具🎭[加速卡]⏩成功")
                // 刷新状态
                syncAnimalStatus(ownerFarmId)
            }
        }

        // 5. 计算并安排下一次自动喂食任务（仅当小鸡不在睡觉时）
        if (AnimalFeedStatus.SLEEPY.name != ownerAnimal.animalFeedStatus) {
            try {
                /* 创建蹲点任务时间点前先同步countdown，因为可能因为好友小鸡在两次执行间隔间偷吃而引起蹲点时间变动。
                    比如投喂后程序第一次计算了剩余时间是4小时40分钟，那中间有小鸡偷吃，时间就少于4：40分钟了。再用原来
                    的时间显然有误,除非其他逻辑同步了小鸡状态才会修正，这里直接同步+修正
                 */
                syncAnimalStatus(ownerFarmId)
                // 直接使用服务器计算的权威倒计时（单位：秒）
                val remainingSec = countdown?.toDouble()?.coerceAtLeast(0.0)
                // 如果倒计时为0，跳过任务创建
                remainingSec?.let {
                    if (it > 0) {
                        // 计算下次执行时间（毫秒）
                        val nextFeedTime = System.currentTimeMillis() + (remainingSec * 1000).toLong()
                        // 调试日志：显示服务器倒计时详情
                        Log.farm("服务器倒计时🕐[小鸡状态=" + toFeedStatusName(ownerAnimal.animalFeedStatus) +
                                    ", 剩余=${remainingSec.toInt()}秒" +
                                    ", 执行时间=" + TimeUtil.getCommonDate(nextFeedTime) + "]"
                        )
                        val taskId = "FA|$ownerFarmId"
                        scheduleFarmChildTask(taskId, "FA", nextFeedTime)
                        Log.farm(UserMap.getCurrentMaskName() + "小鸡的蹲点投喂时间[" + TimeUtil.getCommonDate(nextFeedTime)+"]")
                    } else if (feedAnimal?.value == true && AnimalFeedStatus.HUNGRY.name == ownerAnimal.animalFeedStatus) {
                        Log.farm("蹲点投喂🥣[倒计时为0，开始投喂]")
                        if (feedAnimal(ownerFarmId)) {
                            // 刷新状态
                            syncAnimalStatus(ownerFarmId)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.printStackTrace(TAG, "创建蹲点任务失败: ${e.message}",e)
            }
        } else {
            // 小鸡在睡觉，跳过创建蹲点投喂任务
            // 注意：已存在的任务会在小鸡醒来时被新任务自动替换
            Log.farm("蹲点投喂🥣[小鸡正在睡觉，暂不安排投喂任务]")
        }

        // 6. 其他功能（换装、领取饲料）
        // 小鸡换装
        if (listOrnaments?.value == true) {
            listOrnaments()
        }
    }
    internal fun requiredFarmFoodReserve(
        hireCount: Int = if (shouldHireAnimalNow()) (3 - (animals?.size ?: 3)).coerceAtLeast(0) else 0,
    ): Long {
        val extra = (aiKitchenFoodReserve?.value ?: 0).coerceAtLeast(0).toLong()
        return extra + hireCount.coerceAtLeast(0) * 50L
    }

    private suspend fun animalSleepNow() {
        val owner = AccountSessionCoordinator.currentUserId().orEmpty()
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
        try {
            var s = AntFarmRpcCall.queryLoveCabin(UserMap.currentUid)
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val sleepNotifyInfo = jo.getJSONObject("sleepNotifyInfo")
                if (sleepNotifyInfo.optBoolean("canSleep", false)) {
                    val groupId = jo.optString("groupId")
                    try {
                        runFarmResourceWork(includeGames = false, feedAfterAwards = false, allowSnackExchangeAtEnd = false)
                        currentCoroutineContext().ensureActive()
                        if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                        val status = checkNotNull(syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL")) {
                            "睡前未取得庄园状态"
                        }
                        check(ResChecker.checkRes(TAG, status)) { "睡前庄园状态查询失败" }
                        parseSyncAnimalStatusResponse(status)
                        val initialAnimals = status.getJSONObject("subFarmVO").getJSONArray("animals")
                        // 只预算本次获准轮换的原有雇员，不重复处理新补位的小鸡。
                        val hireAnimalSet = hireAnimalList?.resolvedIds() ?: emptySet()
                        val nextWakeAt = farmConfiguredTime(wakeUpTime)?.let {
                            Calendar.getInstance().apply {
                                timeInMillis = it
                                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                            }.timeInMillis
                        }
                        var workAnimals = if (sendBackAnimal?.value == true && shouldHireAnimalNow()) {
                            (0 until initialAnimals.length()).map { initialAnimals.getJSONObject(it) }.filter { animal ->
                                val animalId = animal.optString("animalId")
                                val masterFarmId = animal.optString("masterFarmId")
                                if (animal.optString("subAnimalType") != SubAnimalType.WORK.name ||
                                    animalId.isBlank() || masterFarmId.isBlank() || masterFarmId == ownerFarmId ||
                                    animal.optString("currentFarmId") != ownerFarmId) return@filter false
                                val userId = AntFarmRpcCall.farmId2UserId(masterFarmId)
                                if (userId.isNullOrBlank() || userId == owner ||
                                    FriendGuard.shouldSkipFriend(userId, TAG, "睡前重雇")) return@filter false
                                val selectedForSendBack = sendBackAnimalList?.contains(userId) == true
                                val allowedToSendBack = if (sendBackAnimalType?.value == SendBackAnimalType.BACK) {
                                    selectedForSendBack
                                } else !selectedForSendBack
                                val selectedForHire = hireAnimalSet.contains(userId)
                                val allowedToHire = if (hireAnimalType?.value == HireAnimalType.DONT_HIRE) {
                                    !selectedForHire
                                } else selectedForHire
                                val hiredUntil = animal.optLong("beHiredEndTime")
                                allowedToSendBack && allowedToHire && hiredUntil > 0 &&
                                    (nextWakeAt == null || hiredUntil < nextWakeAt)
                            }.sortedBy { it.optLong("beHiredEndTime") }
                        } else emptyList()
                        currentCoroutineContext().ensureActive()
                        if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                        if (isOwnerAnimalSleeping()) return
                        if (sendBackAnimal?.value == true) {
                            sendBackAnimal(sleepPreparation = true)
                        }
                        currentCoroutineContext().ensureActive()
                        if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                        var hireBudgetMet = false
                        if (shouldHireAnimalNow()) {
                            val hiringStatus = checkNotNull(syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL")) {
                                "睡前雇佣预算缺少最新庄园状态"
                            }
                            check(ResChecker.checkRes(TAG, hiringStatus)) { "睡前雇佣预算状态查询失败" }
                            parseSyncAnimalStatusResponse(hiringStatus)
                            // 预算不接受库存字段缺失时沿用旧值。
                            foodStock = hiringStatus.getJSONObject("subFarmVO").getInt("foodStock")
                            val hiringAnimals = hiringStatus.getJSONObject("subFarmVO").getJSONArray("animals")
                            val currentAnimals = (0 until hiringAnimals.length()).map { hiringAnimals.getJSONObject(it) }
                            val animalLimit = 3
                            val vacancyCount = (animalLimit - currentAnimals.size).coerceAtLeast(0)
                            val baseFood = (requiredFarmFoodReserve(vacancyCount) +
                                if (feedAnimal?.value == true) 180L else 0L).takeIf {
                                isOwnerAnimalAtHome() && !isOwnerAnimalSleeping() &&
                                    (feedAnimal?.value == true || ownerAnimal.animalFeedStatus == AnimalFeedStatus.EATING.name)
                            }
                            val affordableRotations = if (baseFood != null && foodStock >= baseFood &&
                                currentAnimals.size <= animalLimit) {
                                ((foodStock - baseFood) / 50L).coerceAtMost(workAnimals.size.toLong()).toInt()
                            } else 0
                            // 预算不足以全换时，仍可闭环处理最早到期且负担得起的部分。
                            workAnimals = workAnimals.filter { planned ->
                                currentAnimals.any {
                                    it.optString("animalId") == planned.optString("animalId") &&
                                        it.optString("subAnimalType") == SubAnimalType.WORK.name &&
                                        it.optLong("beHiredEndTime") > 0 &&
                                        (nextWakeAt == null || it.optLong("beHiredEndTime") < nextWakeAt)
                                }
                            }.take(affordableRotations)
                            val hireCount = vacancyCount + workAnimals.size
                            val requiredFood = baseFood?.plus(workAnimals.size * 50L)
                            hireBudgetMet = requiredFood != null && foodStock >= requiredFood
                            if (hireBudgetMet) {
                                runHireAnimalFeedTaskFlow()
                                currentCoroutineContext().ensureActive()
                                if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                                hireAnimal()
                            } else {
                                Log.farm("睡前雇佣：${hireCount}只雇佣、基础喂食及储备需${requiredFood?.let { "${it}g" } ?: "未确认"}，当前${foodStock}g，跳过雇佣和打工鸡遣返")
                            }
                        }
                        if (hireBudgetMet && sendBackAnimal?.value == true && shouldHireAnimalNow()) {
                            for ((index, animal) in workAnimals.withIndex()) {
                                currentCoroutineContext().ensureActive()
                                if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                                val animalId = animal.optString("animalId")
                                val masterFarmId = animal.optString("masterFarmId")
                                if (animalId.isBlank() || masterFarmId.isBlank() || masterFarmId == ownerFarmId ||
                                    animal.optString("currentFarmId") != ownerFarmId) continue
                                val userId = AntFarmRpcCall.farmId2UserId(masterFarmId)
                                if (userId.isNullOrBlank() || userId == owner ||
                                    FriendGuard.shouldSkipFriend(userId, TAG, "睡前重雇")) continue
                                var excludedFromSendBack = sendBackAnimalList?.contains(userId) == true
                                if (sendBackAnimalType?.value == SendBackAnimalType.BACK) {
                                    excludedFromSendBack = !excludedFromSendBack
                                }
                                var allowedToHire = hireAnimalSet.contains(userId)
                                if (hireAnimalType?.value == HireAnimalType.DONT_HIRE) {
                                    allowedToHire = !allowedToHire
                                }
                                if (excludedFromSendBack || !allowedToHire) continue

                                val before = syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL") ?: break
                                if (!ResChecker.checkRes(TAG, before)) break
                                parseSyncAnimalStatusResponse(before)
                                foodStock = before.getJSONObject("subFarmVO").getInt("foodStock")
                                val beforeAnimals = before.getJSONObject("subFarmVO").getJSONArray("animals")
                                val currentAnimals = (0 until beforeAnimals.length()).map { beforeAnimals.getJSONObject(it) }
                                val currentAnimal = currentAnimals.firstOrNull {
                                    it.optString("animalId") == animalId &&
                                        it.optString("subAnimalType") == SubAnimalType.WORK.name &&
                                        it.optString("masterFarmId") == masterFarmId &&
                                        it.optString("currentFarmId") == ownerFarmId
                                } ?: continue
                                val hiredUntil = currentAnimal.optLong("beHiredEndTime")
                                if (hiredUntil <= 0 || (nextWakeAt != null && hiredUntil >= nextWakeAt)) continue
                                if (sendBackAnimal?.value != true || !shouldHireAnimalNow()) break
                                val animalLimit = 3
                                if (currentAnimals.size > animalLimit) {
                                    Log.farm("睡前重雇：当前鸡群超出正常容量，保留现有打工鸡")
                                    break
                                }
                                val remainingWorkCount = workAnimals.drop(index).count { planned ->
                                    currentAnimals.any { it.optString("animalId") == planned.optString("animalId") &&
                                        it.optString("subAnimalType") == SubAnimalType.WORK.name }
                                }
                                val remainingHireCount = (animalLimit - currentAnimals.size).coerceAtLeast(0) + remainingWorkCount
                                val requiredFood = (requiredFarmFoodReserve(remainingHireCount) +
                                    if (feedAnimal?.value == true) 180L else 0L).takeIf {
                                    isOwnerAnimalAtHome() && !isOwnerAnimalSleeping() &&
                                        (feedAnimal?.value == true || ownerAnimal.animalFeedStatus == AnimalFeedStatus.EATING.name)
                                }
                                if (requiredFood == null || foodStock < requiredFood) {
                                    Log.farm("睡前重雇：剩余${remainingHireCount}只雇佣、基础喂食及储备需${requiredFood?.let { "${it}g" } ?: "未确认"}，当前${foodStock}g，保留剩余打工鸡")
                                    break
                                }
                                val workCountBefore = currentAnimals.count { it.optString("subAnimalType") == SubAnimalType.WORK.name }
                                currentCoroutineContext().ensureActive()
                                if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                                val sent = JSONObject(AntFarmRpcCall.sendBackAnimal("NORMAL", animalId, ownerFarmId, masterFarmId))
                                if (!ResChecker.checkRes(TAG, sent)) {
                                    Log.farm("睡前重雇：遣返打工鸡失败，停止后续遣返[$sent]")
                                    break
                                }
                                currentCoroutineContext().ensureActive()
                                if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                                val after = syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL") ?: break
                                if (!ResChecker.checkRes(TAG, after)) break
                                parseSyncAnimalStatusResponse(after)
                                val remainingAnimals = after.getJSONObject("subFarmVO").getJSONArray("animals")
                                if ((0 until remainingAnimals.length()).any { remainingAnimals.getJSONObject(it).optString("animalId") == animalId }) {
                                    Log.farm("睡前重雇：打工鸡尚未确认离场，停止后续遣返")
                                    break
                                }
                                val childId = "HIRE|$animalId"
                                // 父类按同 ID 替换取消旧内存等待；空任务不触发雇佣。
                                addChildTask(ModelTask.ChildModelTask(
                                    id = childId, group = "HIRE", suspendRunnable = {}, execTime = System.currentTimeMillis(),
                                ))
                                cancelPersistentChildTask(childId)
                                Log.farm("睡前重雇：已遣返[${UserMap.getMaskName(userId) ?: userId}]，开始补位")
                                runHireAnimalFeedTaskFlow()
                                currentCoroutineContext().ensureActive()
                                if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                                hireAnimal()
                                currentCoroutineContext().ensureActive()
                                if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                                val refreshed = syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL") ?: break
                                if (!ResChecker.checkRes(TAG, refreshed)) break
                                parseSyncAnimalStatusResponse(refreshed)
                                val hiredAnimals = refreshed.getJSONObject("subFarmVO").getJSONArray("animals")
                                registerHiredWorkAnimals(hiredAnimals)
                                val workCountAfter = (0 until hiredAnimals.length()).count {
                                    hiredAnimals.getJSONObject(it).optString("subAnimalType") == SubAnimalType.WORK.name
                                }
                                if (workCountAfter < workCountBefore) {
                                    Log.farm("睡前重雇：未补齐打工鸡，停止后续遣返")
                                    break
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, "睡前鸡群准备失败，继续喂食并尝试睡觉:", t)
                    }
                    try {
                        currentCoroutineContext().ensureActive()
                        if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                        // 即使未执行重雇，也保留原喂食中的领奖、按配置补兑与换装链路。
                        handleAutoFeedAnimal(sleepPreparation = true)
                        currentCoroutineContext().ensureActive()
                        if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                        syncAnimalStatus(ownerFarmId)
                        if (feedAnimal?.value == true && AnimalFeedStatus.HUNGRY.name == ownerAnimal.animalFeedStatus &&
                            foodStock >= 180 && feedAnimal(ownerFarmId)) {
                            syncAnimalStatus(ownerFarmId)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, "睡前喂食失败，继续尝试睡觉:", t)
                    }
                    currentCoroutineContext().ensureActive()
                    if (ApplicationHookConstants.isOffline() || !AccountSessionCoordinator.isCurrentSession(owner, epoch)) return
                    s = if (groupId.isNotEmpty()) {
                        AntFarmRpcCall.sleep(groupId)
                    } else {
                        AntFarmRpcCall.sleep()
                    }
                    jo = JSONObject(s)
                    if (ResChecker.checkRes(TAG, jo)) {
                        if (groupId.isNotEmpty()) {
                            Log.farm("家庭🏡小鸡睡觉🛌")
                        } else {
                            Log.farm("小鸡睡觉🛌")
                        }
                        syncAnimalStatus(ownerFarmId)
                        if (isOwnerAnimalSleeping()) {
                            Status.animalSleep()
                            if (family?.value == true) Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_SLEEP_TOGETHER)
                            if (snackExchangeTiming?.value == 1) {
                                runHireAnimalFeedTaskFlow(
                                    allowSnackExchange = true, receiveOnly = true, sleepPreparation = true,
                                )
                                receiveFarmAwards(allowSnackExchange = true, sleepPreparation = true)
                                if (family?.value == true) {
                                    AntFarmFamily.familyClaimRewardList(allowSnackExchange = true, sleepPreparation = true)
                                }
                                if (enableChouchoule?.value == true) {
                                    ChouChouLe().chouchoule(
                                        allowSnackExchange = true, receiveOnly = true, sleepPreparation = true,
                                    )
                                }
                                if (recordFarmGame?.value == true) {
                                    FarmGame.run(
                                        this, allowSnackExchange = true, receiveOnly = true, sleepPreparation = true,
                                    )
                                }
                            }
                        } else {
                            Log.farm("睡觉响应成功但状态未确认，保留待办")
                        }
                    }
                } else {
                    Log.farm("小鸡无需睡觉🛌")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "animalSleepNow err:",t)
        }
    }

    private fun animalWakeUpNow() {
        if (!isOwnerAnimalSleeping() || ApplicationHookConstants.isOffline()) return
        try {
            var s = AntFarmRpcCall.queryLoveCabin(UserMap.currentUid)
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val sleepNotifyInfo = jo.getJSONObject("sleepNotifyInfo")
                if (!sleepNotifyInfo.optBoolean("canSleep", true)) {
                    s = AntFarmRpcCall.wakeUp()
                    jo = JSONObject(s)
                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.farm("小鸡起床 🛏")
                    }
                } else {
                    Log.farm("小鸡无需起床 🛏")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "animalWakeUpNow err:",t)
        }
    }

    /**
     * 同步小鸡状态通用方法
     *
     * @param farmId 庄园id
     */
    private fun syncAnimalStatus(
        farmId: String?,
        operTag: String?,
        operateType: String?
    ): JSONObject? {
        try {
            return JSONObject(AntFarmRpcCall.syncAnimalStatus(farmId, operTag, operateType))
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(TAG, e)
            return null
        }
    }

    internal fun syncAnimalStatus(farmId: String?, onFailure: ((TaskFlowActionResult) -> Unit)? = null): JSONObject? {
        try {
            val jo = JSONObject(AntFarmRpcCall.syncAnimalStatus(farmId, "SYNC_RESUME", "QUERY_ALL"))
            if (!ResChecker.checkRes(TAG, jo)) {
                onFailure?.invoke(farmResourceFailure("syncAnimalStatus", jo))
                return null
            }
            parseSyncAnimalStatusResponse(jo)
            return jo
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "syncAnimalStatus", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "syncAnimalStatus err:", t)
        }
        return null
    }

    internal fun refreshFarmStatus(reason: String) {
        if (ownerFarmId.isNullOrBlank()) {
            return
        }
        Log.farm("刷新庄园状态[$reason]")
        syncAnimalStatus(ownerFarmId)
    }

    private fun syncAnimalStatusAtOtherFarm(userId: String?, friendUserId: String?) {
        try {
            val s = AntFarmRpcCall.enterFarm(userId, friendUserId)
            var jo = JSONObject(s)
            Log.farm("DEBUG$jo")
            jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO")
            val jaAnimals = jo.getJSONArray("animals")
            for (i in 0..<jaAnimals.length()) {
                val jaAnimaJson = jaAnimals.getJSONObject(i)
                if (jaAnimaJson.getString("masterFarmId") == ownerFarmId) { // 过滤出当前用户的小鸡
                    val animal = jaAnimals.getJSONObject(i)
                    ownerAnimal =
                        objectMapper.readValue(animal.toString(), Animal::class.java)
                    break
                }
            }
        } catch (j: JSONException) {
            Log.printStackTrace(TAG, "syncAnimalStatusAtOtherFarm err:", j)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "syncAnimalStatusAtOtherFarm err:", t)
        }
    }

    internal fun rewardFriend() {
        try {
            if (rewardList != null) {
                for (rewardFriend in rewardList) {
                    val s = AntFarmRpcCall.rewardFriend(
                        rewardFriend.consistencyKey, rewardFriend.friendId,
                        rewardProductNum, rewardFriend.time
                    )
                    val jo = JSONObject(s)
                    val memo = jo.getString("memo")
                    if (ResChecker.checkRes(TAG, jo)) {
                        val rewardCount = benevolenceScore - jo.getDouble("farmProduct")
                        benevolenceScore -= rewardCount
                        Log.farm(
                            String.format(
                                Locale.CHINA,
                                "打赏好友💰[%s]# 得%.2f颗爱心鸡蛋",
                                UserMap.getMaskName(rewardFriend.friendId),
                                rewardCount
                            )
                        )
                    } else {
                        Log.farm(memo)
                        Log.farm(s)
                    }
                }
                rewardList = null
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG,"rewardFriend err:", t)
        }
    }

    private fun recallAnimal(
        animalId: String?,
        currentFarmId: String?,
        masterFarmId: String?,
        user: String?
    ) {
        try {
            val s = AntFarmRpcCall.recallAnimal(animalId, currentFarmId, masterFarmId)
            val jo = JSONObject(s)
            val memo = jo.getString("memo")
            if (ResChecker.checkRes(TAG, jo)) {
                val foodHaveStolen = jo.getDouble("foodHaveStolen")
                Log.farm("召回小鸡📣，偷吃[" + user + "]#" + foodHaveStolen + "g")
                // 这里不需要加
                // add2FoodStock((int)foodHaveStolen);
            } else {
                Log.farm(memo)
                Log.farm(s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "recallAnimal err:",t)
        }
    }

    internal fun sendBackAnimal(sleepPreparation: Boolean = false) {
        if (animals == null) {
            return
        }
        try {
            for (animal in animals?.toList().orEmpty().shuffled()) {
                if (sleepPreparation && (animal.masterFarmId == ownerFarmId || animal.subAnimalType == "NPC")) {
                    continue
                }
                if (AnimalInteractStatus.STEALING.name == animal.animalInteractStatus && (SubAnimalType.GUEST.name != animal.subAnimalType) && (SubAnimalType.WORK.name != animal.subAnimalType)) {
                    // 赶鸡
                    val userId = AntFarmRpcCall.farmId2UserId(animal.masterFarmId)
                    if (FriendGuard.shouldSkipFriend(userId, TAG, "庄园遣返")) {
                        continue
                    }
                    var isSendBackAnimal = sendBackAnimalList?.contains(userId) == true
                    if (sendBackAnimalType?.value == SendBackAnimalType.BACK) {
                        isSendBackAnimal = !isSendBackAnimal
                    }
                    if (isSendBackAnimal) {
                        continue
                    }
                    val sendTypeInt = (sendBackAnimalWay?.value ?: SendBackAnimalWay.NORMAL)
                        .coerceIn(0, SendBackAnimalWay.nickNames.size - 1)
                    val user = UserMap.getMaskName(userId) ?: userId
                    val s = AntFarmRpcCall.sendBackAnimal(
                        SendBackAnimalWay.nickNames[sendTypeInt],
                        animal.animalId,
                        animal.currentFarmId,
                        animal.masterFarmId
                    )
                    val jo = JSONObject(s)
                    val memo = jo.getString("memo")
                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.farm("${UserMap.getCurrentMaskName()} 驱赶小鸡🧶[$user]")
                    } else {
                        Log.farm(memo)
                        Log.farm(s)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "sendBackAnimal err:",t)
        }
    }

    internal suspend fun receiveToolTaskReward() {
        try {
            var s = AntFarmRpcCall.listToolTaskDetails()
            var jo = JSONObject(s)
            var memo = jo.getString("memo")
            if (ResChecker.checkRes(TAG, jo)) {
                val jaList = jo.getJSONArray("list")
                for (i in 0..<jaList.length()) {
                    val joItem = jaList.getJSONObject(i)
                    if (joItem.has("taskStatus")
                        && TaskStatus.FINISHED.name == joItem.getString("taskStatus")
                    ) {
                        val bizInfo = JSONObject(joItem.getString("bizInfo"))
                        val awardType = bizInfo.getString("awardType")
                        val taskTitle = bizInfo.optString("taskTitle", joItem.optString("taskType", "未知道具任务"))
                        val toolType = try {
                            // 服务端奖励的 awardType 与道具枚举命名不一致（如 DOLL_TOOL/DOLLTOOL、ORNAMENT_ORDINARY_TOOL/ORDINARY_ORNAMENT_TOOL），归一化后再匹配
                            ToolType.valueOf(
                                when (awardType) {
                                    "DOLL_TOOL" -> "DOLLTOOL"
                                    "ORNAMENT_ORDINARY_TOOL" -> "ORDINARY_ORNAMENT_TOOL"
                                    "ORNAMENT_ADVANCE_TOOL" -> "ADVANCE_ORNAMENT_TOOL"
                                    "ORNAMENT_RARE_TOOL" -> "RARE_ORNAMENT_TOOL"
                                    else -> awardType
                                }
                            )
                        } catch (_: IllegalArgumentException) {
                            Log.farm("发现暂未支持的庄园道具类型[$awardType]，跳过任务[$taskTitle]")
                            continue
                        }
                        if (ApplicationHookConstants.isOffline()) return
                        val awardCount = bizInfo.optInt("awardCount", 0)
                        val taskType = joItem.getString("taskType")
                        if ("tool:$taskType" in farmAwardNoProgressIds) continue
                        val stock = findFarmTool(toolType, forceRefresh = true)
                        if (awardCount <= 0 || stock == null) continue
                        if (stock.toolHoldLimit - stock.toolCount < awardCount) {
                            val beforeCount = stock.toolCount
                            if (useFullRewardTool?.value == true) {
                                when (toolType) {
                                    ToolType.ACCELERATETOOL -> useAccelerateTool(releaseRewardSlot = true)
                                    ToolType.BIG_EATER_TOOL -> {
                                        val used = getBigEaterUsedCount()
                                        if (!serverUseBigEaterTool && used < 2 && isOwnerAnimalAtHome() &&
                                            ownerAnimal.animalFeedStatus == AnimalFeedStatus.EATING.name &&
                                            useFarmToolDetailed(ownerFarmId, toolType) == FarmToolUseResult.SUCCESS) {
                                            putBigEaterUsedCount(used + 1)
                                            syncAnimalStatus(ownerFarmId)
                                        }
                                    }
                                    else -> useFarmToolDetailed(ownerFarmId, toolType)
                                }
                            }
                            val after = findFarmTool(toolType, forceRefresh = true)
                            if (after == null || after.toolCount >= beforeCount || after.toolHoldLimit - after.toolCount < awardCount) {
                                Log.farm("领取道具[${toolType.nickName()}]容量不足，等待正常使用后补领")
                                continue
                            }
                        }
                        s = AntFarmRpcCall.receiveToolTaskReward(awardType, awardCount, taskType)
                        jo = JSONObject(s)
                        memo = jo.getString("memo")
                        if (ResChecker.checkRes(TAG, jo)) {
                            val confirmed = JSONObject(AntFarmRpcCall.listToolTaskDetails()).optJSONArray("list")?.let { list ->
                                (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                                    .firstOrNull { it.optString("taskType") == taskType }
                                    ?.optString("taskStatus") == TaskStatus.RECEIVED.name
                            } == true
                            if (confirmed) {
                                listFarmTool()
                                Log.farm("领取道具🎖️[$taskTitle-${toolType.nickName()}]#${awardCount}张，已回查确认")
                            } else {
                                farmAwardNoProgressIds.add("tool:$taskType")
                                Log.farm("道具奖励[$taskTitle]状态未确认，本轮不再重试")
                            }
                        } else {
                            farmAwardNoProgressIds.add("tool:$taskType")
                            memo = memo.replace("道具", toolType.nickName().toString())
                            Log.error(TAG, "道具奖励领取失败 taskType=$taskType code=${jo.optString("resultCode")} msg=$memo raw=$s")
                        }
                    }
                }
            } else {
                Log.error(TAG, "道具任务查询失败 msg=$memo raw=$s")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveToolTaskReward err:",t)
        }
    }

    internal fun harvestProduce(farmId: String?, onFailure: ((TaskFlowActionResult) -> Unit)? = null) {
        try {
            val s = AntFarmRpcCall.harvestProduce(farmId)
            val jo = JSONObject(s)
            val memo = jo.getString("memo")
            if (ResChecker.checkRes(TAG, jo)) {
                val harvest = jo.getDouble("harvestBenevolenceScore")
                harvestBenevolenceScore = jo.getDouble("finalBenevolenceScore")
                Log.farm("收取鸡蛋🥚[" + harvest + "颗]#剩余" + harvestBenevolenceScore + "颗")
            } else {
                onFailure?.invoke(farmResourceFailure("harvestProduce", jo))
                Log.farm(memo)
                Log.farm(s)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "harvestProduce", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "harvestProduce err:",t)
        }
    }

    internal data class FarmResourceResult(
        val availableEggs: Int,
        val progressed: Boolean = false,
        val failure: TaskFlowActionResult? = null,
    )

    internal fun farmResourceFailure(rpc: String, response: JSONObject): TaskFlowActionResult =
        TaskFlowActionResult.failure(classifyFarmRpcFailure(response), rpc = rpc,
            code = extractFarmRpcErrorCode(response), message = extractFarmRpcMessage(response), raw = response.toString())

    internal fun replenishEggsForDonation(
        requiredEggCount: Int,
        forLoveChicken: Boolean = false,
    ): FarmResourceResult {
        val initial = harvestBenevolenceScore
        var failure: TaskFlowActionResult? = null
        val onFailure: (TaskFlowActionResult) -> Unit = { if (failure == null) failure = it }
        fun result() = FarmResourceResult(harvestBenevolenceScore.toInt().coerceAtLeast(0),
            harvestBenevolenceScore > initial, failure)
        val owner = AccountSessionCoordinator.currentUserId().orEmpty()
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        fun canContinue(): Boolean {
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("捐蛋补蛋期间账号变化")
            return failure == null && !ApplicationHookConstants.isOffline()
        }
        try {
            syncAnimalStatus(ownerFarmId, onFailure)
            if (!canContinue() || harvestBenevolenceScore >= requiredEggCount) return result()
            if (benevolenceScore >= 1.0) harvestProduce(ownerFarmId, onFailure)
            while (canContinue() && harvestBenevolenceScore < requiredEggCount && useNewEggCard?.value == true) {
                val before = harvestBenevolenceScore
                if (useFarmToolDetailed(ownerFarmId, ToolType.NEWEGGTOOL, onFailure) != FarmToolUseResult.SUCCESS) break
                if (!canContinue()) return result()
                syncAnimalStatus(ownerFarmId, onFailure)
                if (canContinue() && benevolenceScore >= 1.0) harvestProduce(ownerFarmId, onFailure)
                if (canContinue() && harvestBenevolenceScore <= before) {
                    onFailure(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        rpc = "syncAnimalStatus", message = "使用新蛋卡后库存未确认增加"))
                }
            }
            if (!canContinue() || harvestBenevolenceScore >= requiredEggCount) return result()
            if (!isAutoUseSpecialFoodEnabled() || isOwnerAnimalSleeping() || !isOwnerAnimalAtHome() ||
                (forLoveChicken && loveChickenTrySpecialFood?.value != true)
            ) return result()
            val forActivity = forLoveChicken
            val dailyLimit = if (forActivity) activitySpecialFoodCount?.value ?: 1 else useSpecialFoodCount?.value ?: -1
            val usageCountFlag = if (forActivity) StatusFlags.FLAG_FARM_SPECIAL_FOOD_ACTIVITY_DAILY_COUNT
                else StatusFlags.FLAG_FARM_SPECIAL_FOOD_DAILY_COUNT
            val usageLimitFlag = if (forActivity) StatusFlags.FLAG_FARM_SPECIAL_FOOD_ACTIVITY_LIMIT
                else StatusFlags.FLAG_FARM_SPECIAL_FOOD_LIMIT
            val usedToday = Status.getIntFlagToday(usageCountFlag) ?: 0
            if (dailyLimit >= 0 && usedToday >= dailyLimit) {
                Status.setFlagToday(usageLimitFlag)
                Log.farm("${if (forActivity) "活动" else "日常"}特殊食品今日已使用${usedToday}个，达到每日上限${dailyLimit}个")
                return result()
            }
            var kitchenAttempted = false
            while (canContinue() && harvestBenevolenceScore < requiredEggCount) {
                val response = JSONObject(AntFarmRpcCall.enterFarm(owner, owner))
                if (!ResChecker.checkRes(TAG, response)) { onFailure(farmResourceFailure("enterFarm", response)); break }
                if (!canContinue()) break
                val farm = response.getJSONObject("farmVO")
                harvestBenevolenceScore = farm.getDouble("harvestBenevolenceScore")
                parseSyncAnimalStatusResponse(farm)
                if (harvestBenevolenceScore >= requiredEggCount) break
                val cuisineList = response.optJSONArray("cuisineList")
                if (cuisineList == null) {
                    onFailure(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        rpc = "enterFarm", message = "缺少 cuisineList", raw = response.toString()))
                    break
                }
                val quota = if (dailyLimit < 0) -1 else (dailyLimit - (Status.getIntFlagToday(usageCountFlag) ?: 0)).coerceAtLeast(0)
                if (quota == 0) break
                useSpecialFood(cuisineList, maxUsage = quota, forActivity = forActivity,
                    usageLabel = if (forLoveChicken) "爱心鸡结号特殊食品" else "特殊食品",
                    targetEggGap = (requiredEggCount - harvestBenevolenceScore).coerceAtLeast(0.0),
                    guardScene = "捐蛋补蛋", onFailure = onFailure)
                if (!canContinue()) break
                syncAnimalStatus(ownerFarmId, onFailure)
                if (canContinue() && benevolenceScore >= 1.0) harvestProduce(ownerFarmId, onFailure)
                if (!canContinue() || harvestBenevolenceScore >= requiredEggCount) break
                if (dailyLimit >= 0 && (Status.getIntFlagToday(usageCountFlag) ?: 0) >= dailyLimit) break
                if (!kitchenAttempted) {
                    kitchenAttempted = true
                    val kitchenResult = runFarmKitchen()
                    kitchenResult.failure?.let(onFailure)
                    if (!kitchenResult.progressed) break
                } else break
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "replenishEggsForDonation", message = t.message.orEmpty(), raw = t.toString()))
        }
        return result()
    }

    /* 捐赠爱心鸡蛋 */
    internal fun handleDonation(): Boolean {
        try {
            val uid = UserMap.currentUid
            if (uid.isNullOrBlank()) {
                Log.farm("公益捐蛋跳过：当前用户ID为空")
                return false
            }
            val dailyLimit = maxDailyDonationCompetitionCount?.value ?: -1
            if (dailyLimit >= 0) {
                val currentDailyTotal = Status.getDailyDonationTotal(uid)
                if (currentDailyTotal >= dailyLimit) {
                    Log.farm("今日已捐蛋总数($currentDailyTotal)已达每日捐蛋上限($dailyLimit)，跳过普通每日捐蛋")
                    return false
                }
            }

            val amount = donationAmount?.value ?: 1
            if (harvestBenevolenceScore < amount) {
                val resource = replenishEggsForDonation(amount)
                if (resource.failure != null || resource.availableEggs < amount) {
                    resource.failure?.let { Log.error(TAG, "公益补蛋停止: $it") }
                    Log.farm("可用爱心蛋不足，跳过普通每日捐蛋：当前${harvestBenevolenceScore}颗，需要${amount}颗")
                    return false
                }
            }

            val donatedActivityIds = linkedSetOf<String>()
            lastDonationActivityIds = emptySet()
            lastDonationNoMoreActivities = false

            val s = AntFarmRpcCall.listActivityInfo()
            val jo = JSONObject(s)
            if (!ResChecker.checkRes(TAG, jo)) {
                val classification = classifyFarmRpcFailure(jo)
                Log.farm(
                    "查询公益捐蛋项目失败: ${formatFarmHighRiskFailure("listActivityInfo", jo, classification)}"
                )
                return false
            }

            val activityInfos = jo.optJSONArray("activityInfos") ?: run {
                Log.farm("查询公益捐蛋项目失败：activityInfos 为空")
                return false
            }
            val mode = donationMode?.value ?: DonationMode.ONE_AVAILABLE_PROJECT
            var hasAvailableProject = false
            var hasDonationSuccess = false
            var donationFailed = false
            var stoppedForInsufficientEggs = false
            var stoppedForDailyLimit = false
            var hasUnconfirmedUndonatedProject = false
            var hasInvalidActivityInfo = false

            for (i in 0 until activityInfos.length()) {
                val activity = activityInfos.optJSONObject(i) ?: continue
                val activityId = activity.optString("activityId")
                if (activityId.isBlank()) {
                    hasInvalidActivityInfo = true
                    Log.farm("公益捐蛋项目缺少 activityId，跳过")
                    continue
                }
                if (!activity.has("donationTotal") || !activity.has("donationLimit")) {
                    hasInvalidActivityInfo = true
                    Log.farm("公益捐蛋项目[$activityId]缺少 donationTotal/donationLimit，跳过")
                    continue
                }

                val activityName = activity.optString("projectName", activityId)
                val donationTotal = activity.optDouble("donationTotal", 0.0)
                val donationLimit = activity.optDouble("donationLimit", 0.0)
                if (donationTotal >= donationLimit) {
                    continue
                }
                hasAvailableProject = true

                if (mode == DonationMode.ALL_UNDONATED_PROJECTS) {
                    when (isUndonatedByCurrentUser(activity, uid)) {
                        true -> Unit
                        false -> {
                            Log.farm("公益捐蛋活动❤️[$activityName]#当前账号已捐过，跳过")
                            continue
                        }

                        null -> {
                            hasUnconfirmedUndonatedProject = true
                            Log.farm("公益捐蛋活动❤️[$activityName]#无法确认当前账号是否未捐，跳过")
                            continue
                        }
                    }
                }

                if (dailyLimit >= 0) {
                    val remainingQuota = dailyLimit - Status.getDailyDonationTotal(uid)
                    if (remainingQuota < amount) {
                        stoppedForDailyLimit = true
                        if (remainingQuota <= 0) {
                            Log.farm("今日已捐蛋总数已达每日捐蛋上限($dailyLimit)，停止本轮普通每日捐蛋")
                        } else {
                            Log.farm("今日捐蛋剩余额度不足单次捐蛋量，停止本轮普通每日捐蛋：剩余${remainingQuota}颗，单次需要${amount}颗")
                        }
                        break
                    }
                }

                if (harvestBenevolenceScore < amount) {
                    stoppedForInsufficientEggs = true
                    Log.farm("可用爱心蛋不足，停止本轮普通每日捐蛋：当前${harvestBenevolenceScore}颗，需要${amount}颗")
                    break
                }

                var donationTarget = resolveDonationTarget(activity)
                if (activity.optString("projectType") == "SOLDBY" && donationTarget == null &&
                    activity.optJSONArray("batchInfo").let { it == null || it.length() == 0 }
                ) {
                    val projectId = activity.optString("projectId")
                    if (projectId.isNotBlank()) {
                        val project = JSONObject(AntFarmRpcCall.getSoldByProjectInfo(projectId))
                        val projectActivity = project.optJSONObject("activityInfo")
                        if (project.optString("resultCode") != "100" || projectActivity == null) {
                            donationFailed = true
                            Log.error(TAG, "公益捐蛋标的查询失败 projectId=$projectId raw=$project")
                            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                            break
                        }
                        donationTarget = resolveDonationTarget(
                            projectActivity.put("projectType", "SOLDBY").put("projectId", projectId),
                        )
                    }
                }
                if (activity.optString("projectType") == "SOLDBY" && donationTarget == null) {
                    hasInvalidActivityInfo = true
                    Log.farm("公益捐蛋活动❤️[$activityName]#自营项目缺少可用捐赠标的，跳过残缺请求")
                    continue
                }
                val result = performDonationDetailed(activityId, activityName, amount, donationTarget = donationTarget)
                if (!result.success) {
                    donationFailed = true
                    break
                }
                hasDonationSuccess = true
                donatedActivityIds.add(activityId)
                Status.updateDailyDonationTotal(uid, result.actualAmount, incremental = true)
                refreshDonationState(activityId)

                if (mode == DonationMode.ONE_AVAILABLE_PROJECT) {
                    break
                }
            }

            lastDonationActivityIds = donatedActivityIds
            lastDonationNoMoreActivities = !hasAvailableProject && !hasInvalidActivityInfo
            if (lastDonationNoMoreActivities) {
                Log.farm("今日已无可捐赠的活动")
            }

            val shouldMarkDone = when (mode) {
                DonationMode.ONE_AVAILABLE_PROJECT -> hasDonationSuccess
                DonationMode.ALL_AVAILABLE_PROJECTS ->
                    !donationFailed && !stoppedForInsufficientEggs && !stoppedForDailyLimit && !hasInvalidActivityInfo &&
                        (hasDonationSuccess || !hasAvailableProject)

                DonationMode.ALL_UNDONATED_PROJECTS ->
                    !donationFailed && !stoppedForInsufficientEggs && !stoppedForDailyLimit &&
                        !hasUnconfirmedUndonatedProject &&
                        !hasInvalidActivityInfo

                else -> hasDonationSuccess
            }
            if (shouldMarkDone) {
                Status.setFlagToday(StatusFlags.FLAG_FARM_DAILY_DONATION_DONE_PREFIX + uid)
            }
            return hasDonationSuccess
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "donation err:", t)
        }
        return false
    }

    internal data class DonationPerformResult(
        val success: Boolean,
        val actualAmount: Int = 0,
        val classification: TaskRpcFailureType? = null,
        val code: String = "",
        val message: String = "",
        val raw: String = ""
    )

    internal data class DonationTarget(
        val projectId: String,
        val batchId: String,
        val targetId: String,
    )

    internal fun resolveDonationTarget(activity: JSONObject): DonationTarget? {
        if (activity.optString("projectType") != "SOLDBY") {
            return null
        }
        val projectId = activity.optString("projectId")
        val batches = activity.optJSONArray("batchInfo") ?: return null
        for (batchIndex in 0 until batches.length()) {
            val batch = batches.optJSONObject(batchIndex) ?: continue
            val batchId = batch.optString("batchId")
            val targets = batch.optJSONArray("targetList") ?: continue
            for (targetIndex in 0 until targets.length()) {
                val target = targets.optJSONObject(targetIndex) ?: continue
                if (target.optBoolean("finished", false)) {
                    continue
                }
                val targetId = target.optString("targetId")
                if (projectId.isNotBlank() && batchId.isNotBlank() && targetId.isNotBlank()) {
                    return DonationTarget(projectId, batchId, targetId)
                }
            }
        }
        return null
    }

    internal fun refreshDonationState(activityId: String) {
        try {
            syncAnimalStatus(ownerFarmId)
            val response = JSONObject(AntFarmRpcCall.listActivityInfo())
            if (!ResChecker.checkRes(TAG, response) || response.optJSONArray("activityInfos") == null) {
                Log.error(TAG, "公益捐蛋已确认，项目状态回查失败 activityId=$activityId raw=$response")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "refreshDonationState err:", t)
        }
    }

    private fun isUndonatedByCurrentUser(activity: JSONObject, uid: String): Boolean? {
        val activityRecords = activity.optJSONArray("activityRecords") ?: return null
        for (index in 0 until activityRecords.length()) {
            val record = activityRecords.optJSONObject(index) ?: return null
            val userInfo = record.optJSONObject("userInfo") ?: return null
            val recordUserId = userInfo.optString("userId")
            if (recordUserId.isBlank()) {
                return null
            }
            if (recordUserId == uid) {
                return false
            }
        }
        return true
    }

    internal fun performDonationDetailed(
        activityId: String?,
        activityName: String?,
        count: Int,
        historyCount: Int = 0,
        donationTarget: DonationTarget? = null,
        competitionProjectId: String? = null,
    ): DonationPerformResult {
        var raw = ""
        try {
            val s = if (competitionProjectId != null) {
                AntFarmRpcCall.donationToLoveChickenProject(competitionProjectId, count)
            } else {
                AntFarmRpcCall.donation(
                    activityId = activityId,
                    donationAmount = count,
                    projectId = donationTarget?.projectId,
                    batchId = donationTarget?.batchId,
                    targetId = donationTarget?.targetId,
                )
            }
            raw = s
            val donationResponse = JSONObject(s)
            if (ResChecker.checkRes(TAG, donationResponse)) {
                val donationDetails = donationResponse.optJSONObject("donation")
                val actualAmount = donationDetails?.optInt("donationAmount", 0) ?: 0
                if (donationDetails == null ||
                    (competitionProjectId == null && donationResponse.optString("activityId") != activityId) ||
                    donationResponse.optString("donationUserRecordId").isBlank() ||
                    actualAmount <= 0
                ) {
                    Log.error(TAG, "公益捐蛋响应未确认个人捐赠凭据 activityId=$activityId raw=$s")
                    return DonationPerformResult(
                        success = false,
                        classification = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "个人捐赠凭据或实际数量未确认",
                        raw = s,
                    )
                }
                syncHarvestBenevolenceScoreAfterDonation(donationDetails, actualAmount)
                val donatedActivityId = donationResponse.optString("activityId").ifBlank { activityId.orEmpty() }
                val bizNo = donationResponse.optString("bizNo")
                val donationUserRecordId = donationResponse.optString("donationUserRecordId")
                if (donatedActivityId.isNotBlank() && bizNo.isNotBlank() && donationUserRecordId.isNotBlank()) {
                    try {
                        val celebrate = JSONObject(AntFarmRpcCall.celebrateDonation(donatedActivityId, bizNo, donationUserRecordId))
                        if (ResChecker.checkRes(TAG, celebrate)) {
                            val ornaments = celebrate.optJSONArray("ornaments")
                            val ornamentText = if (ornaments != null) {
                                (0 until ornaments.length()).mapNotNull { index ->
                                    ornaments.optJSONObject(index)?.optString("resourceKey")?.takeIf { it.isNotBlank() }
                                }.joinToString(",")
                            } else ""
                            Log.farm("公益捐赠庆祝❤️[成功] luckyCard=${celebrate.optBoolean("luckyCard")}" +
                                (if (ornamentText.isBlank()) "" else " 服饰=$ornamentText"))
                        } else {
                            Log.error(TAG, "公益捐赠庆祝失败 activityId=$donatedActivityId raw=$celebrate")
                            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                        }
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is InterruptedException) throw t
                        Log.error(TAG, "公益捐赠庆祝异常 activityId=$donatedActivityId: ${t.message}")
                        io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                    }
                }
                refreshDollDonationProgress()

                if (historyCount == 0) {
                    Log.farm("捐赠活动❤️[$activityName]#捐赠了${actualAmount}颗蛋，首次捐赠该项目")
                } else {
                    Log.farm("捐赠活动❤️[$activityName]#捐赠了${actualAmount}颗蛋，累计捐赠${historyCount + 1}次")
                }
                return DonationPerformResult(
                    success = true,
                    actualAmount = actualAmount,
                    raw = s,
                )
            }
            val classification = classifyFarmRpcFailure(donationResponse)
            Log.error(
                TAG,
                "捐赠失败: ${formatFarmHighRiskFailure("donation", donationResponse, classification)}"
            )
            return DonationPerformResult(
                success = false,
                classification = classification,
                code = extractFarmRpcErrorCode(donationResponse),
                message = extractFarmRpcMessage(donationResponse),
                raw = donationResponse.toString()
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "performDonation err:", t)
            return DonationPerformResult(false, classification = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = t.message.orEmpty(), raw = raw.ifBlank { t.toString() })
        }
    }

    private fun refreshDollDonationProgress() {
        try {
            val progressResponse = JSONObject(AntFarmRpcCall.queryDollDonationActivityProgress())
            if (!ResChecker.checkRes(TAG, progressResponse)) {
                Log.error(TAG, "公仔捐赠进度查询失败 raw=$progressResponse")
                io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                return
            }
            val progress = progressResponse.optInt("progress", -1)
            val limit = progressResponse.optInt("progressLimit", -1)
            val dollId = progressResponse.optString("dollId")
            Log.farm("公仔捐赠进度🐣[${progressResponse.optString("memo")}] $progress/$limit doll=$dollId")
            if (dollId.isBlank()) return
            val userId = UserMap.currentUid.orEmpty()
            val dollResponse = JSONObject(AntFarmRpcCall.queryAntfarmDoll(dollId, userId))
            if (!ResChecker.checkRes(TAG, dollResponse)) {
                Log.error(TAG, "公仔状态查询失败 dollId=$dollId raw=$dollResponse")
                return
            }
            val doll = dollResponse.optJSONObject("dollInfoVO")
            if (doll != null) {
                Log.farm("公仔状态🐣[${doll.optString("dollName")}] acquired=${doll.optBoolean("acquired")}" +
                    (if (progress >= 0 && limit > 0) " progress=$progress/$limit" else ""))
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.error(TAG, "公仔捐赠进度查询异常: ${t.message}")
            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
        }
    }

    private fun syncHarvestBenevolenceScoreAfterDonation(donationDetails: JSONObject?, actualAmount: Int) {
        val localRemaining = (harvestBenevolenceScore - actualAmount).coerceAtLeast(0.0)
        if (donationDetails == null || !donationDetails.has("harvestBenevolenceScore")) {
            harvestBenevolenceScore = localRemaining
            return
        }

        val responseRemaining = donationDetails.optDouble("harvestBenevolenceScore", Double.NaN)
        harvestBenevolenceScore = if (!responseRemaining.isNaN() && responseRemaining >= 0.0) {
            responseRemaining
        } else {
            localRemaining
        }
    }

    internal fun AntFarm.performDonation(
        activityId: String?,
        activityName: String?,
        count: Int = 1,
        historyCount: Int = 0
    ): Boolean {
        return performDonationDetailed(activityId, activityName, count, historyCount).success
    }

    @Suppress("SameParameterValue")
    private fun answerQuestion(activityId: String?) {
        try {
            val today = TimeUtil.getDateStr2()
            val tomorrow = TimeUtil.getDateStr2(1)
            val farmAnswerCache = getFarmAnswerCache()
            cleanOldAnswers(farmAnswerCache, today)
            // 检查是否今天已经答过题
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_QUESTION_ANSWERED)) {
                if (!Status.hasFlagToday(StatusFlags.FLAG_FARM_QUESTION_CACHE)) {
                    val jo = JSONObject(DadaDailyRpcCall.home(activityId))
                    if (ResChecker.checkRes(TAG, "查询答题活动失败:", jo)) {
                        jo.optJSONArray("operationConfigList")?.let {
                            updateTomorrowAnswerCache(it, tomorrow)
                        }
                        Status.setFlagToday(StatusFlags.FLAG_FARM_QUESTION_CACHE)
                    }
                }
                return
            }

            // 获取题目信息
            val jo = JSONObject(DadaDailyRpcCall.home(activityId))
            if (!ResChecker.checkRes(TAG, "获取答题题目失败:", jo)) return

            val question = jo.getJSONObject("question")
            val questionId = question.getLong("questionId")
            val labels = question.getJSONArray("label")
            val answerList = JsonUtil.jsonArrayToList(labels)
            val title = question.getString("title")

            var answer: String? = null
            var farmAnswerMatched = false
            val cacheKey = "$title|$today"

            // 答题来源顺序：目标端预告答案缓存 -> AnswerAI 已验证正确缓存 -> AI 请求。
            if (farmAnswerCache.containsKey(cacheKey)) {
                val cachedAnswer = farmAnswerCache[cacheKey]
                Log.farm("🎉 目标端答案缓存[$cachedAnswer] 🎯 题目：$cacheKey")

                // 1. 首先尝试精确匹配
                for (i in 0..<labels.length()) {
                    val option = labels.getString(i)
                    if (option == cachedAnswer) {
                        answer = option
                        farmAnswerMatched = true
                        break
                    }
                }

                // 2. 如果精确匹配失败，尝试模糊匹配
                if (!farmAnswerMatched && cachedAnswer != null) {
                    for (i in 0..<labels.length()) {
                        val option = labels.getString(i)
                        if (option.contains(cachedAnswer) || cachedAnswer.contains(option)) {
                            answer = option
                            farmAnswerMatched = true
                            Log.farm("⚠️ 目标端答案缓存模糊匹配成功：$cachedAnswer → $option")
                            break
                        }
                    }
                }
            }

            // 目标端缓存未命中后，AnswerAI 内部会先查已验证正确缓存，再请求 AI。
            if (!farmAnswerMatched) {
                Log.farm("目标端答案缓存未命中，进入AI答题链路：$title")
                answer = AnswerAI.getAnswer(title, answerList, LogChannel.FARM.loggerName)
                if (answer.isNullOrEmpty()) {
                    answer = labels.getString(0) // 默认选择第一个选项
                }
            }

            // 提交答案
            val joDailySubmit = JSONObject(DadaDailyRpcCall.submit(activityId, answer, questionId))
            Status.setFlagToday(StatusFlags.FLAG_FARM_QUESTION_ANSWERED)
            if (ResChecker.checkRes(TAG, "提交答题答案失败:", joDailySubmit)) {
                val extInfo = joDailySubmit.getJSONObject("extInfo")
                val correct = joDailySubmit.getBoolean("correct")
                if (correct) {
                    AnswerAI.rememberAnswer(title, answerList, answer, LogChannel.FARM.loggerName)
                } else {
                    AnswerAI.removeCachedAnswer(title, LogChannel.FARM.loggerName)
                    if (farmAnswerCache.remove(cacheKey) != null) {
                        putFarmAnswerCache(farmAnswerCache)
                    }
                }
                Log.farm("饲料任务答题：" + (if (correct) "正确" else "错误") + "领取饲料［" + extInfo.getString("award") + "g］")
                joDailySubmit.optJSONArray("operationConfigList")?.let {
                    updateTomorrowAnswerCache(it, tomorrow)
                }
                Status.setFlagToday(StatusFlags.FLAG_FARM_QUESTION_CACHE)
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "答题出错", e)
        }
    }

    /**
     * 更新明日答案缓存
     *
     * @param operationConfigList 操作配置列表
     * @param date                日期字符串，格式 "yyyy-MM-dd"
     */
    private fun updateTomorrowAnswerCache(operationConfigList: JSONArray, date: String?) {
        try {
            Log.farm("updateTomorrowAnswerCache 开始更新缓存")
            val farmAnswerCache = getFarmAnswerCache()
            for (j in 0..<operationConfigList.length()) {
                val operationConfig = operationConfigList.getJSONObject(j)
                val type = operationConfig.getString("type")
                if ("PREVIEW_QUESTION" == type) {
                    val previewTitle = operationConfig.getString("title") + "|" + date
                    val actionTitle = JSONArray(operationConfig.getString("actionTitle"))
                    for (k in 0..<actionTitle.length()) {
                        val joActionTitle = actionTitle.getJSONObject(k)
                        val isCorrect = joActionTitle.getBoolean("correct")
                        if (isCorrect) {
                            val nextAnswer = joActionTitle.getString("title")
                            farmAnswerCache[previewTitle] = nextAnswer // 缓存下一个问题的答案
                        }
                    }
                }
            }
            putFarmAnswerCache(farmAnswerCache)
            Log.farm("updateTomorrowAnswerCache 缓存更新完毕")
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "updateTomorrowAnswerCache 错误:", e)
        }
    }


    /**
     * 清理缓存超过7天的B答案
     */
    private fun cleanOldAnswers(farmAnswerCache: MutableMap<String, String>?, today: String?) {
        try {
            Log.farm("cleanOldAnswers 开始清理缓存")
            if (farmAnswerCache == null || farmAnswerCache.isEmpty()) return
            // 将今天日期转为数字格式：20250405
            val todayInt = convertDateToInt(today) // 如 "2025-04-05" → 20250405
            // 设置保留天数（例如7天）
            val daysToKeep = 7
            val cleanedMap: MutableMap<String, String> = HashMap()
            for (entry in farmAnswerCache.entries) {
                val key: String = entry.key
                if (key.contains("|")) {
                    val parts: Array<String?> = key.split("\\|".toRegex(), limit = 2).toTypedArray()
                    if (parts.size == 2) {
                        val dateStr = parts[1] //获取日期部分 20
                        val dateInt = convertDateToInt(dateStr)
                        if (dateInt == -1) continue
                        if (todayInt - dateInt <= daysToKeep) {
                            cleanedMap[entry.key] = entry.value //保存7天内的答案
                            Log.farm("保留 日期：" + todayInt + "缓存日期：" + dateInt + " 题目：" + parts[0])
                        }
                    }
                }
            }
            putFarmAnswerCache(cleanedMap)
            Log.farm("cleanOldAnswers 清理缓存完毕")
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "cleanOldAnswers error:", e)
        }
    }


    /**
     * 将日期字符串转为数字格式
     *
     * @param dateStr 日期字符串，格式 "yyyy-MM-dd"
     * @return 日期数字格式，如 "2025-04-05" → 20250405
     */
    private fun convertDateToInt(dateStr: String?): Int {
        Log.farm("convertDateToInt 开始转换日期：$dateStr")
        if (dateStr == null || dateStr.length != 10 || dateStr[4] != '-' || dateStr[7] != '-') {
            Log.error("日期格式错误：$dateStr")
            return -1 // 格式错误
        }
        try {
            val year = dateStr.take(4).toInt()
            val month = dateStr.substring(5, 7).toInt()
            val day = dateStr.substring(8, 10).toInt()
            if (month !in 1..12 || day < 1 || day > 31) {
                Log.error("日期无效：$dateStr")
                return -1 // 日期无效
            }
            return year * 10000 + month * 100 + day
        } catch (e: NumberFormatException) {
            Log.error(TAG, "日期转换失败：" + dateStr + e.message)
            return -1
        }
    }

    /** 执行庄园饲料和小鸡大厨任务。 */
    internal fun doFarmTasks(allowSnackExchange: Boolean = false, initialResponse: JSONObject? = null): TaskFlowRunResult {
        return try {
            val result = TaskFlowEngine(
                FarmDailyTaskFlowAdapter(allowSnackExchange = allowSnackExchange), roundSleepMs = 680L, executionState = farmTaskExecutionState,
            ).run(initialResponse)
            val aiResult = if (result.interrupted || ApplicationHookConstants.isOffline()) null else TaskFlowEngine(
                FarmDailyTaskFlowAdapter("ANTFARM_AI_KITCHEN_TASK", allowSnackExchange = allowSnackExchange),
                roundSleepMs = 0L, executionState = farmTaskExecutionState,
            ).run()
            if (aiResult != null && !aiResult.interrupted && !ApplicationHookConstants.isOffline()) {
                syncAnimalStatus(ownerFarmId)
            }
            if (aiResult == null) result else result.copy(completed = result.completed && aiResult.completed,
                progressed = result.progressed || aiResult.progressed, stopped = result.stopped || aiResult.stopped,
                rounds = result.rounds + aiResult.rounds,
                interrupted = result.interrupted || aiResult.interrupted,
                actionAttempted = result.actionAttempted || aiResult.actionAttempted,
                progressChanged = result.progressChanged || aiResult.progressChanged,
                failureCount = result.failureCount + aiResult.failureCount,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            TaskExecutionReport.current()?.recordException()
            Log.printStackTrace(TAG, "doFarmTasks 错误:", t)
            TaskFlowRunResult(completed = false, progressed = false, stopped = true, rounds = 0, failureCount = 1)
        }
    }

    /**
     * “雇佣小鸡拿饲料”拥有服务端限定候选，不能沿用排行榜的普通好友雇佣。
     * 该流程在生命周期中先于普通雇佣执行，避免普通雇佣占满工作位后任务失去执行空间。
     */
    internal fun runHireAnimalFeedTaskFlow(
        allowSnackExchange: Boolean = false,
        receiveOnly: Boolean = false,
        sleepPreparation: Boolean = false,
    ): Boolean {
        try {
            return TaskFlowEngine(
                FarmHireTaskFlowAdapter(allowSnackExchange, receiveOnly, sleepPreparation), roundSleepMs = 255L,
                executionState = farmTaskExecutionState,
            ).run().progressed
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "runHireAnimalFeedTaskFlow 错误:", t)
        }
        return false
    }

    private inner class FarmHireTaskFlowAdapter(
        private val allowSnackExchange: Boolean,
        private val receiveOnly: Boolean,
        private val sleepPreparation: Boolean,
    ) : TaskFlowAdapter {
        override val moduleName: String = farmTaskBlacklistModule
        override val flowName: String = "庄园雇佣小鸡饲料任务"

        override fun query(): JSONObject {
            val response = AntFarmRpcCall.listFarmTask()
            if (response.isEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("resultDesc", "listFarmTask返回空")
            }
            return JSONObject(response)
        }

        override fun isQuerySuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, "查询雇佣小鸡饲料任务失败:", response)

        override fun isQueryComplete(response: JSONObject) = response.optJSONArray("farmTaskList") != null

        override fun blacklistKey(item: TaskFlowItem, action: TaskFlowAction): String {
            if (action != TaskFlowAction.RECEIVE) return super.blacklistKey(item, action)
            return if ((item.limit ?: 0) > 1) "award:${item.id}:${item.current}" else "award:${item.id}"
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val farmTaskList = response.optJSONArray("farmTaskList") ?: return emptyList()
            return buildList {
                for (index in 0 until farmTaskList.length()) {
                    val task = farmTaskList.optJSONObject(index) ?: continue
                    val taskId = task.optString("taskId").trim()
                    val bizKey = task.optString("bizKey").trim()
                    if (taskId != HIRE_LOW_ACTIVITY_TASK_ID && bizKey != HIRE_LOW_ACTIVITY_TASK_ID) {
                        continue
                    }
                    add(
                        TaskFlowItem(
                            id = taskId.ifBlank { bizKey },
                            title = task.optString("title").trim().ifBlank { "雇佣小鸡" },
                            status = task.optString("taskStatus").trim(),
                            type = task.optString("awardType").trim(),
                            blacklistKeys = listOf(HIRE_LOW_ACTIVITY_TASK_ID),
                            raw = task,
                            progress = task.optionalInt("alreadyReceiveStageAwardCount")?.toString().orEmpty(),
                            current = task.optInt("rightsTimes", 0),
                            limit = task.optInt("rightsTimesLimit", 1),
                        ),
                    )
                }
            }
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
            TaskStatus.TODO.name,
            "WAIT_COMPLETE" -> if (receiveOnly) TaskFlowPhase.BUSINESS_ACTION else TaskFlowPhase.READY_TO_COMPLETE
            TaskStatus.FINISHED.name -> TaskFlowPhase.REWARD_READY
            TaskStatus.RECEIVED.name,
            "COMPLETE",
            "HAS_RECEIVED",
            "DONE",
            "COMPLETED" -> TaskFlowPhase.TERMINAL
            else -> TaskFlowPhase.UNKNOWN
        }

        override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            val field = if (mapPhase(previous) == TaskFlowPhase.REWARD_READY) "alreadyReceiveStageAwardCount" else "rightsTimes"
            val before = previous.raw?.optionalInt(field) ?: return false
            return (current.raw?.optionalInt(field) ?: return false) > before
        }

        override fun shouldSkip(item: TaskFlowItem) = receiveOnly && mapPhase(item) != TaskFlowPhase.REWARD_READY

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>) = mapPhase(item) != TaskFlowPhase.TERMINAL

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val farm = enterFarm() ?: return TaskFlowActionResult.failure(
                TaskRpcFailureType.RETRYABLE_RPC, message = "雇佣前未取得本庄园状态", rpc = "AntFarm.enterFarm",
            )
            val farmAnimals = farm.optJSONObject("farmVO")?.optJSONObject("subFarmVO")?.optJSONArray("animals")
                ?: return TaskFlowActionResult.failure(
                    TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = "雇佣前缺少本庄园动物列表",
                    rpc = "AntFarm.enterFarm", raw = farm.toString(),
                )
            val animalLimit = 3
            if (farmAnimals.length() >= animalLimit) return TaskFlowActionResult.defer(
                DeferredReason.CAPACITY_LIMIT, message = "当前没有可供任务雇佣的位置",
                detail = "animals=${farmAnimals.length()} limit=$animalLimit",
            )
            val candidateListResponse = AntFarmRpcCall.hireAnimalTaskList()
            if (candidateListResponse.isEmpty()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "hireAnimalTaskList返回空",
                    rpc = "AntFarmRpcCall.hireAnimalTaskList",
                    detail = "taskId=${item.id} taskName=${item.title}",
                    continueCurrentRoundOnFailure = true,
                )
            }

            val candidateListJo = JSONObject(candidateListResponse)
            if (!ResChecker.checkRes(TAG, candidateListJo)) {
                return buildFarmTaskFailureResult(
                    candidateListJo,
                    item.id,
                    item.title,
                    "hireAnimalTaskList",
                    "AntFarmRpcCall.hireAnimalTaskList",
                )
            }

            if (candidateListJo.optString("hireTaskStatus") != TaskStatus.TODO.name) {
                return TaskFlowActionResult.success(
                    refreshAfterAction = true,
                    progressChanged = false,
                ).copy(submissionStarted = false)
            }

            val cost = candidateListJo.optInt("hireAnimalEachCost", 0).coerceAtLeast(0)
            val availableFood = candidateListJo.optInt("foodStock", foodStock).coerceAtLeast(0)
            foodStock = availableFood
            val remainingHireCount = if (shouldHireAnimalNow()) (animalLimit - farmAnimals.length() - 1).coerceAtLeast(0) else 0
            val reserved = requiredFarmFoodReserve(remainingHireCount)
            if (cost > 0 && availableFood.toLong() - cost < reserved) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CAPACITY_LIMIT,
                    message = "支付雇佣后不足以保留配置的饲料和其他照料用量",
                    rpc = "AntFarmRpcCall.hireAnimalTaskList",
                    raw = candidateListJo.toString(),
                    detail = "taskId=${item.id} taskName=${item.title} foodStock=$availableFood hireAnimalEachCost=$cost reserved=$reserved",
                )
            }

            val candidate = selectHireAnimalTaskCandidate(candidateListJo.optJSONArray("hireTaskList"))
                ?: return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.PREREQUISITE_PENDING,
                    message = "服务端当前没有可雇佣的任务候选",
                    rpc = "AntFarmRpcCall.hireAnimalTaskList",
                    raw = candidateListJo.toString(),
                    detail = "taskId=${item.id} taskName=${item.title}",
                )

            val hireResponse = AntFarmRpcCall.hireAnimalFromTaskList(candidate.friendId)
            if (hireResponse.isEmpty()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "hireAnimal任务候选雇佣返回空",
                    rpc = "AntFarmRpcCall.hireAnimalFromTaskList",
                    detail = "taskId=${item.id} taskName=${item.title} friendId=${candidate.friendId}",
                    continueCurrentRoundOnFailure = true,
                )
            }

            val hireJo = JSONObject(hireResponse)
            if (!ResChecker.checkRes(TAG, hireJo)) {
                return buildFarmTaskFailureResult(
                    hireJo,
                    item.id,
                    item.title,
                    "hireAnimalFromTaskList",
                    "AntFarmRpcCall.hireAnimalFromTaskList",
                )
            }

            if (hireJo.has("foodStock")) {
                foodStock = hireJo.optInt("foodStock", foodStock).coerceAtLeast(0)
            } else {
                val reduceFoodNum = hireJo.optInt("reduceFoodNum", 0)
                if (reduceFoodNum > 0) {
                    foodStock = (foodStock - reduceFoodNum).coerceAtLeast(0)
                }
            }
            hireJo.optJSONArray("animals")?.let(::registerHiredWorkAnimals)
            Log.farm("雇佣小鸡饲料任务🧾[已雇佣${candidate.rewardFoodNum}g候选，等待任务状态刷新]")
            return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val task = item.raw ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "雇佣小鸡饲料任务缺少原始数据",
                rpc = "AntFarmRpcCall.receiveFarmTaskAward",
                detail = "taskId=${item.id} taskName=${item.title}",
            )
            val awardType = task.optString("awardType").trim()
            if (item.id.isBlank() || awardType.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "雇佣小鸡饲料任务缺少taskId或awardType",
                    rpc = "AntFarmRpcCall.receiveFarmTaskAward",
                    detail = "taskId=${item.id} taskName=${item.title} awardType=$awardType",
                )
            }

            val awardCount = task.optInt("awardCount", 0)
            val requiredFoodSpace = awardCount.takeIf { it > 0 }
                ?: task.optInt("canReceiveAwardCount", 0)
            if (requiredFoodSpace > 0 && !prepareFarmAwardCapacity(
                    requiredFoodSpace, allowSnackExchange, sleepPreparation,
                )
            ) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CAPACITY_LIMIT,
                    message = "领取雇佣小鸡饲料奖励前容量不足",
                    rpc = "AntFarm.prepareFarmAwardCapacity",
                    detail = "taskId=${item.id} taskName=${item.title} requiredFoodSpace=$requiredFoodSpace",
                )
            }

            if (!farmTaskExecutionState.executedActionKeys.add(blacklistKey(item, TaskFlowAction.RECEIVE))) {
                return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = false)
            }
            val receiveJo = JSONObject(AntFarmRpcCall.receiveFarmTaskAward(item.id, awardType))
            if (ResChecker.checkRes(TAG, receiveJo)) {
                Log.farm("雇佣小鸡饲料任务[${item.title}]领取已受理，刷新任务列表")
                return TaskFlowActionResult.success(progressChanged = false)
            }
            return buildFarmTaskFailureResult(
                receiveJo,
                item.id,
                item.title,
                "receiveFarmTaskAward",
                "AntFarmRpcCall.receiveFarmTaskAward",
            )
        }

        override fun onQueryFailed(response: JSONObject) {
            val classification = classifyFarmRpcFailure(response)
            Log.error(
                TAG,
                "$flowName[任务查询失败] ${formatFarmHighRiskFailure("listFarmTask", response, classification)}",
            )
        }

        override fun logInfo(message: String) = Log.farm(message)

        override fun logError(message: String) = Log.error(TAG, message)
    }

    private data class FarmHireTaskCandidate(
        val friendId: String,
        val rewardFoodNum: Int,
    )

    private fun selectHireAnimalTaskCandidate(candidates: JSONArray?): FarmHireTaskCandidate? {
        if (candidates == null) {
            return null
        }
        var selected: FarmHireTaskCandidate? = null
        for (index in 0 until candidates.length()) {
            val candidate = candidates.optJSONObject(index) ?: continue
            if (candidate.optBoolean("inCurrentFarm", true) ||
                candidate.optString("hireActionType") != "HIRE_IN_FRIEND_FARM"
            ) {
                continue
            }
            val friendId = candidate.optString("friendId").trim()
            if (friendId.isBlank()) {
                continue
            }
            val rewardFoodNum = candidate.optInt("rewardFoodNum", 0)
            if (selected == null || rewardFoodNum > selected.rewardFoodNum) {
                selected = FarmHireTaskCandidate(friendId, rewardFoodNum)
            }
        }
        return selected
    }

    private sealed interface FarmTaskClosureRoute {
        data class OwnerBusiness(val ownerFlowName: String) : FarmTaskClosureRoute
        data class DirectFinishTask(val sceneCode: String) : FarmTaskClosureRoute
        data object AiKitchenDraw : FarmTaskClosureRoute
        data object LegacyDoFarmTask : FarmTaskClosureRoute
    }

    private data class FarmTaskRouteMeta(
        val taskType: String,
        val tracerTaskType: String,
        val tracerSceneCode: String,
        val innerAction: String,
        val categorizationThirdLevel: String,
        val categorizationGameId: String
    )

    private fun resolveFarmTaskClosureRoute(item: TaskFlowItem): FarmTaskClosureRoute {
        return resolveFarmTaskClosureRoute(item.raw, item.type, item.id)
    }

    private fun resolveFarmTaskClosureRoute(
        raw: JSONObject?,
        fallbackTaskType: String,
        fallbackTaskId: String
    ): FarmTaskClosureRoute {
        val meta = buildFarmTaskRouteMeta(raw, fallbackTaskType, fallbackTaskId)
        return when {
            meta.taskType == HIRE_LOW_ACTIVITY_TASK_ID || fallbackTaskType == HIRE_LOW_ACTIVITY_TASK_ID ->
                FarmTaskClosureRoute.OwnerBusiness("雇佣小鸡")
            meta.tracerSceneCode == "ANTFARM_AI_KITCHEN_TASK" &&
                (raw?.optString("taskMode") == "VIEW" || meta.taskType == "viewCuisineTrivia09") ->
                FarmTaskClosureRoute.DirectFinishTask("ANTFARM_AI_KITCHEN_TASK")
            meta.taskType == "COOK" -> FarmTaskClosureRoute.OwnerBusiness("小鸡厨房")
            meta.taskType == "SLEEP" -> FarmTaskClosureRoute.OwnerBusiness("小鸡睡觉")
            meta.tracerSceneCode in setOf("ANTFARM_DAILY_DRAW_TASK", "ANTFARM_IP_DRAW_TASK") ->
                FarmTaskClosureRoute.OwnerBusiness("抽抽乐")

            meta.taskType in setOf("XJLY_xxljy", "XJLYKBX1_sl90") ||
                meta.categorizationGameId == "2021005181698249" ||
                (
                    meta.innerAction == "PARADISE" &&
                        meta.categorizationThirdLevel == "AccOpenBox"
                    ) -> FarmTaskClosureRoute.OwnerBusiness("小鸡乐园开宝箱")

            meta.taskType == "SHANGYEHUA_90_1" &&
                meta.tracerTaskType == "SHANGYEHUA_90_1" &&
                meta.tracerSceneCode == "ANTFARM_FOOD_TASK" ->
                FarmTaskClosureRoute.DirectFinishTask("ANTFARM_FOOD_TASK")

            meta.taskType == "AI_KITCHEN_chouchoule" -> FarmTaskClosureRoute.AiKitchenDraw
            else -> FarmTaskClosureRoute.LegacyDoFarmTask
        }
    }

    private fun buildFarmTaskRouteMeta(
        raw: JSONObject?,
        fallbackTaskType: String,
        fallbackTaskId: String
    ): FarmTaskRouteMeta {
        val task = raw ?: JSONObject()
        val taskId = task.optString("taskId").trim().ifBlank { fallbackTaskId }
        val bizKey = task.optString("bizKey").trim().ifBlank { fallbackTaskType }
        val tracerFields = parseFarmTaskTracer(
            task.optJSONObject("deliveryControlItem")?.optString("iepTaskTracer").orEmpty()
        )
        val tracerTaskType = tracerFields["taskType"].orEmpty()
        val resolvedTaskType = taskId
            .ifBlank { bizKey }
            .ifBlank { tracerTaskType }

        return FarmTaskRouteMeta(
            taskType = resolvedTaskType,
            tracerTaskType = tracerTaskType,
            tracerSceneCode = tracerFields["sceneCode"].orEmpty(),
            innerAction = task.optString("innerAction").trim(),
            categorizationThirdLevel = task.optString("categorizationThirdLevel").trim(),
            categorizationGameId = task.optJSONObject("categorizationParamModel")
                ?.optString("game_id")
                .orEmpty()
                .trim()
        )
    }

    private fun parseFarmTaskTracer(tracer: String): Map<String, String> {
        if (tracer.isBlank()) {
            return emptyMap()
        }
        val fields = linkedMapOf<String, String>()
        tracer.split("~").forEach { segment ->
            val separatorIndex = segment.indexOf(':')
            if (separatorIndex <= 0 || separatorIndex >= segment.lastIndex) {
                return@forEach
            }
            fields[segment.substring(0, separatorIndex)] = segment.substring(separatorIndex + 1)
        }
        return fields
    }

    private fun buildFarmTaskFinishOutBizNo(taskType: String, index: Int = 0): String {
        return buildString {
            append(taskType)
            append("_")
            append(System.currentTimeMillis())
            append("_")
            append(index)
            append("_")
            append(Integer.toHexString((Math.random() * 0xFFFFFF).toInt()))
        }
    }

    private fun finishFarmFoodTask(taskType: String, title: String, sceneCode: String): TaskFlowActionResult {
        val result = AntFarmRpcCall.finishTask(taskType, sceneCode, buildFarmTaskFinishOutBizNo(taskType))
        if (result.isEmpty()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "finishTask返回空",
                rpc = "AntFarmRpcCall.finishTask",
                detail = "taskId=$taskType taskName=$title sceneCode=$sceneCode",
                continueCurrentRoundOnFailure = true
            )
        }

        val jo = JSONObject(result)
        if (isFarmTaskQuotaReachedResponse(jo)) {
            Status.setFlagToday(StatusFlags.FLAG_FARM_TASK_LIMIT_PREFIX + taskType)
            Log.farm("庄园任务[$title]已达上限")
            return buildFarmTaskFailureResult(
                jo,
                taskType,
                title,
                "finishTask(scene=$sceneCode)",
                "AntFarmRpcCall.finishTask"
            )
        }

        if (ResChecker.checkRes(TAG, jo)) {
            Log.farm("庄园任务🧾[$title]提交完成请求")
            return TaskFlowActionResult.success(progressChanged = false)
        }
        return buildFarmTaskFailureResult(
            jo,
            taskType,
            title,
            "finishTask(scene=$sceneCode)",
            "AntFarmRpcCall.finishTask"
        )
    }

    private inner class FarmDailyTaskFlowAdapter(
        private val taskSceneCode: String = "ANTFARM_FOOD_TASK",
        private val executeTasks: Boolean = true,
        private val allowSnackExchange: Boolean = false,
    ) : TaskFlowAdapter {
        private val loggedTaskDecisionKeys = mutableSetOf<String>()

        override val moduleName: String = farmTaskBlacklistModule
        override val flowName: String = if (taskSceneCode == "ANTFARM_AI_KITCHEN_TASK") "小鸡大厨食材任务" else "庄园饲料任务"
        override val stateScope: String = "antFarm:$taskSceneCode"

        override fun isQueryComplete(response: JSONObject): Boolean {
            val tasks = response.optJSONArray("farmTaskList") ?: return false
            return (0 until tasks.length()).all { tasks.optJSONObject(it) != null }
        }

        override fun query(): JSONObject {
            val response = AntFarmRpcCall.listFarmTask(taskSceneCode)
            if (response.isEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("resultDesc", "listFarmTask返回空")
            }
            return JSONObject(response)
        }

        override fun isQuerySuccess(response: JSONObject): Boolean {
            return ResChecker.checkRes(TAG, "查询庄园任务失败:", response)
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val farmTaskList = response.optJSONArray("farmTaskList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until farmTaskList.length()) {
                val task = farmTaskList.optJSONObject(i) ?: continue
                val bizKey = task.optString("bizKey").trim()
                val taskId = task.optString("taskId").trim()
                val title = task.optString("title", bizKey.ifBlank { taskId }).trim()
                    .ifBlank { bizKey.ifBlank { taskId.ifBlank { "未知任务" } } }
                val status = task.optString("taskStatus").trim()
                syncFarmAnswerTaskState(bizKey, status)

                val rightsTimes = task.optInt("rightsTimes", 0)
                val rightsTimesLimit = task.optInt("rightsTimesLimit", 1)
                items.add(
                    TaskFlowItem(
                        id = taskId.ifBlank { bizKey },
                        title = title,
                        status = status,
                        type = bizKey.ifBlank { taskId },
                        sceneCode = taskSceneCode,
                        actionType = task.optString("actionType"),
                        blacklistKeys = listOf(bizKey, taskId).filter { it.isNotBlank() },
                        raw = task,
                        progress = task.optionalInt("alreadyReceiveStageAwardCount")?.toString().orEmpty(),
                        current = rightsTimes,
                        limit = rightsTimesLimit
                    )
                )
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            if (item.status == TaskStatus.FINISHED.name) return TaskFlowPhase.REWARD_READY
            if (taskSceneCode == "ANTFARM_AI_KITCHEN_TASK" &&
                (item.raw?.let {
                    getMultiStageAccumulatedAward(it) > 0 && item.status != TaskStatus.RECEIVED.name
                } == true)) return TaskFlowPhase.REWARD_READY
            return when (item.status) {
                TaskStatus.TODO.name,
                "WAIT_COMPLETE" -> when (resolveFarmTaskClosureRoute(item)) {
                    is FarmTaskClosureRoute.OwnerBusiness -> TaskFlowPhase.BUSINESS_ACTION
                    is FarmTaskClosureRoute.DirectFinishTask,
                    FarmTaskClosureRoute.AiKitchenDraw -> TaskFlowPhase.READY_TO_COMPLETE
                    FarmTaskClosureRoute.LegacyDoFarmTask -> when {
                        item.type == "tab3_gyg" -> TaskFlowPhase.BUSINESS_ACTION
                        item.type.isBlank() -> TaskFlowPhase.UNKNOWN
                        else -> TaskFlowPhase.READY_TO_COMPLETE
                    }
                }

                TaskStatus.RECEIVED.name,
                "COMPLETE",
                "HAS_RECEIVED",
                "DONE",
                "COMPLETED" -> TaskFlowPhase.TERMINAL

                else -> TaskFlowPhase.UNKNOWN
            }
        }

        override fun shouldSkipByTodayState(item: TaskFlowItem): Boolean {
            if (mapPhase(item) == TaskFlowPhase.REWARD_READY) return false
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_TASK_LIMIT_PREFIX + item.type)) {
                logFarmTaskDecisionOnce(item, "今日已达该任务上限，跳过")
                return true
            }
            return false
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            if (Thread.currentThread().isInterrupted) {
                return true
            }
            if (mapPhase(item) == TaskFlowPhase.REWARD_READY) return false
            if (!executeTasks) return true
            val route = resolveFarmTaskClosureRoute(item)
            if (route is FarmTaskClosureRoute.OwnerBusiness) {
                logFarmTaskDecisionOnce(item, "由${route.ownerFlowName}业务链独立推进")
                return true
            }
            if ((item.type == "tab3_gyg" || route == FarmTaskClosureRoute.AiKitchenDraw) && enableChouchoule?.value != true) {
                logFarmTaskDecisionOnce(item, "抽抽乐未开启，跳过任务收敛检查")
                return true
            }
            return false
        }

        override fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>?): Boolean {
            val blacklisted = mapPhase(item) != TaskFlowPhase.REWARD_READY && super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)
            if (blacklisted) {
                logFarmTaskDecisionOnce(item, "已在黑名单中，跳过处理")
            }
            return blacklisted
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            return when (val route = resolveFarmTaskClosureRoute(item)) {
                is FarmTaskClosureRoute.DirectFinishTask ->
                    finishFarmFoodTask(item.id, item.title, route.sceneCode)

                is FarmTaskClosureRoute.OwnerBusiness -> TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CHILD_TASK_PENDING,
                    message = "由${route.ownerFlowName}业务链负责，等待后续尾刷确认",
                    rpc = "AntFarm.${route.ownerFlowName}",
                    detail = "taskId=${item.id} taskName=${item.title}",
                )

                FarmTaskClosureRoute.AiKitchenDraw -> {
                    val result = ChouChouLe().handleDailyDraw(source = "AIKitchen", maxDrawTimes = 1)
                    if (result.success && !result.progressChanged) {
                        TaskFlowActionResult.defer(
                            DeferredReason.PREREQUISITE_PENDING,
                            message = "大厨抽抽乐暂无可用抽奖机会，保留任务等待后续刷新",
                            refreshAfterAction = true,
                        )
                    } else {
                        result.copy(refreshAfterAction = true)
                    }
                }

                FarmTaskClosureRoute.LegacyDoFarmTask -> when (item.type) {
                    "VIDEO_TASK" -> handleVideoTask(item.type, item.title)
                    "ANSWER" -> completeFarmAnswerTask(item.title)
                    else -> {
                        val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
                        val gameAppId = descriptor.gameAppId.ifBlank {
                            item.raw?.optJSONObject("categorizationParamModel")?.optString("game_id").orEmpty()
                        }
                        if (taskSceneCode == "ANTFARM_FOOD_TASK" && item.raw?.optString("taskMode") == "VIEW" &&
                            GameCenterPlayRpcCall.resolveContract(item.raw) == null &&
                            descriptor.objects.none { GameCenterPlayRpcCall.nonDurationAction(it, gameAppId) != null }
                        ) {
                            return handleGeneralTask(item.type, item.title)
                                .copy(refreshAfterAction = true)
                        }
                        val game = GameTask.fromAppId(gameAppId)
                        if (game != null) {
                            return CoroutineUtils.runBlockingSafe {
                                NonDurationGameTask.advance(game, item.raw, detail = "scene=$taskSceneCode taskId=${item.id}",
                                    logger = { Log.farm(it) },
                                    confirmProgress = if (item.type == "AI_KITCHEN_GAME_MSQYJ") {
                                        {
                                            val response = query()
                                            if (!isQuerySuccess(response) || !isQueryComplete(response)) null
                                            else extractItems(response).firstOrNull { it.id == item.id && it.type == item.type }
                                                ?.let { it.status == TaskStatus.FINISHED.name || it.status == TaskStatus.RECEIVED.name }
                                        }
                                    } else null)
                            } ?: TaskFlowActionResult.failure(TaskRpcFailureType.RETRYABLE_RPC,
                                message = "游戏上报中断", rpc = "GameTask.reportDetailed")
                        }
                        val duration = GameCenterPlayRpcCall.resolveContract(item.raw)
                            ?: if (item.id == "AI_KITCHEN_GAME_MHXCZ")
                                GameCenterPlayRpcCall.Contract(gameAppId, 30, "myzy_mc_xjsrev75") else null
                        if (duration != null) {
                            val enter = GameCenterPlayRpcCall.enterGame(duration.gameAppId)
                            if (!enter.accepted) return TaskFlowActionResult.failure(enter.failureType,
                                message = "进入游戏失败", raw = enter.raw, rpc = "submitUserAction",
                                continueCurrentRoundOnFailure = true)
                            val reported = GameCenterPlayRpcCall.advanceDuration("$stateScope:duration:${item.id}", duration)
                            if (!reported.success) return reported
                            return handleGeneralTask(item.type, item.title, taskSceneCode = taskSceneCode)
                                .copy(refreshAfterAction = true)
                        }
                        handleGeneralTask(item.type, item.title, taskSceneCode = taskSceneCode)
                    }
                }
            }
        }

        override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            val field = if (mapPhase(previous) == TaskFlowPhase.REWARD_READY) "alreadyReceiveStageAwardCount" else "rightsTimes"
            val before = previous.raw?.optionalInt(field) ?: return false
            return (current.raw?.optionalInt(field) ?: return false) > before
        }

        override fun logInfo(message: String) {
            Log.farm(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        override fun blacklistKey(item: TaskFlowItem, action: TaskFlowAction): String {
            if (action != TaskFlowAction.RECEIVE || taskSceneCode != "ANTFARM_FOOD_TASK") {
                return super.blacklistKey(item, action)
            }
            return if ((item.limit ?: 0) > 1) "award:${item.id}:${item.current}" else "award:${item.id}"
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val task = requireNotNull(item.raw)
            if (taskSceneCode == "ANTFARM_FOOD_TASK") {
                val awardType = task.optString("awardType")
                if (awardType == "ALLPURPOSE") {
                    val amount = getMultiStageAccumulatedAward(task)
                    if (amount <= 0 || !prepareFarmAwardCapacity(amount, allowSnackExchange)) {
                        return TaskFlowActionResult.defer(DeferredReason.CAPACITY_LIMIT,
                            message = "饲料奖励容量不足或数量未确认", rpc = "receiveFarmTaskAward")
                    }
                } else if (awardType != "CUISINE") {
                    return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING,
                        message = "奖励类型尚无领取协议：$awardType", rpc = "receiveFarmTaskAward")
                }
                if (!farmTaskExecutionState.executedActionKeys.add(blacklistKey(item, TaskFlowAction.RECEIVE))) {
                    return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = false)
                }
                val response = JSONObject(AntFarmRpcCall.receiveFarmTaskAward(item.id, awardType))
                if (!ResChecker.checkRes(TAG, "领取庄园任务奖励失败:", response)) {
                    return buildFarmTaskFailureResult(response, item.id, item.title, "receiveAward", "receiveFarmTaskAward")
                }
                syncAnimalStatus(ownerFarmId)
                Log.farm("庄园任务奖励[${item.title}]已受理，刷新任务列表")
                return TaskFlowActionResult.success(progressChanged = false)
            }
            val count = if (taskSceneCode == "ANTFARM_AI_KITCHEN_TASK") task.getInt("canReceiveAwardCount")
                else getMultiStageAccumulatedAward(task)
            val response = JSONObject(AntFarmRpcCall.receiveTaskAwardAntFarm(taskSceneCode, item.id, count))
            if (!ResChecker.checkRes(TAG, response)) {
                return buildFarmTaskFailureResult(response, item.id, item.title, "receiveIngredient", "receiveTaskAwardAntFarm")
            }
            val received = response.optInt("incAwardCount")
            if (received > 0) Log.farm("领取小鸡大厨食材[${item.title}] $received 份")
            return TaskFlowActionResult.success(progressChanged = received > 0)
        }

        private fun logFarmTaskDecisionOnce(item: TaskFlowItem, reason: String) {
            val key = "${item.type.ifBlank { item.id }}:$reason"
            if (loggedTaskDecisionKeys.add(key)) {
                Log.farm("庄园饲料任务[${item.title}]$reason")
            }
        }
    }

    internal fun triggerFarmTaskIfNeeded(
        tc: TimeCounter,
        allowSnackExchange: Boolean = false,
        initialResponse: JSONObject? = null,
    ): TaskFlowRunResult {
        if (doFarmTask?.value != true) {
            return TaskFlowRunResult(completed = true, progressed = false, stopped = false, rounds = 0)
        }
        val result = doFarmTasks(allowSnackExchange, initialResponse)
        tc.countDebug("饲料任务")
        return result
    }

    /**
     * 多阶段任务专项循环处理器。
     * 策略：使用公共任务流单次推进后刷新；领奖保留饲料容量和游戏改分预留 guard。
     */
    internal suspend fun handleMultiStageTasksLoop(
        isManual: Boolean = false,
        allowSnackExchange: Boolean = false,
        initialResponse: JSONObject? = null,
    ): Boolean {
        if (!isManual && Status.hasFlagToday(StatusFlags.FLAG_FARM_MULTI_STAGE_TASK_FINISHED)) {
            return false
        }
        try {
            Log.record(TAG, "${if (isManual) "手动" else "自动"}多阶段任务补全循环开始...")
            return TaskFlowEngine(
                FarmMultiStageTaskFlowAdapter(isManual, allowSnackExchange), roundSleepMs = 680L, executionState = farmTaskExecutionState,
            ).run(initialResponse).progressed
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            Log.printStackTrace(TAG, "handleMultiStageTasksLoop 异常:", t)
        }
        return false
    }

    private inner class FarmMultiStageTaskFlowAdapter(
        private val isManual: Boolean,
        private val allowSnackExchange: Boolean,
    ) : TaskFlowAdapter {
        override val moduleName: String = farmTaskBlacklistModule
        override val flowName: String = "庄园多阶段任务"
        override val stateScope = "antFarm:ANTFARM_FOOD_TASK"

        override fun isQueryComplete(response: JSONObject): Boolean {
            val tasks = response.optJSONArray("farmTaskList") ?: return false
            return (0 until tasks.length()).all { index ->
                val task = tasks.optJSONObject(index) ?: return@all false
                task.optInt("rightsTimesLimit", 1) <= 1 ||
                    task.optString("taskId").isNotBlank() && task.optString("taskStatus").isNotBlank() &&
                    task.optInt("rightsTimes", -1) >= 0
            }
        }

        override fun query(): JSONObject {
            val response = AntFarmRpcCall.listFarmTask()
            if (response.isEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("resultDesc", "listFarmTask返回空")
            }
            return JSONObject(response)
        }

        override fun isQuerySuccess(response: JSONObject): Boolean {
            return ResChecker.checkRes(TAG, "查询庄园多阶段任务失败:", response)
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val farmTaskList = response.optJSONArray("farmTaskList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()

            for (i in 0 until farmTaskList.length()) {
                val task = farmTaskList.optJSONObject(i) ?: continue
                val limit = task.optInt("rightsTimesLimit", 1)
                val bizKey = task.optString("bizKey").trim()
                if (limit <= 1 && bizKey != "tab3_gyg") continue

                val taskId = task.optString("taskId").trim()
                val title = task.optString("title", bizKey.ifBlank { taskId }).trim()
                    .ifBlank { bizKey.ifBlank { taskId.ifBlank { "未知任务" } } }
                val status = task.optString("taskStatus")
                val rightsTimes = task.optInt("rightsTimes", 0)
                val accumulatedAward = getMultiStageAccumulatedAward(task)

                if (rightsTimes < limit || accumulatedAward > 0) {
                    val awardInfo = if (accumulatedAward > 0) ", 待领奖励: ${accumulatedAward}g" else ""
                    Log.record(TAG, "任务[$title] 进度: $rightsTimes/$limit$awardInfo")
                }

                items.add(
                    TaskFlowItem(
                        id = taskId.ifBlank { bizKey },
                        title = title,
                        status = status,
                        type = bizKey.ifBlank { taskId },
                        sceneCode = "ANTFARM_FOOD_TASK",
                        actionType = task.optString("actionType"),
                        blacklistKeys = listOf(bizKey, taskId).filter { it.isNotBlank() },
                        raw = task,
                        progress = task.optionalInt("alreadyReceiveStageAwardCount")?.toString().orEmpty(),
                        current = rightsTimes,
                        limit = limit
                    )
                )
            }

            // 空列表或全部终态不涉及容量和资源判断，无需再次同步鸡舍。
            if (items.any { mapPhase(it) != TaskFlowPhase.TERMINAL }) syncAnimalStatus(ownerFarmId)
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            val task = item.raw ?: return TaskFlowPhase.UNKNOWN
            val rightsTimes = task.optInt("rightsTimes", item.current ?: 0)
            val limit = task.optInt("rightsTimesLimit", item.limit ?: 1)
            val hasAward = item.status == TaskStatus.FINISHED.name || getMultiStageAccumulatedAward(task) > 0
            return when {
                hasAward && getMultiStageAccumulatedAward(task) > 0 -> TaskFlowPhase.REWARD_READY
                hasAward -> TaskFlowPhase.BUSINESS_ACTION
                item.type == "tab3_gyg" && item.status == TaskStatus.TODO.name ->
                    if (isManual || doFarmTask?.value == true) TaskFlowPhase.READY_TO_COMPLETE else TaskFlowPhase.BUSINESS_ACTION
                item.type == "tab3_gyg" && limit <= 1 -> TaskFlowPhase.TERMINAL
                rightsTimes < limit && (!isManual && doFarmTask?.value != true ||
                    resolveFarmTaskClosureRoute(item) is FarmTaskClosureRoute.OwnerBusiness) -> TaskFlowPhase.BUSINESS_ACTION
                rightsTimes < limit -> TaskFlowPhase.READY_TO_COMPLETE
                else -> TaskFlowPhase.TERMINAL
            }
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean =
            Thread.currentThread().isInterrupted || !isManual && doFarmTask?.value != true &&
                mapPhase(item) == TaskFlowPhase.BUSINESS_ACTION

        override fun shouldSkipByTodayState(item: TaskFlowItem): Boolean =
            mapPhase(item) != TaskFlowPhase.REWARD_READY &&
                Status.hasFlagToday(StatusFlags.FLAG_FARM_TASK_LIMIT_PREFIX + item.type)

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean = mapPhase(item) != TaskFlowPhase.TERMINAL

        override fun blacklistKey(item: TaskFlowItem, action: TaskFlowAction): String {
            if (action != TaskFlowAction.RECEIVE) return super.blacklistKey(item, action)
            if (item.raw?.optString("taskId").isNullOrBlank()) return ""
            return if ((item.limit ?: 0) > 1) "award:${item.id}:${item.current}" else "award:${item.id}"
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val task = item.raw ?: return missingMultiStageRawResult(item, "receive")
            val accumulatedAward = getMultiStageAccumulatedAward(task)
            if (accumulatedAward > 0 && !prepareFarmAwardCapacity(accumulatedAward, allowSnackExchange)) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CAPACITY_LIMIT,
                    message = "容量协调后仍不足，当前轮次暂不领取多阶段奖励",
                    rpc = "AntFarmRpcCall.receiveFarmTaskAward",
                    detail = "taskId=${item.id} taskName=${item.title} award=${accumulatedAward}",
                )
            }
            if (!canReceiveMultiStageAward(task)) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CAPACITY_LIMIT,
                    message = "容量不足，当前轮次暂不领取多阶段奖励",
                    rpc = "AntFarmRpcCall.receiveFarmTaskAward",
                    detail = "taskId=${item.id} taskName=${item.title}"
                )
            }

            val taskId = task.optString("taskId")
            if (taskId.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    message = "多阶段任务缺少taskId",
                    rpc = "AntFarmRpcCall.receiveFarmTaskAward",
                    detail = "taskName=${item.title}"
                )
            }
            if (!farmTaskExecutionState.executedActionKeys.add(blacklistKey(item, TaskFlowAction.RECEIVE))) {
                return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = false)
            }
            val before = foodStock
            val receiveRes = JSONObject(AntFarmRpcCall.receiveFarmTaskAward(taskId))
            return if (ResChecker.checkRes(TAG, receiveRes)) {
                val stock = syncAnimalStatus(ownerFarmId)?.optJSONObject("subFarmVO")?.optInt("foodStock", -1)
                val gained = if (stock != null && stock > before) stock - before else 0
                if (gained > 0) Log.farm("领取多阶段奖励[${item.title}] 🍪${gained}g (当前饲料: ${foodStock}g)")
                TaskFlowActionResult.success(progressChanged = gained > 0)
            } else {
                buildFarmTaskFailureResult(
                    receiveRes,
                    taskId,
                    item.title,
                    "receiveMultiStageAward",
                    "AntFarmRpcCall.receiveFarmTaskAward"
                )
            }
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            return handleGeneralTask(item.type, item.title, silent = true)
        }

        override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            val field = if (mapPhase(previous) == TaskFlowPhase.REWARD_READY) "alreadyReceiveStageAwardCount" else "rightsTimes"
            val before = previous.raw?.optionalInt(field) ?: return false
            return (current.raw?.optionalInt(field) ?: return false) > before
        }

        override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
            if (!isManual && snapshot.totalTasks > 0) {
                Status.setFlagToday(StatusFlags.FLAG_FARM_MULTI_STAGE_TASK_FINISHED)
            }
        }

        override fun logInfo(message: String) {
            Log.farm(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun canReceiveMultiStageAward(task: JSONObject): Boolean {
            val award = getMultiStageAccumulatedAward(task)
            if (award <= 0 || foodStockLimit - foodStock < award) {
                return false
            }
            return task.optString("taskStatus") == TaskStatus.FINISHED.name ||
                getMultiStageAccumulatedAward(task) > 0
        }

        private fun missingMultiStageRawResult(item: TaskFlowItem, action: String): TaskFlowActionResult {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少多阶段任务原始数据",
                rpc = "FarmMultiStageTaskFlowAdapter.$action",
                detail = "taskId=${item.id} taskName=${item.title} status=${item.status}"
            )
        }
    }

    private fun getMultiStageAccumulatedAward(task: JSONObject): Int {
        val currentTotalAward = task.optInt("awardCount", 0)
        val alreadyReceived = task.optInt("alreadyReceiveStageAwardCount", 0)
        return (currentTotalAward - alreadyReceived).coerceAtLeast(0)
    }

    private fun syncFarmAnswerTaskState(bizKey: String, taskStatus: String) {
        if (bizKey != "ANSWER") {
            return
        }
        if (taskStatus != TaskStatus.FINISHED.name && taskStatus != TaskStatus.RECEIVED.name) {
            return
        }
        if (!Status.hasFlagToday(StatusFlags.FLAG_FARM_QUESTION_ANSWERED)) {
            Status.setFlagToday(StatusFlags.FLAG_FARM_QUESTION_ANSWERED)
        }
        if (!Status.hasFlagToday(StatusFlags.FLAG_FARM_QUESTION_CACHE)) {
            Log.farm("答题已完成，尝试预取明日答案...")
            answerQuestion("100")
        }
    }

    private fun completeFarmAnswerTask(title: String): TaskFlowActionResult {
        if (!Status.hasFlagToday(StatusFlags.FLAG_FARM_QUESTION_CACHE)) {
            answerQuestion("100")
        }
        return if (Status.hasFlagToday(StatusFlags.FLAG_FARM_QUESTION_ANSWERED)) {
            TaskFlowActionResult.success()
        } else {
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "答题任务未确认完成",
                rpc = "DadaDailyRpcCall.home/submit",
                detail = "taskName=$title"
            )
        }
    }

    // 抽取视频处理逻辑，避免嵌套过深
    private fun handleVideoTask(bizKey: String, title: String): TaskFlowActionResult {
        val res = AntFarmRpcCall.queryTabVideoUrl()
        if (res.isEmpty()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "queryTabVideoUrl返回空",
                rpc = "AntFarmRpcCall.queryTabVideoUrl",
                detail = "taskId=$bizKey taskName=$title",
                continueCurrentRoundOnFailure = true
            )
        }
        val jo = JSONObject(res)
        if (!ResChecker.checkRes(TAG, jo)) {
            return buildFarmTaskFailureResult(jo, bizKey, title, "queryVideo", "AntFarmRpcCall.queryTabVideoUrl")
        }

        val videoUrl = jo.optString("videoUrl")
        val contentIdStart = videoUrl.indexOf("&contentId=")
        val referStart = videoUrl.indexOf("&refer", startIndex = (contentIdStart + 1).coerceAtLeast(0))
        if (contentIdStart < 0 || referStart <= contentIdStart) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "解析视频ID失败",
                rpc = "AntFarmRpcCall.queryTabVideoUrl",
                raw = jo.toString(),
                detail = "taskId=$bizKey taskName=$title"
            )
        }

        val contentId = videoUrl.substring(contentIdStart + 11, referStart)
        val deliverJo = JSONObject(AntFarmRpcCall.videoDeliverModule(contentId))
        if (!ResChecker.checkRes(TAG, deliverJo)) {
            return buildFarmTaskFailureResult(deliverJo, bizKey, title, "videoDeliver", "AntFarmRpcCall.videoDeliverModule")
        }

        val triggerJo = JSONObject(AntFarmRpcCall.videoTrigger(contentId))
        if (!ResChecker.checkRes(TAG, triggerJo)) {
            return buildFarmTaskFailureResult(triggerJo, bizKey, title, "videoTrigger", "AntFarmRpcCall.videoTrigger")
        }

        Log.farm("庄园视频任务确认成功🧾[$title]")
        return TaskFlowActionResult.success()
    }

    private fun isFarmTaskQuotaReachedResponse(jo: JSONObject): Boolean {
        val resultCode = jo.optString("resultCode").ifBlank { jo.optString("code") }
        return resultCode == "309"
    }

    internal fun extractFarmRpcErrorCode(jo: JSONObject): String {
        return jo.optString("resultCode")
            .ifBlank { jo.optString("errorCode") }
            .ifBlank { jo.optString("error") }
            .ifBlank { jo.optString("code") }
            .ifBlank { jo.optString("resultStatus") }
    }

    internal fun extractFarmRpcMessage(jo: JSONObject): String {
        return jo.optString("memo")
            .ifBlank { jo.optString("resultDesc") }
            .ifBlank { jo.optString("resultView") }
            .ifBlank { jo.optString("desc") }
            .ifBlank { jo.optString("errorMsg") }
            .ifBlank { jo.optString("errorMessage") }
            .ifBlank { jo.optString("resultMsg") }
            .ifBlank { jo.optString("message") }
            .ifBlank { jo.toString() }
    }

    internal fun classifyFarmRpcFailure(jo: JSONObject): TaskRpcFailureType {
        val code = extractFarmRpcErrorCode(jo)
        return when {
            code == "331" ||
                code == "1009" ||
                isFarmTaskQuotaReachedResponse(jo) ||
                code == "CAMP_TRIGGER_ERROR" ||
                code == "DRAW_MACHINE07" ->
                TaskRpcFailureType.BUSINESS_LIMIT

            code == "400000040" ->
                TaskRpcFailureType.NON_RETRYABLE_INVALID

            code in setOf("20020012", "TASK_ID_INVALID", "ILLEGAL_ARGUMENT", "PROMISE_TEMPLATE_NOT_EXIST") ->
                TaskRpcFailureType.NON_RETRYABLE_INVALID

            code in setOf("3000", "REMOTE_INVOKE_EXCEPTION", "OP_REPEAT_CHECK") ||
                isFarmMarkedRetryable(jo) ->
                TaskRpcFailureType.RETRYABLE_RPC

            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
        }
    }

    internal fun farmHighRiskDecision(failureType: TaskRpcFailureType): String {
        return when (failureType) {
            TaskRpcFailureType.TERMINAL_DONE -> "MARK_HANDLED"
            TaskRpcFailureType.RETRYABLE_RPC -> "RETRY_LATER"
            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW -> "LOG_REVIEW"
            else -> "STOP_CURRENT"
        }
    }

    internal fun formatFarmHighRiskFailure(
        action: String,
        jo: JSONObject,
        failureType: TaskRpcFailureType = classifyFarmRpcFailure(jo)
    ): String {
        return "rpc=$action, code=${extractFarmRpcErrorCode(jo).ifBlank { "<blank>" }}, " +
            "message=${extractFarmRpcMessage(jo).ifBlank { "<blank>" }}, " +
            "classification=${failureType.name}, decision=${farmHighRiskDecision(failureType)}, raw=$jo"
    }

    private fun isFarmMarkedRetryable(jo: JSONObject): Boolean {
        return listOf("retryable", "retriable", "canRetry").any { key ->
            jo.has(key) && jo.optBoolean(key, false)
        }
    }

    internal fun buildFarmTaskFailureResult(
        jo: JSONObject,
        taskId: String,
        title: String,
        action: String,
        rpc: String
    ): TaskFlowActionResult {
        val failureType = classifyFarmRpcFailure(jo)
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = extractFarmRpcErrorCode(jo),
            message = extractFarmRpcMessage(jo),
            rpc = rpc,
            raw = jo.toString(),
            detail = "taskId=$taskId taskName=$title action=$action",
            continueCurrentRoundOnFailure = true
        )
    }

    // 抽取通用任务处理逻辑
    private fun handleGeneralTask(
        bizKey: String,
        title: String,
        silent: Boolean = false,
        taskSceneCode: String? = null,
    ): TaskFlowActionResult {
        val result = AntFarmRpcCall.doFarmTask(bizKey, taskSceneCode = taskSceneCode,
            source = if (taskSceneCode == "ANTFARM_AI_KITCHEN_TASK") "aikitchen_daily" else "H5")
        if (result.isEmpty()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "doFarmTask返回空",
                rpc = "AntFarmRpcCall.doFarmTask",
                detail = "taskId=$bizKey taskName=$title",
                continueCurrentRoundOnFailure = true
            )
        }

        val jo = JSONObject(result)
        if (isFarmTaskQuotaReachedResponse(jo)) {
            Status.setFlagToday(StatusFlags.FLAG_FARM_TASK_LIMIT_PREFIX + bizKey)
            Log.farm("庄园任务[$title]已达上限")
            return buildFarmTaskFailureResult(jo, bizKey, title, "doFarmTask", "AntFarmRpcCall.doFarmTask")
        }

        if (ResChecker.checkRes(TAG, jo)) {
            if (!silent) Log.farm("庄园任务已提交🧾[$title]")
            return TaskFlowActionResult.success(progressChanged = false)
        } else {
            val failure = buildFarmTaskFailureResult(jo, bizKey, title, "doFarmTask", "AntFarmRpcCall.doFarmTask")
            Log.error(TAG, "庄园任务[$title]失败: $failure")
            return failure
        }
    }

    /**
     * 在领取饲料前只执行用户已开启且服务端状态允许的消耗动作。
     * 不强制投喂、不丢弃奖励；无法腾出最小奖励空间时由领奖流程延期处理。
     */
    internal fun prepareFarmAwardCapacity(
        requiredFoodSpace: Int = 90,
        allowSnackExchange: Boolean = false,
        sleepPreparation: Boolean = false,
        remainingAwards: List<JSONObject> = emptyList(),
    ): Boolean {
        val requiredSpace = requiredFoodSpace.coerceAtLeast(1)
        if (ownerFarmId.isNullOrBlank()) {
            return false
        }
        val status = syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL") ?: return false
        if (!ResChecker.checkRes(TAG, status)) return false
        val stock = status.optJSONObject("subFarmVO")?.optInt("foodStock", -1) ?: -1
        if (stock < 0) {
            Log.farm("饲料库存回查未返回有效数量，本次不领取")
            return false
        }
        parseSyncAnimalStatusResponse(status)
        if (foodStockLimit - stock >= requiredSpace) {
            return true
        }

        if (!allowSnackExchange || (snackExchangeTiming?.value == 1 && !sleepPreparation) ||
            useFeedToMakeSnack?.value != true || requiredSpace > foodStockLimit ||
            "makeSnack" in farmTaskExecutionState.executedActionKeys ||
            "makeSnack" in farmAwardNoProgressIds || TaskBlacklist.isTaskInBlacklist(farmTaskBlacklistModule, "makeSnack")) return false
        try {
            val userId = UserMap.currentUid
            val home = JSONObject(AntFarmRpcCall.enterFarm(userId, userId))
            check(ResChecker.checkRes(TAG, "面包机活动查询失败:", home)) { "面包机活动查询失败 raw=$home" }
            val machine = home.optJSONObject("dynamicGlobalConfig")?.optJSONObject("snackMachineInfo")
            if (machine?.optBoolean("enabled") != true) {
                farmAwardNoProgressIds.add("makeSnack")
                Log.farm("面包机活动未开放，本轮停止兑换，等待正常消费饲料后补领")
                return false
            }
            val cost = machine.optInt("costFood", 0)
            check(cost > 0) { "面包机未返回有效饲料用量" }
            val farm = home.getJSONObject("farmVO")
            parseSyncAnimalStatusResponse(farm)
            foodStock = farm.getInt("foodStock")
            foodStockLimit = farm.getInt("foodStockLimit")
            if (snackExchangeTiming?.value == 1) {
                if (!sleepPreparation || !isOwnerAnimalSleeping()) {
                    Log.farm("小鸡尚未确认睡眠，本轮不兑换面包")
                    return false
                }
            } else if (ownerAnimal.animalFeedStatus !in setOf(AnimalFeedStatus.HUNGRY.name, AnimalFeedStatus.EATING.name)) {
                Log.farm("小鸡状态未确认清醒，本轮不兑换面包，保留待领饲料奖励")
                return false
            }
            val missing = requiredSpace - (foodStockLimit - foodStock)
            if (missing <= 0) return true
            val animals = farm.getJSONObject("subFarmVO").getJSONArray("animals")
            val hireCount = if (shouldHireAnimalNow()) (3 - animals.length()).coerceAtLeast(0) else 0
            val reserved = requiredFarmFoodReserve(hireCount)
            val maxSpace = foodStockLimit - foodStock + ((foodStock - reserved).coerceAtLeast(0L) / cost) * cost
            if (requiredSpace > maxSpace) {
                Log.farm("需保留${reserved}g配置预留及雇佣用量，本轮无法腾出${requiredSpace}g奖励空间")
                return false
            }
            // 只为本批已完成、按当前预算能完整领取的奖励腾位。
            var plannedSpace = requiredSpace
            for (award in remainingAwards) {
                val grams = award.optInt("awardCount")
                if (grams > 0 && grams <= maxSpace - plannedSpace) plannedSpace += grams
            }
            val count = (missing.toLong() + plannedSpace - requiredSpace + cost - 1) / cost
            TaskExecutionReport.current()?.ensureCurrent()
            if (ApplicationHookConstants.isOffline()) return false
            val before = foodStock
            farmTaskExecutionState.executedActionKeys.add("makeSnack")
            val result = JSONObject(AntFarmRpcCall.makeSnack(count.toInt()))
            if (!ResChecker.checkRes(TAG, "制作面包失败:", result)) {
                if (!ApplicationHookConstants.isOffline() && classifyFarmRpcFailure(result) == TaskRpcFailureType.NON_RETRYABLE_INVALID) {
                    TaskExecutionReport.current()?.ensureCurrent()
                    TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, "makeSnack", "面包兑换")
                }
                error("制作面包失败 raw=$result")
            }
            check(result.optInt("snackCount", -1) == count.toInt() &&
                result.optInt("foodStock", -1).toLong() == before - count * cost) {
                "制作面包数量或饲料扣除未确认 raw=$result"
            }
            foodStock = result.getInt("foodStock")
            specialFoodCuisineSnapshot = null
            Log.farm("制作面包🍞[${result.optString("snackName", "面包")}x$count] 消耗${count * cost}g饲料，剩余${foodStock}g")
            return foodStockLimit - foodStock >= requiredSpace
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "面包兑换失败:", t)
            farmAwardNoProgressIds.add("makeSnack")
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent()
                TaskExecutionReport.current()?.recordException()
            }
            return false
        }
    }

    private fun confirmFarmTaskAwardProgress(
        before: JSONObject,
        taskId: String,
    ): Boolean {
        val response = AntFarmRpcCall.listFarmTask()
        if (response.isEmpty()) {
            Log.farm("庄园任务奖励[$taskId]领取后刷新为空")
            return false
        }
        val refreshed = JSONObject(response)
        if (!ResChecker.checkRes(TAG, "庄园任务奖励领取后刷新失败:", refreshed)) {
            return false
        }
        val after =
            refreshed
                .optJSONArray("farmTaskList")
                ?.let { tasks ->
                    (0..<tasks.length())
                        .asSequence()
                        .mapNotNull { index -> tasks.optJSONObject(index) }
                        .firstOrNull { it.optString("taskId") == taskId }
                }
                ?: return false
        if (after.optString("taskStatus") == TaskStatus.RECEIVED.name) {
            return true
        }
        val beforeStageAwardCount = before.optionalInt("alreadyReceiveStageAwardCount")
        val afterStageAwardCount = after.optionalInt("alreadyReceiveStageAwardCount")
        return beforeStageAwardCount != null &&
            afterStageAwardCount != null &&
            afterStageAwardCount > beforeStageAwardCount
    }

    private fun JSONObject.optionalInt(key: String): Int? =
        optInt(key).takeIf { has(key) && !isNull(key) }

    private fun receiveCuisineAwards(
        cuisineTasks: List<JSONObject>,
        identity: AccountSessionIdentity,
        blacklist: Set<String>,
    ): Boolean {
        var progressed = false
        for (task in cuisineTasks) {
            val taskId = task.optString("taskId").trim()
            val awardKey = if (task.optInt("rightsTimesLimit") > 1) "award:$taskId:${task.optInt("rightsTimes")}" else "award:$taskId"
            if (taskId.isBlank() || awardKey in blacklist) continue
            if (ApplicationHookConstants.isOffline()) break
            TaskExecutionReport.current()?.ensureCurrent(identity.userId)
            if (!farmTaskExecutionState.executedActionKeys.add(awardKey)) continue
            val taskTitle = task.optString("title", "未知任务")
            try {
                val response = JSONObject(AntFarmRpcCall.receiveFarmTaskAward(taskId, "CUISINE"))
                if (ResChecker.checkRes(TAG, "领取庄园美食奖励失败:", response)) {
                    if (confirmFarmTaskAwardProgress(task, taskId)) {
                        Log.farm("收取庄园美食奖励[$taskTitle]已确认")
                        progressed = true
                        continue
                    }
                    Log.error(TAG, "美食奖励[$taskTitle]本轮未确认到账")
                } else {
                    val failure = classifyFarmRpcFailure(response)
                    if (failure == TaskRpcFailureType.TERMINAL_DONE || failure == TaskRpcFailureType.BUSINESS_LIMIT) continue
                    if (failure != TaskRpcFailureType.RETRYABLE_RPC && !ApplicationHookConstants.isOffline()) {
                        AccountSessionCoordinator.withCurrentSession(identity) {
                            TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, awardKey, taskTitle)
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException || e is InterruptedException) throw e
                Log.printStackTrace(TAG, "领取庄园美食奖励失败[$taskId]", e)
            }
            if (ApplicationHookConstants.isOffline()) break
            TaskExecutionReport.current()?.ensureCurrent(identity.userId)
            TaskExecutionReport.current()?.recordException()
        }
        return progressed
    }

    internal suspend fun receiveFarmAwards(
        allowSnackExchange: Boolean = false,
        sleepPreparation: Boolean = false,
        includeKitchen: Boolean = true,
        onUnchangedList: ((JSONObject) -> Unit)? = null,
    ): Boolean {
        val session = AccountSessionCoordinator.currentSession() ?: return false
        val identity = AccountSessionIdentity(session.userId, session.sessionEpoch)
        var progressed = false
        try {
            if (includeKitchen) {
                val kitchenTasks = TaskFlowEngine(FarmDailyTaskFlowAdapter("ANTFARM_AI_KITCHEN_TASK", executeTasks = false),
                    roundSleepMs = 0L, executionState = farmTaskExecutionState).run()
                progressed = kitchenTasks.progressed
                if (kitchenTasks.interrupted) return progressed
            }
            var doubleCheck: Boolean
            do {
                if (ApplicationHookConstants.isOffline()) return progressed
                unreceiveTaskAward = 0
                doubleCheck = false
                val response = AntFarmRpcCall.listFarmTask()
                if (ApplicationHookConstants.isOffline()) return progressed
                if (response.isEmpty()) {
                    Log.error(TAG, "receiveFarmAwards: 收到空响应，停止本次领奖")
                    TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                    TaskExecutionReport.current()?.recordException()
                    return progressed
                }
                val jo = JSONObject(response)
                if (ResChecker.checkRes(TAG, "查询庄园任务失败:", jo)) {
                    val farmTaskList = jo.getJSONArray("farmTaskList")
                    val signList = jo.optJSONObject("signList")
                    if (signList != null && !Status.hasFlagToday(StatusFlags.FLAG_FARM_SIGNED)) {
                        syncAnimalStatus(ownerFarmId)
                        val entries = signList.optJSONArray("signList")
                        val currentSignKey = signList.optString("currentSignKey")
                        val entry = entries?.let { list ->
                            (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                                .firstOrNull { it.optString("signKey") == currentSignKey }
                        }
                        val awardCount = entry?.optString("awardCount")?.toIntOrNull()
                        val closing = java.time.LocalTime.now(java.time.ZoneId.of("Asia/Shanghai")) >= java.time.LocalTime.of(23, 30)
                        val closingFlag = StatusFlags.FLAG_FARM_SIGNED + "::closingAttempt"
                        val space = foodStockLimit - foodStock
                        when {
                            entry?.optBoolean("signed") == true -> Status.setFlagToday(StatusFlags.FLAG_FARM_SIGNED)
                            "sign" in farmAwardNoProgressIds -> Unit
                            awardCount != null && awardCount > 0 &&
                                (space >= awardCount || prepareFarmAwardCapacity(awardCount, allowSnackExchange, sleepPreparation)) -> {
                                if (farmSign(signList)) {
                                    progressed = true
                                    doubleCheck = true
                                } else farmAwardNoProgressIds.add("sign")
                            }
                            closing && !Status.hasFlagToday(closingFlag) -> {
                                Status.setFlagToday(closingFlag)
                                if (farmSign(signList)) {
                                    progressed = true
                                    doubleCheck = true
                                } else farmAwardNoProgressIds.add("sign")
                            }
                            !closing -> {
                                deferFarmWork("awards", farmTimeToday(23, 30))
                                Log.farm("庄园签到空间不足或奖励数量未确认，保留待办")
                            }
                        }
                    }

                    val blacklist = TaskBlacklist.getBlacklist(farmTaskBlacklistModule)
                    val cuisineTasks = mutableListOf<JSONObject>()
                    val pendingFood = linkedMapOf<String, JSONObject>()
                    for (i in 0..<farmTaskList.length()) {
                        val task = farmTaskList.getJSONObject(i)
                        if (TaskStatus.FINISHED.name != task.optString("taskStatus")) {
                            continue
                        }
                        when (task.optString("awardType")) {
                            "ALLPURPOSE" -> {
                                val taskId = task.optString("taskId").trim()
                                if (taskId.isBlank()) {
                                    Log.error(TAG, "庄园饲料奖励缺少taskId，保留后续人工核查")
                                } else {
                                    val awardKey = if (task.optInt("rightsTimesLimit") > 1) "award:$taskId:${task.optInt("rightsTimes")}" else "award:$taskId"
                                    if (awardKey !in farmTaskExecutionState.executedActionKeys && awardKey !in blacklist) {
                                        pendingFood.getOrPut(awardKey) { task }
                                    }
                                }
                            }
                            "CUISINE" -> cuisineTasks.add(task)
                            else -> {
                                Log.farm("庄园任务奖励[${task.optString("title", "未知任务")}]awardType未验证，保留后续领取")
                            }
                        }
                    }

                    if (receiveCuisineAwards(cuisineTasks, identity, blacklist)) {
                        progressed = true
                        doubleCheck = true
                    }

                    // 领取前先同步一次食槽状态，避免边界误差
                    syncAnimalStatus(ownerFarmId)
                    val currentFoodStockLeft = foodStockLimit - foodStock
                    val unreceivedTasks = pendingFood.values.toMutableList()
                    val isAscending = currentFoodStockLeft < 90
                    if (isAscending) {
                        unreceivedTasks.sortBy { it.optInt("awardCount", 0) }
                    } else {
                        unreceivedTasks.sortByDescending { it.optInt("awardCount", 0) }
                    }

                    var lastSkippedAwardCount = -1
                    for ((index, task) in unreceivedTasks.withIndex()) {
                        val awardCount = task.optInt("awardCount", 0)
                        val taskTitle = task.optString("title", "未知任务")
                        val taskId = task.optString("taskId").trim()
                        val awardType = task.optString("awardType")

                        if (awardCount > 0 && awardCount > foodStockLimit - foodStock && allowSnackExchange &&
                            "makeSnack" !in farmTaskExecutionState.executedActionKeys
                        ) {
                            prepareFarmAwardCapacity(
                                awardCount, allowSnackExchange, sleepPreparation,
                                remainingAwards = unreceivedTasks.subList(index + 1, unreceivedTasks.size),
                            )
                        }
                        val foodStockLeft = foodStockLimit - foodStock
                        if (awardCount <= 0 || awardCount > foodStockLeft) {
                            if (awardCount != lastSkippedAwardCount) {
                                Log.farm("任务[$taskTitle]奖励${awardCount}g，剩余空间${foodStockLeft}g，保留待领")
                                lastSkippedAwardCount = awardCount
                            }
                            unreceiveTaskAward++
                            continue
                        }


                        if (ApplicationHookConstants.isOffline()) return progressed
                        TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                        val beforeFoodStock = foodStock
                        val awardKey = if (task.optInt("rightsTimesLimit") > 1) "award:$taskId:${task.optInt("rightsTimes")}" else "award:$taskId"
                        if (!farmTaskExecutionState.executedActionKeys.add(awardKey)) continue
                        val receiveTaskAwardjo = try {
                            JSONObject(AntFarmRpcCall.receiveFarmTaskAward(taskId, awardType))
                        } catch (e: Exception) {
                            if (e is CancellationException || e is InterruptedException) throw e
                            if (ApplicationHookConstants.isOffline()) return progressed
                            TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                            TaskExecutionReport.current()?.recordException()
                            Log.printStackTrace(TAG, "领取庄园任务奖励失败[$taskTitle]", e)
                            unreceiveTaskAward++
                            continue
                        }
                        if (ResChecker.checkRes(TAG, "领取庄园任务奖励失败:", receiveTaskAwardjo)) {
                            syncAnimalStatus(ownerFarmId)
                            val receivedFood = (foodStock - beforeFoodStock).coerceAtLeast(0)
                            if (receivedFood == 0 && !confirmFarmTaskAwardProgress(task, taskId)) {
                                if (ApplicationHookConstants.isOffline()) return progressed
                                TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                                TaskExecutionReport.current()?.recordException()
                                Log.error(TAG, "庄园饲料奖励[$taskTitle]本轮未确认到账")
                                unreceiveTaskAward++
                                continue
                            }
                            progressed = true
                            Log.farm("庄园任务奖励[$taskTitle]领取已确认，饲料增加${receivedFood}g (剩余容量: ${foodStockLimit - foodStock}g)")
                            val nextFoodStockLeft = foodStockLimit - foodStock
                            if (!isAscending && nextFoodStockLeft < 90) {
                                Log.farm("剩余空间跌至 ${nextFoodStockLeft}g，切换为从小到大领取策略")
                                doubleCheck = true
                                break
                            }
                            doubleCheck = true
                            if (unreceiveTaskAward > 0) unreceiveTaskAward--
                        }
                        else {
                            if (ApplicationHookConstants.isOffline()) return progressed
                            val failureType = classifyFarmRpcFailure(receiveTaskAwardjo)
                            TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                            val resultCode = extractFarmRpcErrorCode(receiveTaskAwardjo)
                            val memo = extractFarmRpcMessage(receiveTaskAwardjo)
                            val detail = "module=$farmTaskBlacklistModule taskId=$taskId taskName=$taskTitle " +
                                "action=receiveAward rpc=AntFarmRpcCall.receiveFarmTaskAward " +
                                "code=${resultCode.ifBlank { "UNKNOWN" }} msg=$memo"
                            when (failureType) {
                                TaskRpcFailureType.TERMINAL_DONE -> {
                                    Log.farm("庄园任务[$taskTitle] classification=TERMINAL_DONE decision=MARK_HANDLED $detail")
                                    progressed = true
                                    doubleCheck = true
                                    if (unreceiveTaskAward > 0) unreceiveTaskAward--
                                }
                                TaskRpcFailureType.BUSINESS_LIMIT -> {
                                    Log.farm("庄园任务[$taskTitle] classification=BUSINESS_LIMIT decision=STOP_TODAY_OR_CURRENT_CHAIN $detail")
                                    unreceiveTaskAward++
                                }
                                else -> {
                                    if (failureType != TaskRpcFailureType.RETRYABLE_RPC) {
                                        AccountSessionCoordinator.withCurrentSession(identity) {
                                            TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, awardKey, taskTitle)
                                        }
                                    }
                                    TaskExecutionReport.current()?.recordException()
                                    Log.error(TAG, "庄园任务[$taskTitle] classification=$failureType $detail")
                                    unreceiveTaskAward++
                                }
                            }
                        }
                    }
                    if (onUnchangedList != null && !doubleCheck && cuisineTasks.isEmpty() && unreceivedTasks.isEmpty() &&
                        (signList == null || Status.hasFlagToday(StatusFlags.FLAG_FARM_SIGNED))
                    ) {
                        TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                        onUnchangedList(jo)
                    }
                } else {
                    if (!ApplicationHookConstants.isOffline()) TaskExecutionReport.current()?.recordException()
                    return progressed
                }
            } while (doubleCheck)
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent(identity.userId)
                TaskExecutionReport.current()?.recordException()
            }
            Log.printStackTrace(TAG, "receiveFarmAwards 错误:", e)
        }
        return progressed
    }

    private fun farmSign(signList: JSONObject): Boolean {
        try {
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_SIGNED)) return false
            val jaFarmSignList = signList.getJSONArray("signList")?: return false
            val currentSignKey = signList.getString("currentSignKey")
            for (i in 0..<jaFarmSignList.length()) {
                val jo = jaFarmSignList.getJSONObject(i)
                val signKey = jo.getString("signKey")
                val signed = jo.getBoolean("signed")
                val awardCount = jo.optString("awardCount", "180")
                val currentContinuousCount = jo.getInt("currentContinuousCount")
                if (currentSignKey == signKey) {
                    if (!signed) {
                        val signResponse = AntFarmRpcCall.sign()
                        if (ResChecker.checkRes(TAG, signResponse)) {
                            val beforeStock = foodStock
                            val verify = JSONObject(AntFarmRpcCall.listFarmTask()).optJSONObject("signList")
                            val entries = verify?.optJSONArray("signList")
                            val confirmed = entries != null && (0 until entries.length()).any { index ->
                                val item = entries.optJSONObject(index)
                                item?.optString("signKey") == currentSignKey && item.optBoolean("signed")
                            }
                            if (!confirmed) {
                                Log.farm("庄园签到响应成功但状态未确认，保留待办")
                                return false
                            }
                            syncAnimalStatus(ownerFarmId)
                            val received = (foodStock - beforeStock).coerceAtLeast(0)
                            val loss = awardCount.toIntOrNull()?.let { (it - received).coerceAtLeast(0) }
                            Log.farm("庄园签到📅库存增加${received}g，未入袋${loss ?: "未知"}g，签到天数${currentContinuousCount}")
                            Status.setFlagToday(StatusFlags.FLAG_FARM_SIGNED)
                            return true
                        } else {
                            Log.farm("签到失败")
                            return false
                        }
                    } else {
                        Log.farm("今日已经签到了")
                        Status.setFlagToday(StatusFlags.FLAG_FARM_SIGNED)
                        return false
                    }
                }
            }
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "庄园签到 JSON解析错误:", e)
        }
        return false
    }

    /**
     * 喂鸡
     *
     * @param farmId 庄园ID
     * @return true: 喂鸡成功，false: 喂鸡失败
     */
    private fun feedAnimal(farmId: String?): Boolean {
        try {
            if (!ensureOwnerAnimalAtHome("投喂小鸡")) {
                return false
            }

            // 检查小鸡是否在睡觉，如果在睡觉则直接返回
            if (AnimalFeedStatus.SLEEPY.name == ownerAnimal.animalFeedStatus) {
                Log.farm("投喂小鸡🥣[小鸡正在睡觉中，跳过投喂]")
                return false
            }


            // 检查小鸡是否正在吃饭，如果在吃饭则直接返回
            // EATING: 小鸡正在进食状态，此时不能重复投喂，会返回"不要着急，还没吃完呢"错误
            if (AnimalFeedStatus.EATING.name == ownerAnimal.animalFeedStatus) {
                Log.farm("投喂小鸡🥣[小鸡正在吃饭中，跳过投喂]")
                return false
            }

            if (foodStock < 180) {
                Log.farm("喂鸡饲料不足，停止本次投喂尝试")
                return false // 明确返回 false
            } else {
                val jo = JSONObject(AntFarmRpcCall.feedAnimal(farmId))
                if (ResChecker.checkRes(TAG, jo)) {
                    // 安全获取foodStock字段，如果不存在则显示未知
                    val remainingFood = jo.optInt("foodStock", 0).coerceAtLeast(0)
                    Log.farm("${UserMap.getCurrentMaskName()}投喂小鸡🥣[180g]#剩余饲料${remainingFood}g")

                    val timeSendBackValue = timeSendBack?.value ?: 0
                    var timeSendBackAnimal = 0
                    if (timeSendBackValue >= 10) {
                        timeSendBackAnimal = timeSendBackValue
                    }
                    if (sendBackAnimal?.value == true && timeSendBackAnimal > 0) {
                        try {
                            val taskId = "KC|$ownerFarmId"
                            val sendBackAt = System.currentTimeMillis() + timeSendBackAnimal * 60 * 1000L
                            val kcTime = TimeUtil.getCommonDate(sendBackAt)
                            scheduleFarmChildTask(taskId, "KC", sendBackAt)
                            Log.farm(UserMap.getCurrentMaskName() + "${timeSendBackAnimal}分钟后${kcTime}蹲点赶小鸡")

                        } catch (e: Exception) {
                            Log.printStackTrace(TAG, "创建蹲点赶鸡失败: ${e.message}", e)
                        }
                    }
                    return true
                } else {
                    val classification = classifyFarmRpcFailure(jo)
                    val detail = formatFarmHighRiskFailure("feedAnimal", jo, classification)
                    if (classification == TaskRpcFailureType.TERMINAL_DONE ||
                        classification == TaskRpcFailureType.BUSINESS_LIMIT
                    ) {
                        Log.farm("投喂小鸡🥣[$detail]")
                    } else {
                        Log.farm("投喂小鸡失败: $detail")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "feedAnimal err:", t)
        }
        return false
    }

    /**
     * 加载持有道具信息
     */
    private fun listFarmTool(onFailure: ((TaskFlowActionResult) -> Unit)? = null): List<FarmTool>? {
        try {
            var jo = JSONObject(AntFarmRpcCall.listFarmTool())
            if (ResChecker.checkRes(TAG, jo)) {
                val jaToolList = jo.getJSONArray("toolList")
                val tempList = mutableListOf<FarmTool>()
                for (i in 0..<jaToolList.length()) {
                    jo = jaToolList.getJSONObject(i)
                    val tool = FarmTool()
                    tool.toolId = jo.optString("toolId", "")
                    tool.toolType = ToolType.valueOf(jo.getString("toolType"))
                    tool.toolCount = jo.getInt("toolCount")
                    tool.toolHoldLimit = jo.optInt("toolHoldLimit", 20)
                    tempList.add(tool)
                }
                farmTools = tempList.toTypedArray()
                return tempList
            }
            onFailure?.invoke(farmResourceFailure("listFarmTool", jo))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "listFarmTool", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "listFarmTool err:", t)
        }
        return null
    }

    /** 从服务端过期候选中按原顺序补签月度公仔，每次用卡后确认公仔和库存。 */
    internal fun supplementDolls(ownerFarmId: String?) {
        if (ownerFarmId.isNullOrBlank() || ApplicationHookConstants.isOffline()) return
        val session = AccountSessionCoordinator.currentSession() ?: return
        val owner = session.userId
        val epoch = session.sessionEpoch
        val blacklist = TaskBlacklist.getBlacklist(farmTaskBlacklistModule)
        var submittedDollId: String? = null
        try {
            var candidates = JSONObject(AntFarmRpcCall.queryExpiredAchievementsInfoV2())
            val attempted = mutableSetOf<String>()
            while (!ApplicationHookConstants.isOffline()) {
                if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("公仔补签期间账号变化")
                if (!ResChecker.checkRes(TAG, "查询可补签公仔失败:", candidates)) return
                if (candidates.getInt("dollToolNum") <= 0) return
                val list = candidates.getJSONArray("antfarmAchievementsInfoV2")
                val monthly = (0 until list.length()).map { list.getJSONObject(it) }.filter { item ->
                    val startTime = item.optLong("startTime")
                    if (startTime <= 0 || item.optBoolean("acquired")) false else {
                        val month = Calendar.getInstance().apply { timeInMillis = startTime }
                        item.optString("dollId") == String.format(Locale.CHINA, "%04d_%02d_MONTH_DOLL",
                            month.get(Calendar.YEAR), month.get(Calendar.MONTH) + 1)
                    }
                }.filter {
                    val dollId = it.getString("dollId")
                    dollId !in attempted && "doll:$dollId" !in blacklist
                }.sortedBy { it.getLong("startTime") }
                val candidate = if (dollSupplementOrder?.value == DollSupplementOrder.NEW_TO_OLD)
                    monthly.lastOrNull() else monthly.firstOrNull()
                val dollId = candidate?.getString("dollId") ?: return
                attempted.add(dollId)
                val detail = JSONObject(AntFarmRpcCall.queryAntfarmDoll(dollId))
                if (!ResChecker.checkRes(TAG, "数字公仔补签详情失败[$dollId]:", detail)) return
                val info = detail.getJSONObject("dollInfoVO")
                if (info.getBoolean("acquired")) continue
                if (!detail.optBoolean("dollToolOpen") || !info.optBoolean("hasExpired")) continue
                val tool = detail.getJSONObject("dollTool")
                val beforeCount = tool.getInt("toolCount")
                if (beforeCount <= 0) return
                if (tool.getString("farmId") != ownerFarmId || tool.getString("userId") != owner) {
                    Log.error(TAG, "补签卡归属与当前庄园不一致:$detail")
                    return
                }
                if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("公仔用卡前账号变化")
                submittedDollId = dollId
                val used = JSONObject(AntFarmRpcCall.useFarmTool(ownerFarmId, tool.getString("toolId"),
                    ToolType.DOLLTOOL.name, info.getString("achievementId"), info.getString("dollId")))
                check(ResChecker.checkRes(TAG, "数字公仔补签失败[$dollId]:", used)) {
                    "数字公仔用卡失败[$dollId]:$used"
                }
                if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("公仔用卡期间账号变化")
                val after = JSONObject(AntFarmRpcCall.queryAntfarmDoll(dollId))
                if (!ResChecker.checkRes(TAG, "数字公仔用卡后回查失败:", after) ||
                    after.optJSONObject("dollInfoVO")?.optBoolean("acquired") != true ||
                    after.optJSONObject("dollTool")?.optInt("toolCount", -1)?.let { it in 0 until beforeCount } != true) {
                    error("数字公仔补签本轮回查未确认[$dollId]:$after")
                }
                submittedDollId = null
                Log.farm("数字公仔补签🎭[获得:${info.optString("dollName", dollId)}]")
                candidates = JSONObject(AntFarmRpcCall.queryExpiredAchievementsInfoV2())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (t: Throwable) {
            if (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted &&
                AccountSessionCoordinator.isCurrentSession(owner, epoch)
            ) {
                submittedDollId?.let { dollId ->
                    AccountSessionCoordinator.withCurrentSession(AccountSessionIdentity(owner, epoch)) {
                        TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, "doll:$dollId", "数字公仔补签")
                    }
                }
                TaskExecutionReport.current()?.recordException()
            }
            Log.printStackTrace(TAG, "数字公仔补签失败", t)
        }
    }

    private fun findFarmTool(toolType: ToolType, forceRefresh: Boolean = false): FarmTool? {
        if (forceRefresh || farmTools.isEmpty()) {
            listFarmTool()
        }
        return farmTools.find { it.toolType == toolType }
    }

    private fun getFarmToolCount(toolType: ToolType, forceRefresh: Boolean = false): Int {
        return findFarmTool(toolType, forceRefresh)?.toolCount ?: 0
    }

    private fun farmToolReplenishNeed(toolType: ToolType): ExchangeEffectNeed? {
        return when (toolType) {
            ToolType.ACCELERATETOOL -> ExchangeEffectNeed.FARM_ACCELERATE_TOOL
            ToolType.BIG_EATER_TOOL -> ExchangeEffectNeed.FARM_BIG_EATER_TOOL
            ToolType.FENCETOOL -> ExchangeEffectNeed.FARM_FENCE_TOOL
            ToolType.NEWEGGTOOL -> ExchangeEffectNeed.FARM_NEW_EGG_TOOL
            else -> null
        }
    }

    private fun replenishFarmToolIfMissing(
        targetFarmId: String?,
        toolType: ToolType,
        reason: String,
        onFailure: ((TaskFlowActionResult) -> Unit)? = null,
    ): FarmTool? {
        val need = farmToolReplenishNeed(toolType) ?: return null
        val tools = listFarmTool(onFailure) ?: return null
        tools.firstOrNull { it.toolType == toolType && it.toolCount > 0 }?.let { return it }
        val replenishResult = ExchangeReplenisher.replenish(
            need = need, reason = reason, maxCount = 1, onFailure = onFailure
        ) {
            syncAnimalStatus(targetFarmId ?: ownerFarmId, onFailure)
        }
        when (replenishResult) {
            ExchangeReplenishResult.EXCHANGED -> Unit
            ExchangeReplenishResult.BUSINESS_LIMIT -> {
                onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.BUSINESS_LIMIT,
                    rpc = "ExchangeReplenisher", message = "补兑达到业务限制", detail = need.name))
                return null
            }
            ExchangeReplenishResult.RETRY_LATER -> {
                onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.RETRYABLE_RPC,
                    rpc = "ExchangeReplenisher", message = "补兑等待重试", detail = need.name))
                return null
            }
            ExchangeReplenishResult.NOT_SELECTED, ExchangeReplenishResult.NOT_AVAILABLE,
            ExchangeReplenishResult.UNSUPPORTED -> return null
        }
        val refreshed = listFarmTool(onFailure) ?: return null
        val tool = refreshed.firstOrNull { it.toolType == toolType && it.toolCount > 0 }
        if (tool == null) onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            rpc = "listFarmTool", message = "补兑成功后未确认道具库存", detail = need.name))
        return tool
    }

    private fun canReplenishFarmTool(toolType: ToolType): Boolean {
        return farmToolReplenishNeed(toolType) != null
    }

    private fun applyFarmToolUseResult(tool: FarmTool, response: JSONObject): Int {
        val fallbackCount = (tool.toolCount - 1).coerceAtLeast(0)
        val toolCountAfter = if (response.has("toolCount")) {
            response.optInt("toolCount", fallbackCount).coerceAtLeast(0)
        } else {
            fallbackCount
        }
        tool.toolCount = toolCountAfter

        val nextToolId = response.optString("lastToolId", "")
        if (nextToolId.isNotBlank()) {
            tool.toolId = nextToolId
        }
        return toolCountAfter
    }

    private enum class AccelerateToolLimitReason {
        FLAGGED,
        SYSTEM_LIMIT,
        USER_LIMIT
    }

    private enum class FarmToolUseResult {
        SUCCESS,
        SKIPPED,
        FAILED
    }

    internal val accelerateToolCount: Int
        get() = farmTools.find { it.toolType == ToolType.ACCELERATETOOL }?.toolCount ?: 0

    private fun getAccelerateToolDailyLimitValue(): Int {
        return accelerateToolDailyLimit.value ?: accelerateToolDailyLimit.defaultValue ?: -1
    }

    private fun getAccelerateToolRemainingTimeValue(): Int {
        val configuredValue = remainingTime.value ?: remainingTime.defaultValue ?: 40
        return if (configuredValue < 0) 60 else configuredValue
    }

    internal fun getAccelerateToolUsageSummary(): String {
        val dailyLimitValue = getAccelerateToolDailyLimitValue()
        return if (dailyLimitValue >= 0) {
            "已使用${Status.INSTANCE.useAccelerateToolCount}张，设定上限${dailyLimitValue}张"
        } else {
            "已使用${Status.INSTANCE.useAccelerateToolCount}张，设定上限不限"
        }
    }

    private fun hasReachedConfiguredAccelerateToolLimit(): Boolean {
        val dailyLimitValue = getAccelerateToolDailyLimitValue()
        return dailyLimitValue >= 0 && Status.INSTANCE.useAccelerateToolCount >= dailyLimitValue
    }

    /**
     * 检测加速卡限制原因
     * @param syncFlag 是否同步持久化标记。
     */
    private fun detectAccelerateToolLimit(syncFlag: Boolean = false): AccelerateToolLimitReason? {
        if (Status.hasFlagToday(StatusFlags.FLAG_FARM_ACCELERATE_LIMIT)) {
            return AccelerateToolLimitReason.FLAGGED
        }

        if (!Status.canUseAccelerateTool()) {
            if (syncFlag) {
                Status.setFlagToday(StatusFlags.FLAG_FARM_ACCELERATE_LIMIT)
            }
            return AccelerateToolLimitReason.SYSTEM_LIMIT
        }

        if (hasReachedConfiguredAccelerateToolLimit()) {
            return AccelerateToolLimitReason.USER_LIMIT
        }

        return null
    }

    private fun canAccelerateByRemainingTime(
        remainingFood: Double,
        thresholdMinutes: Int,
        foodConsumePerHour: Double
    ): Boolean {
        return when {
            thresholdMinutes < 0 -> false
            thresholdMinutes == 0 -> remainingFood > 0.0
            else -> remainingFood >= thresholdMinutes / 60.0 * foodConsumePerHour
        }
    }

    /**
     * 使用加速卡
     *
     * @return true: 使用成功，false: 使用失败
     */
    private suspend fun useAccelerateTool(
        releaseRewardSlot: Boolean = false,
        sleepPreparation: Boolean = false,
    ): Boolean {
        if ((useAccelerateTool?.value != true && !releaseRewardSlot) || !isOwnerAnimalAtHome() ||
            ownerAnimal.animalFeedStatus != AnimalFeedStatus.EATING.name || ApplicationHookConstants.isOffline()
        ) return false
        val remainingTimeValue = getAccelerateToolRemainingTimeValue()
        // 1) 基础开关：命中统一停止标记、系统硬上限或用户软上限时直接返回
        when (detectAccelerateToolLimit(syncFlag = true)) {
            AccelerateToolLimitReason.SYSTEM_LIMIT -> {
                Log.farm("加速卡已达到系统使用上限(8次)，本轮跳过")
                return false
            }

            AccelerateToolLimitReason.USER_LIMIT -> {
                Log.farm("加速卡已达到设定的每日上限(${getAccelerateToolDailyLimitValue()}张)，本轮跳过")
                return false
            }

            AccelerateToolLimitReason.FLAGGED -> {
                Log.farm("今日加速卡已达设定/系统上限，本轮跳过")
                return false
            }

            null -> Unit
        }
        // 2) 同步最新状态，确保消耗速度、已吃量、食槽上限为最新
        syncAnimalStatus(ownerFarmId)
        listFarmTool()
        if (AnimalBuff.ACCELERATING.name == ownerAnimal.animalBuff) {
            Log.farm("加速卡效果在本轮开始前已生效，继续按剩余时间和上限判断是否追加使用")
        }

        // 当前小鸡剩余多长时间吃完饲料
        val currentCountdown = countdown?.toDouble() ?: 0.0
        if (currentCountdown <= 0) return false

        var totalFoodHaveEatten = 0.0
        var totalConsumeSpeed = 0.0
        /* 小鸡自己已经吃的食物参数是foodHaveStolen，而不是foodHaveEatten,这是非常关键的问题！
            实际情况是使用加速卡后所吃的饲料才算在foodHaveEatten里，foodHaveEatten即使不使用加速卡也会有个随机？的1以内的值，通常0.1左右，也就是非0
            startEatTime通常是投喂小鸡饲料的时间，但
            小鸡起床后startEatTime（含日期参数的时间）会重新变更为起床的时间，比如6：00起床，而喂食时间实际是昨晚的20：00,startEatTime=20：00,然后小鸡睡觉
            6：00起床，再获取startEatTime则为6：00
            因此剩余饲料量应该使用countdown来进行计算，这是准确的。
         */
        for (animal in animals!!) {
            totalFoodHaveEatten += animal.foodHaveStolen!!
            totalFoodHaveEatten += animal.foodHaveEatten!!
            totalConsumeSpeed += animal.consumeSpeed!!
        }
        // 自己的小鸡每小时消耗的饲料g数
        val  foodConsumePerHour = ownerAnimal.consumeSpeed!! * 60 * 60
        Log.farm("加速卡内部计算⏩[totalConsumeSpeed=$totalConsumeSpeed, totalFoodHaveEatten=$totalFoodHaveEatten, limit=$foodInTroughLimitCurrent]"
        )
        if (totalConsumeSpeed <= 0) return false
        var isUseAccelerateTool = false
        // 剩余饲料量应该根据当前吃饲料的总速度 * 剩余时间原计算逻辑是错误的，总速度就是自己的鸡+偷吃的鸡
        var remainingFood = currentCountdown * totalConsumeSpeed
        /* 加速卡逻辑应该是消耗自己小鸡1个小时的食物消耗量，这个量只取决于自己小鸡的食物消耗速度，大约38g左右；
            计算：foodConsumeSpeed（g/s） * 3600 (g)
            因此对于不足一个小时/指定剩余时间阈值的加速应该理解为剩余饲料大于等于这个指定时间的自己小鸡的食物消耗量，
            这种情况下即使有多只偷吃小鸡时也可以按照设置的剩余时间（remainingTime）正确判断是否继续使用加速卡。
            也就是说，即使有多只鸡在偷吃/工作，界面上显示还有remainingTime分钟吃完，那使用加速卡也可以加速掉
            剩余食物，然后再次投喂
         */
        /* 1. 定义一个用于记录退出原因的变量，是为了在exitReason == "CONDITION_NOT_MET"，在小鸡饲料剩余时间不足设置
            的remainingTime时进行日志打印，如设置的是40分钟，但是饲料剩余只有30分钟，那打印一下为什么没有把加速卡用完。
         */

        var exitReason = "CONDITION_NOT_MET"
        while (canAccelerateByRemainingTime(remainingFood, remainingTimeValue, foodConsumePerHour)) {
            when (detectAccelerateToolLimit(syncFlag = true)) {
                AccelerateToolLimitReason.SYSTEM_LIMIT -> {
                    Log.farm("加速卡内部⏩已达到系统使用上限(8次)，停止使用")
                    exitReason = "SYSTEM_LIMIT"
                    break
                }

                AccelerateToolLimitReason.USER_LIMIT -> {
                    Log.farm("加速卡内部⏩已达到设定的每日上限(${getAccelerateToolDailyLimitValue()}张)，停止使用"
                    )
                    exitReason = "USER_LIMIT"
                    break
                }

                AccelerateToolLimitReason.FLAGGED -> {
                    exitReason = "FLAGGED_LIMIT"
                    break
                }

                null -> Unit
            }
            if (sleepPreparation) {
                currentCoroutineContext().ensureActive()
                val status = syncAnimalStatus(ownerFarmId, "SYNC_RESUME", "QUERY_ALL") ?: break
                if (!ResChecker.checkRes(TAG, status)) break
                parseSyncAnimalStatusResponse(status)
                foodStock = status.getJSONObject("subFarmVO").getInt("foodStock")
                if (!isOwnerAnimalAtHome() || ownerAnimal.animalFeedStatus != AnimalFeedStatus.EATING.name ||
                    feedAnimal?.value != true || foodStock < 180) {
                    Log.farm("睡前加速：无法保证吃空后的补喂，保留剩余加速卡")
                    exitReason = "SLEEP_FEED_REQUIRED"
                    break
                }
            }
            if (accelerateToolCount <= 0) {
                val replenishedTool = replenishFarmToolIfMissing(
                    ownerFarmId,
                    ToolType.ACCELERATETOOL,
                    "庄园加速卡缺货"
                )
                if (replenishedTool == null) {
                    exitReason = "NO_TOOL_LEFT"
                    break
                }
            }
            if (useFarmTool(ownerFarmId, ToolType.ACCELERATETOOL)) {
                // 用了一张加速卡，那剩余饲料减少自己小鸡1个小时的饲料消耗量，如前述38g左右
                remainingFood -= foodConsumePerHour
                isUseAccelerateTool = true
                Status.useAccelerateTool()
                if (releaseRewardSlot) {
                    syncAnimalStatus(ownerFarmId)
                    return true
                }
                val timeLeft = remainingFood / totalConsumeSpeed
                if (timeLeft >= 0.0){
                    Log.farm("使用了1张加速卡⏩ 预估剩余时间: ${(timeLeft/60).toInt()} 分钟")
                    // 打印用了几张加速卡
                    Log.farm("今日已使用${Status.INSTANCE.useAccelerateToolCount}张加速卡")
                    syncAnimalStatus(ownerFarmId)
                } else{
                        // 以服务端饥饿状态为准，尚在进食时沿用原有倒计时调度。
                        if (syncAnimalStatus(ownerFarmId) == null || ApplicationHookConstants.isOffline()) break
                    if (AnimalFeedStatus.HUNGRY.name == ownerAnimal.animalFeedStatus) {
                        if (feedAnimal?.value == true && feedAnimal(ownerFarmId)) {
                            syncAnimalStatus(ownerFarmId)
                            remainingFood = (countdown?.toDouble() ?: 0.0) * totalConsumeSpeed
                            Log.farm("加速卡后投喂小鸡成功！")
                            receiveFarmAwards()
                        } else {
                            remainingFood = (countdown?.toDouble() ?: 0.0) * totalConsumeSpeed
                            Log.farm("使用加速卡使饲料吃完，投喂小鸡失败！")
                        }
                    } else {
                        // 如果再次同步发现小鸡不是饥饿状态，重新开始计算remainingFood
                        remainingFood = (countdown?.toDouble() ?: 0.0) * totalConsumeSpeed
                    }
                }
            } else {
                if (Status.hasFlagToday(StatusFlags.FLAG_FARM_ACCELERATE_LIMIT)) {
                    Log.farm("加速卡内部⏩useFarmTool 返回失败，且已触发系统上限标记，停止使用")
                    exitReason = "SYSTEM_LIMIT"
                } else {
                    Log.farm("加速卡内部⏩useFarmTool 返回失败，终止循环")
                    exitReason = "TOOL_USE_FAILED"
                }
                break
            }
        }
        // 这里打印本轮停止继续使用加速卡的原因
        when(exitReason){
            "CONDITION_NOT_MET" -> {
                if (remainingTimeValue == 0) {
                    Log.farm("当前已无剩余时间可继续加速，将在下次喂食后再次使用加速卡")
                } else {
                    Log.farm("剩余可加速的时间小于设置的${remainingTimeValue}分钟，将在下次喂食后再次使用加速卡")
                }
            }
            "SYSTEM_LIMIT" -> Log.farm("今日加速卡已达到系统上限，本轮不再继续使用")
            "USER_LIMIT" -> Log.farm("今日加速卡已达到设定上限，本轮不再继续使用")
            "FLAGGED_LIMIT" -> Log.farm("今日加速卡已达设定/系统上限，本轮不再继续使用")
            "NO_TOOL_LEFT" -> Log.farm("背包中已无可用加速卡，本轮停止继续使用")
        }
        Log.farm("加速卡内部⏩最终 isUseAccelerateTool=$isUseAccelerateTool")
        return isUseAccelerateTool
    }

    private fun confirmFarmToolResultAfterInvalid(
        targetFarmId: String?,
        toolType: ToolType,
        toolCountBefore: Int,
        wasBigEaterActive: Boolean,
        wasAcceleratingActive: Boolean
    ): Boolean {
        try {
            Log.farm("道具🎭[${toolType.nickName()}]返回“道具使用无效”，开始刷新状态复核")
            syncAnimalStatus(targetFarmId)
            listFarmTool()
            val toolCountAfter = getFarmToolCount(toolType, forceRefresh = false)
            if (toolCountAfter in 0 until toolCountBefore) {
                Log.farm("道具🎭[${toolType.nickName()}]复核后确认已生效/已消耗（${toolCountBefore}→${toolCountAfter}），按成功处理"
                )
                return true
            }
            if (toolType == ToolType.ACCELERATETOOL &&
                wasAcceleratingActive &&
                AnimalBuff.ACCELERATING.name == ownerAnimal.animalBuff
            ) {
                invalidToolTypesThisRound.add(toolType)
                Log.farm("道具🎭[${toolType.nickName()}]加速效果仍在生效，本轮停止继续尝试")
                return false
            }
            if (toolType == ToolType.BIG_EATER_TOOL && !wasBigEaterActive && serverUseBigEaterTool) {
                Log.farm("道具🎭[${toolType.nickName()}]复核后确认已处于生效状态，按成功处理")
                return true
            }
            if (toolType == ToolType.ACCELERATETOOL && AnimalBuff.ACCELERATING.name == ownerAnimal.animalBuff) {
                invalidToolTypesThisRound.add(toolType)
                Log.farm("道具🎭[${toolType.nickName()}]当前已处于加速状态，本轮不再重复尝试")
                return false
            }
            invalidToolTypesThisRound.add(toolType)
            Log.farm("道具🎭[${toolType.nickName()}]复核后仍无效，已在本轮停止继续尝试")
        } catch (t: Throwable) {
            invalidToolTypesThisRound.add(toolType)
            Log.printStackTrace(TAG, "confirmFarmToolResultAfterInvalid err:", t)
        }
        return false
    }

    internal fun useFarmTool(targetFarmId: String?, toolType: ToolType): Boolean {
        return useFarmToolDetailed(targetFarmId, toolType) == FarmToolUseResult.SUCCESS
    }

    private fun useFarmToolDetailed(targetFarmId: String?, toolType: ToolType, onFailure: ((TaskFlowActionResult) -> Unit)? = null): FarmToolUseResult {
        try {
            if (ApplicationHookConstants.isOffline()) return FarmToolUseResult.SKIPPED
            if (invalidToolTypesThisRound.contains(toolType)) {
                Log.farm("道具🎭[${toolType.nickName()}]本轮已被判定为无效，跳过继续尝试")
                return FarmToolUseResult.SKIPPED
            }
            if (toolType == ToolType.FENCETOOL && hasFence) {
                Log.farm("🛡️ 篱笆效果尚在（剩余${fenceCountDown / 60}分钟），跳过重复使用")
                return FarmToolUseResult.SKIPPED
            }
            val allowReplenish = canReplenishFarmTool(toolType)
            var failed = false
            val report: ((TaskFlowActionResult) -> Unit)? = onFailure?.let { sink ->
                { result: TaskFlowActionResult -> failed = true; sink(result) }
            }
            var tool = if (onFailure != null) {
                listFarmTool(report)?.firstOrNull { it.toolType == toolType }
            } else findFarmTool(toolType, forceRefresh = toolType != ToolType.ACCELERATETOOL)
            if (failed) return FarmToolUseResult.FAILED
            if (tool == null) {
                if (allowReplenish) {
                    tool = replenishFarmToolIfMissing(
                        targetFarmId,
                        toolType,
                        "庄园道具[${toolType.nickName()}]缺货", report
                    )
                }
                if (tool == null) {
                    Log.farm("背包中未找到道具🎭[${toolType.nickName()}]，跳过使用")
                    return FarmToolUseResult.SKIPPED
                }
            }
            if (tool.toolCount <= 0) {
                if (allowReplenish) {
                    tool = replenishFarmToolIfMissing(
                        targetFarmId,
                        toolType,
                        "庄园道具[${toolType.nickName()}]数量为0", report
                    )
                }
                if (tool == null || tool.toolCount <= 0) {
                    Log.farm("背包中道具🎭[${toolType.nickName()}]数量为0，跳过使用")
                    return FarmToolUseResult.SKIPPED
                }
            }

            if (failed || ApplicationHookConstants.isOffline()) return FarmToolUseResult.FAILED
            val toolCountBefore = tool.toolCount
            val wasBigEaterActive = serverUseBigEaterTool
            val wasAcceleratingActive =
                toolType == ToolType.ACCELERATETOOL && AnimalBuff.ACCELERATING.name == ownerAnimal.animalBuff
            var s = AntFarmRpcCall.useFarmTool(targetFarmId, tool.toolId.orEmpty(), toolType.name)
            var jo = JSONObject(s)
            val memo = jo.optString("memo")
            val resultCode = jo.optString("resultCode")
            if (resultCode == "348" || memo.contains("道具使用无效")) {
                return if (confirmFarmToolResultAfterInvalid(
                    targetFarmId,
                    toolType,
                    toolCountBefore,
                    wasBigEaterActive,
                    wasAcceleratingActive
                )) {
                    FarmToolUseResult.SUCCESS
                } else {
                    onFailure?.invoke(farmResourceFailure("useFarmTool", jo))
                    FarmToolUseResult.FAILED
                }
            }
            if (ResChecker.checkRes(TAG, jo)) {
                if (toolType == ToolType.ACCELERATETOOL || toolType == ToolType.BIG_EATER_TOOL) {
                    val confirmedCount = jo.optionalInt("toolCount")
                        ?.takeIf { it in 0 until toolCountBefore }
                        ?: listFarmTool()?.firstOrNull { it.toolType == toolType }?.toolCount
                    if (confirmedCount == null || confirmedCount !in 0 until toolCountBefore) {
                        invalidToolTypesThisRound.add(toolType)
                        // 已收到成功响应但无法确认扣减，保留一次预算，防止下一轮超用。
                        if (toolType == ToolType.ACCELERATETOOL) {
                            Status.useAccelerateTool()
                        } else {
                            putBigEaterUsedCount(getBigEaterUsedCount() + 1)
                        }
                        Log.farm("道具[${toolType.nickName()}]库存未确认减少，保留一次预算，本轮停止")
                        onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                            rpc = "useFarmTool", message = "库存未确认减少", raw = s))
                        return FarmToolUseResult.FAILED
                    }
                    jo.put("toolCount", confirmedCount)
                }
                val hasNextToolId = jo.optString("lastToolId", "").isNotBlank()
                val remainingToolCount = applyFarmToolUseResult(tool, jo)
                Log.farm("使用了道具🎭[" + toolType.nickName() + "]#剩余" + remainingToolCount + "张")
                if (toolType == ToolType.FENCETOOL) {
                    hasFence = true
                    fenceCountDown = 86400
                }
                if (toolType != ToolType.ACCELERATETOOL || !hasNextToolId) {
                    listFarmTool()
                }
                return FarmToolUseResult.SUCCESS
            } else {
                // 针对加速卡：当日达到上限(resultCode=3D16)后，设置当日标记，避免后续重复尝试
                if (toolType == ToolType.ACCELERATETOOL && resultCode == "3D16") {
                    Status.setFlagToday(StatusFlags.FLAG_FARM_ACCELERATE_LIMIT)
                    Log.farm("加速卡触发系统上限(resultCode=3D16)，已记录为当日限制")
                }
                onFailure?.invoke(farmResourceFailure("useFarmTool", jo))
                Log.error(TAG, "使用道具失败 type=$toolType code=$resultCode msg=$memo raw=$s")
                return FarmToolUseResult.FAILED
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "useFarmTool", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "useFarmTool err:",t)
        }
        return FarmToolUseResult.FAILED
    }

    internal suspend fun feedFriend() {
        val pendingInvalidUserIds = linkedSetOf<String>()
        var lastInsufficientFriendFeedStock: Int? = null
        try {
            suspend fun ensureFriendFeedStock(user: String? = null): Boolean {
                val status = syncAnimalStatus(ownerFarmId)
                if (ApplicationHookConstants.isOffline()) return false
                val currentStock = status?.optJSONObject("subFarmVO")?.optInt("foodStock", -1) ?: -1
                if (currentStock < 0) {
                    Log.error(TAG, "帮喂前未取得有效饲料库存，停止本轮帮喂")
                    TaskExecutionReport.current()?.recordException()
                    return false
                }
                foodStock = currentStock
                var reserved = requiredFarmFoodReserve()
                if (foodStock.toLong() - 180 >= reserved) {
                    lastInsufficientFriendFeedStock = null
                    return true
                }

                if (lastInsufficientFriendFeedStock != foodStock) {
                    Log.farm("帮喂需180g，另需保留${reserved}g，尝试领取饲料奖励")
                    val previousFoodStock = foodStock
                    receiveFarmAwards()
                    if (foodStock > previousFoodStock) {
                        lastInsufficientFriendFeedStock = null
                    }
                }

                reserved = requiredFarmFoodReserve()
                if (foodStock.toLong() - 180 >= reserved) {
                    lastInsufficientFriendFeedStock = null
                    return true
                }

                lastInsufficientFriendFeedStock = foodStock
                Log.farm("帮喂${user?.let { "[$it]" }.orEmpty()}需180g，另需保留${reserved}g，当前${foodStock}g，停止本轮帮喂")
                return false
            }

            val feedFriendAnimalMap = feedFriendAnimalList?.resolvedCountMap() ?: emptyMap()
            val useFamilyFeedForMembers =
                family?.value == true && familyOptions?.value?.contains("feedFamilyAnimal") == true
            val feedFriendEntries = if (useFamilyFeedForMembers) {
                feedFriendAnimalMap.entries.shuffled()
            } else {
                // 保留家庭成员优先，只随机同一优先级内的好友。
                feedFriendAnimalMap.entries
                    .shuffled()
                    .sortedByDescending { AntFarmFamily.isFamilyMember(it.key) }
            }
            for (entry in feedFriendEntries) {
                if (ApplicationHookConstants.isOffline()) {
                    Log.farm("帮好友喂鸡检测到离线模式，本轮中断")
                    return
                }
                val userId = entry.key.trim()
                val maxDailyCount = entry.value
                if (userId.isBlank() || maxDailyCount <= 0) {
                    continue
                }

                // 自己不应进入实际执行结果；这里仅跳过本轮，不再运行时修改持久配置。
                if (userId == UserMap.currentUid) {
                    Log.farm("检测到“帮喂小鸡 | 好友列表”包含自己，已跳过")
                    continue
                }

                // 家庭成员优先走家庭接口，普通帮喂仅处理非家庭好友
                if (useFamilyFeedForMembers && AntFarmFamily.isFamilyMember(userId)) {
                    continue
                }

                if (!Status.canFeedFriendToday(userId, maxDailyCount)) continue
                if (!ensureFriendFeedStock()) {
                    return
                }
                val jo = enterFriendFarmIfAvailable(userId, "帮好友喂鸡", pendingInvalidUserIds)
                if (jo != null) {
                    val subFarmVOjo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO")
                    val friendFarmId = subFarmVOjo.getString("farmId")
                    val jaAnimals = subFarmVOjo.getJSONArray("animals")
                    for (j in 0..<jaAnimals.length()) {
                        val animalsjo = jaAnimals.getJSONObject(j)

                        val masterFarmId = animalsjo.getString("masterFarmId")
                        if (masterFarmId == friendFarmId) { //遍历到的鸡 如果在自己的庄园
                            if (animalsjo.optBoolean("littleChick", false)) {
                                Log.farm("跳过帮喂好友🥣[${UserMap.getMaskName(userId)}]：好友的小鸡太小，暂不能投喂")
                                break
                            }
                            val animalStatusVO = animalsjo.getJSONObject("animalStatusVO")
                            val animalInteractStatus =
                                animalStatusVO.getString("animalInteractStatus") //动物互动状态
                            val animalFeedStatus =
                                animalStatusVO.getString("animalFeedStatus") //动物饲料状态
                            if (AnimalInteractStatus.HOME.name == animalInteractStatus && AnimalFeedStatus.HUNGRY.name == animalFeedStatus) { //状态是饥饿 并且在庄园
                                val user = UserMap.getMaskName(userId) //喂 给我喂
                                if (!ensureFriendFeedStock(user)) {
                                    return
                                }
                                if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)) {
                                    return
                                }
                                val feedFriendAnimaljo =
                                    JSONObject(AntFarmRpcCall.feedFriendAnimal(friendFarmId))
                                if (ApplicationHookConstants.isOffline()) {
                                    Log.farm("帮好友喂鸡检测到离线模式，本轮中断")
                                    return
                                }
                                val resultCode = feedFriendAnimaljo.optString("resultCode", "")
                                val memo = feedFriendAnimaljo.optString("memo", "")
                                if ("388" == resultCode || memo.contains("小鸡太小")) {
                                    Log.farm("跳过帮喂好友🥣[$user]：好友的小鸡太小，暂不能投喂")
                                    continue
                                }
                                if (ResChecker.checkRes(TAG, feedFriendAnimaljo)) {
                                    foodStock = feedFriendAnimaljo.getInt("foodStock")
                                    lastInsufficientFriendFeedStock = null
                                    Log.farm("帮喂好友🥣[" + user + "]的小鸡[180g]#剩余" + foodStock + "g")
                                    Status.feedFriendToday(userId)
                                } else {
                                    if ("391" == resultCode) {
                                        Status.setFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)
                                        Log.farm("😞喂[$user]的鸡失败：今日帮喂次数已达上限，已记录为当日限制")
                                        return
                                    }
                                    Log.error(
                                        TAG,
                                        "😞喂[$user]的鸡失败$feedFriendAnimaljo"
                                    )
                                    continue
                                }
                            }
                            break
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("feedFriend 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "feedFriendAnimal err:", t)
        } finally {
            flushInvalidFriendSelections(pendingInvalidUserIds, "帮好友喂鸡")
        }
    }


    internal fun notifyFriend() {
        if (foodStock >= foodStockLimit) return
        try {
            var hasNext = false
            var pageStartSum = 0
            val friendRankings = mutableListOf<JSONObject>()
            // 汇总所有页后再随机，避免每页洗牌仍优先处理首页好友。
            do {
                val s = AntFarmRpcCall.rankingList(pageStartSum)
                // 检查空响应
                if (s.isNullOrEmpty()) {
                    Log.farm("notifyFriend.rankingList: 收到空响应，终止通知")
                    break // 跳出do-while循环
                }
                val jo = JSONObject(s)
                val memo = jo.getString("memo")
                if (ResChecker.checkRes(TAG, jo)) {
                    hasNext = jo.getBoolean("hasNext")
                    val jaRankingList = jo.getJSONArray("rankingList")
                    if (jaRankingList.length() == 0) {
                        Log.farm("notifyFriend.rankingList: 好友排行返回空页，终止通知")
                        break
                    }
                    pageStartSum += jaRankingList.length()
                    for (i in 0..<jaRankingList.length()) {
                        friendRankings.add(jaRankingList.getJSONObject(i))
                    }
                } else {
                    Log.farm(memo)
                    Log.farm(s)
                }
            } while (hasNext)

            for (friend in friendRankings.shuffled()) {
                var jo = friend
                val userId = jo.getString("userId")
                val userName = UserMap.getMaskName(userId)
                var isNotifyFriend = notifyFriendList?.contains(userId) == true
                if (notifyFriendType?.value == NotifyFriendType.DONT_NOTIFY) {
                    isNotifyFriend = !isNotifyFriend
                }
                if (!isNotifyFriend || userId == UserMap.currentUid) {
                    continue
                }
                val starve =
                    jo.has("actionType") && "starve_action" == jo.getString("actionType")
                if (jo.getBoolean("stealingAnimal") && !starve) {
                    val friendFarmJo = enterFriendFarmIfAvailable(userId, "通知赶鸡")
                    if (friendFarmJo == null) {
                        continue // 跳过当前好友，处理下一个
                    }
                    jo = friendFarmJo
                    val memo = jo.getString("memo")
                    if (ResChecker.checkRes(TAG, jo)) {
                        jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO")
                        val friendFarmId = jo.getString("farmId")
                        val jaAnimals = jo.getJSONArray("animals")
                        var notified = notifyFriend?.value == true
                        for (j in 0..<jaAnimals.length()) {
                            jo = jaAnimals.getJSONObject(j)
                            val animalId = jo.getString("animalId")
                            val masterFarmId = jo.getString("masterFarmId")
                            if (masterFarmId != friendFarmId && masterFarmId != ownerFarmId) {
                                if (notified) continue
                                jo = jo.getJSONObject("animalStatusVO")
                                notified =
                                    notifyFriend(jo, friendFarmId, animalId, userName)
                            }
                        }
                    } else {
                        Log.farm(memo)
                        Log.farm(friendFarmJo.toString())
                    }
                }
            }
            Log.farm("饲料剩余[" + foodStock + "g]")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "notifyFriend err:",t)
        }
    }

    private fun notifyFriend(
        joAnimalStatusVO: JSONObject,
        friendFarmId: String?,
        animalId: String?,
        user: String?
    ): Boolean {
        try {
            if (AnimalInteractStatus.STEALING.name == joAnimalStatusVO.getString("animalInteractStatus") && AnimalFeedStatus.EATING.name == joAnimalStatusVO.getString(
                    "animalFeedStatus"
                )
            ) {
                val jo = JSONObject(AntFarmRpcCall.notifyFriend(animalId, friendFarmId))
                if (ResChecker.checkRes(TAG, jo)) {
                    val rewardCount = jo.getDouble("rewardCount")
                    if (jo.getBoolean("refreshFoodStock")) foodStock =
                        jo.getDouble("finalFoodStock").toInt()
                    else add2FoodStock(rewardCount.toInt())
                    Log.farm("通知好友📧[" + user + "]被偷吃#奖励" + rewardCount + "g")
                    return true
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "notifyFriend err:", t)
        }
        return false
    }

    /**
     * 解析同步响应状态
     *
     * @param jo 同步响应状态
     */
    private fun parseSyncAnimalStatusResponse(jo: JSONObject) {
        try {
            rememberSpecialFoodCuisineSnapshot(jo.optJSONArray("cuisineList"))
            if (!jo.has("subFarmVO")) {
                return
            }
            if (jo.has("emotionInfo")) { //小鸡心情
                finalScore = jo.getJSONObject("emotionInfo").getDouble("finalScore")
            }
            val subFarmVO = jo.getJSONObject("subFarmVO")
            // 解析服务端返回的“是否已使用加饭卡”状态
            serverUseBigEaterTool = subFarmVO.optBoolean("useBigEaterTool", false)
            if (subFarmVO.has("foodStock")) {
                foodStock = subFarmVO.getInt("foodStock")
            }
            // 同步当前食槽上限（子字段 foodInTroughLimit 优先，其次 foodStockLimit）
            foodInTroughLimitCurrent = when {
                subFarmVO.has("foodInTroughLimit") -> subFarmVO.getInt("foodInTroughLimit")
                subFarmVO.has("foodStockLimit") -> subFarmVO.getInt("foodStockLimit")
                jo.has("foodStockLimit") -> jo.getInt("foodStockLimit")
                else -> 180
            }
            // 同步当前仓库上限，防止后续判断出现上限为0的情况（提取失败则默认 1800）
            foodStockLimit = if (subFarmVO.has("foodStockLimit")) {
                subFarmVO.getInt("foodStockLimit")
            } else if (jo.has("foodStockLimit")) {
                // enterFarm 的 farmVO 层也可能携带该字段
                jo.getInt("foodStockLimit")
            } else {
                1800
            }
            if (subFarmVO.has("manureVO")) { //粪肥 鸡屎
                val manurePotList =
                    subFarmVO.getJSONObject("manureVO").getJSONArray("manurePotList")
                for (i in 0..<manurePotList.length()) {
                    if (manurePotCollectionBlockedThisRound) {
                        break
                    }
                    val manurePot = manurePotList.getJSONObject(i)
                    val manurePotNum = manurePot.optDouble("manurePotNum", 0.0)

                    if (manurePotNum >= 3.0) {
                        val manurePotNO = manurePot.optString("manurePotNO")
                        if (manurePotNO.isBlank()) {
                            continue
                        }
                        val joManurePot =
                            JSONObject(AntFarmRpcCall.collectManurePot(manurePotNO))
                        if (ResChecker.checkRes(TAG, joManurePot)) {
                            val collectManurePotNum = joManurePot.optInt("collectManurePotNum", 0)
                            Log.farm("打扫鸡屎🧹[" + collectManurePotNum + "g]" + (i + 1) + "次")
                            manurePotBelowThresholdReported.remove(manurePotNO)
                        } else {
                            val resultCode = joManurePot.optString("resultCode")
                            val memo = joManurePot.optString("memo")
                            if (resultCode == "G03" || memo.contains("肥料太少啦，等一会再收吧")) {
                                manurePotCollectionBlockedThisRound = true
                                Log.farm("打扫鸡屎🧹失败[$resultCode]：$memo；本轮不再继续尝试")
                                break
                            }
                            Log.farm("打扫鸡屎失败: 第" + (i + 1) + "次" + joManurePot)
                        }
                    } else if (manurePotNum > 0.0) {
                        val belowThresholdKey = manurePot.optString("manurePotNO").ifBlank { "index:$i" }
                        if (belowThresholdKey !in manurePotBelowThresholdReported) {
                            Log.farm(String.format(Locale.US, "打扫鸡屎🧹池[%d]当前%.2fg，未达到3g收取阈值，等待积累", i + 1, manurePotNum)
                            )
                            manurePotBelowThresholdReported.add(belowThresholdKey)
                        }
                    }
                }
            }


            ownerFarmId = subFarmVO.getString("farmId")
            //倒计时
            countdown = subFarmVO.getLong("countdown")
            val farmProduce = subFarmVO.getJSONObject("farmProduce") //产物 -🥚
            benevolenceScore = farmProduce.getDouble("benevolenceScore") //慈善评分

            if (subFarmVO.has("rewardList")) {
                val jaRewardList = subFarmVO.getJSONArray("rewardList")
                if (jaRewardList.length() > 0) {
                    val tempList = mutableListOf<RewardFriend>()
                    for (i in 0..<jaRewardList.length()) {
                        val joRewardList = jaRewardList.getJSONObject(i)
                        val reward = RewardFriend()
                        reward.consistencyKey = joRewardList.getString("consistencyKey")
                        reward.friendId = joRewardList.getString("friendId")
                        reward.time = joRewardList.getString("time")
                        tempList.add(reward)
                    }
                    rewardList = tempList.toTypedArray()
                }
            }

            if (jo.has("buffInfoVO")) {
                val buffInfo = jo.getJSONObject("buffInfoVO")
                val buffType = buffInfo.optString("buffType")
                if (buffType == "FENCE") {
                    hasFence = buffInfo.optBoolean("hasBuffEffect", false)
                    fenceCountDown = buffInfo.optInt("buffCountDown", 0)
                    if (hasFence) {
                        Log.farm("🛡️ 篱笆生效中，剩余时间: ${fenceCountDown / 3600}小时${(fenceCountDown % 3600) / 60}分")
                    }
                }
            } else {
                hasFence = false
                fenceCountDown = 0
            }

            val jaAnimals = subFarmVO.getJSONArray("animals") //小鸡们
            val animalList: MutableList<Animal> = ArrayList()
            for (i in 0..<jaAnimals.length()) {
                val animalJson = jaAnimals.getJSONObject(i)
                val animal: Animal =
                    objectMapper.readValue(animalJson.toString(), Animal::class.java)
                animalList.add(animal)
                if (animal.masterFarmId == ownerFarmId) {
                    ownerAnimal = animal
                }
                //                Log.farm("当前动物：" + animal.toString());
            }
            animals = animalList.toTypedArray()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "parseSyncAnimalStatusResponse err:",t)
        }
    }

    private fun add2FoodStock(i: Int) {
        foodStock += i
        if (foodStock > foodStockLimit) {
            foodStock = foodStockLimit
        }
        if (foodStock < 0) {
            foodStock = 0
        }
    }


    /**
     * 收集每日食材
     */
    internal fun collectDailyFoodMaterial(onFailure: ((TaskFlowActionResult) -> Unit)? = null) {
        try {
            val userId = UserMap.currentUid
            var jo = JSONObject(AntFarmRpcCall.enterKitchen(userId))
            if (ResChecker.checkRes(TAG, jo)) {
                val canCollectDailyFoodMaterial = jo.optBoolean("canCollectDailyFoodMaterial", false)
                val dailyFoodMaterialAmount = jo.optInt("dailyFoodMaterialAmount", 0)
                val garbageAmount = listOf(
                    jo.optInt("garbageAmount", -1),
                    jo.optInt("kitchenGarbageAmount", -1)
                ).firstOrNull { it >= 0 } ?: 0
                if (jo.has("orchardFoodMaterialStatus")) {
                    val orchardFoodMaterialStatus = jo.getJSONObject("orchardFoodMaterialStatus")
                    if (shouldCollectOrchardFoodMaterial(orchardFoodMaterialStatus)) {
                        jo = JSONObject(AntFarmRpcCall.farmFoodMaterialCollect())
                        if (isNoOrchardFoodMaterialToCollect(jo)) {
                            Log.farm("小鸡厨房👨🏻‍🍳[农场食材]暂无可收取")
                        } else if (ResChecker.checkRes(TAG, jo)) {
                            val collectAmount = jo.optInt("foodMaterialAddCount", jo.optInt("receiveFoodMaterialCount", 0))
                            Log.farm("小鸡厨房👨🏻‍🍳[领取农场食材]#" + collectAmount + "g")
                        } else {
                            onFailure?.invoke(farmResourceFailure("farmFoodMaterialCollect", jo))
                            return
                        }
                    }
                }
                if (canCollectDailyFoodMaterial && dailyFoodMaterialAmount > 0) {
                    jo =
                        JSONObject(AntFarmRpcCall.collectDailyFoodMaterial(dailyFoodMaterialAmount))
                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.farm("小鸡厨房👨🏻‍🍳[领取今日食材]#" + dailyFoodMaterialAmount + "g")
                    } else {
                        onFailure?.invoke(farmResourceFailure("collectDailyFoodMaterial", jo))
                        return
                    }
                }
                if (garbageAmount > 0) {
                    jo = JSONObject(AntFarmRpcCall.collectKitchenGarbage())
                    if (ResChecker.checkRes(TAG, jo)) {
                        val receivedGarbageAmount = listOf(
                            jo.optInt("recievedKitchenGarbageAmount", -1),
                            jo.optInt("receivedKitchenGarbageAmount", -1),
                            jo.optInt("collectKitchenGarbageAmount", -1)
                        ).firstOrNull { it >= 0 } ?: garbageAmount
                        Log.farm("小鸡厨房👨🏻‍🍳[领取肥料]#" + receivedGarbageAmount + "g")
                    } else onFailure?.invoke(farmResourceFailure("collectKitchenGarbage", jo))
                }
            } else onFailure?.invoke(farmResourceFailure("enterKitchen", jo))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "collectDailyFoodMaterial", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "收集每日食材", t)
        }
    }

    private fun shouldCollectOrchardFoodMaterial(status: JSONObject?): Boolean {
        if (status == null) {
            return false
        }
        if (!status.optBoolean("orchardExist", true)) {
            return false
        }
        if (status.optBoolean("canCollect", false)) {
            return true
        }
        val collectableAmount = listOf(
            status.optInt("collectableFoodMaterialAmount", -1),
            status.optInt("canCollectFoodMaterialAmount", -1),
            status.optInt("pendingCollectFoodMaterialAmount", -1),
            status.optInt("foodMaterialAmount", -1)
        ).firstOrNull { it > 0 } ?: 0
        if (collectableAmount > 0) {
            return true
        }
        val foodStatus = status.optString("foodStatus").trim().uppercase(Locale.ROOT)
        if (foodStatus.isBlank()) {
            return false
        }
        if (foodStatus in setOf("RECIVIED", "RECEIVED", "DONE", "COLLECTED", "EMPTY", "NONE")) {
            return false
        }
        return foodStatus in setOf("FINISHED", "WAITING_RECEIVE", "UNRECEIVED", "CAN_COLLECT", "AVAILABLE")
    }

    private fun isNoOrchardFoodMaterialToCollect(jo: JSONObject): Boolean {
        val resultCode = jo.optString("resultCode")
        val resultDesc = jo.optString("resultDesc").ifBlank { jo.optString("memo") }
        return resultCode == "HA6" && resultDesc.contains("无食材可收取")
    }

    /**
     * 领取爱心食材店食材
     */
    internal fun collectDailyLimitedFoodMaterial(onFailure: ((TaskFlowActionResult) -> Unit)? = null) {
        try {
            var jo = JSONObject(AntFarmRpcCall.queryFoodMaterialPack())
            if (ResChecker.checkRes(TAG, jo)) {
                val canCollectDailyLimitedFoodMaterial =
                    jo.getBoolean("canCollectDailyLimitedFoodMaterial")
                if (canCollectDailyLimitedFoodMaterial) {
                    val dailyLimitedFoodMaterialAmount = jo.getInt("dailyLimitedFoodMaterialAmount")
                    jo = JSONObject(
                        AntFarmRpcCall.collectDailyLimitedFoodMaterial(
                            dailyLimitedFoodMaterialAmount
                        )
                    )
                    val resultCode = jo.optString("resultCode")
                    val memo = jo.optString("memo")
                    if (resultCode == "U15" || memo.contains("食材槽剩余空间不足")) {
                        Log.farm("小鸡厨房👨🏻‍🍳[爱心食材店食材槽空间不足，跳过领取]")
                        onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.BUSINESS_LIMIT,
                            rpc = "collectDailyLimitedFoodMaterial", code = resultCode, message = memo, raw = jo.toString()))
                        return
                    }
                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.farm("小鸡厨房👨🏻‍🍳[领取爱心食材店食材]#" + dailyLimitedFoodMaterialAmount + "g")
                    } else onFailure?.invoke(farmResourceFailure("collectDailyLimitedFoodMaterial", jo))
                }
            } else onFailure?.invoke(farmResourceFailure("queryFoodMaterialPack", jo))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "collectDailyLimitedFoodMaterial", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "领取爱心食材店食材", t)
        }
    }

    internal fun cook(onFailure: ((TaskFlowActionResult) -> Unit)? = null): Int {
        var confirmedCount = 0
        try {
            val userId = UserMap.currentUid
            var jo = JSONObject(AntFarmRpcCall.enterKitchen(userId))
            Log.farm("cook userid :$userId")
            if (ResChecker.checkRes(TAG, jo)) {
                val cookTimesAllowed = jo.getInt("cookTimesAllowed")
                if (cookTimesAllowed > 0) {
                    var remaining = cookTimesAllowed
                    var totalCooked = jo.optInt("alreadyCookTimes", -1)
                    while (remaining > 0) {
                        if (ApplicationHookConstants.isOffline() || isOwnerAnimalSleeping() || !isOwnerAnimalAtHome()) break
                        jo = JSONObject(AntFarmRpcCall.cook(userId))
                        if (ResChecker.checkRes(TAG, jo)) {
                            val cuisineVO = jo.getJSONObject("cuisineVO")
                            val after = JSONObject(AntFarmRpcCall.enterKitchen(userId))
                            val afterRemaining = after.optInt("cookTimesAllowed", -1)
                            val afterTotalCooked = after.optInt("alreadyCookTimes", -1)
                            if (!ResChecker.checkRes(TAG, after) || afterRemaining < 0 ||
                                (afterRemaining >= remaining && (totalCooked < 0 || afterTotalCooked <= totalCooked))) {
                                onFailure?.invoke(if (!ResChecker.checkRes(TAG, after)) farmResourceFailure("enterKitchen", after)
                                    else TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                                        rpc = "enterKitchen", message = "制作后次数未确认减少", raw = after.toString()))
                                Log.farm("小鸡厨房制作响应成功但次数未确认减少，本轮停止制作")
                                break
                            }
                            remaining = afterRemaining
                            totalCooked = afterTotalCooked
                            confirmedCount++
                            Log.farm("小鸡厨房👨🏻‍🍳[" + cuisineVO.getString("name") + "]制作成功")
                        } else {
                            val classification = classifyFarmRpcFailure(jo)
                            Log.farm(
                                "小鸡厨房制作失败: ${formatFarmHighRiskFailure("cook", jo, classification)}"
                            )
                            onFailure?.invoke(farmResourceFailure("cook", jo))
                            break
                        }
                    }
                }
            } else {
                val classification = classifyFarmRpcFailure(jo)
                Log.farm(
                    "进入小鸡厨房失败: ${formatFarmHighRiskFailure("enterKitchen", jo, classification)}"
                )
                onFailure?.invoke(farmResourceFailure("enterKitchen", jo))
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("cook 协程被取消")
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "cook", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "cook err:",t)
        }
        return confirmedCount
    }

    internal fun runFarmKitchen(): FarmResourceResult {
        if (kitchen?.value != true || isOwnerAnimalSleeping() || !ensureOwnerAnimalAtHome("小鸡厨房"))
            return FarmResourceResult(harvestBenevolenceScore.toInt().coerceAtLeast(0))
        var progressed = false
        var failure: TaskFlowActionResult? = null
        val report: (TaskFlowActionResult) -> Unit = { if (failure == null) failure = it }
        val owner = AccountSessionCoordinator.currentUserId().orEmpty()
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        while (!ApplicationHookConstants.isOffline() && !isOwnerAnimalSleeping() && isOwnerAnimalAtHome()) {
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨房期间账号变化")
            var collectionFailure: TaskFlowActionResult? = null
            val collectReport: (TaskFlowActionResult) -> Unit = {
                collectionFailure = collectionFailure ?: it
                Log.error(TAG, "厨房材料领取失败: $it")
            }
            collectDailyFoodMaterial(collectReport)
            if (ApplicationHookConstants.isOffline()) break
            collectDailyLimitedFoodMaterial(collectReport)
            if (ApplicationHookConstants.isOffline()) break
            val count = cook(report)
            progressed = progressed || count > 0
            if (count <= 0 && failure == null) failure = collectionFailure
            if (failure != null || count <= 0) break
        }
        if (progressed && failure == null && !ApplicationHookConstants.isOffline()) syncAnimalStatus(ownerFarmId, report)
        failure?.let { Log.error(TAG, "厨房停止: $it") }
        return FarmResourceResult(harvestBenevolenceScore.toInt().coerceAtLeast(0), progressed, failure)
    }

    internal fun runFarmAiKitchenShare(): FarmResourceResult {
        var progressed = false
        var failure: TaskFlowActionResult? = null
        fun result() = FarmResourceResult(harvestBenevolenceScore.toInt().coerceAtLeast(0), progressed, failure)
        if (ApplicationHookConstants.isOffline()) return result()
        val owner = AccountSessionCoordinator.currentUserId().orEmpty()
        if (owner.isBlank()) return result()
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        val pendingInvalidUserIds = linkedSetOf<String>()
        var rpc = "enterAiKitchen"
        var requestDetail = ""
        var raw = ""
        try {
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("赠送食材前账号变化")
            val configured = aiKitchenShareFriendList?.resolvedCountMap() ?: emptyMap()
            val friends = configured.mapNotNull { (userId, count) ->
                val receiverId = FriendGuard.normalizeUserId(userId) ?: return@mapNotNull null
                if (count <= 0 || FriendGuard.shouldSkipFriend(receiverId, TAG, "赠送食材")) null
                else receiverId to count.coerceAtMost(3)
            }.shuffled()
            if (friends.isEmpty()) return result()
            var totalCount = Status.getIntFlagToday(StatusFlags.FLAG_FARM_AI_KITCHEN_SHARE_DAILY_COUNT) ?: 0
            if (totalCount >= 3) return result()
            if (ApplicationHookConstants.isOffline()) return result()
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("读取赠送食材库存前账号变化")
            raw = AntFarmRpcCall.enterAiKitchen()
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("读取赠送食材库存期间账号变化")
            var home = JSONObject(raw)
            if (!ResChecker.checkRes(TAG, home)) {
                failure = farmResourceFailure(rpc, home)
                Log.error(TAG, "赠送食材读取厨房失败: $failure")
                return result()
            }
            foodStock = home.getInt("feedStock")
            for ((receiverId, targetCount) in friends) {
                val friendFlag = StatusFlags.FLAG_FARM_AI_KITCHEN_SHARE_FRIEND_COUNT_PREFIX + receiverId
                var friendCount = Status.getIntFlagToday(friendFlag) ?: 0
                while (totalCount < 3 && friendCount < targetCount) {
                    if (ApplicationHookConstants.isOffline()) return result()
                    if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("赠送食材前账号变化")
                    if (FriendGuard.shouldSkipFriend(receiverId, TAG, "赠送食材")) break
                    val seasonId = home.getString("seasonId")
                    val ingredients = home.getJSONArray("ingredientList")
                    var ingredient: JSONObject? = null
                    for (index in 0 until ingredients.length()) {
                        val item = ingredients.getJSONObject(index)
                        if (item.getInt("count") > (ingredient?.getInt("count") ?: 0)) ingredient = item
                    }
                    val selected = ingredient ?: return result()
                    val ingredientId = selected.getString("ingredientId")
                    val requestId = receiverId + System.currentTimeMillis()
                    rpc = "shareAiKitchenIngredient"
                    requestDetail = JSONObject().put("seasonId", seasonId).put("ingredientId", ingredientId)
                        .put("receiverId", receiverId).put("requestId", requestId).toString()
                    raw = ""
                    raw = AntFarmRpcCall.shareAiKitchenIngredient(seasonId, ingredientId, receiverId, requestId)
                    if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("赠送食材期间账号变化")
                    val shared = JSONObject(raw)
                    if (!ResChecker.checkRes(TAG, shared)) {
                        failure = farmResourceFailure(rpc, shared).copy(detail = requestDetail)
                        queueInvalidFriendSelection(receiverId, shared, "赠送食材", pendingInvalidUserIds)
                        Log.error(TAG, "赠送食材失败: $failure")
                        return result()
                    }
                    progressed = true
                    Log.farm("赠送食材🥬[${UserMap.getMaskName(receiverId) ?: receiverId}]#" +
                        "${selected.optString("ingredientName", ingredientId)}×1" +
                        " requestId=$requestId uniqueId=${shared.optString("uniqueId")}")
                    StoreAccess.transaction {
                        if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("赠送食材计次前账号变化")
                        totalCount = (Status.getIntFlagToday(StatusFlags.FLAG_FARM_AI_KITCHEN_SHARE_DAILY_COUNT) ?: 0) + 1
                        friendCount = (Status.getIntFlagToday(friendFlag) ?: 0) + 1
                        Status.setIntFlagToday(StatusFlags.FLAG_FARM_AI_KITCHEN_SHARE_DAILY_COUNT, totalCount)
                        Status.setIntFlagToday(friendFlag, friendCount)
                    }
                    if (ApplicationHookConstants.isOffline()) return result()
                    if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("赠送后刷新食材前账号变化")
                    rpc = "enterAiKitchen"
                    raw = ""
                    raw = AntFarmRpcCall.enterAiKitchen()
                    if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("赠送后刷新食材期间账号变化")
                    home = JSONObject(raw)
                    if (!ResChecker.checkRes(TAG, home)) {
                        failure = farmResourceFailure(rpc, home).copy(detail = requestDetail)
                        Log.error(TAG, "赠送后刷新食材失败: $failure")
                        return result()
                    }
                    foodStock = home.getInt("feedStock")
                }
                if (totalCount >= 3) break
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            failure = TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = rpc, message = t.message.orEmpty(), raw = raw, detail = requestDetail)
            Log.error(TAG, "赠送食材处理异常: $failure")
            Log.printStackTrace(TAG, "赠送食材异常:", t)
        } finally {
            flushInvalidFriendSelections(pendingInvalidUserIds, "赠送食材")
        }
        return result()
    }

    internal fun runFarmAiKitchen(
        recipesBySeason: MutableMap<String, MutableMap<List<String>, MutableList<JSONObject>>>,
    ): FarmResourceResult {
        var progressed = false
        var failure: TaskFlowActionResult? = null
        fun result() = FarmResourceResult(harvestBenevolenceScore.toInt().coerceAtLeast(0), progressed, failure)
        if (aiKitchen?.value != true || ApplicationHookConstants.isOffline()) return result()
        val owner = AccountSessionCoordinator.currentUserId().orEmpty()
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        var actionKey = "cookAiKitchen"
        try {
            val home = JSONObject(AntFarmRpcCall.enterAiKitchen())
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨房查询期间账号变化")
            if (!ResChecker.checkRes(TAG, home)) {
                failure = farmResourceFailure("enterAiKitchen", home)
                Log.error(TAG, "进入小鸡大厨失败: $failure")
                return result()
            }
            val seasonId = home.getString("seasonId")
            val doll = home.optJSONObject("dollRewardInfo")
            val dollKey = "receiveAiKitchenDollReward:$seasonId"
            if (doll?.optString("status") == "UNCLAIMED" && doll.has("requiredChefScore") &&
                home.optInt("chefScore", -1) >= doll.getInt("requiredChefScore") &&
                !TaskBlacklist.isTaskInBlacklist(farmTaskBlacklistModule, dollKey)
            ) {
                actionKey = dollKey
                val received = JSONObject(AntFarmRpcCall.receiveAiKitchenDollReward(seasonId))
                if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨神公仔领取期间账号变化")
                if (!ResChecker.checkRes(TAG, received)) {
                    failure = farmResourceFailure("receiveAiKitchenDollReward", received)
                    return result()
                }
                if (received.optString("seasonId") != seasonId ||
                    received.optJSONObject("dollRewardInfo")?.optString("status") != "RECEIVED") {
                    failure = TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        rpc = "receiveAiKitchenDollReward", message = "厨神公仔领取未确认", raw = received.toString())
                    return result()
                }
                progressed = true
                Log.farm("厨神公仔🎁[${doll.optString("dollName")}]已领取")
                actionKey = "cookAiKitchen"
            }
            if (!home.optBoolean("canCook") || isOwnerAnimalSleeping() ||
                TaskBlacklist.isTaskInBlacklist(farmTaskBlacklistModule, "cookAiKitchen") ||
                !ensureOwnerAnimalAtHome("小鸡大厨")) return result()
            syncAnimalStatus(ownerFarmId) { failure = it }
            if (failure != null || ApplicationHookConstants.isOffline()) return result()
            val currentAnimals = checkNotNull(animals) { "小鸡大厨缺少当前庄园动物状态" }
            val feedCost = home.getInt("feedCost")
            val selectCount = home.getInt("ingredientSelectCount")
            require(feedCost > 0 && selectCount > 0) { "小鸡大厨制作成本无效: $home" }
            foodStock = home.getInt("feedStock")
            val hireCount = if (shouldHireAnimalNow()) (3 - currentAnimals.size).coerceAtLeast(0) else 0
            val usableFood = foodStock.toLong() - requiredFarmFoodReserve(hireCount)
            if (usableFood < feedCost) {
                Log.farm("小鸡大厨需${feedCost}g，扣除配置预留及雇佣后可用${usableFood.coerceAtLeast(0)}g，本轮不制作")
                return result()
            }
            val ingredients = home.getJSONArray("ingredientList")
            val stock = linkedMapOf<String, Int>()
            for (index in 0 until ingredients.length()) {
                val ingredient = ingredients.getJSONObject(index)
                val count = ingredient.getInt("count")
                if (count > 0) stock[ingredient.getString("ingredientId")] = count
            }
            if (stock.values.sum() < selectCount) return result()
            val history = recipesBySeason[seasonId] ?: run {
                val recipes = mutableMapOf<List<String>, MutableList<JSONObject>>()
                var page = 1
                var hasMore: Boolean
                do {
                    if (ApplicationHookConstants.isOffline()) return result()
                    if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨神菜谱期间账号变化")
                    val cookbook = JSONObject(AntFarmRpcCall.getAiKitchenCookbookInfo(seasonId, page))
                    if (!ResChecker.checkRes(TAG, cookbook)) {
                        failure = farmResourceFailure("getAiKitchenCookbookInfo", cookbook)
                        Log.error(TAG, "读取厨神菜谱失败: $failure")
                        return result()
                    }
                    val dishes = cookbook.getJSONArray("dishList")
                    hasMore = cookbook.optBoolean("hasMore")
                    check(dishes.length() > 0 || !hasMore) { "厨神菜谱分页为空但仍有下一页: $cookbook" }
                    for (index in 0 until dishes.length()) {
                        if (ApplicationHookConstants.isOffline()) return result()
                        if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨神详情期间账号变化")
                        val dish = dishes.getJSONObject(index)
                        val detail = JSONObject(AntFarmRpcCall.queryAiKitchenDishDetail(seasonId, dish.getString("dishId")))
                        if (!ResChecker.checkRes(TAG, detail)) {
                            failure = farmResourceFailure("queryAiKitchenDishDetail", detail)
                            Log.error(TAG, "读取厨神菜品详情失败: $failure")
                            return result()
                        }
                        val recipe = detail.getJSONArray("ingredientList")
                        val ids = (0 until recipe.length()).flatMap { ingredientIndex ->
                            val ingredient = recipe.getJSONObject(ingredientIndex)
                            List(ingredient.optInt("count", 1)) { ingredient.getString("ingredientId") }
                        }.sorted()
                        recipes.getOrPut(ids) { mutableListOf() }.add(detail.put("dishId", dish.getString("dishId")))
                    }
                    page++
                } while (hasMore)
                recipesBySeason[seasonId] = recipes
                recipes
            }
            val candidates = mutableListOf<List<String>>()
            val ids = stock.keys.sorted()
            val selected = mutableListOf<String>()
            fun selectIngredients(start: Int) {
                if (selected.size == selectCount) {
                    candidates.add(selected.toList())
                    return
                }
                for (index in start until ids.size) {
                    val id = ids[index]
                    if (selected.count { it == id } >= stock.getValue(id)) continue
                    selected.add(id)
                    selectIngredients(index)
                    selected.removeAt(selected.lastIndex)
                }
            }
            selectIngredients(0)
            val unfinished = history.filterValues { dishes -> dishes.any { it.optInt("highestScore") < 100 } }
            // 请求只能选择食材；同组任一已知烹饪方式未满分时，仍允许继续提分。
            val eligible = candidates.filter { history[it].isNullOrEmpty() || it in unfinished }
            val mastery = eligible.filter { it in unfinished }
            val exploration = eligible.filter { history[it].isNullOrEmpty() }
            val reserved = mutableMapOf<String, Int>()
            for (knownRecipe in mastery) {
                for ((id, count) in knownRecipe.groupingBy { it }.eachCount()) {
                    reserved[id] = maxOf(reserved[id] ?: 0, count)
                }
            }
            // 仅优先保留当前可做的提分配方；没有可做的提分配方时继续探索。
            val preferredExploration = exploration.filter { candidate ->
                candidate.groupingBy { it }.eachCount().all { (id, count) ->
                    stock.getValue(id) - count >= (reserved[id] ?: 0)
                }
            }
            val strategy = aiKitchenStrategy?.value ?: 0
            val pool = when (strategy) {
                1 -> mastery.ifEmpty { exploration }
                2 -> (mastery + preferredExploration).ifEmpty { exploration }
                else -> preferredExploration.ifEmpty { mastery.ifEmpty { exploration } }
            }
            val priority = if (strategy == 1) {
                // 计分线取全季前 50 道，而不是当前有材料的菜品；同分菜品有相同的提分空间。
                val cutoff = history.values.flatten().map { it.optInt("highestScore") }
                    .sortedDescending().getOrNull(49) ?: 0
                compareBy<List<String>> { candidate ->
                    history[candidate]?.map { it.optInt("highestScore") }
                        ?.filter { it in cutoff until 100 }?.minOrNull() ?: Int.MAX_VALUE
                }.thenByDescending { candidate ->
                    history[candidate]?.filter { it.optInt("highestScore") < 100 }
                        ?.maxOfOrNull { it.optInt("highestScore") } ?: -1
                }.thenBy { history[it]?.sumOf { dish -> dish.optInt("cookCount") } ?: 0 }
            } else {
                compareBy<List<String>> { history[it]?.sumOf { dish -> dish.optInt("cookCount") } ?: 0 }
                    .thenBy { history[it]?.maxOfOrNull { dish -> dish.optInt("highestScore") } ?: 0 }
            }
            val recipe = (if (strategy == 2) pool.randomOrNull() else pool.shuffled().minWithOrNull(priority))
                ?: return result()
            if (ApplicationHookConstants.isOffline()) return result()
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨神制作前账号变化")
            val status = syncAnimalStatus(ownerFarmId) { failure = it }
            if (failure != null || ApplicationHookConstants.isOffline()) return result()
            val currentStock = status?.optJSONObject("subFarmVO")?.optInt("foodStock", -1) ?: -1
            check(currentStock >= 0) { "厨神制作前未取得有效饲料库存" }
            foodStock = currentStock
            val foodReserve = requiredFarmFoodReserve()
            if (foodStock.toLong() - feedCost < foodReserve) {
                Log.farm("小鸡大厨需${feedCost}g，另需保留${foodReserve}g，当前${foodStock}g，本轮不制作")
                return result()
            }
            val cooked = JSONObject(AntFarmRpcCall.cookAiKitchen(seasonId, recipe))
            if (!AccountSessionCoordinator.isCurrentSession(owner, epoch)) throw CancellationException("厨神制作期间账号变化")
            if (!ResChecker.checkRes(TAG, cooked)) {
                failure = farmResourceFailure("cookAiKitchen", cooked)
                Log.error(TAG, "小鸡大厨制作失败: $failure")
                return result()
            }
            progressed = true
            foodStock = cooked.getInt("feedStock")
            val dishId = cooked.optString("dishId")
            if (dishId.isNotBlank() && cooked.has("score")) {
                val dishes = history.getOrPut(recipe) { mutableListOf() }
                val dish = dishes.firstOrNull { it.optString("dishId") == dishId }
                    ?: JSONObject().put("dishId", dishId).also { dishes.add(it) }
                dish.put("highestScore", maxOf(dish.optInt("highestScore"), cooked.getInt("score")))
                dish.put("cookCount", dish.optInt("cookCount") + 1)
            } else {
                recipesBySeason.remove(seasonId)
            }
            val unlockRewards = cooked.optJSONArray("unlockRewardIngredientList")
            val rewardText = (0 until (unlockRewards?.length() ?: 0)).mapNotNull { index ->
                unlockRewards?.optJSONObject(index)?.let {
                    "${it.optString("ingredientName", it.optString("ingredientId"))}×${it.optInt("count", 1)}"
                }
            }.joinToString("、")
            Log.farm("小鸡大厨👨🏻‍🍳[${cooked.optString("dishName")}]" +
                " 结果${cooked.optString("cookResultType")}，${cooked.optString("cookingMethod")}" +
                "，得分${cooked.optInt("score")}(${cooked.optString("resultLevel")})" +
                "，厨神分增加${cooked.optInt("chefScoreDelta")}，精通${cooked.optInt("masteryScore")}" +
                "，丰富${cooked.optInt("richnessScore")}" +
                (if (cooked.optBoolean("firstUnlock")) "，首次解锁" else "") +
                (if (cooked.optBoolean("highestScoreUpdated")) "，刷新最高分" else "") +
                (if (rewardText.isNotEmpty()) "，解锁食材[$rewardText]" else "") +
                "，剩余饲料${foodStock}g")
            // dishId 属于厨神菜谱；实际可使用美食仍从庄园库存读取。
            syncAnimalStatus(ownerFarmId) { failure = it }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            failure = TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "runFarmAiKitchen", message = t.message.orEmpty(), raw = t.toString())
            Log.printStackTrace(TAG, "小鸡大厨制作异常:", t)
        } finally {
            failure?.let { failed ->
                if (!ApplicationHookConstants.isOffline() && AccountSessionCoordinator.isCurrentSession(owner, epoch)) {
                    AccountSessionCoordinator.withCurrentSession(AccountSessionIdentity(owner, epoch)) {
                        if (failed.failureType == TaskRpcFailureType.NON_RETRYABLE_INVALID) {
                            TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, actionKey, "小鸡大厨")
                        }
                        if (failed.failureType != TaskRpcFailureType.BUSINESS_LIMIT && failed.failureType != TaskRpcFailureType.TERMINAL_DONE) {
                            TaskExecutionReport.current()?.ensureCurrent(owner)
                            TaskExecutionReport.current()?.recordException()
                        }
                    }
                }
            }
        }
        return result()
    }

    private data class SpecialFoodStock(
        val cookbookId: String,
        val cuisineId: String,
        val cuisineType: String,
        val resultLevel: String,
        val name: String,
        var count: Int
    ) {
        val unavailableFlag: String
            get() = StatusFlags.FLAG_FARM_UNUSABLE_CUISINE_PREFIX +
                JSONArray(listOf(cookbookId, cuisineId, cuisineType, resultLevel)).toString()
    }

    private data class SpecialFoodUse(
        val cookbookId: String,
        val cuisineId: String,
        val cuisineType: String,
        val resultLevel: String,
        val name: String,
        val count: Int
    )

    private data class SpecialFoodPlan(
        val uses: List<SpecialFoodUse>,
        val estimatedProduce: Double?,
        val reachesTarget: Boolean,
        val unknownProbe: Boolean = false
    )

    private data class SpecialFoodBatchResult(
        val success: Boolean,
        val unavailable: Boolean = false,
        val usedCount: Int = 0,
        val deltaProduce: Double = 0.0
    )

    private data class SpecialFoodRiskContext(
        val sourceMethod: String,
        val sourceCode: String,
        val sourceMessage: String
    )

    private fun isSpecialFoodRiskFailure(
        jo: JSONObject,
        authLikeSnapshot: ApplicationHookConstants.AuthLikeOfflineSnapshot?
    ): Boolean {
        val code = extractFarmRpcErrorCode(jo)
        val riskContext = resolveSpecialFoodRiskContext(jo, authLikeSnapshot)
        return code == "1009" ||
            riskContext.sourceCode == "1009" ||
            RpcOfflineRisk.isOfflineRisk(riskContext.sourceCode, riskContext.sourceMessage) ||
            (code == "I07" && riskContext.sourceMethod == SPECIAL_FOOD_USE_FARM_FOOD_RPC && authLikeSnapshot != null)
    }

    private fun logSpecialFoodRiskStopCurrentRound(
        guardScene: String,
        jo: JSONObject,
        authLikeSnapshot: ApplicationHookConstants.AuthLikeOfflineSnapshot?
    ) {
        val riskContext = resolveSpecialFoodRiskContext(jo, authLikeSnapshot)
        Log.farm(
            "庄园特殊食品风控：module=蚂蚁庄园 action=$guardScene rpc=${riskContext.sourceMethod} " +
                "originalCode=${riskContext.sourceCode.ifBlank { "<blank>" }} " +
                "originalMsg=${riskContext.sourceMessage.ifBlank { "<blank>" }} decision=STOP_CURRENT_ROUND"
        )
    }

    private fun resolveSpecialFoodRiskContext(
        jo: JSONObject,
        authLikeSnapshot: ApplicationHookConstants.AuthLikeOfflineSnapshot?
    ): SpecialFoodRiskContext {
        return SpecialFoodRiskContext(
            sourceMethod = jo.optString("offlineSourceMethod")
                .ifBlank { authLikeSnapshot?.method.orEmpty() }
                .ifBlank { SPECIAL_FOOD_USE_FARM_FOOD_RPC },
            sourceCode = jo.optString("offlineSourceCode")
                .ifBlank { authLikeSnapshot?.code.orEmpty() }
                .ifBlank { extractFarmRpcErrorCode(jo) },
            sourceMessage = jo.optString("offlineSourceMessage")
                .ifBlank { authLikeSnapshot?.message.orEmpty() }
                .ifBlank { extractFarmRpcMessage(jo) }
        )
    }

    /**
     * 使用特殊美食 - 批量模式（支持连吃10个）
     * @param cuisineList 待使用的美食列表
     * @param maxUsage 本次运行总计使用的美食数量。-1 为尝试吃完传入列表中的指定数量。
     * @param targetEggGap 目标型补蛋差额。>0 时按已学习收益规划批次，未知收益先单个探测。
     */
    internal fun useSpecialFood(
        cuisineList: JSONArray,
        maxUsage: Int = -1,
        usageLabel: String = "特殊食品",
        targetEggGap: Double = 0.0,
        guardScene: String = "庄园自动链路",
        onFailure: ((TaskFlowActionResult) -> Unit)? = null,
        forActivity: Boolean = false,
    ): Int {
        val usageCountFlag = if (forActivity) StatusFlags.FLAG_FARM_SPECIAL_FOOD_ACTIVITY_DAILY_COUNT
            else StatusFlags.FLAG_FARM_SPECIAL_FOOD_DAILY_COUNT
        val usageLimitFlag = if (forActivity) StatusFlags.FLAG_FARM_SPECIAL_FOOD_ACTIVITY_LIMIT
            else StatusFlags.FLAG_FARM_SPECIAL_FOOD_LIMIT
        var usedCount = 0
        try {
            val stockList = buildSpecialFoodStocks(cuisineList)
            val totalInventory = totalSpecialFoodStock(stockList)
            Log.farm("美食处理：可用特殊食品 $totalInventory 个")
            if (totalInventory <= 0) {
                return 0
            }

            val usageDailyLimit = if (forActivity) activitySpecialFoodCount?.value ?: 1 else useSpecialFoodCount?.value ?: -1
            val usedTodayBefore = Status.getIntFlagToday(usageCountFlag) ?: 0
            val remainingDailyQuota = when {
                usageDailyLimit < 0 -> totalInventory
                usageDailyLimit == 0 -> 0
                else -> (usageDailyLimit - usedTodayBefore).coerceAtLeast(0)
            }
            if (remainingDailyQuota <= 0) {
                Status.setFlagToday(usageLimitFlag)
                Log.farm("${usageLabel}今日已使用${usedTodayBefore}个，达到每日上限${usageDailyLimit}个，跳过")
                return 0
            }

            val requestedUsage = when {
                maxUsage == -1 -> totalInventory
                maxUsage <= 0 -> 0
                else -> maxUsage
            }
            if (requestedUsage <= 0) {
                Log.farm("美食处理：本次目标使用数量为0，跳过useFarmFood")
                return 0
            }

            var remainingToEat = min(min(requestedUsage, totalInventory), remainingDailyQuota)
            if (remainingToEat <= 0) return 0

            val targetMode = targetEggGap > 0.0
            var remainingTarget = targetEggGap.coerceAtLeast(0.0)
            if (targetMode) {
                Log.farm("${usageLabel}目标补蛋：目标差额${formatSpecialFoodProduce(remainingTarget)}颗，最多使用${remainingToEat}个")
            } else {
                Log.farm("美食处理：待消耗总量 $remainingToEat")
            }

            while (remainingToEat > 0 && stockList.isNotEmpty() && !ApplicationHookConstants.isOffline()) {
                if (targetMode && remainingTarget <= SPECIAL_FOOD_PRODUCE_EPS) {
                    break
                }

                val selectedPlan = if (specialFoodSelection?.value == 1) {
                    val stock = stockList.filter { it.count > 0 }.minWithOrNull(
                        compareByDescending<SpecialFoodStock> { it.count }.thenBy { it.cuisineId },
                    ) ?: break
                    val unit = specialFoodUnitProduce[stock.cuisineId]?.takeIf { it > SPECIAL_FOOD_PRODUCE_EPS }
                    var count = min(min(stock.count, remainingToEat), SPECIAL_FOOD_BATCH_LIMIT)
                    if (targetMode) count = min(count, if (unit == null) 1 else kotlin.math.ceil(remainingTarget / unit).toInt().coerceAtLeast(1))
                    val estimated = unit?.times(count)
                    SpecialFoodPlan(
                        uses = listOf(stock.toSpecialFoodUse(count)), estimatedProduce = estimated,
                        reachesTarget = targetMode && estimated != null && estimated + SPECIAL_FOOD_PRODUCE_EPS >= remainingTarget,
                        unknownProbe = targetMode && unit == null,
                    )
                } else if (targetMode) {
                    selectTargetSpecialFoodPlan(stockList, remainingTarget, remainingToEat)
                } else {
                    selectCountSpecialFoodPlan(stockList, remainingToEat)
                } ?: break
                // 赛季菜使用已有协议支持的单菜请求；旧美食仍可批量使用。
                val uses = if (selectedPlan.uses.any { it.cuisineType == "AI_KITCHEN" }) {
                    if (selectedPlan.uses.first().cuisineType == "AI_KITCHEN") {
                        listOf(selectedPlan.uses.first().copy(count = 1))
                    } else selectedPlan.uses.takeWhile { it.cuisineType != "AI_KITCHEN" }
                } else selectedPlan.uses
                if (uses.isEmpty()) break
                val estimated = estimateSpecialFoodUses(uses)
                val plan = selectedPlan.copy(
                    uses = uses, estimatedProduce = estimated,
                    reachesTarget = targetMode && estimated != null && estimated + SPECIAL_FOOD_PRODUCE_EPS >= remainingTarget,
                    unknownProbe = targetMode && estimated == null,
                )

                val batchResult = executeSpecialFoodBatch(
                    plan = plan,
                    stockList = stockList,
                    remainingTarget = if (targetMode) remainingTarget else null,
                    usageLabel = usageLabel,
                    guardScene = guardScene,
                    onFailure = onFailure,
                )
                if (batchResult.unavailable) continue
                if (!batchResult.success) {
                    break
                }

                usedCount += batchResult.usedCount
                val dailyUsed = (Status.getIntFlagToday(usageCountFlag) ?: 0) + batchResult.usedCount
                Status.setIntFlagToday(usageCountFlag, dailyUsed)
                if (usageDailyLimit >= 0 && dailyUsed >= usageDailyLimit) Status.setFlagToday(usageLimitFlag)
                remainingToEat -= batchResult.usedCount
                if (targetMode) {
                    remainingTarget = (remainingTarget - batchResult.deltaProduce).coerceAtLeast(0.0)
                    Log.farm("${usageLabel}目标补蛋：剩余差额${formatSpecialFoodProduce(remainingTarget)}颗")
                    if (batchResult.deltaProduce <= SPECIAL_FOOD_PRODUCE_EPS) {
                        Log.farm("${usageLabel}目标补蛋：本批未产生有效进度，停止继续消耗美食")
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "useFarmFood", message = t.message.orEmpty(), raw = t.toString()))
            Log.printStackTrace(TAG, "useSpecialFood 批量模式 err:", t)
        }
        if (usedCount > 0) Log.farm("${usageLabel}今日已累计使用${Status.getIntFlagToday(usageCountFlag) ?: 0}个")
        return usedCount
    }

    private fun buildSpecialFoodStocks(cuisineList: JSONArray): MutableList<SpecialFoodStock> {
        val stockList = mutableListOf<SpecialFoodStock>()
        for (i in 0 until cuisineList.length()) {
            val item = cuisineList.optJSONObject(i) ?: continue
            val cookbookId = item.optString("cookbookId")
            val cuisineId = item.optString("cuisineId")
            // 小鸡大厨菜品也会出现在库存中，但不属于可用于加速产蛋的特殊食品。
            if (cookbookId.isBlank() || cookbookId.startsWith("AIKitchen") || cuisineId.isBlank()) {
                continue
            }
            val count = when {
                item.has("count") -> item.optInt("count", 0)
                item.has("stock") -> item.optInt("stock", 0)
                else -> 0
            }
            if (count <= 0) {
                continue
            }
            val stock = SpecialFoodStock(
                cookbookId = cookbookId,
                cuisineId = cuisineId,
                cuisineType = item.optString("cuisineType"),
                resultLevel = item.optString("resultLevel"),
                name = item.optString("name", cuisineId),
                count = count
            )
            if (!Status.hasFlagToday(stock.unavailableFlag)) stockList.add(stock)
        }
        return stockList
    }

    private fun totalSpecialFoodStock(stockList: List<SpecialFoodStock>): Int {
        var total = 0
        for (stock in stockList) {
            total += stock.count
        }
        return total
    }

    private fun selectCountSpecialFoodPlan(
        stockList: List<SpecialFoodStock>,
        remainingToEat: Int
    ): SpecialFoodPlan? {
        val batchTarget = min(remainingToEat, SPECIAL_FOOD_BATCH_LIMIT)
        if (batchTarget <= 0) {
            return null
        }
        val singleFood = stockList.firstOrNull { it.count >= batchTarget }
        if (singleFood != null) {
            val uses = listOf(singleFood.toSpecialFoodUse(batchTarget))
            return SpecialFoodPlan(uses, estimateSpecialFoodUses(uses), reachesTarget = false)
        }

        val uses = mutableListOf<SpecialFoodUse>()
        var remaining = batchTarget
        for (stock in stockList) {
            if (remaining <= 0) {
                break
            }
            val count = min(remaining, stock.count)
            if (count > 0) {
                uses.add(stock.toSpecialFoodUse(count))
                remaining -= count
            }
        }
        if (uses.isEmpty()) {
            return null
        }
        return SpecialFoodPlan(uses, estimateSpecialFoodUses(uses), reachesTarget = false)
    }

    private fun selectTargetSpecialFoodPlan(
        stockList: List<SpecialFoodStock>,
        remainingTarget: Double,
        remainingToEat: Int
    ): SpecialFoodPlan? {
        val knownPlan = selectKnownTargetSpecialFoodPlan(stockList, remainingTarget, remainingToEat)
        if (knownPlan?.reachesTarget == true) {
            return knownPlan
        }
        val unknownProbe = selectUnknownProbeSpecialFoodPlan(stockList)
        if (unknownProbe != null) {
            return unknownProbe
        }
        return knownPlan
    }

    private fun selectUnknownProbeSpecialFoodPlan(stockList: List<SpecialFoodStock>): SpecialFoodPlan? {
        val stock = stockList.firstOrNull {
            it.count > 0 && (specialFoodUnitProduce[it.cuisineId] ?: 0.0) <= SPECIAL_FOOD_PRODUCE_EPS
        } ?: return null
        val uses = listOf(stock.toSpecialFoodUse(1))
        return SpecialFoodPlan(uses, estimatedProduce = null, reachesTarget = false, unknownProbe = true)
    }

    private fun selectKnownTargetSpecialFoodPlan(
        stockList: List<SpecialFoodStock>,
        remainingTarget: Double,
        remainingToEat: Int
    ): SpecialFoodPlan? {
        val batchLimit = min(min(remainingToEat, SPECIAL_FOOD_BATCH_LIMIT), totalSpecialFoodStock(stockList))
        if (batchLimit <= 0) {
            return null
        }

        var states: MutableMap<Pair<Int, Int>, List<SpecialFoodUse>> = linkedMapOf()
        states[Pair(0, 0)] = emptyList()
        for (stock in stockList) {
            val unitProduce = specialFoodUnitProduce[stock.cuisineId] ?: continue
            if (unitProduce <= SPECIAL_FOOD_PRODUCE_EPS) {
                continue
            }
            val nextStates: MutableMap<Pair<Int, Int>, List<SpecialFoodUse>> = linkedMapOf()
            nextStates.putAll(states)
            for ((key, uses) in states) {
                val usedCount = key.first
                val usedProduceKey = key.second
                val maxCount = min(min(stock.count, batchLimit - usedCount), SPECIAL_FOOD_BATCH_LIMIT)
                if (maxCount <= 0) {
                    continue
                }
                for (count in 1..maxCount) {
                    val produceKey = usedProduceKey + Math.round(unitProduce * count * SPECIAL_FOOD_PRODUCE_SCALE).toInt()
                    val newKey = Pair(usedCount + count, produceKey)
                    val newUses = uses + stock.toSpecialFoodUse(count)
                    val currentUses = nextStates[newKey]
                    if (currentUses == null || newUses.size < currentUses.size) {
                        nextStates[newKey] = newUses
                    }
                }
            }
            states = nextStates
        }

        var bestReach: SpecialFoodPlan? = null
        var bestBelow: SpecialFoodPlan? = null
        for ((key, uses) in states) {
            if (key.first <= 0 || uses.isEmpty()) {
                continue
            }
            val estimatedProduce = key.second / SPECIAL_FOOD_PRODUCE_SCALE
            val reachesTarget = estimatedProduce + SPECIAL_FOOD_PRODUCE_EPS >= remainingTarget
            val plan = SpecialFoodPlan(uses, estimatedProduce, reachesTarget = reachesTarget)
            if (reachesTarget) {
                if (isBetterReachSpecialFoodPlan(plan, bestReach, remainingTarget)) {
                    bestReach = plan
                }
            } else if (isBetterBelowTargetSpecialFoodPlan(plan, bestBelow)) {
                bestBelow = plan
            }
        }
        return bestReach ?: bestBelow
    }

    private fun isBetterReachSpecialFoodPlan(
        candidate: SpecialFoodPlan,
        current: SpecialFoodPlan?,
        target: Double
    ): Boolean {
        if (current == null) {
            return true
        }
        val candidateProduce = candidate.estimatedProduce ?: return false
        val currentProduce = current.estimatedProduce ?: return true
        val candidateOver = candidateProduce - target
        val currentOver = currentProduce - target
        if (abs(candidateOver - currentOver) > SPECIAL_FOOD_PRODUCE_EPS) {
            return candidateOver < currentOver
        }
        val candidateCount = countSpecialFoodUses(candidate.uses)
        val currentCount = countSpecialFoodUses(current.uses)
        if (candidateCount != currentCount) {
            return candidateCount < currentCount
        }
        return candidate.uses.size < current.uses.size
    }

    private fun isBetterBelowTargetSpecialFoodPlan(
        candidate: SpecialFoodPlan,
        current: SpecialFoodPlan?
    ): Boolean {
        if (current == null) {
            return true
        }
        val candidateProduce = candidate.estimatedProduce ?: return false
        val currentProduce = current.estimatedProduce ?: return true
        if (abs(candidateProduce - currentProduce) > SPECIAL_FOOD_PRODUCE_EPS) {
            return candidateProduce > currentProduce
        }
        val candidateCount = countSpecialFoodUses(candidate.uses)
        val currentCount = countSpecialFoodUses(current.uses)
        if (candidateCount != currentCount) {
            return candidateCount < currentCount
        }
        return candidate.uses.size < current.uses.size
    }

    private fun executeSpecialFoodBatch(
        plan: SpecialFoodPlan,
        stockList: MutableList<SpecialFoodStock>,
        remainingTarget: Double?,
        usageLabel: String,
        guardScene: String,
        onFailure: ((TaskFlowActionResult) -> Unit)? = null,
    ): SpecialFoodBatchResult {
        val usedNames = formatSpecialFoodUses(plan.uses)
        val usedCount = countSpecialFoodUses(plan.uses)
        if (usedCount <= 0 || plan.uses.any { it.count <= 0 }) {
            Log.farm("${usageLabel} useFarmFood 请求已拦截：本批次没有可消耗库存")
            return SpecialFoodBatchResult(success = false)
        }
        val currentBatchArray = buildSpecialFoodRequest(plan.uses)
        if (currentBatchArray.length() == 0) {
            Log.farm("${usageLabel} useFarmFood 请求已拦截：请求体为空")
            return SpecialFoodBatchResult(success = false)
        }
        val estimatedText = plan.estimatedProduce?.let { formatSpecialFoodProduce(it) } ?: "未知"
        val targetText = remainingTarget?.let { "，目标差额${formatSpecialFoodProduce(it)}颗" } ?: ""
        if (plan.unknownProbe) {
            Log.farm("${usageLabel}目标补蛋：探测未知收益美食[$usedNames]")
        } else if (remainingTarget != null) {
            val reachText = if (plan.reachesTarget) "预计达标" else "预计未达标"
            Log.farm("${usageLabel}目标补蛋：选择[$usedNames]#预估${estimatedText}颗，$reachText$targetText")
        }

        val single = plan.uses.singleOrNull()
        val res = if (single?.cuisineType == "AI_KITCHEN") {
            AntFarmRpcCall.useFarmFood(single.cookbookId, single.cuisineId, single.cuisineType, single.resultLevel)
        } else AntFarmRpcCall.useFarmFood(currentBatchArray)
        val joRes = JSONObject(res)
        if (!ResChecker.checkRes(TAG, joRes)) {
            val memo = extractFarmRpcMessage(joRes)
            val resultCode = extractFarmRpcErrorCode(joRes)
            if (resultCode == "U05" && single != null) {
                val stock = findSpecialFoodStock(stockList, single.cookbookId, single.cuisineId,
                    single.cuisineType, single.resultLevel)
                if (stock != null) {
                    Log.error(TAG, "美食使用失败[$usedNames] code=$resultCode response=$res；该菜今日不再尝试")
                    Status.setFlagToday(stock.unavailableFlag)
                    stockList.remove(stock)
                    return SpecialFoodBatchResult(success = false, unavailable = true)
                }
            }
            val staleStock = resultCode == "A06" || memo.contains("高级饲料持有不足") || memo.contains("持有不足")
            val classification = classifyFarmRpcFailure(joRes)
            val authLikeSnapshot = ApplicationHookConstants.getLatestAuthLikeOfflineSnapshot()
            if (isSpecialFoodRiskFailure(joRes, authLikeSnapshot)) {
                logSpecialFoodRiskStopCurrentRound(guardScene, joRes, authLikeSnapshot)
            }
            Log.farm(
                "美食使用失败，停止后续操作: ${formatFarmHighRiskFailure("useFarmFood", joRes, classification)}"
            )
            if (staleStock) {
                Log.farm("美食库存疑似已变化，放弃当前库存计划，避免重复请求")
            }
            onFailure?.invoke(farmResourceFailure("useFarmFood", joRes))
            return SpecialFoodBatchResult(success = false)
        }

        val foodEffect = joRes.optJSONObject("foodEffect")
        val deltaProduce = foodEffect?.optDouble("deltaProduce", 0.0) ?: 0.0
        val targetProduce = foodEffect?.optDouble("targetProduce", Double.NaN) ?: Double.NaN
        if (remainingTarget != null && deltaProduce <= SPECIAL_FOOD_PRODUCE_EPS)
            onFailure?.invoke(TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "useFarmFood", message = "补蛋收益未确认", raw = res))
        if (!targetProduce.isNaN()) {
            benevolenceScore = targetProduce
        }
        learnSpecialFoodProduce(plan.uses, deltaProduce)
        updateSpecialFoodStockAfterUse(stockList, joRes, plan.uses)

        val targetProduceText = if (targetProduce.isNaN()) "" else "，使用后进度${formatSpecialFoodProduce(targetProduce)}"
        Log.farm(
            "批量使用美食🍱[$usedNames]#预估${estimatedText}颗，实际加速${formatSpecialFoodProduce(deltaProduce)}颗爱心鸡蛋$targetProduceText"
        )
        return SpecialFoodBatchResult(
            success = true,
            usedCount = usedCount,
            deltaProduce = deltaProduce
        )
    }

    private fun buildSpecialFoodRequest(uses: List<SpecialFoodUse>): JSONArray {
        val request = JSONArray()
        for (use in uses) {
            if (use.count <= 0) {
                continue
            }
            val snack = JSONObject()
            snack.put("cookbookId", use.cookbookId)
            snack.put("cuisineId", use.cuisineId)
            if (use.cuisineType.isNotEmpty()) snack.put("cuisineType", use.cuisineType)
            if (use.resultLevel.isNotEmpty()) snack.put("resultLevel", use.resultLevel)
            snack.put("count", use.count)
            snack.put("useCuisine", true)
            request.put(snack)
        }
        return request
    }

    private fun learnSpecialFoodProduce(uses: List<SpecialFoodUse>, deltaProduce: Double) {
        if (deltaProduce <= SPECIAL_FOOD_PRODUCE_EPS) {
            return
        }
        val countByCuisine = linkedMapOf<String, Int>()
        val nameByCuisine = linkedMapOf<String, String>()
        for (use in uses) {
            countByCuisine[use.cuisineId] = (countByCuisine[use.cuisineId] ?: 0) + use.count
            nameByCuisine[use.cuisineId] = use.name
        }
        if (countByCuisine.size == 1) {
            val cuisineId = countByCuisine.keys.first()
            val count = countByCuisine[cuisineId] ?: return
            val unitProduce = deltaProduce / count
            if (unitProduce > SPECIAL_FOOD_PRODUCE_EPS) {
                specialFoodUnitProduce[cuisineId] = unitProduce
                Log.farm("美食收益学习🍱[${nameByCuisine[cuisineId] ?: cuisineId}]#单个${formatSpecialFoodProduce(unitProduce)}颗")
            }
            return
        }

        var knownProduce = 0.0
        val unknownCuisineIds = mutableListOf<String>()
        for ((cuisineId, count) in countByCuisine) {
            val unitProduce = specialFoodUnitProduce[cuisineId]
            if (unitProduce != null && unitProduce > SPECIAL_FOOD_PRODUCE_EPS) {
                knownProduce += unitProduce * count
            } else {
                unknownCuisineIds.add(cuisineId)
            }
        }

        if (unknownCuisineIds.isEmpty()) {
            val diff = deltaProduce - knownProduce
            val diffText = if (abs(diff) > 0.01) "，偏差${formatSpecialFoodProduce(diff)}" else ""
            Log.farm("美食收益校验🍱[${formatSpecialFoodUses(uses)}]#预估${formatSpecialFoodProduce(knownProduce)}，实际${formatSpecialFoodProduce(deltaProduce)}$diffText")
            return
        }

        if (unknownCuisineIds.size == 1) {
            val cuisineId = unknownCuisineIds.first()
            val unknownCount = countByCuisine[cuisineId] ?: return
            val inferredProduce = (deltaProduce - knownProduce) / unknownCount
            if (inferredProduce > SPECIAL_FOOD_PRODUCE_EPS) {
                specialFoodUnitProduce[cuisineId] = inferredProduce
                Log.farm("美食收益学习🍱[${nameByCuisine[cuisineId] ?: cuisineId}]#反推单个${formatSpecialFoodProduce(inferredProduce)}颗")
            }
            return
        }

        Log.farm("美食收益学习：本批混合多个未知美食，仅记录总增量${formatSpecialFoodProduce(deltaProduce)}颗，不反推单品收益")
    }

    private fun updateSpecialFoodStockAfterUse(
        stockList: MutableList<SpecialFoodStock>,
        response: JSONObject,
        uses: List<SpecialFoodUse>
    ) {
        var updatedByServer = false
        val foodEffect = response.optJSONObject("foodEffect")
        val batchFoodInfos = response.optJSONArray("useBatchFoodInfoVos")
            ?: foodEffect?.optJSONArray("useBatchFoodInfoVos")
        if (batchFoodInfos != null) {
            for (i in 0 until batchFoodInfos.length()) {
                val item = batchFoodInfos.optJSONObject(i) ?: continue
                val cuisineId = item.optString("cuisineId")
                val cookbookId = item.optString("cookbookId")
                val foodCount = when {
                    item.has("foodCount") -> item.optInt("foodCount", -1)
                    item.has("count") -> item.optInt("count", -1)
                    else -> -1
                }
                if (foodCount < 0) {
                    continue
                }
                val stock = findSpecialFoodStock(stockList, cookbookId, cuisineId,
                    item.optString("cuisineType"), item.optString("resultLevel")) ?: continue
                stock.count = foodCount.coerceAtLeast(0)
                updatedByServer = true
            }
        }

        if (!updatedByServer && uses.size == 1) {
            val foodCount = when {
                response.has("foodCount") -> response.optInt("foodCount", -1)
                foodEffect?.has("foodCount") == true -> foodEffect.optInt("foodCount", -1)
                response.has("count") -> response.optInt("count", -1)
                foodEffect?.has("count") == true -> foodEffect.optInt("count", -1)
                else -> -1
            }
            if (foodCount >= 0) {
                val use = uses.first()
                val stock = findSpecialFoodStock(stockList, use.cookbookId, use.cuisineId, use.cuisineType, use.resultLevel)
                if (stock != null) {
                    stock.count = foodCount.coerceAtLeast(0)
                    updatedByServer = true
                }
            }
        }

        if (!updatedByServer) {
            for (use in uses) {
                val stock = findSpecialFoodStock(stockList, use.cookbookId, use.cuisineId, use.cuisineType, use.resultLevel) ?: continue
                stock.count = (stock.count - use.count).coerceAtLeast(0)
            }
        }
        stockList.removeAll { it.count <= 0 }
    }

    private fun findSpecialFoodStock(
        stockList: List<SpecialFoodStock>,
        cookbookId: String,
        cuisineId: String,
        cuisineType: String,
        resultLevel: String
    ): SpecialFoodStock? {
        return stockList.singleOrNull {
            it.cuisineId == cuisineId && (cookbookId.isBlank() || it.cookbookId == cookbookId) &&
                (cuisineType.isBlank() || it.cuisineType == cuisineType) &&
                (resultLevel.isBlank() || it.resultLevel == resultLevel)
        }
    }

    private fun estimateSpecialFoodUses(uses: List<SpecialFoodUse>): Double? {
        var estimatedProduce = 0.0
        for (use in uses) {
            val unitProduce = specialFoodUnitProduce[use.cuisineId]
            if (unitProduce == null || unitProduce <= SPECIAL_FOOD_PRODUCE_EPS) {
                return null
            }
            estimatedProduce += unitProduce * use.count
        }
        return estimatedProduce
    }

    private fun countSpecialFoodUses(uses: List<SpecialFoodUse>): Int {
        var count = 0
        for (use in uses) {
            count += use.count
        }
        return count
    }

    private fun SpecialFoodStock.toSpecialFoodUse(count: Int): SpecialFoodUse {
        return SpecialFoodUse(
            cookbookId = cookbookId,
            cuisineId = cuisineId,
            cuisineType = cuisineType,
            resultLevel = resultLevel,
            name = name,
            count = count
        )
    }

    private fun formatSpecialFoodUses(uses: List<SpecialFoodUse>): String {
        return uses.joinToString(" + ") { "${it.name}x${it.count}" }
    }

    private fun formatSpecialFoodProduce(value: Double): String {
        return String.format(Locale.US, "%.2f", value)
    }

    internal fun drawLotteryPlus(allowSnackExchange: Boolean = false): Boolean {
        var taskKey: String? = null
        try {
            if (ApplicationHookConstants.isOffline()) return false
            val userId = UserMap.currentUid
            val home = JSONObject(AntFarmRpcCall.enterFarm(userId, userId))
            if (!ResChecker.checkRes(TAG, "七日礼包查询失败:", home)) return false
            val lottery = home.optJSONObject("lotteryPlusInfo") ?: return false
            val itemId = lottery.getString("itemId")
            val items = lottery.optJSONObject("userSevenDaysGiftsItem")?.optJSONArray("userEverydayGiftItems") ?: return false
            val item = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
                .firstOrNull { it.optString("itemId") == itemId } ?: return false
            if (item.optBoolean("received")) return false
            val key = "lotteryPlus:${lottery.getString("activityId")}:$itemId"
            if (key in farmAwardNoProgressIds || TaskBlacklist.isTaskInBlacklist(farmTaskBlacklistModule, key)) return false
            val description = item.optString("singleDesc")
            val amount = item.optInt("awardCount")
            if (description.contains("饲料") && (amount <= 0 ||
                    !prepareFarmAwardCapacity(amount, allowSnackExchange)
                )
            ) return false
            taskKey = key
            farmAwardNoProgressIds.add(key)
            TaskExecutionReport.current()?.ensureCurrent()
            if (ApplicationHookConstants.isOffline()) return false
            val response = JSONObject(AntFarmRpcCall.drawLotteryPlus())
            val receivedItems = response.optJSONObject("lotteryPlusInfo")
                ?.optJSONObject("userSevenDaysGiftsItem")?.optJSONArray("userEverydayGiftItems")
            val receivedItem = (0 until (receivedItems?.length() ?: 0)).mapNotNull { receivedItems?.optJSONObject(it) }
                .firstOrNull { it.optString("itemId") == itemId }
            if (ResChecker.checkRes(TAG, "七日礼包领取失败:", response) && receivedItem?.optBoolean("received") == true) {
                Log.farm("惊喜礼包🎁[$description]已领取")
                specialFoodCuisineSnapshot = null
                return true
            }
            val results = receivedItem?.optJSONArray("bonusResultList")
            val failures = (0 until (results?.length() ?: 0)).mapNotNull { results?.optJSONObject(it) }
                .filter { it.opt("success") == false }
            Log.error(TAG, "七日礼包领取失败 activity=${lottery.optString("activityId")} itemId=$itemId " +
                "received=${receivedItem?.opt("received")} 发放结果=$failures raw=$response")
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent()
                TaskExecutionReport.current()?.recordException()
                if (failures.isEmpty() || failures.any { it.optString("errorCode") != "367" }) {
                    TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, key, "七日礼包")
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "drawLotteryPlus err:", t)
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent()
                taskKey?.let { TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, it, "七日礼包") }
                TaskExecutionReport.current()?.recordException()
            }
        }
        return false
    }

    /**
     * 送麦子
     */
    internal suspend fun visit() {
        val pendingInvalidUserIds = linkedSetOf<String>()
        try {
            val map = visitFriendList?.resolvedCountMap() ?: emptyMap()
            if (map.isEmpty()) return
            val currentUid = UserMap.currentUid
            for (entry in map.entries.shuffled()) {
                val userId = entry.key.trim()
                val count = entry.value
                // 跳过自己和非法数量
                if (userId.isBlank() || userId == currentUid || count <= 0) continue
                // 限制最大访问次数
                val visitCount = min(count, 3)
                // 如果今天还可以访问
                if (Status.canVisitFriendToday(userId, visitCount)) {
                    val remaining = visitFriend(userId, visitCount, pendingInvalidUserIds)
                    if (remaining > 0) {
                        Status.visitFriendToday(userId, remaining)
                    }
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("visit 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "visit err:",t)
        } finally {
            flushInvalidFriendSelections(pendingInvalidUserIds, "送麦子")
        }
    }

    private fun enterFriendFarmIfAvailable(
        userId: String?,
        sceneName: String,
        pendingInvalidUserIds: MutableSet<String>? = null
    ): JSONObject? {
        val safeUserId = FriendGuard.normalizeUserId(userId) ?: return null
        if (FriendGuard.shouldSkipFriend(safeUserId, TAG, sceneName)) {
            return null
        }
        val jo = JSONObject(AntFarmRpcCall.enterFarm(safeUserId, safeUserId))
        if (ApplicationHookConstants.isOffline()) {
            Log.farm("$sceneName 检测到离线模式，停止继续访问好友庄园")
            return null
        }
        val memo = jo.optString("memo")
        if (jo.optString("resultCode") == "304" || memo.contains("查询庄园不存在")) {
            FriendCapabilityRecorder.record(
                safeUserId,
                "FARM",
                FriendCapabilityState.NOT_OPEN,
                "AntFarm.enterFarm",
                memo.ifBlank { "查询庄园不存在" }
            )
            Log.farm("$sceneName 跳过[${UserMap.getMaskName(safeUserId) ?: safeUserId}]：对方未开通蚂蚁庄园")
            return null
        }
        if (pendingInvalidUserIds != null && queueInvalidFriendSelection(safeUserId, jo, sceneName, pendingInvalidUserIds)) {
            return null
        }
        if (ResChecker.checkRes(TAG, jo)) {
            FriendCapabilityRecorder.record(safeUserId, "FARM", FriendCapabilityState.OPEN, "AntFarm.enterFarm")
            return jo
        }
        Log.error(TAG, "$sceneName 进入好友庄园失败[$safeUserId]> $jo")
        return null
    }


    private suspend fun visitFriend(
        userId: String?,
        count: Int,
        pendingInvalidUserIds: MutableSet<String>
    ): Int {
        var visitedTimes = 0
        try {
            var jo = enterFriendFarmIfAvailable(userId, "送麦子", pendingInvalidUserIds)
            if (jo != null) {
                val farmVO = jo.getJSONObject("farmVO")
                foodStock = farmVO.getInt("foodStock")
                val subFarmVO = farmVO.getJSONObject("subFarmVO")
                if (subFarmVO.optBoolean("visitedToday", true)) return 3
                val farmId = subFarmVO.getString("farmId")
                for (i in 0..<count) {
                    if (foodStock < 10) break
                    jo = JSONObject(AntFarmRpcCall.visitFriend(farmId))
                    if (ResChecker.checkRes(TAG, jo)) {
                        foodStock = jo.getInt("foodStock")
                        Log.farm("赠送麦子🌾[" + UserMap.getMaskName(userId) + "]#" + jo.getInt("giveFoodNum") + "g")
                        visitedTimes++
                        if (jo.optBoolean("isReachLimit")) {
                            Log.farm("今日给[" + UserMap.getMaskName(userId) + "]送麦子已达上限"
                            )
                            visitedTimes = 3
                            break
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("visitFriend 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "visitFriend err:",t)
        }
        return visitedTimes
    }

    private fun queueInvalidFriendSelection(
        userId: String?,
        response: JSONObject?,
        sceneName: String,
        pendingInvalidUserIds: MutableSet<String>
    ): Boolean {
        if (userId.isNullOrEmpty() || response == null || userId == UserMap.currentUid) {
            return false
        }
        val resultCode = response.optString("resultCode")
        val memo = response.optString("memo")
        if (resultCode != "302" && !memo.contains("非好友")) {
            return false
        }
        if (pendingInvalidUserIds.add(userId)) {
            FriendRepository.markRemoved(UserMap.currentUid, userId)
            Log.farm("$sceneName 检测到[$userId]已非好友，已标记为失效好友")
        }
        return true
    }

    private fun flushInvalidFriendSelections(invalidUserIds: Set<String>, sceneName: String) {
        if (invalidUserIds.isEmpty()) {
            return
        }
        Log.farm("$sceneName 已标记 ${invalidUserIds.size} 个失效好友，后续好友选择会自动过滤")
    }

    private fun shouldAcceptGift(subFarmVO: JSONObject): Boolean {
        if (subFarmVO.has("giftRecord")) {
            return true
        }
        val giveFoodInfo = subFarmVO.optJSONObject("giveFoodInfo")
        if (giveFoodInfo == null) {
            Log.farm("庄园收礼跳过：未找到 giftRecord/giveFoodInfo，当前接口结构未命中")
            return false
        }
        val giveFoodSum = giveFoodInfo.optInt("giveFoodSum", 0)
        val lastAcceptFoodNum = giveFoodInfo.optInt("lastAcceptFoodNum", 0)
        val pendingFoodNum = giveFoodSum - lastAcceptFoodNum
        if (pendingFoodNum <= 0) {
            Log.farm("庄园收礼跳过：giveFoodInfo 显示当前无可领取麦子/稻子")
            return false
        }
        return true
    }

    private fun acceptGift() {
        try {
            val jo = JSONObject(AntFarmRpcCall.acceptGift())
            if (ResChecker.checkRes(TAG, jo)) {
                val receiveFoodNum = jo.getInt("receiveFoodNum")
                Log.farm("收取麦子🌾[" + receiveFoodNum + "g]")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "acceptGift err:",t)
        }
    }

    /**
     * 贴贴小鸡
     *
     * @param queryDayStr 日期，格式：yyyy-MM-dd
     */
    private fun diaryTietze(@Suppress("SameParameterValue") queryDayStr: String?) {
        val diaryDateStr: String?
        try {
            var jo = JSONObject(AntFarmRpcCall.queryChickenDiary(queryDayStr))
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                val chickenDiary = data.getJSONObject("chickenDiary")
                diaryDateStr = chickenDiary.getString("diaryDateStr")
                if (data.has("hasTietie")) {
                    if (!data.optBoolean("hasTietie", true)) {
                        jo = JSONObject(AntFarmRpcCall.diaryTietie(diaryDateStr, "NEW"))
                        if (ResChecker.checkRes(TAG, jo)) {
                            val prizeType = jo.getString("prizeType")
                            val prizeNum = jo.optInt("prizeNum", 0)
                            Log.farm("[$diaryDateStr]贴贴小鸡💞[$prizeType*$prizeNum]")
                        } else {
                            Log.farm("贴贴小鸡失败:")
                            Log.farm("[${jo.getString("memo")}]: $jo")
                        }
                        if (!chickenDiary.has("statisticsList")) return
                        val statisticsList = chickenDiary.getJSONArray("statisticsList")
                        if (statisticsList.length() > 0) {
                            for (i in 0..<statisticsList.length()) {
                                val tietieStatus = statisticsList.getJSONObject(i)
                                val tietieRoleId = tietieStatus.getString("tietieRoleId")
                                jo = JSONObject(
                                    AntFarmRpcCall.diaryTietie(
                                        diaryDateStr,
                                        tietieRoleId
                                    )
                                )
                                if (ResChecker.checkRes(TAG, jo)) {
                                    val prizeType = jo.getString("prizeType")
                                    val prizeNum = jo.optInt("prizeNum", 0)
                                    Log.farm("[$diaryDateStr]贴贴小鸡💞[$prizeType*$prizeNum]")
                                } else {
                                    Log.farm("贴贴小鸡失败:")
                                    Log.farm("[${jo.getString("memo")}]: $jo")
                                }
                            }
                        }
                    }
                }
            } else {
                Log.farm("贴贴小鸡-获取小鸡日记详情 err:")
                Log.farm("[${jo.getString("resultDesc")}]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryChickenDiary err:",t)
        }
    }

    /**
     * 点赞小鸡日记
     *
     */
    private fun collectChickenDiary(queryDayStr: String?): String? {
        var diaryDateStr: String? = null
        try {
            var jo = JSONObject(AntFarmRpcCall.queryChickenDiary(queryDayStr))
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                val chickenDiary = data.getJSONObject("chickenDiary")
                diaryDateStr = chickenDiary.getString("diaryDateStr")
                // 点赞小鸡日记
                if (!chickenDiary.optBoolean("collectStatus", true)) {
                    val diaryId = chickenDiary.getString("diaryId")
                    jo = JSONObject(AntFarmRpcCall.collectChickenDiary(diaryId))
                    if (jo.optBoolean("success", true)) {
                        Log.farm("[$diaryDateStr]点赞小鸡日记💞成功")
                    }
                }
            } else {
                Log.farm("日记点赞-获取小鸡日记详情 err:")
                Log.farm("[${jo.getString("resultDesc")}]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryChickenDiary err:",t)
        }
        return diaryDateStr
    }

    private suspend fun queryChickenDiaryList(
        queryMonthStr: String?,
        `fun`: (String?) -> String?
    ): Boolean {
        var hasPreviousMore = false
        try {
            var jo: JSONObject?
            jo = if (queryMonthStr.isNullOrEmpty()) {
                JSONObject(AntFarmRpcCall.queryChickenDiaryList())
            } else {
                JSONObject(AntFarmRpcCall.queryChickenDiaryList(queryMonthStr))
            }
            if (ResChecker.checkRes(TAG, jo)) {
                jo = jo.getJSONObject("data")
                hasPreviousMore = jo.optBoolean("hasPreviousMore", false)
                val chickenDiaryBriefList = jo.optJSONArray("chickenDiaryBriefList")
                if (chickenDiaryBriefList != null && chickenDiaryBriefList.length() > 0) {
                    for (i in chickenDiaryBriefList.length() - 1 downTo 0) {
                        jo = chickenDiaryBriefList.getJSONObject(i)
                        if (!jo.optBoolean("read", true) ||
                            !jo.optBoolean("collectStatus")
                        ) {
                            val dateStr = jo.getString("dateStr")
                            `fun`(dateStr)
                        }
                    }
                }
            } else {
                Log.farm("[${jo.getString("resultDesc")}]: $jo")
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("queryChickenDiaryList 协程被取消")
            throw e
        } catch (t: Throwable) {
            hasPreviousMore = false
            Log.printStackTrace(TAG, "queryChickenDiaryList err:",t)
        }
        return hasPreviousMore
    }

    internal suspend fun doChickenDiary() {
        if (diaryTietie?.value == true) { // 贴贴小鸡
            diaryTietze("")
        }

        // 小鸡日记点赞
        var dateStr: String? = null
        var yearMonth = YearMonth.now()
        var previous = false
        try {
            val collectType =
                collectChickenDiary?.value ?: collectChickenDiary?.defaultValue ?: collectChickenDiaryType.CLOSE
            if (collectType >= collectChickenDiaryType.ONCE) {
                dateStr = collectChickenDiary("")
            }
            if (collectType >= collectChickenDiaryType.MONTH) {
                if (dateStr == null) {
                    Log.error(TAG, "小鸡日记点赞-dateStr为空，使用当前日期")
                } else {
                    yearMonth = YearMonth.from(LocalDate.parse(dateStr))
                }
                previous = queryChickenDiaryList(
                    yearMonth.toString()
                ) { queryDayStr ->
                    this.collectChickenDiary(queryDayStr)
                }
            }
            if (collectType >= collectChickenDiaryType.ALL) {
                while (previous) {
                    yearMonth = yearMonth.minusMonths(1)
                    previous = queryChickenDiaryList(
                        yearMonth.toString()
                    ) { queryDayStr ->
                        this.collectChickenDiary(queryDayStr)
                    }
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
             Log.farm("doChickenDiary 协程被取消")
            throw e
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "doChickenDiary err:",e)
        }
    }

    internal fun visitAnimal() {
        try {
            val response = AntFarmRpcCall.visitAnimal()
            if (response.isNullOrEmpty()) {
                Log.farm("visitAnimal: 收到空响应")
                return
            }
            var jo = JSONObject(response)
            if (ResChecker.checkRes(TAG, jo)) {
                if (!jo.has("talkConfigs")) return
                val talkConfigs = jo.getJSONArray("talkConfigs")
                val talkNodes = jo.getJSONArray("talkNodes")
                val data = talkConfigs.getJSONObject(0)
                val farmId = data.getString("farmId")

                val response2 = AntFarmRpcCall.feedFriendAnimalVisit(farmId)
                if (response2.isNullOrEmpty()) {
                    Log.farm("feedFriendAnimalVisit: 收到空响应")
                    return
                }
                jo = JSONObject(response2)
                if (ResChecker.checkRes(TAG, jo)) {
                    for (i in 0..<talkNodes.length()) {
                        jo = talkNodes.getJSONObject(i)
                        if ("FEED" != jo.getString("type")) continue
                        val consistencyKey = jo.getString("consistencyKey")

                        val response3 = AntFarmRpcCall.visitAnimalSendPrize(consistencyKey)
                        if (response3.isNullOrEmpty()) continue // 静默跳过，继续处理下一个
                        jo = JSONObject(response3)
                        if (ResChecker.checkRes(TAG, jo)) {
                            val prizeName = jo.getString("prizeName")
                            Log.farm("小鸡到访💞[$prizeName]")
                        } else {
                            Log.farm("[${jo.getString("memo")}]: $jo")
                        }
                    }
                } else {
                    Log.farm("[${jo.getString("memo")}]: $jo")
                }
            } else {
                Log.farm("[${jo.getString("resultDesc")}]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "visitAnimal err:",t)
        }
    }

    /* 雇佣好友小鸡；同一资源流程复用排行和已访问候选。 */
    internal fun hireAnimal(
        friendRankings: MutableList<JSONObject> = mutableListOf(),
        visitedFriends: MutableSet<String> = mutableSetOf(),
    ): TaskFlowActionResult {
        var progressed = false
        try {
            var failure: TaskFlowActionResult? = null
            syncAnimalStatus(ownerFarmId) { failure = it }
            failure?.let { return it }
            val currentAnimals = checkNotNull(animals)
            if (currentAnimals.any { it.animalInteractStatus == "BEHIRING" }) {
                return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = false)
            }
            if (currentAnimals.size >= 3) return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = false)
            if (foodStock < requiredFarmFoodReserve(1)) return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING,
                message = "雇佣及饲料预留需${requiredFarmFoodReserve(1)}g，当前${foodStock}g")
            val selected = hireAnimalList?.resolvedIds() ?: emptySet()
            if (hireAnimalType?.value == HireAnimalType.HIRE && selected.isEmpty()) {
                return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, message = "未选择雇佣好友")
            }
            if (friendRankings.isEmpty()) {
                var start = 0
                do {
                    if (ApplicationHookConstants.isOffline()) return TaskFlowActionResult.defer(
                        DeferredReason.PREREQUISITE_PENDING, message = "离线，保留雇佣")
                    val response = JSONObject(AntFarmRpcCall.rankingList(start))
                    if (!ResChecker.checkRes(TAG, "雇佣排行查询失败:", response)) {
                        failure = farmResourceFailure("rankingList", response)
                        break
                    }
                    val page = response.getJSONArray("rankingList")
                    for (index in 0 until page.length()) friendRankings.add(page.getJSONObject(index))
                    if (!response.getBoolean("hasNext")) break
                    if (page.length() == 0) {
                        failure = TaskFlowActionResult.failure(TaskRpcFailureType.RETRYABLE_RPC,
                            rpc = "rankingList", message = "雇佣排行非末页为空", raw = response.toString())
                        Log.error(TAG, "雇佣排行查询不完整:$response")
                        break
                    }
                    start += page.length()
                } while (!ApplicationHookConstants.isOffline())
                friendRankings.shuffle()
            }
            for (friend in friendRankings) {
                if (ApplicationHookConstants.isOffline() || (animals?.size ?: 3) >= 3 || foodStock < requiredFarmFoodReserve(1)) break
                val userId = friend.getString("userId")
                if (userId in visitedFriends || userId == UserMap.currentUid ||
                    FriendGuard.shouldSkipFriend(userId, TAG, "雇佣小鸡")) continue
                val included = userId in selected
                if (if (hireAnimalType?.value == HireAnimalType.DONT_HIRE) included else !included) continue
                val actions = friend.optJSONArray("actionTypeList")
                val canHire = (0 until (actions?.length() ?: 0)).any { actions?.optString(it) == "can_hire_action" } ||
                    friend.optString("actionType") == "can_hire_action" || friend.optBoolean("canGrabHire", false)
                if (!canHire) continue
                val result = hireAnimalAction(userId)
                progressed = progressed || result.progressChanged
                if (result.code != "I01") visitedFriends.add(userId)
                if (result.stopCurrentRound || result.success && animals?.any { it.animalInteractStatus == "BEHIRING" } == true) {
                    return result.copy(progressChanged = progressed)
                }
                if (!result.success && result.deferredReason == null) {
                    Log.error(TAG, "雇佣小鸡失败[$userId]:$result")
                    failure = failure ?: result
                }
                if (result.code in setOf("I01", "I07")) break
            }
            failure?.let { return it.copy(progressChanged = progressed) }
            return if ((animals?.size ?: 0) >= 3) TaskFlowActionResult.success(progressChanged = progressed)
            else TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING,
                message = "可用雇佣候选或饲料不足，等待资源变化", progressChanged = progressed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "hireAnimal err:", t)
            return TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                rpc = "hireAnimal", message = t.message.orEmpty(), raw = t.toString()).copy(progressChanged = progressed)
        }
    }

    private fun registerHiredWorkAnimals(animals: JSONArray) {
        for (index in 0 until animals.length()) {
            val animal = animals.optJSONObject(index) ?: continue
            if (animal.optString("subAnimalType") == "WORK") {
                registerHiredWorkAnimal(animal)
            }
        }
    }

    private fun registerHiredWorkAnimal(animal: JSONObject) {
        val animalId = animal.getString("animalId").trim()
        if (animalId.isBlank()) {
            return
        }
        val beHiredEndTime = animal.getLong("beHiredEndTime")
        val taskId = "HIRE|$animalId"
        val isNewTask = !hasChildTask(taskId)
        scheduleFarmChildTask(taskId, "HIRE", beHiredEndTime)
        if (isNewTask) {
            Log.farm("添加蹲点雇佣👷在[${TimeUtil.getCommonDate(beHiredEndTime)}]执行")
        }
    }

    private fun hireAnimalAction(userId: String): TaskFlowActionResult {
        val friend = enterFriendFarmIfAvailable(userId, "雇佣小鸡")
            ?: return TaskFlowActionResult.failure(TaskRpcFailureType.RETRYABLE_RPC,
                rpc = "enterFarm", message = "好友庄园状态未取得", detail = "userId=$userId")
        if (!ResChecker.checkRes(TAG, "读取雇佣候选失败:", friend)) return farmResourceFailure("enterFarm", friend)
        val farm = friend.getJSONObject("farmVO").getJSONObject("subFarmVO")
        val candidates = farm.getJSONArray("animals")
        var candidate: JSONObject? = null
        var fallback: JSONObject? = null
        for (index in 0 until candidates.length()) {
            val animal = candidates.getJSONObject(index)
            if (animal.optString("subAnimalType") == "WORK" ||
                animal.optJSONObject("animalStatusVO")?.optString("animalInteractStatus") != AnimalInteractStatus.HOME.name) continue
            fallback = fallback ?: animal
            val master = animal.optJSONObject("masterUserInfoVO")?.optString("userId").orEmpty()
            if (master.isBlank() || master == userId) {
                candidate = animal
                break
            }
        }
        val animal = candidate ?: fallback ?: return TaskFlowActionResult.defer(
            DeferredReason.PREREQUISITE_PENDING, message = "好友小鸡当前不可雇佣", detail = "userId=$userId")
        val animalId = animal.getString("animalId")
        val key = "hire:$animalId"
        if (TaskBlacklist.isTaskInBlacklist(farmTaskBlacklistModule, key)) {
            return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, message = "该小鸡命中当日黑名单")
        }
        val friendFarmId = farm.getString("farmId")
        val session = AccountSessionCoordinator.currentSession() ?: throw CancellationException("雇佣会话不可用")
        val identity = AccountSessionIdentity(session.userId, session.sessionEpoch)
        val detail = "userId=$userId animalId=$animalId"
        var stockFailure: TaskFlowActionResult? = null
        val status = syncAnimalStatus(ownerFarmId) { stockFailure = it }
        stockFailure?.let { return it }
        val stock = status?.optJSONObject("subFarmVO")?.optInt("foodStock", -1) ?: -1
        if (stock < 0) return TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            rpc = "syncAnimalStatus", message = "雇佣前未取得有效饲料库存", detail = detail)
        foodStock = stock
        val requiredFood = requiredFarmFoodReserve(1)
        if (foodStock < requiredFood) return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING,
            message = "雇佣及饲料预留需${requiredFood}g，当前${foodStock}g", detail = detail)
        val submitted = try {
            val response = JSONObject(AntFarmRpcCall.hireAnimal(friendFarmId, animalId))
            if (ResChecker.checkRes(TAG, "雇佣小鸡失败[$userId]:", response)) {
                response.optJSONArray("animals")?.let { registerHiredWorkAnimals(it) }
                TaskFlowActionResult.success().copy(raw = response.toString(), detail = detail)
            } else farmResourceFailure("hireAnimal", response).copy(detail = detail)
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(TAG, "雇佣小鸡请求失败[$animalId]", e)
            TaskFlowActionResult.failure(TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = e.message.orEmpty(), rpc = "hireAnimal", detail = detail)
        }

        var syncFailure: TaskFlowActionResult? = null
        if (submitted.code !in setOf("I01", "I05", "I07") && !ApplicationHookConstants.isOffline()) {
            syncAnimalStatus(ownerFarmId) { syncFailure = it }
            val hired = animals?.firstOrNull {
                it.animalId == animalId && it.subAnimalType == SubAnimalType.WORK.name && it.currentFarmId == ownerFarmId
            }
            if (syncFailure == null && hired != null) {
                Log.farm("雇佣小鸡👷[${UserMap.getMaskName(userId)}]${if (hired.animalInteractStatus == "BEHIRING") "已受理，正在入场" else "已确认入场"}")
                return TaskFlowActionResult.success()
            }
            syncFailure?.let { Log.error(TAG, "雇佣后状态查询失败:$it") }
        }

        if (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted &&
            AccountSessionCoordinator.isCurrentSession(identity.userId, identity.sessionEpoch)
        ) {
            AccountSessionCoordinator.withCurrentSession(identity) {
                TaskBlacklist.addToBlacklist(farmTaskBlacklistModule, key, "雇佣小鸡")
            }
            TaskExecutionReport.current()?.recordException()
        }
        return if (submitted.success) TaskFlowActionResult.failure(
            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            message = "雇佣后本轮未确认入场", rpc = "hireAnimal", raw = submitted.raw, detail = detail,
            stopCurrentRound = true,
        ) else submitted
    }

    private data class NpcAnimalSnapshot(
        val animal: Animal,
        val raw: JSONObject,
    )

    private data class NpcAnimalSyncResult(
        val animals: List<NpcAnimalSnapshot>,
    ) {
        val npcs: List<NpcAnimalSnapshot>
            get() = animals.filter { it.raw.optString("subAnimalType") == "NPC" }
        val npc: NpcAnimalSnapshot?
            get() = npcs.firstOrNull()

        fun find(animalId: String): NpcAnimalSnapshot? =
            npcs.firstOrNull { it.animal.animalId == animalId }
    }

    internal fun isZhimaPigeonConfigured(): Boolean =
        selectedNpcConfig() == NpcConfig.ZHIMA_PIGEON

    /**
     * 芝麻炼金已确认领取并反馈雇佣任务后，才允许庄园侧雇佣或切换到大表鸽。
     */
    internal suspend fun activateZhimaPigeonFromAlchemyTask(): TaskFlowActionResult = farmWorkflowQueue.submit {
        if (!isZhimaPigeonConfigured()) {
            return@submit TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, message = "未配置芝麻大表鸽")
        }
        if (hasPendingZhimaPigeonRewardReceipt()) {
            return@submit TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, message = "满产奖励仍待收取确认，暂缓新雇佣")
        }
        if (ownerFarmId.isNullOrBlank() && enterFarm() == null) {
            return@submit TaskFlowActionResult.failure(
                TaskRpcFailureType.RETRYABLE_RPC,
                message = "庄园状态未就绪，保留后续重试",
                rpc = "AntFarm.enterFarm",
            )
        }
        val result = handleNpcAnimalLogic()
        if (!result.success) return@submit result
        runNpcTaskFlow()
        if (hasPendingZhimaPigeonRewardReceipt()) {
            return@submit TaskFlowActionResult.defer(
                DeferredReason.STATE_CONFIRMATION,
                message = "满产遣返已发起，等待奖励确认",
                refreshAfterAction = true,
            )
        }
        result
    }

    /** 按用户选择维护单个NPC席位，待收奖励确认后才进入下一次雇佣。 */
    internal suspend fun handleNpcAnimalLogic(): TaskFlowActionResult {
        try {
            val targetConfig = selectedNpcConfig()
            if (targetConfig == NpcConfig.NONE) {
                return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, message = "未配置NPC")
            }

            val source = if (targetConfig == NpcConfig.ZHIMA_PIGEON) targetConfig.source else "H5"
            val syncResult = syncNpcAnimalStatus(source, "SYNC_NPC") ?: return TaskFlowActionResult.failure(
                TaskRpcFailureType.RETRYABLE_RPC, message = "NPC状态同步失败", rpc = "AntFarmRpcCall.syncAnimalStatus",
            )
            val targetNpc = syncResult.find(targetConfig.animalId)
            if (targetNpc != null) {
                checkNpcReward(targetNpc, targetConfig)
                return if (targetConfig == NpcConfig.ZHIMA_PIGEON &&
                    (hasPendingZhimaPigeonRewardReceipt() || targetNpc.raw.optBoolean("reachNpcBizRewardLimit") ||
                        targetNpc.raw.optDouble("npcBizReward", 0.0) >= 88.0)
                ) {
                    TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, message = "满产奖励待确认")
                } else {
                    TaskFlowActionResult.success(progressChanged = false)
                }
            }
            if (hasPendingZhimaPigeonRewardReceipt()) {
                return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, message = "大表鸽奖励待收取确认")
            }
            val currentNpc = selectReplaceableNpc(syncResult.npcs)

            if (currentNpc == null) {
                if (syncResult.npcs.isNotEmpty()) {
                    Log.farm("NPC小鸡🤖[现有NPC均有待领奖励，不遣返，等待后续回查]")
                    return TaskFlowActionResult.defer(DeferredReason.CHILD_TASK_PENDING, message = "现有NPC奖励待处理")
                }
                if (syncResult.animals.size >= 3) {
                    val worker = syncResult.animals.firstOrNull {
                        val animal = it.animal
                        if (it.raw.optString("subAnimalType") != SubAnimalType.WORK.name ||
                            animal.animalId.isNullOrBlank() || animal.masterFarmId.isNullOrBlank() ||
                            animal.masterFarmId == ownerFarmId || animal.currentFarmId != ownerFarmId ||
                            hasPendingNpcReward(it)) return@firstOrNull false
                        val userId = AntFarmRpcCall.farmId2UserId(animal.masterFarmId)
                        if (userId.isNullOrBlank() || FriendGuard.shouldSkipFriend(userId, TAG, "NPC腾位")) {
                            return@firstOrNull false
                        }
                        var excluded = sendBackAnimalList?.contains(userId) == true
                        if (sendBackAnimalType?.value == SendBackAnimalType.BACK) excluded = !excluded
                        !excluded
                    } ?: return TaskFlowActionResult.defer(
                        DeferredReason.PREREQUISITE_PENDING, "庄园已满且没有可替换的普通工鸡",
                    ).copy(submissionStarted = false)
                    val sent = JSONObject(AntFarmRpcCall.sendBackAnimal(
                        "NORMAL", worker.animal.animalId, worker.animal.currentFarmId, worker.animal.masterFarmId,
                    ))
                    if (!ResChecker.checkRes(TAG, sent)) return buildFarmTaskFailureResult(
                        sent, worker.animal.animalId.orEmpty(), "普通工鸡", "sendBackAnimal", "AntFarmRpcCall.sendBackAnimal",
                    )
                    val latest = syncNpcAnimalStatus(source, "SYNC_NPC_REPLACE") ?: return TaskFlowActionResult.failure(
                        TaskRpcFailureType.RETRYABLE_RPC, message = "普通工鸡遣返后状态查询失败", rpc = "AntFarmRpcCall.syncAnimalStatus",
                    )
                    if (latest.animals.size >= 3 || latest.animals.any { it.animal.animalId == worker.animal.animalId }) {
                        return TaskFlowActionResult.failure(
                            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = "普通工鸡遣返后席位未释放", rpc = "AntFarmRpcCall.sendBackAnimal",
                        )
                    }
                    Log.farm("NPC小鸡🤖[已遣返普通工鸡，为${targetConfig.nickName}腾出席位]")
                }
                Log.farm("NPC小鸡🤖[当前未雇佣，准备雇佣${targetConfig.nickName}]")
                return hireNpc(targetConfig)
            }

            val currentName = currentNpc.animal.masterUserInfoVO?.get("nickName") as? String ?: "未知NPC"
            Log.farm("NPC小鸡🤖[检测到${currentName}，目标是${targetConfig.nickName}，执行切换]")
            val sendBackRes =
                if (targetConfig == NpcConfig.ZHIMA_PIGEON) {
                    AntFarmRpcCall.sendBackNpcAnimal(
                        currentNpc.animal.animalId,
                        currentNpc.animal.currentFarmId,
                        currentNpc.animal.masterFarmId,
                        receiveNpcReward = false,
                        source = targetConfig.source,
                    )
                } else {
                    AntFarmRpcCall.sendBackNpcAnimal(
                        currentNpc.animal.animalId,
                        currentNpc.animal.currentFarmId,
                        currentNpc.animal.masterFarmId,
                    )
                }
            val sendBackJo = JSONObject(sendBackRes)
            if (ResChecker.checkRes(TAG, sendBackJo)) {
                val latest = syncNpcAnimalStatus(source, "SYNC_NPC_REPLACE") ?: return TaskFlowActionResult.failure(
                    TaskRpcFailureType.RETRYABLE_RPC, message = "遣返后NPC状态同步失败", rpc = "AntFarmRpcCall.syncAnimalStatus",
                )
                if (latest.animals.any { it.animal.animalId == currentNpc.animal.animalId } || latest.npcs.isNotEmpty()) {
                    Log.error(TAG, "NPC小鸡遣返ACK后席位仍占用，等待离场确认 animalId=${currentNpc.animal.animalId}")
                    return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, message = "遣返后仍在场，等待确认")
                }
                Log.farm("NPC小鸡🤖[已确认遣返${currentName}]")
                return hireNpc(targetConfig)
            } else {
                val classification = classifyFarmRpcFailure(sendBackJo)
                Log.error(
                    TAG,
                    "NPC小鸡遣返失败: ${formatFarmHighRiskFailure("sendBackNpc", sendBackJo, classification)}",
                )
                return buildFarmTaskFailureResult(sendBackJo, currentNpc.animal.animalId.orEmpty(), currentName, "sendBackNpc", "AntFarmRpcCall.sendBackNpcAnimal")
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "handleNpcAnimalLogic err:", t)
            return TaskFlowActionResult.failure(
                TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = t.message.orEmpty(), rpc = "AntFarm.handleNpcAnimalLogic",
            )
        }
    }

    /** 厨房和乐园动作完成后，按实际在场的NPC补收任务奖励并回查产出。 */
    internal fun runNpcTaskFlow() {
        if (ApplicationHookConstants.isOffline()) return
        // 已有庄园状态明确没有NPC时直接退出；尚未取得状态时仍需同步确认。
        if (animals?.none { it.subAnimalType == "NPC" } == true) return
        val initialSync = syncNpcAnimalStatus("H5", "SYNC__NPC_TASKLIST_INIT") ?: return
        for (snapshot in initialSync.npcs.distinctBy { it.animal.animalId }) {
            if (ApplicationHookConstants.isOffline()) return
            val config = NpcConfig.entries.firstOrNull {
                it != NpcConfig.NONE && it.animalId == snapshot.animal.animalId
            }
            if (config == null) {
                Log.error(TAG, "NPC小鸡未识别在场类型，保留现状 animalId=${snapshot.animal.animalId}")
                continue
            }
            if (config.taskSceneCode.isNotBlank()) {
                val result = TaskFlowEngine(NpcTaskFlowAdapter(config), roundSleepMs = 255L).run()
                if (result.interrupted || ApplicationHookConstants.isOffline()) return
            }
            val latestSync = syncNpcAnimalStatus(config.source, "SYNC__NPC_TASKLIST") ?: return
            latestSync.find(config.animalId)?.let {
                checkNpcReward(it, config)
            }
        }
    }

    private fun selectedNpcConfig(): NpcConfig =
        NpcConfig.getByIndex(npcAnimalType?.value ?: NpcConfig.NONE.ordinal)

    private fun syncNpcAnimalStatus(source: String, operTag: String): NpcAnimalSyncResult? {
        val farmId = ownerFarmId
        if (farmId.isNullOrBlank()) {
            Log.farm("NPC小鸡🤖[庄园farmId为空，无法同步NPC状态]")
            return null
        }

        return try {
            val response = AntFarmRpcCall.syncAnimalStatus(
                farmId,
                operTag,
                "QUERY_FARM_INFO",
                source,
            )
            val responseJo = JSONObject(response)
            if (!ResChecker.checkRes(TAG, responseJo)) {
                val classification = classifyFarmRpcFailure(responseJo)
                Log.error(
                    TAG,
                    "NPC小鸡状态同步失败: ${formatFarmHighRiskFailure("syncNpc", responseJo, classification)}",
                )
                return null
            }
            val animalsArray = responseJo.optJSONObject("subFarmVO")?.optJSONArray("animals") ?: run {
                Log.error(TAG, "NPC小鸡状态同步缺少subFarmVO.animals，无法确认到场或离场 raw=$responseJo")
                return null
            }
            val npcs = (0 until animalsArray.length()).map { index ->
                val raw = animalsArray.getJSONObject(index)
                NpcAnimalSnapshot(objectMapper.readValue(raw.toString(), Animal::class.java), raw)
            }
            animals = npcs.map { it.animal }.toTypedArray()
            NpcAnimalSyncResult(npcs)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "syncNpcAnimalStatus err", t)
            null
        }
    }

    private fun selectReplaceableNpc(npcs: List<NpcAnimalSnapshot>): NpcAnimalSnapshot? =
        npcs
            .asSequence()
            .filterNot(::hasPendingNpcReward)
            .minByOrNull { it.raw.optDouble("npcBizReward", 0.0) }

    private fun hasPendingNpcReward(snapshot: NpcAnimalSnapshot): Boolean =
        snapshot.raw.optBoolean("reachNpcBizRewardLimit", false) ||
            snapshot.raw.optDouble("npcBizReward", 0.0) > 0.0

    private fun hireNpc(config: NpcConfig): TaskFlowActionResult {
        try {
            if (config == NpcConfig.TAOJINBI_CHICKEN) {
                val visit = JSONObject(AntFarmRpcCall.npcVisitAnimal())
                if (!ResChecker.checkRes(TAG, visit)) {
                    return buildFarmTaskFailureResult(visit, config.animalId, config.nickName, "npcVisitAnimal", "AntFarmRpcCall.npcVisitAnimal")
                }
                if (visit.optJSONObject("npcVisitAnimal")?.optString("animalId") == config.animalId) {
                    val report = JSONObject(AntFarmRpcCall.npcVisitAnimalReport(config.animalId, "IMPRESSION"))
                    if (!ResChecker.checkRes(TAG, report)) {
                        return buildFarmTaskFailureResult(report, config.animalId, config.nickName, "IMPRESSION", "AntFarmRpcCall.npcVisitAnimalReport")
                    }
                }
            }
            val response = AntFarmRpcCall.hireNpcAnimal(config.animalId, config.source)
            val responseJo = JSONObject(response)
            if (ResChecker.checkRes(TAG, responseJo)) {
                val current = syncNpcAnimalStatus(config.source, "SYNC__NPC_TASKLIST_INIT")
                    ?: return TaskFlowActionResult.failure(
                        TaskRpcFailureType.RETRYABLE_RPC, message = "雇佣后状态查询失败", rpc = "AntFarmRpcCall.syncAnimalStatus",
                    )
                if (current.find(config.animalId) == null) {
                    return TaskFlowActionResult.defer(DeferredReason.STATE_CONFIRMATION, message = "雇佣请求已接受，等待到场确认")
                }
                if (config == NpcConfig.TAOJINBI_CHICKEN) {
                    val report = JSONObject(AntFarmRpcCall.npcVisitAnimalReport(config.animalId, "HIRE"))
                    if (!ResChecker.checkRes(TAG, report)) {
                        return buildFarmTaskFailureResult(report, config.animalId, config.nickName, "HIRE", "AntFarmRpcCall.npcVisitAnimalReport")
                    }
                }
                Log.farm("NPC小鸡🤖[成功雇佣${config.nickName}]")
                return TaskFlowActionResult.success(refreshAfterAction = true)
            }
            val classification = classifyFarmRpcFailure(responseJo)
            Log.error(
                TAG,
                "NPC小鸡雇佣失败: ${formatFarmHighRiskFailure("hireNpc", responseJo, classification)}",
            )
            return buildFarmTaskFailureResult(responseJo, config.animalId, config.nickName, "hireNpc", "AntFarmRpcCall.hireNpcAnimal")
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(TAG, "hireNpc err", e)
            return TaskFlowActionResult.failure(
                TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = e.message.orEmpty(), rpc = "AntFarmRpcCall.hireNpcAnimal",
            )
        }
    }

    private fun checkNpcReward(snapshot: NpcAnimalSnapshot, config: NpcConfig) {
        val currentReward = snapshot.raw.optDouble("npcBizReward", 0.0)
        val reachedLimit = snapshot.raw.optBoolean("reachNpcBizRewardLimit", false)
        val isFull = reachedLimit || (config == NpcConfig.ZHIMA_PIGEON && currentReward >= 88.0)

        if (!isFull) {
            Log.farm("NPC小鸡🤖[${config.nickName}工作中... 当前产出:$currentReward]")
            if (config == NpcConfig.ZHIMA_PIGEON) {
                val speed = snapshot.raw.optDouble("npcBizRewardProduceSpeed", 0.0)
                if (speed.isFinite() && speed > 0.0 && currentReward.isFinite()) {
                    val waitMs = kotlin.math.ceil((88.0 - currentReward) / speed * 1000.0).toLong()
                    if (waitMs > 0L && waitMs < Long.MAX_VALUE - System.currentTimeMillis()) {
                        deferFarmWork("zhimaPigeon", System.currentTimeMillis() + waitMs)
                        scheduleFarmPendingWork()
                    }
                }
            }
            return
        }

        val fullRewardMessage = if (config == NpcConfig.ZHIMA_PIGEON) {
            "遣返并等待88芝麻粒收取确认"
        } else if (selectedNpcConfig() == config) {
            "收取并离场，确认席位空闲后重雇"
        } else {
            "收取并离场"
        }
        Log.farm("NPC小鸡🤖[${config.nickName}产出已满($currentReward)，$fullRewardMessage]")
        if (config == NpcConfig.ZHIMA_PIGEON) {
            if (!markZhimaPigeonRewardReceiptPending()) return
        }
        val response = AntFarmRpcCall.sendBackNpcAnimal(
            snapshot.animal.animalId,
            snapshot.animal.currentFarmId,
            snapshot.animal.masterFarmId,
            receiveNpcReward = true,
            source = if (config == NpcConfig.ZHIMA_PIGEON) config.source else "H5",
        )
        val responseJo = JSONObject(response)
        if (!ResChecker.checkRes(TAG, responseJo)) {
            val classification = classifyFarmRpcFailure(responseJo)
            Log.error(
                TAG,
                "NPC小鸡满产领奖失败: ${formatFarmHighRiskFailure("sendBackNpc", responseJo, classification)}",
            )
            return
        }

        val afterSendBack = syncNpcAnimalStatus(config.source, "SYNC_AFTER_SEND_BACK_NPC") ?: return
        if (afterSendBack.find(config.animalId) != null) {
            Log.error(TAG, "NPC小鸡🤖[遣返请求已受理但未确认离场:${config.nickName}]")
            return
        }
        if (config == NpcConfig.ZHIMA_PIGEON) {
            Log.farm("芝麻大表鸽🤖[已遣返，等待芝麻信用收取88芝麻粒并回查确认]")
        } else {
            Log.farm("NPC小鸡🤖[${config.nickName}奖励领取并离场已确认]")
            if (selectedNpcConfig() == config && afterSendBack.npcs.isEmpty()) hireNpc(config)
        }
    }

    private inner class NpcTaskFlowAdapter(private val config: NpcConfig) : TaskFlowAdapter {
        override val moduleName: String = farmTaskBlacklistModule
        override val flowName: String = "${config.nickName}任务"
        private val taskSource = if (config == NpcConfig.ZHIMA_PIGEON) config.source else "H5"

        override fun query(): JSONObject = JSONObject(AntFarmRpcCall.listNpcFarmTask(taskSource, config.taskSceneCode))

        override fun isQuerySuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) && response.optJSONArray("farmTaskList") != null

        override fun onQueryFailed(response: JSONObject) {
            val classification = classifyFarmRpcFailure(response)
            Log.error(
                TAG,
                "$flowName[任务查询失败] ${formatFarmHighRiskFailure("listNpcFarmTask", response, classification)}",
            )
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val taskList = response.optJSONArray("farmTaskList") ?: return emptyList()
            return buildList {
                for (index in 0 until taskList.length()) {
                    val task = taskList.optJSONObject(index) ?: continue
                    add(
                        TaskFlowItem(
                            id = task.optString("taskId"),
                            title = task.optString("title"),
                            status = task.optString("taskStatus"),
                            type = task.optString("awardType"),
                            sceneCode = config.taskSceneCode,
                            raw = task,
                        ),
                    )
                }
            }
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
            TaskStatus.FINISHED.name -> TaskFlowPhase.REWARD_READY
            "RECEIVED" -> TaskFlowPhase.TERMINAL
            "TODO" -> if (item.raw?.optString("taskMode") == "VIEW" ||
                item.id in setOf("ZHIMA_NPC_VISIT_TASK", "TAOJINBI_NPC_GONGGE_TASK", "TAOJINBI_VIEW_TASK"))
                TaskFlowPhase.READY_TO_COMPLETE else TaskFlowPhase.BUSINESS_ACTION
            else -> TaskFlowPhase.BUSINESS_ACTION
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val bizKey = item.raw?.optString("bizKey").orEmpty()
            if (bizKey.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "NPC浏览任务缺少bizKey", raw = item.raw.toString(),
                    rpc = "AntFarmRpcCall.doFarmTask",
                )
            }
            val response = JSONObject(AntFarmRpcCall.doFarmTask(bizKey, item.sceneCode))
            if (!ResChecker.checkRes(TAG, response)) {
                return buildFarmTaskFailureResult(response, item.id, item.title, "doFarmTask", "AntFarmRpcCall.doFarmTask")
            }
            return TaskFlowActionResult.success(refreshAfterAction = true)
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val task = item.raw ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "NPC任务缺少原始数据",
                rpc = "AntFarmRpcCall.receiveNpcFarmTaskAward",
                detail = "taskId=${item.id} taskName=${item.title}",
            )
            val awardType = task.optString("awardType")
            if (item.id.isBlank() || awardType.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "NPC待领奖任务缺少taskId或awardType",
                    rpc = "AntFarmRpcCall.receiveNpcFarmTaskAward",
                    detail = "taskId=${item.id} taskName=${item.title} awardType=$awardType",
                )
            }

            val response = AntFarmRpcCall.receiveNpcFarmTaskAward(item.id, awardType, taskSource, config.taskSceneCode)
            val responseJo = JSONObject(response)
            if (ResChecker.checkRes(TAG, responseJo)) {
                Log.farm("${config.nickName}任务🤖[领取: ${item.title}，奖励: ${task.optInt("awardCount", 0)} $awardType]")
                return TaskFlowActionResult.success(refreshAfterAction = true)
            }
            return buildFarmTaskFailureResult(
                responseJo,
                item.id,
                item.title,
                "receiveNpcFarmTaskAward",
                "AntFarmRpcCall.receiveNpcFarmTaskAward",
            )
        }

        override fun logInfo(message: String) = Log.farm(message)

        override fun logError(message: String) = Log.error(TAG, message)
    }
    // 小鸡换装
    private fun listOrnaments() {
        try {
            val s = AntFarmRpcCall.queryLoveCabin(UserMap.currentUid)
            val jsonObject = JSONObject(s)
            if (ResChecker.checkRes(TAG, jsonObject)) {
                val ownAnimal = jsonObject.getJSONObject("ownAnimal")
                val currentOrnaments = ownAnimal.optJSONArray("ornaments")
                if (currentOrnaments != null && currentOrnaments.length() > 0) {
                    Log.farm("庄园小鸡💞[当前已穿戴装扮]")
                    Status.setOrnamentToday()
                    return
                }
                if (!Status.canOrnamentToday()) {
                    Log.farm("庄园小鸡💞[今日换装标记已存在但当前未穿戴，重新选择装扮]")
                }
                val animalId = ownAnimal.getString("animalId")
                val farmId = ownAnimal.getString("farmId")
                val listResult = AntFarmRpcCall.listOrnaments()
                val jolistOrnaments = JSONObject(listResult)
                if (!ResChecker.checkRes(TAG, jolistOrnaments)) {
                    Log.error(TAG, "庄园小鸡装扮列表查询失败: $jolistOrnaments")
                    return
                }
                val achievementOrnaments = jolistOrnaments.optJSONArray("achievementOrnaments") ?: return
                val random = Random()
                val possibleOrnaments = mutableListOf<Pair<String, String>>()
                for (i in 0..<achievementOrnaments.length()) {
                    val ornament = achievementOrnaments.getJSONObject(i)
                    if (!ornament.optBoolean("acquired", false)) {
                        continue
                    }
                    val sets = ornament.optJSONArray("sets") ?: continue
                    var coatId = ""
                    var capId = ""
                    for (setIndex in 0 until sets.length()) {
                        val set = sets.optJSONObject(setIndex) ?: continue
                        when (set.optString("subType")) {
                            "coat" -> coatId = set.optString("id")
                            "cap" -> capId = set.optString("id")
                        }
                    }
                    if (coatId.isNotBlank() && capId.isNotBlank()) {
                        possibleOrnaments.add("$coatId,$capId" to ornament.optString("name"))
                    }
                }
                if (possibleOrnaments.isNotEmpty()) {
                    val selectedOrnament = possibleOrnaments[random.nextInt(possibleOrnaments.size)]
                    val ornamentsToSave = selectedOrnament.first
                    val saveResult = AntFarmRpcCall.saveOrnaments(animalId, farmId, ornamentsToSave)
                    val saveResultJson = JSONObject(saveResult)
                    if (saveResultJson.optBoolean("success")) {
                        val refreshed = JSONObject(AntFarmRpcCall.queryLoveCabin(UserMap.currentUid))
                        val refreshedOrnaments = refreshed.optJSONObject("ownAnimal")?.optJSONArray("ornaments")
                        if (ResChecker.checkRes(TAG, refreshed) && refreshedOrnaments != null && refreshedOrnaments.length() > 0) {
                            Log.farm("庄园小鸡💞[换装:${selectedOrnament.second}]")
                            Status.setOrnamentToday()
                        } else {
                            Log.error(TAG, "庄园小鸡换装ACK成功但穿戴状态未确认: $refreshed")
                        }
                    } else {
                        Log.farm("保存时装失败，错误码： $saveResultJson")
                    }
                } else {
                    Log.farm("庄园小鸡💞[暂无已拥有的完整帽子/外套套装]")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "listOrnaments err: " + t.message,t)
        }
    }

    // 一起拿小鸡饲料
    internal fun letsGetChickenFeedTogether() {
        try {
            var jo = JSONObject(AntFarmRpcCall.letsGetChickenFeedTogether())
            if (jo.optBoolean("success")) {
                val bizTraceId = jo.getString("bizTraceId")
                val p2pCanInvitePersonDetailList = jo.getJSONArray("p2pCanInvitePersonDetailList")
                var canInviteCount = 0
                var hasInvitedCount = 0
                val userIdList: MutableList<String?> = ArrayList() // 保存 userId
                for (i in 0..<p2pCanInvitePersonDetailList.length()) {
                    val personDetail = p2pCanInvitePersonDetailList.getJSONObject(i)
                    val inviteStatus = personDetail.getString("inviteStatus")
                    val userId = personDetail.getString("userId")
                    if (inviteStatus == "CAN_INVITE" && !FriendGuard.shouldSkipFriend(userId, TAG, "一起拿饲料")) {
                        userIdList.add(userId)
                        canInviteCount++
                    } else if (inviteStatus == "HAS_INVITED") {
                        hasInvitedCount++
                    }
                }
                val invitedToday = hasInvitedCount
                val remainingInvites = 5 - invitedToday
                var invitesToSend = min(canInviteCount, remainingInvites)
                if (invitesToSend == 0) {
                    return
                }
                val getFeedSet = getFeedlList?.resolvedIds() ?: emptySet()
                if (getFeedType!!.value == GetFeedType.GIVE) {
                    for (userId in userIdList.shuffled()) {
                        if (invitesToSend <= 0) {
//                            Log.farm("已达到最大邀请次数限制，停止发送邀请。");
                            break
                        }
                        if (getFeedSet.contains(userId)) {
                            jo = JSONObject(AntFarmRpcCall.giftOfFeed(bizTraceId, userId))
                            if (jo.optBoolean("success")) {
                                Log.farm("一起拿小鸡饲料🥡 [送饲料：" + UserMap.getMaskName(userId) + "]")
                                invitesToSend-- // 每成功发送一次邀请，减少一次邀请次数
                            } else {
                                Log.farm("邀请失败：$jo")
                                break
                            }
                        }
                    }
                } else {
                    val random = Random()
                    for (j in 0..<invitesToSend) {
                        val randomIndex = random.nextInt(userIdList.size)
                        val userId = userIdList[randomIndex]
                        jo = JSONObject(AntFarmRpcCall.giftOfFeed(bizTraceId, userId))
                        if (jo.optBoolean("success")) {
                            Log.farm("一起拿小鸡饲料🥡 [送饲料：" + UserMap.getMaskName(userId) + "]")
                        } else {
                            Log.farm("邀请失败：$jo")
                            break
                        }
                        userIdList.removeAt(randomIndex)
                    }
                }
            }
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "letsGetChickenFeedTogether err:",e)
        }
    }

    interface DonationMode {
        companion object {
            const val ONE_AVAILABLE_PROJECT: Int = 0
            const val ALL_AVAILABLE_PROJECTS: Int = 1
            const val ALL_UNDONATED_PROJECTS: Int = 2
            val nickNames: Array<String?> = arrayOf<String?>(
                "当日列表中的一个项目",
                "当日列表中全部可捐项目",
                "当日列表中所有未捐项目"
            )
        }
    }

    /** 数字公仔补签顺序 */
    interface DollSupplementOrder {
        companion object {
            const val OLD_TO_NEW: Int = 0
            const val NEW_TO_OLD: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("从早到晚（先补最早）", "从晚到早（先补最近）")
        }
    }

    interface RecallAnimalType {
        companion object {
            const val ALWAYS: Int = 0
            const val WHEN_THIEF: Int = 1
            const val WHEN_HUNGRY: Int = 2
            const val NEVER: Int = 3
            val nickNames: Array<String?> =
                arrayOf<String?>("始终召回", "偷吃召回", "饥饿召回", "暂不召回")
        }
    }

    interface SendBackAnimalWay {
        companion object {
            const val HIT: Int = 0
            const val NORMAL: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("攻击", "常规")
        }
    }

    interface OrnamentLevel {
        companion object {
            const val NONE: Int = 0
            const val DIANCANG: Int = 1
            const val XIYOU: Int = 2
            const val GAOJI: Int = 3
            const val PUTONG: Int = 4
            const val ALL: Int = 5
            val nickNames: Array<String?> = arrayOf("仅查询，不兑换", "典藏", "稀有", "高级", "普通", "全部")
            val levels: Array<String> = arrayOf("NONE", "DIANCANG", "XIYOU", "GAOJI", "PUTONG", "ALL")
        }
    }

    interface SendBackAnimalType {
        companion object {
            const val BACK: Int = 0
            const val NOT_BACK: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("选中遣返", "选中不遣返")
        }
    }

    @Suppress("ClassName")
    interface collectChickenDiaryType {
        companion object {
            const val CLOSE: Int = 0
            const val ONCE: Int = 1
            const val MONTH: Int = 2
            const val ALL: Int = 3
            val nickNames: Array<String?> = arrayOf<String?>("不开启", "今日", "当月", "所有")
        }
    }

    enum class AnimalBuff {
        //小鸡buff
        ACCELERATING, INJURED, NONE
    }

    /**
     * 小鸡喂食状态枚举
     */
    enum class AnimalFeedStatus {
        HUNGRY,  // 饥饿状态：小鸡需要投喂，可以正常喂食
        EATING,  // 进食状态：小鸡正在吃饭，此时不能重复投喂，会返回"不要着急，还没吃完呢"
        SLEEPY,  // 睡觉状态：小鸡正在睡觉，不能投喂，需要等待醒来
        NONE // 无状态：未知或其他状态
    }

    /**
     * 小鸡互动状态枚举
     */
    enum class AnimalInteractStatus {
        HOME,  // 在家：小鸡在自己的庄园里，正常状态
        GOTOSTEAL,  // 去偷吃：小鸡离开庄园，准备去别的庄园偷吃
        STEALING // 偷吃中：小鸡正在别人的庄园里偷吃饲料
    }

    /**
     * 小鸡子类型枚举
     */
    enum class SubAnimalType {
        NORMAL,  // 普通：正常的小鸡状态
        GUEST,  // 客人：小鸡去好友家做客
        PIRATE,  // 海盗：小鸡外出探险
        WORK // 工作：小鸡被雇佣去工作
    }

    /**
     * 道具类型枚举
     * STEALTOOL：蹭饭卡
     * ACCELERATETOOL：加速卡
     * SHARETOOL：救济卡
     * FENCETOOL：篱笆卡
     * NEWEGGTOOL：新蛋卡
     * DOLLTOOL：公仔补签卡
     * ORDINARY_ORNAMENT_TOOL：普通装扮补签卡
     * ADVANCE_ORNAMENT_TOOL：高级装扮补签卡
     * BIG_EATER_TOOL：加饭卡
     * RARE_ORNAMENT_TOOL：稀有装扮补签卡
     */
    enum class ToolType {
        STEALTOOL,  // 蹭饭卡
        ACCELERATETOOL,  // 加速卡
        SHARETOOL,  // 救济卡
        FENCETOOL,  // 篱笆卡
        NEWEGGTOOL,  // 新蛋卡
        DOLLTOOL,  // 公仔补签卡
        ORDINARY_ORNAMENT_TOOL,  // 普通装扮补签卡
        ADVANCE_ORNAMENT_TOOL,  // 高级装扮补签卡
        BIG_EATER_TOOL,  // 加饭卡
        RARE_ORNAMENT_TOOL; // 稀有装扮补签卡

        /**
         * 获取道具类型的中文名称
         * @return 对应的中文名称
         */
        fun nickName(): CharSequence? {
            return nickNames[ordinal]
        }

        companion object {
            // 道具类型对应的中文名称
            val nickNames: Array<CharSequence?> = arrayOf<CharSequence?>(
                "蹭饭卡",
                "加速卡",
                "救济卡",
                "篱笆卡",
                "新蛋卡",
                "公仔补签卡",
                "普通装扮补签卡",
                "高级装扮补签卡",
                "加饭卡",
                "稀有装扮补签卡"
            )
        }
    }
    @JsonIgnoreProperties(ignoreUnknown = true)
    private class Animal {
        @JsonProperty("animalId")
        var animalId: String? = null

        @JsonProperty("currentFarmId")
        var currentFarmId: String? = null

        @JsonProperty("masterFarmId")
        var masterFarmId: String? = null

        @JsonProperty("animalBuff")
        var animalBuff: String? = null

        @JsonProperty("subAnimalType")
        var subAnimalType: String? = null

        @JsonProperty("currentFarmMasterUserId")
        var currentFarmMasterUserId: String? = null

        var animalFeedStatus: String? = null

        var animalInteractStatus: String? = null

        @JsonProperty("locationType")
        var locationType: String? = null

        @JsonProperty("startEatTime")
        var startEatTime: Long? = null

        @JsonProperty("consumeSpeed")
        var consumeSpeed: Double? = null

        @JsonProperty("foodHaveEatten")
        var foodHaveEatten: Double? = null

        @JsonProperty("foodHaveStolen")
        var foodHaveStolen: Double? = null

        @JsonProperty("animalStatusVO")
        fun unmarshalAnimalStatusVO(map: MutableMap<String?, Any?>?) {
            if (map != null) {
                this.animalFeedStatus = map["animalFeedStatus"] as String?
                this.animalInteractStatus = map["animalInteractStatus"] as String?
            }
        }
        @JsonProperty("masterUserInfoVO")
        var masterUserInfoVO: Map<String, Any>? = null
    }

    private class RewardFriend {
        var consistencyKey: String? = null
        var friendId: String? = null
        var time: String? = null
    }

    private class FarmTool {
        var toolType: ToolType? = null
        var toolId: String? = null
        var toolCount: Int = 0
        var toolHoldLimit: Int = 0
    }

    @Suppress("unused")
    interface HireAnimalType {
        companion object {
            const val HIRE: Int = 0
            const val DONT_HIRE: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("选中雇佣", "选中不雇佣")
        }
    }

    @Suppress("unused")
    interface GetFeedType {
        companion object {
            const val GIVE: Int = 0
            const val RANDOM: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("选中赠送", "随机赠送")
        }
    }

    interface FamilyAssignStrategy {
        companion object {
            const val RANDOM: Int = 0
            const val LOWEST_TODAY_INTIMACY: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("随机安排", "优先今日亲密值最低")
        }
    }

    interface FamilyShareMode {
        companion object {
            const val INVITE_SELECTED: Int = 0
            const val DONT_INVITE_SELECTED: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("选中邀请", "选中不邀请")
        }
    }

    interface NotifyFriendType {
        companion object {
            const val NOTIFY: Int = 0
            const val DONT_NOTIFY: Int = 1
            val nickNames: Array<String?> = arrayOf<String?>("选中通知", "选中不通知")
        }
    }

    enum class PropStatus {
        REACH_USER_HOLD_LIMIT, NO_ENOUGH_POINT, REACH_LIMIT;

        fun nickName(): CharSequence? {
            return nickNames[ordinal]
        }

        companion object {
            val nickNames: Array<CharSequence?> =
                arrayOf<CharSequence?>("达到用户持有上限", "乐园币不足", "兑换达到上限")
        }
    }

    /**
     * 点击领取活动食物
     * @param gift 礼物信息对象
     */
    private  fun clickForGiftV2(gift: JSONObject?) {
        if (gift == null) return
        try {
            val resultJson = JSONObject(
                AntFarmRpcCall.clickForGiftV2(
                    gift.getString("foodType"),
                    gift.getInt("giftIndex")
                )
            )
            if (ResChecker.checkRes(TAG, resultJson)) {
                Log.farm("领取活动食物成功," + "已领取" + resultJson.optInt("foodCount"))
            }
        }  catch (e: Exception) {
            Log.printStackTrace(TAG, "clickForGiftV2 err:",e)
        }
    }

    companion object {
        internal val TAG: String = AntFarm::class.java.getSimpleName()
        private val objectMapper = ObjectMapper()
        private const val SPECIAL_FOOD_BATCH_LIMIT = 10
        private const val SPECIAL_FOOD_PRODUCE_SCALE = 10000.0
        private const val SPECIAL_FOOD_PRODUCE_EPS = 0.000001
        const val ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID = "hjwf_myzy_gyxj_erfang"
        private const val HIRE_LOW_ACTIVITY_TASK_ID = "HIRE_LOW_ACTIVITY"
        const val PERSISTENT_CHILD_KIND = "farm_child_task"

        @JvmField
        var instance: AntFarm? = null

        /**
         * 小鸡饲料g
         */
        @JvmField
        internal var foodStock: Int = 0

        @JvmField
        var foodStockLimit: Int = 0

        init {
            objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        }

        private const val FARM_ANSWER_CACHE_KEY = "farmAnswerQuestionCache"
        private const val ZHIMA_PIGEON_REWARD_RECEIPT_KEY = "antFarmZhimaPigeonRewardReceipt"
    }

    /**
     * 手动触发遣返小鸡
     */
    fun manualSendBackAnimal() {
        try {
            Log.farm("🚀 开始执行手动遣返小鸡任务...")
            // 必须先进入农场获取最新 animal 数据
            if (enterFarm() != null) {
                sendBackAnimal()
                Log.farm("✅ 手动遣返指令执行完毕")
            } else {
                Log.farm("❌ 进入农场失败，无法执行遣返")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "manualSendBackAnimal 异常:", t)
        }
    }
    /**
     * 手动执行庄园游戏改分逻辑（供 ManualTask 调用）
     */
    suspend fun manualFarmGameLogic() {
        try {
            Log.farm("开始执行手动游戏改分任务...")
            if (enterFarm() != null) {
                // 同步最新状态后执行原有逻辑
                syncAnimalStatus(ownerFarmId)
                FarmGame.playAllFarmGames(allowSnackExchange = snackExchangeTiming?.value == 0)
                Log.farm("手动游戏改分任务处理完毕")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "manualFarmGameLogic err:", t)
        }
    }
    /**
     * 手动执行庄园抽抽乐逻辑（供 ManualTask 调用）
     */
    fun manualChouChouLeLogic() {
        try {
            Log.farm("🚀 开始执行手动抽抽乐任务...")
            if (enterFarm() != null) {
                ChouChouLe().chouchoule()
                Log.farm("✅ 手动抽抽乐任务处理完毕")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "manualChouChouLeLogic 异常:", t)
        }
    }

    fun manualUseSpecialFood(count: Int) {
        try {
            if (count <= 0) {
                Log.farm("⚠️ 手动使用特殊美食已拦截：必须指定大于0的使用次数")
                return
            }

            Log.farm("🚀 开始执行手动使用特殊美食任务，目标数量: $count")
            val jo = enterFarm()
            if (jo != null) {
                val cuisineList = jo.optJSONArray("cuisineList")
                if (cuisineList == null) {
                    Log.farm("❌ 手动使用特殊美食失败：cuisineList 为空")
                    return
                }
                AntFarmRpcCall.queryLoveCabin(UserMap.currentUid)
                syncAnimalStatus(ownerFarmId)

                if (AnimalFeedStatus.SLEEPY.name == ownerAnimal.animalFeedStatus) {
                    Log.farm("❌ 小鸡正在睡觉，无法使用美食")
                } else {
                    val usedCount = useSpecialFood(
                        cuisineList = cuisineList,
                        maxUsage = count,
                        guardScene = "手动使用特殊美食"
                    )
                    if (usedCount > 0) {
                        Log.farm("✅ 手动使用特殊美食任务处理完毕，实际使用${usedCount}个")
                    } else {
                        Log.farm("⚠️ 手动使用特殊美食未消耗库存")
                    }
                }
            } else {
                Log.farm("❌ 进入庄园失败，无法执行任务")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "manualUseSpecialFood 异常:", t)
        }
    }

    /**
     * 手动使用庄园道具
     * @param toolType 道具类型（ToolType 枚举名，如 BIG_EATER_TOOL、NEWEGGTOOL、FENCETOOL 等）
     * @param toolCount 使用数量（仅 NEWEGGTOOL 有效）
     */
    fun manualUseFarmTool(toolType: String, toolCount: Int) {
        try {
            if (enterFarm() != null) {
                syncAnimalStatus(ownerFarmId)
                Log.farm("开始执行手动使用道具: $toolType, 计划数量: $toolCount")
                val farmTools = listFarmTool()
                if (farmTools == null || farmTools.isEmpty()) {
                    Log.farm("❌ 获取道具列表失败或道具库为空")
                    return
                }

                val tool = farmTools.find { it.toolType?.name == toolType }
                if (tool == null) {
                    Log.farm("❌ 道具库中没有道具: $toolType")
                    return
                }
                if (toolType == "FENCETOOL" && hasFence) {
                    Log.farm("❌ 手动执行拦截：篱笆卡效果正在生效中")
                    return
                }

                Log.farm("当前道具 [${tool.toolType?.nickName()}] 余量: ${tool.toolCount}")

                val actualCount = if (toolType == "NEWEGGTOOL") {
                    if (tool.toolCount < toolCount) {
                        Log.farm("⚠️ 道具余量不足，将用完剩余的 ${tool.toolCount} 个")
                        tool.toolCount
                    } else {
                        toolCount
                    }
                } else {
                    1 // 其他道具默认使用1次
                }

                if (actualCount <= 0) {
                    Log.farm("❌ 可用数量为0，终止操作")
                    return
                }

                for (index in 0 until actualCount) {
                    if (Thread.currentThread().isInterrupted) break

                    val res = AntFarmRpcCall.useFarmTool(ownerFarmId, tool.toolId, tool.toolType?.name)
                    val jo = JSONObject(res)
                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.farm("手动使用道具 [${tool.toolType?.nickName()}] 成功 (${index + 1}/$actualCount)")
                    } else {
                        val msg = jo.optString("memo", "未知错误")
                        Log.farm("❌ 使用道具失败: $msg")
                        break
                    }
                    // 使用多个时稍微延迟，避免过快
                    if (actualCount > 1 && index < actualCount - 1) {
                        CoroutineUtils.sleepCompat(RandomUtil.nextLong(850, 1001))
                    }
                }
            }
        } catch (t: Throwable) {
            Log.farm("❌ manualUseFarmTool 出错: ${t.message}")
            Log.printStackTrace(t)
        }
    }
}
