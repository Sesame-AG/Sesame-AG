package io.github.aoguai.sesameag.task.goldenBean

import io.github.aoguai.sesameag.util.RandomUtil

import io.github.aoguai.sesameag.model.Model
import io.github.aoguai.sesameag.task.antOrchard.AntOrchard
import io.github.aoguai.sesameag.task.antMember.AntMemberRpcCall
import io.github.aoguai.sesameag.task.antStall.AntStall

import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.exchange.ExchangeSafety
import io.github.aoguai.sesameag.util.TimeUtil
import io.github.aoguai.sesameag.util.UserDataStore
import io.github.aoguai.sesameag.util.UserDataStoreManager
import io.github.aoguai.sesameag.util.maps.UserMap
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.util.CoroutineUtils
import kotlinx.coroutines.runBlocking
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.util.GameTask
import io.github.aoguai.sesameag.util.Log
import org.json.JSONArray
import org.json.JSONObject

internal const val GOLDEN_BEAN_BLACKLIST_MODULE = "金豆夺宝"
internal const val MARKETING_POPUP_CLICKED = "MARKETING_POPUP_CLICKED"
internal const val GOLDEN_BEAN_GAME_CHANNEL = "goldenbean"

/**
 * Module-local orchestration for the Golden Bean Treasure domain. Task-list
 * transitions reuse TaskFlowEngine; mining and the game-centre draw use their
 * own server state because neither belongs to the task-list lifecycle.
 */
internal suspend fun GoldenBeanTreasure.runGoldenBeanTreasure() {
    val initialFloatingConfirmed = GoldenBeanTreasureSupport.collectFloatingBeans()
    if (Status.hasFlagToday(StatusFlags.FLAG_GOLDEN_BEAN_TASKS_DONE)) {
        if (!Status.hasFlagToday(StatusFlags.FLAG_GOLDEN_BEAN_FORTUNE_DRAWN)) {
            val indexResponse = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index())
            if (indexResponse != null && GoldenBeanTreasureSupport.isSuccess(indexResponse)) {
                GoldenBeanTreasureSupport.handleFortuneDraw(indexResponse)
            } else {
                Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆求签入口查询失败 raw=${indexResponse ?: "EMPTY"}")
            }
        }
        // 任务列表完成不代表当天后续到账的肥料、芝麻粒已兑换。
        val entryRuns = GoldenBeanRpcCall.ENTRIES.map { entry ->
            GoldenBeanEntryRun(entry, GoldenBeanTaskFlowAdapter(entry))
        }
        val exchangedEntries = runGoldenBeanExchanges(entryRuns)
        if (exchangedEntries.isNotEmpty()) {
            exchangedEntries.forEach { it.runTaskFlow(executeIntervalInt) }
            GoldenBeanTreasureSupport.collectFloatingBeans()
            Model.getModel(AntOrchard::class.java)?.resumeTasksAfterGoldenBeanProgress()

        }
        Log.goldenBean("金豆夺宝[今日任务已处理，保留资源兑换与求签检查]")
        return
    }

    var signedToday = false
    val entryRuns = GoldenBeanRpcCall.ENTRIES.mapNotNull { entry ->
        val indexResponse = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index(entry))
        if (indexResponse == null || !GoldenBeanTreasureSupport.isSuccess(indexResponse)) {
            Log.error(
                GOLDEN_BEAN_BLACKLIST_MODULE,
                "金豆夺宝入口首页查询失败 entry=${entry.bizType}/${entry.source} raw=${indexResponse ?: "EMPTY"}",
            )
            return@mapNotNull null
        }
        if (entry == GoldenBeanRpcCall.MASTER_ENTRY) {
            GoldenBeanTreasureSupport.handleFortuneDraw(indexResponse)
        }
        val signSyncResponse = GoldenBeanTreasureSupport.handleDailySign(indexResponse, entry)
        if (entry == GoldenBeanRpcCall.MASTER_ENTRY && !GoldenBeanTreasureSupport.isTodaySigned(indexResponse) &&
            GoldenBeanTreasureSupport.isTodaySigned(signSyncResponse)
        ) signedToday = true
        val marketingSource =
            signSyncResponse?.takeIf { GoldenBeanTreasureSupport.isSuccess(it) && it.optJSONObject("marketingPopupTask") != null } ?: indexResponse
        GoldenBeanTreasureSupport.handleMarketingPopup(marketingSource, entry)
        GoldenBeanEntryRun(entry, GoldenBeanTaskFlowAdapter(entry))
    }
    val masterRun = entryRuns.firstOrNull { it.entry == GoldenBeanRpcCall.MASTER_ENTRY }
    masterRun?.let {
        try {
            GoldenBeanTreasureSupport.queryMallItems()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            TaskExecutionReport.current()?.recordException()
            Log.printStackTrace(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆商城目录暂未完成，保留已有目录与查询进度", t)
        }
    }
    val attemptedGameActions = mutableSetOf<String>()
    val identity = RpcDailyCircuit.captureIdentity()
    var taskResults = entryRuns.associateWith { it.runTaskFlow(executeIntervalInt) }
    var confirmedTaskProgress = taskResults.values.any { it.progressed }
    var gameResult =
        if (masterRun == null) {
            GoldenBeanGameFlowResult(completed = false, progressed = false, blocked = true)
        } else {
            GoldenBeanTreasureSupport.runGameCenterOpportunityFlow(attemptedGameActions)
        }
    var needsTaskRefresh = taskResults.values.any { it.progressed } || gameResult.progressed
    while (!gameResult.blocked && needsTaskRefresh) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("金豆任务流程已中断")
        if (ApplicationHookConstants.isOffline() || !RpcDailyCircuit.isCurrent(identity)) return
        taskResults = entryRuns.associateWith { it.runTaskFlow(executeIntervalInt) }
        confirmedTaskProgress = confirmedTaskProgress || taskResults.values.any { it.progressed }
        val shouldRunGameCenter = taskResults.values.any { it.progressed } || gameResult.progressed
        if (masterRun != null && shouldRunGameCenter) {
            gameResult = GoldenBeanTreasureSupport.runGameCenterOpportunityFlow(attemptedGameActions)
        }
        needsTaskRefresh = taskResults.values.any { it.progressed } || gameResult.progressed
    }
    if (gameResult.blocked && masterRun != null && !ApplicationHookConstants.isOffline() && RpcDailyCircuit.isCurrent(identity)) {
        TaskExecutionReport.current()?.recordFlow(
            TaskFlowExecutionState(), GOLDEN_BEAN_BLACKLIST_MODULE, "金豆乐园",
            io.github.aoguai.sesameag.task.common.TaskFlowRunResult(false, gameResult.progressed, false, 1, failureCount = 1),
        )
    }
    val exchangedEntries = runGoldenBeanExchanges(entryRuns)
    if (exchangedEntries.isNotEmpty()) {
        val refreshedResults = exchangedEntries.associateWith { it.runTaskFlow(executeIntervalInt) }
        taskResults = taskResults + refreshedResults
        confirmedTaskProgress = confirmedTaskProgress || refreshedResults.values.any { it.progressed }
    }
    val minerConfirmed = masterRun?.adapter?.isMinerEntryReceived() != true ||
        runGoldenBeanMiner() == TaskExecutionOutcome.SUCCESS

    val floatingConfirmed = GoldenBeanTreasureSupport.collectFloatingBeans() && initialFloatingConfirmed
    val allEntrancesQueried = entryRuns.size == GoldenBeanRpcCall.ENTRIES.size
    val allTaskFlowsConfirmed = taskResults.all { (run, result) ->
        !run.failed && result.completed && !result.stopped
    }
    if (allEntrancesQueried && floatingConfirmed && minerConfirmed && allTaskFlowsConfirmed && gameResult.completed) {
        Status.setFlagToday(StatusFlags.FLAG_GOLDEN_BEAN_TASKS_DONE)
    } else {
        Log.goldenBean("金豆夺宝任务未写入当日完成标记：任务流、矿工或金豆乐园状态尚未完成确认")
    }
    // 先保存金豆最终确认结果，再续接依赖任务，避免收尾读到旧的依赖状态。
    if (confirmedTaskProgress || exchangedEntries.isNotEmpty() || signedToday || gameResult.progressed) {
        Model.getModel(AntOrchard::class.java)?.resumeTasksAfterGoldenBeanProgress()
    }
    if (signedToday) Model.getModel(AntStall::class.java)?.resumeTasksAfterGoldenBeanProgress()
}

