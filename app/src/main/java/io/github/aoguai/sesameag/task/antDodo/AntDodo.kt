package io.github.aoguai.sesameag.task.antDodo


import io.github.aoguai.sesameag.task.antFarm.AntFarmRpcCall

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject
import io.github.aoguai.sesameag.entity.friend.FriendCapabilityState
import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleDefaults
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleKind
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleRegistry
import io.github.aoguai.sesameag.hook.keepalive.PersistentScheduleState
import io.github.aoguai.sesameag.hook.keepalive.UnifiedScheduler
import io.github.aoguai.sesameag.model.BaseModel
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskCommon
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.TaskStatus
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowSnapshot
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectNeed
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenishResult
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenisher
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.maps.UserMap
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.TaskBlacklist
import io.github.aoguai.sesameag.util.UserDataStoreManager
import io.github.aoguai.sesameag.util.SerialTaskQueue
import io.github.aoguai.sesameag.util.friend.FriendCapabilityRecorder

class AntDodo : ModelTask() {
    private data class CollectToFriendResult(
        val progressed: Boolean,
        val remainingCount: Int?,
    ) {
        val completed: Boolean
            get() = remainingCount == 0
    }

    private var collectToFriend: BooleanModelField? = null
    private var collectToFriendType: ChoiceModelField? = null
    private var collectToFriendList: FriendSelectionModelField? = null
    private var sendFriendCard: FriendSelectionModelField? = null
    private var useProp: BooleanModelField? = null
    private var usePropCollectTimes7Days: BooleanModelField? = null
    private var usePropCollectHistoryAnimal7Days: BooleanModelField? = null
    private var usePropCollectToFriendTimes7Days: BooleanModelField? = null
    private var autoGenerateBook: BooleanModelField? = null
    private var scratchCard: BooleanModelField? = null
    private val loggedTaskProgressHints = LinkedHashSet<String>()
    private var taskListRefreshNeeded = false
    private val taskWorkflowQueue = SerialTaskQueue()

    override fun getName(): String = "神奇物种"

    override fun getGroup(): ModelGroup = ModelGroup.DODO

