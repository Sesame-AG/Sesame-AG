package io.github.aoguai.sesameag.task.common

import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.task.antFarm.AntFarm
import io.github.aoguai.sesameag.util.GameTask
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.MiniGameVendorReporter
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.task.TaskExecutionReport
import org.json.JSONObject

/** 游戏协议由 GameTask 定义，完成与领奖仍由所属模块回查。 */
object NonDurationGameTask {
    data class Contract(
        val descriptor: GameCenterPlayRpcCall.GameTaskDescriptor,
        val channel: String,
        val actions: Map<String, Int>,
        val componentTasks: Map<String, Set<String>>,
        val componentKey: String,
        val raw: String,
        val failure: TaskFlowActionResult? = null,
    )

    /** 执行和所属模块回查使用同一份动作合同。 */
    fun resolve(game: GameTask, vararg roots: JSONObject?, channel: String = "", detail: String = ""): Contract {
        val descriptor = GameCenterPlayRpcCall.describeTask(*roots).copy(gameAppId = game.appId)
        val originalMap = descriptor.urlParameters["originalMap"]?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val actionChannel = originalMap?.optString("channel").orEmpty()
            .ifBlank { descriptor.urlParameters["channel"].orEmpty() }
            .ifBlank { channel.ifBlank { game.channel } }
        val objects = descriptor.objects.toMutableList()
        originalMap?.let { objects += it }
        objects += JSONObject(descriptor.urlParameters)
        val componentScene = descriptor.componentScene
        val supplied = objects.firstOrNull {
            it.optJSONObject("externalGameCenterTaskComponentVO") != null ||
                it.optJSONObject("outerTaskComponentVO") != null ||
                it.optJSONObject("ladderTaskComponentVO") != null ||
                it.optJSONObject("gameP2eComponentVO") != null
        }
        val componentContract = supplied != null || componentScene in setOf(
            "ladder_task", "EXTERNAL_GAME_CENTER_TASK", "outer_multi_type_task", "P2E",
        )
        val actions = linkedMapOf<String, Int>()
        for (task in objects) {
            val (action, count) = GameCenterPlayRpcCall.nonDurationAction(task, game.appId) ?: continue
            actions[action] = maxOf(actions[action] ?: -1, count)
        }
        val countedActions = objects.filter { it.optString("taskId").contains("__") }
            .mapNotNull { GameCenterPlayRpcCall.nonDurationAction(it, game.appId)?.takeIf { action -> action.second >= 0 }?.first }
            .toSet()
        if (actions.isEmpty() && game.appId == "2060170000365923" && objects.any { task ->
                listOf(task.optString("taskId"), task.optString("taskType"), task.optString("iepTaskId"))
                    .contains("LMCT_QDRW_LEYUAN")
            }) {
            actions["lmct_game_order_every_1"] = -1
        }
        val componentTasks = linkedMapOf<String, Set<String>>()
        var componentRaw = ""
        val data = if (supplied != null) {
            componentRaw = JSONObject().put("data", supplied).toString()
            supplied
        } else {
            val ack = GameCenterPlayRpcCall.queryNonDurationTasks(descriptor, actionChannel)
            if (!ack.accepted) {
                val code = ack.response?.let(RpcOfflineRisk::extractCode).orEmpty()
                Log.error("NonDurationGameTask", "游戏组件查询失败 type=${ack.failureType} code=${code.ifBlank { "UNKNOWN" }} $detail")
                return Contract(descriptor, actionChannel, actions, componentTasks, "", ack.raw,
                    TaskFlowActionResult.failure(ack.failureType, code = code, raw = ack.raw,
                        message = "游戏组件查询失败", rpc = "queryGameComponent", detail = detail))
            }
            componentRaw = ack.raw
            ack.response?.optJSONObject("data")
        }
        val componentKey = when (componentScene) {
            "EXTERNAL_GAME_CENTER_TASK" -> "externalGameCenterTaskComponentVO"
            "outer_multi_type_task" -> "outerTaskComponentVO"
            "ladder_task" -> "ladderTaskComponentVO"
            "P2E" -> "gameP2eComponentVO"
            else -> when {
                data?.has("externalGameCenterTaskComponentVO") == true -> "externalGameCenterTaskComponentVO"
                data?.has("outerTaskComponentVO") == true -> "outerTaskComponentVO"
                data?.has("gameP2eComponentVO") == true -> "gameP2eComponentVO"
                else -> "ladderTaskComponentVO"
            }
        }
        val component = data?.optJSONObject(componentKey)
        val tasks = if (componentKey == "outerTaskComponentVO") {
            component?.optJSONObject("gameTaskModule")?.optJSONArray("gameTasks")
        } else component?.optJSONArray(if (componentKey == "gameP2eComponentVO") "taskList" else "mainTaskList")
        val requestedTaskIds = objects.map { it.optString("taskId") }.filter(String::isNotBlank).toSet()
        val matching = (0 until (tasks?.length() ?: 0)).mapNotNull { tasks?.optJSONObject(it) }
            .filter { it.optString("appId") == game.appId ||
                componentKey == "outerTaskComponentVO" && it.optString("taskId").substringBefore("__") == game.appId ||
                componentKey == "gameP2eComponentVO" && it.optString("taskId").split("@").getOrNull(2) == game.appId }
            .mapNotNull { task -> GameCenterPlayRpcCall.nonDurationAction(task, game.appId)?.let { task to it } }
            .filter { (task, action) -> actions.isEmpty() || action.first in actions &&
                (task.optString("taskId") in requestedTaskIds || componentContract && action.first !in countedActions) }
        // 有原任务的精确匹配时，不能再把同款游戏的其他任务一起算入。
        val exact = matching.filter { it.first.optString("taskId") in requestedTaskIds }
        val grouped = exact.ifEmpty { matching }.groupBy { it.second.first }
        for ((action, selected) in grouped) {
            if (componentContract || selected.any { it.first.optString("taskId") in requestedTaskIds }) {
                actions[action] = if (selected.any { it.second.second < 0 }) -1 else selected.maxOf { it.second.second }
                componentTasks[action] = selected.map { it.first.optString("taskId") }.toSet()
            } else if (action !in actions) {
                // 其他场景的组件只能补充动作码，不能借用其进度或已完成状态。
                actions[action] = -1
            }
        }
        if (actions.isEmpty()) {
            val channelAction = game.protocolParameters["action.$actionChannel"].orEmpty()
            if (channelAction.isNotBlank()) {
                actions[channelAction] = -1
            } else {
                game.actions.forEach { actions[it] = -1 }
            }
        }
        if (actions.isEmpty()) {
            val missingDetail = "$detail appId=${game.appId} channel=$actionChannel taskIds=" +
                objects.map { it.optString("taskId").ifBlank { it.optString("taskType") } }
                    .filter { it.isNotBlank() }.distinct().joinToString()
            return Contract(descriptor, actionChannel, actions, componentTasks, componentKey, componentRaw,
                TaskFlowActionResult.failure(TaskRpcFailureType.BUSINESS_LIMIT,
                code = "GAME_ACTION_CONTRACT_MISSING",
                message = "缺少任务动作、游戏组件动作或该任务的固定动作映射，尚未发起厂商上报",
                rpc = "queryGameComponent", raw = componentRaw, detail = missingDetail).copy(submissionStarted = false))
        }
        return Contract(descriptor, actionChannel, actions, componentTasks, componentKey, componentRaw)
    }

