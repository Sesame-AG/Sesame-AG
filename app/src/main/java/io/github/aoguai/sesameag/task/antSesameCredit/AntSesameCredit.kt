package io.github.aoguai.sesameag.task.antSesameCredit


import android.annotation.SuppressLint
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.Status.Companion.hasFlagToday
import io.github.aoguai.sesameag.data.Status.Companion.setFlagToday
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.entity.MapperEntity
import io.github.aoguai.sesameag.entity.SesameGift
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.AccountSessionCheck
import io.github.aoguai.sesameag.hook.AccountSessionIdentity
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.ExchangeOptionsRefreshBridge
import io.github.aoguai.sesameag.hook.HookReadyChecker
import io.github.aoguai.sesameag.hook.internal.LocationHelper.requestLocationSuspend
import io.github.aoguai.sesameag.hook.internal.SecurityBodyHelper.getSecurityBodyData
import io.github.aoguai.sesameag.model.Model
import io.github.aoguai.sesameag.model.ConfigPortScope
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectModelField
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.withPortScope
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskExecutionReport
import kotlin.coroutines.EmptyCoroutineContext
import io.github.aoguai.sesameag.task.antFarm.AntFarm
import io.github.aoguai.sesameag.task.antMember.AntMember
import io.github.aoguai.sesameag.task.antOrchard.AntOrchard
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
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.exchange.ExchangeCost
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectCatalog
import io.github.aoguai.sesameag.task.exchange.ExchangeItem
import io.github.aoguai.sesameag.task.exchange.ExchangeLimit
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionRow
import io.github.aoguai.sesameag.task.exchange.ExchangeFetchPacing
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsCache
import io.github.aoguai.sesameag.task.exchange.ExchangeOptionsSnapshot
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenisher
import io.github.aoguai.sesameag.task.exchange.ExchangeSafety
import io.github.aoguai.sesameag.task.exchange.ExchangeSafetyRules
import io.github.aoguai.sesameag.util.CoroutineUtils
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.UserDataStoreManager
import io.github.aoguai.sesameag.util.maps.IdMapManager
import io.github.aoguai.sesameag.util.maps.SesameGiftMap
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import io.github.aoguai.sesameag.util.SerialTaskQueue

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Objects
import java.util.regex.Pattern
import kotlin.math.max

class AntSesameCredit : ModelTask() {
    override fun getName(): String = "芝麻信用"

    override fun getGroup(): ModelGroup = ModelGroup.SESAME_CREDIT

    override fun getIcon(): String = "AntMember.png"

    internal var collectSesame: BooleanModelField? = null
    internal var collectSesameWithOneClick: BooleanModelField? = null
    internal var sesameTask: BooleanModelField? = null
    internal var sesameSplitActivity: BooleanModelField? = null
    internal var sesameAchievements: BooleanModelField? = null
    internal var sesameAlchemy: BooleanModelField? = null
    private var sesameAlchemyConsume: BooleanModelField? = null
    internal var enableZhimaTree: BooleanModelField? = null
    internal var sesameGrainExchange: BooleanModelField? = null
    private var sesameGrainExchangeList: SelectModelField? = null

    private val sesameWorkflowQueue = SerialTaskQueue()
    private val sesameCreditTaskBlacklistModule = "芝麻信用"
    private val sesameAlchemyTaskBlacklistModule = "芝麻炼金"
    private val sesamePushModelTaskSnapshots = linkedMapOf<String, SesamePushModelTaskSnapshot>()
    private val sesameFloatingBallFeedbackPending = linkedSetOf<String>()
    private val zhimaPigeonFeedbackCategory = "ZMZY#FEED_ZM_CHICKEN"
    private val sesameFloatingBallFeedbackPendingPrefix = "sesame_floating_ball_feedback_pending:"

    private data class SesameFeedbackItem(
        val cateId: String,
        val title: String,
        val creditFeedbackId: String,
        val potentialSize: String,
    )

    private data class SesameExchangeCandidate(
        val item: ExchangeItem,
        val templateId: String,
        val pointNeeded: String,
    )

    internal data class SesameTaskRunSummary(
        val completedCount: Int = 0,
        val skippedCount: Int = 0,
        val interrupted: Boolean = false,
        val splitBrowseRemaining: Int? = null,
    )

    private data class SesameLifeRecordCompletionSpec(
        val moduleName: String,
        val logPrefix: String,
        val sceneCode: String,
        val version: String,
        val changeRewardType: String? = null,
        val joinedRecordIds: MutableMap<String, String>? = null,
    )

    private data class SesameFloatingBallContract(
        val sceneId: String,
        val taskId: String,
        val source: String,
        val moduleId: String,
        val guideType: String,
        val gameAppId: String? = null,
        val gameId: String? = null,
        val gameModuleId: String? = null,
        val oriChInfo: String? = null,
        val trafficDriverId: String? = null,
        val floatingBallTypeList: List<String> = emptyList(),
        val componentChannel: String? = null,
        val componentScene: String? = null,
        val gameVersion: String? = null,
        val pageRequests: GameCenterPlayRpcCall.P2ePageRequests? = null,
    )

    private fun currentUserDataStore() = UserDataStoreManager.getInstance(
        AccountSessionCoordinator.currentUserId() ?: UserMap.currentUid,
    )

    private fun sesameFloatingBallFeedbackPendingKey(
        task: JSONObject,
        floatingBall: SesameFloatingBallContract? = null,
    ): String {
        val owner = AccountSessionCoordinator.currentUserId()
            ?: UserMap.currentUid
            ?: "UNKNOWN_USER"
        val template = task.optString("templateId").trim()
        val taskIdentity = if (floatingBall == null) "$template:${task.optString("recordId").trim()}"
        else template.ifBlank { floatingBall.taskId }
        return "$sesameFloatingBallFeedbackPendingPrefix$owner:$taskIdentity"
    }

    private fun hasSesameFloatingBallFeedbackPending(key: String): Boolean =
        key in sesameFloatingBallFeedbackPending || currentUserDataStore()?.hasPersistentFlag(key) == true

    private fun markSesameFloatingBallFeedbackPending(key: String) {
        sesameFloatingBallFeedbackPending += key
        currentUserDataStore()?.setPersistentFlag(key, System.currentTimeMillis() + 48 * 60 * 60 * 1000L)
    }

    private fun clearSesameFloatingBallFeedbackPending(key: String) {
        sesameFloatingBallFeedbackPending -= key
        currentUserDataStore()?.removePersistentFlag(key)
    }

    private fun submitSesameFloatingBallFeedbackOnce(
        task: JSONObject,
        taskTitle: String,
        spec: SesameLifeRecordCompletionSpec,
        feedbackPendingKey: String,
        taskIdentity: String,
    ): TaskFlowActionResult? {
        val feedbackResult =
            reportSesameTaskFeedbackResult(
                task = task,
                taskTitle = taskTitle,
                logPrefix = spec.logPrefix,
                moduleName = spec.moduleName,
                version = spec.version,
                sceneCode = spec.sceneCode,
                changeRewardType = spec.changeRewardType,
            )
        if (!feedbackResult.success || feedbackResult.failureType == TaskRpcFailureType.TERMINAL_DONE) {
            return feedbackResult
        }
        markSesameFloatingBallFeedbackPending(feedbackPendingKey)
        Log.sesame("${spec.logPrefix}[游戏任务反馈已接受]#$taskTitle taskId=$taskIdentity confirmationState=PENDING")
        return null
    }

    private data class ZhimaTreeTaskRef(
        val title: String,
        val prizeName: String,
        val status: String,
        val taskId: String?,
        val taskIdCandidates: List<String>,
        val needSignUp: Boolean,
        val needManuallyReceiveAward: Boolean,
        val templateCode: String,
        val appletType: String,
        val taskType: String,
        val taskMaterialType: String,
        val taskChannel: String,
        val chInfo: String,
        val refer: String,
        val playInfo: String,
        val appId: String,
        val sourceName: String,
    ) {
        fun describeCandidates(): String {
            if (taskIdCandidates.isEmpty()) {
                return "<empty>"
            }
            return taskIdCandidates.joinToString(" | ") { it.ifBlank { "<blank>" } }
        }
    }

    private data class SesamePushModelTaskSnapshot(
        val recordId: String,
        val title: String,
        val templateId: String,
        val merchantName: String,
        val actionUrl: String,
        val appId: String,
        val sourceName: String,
        val jumpToPushModel: Boolean,
        val completed: Boolean,
    )

    private data class ZhimaTreeTaskContext(
        val appId: String,
        val chInfo: String,
        val refer: String,
        val urlCandidates: List<String>,
    )

    private data class SesameCheckInCandidate(
        val checkInDate: String,
        val broken: Boolean,
        val currentDay: Boolean,
        val doubleReward: Boolean,
        val status: String,
    )

    private enum class SesameCheckInExecutionStatus {
        COMPLETE,
        NO_MORE_DIRECT_ACTION,
        FAILED,
    }

    private data class SesameCheckInExecutionResult(
        val status: SesameCheckInExecutionStatus,
        val initialCandidateCount: Int,
        val completedCandidateCount: Int,
        val remainingCandidateCount: Int,
        val failureRawResponse: String? = null,
        val failedCandidate: SesameCheckInCandidate? = null,
    )

    private data class SesameCheckInSceneSpec(
        val completeTask: (String) -> String,
    )

    private data class ZhimaTreeAdTaskRef(
        val title: String,
        val rewardText: String,
        val bizId: String,
        val spaceCode: String?,
    )

    private data class ZhimaTreeActionResult(
        val success: Boolean,
        val response: JSONObject?,
        val rawResponse: String?,
    )

    private data class ZhimaTreeClearArea(
        val clearArea: String,
        val sort: Int,
    )

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()

        modelFields.addField(
            BooleanModelField(
                "sesameTask",
                "芝麻信用 | 信用任务",
                false,
            ).withDesc("自动参加芝麻粒福利签到，完成涨分任务、成长锦囊和小目标等任务，收取涨分进度球。").also { sesameTask = it },
        )
        modelFields.addField(
            BooleanModelField("sesameSplitActivity", "芝麻粒 | 瓜分活动报名", false)
                .withPortScope(ConfigPortScope.GENERIC)
                .withDesc("报名会扣除活动要求的芝麻粒。次日完成浏览后会尝试参与摇奖，实际分得的芝麻粒以活动结算为准。")
                .also { sesameSplitActivity = it },
        )
        modelFields.addField(
            BooleanModelField("sesameAchievements", "成就馆 | 自动领取", false)
                .withDesc("领取已达成的成就勋章和对应等级奖励。").also { sesameAchievements = it },
        )
        modelFields.addField(
            BooleanModelField("collectSesame", "芝麻粒 | 领取", false)
                .withDesc(
                    "参加芝麻粒福利签到，收取可领的芝麻粒、涨分进度球和阶段奖励。",
                ).also {
                    collectSesame = it
                },
        )
        modelFields.addField(
            BooleanModelField(
                "collectSesameWithOneClick",
                "芝麻粒 | 一键收取",
                false,
            ).withDesc("开启“芝麻粒 | 领取”后优先一次收取多颗。开启芝麻炼金时也会尝试一键收取。").also { collectSesameWithOneClick = it },
        )
        modelFields.addField(
            BooleanModelField(
                "sesameGrainExchange",
                "芝麻粒 | 兑换道具",
                false,
            ).withDesc("花费芝麻粒兑换下方勾选的道具。想保留芝麻粒时请关闭。").also { sesameGrainExchange = it },
        )