private const val GOLDEN_BEAN_MALL_PENDING = "goldenBeanMallPending"
private val goldenBeanMallQueues = java.util.concurrent.ConcurrentHashMap<String, io.github.aoguai.sesameag.util.SerialTaskQueue>()

internal fun GoldenBeanTreasure.runGoldenBeanMall() {
    val store = UserDataStoreManager.getCurrentInstance() ?: return
    val identity = RpcDailyCircuit.captureIdentity()
    val startedAt = System.currentTimeMillis()
    val checkCurrent = {
        check(identity.userId == store.uid && UserMap.currentUid == store.uid && RpcDailyCircuit.isCurrent(identity)) {
            "金豆商城账号会话已变化"
        }
        check(!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted &&
            TimeUtil.isSameDay(startedAt, System.currentTimeMillis())) { "金豆商城本轮已中断或跨天" }
    }
    goldenBeanMallQueues.computeIfAbsent(store.uid) { io.github.aoguai.sesameag.util.SerialTaskQueue() }.execute {
        checkCurrent()
        val saved = store.get(GOLDEN_BEAN_MALL_PENDING, String::class.java)
        val pending = saved?.takeIf { it.isNotBlank() }?.let(::JSONObject) ?: JSONObject()
        if (pending.length() > 0 && !confirmGoldenBeanMallExchange(store, pending, checkCurrent)) return@execute
        if (goldenBeanMallExchange.value != true) return@execute
        GoldenBeanTreasureSupport.queryMallItems()
        val selected = goldenBeanMallExchangeList.value?.toMap().orEmpty()
        if (selected.isEmpty()) {
            Log.goldenBean("金豆商城未选择商品，仅更新兑换候选")
            return@execute
        }
        for ((selectedId, configuredCount) in selected) {
            if (selectedId.isNullOrBlank() || configuredCount == null || configuredCount < 0) continue
            val countFlag = StatusFlags.FLAG_GOLDEN_BEAN_MALL_EXCHANGE_COUNT_PREFIX + selectedId
            while (true) {
                checkCurrent()
                val done = Status.getIntFlagToday(countFlag) ?: 0
                if (configuredCount > 0 && done >= configuredCount) break
                val snapshot = GoldenBeanTreasureSupport.queryLiveMallItems()
                val products = snapshot.payload.getJSONArray("items")
                var selectedProduct: Pair<JSONObject, JSONObject>? = null
                // 目录展示按规格键保留最后一次返回的条目，资格和价格也必须来自同一条。
                for (i in products.length() - 1 downTo 0) {
                    val spu = products.getJSONObject(i)
                    val skus = spu.optJSONArray("skuModelList") ?: continue
                    for (j in skus.length() - 1 downTo 0) {
                        val sku = skus.getJSONObject(j)
                        if ("${spu.optString("spuId")}:${sku.optString("skuId")}" == selectedId) {
                            selectedProduct = spu to sku
                            break
                        }
                    }
                    if (selectedProduct != null) break
                }
                if (selectedProduct == null) {
                    Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆商城所选规格已不在当前目录:$selectedId")
                    break
                }
                val (spu, sku) = selectedProduct
                val item = GoldenBeanTreasureSupport.mallExchangeItem(spu, sku)
                if (item.safety != ExchangeSafety.AUTO) {
                    Log.goldenBean("金豆商城[${item.name}]本轮不兑换：${item.safetyReason}")
                    break
                }
                val index = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.index())
                    ?: error("金豆商城余额查询返回空")
                check(GoldenBeanTreasureSupport.isSuccess(index)) { "金豆商城余额查询失败:$index" }
                val balance = index.optJSONObject("jarInfo")?.optString("jarCount")?.toBigDecimalOrNull()
                    ?: error("金豆商城未取得有效金豆罐余额")
                val cost = java.math.BigDecimal.valueOf(sku.getJSONObject("price").getLong("cent"), 2)
                check(balance.signum() >= 0) { "金豆罐余额无效:$balance" }
                if (balance < cost) {
                    Log.goldenBean("金豆商城[${item.name}]金豆罐不足，余额$balance，需$cost")
                    break
                }
                val beforeOrders = GoldenBeanTreasureSupport.queryMallOrders(checkCurrent).map { it.getString("orderNo") }
                val request = JSONObject()
                    .put("itemId", selectedId).put("spuId", spu.getString("spuId")).put("skuId", sku.getString("skuId"))
                    .put("name", item.name).put("requestId", java.util.UUID.randomUUID().toString())
                    .put("requestedAt", System.currentTimeMillis()).put("beforeOrderNos", JSONArray(beforeOrders))
                checkCurrent()
                store.put(GOLDEN_BEAN_MALL_PENDING, request.toString(), requirePersistence = true)
                checkCurrent()
                val response = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.exchangeBenefit(
                    request.getString("spuId"), request.getString("skuId"), request.getString("requestId"),
                ))
                checkCurrent()
                if (response == null) {
                    TaskExecutionReport.current()?.recordException()
                    Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆商城兑换响应为空，保留待确认:$selectedId")
                    return@execute
                }
                val acknowledged = GoldenBeanTreasureSupport.isSuccess(response)
                val failure = if (acknowledged) null else GoldenBeanTreasureSupport.actionResult(
                    TaskFlowItem(selectedId, item.name, "TODO", type = sku.getString("skuId"), sceneCode = "ANTORCHARD_JINDOU_MALL"),
                    response, "exchangeBenefit",
                )
                if (response.opt("canBuy") == false || failure?.failureType in setOf(
                        TaskRpcFailureType.NON_RETRYABLE_INVALID, TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE,
                    )) {
                    TaskExecutionReport.current()?.recordException()
                    if (acknowledged || !response.isNull("orderNo") && response.optString("orderNo").isNotBlank()) {
                        Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆商城兑换结果冲突[${item.name}]，保留待确认")
                        request.put("acknowledged", acknowledged).put("orderNo", response.optString("orderNo"))
                        store.put(GOLDEN_BEAN_MALL_PENDING, request.toString(), requirePersistence = true)
                        return@execute
                    }
                    Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆商城未受理兑换[${item.name}]:$response")
                    store.put(GOLDEN_BEAN_MALL_PENDING, "{}", requirePersistence = true)
                    break
                }
                request.put("acknowledged", acknowledged).put("orderNo", response.optString("orderNo"))
                store.put(GOLDEN_BEAN_MALL_PENDING, request.toString(), requirePersistence = true)
                if (!acknowledged) Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆商城兑换未确认成功，保留订单回查:$response")
                if (!confirmGoldenBeanMallExchange(store, request, checkCurrent)) return@execute
                // 保留金豆 executeInterval 配置的连续兑换间隔，并沿用原有 425–500ms 随机下限。
                CoroutineUtils.sleepCompat(executeIntervalInt.toLong().coerceAtLeast(RandomUtil.nextLong(425, 501)))
            }
        }
    }
}

