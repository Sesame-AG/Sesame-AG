package io.github.aoguai.sesameag.task.common

import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.AccountSessionIdentity
import io.github.aoguai.sesameag.hook.AccountSessionCheck
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.util.CoroutineUtils
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.TimeUtil
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import kotlin.random.Random

enum class TaskRpcFailureType {
    TERMINAL_DONE,
    BUSINESS_LIMIT,
    UNSUPPORTED_NO_CLOSURE,
    NON_RETRYABLE_INVALID,
    RETRYABLE_RPC,
    /** 原因未分类仍是失败，禁止转成待确认、补查或续接。 */
    UNKNOWN_NEEDS_REVIEW,
}

enum class TaskFlowPhase {
    REWARD_READY,
    READY_TO_COMPLETE,
    SIGNUP_REQUIRED,
    SIGNUP_COMPLETE,
    TERMINAL,
    BUSINESS_ACTION,
    UNSUPPORTED,
    UNKNOWN,
}

enum class TaskFlowAction(
    val logName: String,
) {
    RECEIVE("receive"),
    COMPLETE("complete"),
    SIGNUP("signup"),
    SEND("send"),
}

enum class DeferredReason {
    TIME_WINDOW,
    CAPACITY_LIMIT,
    /** 仅保留既有成功路径的业务刷新；禁止新增或扩大请求回查，失败不得进入，即使只在本轮。 */
    STATE_CONFIRMATION,
    PREREQUISITE_PENDING,
    CHILD_TASK_PENDING,
    NO_PROGRESS_COOLDOWN,
}

enum class TaskFlowDecision {
    BLACKLIST,
    STOP_TODAY_OR_CURRENT_CHAIN,
    MARK_HANDLED,
}

data class TaskFlowItem(
    val id: String,
    val title: String,
    val status: String,
    val type: String = "",
    val sceneCode: String = "",
    val actionType: String = "",
    val blacklistKeys: List<String> = listOf(id, title).filter { it.isNotBlank() },
    val raw: JSONObject? = null,
    val progress: String = "",
    val current: Int? = null,
    val limit: Int? = null,
)

data class TaskFlowActionResult(
    val success: Boolean,
    val failureType: TaskRpcFailureType? = null,
    val code: String = "",
    val message: String = "",
    val rpc: String = "",
    val raw: String = "",
    val detail: String = "",
    val stopCurrentRound: Boolean = false,
    // 单个任务的可重试失败不一定要停止同一快照里的其他独立任务。
    val continueCurrentRoundOnFailure: Boolean = false,
    // 警告：只有成功提交才能刷新后续状态。失败禁止回查、补提或转成下轮恢复。
    val refreshAfterAction: Boolean = false,
    // RPC 成功不一定代表服务端任务状态已经推进；用于控制进展统计和重复动作保护。
    val progressChanged: Boolean = true,
    val deferredReason: DeferredReason? = null,
    val deferredUntil: Long? = null,
    /** null 表示该调用方未提供提交证据，不能据此重放。 */
    val submissionStarted: Boolean? = null,
) {
    companion object {
        fun success(
            refreshAfterAction: Boolean = false,
            progressChanged: Boolean = true,
        ): TaskFlowActionResult =
            TaskFlowActionResult(
                success = true,
                refreshAfterAction = refreshAfterAction,
                progressChanged = progressChanged,
            )

        fun failure(
            failureType: TaskRpcFailureType,
            code: String = "",
            message: String = "",
            rpc: String = "",
            raw: String = "",
            detail: String = "",
            stopCurrentRound: Boolean = false,
            continueCurrentRoundOnFailure: Boolean = false,
        ): TaskFlowActionResult =
            TaskFlowActionResult(
                success = false,
                failureType = failureType,
                code = code,
                message = message,
                rpc = rpc,
                raw = raw,
                detail = detail,
                stopCurrentRound = stopCurrentRound,
                continueCurrentRoundOnFailure = continueCurrentRoundOnFailure,
                progressChanged = false,
            )

        fun defer(
            deferredReason: DeferredReason,
            message: String = "",
            rpc: String = "",
            raw: String = "",
            detail: String = "",
            deferredUntil: Long? = null,
            stopCurrentRound: Boolean = false,
            refreshAfterAction: Boolean = false,
            progressChanged: Boolean = false,
        ): TaskFlowActionResult =
            TaskFlowActionResult(
                success = false,
                message = message,
                rpc = rpc,
                raw = raw,
                detail = detail,
                stopCurrentRound = stopCurrentRound,
                refreshAfterAction = refreshAfterAction,
                progressChanged = progressChanged,
                deferredReason = deferredReason,
                deferredUntil = deferredUntil,
            )
    }
}

data class TaskFlowSnapshot(
    val totalTasks: Int,
    val completedTasks: Int,
    val availableTasks: Int,
    val unresolvedTasks: Int = 0,
) {
    val isComplete: Boolean
        get() = completedTasks >= totalTasks && availableTasks == 0 && unresolvedTasks == 0
}

data class TaskFlowRoundAction(
    val action: String,
    val taskName: String = "",
) {
    fun describe(): String = if (taskName.isBlank()) action else "$action：$taskName"
}

