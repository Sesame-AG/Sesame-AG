package io.github.aoguai.sesameag.task.antForest


import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.internal.MtopTaskCall
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.util.JsonUtil
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.Log
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 绿色生活任务
 */
object GreenLife {

    private const val TAG = "GreenLife"
    private const val MARKET_OVER_LIMIT_CODE = "USER_SEND_OVER_LIMIT"
    private val unsupportedMarketWarnings = ConcurrentHashMap.newKeySet<String>()
    private val unsupportedMarketSourcesThisRound = ConcurrentHashMap.newKeySet<String>()

    private data class MarketFailure(
        val code: String,
        val message: String,
        val unsupported: Boolean
    )

    private enum class MarketConsultDecision {
        CAN_SEND,
        OVER_LIMIT,
        UNSUPPORTED,
        FAILED
    }

    private data class MarketConsultResult(
        val decision: MarketConsultDecision,
        val failure: MarketFailure? = null
    )

    private data class MarketAttemptResult(
        val collected: Boolean,
        val shouldContinue: Boolean
    )

    /**
     * 森林集市 - 通过逛街获取能量
     *
     * @param sourceType 来源类型
     */
    @JvmStatic
    fun ForestMarket(vararg sourceTypes: String): Boolean {
        val candidates = sourceTypes
            .filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { listOf("GREEN_LIFE") }

        var collected = false
        for ((index, sourceType) in candidates.withIndex()) {
            if (unsupportedMarketSourcesThisRound.contains(sourceType)) {
                Log.forest("森林集市[$sourceType] 本轮已判定来源未支持，跳过重复探测")
                continue
            }
            while (!ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                val attemptResult = tryForestMarket(sourceType)
                if (attemptResult.collected) {
                    collected = true
                    continue
                }
                if (collected || !attemptResult.shouldContinue) return collected
                break
            }
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return collected
            if (index < candidates.lastIndex) {
                Log.forest("森林集市[$sourceType] 未获得能量，继续尝试备用来源")
            }
        }
        return collected
    }

    @JvmStatic
    fun resetForestMarketRound() {
        unsupportedMarketWarnings.clear()
        unsupportedMarketSourcesThisRound.clear()
    }

    private const val TMALL_MARKET_LIST_API = "mtop.tmall.play.task.alipay.list.query"
    private const val TMALL_MARKET_TRIGGER_API = "mtop.tmall.play.task.alipay.trigger"
    private const val TMALL_MARKET_AWARD_API = "mtop.tmall.play.task.alipay.award"
    private const val TMALL_MARKET_REFERER = "https://pages.tmall.com/"

