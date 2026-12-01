package io.github.aoguai.sesameag.task.antForest

import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleState
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.model.BaseModel
import io.github.aoguai.sesameag.task.TaskCommon
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.TimeTriggerEvaluator
import io.github.aoguai.sesameag.util.TimeWindow
import io.github.aoguai.sesameag.util.UserDataStoreManager
import org.json.JSONObject
import java.io.IOException
import java.net.HttpRetryException
import java.util.Calendar
import java.util.concurrent.TimeUnit

internal const val FOREST_READ_CHILD_KIND = "forest_read"

internal suspend fun AntForest.runForestReadWorkflow() = forestReadQueue.submit {
    val result = ForestRead.run()
    if (result.deferredReason == DeferredReason.TIME_WINDOW) {
        result.deferredUntil?.let { scheduleForestRead(it) }
    }
    if (result.failureType != null) {
        TaskExecutionReport.current()?.recordFlow(
            TaskFlowExecutionState(), "蚂蚁森林", "无纸阅读", TaskFlowRunResult(false, false, false, 1, failureCount = 1),
        )
    }
}

internal fun scheduleForestRead(triggerAtMs: Long) {
    val context = requireNotNull(ApplicationHook.appContext)
    val owner = AccountSessionCoordinator.currentUserId().orEmpty()
    val epoch = AccountSessionCoordinator.currentSessionEpoch()
    require(owner.isNotBlank() && epoch > 0)
    val midnight = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    if (triggerAtMs >= midnight) return
    val key = "forest_read_$owner"
    if (PersistentScheduleRegistry.listFresh().any {
        it.dedupeKey == key && it.ownerUserId == owner && it.sessionEpoch == epoch &&
            it.state in setOf(PersistentScheduleState.SCHEDULED, PersistentScheduleState.QUEUED, PersistentScheduleState.RUNNING)
    }) return
    val payload = JSONObject().put("child_kind", FOREST_READ_CHILD_KIND).put("owner_user_id", owner)
        .put("session_epoch", epoch).put("day", System.currentTimeMillis())
    val schedule = UnifiedScheduler.schedulePersistentTrigger(
        context = context, name = "森林无纸阅读", kind = PersistentScheduleKind.MODULE_CHILD,
        triggerAtMs = triggerAtMs, dedupeKey = key, payloadJson = payload.toString(),
        toleranceMs = midnight - triggerAtMs, ownerUserId = owner, sessionEpoch = epoch,
    )
    check(schedule.state == PersistentScheduleState.SCHEDULED) { "森林阅读续接注册失败: ${schedule.lastError}" }
}

internal object ForestRead {
    fun run(): TaskFlowActionResult {
        TaskCommon.update()
        if (TaskCommon.IS_ENERGY_TIME) {
            val spec = BaseModel.energyTime.getTriggerSpec()
            return TaskFlowActionResult.defer(
                DeferredReason.TIME_WINDOW,
                message = "只收能量时间内保留阅读进度，窗口结束后执行",
                deferredUntil = TimeTriggerEvaluator.nextTriggerAt(
                    spec.copy(allowWindows = listOf(TimeWindow(0, 86_400)), blockWindows = spec.allowWindows),
                ),
            )
        }
        val identity = RpcDailyCircuit.captureIdentity()
        val store = requireNotNull(UserDataStoreManager.getInstance(identity.userId))
        val key = "forest_read_state"
        val state = store.get(key, String::class.java)?.let(::JSONObject) ?: JSONObject()
        val finished = store.get("forest_read_finished_books", String::class.java)?.let(::JSONObject) ?: JSONObject()
        fun save() {
            check(RpcDailyCircuit.isCurrent(identity)) { "森林阅读账号会话已变化" }
            store.put(key, state.toString(), requirePersistence = true)
        }
        try {
            val chapterReadMillis = TimeUnit.SECONDS.toMillis(30)
            val reading = state.optJSONObject("chapter")
            if (reading != null && reading.optString("phase") == "READING") {
                val readyAt = reading.getLong("started") + chapterReadMillis
                if (System.currentTimeMillis() < readyAt) {
                    return TaskFlowActionResult.defer(DeferredReason.TIME_WINDOW, "森林阅读等待时长", deferredUntil = readyAt)
                }
            }
            val client = ForestReadRpcCall(state.optString("token"))
            if (client.token.isBlank()) {
                client.token = client.login()
                state.put("token", client.token)
                save()
            }
            if (reading != null) {
                val bookId = state.getString("bookId")
                val chapterId = reading.getString("id")
                val next = reading.getString("nextId")
                require(next != chapterId) { "森林阅读章节游标未推进: $chapterId" }
                // 请求前推进游标；失败或中断也不重放这一章，更不靠补查把失败改判成功。
                if (next.isBlank() || next == "0" || next == "null") {
                    finished.put(bookId, state.optString("bookName"))
                    check(RpcDailyCircuit.isCurrent(identity)) { "森林阅读账号会话已变化" }
                    store.put("forest_read_finished_books", finished.toString(), requirePersistence = true)
                    state.remove("bookId")
                    state.remove("nextChapterId")
                } else state.put("nextChapterId", next)
                state.remove("chapter")
                save()
                if (reading.optString("phase") == "READING") {
                    client.report(bookId, chapterId,
                        TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis() - reading.getLong("started")))
                    Log.forest("无纸阅读[${reading.optString("name", chapterId)}] 阅读上报成功")
                    client.recent(bookId, chapterId, reading.optString("name"))
                } else {
                    Log.record("ForestRead", "无纸阅读章节 $chapterId 已尝试提交，不重复上报")
                }
            }
            // current 是阅读累计进度，不是森林到账；单章不增长不能推翻 updateWel 的成功结果。
            val progress = client.energy()
            state.put("token", client.token)
            val current = progress.getInt("current")
            val total = progress.getInt("total")
            require(current >= 0 && total > 0) { "森林阅读累计进度无效: $progress" }
            check(RpcDailyCircuit.isCurrent(identity)) { "森林阅读账号会话已变化" }
            Log.forest("无纸阅读累计进度 $current/$total，能量由服务端每日22时结算发放")
            if (current >= total) {
                Status.setFlagToday(StatusFlags.FLAG_ANTFOREST_READ_DONE)
                PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "forest_read_${identity.userId}")
                return TaskFlowActionResult.success()
            }
            // 结算周期不等于自然日，是否达限以本次服务端进度为准。
            Status.removeFlag(StatusFlags.FLAG_ANTFOREST_READ_DONE)