private fun confirmGoldenBeanMallExchange(store: UserDataStore, pending: JSONObject, checkCurrent: () -> Unit): Boolean {
    checkCurrent()
    val itemId = pending.getString("itemId")
    val orderNo = pending.optString("orderNo")
    if (!pending.has("confirmedAt")) {
        val orders = GoldenBeanTreasureSupport.queryMallOrders(checkCurrent)
        checkCurrent()
        val before = pending.getJSONArray("beforeOrderNos")
        val existed = (0 until before.length()).any { before.optString(it) == orderNo }
        val order = orders.singleOrNull { it.optString("orderNo") == orderNo }
        if (!pending.optBoolean("acknowledged") || orderNo.isBlank() || orderNo == "null" || existed || order == null ||
            !order.isNull("spuId") && order.optString("spuId") != pending.optString("spuId") ||
            !order.isNull("skuId") && order.optString("skuId") != pending.optString("skuId")
        ) {
            TaskExecutionReport.current()?.recordException()
            Log.error(GOLDEN_BEAN_BLACKLIST_MODULE,
                "金豆商城待确认[${pending.optString("name")}] requestId=${pending.optString("requestId")} " +
                    "orderNo=$orderNo，未确认对应新增订单，不重复提交")
            return false
        }
        pending.put("confirmedAt", System.currentTimeMillis())
        pending.put("confirmedCount", (Status.getIntFlagToday(StatusFlags.FLAG_GOLDEN_BEAN_MALL_EXCHANGE_COUNT_PREFIX + itemId) ?: 0) + 1)
        store.put(GOLDEN_BEAN_MALL_PENDING, pending.toString(), requirePersistence = true)
    }
    checkCurrent()
    if (TimeUtil.isSameDay(pending.getLong("confirmedAt"), System.currentTimeMillis())) {
        val flag = StatusFlags.FLAG_GOLDEN_BEAN_MALL_EXCHANGE_COUNT_PREFIX + itemId
        val expected = pending.getInt("confirmedCount")
        if ((Status.getIntFlagToday(flag) ?: 0) < expected) Status.setIntFlagToday(flag, expected)
        else Status.save()
    }
    checkCurrent()
    store.put(GOLDEN_BEAN_MALL_PENDING, "{}", requirePersistence = true)
    Log.goldenBean("金豆商城已确认新增订单[${pending.optString("name")}][订单$orderNo]")
    return true
}