data class TaskFlowRunResult(
    val completed: Boolean,
    val progressed: Boolean,
    val stopped: Boolean,
    val rounds: Int,
    val actionAttempted: Boolean = false,
    val progressChanged: Boolean = progressed,
    val interrupted: Boolean = false,
    val deferredCount: Int = 0,
    val deferredReasonCounts: Map<DeferredReason, Int> = emptyMap(),
    val failureCount: Int = 0,
    val deferredUntil: Long? = null,
)

private data class TaskFlowActionCandidate(
    val index: Int,
    val item: TaskFlowItem,
    val initialAction: TaskFlowAction,
)

/**
 * 动作去重状态的生命周期由调用方决定；默认每次任务流运行独立创建。
 */
class TaskFlowExecutionState {
    internal val deferredActionKeys = mutableMapOf<String, Long>()
    internal val deferredActionReasons = mutableMapOf<String, DeferredReason>()
    internal val executedActionKeys = mutableSetOf<String>()
}

interface TaskFlowAdapter {
    val moduleName: String
    val flowName: String

    /** 区分同一模块的不同业务入口。 */
    val stateScope: String
        get() = flowName

    /** 单项请求失败后能否继续处理其他独立任务。 */
    val continueCurrentRoundOnRetryableFailure: Boolean
        get() = false

    fun query(): JSONObject

    fun isQuerySuccess(response: JSONObject): Boolean = true

    fun isQueryComplete(response: JSONObject): Boolean = isQuerySuccess(response)

    fun extractItems(response: JSONObject): List<TaskFlowItem>

    fun mapPhase(item: TaskFlowItem): TaskFlowPhase

    fun isFlowHandledToday(): Boolean = false

    fun onFlowHandledToday() {
        logInfo("$flowName[今日完成标记已存在，跳过任务流]")
    }

    fun shouldSkipByTodayState(item: TaskFlowItem): Boolean = false

    /** 身份比较不包含阶段和进度；有多条业务实例的适配器补充服务端实例标识。 */
    fun isSameTask(previous: TaskFlowItem, current: TaskFlowItem): Boolean =
        previous.id.isNotBlank() &&
            previous.raw?.optString("activityId").orEmpty() == current.raw?.optString("activityId").orEmpty() &&
            previous.raw?.optString("periodId").orEmpty() == current.raw?.optString("periodId").orEmpty() &&
            blacklistKey(previous, TaskFlowAction.COMPLETE) == blacklistKey(current, TaskFlowAction.COMPLETE)

    fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean =
        previous.current != null && current.current != null && current.current > previous.current

    /** 由所属业务确认本轮提交的结果；列表缺项本身不是完成依据。 */
    fun isPendingActionResolved(
        item: TaskFlowItem,
        action: TaskFlowAction,
        response: JSONObject,
        items: List<TaskFlowItem>,
    ): Boolean = false

    /** false 表示本轮未确认进展，null 则由任务流按阶段和进度确认。 */
    fun isPendingActionResolved(
        item: TaskFlowItem,
        action: TaskFlowAction,
        response: JSONObject,
        items: List<TaskFlowItem>,
        submitted: JSONObject?,
    ): Boolean? = isPendingActionResolved(item, action, response, items).takeIf { it }

    fun shouldSkip(item: TaskFlowItem): Boolean = false

    fun shouldSkipItem(item: TaskFlowItem, phase: TaskFlowPhase, autoBlacklist: Set<String>): Boolean {
        if (phase != TaskFlowPhase.REWARD_READY && isBlacklisted(item, autoBlacklist)) return true
        return shouldSkip(item)
    }

    /** A conservatively skipped item that still needs service-side or manual progress blocks completion. */
    fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean = false

    fun receive(item: TaskFlowItem): TaskFlowActionResult = unsupportedAction(item, TaskFlowAction.RECEIVE)

    fun complete(item: TaskFlowItem): TaskFlowActionResult = unsupportedAction(item, TaskFlowAction.COMPLETE)

    fun signup(item: TaskFlowItem): TaskFlowActionResult = unsupportedAction(item, TaskFlowAction.SIGNUP)

    fun send(item: TaskFlowItem): TaskFlowActionResult = unsupportedAction(item, TaskFlowAction.SEND)

    fun actionKey(
        item: TaskFlowItem,
        action: TaskFlowAction,
    ): String {
        val progressKey = item.current?.toString() ?: item.progress.ifBlank { "NO_PROGRESS" }
        val typeKey = item.actionType.ifBlank { item.type.ifBlank { "NO_TYPE" } }
        return "${action.logName}:${item.id}:$progressKey:$typeKey"
    }

    fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>? = null): Boolean =
        item.blacklistKeys.any { TaskBlacklist.isTaskInBlacklist(moduleName, it, autoBlacklist) }

    fun blacklistKey(item: TaskFlowItem, action: TaskFlowAction): String {
        if (item.id.isBlank()) return ""
        val instance = item.raw?.optString("recordId").orEmpty()
        val reward = if (action == TaskFlowAction.RECEIVE) item.raw?.optString("assetId").orEmpty() else ""
        val key = org.json.JSONArray(listOf(
            stateScope, item.sceneCode, item.type, item.id, instance, action.name, reward,
            item.raw?.optString("activityId").orEmpty(), item.raw?.optString("periodId").orEmpty(),
        )).toString()
        return if (action == TaskFlowAction.RECEIVE && item.current != null && (item.limit ?: 0) > 1) {
            "$key:${item.current}"
        } else key
    }

    fun afterSuccess(
        item: TaskFlowItem,
        action: TaskFlowAction,
        result: TaskFlowActionResult,
    ) = Unit

    fun afterFailure(
        item: TaskFlowItem,
        action: TaskFlowAction,
        result: TaskFlowActionResult,
        decision: TaskFlowDecision,
    ) = Unit

    fun afterDeferred(
        item: TaskFlowItem,
        action: TaskFlowAction,
        result: TaskFlowActionResult,
    ) = Unit

    fun onAllTasksDone(snapshot: TaskFlowSnapshot) = Unit

    fun onQueryFailed(response: JSONObject) {
        logError("$flowName[任务查询失败] code=${RpcOfflineRisk.extractCode(response)}")
    }

    fun onUnknownPhase(
        item: TaskFlowItem,
        phase: TaskFlowPhase,
    ) {
        logError("$flowName[未知状态：${item.title}，状态：${item.status}，phase=$phase]")
    }

    fun logInfo(message: String)

    fun logError(message: String)

    private fun unsupportedAction(
        item: TaskFlowItem,
        action: TaskFlowAction,
    ): TaskFlowActionResult =
        TaskFlowActionResult.failure(
            failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            message = "adapter未实现${action.logName}",
            rpc = "TaskFlowAdapter.${action.logName}",
            detail = "taskId=${item.id} taskName=${item.title} status=${item.status}",
        )
}