    /** 天猫森林集市：按任务列表返回的 taskQueryParam 触发并领取，不按标题推断动作。 */
    @JvmStatic
    fun TmallForestMarket() {
        if (ApplicationHookConstants.isOffline()) return
        try {
            val listData = JSONObject().put("channelCode", "antForest").put("sceneId", "8438")
            val listed = callTmallMarket(TMALL_MARKET_LIST_API, listData)
            val tasks = extractTmallTasks(listed)
            if (tasks.isEmpty()) {
                logTmallMarketFailure(TMALL_MARKET_LIST_API, listed)
                return
            }
            var acted = false
            for (task in tasks) {
                if (ApplicationHookConstants.isOffline()) return
                if (advanceTmallTask(task)) acted = true
            }
            if (acted) {
                val refreshed = callTmallMarket(TMALL_MARKET_LIST_API, listData)
                val latest = extractTmallTasks(refreshed)
                val summary = latest.joinToString("、") { task ->
                    val type = task.optString("taskBizType")
                    val status = task.optString("taskStatus")
                    val times = task.optJSONObject("taskProgress")?.optInt("times", -1) ?: -1
                    "$type=$status($times)"
                }
                Log.forest("天猫森林集市回查：${summary.ifBlank { "未返回任务" }}")
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.error(TAG, "天猫森林集市执行失败：${t.message}")
        }
    }

    private fun callTmallMarket(api: String, data: JSONObject): JSONObject? {
        var started = false
        val raw = MtopTaskCall.call(api, data, TMALL_MARKET_REFERER) { started = true }
        val response = JsonUtil.parseJSONObjectOrNull(raw)
        if (response == null) {
            Log.error(TAG, "天猫森林集市[$api]返回无法解析${if (started) "，写入结果未知" else ""}")
            return null
        }
        return response
    }

    private fun isTmallSuccess(response: JSONObject): Boolean {
        val ret = response.optJSONArray("ret")
        if (ret != null && (0 until ret.length()).any { ret.optString(it).startsWith("SUCCESS::") }) return true
        return response.optString("api").isNotBlank() && response.optJSONObject("data") != null &&
            ret == null
    }

    private fun extractTmallTasks(response: JSONObject?): List<JSONObject> {
        if (response == null || !isTmallSuccess(response)) return emptyList()
        val data = response.optJSONObject("data") ?: return emptyList()
        val result = data.optJSONArray("result") ?: return emptyList()
        return (0 until result.length()).mapNotNull { result.optJSONObject(it) }
    }

    private fun extractTmallTask(response: JSONObject?): JSONObject? {
        if (response == null || !isTmallSuccess(response)) return null
        val data = response.optJSONObject("data") ?: return null
        val result = data.optJSONArray("result")
        if (result != null) return result.optJSONObject(0)
        if (data.optString("taskId").isNotBlank() || data.optString("taskStatus").isNotBlank()) return data
        return data.optJSONObject("task") ?: data.optJSONObject("taskInfo")
    }

    private fun logTmallMarketFailure(api: String, response: JSONObject?) {
        if (response == null) return
        val ret = response.optJSONArray("ret")?.let { array ->
            (0 until array.length()).joinToString(",") { array.optString(it) }
        }.orEmpty()
        val message = response.optString("desc").ifBlank { response.optString("message") }
            .ifBlank { response.optString("resultDesc") }
        Log.error(TAG, "天猫森林集市[$api]未返回任务：ret=$ret${if (message.isNotBlank()) " msg=$message" else ""}")
    }

    private fun advanceTmallTask(task: JSONObject): Boolean {
        val type = task.optString("taskBizType")
        val status = task.optString("taskStatus")
        var current = task
        var acted = false
        if (status == "AWARDING") return awardTmallTask(current)
        if (status == "COMPLETE" || status == "RECEIVED" || status == "DONE") return false
        if (status != "ACCEPTED" && status != "CURRENT_COMPLETE" && status != "TODO") {
            Log.runtime(TAG, "天猫森林集市[$type]状态${status}未处理")
            return false
        }
        if (type != "VISIT" && type != "GOODS_CLICK") {
            Log.runtime(TAG, "天猫森林集市[$type]暂无可确认动作")
            return false
        }
        val initialTimes = current.optJSONObject("taskProgress")?.optInt("times", -1) ?: -1
        val need = current.optJSONObject("taskProgress")?.optInt("needTimes", -1) ?: -1
        val max = current.optJSONObject("taskProgress")?.optInt("maxTimes", 1) ?: 1
        val limit = when {
            need > 0 -> need
            max > 0 -> max
            else -> if (type == "GOODS_CLICK") 3 else 1
        }.coerceIn(1, 10)
        var attempts = 0
        var lastTimes = initialTimes
        while (attempts < limit) {
            if (ApplicationHookConstants.isOffline()) break
            val param = current.optJSONObject("taskQueryParam") ?: break
            val triggered = callTmallMarket(TMALL_MARKET_TRIGGER_API, JSONObject(param.toString()))
            val next = extractTmallTask(triggered)
            if (next == null) {
                logTmallMarketFailure(TMALL_MARKET_TRIGGER_API, triggered)
                break
            }
            acted = true
            attempts++
            current = next
            val nextStatus = current.optString("taskStatus")
            if (nextStatus == "AWARDING") return awardTmallTask(current) || acted
            if (nextStatus == "COMPLETE" || nextStatus == "RECEIVED" || nextStatus == "DONE") return true
            val times = current.optJSONObject("taskProgress")?.optInt("times", -1) ?: -1
            if (type == "VISIT" && times <= lastTimes) break
            if (times >= 0 && lastTimes >= 0 && times <= lastTimes) break
            lastTimes = if (times >= 0) times else lastTimes
            if (nextStatus != "ACCEPTED" && nextStatus != "CURRENT_COMPLETE" && nextStatus != "TODO") break
        }
        return acted
    }

    private fun awardTmallTask(task: JSONObject): Boolean {
        val param = task.optJSONObject("taskQueryParam") ?: return false
        val awarded = callTmallMarket(TMALL_MARKET_AWARD_API, JSONObject(param.toString()))
        val next = extractTmallTask(awarded)
        if (next == null) {
            logTmallMarketFailure(TMALL_MARKET_AWARD_API, awarded)
            return false
        }
        val status = next.optString("taskStatus")
        val rewards = next.optJSONArray("rewards")
        val rewardText = if (rewards != null) (0 until rewards.length()).joinToString("、") { index ->
            rewards.optJSONObject(index)?.optJSONObject("result")?.optString("amountDesc").orEmpty()
        }.trim('、') else ""
        Log.forest("天猫森林集市${next.optString("taskBizType")}领奖回查：$status${if (rewardText.isNotBlank()) " 奖励$rewardText" else ""}")
        return status == "COMPLETE" || status == "RECEIVED" || status == "DONE"
    }

    fun checkIn() {
        TaskFlowEngine(object : TaskFlowAdapter {
            override val moduleName = "AntForest"
            override val flowName = "森林集市打卡"

            override fun query(): JSONObject = JSONObject(AntForestRpcCall.retrieveCurrentMarketActivity())
            override fun isQuerySuccess(response: JSONObject): Boolean =
                isSuccessResponse(response) && response.optJSONObject("data") != null

            override fun isQueryComplete(response: JSONObject): Boolean {
                val data = response.optJSONObject("data") ?: return false
                return !data.has("currentActivity") || data.optJSONObject("currentTask") != null
            }

            override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                val data = response.optJSONObject("data") ?: return emptyList()
                if (data.optJSONObject("currentActivity") == null) return emptyList()
                val task = data.optJSONObject("currentTask") ?: return emptyList()
                val taskId = task.optString("taskTemplateId")
                val status = when {
                    task.optBoolean("checkInCompleted") -> "DONE"
                    task.has("checkInCompleted") && taskId.isNotBlank() -> "TODO"
                    else -> "UNKNOWN"
                }
                return listOf(TaskFlowItem(taskId, "绿色知识打卡", status, raw = task))
            }

            override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
                "DONE" -> TaskFlowPhase.TERMINAL
                "TODO" -> TaskFlowPhase.READY_TO_COMPLETE
                else -> TaskFlowPhase.UNKNOWN
            }

            override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                val response = JSONObject(AntForestRpcCall.finishCurrentMarketTask(item.id))
                if (!isSuccessResponse(response)) {
                    val failure = extractMarketFailure(response)
                    return TaskFlowActionResult.failure(
                        if (failure.code == "1009") TaskRpcFailureType.BUSINESS_LIMIT else TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        code = failure.code, message = failure.message, raw = response.toString(),
                        rpc = "AntForestRpcCall.finishCurrentMarketTask",
                    )
                }
                val prizes = response.optJSONObject("data")?.optJSONArray("prizes")
                val names = (0 until (prizes?.length() ?: 0)).mapNotNull { prizes?.optJSONObject(it)?.optString("name") }
                Log.forest("森林集市打卡已受理${names.filter { it.isNotBlank() }.joinToString("、", prefix = " 奖励：")}")
                return TaskFlowActionResult.defer(
                    DeferredReason.STATE_CONFIRMATION, "回查集市打卡状态", refreshAfterAction = true,
                )
            }

            override fun logInfo(message: String) = Log.forest(message)
            override fun logError(message: String) = Log.error(TAG, message)
        }).run()
    }

    fun collectRentEnergy() {
        try {
            if (ApplicationHookConstants.isOffline()) return
            val chance = JSONObject(AntForestRpcCall.checkUserSecondSceneChance())
            if (!ResChecker.checkRes(TAG, "绿色租赁资格查询失败:", chance)) return
            val data = chance.optJSONObject("resultObject")
            if (data?.has("canSendEnergy") == true && !data.optBoolean("canSendEnergy")) return
            if (ApplicationHookConstants.isOffline()) return
            val response = JSONObject(AntForestRpcCall.generateRentEnergy())
            if (!ResChecker.checkRes(TAG, "绿色租赁浏览奖励失败:", response)) return
            val amount = response.optJSONObject("resultObject")?.optJSONObject("energyGenerated")
                ?.optInt("zulinshangpinliulan", 0) ?: 0
            Log.forest(if (amount > 0) "绿色租赁浏览产生能量 ${amount}g" else "绿色租赁浏览已受理，回查奖励资格")
            if (!ApplicationHookConstants.isOffline()) {
                val refreshed = JSONObject(AntForestRpcCall.checkUserSecondSceneChance())
                ResChecker.checkRes(TAG, "绿色租赁奖励后回查失败:", refreshed)
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "绿色租赁执行失败", t)
        }
    }

    private fun tryForestMarket(sourceType: String): MarketAttemptResult {
        try {
            val consultResponse = JSONObject(AntForestRpcCall.consultForSendEnergyByAction(sourceType))
            val consultResult = classifyConsultResult(consultResponse)
            when (consultResult.decision) {
                MarketConsultDecision.CAN_SEND -> Unit
                MarketConsultDecision.OVER_LIMIT -> {
                    Log.forest("森林集市[$sourceType] 今日可领额度已达上限")
                    return MarketAttemptResult(collected = false, shouldContinue = false)
                }
                MarketConsultDecision.UNSUPPORTED -> {
                    logMarketFailure(sourceType, "consult", consultResult.failure)
                    return MarketAttemptResult(collected = false, shouldContinue = true)
                }
                MarketConsultDecision.FAILED -> {
                    logMarketFailure(sourceType, "consult", consultResult.failure)
                    return MarketAttemptResult(collected = false, shouldContinue = true)
                }
            }

            val response = JSONObject(AntForestRpcCall.sendEnergyByAction(sourceType))
            if (!isSuccessResponse(response)) {
                logMarketFailure(sourceType, "send", extractMarketFailure(response))
                return MarketAttemptResult(collected = false, shouldContinue = true)
            }

            val sendData = response.optJSONObject("data")
            val receivedEnergyAmount = sendData?.let {
                it.optInt("receivedEnergyAmount", it.optInt("energyAmount", 0))
            } ?: 0
            if (receivedEnergyAmount > 0) {
                Log.forest("集市逛街🛍[来源:$sourceType][获得:能量${receivedEnergyAmount}g]")
                return MarketAttemptResult(collected = true, shouldContinue = false)
            }

            Log.forest("森林集市[$sourceType] 请求成功，但未获得能量")
            return MarketAttemptResult(collected = false, shouldContinue = true)
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "ForestMarket err: sourceType=$sourceType")
            Log.printStackTrace(TAG, t)
            return MarketAttemptResult(collected = false, shouldContinue = true)
        }
    }

    private fun classifyConsultResult(response: JSONObject): MarketConsultResult {
        val data = response.optJSONObject("data")
        val failure = extractMarketFailure(response)
        if (!isSuccessResponse(response)) {
            return if (failure.unsupported) {
                MarketConsultResult(MarketConsultDecision.UNSUPPORTED, failure)
            } else {
                MarketConsultResult(MarketConsultDecision.FAILED, failure)
            }
        }

        val resultCode = data?.optString("resultCode").orEmpty()
        if (resultCode == MARKET_OVER_LIMIT_CODE) {
            return MarketConsultResult(MarketConsultDecision.OVER_LIMIT, failure)
        }

        val canSend = data?.optBoolean("canSendEnergy", false) == true
        if (canSend) {
            return MarketConsultResult(MarketConsultDecision.CAN_SEND)
        }

        return MarketConsultResult(MarketConsultDecision.FAILED, failure)
    }

    private fun isSuccessResponse(response: JSONObject): Boolean {
        val data = response.optJSONObject("data")
        if (response.opt("success") == false || response.opt("isSuccess") == false ||
            data?.opt("success") == false || data?.opt("isSuccess") == false
        ) return false
        if (response.optBoolean("success") || response.optBoolean("isSuccess")) return true
        val successCodes = listOf(
            response.opt("resultCode"),
            response.opt("code"),
            data?.opt("resultCode"),
            data?.opt("code")
        )
        return successCodes.any { code ->
            when (code) {
                is Int -> code == 200 || code == 100
                is String -> code.equals("SUCCESS", ignoreCase = true) || code == "100"
                else -> false
            }
        }
    }

    private fun extractMarketFailure(response: JSONObject): MarketFailure {
        val data = response.optJSONObject("data")
        val code = sequenceOf(
            response.optString("errorCode"),
            data?.optString("errorCode").orEmpty(),
            response.optString("code"),
            data?.optString("code").orEmpty(),
            response.optString("resultCode"),
            data?.optString("resultCode").orEmpty()
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val message = sequenceOf(
            response.optString("errorMsg"),
            data?.optString("errorMsg").orEmpty(),
            response.optString("resultDesc"),
            data?.optString("resultDesc").orEmpty(),
            response.optString("desc"),
            data?.optString("desc").orEmpty()
        ).firstOrNull { it.isNotBlank() } ?: "未返回可识别错误信息"
        val unsupported = code == "REMOTE_INVOKE_EXCEPTION" || message.contains("二级能量类目未生效")
        return MarketFailure(code, message, unsupported)
    }

    private fun logMarketFailure(sourceType: String, phase: String, failure: MarketFailure?) {
        if (failure == null) {
            Log.runtime(TAG, "森林集市[$sourceType][$phase] 失败: 未返回可识别错误信息")
            return
        }

        if (failure.unsupported) {
            unsupportedMarketSourcesThisRound.add(sourceType)
            val warnKey = "$sourceType|$phase|${failure.code}|${failure.message}"
            if (unsupportedMarketWarnings.add(warnKey)) {
                val detail = buildString {
                    if (failure.code.isNotBlank()) {
                        append("code=").append(failure.code)
                    }
                    if (failure.message.isNotBlank()) {
                        if (isNotEmpty()) {
                            append(", ")
                        }
                        append("msg=").append(failure.message)
                    }
                }
                Log.runtime(TAG, "森林集市[$sourceType][$phase] 备用来源未生效[未支持]: $detail")
            }
            return
        }

        val logSuffix = buildString {
            if (failure.code.isNotBlank()) {
                append("code=").append(failure.code)
            }
            if (failure.message.isNotBlank()) {
                if (isNotEmpty()) {
                    append(", ")
                }
                append("msg=").append(failure.message)
            }
        }
        val message = if (logSuffix.isNotEmpty()) {
            logSuffix
        } else {
            "未返回可识别错误信息"
        }
        Log.runtime(TAG, "森林集市[$sourceType][$phase] 失败: $message")
    }
}