private data class GoldenBeanEntryRun(
    val entry: GoldenBeanEntry,
    val adapter: GoldenBeanTaskFlowAdapter,
) {
    private val executionState = TaskFlowExecutionState()
    var failed = false
        private set

    fun runTaskFlow(executeInterval: Int) =
        TaskFlowEngine(
            adapter,
            roundSleepMs = executeInterval.toLong().coerceAtLeast(425L),
            executionState = executionState,
        ).run().also { if (it.failureCount > 0 || it.interrupted) failed = true }
}

private fun GoldenBeanTreasure.runGoldenBeanExchanges(entryRuns: List<GoldenBeanEntryRun>): List<GoldenBeanEntryRun> =
    entryRuns.filter { run ->
        when (run.entry) {
            GoldenBeanRpcCall.MASTER_ENTRY -> runGoldenBeanManureExchangeIfNeeded()
            GoldenBeanRpcCall.ZHIMA_ENTRY -> runGoldenBeanSesameExchangeIfNeeded()
            else -> false
        }
    }

internal fun GoldenBeanTreasure.runGoldenBeanMiner(): TaskExecutionOutcome {
    val adapter = GoldenBeanMinerTaskFlowAdapter()
    val executionState = TaskFlowExecutionState()
    while (true) {
        if (!GoldenBeanTreasureSupport.runMiner()) return TaskExecutionOutcome.FAILED
        val result = TaskFlowEngine(
            adapter, roundSleepMs = executeIntervalInt.toLong().coerceAtLeast(500L), executionState = executionState,
        ).run()
        if (result.interrupted) return TaskExecutionOutcome.CANCELLED
        if (result.failureCount > 0 || result.stopped) return TaskExecutionOutcome.FAILED
        if (adapter.hasGrabChance) continue
        return if (result.completed) TaskExecutionOutcome.SUCCESS else TaskExecutionOutcome.SKIPPED
    }
}

private class GoldenBeanMinerTaskFlowAdapter : TaskFlowAdapter {
    override val moduleName: String = GOLDEN_BEAN_BLACKLIST_MODULE
    override val flowName: String = "金猫矿工补次数"
    override val stateScope: String = "GOLDEN_BEAN_MINER"
    private val identity = RpcDailyCircuit.captureIdentity()
    private var remainingTimes = 0
    var hasGrabChance = false
        private set