    override fun getIcon(): String = "AntDodo.png"

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(
            BooleanModelField("collectToFriend", "帮抽卡 | 开启", false).withDesc(
                "按下方名单规则使用帮抽机会，为好友抽取神奇物种卡。"
            ).also { collectToFriend = it }
        )
        modelFields.addField(
            ChoiceModelField(
                "collectToFriendType",
                "帮抽卡 | 动作",
                CollectToFriendType.COLLECT,
                CollectToFriendType.nickNames
            ).withDesc("可只帮选中的好友抽卡，也可跳过选中的好友、为其他好友抽卡。").also {
                collectToFriendType = it
            }
        )
        modelFields.addField(
            FriendSelectionModelField(
                "collectToFriendList",
                "帮抽卡 | 好友列表"
            ).withDesc("选择要帮抽或跳过的好友。若选的是排除模式，留空将不排除任何好友。").also { collectToFriendList = it }
        )
        modelFields.addField(
            FriendSelectionModelField(
                "sendFriendCard",
                "赠送卡片 | 好友列表"
            ).withDesc("将当前图鉴的重复卡送给名单中的一位可接收好友，每种至少留一张。未领奖的幸运组合所需卡片暂不赠送。留空不送。").also {
                sendFriendCard = it
            }
        )
        modelFields.addField(
            BooleanModelField("useProp", "道具 | 使用全部", false).withDesc(
                "自动消耗所有支持的物种道具，包括下方未单独开启的类型。只想用部分道具时请关闭此项。"
            ).also { useProp = it }
        )
        modelFields.addField(
            BooleanModelField("usePropCollectTimes7Days", "道具 | 抽卡道具", false).withDesc(
                "消耗抽卡道具增加抽卡机会。已开启“使用全部”时，无需单独勾选。"
            ).also { usePropCollectTimes7Days = it }
        )
        modelFields.addField(
            BooleanModelField("usePropCollectHistoryAnimal7Days", "道具 | 抽历史卡道具", false).withDesc(
                "使用抽历史卡道具获取往期卡片。已开启“使用全部”时，即使关闭此项也会使用。"
            ).also { usePropCollectHistoryAnimal7Days = it }
        )
        modelFields.addField(
            BooleanModelField("usePropCollectToFriendTimes7Days", "道具 | 抽好友卡道具", false).withDesc(
                "使用抽好友卡道具。已开启“使用全部”时，即使关闭此项也会使用。"
            ).also { usePropCollectToFriendTimes7Days = it }
        )
        modelFields.addField(
            BooleanModelField("scratchCard", "自动刮卡", false).withDesc(
                "刮开可刮的卡片领取奖励。赠送、交换或合成卡片前也会检查刮卡状态。"
            ).also { scratchCard = it }
        )
        modelFields.addField(
            BooleanModelField("autoGenerateBook", "图鉴勋章 | 自动合成", false).withDesc(
                "图鉴集齐后自动合成对应勋章。希望手动选择合成时机时请关闭。"
            ).also { autoGenerateBook = it }
        )
        return modelFields
    }

    override fun check(): Boolean {
        return when {
            TaskCommon.IS_ENERGY_TIME -> {
                Log.dodo("⏸ 当前为只收能量时间【${BaseModel.energyTime.value}】，停止执行${getName()}任务！")
                false
            }
            TaskCommon.IS_MODULE_SLEEP_TIME -> {
                Log.dodo("💤 模块休眠时间【${BaseModel.modelSleepTime.value}】停止执行${getName()}任务！")
                false
            }
            else -> true
        }
    }

    override fun runJava(): Unit = taskWorkflowQueue.execute {
        try {
            Log.dodo("执行开始-${getName()}")
            loggedTaskProgressHints.clear()
            val executionState = TaskFlowExecutionState()
            taskListRefreshNeeded = false
            receiveTaskAward(executionState)
            val newCards = mutableListOf<JSONObject>()
            collect(newCards)
            val home = try {
                val response = JSONObject(AntDodoRpcCall.homePage())
                if (ResChecker.checkRes(TAG, response)) response.optJSONObject("data") else null
            } catch (t: Throwable) {
                if (t is CancellationException || t is InterruptedException) throw t
                Log.printStackTrace(TAG, "神奇物种卡片查询失败：", t)
                null
            }
            val slots = home?.let { observeCollection(it) }
            if (home != null && slots == null) {
                Log.error(TAG, "幸运组合卡位数据不完整，保留目标卡片")
                TaskExecutionReport.current()?.recordException()
            }
            if (scratchCard?.value == true) {
                val collections = home?.optJSONArray("curCollection")
                for (i in 0 until (collections?.length() ?: 0)) {
                    collections?.optJSONObject(i)?.let { newCards.add(it) }
                }
                scratchNewCards(newCards)
            }
            if (collectToFriend?.value == true) {
                if (hasPendingCollectToFriendSchedule()) {
                    Log.dodo("神奇物种帮抽卡已有有效持久调度，跳过常规重复查询")
                } else {
                    var friendCollectPasses = 0
                    while (friendCollectPasses < 2) {
                        if (!collectToFriend(slots).progressed) {
                            break
                        }
                        friendCollectPasses++
                    }
                }
            }
            if (home != null && slots != null) sendAntDodoCard(home, slots)
            propList()
            if (autoGenerateBook?.value == true) {
                autoGenerateBook(home)
            }
            // 成功互动后仅刷新任务，不用刷新标记反复执行道具与合成业务。
            if (taskListRefreshNeeded) receiveTaskAward(executionState)
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            if (!ApplicationHookConstants.isOffline()) TaskExecutionReport.current()?.recordException()
            Log.runtime(TAG, "start.run err:")
            Log.printStackTrace(TAG, t)
        } finally {
            Log.dodo("执行结束-${getName()}")
        }
    }

    private fun collect(newCards: MutableList<JSONObject>) {
        if (TaskBlacklist.isTaskInBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect")) return
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTDODO_DAILY_COLLECT_DONE)) {
            Log.dodo("神奇物种卡片今日已收集，跳过重复查询")
            return
        }
        try {
            val response = AntDodoRpcCall.queryAnimalStatus()
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "queryAnimalStatus返回空")
                return
            }
            val jo = JSONObject(response)
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                if (data.getBoolean("collect")) {
                    Status.setFlagToday(StatusFlags.FLAG_ANTDODO_DAILY_COLLECT_DONE)
                    Log.dodo("神奇物种卡片今日收集完成！")
                } else {
                    if (collectAnimalCard(newCards)) {
                        confirmDailyCollectDone()
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent()
                TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
                TaskExecutionReport.current()?.recordException()
            }
            Log.runtime(TAG, "AntDodo Collect err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun confirmDailyCollectDone() {
        val response = AntDodoRpcCall.queryAnimalStatus()
        if (response.isNullOrEmpty()) {
            Log.runtime(TAG, "神奇物种卡片收集后queryAnimalStatus返回空")
            TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
            TaskExecutionReport.current()?.recordException()
            return
        }
        val result = JSONObject(response)
        if (!ResChecker.checkRes(TAG, result)) {
            Log.runtime(TAG, "神奇物种卡片收集后状态确认失败:${result.optString("resultDesc")}")
            TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
            TaskExecutionReport.current()?.recordException()
            return
        }
        val data = result.optJSONObject("data")
        if (data?.optBoolean("collect") == true) {
            Status.setFlagToday(StatusFlags.FLAG_ANTDODO_DAILY_COLLECT_DONE)
            Log.dodo("神奇物种卡片今日收集完成！")
        } else {
            Log.error(TAG, "每日抽卡结果未确认，已停止抽卡")
            TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
            TaskExecutionReport.current()?.recordException()
        }
    }

    private fun scratchNewCards(collections: List<JSONObject>) {
        if (scratchCard?.value != true) return
        val books = mutableMapOf<String, JSONArray>()
        // 抽卡回执和首页可能包含同一实例。先合并这一批，再为缺状态的图鉴各查一次。
        val grouped = collections.groupBy {
            val animal = it.optJSONObject("animal")
            animal?.optString("bookId") to animal?.optString("animalId")
        }
        for (group in grouped.values) {
            if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return
            val cards = linkedMapOf<String, JSONObject>()
            for (collection in group) {
                val list = collection.optJSONObject("collectDetail")?.optJSONArray("cardList") ?: continue
                for (i in 0 until list.length()) {
                    val card = list.optJSONObject(i) ?: continue
                    val id = card.optString("cardInstanceId")
                    if (id.isBlank()) continue
                    val old = cards[id]
                    if (old == null || old.opt("scratched") != true &&
                        (card.opt("scratched") == true || card.opt("scratchable") == false ||
                            card.opt("scratchable") == true && card.opt("scratched") == false)
                    ) cards[id] = card
                }
            }
            if (cards.isEmpty()) continue
            val merged = JSONObject().put("animal", group.last().optJSONObject("animal"))
                .put("collectDetail", JSONObject().put("cardList", JSONArray(cards.values)))
            scratchAnimalCards(merged, books)
        }
    }

    private fun scratchAnimalCards(
        collection: JSONObject,
        books: MutableMap<String, JSONArray> = mutableMapOf(),
    ): Boolean {
        if (scratchCard?.value != true) return true
        val attemptedKeys = linkedSetOf<String>()
        return try {
            val cards = collection.optJSONObject("collectDetail")?.optJSONArray("cardList") ?: JSONArray()
            val animal = collection.optJSONObject("animal") ?: return cards.length() == 0
            val animalId = animal.getString("animalId")
            val bookId = animal.getString("bookId")
            if (animalId.isBlank() || bookId.isBlank()) {
                Log.error(TAG, "神奇物种刮卡缺少动物或图鉴标识")
                return false
            }
            // 警告：原消费记录仅用于防重放，不能触发跨轮回查或恢复刮卡。
            val store = UserDataStoreManager.getCurrentInstance() ?: return false
            val pendingKey = "antDodoScratchPending"
            val rewards = store.getOrCreate<MutableMap<String, Int>>(pendingKey)
            val prefix = "$animalId:"
            val currentCards = (0 until cards.length()).mapNotNull { cards.optJSONObject(it) }
                .filterNot { rewards.containsKey(prefix + it.optString("cardInstanceId")) }
                .distinctBy { it.optString("cardInstanceId") }
            fun incomplete(card: JSONObject): Boolean =
                card.opt("scratched") != true && card.opt("scratchable") != false &&
                    (card.opt("scratchable") != true || card.opt("scratched") != false)

            val byInstance = if (currentCards.any { incomplete(it) && it.optString("cardInstanceId").isNotBlank() }) {
                val animals = books.getOrPut(bookId) {
                    try {
                        val refreshed = JSONObject(AntDodoRpcCall.queryBookInfo(bookId))
                        if (ResChecker.checkRes(TAG, "神奇物种新卡状态查询失败：", refreshed)) {
                            refreshed.optJSONObject("data")?.optJSONArray("animalForUserList") ?: JSONArray()
                        } else JSONArray()
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is InterruptedException) throw t
                        Log.printStackTrace(TAG, "神奇物种新卡状态查询异常：", t)
                        JSONArray()
                    }
                }
                if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return false
                val resolved = (0 until animals.length()).asSequence().mapNotNull { animals.optJSONObject(it) }
                    .firstOrNull { it.optJSONObject("animal")?.optString("animalId") == animalId }
                    ?.optJSONObject("collectDetail")?.optJSONArray("cardList")
                (0 until (resolved?.length() ?: 0)).mapNotNull { resolved?.optJSONObject(it) }
                    .associateBy { it.optString("cardInstanceId") }
            } else emptyMap()

            var allKnown = true
            val pending = currentCards.mapNotNull { original ->
                val id = original.optString("cardInstanceId")
                val card = if (incomplete(original)) byInstance[id] ?: original else original
                when {
                    card.opt("scratched") == true || card.opt("scratchable") == false -> null
                    id.isBlank() || incomplete(card) -> {
                        allKnown = false
                        null
                    }
                    else -> card
                }
            }
            if (!allKnown) Log.dodo("神奇物种🦕[保留状态不完整的卡片]#$animalId")
            if (pending.isEmpty()) return allKnown && rewards.keys.none { it.startsWith(prefix) }
            for (card in pending) {
                if (Thread.currentThread().isInterrupted) return false
                val instanceId = card.getString("cardInstanceId")
                val key = prefix + instanceId
                if (TaskBlacklist.isTaskInBlacklist(TASK_BLACKLIST_MODULE, "scratch:$key")) {
                    allKnown = false
                    continue
                }
                attemptedKeys.add(key)
                rewards[key] = -1
                store.put(pendingKey, rewards, requirePersistence = true)
                val result = JSONObject(AntDodoRpcCall.scratchCard(animalId, bookId, instanceId))
                if (!ResChecker.checkRes(TAG, "神奇物种刮卡失败：", result)) {
                    if (!ApplicationHookConstants.isOffline()) {
                        TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "scratch:$key", "神奇物种刮卡")
                        TaskExecutionReport.current()?.recordException()
                    }
                    if (result.opt("success") == false) {
                        rewards.remove(key)
                        store.put(pendingKey, rewards)
                    }
                    return false
                }
                val data = result.optJSONObject("data")
                val energy = (data?.opt("energyGram") as? Number)?.toInt() ?: -1
                if (data?.optBoolean("scratched") == true) {
                    card.put("scratched", true)
                    rewards.remove(key)
                    Log.dodo("神奇物种🦕[${animal.optString("name")}]已刮1张" +
                        if (energy >= 0) "，获得${energy}g能量" else "")
                } else {
                    rewards[key] = energy
                }
                store.put(pendingKey, rewards)
            }
            if (attemptedKeys.isEmpty()) return false
            if (rewards.keys.none { it.startsWith(prefix) }) return allKnown
            val refreshed = JSONObject(AntDodoRpcCall.queryBookInfo(bookId))
            if (!ResChecker.checkRes(TAG, "神奇物种刮卡状态查询失败：", refreshed)) {
                if (!ApplicationHookConstants.isOffline()) {
                    attemptedKeys.forEach { TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "scratch:$it", "神奇物种刮卡") }
                    TaskExecutionReport.current()?.recordException()
                }
                return false
            }
            val animals = refreshed.getJSONObject("data").getJSONArray("animalForUserList")
            val detail = (0 until animals.length()).mapNotNull { animals.optJSONObject(it) }
                .firstOrNull { it.optJSONObject("animal")?.optString("animalId") == animalId }
                ?.optJSONObject("collectDetail")
            val refreshedCards = detail?.optJSONArray("cardList")
            val scratchedIds = (0 until (refreshedCards?.length() ?: 0))
                .mapNotNull { refreshedCards?.optJSONObject(it) }
                .filter { it.optBoolean("scratched") }
                .map { it.optString("cardInstanceId") }.toSet()
            val confirmed = scratchedIds.map { prefix + it }.filter { it in attemptedKeys && rewards.containsKey(it) }
            if (confirmed.isNotEmpty()) {
                val energy = confirmed.map { rewards.getValue(it) }
                val rewardText = if (energy.all { it >= 0 }) "，获得${energy.sum()}g能量" else ""
                Log.dodo("神奇物种🦕[${animal.optString("name")}]已刮${confirmed.size}张$rewardText")
                confirmed.forEach { rewards.remove(it) }
                store.put(pendingKey, rewards)
            }
            if (detail == null || rewards.keys.any { it.startsWith(prefix) }) {
                Log.error(TAG, "神奇物种刮卡结果未确认，已停止刮卡：$animalId")
                attemptedKeys.filter { rewards.containsKey(it) }.forEach {
                    TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "scratch:$it", "神奇物种刮卡")
                }
                if (attemptedKeys.any { rewards.containsKey(it) }) TaskExecutionReport.current()?.recordException()
                return false
            }
            if (allKnown) collection.put("collectDetail", detail)
            allKnown
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent()
                attemptedKeys.forEach { TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "scratch:$it", "神奇物种刮卡") }
                TaskExecutionReport.current()?.recordException()
            }
            Log.printStackTrace(TAG, "神奇物种刮卡失败：", t)
            false
        }
    }

    /** 上次卡背刮奖观察快照，状态变化时才记日志 */
    private var lastScratchObservation: String? = null

    private fun observeCollection(data: JSONObject): List<JSONObject>? {
        val combination = data.optJSONObject("combination")
        if (!data.isNull("combination") && combination == null) return null
        val revealed = mutableListOf<JSONObject>()
        if (combination != null) {
            val slots = combination.optJSONArray("slotProgressList") ?: return null
            var nextReveal = Long.MAX_VALUE
            val now = System.currentTimeMillis()
            for (i in 0 until slots.length()) {
                val slot = slots.optJSONObject(i) ?: return null
                when (slot.opt("revealed")) {
                    true -> {
                        if (slot.isNull("animalId") || slot.optString("animalId").isBlank()) return null
                        revealed.add(slot)
                    }
                    false -> {
                        val time = slot.optLong("revealTime", 0L)
                        if (time > now && time < nextReveal) nextReveal = time
                    }
                    else -> return null
                }
            }
            val claimed = combination.opt("claimed") == true
            val status = when {
                claimed -> "已领取"
                combination.opt("canClaim") == true -> "可领取"
                else -> "未确认可领取"
            }
            val next = if (!claimed && nextReveal < Long.MAX_VALUE) {
                "，下一卡位约${(nextReveal - now + 59999) / 60000}分钟后公布"
            } else ""
            val targets = revealed.joinToString("、") { slot ->
                val name = slot.optString("animalName").ifBlank { slot.optString("animalId") }
                val state = when (slot.opt("satisfied")) {
                    true -> "已满足"
                    false -> "未满足"
                    else -> "待确认"
                }
                "$name(${slot.optString("quality")}，$state)"
            }
            logDodoTaskProgressOnce(
                "幸运组合[第${combination.optString("periodNo", "?")}期]已公开${revealed.size}/${slots.length()} $targets，$status$next",
            )
            if (claimed) revealed.clear()
        }
        try {
            val curCollection = data.optJSONArray("curCollection") ?: return revealed
            var scratchableCount = 0
            var unscratchedCount = 0
            var unscratchedEnergyGram = 0
            for (i in 0 until curCollection.length()) {
                val cardList = curCollection.optJSONObject(i)
                    ?.optJSONObject("collectDetail")
                    ?.optJSONArray("cardList") ?: continue
                for (j in 0 until cardList.length()) {
                    val card = cardList.optJSONObject(j) ?: continue
                    if (!card.optBoolean("scratchable", false)) {
                        continue
                    }
                    scratchableCount++
                    if (!card.optBoolean("scratched", false)) {
                        unscratchedCount++
                        unscratchedEnergyGram += card.optInt("energyGram", 0)
                    }
                }
            }
            if (scratchableCount == 0) return revealed
            val snapshot = "可刮$scratchableCount 张，未刮$unscratchedCount 张，未刮累计${unscratchedEnergyGram}g"
            if (snapshot == lastScratchObservation) return revealed
            lastScratchObservation = snapshot
            Log.dodo("神奇物种（卡背刮奖）：$snapshot")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
        return revealed
    }

    private fun collectAnimalCard(newCards: MutableList<JSONObject>): Boolean {
        if (TaskBlacklist.isTaskInBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect")) return false
        return try {
            val homeResponse = AntDodoRpcCall.homePage()
            if (homeResponse.isNullOrEmpty()) {
                Log.runtime(TAG, "homePage返回空")
                return false
            }
            var jo = JSONObject(homeResponse)
            var attempted = false
            if (ResChecker.checkRes(TAG, jo)) {
                var data = jo.optJSONObject("data")
                val ja = data?.optJSONArray("limit")
                if (data == null || ja == null) {
                    Log.error(TAG, "神奇物种抽卡首页缺少data/limit")
                    return false
                }
                var index = -1
                for (i in 0 until ja.length()) {
                    val limit = ja.optJSONObject(i)
                    if (limit == null) {
                        Log.error(TAG, "神奇物种抽卡限额条目格式错误[index=$i]")
                        continue
                    }
                    jo = limit
                    if ("DAILY_COLLECT" == jo.optString("actionCode")) {
                        index = i
                        break
                    }
                }
                if (index >= 0) {
                    val leftFreeQuota = jo.opt("leftFreeQuota")?.toString()?.toIntOrNull()
                    if (leftFreeQuota == null || leftFreeQuota < 0) {
                        Log.error(TAG, "神奇物种抽卡缺少有效leftFreeQuota")
                        return false
                    }
                    if (leftFreeQuota == 0 &&
                        !Status.hasFlagToday(StatusFlags.FLAG_ANTDODO_CONSECUTIVE_COLLECT_DONE)
                    ) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTDODO_CONSECUTIVE_COLLECT_DONE)
                        taskListRefreshNeeded = true
                    }
                    for (j in 0 until leftFreeQuota) {
                        val collectResponse = AntDodoRpcCall.collect()
                        if (collectResponse.isNullOrEmpty()) {
                            Log.runtime(TAG, "collect返回空，本次失败，停止抽卡")
                            TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
                            TaskExecutionReport.current()?.recordException()
                            return false
                        }
                        jo = JSONObject(collectResponse)
                        if (ResChecker.checkRes(TAG, jo)) {
                            data = jo.optJSONObject("data")
                            if (data == null) {
                                Log.error(TAG, "神奇物种抽卡失败：响应缺少data")
                                TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
                                TaskExecutionReport.current()?.recordException()
                                return false
                            }
                            attempted = true
                            taskListRefreshNeeded = true
                            val animal = data.optJSONObject("animal")
                            val ecosystem = animal?.optString("ecosystem", "未知生态") ?: "未知生态"
                            val name = animal?.optString("name", "未知物种") ?: "未知物种"
                            Log.dodo("神奇物种🦕[$ecosystem]#$name")
                        if (scratchCard?.value == true) newCards.add(data)
                        } else {
                            Log.runtime(TAG, jo.getString("resultDesc"))
                            TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
                            TaskExecutionReport.current()?.recordException()
                            return false
                        }
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
            attempted
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            if (!ApplicationHookConstants.isOffline()) {
                TaskExecutionReport.current()?.ensureCurrent()
                TaskBlacklist.addToBlacklist(TASK_BLACKLIST_MODULE, "dailyCollect", "每日抽卡")
                TaskExecutionReport.current()?.recordException()
            }
            Log.runtime(TAG, "AntDodo CollectAnimalCard err:")
            Log.printStackTrace(TAG, t)
            false
        }
    }

    private fun receiveTaskAward(executionState: TaskFlowExecutionState = TaskFlowExecutionState()): TaskFlowRunResult? {
        return try {
            taskListRefreshNeeded = false
            TaskFlowEngine(DodoTaskFlowAdapter(), roundSleepMs = 425L, executionState = executionState).run()
        } catch (e: JSONException) {
            Log.error(TAG, "JSON解析错误: ${e.message}")
            Log.printStackTrace(TAG, e)
            null
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "AntDodo ReceiveTaskAward 错误:")
            Log.printStackTrace(TAG, t)
            null
        }
    }

    private fun buildTaskKey(sceneCode: String, taskType: String): String {
        return "$sceneCode|$taskType"
    }

    private inner class DodoTaskFlowAdapter : TaskFlowAdapter {
        override val moduleName: String = TASK_BLACKLIST_MODULE
        override val flowName: String = "神奇物种任务"

        override fun isFlowHandledToday(): Boolean = Status.hasFlagToday(StatusFlags.FLAG_ANTDODO_TASKS_DONE)

        override fun onAllTasksDone(snapshot: TaskFlowSnapshot) {
            Status.setFlagToday(StatusFlags.FLAG_ANTDODO_TASKS_DONE)
        }

        override fun shouldSkipByTodayState(item: TaskFlowItem): Boolean =
            item.type == "CONTINUOUS_COLLECT_TIMES_7" &&
                item.status in setOf(TaskStatus.TODO.name, "WAIT_COMPLETE") &&
                item.current != null && item.limit != null && item.current < item.limit &&
                Status.hasFlagToday(StatusFlags.FLAG_ANTDODO_CONSECUTIVE_COLLECT_DONE)

        override fun query(): JSONObject {
            val response = AntDodoRpcCall.taskList()
            if (response.isNullOrEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("resultDesc", "taskList返回空")
            }
            return JSONObject(response)
        }

        override fun isQuerySuccess(response: JSONObject): Boolean {
            return ResChecker.checkRes(TAG, response) &&
                response.optJSONObject("data")?.optJSONArray("taskGroupInfoList") != null
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val taskGroupInfoList = response.optJSONObject("data")?.optJSONArray("taskGroupInfoList")
                ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until taskGroupInfoList.length()) {
                val taskGroup = taskGroupInfoList.optJSONObject(i) ?: continue
                val taskInfoList = taskGroup.optJSONArray("taskInfoList") ?: continue
                for (j in 0 until taskInfoList.length()) {
                    val taskInfo = taskInfoList.optJSONObject(j) ?: continue
                    val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: continue
                    val bizInfo = parseDodoBizInfo(taskBaseInfo.opt("bizInfo"))
                    val taskType = taskBaseInfo.optString("taskType").trim()
                    if (taskType.isBlank()) {
                        continue
                    }
                    val taskTitle = bizInfo.optString("taskTitle", taskType).trim().ifBlank { taskType }
                    val sceneCode = taskBaseInfo.optString("sceneCode").trim()
                    val taskStatus = taskBaseInfo.optString("taskStatus").trim()
                    val awardCount = bizInfo.optString("awardCount", "1").trim().ifBlank { "1" }
                    val taskProgress = parseDodoTaskProgressInt(taskBaseInfo, "taskProgress")
                    val taskRequire = parseDodoTaskProgressInt(taskBaseInfo, "taskRequire")?.takeIf { it > 0 }
                    if (taskType == "CONTINUOUS_COLLECT_TIMES_7" &&
                        taskProgress != null && taskRequire != null && taskProgress < taskRequire &&
                        taskBaseInfo.optBoolean("curCycleFinished")
                    ) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTDODO_CONSECUTIVE_COLLECT_DONE)
                    }
                    val raw = JSONObject()
                        .put("taskGroupId", taskGroup.optString("taskGroupId"))
                        .put("taskInfo", taskInfo)
                        .put("taskBaseInfo", taskBaseInfo)
                        .put("bizInfo", bizInfo)
                        .put("taskKey", buildTaskKey(sceneCode, taskType))
                        .put("awardCount", awardCount)

                    items.add(
                        TaskFlowItem(
                            id = taskType,
                            title = taskTitle,
                            status = taskStatus,
                            type = taskType,
                            sceneCode = sceneCode,
                            actionType = taskBaseInfo.optString("actionType")
                                .ifBlank { bizInfo.optString("actionType") },
                            blacklistKeys = listOf(taskType, taskTitle).filter { it.isNotBlank() },
                            raw = raw,
                            progress = "award=$awardCount progress=${taskProgress ?: 0}/${taskRequire ?: 0}",
                            current = taskProgress,
                            limit = taskRequire
                        )
                    )
                }
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            if (item.type == "CONTINUOUS_COLLECT_TIMES_7" &&
                item.status in setOf(TaskStatus.TODO.name, "WAIT_COMPLETE")
            ) {
                return mapConsecutiveCollectPhase(item)
            }
            return when (item.status) {
                TaskStatus.FINISHED.name,
                "COMPLETE",
                "WAIT_RECEIVE",
                "TO_RECEIVE" -> TaskFlowPhase.REWARD_READY

                TaskStatus.TODO.name,
                "WAIT_COMPLETE" -> if (item.type in BUSINESS_DRIVEN_TASK_TYPES) {
                    TaskFlowPhase.BUSINESS_ACTION
                } else {
                    TaskFlowPhase.READY_TO_COMPLETE
                }

                TaskStatus.RECEIVED.name,
                "HAS_RECEIVED",
                "DONE",
                "COMPLETED" -> TaskFlowPhase.TERMINAL

                else -> TaskFlowPhase.UNKNOWN
            }
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val response = AntDodoRpcCall.receiveTaskAward(item.sceneCode, item.type)
            if (response.isNullOrEmpty()) {
                return emptyActionResponse("AntDodoRpcCall.receiveTaskAward", item, "receiveTaskAward")
            }
            val result = JSONObject(response)
            if (isDodoTaskRpcSuccess(result)) {
                val awardCount = item.raw?.optString("awardCount", "1") ?: "1"
                Log.dodo("任务奖励🎖️[${item.title}]#${awardCount}个")
                return TaskFlowActionResult.success(progressChanged = false)
            }
            return dodoActionFailureResult(
                response = result,
                rpc = "AntDodoRpcCall.receiveTaskAward",
                detail = dodoActionDetail(item, "receiveTaskAward")
            )
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            val raw = item.raw ?: return missingRawResult(item, "finishTask")
            val taskBaseInfo = raw.optJSONObject("taskBaseInfo") ?: return missingRawResult(item, "finishTask")
            val decision = GameCenterPlayRpcCall.resolveTaskAction(
                taskBaseInfo, raw.optJSONObject("bizInfo"), directFinishSupported = true,
            )
            when (decision.action) {
                GameCenterPlayRpcCall.TaskAction.DURATION_ONLY -> {
                    val contract = decision.contract ?: return missingRawResult(item, "playDuration")
                    val duration = GameCenterPlayRpcCall.advanceDuration(
                        "dodo_game:${item.sceneCode}:${item.id}:${item.progress}", contract,
                    )
                    if (!duration.success || duration.deferredReason != null) return duration
                }
                GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT -> {
                    val game = decision.mappedTask ?: return missingRawResult(item, "externalGame")
                    return runBlocking {
                        NonDurationGameTask.advance(game, item.raw,
                            detail = dodoActionDetail(item, "externalGame"), logger = Log::dodo)
                    }
                }
                GameCenterPlayRpcCall.TaskAction.DEFERRED -> return TaskFlowActionResult.defer(
                    DeferredReason.PREREQUISITE_PENDING, decision.reason,
                    detail = dodoActionDetail(item, "finishTask"),
                )
                else -> Unit
            }
            val response = AntDodoRpcCall.finishTask(item.sceneCode, item.type)
            if (response.isNullOrEmpty()) {
                return emptyActionResponse("AntDodoRpcCall.finishTask", item, "finishTask")
            }
            val result = JSONObject(response)
            if (isDodoTaskRpcSuccess(result)) {
                Log.dodo("物种任务🧾️[${item.title}]已提交，等待任务列表确认")
                return TaskFlowActionResult.success(progressChanged = false)
            }
            val failure = dodoActionFailureResult(
                response = result,
                rpc = "AntDodoRpcCall.finishTask",
                detail = dodoActionDetail(item, "finishTask")
            )
            return failure
        }

        override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String {
            val taskKey = buildTaskKey(item.sceneCode, item.type)
            return when (action) {
                TaskFlowAction.RECEIVE -> "receive:$taskKey"
                TaskFlowAction.COMPLETE -> "complete:$taskKey"
                else -> super<TaskFlowAdapter>.actionKey(item, action)
            }
        }

        override fun logInfo(message: String) {
            Log.dodo(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun emptyActionResponse(
            rpc: String,
            item: TaskFlowItem,
            phase: String
        ): TaskFlowActionResult {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "${phase}返回空",
                rpc = rpc,
                detail = dodoActionDetail(item, phase),
                stopCurrentRound = true
            )
        }

        private fun missingRawResult(item: TaskFlowItem, phase: String): TaskFlowActionResult {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "缺少任务原始数据",
                rpc = "DodoTaskFlowAdapter.$phase",
                detail = dodoActionDetail(item, phase)
            )
        }
    }

    private fun dodoActionFailureResult(
        response: JSONObject,
        rpc: String,
        detail: String
    ): TaskFlowActionResult {
        val code = extractDodoTaskFailureCode(response)
        val message = extractDodoTaskFailureMessage(response)
        return TaskFlowActionResult.failure(
            failureType = classifyDodoTaskFailure(response),
            code = code,
            message = message,
            rpc = rpc,
            raw = response.toString(),
            detail = detail
        )
    }

    private fun dodoActionDetail(item: TaskFlowItem, phase: String): String {
        return "taskType=${item.type} sceneCode=${item.sceneCode} action=$phase"
    }

    private fun parseDodoBizInfo(rawBizInfo: Any?): JSONObject {
        return when (rawBizInfo) {
            is JSONObject -> rawBizInfo
            is String -> rawBizInfo.takeIf { it.isNotBlank() }?.let {
                runCatching { JSONObject(it) }.getOrElse { JSONObject() }
            } ?: JSONObject()
            else -> JSONObject()
        }
    }

    private fun isDodoTaskRpcSuccess(response: JSONObject): Boolean {
        return response.optBoolean("success") ||
            response.optBoolean("isSuccess") ||
            response.optString("code") == "100000000" ||
            response.optString("resultCode").equals("SUCCESS", ignoreCase = true)
    }

    private fun classifyDodoTaskFailure(response: JSONObject): TaskRpcFailureType {
        val code = extractDodoTaskFailureCode(response)
        return when {
            code in setOf("400000030", "400000012") -> TaskRpcFailureType.TERMINAL_DONE
            code == "CAMP_TRIGGER_ERROR" -> TaskRpcFailureType.BUSINESS_LIMIT
            code == "400000040" -> TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
            code in setOf("20020012", "TASK_ID_INVALID", "ILLEGAL_ARGUMENT", "PROMISE_TEMPLATE_NOT_EXIST") ->
                TaskRpcFailureType.NON_RETRYABLE_INVALID
            code in setOf("3000", "REMOTE_INVOKE_EXCEPTION", "OP_REPEAT_CHECK") ||
                isDodoFailureMarkedRetryable(response) -> TaskRpcFailureType.RETRYABLE_RPC
            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
        }
    }

    private fun extractDodoTaskFailureCode(response: JSONObject): String {
        val code = response.optString("code")
            .ifBlank { response.optString("errorCode") }
            .ifBlank { response.optString("resultCode") }
        return code
    }

    private fun extractDodoTaskFailureMessage(response: JSONObject): String {
        return response.optString("desc")
            .ifBlank { response.optString("errorMsg") }
            .ifBlank { response.optString("resultDesc") }
            .ifBlank { response.optString("memo") }
            .ifBlank { "未返回错误信息" }
    }

    private fun isDodoFailureMarkedRetryable(response: JSONObject): Boolean {
        return listOf("retryable", "retriable", "canRetry").any { key ->
            response.has(key) && response.optBoolean(key, false)
        }
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean {
        return keywords.any { keyword -> text.contains(keyword, ignoreCase = true) }
    }

    private fun parseDodoTaskProgressInt(source: JSONObject, key: String): Int? {
        val value = source.opt(key)
        return when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
    }

    private fun mapConsecutiveCollectPhase(item: TaskFlowItem): TaskFlowPhase {
        val current = item.current ?: 0
        val limit = item.limit
        val curCycleFinished = item.raw?.optJSONObject("taskInfo")?.optJSONObject("taskBaseInfo")?.optBoolean("curCycleFinished") == true
        val progressMessage = when {
            limit == null -> "缺少有效进度[${item.progress}]，等待服务端刷新"
            current < limit && curCycleFinished -> "今日已完成，连续进度[$current/$limit]，等待后续天数推进"
            current < limit -> "今日未完成，连续进度[$current/$limit]，等待主动抽卡推进"
            else -> "进度已满[$current/$limit]，等待服务端刷新为可领奖状态"
        }
        logDodoTaskProgressOnce("物种任务🧾️[${item.title}]$progressMessage，不调用finishTask")
        return TaskFlowPhase.BUSINESS_ACTION
    }

    private fun logDodoTaskProgressOnce(message: String) {
        if (loggedTaskProgressHints.add(message)) {
            Log.dodo(message)
        }
    }

    private fun propList(allowReplenish: Boolean = true) {
        val newCards = mutableListOf<JSONObject>()
        try {
            th@ while (!Thread.currentThread().isInterrupted) {
                val response = AntDodoRpcCall.propList()
                if (response.isNullOrEmpty()) {
                    Log.runtime(TAG, "propList返回空")
                    break@th
                }
                val jo = JSONObject(response)
                if (ResChecker.checkRes(TAG, jo)) {
                    val propList = jo.getJSONObject("data").optJSONArray("propList")
                    if (propList == null || propList.length() == 0) {
                        if (replenishDodoPropIfMissing(
                                allowReplenish = allowReplenish,
                                historyMissing = true,
                                friendMissing = true
                            )
                        ) {
                            break@th
                        }
                        Log.dodo("神奇物种道具跳过：未找到可使用的道具")
                        break@th
                    }
                    var hasHistoryProp = false
                    var hasFriendProp = false
                    for (i in 0 until propList.length()) {
                        val prop = propList.getJSONObject(i)
                        val propType = prop.optString("propType")
                        val propName = prop.optJSONObject("propConfig")?.optString("propName")
                            ?.takeIf { it.isNotBlank() } ?: propType
                        val propKind = resolvePropKind(propType)
                        val propIdList = prop.optJSONArray("propIdList")
                        val holdsNum = prop.optInt("holdsNum", propIdList?.length() ?: 0)
                        val hasUsablePropId = propIdList != null && propIdList.length() > 0
                        if (propKind == DodoPropKind.HISTORY_CARD && holdsNum > 0 && hasUsablePropId) {
                            hasHistoryProp = true
                        }
                        if (propKind == DodoPropKind.FRIEND_CARD && holdsNum > 0 && hasUsablePropId) {
                            hasFriendProp = true
                        }
                        if (!isUsePropType(propType)) {
                            Log.dodo("神奇物种道具跳过[$propName]：配置未开启")
                            continue
                        }
                        if (propIdList == null || propIdList.length() == 0) {
                            Log.runtime(TAG, "神奇物种道具[$propName]缺少propIdList")
                            continue
                        }
                        val propId = propIdList.getString(0)
                        val consumeTargetResult = resolvePropConsumeTarget(propType)
                        val consumeTarget = consumeTargetResult?.target
                        if (isUniversalCardProp(propType)) {
                            if (consumeTargetResult == null || !consumeTargetResult.querySucceeded) {
                                Log.dodo("神奇物种道具跳过[$propName]：目标卡查询失败")
                                continue
                            }
                            if (consumeTarget == null) {
                                Log.dodo("神奇物种道具跳过[$propName]：未找到可兑换的目标卡片")
                                continue
                            }
                        }
                        val consumeResponse = AntDodoRpcCall.consumeProp(propId, propType, consumeTarget?.animalId)
                        if (consumeResponse.isNullOrEmpty()) {
                            Log.runtime(TAG, "consumeProp返回空")
                            continue
                        }
                        val joConsume = JSONObject(consumeResponse)
                        if (!ResChecker.checkRes(TAG, joConsume)) {
                            Log.dodo("神奇物种道具使用失败[$propName]：${joConsume.optString("resultDesc", "未知错误")}")
                            Log.runtime(joConsume.toString())
                            continue
                        }
                        val useResult = joConsume.optJSONObject("data")?.optJSONObject("useResult")
                        val animal = useResult?.optJSONObject("animal")
                        if (animal != null) {
                            val ecosystem = animal.optString("ecosystem")
                            val name = animal.optString("name")
                            Log.dodo("使用道具🎭[$propName]#${formatAnimalDisplayName(ecosystem, name)}")
                        } else {
                            Log.dodo("使用道具🎭[$propName]")
                        }
                    if (useResult != null && scratchCard?.value == true) newCards.add(useResult)
                        logPropRefreshState(propType, propName, consumeTarget, animal)
                        continue@th
                    }
                    if (replenishDodoPropIfMissing(
                            allowReplenish = allowReplenish,
                            historyMissing = !hasHistoryProp,
                            friendMissing = !hasFriendProp
                        )
                    ) {
                        break@th
                    }
                }
                break
            }
        } catch (th: Throwable) {
            if (th is CancellationException || th is InterruptedException) throw th
            Log.runtime(TAG, "AntDodo PropList err:")
            Log.printStackTrace(TAG, th)
        }
        scratchNewCards(newCards)
    }

    private fun replenishDodoPropIfMissing(
        allowReplenish: Boolean,
        historyMissing: Boolean,
        friendMissing: Boolean
    ): Boolean {
        if (!allowReplenish) {
            return false
        }
        var exchanged = false
        if (historyMissing && isUsePropType("COLLECT_HISTORY_ANIMAL_7_DAYS")) {
            val result = ExchangeReplenisher.replenish(
                need = ExchangeEffectNeed.DODO_HISTORY_CARD,
                reason = "神奇物种抽历史卡机会不足",
                maxCount = 1
            ) {
                AntDodoRpcCall.propList()
            }
            exchanged = exchanged || result == ExchangeReplenishResult.EXCHANGED
        }
        if (friendMissing && isUsePropType("COLLECT_TO_FRIEND_TIMES_7_DAYS")) {
            val result = ExchangeReplenisher.replenish(
                need = ExchangeEffectNeed.DODO_FRIEND_CARD,
                reason = "神奇物种抽好友卡机会不足",
                maxCount = 1
            ) {
                AntDodoRpcCall.propList()
            }
            exchanged = exchanged || result == ExchangeReplenishResult.EXCHANGED
        }
        if (exchanged) {
            Log.dodo("神奇物种道具已触发缺货补兑，重新查询道具列表")
            propList(allowReplenish = false)
        }
        return exchanged
    }

    private fun isUsePropType(propType: String): Boolean {
        var usePropType = useProp?.value ?: false
        usePropType = when (resolvePropKind(propType)) {
            DodoPropKind.CURRENT_BOOK_DRAW,
            DodoPropKind.UNIVERSAL_CARD -> usePropType || (usePropCollectTimes7Days?.value ?: false)
            DodoPropKind.HISTORY_CARD -> usePropType || (usePropCollectHistoryAnimal7Days?.value ?: false)
            DodoPropKind.FRIEND_CARD -> usePropType || (usePropCollectToFriendTimes7Days?.value ?: false)
            DodoPropKind.OTHER -> usePropType
        }
        return usePropType
    }

    private fun isUniversalCardProp(propType: String): Boolean {
        return resolvePropKind(propType) == DodoPropKind.UNIVERSAL_CARD
    }

    private fun resolvePropKind(propType: String): DodoPropKind {
        return when (propType) {
            "COLLECT_TIMES_7_DAYS" -> DodoPropKind.CURRENT_BOOK_DRAW
            "UNIVERSAL_CARD_7_DAYS" -> DodoPropKind.UNIVERSAL_CARD
            "COLLECT_HISTORY_ANIMAL_7_DAYS" -> DodoPropKind.HISTORY_CARD
            "COLLECT_TO_FRIEND_TIMES_7_DAYS" -> DodoPropKind.FRIEND_CARD
            else -> DodoPropKind.OTHER
        }
    }

    private fun resolvePropConsumeTarget(propType: String): PropTargetQueryResult? {
        return when (resolvePropKind(propType)) {
            DodoPropKind.UNIVERSAL_CARD -> resolveUniversalCardTarget()
            else -> null
        }
    }

    private fun resolveUniversalCardTarget(): PropTargetQueryResult {
        return try {
            val response = AntDodoRpcCall.homePage()
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "万能卡目标查询homePage返回空")
                return PropTargetQueryResult(null, false)
            }
            val jo = JSONObject(response)
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.runtime(TAG, "万能卡目标查询homePage失败：${jo.optString("resultDesc")}")
                return PropTargetQueryResult(null, false)
            }
            val data = jo.getJSONObject("data")
            val animalBook = data.optJSONObject("animalBook")
            val currentBookId = animalBook?.optString("bookId").orEmpty()
            if (currentBookId.isBlank()) return PropTargetQueryResult(null, false)
            val slots = observeCollection(data) ?: return PropTargetQueryResult(null, false)
            if (animalBook?.optBoolean("stopAnimalCirculation") != true) {
                val result = queryBookUniversalCardTarget(currentBookId, slots)
                if (!result.querySucceeded || result.target != null) return result
            }
            queryHistoricalBookUniversalCardTarget(currentBookId, slots)
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "resolveUniversalCardTarget err:", t)
            PropTargetQueryResult(null, false)
        }
    }

    private fun queryHistoricalBookUniversalCardTarget(
        currentBookId: String,
        slots: List<JSONObject>,
    ): PropTargetQueryResult {
        return try {
            var hasMore: Boolean
            var pageStart = 0
            var queryFailed = false
            do {
                val response = AntDodoRpcCall.queryBookList(9, pageStart)
                if (response.isNullOrEmpty()) {
                    Log.runtime(TAG, "万能卡目标查询queryBookList返回空")
                    return PropTargetQueryResult(null, false)
                }
                val jo = JSONObject(response)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(TAG, "万能卡目标查询queryBookList失败：${jo.optString("resultDesc")}")
                    return PropTargetQueryResult(null, false)
                }
                val data = jo.getJSONObject("data")
                hasMore = data.optBoolean("hasMore")
                pageStart += 9
                val bookForUserList = data.optJSONArray("bookForUserList") ?: break
                for (i in 0 until bookForUserList.length()) {
                    val bookForUser = bookForUserList.optJSONObject(i) ?: continue
                    val animalBookResult = bookForUser.optJSONObject("animalBookResult")
                    if (animalBookResult?.optBoolean("stopAnimalCirculation") == true) {
                        continue
                    }
                    val bookId = animalBookResult?.optString("bookId").orEmpty()
                    if (bookId.isBlank() || bookId == currentBookId) continue
                    val targetResult = queryBookUniversalCardTarget(bookId, slots)
                    if (!targetResult.querySucceeded) {
                        queryFailed = true
                        continue
                    }
                    targetResult.target?.let { return PropTargetQueryResult(it, true) }
                }
            } while (hasMore && !Thread.currentThread().isInterrupted)
            if (queryFailed) {
                PropTargetQueryResult(null, false)
            } else {
                PropTargetQueryResult(null, true)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryHistoricalBookUniversalCardTarget err:", t)
            PropTargetQueryResult(null, false)
        }
    }

    private fun queryBookUniversalCardTarget(bookId: String, slots: List<JSONObject>): PropTargetQueryResult {
        val response = AntDodoRpcCall.queryBookInfo(bookId)
        if (response.isNullOrEmpty()) {
            Log.runtime(TAG, "万能卡目标查询queryBookInfo返回空，bookId=$bookId")
            return PropTargetQueryResult(null, false)
        }
        val jo = JSONObject(response)
        if (!ResChecker.checkRes(TAG, jo)) {
            Log.runtime(TAG, "万能卡目标查询queryBookInfo失败，bookId=$bookId：${jo.optString("resultDesc")}")
            return PropTargetQueryResult(null, false)
        }
        val data = jo.getJSONObject("data")
        val book = data.optJSONObject("animalBookResult") ?: return PropTargetQueryResult(null, false)
        if (book.optString("bookId") != bookId) return PropTargetQueryResult(null, false)
        if (book.optBoolean("stopAnimalCirculation")) return PropTargetQueryResult(null, true)
        val cards = data.optJSONArray("animalForUserList") ?: return PropTargetQueryResult(null, false)
        val skipConsume = data.opt("skipConsume") == true
        var missing: PropConsumeTarget? = null
        for (i in 0 until cards.length()) {
            val item = cards.optJSONObject(i) ?: continue
            val collectDetail = item.optJSONObject("collectDetail")
            val animal = item.optJSONObject("animal") ?: continue
            val animalId = animal.optString("animalId")
            if (animalId.isBlank() || animal.optString("bookId", bookId) != bookId) continue
            val slot = slots.firstOrNull { it.optString("animalId") == animalId }
            if (slot?.opt("satisfied") == true) continue
            val missingTarget = slot?.opt("satisfied") == false && !hasCurrentAnimalCard(collectDetail)
            if (!missingTarget && !isMissingCurrentAnimalCard(collectDetail, skipConsume)) continue
            val target = PropConsumeTarget(
                bookId = bookId,
                animalId = animalId,
                ecosystem = animal.optString("ecosystem"),
                name = animal.optString("name")
            )
            if (missingTarget) return PropTargetQueryResult(target, true)
            if (missing == null) missing = target
        }
        return PropTargetQueryResult(missing, true)
    }

    private fun hasCurrentAnimalCard(collectDetail: JSONObject?): Boolean {
        if (collectDetail == null) {
            return false
        }
        return collectDetail.optBoolean("collect") ||
            collectDetail.optInt("count", 0) > 0
    }

    private fun isMissingCurrentAnimalCard(collectDetail: JSONObject?, skipConsume: Boolean): Boolean {
        if (collectDetail?.optBoolean("hasGeneratedBookMedal") == true) {
            return false
        }
        if (!hasCurrentAnimalCard(collectDetail)) {
            return true
        }
        return !skipConsume && (collectDetail?.optInt("count", 0) ?: 1) < 2
    }

    private fun logPropRefreshState(
        propType: String,
        propName: String,
        consumeTarget: PropConsumeTarget?,
        usedAnimal: JSONObject?
    ) {
        val refreshParts = mutableListOf<String>()
        queryPropHoldNum(propType)?.let {
            refreshParts.add("剩余${it}张")
        }
        val verifyBookId = usedAnimal?.optString("bookId").orEmpty().ifBlank { consumeTarget?.bookId.orEmpty() }
        val verifyAnimalId = usedAnimal?.optString("animalId").orEmpty().ifBlank { consumeTarget?.animalId.orEmpty() }
        if (verifyBookId.isNotBlank() && verifyAnimalId.isNotBlank()) {
            when (queryAnimalCollectedState(verifyBookId, verifyAnimalId)) {
                true -> refreshParts.add("目标卡已入库")
                false -> refreshParts.add("目标卡状态未确认")
                null -> Log.runtime(TAG, "神奇物种道具刷新[$propName]：目标卡查询失败")
            }
        }
        if (refreshParts.isNotEmpty()) {
            Log.dodo("神奇物种道具刷新[$propName]：${refreshParts.joinToString("，")}")
        }
    }

    private fun queryPropHoldNum(propType: String): Int? {
        return try {
            val response = AntDodoRpcCall.propList()
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "道具刷新propList返回空")
                return null
            }
            val jo = JSONObject(response)
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.runtime(TAG, "道具刷新propList失败：${jo.optString("resultDesc")}")
                return null
            }
            val propList = jo.getJSONObject("data").optJSONArray("propList") ?: return 0
            var holdsNum = 0
            val targetKind = resolvePropKind(propType)
            for (i in 0 until propList.length()) {
                val prop = propList.optJSONObject(i) ?: continue
                val currentPropType = prop.optString("propType")
                when (targetKind) {
                    DodoPropKind.OTHER -> if (currentPropType != propType) {
                        continue
                    }
                    else -> if (resolvePropKind(currentPropType) != targetKind) {
                        continue
                    }
                }
                val propIdList = prop.optJSONArray("propIdList")
                holdsNum += prop.optInt("holdsNum", propIdList?.length() ?: 0)
            }
            holdsNum
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryPropHoldNum err:", t)
            null
        }
    }

    private fun queryAnimalCollectedState(bookId: String, animalId: String): Boolean? {
        return try {
            val response = AntDodoRpcCall.queryBookInfo(bookId)
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "目标卡刷新queryBookInfo返回空，bookId=$bookId")
                return null
            }
            val jo = JSONObject(response)
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.runtime(TAG, "目标卡刷新queryBookInfo失败，bookId=$bookId：${jo.optString("resultDesc")}")
                return null
            }
            val animalForUserList = jo.getJSONObject("data").optJSONArray("animalForUserList") ?: return null
            for (i in 0 until animalForUserList.length()) {
                val item = animalForUserList.optJSONObject(i) ?: continue
                val currentAnimalId = item.optJSONObject("animal")?.optString("animalId").orEmpty()
                if (currentAnimalId == animalId) {
                    return hasCurrentAnimalCard(item.optJSONObject("collectDetail"))
                }
            }
            false
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryAnimalCollectedState err:", t)
            null
        }
    }

    private fun formatAnimalDisplayName(ecosystem: String, name: String): String {
        return when {
            ecosystem.isBlank() && name.isBlank() -> "未知物种"
            ecosystem.isBlank() -> name
            name.isBlank() -> ecosystem
            else -> "$ecosystem-$name"
        }
    }

    private fun resolveSendFriendCardTarget(): String? {
        val configuredUsers = sendFriendCard?.resolvedIds() ?: emptySet()
        if (configuredUsers.isEmpty()) {
            return null
        }
        val availableFriends = queryDodoAvailableFriendIds()
        if (availableFriends.isEmpty()) {
            return null
        }
        for (safeUserId in configuredUsers.shuffled()) {
            if (FriendGuard.shouldSkipFriend(safeUserId, TAG, "神奇物种送卡")) {
                continue
            }
            if (availableFriends.contains(safeUserId)) {
                return safeUserId
            }
            Log.dodo("神奇物种送卡跳过[${UserMap.getMaskName(safeUserId) ?: "***"}]：不在当前可赠送好友列表")
        }
        return null
    }

    private fun queryDodoAvailableFriendIds(): Set<String> {
        return try {
            val response = AntDodoRpcCall.queryFriend()
            if (response.isNullOrEmpty()) {
                emptySet()
            } else {
                val jo = JSONObject(response)
                if (!ResChecker.checkRes(TAG, jo)) {
                    emptySet()
                } else {
                    val friendList = jo.getJSONObject("data").optJSONArray("friends") ?: return emptySet()
                    val availableFriends = LinkedHashSet<String>()
                    for (i in 0 until friendList.length()) {
                        val userId = friendList.optJSONObject(i)?.optString("userId").orEmpty()
                        if (userId.isNotBlank() && !FriendGuard.shouldSkipFriend(userId, TAG, "神奇物种好友校验")) {
                            availableFriends.add(userId)
                            FriendCapabilityRecorder.record(userId, "DODO", FriendCapabilityState.OPEN, "AntDodo.queryFriend")
                        }
                    }
                    availableFriends
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryDodoAvailableFriendIds err:", t)
            emptySet()
        }
    }

    private fun sendAntDodoCard(home: JSONObject, slots: List<JSONObject>) {
        val targetUser = resolveSendFriendCardTarget() ?: return
        try {
            val animalBook = home.optJSONObject("animalBook") ?: return
            if (animalBook.optBoolean("stopAnimalCirculation")) {
                return
            }
            val bookId = animalBook.optString("bookId")
            if (bookId.isBlank()) {
                return
            }
            val response = AntDodoRpcCall.queryBookInfo(bookId)
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "queryBookInfo返回空")
                return
            }
            val jo = JSONObject(response)
            if (ResChecker.checkRes(TAG, jo)) {
                val data = jo.getJSONObject("data")
                if (data.optJSONObject("animalBookResult")?.optString("bookId") != bookId) return
                val animalForUserList = data.optJSONArray("animalForUserList") ?: return
                val books = mutableMapOf(bookId to animalForUserList)
                for (i in 0 until animalForUserList.length()) {
                    val animalForUser = animalForUserList.getJSONObject(i)
                    val count = animalForUser.optJSONObject("collectDetail")?.optInt("count", 0) ?: 0
                    if (count <= 1) {
                        continue
                    }
                    val animal = animalForUser.getJSONObject("animal")
                    if (slots.any { it.optString("animalId") == animal.optString("animalId") }) continue
                    if (!scratchAnimalCards(animalForUser, books)) continue
                    for (j in 1 until count) {
                        sendCard(animal, targetUser)
                    }
                }
            } else {
                Log.runtime(TAG, jo.optString("resultDesc"))
            }
        } catch (th: Throwable) {
            Log.runtime(TAG, "AntDodo SendAntDodoCard err:")
            Log.printStackTrace(TAG, th)
        }
    }

    private fun sendCard(animal: JSONObject, targetUser: String) {
        try {
            if (FriendGuard.shouldSkipFriend(targetUser, TAG, "神奇物种送卡")) {
                return
            }
            val animalId = animal.getString("animalId")
            val ecosystem = animal.getString("ecosystem")
            val name = animal.getString("name")
            val socialResponse = AntDodoRpcCall.social(animalId, targetUser)
            if (socialResponse.isNullOrEmpty()) {
                Log.runtime(TAG, "social返回空")
                return
            }
            val jo = JSONObject(socialResponse)
            if (ResChecker.checkRes(TAG, jo)) {
                taskListRefreshNeeded = true
                Log.dodo("赠送卡片🦕[${UserMap.getMaskName(targetUser) ?: "***"}]#$ecosystem-$name")
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (th: Throwable) {
            Log.runtime(TAG, "AntDodo SendCard err:")
            Log.printStackTrace(TAG, th)
        }
    }

    private fun collectToFriend(
        slots: List<JSONObject>?,
        manageScheduledWakeup: Boolean = true,
    ): CollectToFriendResult {
        try {
            val queryResponse = AntDodoRpcCall.queryFriend()
            if (queryResponse.isNullOrEmpty()) {
                Log.runtime(TAG, "queryFriend返回空")
                return CollectToFriendResult(progressed = false, remainingCount = null)
            }
            var jo = JSONObject(queryResponse)
            if (ResChecker.checkRes(TAG, jo)) {
                var handled = false
                val friendData = jo.optJSONObject("data")
                val limitList = friendData?.optJSONObject("extend")?.optJSONArray("limit")
                if (limitList == null) {
                    Log.error(TAG, "神奇物种帮抽卡缺少限额列表")
                    return CollectToFriendResult(progressed = false, remainingCount = null)
                }
                var collectLimit: JSONObject? = null
                for (i in 0 until limitList.length()) {
                    val limit = limitList.optJSONObject(i)
                    if (limit == null) {
                        Log.error(TAG, "神奇物种帮抽卡限额条目格式错误[index=$i]")
                        continue
                    }
                    if (limit.optString("actionCode") == "COLLECT_TO_FRIEND") {
                        collectLimit = limit
                        break
                    }
                }
                val resolvedLimit = collectLimit
                if (resolvedLimit == null || !resolvedLimit.has("startTime") || !resolvedLimit.has("leftLimit")) {
                    Log.runtime(TAG, "神奇物种帮抽卡限额缺少COLLECT_TO_FRIEND.startTime/leftLimit")
                    return CollectToFriendResult(progressed = false, remainingCount = null)
                }
                val startTime = resolvedLimit.opt("startTime")?.toString()?.toLongOrNull()
                val leftLimit = resolvedLimit.opt("leftLimit")?.toString()?.toIntOrNull()
                if (startTime == null || startTime < 0 || leftLimit == null || leftLimit < 0) {
                    Log.error(TAG, "神奇物种帮抽卡限额无效")
                    return CollectToFriendResult(progressed = false, remainingCount = null)
                }
                var count: Int = leftLimit
                if (startTime > System.currentTimeMillis()) {
                    if (manageScheduledWakeup) {
                        registerCollectToFriendSchedule(startTime)
                    }
                    return CollectToFriendResult(progressed = false, remainingCount = count)
                }
                if (count <= 0) {
                    return CollectToFriendResult(progressed = false, remainingCount = 0)
                }
                val initialCount = count
                val friendList = friendData?.optJSONArray("friends")
                if (friendList == null) {
                    Log.error(TAG, "神奇物种帮抽卡缺少好友列表")
                    return CollectToFriendResult(progressed = false, remainingCount = null)
                }
                for (i in (0 until friendList.length()).shuffled()) {
                    if (count <= 0) break
                    val friend = friendList.optJSONObject(i)
                    val useId = friend?.optString("userId").orEmpty()
                    val dailyCollect = friend?.opt("dailyCollect")?.toString()?.toBooleanStrictOrNull()
                    if (friend == null || useId.isBlank() || dailyCollect == null) {
                        Log.error(TAG, "神奇物种帮抽卡好友条目缺少有效身份或状态[index=$i]")
                        continue
                    }
                    if (dailyCollect) {
                        continue
                    }
                    if (FriendGuard.shouldSkipFriend(useId, TAG, "神奇物种帮抽卡")) {
                        continue
                    }
                    var isCollectToFriend = collectToFriendList?.contains(useId) == true
                    if (collectToFriendType?.value == CollectToFriendType.DONT_COLLECT) {
                        isCollectToFriend = !isCollectToFriend
                    }
                    if (!isCollectToFriend) {
                        continue
                    }
                    val collectFriendResponse = AntDodoRpcCall.collect(useId)
                    if (collectFriendResponse.isNullOrEmpty()) {
                        Log.runtime(TAG, "collect(friend)返回空")
                        continue
                    }
                    jo = JSONObject(collectFriendResponse)
                    if (ResChecker.checkRes(TAG, jo)) {
                        taskListRefreshNeeded = true
                        val collectData = jo.optJSONObject("data")
                        if (collectData == null) {
                            Log.error(TAG, "神奇物种帮抽卡响应缺少data，保留后续回查")
                            return CollectToFriendResult(progressed = false, remainingCount = null)
                        }
                        val animal = collectData.optJSONObject("animal")
                        val ecosystem = animal?.optString("ecosystem", "未知生态") ?: "未知生态"
                        val name = animal?.optString("name", "未知物种") ?: "未知物种"
                        val userName = UserMap.getMaskName(useId) ?: "***"
                        Log.dodo("神奇物种🦕帮好友[$userName]抽卡[$ecosystem]#$name")
                        if (slots != null) handleFriendExchange(useId, collectData, slots)
                        val refreshedCount = queryCollectToFriendLeftLimit()
                        if (refreshedCount == null) {
                            Log.runtime(TAG, "神奇物种帮抽卡动作成功但未能确认剩余次数，停止当前链路")
                            return CollectToFriendResult(progressed = false, remainingCount = null)
                        }
                        if (refreshedCount >= count) {
                            Log.runtime(TAG, "神奇物种帮抽卡动作成功但剩余次数未推进#$refreshedCount")
                            return CollectToFriendResult(progressed = false, remainingCount = refreshedCount)
                        }
                        count = refreshedCount
                        handled = true
                    } else if (!ResChecker.isSilentFailure(jo)) {
                        val message = jo.optString("resultDesc").ifBlank {
                            jo.optString("desc", "帮好友抽卡失败")
                        }
                        Log.runtime(TAG, message)
                    }
                }
                val remainingCount = count
                when {
                    remainingCount == 0 -> Log.dodo("神奇物种🦕帮好友抽卡机会已全部使用")
                    remainingCount < initialCount -> Log.dodo("神奇物种帮抽卡剩余次数#$remainingCount")
                    handled -> Log.runtime(TAG, "神奇物种帮抽卡动作成功但剩余次数未推进#$remainingCount")
                    else -> Log.dodo("神奇物种帮抽卡仍有${remainingCount}次机会，但当前没有符合配置的好友")
                }
                return CollectToFriendResult(
                    progressed = handled && remainingCount < initialCount,
                    remainingCount = remainingCount,
                )
            } else if (!ResChecker.isSilentFailure(jo)) {
                val message = jo.optString("resultDesc").ifBlank {
                    jo.optString("desc", "查询神奇物种好友列表失败")
                }
                Log.runtime(TAG, message)
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "AntDodo CollectHelpFriend err:")
            Log.printStackTrace(TAG, t)
        }
        return CollectToFriendResult(progressed = false, remainingCount = null)
    }

    private fun queryCollectToFriendLeftLimit(): Int? {
        val response = AntDodoRpcCall.queryFriend()
        if (response.isNullOrEmpty()) {
            return null
        }
        val json = JSONObject(response)
        if (!ResChecker.checkRes(TAG, json)) {
            return null
        }
        val limitList = json.optJSONObject("data")?.optJSONObject("extend")?.optJSONArray("limit") ?: return null
        for (index in 0 until limitList.length()) {
            val limit = limitList.optJSONObject(index) ?: continue
            if (limit.optString("actionCode") == "COLLECT_TO_FRIEND") {
                val leftLimit = limit.opt("leftLimit")?.toString()?.toIntOrNull()
                if (leftLimit == null || leftLimit < 0) {
                    Log.error(TAG, "神奇物种帮抽卡回查缺少有效leftLimit")
                    return null
                }
                return leftLimit
            }
        }
        return null
    }

    private fun registerCollectToFriendSchedule(triggerAtMs: Long) {
        val context = ApplicationHook.appContext ?: return
        val ownerUserId =
            AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
                ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
                ?: return
        val sessionEpoch = AccountSessionCoordinator.currentSessionEpoch()
        val payload =
            JSONObject()
                .put("child_kind", PERSISTENT_CHILD_KIND)
                .put("child_id", COLLECT_TO_FRIEND_CHILD_ID)
                .put("owner_user_id", ownerUserId)
                .put("session_epoch", sessionEpoch)
        val schedule = UnifiedScheduler.schedulePersistentTrigger(
            context = context,
            name = "神奇物种子任务:帮好友抽卡",
            kind = PersistentScheduleKind.MODULE_CHILD,
            triggerAtMs = triggerAtMs,
            dedupeKey = collectToFriendDedupeKey(ownerUserId),
            payloadJson = payload.toString(),
            toleranceMs = PersistentScheduleDefaults.DEFAULT_TOLERANCE_MS,
            ownerUserId = ownerUserId,
            sessionEpoch = sessionEpoch,
        )
        if (schedule.state == PersistentScheduleState.SCHEDULED) {
            Log.dodo("神奇物种帮抽卡将在开放时间继续执行")
        } else {
            Log.runtime(TAG, "神奇物种帮抽卡持久调度注册失败:${schedule.lastError.orEmpty()}")
        }
    }

    internal fun triggerPersistentCollectToFriend(
        payloadJson: String,
        scheduleId: String,
        source: String,
    ): Boolean {
        val payload = runCatching { JSONObject(payloadJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val ownerUserId = payload.optString("owner_user_id").trim()
        val sessionEpoch = payload.optLong("session_epoch", 0L)
        Log.dodo(
            "神奇物种持久帮抽卡接管 state=QUEUED source=$source",
        )
        if (
            ownerUserId.isBlank() ||
            sessionEpoch <= 0L ||
            !AccountSessionCoordinator.isCurrentSession(ownerUserId, sessionEpoch)
        ) {
            Log.dodo("神奇物种持久帮抽卡会话已失效，跳过执行")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "dodo_invalid_session:$source",
            )
            return true
        }
        if (collectToFriend?.value != true) {
            Log.dodo("神奇物种持久帮抽卡触发时功能已关闭，跳过执行")
            PersistentScheduleRegistry.markFired(
                ApplicationHook.appContext,
                scheduleId,
                source = "dodo_disabled:$source",
            )
            return true
        }
        return executePersistentChild(
            scheduleId = scheduleId,
            ownerUserId = ownerUserId,
            sessionEpoch = sessionEpoch,
            source = "dodo_collect_to_friend:$source",
            workflowQueue = taskWorkflowQueue,
        ) {
            if (!isEnable() || collectToFriend?.value != true) {
                return@executePersistentChild TaskExecutionOutcome.SKIPPED
            }
            runInterruptible(Dispatchers.IO) {
                loggedTaskProgressHints.clear()
                val slots = try {
                    val home = JSONObject(AntDodoRpcCall.homePage())
                    if (ResChecker.checkRes(TAG, home)) home.optJSONObject("data")?.let { observeCollection(it) }
                    else null
                } catch (t: Throwable) {
                    if (t is CancellationException || t is InterruptedException) throw t
                    Log.printStackTrace(TAG, "神奇物种换卡前查询失败：", t)
                    null
                }
                val result = collectToFriend(slots, manageScheduledWakeup = false)
                val rewardResult = if (result.progressed || result.completed || taskListRefreshNeeded) {
                    // 次数已用尽时也补回查，覆盖抽卡成功后进程在领奖前退出的情况。
                    receiveTaskAward() ?: return@runInterruptible TaskExecutionOutcome.FAILED
                } else null
                when {
                    rewardResult?.interrupted == true -> TaskExecutionOutcome.CANCELLED
                    rewardResult != null && rewardResult.failureCount > 0 -> TaskExecutionOutcome.FAILED
                    !result.completed -> {
                        Log.error(TAG, "持久帮抽卡尚未完成 remaining=${result.remainingCount ?: "unknown"}")
                        TaskExecutionOutcome.FAILED
                    }
                    rewardResult?.deferredUntil != null -> TaskExecutionOutcome.DEFERRED
                    rewardResult?.completed == true -> TaskExecutionOutcome.SUCCESS
                    else -> TaskExecutionOutcome.SKIPPED
                }
            }
        }
    }

    private fun collectToFriendDedupeKey(ownerUserId: String): String = "dodo_child_$ownerUserId::$COLLECT_TO_FRIEND_CHILD_ID"

    private fun hasPendingCollectToFriendSchedule(): Boolean {
        val ownerUserId =
            AccountSessionCoordinator.currentUserId()?.takeIf { it.isNotBlank() }
                ?: UserMap.currentUid?.takeIf { it.isNotBlank() }
                ?: return false
        val sessionEpoch = AccountSessionCoordinator.currentSessionEpoch()
        if (sessionEpoch <= 0L) {
            return false
        }
        val dedupeKey = collectToFriendDedupeKey(ownerUserId)
        val now = System.currentTimeMillis()
        return PersistentScheduleRegistry.list().any { schedule ->
            schedule.kind == PersistentScheduleKind.MODULE_CHILD &&
                schedule.ownerUserId?.trim() == ownerUserId &&
                schedule.sessionEpoch == sessionEpoch &&
                schedule.dedupeKey == dedupeKey &&
                when (schedule.state) {
                    PersistentScheduleState.SCHEDULED -> schedule.triggerAtMs > now
                    PersistentScheduleState.QUEUED,
                    PersistentScheduleState.RUNNING,
                    -> true

                    else -> false
                }
        }
    }

    private fun handleFriendExchange(targetUserId: String, collectData: JSONObject, slots: List<JSONObject>) {
        val collectDetail = collectData.optJSONObject("collectDetail")
        val animal = collectData.optJSONObject("animal")
        val targetAnimalId = animal?.optString("animalId").orEmpty()
        val targetSlot = slots.firstOrNull { it.optString("animalId") == targetAnimalId }
        if (targetSlot?.opt("satisfied") == true) {
            giveUpFriendExchange(targetUserId, "幸运组合目标已满足")
            return
        }
        if (collectDetail?.optBoolean("hasGeneratedBookMedal") == true &&
            (targetSlot?.opt("satisfied") != false || hasCurrentAnimalCard(collectDetail))
        ) {
            giveUpFriendExchange(targetUserId, "当前勋章已完成")
            return
        }
        if (hasCurrentAnimalCard(collectDetail)) {
            val bookId = animal?.optString("bookId").orEmpty()
            if (bookId.isBlank()) return
            val book = JSONObject(AntDodoRpcCall.queryBookInfo(bookId))
            if (!ResChecker.checkRes(TAG, book)) return
            val detail = book.optJSONObject("data") ?: return
            if (detail.optJSONObject("animalBookResult")?.optString("bookId") != bookId) return
            if (!isMissingCurrentAnimalCard(collectDetail, detail.opt("skipConsume") == true)) {
                giveUpFriendExchange(targetUserId, "已持有足够的目标卡")
                return
            }
        }
        val targetCardInstanceId = collectDetail?.optString("cardInstanceId").orEmpty()
        val friendName = UserMap.getMaskName(targetUserId) ?: "***"
        if (targetAnimalId.isBlank() || targetCardInstanceId.isBlank()) {
            val missingFields = listOfNotNull(
                "data.animal.animalId".takeIf { targetAnimalId.isBlank() },
                "data.collectDetail.cardInstanceId".takeIf { targetCardInstanceId.isBlank() },
            )
            Log.error(
                TAG,
                "神奇物种好友换卡[$friendName]缺少参数：${missingFields.joinToString()} " +
                    "animalId=$targetAnimalId type=${collectData.optString("type")}",
            )
            return
        }
        val notifyResponse = AntDodoRpcCall.socialExchangeMsg(targetAnimalId, targetUserId, targetCardInstanceId)
        if (notifyResponse.isNullOrEmpty()) {
            Log.runtime(TAG, "social(EXCHANGE_MSG)返回空")
            return
        }
        val notifyResult = JSONObject(notifyResponse)
        if (!ResChecker.checkRes(TAG, notifyResult)) {
            logDodoFriendBusinessFailure("通知交换", targetUserId, notifyResult)
            return
        }
        val candidateResult = queryExchangeCardCandidate(targetAnimalId, slots)
        if (!candidateResult.querySucceeded) {
            Log.runtime(TAG, "神奇物种好友换卡[$friendName]：查询可交换卡片失败")
            return
        }
        val candidate = candidateResult.candidate
        if (candidate == null) {
            giveUpFriendExchange(targetUserId, "没有可交换的冗余卡")
            return
        }
        val exchangeResult = try {
            val response = AntDodoRpcCall.exchange(
                candidate.animalId, targetAnimalId, targetUserId, targetCardInstanceId,
            )
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "神奇物种好友换卡[$friendName]exchange返回空，回查目标卡库存")
                null
            } else {
                JSONObject(response)
            }
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(TAG, "神奇物种好友换卡[$friendName]exchange结果未知，回查目标卡库存:", e)
            null
        }
        if (exchangeResult != null && !ResChecker.checkRes(TAG, exchangeResult)) {
            logDodoFriendBusinessFailure("交换卡片", targetUserId, exchangeResult)
            return
        }
        var confirmedCollection = exchangeResult?.optJSONObject("data")?.takeIf { collection ->
            val cards = collection.optJSONObject("collectDetail")?.optJSONArray("cardList")
            collection.optJSONObject("animal")?.optString("animalId") == targetAnimalId &&
                (0 until (cards?.length() ?: 0)).any {
                    cards?.optJSONObject(it)?.optString("cardInstanceId") == targetCardInstanceId
                }
        }
        if (confirmedCollection == null) {
            val bookId = animal?.optString("bookId").orEmpty()
            if (bookId.isBlank()) {
                Log.error(TAG, "神奇物种好友换卡[$friendName]结果未确认，库存回查缺少data.animal.bookId animalId=$targetAnimalId")
                return
            }
            confirmedCollection = try {
                val response = AntDodoRpcCall.queryBookInfo(bookId)
                if (response.isNullOrEmpty()) {
                    Log.runtime(TAG, "神奇物种好友换卡[$friendName]库存回查queryBookInfo返回空")
                    return
                }
                val result = JSONObject(response)
                if (!ResChecker.checkRes(TAG, result)) {
                    logDodoFriendBusinessFailure("换卡库存回查", targetUserId, result)
                    return
                }
                val collections = result.optJSONObject("data")?.optJSONArray("animalForUserList")
                (0 until (collections?.length() ?: 0)).mapNotNull { collections?.optJSONObject(it) }
                    .firstOrNull { collection ->
                        val cards = collection.optJSONObject("collectDetail")?.optJSONArray("cardList")
                        collection.optJSONObject("animal")?.optString("animalId") == targetAnimalId &&
                            (0 until (cards?.length() ?: 0)).any {
                                cards?.optJSONObject(it)?.optString("cardInstanceId") == targetCardInstanceId
                            }
                    }
            } catch (e: Exception) {
                if (e is CancellationException || e is InterruptedException) throw e
                Log.printStackTrace(TAG, "神奇物种好友换卡[$friendName]库存回查异常:", e)
                null
            }
        }
        if (confirmedCollection == null) {
            Log.error(
                TAG,
                "神奇物种好友换卡[$friendName]结果未确认，当前库存未确认目标实例 " +
                    "animalId=$targetAnimalId cardInstanceId=***${targetCardInstanceId.takeLast(6)}",
            )
            return
        }
        val targetAnimal = confirmedCollection.getJSONObject("animal")
        val beforeCount = collectDetail?.optInt("count", -1) ?: -1
        val afterCount = confirmedCollection.optJSONObject("collectDetail")?.optInt("count", -1) ?: -1
        val countChange = if (beforeCount >= 0 && afterCount >= 0) "#持有数量[$beforeCount→$afterCount]" else ""
        scratchAnimalCards(confirmedCollection)
        Log.dodo(
            "神奇物种🦕帮好友换卡[$friendName]#${candidate.displayName}→${
                formatAnimalDisplayName(targetAnimal.optString("ecosystem"), targetAnimal.optString("name"))
            }$countChange"
        )
    }

    private fun queryExchangeCardCandidate(
        targetAnimalId: String,
        slots: List<JSONObject>,
    ): ExchangeCardCandidateQueryResult {
        return try {
            var pageStart: Any = 0
            var maxCount = 1
            var candidate: ExchangeCardCandidate? = null
            var candidateCollection: JSONObject? = null
            val visitedPages = hashSetOf<String>()
            while (!Thread.currentThread().isInterrupted) {
                check(visitedPages.add(pageStart.toString())) { "换卡库存分页游标重复：$pageStart" }
                val response = AntDodoRpcCall.queryMyCollection(targetAnimalId, 18, pageStart)
                if (response.isNullOrEmpty()) {
                    Log.runtime(TAG, "queryMyCollection返回空")
                    return ExchangeCardCandidateQueryResult(null, false)
                }
                val jo = JSONObject(response)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(TAG, "queryMyCollection失败：${jo.optString("resultDesc")}")
                    return ExchangeCardCandidateQueryResult(null, false)
                }
                val data = jo.getJSONObject("data")
                val animalCollectionInfoList = data.getJSONArray("animalCollectionInfoList")
                for (i in 0 until animalCollectionInfoList.length()) {
                    val collection = animalCollectionInfoList.getJSONObject(i)
                    val animal = collection.getJSONObject("animal")
                    val animalId = animal.optString("animalId")
                    val count = collection.optJSONObject("collectDetail")?.optInt("count", 0) ?: 0
                    if (animalId.isBlank() || animalId == targetAnimalId || count <= maxCount) continue
                    if (slots.any { it.optString("animalId") == animalId }) continue
                    maxCount = count
                    candidateCollection = collection
                    candidate = ExchangeCardCandidate(
                        animalId = animalId,
                        displayName = formatAnimalDisplayName(animal.optString("ecosystem"), animal.optString("name"))
                    )
                }
                if (!data.getBoolean("hasMore")) {
                    if (candidateCollection != null && !scratchAnimalCards(candidateCollection)) {
                        return ExchangeCardCandidateQueryResult(null, false)
                    }
                    return ExchangeCardCandidateQueryResult(candidate, true)
                }
                check(animalCollectionInfoList.length() > 0) { "换卡库存非末页为空" }
                val nextPageStart = data.opt("nextPageStart")
                check(nextPageStart != null && nextPageStart != JSONObject.NULL) { "换卡库存缺少下一页游标" }
                pageStart = nextPageStart
            }
            ExchangeCardCandidateQueryResult(null, false)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryExchangeCardCandidate err:", t)
            ExchangeCardCandidateQueryResult(null, false)
        }
    }

    private fun giveUpFriendExchange(targetUserId: String, reason: String) {
        val response = AntDodoRpcCall.socialGiveUpExchange(targetUserId)
        if (response.isNullOrEmpty()) {
            Log.runtime(TAG, "social(GIVE_UP_EXCHANGE)返回空")
            return
        }
        val jo = JSONObject(response)
        if (ResChecker.checkRes(TAG, jo)) {
            Log.dodo("神奇物种好友换卡放弃[${UserMap.getMaskName(targetUserId) ?: "***"}]：$reason")
            return
        }
        logDodoFriendBusinessFailure("放弃交换", targetUserId, jo)
    }

    private fun logDodoFriendBusinessFailure(action: String, targetUserId: String, response: JSONObject) {
        val code = extractDodoTaskFailureCode(response)
        val message = extractDodoTaskFailureMessage(response)
        val userName = UserMap.getMaskName(targetUserId) ?: "***"
        when (classifyDodoFriendBusinessFailure(response)) {
            DodoBusinessFailureKind.TERMINAL -> {
                Log.dodo(
                    "神奇物种好友换卡[$userName]${action}跳过：$message${
                        if (code.isBlank()) "" else "($code)"
                    }"
                )
            }

            DodoBusinessFailureKind.RETRYABLE -> {
                Log.runtime(TAG, "神奇物种好友换卡[$userName]${action}待重试：$message${if (code.isBlank()) "" else "($code)"}")
            }

            DodoBusinessFailureKind.UNKNOWN -> {
                Log.runtime(TAG, "神奇物种好友换卡[$userName]${action}异常：$message${if (code.isBlank()) "" else "($code)"}")
            }
        }
    }

    private fun classifyDodoFriendBusinessFailure(response: JSONObject): DodoBusinessFailureKind {
        val code = extractDodoTaskFailureCode(response)
        val desc = extractDodoTaskFailureMessage(response)
        return when {
            code in setOf(
                "EXCHANGED",
                "NO_OWNER_ANIMAL",
                "NO_TARGET_OWNER_ANIMAL",
                "EXCHANGE_ANIMAL_EQUAL",
                "EXCHANGE_NOT_YOU_COLLECT",
                "TIME_LIMIT_EXCEED_7D",
                "EXCHANGE_NOT_START",
                "NOT_FRIEND",
                "FRIEND_COLLECTED_LIMIT",
                "COLLECT_TO_FRIEND_LIMIT",
                "COLLECT_LIMIT_TO_OTHER",
                "NOT_START",
                "TARGET_USER_NOT_V2",
                "PRODUCT_NOT_OPEN",
                "DISABLE_ANIMAL_CIRCULATION",
                "NO_ANIMAL_BOOK_CAN_COLLECT",
                "OTHER_RECEIVE",
                "YOURSELF_RECEIVE"
            ) ||
                containsAny(
                    desc,
                    "已经交换",
                    "你还没有这张物种卡片",
                    "对方不拥有该物种卡",
                    "交换的物种卡不能相同",
                    "交换时间",
                    "链接超过7天",
                    "功能暂未开放",
                    "版权限制",
                    "该物种卡已被其他人领取",
                    "该物种卡已被你领取"
                ) -> DodoBusinessFailureKind.TERMINAL

            code in setOf("3000", "REMOTE_INVOKE_EXCEPTION", "SYSTEM_ERROR") ||
                containsAny(desc, "系统出错", "系统繁忙", "稍后", "重试", "人数过多") ||
                isDodoFailureMarkedRetryable(response) -> DodoBusinessFailureKind.RETRYABLE

            else -> DodoBusinessFailureKind.UNKNOWN
        }
    }

    private fun autoGenerateBook(home: JSONObject?) {
        try {
            val checkedBooks = LinkedHashSet<String>()
            val currentBook = home?.optJSONObject("animalBook")
            val currentId = currentBook?.optString("bookId").orEmpty()
            var hasMore: Boolean
            var pageStart = 0
            do {
                if (Thread.currentThread().isInterrupted) {
                    break
                }
                val bookListResponse = AntDodoRpcCall.queryBookList(9, pageStart)
                if (bookListResponse.isNullOrEmpty()) {
                    Log.runtime(TAG, "queryBookList返回空")
                    break
                }
                var jo = JSONObject(bookListResponse)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(TAG, "queryBookList失败：${jo.optString("resultDesc")}")
                    break
                }
                jo = jo.getJSONObject("data")
                hasMore = jo.optBoolean("hasMore")
                pageStart += 9
                val bookForUserList = jo.optJSONArray("bookForUserList") ?: break
                for (i in 0 until bookForUserList.length()) {
                    val bookForUser = bookForUserList.optJSONObject(i) ?: continue
                    val animalBookResult = bookForUser.optJSONObject("animalBookResult") ?: continue
                    val bookId = animalBookResult.optString("bookId")
                    if (bookId.isBlank() || !checkedBooks.add(bookId)) continue
                    if (animalBookResult.optBoolean("stopAnimalCirculation")) continue
                    val status = bookForUser.optString("medalGenerationStatus")
                    if (isGeneratedBookStatus(status) || isNotReadyBookStatus(status)) continue
                    try {
                        generateBookMedal(bookId, animalBookResult.optString("ecosystem"), status)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is InterruptedException) throw t
                        Log.printStackTrace(TAG, "图鉴[$bookId]合成或回查失败：", t)
                        TaskExecutionReport.current()?.recordException()
                    }
                }
            } while (hasMore && !Thread.currentThread().isInterrupted)

            // 主页提醒只能补查列表未覆盖的当前图鉴，不能覆盖列表的终态或重发同一本。
            if (home != null && currentBook != null && currentId.isNotBlank() && currentId !in checkedBooks &&
                !currentBook.optBoolean("stopAnimalCirculation") &&
                (home.optBoolean("showBookMedalGenerationRemind") || home.optBoolean("showMedalRedDot"))
            ) {
                generateBookMedal(currentId, currentBook.optString("ecosystem"), "")
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "generateBookMedal err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun isGeneratedBookStatus(status: String): Boolean {
        return status == "已合成" ||
            status == "已生成" ||
            status.uppercase() in setOf(
                "GENERATED",
                "HAS_GENERATED",
                "GENERATED_BOOK_MEDAL"
            )
    }

    private fun isReadyBookStatus(status: String): Boolean {
        return status == "已集齐" ||
            status.uppercase() in setOf(
                "CAN_GENERATE",
                "CAN_GENERATE_MEDAL",
                "CAN_GENERATE_BOOK_MEDAL",
                "READY_TO_GENERATE",
                "TO_GENERATE"
            )
    }

    private fun isNotReadyBookStatus(status: String): Boolean {
        return status == "未集齐" ||
            status == "不可合成" ||
            status.uppercase() in setOf(
                "CAN_NOT_GENERATE",
                "NOT_COLLECTED",
                "UNFINISHED"
            )
    }

    private fun generateBookMedal(bookId: String, ecosystem: String, listStatus: String) {
        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return
        val book = JSONObject(AntDodoRpcCall.queryBookInfo(bookId))
        if (!ResChecker.checkRes(TAG, "合成前卡片查询失败：", book)) return
        val data = book.optJSONObject("data") ?: return
        val info = data.optJSONObject("animalBookResult") ?: return
        if (info.optString("bookId") != bookId || info.optBoolean("stopAnimalCirculation")) return
        val status = data.optString("medalGenerationStatus").ifBlank { listStatus }
        if (isGeneratedBookStatus(status) || isNotReadyBookStatus(status)) return
        val collections = data.optJSONArray("animalForUserList") ?: return
        if (collections.length() == 0) return
        if (!isReadyBookStatus(status)) {
            var hasMedalPending = false
            for (i in 0 until collections.length()) {
                val detail = collections.optJSONObject(i)?.optJSONObject("collectDetail")
                if (!hasCurrentAnimalCard(detail)) return
                if (detail?.optBoolean("hasGeneratedBookMedal") != true) hasMedalPending = true
            }
            if (!hasMedalPending) return
        }
        val skipConsume = data.opt("skipConsume") == true
        if (scratchCard?.value == true) {
            val books = mutableMapOf(bookId to collections)
            var allKnown = true
            for (i in 0 until collections.length()) {
                val collection = collections.optJSONObject(i)
                if (collection == null || !scratchAnimalCards(collection, books)) allKnown = false
            }
            if (!allKnown && !skipConsume) return
        }
        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return
        val name = ecosystem.ifBlank { bookId }
        val result = try {
            val response = AntDodoRpcCall.generateBookMedal(bookId)
            if (response.isNullOrBlank()) null else JSONObject(response)
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "图鉴[$name]合成回执不明，回查本册状态")
            null
        }
        if (result != null && !ResChecker.checkRes(TAG, result)) {
            Log.error(TAG, "合成图鉴失败[$name]：${result.optString("resultDesc")}")
            return
        }
        if (ApplicationHookConstants.isOffline() || Thread.currentThread().isInterrupted) return
        val refreshed = JSONObject(AntDodoRpcCall.queryBookInfo(bookId))
        if (!ResChecker.checkRes(TAG, "合成后图鉴回查失败：", refreshed)) {
            TaskExecutionReport.current()?.recordException()
            return
        }
        val after = refreshed.optJSONObject("data")
        if (after == null || after.optJSONObject("animalBookResult")?.optString("bookId") != bookId ||
            !isGeneratedBookStatus(after.optString("medalGenerationStatus"))
        ) {
            Log.error(TAG, "神奇物种勋章[$name]未确认生成")
            TaskExecutionReport.current()?.recordException()
            return
        }
        Log.dodo("神奇物种🦕勋章[$name]已生成")
        val updated = after.optJSONArray("animalForUserList")
        if (updated == null || updated.length() != collections.length()) {
            Log.runtime(TAG, "勋章[$name]合成前后卡片列表不完整，库存未确认")
            return
        }
        var changed = 0
        for (i in 0 until collections.length()) {
            val before = collections.optJSONObject(i)
            val animalId = before?.optJSONObject("animal")?.optString("animalId").orEmpty()
            val previous = before?.optJSONObject("collectDetail")?.optInt("count", -1) ?: -1
            val current = (0 until updated.length()).asSequence().mapNotNull { updated.optJSONObject(it) }
                .singleOrNull { it.optJSONObject("animal")?.optString("animalId") == animalId }
                ?.optJSONObject("collectDetail")?.optInt("count", -1) ?: -1
            if (animalId.isBlank() || previous < 0 || current < 0) {
                Log.runtime(TAG, "勋章[$name]缺少对应卡片数量，库存未确认")
                return
            }
            if (previous != current) {
                changed++
                if (skipConsume) Log.error(TAG, "勋章[$name]标记不消耗，卡片[$animalId]库存变化[$previous→$current]")
            }
        }
        if (changed == 0) Log.dodo("勋章[$name]合成前后${collections.length()}种卡片数量不变")
        else if (!skipConsume) Log.dodo("勋章[$name]合成前后有${changed}种卡片数量变化")
    }

    interface CollectToFriendType {
        companion object {
            const val COLLECT = 0
            const val DONT_COLLECT = 1
            val nickNames = arrayOf("选中帮抽卡", "选中不帮抽卡")
        }
    }

    private enum class DodoPropKind {
        CURRENT_BOOK_DRAW,
        UNIVERSAL_CARD,
        HISTORY_CARD,
        FRIEND_CARD,
        OTHER
    }

    private enum class DodoBusinessFailureKind {
        TERMINAL,
        RETRYABLE,
        UNKNOWN
    }

    private data class PropConsumeTarget(
        val bookId: String,
        val animalId: String,
        val ecosystem: String,
        val name: String
    )

    private data class ExchangeCardCandidate(
        val animalId: String,
        val displayName: String
    )

    private data class PropTargetQueryResult(
        val target: PropConsumeTarget?,
        val querySucceeded: Boolean
    )

    private data class ExchangeCardCandidateQueryResult(
        val candidate: ExchangeCardCandidate?,
        val querySucceeded: Boolean
    )

    companion object {
        private val TAG = AntDodo::class.java.simpleName
        private const val TASK_BLACKLIST_MODULE = "神奇物种"
        const val PERSISTENT_CHILD_KIND = "dodo_child_task"
        const val COLLECT_TO_FRIEND_CHILD_ID = "collect_to_friend"
        private val BUSINESS_DRIVEN_TASK_TYPES = setOf("HELP_FRIEND_COLLECT")
    }
}