/** 统一任务执行流程：执行、领奖、刷新和确认进展；不负责注册持久任务调度。 */
class TaskFlowEngine(
    private val adapter: TaskFlowAdapter,
    private val roundSleepMs: Long = 850L,
    private val executionState: TaskFlowExecutionState = TaskFlowExecutionState(),
) {
    private companion object {
        const val ROUND_SLEEP_JITTER_MS = 1275L
    }

    fun run(initialResponse: JSONObject? = null): TaskFlowRunResult {
        val session = AccountSessionCoordinator.currentSession()
        val identity = session?.let { AccountSessionIdentity(it.userId, it.sessionEpoch) }
        try {
            return runFlow(identity, TimeUtil.getDateStr(), initialResponse)
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        } catch (t: Throwable) {
            TaskExecutionReport.current()?.recordException()
            throw t
        }
    }

    private fun runFlow(
        identity: AccountSessionIdentity?,
        day: String,
        initialResponse: JSONObject?,
    ): TaskFlowRunResult {
        val executed = executionState.executedActionKeys
        val capacityLimited = mutableSetOf<String>()
        val pending = mutableMapOf<String, Triple<TaskFlowItem, TaskFlowAction, TaskFlowActionResult>>()
        val failures = mutableSetOf<String>()
        val skippedToday = mutableSetOf<String>()
        val autoBlacklist = mutableSetOf<String>()
        var rounds = 0
        var progressed = false
        var actionAttempted = false
        var submitted = 0
        var notSubmitted = 0
        var submissionUnknown = 0
        var progressCount = 0
        var rewardCount = 0
        var stopActions = false

        fun recordUnresolved(
            key: String,
            item: TaskFlowItem,
            action: TaskFlowAction,
            result: TaskFlowActionResult,
            pendingDecision: TaskFlowDecision? = null,
        ) {
            TaskExecutionReport.current()?.ensureCurrent()
            val failedAction = adapter.blacklistKey(item, action)
            val failureKey = if (pendingDecision != null && failedAction.isNotBlank()) failedAction else key
            if (!failures.add(failureKey)) return
            val type = result.failureType ?: TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
            val decision = pendingDecision ?: when {
                result.stopCurrentRound -> TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN
                type == TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW && result.code.isBlank() &&
                    result.submissionStarted != true -> TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN
                type == TaskRpcFailureType.BUSINESS_LIMIT &&
                    (result.submissionStarted == false || result.code == "FOREST_RESTRICTED_THIS_ROUND") ->
                    TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN
                else -> decideFailure(type)
            }
            if (decision == TaskFlowDecision.BLACKLIST && identity != null && TimeUtil.getDateStr() == day) {
                if (item.id.isNotBlank() && failedAction.isNotBlank()) AccountSessionCoordinator.withCurrentSession(identity) {
                    autoBlacklist.add(failedAction)
                    TaskBlacklist.addToBlacklist(adapter.moduleName, failedAction, item.title)
                }
            }
            logFailure(item, action, result, type, decision)
            adapter.afterFailure(item, action, result.copy(failureType = type), decision)
        }

        fun finish(
            completed: Boolean = false,
            interrupted: Boolean = false,
            queryFailed: Boolean = false,
            waiting: Map<String, Long> = emptyMap(),
            unresolved: Int = 0,
        ): TaskFlowRunResult {
            // 正常结束时仍在 pending 的动作已在完整列表中确认同一阶段、同一进度。
            // 查询失败只能停止当前链路，不能据此判定当日无进展。
            if (!interrupted) {
                for ((key, submission) in pending) {
                    val (item, action, submitted) = submission
                    val reason = if (queryFailed) "提交后业务回查失败" else "本轮最终回查未确认业务进展"
                    recordUnresolved(key, item, action, submitted.copy(
                        success = false,
                        failureType = if (queryFailed) TaskRpcFailureType.RETRYABLE_RPC else TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = if (submitted.message.isBlank()) reason else "$reason；${submitted.message}",
                        progressChanged = false, deferredReason = null, deferredUntil = null,
                        refreshAfterAction = false,
                    ), pendingDecision = if (queryFailed) TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN else TaskFlowDecision.BLACKLIST)
                }
            }
            val counts = waiting.keys.mapNotNull { executionState.deferredActionReasons[it] }.groupingBy { it }.eachCount()
            val result = TaskFlowRunResult(
                completed = completed && pending.isEmpty() && failures.isEmpty() && !stopActions && !interrupted && !queryFailed && waiting.isEmpty(),
                progressed = progressed,
                stopped = stopActions || interrupted || queryFailed,
                rounds = rounds,
                actionAttempted = actionAttempted,
                interrupted = interrupted,
                deferredCount = counts.values.sum(),
                deferredReasonCounts = counts,
                failureCount = if (queryFailed) maxOf(1, failures.size) else failures.size,
                deferredUntil = waiting.values.minOrNull(),
            )
            val actions = if (submitted + notSubmitted + submissionUnknown == 0) "" else
                "[已提交:$submitted][未提交:$notSubmitted][提交未知:$submissionUnknown]" +
                    "[进展确认:$progressCount][领奖状态确认:$rewardCount]"
            logFinalSummary(result, unresolved, skippedToday.size, actions)
            TaskExecutionReport.current()?.recordFlow(executionState, adapter.moduleName, adapter.flowName, result)
            return result
        }

        while (true) {
            TaskExecutionReport.current()?.ensureCurrent()
            if (Thread.currentThread().isInterrupted) throw InterruptedException("任务流已中断")
            if (rounds > 0 && roundSleepMs > 0L) {
                CoroutineUtils.sleepCompat(roundSleepMs + Random.nextLong(0, ROUND_SLEEP_JITTER_MS))
            }
            if (TimeUtil.getDateStr() != day || ApplicationHookConstants.isOffline() || identity != null &&
                AccountSessionCoordinator.checkCurrentSession(identity.userId, identity.sessionEpoch) !is AccountSessionCheck.Current
            ) return finish(interrupted = true)
            if (pending.isEmpty() && rounds == 0 && adapter.isFlowHandledToday()) {
                adapter.onFlowHandledToday()
                return finish(completed = true)
            }

            rounds++
            val response = try {
                if (rounds == 1 && initialResponse != null) initialResponse else adapter.query()
            } catch (e: CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw e
            } catch (t: Throwable) {
                if (ApplicationHookConstants.isOffline()) return finish(interrupted = true)
                adapter.logError("${adapter.flowName}[任务查询异常] ${t.message}")
                return finish(queryFailed = true)
            }
            TaskExecutionReport.current()?.ensureCurrent()
            if (TimeUtil.getDateStr() != day || identity != null &&
                AccountSessionCoordinator.checkCurrentSession(identity.userId, identity.sessionEpoch) !is AccountSessionCheck.Current
            ) return finish(interrupted = true)
            RpcOfflineRisk.enterOfflineIfNeeded(adapter.flowName, response)
            if (RpcDailyCircuit.isStopResponse(response) || ApplicationHookConstants.isOffline()) {
                return finish(interrupted = true)
            }
            if (!adapter.isQuerySuccess(response)) {
                adapter.onQueryFailed(response)
                return finish(queryFailed = true)
            }

            val items = adapter.extractItems(response)
            val queryComplete = adapter.isQueryComplete(response)
            var confirmed = 0
            val pendingCount = pending.size
            val submissions = pending.iterator()
            while (submissions.hasNext()) {
                val (key, submission) = submissions.next()
                val (previous, action, result) = submission
                val asset = if (action == TaskFlowAction.RECEIVE) previous.raw?.optString("assetId").orEmpty() else ""
                val matches = items.filter { current ->
                    if (!adapter.isSameTask(previous, current)) return@filter false
                    val currentAsset = current.raw?.optString("assetId").orEmpty()
                    asset.isBlank() || asset == currentAsset
                }.distinctBy { actionSnapshotKey(it, action) }
                val refreshed = matches.singleOrNull()
                val resolved = try {
                    val details = JSONObject().put("submissionStarted", result.submissionStarted ?: JSONObject.NULL)
                        .put("rpc", result.rpc).put("code", result.code).put("raw", result.raw)
                        .put("detail", result.detail).put("message", result.message)
                    adapter.isPendingActionResolved(previous, action, response, items, details)
                } catch (t: Throwable) {
                    if (t is CancellationException || t is InterruptedException) throw t
                    if (ApplicationHookConstants.isOffline()) return finish(interrupted = true)
                    recordUnresolved(key, previous, action, result.copy(
                        success = false,
                        failureType = if (t is java.io.IOException) TaskRpcFailureType.RETRYABLE_RPC
                            else TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "提交后的业务查询异常：${t.message}", progressChanged = false,
                        deferredReason = null, deferredUntil = null, refreshAfterAction = false,
                    ), pendingDecision = TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN)
                    submissions.remove()
                    continue
                }
                val phase = refreshed?.let(adapter::mapPhase)
                val phaseConfirmed = when (action) {
                    TaskFlowAction.RECEIVE -> phase == TaskFlowPhase.TERMINAL
                    TaskFlowAction.COMPLETE, TaskFlowAction.SEND -> phase == TaskFlowPhase.REWARD_READY ||
                        phase == TaskFlowPhase.TERMINAL
                    TaskFlowAction.SIGNUP -> phase == TaskFlowPhase.SIGNUP_COMPLETE || phase == TaskFlowPhase.READY_TO_COMPLETE ||
                        phase == TaskFlowPhase.REWARD_READY || phase == TaskFlowPhase.TERMINAL ||
                        phase == TaskFlowPhase.BUSINESS_ACTION && adapter.mapPhase(previous) != TaskFlowPhase.BUSINESS_ACTION
                }
                val progressConfirmed = refreshed != null && adapter.hasProgress(previous, refreshed)
                // 必须以本次查询的业务进度为准，不能用提交时的标记撤销去重后反复提交。
                if (resolved ?: (phaseConfirmed || progressConfirmed)) {
                    adapter.afterSuccess(previous, action, result.copy(
                        success = true, progressChanged = true, deferredReason = null,
                    ))
                    progressed = true
                    if (action == TaskFlowAction.RECEIVE) rewardCount++ else progressCount++
                    confirmed++
                } else {
                    // 已受理且列表暂未推进：只随其他动作的正常刷新继续确认，不为它单独重拉。
                    if (queryComplete && refreshed != null && !progressConfirmed && previous.id.isNotBlank() &&
                        phase != TaskFlowPhase.UNKNOWN && actionSnapshotKey(refreshed, action) == key
                    ) continue
                    val message = when {
                        matches.size > 1 -> "原任务存在多条不同进度"
                        refreshed == null -> "未查到原任务"
                        phase == TaskFlowPhase.UNKNOWN -> "原任务状态不明"
                        !queryComplete -> "业务列表不完整"
                        else -> "未确认原任务收益"
                    }
                    recordUnresolved(key, previous, action, result.copy(
                        success = false,
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        continueCurrentRoundOnFailure = true,
                        message = if (result.message.isBlank()) message else "$message；${result.message}",
                        progressChanged = false, deferredReason = null, deferredUntil = null,
                        refreshAfterAction = false,
                    ), pendingDecision = TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN)
                }
                submissions.remove()
            }
            if (confirmed > 0) adapter.logInfo("${adapter.flowName}[本批回查确认进展:$confirmed/$pendingCount]")
            autoBlacklist.addAll(TaskBlacklist.getBlacklist(adapter.moduleName))

            var refresh = false
            val waiting = linkedMapOf<String, Long>()
            val roundActions = mutableListOf<TaskFlowRoundAction>()
            for ((_, item, action) in buildActionCandidates(items, autoBlacklist)) {
                if (ApplicationHookConstants.isOffline()) return finish(interrupted = true)
                val key = actionSnapshotKey(item, action)
                val businessKey = adapter.blacklistKey(item, action)
                // 回查未明确前，同一业务动作不能因列表展示的进度不同而再次提交。
                if (businessKey.isNotBlank() && pending.values.any { (previous, submittedAction, _) ->
                        submittedAction == action && adapter.blacklistKey(previous, action) == businessKey
                    }) continue
                if (key in failures || businessKey in failures || key in autoBlacklist || businessKey in autoBlacklist) {
                    executionState.deferredActionKeys.remove(key)
                    executionState.deferredActionReasons.remove(key)
                    if (key !in failures && businessKey !in failures) skippedToday.add(key)
                    continue
                }
                val until = executionState.deferredActionKeys[key]
                if (until != null && until > System.currentTimeMillis()) {
                    waiting[key] = until
                    continue
                }
                if (key in executed || key in capacityLimited || stopActions && action != TaskFlowAction.RECEIVE) continue
                if (refresh && adapter.shouldSkip(item)) continue
                executionState.deferredActionKeys.remove(key)
                executionState.deferredActionReasons.remove(key)

                val result = executeAction(item, action)
                when (result.submissionStarted) {
                    true -> submitted++
                    false -> notSubmitted++
                    null -> submissionUnknown++
                }
                TaskExecutionReport.current()?.ensureCurrent()
                if (Thread.currentThread().isInterrupted) throw InterruptedException("任务流已中断")
                if (identity != null &&
                    AccountSessionCoordinator.checkCurrentSession(identity.userId, identity.sessionEpoch) !is AccountSessionCheck.Current
                ) return finish(interrupted = true)
                if (ApplicationHookConstants.isOffline() ||
                    runCatching { RpcDailyCircuit.isStopResponse(JSONObject(result.raw)) }.getOrDefault(false)
                ) return finish(interrupted = true)
                val reason = result.deferredReason
                val resumeAt = result.deferredUntil
                // 只有尚未到期的真实计时业务可以等待；失败和过期时间不得重新登记子任务。
                if (result.failureType == null && resumeAt != null && reason != null && resumeAt > System.currentTimeMillis() &&
                    reason in setOf(DeferredReason.TIME_WINDOW, DeferredReason.CHILD_TASK_PENDING)
                ) {
                    executionState.deferredActionKeys[key] = resumeAt
                    executionState.deferredActionReasons[key] = reason
                    waiting[key] = resumeAt
                    adapter.afterDeferred(item, action, result)
                    logDeferred(item, action, result, reason)
                    roundActions += TaskFlowRoundAction(deferredActionText(action, reason, result.refreshAfterAction), item.title)
                    if (result.stopCurrentRound) break
                    continue
                }

                // 容量不足时没有领取。当前扫描不重复检查，资源消耗后的下一次扫描仍可领取。
                if (reason == DeferredReason.CAPACITY_LIMIT && result.failureType == null &&
                    !result.success && result.submissionStarted != true
                ) capacityLimited += key else executed += key
                val terminal = result.failureType == TaskRpcFailureType.TERMINAL_DONE
                // 失败必须走失败分支；已发送、空回包或缺错误码均不是转待确认、回查或续接的依据。
                val confirmation = result.failureType == null && result.submissionStarted != false &&
                    (reason == DeferredReason.STATE_CONFIRMATION || reason == null && result.success && !result.progressChanged)
                val skipped = result.failureType == null && !result.success && !terminal && !confirmation &&
                    reason != null && reason !in setOf(DeferredReason.TIME_WINDOW, DeferredReason.CHILD_TASK_PENDING) &&
                    result.submissionStarted != true
                if (!skipped && result.submissionStarted != false) actionAttempted = true
                when {
                    terminal -> {
                        logFailure(item, action, result, TaskRpcFailureType.TERMINAL_DONE, TaskFlowDecision.MARK_HANDLED)
                        adapter.afterFailure(item, action, result, TaskFlowDecision.MARK_HANDLED)
                        progressed = true
                        refresh = true
                        roundActions += TaskFlowRoundAction("终态成功", item.title)
                    }
                    confirmation -> {
                        pending[key] = Triple(item, action, result)
                        refresh = true
                        roundActions += TaskFlowRoundAction("${action.logName}本轮回查", item.title)
                        if (result.stopCurrentRound) stopActions = true
                    }
                    skipped || result.failureType == null && result.success &&
                        !result.progressChanged && result.submissionStarted == false -> {
                        refresh = refresh || result.refreshAfterAction
                        roundActions += TaskFlowRoundAction("跳过${action.logName}", item.title)
                    }
                    result.success && result.failureType == null -> {
                        if (result.submissionStarted != false) adapter.afterSuccess(item, action, result)
                        if (result.progressChanged) {
                            if (action == TaskFlowAction.RECEIVE) rewardCount++ else progressCount++
                        }
                        progressed = progressed || result.progressChanged
                        refresh = true
                        roundActions += TaskFlowRoundAction(successActionText(action), item.title)
                        if (result.stopCurrentRound) stopActions = true
                    }
                    else -> {
                        recordUnresolved(key, item, action, result)
                        roundActions += TaskFlowRoundAction("${action.logName}失败", item.title)
                        // 单个动作失败不阻断其余任务；仅响应调用方明确的停止要求。
                        if (result.stopCurrentRound) stopActions = true
                    }
                }
            }
            if (roundActions.isNotEmpty()) {
                adapter.logInfo("${adapter.flowName}[轮次:$rounds][本轮动作:${describeRoundActions(roundActions)}]")
            }
            if (refresh) continue

            val snapshot = buildSnapshot(items, autoBlacklist, failures, skippedToday)
            if (queryComplete && snapshot.isComplete && pending.isEmpty() && failures.isEmpty() && waiting.isEmpty() && !stopActions) {
                adapter.onAllTasksDone(snapshot)
            }
            return finish(completed = queryComplete && snapshot.isComplete,
                queryFailed = !queryComplete, waiting = waiting, unresolved = snapshot.unresolvedTasks)
        }
    }

    private fun actionSnapshotKey(
        item: TaskFlowItem,
        action: TaskFlowAction,
    ): String =
        listOf(
            adapter.moduleName,
            adapter.stateScope,
            action.logName,
            adapter.actionKey(item, action),
            adapter.blacklistKey(item, action).ifBlank { item.title },
            item.raw?.optString("activityId").orEmpty(),
            item.raw?.optString("periodId").orEmpty(),
            item.status,
            item.type,
            item.sceneCode,
            item.actionType,
            item.current?.toString().orEmpty(),
            item.limit?.toString().orEmpty(),
            item.progress,
        ).joinToString("|")

    private fun buildSnapshot(
        items: List<TaskFlowItem>,
        autoBlacklist: Set<String>,
        failures: Set<String>,
        skippedToday: MutableSet<String>,
    ): TaskFlowSnapshot {
        var totalTasks = 0
        var completedTasks = 0
        var availableTasks = 0
        var unresolvedTasks = 0
        for (item in items) {
            val phase = if (adapter.shouldSkipByTodayState(item)) null else adapter.mapPhase(item)
            if (phase == null || adapter.shouldSkipItem(item, phase, autoBlacklist)) {
                // 预筛掉的当日停止项没有进入动作循环，汇总时与本轮失败分开计数。
                val stoppedPhase = if (item.blacklistKeys.any { it in autoBlacklist }) phase ?: adapter.mapPhase(item) else null
                val action = stoppedPhase?.toAction()
                if (action != null) {
                    val key = actionSnapshotKey(item, action)
                    val businessKey = adapter.blacklistKey(item, action)
                    if (businessKey in autoBlacklist && businessKey !in failures && key !in failures) skippedToday.add(key)
                }
                if (adapter.isUnresolvedWhenSkipped(item, autoBlacklist) || stoppedPhase != null && stoppedPhase != TaskFlowPhase.TERMINAL) {
                    totalTasks++
                    unresolvedTasks++
                }
                continue
            }

            totalTasks++
            val action = phase.toAction()
            if (action != null && autoBlacklist.isNotEmpty()) {
                val key = actionSnapshotKey(item, action)
                val businessKey = adapter.blacklistKey(item, action)
                if (businessKey in autoBlacklist || key in autoBlacklist) {
                    if (businessKey !in failures && key !in failures) skippedToday.add(key)
                    unresolvedTasks++
                    continue
                }
            }
            when (phase) {
                TaskFlowPhase.TERMINAL -> completedTasks++

                TaskFlowPhase.REWARD_READY,
                TaskFlowPhase.READY_TO_COMPLETE,
                TaskFlowPhase.SIGNUP_REQUIRED,
                TaskFlowPhase.SIGNUP_COMPLETE,
                -> availableTasks++

                TaskFlowPhase.BUSINESS_ACTION,
                TaskFlowPhase.UNSUPPORTED,
                TaskFlowPhase.UNKNOWN,
                -> unresolvedTasks++
            }
        }
        return TaskFlowSnapshot(totalTasks, completedTasks, availableTasks, unresolvedTasks)
    }

    private fun buildActionCandidates(
        items: List<TaskFlowItem>,
        autoBlacklist: Set<String>,
    ): List<TaskFlowActionCandidate> {
        val candidates = mutableListOf<TaskFlowActionCandidate>()
        for ((index, item) in items.withIndex()) {
            if (adapter.shouldSkipByTodayState(item)) continue
            val phase = adapter.mapPhase(item)
            if (adapter.shouldSkipItem(item, phase, autoBlacklist)) continue
            val action = phase.toAction() ?: if (
                (phase == TaskFlowPhase.BUSINESS_ACTION ||
                    (phase == TaskFlowPhase.UNKNOWN && item.status in setOf("TODO", "WAIT_COMPLETE"))) &&
                ThirdPartyTask.resolve(item) != null
            ) {
                TaskFlowAction.COMPLETE
            } else null
            if (action == null) {
                if (phase == TaskFlowPhase.UNKNOWN) adapter.onUnknownPhase(item, phase)
                continue
            }

            candidates.add(TaskFlowActionCandidate(index, item, action))
        }
        // 优先领奖，同一状态和进度下的动作只执行一次。
        return candidates
            .sortedWith(
                compareBy<TaskFlowActionCandidate> { actionPriority(it.initialAction) }
                    .thenBy { it.index },
            ).distinctBy { candidate ->
                actionSnapshotKey(candidate.item, candidate.initialAction)
            }
    }

    private fun executeAction(
        item: TaskFlowItem,
        action: TaskFlowAction,
    ): TaskFlowActionResult {
        TaskExecutionReport.current()?.ensureCurrent()
        val received =
            try {
                when (action) {
                    TaskFlowAction.RECEIVE -> adapter.receive(item)
                    TaskFlowAction.COMPLETE -> ThirdPartyTask.resolve(item)?.let(ThirdPartyTask::complete) ?: adapter.complete(item)
                    TaskFlowAction.SIGNUP -> adapter.signup(item)
                    TaskFlowAction.SEND -> adapter.send(item)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw e
            } catch (t: Throwable) {
                // 调用异常就是本次失败，保留原错误；禁止改成 defer、补查状态或重排请求。
                TaskExecutionReport.current()?.recordException()
                TaskFlowActionResult.failure(
                    failureType = if (t is java.io.IOException) TaskRpcFailureType.RETRYABLE_RPC
                        else TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                    message = t.message.orEmpty(),
                    rpc = "TaskFlowEngine.${action.logName}",
                    raw = t.toString(),
                )
            }
        val result = if (received.failureType == TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE &&
            received.code == "400000040"
        ) received.copy(failureType = TaskRpcFailureType.NON_RETRYABLE_INVALID) else received
        return if (adapter.continueCurrentRoundOnRetryableFailure &&
            !result.stopCurrentRound &&
            result.failureType == TaskRpcFailureType.RETRYABLE_RPC &&
            !result.continueCurrentRoundOnFailure
        ) {
            result.copy(continueCurrentRoundOnFailure = true)
        } else {
            result
        }
    }

    private fun actionPriority(action: TaskFlowAction): Int =
        when (action) {
            TaskFlowAction.RECEIVE -> 0
            TaskFlowAction.SEND -> 1
            TaskFlowAction.SIGNUP -> 2
            TaskFlowAction.COMPLETE -> 3
        }

    private fun describeRoundActions(actions: List<TaskFlowRoundAction>): String {
        val visibleLimit = 8
        val visibleActions =
            actions
                .take(visibleLimit)
                .joinToString("；") { it.describe() }
        return if (actions.size > visibleLimit) {
            "$visibleActions；... 共${actions.size}个动作"
        } else {
            visibleActions
        }
    }

    private fun decideFailure(failureType: TaskRpcFailureType): TaskFlowDecision =
        when (failureType) {
            TaskRpcFailureType.TERMINAL_DONE -> TaskFlowDecision.MARK_HANDLED

            TaskRpcFailureType.BUSINESS_LIMIT,
            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
            TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE,
            TaskRpcFailureType.NON_RETRYABLE_INVALID,
            -> TaskFlowDecision.BLACKLIST

            TaskRpcFailureType.RETRYABLE_RPC -> TaskFlowDecision.STOP_TODAY_OR_CURRENT_CHAIN
        }

    private fun logDeferred(
        item: TaskFlowItem,
        action: TaskFlowAction,
        result: TaskFlowActionResult,
        deferredReason: DeferredReason,
    ) {
        val message =
            buildString {
                append(adapter.flowName)
                append("[")
                append(item.title)
                append("] defer=")
                append(deferredReason)
                append(" module=")
                append(adapter.moduleName)
                append(" taskId=")
                append(item.id.ifBlank { "UNKNOWN" })
                append(" taskName=")
                append(item.title.ifBlank { "UNKNOWN" })
                append(" status=")
                append(item.status.ifBlank { "UNKNOWN" })
                append(" action=")
                append(action.logName)
                append(" rpc=")
                append(result.rpc.ifBlank { action.logName })
                append(" msg=")
                append(result.message.ifBlank { deferredReasonLabel(deferredReason) })
                result.submissionStarted?.let { append(" submitted=").append(it) }
                result.deferredUntil?.let {
                    append(" deferredUntil=")
                    append(it)
                }
                if (result.detail.isNotBlank()) {
                    append(" ")
                    append(result.detail)
                }
            }
        adapter.logInfo(message)
    }

    private fun logFailure(
        item: TaskFlowItem,
        action: TaskFlowAction,
        result: TaskFlowActionResult,
        failureType: TaskRpcFailureType,
        decision: TaskFlowDecision,
    ) {
        val message =
            buildString {
                append(adapter.flowName)
                append("[")
                append(item.title)
                append("] classification=")
                append(failureType)
                append(" decision=")
                append(decision)
                append(" module=")
                append(adapter.moduleName)
                append(" taskId=")
                append(item.id.ifBlank { "UNKNOWN" })
                append(" taskName=")
                append(item.title.ifBlank { "UNKNOWN" })
                append(" status=")
                append(item.status.ifBlank { "UNKNOWN" })
                append(" action=")
                append(action.logName)
                append(" rpc=")
                append(result.rpc.ifBlank { action.logName })
                append(" code=")
                append(result.code.ifBlank { "UNKNOWN" })
                append(" msg=")
                append(result.message.ifBlank { "UNKNOWN" })
                result.submissionStarted?.let { append(" submitted=").append(it) }
                if (result.detail.isNotBlank()) append(" ").append(result.detail)
            }

        if (failureType == TaskRpcFailureType.TERMINAL_DONE) {
            adapter.logInfo(message)
        } else {
            adapter.logError(message)
        }
    }

    private fun logFinalSummary(result: TaskFlowRunResult, unresolved: Int, skippedToday: Int, actions: String) {
        val status = when {
            result.failureCount > 0 -> "本轮失败"
            result.interrupted -> "本轮中断"
            result.deferredUntil != null -> "等待到期"
            !result.actionAttempted && !result.progressed -> "无可执行动作"
            !result.completed -> "本轮结束，仍有未完成任务"
            else -> "本轮完成"
        }
        val summary = "${adapter.flowName}[$status][轮次:${result.rounds}][尝试动作:${result.actionAttempted}]$actions" +
            "[有进展:${result.progressed}][明确延后:${describeDeferredReasonCounts(result.deferredReasonCounts)}]" +
            "[当前任务失败:${result.failureCount}]" +
            (if (unresolved > 0) "[待业务处理:$unresolved]" else "") +
            (if (skippedToday > 0) "[当日已停止动作:$skippedToday]" else "")
        if (result.failureCount == 0) adapter.logInfo(summary) else adapter.logError(summary)
    }

    private fun TaskFlowPhase.toAction(): TaskFlowAction? =
        when (this) {
            TaskFlowPhase.REWARD_READY -> TaskFlowAction.RECEIVE

            TaskFlowPhase.READY_TO_COMPLETE -> TaskFlowAction.COMPLETE

            TaskFlowPhase.SIGNUP_REQUIRED -> TaskFlowAction.SIGNUP

            TaskFlowPhase.SIGNUP_COMPLETE -> TaskFlowAction.SEND

            TaskFlowPhase.TERMINAL,
            TaskFlowPhase.BUSINESS_ACTION,
            TaskFlowPhase.UNSUPPORTED,
            TaskFlowPhase.UNKNOWN,
            -> null
        }

    private fun successActionText(action: TaskFlowAction): String =
        when (action) {
            TaskFlowAction.RECEIVE -> "领取奖励"
            TaskFlowAction.COMPLETE -> "完成任务"
            TaskFlowAction.SIGNUP -> "报名"
            TaskFlowAction.SEND -> "发送任务"
        }

    private fun describeDeferredReasonCounts(reasonCounts: Map<DeferredReason, Int>): String {
        if (reasonCounts.isEmpty()) {
            return "0"
        }
        return reasonCounts.entries.joinToString("，") { (reason, count) ->
            "${deferredReasonLabel(reason)}x$count"
        }
    }

    private fun deferredReasonLabel(reason: DeferredReason): String =
        when (reason) {
            DeferredReason.TIME_WINDOW -> "时间窗口"
            DeferredReason.CAPACITY_LIMIT -> "容量限制"
            DeferredReason.STATE_CONFIRMATION -> "状态确认"
            DeferredReason.PREREQUISITE_PENDING -> "前置待满足"
            DeferredReason.CHILD_TASK_PENDING -> "子任务待完成"
            DeferredReason.NO_PROGRESS_COOLDOWN -> "无进展冷却"
        }

    private fun deferredActionText(
        action: TaskFlowAction,
        reason: DeferredReason,
        refreshRequested: Boolean,
    ): String {
        val reasonText = deferredReasonLabel(reason)
        return if (refreshRequested) {
            "${action.logName}明确延后($reasonText，补1次回查)"
        } else {
            "${action.logName}明确延后($reasonText)"
        }
    }


}