    override fun query(): JSONObject {
        hasGrabChance = false
        return GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.minerIndex()) ?: JSONObject()
    }

    override fun isQuerySuccess(response: JSONObject): Boolean {
        if (!GoldenBeanTreasureSupport.isSuccess(response) || response.isNull("enabled")) return false
        if (!response.optBoolean("enabled")) return true
        val progress = response.optJSONObject("minerInfo")?.optJSONObject("taskProgress") ?: return false
        return !progress.isNull("canGrab") && progress.optInt("remainingTimes", -1) >= 0
    }

    override fun isQueryComplete(response: JSONObject): Boolean =
        !response.optBoolean("enabled") || hasGrabChance ||
            response.optJSONObject("minerInfo")?.optJSONArray("chanceExtraTasks") != null

    override fun extractItems(response: JSONObject): List<TaskFlowItem> {
        val info = response.optJSONObject("minerInfo")
        val progress = info?.optJSONObject("taskProgress")
        remainingTimes = progress?.optInt("remainingTimes", 0) ?: 0
        hasGrabChance = response.optBoolean("enabled") && progress?.optBoolean("canGrab") == true && remainingTimes > 0
        if (!response.optBoolean("enabled") || hasGrabChance) return emptyList()
        val tasks = info?.optJSONArray("chanceExtraTasks") ?: return emptyList()
        return buildList {
            for (index in 0 until tasks.length()) {
                val task = tasks.getJSONObject(index)
                val taskId = task.optString("taskId")
                val scene = task.optString("sceneCode").ifBlank { stateScope }
                val id = "$scene:${taskId.ifBlank { "UNKNOWN_$index" }}"
                add(TaskFlowItem(
                    id = id, title = id, type = taskId, sceneCode = scene,
                    status = task.optString("taskStatus").ifBlank { "TODO" }, raw = task,
                    blacklistKeys = listOf(id),
                    progress = "${task.optInt("taskProgress")}/${task.optInt("taskRequire")}",
                ))
            }
        }
    }

    override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
        "RECEIVED", "DONE" -> TaskFlowPhase.TERMINAL
        "TODO", "FINISHED", "TO_RECEIVE" -> TaskFlowPhase.READY_TO_COMPLETE
        else -> TaskFlowPhase.UNKNOWN
    }

    override fun complete(item: TaskFlowItem): TaskFlowActionResult {
        if (item.type.isBlank()) return GoldenBeanTreasureSupport.missingTaskTypeFailure(item, "finishMinerTrialTask")
        if (item.sceneCode != stateScope) return TaskFlowActionResult.failure(
            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = "补次数任务sceneCode不匹配", raw = item.raw.toString(),
        )
        check(RpcDailyCircuit.isCurrent(identity)) { "矿工试玩账号会话已变化" }
        val cfg = item.raw?.optJSONObject("taskDisplayConfig") ?: item.raw?.optJSONObject("bizInfo")
        val descriptor = GameCenterPlayRpcCall.describeTask(cfg)
        if (descriptor.gameAppId.isBlank()) return TaskFlowActionResult.failure(
            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW, message = "矿工试玩缺少gameAppId", raw = item.raw.toString(),
        )
        val duration = cfg?.optJSONObject("floatBallConfig")?.optInt("floatBallDuration")?.takeIf { it > 0 }
            ?: descriptor.contract?.playTime
        val source = descriptor.source.ifBlank { "jddb_mc_xhnoxa95" }
        val entered = GameCenterPlayRpcCall.enterGame(descriptor.gameAppId)
        if (!entered.accepted) return TaskFlowActionResult.failure(entered.failureType, message = "矿工试玩进入失败", raw = entered.raw)
        val startedAt = System.currentTimeMillis()
        for ((event, eventSource) in listOf("GAME_FIRST_FRAME" to "paladinx_auto", "loading_completed" to "my.reportLoadingCompleted")) {
            val response = GoldenBeanTreasureSupport.parseResponse(
                GoldenBeanRpcCall.submitMinerGameEvent(descriptor.gameAppId, source, event, eventSource),
            ) ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, event)
            val result = GoldenBeanTreasureSupport.actionResult(item, response, event)
            if (!result.success) return result
        }
        val played = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.submitMinerGameEvent(
            descriptor.gameAppId, source, "game_play", "my.reportGamePlay", System.currentTimeMillis() - startedAt,
        )) ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "game_play")
        val playResult = GoldenBeanTreasureSupport.actionResult(item, played, "game_play")
        if (!playResult.success) return playResult
        if (duration != null) {
            val durationResult = GameCenterPlayRpcCall.advanceDuration(
                "golden_miner:${item.id}:$startedAt",
                GameCenterPlayRpcCall.Contract(gameAppId = descriptor.gameAppId, playTime = duration, source = source),
            )
            if (!durationResult.success || durationResult.deferredReason != null) return durationResult
        }
        val response = GoldenBeanTreasureSupport.parseResponse(
            GoldenBeanRpcCall.finishMinerTrialTask(item.sceneCode, item.type, startedAt, identity.userId),
        ) ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "finishMinerTrialTask")
        val result = GoldenBeanTreasureSupport.actionResult(item, response, "finishMinerTrialTask")
        if (!result.success) return result
        val refreshed = query()
        val updated = refreshed.optJSONObject("minerInfo")?.optJSONObject("taskProgress")
        if (!isQuerySuccess(refreshed) || updated == null || updated.optInt("remainingTimes", -1) <= remainingTimes) {
            return TaskFlowActionResult.failure(TaskRpcFailureType.RETRYABLE_RPC,
                message = "矿工结项后未确认抓取次数增加", raw = "$response | $refreshed")
        }
        Log.goldenBean("金猫矿工补次数[${item.type}] +${updated.optInt("remainingTimes") - remainingTimes}")
        remainingTimes = updated.optInt("remainingTimes")
        hasGrabChance = updated.optBoolean("canGrab") && remainingTimes > 0
        return TaskFlowActionResult.success(refreshAfterAction = true)
    }

    override fun logInfo(message: String) = Log.goldenBean(message)
    override fun logError(message: String) = Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, message)
}