        // 使用 SesameGiftMap 来存储和回显商品名称
        modelFields.addField(
            SelectModelField(
                "sesameGrainExchangeList",
                "芝麻粒 | 兑换列表",
                LinkedHashSet<String?>(),
            ) {
                refreshSesameGrainExchangeOptionsForSettings()
            }.withDesc("只勾选你愿意花芝麻粒兑换的商品。需同时开启“兑换道具”。").also { sesameGrainExchangeList = it },
        )
        // 芝麻炼金
        modelFields.addField(
            BooleanModelField(
                "sesameAlchemy",
                "芝麻炼金 | 开启",
                false,
            ).withDesc("参加炼金签到、任务并领取时段奖励。默认只用免费次数，花芝麻粒需另行开启。").also { sesameAlchemy = it },
        )
        modelFields.addField(
            BooleanModelField("sesameAlchemyConsume", "芝麻炼金 | 消耗芝麻粒", false)
                 .withPortScope(ConfigPortScope.GENERIC)
                .withDesc("需开启芝麻炼金。允许按活动当时显示的价格扣除芝麻粒，关闭后只用免费次数。")
                .also { sesameAlchemyConsume = it },
        )
        // 芝麻树
        modelFields.addField(
            BooleanModelField("enableZhimaTree", "芝麻树 | 开启", false)
                .withDesc(
                    "在芝麻树签到、完成可做的任务并领取奖励。",
                ).also {
                    enableZhimaTree = it
                },
        )
        return modelFields
    }

    override fun runJava() {
        runBlocking(TaskExecutionReport.current()?.context ?: EmptyCoroutineContext) {
            sesameWorkflowQueue.submit {
            try {
                Log.sesame("执行开始-${getName()}")
                requestLocationSuspend()

                val deferredTasks = mutableListOf<Deferred<Unit>>()
                val sesamePlan = prepareSesameWorkflows(this, deferredTasks)
                deferredTasks.awaitAll()
                finishSesameWorkflows(sesamePlan)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                TaskExecutionReport.current()?.recordException()
                Log.printStackTrace(TAG, t)
            } finally {
                Log.sesame("执行结束-${getName()}")
            }
            }
        }
    }

    internal fun handleSplitActivity(splitBrowseRemaining: Int?) {
        if (ApplicationHookConstants.isOffline()) return
        val session = AccountSessionCoordinator.currentSession() ?: return
        val identity = AccountSessionIdentity(session.userId, session.sessionEpoch)
        var taskKey = ""
        try {
            val response = JSONObject(AntSesameCreditRpcCall.querySplitActivity())
            check(ResChecker.checkRes(TAG, response)) { "瓜分活动查询失败: ${response.optString("resultCode")}" }
            val data = response.getJSONObject("data")
            if (data.optBoolean("degrade")) return
            val activity = data.getJSONObject("activityVO")
            val ended = activity.getBoolean("end")
            if (ended && data.optJSONObject("playVO") == null) return
            val roundInfo = data.getJSONObject("roundVO")
            val round = roundInfo.getString("round")
            check(round.isNotBlank()) { "瓜分活动缺少轮次" }
            val previousPlay = data.optJSONObject("playVO")
            val renewing = previousPlay?.optString("status") in setOf("SETTLED", "UNFINISHED")
            previousPlay?.let { play ->
                when (val status = play.optString("status")) {
                    "SIGNED" -> {
                        val count = play.optInt("assistNum", -1)
                        val progress = when {
                            ended -> "活动已结束，未返回结算结果"
                            count > 0 -> "已摇奖${count}次，尚未确认达标"
                            roundInfo.optInt("dayNum") == 1 -> "已报名，等待次日任务"
                            roundInfo.optInt("dayNum") != 2 -> "已报名，尚未达标"
                            splitBrowseRemaining == null -> "请到瓜分活动查看浏览任务并摇一摇"
                            splitBrowseRemaining > 0 -> "还有${splitBrowseRemaining}项浏览任务，请到活动页完成后摇一摇"
                            else -> "浏览任务已完成，请到活动页摇一摇"
                        }
                        Log.sesame("瓜分芝麻粒[$progress] round=$round")
                        if (!ended && count <= 0 && roundInfo.optInt("dayNum") == 2 &&
                            (splitBrowseRemaining == null || splitBrowseRemaining <= 0)
                        ) {
                            val assistKey = "芝麻粒瓜分摇奖:$round"
                            if (!TaskBlacklist.isTaskInBlacklist(sesameCreditTaskBlacklistModule, assistKey)) {
                                taskKey = assistKey
                                val assist = JSONObject(AntSesameCreditRpcCall.assistSplitActivity())
                                if (!ResChecker.checkRes(TAG, assist)) {
                                    Log.error(TAG, "瓜分芝麻粒摇奖失败 round=$round raw=$assist")
                                    TaskExecutionReport.current()?.recordException()
                                    throw IllegalStateException("瓜分芝麻粒摇奖失败: ${assist.optString("resultCode")}")
                                }
                                val afterAssist = JSONObject(AntSesameCreditRpcCall.querySplitActivity())
                                val afterData = afterAssist.optJSONObject("data")
                                val afterPlay = afterData?.optJSONObject("playVO")
                                val afterRound = afterData?.optJSONObject("roundVO")?.optString("round").orEmpty()
                                val afterStatus = afterPlay?.optString("status").orEmpty()
                                if (!ResChecker.checkRes(TAG, afterAssist) || afterRound != round) {
                                    Log.error(TAG, "瓜分芝麻粒摇奖后原轮次查询未确认 round=$round afterRound=$afterRound raw=$afterAssist")
                                    TaskExecutionReport.current()?.recordException()
                                    throw IllegalStateException("瓜分芝麻粒摇奖后回查失败")
                                }
                                if (afterStatus == "FINISHED") {
                                    Log.sesame("瓜分芝麻粒[摇奖已达标，等待结算] round=$round assistNum=${afterPlay?.optInt("assistNum", -1)}")
                                    taskKey = ""
                                } else if (afterStatus == "SIGNED" && (afterPlay?.optInt("assistNum", 0) ?: 0) > count) {
                                    Log.sesame("瓜分芝麻粒[摇奖已受理] round=$round status=SIGNED")
                                    taskKey = ""
                                } else {
                                    Log.error(TAG, "瓜分芝麻粒摇奖结果未确认 round=$round status=$afterStatus raw=$afterAssist")
                                    TaskExecutionReport.current()?.recordException()
                                    throw IllegalStateException("瓜分芝麻粒摇奖结果未确认")
                                }
                            }
                        }
                    }
                    "FINISHED" -> {
                        val count = play.optInt("assistNum", -1).takeIf { it >= 0 }
                        Log.sesame("瓜分芝麻粒[已达标，等待结算] round=$round 摇奖次数=${count ?: "未知"}")
                    }
                    "UNFINISHED" -> {
                        val recovery = data.optJSONObject("recoveryVO")
                        Log.sesame("瓜分芝麻粒[本轮未达标] round=$round 挽回进度=${recovery?.opt("recoveryCompletedCount") ?: "未知"}")
                    }
                    "SETTLED" -> {
                        val points = play.optLong("splitPoint", -1L)
                        val settledKey = "芝麻粒瓜分结算:$round"
                        if (points < 0) {
                            Log.sesame("瓜分芝麻粒[本轮已结算，未返回瓜分数量] round=$round")
                        } else if (!hasFlagToday(settledKey)) {
                            setFlagToday(settledKey, expectedUserId = session.userId)
                            Log.sesame("瓜分芝麻粒[本轮已结算，瓜分${points}粒] round=$round")
                        }
                    }
                    else -> Log.sesame("瓜分芝麻粒[本轮已有参与记录] round=$round status=$status")
                }
                if (!renewing) return
            }
            if (ended) return
            val signKey = "芝麻粒瓜分报名:$round"
            if (TaskBlacklist.isTaskInBlacklist(sesameCreditTaskBlacklistModule, signKey)) return
            val signEndTime = activity.optString("signEndTime")
            if (signEndTime.isNotBlank()) {
                val signDeadline = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).parse(signEndTime)
                check(signDeadline != null) { "瓜分活动报名截止时间无效: $signEndTime" }
                if (System.currentTimeMillis() >= signDeadline.time) return
            }
            val cost = activity.getLong("signCostPoint")
            val balance = data.getLong("zmlBalance")
            check(cost >= 0 && balance >= 0) { "瓜分活动成本或余额无效" }
            if (balance < cost) {
                Log.sesame("瓜分芝麻粒[余额不足] 需要${cost}粒，当前${balance}粒")
                return
            }
            if (AccountSessionCoordinator.checkCurrentSession(session.userId, session.sessionEpoch) !is AccountSessionCheck.Current) return
            taskKey = signKey
            val signed = JSONObject(AntSesameCreditRpcCall.signSplitActivity())
            check(ResChecker.checkRes(TAG, signed) && signed.optJSONObject("data")?.optBoolean("success") == true) {
                "瓜分活动报名失败: ${signed.optString("resultCode")}"
            }
            val refreshed = JSONObject(AntSesameCreditRpcCall.querySplitActivity())
            val after = refreshed.optJSONObject("data")
            val signedRound = after?.optJSONObject("roundVO")?.optString("round").orEmpty()
            check(ResChecker.checkRes(TAG, refreshed) && signedRound.isNotBlank() &&
                (if (renewing) signedRound != round else signedRound == round) &&
                after?.optJSONObject("playVO")?.optString("status") == "SIGNED") {
                "瓜分活动报名后未确认新轮SIGNED: round=$signedRound code=${refreshed.optString("resultCode")}"
            }
            Log.sesame("瓜分芝麻粒[报名已确认] round=$signedRound 成本${cost}粒，尚未确认达标")
        } catch (t: Exception) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "瓜分芝麻粒[处理失败]", t)
            if (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                if (taskKey.isNotBlank()) {
                    AccountSessionCoordinator.withCurrentSession(identity) {
                        TaskBlacklist.addToBlacklist(sesameCreditTaskBlacklistModule, taskKey)
                    }
                }
                TaskExecutionReport.current()?.recordFlow(
                    TaskFlowExecutionState(), getName(), "瓜分芝麻粒",
                    TaskFlowRunResult(false, false, false, 1, actionAttempted = taskKey.isNotBlank(), failureCount = 1),
                )
            }
        }
    }

    internal fun handleSmallGoals() {
        if (ApplicationHookConstants.isOffline()) return
        TaskFlowEngine(object : TaskFlowAdapter {
            override val moduleName = sesameCreditTaskBlacklistModule
            override val flowName = "芝麻小目标"
            override val continueCurrentRoundOnRetryableFailure = true
            private var businessDate = ""
            override fun query(): JSONObject = JSONObject(AntSesameCreditRpcCall.querySmallGoals())
            override fun isQuerySuccess(response: JSONObject): Boolean =
                ResChecker.checkRes(TAG, response) && isQueryComplete(response)
            override fun isQueryComplete(response: JSONObject): Boolean =
                response.optJSONObject("data")?.optJSONArray("goals") != null &&
                    !response.optJSONObject("data")?.optJSONObject("meta")?.optString("businessDate").isNullOrBlank()
            override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                val data = response.getJSONObject("data")
                businessDate = data.getJSONObject("meta").getString("businessDate")
                val goals = data.getJSONArray("goals")
                return (0 until goals.length()).map { index ->
                    val goal = goals.getJSONObject(index)
                    TaskFlowItem(
                        id = goal.getString("goalId"), title = goal.optString("title"),
                        status = goal.getString("action"), raw = goal,
                        current = goal.optJSONObject("goalInstance")?.optInt("checkedCount"),
                    )
                }
            }
            private fun scheduled(goal: JSONObject?): Boolean {
                val instance = goal?.optJSONObject("goalInstance") ?: return false
                val startDate = instance.optString("startDate")
                return goal.optString("action") == "WAIT" && goal.optBoolean("joined") &&
                    instance.optString("operationGoalInstanceId").isNotBlank() &&
                    instance.optString("status") == "SCHEDULED" &&
                    businessDate.length == 10 && startDate.length == 10 && startDate > businessDate
            }
            override fun shouldSkip(item: TaskFlowItem): Boolean = scheduled(item.raw)
            override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
                "JOIN", "RESTART" -> TaskFlowPhase.SIGNUP_REQUIRED
                "CHECKIN" -> TaskFlowPhase.READY_TO_COMPLETE
                "CHECKED" -> TaskFlowPhase.TERMINAL
                "WAIT" -> if (scheduled(item.raw)) TaskFlowPhase.BUSINESS_ACTION else TaskFlowPhase.UNKNOWN
                else -> TaskFlowPhase.UNKNOWN
            }
            override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String =
                "${action.logName}:${item.id}:${item.raw?.optJSONObject("goalInstance")?.optString("operationGoalInstanceId").orEmpty()}"
            override fun signup(item: TaskFlowItem): TaskFlowActionResult = complete(item)
            override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                val joining = item.status == "JOIN"
                val instanceId = item.raw?.optJSONObject("goalInstance")?.optString("operationGoalInstanceId").orEmpty()
                if (!joining && instanceId.isBlank()) {
                    return TaskFlowActionResult.failure(TaskRpcFailureType.NON_RETRYABLE_INVALID,
                        message = "小目标缺少当前实例", continueCurrentRoundOnFailure = true).copy(submissionStarted = false)
                }
                val rpc = when (item.status) {
                    "JOIN" -> "joinGoal"
                    "RESTART" -> "restartGoal"
                    else -> "checkinGoal"
                }
                val raw = when (item.status) {
                    "JOIN" -> AntSesameCreditRpcCall.joinSmallGoal(item.id)
                    "RESTART" -> AntSesameCreditRpcCall.restartSmallGoal(item.id, instanceId)
                    else -> AntSesameCreditRpcCall.checkinSmallGoal(item.id, instanceId)
                }
                val response = JSONObject(raw)
                if (!ResChecker.checkRes(TAG, response)) {
                    val code = response.optString("resultCode")
                    return TaskFlowActionResult.failure(classifySesameTaskFailure(code, response),
                        code = code, message = buildSesameRpcMessage(response, raw),
                        rpc = rpc, raw = raw,
                        stopCurrentRound = isSesameTaskFlowInterrupted(response), continueCurrentRoundOnFailure = true)
                }
                return TaskFlowActionResult(
                    success = true, progressChanged = false, submissionStarted = true, rpc = rpc, raw = raw,
                    message = if (joining || item.status == "RESTART") "确认目标报名" else "确认当日打卡",
                )
            }
            override fun isPendingActionResolved(
                item: TaskFlowItem, action: TaskFlowAction, response: JSONObject,
                items: List<TaskFlowItem>, submitted: JSONObject?,
            ): Boolean? {
                val current = items.firstOrNull { it.id == item.id }?.raw ?: return false
                val instance = current.optJSONObject("goalInstance") ?: return false
                val result = submitted?.optString("raw")?.takeIf { it.isNotBlank() }
                    ?.let(::JSONObject)?.optJSONObject("data") ?: return false
                val expected = if (action == TaskFlowAction.SIGNUP)
                    result.optJSONObject("goal")?.optJSONObject("goalInstance")?.optString("operationGoalInstanceId")
                else item.raw?.optJSONObject("goalInstance")?.optString("operationGoalInstanceId")
                if (expected.isNullOrBlank() || instance.optString("operationGoalInstanceId") != expected) return false
                if (action == TaskFlowAction.SIGNUP) {
                    if (item.status == "RESTART" &&
                        expected == item.raw?.optJSONObject("goalInstance")?.optString("operationGoalInstanceId")
                    ) return false
                    if (scheduled(current)) {
                        Log.sesame("芝麻小目标[已报名] ${item.title} 开始日期=${instance.optString("startDate")}")
                        return true
                    }
                    return instance.optString("status") == "ACTIVE" && current.optBoolean("joined") &&
                        current.optString("action") in setOf("CHECKIN", "CHECKED")
                }
                val date = result.optString("acceptedDate")
                val days = instance.optJSONArray("days") ?: return false
                val confirmed = date.isNotBlank() &&
                    date == response.optJSONObject("data")?.optJSONObject("meta")?.optString("businessDate") &&
                    (0 until days.length()).any {
                    val day = days.optJSONObject(it)
                    day != null && day.optString("date") == date && day.optString("state") == "CHECKED"
                }
                if (confirmed) Log.sesame("芝麻小目标[当日打卡已确认] ${item.title} date=$date 累计${instance.optInt("checkedCount")}天")
                return confirmed
            }
            override fun logInfo(message: String) = Log.sesame(message)
            override fun logError(message: String) = Log.error(TAG, message)
        }).run()
    }

    internal fun handleGrowthGuideTasks() {
        try {
            if (ApplicationHookConstants.isOffline()) {
                Log.sesame("成长锦囊因离线模式跳过，保留后续重试机会")
                return
            }
            Log.sesame("开始处理成长锦囊")
            var resp: String?
            try {
                resp = AntSesameCreditRpcCall.Zmxy.queryGrowthGuideToDoList()
            } catch (e: Throwable) {
                Log.printStackTrace("$TAG.handleGrowthGuideTasks.queryGrowthGuideToDoList", e)
                return
            }

            if (resp.isNullOrEmpty()) {
                Log.sesame("信誉任务列表返回空")
                return
            }

            var root: JSONObject
            try {
                root = JSONObject(resp)
            } catch (e: Throwable) {
                Log.printStackTrace("$TAG.handleGrowthGuideTasks.parseRootJson", e)
                return
            }

            if (!ResChecker.checkRes(TAG, root)) {
                Log.sesame("信誉任务列表获取失败: " + root.optString("resultView", resp))
                return
            }
            root = acceptGrowthGuideTasks(root)
            // 接取后的最新列表同时用于推进所属业务。
            val growthGuideList = root.optJSONArray("growthGuideList")
            growthGuideList?.length() ?: 0

            // 待处理任务列表
            val toDoList = root.optJSONArray("toDoList")
            val toDoCount = toDoList?.length() ?: 0
            if (toDoList == null || toDoCount == 0) {
                return
            }

            for (i in 0..<toDoList.length()) {
                var task: JSONObject? = null
                try {
                    task = toDoList.optJSONObject(i)
                } catch (_: Throwable) {
                }

                if (task == null) continue

                val behaviorId = task.optString("behaviorId", "")
                val title = task.optString("title", "")
                val status = task.optString("status", "")
                val subTitle = task.optString("subTitle", "")

                if ("wait_receive" == status) {
                    continue
                }

                // ===== 2.2 每日问答 =====
                if ("meiriwenda" == behaviorId && "wait_doing" == status) { // 如果等待去做才执行，一般不会进入下面的今日已参与判断
                    try {
                        // ① 查询题目
                        val quizResp = AntSesameCreditRpcCall.Zmxy.queryDailyQuiz(behaviorId)
                        val quizJo: JSONObject?
                        try {
                            quizJo = JSONObject(quizResp)
                        } catch (e: Throwable) {
                            Log.printStackTrace(
                                "$TAG.handleGrowthGuideTasks.parseDailyQuiz 每日问答[解析失败]$quizResp",
                                e,
                            )
                            continue
                        }

                        if (!ResChecker.checkRes(TAG, quizJo)) {
                            continue
                        }

                        val data = quizJo.optJSONObject("data")
                        if (data == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[返回缺少data]")
                            continue
                        }

                        val qVo = data.optJSONObject("questionVo")
                        if (qVo == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[缺少questionVo]")
                            continue
                        }

                        val rightAnswer = qVo.optJSONObject("rightAnswer")
                        if (rightAnswer == null) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[缺少rightAnswer]")
                            continue
                        }

                        val bizDate = data.optLong("bizDate", 0L)
                        val questionId = qVo.optString("questionId", "")
                        val questionContent = qVo.optString("questionContent", "")
                        val answerId = rightAnswer.optString("answerId", "")
                        val answerContent = rightAnswer.optString("answerContent", "")

                        if (bizDate <= 0 || questionId.isEmpty() || answerId.isEmpty()) {
                            Log.error("$TAG.handleGrowthGuideTasks", "每日问答[关键字段缺失]")
                            continue
                        }

                        // ② 提交答案
                        val pushResp =
                            AntSesameCreditRpcCall.Zmxy.pushDailyTask(
                                behaviorId,
                                bizDate,
                                answerId,
                                questionId,
                                "RIGHT",
                            )

                        val pushJo: JSONObject?
                        try {
                            pushJo = JSONObject(pushResp)
                        } catch (e: Throwable) {
                            Log.printStackTrace(
                                "$TAG.handleGrowthGuideTasks.parsePushDailyTask 每日问答[提交解析失败]$quizResp",
                                e,
                            )
                            continue
                        }

                        if (ResChecker.checkRes(TAG, pushJo)) {
                            Log.sesame(
                                (
                                    "信誉任务[每日答题成功] " + questionContent + " | 答案=" + answerContent + "(" + answerId + ")" +
                                        (if (subTitle.isEmpty()) "" else " | $subTitle")
                                ),
                            )
                        } else {
                            Log.error(
                                "$TAG.handleGrowthGuideTasks",
                                "每日问答[提交失败] resp=$pushResp",
                            )
                        }
                    } catch (e: Throwable) {
                        Log.printStackTrace("$TAG.handleGrowthGuideTasks.meiriwenda", e)
                    }
                }

                // ===== 2.3 视频问答 =====
                if ("shipingwenda" == behaviorId && "wait_doing" == status) {
                    val bizDate = System.currentTimeMillis()
                    val questionId = "question3"
                    val answerId = "A"
                    val answerType = "RIGHT"

                    val pushResp =
                        AntSesameCreditRpcCall.Zmxy.pushDailyTask(
                            behaviorId,
                            bizDate,
                            answerId,
                            questionId,
                            answerType,
                        )

                    val jo: JSONObject?
                    try {
                        jo = JSONObject(pushResp)
                    } catch (e: Throwable) {
                        Log.printStackTrace(
                            "$TAG.handleGrowthGuideTasks.parsePushDailyTask 视频问答[提交解析失败]$pushResp",
                            e,
                        )
                        continue // 改为continue，避免return影响循环
                    }

                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.sesame("信誉任务[视频问答提交成功] → ")
                    } else {
                        Log.error("$TAG.handleGrowthGuideTasks", "视频问答[提交失败] → $pushResp")
                    }
                }

                // ===== 2.4 芭芭农场施肥 =====
                if ("babanongchang_7d" == behaviorId && "wait_doing" == status) {
                    try {
                        val orchard = Model.getModel(AntOrchard::class.java)
                        if (orchard?.spreadManureForSesame() == true) {
                            Log.sesame("信誉任务[芭芭农场施肥成功] $title")
                        } else {
                            Log.sesame("信誉任务[芭芭农场施肥] 本轮未推进，保留后续任务回查")
                        }
                    } catch (e: Throwable) {
                        Log.printStackTrace("$TAG.handleGrowthGuideTasks.babanongchang", e)
                    }
                }

                if ("wait_doing" == status &&
                    behaviorId !in setOf("meiriwenda", "shipingwenda", "babanongchang_7d")
                ) {
                    Log.sesame(
                        "成长锦囊[等待所属业务进度] " +
                            "title=$title behaviorId=$behaviorId subTitle=$subTitle",
                    )
                }
            }
        } catch (e: Throwable) {
            Log.printStackTrace("$TAG.handleGrowthGuideTasks.Fatal", e)
        }
    }

    private fun acceptGrowthGuideTasks(initialPage: JSONObject): JSONObject {
        val flag = StatusFlags.FLAG_SESAME_GROWTH_GUIDE_ACCEPT
        if (hasFlagToday(flag)) return initialPage
        var firstPage: JSONObject? = initialPage
        var latestPage = initialPage
        val pending = mutableSetOf<String>()
        TaskFlowEngine(object : TaskFlowAdapter {
            override val moduleName = "芝麻信用"
            override val flowName = "成长锦囊接取"
            override fun query(): JSONObject =
                (firstPage ?: JSONObject(AntSesameCreditRpcCall.Zmxy.queryGrowthGuideToDoList())).also {
                    firstPage = null
                    latestPage = it
                }
            override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
                if (pending.isEmpty()) setFlagToday(flag)
            }
            override fun isQuerySuccess(response: JSONObject): Boolean = ResChecker.checkRes(TAG, response)
            override fun isQueryComplete(response: JSONObject): Boolean = response.optJSONArray("toDoList") != null
            override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                val tasks = response.optJSONArray("toDoList") ?: return emptyList()
                return (0 until tasks.length()).mapNotNull { index ->
                    val task = tasks.optJSONObject(index) ?: return@mapNotNull null
                    val id = task.optString("behaviorId")
                    val status = task.optString("status")
                    if (status in setOf("wait_doing", "limit", "done_today", "finished") && pending.remove(id)) {
                        Log.sesame("成长锦囊[接取已确认] ${task.optString("title", id)}")
                    }
                    TaskFlowItem(id = id, title = task.optString("title", id), status = status, raw = task)
                }
            }
            override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when {
                item.id.isBlank() || item.status.isBlank() -> TaskFlowPhase.UNKNOWN
                item.status == "wait_receive" -> TaskFlowPhase.SIGNUP_REQUIRED
                item.status in setOf("wait_doing", "limit", "done_today", "finished") -> TaskFlowPhase.TERMINAL
                else -> TaskFlowPhase.UNKNOWN
            }
            override fun signup(item: TaskFlowItem): TaskFlowActionResult {
                val response = JSONObject(AntSesameCreditRpcCall.Zmxy.openBehaviorCollect(item.id))
                if (!ResChecker.checkRes(TAG, response)) {
                    val code = response.optString("resultCode", response.optString("errorCode"))
                    return TaskFlowActionResult.failure(
                        failureType = classifySesameTaskFailure(code, response), code = code,
                        message = buildSesameRpcMessage(response, response.toString()),
                        rpc = "openBehaviorCollect", raw = response.toString(),
                        stopCurrentRound = isSesameTaskFlowInterrupted(response),
                        continueCurrentRoundOnFailure = true,
                    )
                }
                pending.add(item.id)
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.STATE_CONFIRMATION,
                    message = "锦囊接取已受理，等待进入进行中状态", refreshAfterAction = true,
                )
            }
            override fun logInfo(message: String) = Log.sesame(message)
            override fun logError(message: String) = Log.error(TAG, message)
        }).run()
        if (pending.isNotEmpty()) {
            Log.error(TAG, "成长锦囊接取状态待确认 behaviorIds=$pending，保留后续重试")
        }
        return latestPage
    }

    internal fun handleCreditAchievements() {
        if (ApplicationHookConstants.isOffline()) return
        try {
            val visitId = System.currentTimeMillis().toString()
            val home = JSONObject(AntSesameCreditRpcCall.queryAccomplishmentHome(visitId))
            if (!ResChecker.checkRes(TAG, home)) {
                Log.error(TAG, "成就馆查询失败 raw=$home")
                return
            }
            val data = home.optJSONObject("data") ?: return
            val tabs = data.optJSONArray("tabs") ?: return
            var initialPage: JSONObject? = home
            for (index in 0 until tabs.length()) {
                if (ApplicationHookConstants.isOffline()) return
                val tabCode = tabs.optJSONObject(index)?.optString("tabCode").orEmpty()
                if (tabCode.isBlank()) continue
                TaskFlowEngine(object : TaskFlowAdapter {
                    override val moduleName = "芝麻信用"
                    override val flowName = "成就馆:$tabCode"
                    override fun query(): JSONObject = initialPage
                        ?.takeIf { it.optJSONObject("data")?.optString("currentTabCode") == tabCode }
                        .also { initialPage = null }
                        ?: JSONObject(AntSesameCreditRpcCall.queryAccomplishmentHome(visitId, tabCode))
                    override fun isQuerySuccess(response: JSONObject): Boolean =
                        ResChecker.checkRes(TAG, response) && isQueryComplete(response)
                    override fun isQueryComplete(response: JSONObject): Boolean {
                        val page = response.optJSONObject("data") ?: return false
                        return page.optString("currentTabCode") == tabCode && page.opt("stateComplete") == true &&
                            page.optJSONArray("claimQueue") != null &&
                            (page.optJSONArray("themeCategories") != null ||
                                page.optJSONArray("flatSeries") != null ||
                                (page.has("totalSeriesCount") && !page.isNull("totalSeriesCount") &&
                                    page.optInt("totalSeriesCount", -1) == 0))
                    }
                    override fun onQueryFailed(response: JSONObject) {
                        Log.error(TAG, "成就馆页签查询失败或结构不完整 tab=$tabCode raw=$response")
                    }
                    override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                        val page = response.optJSONObject("data") ?: return emptyList()
                        val seriesLists = mutableListOf<JSONArray>()
                        page.optJSONArray("flatSeries")?.let { seriesLists.add(it) }
                        val categories = page.optJSONArray("themeCategories")
                        if (categories != null) {
                            for (categoryIndex in 0 until categories.length()) {
                                categories.optJSONObject(categoryIndex)?.optJSONArray("seriesList")
                                    ?.let { seriesLists.add(it) }
                            }
                        }
                        val medals = linkedMapOf<String, JSONObject>()
                        for (series in seriesLists) {
                            for (seriesIndex in 0 until series.length()) {
                                val medal = series.optJSONObject(seriesIndex) ?: continue
                                val seriesCode = medal.optString("medalSeriesCode")
                                if (seriesCode.isNotBlank()) medals[seriesCode] = medal
                            }
                        }
                        // 领取队列代表整个系列的待领等级，优先于已领取的最高展示勋章。
                        val queue = page.optJSONArray("claimQueue") ?: return emptyList()
                        for (queueIndex in 0 until queue.length()) {
                            val medal = queue.optJSONObject(queueIndex) ?: continue
                            if (medal.optString("tabCode") != tabCode) continue
                            val seriesCode = medal.optString("medalSeriesCode")
                            if (seriesCode.isNotBlank()) medals[seriesCode] = medal
                        }
                        return medals.map { (seriesCode, medal) ->
                            val level = medal.optInt("levelNo")
                            val claimState = medal.optString("claimState")
                            val claimableCount = medal.optInt("claimableLevelCount", -1)
                            val ready = claimState == "CLAIMABLE" || claimableCount > 0
                            TaskFlowItem(
                                id = seriesCode, title = medal.optString("medalName", seriesCode),
                                type = seriesCode, raw = medal,
                                status = when {
                                    ready -> "UNCLAIMED"
                                    claimableCount == 0 && claimState in setOf("CLAIMED", "LOCKED") -> "VIEW"
                                    else -> "UNKNOWN"
                                },
                                progress = "$level:$claimableCount:$claimState:${medal.optLong("claimedAt")}",
                            )
                        }
                    }
                    override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
                        "UNCLAIMED" -> TaskFlowPhase.REWARD_READY
                        "VIEW" -> TaskFlowPhase.TERMINAL
                        else -> TaskFlowPhase.UNKNOWN
                    }
                    override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String = "${action.logName}:${item.id}"
                    override fun isPendingActionResolved(
                        item: TaskFlowItem,
                        action: TaskFlowAction,
                        response: JSONObject,
                        items: List<TaskFlowItem>,
                    ): Boolean {
                        if (action != TaskFlowAction.RECEIVE || !isQueryComplete(response)) return false
                        val page = response.optJSONObject("data") ?: return false
                        val queue = page.optJSONArray("claimQueue") ?: return false
                        return queue.length() == 0 && page.optInt("pendingSeriesCount", -1) == 0
                    }
                    override fun receive(item: TaskFlowItem): TaskFlowActionResult {
                        val response = JSONObject(AntSesameCreditRpcCall.claimAccomplishment(item.type))
                        if (!ResChecker.checkRes(TAG, response)) {
                            val code = response.optString("resultCode", response.optString("errorCode"))
                            return TaskFlowActionResult.failure(
                                failureType = classifySesameTaskFailure(code, response), code = code,
                                message = buildSesameRpcMessage(response, response.toString()),
                                rpc = "claimAccomplishmentSeriesV3", raw = response.toString(),
                                stopCurrentRound = isSesameTaskFlowInterrupted(response), continueCurrentRoundOnFailure = true,
                            )
                        }
                        return TaskFlowActionResult.defer(
                            deferredReason = DeferredReason.STATE_CONFIRMATION,
                            message = "成就系列领取已受理，回查领取队列及待领数量", refreshAfterAction = true,
                        )
                    }
                    override fun logInfo(message: String) = Log.sesame(message)
                    override fun logError(message: String) = Log.error(TAG, message)
                }).run()
            }
        } catch (t: Throwable) {
            if (t is java.util.concurrent.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "成就馆处理失败", t)
        }
    }

    internal fun handleCreditPassages() {
        if (ApplicationHookConstants.isOffline()) return
        try {
            TaskFlowEngine(object : TaskFlowAdapter {
                override val moduleName = "芝麻信用"
                override val flowName = "信用特权激活"
                override fun query(): JSONObject = JSONObject(AntSesameCreditRpcCall.queryPassageScenes())
                override fun isQuerySuccess(response: JSONObject): Boolean = ResChecker.checkRes(TAG, response)
                override fun isQueryComplete(response: JSONObject): Boolean =
                    response.optJSONObject("data")?.optJSONArray("scenes") != null
                override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                    val scenes = response.optJSONObject("data")?.optJSONArray("scenes") ?: return emptyList()
                    return (0 until scenes.length()).mapNotNull { index ->
                        val scene = scenes.optJSONObject(index) ?: return@mapNotNull null
                        TaskFlowItem(
                            id = scene.optString("sceneCode"), title = scene.optString("sceneName", scene.optString("sceneCode")),
                            status = scene.optString("activationStatus"), raw = scene,
                        )
                    }
                }
                override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when {
                    item.id.isBlank() -> TaskFlowPhase.UNKNOWN
                    item.status == "ACTIVATED" -> TaskFlowPhase.TERMINAL
                    item.status == "INACTIVATED" && item.raw?.optString("qualificationStatus") == "ELIGIBLE" &&
                        item.raw.optString("verificationStatus") == "NOT_REQUIRED" -> TaskFlowPhase.READY_TO_COMPLETE
                    else -> TaskFlowPhase.BUSINESS_ACTION
                }
                override fun shouldSkip(item: TaskFlowItem): Boolean = mapPhase(item) == TaskFlowPhase.BUSINESS_ACTION
                override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean = true
                override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                    val panel = JSONObject(AntSesameCreditRpcCall.queryPassageActivationPanel(item.id))
                    if (!ResChecker.checkRes(TAG, panel)) {
                        val code = panel.optString("resultCode", panel.optString("errorCode"))
                        return TaskFlowActionResult.failure(
                            failureType = classifySesameTaskFailure(code, panel), code = code,
                            message = buildSesameRpcMessage(panel, panel.toString()),
                            rpc = "queryPassageActivationPanel", raw = panel.toString(),
                            stopCurrentRound = isSesameTaskFlowInterrupted(panel), continueCurrentRoundOnFailure = true,
                        )
                    }
                    val scene = panel.optJSONObject("data")
                    if (scene?.optString("activationStatus") == "ACTIVATED") {
                        return TaskFlowActionResult.defer(
                            deferredReason = DeferredReason.STATE_CONFIRMATION, message = "特权已激活，回查场景列表", refreshAfterAction = true,
                        )
                    }
                    if (scene == null || scene.optString("sceneCode") != item.id ||
                        scene.optString("qualificationStatus") != "ELIGIBLE" || scene.optString("verificationStatus") != "NOT_REQUIRED"
                    ) {
                        return TaskFlowActionResult.defer(
                            deferredReason = DeferredReason.PREREQUISITE_PENDING, message = "特权资格或验证条件待满足", raw = panel.toString(),
                        )
                    }
                    val response = JSONObject(AntSesameCreditRpcCall.activatePassage(item.id))
                    if (!ResChecker.checkRes(TAG, response)) {
                        val code = response.optString("resultCode", response.optString("errorCode"))
                        return TaskFlowActionResult.failure(
                            failureType = classifySesameTaskFailure(code, response), code = code,
                            message = buildSesameRpcMessage(response, response.toString()), rpc = "activatePassage", raw = response.toString(),
                            stopCurrentRound = isSesameTaskFlowInterrupted(response), continueCurrentRoundOnFailure = true,
                        )
                    }
                    return TaskFlowActionResult.defer(
                        deferredReason = DeferredReason.STATE_CONFIRMATION, message = "特权激活已受理，回查激活状态", refreshAfterAction = true,
                    )
                }
                override fun logInfo(message: String) = Log.sesame(message)
                override fun logError(message: String) = Log.error(TAG, message)
            }).run()
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "信用特权处理失败", t)
        }
    }

    internal fun handleNewTaskCenterTasks() {
        try {
            if (ApplicationHookConstants.isOffline()) {
                Log.sesame("成长锦囊新任务中心因离线模式跳过")
                return
            }

            val signFlag = "${StatusFlags.FLAG_SESAME_ZML_CHECKIN_DONE}::newTaskCenter"
            if (!hasFlagToday(signFlag) && !TaskBlacklist.isTaskInBlacklist(sesameCreditTaskBlacklistModule, signFlag)) {
                val signStatus = runCatching {
                    JSONObject(AntSesameCreditRpcCall.Zmxy.newTaskCenterSignStatusQuery())
                }.onFailure {
                    if (it is java.util.concurrent.CancellationException || it is InterruptedException) throw it
                    Log.printStackTrace(TAG, "handleNewTaskCenterTasks.signStatusQuery err:", it)
                }.getOrNull()
                if (signStatus != null && ResChecker.checkRes(TAG, signStatus)) {
                    if (handleNewTaskCenterSign(signStatus, signFlag)) setFlagToday(signFlag)
                } else if (!ApplicationHookConstants.isOffline()) {
                    TaskExecutionReport.current()?.recordException()
                    if (signStatus != null) Log.error(TAG, "成长锦囊新任务中心签到状态查询失败: ${newTaskCenterErrorDesc(signStatus)}")
                }
            }

            val taskList =
                runCatching {
                    JSONObject(AntSesameCreditRpcCall.Zmxy.newTaskCenterQueryTaskList())
                }.onFailure {
                    if (it is java.util.concurrent.CancellationException || it is InterruptedException) throw it
                    Log.printStackTrace(TAG, "handleNewTaskCenterTasks.queryTaskList err:", it)
                }.getOrNull()
            if (taskList != null && ResChecker.checkRes(TAG, taskList)) {
                inspectNewTaskCenterTaskList(taskList)
            } else if (taskList != null) {
                Log.error(TAG, "成长锦囊新任务中心任务列表查询失败: ${newTaskCenterErrorDesc(taskList)}")
            }
        } catch (t: Throwable) {
            if (t is java.util.concurrent.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "handleNewTaskCenterTasks err:", t)
        }
    }

    private fun handleNewTaskCenterSign(signStatus: JSONObject, signFlag: String): Boolean {
        val signInfo = signStatus.optJSONObject("signInfo") ?: return false
        val action = signInfo.optString("buttonActionEnum")
        val signed =
            signInfo.optBoolean("todaySignedFlag", false) ||
                signInfo.optString("signStatus").equals("SIGNED", ignoreCase = true)
        if (signed || !action.equals("DO_SIGN", ignoreCase = true)) {
            Log.sesame("成长锦囊新任务中心签到状态: ${signInfo.optString("buttonText").ifBlank { action.ifBlank { "已处理" } }}")
            return signed
        }

        val response = runCatching {
            JSONObject(AntSesameCreditRpcCall.Zmxy.newTaskCenterDoSign())
        }.onFailure {
            if (it is java.util.concurrent.CancellationException || it is InterruptedException) throw it
            Log.printStackTrace(TAG, "handleNewTaskCenterSign.doSign err:", it)
        }.getOrNull()
        if (ApplicationHookConstants.isOffline()) return false
        TaskExecutionReport.current()?.ensureCurrent()
        if (response == null) {
            TaskExecutionReport.current()?.recordException()
            Log.error(TAG, "成长锦囊新任务中心签到请求无返回")
            return false
        }
        val code = response.optString("resultCode", response.optString("errorCode"))
        if (code == "CAPTCHA_BLOCK" || !ResChecker.checkRes(TAG, response) || !response.optBoolean("success")) {
            TaskExecutionReport.current()?.recordException()
            if (code == "CAPTCHA_BLOCK" || response.opt("retryable") == false && code.isNotBlank()) {
                TaskBlacklist.addToBlacklist(sesameCreditTaskBlacklistModule, signFlag, "成长锦囊签到")
                Log.error(TAG, "成长锦囊新任务中心签到被拦截或拒绝 code=$code desc=${newTaskCenterErrorDesc(response)}")
                return false
            }
            Log.error(TAG, "成长锦囊新任务中心签到失败 code=$code desc=${newTaskCenterErrorDesc(response)}")
            return false
        }
        val refreshed = runCatching { JSONObject(AntSesameCreditRpcCall.Zmxy.newTaskCenterSignStatusQuery()) }
            .onFailure { if (it is CancellationException || it is InterruptedException) throw it }.getOrNull()
        val confirmed = refreshed != null && ResChecker.checkRes(TAG, refreshed) &&
            (refreshed.optJSONObject("signInfo")?.optBoolean("todaySignedFlag", false) == true ||
                refreshed.optJSONObject("signInfo")?.optString("signStatus").equals("SIGNED", ignoreCase = true))
        if (confirmed) {
            Log.sesame("成长锦囊新任务中心[签到成功]")
            return true
        }
        if (ApplicationHookConstants.isOffline()) return false
        TaskExecutionReport.current()?.ensureCurrent()
        TaskExecutionReport.current()?.recordException()
        TaskBlacklist.addToBlacklist(sesameCreditTaskBlacklistModule, signFlag, "成长锦囊签到")
        Log.error(TAG, "成长锦囊新任务中心签到后未确认 SIGNED")
        return false
    }

    private fun inspectNewTaskCenterTaskList(taskListResponse: JSONObject) {
        val taskGroupList = taskListResponse.optJSONArray("taskGroupList") ?: return
        for (groupIndex in 0 until taskGroupList.length()) {
            val group = taskGroupList.optJSONObject(groupIndex) ?: continue
            val taskList = group.optJSONArray("taskList") ?: continue
            val taskSummaries = mutableListOf<String>()
            for (taskIndex in 0 until taskList.length()) {
                val task = taskList.optJSONObject(taskIndex) ?: continue
                val taskCode = task.optString("taskCode")
                val taskName =
                    task
                        .optString("taskName")
                        .ifBlank { task.optString("taskDesc").ifBlank { taskCode } }
                val taskType = task.optString("taskType")
                val taskScene = task.optString("taskScene")
                val taskAction = task.optString("taskAction")
                val taskSummary =
                    "$taskName(taskCode=$taskCode,type=$taskType," +
                        "action=$taskAction,scene=$taskScene)"
                taskSummaries.add(taskSummary)
            }
            if (taskSummaries.isNotEmpty()) {
                Log.sesame(
                    "成长锦囊新任务中心[需手动完成]#" +
                        "${taskSummaries.size}项: ${taskSummaries.joinToString("；")}",
                )
            }
        }
    }

    private fun newTaskCenterErrorDesc(response: JSONObject): String =
        response
            .optString("resultDesc")
            .ifBlank { response.optString("resultView") }
            .ifBlank { response.optString("errorMsg") }
            .ifBlank { response.optString("memo") }
            .ifBlank { response.toString() }

    /**
     * 芝麻信用任务
     */
    internal suspend fun doAllAvailableSesameTask(): SesameTaskRunSummary =
        CoroutineUtils.run {
            val adapter = SesameCreditTaskFlowAdapter()
            try {
                val result = TaskFlowEngine(adapter, roundSleepMs = 850L).run()
                Log.sesame("芝麻信用💳[任务总计]#轮次:${result.rounds}, 报名:${adapter.joinedActionCount}个, 完成动作已提交:${adapter.completedActionCount}个, 跳过:${adapter.skippedTaskCount}个")

                if (adapter.interrupted || result.stopped || ApplicationHookConstants.isOffline()) {
                    return@run SesameTaskRunSummary(
                        completedCount = adapter.completedActionCount,
                        skippedCount = adapter.skippedTaskCount,
                        interrupted = true,
                    )
                }

                if (result.failureCount > 0) {
                    Log.error(TAG, "芝麻信用💳[本轮任务失败]#失败:${result.failureCount}项")
                }
                return@run SesameTaskRunSummary(
                    splitBrowseRemaining = adapter.splitBrowseRemaining,
                    completedCount = adapter.completedActionCount,
                    skippedCount = adapter.skippedTaskCount,
                )
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, "doAllAvailableSesameTask err", t)
                return@run SesameTaskRunSummary(
                    completedCount = adapter.completedActionCount,
                    skippedCount = adapter.skippedTaskCount,
                    interrupted = true,
                )
            }
        }

    private inner class SesameCreditTaskFlowAdapter : TaskFlowAdapter {
        override val moduleName: String = sesameCreditTaskBlacklistModule
        override val flowName: String = "芝麻信用任务"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun isSameTask(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            if (!super<TaskFlowAdapter>.isSameTask(previous, current)) return false
            val recordId = previous.raw?.optString("recordId").orEmpty()
            return recordId.isBlank() || current.raw?.optString("recordId") == recordId
        }

        override fun isPendingActionResolved(
            item: TaskFlowItem, action: TaskFlowAction, response: JSONObject, items: List<TaskFlowItem>,
            submitted: JSONObject?,
        ): Boolean? = resolveSesameRecordConfirmation("new", item, action, items, submitted)

        var completedActionCount: Int = 0
            private set
        var joinedActionCount: Int = 0
            private set
        var skippedTaskCount: Int = 0
            private set
        var interrupted: Boolean = false
            private set

        var splitBrowseRemaining: Int? = null
            private set
        private var joinLimitReached = hasFlagToday(StatusFlags.FLAG_SESAME_JOIN_LIMIT_REACHED)
        private var joinLimitLogged = false
        private var hasIncompleteQuery = false
        private val joinedRecordIds = mutableMapOf<String, String>()
        private val loggedSkipKeys = mutableSetOf<String>()

        override fun query(): JSONObject {
            val response = AntSesameCreditRpcCall.queryAvailableSesameTask()
            var result = JSONObject(response)
            if (result.has("resData")) {
                result = result.getJSONObject("resData")
            }
            if (!ResChecker.checkRes(TAG, result)) return result
            val data = result.optJSONObject("data") ?: return result
            if (data.optJSONArray("toCompleteVOS") == null && data.optJSONObject("dailyTaskListVO") == null) {
                hasIncompleteQuery = true
            }
            val dailyRaw = AntSesameCreditRpcCall.queryDailySesameTasks()
            val dailyRoot = parseJSONObjectOrNull(dailyRaw)
            val dailyResponse = dailyRoot?.optJSONObject("resData") ?: dailyRoot
            if (dailyResponse != null && (isSesameTaskFlowInterrupted(dailyResponse) ||
                io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit.isStopResponse(dailyResponse))
            ) return dailyResponse
            val daily = dailyResponse?.takeIf { ResChecker.checkRes(TAG, it) }?.optJSONObject("data")
            if (daily?.optJSONArray("toCompleteVOS") == null && daily?.optJSONArray("completeVOS") == null) {
                hasIncompleteQuery = true
                Log.error(TAG, "每日推荐任务列表查询失败 raw=$dailyRaw")
            }
            // 先保留各来源的记录，统一在构造任务实例后去重，不能在这里按模板吞掉其他记录。
            for (key in listOf("toCompleteVOS", "completeVOS")) {
                val incoming = daily?.optJSONArray(key) ?: continue
                val merged = data.optJSONArray(key) ?: JSONArray().also { data.put(key, it) }
                for (index in 0 until incoming.length()) {
                    val task = incoming.optJSONObject(index) ?: continue
                    merged.put(task)
                }
            }
            val positionsRaw = AntSesameCreditRpcCall.queryPositionTasks("zml_split_activity", "new")
            val positionsResponse = JSONObject(positionsRaw)
            val positions = positionsResponse.optJSONObject("resData") ?: positionsResponse
            if (ResChecker.checkRes(TAG, positions)) {
                data.put("positionMapper", positions.optJSONObject("data")?.optJSONObject("positionMapper"))
                data.put("taskMapper", positions.optJSONObject("data")?.optJSONObject("taskMapper"))
            } else {
                if (isSesameTaskFlowInterrupted(positions) ||
                    io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit.isStopResponse(positions)
                ) return positions
                hasIncompleteQuery = true
                Log.error(TAG, "芝麻分组任务查询失败 raw=$positionsRaw")
            }
            result.put("_raw", response)
            return result
        }

        override fun isQuerySuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) && response.optJSONObject("data") != null

        override fun isQueryComplete(response: JSONObject): Boolean {
            val data = response.optJSONObject("data") ?: return false
            return !hasIncompleteQuery && data.optJSONObject("positionMapper") != null &&
                data.optJSONObject("taskMapper") != null
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val taskObj = response.optJSONObject("data")
            if (taskObj == null) {
                replaceSesamePushModelTaskSnapshots(emptyList())
                return emptyList()
            }

            replaceSesamePushModelTaskSnapshots(collectSesamePushModelTaskSnapshots(taskObj).values)
            val items = mutableListOf<TaskFlowItem>()
            val dailyTaskListVO = taskObj.optJSONObject("dailyTaskListVO")
            appendSesameCreditTaskItems(
                items,
                dailyTaskListVO?.optJSONArray("waitCompleteTaskVOS"),
                "daily.waitCompleteTaskVOS",
            )
            appendSesameCreditTaskItems(
                items,
                dailyTaskListVO?.optJSONArray("waitJoinTaskVOS"),
                "daily.waitJoinTaskVOS",
            )
            appendSesameCreditTaskItems(items, taskObj.optJSONArray("toCompleteVOS"), "toCompleteVOS")
            appendSesameCreditTaskItems(items, taskObj.optJSONArray("completeVOS"), "completeVOS")
            appendSesameCreditTaskItems(
                items,
                dailyTaskListVO?.optJSONArray("todayCompleteTaskVOS"),
                "daily.todayCompleteTaskVOS",
            )
            val positions = taskObj.optJSONObject("positionMapper")
            val groups = taskObj.optJSONObject("taskMapper")
            val split = positions?.optString("zml_split_activity")?.takeIf { it.isNotBlank() }
                ?.let { groups?.optJSONObject(it) }
            val remaining = split?.optJSONArray("toCompleteVOS")
            val completed = split?.optJSONArray("completeVOS")
            // 浏览进度不代表已摇奖，达标与结算以活动的参与记录为准。
            splitBrowseRemaining = if (remaining != null && completed != null &&
                (remaining.length() > 0 || completed.length() > 0) &&
                (0 until completed.length()).all { completed.optJSONObject(it)?.optBoolean("finishFlag") == true }
            ) remaining.length() else null
            positions?.keys()?.asSequence()?.map { positions.optString(it) }?.distinct()?.forEach { key ->
                val group = groups?.optJSONObject(key) ?: return@forEach
                appendSesameCreditTaskItems(items, group.optJSONArray("toCompleteVOS"), "position.$key.toCompleteVOS")
                appendSesameCreditTaskItems(items, group.optJSONArray("completeVOS"), "position.$key.completeVOS")
            }
            return items.asReversed().distinctBy { blacklistKey(it, TaskFlowAction.COMPLETE) }.asReversed()
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            val phase = when (item.status) {
                "COMPLETED",
                "DONE",
                "HAS_RECEIVED",
                "RECEIVED",
                -> TaskFlowPhase.TERMINAL

                "WAIT_JOIN" -> TaskFlowPhase.SIGNUP_REQUIRED

                "WAIT_COMPLETE" -> TaskFlowPhase.READY_TO_COMPLETE

                else -> TaskFlowPhase.UNKNOWN
            }
            val raw = item.raw
            if ((phase == TaskFlowPhase.SIGNUP_REQUIRED || phase == TaskFlowPhase.READY_TO_COMPLETE) &&
                item.type != "AD_TASK" && raw != null &&
                raw.optString("bizType").equals("LIFE_RECORD", ignoreCase = true)
            ) {
                val decision = GameCenterPlayRpcCall.resolveTaskAction(raw, directFinishSupported = true)
                if (decision.action == GameCenterPlayRpcCall.TaskAction.DEFERRED &&
                    decision.missingFields.isEmpty() &&
                    !isSesameP2eFloatingBallTask(raw) && sesameFloatingBallContract(raw) == null
                ) {
                    return TaskFlowPhase.BUSINESS_ACTION
                }
            }
            return phase
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            val raw = item.raw ?: return false
            if (mapPhase(item) == TaskFlowPhase.TERMINAL) {
                return false
            }
            if (shouldSkipShareAssistSesameTask(raw)) {
                logSkipOnce(item, "跳过助力型任务")
                return true
            }
            if (item.id.isBlank()) {
                logSkipOnce(item, "跳过缺少稳定任务标识的任务")
                return true
            }
            if (joinLimitReached && item.status == "WAIT_JOIN") {
                if (!joinLimitLogged) {
                    Log.sesame("芝麻信用💳[领取任务已达当日上限] 今日不再领取新任务")
                    joinLimitLogged = true
                }
                logSkipOnce(item, "跳过今日领取上限任务")
                return true
            }
            return false
        }

        override fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>?): Boolean {
            val blacklisted = super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)
            if (blacklisted && mapPhase(item) != TaskFlowPhase.REWARD_READY) {
                logSkipOnce(item, "任务在自动跳过列表(黑名单)中，跳过")
            }
            return blacklisted
        }

        override fun signup(item: TaskFlowItem): TaskFlowActionResult {
            val raw = item.raw ?: return missingSesameCreditRawResult(item, "join")
            val taskTemplateId = raw.optString("templateId")
            if (taskTemplateId.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    code = "TEMPLATE_ID_EMPTY",
                    message = "templateId为空",
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    detail = sesameCreditActionDetail(item, "join"),
                )
            }

            val (joinRes, responseObj) = joinSesameTask(taskTemplateId, "zml")
            val errorCode = responseObj.optString("resultCode", responseObj.optString("errorCode", ""))
            val resultView =
                responseObj.optString("resultView").ifEmpty {
                    responseObj.optString("errorMessage", joinRes)
                }
            val joinSuccess = AntSesameCreditRpcCall.isRpcSuccess(joinRes)
            if ("PROMISE_TODAY_FINISH_TIMES_LIMIT" == errorCode) {
                joinLimitReached = true
                setFlagToday(StatusFlags.FLAG_SESAME_JOIN_LIMIT_REACHED)
                Log.sesame("芝麻信用💳[领取任务已达当日上限] 今日不再领取新任务")
                joinLimitLogged = true
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.BUSINESS_LIMIT,
                    code = errorCode,
                    message = resultView,
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    raw = joinRes,
                    detail = sesameCreditActionDetail(item, "join"),
                    continueCurrentRoundOnFailure = true,
                )
            }
            if (!joinSuccess) {
                RpcOfflineRisk.enterOfflineIfNeeded(TAG, responseObj)
                val failureType = classifySesameTaskFailure(errorCode, responseObj)
                return TaskFlowActionResult.failure(
                    failureType = failureType,
                    code = errorCode,
                    message = resultView,
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    raw = joinRes,
                    detail = sesameCreditActionDetail(item, "join"),
                    stopCurrentRound = isSesameTaskFlowInterrupted(responseObj),
                    continueCurrentRoundOnFailure = failureType == TaskRpcFailureType.BUSINESS_LIMIT,
                )
            }
            val recordId = responseObj.optJSONObject("data")?.optString("recordId").orEmpty()
            if (recordId.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "RECORD_ID_EMPTY",
                    message = "领取成功但未返回recordId",
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    raw = joinRes,
                    detail = sesameCreditActionDetail(item, "join"),
                )
            }
            joinedRecordIds[taskTemplateId] = recordId
            return TaskFlowActionResult.success()
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val raw = item.raw ?: return missingSesameCreditRawResult(item, "finish")
            val task = JSONObject(raw.toString())
            if (item.type == "AD_TASK") {
                return handleSesameAdTaskResult(task, item.title, "芝麻信用💳", moduleName)
            }
            return completeSesameLifeRecord(
                task = task,
                taskTitle = item.title,
                spec = SesameLifeRecordCompletionSpec(
                    moduleName = moduleName,
                    logPrefix = "芝麻信用💳",
                    sceneCode = "zml",
                    version = "new",
                    joinedRecordIds = joinedRecordIds,
                ),
                actionDetail = sesameCreditActionDetail(item, "finish"),
            )
        }

        override fun afterSuccess(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
        ) {
            if (action == TaskFlowAction.SIGNUP) {
                joinedActionCount++
                Log.sesame("芝麻信用💳[领取任务成功]#${item.title}")
            } else if (result.submissionStarted != false) {
                completedActionCount++
            }
        }

        override fun actionKey(
            item: TaskFlowItem,
            action: TaskFlowAction,
        ): String {
            if (action == TaskFlowAction.COMPLETE && item.type != "AD_TASK") {
                val recordId = item.raw?.optString("recordId").orEmpty()
                if (recordId.isNotBlank()) {
                    return "${action.logName}:recordId:$recordId"
                }
            }
            val progressKey = item.current?.toString() ?: item.progress.ifBlank { "NO_PROGRESS" }
            val typeKey = item.actionType.ifBlank { item.type.ifBlank { "NO_TYPE" } }
            return "${action.logName}:${item.id.ifBlank { item.title }}:$progressKey:$typeKey"
        }

        override fun afterFailure(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
            decision: TaskFlowDecision,
        ) {
            if (result.stopCurrentRound) {
                interrupted = true
            }
        }

        override fun onQueryFailed(response: JSONObject) {
            interrupted = isSesameTaskFlowInterrupted(response)
            Log.error(
                "$TAG.doAllAvailableSesameTask.queryAvailableSesameTask",
                "$flowName[任务查询失败] raw=${response.optString("_raw", response.toString())}",
            )
        }

        override fun onUnknownPhase(
            item: TaskFlowItem,
            phase: TaskFlowPhase,
        ) {
            Log.error(
                TAG,
                "芝麻信用💳[未知任务状态] module=$moduleName taskId=${item.id} taskName=${item.title} " +
                    "status=${item.status} actionType=${item.actionType} raw=${item.raw}",
            )
        }

        override fun logInfo(message: String) {
            Log.sesame(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun appendSesameCreditTaskItems(
            target: MutableList<TaskFlowItem>,
            taskList: JSONArray?,
            sourceName: String,
        ) {
            if (taskList == null) return
            for (i in 0..<taskList.length()) {
                val task = taskList.optJSONObject(i) ?: continue
                target.add(buildSesameCreditTaskItem(task, sourceName))
            }
        }

        private fun buildSesameCreditTaskItem(
            task: JSONObject,
            sourceName: String,
        ): TaskFlowItem {
            val taskTitle = task.optString("title", "未知任务").ifBlank { "未知任务" }
            val bizType = task.optString("bizType", "")
            val templateId = task.optString("templateId")
            val recordId = task.optString("recordId").ifBlank { joinedRecordIds[templateId].orEmpty() }
            val completedNum = task.optInt("completedNum", 0)
            val needCompleteNum = task.optInt("needCompleteNum", 1).takeIf { it > 0 } ?: 1
            val terminal =
                task.optBoolean("finishFlag", false) ||
                    completedNum >= needCompleteNum
            val status =
                when {
                    terminal -> "COMPLETED"
                    bizType == "AD_TASK" -> "WAIT_COMPLETE"
                    recordId.isBlank() -> "WAIT_JOIN"
                    else -> "WAIT_COMPLETE"
                }
            val logExtMap = task.optJSONObject("logExtMap")
            val taskId =
                if (bizType == "AD_TASK") {
                    logExtMap
                        ?.optString("bizId")
                        .orEmpty()
                        .ifBlank { task.optString("adTaskBizId") }
                        .trim()
                } else {
                    templateId.trim()
                }
            val raw =
                JSONObject(task.toString())
                    .put("recordId", recordId)
                    .put("_sourceList", sourceName)
                    .put("_taskFlowId", taskId)
            return TaskFlowItem(
                id = taskId,
                title = taskTitle,
                status = status,
                type = bizType,
                sceneCode = task.optString("sceneCode"),
                actionType = task.optString("actionText").ifBlank { bizType },
                blacklistKeys = listOf(taskId, taskTitle).filter { it.isNotBlank() },
                raw = raw,
                progress = "$completedNum/$needCompleteNum",
                current = completedNum,
                limit = needCompleteNum,
            )
        }

        private fun logSkipOnce(
            item: TaskFlowItem,
            reason: String,
        ) {
            val key = "$reason|${item.id}|${item.title}"
            if (loggedSkipKeys.add(key)) {
                skippedTaskCount++
                Log.sesame("芝麻信用💳[$reason]#${item.title}")
            }
        }

        private fun missingSesameCreditRawResult(
            item: TaskFlowItem,
            action: String,
        ): TaskFlowActionResult =
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                code = "RAW_EMPTY",
                message = "任务原始数据为空",
                rpc = "AntSesameCredit.$action",
                detail = sesameCreditActionDetail(item, action),
            )

        private fun sesameCreditActionDetail(
            item: TaskFlowItem,
            action: String,
        ): String {
            val raw = item.raw
            return "taskId=${item.id} taskName=${item.title} action=$action " +
                "templateId=${raw?.optString("templateId").orEmpty()} " +
                "recordId=${raw?.optString("recordId").orEmpty()} " +
                "bizType=${raw?.optString("bizType").orEmpty()} progress=${item.progress} " +
                "sourceList=${raw?.optString("_sourceList").orEmpty()} " +
                "finishFlag=${raw?.opt("finishFlag")} completedNum=${raw?.opt("completedNum")}"
        }
    }

    private fun executeSesameCheckInScene(
        sceneCode: String,
        logPrefix: String,
        queryCheckIn: () -> String,
    ): SesameCheckInExecutionResult {
        val sceneSpec = buildSesameCheckInSceneSpec(sceneCode)
        var lastQueryRawResponse = ""

        fun queryCandidates(): List<SesameCheckInCandidate>? {
            val rawResponse = try {
                queryCheckIn()
            } catch (t: Throwable) {
                Log.printStackTrace("$TAG.executeSesameCheckInScene.$sceneCode", t)
                return null
            }
            lastQueryRawResponse = rawResponse
            val response = parseJSONObjectOrNull(rawResponse)
            if (response == null || !ResChecker.checkRes(TAG, response)) {
                Log.error(TAG, "$logPrefix[签到列表查询失败] raw=$rawResponse")
                return null
            }
            return extractSesameCheckInCandidates(response)
        }

        var visibleCandidates = queryCandidates()
            ?: return SesameCheckInExecutionResult(
                status = SesameCheckInExecutionStatus.FAILED,
                initialCandidateCount = 0,
                completedCandidateCount = 0,
                remainingCandidateCount = 0,
                failureRawResponse = lastQueryRawResponse.ifBlank { "QUERY_FAILED" },
            )
        val initialCandidateCount = visibleCandidates.size
        var completedCandidateCount = 0
        val attemptedDates = linkedSetOf<String>()
        var failedCandidate: SesameCheckInCandidate? = null
        var failureRawResponse = ""

        while (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
            val candidate = visibleCandidates.firstOrNull { it.checkInDate !in attemptedDates } ?: break
            attemptedDates.add(candidate.checkInDate)
            val completeResponse = try {
                sceneSpec.completeTask(candidate.checkInDate)
            } catch (t: Throwable) {
                Log.printStackTrace("$TAG.executeSesameCheckInScene.$sceneCode", t)
                t.toString()
            }
            val completeJson = parseJSONObjectOrNull(completeResponse)
            val accepted = completeJson != null && ResChecker.checkRes(TAG, completeJson)
            if (!accepted) {
                failedCandidate = candidate
                failureRawResponse = completeResponse
                Log.error(TAG, "$logPrefix[签到失败] " + describeSesameCheckInCandidate(candidate) + " raw=$completeResponse")
            }
            val refreshed = queryCandidates()
                ?: return SesameCheckInExecutionResult(
                    status = SesameCheckInExecutionStatus.FAILED,
                    initialCandidateCount = initialCandidateCount,
                    completedCandidateCount = completedCandidateCount,
                    remainingCandidateCount = visibleCandidates.size,
                    failureRawResponse = lastQueryRawResponse.ifBlank { "REFRESH_FAILED" },
                    failedCandidate = candidate,
                )
            visibleCandidates = refreshed
            if (accepted && refreshed.none { it.checkInDate == candidate.checkInDate }) {
                completedCandidateCount++
                val rewardAmount = extractSesameCheckInRewardAmount(requireNotNull(completeJson))
                Log.sesame("$logPrefix[签到已确认] " + describeSesameCheckInCandidate(candidate) + " #获得" + rewardAmount + "粒")
            } else if (accepted) {
                failedCandidate = candidate
                failureRawResponse = lastQueryRawResponse
                Log.error(TAG, "$logPrefix[提交后日期仍待完成] " + describeSesameCheckInCandidate(candidate) + " raw=$lastQueryRawResponse")
            }
        }

        return SesameCheckInExecutionResult(
            status = if (visibleCandidates.isEmpty() && failedCandidate == null) {
                SesameCheckInExecutionStatus.COMPLETE
            } else {
                SesameCheckInExecutionStatus.FAILED
            },
            initialCandidateCount = initialCandidateCount,
            completedCandidateCount = completedCandidateCount,
            remainingCandidateCount = visibleCandidates.size,
            failureRawResponse = failureRawResponse,
            failedCandidate = failedCandidate,
        )
    }

    private fun buildSesameCheckInSceneSpec(sceneCode: String): SesameCheckInSceneSpec =
        when (sceneCode) {
            "alchemy" -> {
                SesameCheckInSceneSpec { checkInDate ->
                    // Latest successful alchemy capture still carries this field even when it is empty.
                    AntSesameCreditRpcCall.alchemyCheckInCompleteTask(checkInDate)
                }
            }

            else -> {
                SesameCheckInSceneSpec { checkInDate ->
                    AntSesameCreditRpcCall.zmCheckInCompleteTask(checkInDate, sceneCode)
                }
            }
        }

    private fun extractSesameCheckInCandidates(response: JSONObject): List<SesameCheckInCandidate> {
        val data = response.optJSONObject("data") ?: return emptyList()
        val candidates = linkedMapOf<String, SesameCheckInCandidate>()
        val taskArray = data.optJSONArray("checkInTaskVOS")
        if (taskArray != null) {
            for (i in 0 until taskArray.length()) {
                val task = taskArray.optJSONObject(i) ?: continue
                val candidate = buildSesameCheckInCandidate(task) ?: continue
                candidates[candidate.checkInDate] = candidate
            }
        }
        if (candidates.isEmpty()) {
            val currentDay = data.optJSONObject("currentDateCheckInTaskVO")
            val candidate = buildSesameCheckInCandidate(currentDay)
            if (candidate != null) {
                candidates[candidate.checkInDate] = candidate
            }
        }
        return candidates.values
            .sortedWith(compareByDescending<SesameCheckInCandidate> { it.broken }.thenBy { it.checkInDate })
    }

    private fun buildSesameCheckInCandidate(task: JSONObject?): SesameCheckInCandidate? {
        if (task == null) {
            return null
        }
        val status = task.optString("status").trim()
        val checkInDate = task.optString("checkInDate").trim()
        if (status != "CAN_COMPLETE" || checkInDate.isEmpty()) {
            return null
        }
        return SesameCheckInCandidate(
            checkInDate = checkInDate,
            broken = task.optBoolean("broken", false),
            currentDay = task.optBoolean("currentDay", false),
            doubleReward = task.optBoolean("doubleReward", false),
            status = status,
        )
    }

    private fun extractSesameCheckInRewardAmount(response: JSONObject): Int {
        val prize = response.optJSONObject("data") ?: return 0
        val prizeObject = prize.optJSONObject("prize")
        return prize.optInt("zmlNum", prizeObject?.optInt("num", 0) ?: 0)
    }

    private fun describeSesameCheckInCandidate(candidate: SesameCheckInCandidate): String =
        "date=${candidate.checkInDate} broken=${candidate.broken} " +
            "currentDay=${candidate.currentDay} doubleReward=${candidate.doubleReward} status=${candidate.status}"

    /**
     * 芝麻粒信用福利签到与芝麻炼金签到共用同一签到闭环。
     */
    internal fun doSesameZmlCheckIn() {
        var flagState = Status.TodayFlagState.RETRY_LATER
        try {
            if (ApplicationHookConstants.isOffline()) {
                return
            }
            val result =
                executeSesameCheckInScene(
                    sceneCode = "zml",
                    logPrefix = "芝麻信用💳[芝麻粒福利签到]",
                ) {
                    AntSesameCreditRpcCall.zmlCheckInQueryTaskLists()
                }
            when (result.status) {
                SesameCheckInExecutionStatus.COMPLETE -> {
                    flagState =
                        if (result.initialCandidateCount == 0) {
                            Status.TodayFlagState.NO_MORE_ACTION_TODAY
                        } else {
                            Status.TodayFlagState.DONE
                        }
                }

                SesameCheckInExecutionStatus.NO_MORE_DIRECT_ACTION -> {
                    flagState = Status.TodayFlagState.RETRY_LATER
                }

                SesameCheckInExecutionStatus.FAILED -> {
                    return
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.doSesameZmlCheckIn", t)
        } finally {
            setFlagToday(StatusFlags.FLAG_SESAME_ZML_CHECKIN_DONE, flagState)
        }
    }

    internal suspend fun processAlchemyEntries() {
        val uid = UserMap.currentUid ?: return
        val member = Model.getModel(AntMember::class.java)
        val checkAward = !hasFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_NEXT_DAY_AWARD)
        if (!checkAward && member?.isGameCenterEnabled() != true) return
        try {
            val entries = querySesameAlchemyEntries("炼金入口查询") ?: return
            if (uid != UserMap.currentUid || ApplicationHookConstants.isOffline()) return
            if (checkAward) {
                val reward = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
                    .firstOrNull { it.optString("entryCode") == "ALCHEMY_STAGE_REWARD" }
                    ?.optJSONObject("nextDayAwardDTO")
                if (reward != null) {
                    doSesameAlchemyNextDayAward(reward)
                } else {
                    Log.sesame("芝麻炼金⚗️[未返回次日奖励，保留后续查询]")
                }
            }
            if (member == null || !member.isGameCenterEnabled()) return
            val gameEntry = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
                .firstOrNull { it.optString("entryCode") == "GAME_CENTER_TASK" } ?: return
            val url = gameEntry.optString("skipUrl")
            val source = extractQueryParam(url, "chInfo")
            val appId = extractQueryParam(url, "appId")
            if (source.isNullOrBlank() || appId.isNullOrBlank() || extractQueryParam(url, "p2eVersion") != "ZHIMA") {
                Log.error(TAG, "芝麻炼金游戏奖励入口缺少渠道、应用或独立活动标识")
                return
            }
            member.memberFloatingBallQueue.submit {
                if (uid == UserMap.currentUid && !ApplicationHookConstants.isOffline()) {
                    member.runGameCenterP2e(source, zhimaAppId = appId)
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "芝麻炼金入口处理失败", t)
        }
    }

    private fun doSesameAlchemyNextDayAward(nextDayAward: JSONObject) =
        CoroutineUtils.run {
            try {
                val awardAvailable = nextDayAward.opt("awardAvailable") as? Boolean
                val awardId = nextDayAward.optString("awardId")
                val pointValue = nextDayAward.optInt("pointValue", 0)
                if (awardAvailable == null) {
                    Log.sesame("芝麻炼金⚗️[次日奖励可领取状态未知] awardId=$awardId，保留后续重试机会")
                    return@run
                }
                if (!awardAvailable) {
                    Log.sesame("芝麻炼金⚗️[次日奖励暂无可领] 预计奖励=${pointValue}粒${if (awardId.isNotEmpty()) " awardId=$awardId" else ""}")
                    setFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_NEXT_DAY_AWARD)
                    return@run
                }
                val awardRes = AntSesameCreditRpcCall.Zmxy.Alchemy.claimAward(awardId)
                val jo = JSONObject(awardRes)

                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error("芝麻炼金⚗️[次日奖励领取失败]：$awardRes")
                    return@run
                }

                val entries = querySesameAlchemyEntries("次日奖励领取后回查") ?: return@run
                val refreshedAward = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
                    .firstOrNull { it.optString("entryCode") == "ALCHEMY_STAGE_REWARD" }
                    ?.optJSONObject("nextDayAwardDTO")
                if (refreshedAward == null) {
                    Log.sesame("芝麻炼金⚗️[次日奖励领取待确认] awardId=$awardId，保留后续重试机会")
                    return@run
                }
                val refreshedAwardId = refreshedAward.optString("awardId")
                val refreshedAwardAvailable = refreshedAward.opt("awardAvailable") as? Boolean
                if (refreshedAwardId != awardId || refreshedAwardAvailable != false) {
                    val availability = refreshedAwardAvailable?.toString() ?: "未知"
                    Log.sesame(
                        "芝麻炼金⚗️[次日奖励领取待确认] awardId=$awardId " +
                            "recheckAwardId=$refreshedAwardId awardAvailable=$availability，保留后续重试机会",
                    )
                    return@run
                }

                Log.sesame("芝麻炼金⚗️[次日奖励领取已确认] awardId=$awardId")
                setFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_NEXT_DAY_AWARD)
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace("doSesameAlchemyNextDayAward", t)
            }
        }

    private fun querySesameAlchemyEntries(action: String): JSONArray? {
        val entryRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryEntryList()
        val entryJo = parseSesameAlchemyRpcResponse(entryRes, action) ?: return null
        if (!ResChecker.checkRes(TAG, entryJo)) {
            Log.error(TAG, "芝麻炼金[$action]失败 code=${entryJo.optString("resultCode")}")
            return null
        }

        val entryList = entryJo.optJSONObject("data")?.optJSONArray("entryList")
        if (entryList == null) {
            Log.sesame("芝麻炼金⚗️[$action]入口列表结构未知，保留后续重试机会")
            return null
        }
        return entryList
    }

    private fun extractSesameFeedbackArray(root: JSONObject): JSONArray? =
        root.optJSONArray("creditFeedbackVOS")
            ?: root.optJSONObject("data")?.optJSONArray("creditFeedbackVOS")
            ?: root.optJSONObject("resData")?.optJSONArray("creditFeedbackVOS")

    private fun buildUnclaimedSesameFeedbackItems(root: JSONObject): List<SesameFeedbackItem> {
        val feedbackArray = extractSesameFeedbackArray(root) ?: return emptyList()
        val result = mutableListOf<SesameFeedbackItem>()
        for (i in 0 until feedbackArray.length()) {
            val item = feedbackArray.optJSONObject(i) ?: continue
            if ("UNCLAIMED" != item.optString("status")) {
                continue
            }
            result.add(
                SesameFeedbackItem(
                    cateId = item.optString("cateId"),
                    title = item.optString("title", "未知奖励"),
                    creditFeedbackId = item.optString("creditFeedbackId"),
                    potentialSize = item.optString("potentialSize", "0"),
                ),
            )
        }
        return result
    }

    private suspend fun queryUnclaimedSesameFeedbackItems(logPrefix: String): List<SesameFeedbackItem>? {
        val resp = AntSesameCreditRpcCall.queryCreditFeedback()
        val jo = JSONObject(resp)
        if (!ResChecker.checkRes(TAG, jo)) {
            Log.error(
                "$TAG.queryUnclaimedSesameFeedbackItems",
                "$logPrefix[查询未领取芝麻粒响应失败]#$jo",
            )
            return null
        }
        return buildUnclaimedSesameFeedbackItems(jo)
    }

    private suspend fun queryExplicitUnclaimedSesameFeedback(logPrefix: String): JSONObject? {
        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return null
        var failed = true
        var raw = ""
        try {
            raw = AntSesameCreditRpcCall.queryCreditFeedback()
            val response = JSONObject(raw)
            if (!ResChecker.checkRes(TAG, response)) {
                Log.error(TAG, "$logPrefix[查询未领取芝麻粒失败] raw=$raw")
                return null
            }
            val feedbackArray = extractSesameFeedbackArray(response)
            if (feedbackArray == null) {
                Log.error(TAG, "$logPrefix[查询缺少creditFeedbackVOS，停止本次收取] raw=$raw")
                return null
            }
            for (index in 0 until feedbackArray.length()) {
                val item = feedbackArray.optJSONObject(index)
                if (item == null || item.optString("status").isBlank() ||
                    (item.optString("status") == "UNCLAIMED" && item.optString("creditFeedbackId").isBlank())
                ) {
                    Log.error(TAG, "$logPrefix[反馈项结构无效，停止本次收取] raw=$raw")
                    return null
                }
            }
            failed = false
            return response
        } catch (t: Exception) {
            if (t is CancellationException || t is InterruptedException) {
                failed = false
                throw t
            }
            Log.printStackTrace(TAG, "$logPrefix[查询未领取芝麻粒异常] raw=$raw", t)
            return null
        } finally {
            if (failed && !ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                TaskExecutionReport.current()?.recordFlow(
                    TaskFlowExecutionState(), getName(), "芝麻粒查询",
                    TaskFlowRunResult(false, false, false, 1, actionAttempted = true, failureCount = 1),
                )
            }
        }
    }

    private suspend fun collectSesameFeedbackItems(
        feedbackItems: List<SesameFeedbackItem>,
        preferOneClick: Boolean,
        logPrefix: String,
    ): Int? {
        val blacklist = TaskBlacklist.getBlacklist(getName())
        val items = feedbackItems.filterNot { "feedback:${it.creditFeedbackId}" in blacklist }
        if (items.isEmpty()) {
            return 0
        }
        val antFarm = Model.getModel(AntFarm::class.java)
        if (antFarm != null && antFarm.pendingZhimaPigeonRewardFeedbackId()?.isBlank() == true) {
            val pigeonReward = items.firstOrNull { it.cateId == zhimaPigeonFeedbackCategory }
            if (pigeonReward != null && !antFarm.bindZhimaPigeonRewardFeedbackId(pigeonReward.creditFeedbackId)) {
                Log.error(TAG, "$logPrefix[无法绑定大表鸽待收反馈，保留该反馈并继续收取其他反馈]")
                return collectSesameFeedbackItems(
                    items.filter { it.cateId != zhimaPigeonFeedbackCategory },
                    preferOneClick = false,
                    logPrefix = logPrefix,
                )
            }
        }
        var collectedCount = 0
        val identity = io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit.captureIdentity()

        if (preferOneClick && items.size == feedbackItems.size &&
            "collectAllCreditFeedback" !in blacklist && blacklist.none { it.startsWith("feedback:") }
        ) {
            val raw = try {
                AntSesameCreditRpcCall.collectAllCreditFeedback()
            } catch (t: Exception) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "$logPrefix[一键收取调用异常]", t)
                ""
            }
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return 0
            val received = AntSesameCreditRpcCall.isRpcSuccess(raw)
            val remaining = queryExplicitUnclaimedSesameFeedback("$logPrefix[一键领取后回查]")
                ?.let(::buildUnclaimedSesameFeedbackItems)
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return 0
            val confirmed = if (remaining == null) emptyList() else items.filter { item ->
                remaining.none { it.creditFeedbackId == item.creditFeedbackId }
            }
            if (!received || remaining == null || confirmed.size != items.size) {
                Log.error(
                    TAG,
                    "$logPrefix[一键收取失败] taskId=collectAllCreditFeedback received=$received " +
                        "confirmed=${confirmed.size}/${items.size} querySucceeded=${remaining != null} raw=$raw",
                )
                AccountSessionCoordinator.withCurrentSession(identity) {
                    TaskBlacklist.addToBlacklist(getName(), "collectAllCreditFeedback", "一键收取芝麻粒")
                }
                TaskExecutionReport.current()?.recordFlow(
                    TaskFlowExecutionState(), getName(), "芝麻粒一键收取",
                    TaskFlowRunResult(false, confirmed.isNotEmpty(), false, 1, actionAttempted = true, failureCount = 1),
                )
            }
            if (remaining == null) return null
            if (received) {
                confirmed.forEach { item ->
                    Log.sesame("$logPrefix[${item.title}]#${item.potentialSize}粒(一键收取后已回查)")
                    collectedCount++
                }
            }
            // 批量失败不重放整批；仅对当前仍待领取的反馈执行原单项领取。
            val remainingCollected = collectSesameFeedbackItems(
                remaining.filter { remainingItem -> items.any { it.creditFeedbackId == remainingItem.creditFeedbackId } },
                preferOneClick = false,
                logPrefix = logPrefix,
            ) ?: return null
            return collectedCount + remainingCollected
        }

        var currentItems = items
        for (item in items) {
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return collectedCount
            if (currentItems.none { it.creditFeedbackId == item.creditFeedbackId }) continue
            if (item.creditFeedbackId.isEmpty()) {
                continue
            }
            val raw = try {
                AntSesameCreditRpcCall.collectCreditFeedback(item.creditFeedbackId)
            } catch (t: Exception) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "$logPrefix[${item.title}]领取调用异常 taskId=${item.creditFeedbackId}", t)
                ""
            }
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return collectedCount
            val received = AntSesameCreditRpcCall.isRpcSuccess(raw)
            val remaining = queryExplicitUnclaimedSesameFeedback("$logPrefix[单项领取后回查]")
                ?.let(::buildUnclaimedSesameFeedbackItems)
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return collectedCount
            val confirmed = remaining?.none { it.creditFeedbackId == item.creditFeedbackId } == true
            if (!received || !confirmed) {
                Log.error(
                    TAG,
                    "$logPrefix[${item.title}]领取失败 taskId=${item.creditFeedbackId} " +
                        "received=$received confirmed=$confirmed raw=$raw",
                )
                AccountSessionCoordinator.withCurrentSession(identity) {
                    TaskBlacklist.addToBlacklist(getName(), "feedback:${item.creditFeedbackId}", item.title)
                }
                TaskExecutionReport.current()?.recordFlow(
                    TaskFlowExecutionState(), getName(), "芝麻粒单项收取",
                    TaskFlowRunResult(false, confirmed, false, 1, actionAttempted = true, failureCount = 1),
                )
            } else {
                Log.sesame("$logPrefix[${item.title}]#${item.potentialSize}粒")
                collectedCount++
            }
            currentItems = remaining ?: return null
        }
        return collectedCount
    }

    /**
     * 领取已由庄园确认遣返的大表鸽奖励。
     * 该专项只处理账号私有待收记录绑定的反馈，不扩大为一键收取。
     */
    internal suspend fun collectPendingZhimaPigeonReward(antFarm: AntFarm): Boolean {
        if (!antFarm.hasPendingZhimaPigeonRewardReceipt() || ApplicationHookConstants.isOffline()) {
            return false
        }

        try {
            if (!antFarm.confirmZhimaPigeonDeparture()) return false
            val pendingFeedbackId = antFarm.pendingZhimaPigeonRewardFeedbackId() ?: return false
            val blacklist = TaskBlacklist.getBlacklist(getName())
            if ("feedback:$pendingFeedbackId" in blacklist) return false
            val unclaimedItems = queryExplicitUnclaimedSesameFeedback("芝麻大表鸽🤖")
                ?.let(::buildUnclaimedSesameFeedbackItems) ?: return false
            val target = if (pendingFeedbackId.isBlank()) {
                unclaimedItems.firstOrNull { it.cateId == zhimaPigeonFeedbackCategory }
                    ?: run {
                        Log.sesame("芝麻大表鸽🤖[已确认不在场，且当前没有对应待收反馈，解除无ID记录阻塞]")
                        return antFarm.confirmZhimaPigeonRewardReceipt(rewardReceived = false)
                    }
            } else {
                unclaimedItems.firstOrNull { it.creditFeedbackId == pendingFeedbackId }
                    ?: run {
                        val confirmed = antFarm.confirmZhimaPigeonRewardReceipt()
                        if (!confirmed) {
                            Log.error(TAG, "芝麻大表鸽🤖[反馈已不存在但完成态写入失败，保留后续复核]")
                        }
                        return confirmed
                    }
            }

            val creditFeedbackId = target.creditFeedbackId.trim()
            if (creditFeedbackId.isBlank()) {
                Log.error(TAG, "芝麻大表鸽🤖[待收反馈缺少creditFeedbackId，保留后续重试]")
                return false
            }
            if (pendingFeedbackId.isBlank() && !antFarm.bindZhimaPigeonRewardFeedbackId(creditFeedbackId)) {
                Log.error(TAG, "芝麻大表鸽🤖[无法绑定待收反馈，保留后续重试]")
                return false
            }

            val key = "feedback:$creditFeedbackId"
            if (key in blacklist) return false
            val identity = io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit.captureIdentity()
            val raw = try {
                AntSesameCreditRpcCall.collectCreditFeedback(creditFeedbackId)
            } catch (t: Exception) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "芝麻大表鸽🤖[领取反馈调用失败] taskId=$creditFeedbackId", t)
                ""
            }
            if (ApplicationHookConstants.isOffline()) return false
            val received = raw.isNotBlank() && AntSesameCreditRpcCall.isRpcSuccess(raw)
            val remainingItems = queryExplicitUnclaimedSesameFeedback("芝麻大表鸽🤖[复核]")
                ?.let(::buildUnclaimedSesameFeedbackItems)
            val confirmed = remainingItems?.none { it.creditFeedbackId == creditFeedbackId } == true
            if (!received || !confirmed) {
                Log.error(TAG, "芝麻大表鸽🤖[领取失败或本轮回查未确认] taskId=$creditFeedbackId raw=$raw")
                AccountSessionCoordinator.withCurrentSession(identity) {
                    TaskBlacklist.addToBlacklist(getName(), key, target.title)
                }
                TaskExecutionReport.current()?.recordFlow(
                    TaskFlowExecutionState(), getName(), "芝麻大表鸽领取",
                    io.github.aoguai.sesameag.task.common.TaskFlowRunResult(false, confirmed, false, 1, failureCount = 1),
                )
            }
            if (confirmed) {
                if (antFarm.confirmZhimaPigeonRewardReceipt()) {
                    Log.sesame("芝麻大表鸽🤖[${target.potentialSize}粒芝麻粒已收取]")
                    return true
                } else {
                    Log.error(TAG, "芝麻大表鸽🤖[反馈已收取但完成态写入失败，保留后续复核]")
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace("$TAG.collectPendingZhimaPigeonReward", t)
        }
        return false
    }

    /**
     * 芝麻粒收取
     * @param withOneClick 启用一键收取
     */
    internal suspend fun collectSesame(withOneClick: Boolean): Unit =
        CoroutineUtils.run {
            if (sesameTask?.value != true && hasFlagToday(StatusFlags.FLAG_SESAME_COLLECT_DONE)) {
                Log.sesame("⏭️ 今天已处理过芝麻粒领取，跳过执行")
                return@run
            }
            var flagState = Status.TodayFlagState.RETRY_LATER
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return@run
            try {
                val attemptedIds = mutableSetOf<String>()
                var preferOneClick = withOneClick
                val box = handlePointTreasureBox("芝麻信用💳")
                if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return@run
                var response = queryExplicitUnclaimedSesameFeedback("芝麻信用💳") ?: return@run
                var items = buildUnclaimedSesameFeedbackItems(response)
                while (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                    if (items.isEmpty()) {
                        if (box?.opt("hasBox") == false) {
                            flagState = if (attemptedIds.isEmpty()) Status.TodayFlagState.NO_MORE_ACTION_TODAY
                                else Status.TodayFlagState.DONE
                        } else if (box == null) {
                            Log.sesame("芝麻信用💳[积分宝箱状态未确认] 保留后续重试机会")
                        }
                        return@run
                    }
                    val blacklist = TaskBlacklist.getBlacklist(getName())
                    val actionable = items.filter {
                        it.creditFeedbackId.isNotBlank() && it.creditFeedbackId !in attemptedIds &&
                            "feedback:${it.creditFeedbackId}" !in blacklist
                    }
                    if (actionable.isEmpty()) {
                        Log.sesame("芝麻信用💳[仍有${items.size}项未收取，当前无可执行项，结束本轮]")
                        return@run
                    }
                    attemptedIds.addAll(actionable.map { it.creditFeedbackId })
                    collectSesameFeedbackItems(
                        actionable, preferOneClick && response.opt("showCollectAll") == true, "芝麻信用💳",
                    ) ?: return@run
                    preferOneClick = false
                    if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return@run
                    response = queryExplicitUnclaimedSesameFeedback("芝麻信用💳[复核]") ?: return@run
                    items = buildUnclaimedSesameFeedbackItems(response)
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                flagState = Status.TodayFlagState.RETRY_LATER
                TaskExecutionReport.current()?.recordException()
                Log.printStackTrace("$TAG.collectSesame", t)
            } finally {
                // 连续产出和后续时段尚未结束时，当前反馈收空不代表全天领取完成。
                val farm = Model.getModel(AntFarm::class.java)
                if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted ||
                    sesameTask?.value == true ||
                    (sesameAlchemy?.value == true &&
                        (!hasFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_TASKS_DONE) ||
                            !hasFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_NEXT_DAY_AWARD))) ||
                    farm?.hasPendingZhimaPigeonRewardReceipt() == true
                ) {
                    flagState = Status.TodayFlagState.RETRY_LATER
                }
                if (flagState != Status.TodayFlagState.RETRY_LATER && sesameAlchemy?.value == true) {
                    try {
                        val response = JSONObject(AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryTimeLimitedTask())
                        val data = response.optJSONObject("data")
                        if (!ResChecker.checkRes(TAG, response) || data == null) {
                            Log.error(TAG, "芝麻领取收尾时段回查失败 raw=$response")
                            flagState = Status.TodayFlagState.RETRY_LATER
                        } else if (data.optJSONObject("timeLimitedTaskVO")?.opt("tomorrow") != true) {
                            flagState = Status.TodayFlagState.RETRY_LATER
                        }
                        if (flagState != Status.TodayFlagState.RETRY_LATER) {
                            val home = querySesameAlchemyHomeData("领取收尾炼金额度回查")
                            if (home == null || home.optInt("freeAlchemyNum", -1) != 0 ||
                                (sesameAlchemyConsume?.value == true && !home.optBoolean("capReached", false))
                            ) flagState = Status.TodayFlagState.RETRY_LATER
                        }
                    } catch (t: Throwable) {
                        flagState = Status.TodayFlagState.RETRY_LATER
                        Log.printStackTrace("$TAG.collectSesame.timeLimited", t)
                    }
                }
                setFlagToday(StatusFlags.FLAG_SESAME_COLLECT_DONE, flagState)
            }
        }

    /** 返回已确认的宝箱状态；冷却仍会产奖，不能当作全天领取完成。 */
    private suspend fun handlePointTreasureBox(source: String): JSONObject? {
        if (ApplicationHookConstants.isOffline()) {
            return null
        }
        try {
            val queryJo = JSONObject(AntSesameCreditRpcCall.queryPointTreasureBox())
            if (!ResChecker.checkRes(TAG, queryJo)) {
                RpcOfflineRisk.enterOfflineIfNeeded("$TAG.treasureBox.query", queryJo)
                return null
            }
            val data = queryJo.optJSONObject("data") ?: return null
            if (!data.optBoolean("hasBox", false) || "WAIT_CLAIM" != data.optString("status")) {
                return data
            }
            val openJo = JSONObject(AntSesameCreditRpcCall.openPointTreasureBox())
            if (!ResChecker.checkRes(TAG, openJo)) {
                RpcOfflineRisk.enterOfflineIfNeeded("$TAG.treasureBox.open", openJo)
                Log.error("$TAG.handlePointTreasureBox", "开启积分宝箱失败:$openJo")
                return null
            }
            val reward = openJo.optJSONObject("data")?.optInt("rewardAmount", 0) ?: 0
            Log.sesame("$source[开启积分宝箱]#获得${reward}粒")

            val refreshedJo = JSONObject(AntSesameCreditRpcCall.queryPointTreasureBox())
            if (!ResChecker.checkRes(TAG, refreshedJo)) {
                RpcOfflineRisk.enterOfflineIfNeeded("$TAG.treasureBox.recheck", refreshedJo)
                return null
            }
            val refreshedData = refreshedJo.optJSONObject("data") ?: return null
            if (refreshedData.optBoolean("hasBox", false) &&
                refreshedData.optString("status") == "WAIT_CLAIM"
            ) {
                Log.error("$TAG.handlePointTreasureBox", "开启积分宝箱后仍为WAIT_CLAIM，停止重复提交:$refreshedJo")
                return null
            }
            return refreshedData
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.handlePointTreasureBox", t)
            return null
        }
    }

    /**
     * 芝麻炼金
     */
    internal suspend fun doSesameAlchemy(plan: AntSesameCreditWorkflowPlan): Unit =
        CoroutineUtils.run {
            try {
                Log.sesame("开始执行芝麻炼金⚗️")

                // ================= Step 1: 自动签到 & 时段奖励 =================
                executeSesameCheckInScene(
                    sceneCode = "alchemy",
                    logPrefix = "芝麻炼金⚗️[每日签到]",
                ) {
                    AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryCheckIn("alchemy")
                }

                // 1. 查询时段任务
                val queryRespStr = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryTimeLimitedTask()
                Log.sesame("芝麻炼金⚗️[检查时段奖励]")

                val queryResp = JSONObject(queryRespStr)
                val queryData = queryResp.optJSONObject("data")
                if (!ResChecker.checkRes(TAG, "查询时段任务失败:", queryResp) ||
                    !ResChecker.checkRes(
                        TAG,
                        queryResp,
                    ) || queryData == null
                ) {
                    Log.error(
                        TAG,
                        "芝麻炼金⚗️[检查时段奖励错误] alchemyQueryTimeLimitedTask raw=$queryResp",
                    )
                } else {
                    val timeLimitedTaskVO = queryData.optJSONObject("timeLimitedTaskVO")
                    if (timeLimitedTaskVO == null) {
                        Log.sesame("芝麻炼金⚗️[当前没有时段奖励任务]")
                    } else {
                        // 2. 获取任务信息
                        val taskName = timeLimitedTaskVO.optString("longTitle", "未知任务")
                        val templateId = timeLimitedTaskVO.getString("templateId") // 动态获取
                        val state = timeLimitedTaskVO.optInt("state", 0) // 1: 可领取, 2: 未到时间
                        val tomorrow = timeLimitedTaskVO.optBoolean("tomorrow", false)
                        val rewardAmount = timeLimitedTaskVO.optInt("rewardAmount", 0)

                        Log.sesame("芝麻炼金⚗️[任务检查] 任务=$taskName 状态=$state 奖励=$rewardAmount 明天=$tomorrow")

                        // 3. 如果是明天任务，跳过时段奖励，但继续处理任务列表
                        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                        val startHour = timeLimitedTaskVO.optInt("startHour", -1)
                        val endHour = timeLimitedTaskVO.optInt("endHour", -1)
                        val inWindow = startHour < 0 || endHour <= startHour || hour in startHour until endHour
                        if (tomorrow) {
                            Log.sesame("芝麻炼金⚗️[任务跳过] 任务=$taskName 是明天的奖励")
                        } else if (state == 1 && inWindow && templateId.isNotBlank()) {
                            Log.sesame("芝麻炼金⚗️[开始领取任务奖励] 任务=$taskName")

                            val collectRespStr = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyCompleteTimeLimitedTask(templateId)
                            val collectResp = JSONObject(collectRespStr)

                            if (!ResChecker.checkRes(
                                    TAG,
                                    collectResp,
                                ) || collectResp.optJSONObject("data") == null
                            ) {
                                Log.error(TAG, "领取任务奖励失败 raw=$collectResp")
                            } else {
                                val data = collectResp.getJSONObject("data")
                                val zmlNum = data.optInt("zmlNum", 0)
                                val toast = data.optString("toast", "")
                                val verifyRaw = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryTimeLimitedTask()
                                val verify = JSONObject(verifyRaw)
                                val nextTask = verify.optJSONObject("data")?.optJSONObject("timeLimitedTaskVO")
                                if (ResChecker.checkRes(TAG, verify) && verify.optJSONObject("data") != null &&
                                    (nextTask == null || nextTask.optString("templateId") != templateId || nextTask.optInt("state") != 1)
                                ) {
                                    Log.sesame("芝麻炼金⚗️[时段奖励已确认] 获得芝麻粒=$zmlNum 提示=$toast")
                                } else {
                                    Log.error(TAG, "芝麻炼金时段奖励回查未确认 raw=$verifyRaw")
                                }
                            }
                        } else { // 其他状态
                            Log.sesame("芝麻炼金⚗️[当前不可领取] 任务=$taskName")
                        }
                    }
                }

                // ================= Step 3: 自动做任务 =================
                plan.alchemyTasksComplete = processAlchemyTaskListsUntilStable(plan.alchemyExecutionState)

                // 待收反馈在信用、炼金及关联任务汇合后统一领取，再进入消费阶段。
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace("$TAG.doSesameAlchemy", t)
            }
        }

    internal suspend fun finishSesameAlchemy(plan: AntSesameCreditWorkflowPlan) {
        if (ApplicationHookConstants.isOffline()) return
        val executionState = plan.alchemyExecutionState
        var pending = queryExplicitUnclaimedSesameFeedback("芝麻炼金[消费前反馈回查]")
            ?.let(::buildUnclaimedSesameFeedbackItems) ?: return
        if (pending.isNotEmpty()) {
            collectSesame(collectSesameWithOneClick?.value == true || sesameAlchemy?.value == true)
            pending = queryExplicitUnclaimedSesameFeedback("芝麻炼金[消费前领取确认]")
                ?.let(::buildUnclaimedSesameFeedbackItems) ?: return
        }
        // 大表鸽反馈由独立待收链确认，不阻塞使用首页已确认的余额和次数。
        if (pending.any { it.cateId != zhimaPigeonFeedbackCategory }) {
            Log.sesame("芝麻炼金[仍有待收反馈，等待领取确认后继续]")
            return
        }
        val withdrawState = SesameAlchemyWithdrawState()
        var tasksComplete = plan.alchemyTasksComplete
        val advanced = runSesameAlchemyCycles(withdrawState, executionState, allowPaidAlchemy = sesameAlchemyConsume?.value == true)
        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted || withdrawState.confirmationPending) return
        if (advanced) tasksComplete = processAlchemyTaskListsUntilStable(executionState)
        if (tasksComplete && !ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
            setFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_TASKS_DONE)
        }
    }

    private suspend fun runSesameAlchemyCycles(
        withdrawState: SesameAlchemyWithdrawState,
        executionState: TaskFlowExecutionState,
        allowPaidAlchemy: Boolean,
    ): Boolean {
        var advanced = false
        if ("alchemyExecute" in TaskBlacklist.getBlacklist(getName())) return advanced
        val store = UserDataStoreManager.getCurrentInstance() ?: return advanced
        val epoch = AccountSessionCoordinator.currentSessionEpoch()
        val identity = io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit.captureIdentity()
        var data = querySesameAlchemyHomeData("炼金首页查询") ?: run {
            if (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                TaskExecutionReport.current()?.recordFlow(
                    executionState, getName(), "炼金首页查询",
                    TaskFlowRunResult(false, false, false, 1, actionAttempted = false, failureCount = 1),
                )
            }
            return advanced
        }
        if (AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current) return advanced
        var levelFull = data.optBoolean("levelFull", false)
        while (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
            if (AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current) return advanced
            if (levelFull || data.optString("roundStatus") == "WAIT_WITHDRAW") {
                withdrawState.confirmationPending = true
                if (!claimSesameAlchemyFullLevelRedPacket(withdrawState)) {
                    Log.sesame("芝麻炼金⚗️[满级提现处理未确认] 停止本轮炼金，保留后续自然调度")
                    return advanced
                }

                data = querySesameAlchemyHomeData("满级红包领取后炼金首页回查") ?: return advanced
                if (AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current) return advanced
                if (data.optString("roundStatus") == "WAIT_WITHDRAW" || data.optBoolean("levelFull", false)) {
                    Log.sesame("芝麻炼金⚗️[满级红包领取后尚未进入下一轮] 停止本轮炼金，保留后续自然调度")
                    return advanced
                }
                // 提现资格及首页均已确认，下一轮满级时才允许再次提交提现。
                advanced = true
                withdrawState.submitted = false
                withdrawState.confirmationPending = false
                levelFull = false
            }
            val freeAlchemyNum = data.optInt("freeAlchemyNum", -1)
            if (freeAlchemyNum < 0) {
                TaskExecutionReport.current()?.recordException()
                Log.error(TAG, "芝麻炼金[免费次数不明，停止本轮消费]")
                return advanced
            }
            val cost = data.optInt("alchemyCostZml", -1)
            val zmlBalance = data.optLong("zmlBalance", -1L)
            val capReached = data.optBoolean("capReached", false)
            if (freeAlchemyNum <= 0 && (!allowPaidAlchemy || capReached ||
                    data.optInt("alchemyNum", 0) <= 0 || cost <= 0 || zmlBalance < cost)
            ) break
            if (AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current) return advanced
            val recovery = restoreSesameAlchemyStaminaIfNeeded(data, executionState)
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted ||
                AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current
            ) return advanced
            when (recovery) {
                SesameAlchemyBottleUseResult.USED -> {
                    val home = querySesameAlchemyHomeData("精力瓶使用后精力回查")
                    if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted ||
                        AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current
                    ) return advanced
                    val restored = home != null && !home.optBoolean("staminaExhausted") &&
                        (if (data.optString("staminaVersion") == "V2") home.optString("staminaStatus") == "ACCELERATED"
                         else home.optInt("staminaCurrent", -1) > 0)
                    if (home == null || !restored) {
                        Log.error(TAG, "芝麻炼金[库存已减少，未确认精力恢复，停止本轮消费]")
                        TaskExecutionReport.current()?.recordFlow(
                            executionState, getName(), "精力恢复",
                            TaskFlowRunResult(false, false, true, 1, actionAttempted = true, failureCount = 1),
                        )
                        return advanced
                    }
                    Log.sesame("芝麻炼金⚗️[精力瓶已消耗，精力已恢复]")
                    data = home
                    advanced = true
                    levelFull = data.optBoolean("levelFull")
                    continue
                }
                SesameAlchemyBottleUseResult.FAILED, SesameAlchemyBottleUseResult.REJECTED,
                SesameAlchemyBottleUseResult.UNCONFIRMED -> {
                    val submitted = recovery != SesameAlchemyBottleUseResult.FAILED
                    if (recovery == SesameAlchemyBottleUseResult.UNCONFIRMED) {
                        Log.error(TAG, "芝麻炼金[精力瓶使用结果不明，停止本轮消费]")
                    } else if (!submitted) {
                        Log.error(TAG, "芝麻炼金[精力恢复失败，停止本轮消费]")
                    }
                    TaskExecutionReport.current()?.recordFlow(
                        executionState, getName(), "精力恢复",
                        TaskFlowRunResult(false, false, true, 1, actionAttempted = submitted, failureCount = 1),
                    )
                    return advanced
                }
                SesameAlchemyBottleUseResult.NOT_FOUND -> {
                    if (data.optBoolean("hasBottleQuota")) {
                        val refreshed = querySesameAlchemyHomeData("精力瓶任务后额度回查") ?: run {
                            if (!ApplicationHookConstants.isOffline()) TaskExecutionReport.current()?.recordException()
                            return advanced
                        }
                        if (refreshed.optBoolean("levelFull") || refreshed.optString("roundStatus") == "WAIT_WITHDRAW" ||
                            refreshed.optInt("freeAlchemyNum", -1) != freeAlchemyNum ||
                            refreshed.optInt("alchemyNum", -1) != data.optInt("alchemyNum", -1) ||
                            refreshed.optInt("alchemyCostZml", -1) != cost || refreshed.optLong("zmlBalance", -1L) != zmlBalance ||
                            refreshed.optBoolean("capReached") != capReached ||
                            refreshed.opt("staminaExhausted") != data.opt("staminaExhausted") ||
                            refreshed.opt("staminaStatus") != data.opt("staminaStatus") ||
                            refreshed.opt("staminaCurrent") != data.opt("staminaCurrent") ||
                            refreshed.opt("staminaVersion") != data.opt("staminaVersion")
                        ) {
                            Log.sesame("芝麻炼金[精力瓶任务后消费条件变化，停止本轮消费]")
                            return advanced
                        }
                        data = refreshed
                    }
                }
                SesameAlchemyBottleUseResult.NOT_NEEDED -> Unit
            }
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted ||
                AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current
            ) return advanced
            var failed = true
            var stopToday = false
            try {
                val alchemyRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyExecute()
                val alchemyJo = parseSesameAlchemyRpcResponse(alchemyRes, "炼金") ?: return advanced
                if (AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current) return advanced
                if (isSesameAlchemyCapReached(alchemyJo) && freeAlchemyNum <= 0) {
                    failed = false
                    break
                }
                val alData = alchemyJo.optJSONObject("data")
                val accepted = ResChecker.checkRes(TAG, alchemyJo)
                val rejected = alData != null && !alData.isNull("failErrorCode") && alData.optString("failErrorCode").isNotBlank()
                if (!accepted || alData?.opt("success") == false || rejected) {
                    val code = alData?.optString("failErrorCode").orEmpty().ifBlank {
                        alchemyJo.optString("errorCode").ifBlank { alchemyJo.optString("resultCode") }
                    }
                    // 引导拒绝是本次失败，不重放消费，也不替后续独立的任务和精力恢复决定全天资格。
                    val error = if (accepted) alData else alchemyJo
                    stopToday = code != "ALCHEMY_BLOCK_OUTTAG_GUIDE" &&
                        (explicitSesameTaskRetryable(error) == false ||
                            classifySesameTaskFailure(code, error) == TaskRpcFailureType.NON_RETRYABLE_INVALID)
                    Log.error(TAG, "芝麻炼金失败 failErrorCode=$code")
                    return advanced
                }
                if (alData == null) {
                    Log.error(TAG, "芝麻炼金失败，响应缺少data")
                    return advanced
                }
                val refreshed = querySesameAlchemyHomeData("炼金后首页回查") ?: return advanced
                if (AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) !is AccountSessionCheck.Current) return advanced
                val countUsed = listOf("freeAlchemyNum", "alchemyNum").any {
                    val remaining = refreshed.optInt(it, -1)
                    remaining >= 0 && remaining < data.optInt(it, -1)
                }
                val progressed = listOf("finishAlchemyCount", "goldBalance", "currentLevel", "alchemyProgress").any {
                    refreshed.optDouble(it) > data.optDouble(it)
                } || (countUsed && alData.optInt("goldNum") > 0) ||
                    alData.optBoolean("levelFull") || refreshed.optBoolean("levelFull")
                if (!progressed) {
                    stopToday = true
                    val stateFields = listOf(
                        "freeAlchemyNum", "alchemyNum", "finishAlchemyCount", "goldBalance", "zmlBalance",
                        "currentLevel", "alchemyProgress", "staminaCurrent", "staminaStatus", "staminaExhausted",
                    )
                    Log.error(
                        TAG,
                        "芝麻炼金失败，请求已接受但首页未确认推进 " +
                            "before=${stateFields.associateWith { data.opt(it) }} " +
                            "after=${stateFields.associateWith { refreshed.opt(it) }}",
                    )
                    return advanced
                }
                advanced = true
                failed = false
                Log.sesame("芝麻炼金[炼金已确认]#获得${alData.optInt("goldNum")}金 | 芝麻粒余额${refreshed.optLong("zmlBalance", -1L)}")
                data = refreshed
                levelFull = alData.optBoolean("levelFull", false) || data.optBoolean("levelFull", false)
            } catch (t: Exception) {
                if (t is CancellationException || t is InterruptedException) {
                    failed = false
                    throw t
                }
                Log.printStackTrace(TAG, "芝麻炼金调用或回查异常，停止本次消费", t)
                return advanced
            } finally {
                if (failed && !ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted &&
                    AccountSessionCoordinator.checkCurrentSession(store.uid, epoch) is AccountSessionCheck.Current
                ) {
                    if (stopToday) {
                        AccountSessionCoordinator.withCurrentSession(identity) {
                            TaskBlacklist.addToBlacklist(getName(), "alchemyExecute", "芝麻炼金")
                        }
                    }
                    TaskExecutionReport.current()?.recordFlow(
                        executionState, getName(), "芝麻炼金",
                        TaskFlowRunResult(false, false, false, 1, actionAttempted = true, failureCount = 1),
                    )
                }
            }
        }
        return advanced
    }

    private suspend fun querySesameAlchemyHomeData(action: String): JSONObject? {
        val homeRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryHome()
        val homeJo = parseSesameAlchemyRpcResponse(homeRes, action) ?: return null
        val data = homeJo.optJSONObject("data")
        if (!ResChecker.checkRes(TAG, homeJo) || data?.opt("success") == false) {
            Log.error(TAG, "芝麻炼金⚗️[$action]失败 code=${data?.optString("failErrorCode") ?: homeJo.optString("resultCode")}")
            return null
        }
        return data ?: run {
            Log.error(TAG, "芝麻炼金⚗️[$action]缺少data")
            null
        }
    }

    private data class SesameAlchemyWithdrawState(
        var submitted: Boolean = false,
        var confirmationPending: Boolean = false,
    )

    private enum class SesameAlchemyBottleUseResult {
        NOT_NEEDED,
        USED,
        NOT_FOUND,
        FAILED,
        REJECTED,
        UNCONFIRMED,
    }

    private fun parseSesameAlchemyRpcResponse(
        rawResponse: String,
        action: String,
    ): JSONObject? =
        runCatching { JSONObject(rawResponse) }
            .onFailure { error -> Log.error(TAG, "芝麻炼金⚗️[$action]响应解析失败: ${error.javaClass.simpleName}") }
            .getOrNull()

    private suspend fun claimSesameAlchemyFullLevelRedPacket(state: SesameAlchemyWithdrawState): Boolean {
        if (state.submitted) {
            return false
        }

        val preConsultRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyWithdrawPreConsult()
        val preConsultJo = parseSesameAlchemyRpcResponse(preConsultRes, "满级红包资格查询") ?: return false
        if (!ResChecker.checkRes(TAG, preConsultJo)) {
            Log.error(TAG, "芝麻炼金⚗️[满级红包资格查询失败] raw=$preConsultRes")
            return false
        }

        val preConsultData = preConsultJo.optJSONObject("data")
        if (preConsultData == null) {
            Log.error(TAG, "芝麻炼金⚗️[满级红包资格查询缺少data] raw=$preConsultRes")
            return false
        }
        if (!preConsultData.optBoolean("withdrawable", false)) {
            Log.sesame("芝麻炼金⚗️[满级红包当前不可领取]")
            return false
        }

        // 在提交前锁定本轮，避免成功响应的回查异常触发重复提现。
        state.submitted = true
        val withdrawRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyWithdraw()
        val withdrawJo = parseSesameAlchemyRpcResponse(withdrawRes, "满级红包领取") ?: return false
        if (!ResChecker.checkRes(TAG, withdrawJo)) {
            Log.error(TAG, "芝麻炼金⚗️[满级红包领取失败] raw=$withdrawRes")
            return false
        }

        val amount =
            withdrawJo
                .optJSONObject("data")
                ?.let { data -> data.optString("amount").ifBlank { data.optString("withdrawAmount") } }
                .orEmpty()
        Log.sesame("芝麻炼金⚗️[满级红包领取请求已接受]${amount.ifBlank { "服务端未返回金额" }}，等待资格回查")

        val verifyRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyWithdrawPreConsult()
        val verifyJo = parseSesameAlchemyRpcResponse(verifyRes, "满级红包领取后回查") ?: return false
        val verifyData = verifyJo.optJSONObject("data")
        return when {
            ResChecker.checkRes(TAG, verifyJo) && verifyData != null && !verifyData.optBoolean("withdrawable", false) -> {
                Log.sesame("芝麻炼金⚗️[满级红包领取已确认]")
                true
            }

            isSesameAlchemyWithdrawUnavailable(verifyJo) -> {
                Log.sesame("芝麻炼金⚗️[满级红包领取已确认]#资格已关闭")
                true
            }

            else -> {
                Log.error(TAG, "芝麻炼金⚗️[满级红包领取后回查未确认] raw=$verifyRes")
                false
            }
        }
    }

    private fun isSesameAlchemyWithdrawUnavailable(response: JSONObject): Boolean {
        val code = response.optString("resultCode", response.optString("errorCode", ""))
        return code in setOf("NOT_REACH_MAX_LEVEL", "NOT_WITHDRAWABLE")
    }

    private suspend fun restoreSesameAlchemyStaminaIfNeeded(
        homeData: JSONObject,
        executionState: TaskFlowExecutionState,
    ): SesameAlchemyBottleUseResult {
        val exhausted = homeData.opt("staminaExhausted") as? Boolean
        val depletedByState = if (homeData.optString("staminaVersion") == "V2") {
            when (homeData.optString("staminaStatus")) {
                "EXHAUSTED" -> true
                "ACCELERATED" -> false
                else -> null
            }
        } else {
            homeData.optInt("staminaCurrent", -1).takeIf { it >= 0 }?.let { it == 0 }
        }
        val staminaDepleted = depletedByState ?: exhausted
        if (staminaDepleted == null || exhausted != null && exhausted != staminaDepleted) {
            Log.error(TAG, "芝麻炼金[精力状态缺失或冲突，停止本轮消费]")
            return SesameAlchemyBottleUseResult.FAILED
        }
        if (!staminaDepleted) return SesameAlchemyBottleUseResult.NOT_NEEDED

        val inventory = useAvailableSesameAlchemyBottle()
        if (inventory != SesameAlchemyBottleUseResult.NOT_FOUND) return inventory
        when (homeData.opt("hasBottleQuota")) {
            false -> return SesameAlchemyBottleUseResult.NOT_FOUND
            true -> Unit
            else -> {
                Log.error(TAG, "芝麻炼金[精力瓶领取配额不明]")
                return SesameAlchemyBottleUseResult.FAILED
            }
        }
        val adapter = SesameAlchemyTaskFlowAdapter(changeRewardType = "BOTTLE")
        val result = TaskFlowEngine(adapter, roundSleepMs = 850L, executionState = executionState).run()
        if (adapter.interrupted || result.interrupted || ApplicationHookConstants.isOffline() ||
            Thread.currentThread().isInterrupted
        ) return SesameAlchemyBottleUseResult.FAILED
        // 任务回查缺项不能否定已入库的瓶子，也不能据此放行其他消费。
        val checked = if (result.rounds > 1 || result.actionAttempted || result.progressChanged) {
            useAvailableSesameAlchemyBottle()
        } else inventory
        if (checked == SesameAlchemyBottleUseResult.NOT_FOUND &&
            (result.stopped || result.failureCount > 0 || result.deferredUntil != null)
        ) return SesameAlchemyBottleUseResult.FAILED
        return checked
    }

    private suspend fun useAvailableSesameAlchemyBottle(): SesameAlchemyBottleUseResult {
        val itemsRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryAvailableItems()
        val itemsJo = parseSesameAlchemyRpcResponse(itemsRes, "精力瓶库存查询") ?: return SesameAlchemyBottleUseResult.FAILED
        if (!ResChecker.checkRes(TAG, itemsJo)) {
            Log.error(TAG, "芝麻炼金⚗️[精力瓶库存查询失败] code=${itemsJo.optString("resultCode")}")
            return SesameAlchemyBottleUseResult.FAILED
        }

        val items = itemsJo.optJSONObject("data")?.takeUnless { it.opt("success") == false }?.optJSONArray("items")
        if (items == null) {
            Log.error(TAG, "芝麻炼金⚗️[精力瓶库存查询缺少items]")
            return SesameAlchemyBottleUseResult.FAILED
        }
        var bottleId = ""
        var bottleCount = 0
        for (index in 0..<items.length()) {
            val item = items.optJSONObject(index) ?: return SesameAlchemyBottleUseResult.FAILED
            if (item.isNull("itemType") || item.optString("itemType").isBlank()) return SesameAlchemyBottleUseResult.FAILED
            if (item.optString("itemType") != "BOTTLE") continue
            bottleCount++
            val expired = item.optLong("expireTime", 0L).let { it > 0L && it <= System.currentTimeMillis() }
            if (expired) continue
            val id = item.optString("itemId")
            if (item.isNull("itemId") || id.isBlank()) return SesameAlchemyBottleUseResult.FAILED
            if (bottleId.isBlank()) bottleId = id
        }
        if (bottleId.isBlank()) {
            Log.sesame("芝麻炼金⚗️[当前无可用精力瓶]")
            return SesameAlchemyBottleUseResult.NOT_FOUND
        }

        Log.sesame("芝麻炼金⚗️[已确认库存中有可用精力瓶]")
        val useRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyUseItem(bottleId, "BOTTLE")
        val useJo = parseSesameAlchemyRpcResponse(useRes, "精力瓶使用") ?: return SesameAlchemyBottleUseResult.UNCONFIRMED
        if (!ResChecker.checkRes(TAG, useJo) || useJo.optJSONObject("data")?.opt("success") == false) {
            Log.error(TAG, "芝麻炼金⚗️[精力瓶使用失败] code=${useJo.optString("resultCode")}")
            return SesameAlchemyBottleUseResult.REJECTED
        }

        val verifyItemsRes = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryAvailableItems()
        val verifyItemsJo =
            parseSesameAlchemyRpcResponse(verifyItemsRes, "精力瓶使用后库存回查")
                ?: return SesameAlchemyBottleUseResult.UNCONFIRMED
        val verifyItems = verifyItemsJo.optJSONObject("data")?.takeUnless { it.opt("success") == false }?.optJSONArray("items")
        if (!ResChecker.checkRes(TAG, verifyItemsJo) || verifyItems == null) {
            Log.error(TAG, "芝麻炼金⚗️[精力瓶使用后库存回查失败] code=${verifyItemsJo.optString("resultCode")}")
            return SesameAlchemyBottleUseResult.UNCONFIRMED
        }
        var remaining = 0
        for (index in 0..<verifyItems.length()) {
            val item = verifyItems.optJSONObject(index) ?: return SesameAlchemyBottleUseResult.UNCONFIRMED
            if (item.isNull("itemType") || item.optString("itemType").isBlank()) return SesameAlchemyBottleUseResult.UNCONFIRMED
            if (item.optString("itemType") != "BOTTLE") continue
            val id = item.optString("itemId")
            if (item.isNull("itemId") || id.isBlank() || id == bottleId) return SesameAlchemyBottleUseResult.UNCONFIRMED
            remaining++
        }
        if (remaining != bottleCount - 1) return SesameAlchemyBottleUseResult.UNCONFIRMED
        return SesameAlchemyBottleUseResult.USED
    }

    internal suspend fun processAlchemyTaskListsUntilStable(executionState: TaskFlowExecutionState): Boolean {
        val adapter = SesameAlchemyTaskFlowAdapter()
        val result = TaskFlowEngine(adapter, roundSleepMs = 850L, executionState = executionState).run()
        if (adapter.interrupted || result.stopped || ApplicationHookConstants.isOffline()) {
            Log.sesame("芝麻炼金⚗️[任务流中断]#轮次=${result.rounds}")
        }
        if (adapter.submittedActionCount > 0) {
            Log.sesame("芝麻炼金⚗️[任务动作已提交]#本次${adapter.submittedActionCount}项，完成状态以列表回查为准")
        }
        return result.completed && !result.stopped && !result.interrupted && !adapter.interrupted &&
            (adapter.isFlowHandledToday() || adapter.confirmedTaskCount != null)
    }

    private inner class SesameAlchemyTaskFlowAdapter(private val changeRewardType: String = "") : TaskFlowAdapter {
        override val moduleName: String = sesameAlchemyTaskBlacklistModule
        override val flowName: String = if (changeRewardType == "BOTTLE") "芝麻炼金精力瓶任务" else "芝麻炼金任务"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun isSameTask(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            if (!super<TaskFlowAdapter>.isSameTask(previous, current)) return false
            val recordId = previous.raw?.optString("recordId").orEmpty()
            return recordId.isBlank() || current.raw?.optString("recordId") == recordId
        }

        override fun isPendingActionResolved(
            item: TaskFlowItem, action: TaskFlowAction, response: JSONObject, items: List<TaskFlowItem>,
            submitted: JSONObject?,
        ): Boolean? {
            if (action == TaskFlowAction.SIGNUP) {
                val record = joinedRecordIds[item.id] ?: return false
                return items.any {
                    it.id == item.id && it.type == item.type && it.sceneCode == item.sceneCode &&
                        it.raw?.optString("activityId") == item.raw?.optString("activityId") &&
                        it.raw?.optString("periodId") == item.raw?.optString("periodId") &&
                        it.raw?.optString("recordId") == record && it.raw?.optString("_sourceList") != "daily.waitJoinTaskVOS" &&
                        it.status in setOf("WAIT_COMPLETE", "COMPLETED")
                }
            }
            return resolveSesameRecordConfirmation("alchemy", item, action, items, submitted)
        }

        override fun isFlowHandledToday(): Boolean =
            changeRewardType.isBlank() && Status.hasFlagToday(StatusFlags.FLAG_SESAME_ALCHEMY_TASKS_DONE)

        var confirmedTaskCount: Int? = null
            private set

        override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
            confirmedTaskCount = snapshot.completedTasks
        }

        override fun isQueryComplete(response: JSONObject): Boolean {
            val data = response.optJSONObject("data") ?: return false
            val positions = data.optJSONObject("positionMapper") ?: return false
            val groups = data.optJSONObject("taskMapper") ?: return false
            val bottleGroup = positions.optString("popup_tilizhi")
            if (changeRewardType == "BOTTLE") {
                val group = groups.optJSONObject(bottleGroup) ?: return false
                if (bottleGroup.isBlank() || group.optJSONArray("toCompleteVOS") == null &&
                    group.optJSONArray("completeVOS") == null
                ) return false
            }
            return isQuerySuccess(response) &&
                (data.optJSONArray("toCompleteVOS") != null || data.optJSONObject("dailyTaskListVO") != null)
        }

        var submittedActionCount: Int = 0
            private set
        var interrupted: Boolean = false
            private set

        private val joinedRecordIds = mutableMapOf<String, String>()
        private val loggedSkipKeys = mutableSetOf<String>()

        override fun query(): JSONObject {
            val raw = AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryListV3()
            val response = JSONObject(raw)
            val payload = response.optJSONObject("resData") ?: response
            if (!isQuerySuccess(payload)) return payload
            val data = payload.optJSONObject("data") ?: return payload
            val positionsRaw = AntSesameCreditRpcCall.queryPositionTasks("popup_tilizhi,popup_baojika", "alchemy")
            val positionsResponse = JSONObject(positionsRaw)
            val positions = positionsResponse.optJSONObject("resData") ?: positionsResponse
            if (isQuerySuccess(positions)) {
                data.put("positionMapper", positions.optJSONObject("data")?.optJSONObject("positionMapper"))
                data.put("taskMapper", positions.optJSONObject("data")?.optJSONObject("taskMapper"))
            } else {
                if (isSesameTaskFlowInterrupted(positions) ||
                    io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit.isStopResponse(positions)
                ) return positions
                Log.error(TAG, "炼金弹窗任务查询失败 code=${positions.optString("resultCode")}")
            }
            return JSONObject(payload.toString()).put("_raw", raw)
        }

        override fun isQuerySuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) && response.optJSONObject("data")?.let { it.opt("success") != false } == true

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val payload = response.optJSONObject("resData") ?: response
            val data = payload.optJSONObject("data")
            if (data == null) {
                return emptyList()
            }
            val items = mutableListOf<TaskFlowItem>()
            val dailyTaskVO = data.optJSONObject("dailyTaskListVO")
            appendAlchemyTaskItems(items, data.optJSONArray("toCompleteVOS"), "toCompleteVOS")
            appendAlchemyTaskItems(items, dailyTaskVO?.optJSONArray("waitJoinTaskVOS"), "daily.waitJoinTaskVOS")
            appendAlchemyTaskItems(items, dailyTaskVO?.optJSONArray("waitCompleteTaskVOS"), "daily.waitCompleteTaskVOS")
            appendAlchemyTaskItems(items, data.optJSONArray("completeVOS"), "completeVOS")
            appendAlchemyTaskItems(items, dailyTaskVO?.optJSONArray("todayCompleteTaskVOS"), "daily.todayCompleteTaskVOS")
            val positions = data.optJSONObject("positionMapper")
            val groups = data.optJSONObject("taskMapper")
            val bottleGroup = positions?.optString("popup_tilizhi").orEmpty()
            positions?.keys()?.asSequence()?.map { positions.optString(it) }?.distinct()
                ?.sortedBy { it == bottleGroup }?.forEach { key ->
                    val group = groups?.optJSONObject(key) ?: return@forEach
                    val source = if (key == bottleGroup) "popup_tilizhi" else key
                    appendAlchemyTaskItems(items, group.optJSONArray("toCompleteVOS"), "position.$source.toCompleteVOS")
                    appendAlchemyTaskItems(items, group.optJSONArray("completeVOS"), "position.$source.completeVOS")
                }
            val pigeonTasks = items.filter { it.raw?.optString("templateId") == AntFarm.ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID }
            if (pigeonTasks.isNotEmpty() && pigeonTasks.all { mapPhase(it) == TaskFlowPhase.TERMINAL } && isQueryComplete(response) &&
                Model.getModel(AntFarm::class.java)?.hasPendingZhimaPigeonRewardReceipt() != true
            ) {
                if (!hasFlagToday(StatusFlags.FLAG_FARM_ZHIMA_PIGEON_HIRE_DONE)) {
                    Log.sesame("芝麻大表鸽🤖[炼金雇佣任务已确认完成；在场产出与奖励仍按实际状态处理]")
                }
                Status.setFlagToday(StatusFlags.FLAG_FARM_ZHIMA_PIGEON_HIRE_DONE)
            }
            // 同一活动已返回报名记录时，不再执行待报名列表中的副本。
            val joined = items.filter { !it.raw?.optString("recordId").isNullOrBlank() }
            return items.asReversed().filterNot { item ->
                item.status == "WAIT_JOIN" && joined.any {
                    it.id == item.id && it.type == item.type && it.sceneCode == item.sceneCode &&
                        it.raw?.optString("activityId") == item.raw?.optString("activityId") &&
                        it.raw?.optString("periodId") == item.raw?.optString("periodId")
                }
            }.distinctBy { blacklistKey(it, TaskFlowAction.COMPLETE) }.asReversed().filter { item ->
                // 列表中的精力瓶任务仍可能标为 ZML；同一记录只交给对应的奖励入口。
                val raw = item.raw ?: return@filter false
                val positionsForTask = raw.optJSONArray("taskDisplayPosition")
                val bottleTask = raw.optString("rewardType") == "BOTTLE" ||
                    raw.optString("_sourceList").startsWith("position.popup_tilizhi.") ||
                    (positionsForTask != null && (0 until positionsForTask.length()).any {
                        positionsForTask.optString(it) == "popup_tilizhi"
                    })
                bottleTask == (changeRewardType == "BOTTLE")
            }
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            val phase = when (item.status) {
                "COMPLETED", "DONE", "HAS_RECEIVED", "RECEIVED" -> TaskFlowPhase.TERMINAL
                "WAIT_JOIN" -> TaskFlowPhase.SIGNUP_REQUIRED
                "WAIT_COMPLETE" -> TaskFlowPhase.READY_TO_COMPLETE
                else -> TaskFlowPhase.UNKNOWN
            }
            if (changeRewardType == "BOTTLE" && item.type == "AD_TASK" && phase != TaskFlowPhase.TERMINAL) {
                return TaskFlowPhase.BUSINESS_ACTION
            }
            val raw = item.raw
            if ((phase == TaskFlowPhase.SIGNUP_REQUIRED || phase == TaskFlowPhase.READY_TO_COMPLETE) &&
                item.type != "AD_TASK" && raw != null &&
                raw.optString("bizType").equals("LIFE_RECORD", ignoreCase = true) &&
                raw.optString("templateId") != AntFarm.ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID
            ) {
                // 游戏订单由游戏推进，不影响先报名并选择精力瓶奖励。
                if (changeRewardType == "BOTTLE" && raw.optString("gameTaskType") == "zhuanhua" &&
                    raw.optString("gameAppId").isNotBlank()
                ) return phase
                val decision = GameCenterPlayRpcCall.resolveTaskAction(raw, directFinishSupported = true)
                if (decision.action == GameCenterPlayRpcCall.TaskAction.DEFERRED &&
                    decision.missingFields.isEmpty() &&
                    !isSesameP2eFloatingBallTask(raw) && sesameFloatingBallContract(raw) == null
                ) {
                    return TaskFlowPhase.BUSINESS_ACTION
                }
            }
            return phase
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            val raw = item.raw ?: return true
            if (mapPhase(item) == TaskFlowPhase.TERMINAL) {
                return false
            }
            if (changeRewardType == "BOTTLE" && (item.type == "AD_TASK" ||
                    raw.optString("templateId") == AntFarm.ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID)
            ) return true
            if (shouldSkipShareAssistSesameTask(raw)) {
                logSkipOnce(item, "跳过助力型任务")
                return true
            }
            if (item.id.isBlank()) {
                logSkipOnce(item, "跳过缺少稳定任务标识的任务")
                return true
            }
            if (raw.optString("templateId") == AntFarm.ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID &&
                Model.getModel(AntFarm::class.java)?.isZhimaPigeonConfigured() != true
            ) {
                logSkipOnce(item, "等待庄园配置芝麻大表鸽")
                return true
            }
            return false
        }

        override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean {
            if (isBlacklisted(item, autoBlacklist)) return false
            val raw = item.raw ?: return true
            if (mapPhase(item) == TaskFlowPhase.TERMINAL) return false
            if (changeRewardType == "BOTTLE") return true
            return item.id.isBlank() || shouldSkipShareAssistSesameTask(raw) ||
                (raw.optString("templateId") == AntFarm.ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID &&
                    Model.getModel(AntFarm::class.java)?.isZhimaPigeonConfigured() != true)
        }

        override fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>?): Boolean {
            val blacklisted = super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)
            if (blacklisted && mapPhase(item) != TaskFlowPhase.TERMINAL) {
                logSkipOnce(item, "任务在自动跳过列表(黑名单)中，跳过")
            }
            return blacklisted
        }

        override fun signup(item: TaskFlowItem): TaskFlowActionResult {
            val raw = item.raw ?: return missingAlchemyRawResult(item, "join")
            val templateId = raw.optString("templateId").trim()
            if (templateId.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    code = "TEMPLATE_ID_EMPTY",
                    message = "templateId为空",
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    detail = alchemyActionDetail(item, "join"),
                )
            }
            val (joinRes, joinJo) = joinSesameTask(templateId, "alchemy")
            val errorCode = joinJo.optString("resultCode", joinJo.optString("errorCode", ""))
            val resultView = buildSesameRpcMessage(joinJo, joinRes)
            if (!AntSesameCreditRpcCall.isRpcSuccess(joinRes)) {
                RpcOfflineRisk.enterOfflineIfNeeded(TAG, joinJo)
                return TaskFlowActionResult.failure(
                    failureType = classifySesameTaskFailure(errorCode, joinJo),
                    code = errorCode,
                    message = resultView,
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    raw = joinRes,
                    detail = alchemyActionDetail(item, "join"),
                    stopCurrentRound = isSesameTaskFlowInterrupted(joinJo),
                    continueCurrentRoundOnFailure = classifySesameTaskFailure(errorCode, joinJo) ==
                        TaskRpcFailureType.BUSINESS_LIMIT,
                )
            }
            val recordId = joinJo.optJSONObject("data")?.optString("recordId").orEmpty()
            if (recordId.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "RECORD_ID_EMPTY",
                    message = "领取成功但未返回recordId",
                    rpc = "AntSesameCreditRpcCall.joinSesameTask",
                    raw = joinRes,
                    detail = alchemyActionDetail(item, "join"),
                )
            }
            joinedRecordIds[templateId] = recordId
            Log.sesame("芝麻炼金⚗️[已报名，等待原记录回查]#${item.title}")
            return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = true)
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val raw = item.raw ?: return missingAlchemyRawResult(item, "finish")
            val task = JSONObject(raw.toString())
            if (item.type == "AD_TASK") {
                return handleSesameAdTaskResult(task, item.title, "芝麻炼金⚗️", moduleName)
            }
            if (task.optString("templateId") == AntFarm.ZHIMA_PIGEON_ALCHEMY_TEMPLATE_ID) {
                return completeAlchemyZhimaPigeonTask(item, task)
            }
            return completeSesameLifeRecord(
                task = task,
                taskTitle = item.title,
                spec = SesameLifeRecordCompletionSpec(
                    moduleName = moduleName,
                    logPrefix = "芝麻炼金⚗️",
                    sceneCode = "alchemy",
                    version = "alchemy",
                    changeRewardType = changeRewardType,
                    joinedRecordIds = joinedRecordIds,
                ),
                actionDetail = alchemyActionDetail(item, "finish"),
            )
        }

        override fun afterSuccess(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
        ) {
            if (action == TaskFlowAction.COMPLETE && result.submissionStarted != false) {
                submittedActionCount++
            }
        }

        override fun afterFailure(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
            decision: TaskFlowDecision,
        ) {
            if (result.stopCurrentRound ||
                (result.failureType == TaskRpcFailureType.RETRYABLE_RPC && !result.continueCurrentRoundOnFailure)
            ) {
                interrupted = true
            }
        }

        override fun onQueryFailed(response: JSONObject) {
            interrupted = isSesameTaskFlowInterrupted(response)
            Log.error(TAG, "$flowName[任务查询失败] raw=${response.optString("_raw", response.toString())}")
        }

        override fun onUnknownPhase(
            item: TaskFlowItem,
            phase: TaskFlowPhase,
        ) {
            Log.error(
                TAG,
                "芝麻炼金⚗️[未知任务状态] module=$moduleName taskId=${item.id} taskName=${item.title} " +
                    "status=${item.status} actionType=${item.actionType} raw=${item.raw}",
            )
        }

        override fun actionKey(
            item: TaskFlowItem,
            action: TaskFlowAction,
        ): String {
            if (action == TaskFlowAction.COMPLETE && item.type != "AD_TASK") {
                val recordId = item.raw?.optString("recordId").orEmpty()
                if (recordId.isNotBlank()) {
                    return "${action.logName}:recordId:$recordId"
                }
            }
            val progressKey = item.current?.toString() ?: item.progress.ifBlank { "NO_PROGRESS" }
            val typeKey = item.actionType.ifBlank { item.type.ifBlank { "NO_TYPE" } }
            return "${action.logName}:${item.id.ifBlank { item.title }}:$progressKey:$typeKey"
        }

        override fun logInfo(message: String) {
            Log.sesame(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun appendAlchemyTaskItems(
            target: MutableList<TaskFlowItem>,
            taskList: JSONArray?,
            sourceName: String,
        ) {
            if (taskList == null) {
                return
            }
            for (index in 0..<taskList.length()) {
                taskList.optJSONObject(index)?.let { task -> target.add(buildAlchemyTaskItem(task, sourceName)) }
            }
        }

        private fun buildAlchemyTaskItem(
            task: JSONObject,
            sourceName: String,
        ): TaskFlowItem {
            val title = task.optString("title", "未知任务").ifBlank { "未知任务" }
            val bizType = task.optString("bizType")
            val templateId = task.optString("templateId").trim()
            val recordId = if (task.isNull("recordId")) "" else task.optString("recordId").trim()
            val completedNum = task.optInt("completedNum", 0)
            val needCompleteNum = task.optInt("needCompleteNum", 1).takeIf { it > 0 } ?: 1
            val terminal = task.optBoolean("finishFlag", false) || completedNum >= needCompleteNum
            if (terminal && recordId.isNotBlank() && bizType == "LIFE_RECORD" &&
                task.optString("gameTaskType") in setOf("shichang", "zhuanhua")
            ) {
                val key = sesameFloatingBallFeedbackPendingKey(task)
                if (hasSesameFloatingBallFeedbackPending(key)) clearSesameFloatingBallFeedbackPending(key)
            }
            val status =
                when {
                    terminal -> "COMPLETED"
                    bizType == "AD_TASK" -> "WAIT_COMPLETE"
                    recordId.isBlank() -> "WAIT_JOIN"
                    else -> "WAIT_COMPLETE"
                }
            val adTaskBizId =
                task
                    .optJSONObject("logExtMap")
                    ?.optString("bizId")
                    .orEmpty()
                    .ifBlank { task.optString("adTaskBizId") }
                    .trim()
            val taskId = if (bizType == "AD_TASK") adTaskBizId else templateId
            val raw =
                JSONObject(task.toString())
                    .put("recordId", recordId)
                    .put("_sourceList", sourceName)
                    .put("_taskFlowId", taskId)
            return TaskFlowItem(
                id = taskId,
                title = title,
                status = status,
                type = bizType,
                sceneCode = task.optString("sceneCode"),
                actionType = task.optString("actionText").ifBlank { bizType },
                blacklistKeys = listOf(taskId, title).filter { it.isNotBlank() },
                raw = raw,
                progress = "$completedNum/$needCompleteNum",
                current = completedNum,
                limit = needCompleteNum,
            )
        }

        private fun completeAlchemyZhimaPigeonTask(
            item: TaskFlowItem,
            task: JSONObject,
        ): TaskFlowActionResult {
            val antFarm = Model.getModel(AntFarm::class.java)
                ?: return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CHILD_TASK_PENDING,
                    message = "庄园模块未加载，等待芝麻大表鸽委派",
                    rpc = "AntFarm.activateZhimaPigeonFromAlchemyTask",
                    detail = alchemyActionDetail(item, "delegatePigeon"),
                )
            if (!antFarm.isZhimaPigeonConfigured()) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CHILD_TASK_PENDING,
                    message = "芝麻大表鸽未在庄园配置，保留后续重试",
                    rpc = "AntFarm.activateZhimaPigeonFromAlchemyTask",
                    detail = alchemyActionDetail(item, "delegatePigeon"),
                )
            }
            if (antFarm.hasPendingZhimaPigeonRewardReceipt() &&
                !runBlocking { collectPendingZhimaPigeonReward(antFarm) }) {
                antFarm.runNpcTaskFlow()
                return TaskFlowActionResult.defer(
                    DeferredReason.CHILD_TASK_PENDING,
                    message = "当前大表鸽奖励仍待收取，本轮跳过新的反馈与雇佣",
                    rpc = "AntFarm.activateZhimaPigeonFromAlchemyTask",
                    detail = alchemyActionDetail(item, "delegatePigeon"),
                )
            }
            val feedbackResult =
                reportSesameTaskFeedbackResult(
                    task = task,
                    taskTitle = item.title,
                    logPrefix = "芝麻炼金⚗️",
                    moduleName = moduleName,
                    version = "alchemy",
                    sceneCode = "alchemy",
                )
            if (!feedbackResult.success && feedbackResult.failureType != TaskRpcFailureType.TERMINAL_DONE) {
                return feedbackResult
            }
            val activated =
                try {
                    runBlocking { antFarm.activateZhimaPigeonFromAlchemyTask() }
                } catch (t: Throwable) {
                    Log.printStackTrace(TAG, "芝麻炼金⚗️[委派芝麻大表鸽异常]", t)
                    TaskFlowActionResult.failure(
                        TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = t.message.orEmpty(),
                        rpc = "AntFarm.activateZhimaPigeonFromAlchemyTask",
                    )
                }
            if (activated.success) {
                Log.sesame("芝麻炼金⚗️[已确认庄园芝麻大表鸽工作状态]#${item.title}")
            }
            return activated.copy(
                rpc = activated.rpc.ifBlank { "AntFarm.activateZhimaPigeonFromAlchemyTask" },
                detail = alchemyActionDetail(item, "delegatePigeon"),
            )
        }

        private fun missingAlchemyRawResult(
            item: TaskFlowItem,
            action: String,
        ): TaskFlowActionResult =
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                code = "RAW_EMPTY",
                message = "任务原始数据为空",
                rpc = "AntSesameCredit.$action",
                detail = alchemyActionDetail(item, action),
            )

        private fun alchemyActionDetail(
            item: TaskFlowItem,
            action: String,
        ): String {
            val raw = item.raw
            return "module=$moduleName taskId=${item.id} taskName=${item.title} action=$action " +
                "templateId=${raw?.optString("templateId").orEmpty()} " +
                "recordId=${raw?.optString("recordId").orEmpty()} " +
                "bizType=${raw?.optString("bizType").orEmpty()} progress=${item.progress}"
        }

        private fun logSkipOnce(
            item: TaskFlowItem,
            reason: String,
        ) {
            val key = "$reason|${item.id}|${item.title}"
            if (loggedSkipKeys.add(key)) {
                Log.sesame("芝麻炼金⚗️[$reason]#${item.title}")
            }
        }
    }

    internal suspend fun doZhimaTree(): Unit =
        CoroutineUtils.run {
            try {
                ensureSesamePushModelSnapshotsLoaded()
                // 1. 执行首页和赚净化值列表任务，统一走 send -> refresh -> receive 闭环
                if (hasFlagToday(StatusFlags.FLAG_SESAME_ZHIMA_TREE_TASK_HANDLED_TODAY)) {
                    Log.sesame("芝麻树🌳[今日任务奖励已处理]")
                } else {
                    doZhimaTreeTasks()
                }

                // 2. 消耗净化值进行净化
                doPurification()
            } catch (t: Throwable) {
                Log.printStackTrace(TAG, t)
            }
        }

    private suspend fun doZhimaTreeTasks(): Unit =
        CoroutineUtils.run {
            val adapter = ZhimaTreeTaskFlowAdapter()
            val runResult = TaskFlowEngine(adapter, roundSleepMs = 680L).run()
            if (adapter.hasHandledReceiveTask && runResult.completed && adapter.canMarkTodayDone()) {
                setFlagToday(StatusFlags.FLAG_SESAME_ZHIMA_TREE_TASK_HANDLED_TODAY)
                Log.sesame("芝麻树🌳[今日任务奖励已确认处理完成]")
            }
        }

    internal fun resetSesamePushModelTaskSnapshots() {
        sesamePushModelTaskSnapshots.clear()
    }

    private fun ensureSesamePushModelSnapshotsLoaded() {
        if (sesamePushModelTaskSnapshots.isNotEmpty()) {
            return
        }
        try {
            val response = AntSesameCreditRpcCall.queryAvailableSesameTask()
            var result = JSONObject(response)
            if (result.has("resData")) {
                result = result.getJSONObject("resData")
            }
            replaceSesamePushModelTaskSnapshots(
                collectSesamePushModelTaskSnapshots(result.optJSONObject("data")).values,
            )
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.ensureSesamePushModelSnapshotsLoaded", t)
        }
    }

    private fun replaceSesamePushModelTaskSnapshots(snapshots: Collection<SesamePushModelTaskSnapshot>) {
        val completedSnapshots =
            sesamePushModelTaskSnapshots.values
                .filter { it.completed }
                .associateBy { it.recordId }
        sesamePushModelTaskSnapshots.clear()
        for (snapshot in snapshots) {
            sesamePushModelTaskSnapshots[snapshot.recordId] = snapshot
        }
        for ((recordId, snapshot) in completedSnapshots) {
            sesamePushModelTaskSnapshots.putIfAbsent(recordId, snapshot)
        }
    }

    private fun collectSesamePushModelTaskSnapshots(taskObj: JSONObject?): LinkedHashMap<String, SesamePushModelTaskSnapshot> {
        val snapshots = linkedMapOf<String, SesamePushModelTaskSnapshot>()
        if (taskObj == null) {
            return snapshots
        }
        val dailyTaskListVO = taskObj.optJSONObject("dailyTaskListVO")
        appendSesamePushModelTaskSnapshots(
            snapshots,
            dailyTaskListVO?.optJSONArray("waitCompleteTaskVOS"),
            "daily.waitCompleteTaskVOS",
        )
        appendSesamePushModelTaskSnapshots(
            snapshots,
            dailyTaskListVO?.optJSONArray("waitJoinTaskVOS"),
            "daily.waitJoinTaskVOS",
        )
        appendSesamePushModelTaskSnapshots(
            snapshots,
            taskObj.optJSONArray("toCompleteVOS"),
            "toCompleteVOS",
        )
        return snapshots
    }

    private fun appendSesamePushModelTaskSnapshots(
        target: MutableMap<String, SesamePushModelTaskSnapshot>,
        taskList: JSONArray?,
        sourceName: String,
    ) {
        if (taskList == null) {
            return
        }
        for (i in 0..<taskList.length()) {
            val task = taskList.optJSONObject(i) ?: continue
            val snapshot = buildSesamePushModelTaskSnapshot(task, sourceName) ?: continue
            target[snapshot.recordId] = snapshot
        }
    }

    private fun buildSesamePushModelTaskSnapshot(
        task: JSONObject,
        sourceName: String,
    ): SesamePushModelTaskSnapshot? {
        if (!task.optBoolean("jumpToPushModel", false)) {
            return null
        }
        val recordId = task.optString("recordId").trim()
        if (recordId.isBlank()) {
            return null
        }
        val actionUrl = task.optString("actionUrl").trim()
        if (actionUrl.isBlank()) {
            return null
        }
        val taskContext = resolveZhimaTreeTaskContext(task)
        val appId = taskContext.appId
        if (appId.isBlank()) {
            return null
        }
        val completedNum = task.optInt("completedNum", 0)
        val needCompleteNum = task.optInt("needCompleteNum", 1).takeIf { it > 0 } ?: 1
        val completed =
            task.optBoolean("finishFlag", false) ||
                task.optString("actionText") == "已完成" ||
                completedNum >= needCompleteNum
        return SesamePushModelTaskSnapshot(
            recordId = recordId,
            title = task.optString("title").trim(),
            templateId = task.optString("templateId").trim(),
            merchantName =
                task
                    .optJSONObject("strategyRule")
                    ?.optString("merchantName")
                    .orEmpty()
                    .trim(),
            actionUrl = actionUrl,
            appId = appId,
            sourceName = sourceName,
            jumpToPushModel = true,
            completed = completed,
        )
    }

    private fun markSesamePushModelTaskFinished(recordId: String) {
        val snapshot = sesamePushModelTaskSnapshots[recordId] ?: return
        if (!snapshot.completed) {
            sesamePushModelTaskSnapshots[recordId] = snapshot.copy(completed = true)
        }
    }

    private fun findZhimaTreePushModelDelegate(taskRef: ZhimaTreeTaskRef): SesamePushModelTaskSnapshot? {
        val rentSnapshots = findZhimaTreePushModelSnapshots(taskRef)
        if (rentSnapshots.isEmpty()) {
            return null
        }
        val expectedAppId = resolveZhimaTreePushModelExpectedAppId(taskRef, rentSnapshots)
        if (expectedAppId.isBlank()) {
            return rentSnapshots.singleOrNull()
        }
        return rentSnapshots.filter { it.appId == expectedAppId }.singleOrNull()
    }

    private fun findZhimaTreePushModelSnapshots(taskRef: ZhimaTreeTaskRef): List<SesamePushModelTaskSnapshot> {
        if (taskRef.sourceName != "rent.taskDetailList") {
            return emptyList()
        }
        if (!taskRef.taskChannel.equals("RENT", ignoreCase = true)) {
            return emptyList()
        }
        return sesamePushModelTaskSnapshots.values.filter { snapshot ->
            snapshot.jumpToPushModel &&
                snapshot.sourceName in RENT_PUSH_MODEL_SNAPSHOT_SOURCES &&
                snapshot.merchantName == "芝麻租赁" &&
                snapshot.appId.isNotBlank()
        }
    }

    private fun resolveZhimaTreePushModelExpectedAppId(
        taskRef: ZhimaTreeTaskRef,
        rentSnapshots: List<SesamePushModelTaskSnapshot>,
    ): String =
        taskRef.appId.ifBlank {
            rentSnapshots
                .map { it.appId }
                .distinct()
                .singleOrNull()
                .orEmpty()
        }

    private fun resolveZhimaTreeTaskAppletId(taskRef: ZhimaTreeTaskRef): String {
        if (taskRef.sourceName != "rent.taskDetailList" ||
            !taskRef.taskChannel.equals("RENT", ignoreCase = true)
        ) {
            return ""
        }
        if (taskRef.appId.isNotBlank()) {
            return taskRef.appId
        }
        val rentSnapshots = findZhimaTreePushModelSnapshots(taskRef)
        return resolveZhimaTreePushModelExpectedAppId(taskRef, rentSnapshots)
    }

    private fun extractSesameAppId(text: String): String {
        val rawText = text.trim()
        if (rawText.isBlank()) {
            return ""
        }
        if (rawText.all { it.isDigit() }) {
            return rawText
        }
        UrlUtil
            .getParamValue(rawText, "appId")
            ?.trim()
            ?.takeIf { candidate -> candidate.isNotBlank() && candidate.all(Char::isDigit) }
            ?.let { return it }
        val hostSuffix = ".hybrid.alipay-eco.com"
        val hostIndex = rawText.indexOf(hostSuffix)
        if (hostIndex <= 0) {
            return ""
        }
        val schemeIndex = rawText.lastIndexOf("://", hostIndex)
        val hostStart = if (schemeIndex >= 0) schemeIndex + 3 else 0
        val host = rawText.substring(hostStart, hostIndex).trim()
        return host.takeIf { candidate -> candidate.isNotBlank() && candidate.all(Char::isDigit) }.orEmpty()
    }

    private inner class ZhimaTreeTaskFlowAdapter : TaskFlowAdapter {
        override val moduleName: String = sesameCreditTaskBlacklistModule
        override val flowName: String = "芝麻树任务"

        private val sourceResults = JSONObject()
        private val handledAdBizIds = mutableSetOf<String>()
        private val pendingAdRewardScores = linkedMapOf<String, Long>()
        private val handledReceiveTaskKeys = mutableSetOf<String>()
        private val pendingSentTaskRefs = linkedMapOf<String, ZhimaTreeTaskRef>()
        private val loggedSkipKeys = mutableSetOf<String>()
        private var lastQuerySucceeded = false
        private var lastUnknownCount = 0
        private var lastActionableCount = 0
        val hasHandledReceiveTask: Boolean
            get() = handledReceiveTaskKeys.isNotEmpty()

        fun canMarkTodayDone(): Boolean =
            lastQuerySucceeded &&
                lastUnknownCount == 0 &&
                lastActionableCount == 0 &&
                pendingSentTaskRefs.isEmpty() &&
                pendingAdRewardScores.isEmpty()

        override fun query(): JSONObject {
            val result = sourceResults

            if (!result.has("homeRaw") || result.optBoolean("homeConfirmed")) try {
                result.put("homeRaw", "").put("homeConfirmed", false).remove("homeQueryResult")
                val homeRes = AntSesameCreditRpcCall.zhimaTreeHomePage()
                result.put("homeRaw", homeRes ?: "")
                if (!homeRes.isNullOrBlank()) {
                    val homeJson = JSONObject(homeRes)
                    val homeData = homeJson.optJSONObject("extInfo")?.optJSONObject("zhimaTreeHomePageQueryResult")
                    if (ResChecker.checkRes(TAG, homeJson) && homeData != null) {
                        result.put("homeConfirmed", true)
                        result.put("homeQueryResult", homeData)
                    } else {
                        result.put("homeError", homeJson)
                    }
                }
            } catch (t: Throwable) {
                result.put("homeException", t.message.orEmpty())
            }

            if (!result.has("rentRaw") || result.optBoolean("rentConfirmed")) try {
                result.put("rentRaw", "").put("rentConfirmed", false).remove("rentTaskDetailList")
                val rentRes = AntSesameCreditRpcCall.queryRentGreenTaskList()
                result.put("rentRaw", rentRes ?: "")
                if (!rentRes.isNullOrBlank()) {
                    val rentJson = JSONObject(rentRes)
                    val rentData = rentJson.optJSONObject("extInfo")?.optJSONObject("taskDetailList")
                    if (ResChecker.checkRes(TAG, rentJson) && rentData != null) {
                        result.put("rentConfirmed", true)
                        result.put("rentTaskDetailList", rentData)
                    } else {
                        result.put("rentError", rentJson)
                    }
                }
            } catch (t: Throwable) {
                result.put("rentException", t.message.orEmpty())
            }

            val homeConfirmed = result.optBoolean("homeConfirmed")
            val rentConfirmed = result.optBoolean("rentConfirmed")
            if (homeConfirmed) {
                val purificationScore = result.optJSONObject("homeQueryResult")
                    ?.optLong("purificationScore", -1L) ?: -1L
                val iterator = pendingAdRewardScores.entries.iterator()
                while (iterator.hasNext()) {
                    val pending = iterator.next()
                    if (purificationScore >= pending.value) {
                        Log.sesame("芝麻树🌳[净化值回查已达到预期] bizId=${pending.key} 当前=$purificationScore 目标=${pending.value}")
                        iterator.remove()
                    }
                }
            }
            result.put("success", homeConfirmed || rentConfirmed)
            lastQuerySucceeded = homeConfirmed && rentConfirmed
            if (!lastQuerySucceeded) {
                Log.error(TAG, "芝麻树🌳[部分任务来源未确认，保留有效来源执行] homeConfirmed=$homeConfirmed rentConfirmed=$rentConfirmed raw=$result")
            }
            return result
        }

        override fun isQuerySuccess(response: JSONObject): Boolean = response.optBoolean("success", false)

        override fun isQueryComplete(response: JSONObject): Boolean =
            response.optBoolean("homeConfirmed") && response.optBoolean("rentConfirmed")

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val items = mutableListOf<TaskFlowItem>()
            val currentTaskRefs = mutableListOf<ZhimaTreeTaskRef>()
            val seenTaskKeys = mutableSetOf<String>()

            val homeQueryResult = response.optJSONObject("homeQueryResult")
            if (homeQueryResult != null) {
                appendZhimaTreeAdItems(
                    items,
                    homeQueryResult.optJSONArray("homeSpaceResultList"),
                    "home.homeSpaceResultList",
                    homeQueryResult.optLong("purificationScore", -1L),
                )
                appendZhimaTreeTaskItems(
                    items,
                    currentTaskRefs,
                    seenTaskKeys,
                    homeQueryResult.optJSONArray("browseTaskList"),
                    "home.browseTaskList",
                )
                appendZhimaTreeTaskItems(
                    items,
                    currentTaskRefs,
                    seenTaskKeys,
                    homeQueryResult.optJSONArray("taskStatusList"),
                    "home.taskStatusList",
                )
                appendZhimaTreeTaskItems(
                    items,
                    currentTaskRefs,
                    seenTaskKeys,
                    homeQueryResult.optJSONArray("staticSceneGuideTaskList"),
                    "home.staticSceneGuideTaskList",
                )
            }

            val rentTaskDetailList = response.optJSONObject("rentTaskDetailList")
            if (rentTaskDetailList != null) {
                appendZhimaTreeAdItems(
                    items,
                    rentTaskDetailList.optJSONArray("spaceResultList"),
                    "rent.spaceResultList",
                )
                appendZhimaTreeTaskItems(
                    items,
                    currentTaskRefs,
                    seenTaskKeys,
                    rentTaskDetailList.optJSONArray("taskDetailList"),
                    "rent.taskDetailList",
                )
            }

            removeConfirmedPendingTasks(currentTaskRefs)
            if (isQueryComplete(response)) {
                appendPendingReceiveFallbacks(items, currentTaskRefs, seenTaskKeys)
            }
            refreshZhimaTreeSnapshot(items)
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            if (item.type == "AD_TASK") {
                return TaskFlowPhase.READY_TO_COMPLETE
            }
            val needSignUp = item.raw?.optBoolean("needSignUp", false) ?: false
            val phase = when (item.status) {
                "TO_RECEIVE" -> {
                    TaskFlowPhase.REWARD_READY
                }

                "RECEIVE_SUCCESS" -> TaskFlowPhase.TERMINAL

                "NONE_SIGNUP",
                "UN_SIGNUP",
                -> {
                    if (needSignUp) {
                        TaskFlowPhase.SIGNUP_REQUIRED
                    } else {
                        TaskFlowPhase.READY_TO_COMPLETE
                    }
                }

                "NOT_DONE",
                "SIGNUP_COMPLETE",
                "SIGNUP_COMPLETED",
                -> {
                    TaskFlowPhase.SIGNUP_COMPLETE
                }

                "WAIT_COMPLETE" -> {
                    TaskFlowPhase.READY_TO_COMPLETE
                }

                "DONE",
                "COMPLETE",
                "FINISHED",
                "RECEIVED",
                -> {
                    TaskFlowPhase.TERMINAL
                }

                else -> {
                    TaskFlowPhase.UNKNOWN
                }
            }
            if ((phase == TaskFlowPhase.SIGNUP_COMPLETE || phase == TaskFlowPhase.READY_TO_COMPLETE) &&
                item.raw?.optString("sendCampTriggerType") == "EVENT_TRIGGER" &&
                findZhimaTreePushModelDelegate(item.toZhimaTreeTaskRef()) == null
            ) {
                val decision = GameCenterPlayRpcCall.resolveTaskAction(item.raw)
                return when (decision.action) {
                    GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT,
                    GameCenterPlayRpcCall.TaskAction.DURATION_ONLY,
                    GameCenterPlayRpcCall.TaskAction.EXTERNAL_BROWSE -> TaskFlowPhase.SIGNUP_COMPLETE
                    else -> TaskFlowPhase.BUSINESS_ACTION
                }
            }
            return phase
        }

        override fun isPendingActionResolved(
            item: TaskFlowItem, action: TaskFlowAction, response: JSONObject, items: List<TaskFlowItem>,
        ): Boolean {
            if (item.type != "AD_TASK" || item.raw?.optString("_sourceList") != "home.homeSpaceResultList" ||
                !response.optBoolean("homeConfirmed")
            ) return false
            val before = item.raw.optLong("purificationScore", -1L)
            val amount = item.raw.optLong("rewardNum", 0L).coerceAtLeast(1L)
            val current = response.optJSONObject("homeQueryResult")?.optLong("purificationScore", -1L) ?: -1L
            return before >= 0 && current >= before + amount
        }

        override fun shouldSkip(item: TaskFlowItem): Boolean {
            if (item.type == "AD_TASK") {
                return if (item.raw?.optString("_sourceList") == "home.homeSpaceResultList") {
                    item.id in pendingAdRewardScores
                } else item.id in handledAdBizIds
            }
            val phase = mapPhase(item)
            if ((
                    phase == TaskFlowPhase.SIGNUP_REQUIRED ||
                        phase == TaskFlowPhase.SIGNUP_COMPLETE ||
                        phase == TaskFlowPhase.REWARD_READY
                ) &&
                item.id.isBlank()
            ) {
                logZhimaTreeSkipOnce(item, "跳过无有效任务ID")
                return true
            }
            if (phase == TaskFlowPhase.SIGNUP_COMPLETE && zhimaTreeTaskKey(item) in pendingSentTaskRefs) {
                logZhimaTreeSkipOnce(item, "等待上次send回查")
                return true
            }
            if (phase == TaskFlowPhase.REWARD_READY && zhimaTreeTaskKey(item) in handledReceiveTaskKeys) {
                logZhimaTreeSkipOnce(item, "本轮已领取，等待刷新确认")
                return true
            }
            return false
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            if (item.type != "AD_TASK") {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "芝麻树非广告任务不走complete",
                    rpc = "AntSesameCredit.zhimaTree.complete",
                    detail = zhimaTreeActionDetail(item, "complete"),
                )
            }
            val taskRef =
                ZhimaTreeAdTaskRef(
                    title = item.title,
                    rewardText = item.raw?.optString("rewardText").orEmpty(),
                    bizId = item.raw?.optString("bizId").orEmpty().ifBlank { item.id },
                    spaceCode =
                        item.raw
                            ?.optString("spaceCode")
                            .orEmpty()
                            .takeIf { it.isNotBlank() },
                )
            if (item.raw?.optString("_sourceList") != "home.homeSpaceResultList") {
                return finishZhimaTreeAdTaskResult(taskRef)
            }
            val rewardAmount = extractAdRenderConfigValue(taskRef.spaceCode, "rewardNum")
                .toLongOrNull()?.takeIf { it > 0 }
            val before = query()
            val scoreBefore = if (before.optBoolean("homeConfirmed")) {
                before.optJSONObject("homeQueryResult")?.optLong("purificationScore", -1L) ?: -1L
            } else -1L
            if (scoreBefore < 0) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.STATE_CONFIRMATION,
                    message = "芝麻树主页净化值未确认，暂缓广告任务",
                    rpc = "AntSesameCreditRpcCall.zhimaTreeHomePage",
                )
            }
            val baseScore = maxOf(scoreBefore, pendingAdRewardScores.values.maxOrNull() ?: scoreBefore)
            item.raw?.put("purificationScore", baseScore)?.put("rewardNum", rewardAmount ?: JSONObject.NULL)
            val result = finishZhimaTreeAdTaskResult(taskRef)
            if (!result.success) return result
            // 奖励数未知时仅确认整数净化值实际增加，不推算奖励数量。
            pendingAdRewardScores[item.id] = baseScore + (rewardAmount ?: 1L)
            query()
            return if (item.id !in pendingAdRewardScores) {
                TaskFlowActionResult.success()
            } else {
                TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.STATE_CONFIRMATION,
                    message = "芝麻树主页广告已上报，净化值尚未确认到账",
                    rpc = "AntSesameCreditRpcCall.zhimaTreeHomePage",
                    detail = "bizId=${item.id} expectedScore=${pendingAdRewardScores[item.id]}",
                    refreshAfterAction = true,
                )
            }
        }

        override fun signup(item: TaskFlowItem): TaskFlowActionResult {
            val taskRef = item.toZhimaTreeTaskRef()
            val taskId = taskRef.taskId
            if (taskId.isNullOrBlank()) {
                return missingZhimaTreeTaskIdResult(item, "signup")
            }
            val signupResult = doTaskActionResult(taskRef, "signup")
            if (signupResult.success) {
                val rewardSuffix =
                    taskRef.prizeName
                        .takeIf { it.isNotBlank() }
                        ?.let { " #$it" }
                        .orEmpty()
                Log.sesame("芝麻树🌳[报名成功] ${taskRef.title}$rewardSuffix")
                return TaskFlowActionResult.success()
            }
            return zhimaTreeActionFailureResult(item, "signup", signupResult)
        }

        override fun send(item: TaskFlowItem): TaskFlowActionResult {
            val taskRef = item.toZhimaTreeTaskRef()
            val taskId = taskRef.taskId
            if (taskId.isNullOrBlank()) {
                return missingZhimaTreeTaskIdResult(item, "send")
            }
            Log.sesame(
                "芝麻树🌳[开始任务] " + taskRef.title +
                    (if (taskRef.prizeName.isEmpty()) "" else " (${taskRef.prizeName})"),
            )
            tryDelegateZhimaTreePushModelSend(item, taskRef)?.let { return it }
            if (item.raw?.optString("sendCampTriggerType") == "EVENT_TRIGGER") {
                val decision = GameCenterPlayRpcCall.resolveTaskAction(item.raw)
                return runBlocking(TaskExecutionReport.current()?.context ?: EmptyCoroutineContext) {
                    GameCenterPlayRpcCall.advanceTask(
                        "zhimaTreeGame:${item.id}:${item.raw.optString("taskOrderId")}", decision, item.raw,
                        channel = "", detail = zhimaTreeActionDetail(item, "send"), logger = Log::sesame,
                        confirmProgress = {
                            val response = query()
                            if (!isQuerySuccess(response) || !isQueryComplete(response)) {
                                null
                            } else {
                                extractItems(response).firstOrNull {
                                    it.id == item.id &&
                                        it.raw?.optString("taskOrderId") == item.raw.optString("taskOrderId")
                                }?.let { current ->
                                    mapPhase(current) in setOf(TaskFlowPhase.REWARD_READY, TaskFlowPhase.TERMINAL)
                                }
                            }
                        },
                    )
                }
            }
            val sendResult = doTaskActionResult(taskRef, "send")
            if (sendResult.success) {
                pendingSentTaskRefs[taskRef.key()] = taskRef
                return zhimaTreePendingSendResult(item, taskRef, "send")
            }
            return zhimaTreeActionFailureResult(item, "send", sendResult)
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val taskRef = item.toZhimaTreeTaskRef()
            val taskId = taskRef.taskId
            if (taskId.isNullOrBlank()) {
                return missingZhimaTreeTaskIdResult(item, "receive")
            }
            val receiveResult = doTaskActionResult(taskRef, "receive")
            if (receiveResult.success) {
                handledReceiveTaskKeys.add(zhimaTreeTaskKey(item))
                removePendingTaskRef(taskRef)
                Log.sesame(buildZhimaTreeSuccessLog("领取奖励", taskRef))
                return TaskFlowActionResult.success()
            }
            return zhimaTreeActionFailureResult(item, "receive", receiveResult)
        }

        override fun afterSuccess(
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
        ) {
            if (item.type == "AD_TASK" && action == TaskFlowAction.COMPLETE &&
                item.raw?.optString("_sourceList") != "home.homeSpaceResultList"
            ) {
                handledAdBizIds.add(item.id)
            }
        }

        override fun actionKey(
            item: TaskFlowItem,
            action: TaskFlowAction,
        ): String =
            if (item.type == "AD_TASK") {
                "${action.logName}:AD_TASK:${item.id}"
            } else {
                val taskRef = item.toZhimaTreeTaskRef()
                val delegateRecordId = if (action == TaskFlowAction.SEND) {
                    findZhimaTreePushModelDelegate(taskRef)?.recordId.orEmpty()
                } else ""
                "${action.logName}:${taskRef.key()}:${item.status}:${taskRef.appletType}:" +
                    "${taskRef.appId}:${taskRef.chInfo}:${taskRef.refer}:${taskRef.playInfo}:$delegateRecordId"
            }

        override fun onQueryFailed(response: JSONObject) {
            Log.error(
                TAG,
                "$flowName[任务查询失败] home=${response.optString("homeRaw")} rent=${response.optString("rentRaw")} " +
                    "homeError=${response.opt("homeError")} rentError=${response.opt("rentError")} " +
                    "homeException=${response.optString("homeException")} rentException=${response.optString("rentException")}",
            )
        }

        override fun onUnknownPhase(
            item: TaskFlowItem,
            phase: TaskFlowPhase,
        ) {
            Log.error(
                TAG,
                "芝麻树🌳[未知任务状态] module=$moduleName taskId=${item.id} taskName=${item.title} " +
                    "status=${item.status} actionType=${item.actionType} raw=${item.raw}",
            )
        }

        override fun logInfo(message: String) {
            Log.sesame(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun refreshZhimaTreeSnapshot(items: List<TaskFlowItem>) {
            lastUnknownCount = 0
            lastActionableCount = 0
            val autoBlacklist = TaskBlacklist.getBlacklist(moduleName)
            for (item in items) {
                val phase = mapPhase(item)
                if ((phase != TaskFlowPhase.REWARD_READY && isBlacklisted(item, autoBlacklist)) || shouldSkip(item)) {
                    continue
                }
                if (phase == TaskFlowPhase.UNKNOWN) {
                    lastUnknownCount++
                    continue
                }
                if (phase == TaskFlowPhase.REWARD_READY ||
                    phase == TaskFlowPhase.READY_TO_COMPLETE ||
                    phase == TaskFlowPhase.SIGNUP_REQUIRED ||
                    phase == TaskFlowPhase.SIGNUP_COMPLETE ||
                    phase == TaskFlowPhase.BUSINESS_ACTION
                ) {
                    lastActionableCount++
                }
            }
        }

        private fun appendZhimaTreeTaskItems(
            target: MutableList<TaskFlowItem>,
            currentTaskRefs: MutableList<ZhimaTreeTaskRef>,
            seenTaskKeys: MutableSet<String>,
            tasks: JSONArray?,
            sourceName: String,
        ) {
            if (tasks == null) return
            for (i in 0..<tasks.length()) {
                val task = tasks.optJSONObject(i) ?: continue
                val taskRef = buildZhimaTreeTaskRef(task, sourceName) ?: continue
                currentTaskRefs.add(taskRef)
                val key = taskRef.key()
                if (!seenTaskKeys.add(key)) {
                    continue
                }
                val item = taskRef.toTaskFlowItem(sourceName, sourceTask = task)
                target.add(item)
            }
        }

        private fun appendZhimaTreeAdItems(
            target: MutableList<TaskFlowItem>,
            spaceResultList: JSONArray?,
            sourceName: String,
            purificationScore: Long = -1L,
        ) {
            if (spaceResultList == null) return
            for (i in 0..<spaceResultList.length()) {
                val spaceResult = spaceResultList.optJSONObject(i) ?: continue
                val listSpaceCode = spaceResult.optString("spaceCode")
                val spaceObjectList = spaceResult.optJSONArray("spaceObjectList") ?: continue
                for (j in 0..<spaceObjectList.length()) {
                    val spaceObject = spaceObjectList.optJSONObject(j) ?: continue
                    val adTask = extractZhimaTreeAdTaskContent(spaceObject) ?: continue
                    val adTaskRef = buildZhimaTreeAdTaskRef(adTask, listSpaceCode) ?: continue
                    val item = adTaskRef.toTaskFlowItem(sourceName, purificationScore)
                    if ((sourceName != "home.homeSpaceResultList" && adTaskRef.bizId in handledAdBizIds) ||
                        target.any { it.type == "AD_TASK" && it.id == item.id }
                    ) continue
                    target.add(item)
                }
            }
        }

        private fun removeConfirmedPendingTasks(currentTaskRefs: List<ZhimaTreeTaskRef>) {
            val iterator = pendingSentTaskRefs.entries.iterator()
            while (iterator.hasNext()) {
                val pendingTask = iterator.next().value
                val matched =
                    currentTaskRefs.firstOrNull { refreshedTask ->
                        isSameZhimaTreeTask(pendingTask, refreshedTask, requireSameTaskId = false)
                    } ?: continue
                if (matched.status in setOf("DONE", "COMPLETE", "FINISHED", "RECEIVED", "RECEIVE_SUCCESS")) {
                    iterator.remove()
                }
            }
        }

        private fun removePendingTaskRef(receivedTask: ZhimaTreeTaskRef) {
            val iterator = pendingSentTaskRefs.entries.iterator()
            while (iterator.hasNext()) {
                val pendingTask = iterator.next().value
                if (isSameZhimaTreeTask(pendingTask, receivedTask, requireSameTaskId = false)) {
                    iterator.remove()
                }
            }
        }

        private fun appendPendingReceiveFallbacks(
            target: MutableList<TaskFlowItem>,
            currentTaskRefs: List<ZhimaTreeTaskRef>,
            seenTaskKeys: MutableSet<String>,
        ) {
            for (pendingTask in pendingSentTaskRefs.values) {
                val stillVisible =
                    currentTaskRefs.any { refreshedTask ->
                        isSameZhimaTreeTask(pendingTask, refreshedTask, requireSameTaskId = false)
                    }
                if (stillVisible || !pendingTask.needManuallyReceiveAward) {
                    continue
                }
                val receiveFallback = pendingTask.copy(status = "TO_RECEIVE")
                if (seenTaskKeys.add(receiveFallback.key())) {
                    Log.sesame("芝麻树🌳[回查未找到任务，尝试直接领取] ${receiveFallback.title} | candidates=${receiveFallback.describeCandidates()}")
                    target.add(receiveFallback.toTaskFlowItem("pending.sendFallback", syntheticReceive = true))
                }
            }
        }

        private fun ZhimaTreeTaskRef.toTaskFlowItem(
            sourceName: String,
            syntheticReceive: Boolean = false,
            sourceTask: JSONObject? = null,
        ): TaskFlowItem {
            val raw =
                JSONObject(sourceTask?.toString() ?: "{}")
                    .put("title", title)
                    .put("prizeName", prizeName)
                    .put("status", status)
                    .put("taskId", taskId ?: "")
                    .put("taskIdCandidates", JSONArray(taskIdCandidates))
                    .put("needSignUp", needSignUp)
                    .put("needManuallyReceiveAward", needManuallyReceiveAward)
                    .put("templateCode", templateCode)
                    .put("appletType", appletType)
                    .put("taskType", taskType)
                    .put("taskMaterialType", taskMaterialType)
                    .put("taskChannel", taskChannel)
                    .put("chInfo", sourceTask?.optString("chInfo") ?: chInfo)
                    .put("refer", refer)
                    .put("playInfo", playInfo)
                    .put("appId", sourceTask?.optString("appId") ?: appId)
                    .put("_sourceList", sourceName)
                    .put("_syntheticReceive", syntheticReceive)
            val safeTaskId = taskId.orEmpty()
            return TaskFlowItem(
                id = safeTaskId,
                title = title,
                status = status,
                type = "ZHIMA_TREE_TASK",
                actionType = "rentGreenTaskFinish",
                blacklistKeys = listOf(safeTaskId).filter { it.isNotBlank() },
                raw = raw,
                progress = prizeName,
            )
        }

        private fun ZhimaTreeAdTaskRef.toTaskFlowItem(sourceName: String, purificationScore: Long = -1L): TaskFlowItem {
            val raw =
                JSONObject()
                    .put("rewardText", rewardText)
                    .put("bizId", bizId)
                    .put("spaceCode", spaceCode ?: "")
                    .put("_sourceList", sourceName)
            return TaskFlowItem(
                id = if (sourceName == "home.homeSpaceResultList") spaceCode.orEmpty().ifBlank { bizId } else bizId,
                title = title,
                status = "WAIT_COMPLETE",
                type = "AD_TASK",
                actionType = "AD_TASK",
                blacklistKeys = listOf(bizId, spaceCode.orEmpty()).filter { it.isNotBlank() },
                raw = raw,
                progress = if (sourceName == "home.homeSpaceResultList") purificationScore.toString() else rewardText,
            )
        }

        private fun TaskFlowItem.toZhimaTreeTaskRef(): ZhimaTreeTaskRef {
            val raw = raw ?: JSONObject()
            val taskContext = resolveZhimaTreeTaskContext(raw)
            val candidatesJson = raw.optJSONArray("taskIdCandidates")
            val candidates = mutableListOf<String>()
            if (candidatesJson != null) {
                for (i in 0..<candidatesJson.length()) {
                    candidates.add(candidatesJson.optString(i))
                }
            }
            return ZhimaTreeTaskRef(
                title = title,
                prizeName = raw.optString("prizeName"),
                status = status,
                taskId = normalizeZhimaTreeTaskId(raw.optString("taskId").ifBlank { id }),
                taskIdCandidates = candidates.ifEmpty { listOf(id) },
                needSignUp = raw.optBoolean("needSignUp", false),
                needManuallyReceiveAward = raw.optBoolean("needManuallyReceiveAward", true),
                templateCode = raw.optString("templateCode"),
                appletType = raw.optString("appletType"),
                taskType = raw.optString("taskType"),
                taskMaterialType = raw.optString("taskMaterialType"),
                taskChannel = raw.optString("taskChannel"),
                chInfo = taskContext.chInfo,
                refer = raw.optString("refer"),
                playInfo = raw.optString("playInfo"),
                appId = taskContext.appId,
                sourceName = raw.optString("_sourceList"),
            )
        }

        private fun ZhimaTreeTaskRef.key(): String = (taskId ?: title) + "|" + title + "|" + prizeName

        private fun zhimaTreeTaskKey(item: TaskFlowItem): String = item.toZhimaTreeTaskRef().key()

        private fun missingZhimaTreeTaskIdResult(
            item: TaskFlowItem,
            action: String,
        ): TaskFlowActionResult =
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                code = "TASK_ID_EMPTY",
                message = "芝麻树任务ID为空",
                rpc = "AntSesameCreditRpcCall.rentGreenTaskFinish",
                detail = zhimaTreeActionDetail(item, action),
            )

        private fun zhimaTreeActionFailureResult(
            item: TaskFlowItem,
            stageCode: String,
            actionResult: ZhimaTreeActionResult,
        ): TaskFlowActionResult {
            val response = actionResult.response
            val code =
                response
                    ?.optString("errorCode")
                    .orEmpty()
                    .ifBlank { response?.optString("resultCode").orEmpty() }
                    .ifBlank { response?.optString("code").orEmpty() }
            val message =
                response
                    ?.let { extractZhimaTreeActionFailureMessage(it) }
                    .orEmpty()
                    .ifBlank { actionResult.rawResponse.orEmpty() }
            val failureType = classifyZhimaTreeTaskFailure(response)
            return TaskFlowActionResult.failure(
                failureType = failureType,
                code = code,
                message = message,
                rpc = "AntSesameCreditRpcCall.rentGreenTaskFinish",
                raw = actionResult.rawResponse.orEmpty(),
                detail = zhimaTreeActionDetail(item, stageCode),
            )
        }

        private fun zhimaTreePendingSendResult(
            item: TaskFlowItem,
            taskRef: ZhimaTreeTaskRef,
            stageCode: String,
        ): TaskFlowActionResult =
            TaskFlowActionResult.defer(
                deferredReason = DeferredReason.STATE_CONFIRMATION,
                message = "send已发起，等待服务端状态确认",
                rpc = "AntSesameCreditRpcCall.rentGreenTaskFinish",
                detail = zhimaTreeActionDetail(item, stageCode) + " pendingSend=${taskRef.key()}",
                refreshAfterAction = true,
                progressChanged = true,
            )

        private fun zhimaTreeActionDetail(
            item: TaskFlowItem,
            action: String,
        ): String {
            val raw = item.raw
            return "taskId=${item.id} taskName=${item.title} action=$action " +
                "prize=${raw?.optString("prizeName").orEmpty()} " +
                "templateCode=${raw?.optString("templateCode").orEmpty()} " +
                "appletType=${raw?.optString("appletType").orEmpty()} " +
                "taskType=${raw?.optString("taskType").orEmpty()} " +
                "taskMaterialType=${raw?.optString("taskMaterialType").orEmpty()} " +
                "taskChannel=${raw?.optString("taskChannel").orEmpty()} " +
                "chInfo=${raw?.optString("chInfo").orEmpty()} " +
                "refer=${raw?.optString("refer").orEmpty()} " +
                "playInfo=${raw?.optString("playInfo").orEmpty()} " +
                "appId=${raw?.optString("appId").orEmpty()} " +
                "candidates=${raw?.optJSONArray("taskIdCandidates") ?: JSONArray()} " +
                "source=${raw?.optString("_sourceList").orEmpty()}"
        }

        private fun logZhimaTreeSkipOnce(
            item: TaskFlowItem,
            reason: String,
        ) {
            val key = "$reason|${item.id}|${item.title}"
            if (loggedSkipKeys.add(key)) {
                Log.sesame("芝麻树🌳[$reason] ${item.title} | candidates=${item.raw?.optJSONArray("taskIdCandidates") ?: JSONArray()}")
            }
        }

        private fun tryDelegateZhimaTreePushModelSend(
            item: TaskFlowItem,
            taskRef: ZhimaTreeTaskRef,
        ): TaskFlowActionResult? {
            val snapshot = findZhimaTreePushModelDelegate(taskRef) ?: return null
            if (snapshot.completed) {
                pendingSentTaskRefs[taskRef.key()] = taskRef
                Log.sesame("芝麻树🌳[任务已完成] ${taskRef.title} -> recordId=${snapshot.recordId}")
                return zhimaTreePendingSendResult(item, taskRef, "delegatePushActivity")
            }
            val finishRes = AntSesameCreditRpcCall.finishSesameTask(snapshot.recordId)
            val responseObj =
                parseJSONObjectOrNull(finishRes)
                    ?: return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        message = "pushActivity返回空或无法解析",
                        rpc = "AntSesameCreditRpcCall.finishSesameTask",
                        raw = finishRes,
                        detail = zhimaTreeActionDetail(item, "delegatePushActivity"),
                    )
            if (ResChecker.checkRes(TAG, responseObj)) {
                markSesamePushModelTaskFinished(snapshot.recordId)
                pendingSentTaskRefs[taskRef.key()] = taskRef
                Log.sesame("芝麻树🌳[继续处理任务] ${taskRef.title} -> recordId=${snapshot.recordId}")
                return zhimaTreePendingSendResult(item, taskRef, "delegatePushActivity")
            }
            val code =
                responseObj
                    .optString("errorCode")
                    .ifBlank { responseObj.optString("resultCode") }
                    .ifBlank { responseObj.optString("code") }
            val message =
                responseObj
                    .optString("resultView")
                    .ifBlank { responseObj.optString("errorMsg") }
                    .ifBlank { responseObj.optString("errorMessage") }
                    .ifBlank { finishRes }
            val failureType =
                when {
                    code == "20020012" && explicitZhimaTreeRetryable(responseObj) == false -> {
                        TaskRpcFailureType.NON_RETRYABLE_INVALID
                    }

                    code in setOf("TASK_ID_INVALID", "PROMISE_TEMPLATE_NOT_EXIST") -> {
                        TaskRpcFailureType.NON_RETRYABLE_INVALID
                    }

                    else -> {
                        classifyZhimaTreeTaskFailure(responseObj)
                    }
                }
            return TaskFlowActionResult.failure(
                failureType = failureType,
                code = code,
                message = message,
                rpc = "AntSesameCreditRpcCall.finishSesameTask",
                raw = finishRes,
                detail = zhimaTreeActionDetail(item, "delegatePushActivity"),
            )
        }
    }

    private fun extractZhimaTreeAdTaskContent(spaceObject: JSONObject): JSONObject? =
        when (val content = spaceObject.opt("content")) {
            is JSONObject -> content
            is String -> parseJSONObjectOrNull(content) ?: spaceObject
            else -> spaceObject
        }

    private fun buildZhimaTreeAdTaskRef(
        adTask: JSONObject,
        listSpaceCode: String,
    ): ZhimaTreeAdTaskRef? {
        val logExtMap = adTask.optJSONObject("logExtMap")
        val schemaJson = parseJSONObjectOrNull(adTask.optString("schemaJson"))
        val clickThroughUrl =
            adTask
                .optString("clickThroughUrl")
                .ifBlank { schemaJson?.optString("url").orEmpty() }
        val rewardAmount =
            schemaJson
                ?.optString("taskRewardAmount")
                .orEmpty()
                .ifBlank { adTask.optString("rewardNum") }
                .ifBlank { logExtMap?.optString("rewardNum").orEmpty() }
        val spaceCode =
            resolveAdTaskSpaceCode(
                logExtMap,
                clickThroughUrl,
                fallbackSpaceCode = listSpaceCode,
                fallbackRewardNum = rewardAmount,
            )
        val bizId =
            logExtMap
                ?.optString("bizId")
                .orEmpty()
                .ifBlank { adTask.optString("xlightBizId") }
                .ifBlank { adTask.optString("bizId") }
                .ifBlank { schemaJson?.optString("adBizId").orEmpty() }
                .ifBlank { extractQueryParam(clickThroughUrl, "bizId").orEmpty() }
                .ifBlank { extractAdRenderConfigValue(spaceCode, "bizId") }
        if (bizId.isBlank()) {
            return null
        }
        val title =
            schemaJson
                ?.optString("taskMainTitle")
                .orEmpty()
                .ifBlank { schemaJson?.optString("title").orEmpty() }
                .ifBlank { adTask.optString("title") }
                .ifBlank { "芝麻树广告浏览任务" }
        val renderRewardAmount =
            rewardAmount.ifBlank {
                extractAdRenderConfigValue(spaceCode, "rewardNum")
            }
        val rewardText =
            if (renderRewardAmount.isBlank()) {
                "奖励已领取"
            } else if (renderRewardAmount.contains("净化") || renderRewardAmount.contains("能量")) {
                renderRewardAmount
            } else {
                renderRewardAmount + "净化值"
            }
        return ZhimaTreeAdTaskRef(
            title = title,
            rewardText = rewardText,
            bizId = bizId,
            spaceCode = spaceCode,
        )
    }

    private fun finishZhimaTreeAdTaskResult(taskRef: ZhimaTreeAdTaskRef): TaskFlowActionResult {
        val spaceCode = taskRef.spaceCode
        if (spaceCode.isNullOrBlank()) {
            Log.sesame("芝麻树🌳[广告任务缺少浏览配置] ${taskRef.title} | bizId=${taskRef.bizId}")
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                code = "SPACE_CODE_EMPTY",
                message = "广告任务缺少浏览配置",
                rpc = "AntSesameCreditRpcCall.adTaskApplayerQuery",
                detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adLayer",
            )
        }
        return try {
            Log.sesame("芝麻树🌳[广告任务准备] ${taskRef.title}")
            val layerRes = AntSesameCreditRpcCall.adTaskApplayerQuery(spaceCode)
            val layerJo = JSONObject(layerRes)
            if (!ResChecker.checkRes(TAG, layerJo) && "0" != layerJo.optString("errCode")) {
                val layerMsg = buildSesameRpcMessage(layerJo, layerRes)
                if (isAdTaskRetryable(layerJo)) {
                    Log.sesame("芝麻树🌳[广告浏览配置暂时不可用] ${taskRef.title} - $layerMsg")
                    return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        code = layerJo.optString("errorCode", layerJo.optString("resultCode", layerJo.optString("errCode", ""))),
                        message = layerMsg,
                        rpc = "AntSesameCreditRpcCall.adTaskApplayerQuery",
                        raw = layerRes,
                        detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adLayer",
                    )
                } else {
                    Log.error(TAG, "芝麻树🌳[广告浏览配置失败] ${taskRef.title} - $layerMsg")
                    val layerCode = layerJo.optString("errorCode", layerJo.optString("resultCode", layerJo.optString("errCode", "")))
                    return TaskFlowActionResult.failure(
                        failureType = classifySesameTaskFailure(layerCode, layerJo),
                        code = layerCode,
                        message = layerMsg,
                        rpc = "AntSesameCreditRpcCall.adTaskApplayerQuery",
                        raw = layerRes,
                        detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adLayer",
                    )
                }
            }
            val finishRes = AntSesameCreditRpcCall.taskFinish(taskRef.bizId, includeExtendInfo = false)
            val finishJo = JSONObject(finishRes)
            if (isAdTaskFinishSuccess(finishJo)) {
                Log.sesame("芝麻树🌳[广告完成请求已接受] ${taskRef.title}，等待奖励回查")
                return TaskFlowActionResult.success()
            }
            val finishMsg = buildSesameRpcMessage(finishJo, finishRes)
            val finishCode = finishJo.optString("errorCode", finishJo.optString("resultCode", finishJo.optString("errCode", "")))
            if (isSesameAdTaskAlreadyFinished(finishJo)) {
                Log.sesame("芝麻树🌳[广告任务已完成，跳过重复上报] ${taskRef.title} - $finishMsg")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.TERMINAL_DONE,
                    code = finishCode,
                    message = finishMsg,
                    rpc = "AntSesameCreditRpcCall.taskFinish",
                    raw = finishRes,
                    detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adFinish",
                )
            }
            if (isAdTaskRetryable(finishJo)) {
                Log.sesame("芝麻树🌳[广告任务暂时未完成] ${taskRef.title} - $finishMsg")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    code = finishCode,
                    message = finishMsg,
                    rpc = "AntSesameCreditRpcCall.taskFinish",
                    raw = finishRes,
                    detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adFinish",
                )
            } else {
                Log.error(TAG, "芝麻树🌳[广告任务上报失败] ${taskRef.title} - $finishMsg")
                return TaskFlowActionResult.failure(
                    failureType = classifySesameTaskFailure(finishCode, finishJo),
                    code = finishCode,
                    message = finishMsg,
                    rpc = "AntSesameCreditRpcCall.taskFinish",
                    raw = finishRes,
                    detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adFinish",
                )
            }
        } catch (t: Throwable) {
            Log.printStackTrace("$TAG.finishZhimaTreeAdTask", t)
            TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = t.message.orEmpty(),
                rpc = "AntSesameCredit.finishZhimaTreeAdTask",
                raw = t.toString(),
                detail = "module=$sesameCreditTaskBlacklistModule taskId=${taskRef.bizId} taskName=${taskRef.title} action=adFinish",
            )
        }
    }

    private fun buildZhimaTreeTaskRef(
        task: JSONObject,
        sourceName: String,
    ): ZhimaTreeTaskRef? {
        val taskBaseInfo = task.optJSONObject("taskBaseInfo") ?: return null
        val taskMaterial = task.optJSONObject("taskMaterial")
        val morphoDetail =
            task
                .optJSONObject("taskExtProps")
                ?.opt("TASK_MORPHO_DETAIL")
                ?.let { detail ->
                    when (detail) {
                        is JSONObject -> detail
                        is String -> parseJSONObjectOrNull(detail)
                        else -> null
                    }
                }
        val taskIdCandidates = collectZhimaTreeTaskIdCandidates(task, taskBaseInfo)
        val taskId = taskIdCandidates.mapNotNull { normalizeZhimaTreeTaskId(it) }.firstOrNull()
        val title = resolveZhimaTreeTaskTitle(task, taskBaseInfo, taskId ?: "未知任务")
        val taskContext = resolveZhimaTreeTaskContext(task, taskBaseInfo, taskMaterial, morphoDetail)
        val playInfo = resolveZhimaTreeTaskPlayInfo(task, taskBaseInfo, taskMaterial, morphoDetail)
        return ZhimaTreeTaskRef(
            title = title,
            prizeName = getPrizeName(task),
            status = task.optString("taskProcessStatus"),
            taskId = taskId,
            taskIdCandidates = taskIdCandidates,
            needSignUp = resolveZhimaTreeNeedSignUp(task),
            needManuallyReceiveAward = task.optBoolean("needManuallyReceiveAward", true),
            templateCode = taskBaseInfo.optString("templateCode"),
            appletType = taskBaseInfo.optString("appletType"),
            taskType = task.optString("taskType"),
            taskMaterialType =
                taskMaterial
                    ?.optString("taskType")
                    .orEmpty()
                    .ifBlank { morphoDetail?.optString("taskType").orEmpty() },
            taskChannel = resolveZhimaTreeTaskChannel(task, taskBaseInfo, taskMaterial, morphoDetail),
            chInfo = taskContext.chInfo,
            refer = taskContext.refer,
            playInfo = playInfo,
            appId = taskContext.appId,
            sourceName = sourceName,
        )
    }

    private fun resolveZhimaTreeTaskTitle(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        defaultTitle: String,
    ): String {
        val taskMaterial = task.optJSONObject("taskMaterial")
        val morphoDetail =
            task
                .optJSONObject("taskExtProps")
                ?.opt("TASK_MORPHO_DETAIL")
                ?.let { detail ->
                    when (detail) {
                        is JSONObject -> detail
                        is String -> parseJSONObjectOrNull(detail)
                        else -> null
                    }
                }
        return taskMaterial
            ?.optString("title")
            .orEmpty()
            .ifBlank { morphoDetail?.optString("title").orEmpty() }
            .ifBlank { taskBaseInfo.optString("appletName") }
            .ifBlank { taskBaseInfo.optString("title") }
            .ifBlank { defaultTitle }
    }

    private fun resolveZhimaTreeNeedSignUp(task: JSONObject): Boolean {
        if (task.optBoolean("needSignUp", false)) {
            return true
        }
        val taskExtProps = task.optJSONObject("taskExtProps") ?: return false
        return taskExtProps.optBoolean("needSignUp", false) ||
            taskExtProps.optString("needSignUp").equals("true", ignoreCase = true)
    }

    private fun resolveZhimaTreeTaskChannel(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
    ): String =
        task
            .optString("taskChannel")
            .trim()
            .ifBlank { taskBaseInfo.optString("taskChannel").trim() }
            .ifBlank { taskMaterial?.optString("taskChannel").orEmpty().trim() }
            .ifBlank { morphoDetail?.optString("taskChannel").orEmpty().trim() }

    private fun resolveZhimaTreeTaskContext(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
    ): ZhimaTreeTaskContext {
        val urlCandidates = collectZhimaTreeTaskUrlCandidates(task, taskBaseInfo, taskMaterial, morphoDetail)
        val chInfo = resolveZhimaTreeTaskChInfo(task, taskBaseInfo, taskMaterial, morphoDetail, urlCandidates)
        return ZhimaTreeTaskContext(
            appId = resolveZhimaTreeTaskAppId(task, taskBaseInfo, taskMaterial, morphoDetail, chInfo, urlCandidates),
            chInfo = chInfo,
            refer = resolveZhimaTreeTaskRefer(task, taskBaseInfo, taskMaterial, morphoDetail, chInfo),
            urlCandidates = urlCandidates,
        )
    }

    private fun resolveZhimaTreeTaskContext(task: JSONObject): ZhimaTreeTaskContext {
        val taskBaseInfo = task.optJSONObject("taskBaseInfo") ?: JSONObject()
        val taskMaterial = task.optJSONObject("taskMaterial")
        val morphoDetail =
            task
                .optJSONObject("taskExtProps")
                ?.opt("TASK_MORPHO_DETAIL")
                ?.let { detail ->
                    when (detail) {
                        is JSONObject -> detail
                        is String -> parseJSONObjectOrNull(detail)
                        else -> null
                    }
                }
        return resolveZhimaTreeTaskContext(task, taskBaseInfo, taskMaterial, morphoDetail)
    }

    private fun collectZhimaTreeTaskUrlCandidates(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
    ): List<String> {
        val urlCandidates = linkedSetOf<String>()
        val targetUrl = task.optString("targetUrl").ifBlank { taskMaterial?.optString("targetUrl").orEmpty() }
        val schema = task.optString("schema").ifBlank { taskMaterial?.optString("schema").orEmpty() }
        sequenceOf(
            taskMaterial?.optString("jumpUrl").orEmpty(),
            morphoDetail?.optString("jumpUrl").orEmpty(),
            task.optString("actionUrl"),
            targetUrl,
            schema,
            taskBaseInfo.optString("appletSchema"),
        ).map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach(urlCandidates::add)
        return urlCandidates.toList()
    }

    private fun resolveZhimaTreeTaskChInfo(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
        urlCandidates: List<String>,
    ): String {
        val explicitChInfo =
            sequenceOf(
                task.optString("chInfo"),
                taskBaseInfo.optString("chInfo"),
                taskMaterial?.optString("chInfo").orEmpty(),
                morphoDetail?.optString("chInfo").orEmpty(),
                task.optJSONObject("taskParticipateExtInfo")?.optString("chInfo").orEmpty(),
            ).map { it.trim() }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
        if (explicitChInfo.isNotBlank()) {
            return explicitChInfo
        }
        val derivedChInfo =
            urlCandidates
                .asSequence()
                .mapNotNull { extractQueryParam(it, "chInfo") }
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() && (it.startsWith("ch_url-") || it.startsWith("ch_appid-")) }
                .orEmpty()
        return derivedChInfo.ifBlank { AntSesameCreditRpcCall.ZHIMATREE_CH_INFO }
    }

    private fun resolveZhimaTreeTaskAppId(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
        chInfo: String,
        urlCandidates: List<String>,
    ): String =
        sequenceOf(
            taskBaseInfo.optString("appId"),
            task.optString("appId"),
            taskMaterial?.optString("appId").orEmpty(),
            morphoDetail?.optString("appId").orEmpty(),
            extractSesameAppId(chInfo),
        ).map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .ifBlank {
                urlCandidates
                    .asSequence()
                    .map(::extractSesameAppId)
                    .map { it.trim() }
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()
            }

    private fun resolveZhimaTreeTaskRefer(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
        chInfo: String,
    ): String =
        sequenceOf(
            task.optString("refer"),
            taskBaseInfo.optString("refer"),
            taskMaterial?.optString("refer").orEmpty(),
            morphoDetail?.optString("refer").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("refer").orEmpty(),
        ).map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            ?: buildZhimaTreeReferFromChInfo(chInfo)

    private fun buildZhimaTreeReferFromChInfo(chInfo: String): String {
        if (chInfo.isBlank() ||
            chInfo.contains("://") ||
            chInfo.contains("caprMode=") ||
            chInfo.startsWith("alipays://")
        ) {
            return AntSesameCreditRpcCall.ZHIMATREE_REFER
        }
        return "https://render.alipay.com/p/yuyan/180020010001288004/zmTree.html?caprMode=sync&chInfo=$chInfo"
    }

    private fun resolveZhimaTreeTaskPlayInfo(
        task: JSONObject,
        taskBaseInfo: JSONObject,
        taskMaterial: JSONObject?,
        morphoDetail: JSONObject?,
    ): String =
        sequenceOf(
            task.optString("playInfo"),
            taskBaseInfo.optString("playInfo"),
            taskMaterial?.optString("playInfo").orEmpty(),
            morphoDetail?.optString("playInfo").orEmpty(),
            task.optJSONObject("taskParticipateExtInfo")?.optString("playInfo").orEmpty(),
        ).map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .ifBlank { AntSesameCreditRpcCall.ZHIMATREE_PLAY_INFO }

    private fun normalizeZhimaTreeTaskId(rawTaskId: String?): String? {
        val normalized = rawTaskId?.trim().orEmpty()
        if (normalized.isBlank() || normalized.equals("null", ignoreCase = true)) {
            return null
        }
        if (normalized == "{}" || normalized == "[]") {
            return null
        }
        if ((normalized.startsWith("{") && normalized.endsWith("}")) ||
            (normalized.startsWith("[") && normalized.endsWith("]"))
        ) {
            return null
        }
        return normalized
    }

    private fun collectZhimaTreeTaskIdCandidates(
        task: JSONObject,
        taskBaseInfo: JSONObject,
    ): List<String> =
        sequenceOf(
            taskBaseInfo.opt("appletId"),
            taskBaseInfo.opt("taskId"),
            taskBaseInfo.opt("appId"),
            task.opt("taskId"),
            task.opt("appletId"),
            task.opt("appId"),
        ).filterNotNull()
            .map { candidate ->
                when (candidate) {
                    JSONObject.NULL -> ""
                    is String -> candidate
                    else -> candidate.toString()
                }
            }.toList()

    private fun isSameZhimaTreeTask(
        originalTask: ZhimaTreeTaskRef,
        refreshedTask: ZhimaTreeTaskRef,
        requireSameTaskId: Boolean,
    ): Boolean {
        if (refreshedTask.title != originalTask.title) {
            return false
        }
        val prizeMatched =
            originalTask.prizeName.isEmpty() ||
                refreshedTask.prizeName.isEmpty() ||
                refreshedTask.prizeName == originalTask.prizeName
        if (!prizeMatched) {
            return false
        }
        if (!requireSameTaskId || originalTask.taskId == null) {
            return true
        }
        return refreshedTask.taskIdCandidates
            .mapNotNull(::normalizeZhimaTreeTaskId)
            .any { it == originalTask.taskId }
    }

    private fun buildZhimaTreeSuccessLog(
        action: String,
        taskRef: ZhimaTreeTaskRef,
    ): String =
        "芝麻树🌳[$action] " + taskRef.title + " #" +
            taskRef.prizeName.ifEmpty { "奖励已领取" }

    private fun classifyZhimaTreeActionFailure(response: JSONObject?): String {
        val code =
            response
                ?.optString("errorCode")
                .orEmpty()
                .ifBlank { response?.optString("resultCode").orEmpty() }
                .ifBlank { response?.optString("code").orEmpty() }
        return when (code) {
            "TASK_ALREADY_FINISHED",
            "TASK_HAS_FINISHED",
            "REPEAT_FINISH",
            "REPEAT_REWARD",
            -> {
                "duplicate_or_already_done"
            }

            "20020012" -> {
                "rpc_failed"
            }

            "10001011" -> {
                "business_limited"
            }

            "10000702" -> {
                "business_restricted"
            }

            else -> {
                when {
                    explicitZhimaTreeRetryable(response) == false -> "non_retryable"

                    else -> "rpc_failed"
                }
            }
        }
    }

    private fun classifyZhimaTreeTaskFailure(response: JSONObject?): TaskRpcFailureType {
        if (response == null) {
            return TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
        }
        val code =
            response
                .optString("errorCode")
                .ifBlank { response.optString("resultCode") }
                .ifBlank { response.optString("code") }
        return when (classifyZhimaTreeActionFailure(response)) {
            "duplicate_or_already_done" -> {
                TaskRpcFailureType.TERMINAL_DONE
            }

            "business_limited",
            "business_restricted",
            "risk_limited",
            -> {
                TaskRpcFailureType.BUSINESS_LIMIT
            }

            "parameter_invalid",
            "non_retryable",
            -> {
                TaskRpcFailureType.NON_RETRYABLE_INVALID
            }

            else -> {
                when {
                    code == "20020012" && explicitZhimaTreeRetryable(response) == false -> {
                        TaskRpcFailureType.NON_RETRYABLE_INVALID
                    }

                    code == "400000040" -> {
                        TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
                    }

                    code in setOf("3000", "REMOTE_INVOKE_EXCEPTION", "SYSTEM_BUSY", "NETWORK_ERROR") ||
                        explicitZhimaTreeRetryable(response) == true -> {
                        TaskRpcFailureType.RETRYABLE_RPC
                    }

                    else -> {
                        TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
                    }
                }
            }
        }
    }

    private fun explicitZhimaTreeRetryable(response: JSONObject?): Boolean? {
        val payload = response ?: return null
        payload.optJSONObject("resData")?.let { nested ->
            return explicitZhimaTreeRetryable(nested)
        }
        for (key in listOf("retryable", "retriable", "canRetry", "needRetry")) {
            if (payload.has(key) && !payload.isNull(key)) {
                return payload.optBoolean(key, false)
            }
        }
        return null
    }

    private fun extractZhimaTreeActionFailureMessage(response: JSONObject): String =
        response
            .optString("errorMsg")
            .ifBlank { response.optString("errorMessage") }
            .ifBlank { response.optString("resultDesc") }
            .ifBlank { response.optString("resultView") }
            .ifBlank { response.optString("desc") }
            .ifBlank { response.optString("memo") }

    /**
     * 获取任务奖励名称
     */
    private fun getPrizeName(task: JSONObject): String {
        var prizeName = ""
        try {
            var prizes = task.optJSONArray("validPrizeDetailDTO")
            if (prizes == null || prizes.length() == 0) {
                prizes = task.optJSONArray("prizeDetailDTOList")
            }

            if (prizes != null && prizes.length() > 0) {
                val prizeBase = prizes.getJSONObject(0).optJSONObject("prizeBaseInfoDTO")
                if (prizeBase != null) {
                    val rawName = prizeBase.optString("prizeName", "")

                    if (rawName.contains("能量")) {
                        val p = Pattern.compile("(森林)?能量(\\d+g?)")
                        val m = p.matcher(rawName)
                        if (m.find()) {
                            prizeName = m.group(0) ?: ""
                        } else {
                            prizeName = rawName
                        }
                    } else if (rawName.contains("净化值")) {
                        val p = Pattern.compile("(\\d+净化值|净化值\\d+)")
                        val m = p.matcher(rawName)
                        if (m.find()) {
                            prizeName = m.group(1) ?: ""
                        } else {
                            prizeName = rawName
                        }
                    } else {
                        prizeName = rawName
                    }
                }
            }

            // 如果没找到 PrizeDTO，尝试从 taskExtProps 解析
            if (prizeName.isEmpty()) {
                val taskExtProps = task.optJSONObject("taskExtProps")
                if (taskExtProps != null && taskExtProps.has("TASK_MORPHO_DETAIL")) {
                    val detail = JSONObject(taskExtProps.getString("TASK_MORPHO_DETAIL"))
                    val `val` = detail.optString("finishOneTaskGetPurificationValue", "")
                    if (!`val`.isEmpty() && "0" != `val`) {
                        prizeName = `val` + "净化值"
                    }
                }
            }
        } catch (_: Exception) {
        }
        return prizeName
    }

    private fun doTaskActionResult(
        taskRef: ZhimaTreeTaskRef,
        stageCode: String?,
    ): ZhimaTreeActionResult {
        try {
            val safeTaskId =
                normalizeZhimaTreeTaskId(taskRef.taskId)
                    ?: return ZhimaTreeActionResult(false, null, null)
            val safeStageCode =
                stageCode?.takeIf { it.isNotBlank() }
                    ?: return ZhimaTreeActionResult(false, null, null)
            val carryRentContext =
                taskRef.sourceName == "rent.taskDetailList" &&
                    taskRef.taskChannel.equals("RENT", ignoreCase = true)
            val appletId = resolveZhimaTreeTaskAppletId(taskRef)
            val rawResponse =
                AntSesameCreditRpcCall.rentGreenTaskFinish(
                    taskId = safeTaskId,
                    stageCode = safeStageCode,
                    chInfo = taskRef.chInfo,
                    refer = taskRef.refer,
                    playInfo = taskRef.playInfo,
                    appletId = appletId,
                    userId = if (carryRentContext) UserMap.currentUid.orEmpty() else "",
                )
                    ?: return ZhimaTreeActionResult(false, null, null)
            val json = JSONObject(rawResponse)
            return ZhimaTreeActionResult(
                success = ResChecker.checkRes(TAG, json),
                response = json,
                rawResponse = rawResponse,
            )
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
            return ZhimaTreeActionResult(false, null, null)
        }
    }

    /**
     * 净化逻辑
     */
    private suspend fun doPurification(): Unit =
        CoroutineUtils.run {
            try {
                var previousClicks: Int? = null
                var completedClicks = 0
                while (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                    val homeRes = AntSesameCreditRpcCall.zhimaTreeHomePage() ?: return@run
                    val homeJson = JSONObject(homeRes)
                    if (!ResChecker.checkRes(TAG, homeJson)) return@run
                    val result = homeJson.optJSONObject("extInfo")?.optJSONObject("zhimaTreeHomePageQueryResult")
                        ?: return@run
                    val score = result.optInt("purificationScore", result.optInt("currentCleanNum", 0))
                    var treeCode = "ZHIMA_TREE"
                    var clicks = score / 100
                    val tree = result.optJSONArray("trees")?.optJSONObject(0)
                    if (tree != null) {
                        treeCode = tree.optString("treeCode", "ZHIMA_TREE")
                        val topLevel = tree.optInt("topLevel", 0)
                        if (topLevel > 0 && tree.optInt("treeLevel", 0) >= topLevel) {
                            Log.sesame("芝麻树🌳[已达本轮最高等级，停止净化]")
                            return@run
                        }
                        if (tree.has("remainPurificationClickNum")) {
                            clicks = max(0, tree.optInt("remainPurificationClickNum", clicks))
                        }
                    }
                    if (clicks <= 0) {
                        Log.sesame("芝麻树🌳[无需净化] 净化值不足（当前: ${score}g，可点击: ${clicks}次）")
                        return@run
                    }
                    if (previousClicks != null && clicks >= previousClicks) {
                        Log.sesame("芝麻树🌳[净化后剩余次数尚未减少] 保留回查，不重复净化")
                        return@run
                    }
                    val clearAreas = extractZhimaTreeClearAreas(result)
                    if (clearAreas.isEmpty()) {
                        Log.sesame("芝麻树🌳[净化区域缺失] 服务端返回可点击 $clicks 次，但未返回clearArea，保留后续重试机会")
                        return@run
                    }
                    previousClicks = clicks
                    val targetAreas = clearAreas.take(clicks)
                    Log.sesame("芝麻树🌳[开始净化] 可点击 $clicks 次，待清理 ${targetAreas.size} 处")
                    for ((index, area) in targetAreas.withIndex()) {
                        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return@run
                        val res = AntSesameCreditRpcCall.zhimaTreeCleanAndPush(treeCode, area.clearArea) ?: return@run
                        val json = JSONObject(res)
                        if (!ResChecker.checkRes(TAG, json)) return@run
                        val ext = json.optJSONObject("extInfo") ?: return@run
                        val cleanResult = ext.optJSONObject("zhimaTreeCleanAndPushResult")
                        var newScore = cleanResult?.optInt("purificationScore", -1) ?: -1
                        if (newScore == -1) {
                            newScore = ext.optInt("purificationScore", score - (index + 1) * 100)
                        }
                        val currentTreeInfo = cleanResult?.optJSONObject("currentTreeInfo")
                        val growth = currentTreeInfo?.optInt("scoreSummary", -1) ?: -1
                        val remainClicks = currentTreeInfo?.optInt("remainPurificationClickNum", -1) ?: -1
                        completedClicks++
                        var log = "芝麻树🌳[净化]第${completedClicks}次#${area.clearArea} | 剩:${newScore}g"
                        if (growth != -1) log += "|成长:$growth"
                        if (remainClicks != -1) log += "|剩余次数:$remainClicks"
                        Log.sesame("$log ✅")
                        val topLevel = currentTreeInfo?.optInt("topLevel", 0) ?: 0
                        if (remainClicks == 0 ||
                            (topLevel > 0 && (currentTreeInfo?.optInt("treeLevel", 0) ?: 0) >= topLevel)
                        ) return@run
                    }
                    // 当前区域清完后重新获取污染点，剩余次数不受首批区域数量限制。
                }
            } catch (e: Exception) {
                Log.printStackTrace(TAG, e)
            }
        }

    private fun extractZhimaTreeClearAreas(homeResult: JSONObject): List<ZhimaTreeClearArea> {
        val garbageMap = homeResult.optJSONObject("garbageMap") ?: return emptyList()
        val areas = mutableListOf<ZhimaTreeClearArea>()
        val seenAreas = linkedSetOf<String>()
        val typeKeys = garbageMap.keys()
        while (typeKeys.hasNext()) {
            val typeList = garbageMap.optJSONArray(typeKeys.next()) ?: continue
            for (typeIndex in 0 until typeList.length()) {
                val group = typeList.optJSONObject(typeIndex) ?: continue
                val groupArea = group.optString("subType")
                val groupSort = group.optInt("subShowSort", Int.MAX_VALUE)
                val garbageSubList = group.optJSONArray("garbageSubList")
                if (garbageSubList == null || garbageSubList.length() == 0) {
                    addZhimaTreeClearArea(areas, seenAreas, groupArea, groupSort)
                    continue
                }
                for (subIndex in 0 until garbageSubList.length()) {
                    val garbage = garbageSubList.optJSONObject(subIndex) ?: continue
                    val clearArea = garbage.optString("trashSubType").ifBlank { groupArea }
                    val sort =
                        garbage.optInt(
                            "trashClearSort",
                            garbage.optInt("trashSubShowSort", groupSort),
                        )
                    addZhimaTreeClearArea(areas, seenAreas, clearArea, sort)
                }
            }
        }
        return areas.sortedWith(compareBy<ZhimaTreeClearArea> { it.sort }.thenBy { it.clearArea })
    }

    private fun addZhimaTreeClearArea(
        areas: MutableList<ZhimaTreeClearArea>,
        seenAreas: MutableSet<String>,
        clearArea: String,
        sort: Int,
    ) {
        if (clearArea.isBlank() || !seenAreas.add(clearArea)) {
            return
        }
        areas.add(ZhimaTreeClearArea(clearArea, sort))
    }

    companion object {
        private val TAG: String = AntSesameCredit::class.java.simpleName
        private val RENT_PUSH_MODEL_SNAPSHOT_SOURCES =
            setOf(
                "daily.waitCompleteTaskVOS",
                "daily.waitJoinTaskVOS",
                "toCompleteVOS",
            )

        /**
         * 查询 + 自动领取可领取球（精简一行输出领取信息）
         */
        @SuppressLint("DefaultLocale")
        fun queryAndCollect() {
            try {
                val attemptedIds = mutableSetOf<String>()
                for (attempt in 0..2) {
                    if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return
                    val queryResp = AntSesameCreditRpcCall.Zmxy.queryScoreProgress()
                    if (queryResp.isEmpty()) return

                    val json = JSONObject(queryResp)
                    if (!ResChecker.checkRes(TAG, json)) {
                        if (attempt == 0) {
                            Log.sesame("攒芝麻分🎁[查询进度球失败，准备重试]")
                            continue
                        }
                        return
                    }

                    val source = json.optJSONArray("newProgressBallIds")
                    val newProgressBallIds = JSONArray()
                    for (index in 0 until (source?.length() ?: 0)) {
                        val id = source?.optString(index).orEmpty()
                        if (id.isNotBlank() && attemptedIds.add(id)) newProgressBallIds.put(id)
                    }
                    if (newProgressBallIds.length() == 0) {
                        if (attemptedIds.isEmpty()) {
                            Log.sesame("攒芝麻分🎁[进度锦囊暂无可领取进度球]")
                        }
                        return
                    }

                    val collectResp = AntSesameCreditRpcCall.Zmxy.collectProgressBall(newProgressBallIds) ?: return
                    val collectJson = JSONObject(collectResp)
                    if (isSesameProgressBallEmpty(collectJson)) {
                        Log.sesame("攒芝麻分🎁[进度锦囊暂无可领取进度球]")
                        return
                    }
                    if (!ResChecker.checkRes(TAG, collectJson)) {
                        Log.error(TAG, "攒芝麻分🎁[领取失败]#$collectResp")
                        continue
                    }

                    Log.sesame(
                        String.format(
                            "领取完成 → 本次加速进度: %d, 当前加速倍率: %.2f",
                            collectJson.optInt("collectedAccelerateProgress", -1),
                            collectJson.optDouble("currentAccelerateValue", -1.0),
                        ),
                    )
                }
            } catch (e: Exception) {
                Log.printStackTrace(TAG, "queryAndCollect err", e)
            }
        }

        /**
         * 检查是否满足运行芝麻信用任务的条件
         * @return bool
         */
        internal fun checkSesameCanRun(): Boolean {
            try {
                val s = AntSesameCreditRpcCall.queryHomeV8()
                val jo = JSONObject(s)
                if (ResChecker.checkRes(TAG, jo)) {
                    val entrance = jo.optJSONObject("entrance")
                    if (entrance != null && !entrance.optBoolean("openApp", true)) {
                        Log.sesame("芝麻信用💳[未开通，本轮跳过]")
                        return false
                    }
                    return true
                }
                Log.sesame("芝麻信用💳[V8首页探活失败，回退V7]")
            } catch (t: Throwable) {
                Log.sesame("芝麻信用💳[V8首页探活异常，回退V7]#${t.message}")
            }

            try {
                val s = AntSesameCreditRpcCall.queryHome()
                val jo = JSONObject(s)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error("$TAG.checkSesameCanRun.queryHomeV7", "芝麻信用💳[首页响应失败]#$s")
                    return false
                }
                val entrance = jo.optJSONObject("entrance")
                if (entrance != null && !entrance.optBoolean("openApp", true)) {
                    Log.sesame("芝麻信用💳[未开通，本轮跳过]")
                    return false
                }
                return true
            } catch (t: Throwable) {
                Log.printStackTrace("$TAG.checkSesameCanRun", t)
                return false
            }
        }

        private fun shouldSkipShareAssistSesameTask(task: JSONObject): Boolean =
            task.optBoolean("shareAssist", false)

        private fun isTransientSesameTaskError(errorCode: String): Boolean =
            errorCode in
                setOf(
                    "OP_REPEAT_CHECK",
                    "SYSTEM_BUSY",
                    "NETWORK_ERROR",
                    "COLLECT_CREDIT_FEEDBACK_FAILED",
                )

        private fun isSesameProgressBallEmpty(response: JSONObject): Boolean {
            val resultCode = response.optString("resultCode", response.optString("errorCode", ""))
            return resultCode == "INIT_SCORE_BALL_EMPTY" ||
                resultCode == "无可领取的信用球"
        }

        private fun isSesameAlchemyCapReached(response: JSONObject): Boolean {
            val resultCode = response.optString("resultCode", response.optString("errorCode", ""))
            return resultCode == "CAP_REACHED"
        }

        private fun buildSesameRpcMessage(
            response: JSONObject,
            rawResponse: String,
        ): String =
            sequenceOf(
                response.optString("resultView"),
                response.optString("resultDesc"),
                response.optString("errMsg"),
                response.optString("errorMessage"),
                response.optString("memo"),
                rawResponse,
            ).firstOrNull { it.isNotBlank() }.orEmpty()

        private fun parseJSONObjectOrNull(raw: String?): JSONObject? {
            val value = raw?.trim().orEmpty()
            if (value.isBlank() || !value.startsWith("{")) {
                return null
            }
            return try {
                JSONObject(value)
            } catch (_: Throwable) {
                null
            }
        }

        private fun decodeUrlComponentRepeated(
            value: String?,
            maxRounds: Int = 3,
        ): String {
            var current = value?.trim().orEmpty()
            if (current.isBlank()) {
                return ""
            }
            repeat(maxRounds) {
                val decoded =
                    try {
                        URLDecoder.decode(current, "UTF-8")
                    } catch (_: Throwable) {
                        return current
                    }
                if (decoded == current) {
                    return current
                }
                current = decoded
            }
            return current
        }

        private fun extractQueryParam(
            rawUrl: String?,
            name: String,
        ): String? {
            val url = rawUrl?.takeIf { it.isNotBlank() } ?: return null
            val marker = "$name="
            for (candidate in listOf(url, decodeUrlComponentRepeated(url))) {
                val startIndex = candidate.indexOf(marker)
                if (startIndex < 0) {
                    continue
                }
                val valueStart = startIndex + marker.length
                val valueEnd = candidate.indexOf('&', valueStart).takeIf { it >= 0 } ?: candidate.length
                val rawValue = candidate.substring(valueStart, valueEnd)
                val decodedValue = decodeUrlComponentRepeated(rawValue)
                if (decodedValue.isNotBlank()) {
                    return decodedValue
                }
            }
            return null
        }

        private fun buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey: String?): String? {
            val decoded = decodeUrlComponentRepeated(rawRenderConfigKey)
            if (decoded.isBlank()) {
                return null
            }
            return decoded.takeIf { it.contains("adPosId#") || it.contains("_duration=") }
        }

        private fun extractAdTaskSpaceCodeFromCdpQueryParams(rawUrl: String?): String? {
            val rawParams =
                extractQueryParam(rawUrl, "cdpQueryParams")
                    ?: extractQueryParam(rawUrl, "useCdpQueryParams")
                    ?: return null
            val params = parseJSONObjectOrNull(rawParams) ?: return null
            return buildAdTaskSpaceCodeFromRenderConfigKey(params.optString("spaceCode"))
                ?: buildAdTaskSpaceCodeFromRenderConfigKey(params.optString("renderConfigKey"))
        }

        private fun extractAdRenderConfigValue(
            rawRenderConfigKey: String?,
            key: String,
        ): String {
            val renderConfigKey =
                buildAdTaskSpaceCodeFromRenderConfigKey(rawRenderConfigKey)
                    ?: decodeUrlComponentRepeated(rawRenderConfigKey)
            if (renderConfigKey.isBlank()) {
                return ""
            }
            val prefix = "$key#"
            return renderConfigKey
                .split("##")
                .firstOrNull { it.startsWith(prefix) }
                ?.substring(prefix.length)
                .orEmpty()
        }

        private fun buildAdTaskSpaceCodeFromLogExtMap(
            logExtMap: JSONObject?,
            fallbackSpaceCode: String? = null,
            fallbackRewardNum: String? = null,
        ): String? {
            if (logExtMap == null) {
                return null
            }
            val adPositionId = logExtMap.optString("adPositionId")
            val taskType = logExtMap.optString("taskType")
            val mediaScene = logExtMap.optString("mediaScene").ifBlank { logExtMap.optString("ch") }
            val rewardNum = logExtMap.optString("rewardNum").ifBlank { fallbackRewardNum.orEmpty() }
            val spaceCode = logExtMap.optString("spaceCode").ifBlank { fallbackSpaceCode.orEmpty() }
            if (adPositionId.isBlank() || taskType.isBlank() || mediaScene.isBlank() ||
                rewardNum.isBlank() || spaceCode.isBlank()
            ) {
                return null
            }
            val sceneCode = logExtMap.optString("sceneCode")
            val expCode = logExtMap.optString("expCode").ifBlank { "null" }
            return "adPosId#$adPositionId##taskType#$taskType##sceneCode#$sceneCode" +
                "##mediaScene#$mediaScene##rewardNum#$rewardNum##spaceCode#$spaceCode##expCode#$expCode"
        }

        private fun resolveAdTaskSpaceCode(
            logExtMap: JSONObject?,
            actionUrl: String?,
            fallbackSpaceCode: String? = null,
            fallbackRewardNum: String? = null,
        ): String? {
            val candidates =
                listOf(
                    logExtMap?.optString("renderConfigKey"),
                    extractQueryParam(actionUrl, "renderConfigKey"),
                    extractAdTaskSpaceCodeFromCdpQueryParams(actionUrl),
                    logExtMap?.optString("spaceCode"),
                    fallbackSpaceCode,
                )
            for (candidate in candidates) {
                buildAdTaskSpaceCodeFromRenderConfigKey(candidate)?.let {
                    return it
                }
            }
            return buildAdTaskSpaceCodeFromLogExtMap(logExtMap, fallbackSpaceCode, fallbackRewardNum)
        }

        private fun resolveSesameAdTaskSpaceCode(
            task: JSONObject,
            logExtMap: JSONObject,
        ): String? {
            if ("LJCS" == task.optString("rewardType")) {
                val ch = logExtMap.optString("ch")
                val adPositionId = logExtMap.optString("adPositionId")
                if (ch.isNotBlank() && adPositionId.isNotBlank()) {
                    return "${ch}_${adPositionId}_duration=5"
                }
            }
            resolveAdTaskSpaceCode(
                logExtMap,
                task.optString("actionUrl"),
                fallbackRewardNum = task.optString("rewardAmount"),
            )?.let {
                return it
            }
            return null
        }

        private fun isAdTaskFinishSuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) ||
                "0" == response.optString("errCode") ||
                "SUCCESS".equals(response.optString("resultCode"), ignoreCase = true) ||
                "SUCCESS".equals(response.optString("errorCode"), ignoreCase = true)

        private fun isAdTaskRetryable(response: JSONObject): Boolean {
            val code =
                response.optString(
                    "errorCode",
                    response.optString("resultCode", response.optString("errCode", "")),
                )
            return explicitSesameTaskRetryable(response) == true || isTransientSesameTaskError(code)
        }

        private fun confirmAlchemyAdTaskFinished(
            adTaskBizId: String,
            taskTitle: String,
            logPrefix: String,
        ): Boolean? {
            return try {
                val lastOperateRes = AntSesameCreditRpcCall.queryLastOperateTask("alchemy")
                val lastOperateJo = JSONObject(lastOperateRes)
                if (!ResChecker.checkRes(TAG, lastOperateJo)) {
                    Log.sesame("$logPrefix[炼金次数回查失败]#$taskTitle - $lastOperateRes")
                    return null
                }
                val lastTask =
                    lastOperateJo
                        .optJSONObject("data")
                        ?.optJSONObject("lastOperateTaskVO")
                val matched =
                    lastTask?.optBoolean("finishFlag", false) == true &&
                        "LJCS" == lastTask.optString("rewardType") &&
                        (adTaskBizId.isBlank() || adTaskBizId == lastTask.optString("adTaskBizId"))
                if (!matched) {
                    Log.sesame("$logPrefix[炼金次数回查未确认]#$taskTitle | adTaskBizId=$adTaskBizId | last=$lastTask")
                    return false
                }
                true
            } catch (t: Throwable) {
                Log.printStackTrace("$TAG.confirmAlchemyAdTaskFinished", t)
                null
            }
        }

        private fun isSesameAdTaskAlreadyFinished(response: JSONObject): Boolean {
            val resultCode =
                response.optString(
                    "resultCode",
                    response.optString("errorCode", response.optString("errCode", "")),
                )
            return resultCode in
                setOf(
                    "TASK_ALREADY_FINISHED",
                    "TASK_HAS_FINISHED",
                    "REPEAT_FINISH",
                    "REPEAT_REWARD",
                )
        }

        private fun classifySesameTaskFailure(
            errorCode: String,
            response: JSONObject? = null,
        ): TaskRpcFailureType {
            val code = errorCode.trim()
            return when {
                code in setOf("TASK_ALREADY_FINISHED", "TASK_HAS_FINISHED", "REPEAT_FINISH", "REPEAT_REWARD") -> {
                    TaskRpcFailureType.TERMINAL_DONE
                }

                code in setOf(
                    "CAMP_TRIGGER_ERROR",
                    "OP_REPEAT_CHECK",
                    "PROMISE_TODAY_FINISH_TIMES_LIMIT",
                    "PROMISE_HAS_PROCESSING_TEMPLATE",
                    "104",
                ) -> {
                    TaskRpcFailureType.BUSINESS_LIMIT
                }

                code == "400000040" -> {
                    TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
                }

                code in setOf("TASK_ID_INVALID", "PROMISE_TEMPLATE_NOT_EXIST", "ILLEGAL_ARGUMENT") ||
                    (code == "20020012" && explicitSesameTaskRetryable(response) == false) ||
                    (isExplicitSesameTaskFailure(response) &&
                        explicitSesameTaskRetryable(response) == false) -> {
                    TaskRpcFailureType.NON_RETRYABLE_INVALID
                }

                code in
                    setOf(
                        "3000",
                        "REMOTE_INVOKE_EXCEPTION",
                        "SYSTEM_BUSY",
                        "NETWORK_ERROR",
                        "COLLECT_CREDIT_FEEDBACK_FAILED",
                    ) || explicitSesameTaskRetryable(response) == true -> {
                    TaskRpcFailureType.RETRYABLE_RPC
                }

                else -> {
                    TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
                }
            }
        }

        private fun explicitSesameTaskRetryable(response: JSONObject?): Boolean? {
            val payload = response ?: return null
            for (key in listOf("retryable", "retriable", "canRetry", "needRetry")) {
                if (payload.has(key) && !payload.isNull(key)) {
                    return payload.optBoolean(key, false)
                }
            }
            payload.optJSONObject("resData")?.let { nested ->
                return explicitSesameTaskRetryable(nested)
            }
            return null
        }

        private fun isExplicitSesameTaskFailure(response: JSONObject?): Boolean {
            val payload = response ?: return false
            if (payload.has("success") && !payload.isNull("success")) {
                return !payload.optBoolean("success", true)
            }
            if (payload.has("isSuccess") && !payload.isNull("isSuccess")) {
                return !payload.optBoolean("isSuccess", true)
            }
            return payload.optJSONObject("resData")?.let(::isExplicitSesameTaskFailure) ?: false
        }

        private fun joinSesameTask(
            taskTemplateId: String,
            sceneCode: String,
        ): Pair<String, JSONObject> {
            val joinRes = AntSesameCreditRpcCall.joinSesameTask(taskTemplateId, sceneCode)
            return joinRes to JSONObject(joinRes)
        }

        private fun reportSesameTaskFeedbackResult(
            task: JSONObject,
            taskTitle: String,
            logPrefix: String,
            moduleName: String,
            version: String,
            sceneCode: String,
            changeRewardType: String? = null,
        ): TaskFlowActionResult {
            val templateId = task.optString("templateId").trim()
            if (templateId.isBlank()) {
                Log.sesame("$logPrefix[任务回调缺少templateId]#$taskTitle")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
                    code = "TEMPLATE_ID_EMPTY",
                    message = "任务回调缺少templateId",
                    rpc = "AntSesameCreditRpcCall.feedBackSesameTask",
                    detail = "module=$moduleName taskId=$taskTitle taskName=$taskTitle action=feedback",
                )
            }

            val bizType = task.optString("bizType").trim()
            if (bizType.isBlank() || sceneCode.isBlank()) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "TASK_FEEDBACK_CONTRACT_EMPTY",
                    message = "任务回调缺少bizType或sceneCode",
                    rpc = "AntSesameCreditRpcCall.feedBackSesameTask",
                    detail = "module=$moduleName taskId=$templateId taskName=$taskTitle action=feedback",
                )
            }
            val feedbackRes = AntSesameCreditRpcCall.feedBackSesameTask(
                taskTemplateId = templateId,
                bizType = bizType,
                sceneCode = sceneCode,
                version = version,
                changeRewardType = changeRewardType,
            )
            val feedbackJo = parseJSONObjectOrNull(feedbackRes)
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "RESPONSE_PARSE_ERROR",
                    message = "任务回调响应无法解析",
                    rpc = "AntSesameCreditRpcCall.feedBackSesameTask",
                    raw = feedbackRes,
                    detail = "module=$moduleName taskId=$templateId taskName=$taskTitle action=feedback bizType=$bizType",
                )
            if (ResChecker.checkRes(TAG, feedbackJo)) {
                return TaskFlowActionResult(
                    success = true,
                    code = feedbackJo.optString("resultCode"),
                    rpc = "AntSesameCreditRpcCall.feedBackSesameTask",
                    raw = feedbackRes,
                    detail = "module=$moduleName taskId=$templateId taskName=$taskTitle action=feedback parameter=taskContract",
                )
            }

            val errorCode = feedbackJo.optString("errorCode", feedbackJo.optString("resultCode", ""))
            val resultView = buildSesameRpcMessage(feedbackJo, feedbackRes)
            Log.error(TAG, "$logPrefix[任务回调失败]#$taskTitle - $resultView")
            val failureType = classifySesameTaskFailure(errorCode, feedbackJo)
            return TaskFlowActionResult.failure(
                failureType = failureType,
                code = errorCode,
                message = resultView,
                rpc = "AntSesameCreditRpcCall.feedBackSesameTask",
                raw = feedbackRes,
                detail = "module=$moduleName taskId=$templateId taskName=$taskTitle action=feedback bizType=$bizType",
                stopCurrentRound = isSesameTaskFlowInterrupted(feedbackJo),
                continueCurrentRoundOnFailure = failureType == TaskRpcFailureType.RETRYABLE_RPC ||
                    failureType == TaskRpcFailureType.BUSINESS_LIMIT,
            )
        }

        private fun handleSesameAdTaskResult(
            task: JSONObject,
            taskTitle: String,
            logPrefix: String,
            moduleName: String,
        ): TaskFlowActionResult {
            val logExtMap = task.optJSONObject("logExtMap")
            if (logExtMap == null) {
                Log.sesame("$logPrefix[广告任务缺少logExtMap]#$taskTitle")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "LOG_EXT_MAP_EMPTY",
                    message = "广告任务缺少logExtMap",
                    rpc = "AntSesameCreditRpcCall.taskFinish",
                    detail = "module=$moduleName taskId=$taskTitle taskName=$taskTitle action=adFinish",
                )
            }
            val bizId = logExtMap.optString("bizId")
            if (bizId.isEmpty()) {
                Log.sesame("$logPrefix[广告任务缺少bizId]#$taskTitle")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "BIZ_ID_EMPTY",
                    message = "广告任务缺少bizId",
                    rpc = "AntSesameCreditRpcCall.taskFinish",
                    detail = "module=$moduleName taskId=$taskTitle taskName=$taskTitle action=adFinish",
                )
            }
            Log.sesame("$logPrefix[广告任务准备]#$taskTitle")
            val isAlchemyFreeCountTask = "LJCS" == task.optString("rewardType")
            val adTaskBizId = task.optString("adTaskBizId").ifEmpty { bizId }
            if (isAlchemyFreeCountTask) {
                val rewardRes = AntSesameCreditRpcCall.adRewardLjcs(adTaskBizId)
                val rewardJo = JSONObject(rewardRes)
                if (!ResChecker.checkRes(TAG, rewardJo)) {
                    val rewardMsg = buildSesameRpcMessage(rewardJo, rewardRes)
                    if (isSesameAdTaskAlreadyFinished(rewardJo)) {
                        Log.sesame("$logPrefix[炼金次数登记已完成，继续浏览上报]#$taskTitle - $rewardMsg")
                    } else if (isAdTaskRetryable(rewardJo)) {
                        Log.sesame("$logPrefix[炼金次数登记暂时不可用]#$taskTitle - $rewardMsg")
                        val rewardCode = rewardJo.optString("resultCode", rewardJo.optString("errorCode", ""))
                        return TaskFlowActionResult.failure(
                            failureType = TaskRpcFailureType.RETRYABLE_RPC,
                            code = rewardCode,
                            message = rewardMsg,
                            rpc = "AntSesameCreditRpcCall.adRewardLjcs",
                            raw = rewardRes,
                            detail = "module=$moduleName taskId=$bizId taskName=$taskTitle action=adRewardLjcs",
                        )
                    } else {
                        Log.error(TAG, "$logPrefix[炼金次数登记失败]#$taskTitle - $rewardMsg")
                        return TaskFlowActionResult.failure(
                            failureType =
                                classifySesameTaskFailure(
                                    rewardJo.optString("resultCode", rewardJo.optString("errorCode", "")),
                                    rewardJo,
                                ),
                            code = rewardJo.optString("resultCode", rewardJo.optString("errorCode", "")),
                            message = rewardMsg,
                            rpc = "AntSesameCreditRpcCall.adRewardLjcs",
                            raw = rewardRes,
                            detail = "module=$moduleName taskId=$bizId taskName=$taskTitle action=adRewardLjcs",
                        )
                    }
                }
            }
            val spaceCode = resolveSesameAdTaskSpaceCode(task, logExtMap)
            if (!spaceCode.isNullOrBlank()) {
                val layerRes = AntSesameCreditRpcCall.adTaskApplayerQuery(spaceCode)
                val layerResponse = JSONObject(layerRes)
                if (!ResChecker.checkRes(TAG, layerResponse) && "0" != layerResponse.optString("errCode")) {
                    val layerMsg = buildSesameRpcMessage(layerResponse, layerRes)
                    val layerCode =
                        layerResponse.optString(
                            "errorCode",
                            layerResponse.optString("resultCode", layerResponse.optString("errCode", "")),
                        )
                    if (isAdTaskRetryable(layerResponse)) {
                        Log.sesame("$logPrefix[广告浏览配置暂时不可用]#$taskTitle - $layerMsg")
                        return TaskFlowActionResult.failure(
                            failureType = TaskRpcFailureType.RETRYABLE_RPC,
                            code = layerCode,
                            message = layerMsg,
                            rpc = "AntSesameCreditRpcCall.adTaskApplayerQuery",
                            raw = layerRes,
                            detail = "module=$moduleName taskId=$bizId taskName=$taskTitle action=adLayer",
                        )
                    } else {
                        Log.error(TAG, "$logPrefix[广告浏览配置失败]#$taskTitle - code=$layerCode msg=$layerMsg")
                        return TaskFlowActionResult.failure(
                            failureType = classifySesameTaskFailure(layerCode, layerResponse),
                            code = layerCode,
                            message = layerMsg,
                            rpc = "AntSesameCreditRpcCall.adTaskApplayerQuery",
                            raw = layerRes,
                            detail = "module=$moduleName taskId=$bizId taskName=$taskTitle action=adLayer",
                        )
                    }
                }
            } else {
                Log.sesame("$logPrefix[广告浏览配置缺失，直接上报]#$taskTitle")
            }
            val adFinishRes = AntSesameCreditRpcCall.taskFinish(bizId, includeExtendInfo = true)
            val adFinishJo = JSONObject(adFinishRes)
            if (isAdTaskFinishSuccess(adFinishJo)) {
                if (isAlchemyFreeCountTask) {
                    confirmAlchemyAdTaskFinished(adTaskBizId, taskTitle, logPrefix)
                }
                Log.sesame("$logPrefix[广告任务完成回执]#$taskTitle")
                return TaskFlowActionResult.success()
            }
            val errorCode =
                adFinishJo.optString(
                    "errorCode",
                    adFinishJo.optString("resultCode", adFinishJo.optString("errCode", "")),
                )
            val resultView = buildSesameRpcMessage(adFinishJo, adFinishRes)
            if (isSesameAdTaskAlreadyFinished(adFinishJo)) {
                Log.sesame("$logPrefix[广告任务已完成，跳过重复上报]#$taskTitle - $resultView")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.TERMINAL_DONE,
                    code = errorCode,
                    message = resultView,
                    rpc = "AntSesameCreditRpcCall.taskFinish",
                    raw = adFinishRes,
                    detail = "module=$moduleName taskId=$bizId taskName=$taskTitle action=adFinish",
                )
            }
            val failureType = classifySesameTaskFailure(errorCode, adFinishJo)
            return TaskFlowActionResult.failure(
                failureType = failureType,
                code = errorCode,
                message = resultView,
                rpc = "AntSesameCreditRpcCall.taskFinish",
                raw = adFinishRes,
                detail = "module=$moduleName taskId=$bizId taskName=$taskTitle action=adFinish",
            )
        }

        private fun isSesameTaskFlowInterrupted(response: JSONObject? = null): Boolean {
            if (ApplicationHookConstants.isOffline()) {
                return true
            }
            if (response == null) {
                return false
            }
            val resultCode =
                response.optString("resultCode").ifEmpty {
                    response.optString("errorCode").ifEmpty {
                        response.optString("code")
                    }
                }
            return resultCode == "I07"
        }
    }

    private fun sesameFloatingBallContract(task: JSONObject): SesameFloatingBallContract? {
        val descriptor = GameCenterPlayRpcCall.describeTask(task)
        val parameters = descriptor.urlParameters
        val p2e = isSesameP2eFloatingBallTask(task)
        val page = if (p2e) null else descriptor.externalGameCenterUrl
        if (!p2e) {
            if (parameters["taskType"] != "durationTask" || parameters["themeId"] == "sceneGame") return null
            if (!extractQueryParam(page, "chInfo").isNullOrBlank() && descriptor.gameTaskType != "shichang") return null
        }
        // 内页的频道任务和页面推荐的 browseTaskVO 不是同一个任务。
        val objects = descriptor.objects
        val sceneId = extractQueryParam(page, "sceneId") ?: firstNonBlank(objects, parameters, "sceneId")
        val taskId = extractQueryParam(page, "taskId") ?: firstNonBlank(objects, parameters, "taskId")
        val moduleId = extractQueryParam(page, "moduleId") ?: firstNonBlank(objects, parameters, "moduleId")
        val guideType = extractQueryParam(page, "guideType") ?: firstNonBlank(objects, parameters, "guideType")
        val source = if (p2e) firstNonBlank(objects, parameters, "source", "chInfo")
        else extractQueryParam(task.optString("actionUrl"), "chInfo") ?: parameters["chInfo"].orEmpty()
            .ifBlank { firstNonBlank(objects, parameters, "source", "chInfo") }
        if (sceneId.isBlank() || taskId.isBlank() || moduleId.isBlank() || guideType.isBlank() || source.isBlank()) {
            return null
        }
        return buildSesameFloatingBallContract(
            sceneId = sceneId,
            taskId = taskId,
            source = source,
            moduleId = moduleId,
            guideType = guideType,
            gameAppId = firstNonBlank(objects, parameters, "gameAppId", "appId").ifBlank { null },
            gameId = firstNonBlank(objects, parameters, "gameId").ifBlank { null },
            gameModuleId = firstNonBlank(objects, parameters, "gameModuleId").ifBlank { null },
            oriChInfo = firstNonBlank(objects, parameters, "oriChInfo", "chInfo").ifBlank { null },
            trafficDriverId = firstNonBlank(objects, parameters, "trafficDriverId").ifBlank { null },
            floatingBallTypeList = parseFloatingBallTypeList(objects, parameters),
            componentChannel = firstNonBlank(objects, parameters, "componentChannel", "p2eComponentChannel", "channel").ifBlank { null },
            componentScene = firstNonBlank(objects, parameters, "componentScene", "p2eComponentScene", "gameScene").ifBlank { null },
            gameVersion = firstNonBlank(objects, parameters, "gameVersion").ifBlank { null },
            pageRequests = sesameP2ePageRequests(objects),
        )
    }

    private fun firstNonBlank(
        objects: List<JSONObject>,
        parameters: Map<String, String>,
        vararg keys: String,
    ): String {
        return keys.asSequence()
            .flatMap { key -> objects.asSequence().map { it.optString(key).trim() } }
            .firstOrNull { it.isNotBlank() }
            ?: keys.asSequence()
                .map { key -> parameters[key].orEmpty().trim() }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
    }

    private fun parseFloatingBallTypeList(
        objects: List<JSONObject>,
        parameters: Map<String, String>,
    ): List<String> {
        val direct = objects.asSequence().mapNotNull { it.optJSONArray("floatingBallTypeList") }.firstOrNull()
        if (direct != null) {
            val values = (0 until direct.length()).mapNotNull { direct.optString(it).trim().takeIf { it.isNotBlank() } }
            if (values.isNotEmpty()) return values
        }
        val raw = objects.asSequence()
            .map { it.optString("floatingBallTypeList") }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .ifBlank { parameters["floatingBallTypeList"].orEmpty() }
        return raw.split(',', '|').map { it.trim() }.filter { it.isNotBlank() }
    }

    private fun sesameP2ePageRequests(objects: List<JSONObject>): GameCenterPlayRpcCall.P2ePageRequests? {
        fun firstRequest(vararg keys: String): JSONObject? =
            objects.asSequence()
                .flatMap { value -> keys.asSequence().map { key -> value.opt(key) } }
                .mapNotNull { value ->
                    when (value) {
                        is JSONObject -> JSONObject(value.toString())
                        is String -> value.takeIf { it.isNotBlank() }?.let { raw ->
                            runCatching { JSONObject(raw) }.getOrNull()
                        }
                        else -> null
                    }
                }
                .firstOrNull()
        val homePage = firstRequest(
            "p2eHomePageRequest",
            "p2eQueryHomePageRequest",
            "queryHomePageRequest",
        ) ?: return null
        val taskList = firstRequest(
            "p2eTaskListRequest",
            "p2eQueryTaskListRequest",
            "queryTaskListRequest",
        ) ?: return null
        val feedsGameList = firstRequest(
            "p2eFeedsGameListRequest",
            "p2eQueryFeedsGameListRequest",
            "queryFeedsGameListRequest",
        ) ?: return null
        return GameCenterPlayRpcCall.P2ePageRequests(homePage, taskList, feedsGameList)
    }

    private fun buildSesameFloatingBallContract(
        sceneId: String,
        taskId: String,
        source: String,
        moduleId: String,
        guideType: String,
        gameAppId: String?,
        gameId: String?,
        gameModuleId: String?,
        oriChInfo: String?,
        trafficDriverId: String?,
        floatingBallTypeList: List<String>,
        componentChannel: String?,
        componentScene: String?,
        gameVersion: String?,
        pageRequests: GameCenterPlayRpcCall.P2ePageRequests?,
    ): SesameFloatingBallContract =
        SesameFloatingBallContract(
            sceneId = sceneId,
            taskId = taskId,
            source = source,
            moduleId = moduleId,
            guideType = guideType,
            gameAppId = gameAppId,
            gameId = gameId,
            gameModuleId = gameModuleId,
            oriChInfo = oriChInfo,
            trafficDriverId = trafficDriverId,
            floatingBallTypeList = floatingBallTypeList,
            componentChannel = componentChannel,
            componentScene = componentScene,
            gameVersion = gameVersion,
            pageRequests = pageRequests,
        )

    private fun sesameGameContractObjects(task: JSONObject): List<JSONObject> =
        GameCenterPlayRpcCall.describeTask(task).objects

    private fun sesameP2eFloatingBallEntranceMissingFields(task: JSONObject): List<String> {
        val objects = sesameGameContractObjects(task)
        val parameters = sesameActionUrlParameters(task)
        return listOf(
            "sceneId",
            "taskId",
            "moduleId",
            "guideType",
            "source",
        ).filter { key ->
            firstNonBlank(objects, parameters, key, if (key == "source") "chInfo" else key).isBlank()
        }
    }

    private fun isSesameP2eFloatingBallTask(task: JSONObject): Boolean {
        val objects = sesameGameContractObjects(task)
        val parameters = sesameActionUrlParameters(task)
        val floatingBallTypes = parseFloatingBallTypeList(objects, parameters)
        return floatingBallTypes.any {
            it.equals("P2E_GAME_BROWSE_TASK_FLOATING_BALL", ignoreCase = true)
        } || sesameP2ePageRequests(objects) != null
    }

    private fun sesameActionUrlParameters(task: JSONObject): Map<String, String> =
        GameCenterPlayRpcCall.describeTask(task).urlParameters

    private fun isGameCenterRecommendationPayload(response: JSONObject): Boolean {
        val data = response.optJSONObject("data") ?: return false
        if (data.optJSONArray("feedsList") == null) return false
        val completionObjects = listOf(response, data)
        val explicitCompletion = completionObjects.any { objectValue ->
            listOf("completed", "taskCompleted", "finishSuccess", "lifeRecordCompleted")
                .any { key -> objectValue.optBoolean(key, false) }
        }
        val terminalStatus = completionObjects.asSequence()
            .map { it.optString("taskStatus").trim().uppercase(Locale.ROOT) }
            .any { it in setOf("DONE", "COMPLETED", "FINISHED", "SUCCESS") }
        return !explicitCompletion && !terminalStatus
    }

    private fun resolveSesameRecordConfirmation(
        version: String,
        item: TaskFlowItem,
        action: TaskFlowAction,
        items: List<TaskFlowItem>,
        submitted: JSONObject?,
    ): Boolean? {
        if (item.type == "AD_TASK") return null
        val recordId = item.raw?.optString("recordId").orEmpty()
        if (recordId.isBlank()) return null
        val acceptedPush = action == TaskFlowAction.COMPLETE &&
            submitted?.optString("rpc") == "AntSesameCreditRpcCall.finishSesameTask"
        val matching = items.filter {
            it.id == item.id && it.type == item.type && it.sceneCode == item.sceneCode &&
                it.raw?.optString("recordId") == recordId
        }
        if (matching.any {
            it.raw?.optBoolean("finishFlag", false) == true ||
                    (it.status == "COMPLETED" && (!acceptedPush || (it.raw?.optInt("needCompleteNum", -1) ?: -1) > 0))
        }) {
            UserDataStoreManager.getInstance(UserMap.currentUid)?.remove("sesame_user_growth_pending:$recordId")
            return true
        }
        val previousCount = item.current
        if (acceptedPush && item.raw?.optString("taskType") == "COUNT_DOWN" && previousCount != null &&
            matching.any { (it.current ?: previousCount) > previousCount }
        ) {
            return true
        }
        if (matching.isNotEmpty()) return if (acceptedPush) false else null
        if (action != TaskFlowAction.COMPLETE) return null

        val confirmation = confirmSesameLifeRecord(version, item.id, recordId, queryTaskList = false)
        if (confirmation.failureType != null) {
            Log.error(TAG, "生活记录回查失败 templateId=${item.id} code=${confirmation.code}")
            return null
        }
        return confirmation.success.takeIf { it || acceptedPush }
    }

    private fun confirmSesameLifeRecord(
        version: String,
        templateId: String,
        recordId: String,
        queryTaskList: Boolean = true,
    ): TaskFlowActionResult {
        val detail = "templateId=$templateId recordId=$recordId version=$version"
        for (queryLast in if (queryTaskList) listOf(true, false) else listOf(true)) {
            val rpc = when {
                queryLast -> "AntSesameCreditRpcCall.queryLastOperateTask"
                version == "alchemy" -> "AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryListV3"
                else -> "AntSesameCreditRpcCall.queryAvailableSesameTask"
            }
            val raw = when {
                queryLast -> AntSesameCreditRpcCall.queryLastOperateTask(version)
                version == "alchemy" -> AntSesameCreditRpcCall.Zmxy.Alchemy.alchemyQueryListV3()
                else -> AntSesameCreditRpcCall.queryAvailableSesameTask()
            }
            val root = parseJSONObjectOrNull(raw)
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "RESPONSE_PARSE_ERROR",
                    message = "生活记录回查响应无法解析",
                    rpc = rpc,
                    raw = raw,
                    detail = detail,
                )
            val response = root.optJSONObject("resData") ?: root
            if (!ResChecker.checkRes(TAG, response)) {
                val code = response.optString("errorCode", response.optString("resultCode", ""))
                val failureType = classifySesameTaskFailure(code, response)
                return TaskFlowActionResult.failure(
                    failureType = failureType,
                    code = code,
                    message = buildSesameRpcMessage(response, raw),
                    rpc = rpc,
                    raw = raw,
                    detail = detail,
                    stopCurrentRound = isSesameTaskFlowInterrupted(response),
                    continueCurrentRoundOnFailure = failureType == TaskRpcFailureType.RETRYABLE_RPC ||
                        failureType == TaskRpcFailureType.BUSINESS_LIMIT,
                )
            }
            val data = response.optJSONObject("data")
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "QUERY_DATA_EMPTY",
                    message = "生活记录回查缺少任务数据",
                    rpc = rpc,
                    raw = raw,
                    detail = detail,
                )
            val tasks = if (queryLast) {
                listOfNotNull(data.optJSONObject("lastOperateTaskVO"))
            } else {
                val dailyTasks = data.optJSONObject("dailyTaskListVO")
                listOfNotNull(
                    dailyTasks?.optJSONArray("waitCompleteTaskVOS"),
                    dailyTasks?.optJSONArray("waitJoinTaskVOS"),
                    data.optJSONArray("toCompleteVOS"),
                    data.optJSONArray("completeVOS"),
                    dailyTasks?.optJSONArray("todayCompleteTaskVOS"),
                ).flatMap { tasks ->
                    (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }
                }
            }
            if (tasks.any {
                    val required = it.optInt("needCompleteNum", -1)
                    it.optString("templateId") == templateId && it.optString("recordId") == recordId &&
                        (it.optBoolean("finishFlag", false) || required > 0 && it.optInt("completedNum", -1) >= required)
                }) {
                UserDataStoreManager.getInstance(UserMap.currentUid)?.remove("sesame_user_growth_pending:$recordId")
                return TaskFlowActionResult.success(refreshAfterAction = true)
            }
        }
        return TaskFlowActionResult.defer(
            deferredReason = DeferredReason.STATE_CONFIRMATION,
            message = "同一生活记录尚未确认完成",
            detail = detail,
        )
    }

    private fun completeSesameLifeRecord(
        task: JSONObject,
        taskTitle: String,
        spec: SesameLifeRecordCompletionSpec,
        actionDetail: String,
    ): TaskFlowActionResult {
        if (!task.optString("bizType").equals("LIFE_RECORD", ignoreCase = true)) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                code = "UNSUPPORTED_BIZ_TYPE",
                message = "非LIFE_RECORD任务不走生活记录完成动作",
                rpc = "AntSesameCredit.completeSesameLifeRecord",
                detail = actionDetail,
            )
        }
        val templateId = task.optString("templateId").trim()
        val recordId = task.optString("recordId").trim()
        // durationTask 的场景和任务在内页，来源可以在外层；完整的浮球任务优先于通用页面浏览。
        val floatingBall = sesameFloatingBallContract(task)
        if (floatingBall == null && spec.changeRewardType == "BOTTLE" &&
            task.optString("gameTaskType") == "zhuanhua" && task.optString("gameAppId").isNotBlank()
        ) {
            if (templateId.isBlank() || recordId.isBlank()) {
                return TaskFlowActionResult.defer(
                    DeferredReason.PREREQUISITE_PENDING, "游戏任务尚未取得生活记录", detail = actionDetail,
                ).copy(submissionStarted = false)
            }
            val key = sesameFloatingBallFeedbackPendingKey(task)
            val feedbackSent = hasSesameFloatingBallFeedbackPending(key)
            if (!feedbackSent) {
                submitSesameFloatingBallFeedbackOnce(
                    task, taskTitle, spec, key, templateId,
                )?.let { result ->
                    if (result.failureType != TaskRpcFailureType.TERMINAL_DONE) return result
                    markSesameFloatingBallFeedbackPending(key)
                    val confirmation = confirmSesameLifeRecord(spec.version, templateId, recordId, queryTaskList = false)
                    if (confirmation.success) {
                        clearSesameFloatingBallFeedbackPending(key)
                        spec.joinedRecordIds?.remove(templateId)
                    }
                    return confirmation.copy(submissionStarted = false, refreshAfterAction = confirmation.failureType == null)
                }
            }
            // 反馈选择精力瓶奖励，不代表游戏订单已完成。已映射的游戏继续走原有分派。
            if (GameCenterPlayRpcCall.resolveTaskAction(task).action in setOf(
                    GameCenterPlayRpcCall.TaskAction.DEFERRED, GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                )
            ) {
                return TaskFlowActionResult.defer(
                    DeferredReason.PREREQUISITE_PENDING, "等待原游戏任务完成", detail = actionDetail,
                    refreshAfterAction = !feedbackSent,
                ).copy(submissionStarted = false)
            }
        }
        if (floatingBall != null) {
            return completeSesameFloatingBallTask(
                task = task,
                taskTitle = taskTitle,
                spec = spec,
                floatingBall = floatingBall,
                actionDetail = actionDetail,
            )
        }
        if (isSesameP2eFloatingBallTask(task)) {
            val missingFields = sesameP2eFloatingBallEntranceMissingFields(task).joinToString(",")
            Log.sesame("芝麻炼金[P2E前置条件待确认]#$taskTitle missingFields=$missingFields")
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.PREREQUISITE_PENDING,
                message = "检测到P2E浮球任务但入口合同字段不完整，等待后续调度",
                rpc = "AntSesameCredit.completeSesameLifeRecord",
                detail = "$actionDetail completionMode=P2E_FLOATING_BALL missingFields=$missingFields confirmationState=NOT_SUBMITTED",
            )
        }

        val gameDecision = GameCenterPlayRpcCall.resolveTaskAction(task, directFinishSupported = true)
        if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.EXTERNAL_BROWSE) {
            return GameCenterPlayRpcCall.advanceExternalBrowseTask(
                "sesameBrowse:$templateId:$recordId", task,
            )
        }
        if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.DURATION_ONLY) {
            val directGameContract = gameDecision.contract ?: return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.PREREQUISITE_PENDING,
                message = "游戏时长任务缺少完整上报合同",
                rpc = "GameCenterPlayRpcCall.resolveTaskAction",
                detail = "$actionDetail completionMode=DIRECT_GAME_DURATION missingFields=${gameDecision.missingFields.joinToString(",")}",
            )
            submitSesameGameDuration(directGameContract, taskTitle, spec, actionDetail)?.let { return it }
        }
        if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.DEFERRED ||
            gameDecision.action == GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS
        ) {
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.PREREQUISITE_PENDING,
                message = "游戏任务完成条件待确认，保留后续执行机会",
                rpc = "GameCenterPlayRpcCall.resolveTaskAction",
                raw = task.toString(),
                detail = "$actionDetail reason=${gameDecision.reason} missingFields=${gameDecision.missingFields.joinToString(",")}",
            )
        }
        gameDecision.mappedTask?.takeIf { gameDecision.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT }?.let { mappedTask ->
            return kotlinx.coroutines.runBlocking {
                NonDurationGameTask.advance(mappedTask, task, detail = actionDetail, logger = Log::sesame)
            }
        }
        if (recordId.isBlank()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                code = "RECORD_ID_EMPTY",
                message = "推送型生活记录缺少recordId",
                rpc = "AntSesameCreditRpcCall.finishSesameTask",
                detail = "$actionDetail templateId=$templateId completionMode=PUSH_ACTIVITY confirmationState=NOT_SUBMITTED",
            )
        }

        if (extractQueryParam(task.optString("actionUrl"), "jumpAction") == "userGrowth") {
            UserDataStoreManager.getInstance(UserMap.currentUid)?.remove("sesame_user_growth_pending:$recordId")
            return TaskFlowActionResult.defer(
                DeferredReason.PREREQUISITE_PENDING,
                message = "外跳业务自动执行尚未接通，本轮跳过",
                detail = "$actionDetail templateId=$templateId recordId=$recordId jumpAction=userGrowth",
            ).copy(submissionStarted = false)
        }
        val feedbackResult = reportSesameTaskFeedbackResult(
            task = task,
            taskTitle = taskTitle,
            logPrefix = spec.logPrefix,
            moduleName = spec.moduleName,
            version = spec.version,
            sceneCode = spec.sceneCode,
            changeRewardType = spec.changeRewardType,
        )
        if (!feedbackResult.success && feedbackResult.failureType != TaskRpcFailureType.TERMINAL_DONE) {
            return feedbackResult
        }
        // 正常推送后的全量列表由任务流按批刷新；回调已是终态时先确认原记录，避免再推送。
        val confirmation = confirmSesameLifeRecord(
            spec.version, templateId, recordId,
            queryTaskList = feedbackResult.failureType == TaskRpcFailureType.TERMINAL_DONE,
        )
        if (confirmation.failureType != null) {
            return confirmation.copy(detail = "$actionDetail ${confirmation.detail}")
        }
        if (confirmation.success) {
            spec.joinedRecordIds?.remove(templateId)
            Log.sesame("${spec.logPrefix}[生活记录回查确认完成]#$taskTitle templateId=$templateId recordId=$recordId")
            return confirmation
        }
        if (feedbackResult.failureType == TaskRpcFailureType.TERMINAL_DONE) {
            return feedbackResult.copy(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "任务回调返回终态，但同一生活记录尚未回查确认：${feedbackResult.message}",
                refreshAfterAction = true,
            )
        }

        val feedbackCode = feedbackResult.code.ifBlank { "SUCCESS" }
        if (templateId == "zml_zmzl_cyz_erfang") {
            val actionRes = AntSesameCreditRpcCall.submitSesameRentAction()
            val actionJo = parseJSONObjectOrNull(actionRes)
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "RESPONSE_PARSE_ERROR",
                    message = "租赁动作响应无法解析",
                    rpc = "AntSesameCreditRpcCall.submitSesameRentAction",
                    raw = actionRes,
                    detail = "$actionDetail templateId=$templateId recordId=$recordId feedbackCode=$feedbackCode",
                )
            if (!ResChecker.checkRes(TAG, actionJo)) {
                val actionCode = actionJo.optString("errorCode", actionJo.optString("resultCode", ""))
                return TaskFlowActionResult.failure(
                    failureType = classifySesameTaskFailure(actionCode, actionJo),
                    code = actionCode,
                    message = buildSesameRpcMessage(actionJo, actionRes),
                    rpc = "AntSesameCreditRpcCall.submitSesameRentAction",
                    raw = actionRes,
                    detail = "$actionDetail templateId=$templateId recordId=$recordId feedbackCode=$feedbackCode",
                    stopCurrentRound = isSesameTaskFlowInterrupted(actionJo),
                    continueCurrentRoundOnFailure = classifySesameTaskFailure(actionCode, actionJo) ==
                        TaskRpcFailureType.BUSINESS_LIMIT,
                )
            }
        }

        val finishRes = AntSesameCreditRpcCall.finishSesameTask(recordId)
        val finishJo = parseJSONObjectOrNull(finishRes)
            ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                code = "RESPONSE_PARSE_ERROR",
                message = "pushActivity响应无法解析",
                rpc = "AntSesameCreditRpcCall.finishSesameTask",
                raw = finishRes,
                detail = "$actionDetail templateId=$templateId recordId=$recordId completionMode=PUSH_ACTIVITY confirmationState=NOT_SUBMITTED",
            )
        if (ResChecker.checkRes(TAG, finishJo)) {
            if (isGameCenterRecommendationPayload(finishJo)) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    code = "GAME_CENTER_FEEDS_NOT_COMPLETION",
                    message = "finishSesameTask返回推荐游戏数据而非生活记录完成结果",
                    rpc = "AntSesameCreditRpcCall.finishSesameTask",
                    raw = finishRes,
                    detail = "$actionDetail templateId=$templateId recordId=$recordId completionMode=PUSH_ACTIVITY confirmationState=NOT_CONFIRMED",
                )
            }
            spec.joinedRecordIds?.remove(templateId)
            val finishCode = finishJo.optString("resultCode", "SUCCESS").ifBlank { "SUCCESS" }
            Log.sesame(
                "${spec.logPrefix}[生活记录推送已接受]#$taskTitle " +
                    "templateId=$templateId recordId=$recordId feedbackCode=$feedbackCode finishCode=$finishCode",
            )
            return TaskFlowActionResult(
                success = true, progressChanged = false, submissionStarted = true,
                message = "按任务列表确认生活记录",
                rpc = "AntSesameCreditRpcCall.finishSesameTask",
                raw = finishRes,
                detail = "$actionDetail templateId=$templateId recordId=$recordId completionMode=PUSH_ACTIVITY feedbackCode=$feedbackCode finishCode=$finishCode",
            )
        }
        val errorCode = finishJo.optString("errorCode", finishJo.optString("resultCode", ""))
        val resultView = buildSesameRpcMessage(finishJo, finishRes)
        val failureType = classifySesameTaskFailure(errorCode, finishJo)
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = errorCode,
            message = resultView,
            rpc = "AntSesameCreditRpcCall.finishSesameTask",
            raw = finishRes,
            detail = "$actionDetail templateId=$templateId recordId=$recordId completionMode=PUSH_ACTIVITY " +
                "feedbackCode=$feedbackCode feedbackRaw=${feedbackResult.raw} confirmationState=NOT_CONFIRMED",
            stopCurrentRound = isSesameTaskFlowInterrupted(finishJo),
            continueCurrentRoundOnFailure = failureType == TaskRpcFailureType.RETRYABLE_RPC ||
                failureType == TaskRpcFailureType.BUSINESS_LIMIT,
        )
    }

    private fun submitSesameGameDuration(
        contract: GameCenterPlayRpcCall.Contract,
        taskTitle: String,
        spec: SesameLifeRecordCompletionSpec,
        actionDetail: String,
    ): TaskFlowActionResult? {
        val ack = GameCenterPlayRpcCall.submitForAck(contract)
        val response = ack.response
            ?: return TaskFlowActionResult.failure(
                failureType = ack.failureType,
                message = "时长动作响应无法解析",
                rpc = "GameCenterPlayRpcCall.submit",
                raw = ack.raw,
                detail = "$actionDetail completionMode=DIRECT_GAME_DURATION fieldSource=taskContract",
            )
        if (ack.accepted) {
            Log.sesame(
                "${spec.logPrefix}[时长上报已接受]#$taskTitle completionMode=DIRECT_GAME_DURATION " +
                    "fieldSource=taskContract gameAppId=${contract.gameAppId} playTime=${contract.playTime}",
            )
            return null
        }
        val failureType = sesameGameActionFailureType(response, ack.failureType)
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = response.optString("resultCode", response.optString("errorCode", "")),
            message = buildSesameRpcMessage(response, ack.raw),
            rpc = "GameCenterPlayRpcCall.submit",
            raw = ack.raw,
            detail = "$actionDetail completionMode=DIRECT_GAME_DURATION fieldSource=taskContract",
            stopCurrentRound = isSesameTaskFlowInterrupted(response),
            continueCurrentRoundOnFailure = failureType == TaskRpcFailureType.RETRYABLE_RPC ||
                failureType == TaskRpcFailureType.BUSINESS_LIMIT,
        )
    }

    private fun sesameGameActionFailureType(
        response: JSONObject,
        fallback: TaskRpcFailureType,
    ): TaskRpcFailureType {
        val errorCode = response.optString("resultCode", response.optString("errorCode", response.optString("code", "")))
        return classifySesameTaskFailure(errorCode, response).let { classified ->
            if (classified == TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW) fallback else classified
        }
    }

    private fun completeSesameP2eFloatingBallTask(
        taskTitle: String,
        spec: SesameLifeRecordCompletionSpec,
        p2eContract: GameCenterPlayRpcCall.P2eFloatingBallContract,
        feedbackPendingKey: String,
        taskIdentity: String,
        completionMode: String,
        actionDetail: String,
        identityRaw: String,
    ): TaskFlowActionResult {
        Log.sesame(
            "${spec.logPrefix}[P2E浮球合同]#$taskTitle taskId=$taskIdentity completionMode=$completionMode " +
                "fieldSource=taskContract+p2ePageSession gameAppId=${p2eContract.gameAppId} gameId=${p2eContract.gameId} " +
                "gameModuleId=${p2eContract.gameModuleId} source=${p2eContract.source}",
        )
        val initialize = GameCenterPlayRpcCall.initializeP2eFloatingBallGame(p2eContract)
        if (!initialize.accepted) {
            val response = initialize.response
            return TaskFlowActionResult.failure(
                failureType = response?.let { sesameGameActionFailureType(it, initialize.failureType) } ?: initialize.failureType,
                code = response?.let { it.optString("resultCode", it.optString("errorCode", "")) }.orEmpty(),
                message = response?.let { buildSesameRpcMessage(it, initialize.raw) } ?: "P2E游戏初始化响应无法解析",
                rpc = "GameCenterPlayRpcCall.initializeP2eFloatingBallGame",
                raw = initialize.raw,
                detail = "$actionDetail completionMode=$completionMode gameAppId=${p2eContract.gameAppId} gameId=${p2eContract.gameId} gameModuleId=${p2eContract.gameModuleId}",
            )
        }
        val consult = GameCenterPlayRpcCall.consultP2eFloatingBall(p2eContract)
        if (!consult.accepted || consult.timeSeconds == null) {
            val response = consult.response
            return TaskFlowActionResult.failure(
                failureType = response?.let { sesameGameActionFailureType(it, consult.failureType) } ?: consult.failureType,
                code = response?.let { it.optString("resultCode", it.optString("errorCode", "")) }.orEmpty(),
                message = response?.let { buildSesameRpcMessage(it, consult.raw) } ?: "P2E浮球consult响应无法解析",
                rpc = "GameCenterPlayRpcCall.consultP2eFloatingBall",
                raw = consult.raw,
                detail = "$actionDetail completionMode=$completionMode gameAppId=${p2eContract.gameAppId} gameId=${p2eContract.gameId} gameModuleId=${p2eContract.gameModuleId} gameEngineType=${consult.gameEngineType.orEmpty()}",
            )
        }
        val event = GameCenterPlayRpcCall.submitGameLoadingCompletedEvent(p2eContract)
        if (!event.accepted) {
            Log.sesame("${spec.logPrefix}[P2E loading_completed遥测失败]#$taskTitle raw=${event.raw}")
        }
        val duration = GameCenterPlayRpcCall.submitP2eDurationForAck(
            p2eContract.copy(durationSeconds = consult.timeSeconds),
        )
        if (!duration.accepted) {
            val failed = duration.acknowledgements.lastOrNull { !it.accepted }
            val response = failed?.response
            val failureType = response?.let { sesameGameActionFailureType(it, duration.failureType) } ?: duration.failureType
            return TaskFlowActionResult.failure(
                failureType = failureType,
                code = response?.optString("resultCode", response.optString("errorCode", "")).orEmpty(),
                message = response?.let { buildSesameRpcMessage(it, failed?.raw.orEmpty()) } ?: "P2E时长分片响应无法解析",
                rpc = "GameCenterPlayRpcCall.submitP2eDurationForAck",
                raw = duration.raw,
                detail = "$actionDetail completionMode=$completionMode gameAppId=${p2eContract.gameAppId} gameId=${p2eContract.gameId} gameModuleId=${p2eContract.gameModuleId} consultSeconds=${consult.timeSeconds} chunks=${duration.acceptedChunks}/${duration.totalChunks}",
            )
        }
        val typeList = consult.response?.optJSONObject("data")?.optJSONArray("floatingBallTypeList")
        val completeContract = p2eContract.copy(
            floatingBallTypeList = if (typeList != null) {
                (0 until typeList.length()).mapNotNull { typeList.optString(it).takeIf(String::isNotBlank) }
            } else p2eContract.floatingBallTypeList,
        )
        val complete = GameCenterPlayRpcCall.completeP2eFloatingBall(completeContract)
        if (!complete.accepted) {
            val response = complete.response
            return TaskFlowActionResult.failure(
                failureType = response?.let { sesameGameActionFailureType(it, complete.failureType) } ?: complete.failureType,
                code = response?.let { it.optString("resultCode", it.optString("errorCode", "")) }.orEmpty(),
                message = response?.let { buildSesameRpcMessage(it, complete.raw) } ?: "P2E浮球complete响应无法解析",
                rpc = "GameCenterPlayRpcCall.completeP2eFloatingBall",
                raw = complete.raw,
                detail = "$actionDetail completionMode=$completionMode gameAppId=${p2eContract.gameAppId} gameId=${p2eContract.gameId} gameModuleId=${p2eContract.gameModuleId} consultSeconds=${consult.timeSeconds}",
            )
        }
        clearSesameFloatingBallFeedbackPending(feedbackPendingKey)
        Log.sesame(
            "${spec.logPrefix}[P2E游戏中心浮球完成动作已接受]#$taskTitle taskId=$taskIdentity " +
                "completionMode=$completionMode consultSeconds=${consult.timeSeconds} " +
                "chunks=${duration.acceptedChunks}/${duration.totalChunks} confirmationState=PENDING",
        )
        return TaskFlowActionResult.defer(
            deferredReason = DeferredReason.STATE_CONFIRMATION,
            message = "P2E游戏中心浮球完成已提交，等待任务列表与芝麻粒回查",
            rpc = "GameCenterPlayRpcCall.completeP2eFloatingBall",
            raw = "identity=$identityRaw initialize=${initialize.raw} consult=${consult.raw} duration=${duration.raw} complete=${complete.raw}",
            detail = "$actionDetail completionMode=$completionMode gameAppId=${p2eContract.gameAppId} gameId=${p2eContract.gameId} gameModuleId=${p2eContract.gameModuleId} consultSeconds=${consult.timeSeconds} chunks=${duration.totalChunks} confirmationState=PENDING",
            refreshAfterAction = true,
        )
    }

    private fun completeSesameFloatingBallTask(
        task: JSONObject,
        taskTitle: String,
        spec: SesameLifeRecordCompletionSpec,
        floatingBall: SesameFloatingBallContract,
        actionDetail: String,
    ): TaskFlowActionResult {
        val p2e = isSesameP2eFloatingBallTask(task)
        val channelPage = !p2e && GameCenterPlayRpcCall.describeTask(task).externalGameCenterUrl != null
        val templateId = task.optString("templateId").trim()
        val recordId = task.optString("recordId").trim()
        if (channelPage && (templateId.isBlank() || recordId.isBlank())) {
            return TaskFlowActionResult.defer(
                DeferredReason.PREREQUISITE_PENDING, "频道试玩尚未取得生活记录", detail = actionDetail,
            ).copy(submissionStarted = false)
        }
        val feedbackPendingKey = if (channelPage) sesameFloatingBallFeedbackPendingKey(task)
        else sesameFloatingBallFeedbackPendingKey(task, floatingBall)
        val feedbackSent = hasSesameFloatingBallFeedbackPending(feedbackPendingKey)
        if (!feedbackSent) submitSesameFloatingBallFeedbackOnce(
            task = task,
            taskTitle = taskTitle,
            spec = spec,
            feedbackPendingKey = feedbackPendingKey,
            taskIdentity = floatingBall.taskId,
        )?.let { feedback ->
            if (!channelPage || feedback.failureType != TaskRpcFailureType.TERMINAL_DONE) return feedback
            markSesameFloatingBallFeedbackPending(feedbackPendingKey)
        }
        if (!p2e) {
            val passThrough = JSONObject()
                .put("sceneId", floatingBall.sceneId)
                .put("taskId", floatingBall.taskId)
                .toString()
            val home = GameCenterPlayRpcCall.queryExternalGameCenter(
                floatingBall.sceneId, floatingBall.moduleId, floatingBall.guideType,
                floatingBall.source, passThrough,
            )
            if (!home.accepted) {
                return TaskFlowActionResult.failure(
                    failureType = home.failureType,
                    message = "频道游戏中心初始化失败",
                    rpc = "GameCenterPlayRpcCall.queryExternalGameCenter",
                    raw = home.raw,
                    detail = actionDetail,
                )
            }
            val games = GameCenterPlayRpcCall.queryExternalRecommendGames(floatingBall.sceneId, floatingBall.source)
            if (!games.accepted) {
                return TaskFlowActionResult.failure(
                    failureType = games.failureType,
                    message = "频道游戏列表查询失败",
                    rpc = "GameCenterPlayRpcCall.queryExternalRecommendGames",
                    raw = games.raw,
                    detail = actionDetail,
                )
            }
            val data = games.response?.optJSONObject("data")
            val gameAppId = sequenceOf("recentPlayGameVO", "todayRecommendVO")
                .mapNotNull { data?.optJSONObject(it)?.optJSONArray("gameList") }
                .flatMap { list -> (0 until list.length()).asSequence().mapNotNull { list.optJSONObject(it) } }
                .mapNotNull { it.opt("appId") as? String }
                .firstOrNull { it.isNotBlank() }
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = "频道游戏列表未返回可用的游戏appId",
                    rpc = "GameCenterPlayRpcCall.queryExternalRecommendGames",
                    raw = games.raw,
                    detail = actionDetail,
                )
            val consult = GameCenterPlayRpcCall.consultFloatingBall(passThrough, floatingBall.source)
            val seconds = consult.timeSeconds
            if (!consult.accepted || seconds == null) {
                return TaskFlowActionResult.failure(
                    failureType = consult.failureType,
                    message = "频道浮球时长查询失败",
                    rpc = "GameCenterPlayRpcCall.consultFloatingBall",
                    raw = consult.raw,
                    detail = actionDetail,
                )
            }
            val durationResult = submitSesameGameDuration(
                GameCenterPlayRpcCall.Contract(gameAppId, seconds, floatingBall.source),
                taskTitle, spec, actionDetail,
            )
            if (durationResult != null) return durationResult
            val complete = GameCenterPlayRpcCall.completeFloatingBall(passThrough, floatingBall.sceneId)
            if (!complete.accepted) {
                return TaskFlowActionResult.failure(
                    failureType = complete.response?.let { sesameGameActionFailureType(it, complete.failureType) }
                        ?: complete.failureType,
                    message = "频道浮球完成请求失败",
                    rpc = "GameCenterPlayRpcCall.completeFloatingBall",
                    raw = complete.raw,
                    detail = actionDetail,
                )
            }
            clearSesameFloatingBallFeedbackPending(feedbackPendingKey)
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.STATE_CONFIRMATION,
                message = "频道浮球完成已提交，等待生活记录和奖励确认",
                rpc = "GameCenterPlayRpcCall.completeFloatingBall",
                raw = complete.raw,
                detail = "$actionDetail completionMode=CHANNEL_FLOATING_BALL gameAppId=$gameAppId confirmationState=PENDING",
                refreshAfterAction = true,
            )
        }
        val entranceContract = GameCenterPlayRpcCall.P2eFloatingBallContract(
            sceneId = floatingBall.sceneId,
            taskId = floatingBall.taskId,
            moduleId = floatingBall.moduleId,
            guideType = floatingBall.guideType,
            gameAppId = floatingBall.gameAppId.orEmpty(),
            gameId = floatingBall.gameId.orEmpty(),
            gameModuleId = floatingBall.gameModuleId.orEmpty(),
            source = floatingBall.source,
            oriChInfo = floatingBall.oriChInfo.orEmpty(),
            trafficDriverId = floatingBall.trafficDriverId.orEmpty(),
            floatingBallTypeList = floatingBall.floatingBallTypeList,
            componentChannel = floatingBall.componentChannel.orEmpty(),
            componentScene = floatingBall.componentScene.orEmpty(),
            gameVersion = floatingBall.gameVersion.orEmpty(),
        )
        val requests = floatingBall.pageRequests
            ?: return deferSesameP2ePrerequisite(
                taskTitle = taskTitle,
                taskIdentity = floatingBall.taskId,
                actionDetail = actionDetail,
                missingFields = listOf("p2eHomePageRequest", "p2eTaskListRequest", "p2eFeedsGameListRequest"),
                raw = "",
            )
        val pageSession = GameCenterPlayRpcCall.resolveP2ePageSession(entranceContract, requests)
        if (!pageSession.requestsAccepted || pageSession.session == null) {
            return deferSesameP2ePrerequisite(
                taskTitle = taskTitle,
                taskIdentity = floatingBall.taskId,
                actionDetail = actionDetail,
                missingFields = pageSession.missingFields,
                raw = pageSession.raw,
            )
        }
        return completeSesameP2eFloatingBallTask(
            taskTitle = taskTitle,
            spec = spec,
            p2eContract = pageSession.session.contract,
            feedbackPendingKey = feedbackPendingKey,
            taskIdentity = floatingBall.taskId,
            completionMode = "P2E_FLOATING_BALL",
            actionDetail = actionDetail,
            identityRaw = pageSession.raw,
        )
    }

    private fun deferSesameP2ePrerequisite(
        taskTitle: String,
        taskIdentity: String,
        actionDetail: String,
        missingFields: List<String>,
        raw: String,
    ): TaskFlowActionResult {
        val fields = missingFields.ifEmpty { listOf("P2E_PAGE_SESSION") }.joinToString(",")
        Log.sesame("芝麻炼金[P2E前置条件待确认]#$taskTitle taskId=$taskIdentity missing=$fields")
        return TaskFlowActionResult.defer(
            deferredReason = DeferredReason.PREREQUISITE_PENDING,
            message = "P2E页面会话合同不完整，等待后续调度",
            rpc = "GameCenterPlayRpcCall.resolveP2ePageSession",
            raw = raw,
            detail = "$actionDetail completionMode=P2E_PREREQUISITE_PENDING fieldSource=taskContract+p2ePageSession taskId=$taskIdentity missingFields=$fields confirmationState=NOT_SUBMITTED",
        )
    }

    /**
     * 芝麻粒兑换道具
     * 仿照会员积分兑换逻辑：遍历列表更新Map，同时匹配用户设置进行兑换
     */
    private fun refreshSesameGrainExchangeOptionsForSettings(): List<MapperEntity> {
        val freshRows = ExchangeOptionsCache.loadTodaySnapshot(
            UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_SESAME_GRAIN
        )?.rows
        if (freshRows != null) {
            Log.sesame("芝麻粒兑换🛒设置页使用新鲜缓存#${freshRows.size}")
            return freshRows
        }
        if (!HookReadyChecker.isCurrentProcessReadyForRpc(UserMap.currentUid)) {
            val cachedRows =
                ExchangeOptionsCache.loadForSettingsCache(
                    UserMap.currentUid,
                    ExchangeOptionsRefreshBridge.TARGET_SESAME_GRAIN,
                )
            if (!HookReadyChecker.isTargetAppReadyForRpc(UserMap.currentUid)) {
                Log.sesame("芝麻粒兑换🛒目标应用未启动，设置页先展示上次缓存列表；请打开目标应用后再刷新#${cachedRows.size}")
                return cachedRows
            }
            val refreshResult =
                ExchangeOptionsRefreshBridge.requestRefreshOptions(
                    ExchangeOptionsRefreshBridge.TARGET_SESAME_GRAIN,
                    UserMap.currentUid,
                )
            if (refreshResult.success) {
                Log.sesame("芝麻粒兑换🛒设置页使用目标应用刷新列表#${refreshResult.options.size}")
                return refreshResult.options
            }
            if (cachedRows.isNotEmpty()) {
                Log.sesame("芝麻粒兑换🛒远程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${refreshResult.message}")
                return cachedRows
            }
            Log.sesame("芝麻粒兑换🛒远程刷新失败，且无可用缓存快照#${refreshResult.message}")
            return emptyList()
        }
        val rowsResult =
            runCatching {
                refreshSesameGrainExchangeOptionsFromRpc()
            }.onFailure {
                Log.printStackTrace(TAG, "refreshSesameGrainExchangeOptionsForSettings.currentRpc err:", it)
            }
        val rows =
            rowsResult.getOrElse { throwable ->
                val cachedRows =
                    ExchangeOptionsCache.loadForSettingsCache(
                        UserMap.currentUid,
                        ExchangeOptionsRefreshBridge.TARGET_SESAME_GRAIN,
                    )
                if (cachedRows.isNotEmpty()) {
                    Log.sesame("芝麻粒兑换🛒当前进程刷新失败，设置页回退上次缓存快照#${cachedRows.size}#${throwable.message}")
                    cachedRows
                } else {
                    Log.sesame("芝麻粒兑换🛒当前进程刷新失败，且无可用缓存快照#${throwable.message}")
                    emptyList()
                }
            }
        Log.sesame("芝麻粒兑换🛒设置页刷新结构化列表#${rows.size}")
        return rows
    }

    private fun refreshSesameGrainExchangeOptionsFromRpc(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        querySesameGrainExchangeCandidates(forceRefresh).map { it.item.toOptionRow() }

    private fun querySesameGrainExchangeCandidates(forceRefresh: Boolean = false): List<SesameExchangeCandidate> {
        fun parse(payload: JSONObject): List<SesameExchangeCandidate> {
            val candidates = LinkedHashMap<String, SesameExchangeCandidate>()
            val items = payload.getJSONArray("items")
            for (i in 0 until items.length()) {
                val candidate = buildSesameExchangeCandidate(items.getJSONObject(i)) ?: continue
                candidates.putIfAbsent(candidate.item.id, candidate)
            }
            return candidates.values.toList()
        }
        val snapshot = ExchangeOptionsCache.getOrFetch(UserMap.currentUid, ExchangeOptionsRefreshBridge.TARGET_SESAME_GRAIN, forceRefresh) { session ->
            val pageSize = 20
            val pendingTabs = mutableListOf<String?>(null)
            val scannedTabs = LinkedHashSet<String>()
            val items = JSONArray()
            var tabIndex = 0
            while (tabIndex < pendingTabs.size) {
                val tab = pendingTabs[tabIndex++]
                val tabKey = tab ?: ""
                if (!scannedTabs.add(tabKey)) continue
                val seenItemIds = linkedSetOf<String>()
                var currentPage = 1
                while (true) {
                    val jo = session.read("items", JSONObject().put("tab", tabKey).put("pageNum", currentPage).put("pageSize", pageSize),
                        "${tabKey.ifBlank { "全部商品" }}第 $currentPage 页") {
                        JSONObject(AntSesameCreditRpcCall.queryExchangeList(currentPage, pageSize, tab))
                    }
                    check(ResChecker.checkRes(TAG, jo)) { "芝麻粒兑换列表查询失败" }
                    val data = jo.getJSONObject("data")
                    val tabList = data.optJSONArray("tabList")
                    if (tabList != null) {
                        for (i in 0 until tabList.length()) {
                            val discoveredTab = tabList.optJSONObject(i)?.optString("tab").orEmpty()
                                .ifEmpty { tabList.optString(i) }
                            if (discoveredTab.isNotBlank() && discoveredTab != "all" &&
                                !scannedTabs.contains(discoveredTab) && !pendingTabs.contains(discoveredTab)
                            ) {
                                pendingTabs.add(discoveredTab)
                            }
                        }
                    }
                    val list = data.getJSONArray("awardTemplateList")
                    val seenCount = seenItemIds.size
                    for (i in 0 until list.length()) {
                        val item = list.getJSONObject(i)
                        items.put(item)
                        item.optString("awardTemplateId").trim().takeIf { it.isNotBlank() }?.let { seenItemIds.add(it) }
                    }
                    val hasNext = data.optBoolean("hasNext", false)
                    if (hasNext) {
                        check(list.length() > 0 && seenItemIds.size > seenCount) {
                            "芝麻粒兑换分页未前进: tab=$tabKey currentPage=$currentPage count=${list.length()} hasNext=true"
                        }
                    }
                    session.commit(JSONObject().put("pendingTabs", JSONArray(pendingTabs.map { it ?: "" }))
                        .put("tabIndex", if (hasNext) tabIndex - 1 else tabIndex).put("pageNum", if (hasNext) currentPage + 1 else 1),
                        list.length(), if (hasNext) "${tabKey.ifBlank { "全部商品" }}第 ${currentPage + 1} 页" else "当前标签结束，继续后续标签或保存完整列表")
                    if (!hasNext) break
                    currentPage++
                    session.pageTurnDelay()
                }
            }
            val payload = JSONObject().put("items", items)
            ExchangeOptionsSnapshot(parse(payload).map { it.item.toOptionRow() }, payload)
        }
        val candidates = parse(snapshot.payload)
        val sesameGiftMap = IdMapManager.getInstance(SesameGiftMap::class.java)
        candidates.forEach { sesameGiftMap.add(it.item.id, it.item.displayName()) }
        sesameGiftMap.save(UserMap.currentUid)
        return candidates
    }

    internal fun refreshSesameGrainExchangeOptionsForRemote(forceRefresh: Boolean = false): List<ExchangeOptionRow> =
        refreshSesameGrainExchangeOptionsFromRpc(forceRefresh)

    internal suspend fun doSesameGrainExchange(): Unit =
        CoroutineUtils.run {
            try {
                // 保持原每日自动兑换额度，只记录已确认商品，不让其他商品失败导致重复兑换。
                val targetIds = ExchangeReplenisher.remainingSelectedIds(sesameGrainExchangeList?.value) {
                    !hasFlagToday(StatusFlags.FLAG_SESAME_GRAIN_EXCHANGE_DONE + "::" + it)
                }
                if (targetIds.isEmpty()) return@run
                val candidates = querySesameGrainExchangeCandidates()
                val remainingTargetIds = targetIds.toMutableSet()
                for (candidate in candidates) {
                    if (!targetIds.contains(candidate.item.id)) continue
                    remainingTargetIds.remove(candidate.item.id)
                    when (candidate.item.safety) {
                        ExchangeSafety.LOG_ONLY -> {
                            Log.sesame("芝麻粒兑换🛒已勾选[${candidate.item.displayName()}]#仅提醒，不自动兑换")
                        }
                        ExchangeSafety.AUTO, ExchangeSafety.UNAVAILABLE -> {
                            exchangeSesameGift(candidate.templateId, candidate.item.name)
                        }
                    }
                }

                val unresolvedTargetIds = remainingTargetIds
                unresolvedTargetIds
                    .forEach { Log.sesame("芝麻粒兑换🛒已勾选[$it]#本次列表未返回，保留配置不删除") }
                Log.sesame("芝麻粒兑换列表刷新完成#${candidates.size}")
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Log.printStackTrace(TAG, "doSesameGrainExchange 运行异常:", t)
            }
        }

    private fun buildSesameExchangeCandidate(item: JSONObject): SesameExchangeCandidate? {
        val templateId = item.optString("awardTemplateId").trim()
        if (templateId.isEmpty()) {
            return null
        }
        val name = item.optString("awardName", "未知商品")
        val extInfo = item.optJSONObject("extInfo")
        val pointNeeded = item.optString("point", item.optString("rawPoint", "0"))
        val tabLabel = item.optString("awardTabLabel", extInfo?.optString("awardTabLabel").orEmpty())
        val remainingBudget = item.optInt("remainingBudget", 0)
        val validType = extInfo?.optString("validType").orEmpty()
        val sendStart = item.optLong("sendStartTime", 0L)
        val sendEnd = item.optLong("sendEndTime", 0L)
        val now = System.currentTimeMillis()
        val statusParts = mutableListOf<String>()
        if (item.optBoolean("hasTaken", false)) {
            statusParts.add("已领取")
        }
        if (item.optBoolean("hasFinished", false)) {
            statusParts.add("已完成")
        }
        if (remainingBudget <= 0) {
            statusParts.add("库存不足")
        }
        if (tabLabel.isNotBlank()) {
            statusParts.add(tabLabel)
        }
        if (validType.isNotBlank()) {
            statusParts.add("有效期:$validType")
        }
        val notStarted = sendStart > 0L && now < sendStart
        val ended = sendEnd > 0L && now > sendEnd
        if (notStarted) {
            statusParts.add("未到兑换时间")
        }
        if (ended) {
            statusParts.add("兑换已结束")
        }
        val awardShouldKnow = extInfo?.optString("awardShouldKnow").orEmpty()
        val toUseAddress = extInfo?.optString("toUseAddress").orEmpty()
        val awardTabLabel = extInfo?.optString("awardTabLabel", tabLabel).orEmpty()
        val unavailable =
            item.optBoolean("hasTaken", false) ||
                item.optBoolean("hasFinished", false) ||
                remainingBudget <= 0 ||
                notStarted ||
                ended
        val unsafeByTab =
            tabLabel.equals("ONLINE_SHOPPING", true) ||
                awardTabLabel.equals("ONLINE_SHOPPING", true)
        val (baseSafety, baseReason) =
            ExchangeSafetyRules.classify(
                textValues =
                    listOf(
                        name,
                        item.optString("awardProdType"),
                        tabLabel,
                        awardTabLabel,
                        toUseAddress,
                        awardShouldKnow,
                    ),
                defaultReason = "涉及实付、下单或收货链路",
            )
        val safety =
            when {
                unavailable -> ExchangeSafety.UNAVAILABLE
                unsafeByTab -> ExchangeSafety.LOG_ONLY
                baseSafety == ExchangeSafety.LOG_ONLY -> ExchangeSafety.LOG_ONLY
                else -> ExchangeSafety.AUTO
            }
        val safetyReason =
            when {
                unavailable -> statusParts.firstOrNull().orEmpty().ifEmpty { "服务端状态不可兑换" }
                unsafeByTab -> "网购权益需手动处理"
                baseReason.isNotEmpty() -> baseReason
                else -> ""
            }
        val effectTags = ExchangeEffectCatalog.tagsFor(ExchangeEffectCatalog.SOURCE_SESAME_GRAIN, name)
        return SesameExchangeCandidate(
            item =
                ExchangeItem(
                    id = templateId,
                    name = name,
                    cost = ExchangeCost(pointText = "${pointNeeded}芝麻粒"),
                    limit =
                        ExchangeLimit(
                            stockText = "库存$remainingBudget",
                            validText = formatSesameExchangeWindow(sendStart, sendEnd),
                            statusText = statusParts.joinToString("、"),
                        ),
                    safety = safety,
                    safetyReason = safetyReason,
                    effectTags = effectTags,
                    displayMeta =
                        ExchangeEffectCatalog.displayMeta(
                            ExchangeEffectCatalog.SOURCE_SESAME_GRAIN,
                            name,
                            safety,
                            safetyReason,
                            effectTags,
                        ),
                ),
            templateId = templateId,
            pointNeeded = pointNeeded,
        )
    }

    private fun formatSesameExchangeWindow(
        startMillis: Long,
        endMillis: Long,
    ): String {
        if (startMillis <= 0L && endMillis <= 0L) {
            return ""
        }
        val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        val startText = startMillis.takeIf { it > 0L }?.let { formatter.format(Date(it)) }.orEmpty()
        val endText = endMillis.takeIf { it > 0L }?.let { formatter.format(Date(it)) }.orEmpty()
        return when {
            startText.isNotEmpty() && endText.isNotEmpty() -> "${startText}至$endText"
            startText.isNotEmpty() -> "${startText}起"
            else -> "${endText}止"
        }
    }

    /**
     * 执行具体的芝麻粒兑换请求
     */
    private fun exchangeSesameGift(
        templateId: String,
        name: String,
    ): Boolean {
        try {
            val detailResp = JSONObject(AntSesameCreditRpcCall.queryAwardDetail(templateId))
            if (!ExchangeSafetyRules.isSuccessResponse(detailResp) &&
                !ResChecker.checkRes(TAG, "芝麻粒兑换详情查询失败:", detailResp)
            ) {
                return false
            }
            val template = detailResp.optJSONObject("data")?.optJSONObject("awardTemplateVO")
            val detailCandidate = template?.let { buildSesameExchangeCandidate(it) }
            if (detailCandidate == null) {
                Log.error(TAG, "芝麻粒兑换🛒详情缺少有效 awardTemplateVO[$name] raw=$detailResp")
                return false
            }
            if (template?.optBoolean("hasTaken", false) == true || template?.optBoolean("hasFinished", false) == true) {
                setFlagToday(StatusFlags.FLAG_SESAME_GRAIN_EXCHANGE_DONE + "::" + templateId)
                Log.sesame("芝麻粒兑换🛒[$name]已确认领取或完成")
                return true
            }
            if (detailCandidate.item.safety != ExchangeSafety.AUTO) {
                Log.sesame("芝麻粒兑换🛒详情复核跳过[${detailCandidate.item.displayName()}]#${detailCandidate.item.safetyReason}")
                return false
            }

            val resString = AntSesameCreditRpcCall.obtainAward(templateId)
            val jo = JSONObject(resString)

            if (ExchangeSafetyRules.isSuccessResponse(jo) || ResChecker.checkRes(TAG, jo)) {
                val recordId = jo.optJSONObject("data")?.optString("awardRecordId", "").orEmpty()
                if (recordId.isBlank()) {
                    Log.sesame("芝麻粒兑换🛒[请求已接受但未确认] ${detailCandidate.item.name} 未返回awardRecordId，保留后续重试机会")
                    return false
                }

                val awardDetail = JSONObject(AntSesameCreditRpcCall.queryMyAwardDetail(recordId))
                if (!ExchangeSafetyRules.isSuccessResponse(awardDetail) &&
                    !ResChecker.checkRes(TAG, "芝麻粒兑换结果查询失败:", awardDetail)
                ) {
                    Log.error(TAG, "芝麻粒兑换🛒结果查询未确认[${detailCandidate.item.name}] recordId=$recordId raw=$awardDetail")
                    return false
                }
                if (awardDetail.optJSONObject("data") == null) {
                    Log.error(TAG, "芝麻粒兑换🛒结果查询缺少详情对象[${detailCandidate.item.name}] recordId=$recordId raw=$awardDetail")
                    return false
                }

                setFlagToday(StatusFlags.FLAG_SESAME_GRAIN_EXCHANGE_DONE + "::" + templateId)
                Log.sesame("芝麻粒兑换🛒[兑换已确认] ${detailCandidate.item.name} #消耗${detailCandidate.pointNeeded}粒")
                return true
            } else {
                val errorMsg = jo.optString("resultView", resString)
                Log.error(TAG, "兑换失败[$name]: $errorMsg")
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.printStackTrace(TAG, "exchangeSesameGift 错误:", t)
        }
        return false
    }
}