            var catalog = state.optJSONArray("catalog")
            var book: JSONObject?
            while (true) {
                val fromCache = catalog != null
                val currentCatalog = catalog ?: client.index()
                val freeBooks = linkedMapOf<String, JSONObject>()
                for (i in 0 until currentCatalog.length()) {
                    val resources = currentCatalog.getJSONObject(i).optJSONArray("block_resource") ?: continue
                    for (j in 0 until resources.length()) {
                        val candidate = resources.getJSONObject(j)
                        val id = candidate.optString("book_id")
                        if (id.isNotBlank() && candidate.optString("price").toBigDecimalOrNull()?.signum() == 0 && !finished.has(id)) {
                            freeBooks[id] = candidate
                        }
                    }
                }
                if (!fromCache) {
                    // index() 已校验 code=2000；只保存已解析的非空首页。
                    if (currentCatalog.length() > 0) state.put("catalog", currentCatalog) else state.remove("catalog")
                    save()
                }
                book = freeBooks[state.optString("bookId")] ?: freeBooks.values.firstOrNull()
                if (book != null || !fromCache) break
                catalog = null
            }
            if (book == null) {
                Log.record("ForestRead", "无纸阅读当前没有未读免费书籍")
                PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "forest_read_${identity.userId}")
                return TaskFlowActionResult.success(progressChanged = false)
            }
            val bookId = book.getString("book_id")
            if (state.optString("bookId") != bookId) state.remove("nextChapterId")
            state.put("bookId", bookId).put("bookName", book.optString("name", bookId))
            val chapter = client.chapter(bookId, state.optString("nextChapterId"))
            state.put("token", client.token)
            val chapterId = chapter.getString("id")
            require(chapterId.isNotBlank() && chapter.has("next_id")) { "森林阅读章节结构不完整: $chapter" }
            val started = System.currentTimeMillis()
            val readyAt = started + chapterReadMillis
            state.put("chapter", JSONObject().put("id", chapterId).put("name", chapter.optString("name"))
                .put("nextId", if (chapter.isNull("next_id")) "" else chapter.getString("next_id"))
                .put("started", started).put("phase", "READING"))
            save()
            return TaskFlowActionResult.defer(DeferredReason.TIME_WINDOW, "森林阅读等待时长", deferredUntil = readyAt)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException ||
                Thread.currentThread().isInterrupted || ApplicationHookConstants.isOffline() || !RpcDailyCircuit.isCurrent(identity)) throw t
            if (t is HttpRetryException && t.responseCode() == 401) state.remove("token")
            save()
            Log.printStackTrace("ForestRead", "无纸阅读失败，本次执行结束", t)
            PersistentScheduleRegistry.removeByDedupeKey(ApplicationHook.appContext, "forest_read_${identity.userId}")
            val type = if (t is IOException && t !is HttpRetryException) TaskRpcFailureType.RETRYABLE_RPC
            else TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
            return TaskFlowActionResult.failure(type, message = t.message.orEmpty())
        }
    }
}
