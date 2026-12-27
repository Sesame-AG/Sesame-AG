package io.github.aoguai.sesameag.task.antOrchard

import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.util.CoroutineUtils
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.UserDataStore
import io.github.aoguai.sesameag.util.UserDataStoreManager
import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.EmptyCoroutineContext

private const val TAG = "OrchardChouChouLe"
private const val ACTIVITY_STATE_KEY = "orchard_draw_activity"

internal fun AntOrchard.runOrchardChouChouLe(userId: String, rewardsOnly: Boolean = false): TaskExecutionOutcome {
    try {
        require(userId.isNotBlank()) { "农场抽抽乐缺少 userId" }
        if (ApplicationHookConstants.isOffline()) return TaskExecutionOutcome.CANCELLED

        val dataStore = UserDataStoreManager.getInstance(userId)
            ?: throw IllegalStateException("农场抽抽乐账号存储不可用")
        val activityState = dataStore.get(ACTIVITY_STATE_KEY, String::class.java)?.let(::JSONObject) ?: JSONObject()
        val adapter = OrchardDrawTaskFlowAdapter(this, dataStore, activityState, rewardsOnly)
        if (!adapter.isActivityActive() && !adapter.shouldProbeNewRound()) return TaskExecutionOutcome.SKIPPED
        val entry = JSONObject(AntOrchardRpcCall.enterDrawActivity())
        adapter.recordActivityResponse(entry)
        val entrySuccess = if (entry.has("success")) entry.optBoolean("success")
            else entry.optString("code") == "100000000" || ResChecker.checkRes(TAG, entry)
        if (!entrySuccess) {
            Log.error(TAG, "农场抽抽乐活动查询失败 raw=$entry")
            return TaskExecutionOutcome.FAILED
        }
        val activity = entry.getJSONObject("drawActivity")
        val activityId = activity.getString("activityId")
        require(activityId.isNotBlank()) { "农场抽抽乐缺少 activityId" }
        activityState.put("activityId", activityId)
            .put("startTime", activity.optLong("startTime"))
            .put("endTime", activity.optLong("endTime"))
        dataStore.put(ACTIVITY_STATE_KEY, activityState.toString())
        if (!adapter.isActivityActive()) return TaskExecutionOutcome.SKIPPED
        require(entry.getJSONObject("drawAsset").getInt("blance") >= 0) { "农场抽抽乐余额无效" }

        val taskResult = TaskFlowEngine(
            adapter,
            roundSleepMs = executeIntervalInt.toLong(),
        ).run()
        if (taskResult.interrupted || ApplicationHookConstants.isOffline()) return TaskExecutionOutcome.CANCELLED
        if (!adapter.isActivityActive()) return TaskExecutionOutcome.SKIPPED

        val synced = JSONObject(AntOrchardRpcCall.syncDrawBalance(activityId))
        adapter.recordActivityResponse(synced)
        if (!ResChecker.checkRes(TAG, synced)) {
            Log.error(TAG, "农场抽抽乐余额同步失败 raw=$synced")
            return TaskExecutionOutcome.FAILED
        }
        var balance = synced.getJSONObject("drawAsset").getInt("blance")
        require(balance >= 0) { "农场抽抽乐同步余额无效" }
        while (balance > 0 && !ApplicationHookConstants.isOffline() && adapter.isActivityActive()) {
            val previousBalance = balance
            val response = JSONObject(AntOrchardRpcCall.batchDraw(activityId, balance, userId))
            adapter.recordActivityResponse(response)
            if (ApplicationHookConstants.isOffline()) return TaskExecutionOutcome.CANCELLED
            TaskExecutionReport.current()?.ensureCurrent(userId)
            if (response.opt("success") == false || !ResChecker.checkRes(TAG, response)) {
                Log.error(TAG, "农场抽抽乐抽奖失败 activityId=$activityId times=$balance code=${response.optString("code")}")
                return TaskExecutionOutcome.FAILED
            }
            balance = response.optJSONObject("drawAsset")?.optInt("blance", -1) ?: -1
            if (balance < 0 || balance >= previousBalance) {
                Log.error(TAG, "农场抽抽乐次数未确认减少，停止抽奖 前=$previousBalance 后=$balance")
                return TaskExecutionOutcome.FAILED
            }
            Log.orchard("农场抽抽乐次数减少${previousBalance - balance}，剩余$balance")
            // 抽奖结果仅表示抽中，不能据此确认支付红包等外部权益已入账。
            val prizes = response.optJSONArray("drawResultList")
            var incomplete = prizes == null || prizes.length() == 0
            if (prizes != null) {
                for (index in 0 until prizes.length()) {
                    val prize = prizes.optJSONObject(index)?.optJSONObject("prizeVO")
                    if (prize == null || prize.isNull("prizeName") || prize.optString("prizeName").isBlank()) {
                        incomplete = true
                        continue
                    }
                    val quantity = prize.optInt("prizeNum", -1)
                    val suffix = if (quantity > 0) " × $quantity" else ""
                    Log.orchard("农场抽抽乐抽中[${prize.optString("prizeName")}]$suffix")
                }
            }
            if (incomplete) {
                Log.error(TAG, "农场抽抽乐次数已扣减，奖品结果不完整，停止本次抽奖")
                return TaskExecutionOutcome.FAILED
            }
            // 剩余次数大于零时按农场 executeInterval 配置衔接下一次抽奖。
            if (balance > 0) CoroutineUtils.sleepCompat(executeIntervalInt.toLong())
        }
        return when {
            ApplicationHookConstants.isOffline() -> TaskExecutionOutcome.CANCELLED
            taskResult.failureCount > 0 -> TaskExecutionOutcome.FAILED
            taskResult.deferredUntil != null -> TaskExecutionOutcome.DEFERRED
            else -> TaskExecutionOutcome.SUCCESS
        }
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        TaskExecutionReport.current()?.recordException()
        Log.printStackTrace(TAG, "农场抽抽乐处理异常:", t)
        return TaskExecutionOutcome.FAILED
    }
}

