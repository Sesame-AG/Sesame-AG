package io.github.aoguai.sesameag.task.antStall

import io.github.aoguai.sesameag.task.antFarm.AntFarmRpcCall

import android.util.Base64
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.entity.friend.FriendCapabilityState
import io.github.aoguai.sesameag.entity.friend.FriendRelation
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.keepalive.PersistentLaunchPolicy
import io.github.aoguai.sesameag.hook.keepalive.PersistentSchedule
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleDefaults
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleState
import io.github.aoguai.sesameag.hook.keepalive.ScheduledTaskRouter
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.IntegerModelField
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.TaskStatus
import io.github.aoguai.sesameag.task.antOrchard.UrlUtil
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowDecision
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.goldenBean.GoldenBeanRpcCall
import io.github.aoguai.sesameag.task.goldenBean.GoldenBeanTreasureSupport
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.JsonUtil
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.RandomUtil
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.TimeCounter
import io.github.aoguai.sesameag.util.TimeUtil
import io.github.aoguai.sesameag.util.friend.FriendCapabilityRecorder
import io.github.aoguai.sesameag.util.friend.FriendRepository
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import io.github.aoguai.sesameag.util.SerialTaskQueue

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.LinkedList
import java.util.Queue
import java.util.concurrent.ConcurrentHashMap

/**
 * @file AntStall.kt
 * @brief 蚂蚁新村任务模块
 */
class AntStall : ModelTask() {
    private enum class StallTaskCompleteRoute {
        GAME_PLAY_DURATION,
        BUSINESS_ACTION,
        FINISH,
        DAILY_QA,
        INVITE_REGISTER,
        XLIGHT,
        OPEN_SHOP,
    }

    /**
     * @brief 摊位数据类
     * @property userId 用户ID
     * @property hot 热度值
     */
    private data class Seat(
        val userId: String,
        val hot: Int,
    )

    private data class StallXlightTaskConfig(
        val pageUrl: String,
        val pageFrom: String,
        val spaceCode: String,
        val referToken: String?,
        val iepTaskSceneCode: String,
        val iepTaskType: String,
        val rounds: Int,
        val positionExtMap: JSONObject,
        val usePagedSearchInfo: Boolean,
    )

    private data class StallXlightTaskConfigResult(
        val config: StallXlightTaskConfig? = null,
        val failure: TaskFlowActionResult? = null,
    )

    private data class StallXlightRoundResult(
        val finishedCount: Int,
        val failure: TaskFlowActionResult? = null,
    )

    // 配置字段
    private lateinit var stallAutoOpen: BooleanModelField
    private lateinit var stallOpenType: ChoiceModelField
    private lateinit var stallOpenList: FriendSelectionModelField
    private lateinit var stallAutoClose: BooleanModelField
    private lateinit var stallAutoTicket: BooleanModelField
    private lateinit var stallTicketType: ChoiceModelField
    private lateinit var stallTicketList: FriendSelectionModelField
    private lateinit var stallAutoTask: BooleanModelField
    private lateinit var stallReceiveAward: BooleanModelField
    private lateinit var stallWhiteList: FriendSelectionModelField
    private lateinit var stallBlackList: FriendSelectionModelField
    private lateinit var stallAllowOpenReject: BooleanModelField
    private lateinit var stallAllowOpenTime: IntegerModelField
    private lateinit var stallSelfOpenTime: IntegerModelField
    private lateinit var stallDonate: BooleanModelField
    private lateinit var stallInviteRegister: BooleanModelField
    private lateinit var stallThrowManure: BooleanModelField
    private lateinit var stallThrowManureType: ChoiceModelField
    private lateinit var stallThrowManureList: FriendSelectionModelField
    private lateinit var stallInviteShop: BooleanModelField
    private lateinit var stallInviteShopType: ChoiceModelField
    private lateinit var stallInviteShopList: FriendSelectionModelField
    private lateinit var roadmap: BooleanModelField
    private lateinit var stallInviteRegisterList: FriendSelectionModelField
    private lateinit var stallAssistFriend: BooleanModelField
    private lateinit var assistFriendList: FriendSelectionModelField
    private val loggedTaskMessages = LinkedHashSet<String>()
    private val reservedInviteShopUserIds = ConcurrentHashMap.newKeySet<String>()
    private val stallWorkflowQueue = SerialTaskQueue()

    override fun getName(): String = "新村"

    override fun getGroup(): ModelGroup = ModelGroup.STALL

    override fun getIcon(): String = "AntStall.png"

    private fun persistentStallDedupeKey(childId: String): String {
        val owner =
            AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
                ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
                ?: "default"
        return "stall_child_$owner::$childId"
    }