    suspend fun advance(
        game: GameTask,
        vararg roots: JSONObject?,
        channel: String = "",
        detail: String = "",
        logger: (String) -> Unit,
        confirmProgress: (suspend () -> Boolean?)? = null,
    ): TaskFlowActionResult {
        val session = AccountSessionCoordinator.currentSession()
        if (ApplicationHookConstants.isOffline() || session == null) {
            return TaskFlowActionResult.failure(
                TaskRpcFailureType.BUSINESS_LIMIT, message = "当前没有在线账号会话，停止游戏上报",
                rpc = "GameTask.reportDetailed", detail = detail, stopCurrentRound = true,
            )
        }
        val contract = resolve(game, *roots, channel = channel, detail = detail)
        var actionFailure = contract.failure?.copy(submissionStarted = false)
        if (actionFailure != null && actionFailure.code != "GAME_ACTION_CONTRACT_MISSING") return actionFailure
        val descriptor = contract.descriptor
        val actionChannel = contract.channel
        val actions = contract.actions
        val componentTasks = contract.componentTasks
        val componentKey = contract.componentKey
        val taskListKey = if (componentKey == "gameP2eComponentVO") "taskList" else "mainTaskList"
        val initialComponent = runCatching { JSONObject(contract.raw) }.getOrNull()
        val initialTasks = initialComponent?.optJSONObject("data")?.optJSONObject(componentKey)?.let { component ->
            if (componentKey == "outerTaskComponentVO") component.optJSONObject("gameTaskModule")?.optJSONArray("gameTasks")
            else component.optJSONArray(taskListKey)
        }
        if (!AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch) || ApplicationHookConstants.isOffline()) {
            return TaskFlowActionResult.failure(TaskRpcFailureType.BUSINESS_LIMIT,
                message = "账号会话已变化或已离线", detail = detail, stopCurrentRound = true)
        }
        var reportsAttempted = 0
        // 失败后停止动作，不回查该动作；提交前已就绪的奖励独立处理。
        var businessConfirmed: Boolean? = false
        var contractProgressed = false
        var reportsAccepted = 0
        var latestComponent: JSONObject? = null
        val stopped = TaskBlacklist.getBlacklist("NonDurationGameTask").toMutableSet()
        // 仅在本次仍缺少同一条件时去重，组件返回了有效动作时不受旧记录影响。
        val missingAction = "missingAction:${game.appId}:$actionChannel:$componentKey"
        if (actionFailure?.code == "GAME_ACTION_CONTRACT_MISSING") {
            if (missingAction in stopped) {
                actionFailure = TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING,
                    "当前组件仍无可执行动作", detail = detail).copy(submissionStarted = false)
            } else {
                stopped.add(missingAction)
                TaskBlacklist.addToBlacklist("NonDurationGameTask", missingAction, game.title)
            }
        }
        for ((action, count) in actions) {
            if (count == 0) continue
            val vendorAction = "vendor:${game.sdk}:${game.appId}:$actionChannel:$action"
            if (vendorAction in stopped) continue
            val report = game.reportDetailed(
                actionFinishChannel = actionChannel, logger = logger,
                actionCode = action, reportCount = count.takeIf { it >= 0 },
                confirmProgress = progress@{
                    if (ApplicationHookConstants.isOffline() ||
                        !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) null
                    else {
                        val confirmed = confirmProgress?.invoke()
                        if (confirmProgress != null && confirmed == null) {
                            // 业务结果不明时不能当作明确未完成，再继续提交下一种动作。
                            if (businessConfirmed != true) businessConfirmed = null
                            return@progress null
                        }
                        if (confirmed == true) businessConfirmed = true
                        latestComponent = null
                        val actionComplete = if (action in componentTasks && confirmed != true) {
                            val refreshed = GameCenterPlayRpcCall.queryNonDurationTasks(descriptor, actionChannel)
                            if (refreshed.accepted) latestComponent = refreshed.response
                            val tasks = refreshed.response?.optJSONObject("data")
                                ?.optJSONObject(componentKey)?.let { component ->
                                    if (componentKey == "outerTaskComponentVO") component.optJSONObject("gameTaskModule")?.optJSONArray("gameTasks")
                                    else component.optJSONArray(taskListKey)
                                }
                            if (!refreshed.accepted || tasks == null) null
                            else {
                                val matching = (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }
                                    .filter { it.optString("taskId") in componentTasks.getValue(action) &&
                                        (it.optString("appId") == game.appId || componentKey in setOf("gameP2eComponentVO", "outerTaskComponentVO")) }
                                    .mapNotNull { task -> GameCenterPlayRpcCall.nonDurationAction(task, game.appId)?.let { task to it } }
                                    .filter { it.second.first == action }
                                // 同名任务跨活动、周期或档位不能互认。缺项或重名时保留未知，不用剩余数推算整组完成。
                                val ids = componentTasks.getValue(action)
                                val original = (0 until (initialTasks?.length() ?: 0)).mapNotNull { initialTasks?.optJSONObject(it) }
                                    .filter { it.optString("taskId") in ids && GameCenterPlayRpcCall.nonDurationAction(it, game.appId)?.first == action }
                                val pairs = ids.mapNotNull { id ->
                                    val previous = original.singleOrNull { it.optString("taskId") == id } ?: return@mapNotNull null
                                    val task = matching.singleOrNull { it.first.optString("taskId") == id }?.first ?: return@mapNotNull null
                                    if (previous.optString("appId") != task.optString("appId") ||
                                        previous.optString("activityId") != task.optString("activityId") ||
                                        previous.optString("periodId") != task.optString("periodId") ||
                                        previous.optString("recordId") != task.optString("recordId") ||
                                        previous.optInt("taskIndex", -1) != task.optInt("taskIndex", -1)
                                    ) return@mapNotNull null
                                    previous to task
                                }
                                if (pairs.size != ids.size) null else {
                                    val remaining = if (matching.any { it.second.second < 0 }) -1 else matching.maxOf { it.second.second }
                                    val componentAdvanced = pairs.any { (previous, task) ->
                                        val before = previous.optJSONObject("taskProgressVO")?.optInt("currentProgress", -1)?.takeIf { it >= 0 }
                                            ?: previous.optInt("currentProgress", previous.optInt("currTaskActionCnt", -1))
                                        val after = task.optJSONObject("taskProgressVO")?.optInt("currentProgress", -1)?.takeIf { it >= 0 }
                                            ?: task.optInt("currentProgress", task.optInt("currTaskActionCnt", -1))
                                        val becameComplete = previous.optString("taskStatus") in setOf("TODO", "WAIT_COMPLETE", "NOT_TRIGGER") &&
                                            task.optString("taskStatus") in setOf("FINISHED", "RECEIVED", "COMPLETED", "DONE")
                                        becameComplete || before >= 0 && after > before
                                    }
                                    contractProgressed = contractProgressed || componentAdvanced || count > 0 && remaining == 0
                                    if (count >= 0 && remaining < 0) null else remaining == 0
                                }
                            }
                        } else false
                        if (ApplicationHookConstants.isOffline() ||
                            !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) null
                        else if (confirmed == true) true
                        else if (action in componentTasks && actionComplete == null) null
                        else actionComplete == true
                    }
                },
            )
            reportsAccepted += report.successfulReports
            reportsAttempted += report.attemptedReports
            val actionDetail = "$detail appId=${game.appId} channel=$actionChannel action=$action remaining=${count.takeIf { it >= 0 }?.toString() ?: "unknown"} reports=${report.successfulReports}/${report.reportLimit}"
            // 上报未成功就返回失败；已发送、空回包或无错误码均不得改成待确认或补查挽救。
            if (!report.accepted) {
                if (report.failureCode == MiniGameVendorReporter.ROLE_CONTEXT_MISSING && reportsAttempted == 0) {
                    val missingRole = "missingRole:${game.appId}:$actionChannel"
                    if (missingRole in stopped) {
                        actionFailure = TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING,
                            "当前游戏仍缺少角色信息", detail = detail).copy(submissionStarted = false)
                        break
                    }
                    stopped.add(missingRole)
                    TaskBlacklist.addToBlacklist("NonDurationGameTask", missingRole, game.title)
                }
                Log.error("NonDurationGameTask", "${report.failureMessage} code=${report.failureCode} $actionDetail")
                val response = runCatching { JSONObject(report.failureRaw) }.getOrNull()
                val contractRejected = report.failureCode in setOf(
                    "1002", "1003", "1035", "10865", "ACTION_CODE_ERROR", TaskRpcFailureType.NON_RETRYABLE_INVALID.name,
                )
                val failureType = when {
                    response?.let(RpcOfflineRisk::isOfflineRisk) == true ||
                        report.failureCode in setOf("401", "403", MiniGameVendorReporter.ROLE_CONTEXT_MISSING) ->
                        TaskRpcFailureType.BUSINESS_LIMIT
                    report.failureCode == TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE.name ->
                        TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
                    response != null && !response.isNull("shouldRetry") ->
                        if (response.optBoolean("shouldRetry")) TaskRpcFailureType.RETRYABLE_RPC
                        else TaskRpcFailureType.NON_RETRYABLE_INVALID
                    report.failureCode == TaskRpcFailureType.RETRYABLE_RPC.name ||
                        report.failureCode == "429" || response?.optBoolean("retryable") == true ||
                        response?.optBoolean("retriable") == true -> TaskRpcFailureType.RETRYABLE_RPC
                    contractRejected || report.failureCode in setOf("10005", "isv.code-invalid") ->
                        TaskRpcFailureType.NON_RETRYABLE_INVALID
                    else -> GameCenterPlayRpcCall.classify(report.failureRaw)
                }
                // 只共享同一厂商、游戏、渠道和动作的明确拒绝，不共享所属任务的进度或领奖失败。
                if ((failureType == TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE ||
                        failureType == TaskRpcFailureType.NON_RETRYABLE_INVALID && contractRejected) &&
                    !ApplicationHookConstants.isOffline() &&
                    AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)
                ) {
                    stopped.add(vendorAction)
                    TaskBlacklist.addToBlacklist("NonDurationGameTask", vendorAction, game.title)
                }
                actionFailure = TaskFlowActionResult.failure(
                    failureType = failureType,
                    code = report.failureCode, message = report.failureMessage, raw = report.failureRaw,
                    rpc = "GameTask.reportDetailed", detail = actionDetail,
                    stopCurrentRound = ApplicationHookConstants.isOffline() ||
                        !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch),
                    continueCurrentRoundOnFailure = true,
                ).copy(submissionStarted = reportsAttempted > 0)
                if (report.stopCurrentRound) return actionFailure
                break
            }
            if (businessConfirmed != false || game.sdk == "tuyoo" || game.sdk == "yxmys") break
        }
        if (!ApplicationHookConstants.isOffline() &&
            AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) {
            try {
                val response = if (actionFailure != null || reportsAttempted == 0) initialComponent
                else if (componentKey != "ladderTaskComponentVO" &&
                    initialComponent?.optJSONObject("data")?.has("ladderTaskComponentVO") != true
                ) latestComponent
                else latestComponent ?: run {
                    val refreshed = GameCenterPlayRpcCall.queryNonDurationTasks(descriptor, actionChannel)
                    if (!refreshed.accepted) {
                        Log.error("NonDurationGameTask", "游戏好礼查询失败 type=${refreshed.failureType}")
                        TaskExecutionReport.current()?.recordException()
                        null
                    } else refreshed.response
                }
                val ladder = response?.optJSONObject("data")?.optJSONObject("ladderTaskComponentVO")
                val mainActivityId = ladder?.optString("mainActivityId").orEmpty()
                val listedTasks = listOfNotNull(ladder?.optJSONArray("mainTaskList"), ladder?.optJSONArray("allTasks"))
                    .flatMap { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } } +
                    listOfNotNull(ladder?.optJSONObject("subTask"), ladder?.optJSONObject("undertakeTask"))
                // 同档多奖品分别判断；同一奖品跨列表状态冲突时，不能凭列表顺序认定已领或未领。
                val listedPrizes = linkedMapOf<String, Pair<JSONObject, JSONObject>?>()
                for (task in listedTasks) {
                    if (task.optString("appId") != game.appId) continue
                    val module = task.optString("taskModuleType")
                    val activity = task.optString("activityId")
                    val taskId = task.optString("taskId")
                    val taskIndex = task.optInt("taskIndex", -1)
                    val prizes = task.optJSONArray("fixedPrizeList") ?: continue
                    for (i in 0 until prizes.length()) {
                        val prize = prizes.optJSONObject(i) ?: continue
                        val prizeId = prize.optString("prizeId")
                        if (mainActivityId.isBlank() || prizeId.isBlank() || module.isBlank() || taskIndex < 0 ||
                            (if (module == "UNDERTAKE_TASK") taskId.isBlank() else activity.isBlank())
                        ) {
                            Log.error("NonDurationGameTask", "游戏好礼领取信息不完整 taskIndex=$taskIndex prize=${prize.optString("prizeName")}")
                            continue
                        }
                        val key = "$mainActivityId:$activity:${game.appId}:$module:$taskIndex:$taskId:$prizeId"
                        val previous = listedPrizes[key]
                        if (previous == null && key in listedPrizes) continue
                        val before = previous?.second?.opt("receivedPrize") as? Boolean
                        val received = prize.opt("receivedPrize") as? Boolean
                        if (before != null && received != null && before != received) {
                            listedPrizes[key] = null
                            Log.error("NonDurationGameTask", "游戏好礼领取状态冲突 taskIndex=$taskIndex prizeId=$prizeId")
                            continue
                        }
                        if (before == true) continue
                        if (previous == null || received == true || received == false && before == null ||
                            task.optString("taskStatus") == "COMPLETED" &&
                            (received == false || before == null && previous.first.optString("taskStatus") != "COMPLETED")
                        ) listedPrizes[key] = task to prize
                    }
                }
                val acceptedPrizes = mutableMapOf<String, Pair<JSONObject, JSONObject>>()
                for ((prizeKey, entry) in listedPrizes) {
                    if (entry == null) continue
                    if (ApplicationHookConstants.isOffline() ||
                        !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) break
                    val (task, prize) = entry
                    val prizeId = prize.optString("prizeId")
                    if (task.optString("taskModuleType") == "UNDERTAKE_TASK") {
                        val state = when {
                            prize.opt("receivedPrize") == true -> "已领取"
                            task.optString("taskStatus") == "IN_PROGRESS" -> "未达标"
                            task.optString("taskStatus") != "COMPLETED" -> "资格未知"
                            prize.opt("receivedPrize") == false -> "已达标，尚未领取"
                            else -> "已达标，领取状态未知"
                        }
                        logger("限时游戏好礼[${task.optString("taskName")} / ${prize.optString("prizeName")}] $state")
                    }
                    if (task.optString("taskStatus") != "COMPLETED" || prize.opt("receivedPrize") != false ||
                        TaskBlacklist.isTaskInBlacklist("NonDurationGameTask", prizeKey, stopped)) continue
                    try {
                        if (prize.optString("prizeName") == "饲料") {
                            val grams = prize.optString("prizeAmount").toIntOrNull()
                            if (grams == null || grams <= 0 || AntFarm.instance?.prepareFarmAwardCapacity(grams) != true) {
                                logger("游戏好礼[未提交饲料领取] 奖励数量或可用容量不足以确认 prizeId=$prizeId")
                                continue
                            }
                            if (ApplicationHookConstants.isOffline() ||
                                !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) break
                        }
                        val receipt = GameCenterPlayRpcCall.receiveLadderTaskPrize(task, mainActivityId, prizeId)
                        if (ApplicationHookConstants.isOffline() ||
                            !AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)) break
                        if (!receipt.accepted) {
                            Log.error("NonDurationGameTask", "游戏好礼领取失败 taskIndex=${task.optInt("taskIndex")} prize=${prize.optString("prizeName")} type=${receipt.failureType}")
                            if (receipt.failureType == TaskRpcFailureType.NON_RETRYABLE_INVALID) {
                                stopped.add(prizeKey)
                                TaskBlacklist.addToBlacklist("NonDurationGameTask", prizeKey, task.optString("taskName"))
                            }
                            TaskExecutionReport.current()?.recordException()
                            continue
                        }
                        acceptedPrizes[prizeKey] = task to prize
                    } catch (t: Throwable) {
                        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
                        TaskExecutionReport.current()?.recordException()
                        Log.printStackTrace("NonDurationGameTask", "游戏好礼领取异常 prizeId=$prizeId", t)
                    }
                }
                if (acceptedPrizes.isNotEmpty() && !ApplicationHookConstants.isOffline() &&
                    AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)
                ) {
                    val refreshed = GameCenterPlayRpcCall.queryNonDurationTasks(descriptor, actionChannel)
                    val current = refreshed.response?.optJSONObject("data")?.optJSONObject("ladderTaskComponentVO")
                    val currentTasks = listOfNotNull(current?.optJSONArray("mainTaskList"), current?.optJSONArray("allTasks"))
                        .flatMap { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } } +
                        listOfNotNull(current?.optJSONObject("subTask"), current?.optJSONObject("undertakeTask"))
                    val sameActivity = current?.optString("mainActivityId") == mainActivityId
                    val states = mutableMapOf<String, Boolean?>()
                    if (refreshed.accepted && sameActivity) {
                        for (updated in currentTasks) {
                            if (updated.optString("appId") != game.appId) continue
                            val activity = updated.optString("activityId")
                            val module = updated.optString("taskModuleType")
                            val taskIndex = updated.optInt("taskIndex", -1)
                            val taskId = updated.optString("taskId")
                            val rewards = updated.optJSONArray("fixedPrizeList") ?: continue
                            for (index in 0 until rewards.length()) {
                                val reward = rewards.optJSONObject(index) ?: continue
                                val received = reward.opt("receivedPrize") as? Boolean ?: continue
                                val prizeId = reward.optString("prizeId")
                                val key = "$mainActivityId:$activity:${game.appId}:$module:$taskIndex:$taskId:$prizeId"
                                if (key !in acceptedPrizes) continue
                                // 未出现、明确未领、明确已领和多处回执冲突是四种不同结果。
                                if (key !in states) states[key] = received
                                else if (states[key] != received) states[key] = null
                            }
                        }
                    }
                    for ((prizeKey, entry) in acceptedPrizes) {
                        val (task, prize) = entry
                        val prizeId = prize.optString("prizeId")
                        val received = states[prizeKey]
                        if (received == true) {
                            logger("游戏任务好礼🎁[${task.optString("taskName")}]#已领取${prize.optString("prizeName")}")
                        } else {
                            val reason = when {
                                !refreshed.accepted -> "回查失败"
                                !sameActivity -> "未返回原活动"
                                prizeKey !in states -> "缺少原奖品领取状态"
                                received == null -> "原奖品领取状态冲突"
                                else -> "原奖品仍未领取"
                            }
                            Log.error("NonDurationGameTask", "游戏好礼未确认领取 taskIndex=${task.optInt("taskIndex")} prizeId=$prizeId reason=$reason")
                            if (!ApplicationHookConstants.isOffline() &&
                                AccountSessionCoordinator.isCurrentSession(session.userId, session.sessionEpoch)
                            ) {
                                if (stopped.add(prizeKey)) {
                                    TaskBlacklist.addBlacklistEntry("NonDurationGameTask", prizeKey)
                                }
                                if (!refreshed.accepted) TaskExecutionReport.current()?.recordException()
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
                Log.printStackTrace("NonDurationGameTask", "游戏好礼回查异常", t)
                TaskExecutionReport.current()?.recordException()
            }
        }
        actionFailure?.let { return it }
        // 零剩余动作不产生新请求或新进度；禁止为此新增待确认、补报或续接，只保留正常业务刷新。
        if (actions.values.all { it == 0 }) {
            return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
                .copy(submissionStarted = false, rpc = "queryGameComponent", raw = contract.raw, detail = detail)
        }
        if (reportsAccepted == 0) {
            return TaskFlowActionResult.defer(
                DeferredReason.NO_PROGRESS_COOLDOWN, "相同渠道的游戏动作今日已拒绝", detail = detail,
            ).copy(submissionStarted = false)
        }
        if (businessConfirmed == true) return TaskFlowActionResult.success(refreshAfterAction = true)
            .copy(submissionStarted = reportsAttempted > 0, rpc = "GameTask.reportDetailed",
                detail = "$detail appId=${game.appId} reports=$reportsAccepted")
        return TaskFlowActionResult.defer(
            DeferredReason.STATE_CONFIRMATION,
            message = if (contractProgressed) "游戏组件有进展，所属任务收益待确认"
                else "本批动作已受理，所属任务收益待确认",
            rpc = "GameTask.reportDetailed", detail = "$detail appId=${game.appId} reports=$reportsAccepted",
            refreshAfterAction = true, progressChanged = contractProgressed,
        ).copy(submissionStarted = reportsAttempted > 0)
    }
}