private class OrchardDrawTaskFlowAdapter(
    private val orchard: AntOrchard,
    private val dataStore: UserDataStore,
    private val activityState: JSONObject,
    private val rewardsOnly: Boolean,
) : TaskFlowAdapter {
    override val moduleName: String = "芭芭农场"
    override val flowName: String = "农场抽抽乐任务"
    override val continueCurrentRoundOnRetryableFailure: Boolean = true

    fun isActivityActive(): Boolean {
        if (activityState.optBoolean("closed")) return false
        val now = System.currentTimeMillis()
        val endTime = activityState.optLong("endTime")
        if (endTime > 0 && now >= endTime) {
            activityState.put("closed", true).put("reason", "活动已到结束时间")
            dataStore.put(ACTIVITY_STATE_KEY, activityState.toString())
            Log.orchard("农场抽抽乐活动已结束 activityId=${activityState.optString("activityId")} endTime=$endTime")
            return false
        }
        return activityState.optLong("startTime") <= now
    }

    /**
     * 上一轮活动结束后每天最多重新探测一次新一轮活动：探测权由每日标识控制（本地自然日重置、跨日自动失效），
     * 避免本地残留的关闭状态永久阻断后续活动。
     */
    fun shouldProbeNewRound(): Boolean {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_DRAW_ACTIVITY_PROBED)) return false
        Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_DRAW_ACTIVITY_PROBED)
        activityState.remove("closed")
        activityState.remove("reason")
        activityState.remove("code")
        activityState.remove("probeDay")
        activityState.put("startTime", 0L).put("endTime", 0L)
        dataStore.put(ACTIVITY_STATE_KEY, activityState.toString())
        Log.orchard("农场抽抽乐上一轮活动已结束，重新探测新一轮活动")
        return true
    }

    fun recordActivityResponse(response: JSONObject) {
        if (response.optBoolean("activityExpire") ||
            (response.optString("code") == "2600000010" && !response.optBoolean("retriable", true))
        ) {
            response.optJSONObject("drawActivity")?.optString("activityId")?.takeIf { it.isNotBlank() }?.let {
                activityState.put("activityId", it)
            }
            activityState.put("closed", true)
                .put("code", response.optString("code"))
                .put("reason", response.optString("desc"))
            dataStore.put(ACTIVITY_STATE_KEY, activityState.toString())
            Status.setFlagToday(StatusFlags.FLAG_ANTORCHARD_DRAW_ACTIVITY_PROBED)
            Log.error(TAG, "农场抽抽乐活动停止，保留关闭状态当日不再探测 activity=$activityState raw=$response")
        }
    }

    override fun isFlowHandledToday(): Boolean = !isActivityActive()

    override fun onFlowHandledToday() = Log.orchard("农场抽抽乐活动不可执行，停止当前任务流")

    override fun query(): JSONObject {
        check(isActivityActive()) { "农场抽抽乐活动不可执行" }
        return JSONObject(AntOrchardRpcCall.listDrawTasks()).also(::recordActivityResponse)
    }

    override fun isQuerySuccess(response: JSONObject): Boolean =
        orchard.isOrchardRpcSuccessResponse(response) && response.optJSONArray("taskInfoList") != null

    override fun extractItems(response: JSONObject): List<TaskFlowItem> {
        val tasks = response.getJSONArray("taskInfoList")
        val items = mutableListOf<TaskFlowItem>()
        for (index in 0 until tasks.length()) {
            val task = tasks.getJSONObject(index)
            val base = task.getJSONObject("taskBaseInfo")
            val taskType = base.getString("taskType")
            val sceneCode = base.getString("sceneCode")
            require(taskType.isNotBlank() && sceneCode.isNotBlank()) { "农场抽抽乐任务缺少 sceneCode/taskType: $task" }
            val bizInfo = base.optString("bizInfo").takeIf { it.isNotBlank() }?.let { JSONObject(it) }
            val rights = task.optJSONObject("taskRights")
            val taskProgress = base.optInt("taskProgress")
            val taskRequire = base.optInt("taskRequire")
            val rightsTimes = rights?.optInt("rightsTimes") ?: 0
            val rightsLimit = rights?.optInt("rightsTimesLimit") ?: 0
            items.add(
                TaskFlowItem(
                    id = taskType,
                    title = bizInfo?.optString("title")?.takeIf { it.isNotBlank() } ?: taskType,
                    status = base.getString("taskStatus"),
                    type = taskType,
                    sceneCode = sceneCode,
                    actionType = if (bizInfo?.optJSONObject("xlightLogExtMap") != null) "XLIGHT"
                        else base.optString("taskProdPlayType"),
                    raw = task,
                    progress = "task=$taskProgress/$taskRequire rights=$rightsTimes/$rightsLimit " +
                        "received=${rights?.optInt("alreadyReceiveAwardCount") ?: 0}",
                    current = if (taskRequire > 0) taskProgress else rightsTimes,
                    limit = if (taskRequire > 0) taskRequire else rightsLimit,
                ),
            )
        }
        return items
    }

    override fun shouldSkip(item: TaskFlowItem): Boolean =
        rewardsOnly && mapPhase(item) != TaskFlowPhase.REWARD_READY

    override fun mapPhase(item: TaskFlowItem): TaskFlowPhase =
        when (item.status) {
            "FINISHED" -> TaskFlowPhase.REWARD_READY
            "TODO" -> when {
                item.actionType in setOf("VISIT_FLOAT_BALL", "XLIGHT") ||
                    GameCenterPlayRpcCall.resolveTaskAction(item.raw).action ==
                    GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT ||
                    (item.actionType == "CALL_APP_OUT_TASK" &&
                        item.raw?.optJSONObject("taskBaseInfo")?.optString("taskMode") == "NORMAL") ->
                    TaskFlowPhase.READY_TO_COMPLETE
                item.limit != null && item.current != null && item.current < item.limit ->
                    TaskFlowPhase.BUSINESS_ACTION

                else -> TaskFlowPhase.READY_TO_COMPLETE
            }
            "RECEIVED" -> if (item.raw?.optJSONObject("taskRights")?.let {
                    it.optInt("rightsTimesLimit") > it.optInt("rightsTimes")
                } == true && item.actionType == "XLIGHT"
            ) TaskFlowPhase.READY_TO_COMPLETE else TaskFlowPhase.TERMINAL
            else -> TaskFlowPhase.UNKNOWN
        }

    override fun complete(item: TaskFlowItem): TaskFlowActionResult {
        if (!isActivityActive()) return TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
            message = "农场抽抽乐活动已停止",
        )
        if (item.actionType == "XLIGHT") {
            val task = requireNotNull(item.raw)
            val base = task.getJSONObject("taskBaseInfo")
            val rights = task.getJSONObject("taskRights")
            return orchard.executeXLightTask(JSONObject(base.toString())
                .put("taskDisplayConfig", JSONObject(base.getString("bizInfo")))
                .put("taskId", item.id).put("actionType", "XLIGHT")
                .put("rightsTimes", rights.getInt("rightsTimes"))
                .put("rightsTimesLimit", rights.getInt("rightsTimesLimit")), item)
        }
        if (item.actionType != "VISIT_FLOAT_BALL") {
            val decision = GameCenterPlayRpcCall.resolveTaskAction(item.raw)
            if (decision.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT) {
                return runBlocking(TaskExecutionReport.current()?.let {
                    it.context + (it.executionJob ?: EmptyCoroutineContext)
                } ?: EmptyCoroutineContext) {
                    NonDurationGameTask.advance(requireNotNull(decision.mappedTask), item.raw,
                        detail = "taskId=${item.id} sceneCode=${item.sceneCode}", logger = Log::orchard,
                        confirmProgress = {
                            val refreshed = query()
                            if (!isQuerySuccess(refreshed)) null else {
                                val after = extractItems(refreshed).firstOrNull { it.id == item.id }
                                after != null && (after.status == "FINISHED" ||
                                    (after.current ?: 0) > (item.current ?: 0))
                            }
                        })
                }
            }
        }
        val response = JSONObject(AntOrchardRpcCall.finishDrawTask(item.sceneCode, item.type))
        recordActivityResponse(response)
        if (orchard.isOrchardRpcSuccessResponse(response)) {
            Log.orchard("农场抽抽乐任务完成请求已接受[${item.title}]")
            return TaskFlowActionResult.success()
        }
        return orchard.buildOrchardTaskFailureResult(
            response = response,
            taskId = item.id,
            title = item.title,
            action = "complete",
            rpc = "AntOrchardRpcCall.finishDrawTask",
            item = item,
        )
    }

    override fun receive(item: TaskFlowItem): TaskFlowActionResult {
        if (!isActivityActive()) return TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID,
            message = "农场抽抽乐活动已停止",
        )
        val response = JSONObject(AntOrchardRpcCall.receiveDrawTaskAward(item.sceneCode, item.type))
        recordActivityResponse(response)
        if (orchard.isOrchardRpcSuccessResponse(response)) {
            val count = response.optInt("incAwardCount")
            Log.orchard("农场抽抽乐领取任务奖励[${item.title}] 增加${count}次机会")
            return TaskFlowActionResult.success()
        }
        return orchard.buildOrchardTaskFailureResult(
            response = response,
            taskId = item.id,
            title = item.title,
            action = "receive",
            rpc = "AntOrchardRpcCall.receiveDrawTaskAward",
            item = item,
        )
    }

    override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String =
        "${action.logName}:${item.sceneCode}:${item.id}:${item.status}:${item.progress}"

    override fun logInfo(message: String) = Log.orchard(message)

    override fun logError(message: String) = Log.error(TAG, message)
}
