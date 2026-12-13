package io.github.aoguai.sesameag.task.antMember

import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

internal fun AntMember.scheduleMerchantWorkflows(
    scope: CoroutineScope,
    deferredTasks: MutableList<Deferred<Unit>>
) {
    if (merchantSign?.value != true &&
        merchantKmdk?.value != true &&
        merchantMoreTask?.value != true
    ) {
        return
    }
    deferredTasks.add(scope.async(Dispatchers.IO) { runMerchantWorkflow() })
}

internal fun AntMember.runMerchantActivityTasks() {
    val taskCenInfo = "MZVPQ0DScvD6NjaPJzk8iJ41BasQ3Mol"
    TaskFlowEngine(object : TaskFlowAdapter {
        override val moduleName = "会员"
        override val flowName = "商家服务🏬活动中心"
        override val continueCurrentRoundOnRetryableFailure = true

        override fun query() = JSONObject(AntMemberRpcCall.queryMerchantActivityTasks(taskCenInfo))

        override fun isQuerySuccess(response: JSONObject) = response.optBoolean("success")

        override fun isQueryComplete(response: JSONObject): Boolean {
            val tasks = response.optJSONArray("taskDetailList") ?: return false
            return (0 until tasks.length()).all { !tasks.optJSONObject(it)?.optString("taskId").isNullOrBlank() }
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val tasks = response.optJSONArray("taskDetailList") ?: return emptyList()
            return (0 until tasks.length()).mapNotNull { index ->
                val task = tasks.optJSONObject(index) ?: return@mapNotNull null
                val id = task.optString("taskId")
                if (id.isBlank()) return@mapNotNull null
                TaskFlowItem(
                    id = id,
                    title = task.optJSONObject("taskMaterial")?.optString("taskDesc").orEmpty().ifBlank { id },
                    type = task.optString("taskType"),
                    status = task.optString("taskProcessStatus"),
                    sceneCode = taskCenInfo,
                    current = task.optInt("periodCurrentCompleteNum"),
                    limit = task.optInt("periodTotalCompleteNum"),
                    raw = task,
                )
            }
        }

        override fun mapPhase(item: TaskFlowItem) = when (item.status) {
            "RECEIVE_SUCCESS" -> TaskFlowPhase.TERMINAL
            "NONE_SIGNUP" -> TaskFlowPhase.SIGNUP_REQUIRED
            "NOT_DONE" -> TaskFlowPhase.READY_TO_COMPLETE
            else -> TaskFlowPhase.UNKNOWN
        }

        override fun shouldSkip(item: TaskFlowItem) =
            item.type != "BROWSER" || item.raw?.optBoolean("canAccess", true) == false

        override fun signup(item: TaskFlowItem): TaskFlowActionResult {
            val response = JSONObject(AntMemberRpcCall.triggerMerchantActivityTask(item.id, "signup", taskCenInfo))
            if (!response.optBoolean("success")) {
                val code = response.optString("resultCode")
                val message = response.optString("resultDesc")
                val stopped = RpcDailyCircuit.isStopResponse(response) || RpcOfflineRisk.isHardBlocked(response) ||
                    ApplicationHookConstants.isOffline()
                return TaskFlowActionResult.failure(
                    classifyMemberDomainTaskFailure(code, message, response), code = code, message = message,
                    rpc = "alipay.promoprod.applet.trigger", raw = response.toString(),
                    stopCurrentRound = stopped, continueCurrentRoundOnFailure = !stopped,
                )
            }
            return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = false)
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val response = JSONObject(AntMemberRpcCall.triggerMerchantActivityTask(item.id, "send", taskCenInfo))
            if (!response.optBoolean("success")) {
                val code = response.optString("resultCode")
                val message = response.optString("resultDesc")
                val stopped = RpcDailyCircuit.isStopResponse(response) || RpcOfflineRisk.isHardBlocked(response) ||
                    ApplicationHookConstants.isOffline()
                return TaskFlowActionResult.failure(
                    classifyMemberDomainTaskFailure(code, message, response), code = code, message = message,
                    rpc = "alipay.promoprod.applet.trigger", raw = response.toString(),
                    stopCurrentRound = stopped, continueCurrentRoundOnFailure = !stopped,
                )
            }
            val prizes = response.optJSONArray("prizeSendInfo")
            var received = false
            for (index in 0 until (prizes?.length() ?: 0)) {
                val prize = prizes?.optJSONObject(index) ?: continue
                if (prize.optString("sendStatus") != "SUCCESS") continue
                received = true
                logInfo("$flowName[${item.title}]#${prize.optJSONObject("price")?.optString("amount").orEmpty()}元")
            }
            return TaskFlowActionResult.success(refreshAfterAction = true, progressChanged = received)
        }

        override fun logInfo(message: String) = Log.member(message)
        override fun logError(message: String) = Log.error("AntMember", message)
    }).run()
}