    internal fun registerPersistentChildTask(
        childId: String,
        group: String,
        triggerAtMs: Long,
        extraPayload: JSONObject = JSONObject(),
    ): PersistentSchedule? {
        val context = ApplicationHook.appContext ?: return null
        try {
            val ownerUserId =
                AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
                    ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
            val payload =
                JSONObject(extraPayload.toString())
                    .put("child_kind", PERSISTENT_CHILD_KIND)
                    .put("child_id", childId)
                    .put("group", group)
            ownerUserId?.let { payload.put("owner_user_id", it) }
            payload.put("session_epoch", AccountSessionCoordinator.currentSessionEpoch())

            val schedule =
                UnifiedScheduler.schedulePersistentTrigger(
                    context = context,
                    name = "新村子任务:$group",
                    kind = PersistentScheduleKind.MODULE_CHILD,
                    triggerAtMs = triggerAtMs,
                    dedupeKey = persistentStallDedupeKey(childId),
                    payloadJson = payload.toString(),
                    toleranceMs = PersistentScheduleDefaults.DEFAULT_TOLERANCE_MS,
                    ownerUserId = ownerUserId,
                    sessionEpoch = AccountSessionCoordinator.currentSessionEpoch(),
                )
            if (PersistentLaunchPolicy.isFrontLaunchDisabled(schedule.lastError)) {
                Log.stall("新村任务[$group][$childId]等待中；目标应用退出后需手动打开恢复")
            }
            return schedule.takeIf { it.state == PersistentScheduleState.SCHEDULED }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "注册新村持久子任务失败[$group][$childId]", t)
            return null
        }
    }

    internal fun cancelPersistentChildTask(childId: String) {
        UnifiedScheduler.cancelPersistentByDedupeKey(ApplicationHook.appContext, persistentStallDedupeKey(childId))
    }

    internal fun resumeTasksAfterGoldenBeanProgress() {
        if (!isEnable() || stallAutoTask.value != true) return
        val schedule = registerPersistentChildTask(
            childId = "GOLDEN_BEAN_SIGN",
            group = "TASK",
            triggerAtMs = System.currentTimeMillis(),
        )
        if (schedule == null) {
            Log.error(TAG, "金豆业务完成后登记新村任务续接失败，保留下轮回查")
        }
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
            Log.stall("新村持久子任务[$group][$childId]账号不匹配，跳过: owner=$ownerUserId current=$currentOwnerUserId")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "stall_owner_mismatch:$source",
            )
            return true
        }
        if (!isPersistentChildSessionCurrent(currentOwnerUserId, payloadSessionEpoch)) {
            Log.stall("新村持久子任务[$group][$childId]会话无效，跳过触发: owner=$currentOwnerUserId session=$payloadSessionEpoch")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "stall_invalid_session:$source",
            )
            return true
        }
        if (!isEnable()) {
            Log.stall("新村持久子任务[$group][$childId]触发时模块已关闭，跳过")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "stall_disabled:$source",
            )
            return true
        }
        return executePersistentChild(
            scheduleId = scheduleId,
            ownerUserId = currentOwnerUserId,
            sessionEpoch = payloadSessionEpoch,
            source = "stall_$group:$source",
            workflowQueue = stallWorkflowQueue,
        ) {
            runInterruptible(Dispatchers.IO) {
                runPersistentChildTask(childId, group, payload, source, currentOwnerUserId, payloadSessionEpoch)
            }
        }
    }

    private fun isPersistentChildSessionCurrent(
        ownerUserId: String,
        sessionEpoch: Long,
    ): Boolean =
        ownerUserId.isNotBlank() &&
            sessionEpoch > 0L &&
            AccountSessionCoordinator.isCurrentSession(ownerUserId, sessionEpoch)

    private fun runPersistentChildTask(
        childId: String,
        group: String,
        payload: JSONObject,
        source: String,
        ownerUserId: String,
        sessionEpoch: Long,
    ): TaskExecutionOutcome {
        if (!isPersistentChildSessionCurrent(ownerUserId, sessionEpoch)) {
            Log.stall("新村持久子任务[$group][$childId]会话已切换，取消执行: owner=$ownerUserId session=$sessionEpoch")
            return TaskExecutionOutcome.CANCELLED
        }
        Log.stall("新村持久子任务触发[$group][$childId] source=$source")
        return when (group) {
            "SB" -> runSendBackPersistentTask(childId, payload)
            "SH" -> runCloseShopPersistentTask(childId, payload)
            "TASK" -> {
                if (stallAutoTask.value != true) return TaskExecutionOutcome.SKIPPED
                val linkedOnly = childId == "GOLDEN_BEAN_SIGN"
                if (!linkedOnly && Status.hasFlagToday(StatusFlags.FLAG_ANTSTALL_TASKS_DONE)) return TaskExecutionOutcome.SKIPPED
                loggedTaskMessages.clear()
                taskList(allowMarkDone = !linkedOnly, goldenBeanOnly = linkedOnly)
            }
            else -> {
                Log.stall("未知新村持久子任务[$group][$childId]，跳过")
                TaskExecutionOutcome.SKIPPED
            }
        }
    }

    override fun getFields(): ModelFields =
        ModelFields().apply {
            addField(
                BooleanModelField("stallAutoOpen", "摆摊 | 开启", false)
                    .withDesc(
                        "把空闲的小摊摆到符合下方名单规则的好友村庄。",
                    ).also { stallAutoOpen = it },
            )
            addField(
                ChoiceModelField(
                    "stallOpenType",
                    "摆摊 | 动作",
                    StallOpenType.OPEN,
                    StallOpenType.nickNames,
                ).withDesc("“选中摆摊”只去名单内的村庄；“选中不摆摊”会去名单以外的村庄。")
                    .also { stallOpenType = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallOpenList",
                    "摆摊 | 好友列表",
                ).withDesc("选择要去或避开的好友村庄，具体取决于摆摊动作。只去选中好友时，留空就不摆摊。")
                    .also { stallOpenList = it },
            )
            addField(
                BooleanModelField(
                    "stallAutoClose",
                    "收摊 | 开启",
                    false,
                ).withDesc("自己的小摊摆满指定时间后收回。若同时开启摆摊，收回后还会尝试重新摆出。")
                    .also { stallAutoClose = it },
            )
            addField(
                IntegerModelField(
                    "stallSelfOpenTime",
                    "收摊 | 摆摊时长(分钟)",
                    120,
                    0,
                    null,
                ).withDesc("每个小摊从摆出起单独计时。达到设定分钟数后，自动收摊时会将它收回。")
                    .also { stallSelfOpenTime = it },
            )
            addField(
                BooleanModelField(
                    "stallAutoTicket",
                    "贴罚单 | 开启",
                    false,
                ).withDesc("巡查好友的小摊，给符合条件且在指定范围内的摊位贴罚单。可能影响好友收益。")
                    .also { stallAutoTicket = it },
            )
            addField(
                ChoiceModelField(
                    "stallTicketType",
                    "贴罚单 | 动作",
                    StallTicketType.TICKET,
                    StallTicketType.nickNames,
                ).withDesc("“选中贴罚单”只对名单内的好友操作；“选中不贴罚单”会对名单外的好友操作。")
                    .also { stallTicketType = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallTicketList",
                    "贴罚单 | 好友列表",
                ).withDesc("选择要贴罚单或要排除的好友。使用排除名单时，留空将不排除任何好友。")
                    .also { stallTicketList = it },
            )
            addField(
                BooleanModelField(
                    "stallThrowManure",
                    "丢肥料 | 开启",
                    false,
                ).withDesc("根据新村动态，向符合下方名单规则的好友丢肥料。")
                    .also { stallThrowManure = it },
            )
            addField(
                ChoiceModelField(
                    "stallThrowManureType",
                    "丢肥料 | 动作",
                    StallThrowManureType.THROW,
                    StallThrowManureType.nickNames,
                ).withDesc("“选中丢肥料”只对名单内的好友操作；“选中不丢肥料”会对名单外的好友操作。")
                    .also { stallThrowManureType = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallThrowManureList",
                    "丢肥料 | 好友列表",
                ).withDesc("选择要丢肥料或要排除的好友。使用排除名单时，留空将不排除任何好友。")
                    .also { stallThrowManureList = it },
            )
            addField(
                BooleanModelField(
                    "stallInviteShop",
                    "邀请摆摊 | 开启",
                    false,
                ).withDesc("自家出现空摊位时，邀请符合名单规则的好友来摆摊。请走小摊后也可能发送邀请。")
                    .also { stallInviteShop = it },
            )
            addField(
                ChoiceModelField(
                    "stallInviteShopType",
                    "邀请摆摊 | 动作",
                    StallInviteShopType.INVITE,
                    StallInviteShopType.nickNames,
                ).withDesc("“选中邀请”只邀请名单内的好友；“选中不邀请”会邀请名单外的好友。")
                    .also { stallInviteShopType = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallInviteShopList",
                    "邀请摆摊 | 好友列表",
                ).withDesc("选择要邀请或避开的好友。使用排除名单时，留空将不排除任何好友。")
                    .also { stallInviteShopList = it },
            )
            addField(
                BooleanModelField(
                    "stallAllowOpenReject",
                    "请走小摊 | 开启",
                    false,
                ).withDesc("请走在你家摆摊超时的好友。白名单可继续摆摊，黑名单无需等到超时。")
                    .also { stallAllowOpenReject = it },
            )
            addField(
                IntegerModelField(
                    "stallAllowOpenTime",
                    "请走小摊 | 允许摆摊时长(分钟)",
                    121,
                    0,
                    null,
                ).withDesc("好友在你家摆摊超过多少分钟后请走。仅在开启“请走小摊”时生效，白名单不受此限制。")
                    .also { stallAllowOpenTime = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallWhiteList",
                    "请走小摊 | 白名单(超时也不赶)",
                ).withDesc("这些好友即使超时也能继续摆摊。同时出现在黑名单时，优先按白名单保留。")
                    .also { stallWhiteList = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallBlackList",
                    "请走小摊 | 黑名单(不超时也赶)",
                ).withDesc("开启“请走小摊”后，不等超时就请走这些好友的摊位，白名单中的好友除外。")
                    .also { stallBlackList = it },
            )
            addField(
                BooleanModelField("stallAutoTask", "新村任务 | 开启", false)
                    .withDesc(
                        "自动签到并完成可做的新村日常和福利任务。领取任务奖励和邀请好友开通需分别开启。",
                    ).also { stallAutoTask = it },
            )
            addField(
                BooleanModelField(
                    "stallReceiveAward",
                    "新村任务 | 领奖",
                    false,
                ).withDesc("需开启“新村任务”。完成任务后领取待领奖励，关闭时保留给你手动领取。")
                    .also { stallReceiveAward = it },
            )
            addField(
                BooleanModelField("stallDonate", "公益捐赠 | 开启", false)
                    .withDesc(
                        "金币达到项目要求时，自动把新村金币捐给公益项目。",
                    ).also { stallDonate = it },
            )
            addField(
                BooleanModelField("roadmap", "新村进度 | 进入下一村", false)
                    .withDesc(
                        "有新村可以解锁时，自动前往下一村打卡。每个村每天最多处理一次。",
                    ).also { roadmap = it },
            )
            addField(
                BooleanModelField(
                    "stallInviteRegister",
                    "新村任务 | 邀请好友开通",
                    false,
                ).withDesc("做新村任务时，向下方选中的好友发送开通新村的邀请。需开启“新村任务”。")
                    .also { stallInviteRegister = it },
            )
            addField(
                FriendSelectionModelField(
                    "stallInviteRegisterList",
                    "新村任务 | 邀请好友列表",
                ).withDesc("只邀请选中的好友开通新村，留空不邀请。这份名单与邀请好友摆摊的名单分开。")
                    .also { stallInviteRegisterList = it },
            )
            addField(
                BooleanModelField("stallAssistFriend", "好友助力 | 开启", false)
                    .withDesc(
                        "使用自己的新村助力机会，为下方选中的好友助力。",
                    ).also { stallAssistFriend = it },
            )
            addField(
                FriendSelectionModelField(
                    "assistFriendList",
                    "好友助力 | 好友列表",
                ).withDesc("只为选中的好友助力。未选好友或关闭“好友助力”时不执行。")
                    .also { assistFriendList = it },
            )
        }

    override suspend fun runSuspend() {
        stallWorkflowQueue.submit { super.runSuspend() }
    }

    override fun runJava() {
        val taskFlowExecutionState = TaskFlowExecutionState()
        try {
            val tc = TimeCounter(TAG)
            Log.stall("执行开始-${getName()}")

            val homeResponse = AntStallRpcCall.home()
            val homeJson = JSONObject(homeResponse)

            if (!ResChecker.checkRes(TAG, homeJson)) {
                Log.stall("home err: $homeResponse")
                return
            }

            // 检查是否已注册
            if (!homeJson.getBoolean("hasRegister") || homeJson.getBoolean("hasQuit")) {
                Log.stall("蚂蚁新村⛪请先开启蚂蚁新村")
                return
            }

            // 收取应收金币
            val astReceivableCoinVO = homeJson.getJSONObject("astReceivableCoinVO")
            if (astReceivableCoinVO.optBoolean("hasCoin")) {
                settleReceivable()
                tc.countDebug("收金币")
            }

            // 收肥料：先收回好友丢的肥料补充库存，再丢肥料才能最大化当日可丢量
            collectManure()
            tc.countDebug("收肥料")

            // 丢肥料
            if (stallThrowManure.value == true) {
                throwManure()
                tc.countDebug("丢肥料")
            }

            val seatsMap = homeJson.getJSONObject("seatsMap")

            // 收取金币
            settle(seatsMap)
            tc.countDebug("收取金币")

            // 请走操作
            sendBack(seatsMap)
            tc.countDebug("请走")

            // 收摊
            if (stallAutoClose.value == true) {
                closeShop()
                tc.countDebug("收摊")
            }

            // 摆摊
            if (stallAutoOpen.value == true) {
                openShop()
                tc.countDebug("摆摊")
            }

            // 自动任务
            if (stallAutoTask.value == true) {
                loggedTaskMessages.clear()
                val taskHandledToday = Status.hasFlagToday(StatusFlags.FLAG_ANTSTALL_TASKS_DONE)
                if (!taskHandledToday) {
                    taskList(
                        allowMarkDone = true,
                        executionState = taskFlowExecutionState,
                    )
                    tc.countDebug("自动任务")
                }
            }

            // 新村助力
            if (stallAssistFriend.value == true) {
                assistFriend()
                tc.countDebug("新村助力")
            }

            // 自动捐赠
            if (stallDonate.value == true && Status.canStallDonateToday()) {
                donate()
                tc.countDebug("自动捐赠")
            }

            // 进入下一村
            if (roadmap.value == true) {
                roadmap()
                tc.countDebug("自动进入下一村")
            }

            // 贴罚单
            if (stallAutoTicket.value == true) {
                pasteTicket()
                tc.countDebug("贴罚单")
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "home err:", t)
        } finally {
            Log.stall("执行结束-${getName()}")
        }
    }

    /**
     * @brief 请走小摊
     */
    private fun sendBack(
        billNo: String,
        seatId: String,
        shopId: String,
        shopUserId: String,
        sentUserId: MutableSet<String>,
    ): TaskExecutionOutcome {
        try {
            var response = AntStallRpcCall.shopSendBackPre(billNo, seatId, shopId, shopUserId)
            var json = JSONObject(response)
            if (json.optString("resultCode") != "B_FREE_SEAT") {
                if (!ResChecker.checkRes(TAG, json)) {
                    Log.error(TAG, "sendBackPre err: $response")
                    return TaskExecutionOutcome.FAILED
                }
                val income = json.getJSONObject("astPreviewShopSettleVO").getJSONObject("income")
                val amount = income.getDouble("amount").toInt()
                response = AntStallRpcCall.shopSendBack(seatId)
                json = JSONObject(response)
                if (json.optString("resultCode") != "B_FREE_SEAT" && ResChecker.checkRes(TAG, json)) {
                    val amountText = if (amount > 0) "获得金币$amount" else ""
                    Log.stall("蚂蚁新村⛪请走[${UserMap.getMaskName(shopUserId)}]的小摊$amountText")
                    reservedInviteShopUserIds.remove(shopUserId)
                    if (stallInviteShop.value == true) {
                        inviteOpen(seatId, sentUserId)
                    }
                    return TaskExecutionOutcome.SUCCESS
                }
            }
            if (json.optString("resultCode") == "B_FREE_SEAT") {
                Log.error(TAG, "sendBack 返回目标摊位已离场，回查当前状态: $response")
                val homeResponse = AntStallRpcCall.home()
                val home = JSONObject(homeResponse)
                if (!ResChecker.checkRes(TAG, home)) {
                    Log.error(TAG, "sendBack 状态回查失败: $homeResponse")
                    return TaskExecutionOutcome.FAILED
                }
                val seats = home.optJSONObject("seatsMap") ?: run {
                    Log.error(TAG, "sendBack 状态回查缺少摊位信息: $homeResponse")
                    return TaskExecutionOutcome.FAILED
                }
                val seat = findSeatById(seats, seatId)
                if (seat?.optString("status") == "FREE") {
                    Log.stall("新村摊位[$seatId]已空闲，无需重复请走")
                    reservedInviteShopUserIds.remove(shopUserId)
                    // 保留本轮已尝试的好友，避免在第二个摊位重复邀请。
                    sentUserId.addAll(collectOccupiedStallUsers(seats))
                    if (stallInviteShop.value == true) inviteOpen(seatId, sentUserId)
                    return TaskExecutionOutcome.SUCCESS
                }
                if (seat?.optString("status") == "BUSY" &&
                    seat.optString("rentLastBill").isNotBlank() && seat.optString("rentLastBill") != billNo
                ) {
                    Log.stall("新村摊位[$seatId]订单已变化，保留当前小摊")
                    return TaskExecutionOutcome.SUCCESS
                }
            }
            Log.error(TAG, "sendBack err: $response")
            return TaskExecutionOutcome.FAILED
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "sendBack err:", t)
            return TaskExecutionOutcome.FAILED
        }
    }

    /**
     * @brief 邀请开店
     */
    private fun inviteOpen(
        seatId: String,
        sentUserId: MutableSet<String>,
    ) {
        try {
            val response = AntStallRpcCall.rankInviteOpen()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "inviteOpen err: $response")
                return
            }

            val friendRankList = json.getJSONArray("friendRankList")
            val stopped = TaskBlacklist.getBlacklist(STALL_TASK_BLACKLIST_MODULE)
            for (i in (0 until friendRankList.length()).shuffled()) {
                val friend = friendRankList.optJSONObject(i)
                val friendUserId = friend?.opt("userId") as? String
                if (friend == null || friendUserId.isNullOrBlank()) {
                    Log.error(TAG, "邀请开店列表缺少好友标识，跳过第${i + 1}项")
                    continue
                }

                var isInviteShop = stallInviteShopList.contains(friendUserId)
                if (stallInviteShopType.value == StallInviteShopType.DONT_INVITE) {
                    isInviteShop = !isInviteShop
                }

                val inviteKey = "inviteOpen:$friendUserId"
                if (!isInviteShop || sentUserId.contains(friendUserId) || inviteKey in stopped) {
                    continue
                }
                if (FriendGuard.shouldSkipFriend(friendUserId, TAG, "邀请摆摊")) {
                    continue
                }
                if (!friend.optBoolean("canInviteOpenShop") || !reservedInviteShopUserIds.add(friendUserId)) continue
                sentUserId.add(friendUserId)
                val inviteJson = try {
                    val responseText = AntStallRpcCall.oneKeyInviteOpenShop(friendUserId, seatId)
                    if (responseText.isBlank()) {
                        reservedInviteShopUserIds.remove(friendUserId)
                        if (!ApplicationHookConstants.isOffline()) TaskExecutionReport.current()?.recordException()
                        Log.error(TAG, "邀请[${UserMap.getMaskName(friendUserId)}]开店返回空")
                        continue
                    }
                    JSONObject(responseText)
                } catch (e: Exception) {
                    reservedInviteShopUserIds.remove(friendUserId)
                    if (e is InterruptedException || e is CancellationException) throw e
                    if (!ApplicationHookConstants.isOffline()) TaskExecutionReport.current()?.recordException()
                    Log.printStackTrace(TAG, "邀请[${UserMap.getMaskName(friendUserId)}]开店异常:", e)
                    continue
                }
                val inviteCode = inviteJson.optString("resultCode")
                if (inviteCode == "B_OPEN_SHOP_LIMIT") {
                    Log.stall("邀请[${UserMap.getMaskName(friendUserId)}]开店受限：同一好友新村只能摆一个小摊，跳过")
                    continue
                }
                if (inviteCode != "S_TR_ERROR" && ResChecker.checkRes(TAG, inviteJson)) {
                    Log.stall("蚂蚁新村⛪邀请[${UserMap.getMaskName(friendUserId)}]开店成功")
                    return
                }
                reservedInviteShopUserIds.remove(friendUserId)
                if (ApplicationHookConstants.isOffline()) return
                TaskExecutionReport.current()?.ensureCurrent()
                TaskExecutionReport.current()?.recordException()
                if (inviteCode == "S_TR_ERROR") {
                    // 两个摊位共享同一好友的当日停止记录，不影响其他好友。
                    TaskBlacklist.addBlacklistEntry(STALL_TASK_BLACKLIST_MODULE, inviteKey)
                }
                Log.error(
                    TAG, "邀请[${UserMap.getMaskName(friendUserId)}]开店失败[${inviteJson.optString("resultCode")}]: ${
                        inviteJson.optString("errorMessage").ifBlank { inviteJson.optString("resultDesc") }
                    }",
                )
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "inviteOpen err:", t)
        }
    }

    /**
     * @brief 处理摊位请走逻辑
     */
    private fun sendBack(seatsMap: JSONObject) {
        try {
            val sentUserId = collectOccupiedStallUsers(seatsMap)

            // 处理每个摊位
            for (i in (1..2).shuffled()) {
                val seat = seatsMap.getJSONObject("GUEST_0$i")
                val seatId = seat.getString("seatId")

                // 摊位空闲时尝试邀请
                if (seat.getString("status") == "FREE") {
                    if (stallInviteShop.value == true) {
                        Log.stall("摊位[$i]空闲,尝试邀请好友...")
                        inviteOpen(seatId, sentUserId)
                    }
                    continue
                }

                if (stallAllowOpenReject.value != true) {
                    continue
                }

                val rentLastUser = seat.optString("rentLastUser")
                if (rentLastUser.isEmpty()) {
                    continue
                }
                if (FriendGuard.shouldSkipFriend(rentLastUser, TAG, "请走小摊")) {
                    continue
                }

                // 白名单跳过
                if (stallWhiteList.containsConfigured(rentLastUser)) {
                    Log.stall("好友[${UserMap.getMaskName(rentLastUser)}]在白名单中,跳过请走。")
                    continue
                }

                val rentLastBill = seat.getString("rentLastBill")
                val rentLastShop = seat.getString("rentLastShop")

                // 黑名单直接赶走
                if (stallBlackList.containsConfigured(rentLastUser)) {
                    Log.stall("好友[${UserMap.getMaskName(rentLastUser)}]在黑名单中,立即请走。")
                    sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, sentUserId)
                    continue
                }

                // 超时判断
                val bizStartTime = seat.getLong("bizStartTime")
                val allowMinutes = stallAllowOpenTime.value ?: 0
                val endTime = bizStartTime + allowMinutes * 60 * 1000L

                if (System.currentTimeMillis() > endTime) {
                    Log.stall("好友[${UserMap.getMaskName(rentLastUser)}]摆摊超时,立即请走。")
                    sendBack(rentLastBill, seatId, rentLastShop, rentLastUser, sentUserId)
                } else {
                    val taskId = "SB|$seatId"
                    if (!hasChildTask(taskId)) {
                        val session = AccountSessionCoordinator.currentSession() ?: continue
                        val payload = JSONObject()
                            .put("seat_id", seatId)
                            .put("rent_last_bill", rentLastBill)
                            .put("rent_last_shop", rentLastShop)
                            .put("rent_last_user", rentLastUser)
                            .put("biz_start_time", bizStartTime)
                        val schedule = registerPersistentChildTask(taskId, "SB", endTime, payload)
                        addChildTask(
                            ChildModelTask(taskId, "SB", {
                                if (schedule != null) {
                                    // 内存到点也走同一计划认领，不直接取消持久计划后执行业务。
                                    ApplicationHook.appContext?.let {
                                        ScheduledTaskRouter.fire(it, schedule, "stall_memory_timer")
                                    }
                                } else {
                                    executePersistentChild(
                                        scheduleId = taskId,
                                        ownerUserId = session.userId,
                                        sessionEpoch = session.sessionEpoch,
                                        source = "stall_memory_fallback",
                                        workflowQueue = stallWorkflowQueue,
                                        persistent = false,
                                    ) {
                                        runInterruptible(Dispatchers.IO) { runSendBackPersistentTask(taskId, payload) }
                                    }
                                }
                            }, endTime),
                        )
                        Log.stall("新村请走已交给定时子任务⛪将在[${TimeUtil.getCommonDate(endTime)}]执行")
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "sendBack err:", t)
        }
    }

    private fun runSendBackPersistentTask(
        childId: String,
        payload: JSONObject,
    ): TaskExecutionOutcome {
        if (stallAllowOpenReject.value != true) {
            Log.stall("新村持久请走[$childId]触发时功能已关闭，跳过")
            return TaskExecutionOutcome.SUCCESS
        }
        val targetSeatId =
            payload.optString("seat_id").trim().ifBlank {
                childId.substringAfter("SB|", "")
            }
        val expectedUserId = payload.optString("rent_last_user").trim()
        val expectedBill = payload.optString("rent_last_bill").trim()
        if (targetSeatId.isBlank()) {
            Log.stall("新村持久请走[$childId]缺少 seat_id，跳过")
            return TaskExecutionOutcome.FAILED
        }

        val homeResponse = AntStallRpcCall.home()
        val homeJson = JSONObject(homeResponse)
        if (!ResChecker.checkRes(TAG, homeJson)) {
            Log.error(TAG, "persistent sendBack home err: $homeResponse")
            return TaskExecutionOutcome.FAILED
        }
        val seatsMap =
            homeJson.optJSONObject("seatsMap") ?: run {
                Log.stall("新村持久请走[$childId]未查询到摊位信息，跳过")
                return TaskExecutionOutcome.FAILED
            }
        val seat =
            findSeatById(seatsMap, targetSeatId) ?: run {
                Log.stall("新村持久请走[$childId]未找到摊位[$targetSeatId]，跳过")
                return TaskExecutionOutcome.FAILED
            }
        if (seat.optString("status") != "BUSY") {
            Log.stall("新村持久请走[$childId]摊位已非占用状态，跳过")
            return TaskExecutionOutcome.SUCCESS
        }
        val currentUserId = seat.optString("rentLastUser").trim()
        if (currentUserId.isBlank() || (expectedUserId.isNotBlank() && currentUserId != expectedUserId)) {
            Log.stall("新村持久请走[$childId]摊位用户已变化，跳过")
            return TaskExecutionOutcome.SUCCESS
        }
        if (expectedBill.isNotBlank() && seat.optString("rentLastBill") != expectedBill) {
            Log.stall("新村持久请走[$childId]摊位订单已变化，跳过")
            return TaskExecutionOutcome.SUCCESS
        }
        if (FriendGuard.shouldSkipFriend(currentUserId, TAG, "请走小摊") ||
            stallWhiteList.containsConfigured(currentUserId)
        ) {
            return TaskExecutionOutcome.SUCCESS
        }

        val bizStartTime = seat.optLong("bizStartTime", 0L)
        val allowMinutes = stallAllowOpenTime.value ?: 0
        val endTime = bizStartTime + allowMinutes * 60 * 1000L
        if (endTime > System.currentTimeMillis()) {
            val schedule = registerPersistentChildTask(
                childId,
                "SB",
                endTime,
                JSONObject()
                    .put("seat_id", targetSeatId)
                    .put("rent_last_bill", seat.optString("rentLastBill"))
                    .put("rent_last_shop", seat.optString("rentLastShop"))
                    .put("rent_last_user", currentUserId)
                    .put("biz_start_time", bizStartTime),
            )
            if (schedule == null) return TaskExecutionOutcome.FAILED
            Log.stall("新村持久请走[$childId]尚未到点，重排到[${TimeUtil.getCommonDate(endTime)}]")
            return TaskExecutionOutcome.DEFERRED
        }

        return sendBack(
            seat.optString("rentLastBill"),
            targetSeatId,
            seat.optString("rentLastShop"),
            currentUserId,
            collectOccupiedStallUsers(seatsMap),
        )
    }

    private fun findSeatById(
        seatsMap: JSONObject,
        seatId: String,
    ): JSONObject? {
        for (i in 1..2) {
            val seat = seatsMap.optJSONObject("GUEST_0$i") ?: continue
            if (seat.optString("seatId") == seatId) {
                return seat
            }
        }
        return null
    }

    private fun collectOccupiedStallUsers(seatsMap: JSONObject): MutableSet<String> {
        val sentUserId = mutableSetOf<String>()
        for (i in 1..2) {
            val seat = seatsMap.optJSONObject("GUEST_0$i") ?: continue
            if (seat.optString("status") == "BUSY") {
                seat.optString("rentLastUser").takeIf { it.isNotBlank() }?.let { sentUserId.add(it) }
            }
        }
        return sentUserId
    }

    /**
     * @brief 结算金币
     */
    private fun settle(seatsMap: JSONObject) {
        try {
            val seat = seatsMap.getJSONObject("MASTER")
            if (!seat.has("coinsMap")) return

            val coinsMap = seat.getJSONObject("coinsMap")
            val master = coinsMap.getJSONObject("MASTER")
            val assetId = master.getString("assetId")
            val settleCoinText =
                master
                    .getJSONObject("money")
                    .opt("amount")
                    ?.toString()
                    ?.trim()
                    .orEmpty()
            if (settleCoinText.isBlank()) {
                return
            }
            val settleCoin =
                runCatching { BigDecimal(settleCoinText) }.getOrElse {
                    Log.error(TAG, "settle err: invalid settleCoin=$settleCoinText")
                    return
                }
            val fullShow = master.getBoolean("fullShow")

            if (fullShow || settleCoin > BigDecimal("100")) {
                val response = AntStallRpcCall.settle(assetId, settleCoinText)
                val json = JSONObject(response)
                if (ResChecker.checkRes(TAG, json)) {
                    Log.stall("蚂蚁新村⛪[收取金币]#$settleCoinText")
                } else {
                    Log.error(TAG, "settle err: $response")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "settle err:", t)
        }
    }

    /**
     * @brief 收摊
     */
    private fun closeShop() {
        try {
            val response = AntStallRpcCall.shopList()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "closeShop err: $response")
                return
            }

            val astUserShopList = json.getJSONArray("astUserShopList")
            if (astUserShopList.length() == 0) {
                Log.stall("没有正在摆摊的小摊可收。")
                return
            }

            Log.stall("检查 ${astUserShopList.length()} 个小摊的收摊时间...")

            for (i in 0 until astUserShopList.length()) {
                val shop = astUserShopList.getJSONObject(i)
                if (shop.getString("status") != "OPEN") continue

                val rentLastEnv = shop.getJSONObject("rentLastEnv")
                val gmtLastRent = rentLastEnv.getLong("gmtLastRent")
                val selfOpenMinutes = stallSelfOpenTime.value ?: 0
                val shopTime = gmtLastRent + selfOpenMinutes * 60 * 1000L
                val shopId = shop.getString("shopId")
                val rentLastBill = shop.getString("rentLastBill")
                val rentLastUser = shop.getString("rentLastUser")

                if (System.currentTimeMillis() > shopTime) {
                    Log.stall("小摊[$shopId]摆摊时间已到,执行收摊。")
                    shopClose(shopId, rentLastBill, rentLastUser)
                } else {
                    val taskId = "SH|$shopId"
                    if (!hasChildTask(taskId)) {
                        val session = AccountSessionCoordinator.currentSession() ?: continue
                        val payload = JSONObject()
                            .put("shop_id", shopId)
                            .put("rent_last_bill", rentLastBill)
                            .put("rent_last_user", rentLastUser)
                            .put("gmt_last_rent", gmtLastRent)
                        val schedule = registerPersistentChildTask(taskId, "SH", shopTime, payload)
                        addChildTask(
                            ChildModelTask(taskId, "SH", {
                                if (schedule != null) {
                                    ApplicationHook.appContext?.let {
                                        ScheduledTaskRouter.fire(it, schedule, "stall_memory_timer")
                                    }
                                } else {
                                    executePersistentChild(
                                        scheduleId = taskId,
                                        ownerUserId = session.userId,
                                        sessionEpoch = session.sessionEpoch,
                                        source = "stall_memory_fallback",
                                        workflowQueue = stallWorkflowQueue,
                                        persistent = false,
                                    ) {
                                        runInterruptible(Dispatchers.IO) { runCloseShopPersistentTask(taskId, payload) }
                                    }
                                }
                            }, shopTime),
                        )
                        Log.stall("新村收摊已交给定时子任务⛪将在[${TimeUtil.getCommonDate(shopTime)}]执行")
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "closeShop err:", t)
        }
    }

    private fun runCloseShopPersistentTask(
        childId: String,
        payload: JSONObject,
    ): TaskExecutionOutcome {
        val targetShopId =
            payload.optString("shop_id").trim().ifBlank {
                childId.substringAfter("SH|", "")
            }
        val expectedBillNo = payload.optString("rent_last_bill").trim()
        if (targetShopId.isBlank()) {
            Log.stall("新村持久收摊[$childId]缺少 shop_id，跳过")
            return TaskExecutionOutcome.FAILED
        }

        if (stallAutoClose.value == true) {
            val response = AntStallRpcCall.shopList()
            val json = JSONObject(response)
            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "persistent closeShop err: $response")
                return TaskExecutionOutcome.FAILED
            } else {
                val shopList = json.optJSONArray("astUserShopList") ?: run {
                    Log.error(TAG, "persistent closeShop missing astUserShopList: $response")
                    return TaskExecutionOutcome.FAILED
                }
                val shop = findOpenShopById(shopList, targetShopId)
                if (shop == null) {
                    Log.stall("新村持久收摊[$childId]小摊已非开启状态，跳过收摊")
                } else {
                    val rentLastBill = shop.optString("rentLastBill").trim()
                    if (expectedBillNo.isNotBlank() && rentLastBill != expectedBillNo) {
                        Log.stall("新村持久收摊[$childId]账单已变化，跳过收摊")
                    } else {
                        val gmtLastRent = shop.optJSONObject("rentLastEnv")?.optLong("gmtLastRent", 0L) ?: 0L
                        val selfOpenMinutes = stallSelfOpenTime.value ?: 0
                        val shopTime = gmtLastRent + selfOpenMinutes * 60 * 1000L
                        if (shopTime > System.currentTimeMillis()) {
                            val schedule = registerPersistentChildTask(
                                childId,
                                "SH",
                                shopTime,
                                JSONObject()
                                    .put("shop_id", targetShopId)
                                    .put("rent_last_bill", rentLastBill)
                                    .put("rent_last_user", shop.optString("rentLastUser"))
                                    .put("gmt_last_rent", gmtLastRent),
                            )
                            if (schedule == null) return TaskExecutionOutcome.FAILED
                            Log.stall("新村持久收摊[$childId]尚未到点，重排到[${TimeUtil.getCommonDate(shopTime)}]")
                            return TaskExecutionOutcome.DEFERRED
                        }
                        if (!shopClose(targetShopId, rentLastBill, shop.optString("rentLastUser"))) {
                            return TaskExecutionOutcome.FAILED
                        }
                    }
                }
            }
        } else {
            Log.stall("新村持久收摊[$childId]触发时收摊功能已关闭，跳过收摊")
        }

        if (stallAutoOpen.value == true) {
            openShop()
        }
        return TaskExecutionOutcome.SUCCESS
    }

    private fun findOpenShopById(
        shopList: JSONArray?,
        shopId: String,
    ): JSONObject? {
        if (shopList == null) return null
        for (i in 0 until shopList.length()) {
            val shop = shopList.optJSONObject(i) ?: continue
            if (shop.optString("shopId") == shopId && shop.optString("status") == "OPEN") {
                return shop
            }
        }
        return null
    }

    /**
     * @brief 摆摊
     */
    private fun openShop() {
        try {
            val response = AntStallRpcCall.shopList()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "openShop err: $response")
                return
            }

            val astUserShopList = json.getJSONArray("astUserShopList")
            val shopIds: Queue<String> = LinkedList()

            for (i in 0 until astUserShopList.length()) {
                val shop = astUserShopList.getJSONObject(i)
                if (shop.getString("status") == "FREE") {
                    shopIds.add(shop.getString("shopId"))
                }
            }

            if (shopIds.isEmpty()) {
                Log.stall("没有空闲的小摊可用于摆摊。")
                return
            }

            Log.stall("找到 ${shopIds.size} 个空闲小摊,开始寻找好友村庄...")
            rankDonateCount(shopIds)
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "openShop err:", t)
        }
    }

    /**
     * @brief 获取可摆摊好友座位（分页遍历好友捐赠排行榜）
     * @return null 表示查询失败；空列表表示没有可摆摊好友
     */
    private fun collectOpenShopSeats(): List<Seat>? {
        try {
            val seats = mutableListOf<Seat>()
            val seenStartNumbers = mutableSetOf<Int>()
            var startNum = 0

            while (seenStartNumbers.add(startNum)) {
                val response = AntStallRpcCall.rankDonateCount(startNum)
                val json = JSONObject(response)
                if (!ResChecker.checkRes(TAG, json)) {
                    Log.error(TAG, "rankDonateCount err: $response")
                    return null
                }

                val friendRankList = json.optJSONArray("friendRankList") ?: JSONArray()
                for (i in 0 until friendRankList.length()) {
                    val friendRank = friendRankList.optJSONObject(i) ?: continue
                    if (!friendRank.optBoolean("canOpenShop")) continue

                    val userId = friendRank.optString("userId").trim()
                    if (userId.isBlank()) continue

                    var isStallOpen = stallOpenList.contains(userId)
                    if (stallOpenType.value == StallOpenType.CLOSE) {
                        isStallOpen = !isStallOpen
                    }
                    if (isStallOpen) {
                        seats.add(Seat(userId, friendRank.optInt("hot")))
                    }
                }

                if (!json.optBoolean("hasNext")) {
                    break
                }
                val nextStartNum = json.optInt("nextStartNum", -1)
                if (nextStartNum <= startNum) {
                    Log.error(TAG, "rankDonateCount pagination err: startNum=$startNum nextStartNum=$nextStartNum raw=$json")
                    break
                }
                startNum = nextStartNum
            }

            return seats
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "rankDonateCount err:", t)
            return null
        }
    }

    /**
     * @brief 获取好友排行榜并摆摊
     */
    private fun rankDonateCount(shopIds: Queue<String>) {
        val seats = collectOpenShopSeats() ?: return
        friendHomeOpen(seats, shopIds)
    }

    /**
     * @brief 在好友村庄开店
     */
    private fun openShop(
        seatId: String,
        userId: String,
        shopId: String,
    ): Boolean {
        return try {
            val response = AntStallRpcCall.shopOpen(seatId, userId, shopId)
            val json = JSONObject(response)

            if (json.optString("resultCode") == "SUCCESS") {
                Log.stall("蚂蚁新村⛪在[${UserMap.getMaskName(userId)}]家摆摊")
                true
            } else {
                Log.stall("蚂蚁新村⛪在[${UserMap.getMaskName(userId)}]家摆摊失败: $response")
                false
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "openShop err:", t)
            false
        }
    }

    /**
     * @brief 访问好友主页并开店
     */
    private fun friendHomeOpen(
        seats: List<Seat>,
        shopIds: Queue<String>,
    ): Boolean {
        var opened = false
        // 保留热度优先，只随机相同热度好友的尝试顺序。
        val sortedSeats = seats.shuffled().sortedByDescending { it.hot }
        val currentUid = UserMap.currentUid

        for (seat in sortedSeats) {
            if (shopIds.isEmpty()) {
                return opened
            }
            val userId = seat.userId

            try {
                val json = queryFriendHomeIfAvailable(userId, "新村摆摊") ?: continue

                val seatsMap = json.getJSONObject("seatsMap")

                // 检查是否已占用摊位
                val guest1 = seatsMap.getJSONObject("GUEST_01")
                val rentUser1 = guest1.optString("rentLastUser")
                val guest2 = seatsMap.getJSONObject("GUEST_02")
                val rentUser2 = guest2.optString("rentLastUser")

                if (currentUid == rentUser1 || currentUid == rentUser2) {
                    Log.stall("已在[${UserMap.getMaskName(userId)}]家摆摊,跳过")
                    continue
                }

                val targetSeatId =
                    when {
                        guest1.getBoolean("canOpenShop") -> guest1.getString("seatId")
                        guest2.getBoolean("canOpenShop") -> guest2.getString("seatId")
                        else -> null
                    }
                if (targetSeatId == null) {
                    continue
                }
                val shopId = shopIds.poll() ?: return opened
                if (openShop(targetSeatId, userId, shopId)) {
                    opened = true
                }
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
            }
        }
        return opened
    }

    private fun queryFriendHomeIfAvailable(
        userId: String,
        sceneName: String,
    ): JSONObject? {
        if (FriendGuard.shouldSkipFriend(userId, TAG, sceneName)) {
            return null
        }
        val response = AntStallRpcCall.friendHome(userId)
        val json = JSONObject(response)
        val reason =
            json
                .optString("resultDesc")
                .ifEmpty { json.optString("errorMessage") }
                .ifEmpty { json.optString("memo") }
        if (
            json.optString("resultCode") == "NEED_UPGRADE_VILLAGE" ||
            reason.contains("未开通") ||
            reason.contains("未注册")
        ) {
            FriendCapabilityRecorder.record(
                userId,
                "STALL",
                FriendCapabilityState.NOT_OPEN,
                "AntStall.friendHome",
                reason.ifEmpty { json.optString("resultCode") },
            )
            Log.stall("$sceneName 跳过[${UserMap.getMaskName(userId) ?: userId}]：${reason.ifEmpty { "对方未开通蚂蚁新村或当前不可访问" }}")
            return null
        }
        if (!ResChecker.checkRes(TAG, json)) {
            Log.stall("$sceneName 跳过[${UserMap.getMaskName(userId) ?: userId}]：${reason.ifEmpty { "对方未开通蚂蚁新村或当前不可访问" }}")
            return null
        }
        FriendCapabilityRecorder.record(userId, "STALL", FriendCapabilityState.OPEN, "AntStall.friendHome")
        return json
    }

    /**
     * @brief 关闭商店
     */
    private fun shopClose(
        shopId: String,
        billNo: String,
        userId: String,
    ): Boolean {
        try {
            val preResponse = AntStallRpcCall.preShopClose(shopId, billNo)
            val preJson = JSONObject(preResponse)

            if (!ResChecker.checkRes(TAG, preJson)) {
                Log.error(TAG, "shopClose err: $preResponse")
                return false
            }

            val income = preJson.getJSONObject("astPreviewShopSettleVO").getJSONObject("income")
            val closeResponse = AntStallRpcCall.shopClose(shopId)
            val closeJson = JSONObject(closeResponse)

            if (ResChecker.checkRes(TAG, closeJson)) {
                Log.stall(
                    "蚂蚁新村⛪收取在[${UserMap.getMaskName(userId)}]的摊位获得${
                        income.getString(
                            "amount",
                        )
                    }",
                )
                return true
            } else {
                Log.error(TAG, "shopClose err: $closeResponse")
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "shopClose err:", t)
        }
        return false
    }

    /**
     * @brief 处理任务列表
     */
    private fun taskList(
        allowMarkDone: Boolean = true,
        executionState: TaskFlowExecutionState = TaskFlowExecutionState(),
        goldenBeanOnly: Boolean = false,
    ): TaskExecutionOutcome {
        try {
            val adapter = StallTaskFlowAdapter(goldenBeanOnly)
            val result =
                TaskFlowEngine(
                    adapter = adapter,
                    roundSleepMs = 425L,
                    executionState = executionState,
                ).run()
            if (allowMarkDone && result.completed && !result.stopped && adapter.canMarkTasksDone()) {
                Status.setFlagToday(StatusFlags.FLAG_ANTSTALL_TASKS_DONE)
            }
            return when {
                result.interrupted -> TaskExecutionOutcome.CANCELLED
                result.failureCount > 0 || result.stopped -> TaskExecutionOutcome.FAILED
                result.deferredUntil != null -> TaskExecutionOutcome.DEFERRED
                result.actionAttempted || result.completed -> TaskExecutionOutcome.SUCCESS
                else -> TaskExecutionOutcome.SKIPPED
            }
        } catch (t: Throwable) {
            if (t is InterruptedException || t is CancellationException) throw t
            Log.printStackTrace(TAG, "taskList err:", t)
        }
        return TaskExecutionOutcome.FAILED
    }

    private fun buildStallTaskItems(response: JSONObject): List<TaskFlowItem> {
        val items = mutableListOf<TaskFlowItem>()
        val signListModel = response.optJSONObject("signListModel")
        if (signListModel != null && !signListModel.optBoolean("currentKeySigned", true)) {
            items.add(
                TaskFlowItem(
                    id = STALL_SIGN_TASK_TYPE,
                    title = "新村签到",
                    status = TaskStatus.TODO.name,
                    type = STALL_SIGN_TASK_TYPE,
                    actionType = "SIGN",
                    blacklistKeys = emptyList(),
                    raw = JSONObject().put("signListModel", signListModel),
                ),
            )
        }

        val taskModels = response.optJSONArray("taskModels") ?: return items
        for (i in 0 until taskModels.length()) {
            val task = taskModels.optJSONObject(i) ?: continue
            val taskType = task.optString("taskType").trim()
            if (taskType.isBlank()) {
                continue
            }
            val bizInfo = parseStallBizInfo(task.opt("bizInfo"))
            val taskTitle = getStallTaskTitle(task, bizInfo, taskType)
            val taskStatus = task.optString("taskStatus").trim()
            val actionType =
                bizInfo.optString("actionType").trim().ifBlank {
                    task.optString("actionType").trim()
                }
            val awardCount =
                bizInfo.optString("awardCount").trim().ifBlank {
                    task.optString("awardCount").trim()
                }
            val raw =
                JSONObject()
                    .put("task", task)
                    .put("bizInfo", bizInfo)
                    .put("taskKey", buildStallTaskKey(taskType))
                    .put("awardCount", awardCount)

            items.add(
                TaskFlowItem(
                    id = taskType,
                    title = taskTitle,
                    status = taskStatus,
                    type = taskType,
                    actionType = actionType,
                    blacklistKeys = listOf(taskType, taskTitle).filter { it.isNotBlank() },
                    raw = raw,
                    progress = "actionType=${actionType.ifBlank { "UNKNOWN" }} award=$awardCount",
                    current = if (task.has("taskProgress") && !task.isNull("taskProgress")) task.optInt("taskProgress") else null,
                    limit = if (task.has("taskRequire") && !task.isNull("taskRequire")) task.optInt("taskRequire") else null,
                ),
            )
        }
        return items
    }

    private inner class StallTaskFlowAdapter(private val goldenBeanOnly: Boolean) : TaskFlowAdapter {
        private var querySucceeded = false
        private var latestItems: List<TaskFlowItem> = emptyList()
        private var unknownPhaseSeen = false
        private var unknownFailureSeen = false

        override val moduleName: String = STALL_TASK_BLACKLIST_MODULE
        override val flowName: String = "新村任务"

        override fun isFlowHandledToday(): Boolean =
            !goldenBeanOnly && Status.hasFlagToday(StatusFlags.FLAG_ANTSTALL_TASKS_DONE)

        override fun query(): JSONObject {
            val response = AntStallRpcCall.taskList()
            val root = JsonUtil.parseJSONObjectOrNull(response) ?: return JSONObject()
                .put("success", false)
                .put("resultDesc", "taskList返回空或无法解析")
            if (ResChecker.checkRes(TAG, root)) {
                try {
                    val benefit = JsonUtil.parseJSONObjectOrNull(AntStallRpcCall.taskBenefit())
                    if (benefit != null && ResChecker.checkRes(TAG, benefit)) {
                        val current = root.optJSONArray("taskModels") ?: JSONArray().also { root.put("taskModels", it) }
                        val extra = benefit.optJSONArray("taskModels")
                        if (extra != null) {
                            val seen = (0 until current.length()).mapNotNull { current.optJSONObject(it)?.optString("taskType") }.toMutableSet()
                            for (i in 0 until extra.length()) {
                                val task = extra.optJSONObject(i) ?: continue
                                val type = task.optString("taskType").trim()
                                if (type.isBlank() || !seen.add(type)) continue
                                current.put(task)
                            }
                        }
                    }
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
                    Log.error(TAG, "新村 task.benefit 合并失败: ${t.message}")
                }
            }
            return root
        }

        override fun isQuerySuccess(response: JSONObject): Boolean {
            querySucceeded = ResChecker.checkRes(TAG, response)
            return querySucceeded
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val items = buildStallTaskItems(response).filter { item ->
                !goldenBeanOnly || isStallRewardReadyStatus(item.status) ||
                    GameCenterPlayRpcCall.describeTask(item.raw).urlParameters["source"] == "goldenbean_farmbubble_xincun_qiandao"
            }
            latestItems = items
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            if (item.type == STALL_SIGN_TASK_TYPE) {
                return TaskFlowPhase.READY_TO_COMPLETE
            }
            return when {
                isStallRewardReadyStatus(item.status) -> TaskFlowPhase.REWARD_READY
                isStallTerminalStatus(item.status) -> TaskFlowPhase.TERMINAL
                isStallTodoStatus(item.status) ->
                    if (resolveStallTaskCompleteRoute(item) == StallTaskCompleteRoute.BUSINESS_ACTION &&
                        GameCenterPlayRpcCall.resolveTaskAction(item.raw).action !=
                        GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT
                    ) {
                        TaskFlowPhase.BUSINESS_ACTION
                    } else {
                        TaskFlowPhase.READY_TO_COMPLETE
                    }
                else -> TaskFlowPhase.UNKNOWN
            }
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            if (Thread.currentThread().isInterrupted) {
                return true
            }

            val phase = mapPhase(item)
            if (phase == TaskFlowPhase.BUSINESS_ACTION) {
                logStallTaskOnce("新村任务⛪[${item.title}]等待游戏业务完成确认，进度=${item.current ?: "未知"}/${item.limit}")
            }
            if (phase == TaskFlowPhase.REWARD_READY && stallReceiveAward.value != true) {
                logStallTaskOnce("新村任务⛪[${item.title}]已完成，未开启领奖，跳过领取")
                return true
            }
            if (item.type == STALL_INVITE_REGISTER_TASK_TYPE &&
                phase == TaskFlowPhase.READY_TO_COMPLETE &&
                stallInviteRegister.value != true
            ) {
                logStallTaskOnce("新村任务⛪[${item.title}]未开启邀请好友开通，跳过")
                return true
            }
            return false
        }

        override fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>?): Boolean {
            val blacklisted = super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)
            if (blacklisted) {
                logStallTaskOnce("新村任务⛪[${item.title}]已在黑名单中，跳过处理")
            }
            return blacklisted
        }

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean =
            mapPhase(item) != TaskFlowPhase.TERMINAL && !isBlacklisted(item, autoBlacklist)

        override fun receive(item: TaskFlowItem): TaskFlowActionResult = receiveTaskAward(item)

        override fun complete(item: TaskFlowItem): TaskFlowActionResult =
            when (item.type) {
                STALL_SIGN_TASK_TYPE -> {
                    signToday()
                }

                else -> {
                    when (resolveStallTaskCompleteRoute(item)) {
                        StallTaskCompleteRoute.GAME_PLAY_DURATION -> completeGamePlayDurationTask(item)
                        StallTaskCompleteRoute.BUSINESS_ACTION -> {
                            val decision = GameCenterPlayRpcCall.resolveTaskAction(item.raw)
                            if (decision.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT) {
                                kotlinx.coroutines.runBlocking {
                                    NonDurationGameTask.advance(requireNotNull(decision.mappedTask), item.raw,
                                        detail = stallTaskActionDetail(item, "gameReport"), logger = Log::stall)
                                }
                            } else {
                                TaskFlowActionResult.defer(
                                    deferredReason = DeferredReason.PREREQUISITE_PENDING,
                                    message = "等待所属业务进度达标",
                                    raw = item.raw?.toString().orEmpty(),
                                    detail = stallTaskActionDetail(item, "businessProgress"),
                                )
                            }
                        }
                        StallTaskCompleteRoute.DAILY_QA -> {
                            completeDailyQuestionTask(item)
                        }

                        StallTaskCompleteRoute.INVITE_REGISTER -> {
                            completeInviteRegisterTask(item)
                        }

                        StallTaskCompleteRoute.XLIGHT -> {
                            handleXlightTask(item)
                        }

                        StallTaskCompleteRoute.OPEN_SHOP -> {
                            completeOpenShopTask(item)
                        }

                        StallTaskCompleteRoute.FINISH -> {
                            finishTask(item)
                        }

                    }
                }
            }

        override fun actionKey(
            item: TaskFlowItem,
            action: TaskFlowAction,
        ): String {
            val taskKey = buildStallTaskKey(item.type)
            return when (action) {
                TaskFlowAction.RECEIVE -> "receive:$taskKey"
                TaskFlowAction.COMPLETE -> "complete:$taskKey"
                else -> super<TaskFlowAdapter>.actionKey(item, action)
            }
        }

        override fun afterFailure(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
            decision: TaskFlowDecision,
        ) {
            if (result.failureType == TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW) {
                unknownFailureSeen = true
            }
        }

        override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
            Log.stall("新村任务⛪全部处理完成[${snapshot.completedTasks}/${snapshot.totalTasks}]")
        }

        override fun onUnknownPhase(
            item: TaskFlowItem,
            phase: TaskFlowPhase,
        ) {
            unknownPhaseSeen = true
            Log.error(
                TAG,
                "$flowName[未知状态：${item.title}] taskId=${item.id.ifBlank { "UNKNOWN" }} " +
                    "status=${item.status.ifBlank { "UNKNOWN" }} actionType=${item.actionType.ifBlank { "UNKNOWN" }}",
            )
        }

        override fun logInfo(message: String) {
            Log.stall(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        fun canMarkTasksDone(): Boolean {
            if (!querySucceeded || unknownPhaseSeen || unknownFailureSeen) {
                return false
            }
            val autoBlacklist = TaskBlacklist.getBlacklist(moduleName)
            for (item in latestItems) {
                if (super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)) {
                    continue
                }
                if (mapPhase(item) != TaskFlowPhase.TERMINAL) {
                    return false
                }
            }
            return true
        }
    }

    /**
     * @brief 处理X-light任务
     */
    private fun handleXlightTask(item: TaskFlowItem): TaskFlowActionResult {
        val configResult = buildStallXlightTaskConfig(item)
        configResult.failure?.let { return it }
        val config =
            configResult.config ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "XLight任务配置不完整",
                rpc = "AntStall.handleXlightTask",
                raw = item.raw?.toString().orEmpty(),
                detail = stallTaskActionDetail(item, "xlightConfig"),
            )

        if (config.rounds <= 0) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.TERMINAL_DONE,
                message = "XLight任务剩余轮次不足",
                rpc = "AntStall.handleXlightTask",
                raw = item.raw?.toString().orEmpty(),
                detail = stallTaskActionDetail(item, "xlightRounds"),
            )
        }

        val session = buildStallXlightSession()
        val roundResult =
            executeStallXlightRound(
                config = config,
                item = item,
                session = session,
                processedEventKeys = mutableSetOf(),
            )
        roundResult.failure?.let { return it }
        val finishedCount = roundResult.finishedCount

        return if (finishedCount > 0) {
            Log.stall("蚂蚁新村💣任务[${item.title}]完成")
            TaskFlowActionResult.success(refreshAfterAction = true)
        } else {
            tryTreatXlightTaskAsCompletedAfterRefresh(item)?.let { return it }
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "XLight未推进任何事件",
                rpc = "AntStallRpcCall.finish",
                raw = item.raw?.toString().orEmpty(),
                detail = stallTaskActionDetail(item, "xlightFinish"),
            )
        }
    }

    private fun tryTreatXlightTaskAsCompletedAfterRefresh(item: TaskFlowItem): TaskFlowActionResult? {
        val refreshedResponse = JsonUtil.parseJSONObjectOrNull(AntStallRpcCall.taskList()) ?: return null
        if (!ResChecker.checkRes(TAG, refreshedResponse)) {
            return null
        }
        val refreshedItems = buildStallTaskItems(refreshedResponse)
        val refreshedItem =
            refreshedItems.firstOrNull { refreshed ->
                item.id.isNotBlank() && refreshed.id == item.id
            } ?: refreshedItems.firstOrNull { refreshed ->
                item.title.isNotBlank() && refreshed.title == item.title
            } ?: return null
        return when {
            isStallTerminalStatus(refreshedItem.status) -> {
                Log.stall("新村浏览任务⚠️[${item.title}] XLight未推进事件，但刷新后已处于终态")
                TaskFlowActionResult.success()
            }

            isStallRewardReadyStatus(refreshedItem.status) -> {
                Log.stall("新村浏览任务⚠️[${item.title}] XLight未推进事件，但刷新后奖励已可领取")
                TaskFlowActionResult.success(refreshAfterAction = true)
            }

            else -> {
                null
            }
        }
    }

    private fun buildStallXlightTaskConfig(item: TaskFlowItem): StallXlightTaskConfigResult {
        val raw =
            item.raw ?: return StallXlightTaskConfigResult(
                failure = missingStallRawResult(item, "xlightConfig"),
            )
        val task = raw.optJSONObject("task")
        val bizInfo =
            raw.optJSONObject("bizInfo")
                ?: return StallXlightTaskConfigResult(failure = missingStallRawResult(item, "xlightConfig"))
        val targetUrl = bizInfo.optString("targetUrl").trim()
        if (targetUrl.isBlank()) {
            return StallXlightTaskConfigResult(
                failure =
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "XLight缺少targetUrl",
                        rpc = "AntStall.handleXlightTask",
                        raw = raw.toString(),
                        detail = stallTaskActionDetail(item, "xlightConfig"),
                    ),
            )
        }

        val pageUrl =
            UrlUtil.getFullNestedUrl(targetUrl, "url")
                ?: UrlUtil.getParamValue(targetUrl, "url")
                ?: targetUrl.takeIf { it.startsWith("http") }
        if (pageUrl.isNullOrBlank()) {
            return StallXlightTaskConfigResult(
                failure =
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "XLight无法解析pageUrl",
                        rpc = "AntStall.handleXlightTask",
                        raw = raw.toString(),
                        detail = stallTaskActionDetail(item, "xlightConfig"),
                    ),
            )
        }

        val spaceCode =
            UrlUtil.extractParamFromUrl(pageUrl, "spaceCodeFeeds")
                ?: UrlUtil.getParamValue(targetUrl, "spaceCodeFeeds")
        if (spaceCode.isNullOrBlank()) {
            return StallXlightTaskConfigResult(
                failure =
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "XLight无法解析spaceCodeFeeds",
                        rpc = "AntStall.handleXlightTask",
                        raw = raw.toString(),
                        detail = stallTaskActionDetail(item, "xlightConfig"),
                    ),
            )
        }

        val referToken =
            UrlUtil.extractParamFromUrl(pageUrl, "tokenFeeds")
                ?: UrlUtil.getParamValue(targetUrl, "tokenFeeds")
        val iepTaskSceneCode =
            UrlUtil
                .getParamValue(targetUrl, "iepTaskSceneCode")
                .orEmpty()
                .ifBlank { "ANTSTALL_TASK" }
        val iepTaskType =
            UrlUtil
                .getParamValue(targetUrl, "iepTaskType")
                .orEmpty()
                .ifBlank { item.type }
        val rightsTimes = task?.optInt("rightsTimes", 0) ?: 0
        val doneTimes =
            maxOf(
                UrlUtil.getParamValue(targetUrl, "taskDoneTimes")?.toIntOrNull() ?: 0,
                UrlUtil.getParamValue(targetUrl, "doneTimes")?.toIntOrNull() ?: 0,
            )
        val canDoTaskTimesLimit =
            UrlUtil.getParamValue(targetUrl, "canDoTaskTimesLimit")?.toIntOrNull()
                ?: task?.optInt("rightsTimesLimit", 0)?.takeIf { it > 0 }
        val completedTimes = maxOf(rightsTimes, doneTimes)
        val rounds = canDoTaskTimesLimit?.let { (it - completedTimes).coerceAtLeast(0) } ?: 1
        val positionExtMap = JSONObject()
        if (canDoTaskTimesLimit != null && referToken.isNullOrBlank()) {
            positionExtMap.put("canDoTaskTimesLimit", canDoTaskTimesLimit.toString())
        }

        return StallXlightTaskConfigResult(
            config =
                StallXlightTaskConfig(
                    pageUrl = pageUrl,
                    pageFrom = STALL_XLIGHT_PAGE_FROM,
                    spaceCode = spaceCode,
                    referToken = referToken,
                    iepTaskSceneCode = iepTaskSceneCode,
                    iepTaskType = iepTaskType,
                    rounds = rounds,
                    positionExtMap = positionExtMap,
                    usePagedSearchInfo =
                        referToken.isNullOrBlank() &&
                            pageUrl.contains("multi-stage-task.html"),
                ),
        )
    }

    private fun executeStallXlightRound(
        config: StallXlightTaskConfig,
        item: TaskFlowItem,
        session: String,
        processedEventKeys: MutableSet<String>,
    ): StallXlightRoundResult {
        var playingPageInfo: String? = null
        var pageNo = 1
        var finishedCount = 0

        while (pageNo <= 5 && finishedCount < config.rounds) {
            val response =
                AntStallRpcCall.xlightPlugin(
                    pageUrl = config.pageUrl,
                    pageFrom = config.pageFrom,
                    spaceCode = config.spaceCode,
                    session = session,
                    referToken = config.referToken,
                    searchInfo = if (config.usePagedSearchInfo) buildStallXlightSearchInfo(pageNo) else null,
                    playingPageInfo = playingPageInfo,
                    positionExtMap = config.positionExtMap.takeIf { it.length() > 0 },
                    pageNo = pageNo,
                )
            val json =
                JsonUtil.parseJSONObjectOrNull(response) ?: return StallXlightRoundResult(
                    finishedCount,
                    emptyStallActionResponse(
                        rpc = "AntStallRpcCall.xlightPlugin",
                        item = item,
                        action = "xlightPlugin",
                        raw = response,
                    ),
                )
            val playingResult = json.optJSONObject("playingResult")
            if (RpcOfflineRisk.isAdTrafficRisk(json) && playingResult == null) {
                return StallXlightRoundResult(
                    finishedCount,
                    stallTaskActionFailureResult(
                        response = json,
                        rpc = "AntStallRpcCall.xlightPlugin",
                        detail = stallTaskActionDetail(item, "xlightPlugin"),
                    ),
                )
            }
            val resolvedPlayingResult =
                playingResult ?: return StallXlightRoundResult(
                    finishedCount,
                    buildStallXlightPluginFailureResult(item, json, "XLight缺少playingResult"),
                )
            val playingBizId = resolvedPlayingResult.optString("playingBizId").trim()
            if (playingBizId.isBlank()) {
                return StallXlightRoundResult(
                    finishedCount,
                    buildStallXlightPluginFailureResult(item, json, "XLight缺少playingBizId"),
                )
            }

            val nextPlayingPageInfo = resolvedPlayingResult.optString("playingPageInfo").trim().ifBlank { null }
            val hasNextPage = json.optJSONObject("pagingParam")?.optBoolean("hasNext", false) == true
            val eventList =
                resolvedPlayingResult.optJSONArray("eventRewardInfoList")
                    ?: JsonUtil.getValueByPathObject(
                        resolvedPlayingResult,
                        "eventRewardDetail.eventRewardInfoList",
                    ) as? JSONArray
            if (eventList == null || eventList.length() == 0) {
                if (nextPlayingPageInfo.isNullOrBlank() && !(config.usePagedSearchInfo && hasNextPage)) {
                    return StallXlightRoundResult(
                        finishedCount,
                        buildStallXlightPluginFailureResult(item, json, "XLight未返回可完成浏览事件"),
                    )
                }
                playingPageInfo = nextPlayingPageInfo
                pageNo++
                continue
            }

            val browseEvents = mutableListOf<Pair<String, JSONObject>>()
            val queuedEventKeys = mutableSetOf<String>()
            for (j in 0 until eventList.length()) {
                val eventInfo = eventList.optJSONObject(j) ?: continue
                if (eventInfo.optString("playingEventType").trim() != "BROWSE") {
                    continue
                }
                val eventKey = buildStallXlightEventKey(playingBizId, eventInfo)
                if (!processedEventKeys.contains(eventKey) && queuedEventKeys.add(eventKey)) {
                    browseEvents.add(eventKey to eventInfo)
                }
            }
            if (browseEvents.isEmpty()) {
                if (nextPlayingPageInfo.isNullOrBlank() && !(config.usePagedSearchInfo && hasNextPage)) {
                    return StallXlightRoundResult(
                        finishedCount,
                        buildStallXlightPluginFailureResult(item, json, "XLight未返回BROWSE事件"),
                    )
                }
                playingPageInfo = nextPlayingPageInfo
                pageNo++
                continue
            }

            browseEvents.sortBy { it.second.optInt("order", Int.MAX_VALUE) }
            var advanceToNextPage = false
            for ((eventKey, eventInfo) in browseEvents) {
                val finishResponse =
                    AntStallRpcCall.finish(
                        playBizId = playingBizId,
                        jsonObject = eventInfo,
                        iepTaskSceneCode = config.iepTaskSceneCode,
                        iepTaskType = config.iepTaskType,
                    )
                val finishJson =
                    JsonUtil.parseJSONObjectOrNull(finishResponse)
                        ?: return StallXlightRoundResult(
                            finishedCount,
                            emptyStallActionResponse(
                                rpc = "AntStallRpcCall.finish",
                                item = item,
                                action = "xlightFinish",
                                raw = finishResponse,
                            ),
                        )

                if (!isStallTaskRpcSuccess(finishJson)) {
                    return StallXlightRoundResult(
                        finishedCount,
                        stallTaskActionFailureResult(
                            response = finishJson,
                            rpc = "AntStallRpcCall.finish",
                            detail = stallTaskActionDetail(item, "xlightFinish"),
                        ),
                    )
                }

                processedEventKeys.add(eventKey)
                finishedCount++
                if (config.usePagedSearchInfo && nextPlayingPageInfo != null && finishedCount < config.rounds) {
                    playingPageInfo = nextPlayingPageInfo
                    pageNo++
                    advanceToNextPage = true
                    break
                }
            }

            if (advanceToNextPage) {
                continue
            }
            if (nextPlayingPageInfo.isNullOrBlank() &&
                !(config.usePagedSearchInfo && hasNextPage && finishedCount < config.rounds)
            ) {
                break
            }
            playingPageInfo = nextPlayingPageInfo
            pageNo++
        }

        return StallXlightRoundResult(finishedCount)
    }

    private fun buildStallXlightSearchInfo(pageNo: Int): JSONObject? {
        if (pageNo <= 1) {
            return null
        }
        return JSONObject().apply {
            put("rangeFilter", "goodsPrice:-")
            put("tabKey", "all")
        }
    }

    private fun buildStallXlightEventKey(
        playBizId: String,
        eventInfo: JSONObject,
    ): String = "$playBizId#${eventInfo.optInt("order", -1)}#${eventInfo.optInt("rewardId", -1)}#${eventInfo.optInt("eventStep", 0)}"

    private fun buildStallXlightSession(): String = "u_${RandomUtil.getRandomString(5)}_${RandomUtil.getRandomString(5)}"

    /**
     * @brief 今日签到
     */
    private fun signToday(): TaskFlowActionResult {
        val response = AntStallRpcCall.signToday()
        val json =
            JsonUtil.parseJSONObjectOrNull(response) ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "signToday返回空或无法解析",
                rpc = "AntStallRpcCall.signToday",
                raw = response,
                stopCurrentRound = true,
            )

        return if (isStallTaskRpcSuccess(json)) {
            Log.stall("蚂蚁新村⛪[签到成功]")
            TaskFlowActionResult.success()
        } else {
            stallTaskActionFailureResult(
                response = json,
                rpc = "AntStallRpcCall.signToday",
                detail = "taskType=$STALL_SIGN_TASK_TYPE action=signToday",
            )
        }
    }

    /**
     * @brief 领取任务奖励
     */
    private fun receiveTaskAward(item: TaskFlowItem): TaskFlowActionResult {
        val response = AntStallRpcCall.receiveTaskAward(item.type)
        val json =
            JsonUtil.parseJSONObjectOrNull(response) ?: return emptyStallActionResponse(
                rpc = "AntStallRpcCall.receiveTaskAward",
                item = item,
                action = "receiveTaskAward",
                raw = response,
            )

        return if (isStallTaskRpcSuccess(json)) {
            Log.stall("蚂蚁新村⛪[领取奖励:${item.title}]")
            TaskFlowActionResult.success()
        } else {
            stallTaskActionFailureResult(
                response = json,
                rpc = "AntStallRpcCall.receiveTaskAward",
                detail = stallTaskActionDetail(item, "receiveTaskAward"),
            )
        }
    }

    /**
     * @brief 完成任务
     */
    private fun finishTask(item: TaskFlowItem): TaskFlowActionResult {
        val source = GameCenterPlayRpcCall.describeTask(item.raw).urlParameters["source"]
        if (source == "goldenbean_farmbubble_xincun_qiandao") {
            val entry = GoldenBeanRpcCall.MASTER_ENTRY.copy(source = source)
            val raw = GoldenBeanRpcCall.index(entry)
            val index = GoldenBeanTreasureSupport.parseResponse(raw)
                ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "index").copy(raw = raw)
            if (!GoldenBeanTreasureSupport.isSuccess(index)) {
                return GoldenBeanTreasureSupport.actionResult(item, index, "index")
            }
            val alreadySigned = GoldenBeanTreasureSupport.isTodaySigned(index)
            val signed = if (alreadySigned) {
                GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.sync(
                    listOf("JAR_INFO", "SIGN", "MARKETING_POPUP", "TASK_LIST"), entry,
                ))
            } else {
                GoldenBeanTreasureSupport.handleDailySign(index, entry)
            }
            val rpc = if (alreadySigned) "GoldenBeanRpcCall.sync" else "GoldenBeanTreasureSupport.handleDailySign"
            if (signed == null) {
                return TaskFlowActionResult.failure(
                    TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "金豆签到未取得有效响应或服务端signKey，详见金豆签到错误",
                    rpc = rpc, detail = stallTaskActionDetail(item, "goldenBeanSign"),
                    continueCurrentRoundOnFailure = true,
                )
            }
            if (!GoldenBeanTreasureSupport.isSuccess(signed)) {
                return GoldenBeanTreasureSupport.actionResult(item, signed, "sign").copy(rpc = rpc)
            }
            return TaskFlowActionResult.defer(
                DeferredReason.STATE_CONFIRMATION,
                message = if (GoldenBeanTreasureSupport.isTodaySigned(signed)) "金豆已签到，回查新村任务及奖励"
                    else "金豆入口已查询，签到状态待确认，回查新村任务",
                rpc = rpc, raw = signed.toString(), refreshAfterAction = true,
                detail = stallTaskActionDetail(item, "goldenBeanSign"),
            )
        }
        val response =
            AntStallRpcCall.finishTask(
                "${item.type}_${System.currentTimeMillis()}",
                item.type,
            )
        val json =
            JsonUtil.parseJSONObjectOrNull(response) ?: return emptyStallActionResponse(
                rpc = "AntStallRpcCall.finishTask",
                item = item,
                action = "finishTask",
                raw = response,
            )

        return if (isStallTaskRpcSuccess(json)) {
            completedStallTaskResult(item)
        } else {
            val failure = stallTaskActionFailureResult(
                response = json,
                rpc = "AntStallRpcCall.finishTask",
                detail = stallTaskActionDetail(item, "finishTask"),
            )
            failure
        }
    }

    private enum class StallTaskRefreshState {
        REWARD_READY,
        TERMINAL,
        TODO,
        MISSING,
        QUERY_FAILED,
        UNKNOWN,
    }

    private data class StallTaskRefreshResult(
        val state: StallTaskRefreshState,
        val raw: String = "",
    )

    private fun completeDailyQuestionTask(item: TaskFlowItem): TaskFlowActionResult {
        val bizInfo = item.raw?.optJSONObject("bizInfo") ?: return missingStallRawResult(item, "dailyQuestion")
        val answerResult = ReadingDada.answerQuestion(bizInfo)
        if (answerResult.status == ReadingDada.AnswerQuestionStatus.RPC_FAILED) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = answerResult.message.ifBlank { "答题RPC失败" },
                rpc = "ReadingDada.answerQuestion",
                raw = answerResult.raw,
                detail = stallTaskActionDetail(item, "dailyQuestion"),
            )
        }

        val refreshResult = refreshStallTaskState(item.type)
        return when (refreshResult.state) {
            StallTaskRefreshState.REWARD_READY -> {
                TaskFlowActionResult.success(refreshAfterAction = true)
            }

            StallTaskRefreshState.TERMINAL,
            StallTaskRefreshState.MISSING,
            -> {
                TaskFlowActionResult.success()
            }

            StallTaskRefreshState.TODO -> {
                TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = buildDailyQuestionPendingMessage(answerResult.status),
                    rpc = "ReadingDada.answerQuestion",
                    raw = answerResult.raw.ifBlank { refreshResult.raw },
                    detail = stallTaskActionDetail(item, "dailyQuestionRefresh"),
                )
            }

            StallTaskRefreshState.QUERY_FAILED -> {
                TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "答题已提交，任务状态刷新失败",
                    rpc = "AntStallRpcCall.taskList",
                    raw = refreshResult.raw.ifBlank { answerResult.raw },
                    detail = stallTaskActionDetail(item, "dailyQuestionRefresh"),
                    continueCurrentRoundOnFailure = true,
                )
            }

            StallTaskRefreshState.UNKNOWN -> {
                TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "答题已提交，但任务状态刷新为未知状态",
                    rpc = "AntStallRpcCall.taskList",
                    raw = refreshResult.raw,
                    detail = stallTaskActionDetail(item, "dailyQuestionRefresh"),
                )
            }
        }
    }

    private fun buildDailyQuestionPendingMessage(status: ReadingDada.AnswerQuestionStatus): String =
        when (status) {
            ReadingDada.AnswerQuestionStatus.CONFIRMED_SUCCESS -> "答题完成，但任务状态仍未推进"
            ReadingDada.AnswerQuestionStatus.CONFIRMED_WRONG -> "答题完成但答案错误，任务状态仍未推进"
            ReadingDada.AnswerQuestionStatus.SUBMIT_SENT_WAIT_REFRESH -> "答题已提交，但任务状态仍未推进"
            ReadingDada.AnswerQuestionStatus.RPC_FAILED -> "答题任务未完成"
        }

    private fun refreshStallTaskState(taskType: String): StallTaskRefreshResult {
        for (attempt in 0 until STALL_TASK_REFRESH_ATTEMPTS) {

            val responseText = AntStallRpcCall.taskList()
            val response =
                JsonUtil.parseJSONObjectOrNull(responseText)
                    ?: return StallTaskRefreshResult(
                        state = StallTaskRefreshState.QUERY_FAILED,
                        raw = responseText,
                    )
            if (!ResChecker.checkRes(TAG, response)) {
                return StallTaskRefreshResult(
                    state = StallTaskRefreshState.QUERY_FAILED,
                    raw = response.toString(),
                )
            }

            val refreshedItem = buildStallTaskItems(response).firstOrNull { it.type == taskType }
            if (refreshedItem == null) {
                if (attempt < STALL_TASK_REFRESH_ATTEMPTS - 1) {
                    continue
                }
                Log.stall("新村任务[$taskType]提交后已离开待完成列表，按调用方终态规则处理")
                return StallTaskRefreshResult(
                    state = StallTaskRefreshState.MISSING,
                    raw = response.toString(),
                )
            }

            when {
                isStallRewardReadyStatus(refreshedItem.status) -> {
                    return StallTaskRefreshResult(
                        state = StallTaskRefreshState.REWARD_READY,
                        raw = response.toString(),
                    )
                }

                isStallTerminalStatus(refreshedItem.status) -> {
                    return StallTaskRefreshResult(
                        state = StallTaskRefreshState.TERMINAL,
                        raw = response.toString(),
                    )
                }

                isStallTodoStatus(refreshedItem.status) -> {
                    if (attempt < STALL_TASK_REFRESH_ATTEMPTS - 1) {
                        continue
                    }
                    return StallTaskRefreshResult(
                        state = StallTaskRefreshState.TODO,
                        raw = response.toString(),
                    )
                }

                else -> {
                    return StallTaskRefreshResult(
                        state = StallTaskRefreshState.UNKNOWN,
                        raw = response.toString(),
                    )
                }
            }
        }

        return StallTaskRefreshResult(state = StallTaskRefreshState.QUERY_FAILED)
    }

    /**
     * @brief 每日去好友家摆摊：摆摊动作本身即完成任务（服务端置 FINISHED），无需 finishTask
     */
    private fun completeOpenShopTask(item: TaskFlowItem): TaskFlowActionResult {
        val response = AntStallRpcCall.shopList()
        val json =
            try {
                JSONObject(response)
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "shopList err:", t)
                return emptyStallActionResponse(
                    rpc = "AntStallRpcCall.shopList",
                    item = item,
                    action = "shopList",
                    raw = response,
                )
            }
        if (!ResChecker.checkRes(TAG, json)) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "查询小摊列表失败",
                rpc = "AntStallRpcCall.shopList",
                raw = response,
                detail = stallTaskActionDetail(item, "shopList"),
                stopCurrentRound = true,
            )
        }
        val astUserShopList = json.optJSONArray("astUserShopList") ?: JSONArray()
        val shopId =
            (0 until astUserShopList.length())
                .asSequence()
                .mapNotNull { astUserShopList.optJSONObject(it) }
                .firstOrNull { it.optString("status") == "FREE" }
                ?.optString("shopId")
                ?.takeIf { it.isNotBlank() }
        if (shopId == null) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                message = "没有空闲小摊可摆摊",
                rpc = "AntStallRpcCall.shopList",
                detail = stallTaskActionDetail(item, "openShop"),
            )
        }

        val seats = collectOpenShopSeats()
        if (seats == null) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "查询好友捐赠排行失败",
                rpc = "AntStallRpcCall.rankDonateCount",
                detail = stallTaskActionDetail(item, "openShop"),
            )
        }

        if (!friendHomeOpen(seats, LinkedList(listOf(shopId)))) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                message = "未找到可摆摊好友座位",
                rpc = "AntStall.shopOpen",
                detail = stallTaskActionDetail(item, "openShop"),
            )
        }

        val refreshResult = refreshStallTaskState(item.type)
        return when (refreshResult.state) {
            StallTaskRefreshState.REWARD_READY -> {
                TaskFlowActionResult.success(refreshAfterAction = true)
            }

            StallTaskRefreshState.TERMINAL -> {
                TaskFlowActionResult.success()
            }

            StallTaskRefreshState.MISSING,
            StallTaskRefreshState.TODO,
            StallTaskRefreshState.UNKNOWN,
            -> {
                TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.STATE_CONFIRMATION,
                    message = "已去好友家摆摊，等待服务端状态确认",
                    rpc = "AntStallRpcCall.taskList",
                    raw = refreshResult.raw,
                    detail = stallTaskActionDetail(item, "openShopRefresh"),
                )
            }

            StallTaskRefreshState.QUERY_FAILED -> {
                TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "已去好友家摆摊，任务状态刷新失败",
                    rpc = "AntStallRpcCall.taskList",
                    raw = refreshResult.raw,
                    detail = stallTaskActionDetail(item, "openShopRefresh"),
                    continueCurrentRoundOnFailure = true,
                )
            }
        }
    }

    private fun completeInviteRegisterTask(item: TaskFlowItem): TaskFlowActionResult =
        if (inviteRegister()) {
            TaskFlowActionResult.success()
        } else {
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                message = "未找到可邀请好友或邀请未成功",
                rpc = "AntStall.inviteRegister",
                detail = stallTaskActionDetail(item, "inviteRegister"),
            )
        }

    private fun completedStallTaskResult(item: TaskFlowItem): TaskFlowActionResult {
        Log.stall("蚂蚁新村💣任务[${item.title}]完成")
        return TaskFlowActionResult.success()
    }

    private fun emptyStallActionResponse(
        rpc: String,
        item: TaskFlowItem,
        action: String,
        raw: String = "",
    ): TaskFlowActionResult =
        TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.RETRYABLE_RPC,
            message = "${action}返回空或无法解析",
            rpc = rpc,
            raw = raw,
            detail = stallTaskActionDetail(item, action),
            stopCurrentRound = true,
        )

    private fun buildStallXlightPluginFailureResult(
        item: TaskFlowItem,
        response: JSONObject,
        message: String,
    ): TaskFlowActionResult {
        val failureType = classifyStallTaskFailure(response)
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = extractStallTaskFailureCode(response),
            message = message,
            rpc = "AntStallRpcCall.xlightPlugin",
            raw = response.toString(),
            detail = stallTaskActionDetail(item, "xlightPlugin"),
            stopCurrentRound = failureType == TaskRpcFailureType.RETRYABLE_RPC,
        )
    }

    private fun missingStallRawResult(
        item: TaskFlowItem,
        action: String,
    ): TaskFlowActionResult =
        TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            message = "缺少任务原始数据",
            rpc = "StallTaskFlowAdapter.$action",
            detail = stallTaskActionDetail(item, action),
        )

    private fun stallTaskActionFailureResult(
        response: JSONObject,
        rpc: String,
        detail: String,
    ): TaskFlowActionResult {
        val code = extractStallTaskFailureCode(response)
        val message = extractStallTaskFailureMessage(response)
        val failureType = classifyStallTaskFailure(response)
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = code,
            message = message,
            rpc = rpc,
            raw = response.toString(),
            detail = detail,
            stopCurrentRound = failureType == TaskRpcFailureType.RETRYABLE_RPC,
        )
    }

    private fun stallTaskActionDetail(
        item: TaskFlowItem,
        action: String,
    ): String = "taskType=${item.type} taskName=${item.title} actionType=${item.actionType} action=$action"

    private fun buildStallTaskKey(taskType: String): String = taskType.ifBlank { "UNKNOWN_TASK" }

    private fun parseStallBizInfo(rawBizInfo: Any?): JSONObject =
        when (rawBizInfo) {
            is JSONObject -> {
                rawBizInfo
            }

            is String -> {
                rawBizInfo.takeIf { it.isNotBlank() }?.let {
                    JsonUtil.parseJSONObjectOrNull(it)
                } ?: JSONObject()
            }

            else -> {
                JSONObject()
            }
        }

    private fun getStallTaskTitle(
        task: JSONObject,
        bizInfo: JSONObject,
        taskType: String,
    ): String =
        sequenceOf(
            bizInfo.optString("taskTitle"),
            bizInfo.optString("title"),
            bizInfo.optString("taskName"),
            bizInfo.optString("taskDesc"),
            task.optString("taskTitle"),
            task.optString("title"),
            taskType,
        ).firstOrNull { it.isNotBlank() } ?: taskType

    private fun resolveStallTaskCompleteRoute(item: TaskFlowItem): StallTaskCompleteRoute =
        when {
            isDynamicXLightTask(item) -> StallTaskCompleteRoute.XLIGHT
            item.type == STALL_DAILY_QA_TASK_TYPE -> StallTaskCompleteRoute.DAILY_QA
            item.type == STALL_INVITE_REGISTER_TASK_TYPE -> StallTaskCompleteRoute.INVITE_REGISTER
            item.type == STALL_OPEN_SHOP_TASK_TYPE -> StallTaskCompleteRoute.OPEN_SHOP
            else -> {
                val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
                val bizInfo = item.raw?.optJSONObject("bizInfo")
                when {
                    // 新村页面倒计时由原完成接口处理，不等同于游戏中心时长上报。
                    descriptor.isGameTask && bizInfo?.optString("taskMode") == "COUNT_DOWN" &&
                        (bizInfo?.optInt("countDownSeconds") ?: 0) > 0 -> StallTaskCompleteRoute.FINISH
                    descriptor.contract != null -> StallTaskCompleteRoute.GAME_PLAY_DURATION
                    item.actionType == "VISIT_AUTO_FINISH" -> StallTaskCompleteRoute.FINISH
                    descriptor.isGameTask -> StallTaskCompleteRoute.BUSINESS_ACTION
                    item.actionType == "VISIT" && item.current != null && (item.limit ?: 0) > 0 ->
                        StallTaskCompleteRoute.BUSINESS_ACTION
                    else -> StallTaskCompleteRoute.FINISH
                }
            }
        }

    private fun isDynamicXLightTask(item: TaskFlowItem): Boolean {
        if (item.type == STALL_XLIGHT_TASK_TYPE) return true
        val targetUrl = item.raw?.optJSONObject("bizInfo")?.optString("targetUrl").orEmpty()
        if (targetUrl.isBlank()) return false
        val pageUrl =
            UrlUtil.getFullNestedUrl(targetUrl, "url")
                ?: UrlUtil.getParamValue(targetUrl, "url")
                ?: targetUrl.takeIf { it.startsWith("http") }
                ?: return false
        val spaceCode =
            UrlUtil.extractParamFromUrl(pageUrl, "spaceCodeFeeds")
                ?: UrlUtil.extractParamFromUrl(pageUrl, "spaceCode")
                ?: UrlUtil.getParamValue(targetUrl, "spaceCodeFeeds")
                ?: UrlUtil.getParamValue(targetUrl, "spaceCode")
        return spaceCode == STALL_XLIGHT_SPACE_CODE
    }

    private fun completeGamePlayDurationTask(item: TaskFlowItem): TaskFlowActionResult {
        val contract = stallGamePlayContract(item)
            ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少结构化游戏时长合同",
                rpc = "GameCenterPlayRpcCall.submit",
                detail = stallTaskActionDetail(item, "playDuration"),
            )
        val result = GameCenterPlayRpcCall.advanceDuration(
            "stall_game:${item.sceneCode}:${item.id}:${item.progress}", contract,
        )
        if (!result.success || result.deferredReason != null) return result
        Log.stall("新村游戏任务⛪[${item.title}]时长已上报")
        return finishTask(item)
    }

    private fun stallGamePlayContract(item: TaskFlowItem): GameCenterPlayRpcCall.Contract? =
        item.raw?.let { GameCenterPlayRpcCall.resolveContract(it) }

    private fun isStallRewardReadyStatus(taskStatus: String): Boolean =
        taskStatus == TaskStatus.FINISHED.name ||
            taskStatus == "COMPLETE" ||
            taskStatus == "WAIT_RECEIVE" ||
            taskStatus == "TO_RECEIVE" ||
            taskStatus == "UNLOCKED"

    private fun isStallTerminalStatus(taskStatus: String): Boolean =
        taskStatus == TaskStatus.RECEIVED.name ||
            taskStatus == "HAS_RECEIVED" ||
            taskStatus == "DONE" ||
            taskStatus == "COMPLETED"

    private fun isStallTodoStatus(taskStatus: String): Boolean =
        taskStatus == TaskStatus.TODO.name ||
            taskStatus == "WAIT_COMPLETE"

    private fun isStallTaskRpcSuccess(response: JSONObject): Boolean {
        response.optJSONObject("resData")?.let {
            return isStallTaskRpcSuccess(it)
        }
        if (response.has("success")) {
            return response.optBoolean("success", false)
        }
        if (response.has("isSuccess")) {
            return response.optBoolean("isSuccess", false)
        }

        val resultCode = response.opt("resultCode")
        when (resultCode) {
            is Number -> {
                if (resultCode.toInt() == 100 || resultCode.toInt() == 200) return true
            }

            is String -> {
                if (resultCode.equals("SUCCESS", ignoreCase = true) ||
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

        if ("SUCCESS".equals(response.optString("memo"), ignoreCase = true)) {
            return true
        }
        val resultDesc = response.optString("resultDesc").trim()
        if (resultDesc == "成功" || resultDesc == "处理成功") {
            return true
        }
        val resultView = response.optString("resultView").trim()
        return resultView == "成功" || resultView == "处理成功"
    }

    private fun classifyStallTaskFailure(response: JSONObject): TaskRpcFailureType {
        response.optJSONObject("resData")?.let {
            return classifyStallTaskFailure(it)
        }
        val code = extractStallTaskFailureCode(response)
        val message = extractStallTaskFailureMessage(response)
        return when {
            isStallTaskAlreadyHandled(response) ||
                containsAnyStall(message, "已领取", "已经领取", "重复领取", "重复领奖", "重复完成", "已完成", "任务已完结", "任务已结束", "无状态转换处理") -> {
                TaskRpcFailureType.TERMINAL_DONE
            }

            RpcOfflineRisk.isAdTrafficRisk(response) -> {
                TaskRpcFailureType.BUSINESS_LIMIT
            }

            ResChecker.isSilentFailure(response) ||
                code == "CAMP_TRIGGER_ERROR" ||
                code.contains("LIMIT", ignoreCase = true) ||
                containsAnyStall(message, "上限", "限制", "受限", "不可领取", "资格不足", "兑完", "风控", "风险") -> {
                TaskRpcFailureType.BUSINESS_LIMIT
            }

            code == "400000040" ||
                containsAnyStall(message, "不支持rpc调用", "不支持RPC完成") -> {
                TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
            }

            code in setOf("20020012", "TASK_ID_INVALID", "ILLEGAL_ARGUMENT", "PROMISE_TEMPLATE_NOT_EXIST") ||
                containsAnyStall(message, "参数错误", "任务ID非法", "模板不存在") -> {
                TaskRpcFailureType.NON_RETRYABLE_INVALID
            }

            code in
                setOf(
                    "3000",
                    "REMOTE_INVOKE_EXCEPTION",
                    "OP_REPEAT_CHECK",
                    "SYSTEM_BUSY",
                    "NETWORK_ERROR",
                    "I07",
                    "USER_FREQUENTLY_LOCK",
                ) ||
                containsAnyStall(message, "系统出错", "系统繁忙", "稍后", "繁忙", "频繁", "重试", "需要验证", "访问被拒绝") ||
                isStallFailureMarkedRetryable(response) -> {
                TaskRpcFailureType.RETRYABLE_RPC
            }

            else -> {
                TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
            }
        }
    }

    private fun isStallTaskAlreadyHandled(response: JSONObject): Boolean {
        val code = extractStallTaskFailureCode(response)
        val message = extractStallTaskFailureMessage(response)
        return code == "400000030" ||
            code == "B000000008" ||
            containsAnyStall(message, "任务已完结", "无状态转换处理")
    }

    private fun extractStallTaskFailureCode(response: JSONObject): String {
        response.optJSONObject("resData")?.let {
            return extractStallTaskFailureCode(it)
        }
        return response
            .optString("code")
            .trim()
            .ifBlank { response.optString("errorCode").trim() }
            .ifBlank { response.optString("resultCode").trim() }
            .ifBlank { response.optString("retCode").trim() }
            .ifBlank { response.optString("sspErrorCode").trim() }
            .ifBlank { response.optString("errCode").trim() }
            .ifBlank {
                response
                    .opt("error")
                    ?.toString()
                    ?.trim()
                    .orEmpty()
            }
    }

    private fun extractStallTaskFailureMessage(response: JSONObject): String {
        response.optJSONObject("resData")?.let {
            return extractStallTaskFailureMessage(it)
        }
        return sequenceOf(
            response.optString("desc").trim(),
            response.optString("errorMsg").trim(),
            response.optString("resultDesc").trim(),
            response.optString("resultMessage").trim(),
            response.optString("resultMsg").trim(),
            response.optString("errorMessage").trim(),
            response.optString("memo").trim(),
            response.optString("message").trim(),
            response.optString("sspErrorMsg").trim(),
            response.optString("resultView").trim(),
            response.optString("errorTip").trim(),
        ).firstOrNull { it.isNotBlank() } ?: response.toString()
    }

    private fun isStallFailureMarkedRetryable(response: JSONObject): Boolean {
        response.optJSONObject("resData")?.let {
            return isStallFailureMarkedRetryable(it)
        }
        return listOf("retryable", "retriable", "canRetry").any { key ->
            response.has(key) && response.optBoolean(key, false)
        }
    }

    private fun containsAnyStall(
        text: String,
        vararg keywords: String,
    ): Boolean = keywords.any { keyword -> text.contains(keyword, ignoreCase = true) }

    private fun logStallTaskOnce(message: String) {
        if (loggedTaskMessages.add(message)) {
            Log.stall(message)
        }
    }

    /**
     * @brief 邀请好友注册
     */
    private fun inviteRegister(): Boolean {
        if (stallInviteRegister.value != true) return false

        try {
            val response = AntStallRpcCall.rankInviteRegister()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "rankInviteRegister err: $response")
                return false
            }

            val friendRankList = json.optJSONArray("friendRankList") ?: return false
            if (friendRankList.length() == 0) return false

            for (i in (0 until friendRankList.length()).shuffled()) {
                val friend = friendRankList.getJSONObject(i)

                if (!friend.optBoolean("canInviteRegister", false) ||
                    friend.getString("userStatus") != "UNREGISTER"
                ) {
                    continue
                }

                val userId = friend.getString("userId")
                if (FriendGuard.shouldSkipFriend(userId, TAG, "邀请开通新村")) {
                    continue
                }
                if (!stallInviteRegisterList.contains(userId)) {
                    continue
                }

                val inviteResponse = AntStallRpcCall.friendInviteRegister(userId)
                val inviteJson = JSONObject(inviteResponse)

                if (ResChecker.checkRes(TAG, inviteJson)) {
                    Log.stall("蚂蚁新村⛪邀请好友[${UserMap.getMaskName(userId)}]#开通新村")
                    return true
                } else {
                    Log.error(TAG, "friendInviteRegister err: $inviteJson")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "InviteRegister err:", t)
        }
        return false
    }

    /**
     * @brief 分享助力
     */
    private fun shareP2P(): String? {
        try {
            val response = AntStallRpcCall.shareP2P()
            val json = JSONObject(response)

            if (json.optBoolean("success")) {
                val shareId = json.getString("shareId")
                Log.stall("蚂蚁新村⛪[分享助力]")
                return shareId
            } else {
                Log.error(TAG, "shareP2P err: $response")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "shareP2P err:", t)
        }
        return null
    }

    /**
     * @brief 助力好友
     */
    private fun assistFriend(): Boolean {
        try {
            if (stallAssistFriend.value != true) return false

            if (!Status.canAntStallAssistFriendToday()) {
                Log.stall("今日新村助力次数已用完。")
                return false
            }

            val friendSet = assistFriendList.resolvedIds()
            if (friendSet.isEmpty()) {
                Log.stall("未设置新村助力好友列表。")
                return false
            }

            Log.stall("开始为 ${friendSet.size} 位好友进行新村助力...")
            var progressed = false

            for (safeUid in friendSet.shuffled()) {
                if (FriendGuard.shouldSkipFriend(safeUid, TAG, "新村助力")) {
                    continue
                }
                val shareId =
                    Base64.encodeToString(
                        "$safeUid-${RandomUtil.getRandomInt(5)}ANUTSALTML_2PA_SHARE".toByteArray(),
                        Base64.NO_WRAP,
                    )

                val response = AntStallRpcCall.achieveBeShareP2P(shareId)
                val json = JSONObject(response)
                val name = UserMap.getMaskName(safeUid)

                if (!json.optBoolean("success")) {
                    when (json.getString("code")) {
                        "600000028" -> {
                            Log.stall("新村助力🮐被助力次数上限[$name]")
                            continue
                        }

                        "600000027" -> {
                            Log.stall("新村助力💪今日助力他人次数上限")
                            Status.antStallAssistFriendToday()
                            return progressed
                        }

                        else -> {
                            Log.error(TAG, "新村助力😔失败[$name]${json.optString("desc")}")
                            continue
                        }
                    }
                }

                Log.stall("新村助力🎉成功[$name]")
                progressed = true
            }

            Status.antStallAssistFriendToday()
            return progressed
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "assistFriend err:", t)
        }
        return false
    }

    /**
     * @brief 捐赠项目
     */
    private fun donate(): Boolean {
        try {
            val response = AntStallRpcCall.projectList()
            val json = JSONObject(response)

            if (json.optString("resultCode", "") != "SUCCESS") return false

            // 检查余额
            val userInfo = json.optJSONObject("astUserInfoVO")
            if (userInfo != null) {
                val currentCoinAmount =
                    userInfo
                        .optJSONObject("currentCoin")
                        ?.optDouble("amount", 0.0) ?: 0.0

                if (currentCoinAmount < 15000) {
                    return false
                }
            }

            // 查找在线项目
            val projects = json.optJSONArray("astProjectVOS") ?: return false
            var progressed = false

            for (i in 0 until projects.length()) {
                val project = projects.optJSONObject(i) ?: continue

                if (project.optString("status", "") == "ONLINE") {
                    val projectId = project.optString("projectId", "")

                    // 获取项目详情
                    val detailResponse = AntStallRpcCall.projectDetail(projectId)
                    val detailJson = JSONObject(detailResponse)

                    if (detailJson.optString("resultCode", "") == "SUCCESS") {
                        // 执行捐赠
                        val donateResponse = AntStallRpcCall.projectDonate(projectId)
                        val donateJson = JSONObject(donateResponse)

                        val astProjectVO = donateJson.optJSONObject("astProjectVO")
                        if (astProjectVO != null) {
                            val title = astProjectVO.optString("title", "未知项目")

                            if (donateJson.optString("resultCode", "") == "SUCCESS") {
                                Log.stall("蚂蚁新村⛪[捐赠:$title]")
                                Status.setStallDonateToday()
                                progressed = true
                            }
                        }
                    }
                }
            }
            return progressed
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "donate err:", t)
        }
        return false
    }

    /**
     * @brief 进入下一村
     */
    private fun roadmap(): Boolean {
        try {
            val latestHome = queryStallHomeOrNull("roadmap refreshHome") ?: return false
            if (!latestHome.optBoolean("needUpgradeVillage", false)) {
                return false
            }

            val roadmapResponse = AntStallRpcCall.roadmap()
            val roadmapJson = JSONObject(roadmapResponse)
            if (!ResChecker.checkRes(TAG, roadmapJson)) {
                Log.error(TAG, "roadmap err: $roadmapResponse")
                return false
            }

            val currentVillage = latestHome.optJSONObject("currentVillage")
            val currentVillageName = currentVillage?.optString("villageName")?.trim().orEmpty()
            val currentVillageType = currentVillage?.optString("villageType")?.trim().orEmpty()
            val expectedVillageName =
                latestHome.optString("nextVillageName").trim().ifBlank {
                    resolveNextVillageName(roadmapJson.optJSONArray("roadList"), currentVillageName, currentVillageType)
                }

            val nextVillageResponse = AntStallRpcCall.nextVillage()
            val nextVillageJson = JSONObject(nextVillageResponse)
            if (!ResChecker.checkRes(TAG, nextVillageJson)) {
                Log.error(TAG, "nextVillage err: $nextVillageResponse")
                return false
            }

            val verifiedHome = queryStallHomeOrNull("roadmap verifyHome") ?: return false
            val verifiedVillage = verifiedHome.optJSONObject("currentVillage")
            val verifiedVillageName = verifiedVillage?.optString("villageName")?.trim().orEmpty()
            val verifiedVillageType = verifiedVillage?.optString("villageType")?.trim().orEmpty()
            val verifiedNeedUpgradeVillage = verifiedHome.optBoolean("needUpgradeVillage", false)
            val actualVillage = verifiedVillageName.ifBlank { verifiedVillageType }
            val villageChanged =
                verifiedVillageName != currentVillageName || verifiedVillageType != currentVillageType
            if (!villageChanged || verifiedNeedUpgradeVillage || actualVillage.isBlank()) {
                Log.error(
                    TAG,
                    "新村路线[action=nextVillage rpc=com.alipay.antstall.user.ast.next.village " +
                        "classification=UNKNOWN_NEEDS_REVIEW decision=LOG_ONLY " +
                        "preVillage=${currentVillageName.ifBlank { currentVillageType }} " +
                        "expectedVillage=$expectedVillageName actualVillage=$actualVillage " +
                        "needUpgrade=$verifiedNeedUpgradeVillage raw=$nextVillageJson home=$verifiedHome]",
                )
                return false
            }

            val flagKey = StatusFlags.FLAG_ANTSTALL_ROADMAP_VISITED_PREFIX + actualVillage
            Log.stall("蚂蚁新村⛪[进入:$actualVillage]成功")
            Status.setFlagToday(flagKey)
            return true
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "roadmap err:", t)
        }
        return false
    }

    private fun queryStallHomeOrNull(action: String): JSONObject? {
        val response = AntStallRpcCall.home()
        val json = JSONObject(response)
        if (!ResChecker.checkRes(TAG, json)) {
            Log.error(TAG, "$action err: $response")
            return null
        }
        return json
    }

    private fun resolveNextVillageName(
        roadList: JSONArray?,
        currentVillageName: String,
        currentVillageType: String,
    ): String {
        if (roadList == null) {
            return ""
        }

        var currentIndex = -1
        for (i in 0 until roadList.length()) {
            val road = roadList.optJSONObject(i) ?: continue
            val villageType = road.optString("villageType").trim()
            val villageName = road.optString("villageName").trim()
            if ((currentVillageType.isNotBlank() && villageType == currentVillageType) ||
                (currentVillageName.isNotBlank() && villageName == currentVillageName)
            ) {
                currentIndex = i
                break
            }
        }

        if (currentIndex >= 0) {
            for (i in currentIndex + 1 until roadList.length()) {
                val road = roadList.optJSONObject(i) ?: continue
                val villageName = road.optString("villageName").trim()
                if (villageName.isNotBlank()) {
                    return villageName
                }
            }
        }

        for (i in 0 until roadList.length()) {
            val road = roadList.optJSONObject(i) ?: continue
            if (road.optString("status").trim() == "LOCK") {
                val villageName = road.optString("villageName").trim()
                if (villageName.isNotBlank()) {
                    return villageName
                }
            }
        }

        return ""
    }

    /**
     * @brief 收集肥料
     */
    private fun collectManure() {
        try {
            val response = AntStallRpcCall.queryManureInfo()
            val json = JSONObject(response)

            if (!json.optBoolean("success")) {
                Log.error(TAG, "collectManure err: $response")
                return
            }

            val astManureInfoVO = json.getJSONObject("astManureInfoVO")
            if (astManureInfoVO.optBoolean("hasManure")) {
                val manure = astManureInfoVO.getInt("manure")
                val collectResponse = AntStallRpcCall.collectManure()
                val collectJson = JSONObject(collectResponse)

                if (ResChecker.checkRes(TAG, collectJson)) {
                    val refreshed = JSONObject(AntStallRpcCall.queryManureInfo())
                    if (!refreshed.optBoolean("success")) {
                        Log.error(TAG, "collectManure confirm err: $refreshed")
                        return
                    }
                    val refreshedInfo = refreshed.optJSONObject("astManureInfoVO")
                    if (refreshedInfo == null || !refreshedInfo.has("hasManure")) {
                        Log.error(TAG, "collectManure confirm missing astManureInfoVO.hasManure: $refreshed")
                        return
                    }
                    if (refreshedInfo.optBoolean("hasManure")) {
                        Log.stall("蚂蚁新村肥料收取后回查仍有待收肥料，保留后续重试")
                        return
                    }
                    val collected = collectJson.optInt("collectNumber", manure).takeIf { it > 0 } ?: manure
                    Log.stall("蚂蚁新村⛪获得肥料${collected}g")
                }
            } else {
                Log.stall("没有可收取的肥料。")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "collectManure err:", t)
        }
    }

    /**
     * @brief 丢肥料批量处理
     */
    private fun throwManure(dynamicList: JSONArray): Boolean {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSTALL_THROW_MANURE_LIMIT)) {
            return false
        }

        try {
            val response = AntStallRpcCall.throwManure(dynamicList)
            val json = JSONObject(response)

            // 先于ResChecker判断特定业务错误码
            val resultCode = json.optString("resultCode")
            if (resultCode == "B_OVER_LIMIT_COUNT_OF_THROW_TO_FRIEND") {
                Log.error(TAG, "今日丢肥料次数已达上限: $response")
                Status.setFlagToday(StatusFlags.FLAG_ANTSTALL_THROW_MANURE_LIMIT)
                return false
            }

            // 正常的响应检查
            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "throwManure err: $response")
                return false
            }
            Log.stall("蚂蚁新村⛪打肥料成功")
            return true
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "throwManure err:", t)
            return false
        }
    }

    /**
     * @brief 丢肥料主流程
     */
    private fun throwManure() {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTSTALL_THROW_MANURE_LIMIT)) return
        try {
            val response = AntStallRpcCall.dynamicLoss()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "throwManure err: $response")
                return
            }

            val astLossDynamicVOS = json.getJSONArray("astLossDynamicVOS")
            var dynamicList = JSONArray()

            for (i in (0 until astLossDynamicVOS.length()).shuffled()) {
                val lossDynamic = astLossDynamicVOS.getJSONObject(i)

                if (lossDynamic.has("specialEmojiVO")) continue

                val objectId = lossDynamic.getString("objectId").trim()
                if (FriendRepository.isGlobalBlocked(objectId)) {
                    Log.record(TAG, "新村丢肥料 跳过[$objectId]：好友中心全局黑名单")
                    continue
                }
                // 服务端损失动态可包含好友库之外的目标；已知关系仍遵守原有约束。
                if ((objectId.isEmpty() || FriendGuard.isSelf(objectId) ||
                        FriendRepository.relationOf(objectId) != FriendRelation.UNKNOWN) &&
                    FriendGuard.shouldSkipFriend(objectId, TAG, "新村丢肥料")
                ) {
                    continue
                }
                var isThrowManure = stallThrowManureList.contains(objectId)

                if (stallThrowManureType.value == StallThrowManureType.DONT_THROW) {
                    isThrowManure = !isThrowManure
                }

                if (!isThrowManure) continue

                val dynamic =
                    JSONObject().apply {
                        put("bizId", lossDynamic.getString("bizId"))
                        put("bizType", lossDynamic.getString("bizType"))
                    }
                dynamicList.put(dynamic)

                if (dynamicList.length() == 5) {
                    if (!throwManure(dynamicList)) return
                    dynamicList = JSONArray()
                }
            }

            if (dynamicList.length() > 0) {
                throwManure(dynamicList)
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "throwManure err:", t)
        }
    }

    /**
     * @brief 结算应收金币
     */
    private fun settleReceivable() {
        try {
            val response = AntStallRpcCall.settleReceivable()
            val json = JSONObject(response)

            if (ResChecker.checkRes(TAG, json)) {
                Log.stall("蚂蚁新村⛪收取应收金币")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "settleReceivable err:", t)
        }
    }

    /**
     * @brief 贴罚单
     */
    private fun pasteTicket() {
        try {
            if (!Status.canPasteTicketTime()) {
                Log.stall("未到贴罚单时间或今日已贴完。")
                return
            }

            Log.stall("开始巡逻,寻找可贴罚单的好友...")

            while (!Thread.currentThread().isInterrupted) {
                val response = AntStallRpcCall.nextTicketFriend()
                val json = JSONObject(response)

                if (!json.optBoolean("success")) {
                    Log.error(
                        TAG,
                        "pasteTicket.nextTicketFriend err: ${json.optString("resultDesc")}",
                    )
                    return
                }

                if (json.getInt("canPasteTicketCount") == 0) {
                    Log.stall("蚂蚁新村👍[今日罚单已贴完]")
                    Status.pasteTicketTime()
                    return
                }

                val friendId = json.optString("friendUserId")
                if (friendId.isEmpty()) {
                    Log.stall("没有更多可贴罚单的好友了。")
                    return
                }

                var isStallTicket = stallTicketList.contains(friendId)
                if (stallTicketType.value == StallTicketType.DONT_TICKET) {
                    isStallTicket = !isStallTicket
                }

                if (!isStallTicket) continue

                // 访问好友主页
                val homeJson = queryFriendHomeIfAvailable(friendId, "新村贴罚单") ?: continue

                val seatsMap = homeJson.getJSONObject("seatsMap")
                val keys = seatsMap.keys()

                while (keys.hasNext()) {
                    if (Thread.currentThread().isInterrupted) return
                    val key = keys.next()
                    val propertyValue = seatsMap.get(key)

                    if (propertyValue !is JSONObject || propertyValue.length() == 0) {
                        continue
                    }

                    if (propertyValue.getBoolean("canOpenShop") ||
                        propertyValue.getString("status") != "BUSY" ||
                        !propertyValue.getBoolean("overTicketProtection")
                    ) {
                        continue
                    }

                    val rentLastUser = propertyValue.getString("rentLastUser")
                    val ticketResponse =
                        AntStallRpcCall.ticket(
                            propertyValue.getString("rentLastBill"),
                            propertyValue.getString("seatId"),
                            propertyValue.getString("rentLastShop"),
                            rentLastUser,
                            propertyValue.getString("userId"),
                        )

                    val ticketJson = JSONObject(ticketResponse)
                    if (!ticketJson.optBoolean("success")) {
                        val failureText = pasteTicketFailureText(ticketJson)
                        if (isPasteTicketLimitReached(failureText)) {
                            Log.stall("蚂蚁新村👍[今日罚单已贴完]")
                            Status.pasteTicketTime()
                            return
                        }
                        Log.error(
                            TAG,
                            "pasteTicket.ticket err: $failureText",
                        )
                        return
                    }

                    Log.stall("蚂蚁新村🚫在[${UserMap.getMaskName(friendId)}]贴罚单")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "pasteTicket err:", t)
        }
    }

    private fun pasteTicketFailureText(ticketJson: JSONObject): String =
        sequenceOf(
            ticketJson.optString("resultDesc"),
            ticketJson.optString("resultMessage"),
            ticketJson.optString("resultMsg"),
            ticketJson.optString("desc"),
            ticketJson.optString("memo"),
        ).firstOrNull { it.isNotBlank() } ?: ticketJson.toString()

    private fun isPasteTicketLimitReached(resultDesc: String): Boolean =
        resultDesc.contains("贴罚单次数已用完") ||
            resultDesc.contains("明天再来") ||
            (resultDesc.contains("罚单") && resultDesc.contains("次数") && resultDesc.contains("用完"))

    /**
     * @brief 摆摊操作类型
     */
    interface StallOpenType {
        companion object {
            const val OPEN = 0
            const val CLOSE = 1
            val nickNames = arrayOf("选中摆摊", "选中不摆摊")
        }
    }

    /**
     * @brief 贴罚单操作类型
     */
    interface StallTicketType {
        companion object {
            const val TICKET = 0
            const val DONT_TICKET = 1
            val nickNames = arrayOf("选中贴罚单", "选中不贴罚单")
        }
    }

    /**
     * @brief 丢肥料操作类型
     */
    interface StallThrowManureType {
        companion object {
            const val THROW = 0
            const val DONT_THROW = 1
            val nickNames = arrayOf("选中丢肥料", "选中不丢肥料")
        }
    }

    /**
     * @brief 邀请摆摊操作类型
     */
    interface StallInviteShopType {
        companion object {
            const val INVITE = 0
            const val DONT_INVITE = 1
            val nickNames = arrayOf("选中邀请", "选中不邀请")
        }
    }

    companion object {
        private const val TAG = "AntStall"
        private const val STALL_TASK_BLACKLIST_MODULE = "蚂蚁新村"
        private const val STALL_SIGN_TASK_TYPE = "ANTSTALL_SIGN_TODAY"
        private const val STALL_DAILY_QA_TASK_TYPE = "ANTSTALL_NORMAL_DAILY_QA"
        private const val STALL_INVITE_REGISTER_TASK_TYPE = "ANTSTALL_NORMAL_INVITE_REGISTER"
        private const val STALL_XLIGHT_TASK_TYPE = "ANTSTALL_XLIGHT_VARIABLE_AWARD"
        private const val STALL_XLIGHT_SPACE_CODE = "ANT_FARM_NEW_VILLAGE"
        private const val STALL_OPEN_SHOP_TASK_TYPE = "ANTSTALL_NORMAL_DAILY_OPENSHOP"
        private const val STALL_XLIGHT_PAGE_FROM = "ch_url-https://68687809.h5app.alipay.com/www/game.html"
        private const val STALL_TASK_REFRESH_ATTEMPTS = 3
        const val PERSISTENT_CHILD_KIND = "stall_child_task"

    }
}