private class GoldenBeanTaskFlowAdapter(
    private val entry: GoldenBeanEntry,
) : TaskFlowAdapter {
    private val loggedDeferredTaskIds = mutableSetOf<String>()
    private var latestTaskResponse = JSONObject()
    private var nextQuerySyncTypes = TASK_STATUS_SYNC_TYPES

    override val moduleName: String = GOLDEN_BEAN_BLACKLIST_MODULE
    override val flowName: String = "金豆夺宝任务"
    override val stateScope: String = "$flowName:${entry.taskSceneCode}"
    override val continueCurrentRoundOnRetryableFailure: Boolean = true

    override fun query(): JSONObject {
        val syncTypes = nextQuerySyncTypes
        nextQuerySyncTypes = TASK_STATUS_SYNC_TYPES
        return GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.sync(syncTypes, entry))
            ?: JSONObject().put("resultCode", "").put("resultDesc", "goldenbean.sync返回空")
    }

    override fun isQuerySuccess(response: JSONObject): Boolean = GoldenBeanTreasureSupport.isSuccess(response)

    override fun isQueryComplete(response: JSONObject): Boolean {
        val tasks = response.optJSONArray("taskList") ?: return false
        return (0 until tasks.length()).all { !tasks.optJSONObject(it)?.optString("sceneCode").isNullOrBlank() }
    }

    override fun extractItems(response: JSONObject): List<TaskFlowItem> {
        latestTaskResponse = response
        val taskList = response.optJSONArray("taskList") ?: return emptyList()
        val items = mutableListOf<TaskFlowItem>()
        for (index in 0 until taskList.length()) {
            val task = taskList.optJSONObject(index) ?: continue
            val sceneCode = task.optString("sceneCode").trim()
            if (sceneCode != entry.taskSceneCode) {
                if (sceneCode.isBlank()) {
                    Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, "金豆夺宝任务缺少sceneCode raw=$task")
                }
                continue
            }

            val taskId = task.optString("taskId").trim()
            val groupId = task.optString("groupId").trim()
            val stableIdentifier = taskId.ifBlank { groupId }.ifBlank { "UNKNOWN_$index" }
            val stableId = stableBlacklistKey(sceneCode, stableIdentifier)
            val rightsTimesLimit = task.optInt("rightsTimesLimit", 0)
            val rightsTimes = task.optInt("rightsTimes", -1)

            items.add(
                TaskFlowItem(
                    id = stableId,
                    // Display copy is deliberately not used by the execution or blacklist path.
                    title = stableId,
                    status = task.optString("taskStatus").trim(),
                    type = taskId,
                    sceneCode = sceneCode,
                    actionType = task.optString("actionType").trim(),
                    blacklistKeys =
                        listOf(taskId, groupId)
                            .filter { it.isNotBlank() }
                            .map { stableBlacklistKey(sceneCode, it) },
                    raw = task,
                    progress = buildTaskProgress(task),
                    current = rightsTimes.takeIf { it >= 0 && rightsTimesLimit > 0 },
                    limit = rightsTimesLimit.takeIf { it > 0 },
                ),
            )
        }
        return items
    }

    override fun mapPhase(item: TaskFlowItem): TaskFlowPhase =
        when (item.status.uppercase()) {
            "FINISHED", "TO_RECEIVE" -> TaskFlowPhase.REWARD_READY
            "RECEIVED", "DONE" -> TaskFlowPhase.TERMINAL
            "TODO" -> {
                if (hasTaskAction(item)) {
                    TaskFlowPhase.READY_TO_COMPLETE
                } else {
                    TaskFlowPhase.UNKNOWN
                }
            }

            else -> TaskFlowPhase.UNKNOWN
        }

    override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
        if (previous.limit != current.limit) return false
        if (previous.status.uppercase() in setOf("FINISHED", "TO_RECEIVE")) {
            val received = previous.raw?.optLong("alreadyReceiveAwardCount", -1L) ?: -1L
            return received >= 0 && (current.raw?.optLong("alreadyReceiveAwardCount", -1L) ?: -1L) > received
        }
        if (previous.current != null && current.current != null && current.current > previous.current) return true
        val before = previous.raw?.optInt("taskProgress", -1) ?: -1
        return before >= 0 && (current.raw?.optInt("taskProgress", -1) ?: -1) > before
    }

    override fun isFlowHandledToday(): Boolean = false

    override fun shouldSkip(item: TaskFlowItem): Boolean {
        if (item.status.uppercase() != "TODO") {
            return false
        }
        if (hasTaskAction(item)) {
            return false
        }
        if (loggedDeferredTaskIds.add(item.id)) {
            Log.goldenBean(
                "金豆夺宝任务⏭️[taskId=${item.id} actionType=${item.actionType.ifBlank { "UNKNOWN" }} " +
                    "sceneCode=${item.sceneCode.ifBlank { "UNKNOWN" }}] 等待对应业务动作完成后回查任务",
            )
        }
        return true
    }

    override fun isUnresolvedWhenSkipped(item: TaskFlowItem, autoBlacklist: Set<String>): Boolean =
        item.status.uppercase() !in setOf("RECEIVED", "DONE") && !isBlacklisted(item, autoBlacklist)

    override fun receive(item: TaskFlowItem): TaskFlowActionResult {
        if (item.type.isBlank()) {
            return GoldenBeanTreasureSupport.missingTaskTypeFailure(item, "receive")
        }
        val response = GoldenBeanTreasureSupport.parseResponse(
            if (item.actionType == "FORTUNE_DRAW_BATCH") {
                GoldenBeanRpcCall.fortuneDraw(item.type, entry)
            } else {
                GoldenBeanRpcCall.receiveTaskAward(item.type, entry)
            },
        ) ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "receive")
        val result = GoldenBeanTreasureSupport.actionResult(item, response, "receive")
        if (!result.success) return result
        nextQuerySyncTypes = RECEIVE_TASK_SYNC_TYPES
        return result.copy(raw = response.toString())
    }

    override fun isPendingActionResolved(
        item: TaskFlowItem,
        action: TaskFlowAction,
        response: JSONObject,
        items: List<TaskFlowItem>,
        submitted: JSONObject?,
    ): Boolean? {
        if (action != TaskFlowAction.RECEIVE) return null
        val asset = item.raw?.optString("assetId").orEmpty()
        val refreshed = items.singleOrNull {
            it.id == item.id && isSameTask(item, it) && (asset.isBlank() || it.raw?.optString("assetId") == asset)
        } ?: return false
        if (refreshed.status.uppercase() in setOf("RECEIVED", "DONE") || hasProgress(item, refreshed)) return true
        if (refreshed.status.uppercase() != "TODO" || item.current == null || item.limit == null ||
            item.current >= item.limit || item.limit <= 1 || refreshed.current != item.current
        ) return false

        // 多档奖励领取后可回到同一次数的 TODO；必须同时有本次增奖回执。
        val receipt = submitted?.optString("raw")?.takeIf { it.isNotBlank() } ?: return false
        return refreshed.limit == item.limit && JSONObject(receipt).optLong("incAwardCount") > 0
    }

    override fun complete(item: TaskFlowItem): TaskFlowActionResult {
        if (item.type.isBlank()) {
            return GoldenBeanTreasureSupport.missingTaskTypeFailure(item, "complete")
        }
        if (item.actionType == "COMMON_USED_VISIT") {
            val response = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.indexFromHome())
                ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "indexFromHome")
            if (GoldenBeanTreasureSupport.isSuccess(response)) {
                nextQuerySyncTypes = RECEIVE_TASK_SYNC_TYPES
                val awardCount = response.optInt("receptionAwardCount")
                if (awardCount > 0) Log.goldenBean("金豆常用来访获得${awardCount}金豆")
            }
            return GoldenBeanTreasureSupport.actionResult(item, response, "indexFromHome")
        }
        val adInfo = item.raw?.optJSONObject("spmExtend")?.optJSONObject("xlightLogExtMap")
        val adBizId = adInfo?.optString("bizId").orEmpty()
        if (adBizId.isNotBlank()) {
            val renderConfigKey = adInfo?.optString("renderConfigKey").orEmpty()
            if (renderConfigKey.isNotBlank()) {
                val spaceCode = java.net.URLDecoder.decode(
                    java.net.URLDecoder.decode(renderConfigKey, "UTF-8"), "UTF-8",
                )
                val config = GoldenBeanTreasureSupport.parseResponse(AntMemberRpcCall.adTaskApplayerQuery(spaceCode))
                    ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "adTaskApplayerQuery")
                if (!GoldenBeanTreasureSupport.isSuccess(config)) {
                    return GoldenBeanTreasureSupport.actionResult(item, config, "adTaskApplayerQuery")
                }
            }
            val response = GoldenBeanTreasureSupport.parseResponse(AntMemberRpcCall.taskFinish(adBizId))
                ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "adTaskFinish")
            nextQuerySyncTypes = TASK_STATUS_SYNC_TYPES
            return GoldenBeanTreasureSupport.actionResult(item, response, "adTaskFinish").copy(progressChanged = false)
        }
        if (item.actionType != GoldenBeanRpcCall.WAKUANG_ACTION_TYPE &&
            !(entry == GoldenBeanRpcCall.MASTER_ENTRY && item.type == GoldenBeanRpcCall.JINDOULEYUAN_TASK_TYPE &&
                item.actionType == GoldenBeanRpcCall.JINDOULEYUAN_ACTION_TYPE)
        ) {
            val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
            val decision = GameCenterPlayRpcCall.resolveTaskAction(
                item.raw, directFinishSupported = item.actionType == "MULTI_STAGE" ||
                    (item.actionType == "VISIT" && !descriptor.isGameTask),
            )
            when (decision.action) {
                GameCenterPlayRpcCall.TaskAction.DIRECT_FINISH -> Unit
                GameCenterPlayRpcCall.TaskAction.DURATION_ONLY -> {
                    val result = GameCenterPlayRpcCall.advanceDuration(
                        "golden_game:${item.sceneCode}:${item.id}:${item.progress}", requireNotNull(decision.contract),
                    )
                    if (!result.success || result.deferredReason != null) return result
                }
                GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT -> {
                    nextQuerySyncTypes = TASK_STATUS_SYNC_TYPES
                    return runBlocking {
                        NonDurationGameTask.advance(
                            requireNotNull(decision.mappedTask), item.raw,
                            channel = if (entry == GoldenBeanRpcCall.ZHIMA_ENTRY) "GOLDENBEAN_ZHIMA" else GOLDEN_BEAN_GAME_CHANNEL,
                            detail = "taskId=${item.type}", logger = Log::goldenBean,
                        )
                    }
                }
                else -> return TaskFlowActionResult.defer(
                    DeferredReason.PREREQUISITE_PENDING, "等待对应游戏业务条件", refreshAfterAction = true,
                )
            }
            nextQuerySyncTypes = TASK_STATUS_SYNC_TYPES
        }
        val response = GoldenBeanTreasureSupport.parseResponse(GoldenBeanRpcCall.finishTask(item.type, entry))
            ?: return GoldenBeanTreasureSupport.emptyResponseFailure(item, "complete")
        if (GoldenBeanTreasureSupport.isSuccess(response)) nextQuerySyncTypes = TASK_STATUS_SYNC_TYPES
        return GoldenBeanTreasureSupport.actionResult(item, response, "complete").copy(progressChanged = false)
    }

    override fun actionKey(
        item: TaskFlowItem,
        action: TaskFlowAction,
    ): String = "${action.logName}:${item.id}:${item.sceneCode}:${item.actionType}:${item.status}:${item.progress}"

    override fun onUnknownPhase(
        item: TaskFlowItem,
        phase: TaskFlowPhase,
    ) {
        Log.error(
            GOLDEN_BEAN_BLACKLIST_MODULE,
            "金豆夺宝任务未知状态 taskId=${item.id} status=${item.status} " +
                "actionType=${item.actionType.ifBlank { "UNKNOWN" }} phase=$phase raw=${item.raw ?: "EMPTY"}",
        )
    }

    override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
        Log.goldenBean("金豆夺宝任务列表已无可自动推进或待领取任务")
    }

    override fun logInfo(message: String) {
        Log.goldenBean(message)
    }

    override fun logError(message: String) {
        Log.error(GOLDEN_BEAN_BLACKLIST_MODULE, message)
    }

    fun isMinerEntryReceived(): Boolean {
        val taskList = latestTaskResponse.optJSONArray("taskList") ?: return false
        for (index in 0 until taskList.length()) {
            val task = taskList.optJSONObject(index) ?: continue
            if (entry == GoldenBeanRpcCall.MASTER_ENTRY &&
                task.optString("sceneCode") == entry.taskSceneCode &&
                task.optString("taskId") == GoldenBeanRpcCall.WAKUANG_TASK_TYPE
            ) {
                return task.optString("taskStatus") in setOf("RECEIVED", "DONE")
            }
        }
        return false
    }

    private fun hasTaskAction(item: TaskFlowItem): Boolean {
        if (item.sceneCode != entry.taskSceneCode || item.type.isBlank()) return false
        if (item.actionType == "FORTUNE_DRAW_BATCH" &&
            !item.raw?.optJSONObject("spmExtend")?.optJSONObject("xlightLogExtMap")?.optString("bizId").isNullOrBlank()
        ) return true
        if (item.actionType == GoldenBeanRpcCall.WAKUANG_ACTION_TYPE ||
            item.actionType == "COMMON_USED_VISIT" ||
            (entry == GoldenBeanRpcCall.MASTER_ENTRY && item.type == GoldenBeanRpcCall.JINDOULEYUAN_TASK_TYPE &&
                item.actionType == GoldenBeanRpcCall.JINDOULEYUAN_ACTION_TYPE)) return true
        val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
        val decision = GameCenterPlayRpcCall.resolveTaskAction(
            item.raw, directFinishSupported = item.actionType == "MULTI_STAGE" ||
                (item.actionType == "VISIT" && !descriptor.isGameTask),
        )
        return decision.action in setOf(
            GameCenterPlayRpcCall.TaskAction.DIRECT_FINISH,
            GameCenterPlayRpcCall.TaskAction.DURATION_ONLY,
            GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT,
        )
    }

    private fun buildTaskProgress(task: JSONObject): String {
        val parts = mutableListOf<String>()
        val rightsTimesLimit = task.optInt("rightsTimesLimit", 0)
        if (rightsTimesLimit > 0) {
            parts.add("rights=${task.optInt("rightsTimes", -1)}/$rightsTimesLimit")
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

    private fun stableBlacklistKey(
        sceneCode: String,
        identifier: String,
    ): String = "$sceneCode:$identifier"

    private companion object {
        val TASK_STATUS_SYNC_TYPES = listOf("FARM_TASK", "TASK_LIST")
        val RECEIVE_TASK_SYNC_TYPES = listOf("JAR_INFO", "TASK_LIST")
    }
}
