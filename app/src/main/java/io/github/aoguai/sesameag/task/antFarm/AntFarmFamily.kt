package io.github.aoguai.sesameag.task.antFarm

import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectModelField
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.antFarm.AntFarm.AnimalFeedStatus
import io.github.aoguai.sesameag.task.antFarm.AntFarm.AnimalInteractStatus
import io.github.aoguai.sesameag.task.antFarm.AntFarm.FamilyAssignStrategy
import io.github.aoguai.sesameag.task.antFarm.AntFarm.FamilyShareMode
import io.github.aoguai.sesameag.task.antSports.AntSportsRpcCall
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.RandomUtil
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.friend.FriendRepository
import io.github.aoguai.sesameag.util.friend.FriendSelectionResolver
import io.github.aoguai.sesameag.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Objects
import kotlin.math.abs
import kotlin.math.min

data object AntFarmFamily {
    private const val TAG = "AntFarmFamily"
    private const val DAILY_DONATE_TASK_ID = "DAILY_DONATE"
    private const val FAMILY_MEMBER_LIMIT = 6

    private data class DecorationExchangeConfirmation(
        val confirmed: Boolean,
        val balanceCent: Int?,
    )

    /**
     * 家庭ID
     */
    private var groupId: String = ""

    /**
     * 家庭名称
     */
    private var groupName: String = ""

    /**
     * 家庭成员对象
     */
    private var familyAnimals: JSONArray = JSONArray()

    /**
     * 家庭成员列表
     */
    private var familyUserIds: MutableList<String> = mutableListOf()

    /**
     * 互动功能列表
     */
    private var familyInteractActions: JSONArray = JSONArray()

    /**
     * 美食配置对象
     */
    private var eatTogetherConfig: JSONObject = JSONObject()

    private data class FamilyAssignCandidate(
        val userId: String,
        val userName: String,
        val todayIntimateNum: Int,
        val totalIntimateNum: Int,
        val userDonateCount: Int,
    )

    private data class FamilyCuisineCandidate(
        val cuisine: JSONObject,
        val cuisineId: String,
        val availableCount: Int,
        val knownEggProduce: Double?,
    )

    private fun hasFamilyOption(
        familyOptions: SelectModelField,
        vararg optionKeys: String,
    ): Boolean {
        val values = familyOptions.value ?: return false
        return optionKeys.any { values.contains(it) }
    }

    private fun extractGreetingContent(response: JSONObject?): String {
        if (response == null) {
            return ""
        }
        val directKeys = listOf("content", "expandContent", "deliverContent", "msgContent", "text")
        directKeys.forEach { key ->
            val value = response.optString(key).trim()
            if (value.isNotEmpty()) {
                return value
            }
        }
        val data = response.optJSONObject("data")
        directKeys.forEach { key ->
            val value = data?.optString(key).orEmpty().trim()
            if (value.isNotEmpty()) {
                return value
            }
        }
        return ""
    }

    private fun buildFamilyUserIds(memberList: JSONArray?): MutableList<String> {
        if (memberList == null) {
            return mutableListOf()
        }
        return mutableListOf<String>().apply {
            for (index in 0 until memberList.length()) {
                val userId = memberList.optJSONObject(index)?.optString("userId").orEmpty()
                if (userId.isNotBlank()) {
                    add(userId)
                }
            }
        }
    }

    fun isFamilyMember(userId: String?): Boolean {
        val normalizedUserId = userId?.trim().orEmpty()
        return normalizedUserId.isNotBlank() && familyUserIds.contains(normalizedUserId)
    }

    private fun refreshFamilyBaseInfoFromQueryFamilyInfo() {
        try {
            val queryRes = JSONObject(AntFarmRpcCall.queryFamilyInfo())
            if (!ResChecker.checkRes(TAG, queryRes)) {
                return
            }
            if (groupId.isBlank()) {
                groupId = queryRes.optString("groupId")
            }
            if (groupName.isBlank()) {
                groupName = queryRes.optString("familyName", queryRes.optString("groupName"))
            }
            if (familyUserIds.isEmpty()) {
                familyUserIds = buildFamilyUserIds(queryRes.optJSONArray("familyMemberInfoList"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "refreshFamilyBaseInfoFromQueryFamilyInfo err:", t)
        }
    }

    private fun queryFamilyTreadMillState(): JSONObject? =
        try {
            val treadMillRes = JSONObject(AntFarmRpcCall.familyTreadMill())
            if (!ResChecker.checkRes(TAG, treadMillRes)) {
                null
            } else {
                treadMillRes
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryFamilyTreadMillState err:", t)
            null
        }

    private fun findCurrentFamilyMemberState(
        treadMillJo: JSONObject?,
        currentUid: String,
    ): JSONObject? =
        treadMillJo
            ?.optJSONArray("familyMemberInfoList")
            ?.let { memberList ->
                (0 until memberList.length())
                    .mapNotNull { memberList.optJSONObject(it) }
                    .firstOrNull {
                        it.optBoolean("currentUser", false) || it.optString("userId") == currentUid
                    }
            }

    private fun JSONObject.optIntOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) {
            return null
        }
        return optInt(key)
    }

    private fun normalizeAssignableUserIds(userIds: Collection<String>): List<String> {
        val currentUid = UserMap.currentUid
        return userIds
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && it != currentUid }
            .distinct()
            .toList()
    }

    private fun selectRandomAssignableUser(userIds: Collection<String>): String? {
        val candidates = normalizeAssignableUserIds(userIds)
        if (candidates.isEmpty()) {
            return null
        }
        return candidates[RandomUtil.nextInt(0, candidates.size - 1)]
    }

    private fun selectLowestTodayIntimacyUser(userIds: Collection<String>): String? {
        val candidateIds = normalizeAssignableUserIds(userIds)
        if (candidateIds.isEmpty()) {
            return null
        }
        val candidateIdSet = candidateIds.toSet()
        val treadMillJo =
            queryFamilyTreadMillState() ?: run {
                Log.farm("家庭任务🏡[使用顶梁柱特权] 获取家庭贡献信息失败，回退随机安排")
                return null
            }
        val memberList =
            treadMillJo.optJSONArray("familyMemberInfoList") ?: run {
                Log.farm("家庭任务🏡[使用顶梁柱特权] familyTreadMill 缺少 familyMemberInfoList，回退随机安排")
                return null
            }
        val candidates = mutableListOf<FamilyAssignCandidate>()
        for (index in 0 until memberList.length()) {
            val member = memberList.optJSONObject(index) ?: continue
            val userId = member.optString("userId").trim()
            if (userId.isBlank() || userId == UserMap.currentUid || member.optBoolean("currentUser", false)) {
                continue
            }
            if (!candidateIdSet.contains(userId)) {
                continue
            }
            val todayIntimateNum = member.optIntOrNull("todayIntimateNum")
            val totalIntimateNum = member.optIntOrNull("totalIntimateNum")
            val userDonateCount = member.optIntOrNull("userDonateCount")
            if (todayIntimateNum == null || totalIntimateNum == null || userDonateCount == null) {
                Log.farm("家庭任务🏡[使用顶梁柱特权] 成员贡献字段不完整，回退随机安排")
                return null
            }
            candidates.add(
                FamilyAssignCandidate(
                    userId = userId,
                    userName = member.optString("userName").trim(),
                    todayIntimateNum = todayIntimateNum,
                    totalIntimateNum = totalIntimateNum,
                    userDonateCount = userDonateCount,
                ),
            )
        }
        if (candidates.size < candidateIds.size) {
            Log.farm("家庭任务🏡[使用顶梁柱特权] familyTreadMill 未返回完整家庭成员贡献信息，回退随机安排")
            return null
        }
        val selected =
            candidates
                .sortedWith(
                    compareBy<FamilyAssignCandidate> { it.todayIntimateNum }
                        .thenBy { it.totalIntimateNum }
                        .thenBy { it.userDonateCount }
                        .thenBy { it.userId },
                ).firstOrNull() ?: return null
        val displayName =
            UserMap.getMaskName(selected.userId)
                ?: selected.userName.ifBlank { selected.userId }
        Log.farm(
            "家庭任务🏡[使用顶梁柱特权] 优先安排今日亲密值最低成员[$displayName] " +
                "today=${selected.todayIntimateNum}, total=${selected.totalIntimateNum}, donate=${selected.userDonateCount}",
        )
        return selected.userId
    }

    private fun queryDailyDonateTaskAfterPublicDonation(): JSONObject? {
        val taskLogName = "家庭任务🏠每日捐蛋"
        val taskJo = JSONObject(AntFarmRpcCall.listFamilyTask())
        if (!ResChecker.checkRes(TAG, taskJo)) {
            Log.farm("$taskLogName#listFamilyTask 调用失败: ${formatFamilyTaskFailure(taskJo)}")
            return null
        }
        val familyTasks =
            taskJo.optJSONArray("familyTasks") ?: run {
                Log.farm("$taskLogName#familyTasks 为空")
                return null
            }
        for (index in 0 until familyTasks.length()) {
            val task = familyTasks.optJSONObject(index) ?: continue
            val bizKey = task.optString("bizKey")
            val taskId = task.optString("taskId")
            if (bizKey == DAILY_DONATE_TASK_ID || taskId == DAILY_DONATE_TASK_ID) {
                return task
            }
        }
        Log.farm("$taskLogName#未找到 DAILY_DONATE")
        return null
    }

    private fun extractFamilyTaskAwardCount(task: JSONObject?): Int {
        if (task == null) {
            return 0
        }
        val awardCount = task.optInt("awardCount", 0)
        val canReceiveAwardCount = task.optInt("canReceiveAwardCount", 0)
        val alreadyReceiveStageAwardCount = task.optInt("alreadyReceiveStageAwardCount", 0)
        return maxOf(awardCount, canReceiveAwardCount, alreadyReceiveStageAwardCount)
    }

    private fun formatFamilyTaskFailure(jo: JSONObject): String {
        val resultDesc = jo.optString("resultDesc")
        val memo = jo.optString("memo")
        val resultCode = jo.optString("resultCode")
        return "resultDesc=${resultDesc.ifBlank { "<blank>" }}, " +
            "memo=${memo.ifBlank { "<blank>" }}, " +
            "resultCode=${resultCode.ifBlank { "<blank>" }}, response=$jo"
    }

    private fun logDailyDonateTaskAward(
        taskTitle: String,
        task: JSONObject?,
    ) {
        val awardCount = extractFamilyTaskAwardCount(task)
        if (awardCount > 0) {
            Log.farm("家庭任务🏠$taskTitle🥚#亲密度+$awardCount")
        } else {
            Log.farm("家庭任务🏠$taskTitle🥚")
        }
    }

    private fun receiveDailyDonateTaskAward(
        taskTitle: String,
        task: JSONObject?,
    ): Boolean {
        val taskStatus = task?.optString("taskStatus").orEmpty()
        if (taskStatus == "RECEIVED") {
            logDailyDonateTaskAward(taskTitle, task)
            return true
        }
        if (taskStatus != "FINISHED") {
            return false
        }
        val taskId = task?.optString("taskId").orEmpty().ifBlank { DAILY_DONATE_TASK_ID }
        val receiveRes = JSONObject(AntFarmRpcCall.familyReceiveFarmTaskAward(taskId))
        if (!ResChecker.checkRes(TAG, receiveRes)) {
            val failMsg = formatFamilyTaskFailure(receiveRes)
            Log.farm("家庭任务🏠$taskTitle#任务已完成，但领取亲密度失败: $failMsg")
            return false
        }
        logDailyDonateTaskAward(taskTitle, task)
        return true
    }

    internal fun confirmDailyDonateTaskAfterPublicDonation() {
        try {
            val donateTask = queryDailyDonateTaskAfterPublicDonation() ?: return
            val taskStatus = donateTask.optString("taskStatus")
            val taskTitle = donateTask.optString("title", "每日捐蛋做好事")
            when (taskStatus) {
                "RECEIVED" -> {
                    logDailyDonateTaskAward(taskTitle, donateTask)
                }

                "FINISHED" -> {
                    if (!receiveDailyDonateTaskAward(taskTitle, donateTask)) {
                        Log.farm("家庭任务🏠$taskTitle#今日已完成，但亲密度领取失败，保留后续重试")
                    }
                }

                "TODO" -> {
                    Log.farm("家庭任务🏠$taskTitle#普通捐蛋已成功，但家庭任务仍未刷新为完成")
                }

                else -> {
                    Log.farm("家庭任务🏠$taskTitle#普通捐蛋已成功，家庭任务当前状态[$taskStatus]")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "confirmDailyDonateTaskAfterPublicDonation err:", t)
        }
    }

    fun run(
        familyOptions: SelectModelField,
        familyShareList: FriendSelectionModelField,
        familyShareMode: Int = FamilyShareMode.INVITE_SELECTED,
        familyAssignStrategy: Int = FamilyAssignStrategy.RANDOM,
    ) {
        try {
            enterFamily(familyOptions, familyShareList, familyShareMode, familyAssignStrategy)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    internal fun runMeal(farm: AntFarm) {
        val options = farm.familyOptions ?: return
        val shareList = farm.familyShareList ?: return
        enterFamily(options, shareList, mealOnly = true)
    }

    /**
     * 进入家庭
     */
    fun enterFamily(
        familyOptions: SelectModelField,
        familyShareList: FriendSelectionModelField,
        familyShareMode: Int = FamilyShareMode.INVITE_SELECTED,
        familyAssignStrategy: Int = FamilyAssignStrategy.RANDOM,
        mealOnly: Boolean = false,
    ) {
        try {
            groupId = ""
            groupName = ""
            familyAnimals = JSONArray()
            familyUserIds = mutableListOf()
            familyInteractActions = JSONArray()
            eatTogetherConfig = JSONObject()
            runCatching {
                AntFarmRpcCall.refinedOperation("ENTERFAMILY")
            }
            val enterRes = JSONObject(AntFarmRpcCall.enterFamily())
            if (ResChecker.checkRes(TAG, enterRes)) {
                groupId = enterRes.optString("groupId")
                groupName = enterRes.optString("groupName", enterRes.optString("familyName"))
                val familySignTips: Boolean = enterRes.optBoolean("familySignTips", false) // 签到
                val assignFamilyMemberInfo: JSONObject? = enterRes.optJSONObject("assignFamilyMemberInfo") // 分配成员信息-顶梁柱
                familyAnimals = enterRes.optJSONArray("animals") ?: JSONArray() // 家庭动物列表
                familyUserIds = buildFamilyUserIds(familyAnimals)
                if (familyUserIds.isEmpty()) {
                    familyUserIds = buildFamilyUserIds(enterRes.optJSONArray("familyMemberInfoList"))
                }
                familyInteractActions = enterRes.optJSONArray("familyInteractActions") ?: JSONArray() // 互动功能列表
                eatTogetherConfig = enterRes.optJSONObject("eatTogetherConfig") ?: JSONObject() // 美食配置对象

                if (groupId.isBlank() || groupName.isBlank() || familyUserIds.isEmpty()) {
                    refreshFamilyBaseInfoFromQueryFamilyInfo()
                }
                if (groupId.isBlank()) {
                    Log.farm("请先开通小鸡家庭")
                    return
                }

                if (familySignTips) familySign()
                familyClaimRewardList()
                val taskState = AntFarm.instance?.farmTaskExecutionState ?: TaskFlowExecutionState()
                if (mealOnly) {
                    if (hasFamilyOption(familyOptions, "eatTogetherConfig")) {
                        familyEatTogether(eatTogetherConfig, familyInteractActions, familyUserIds.toMutableList())
                        runFamilyTaskFlow(taskState, mealOnly = true)
                        familyClaimRewardList()
                    }
                    return
                }

                // 只有本次可能发生家庭互动时才需要前后各查一次。睡眠等单独调度的选项不触发预读。
                val mayInteract = hasFamilyOption(familyOptions,
                    "familyDonateStep", "shareToFriends", "inviteFriendVisitFamily", "ExchangeFamilyDecoration",
                ) || assignFamilyMemberInfo != null && hasFamilyOption(familyOptions, "assignRights") ||
                    hasFamilyOption(familyOptions, "feedFamilyAnimal") && familyAnimals.length() > 0 &&
                        !enterRes.optBoolean("feedFriendLimit") && !Status.hasFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT) ||
                    hasFamilyOption(familyOptions, "eatTogetherConfig") && eatTogetherConfig.length() > 0 ||
                    hasFamilyOption(familyOptions, "deliverMsgSend") && familyUserIds.isNotEmpty()
                if (mayInteract) runFamilyTaskFlow(taskState)
                if (assignFamilyMemberInfo != null &&
                    hasFamilyOption(familyOptions, "assignRights")
                ) {
                    val assignRights = assignFamilyMemberInfo.optJSONObject("assignRights")
                    val assignConfigList = assignFamilyMemberInfo.optJSONArray("assignConfigList")
                    if (assignRights == null) {
                        Log.farm("家庭任务🏡[使用顶梁柱特权] 缺少 assignRights 信息，跳过")
                    } else if (assignConfigList == null || assignConfigList.length() == 0) {
                        Log.farm("家庭任务[使用顶梁柱特权] 缺少可分配配置，跳过")
                    } else if (assignRights.optString("status") == "USED") {
                        Log.farm("家庭任务[使用顶梁柱特权] 今日已使用，跳过")
                    } else if (assignRights.optString("assignRightsOwner") == UserMap.currentUid) {
                        assignFamilyMember(assignFamilyMemberInfo, familyUserIds, familyAssignStrategy)
                    } else {
                        Log.farm("家庭任务[使用顶梁柱特权] 当前账号不是顶梁柱，跳过")
                    }
                }

                if (hasFamilyOption(familyOptions, "feedFamilyAnimal") && familyAnimals.length() > 0) {
                    if (enterRes.optBoolean("feedFriendLimit", false)) {
                        Status.setFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)
                        Log.farm("家庭任务[服务端已确认今日帮喂上限]")
                    } else {
                        familyFeedFriendAnimal(familyAnimals)
                    }
                }

                if (hasFamilyOption(familyOptions, "eatTogetherConfig") && eatTogetherConfig.length() > 0) {
                    familyEatTogether(eatTogetherConfig, familyInteractActions, familyUserIds.toMutableList())
                }

                if (hasFamilyOption(familyOptions, "familyDonateStep")) {
                    familyDonateStep()
                }

                if (hasFamilyOption(familyOptions, "deliverMsgSend") && familyUserIds.isNotEmpty()) {
                    deliverMsgSend(familyUserIds.toMutableList())
                }

                if (hasFamilyOption(familyOptions, "shareToFriends", "inviteFriendVisitFamily")) {
                    familyShareToFriends(familyUserIds.toMutableList(), familyShareList, familyShareMode)
                }
                if (hasFamilyOption(familyOptions, "ExchangeFamilyDecoration")) {
                    autoExchangeFamilyDecoration()
                }
                runFamilyTaskFlow(taskState)
                familyClaimRewardList()
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private fun runFamilyTaskFlow(taskState: TaskFlowExecutionState, mealOnly: Boolean = false) {
        // 互动前后分别刷新两个列表，同一阶段的动作只提交一次。
        for (listKey in listOf("farmTaskList", "familyTasks")) {
            TaskFlowEngine(object : TaskFlowAdapter {
                override val moduleName = "AntFarm"
                override val flowName = if (listKey == "farmTaskList") "庄园家庭多档任务" else "庄园家庭任务"
                override val stateScope = "庄园家庭任务:$groupId"
                override fun blacklistKey(item: TaskFlowItem, action: TaskFlowAction): String {
                    val key = JSONArray(listOf(stateScope, item.sceneCode, item.id, action.name))
                    if (action == TaskFlowAction.RECEIVE && (item.limit ?: 0) > 1) key.put(item.current)
                    return key.toString()
                }
                override fun query() = JSONObject(
                    if (listKey == "farmTaskList") AntFarmRpcCall.listFarmTask("ANTFARM_FAMILY_TASK")
                    else AntFarmRpcCall.listFamilyTask()
                )
                override fun isQuerySuccess(response: JSONObject): Boolean =
                    ResChecker.checkRes(TAG, response) && response.optJSONArray(listKey) != null

                override fun extractItems(response: JSONObject): List<TaskFlowItem> {
                    val tasks = response.getJSONArray(listKey)
                    return (0 until tasks.length()).mapNotNull { index ->
                        val task = tasks.getJSONObject(index)
                        if (mealOnly && task.optString("taskId") != "TREAT" && task.optString("bizKey") != "TREAT") {
                            return@mapNotNull null
                        }
                        if ((task.optString("taskId") == "FAMILY_SIGN_TASK" ||
                            task.optString("bizKey") == "FAMILY_SIGN_TASK") &&
                            task.optString("taskStatus") == "RECEIVED") {
                            Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_SIGNED)
                        }
                        TaskFlowItem(
                            id = task.getString("taskId"), title = task.optString("title"),
                            status = task.optString("taskStatus"), type = task.optString("taskMode"),
                            sceneCode = "ANTFARM_FAMILY_TASK", raw = task,
                            current = task.optInt("rightsTimes").takeIf { task.has("rightsTimes") },
                            limit = task.optInt("rightsTimesLimit").takeIf { it > 0 },
                            progress = "${task.opt("alreadyReceiveAwardCount")}:${task.opt("alreadyReceiveStageAwardCount")}",
                        )
                    }
                }

                override fun mapPhase(item: TaskFlowItem): TaskFlowPhase = when (item.status) {
                    "RECEIVED" -> TaskFlowPhase.TERMINAL
                    "FINISHED" -> TaskFlowPhase.REWARD_READY
                    "TODO" -> when {
                        // 请客和捐步由各自的家庭互动推进，任务列表只负责回查和领取。
                        item.id in setOf("TREAT", "FAMILY_TREAD_MALL") ||
                            item.raw?.optString("bizKey") in setOf("TREAT", "FAMILY_TREAD_MALL") ->
                            TaskFlowPhase.BUSINESS_ACTION
                        listKey == "farmTaskList" && item.type in setOf("JUMP", "VIEW") ->
                            if (item.current == null || item.limit == null || item.current < item.limit)
                                TaskFlowPhase.READY_TO_COMPLETE else TaskFlowPhase.BUSINESS_ACTION
                        else -> TaskFlowPhase.BUSINESS_ACTION
                    }
                    else -> TaskFlowPhase.UNKNOWN
                }

                override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
                    if (previous.status != "FINISHED") {
                        return previous.current != null && current.current != null && current.current > previous.current
                    }
                    return listOf("alreadyReceiveAwardCount", "alreadyReceiveStageAwardCount").any { field ->
                        val before = previous.raw?.optInt(field, -1) ?: -1
                        before >= 0 && (current.raw?.optInt(field, -1) ?: -1) > before
                    }
                }

                override fun complete(item: TaskFlowItem): TaskFlowActionResult {
                    val raw = AntFarmRpcCall.doFarmTask(item.raw?.optString("bizKey")?.ifBlank { item.id } ?: item.id, item.sceneCode)
                    val response = JSONObject(raw)
                    if (ResChecker.checkRes(TAG, response)) return TaskFlowActionResult.success(progressChanged = false)
                    return TaskFlowActionResult.failure(
                        when {
                            response.optString("resultCode") == "3D26" || !response.optBoolean("retryable", true) ->
                                TaskRpcFailureType.NON_RETRYABLE_INVALID
                            response.optBoolean("retryable") -> TaskRpcFailureType.RETRYABLE_RPC
                            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
                        },
                        code = response.optString("resultCode"),
                        message = formatFamilyTaskFailure(response), rpc = "AntFarmRpcCall.doFarmTask", raw = raw,
                        continueCurrentRoundOnFailure = true,
                    )
                }

                override fun receive(item: TaskFlowItem): TaskFlowActionResult {
                    // 两个列表的展示字段不同，实际领取的是同一任务的同一档。
                    if (!taskState.executedActionKeys.add(blacklistKey(item, TaskFlowAction.RECEIVE))) {
                        return TaskFlowActionResult.success(progressChanged = false).copy(submissionStarted = false)
                    }
                    val raw = AntFarmRpcCall.familyReceiveFarmTaskAward(item.id)
                    val response = JSONObject(raw)
                    if (ResChecker.checkRes(TAG, response)) return TaskFlowActionResult.success(progressChanged = false)
                    return TaskFlowActionResult.failure(
                        when {
                            response.optString("resultCode") == "3D26" || !response.optBoolean("retryable", true) ->
                                TaskRpcFailureType.NON_RETRYABLE_INVALID
                            response.optBoolean("retryable") -> TaskRpcFailureType.RETRYABLE_RPC
                            else -> TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
                        },
                        code = response.optString("resultCode"),
                        message = formatFamilyTaskFailure(response), rpc = "AntFarmRpcCall.familyReceiveFarmTaskAward", raw = raw,
                        continueCurrentRoundOnFailure = true,
                    )
                }

                override fun logInfo(message: String) = Log.farm(message)
                override fun logError(message: String) = Log.error(TAG, message)
            }, executionState = taskState).run()
        }
    }

    /**
     * 家庭签到
     */
    fun familySign() {
        try {
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FAMILY_SIGNED)) return
            val res = JSONObject(AntFarmRpcCall.familyReceiveFarmTaskAward("FAMILY_SIGN_TASK"))
            if (ResChecker.checkRes(TAG, res)) {
                Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_SIGNED)
                Log.farm("家庭任务🏡每日签到")
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    /**
     * 领取家庭奖励
     */
    fun familyClaimRewardList(
        allowSnackExchange: Boolean = false,
        sleepPreparation: Boolean = false,
    ) {
        try {
            var jo = JSONObject(AntFarmRpcCall.familyAwardList())
            if (ResChecker.checkRes(TAG, jo)) {
                val ja = jo.getJSONArray("familyAwardRecordList")
                for (i in 0..<ja.length()) {
                    jo = ja.getJSONObject(i)
                    if (jo.optBoolean("expired") ||
                        jo.optBoolean("received", true) ||
                        jo.has("linkUrl") ||
                        (jo.has("operability") && !jo.getBoolean("operability"))
                    ) {
                        continue
                    }
                    val rightId = jo.getString("rightId")
                    val awardName = jo.getString("awardName")
                    val count = jo.optInt("count", 1)
                    if (jo.optString("awardType") == "ALLPURPOSE" &&
                        AntFarm.instance?.prepareFarmAwardCapacity(count, allowSnackExchange, sleepPreparation) != true
                    ) {
                        Log.farm("家庭奖励[$awardName]饲料容量不足，保留后续领取")
                        continue
                    }
                    val key = "familyAward:$rightId"
                    if (AntFarm.instance?.farmTaskExecutionState?.executedActionKeys?.add(key) == false) continue
                    val receveRes = JSONObject(AntFarmRpcCall.receiveFamilyAward(rightId))
                    if (ResChecker.checkRes(TAG, receveRes)) {
                        Log.farm("家庭奖励[$awardName]领取已受理")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "家庭领取奖励", t)
        }
    }

    /**
     * 顶梁柱
     */
    fun assignFamilyMember(
        jsonObject: JSONObject,
        userIds: MutableList<String>,
        familyAssignStrategy: Int = FamilyAssignStrategy.RANDOM,
    ) {
        try {
            val beAssignUser =
                if (familyAssignStrategy == FamilyAssignStrategy.LOWEST_TODAY_INTIMACY) {
                    selectLowestTodayIntimacyUser(userIds) ?: selectRandomAssignableUser(userIds)
                } else {
                    selectRandomAssignableUser(userIds)
                }
            if (beAssignUser.isNullOrBlank()) {
                Log.farm("家庭任务🏡[使用顶梁柱特权] 无可安排家庭成员，跳过")
                return
            }
            // 随机获取一个任务类型
            val assignConfigList = jsonObject.optJSONArray("assignConfigList")
            if (assignConfigList == null || assignConfigList.length() == 0) {
                Log.farm("家庭任务[使用顶梁柱特权] assignConfigList 为空，跳过")
                return
            }
            val assignConfig = assignConfigList.getJSONObject(RandomUtil.nextInt(0, assignConfigList.length() - 1))
            val assignAction = assignConfig.optString("assignAction")
            val assignDesc = assignConfig.optString("assignDesc", assignAction)
            if (assignAction.isBlank()) {
                Log.farm("家庭任务[使用顶梁柱特权] assignAction 为空，跳过")
                return
            }
            val jo = JSONObject(AntFarmRpcCall.assignFamilyMember(assignAction, beAssignUser))
            if (ResChecker.checkRes(TAG, jo)) {
                val displayName = UserMap.getMaskName(beAssignUser) ?: beAssignUser
                Log.farm("家庭任务🏡[使用顶梁柱特权] $assignDesc -> [$displayName]")
//                val sendRes = JSONObject(AntFarmRpcCall.sendChat(assignConfig.getString("chatCardType"), beAssignUser))
            } else {
                val failMsg =
                    jo
                        .optString("resultDesc")
                        .ifBlank { jo.optString("memo") }
                        .ifBlank { jo.optString("errorMsg") }
                        .ifBlank { jo.toString() }
                Log.farm("家庭任务🏡[使用顶梁柱特权] $assignDesc 失败: $failMsg")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    /**
     * 帮好友喂小鸡
     * @param animals 家庭动物列表
     */
    fun familyFeedFriendAnimal(animals: JSONArray) {
        try {
            val farm = AntFarm.instance ?: run {
                Log.error(TAG, "家庭帮喂未取得庄园实例，停止本轮帮喂")
                TaskExecutionReport.current()?.recordException()
                return
            }
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)) {
                Log.farm("家庭任务帮喂今日次数已达上限，跳过")
                return
            }
            for (i in 0 until animals.length()) {
                if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)) {
                    return
                }
                val animal = animals.getJSONObject(i)
                val status = animal.getJSONObject("animalStatusVO")

                val interactStatus = status.getString("animalInteractStatus")
                val feedStatus = status.getString("animalFeedStatus")

                // 过滤非 HOME / HUNGRY 的
                if (interactStatus != AnimalInteractStatus.HOME.name ||
                    feedStatus != AnimalFeedStatus.HUNGRY.name
                ) {
                    continue
                }

                val groupId = animal.getString("groupId")
                val farmId = animal.getString("farmId")
                val userId = animal.getString("userId")

                // 自己 → 跳过
                if (userId == UserMap.currentUid) {
                    continue
                }

                val flagKey = StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT_PREFIX + userId

                // 如果该用户已经记录今日上限 → 跳过
                if (Status.hasFlagToday(flagKey)) {
                    Log.farm("[$userId] 今日喂鸡次数已达上限（已记录）🥣，跳过")
                    continue
                }

                if (ApplicationHookConstants.isOffline()) return
                val current = farm.syncAnimalStatus(farm.ownerFarmId)
                if (ApplicationHookConstants.isOffline()) return
                val currentStock = current?.optJSONObject("subFarmVO")?.optInt("foodStock", -1) ?: -1
                if (currentStock < 0) {
                    Log.error(TAG, "家庭帮喂前未取得有效饲料库存，停止本轮帮喂")
                    TaskExecutionReport.current()?.recordException()
                    return
                }
                AntFarm.foodStock = currentStock
                val reserved = farm.requiredFarmFoodReserve()
                if (currentStock.toLong() - 180 < reserved) {
                    Log.farm("家庭帮喂需180g，另需保留${reserved}g，当前${currentStock}g，停止本轮帮喂")
                    return
                }
                val jo = JSONObject(AntFarmRpcCall.feedFriendAnimal(farmId, groupId))
                if (ApplicationHookConstants.isOffline()) return

                // 统一错误码检查
                if (!jo.optBoolean("success", false)) {
                    val code = jo.optString("resultCode")
                    val memo = jo.optString("memo")

                    if (code == "391") {
                        // 记录该用户今日不能再喂
                        Status.setFlagToday(flagKey)
                        Status.setFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)
                        Log.farm("[$userId] 今日帮喂次数已达上限🥣，已记录为当日限制")
                    } else if (code == "388" || memo.contains("小鸡太小")) {
                        val maskName = UserMap.getMaskName(userId) ?: userId
                        Log.farm("家庭任务🏠帮喂小鸡🥣[$maskName]跳过：小鸡太小，暂不能投喂")
                    } else {
                        Log.error(TAG, "喂食失败 user=$userId code=$code msg=${jo.optString("memo")}")
                    }
                    if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FEED_FRIEND_LIMIT)) {
                        return
                    }
                    continue
                }

                var remainingFood = jo.optInt("foodStock", -1)
                if (remainingFood < 0) {
                    val refreshed = farm.syncAnimalStatus(farm.ownerFarmId)
                    if (ApplicationHookConstants.isOffline()) return
                    remainingFood = refreshed?.optJSONObject("subFarmVO")?.optInt("foodStock", -1) ?: -1
                }
                if (remainingFood < 0) {
                    Log.error(TAG, "家庭帮喂后未确认剩余饲料，停止本轮帮喂 user=$userId raw=$jo")
                    TaskExecutionReport.current()?.recordException()
                    return
                }
                AntFarm.foodStock = remainingFood
                val maskName = UserMap.getMaskName(userId) ?: userId
                Log.farm("家庭任务🏠帮喂小鸡🥣[$maskName]180g #剩余${remainingFood}g")
                continue
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "familyFeedFriendAnimal err:", t)
            TaskExecutionReport.current()?.recordException()
        }
    }

    /**
     * 请客吃美食
     * @param eatTogetherConfig 美食配置对象
     * @param familyInteractActions 互动功能列表
     * @param familyUserIds 家庭成员列表
     */
    private fun familyEatTogether(
        eatTogetherConfig: JSONObject,
        familyInteractActions: JSONArray,
        familyUserIds: MutableList<String>,
    ) {
        try {
            var isEat = false
            val periodItemList = eatTogetherConfig.optJSONArray("periodItemList")
            if (periodItemList == null || periodItemList.length() == 0) {
                Log.error(TAG, "美食不足,无法请客,请检查小鸡厨房")
                return
            }
            var periodName = ""
            var periodStart = 0L
            val now = System.currentTimeMillis()
            var nextStart = Long.MAX_VALUE
            for (i in 0..<periodItemList.length()) {
                val item = periodItemList.getJSONObject(i)
                val startHour = item.optInt("startHour", -1)
                val startMinute = item.optInt("startMinute", -1)
                val endHour = item.optInt("endHour", -1)
                val endMinute = item.optInt("endMinute", -1)
                if (startHour !in 0..23 || endHour !in 0..23 || startMinute !in 0..59 || endMinute !in 0..59) continue
                val startTime = farmTimeToday(startHour, startMinute)
                val endTime = farmTimeToday(endHour, endMinute)
                if (endTime <= startTime) continue
                nextStart = minOf(nextStart, if (startTime > now) startTime else startTime + 86400000L)
                if (now >= startTime && now < endTime) {
                    periodName = item.optString("periodName")
                    periodStart = startTime
                    isEat = true
                }
            }
            if (nextStart != Long.MAX_VALUE) AntFarm.instance?.deferFarmWork("meal", nextStart)
            val mealFlag = "antFarm::familyMeal::$groupId::$periodStart"
            for (i in 0 until familyInteractActions.length()) {
                val action = familyInteractActions.optJSONObject(i) ?: continue
                if (action.optString("familyInteractType") == "EatTogether" && action.optLong("interactEndTime") > now) {
                    if (isEat && action.optLong("interactStartTime") in periodStart..now &&
                        action.optString("interactUserId") == io.github.aoguai.sesameag.hook.AccountSessionCoordinator.currentUserId()) {
                        Status.setFlagToday(mealFlag)
                    }
                    Log.farm("家庭正在共同用餐，等待下一餐段")
                    return
                }
            }
            if (AntFarm.instance?.farmWorkAttempted?.add("meal") == false || Status.hasFlagToday(mealFlag)) return
            if (!isEat) {
                Log.farm("家庭任务🏠请客吃美食#当前时间不在美食时间段")
                return
            }
            if (Objects.isNull(familyUserIds) || familyUserIds.isEmpty()) {
                Log.farm("家庭成员列表为空,无法请客")
                return
            }
            val array: JSONArray? = queryRecentFarmFood(familyUserIds.size)
            if (array == null) {
                Log.farm("查询最近的几份美食为空,无法请客")
                return
            }
            val jo = JSONObject(AntFarmRpcCall.familyEatTogether(groupId, JSONArray(familyUserIds), array))
            AntFarm.instance?.specialFoodCuisineSnapshot = null
            if (ResChecker.checkRes(TAG, jo)) {
                Log.farm("家庭任务🏠请客" + periodName + "#消耗美食" + familyUserIds.size + "份（最近美食库存与特殊食品/补蛋共用）")
                syncFamilyStatusIntimacy(groupId)
                val after = JSONObject(AntFarmRpcCall.enterFamily())
                val actions = after.optJSONArray("familyInteractActions")
                if (ResChecker.checkRes(TAG, after) && actions != null && (0 until actions.length()).any { index ->
                    val action = actions.optJSONObject(index)
                    action?.optString("familyInteractType") == "EatTogether" && action.optLong("interactEndTime") > now
                }) {
                    Status.setFlagToday(mealFlag)
                } else {
                    Log.farm("家庭请客响应成功但用餐状态未确认，保留待办")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyEatTogether err:", t)
        }
    }

    /**
     * 家庭任务：运动公益捐步（FAMILY_TREAD_MALL）
     */
    private fun familyDonateStep() {
        try {
            val currentUid = UserMap.currentUid
            if (currentUid.isNullOrBlank()) {
                return
            }

            val taskJo = JSONObject(AntFarmRpcCall.listFamilyTask())
            if (!ResChecker.checkRes(TAG, taskJo)) {
                Log.farm("家庭任务🏠捐步做公益#listFamilyTask 调用失败，跳过")
                return
            }

            val familyTasks = taskJo.optJSONArray("familyTasks") ?: return
            var needDonateStep = false
            for (index in 0 until familyTasks.length()) {
                val task = familyTasks.optJSONObject(index) ?: continue
                val bizKey = task.optString("bizKey")
                val taskId = task.optString("taskId")
                if (bizKey != "FAMILY_TREAD_MALL" && taskId != "FAMILY_TREAD_MALL") {
                    continue
                }

                when (task.optString("taskStatus")) {
                    "RECEIVED", "FINISHED" -> {
                        Status.exchangeToday(currentUid)
                        return
                    }

                    "TODO" -> {
                        needDonateStep = true
                    }
                }
                break
            }

            if (!needDonateStep) {
                return
            }

            val currentMemberState =
                findCurrentFamilyMemberState(queryFamilyTreadMillState(), currentUid)
            if (currentMemberState?.optBoolean("alreadyDonate", false) == true) {
                Status.exchangeToday(currentUid)
                Log.farm("家庭任务🏠捐步做公益#家庭页显示今日已捐步，跳过")
                return
            }
            if (currentMemberState != null) {
                if (!currentMemberState.optBoolean("openSportsPolicy", true)) {
                    Log.farm("家庭任务🏠捐步做公益#当前账号未开启运动步数授权，跳过")
                    return
                }
                if (!currentMemberState.optBoolean("treadMillDataShare", true)) {
                    Log.farm("家庭任务🏠捐步做公益#当前账号未开启家庭步数共享，跳过")
                    return
                }
            }

            if (!Status.canExchangeToday(currentUid)) {
                Log.farm("家庭任务🏠捐步做公益#今日已完成，跳过")
                return
            }

            val stepJo = JSONObject(AntSportsRpcCall.queryWalkStep())
            if (!ResChecker.checkRes(TAG, stepJo)) {
                Log.farm("家庭任务🏠捐步做公益#queryWalkStep 调用失败，跳过")
                return
            }

            val produceQuantity = AntSportsRpcCall.extractWalkStepCount(stepJo)
            if (produceQuantity <= 0) {
                Log.farm("家庭任务🏠捐步做公益#当前暂无可捐步数")
                return
            }

            AntSportsRpcCall.walkDonateSignInfo(produceQuantity)
            val donateHomeResponse = AntSportsRpcCall.donateWalkHome(produceQuantity)
            val donateHomeJo = JSONObject(donateHomeResponse)
            if (!donateHomeJo.optBoolean("isSuccess", false)) {
                Log.farm("家庭任务🏠捐步做公益失败: ${donateHomeJo.optString("resultDesc", donateHomeResponse)}")
                return
            }

            val walkDonateHomeModel =
                donateHomeJo.optJSONObject("walkDonateHomeModel") ?: run {
                    Log.farm("家庭任务🏠捐步做公益#donateWalkHome 返回缺少 walkDonateHomeModel，未确认")
                    return
                }
            val walkUserInfoModel = walkDonateHomeModel.optJSONObject("walkUserInfoModel")
            if (walkUserInfoModel == null || !walkUserInfoModel.has("exchangeFlag")) {
                Log.farm("家庭任务🏠捐步做公益#donateWalkHome 返回缺少 exchangeFlag，未确认")
                return
            }

            val donateToken = walkDonateHomeModel.optString("donateToken")
            val activityId =
                walkDonateHomeModel
                    .optJSONObject("walkCharityActivityModel")
                    ?.optString("activityId")
                    .orEmpty()
            if (donateToken.isBlank() || activityId.isBlank()) {
                Log.farm("家庭任务🏠捐步做公益#缺少 donateToken 或 activityId，跳过")
                return
            }

            val exchangeResponse = AntSportsRpcCall.exchange(activityId, produceQuantity, donateToken)
            val exchangeJo = JSONObject(exchangeResponse)
            if (exchangeJo.optBoolean("isSuccess", false)) {
                val donateExchangeResultModel = exchangeJo.optJSONObject("donateExchangeResultModel")
                val userCount = donateExchangeResultModel?.optInt("userCount", produceQuantity) ?: produceQuantity
                val amount = donateExchangeResultModel?.optJSONObject("userAmount")?.optDouble("amount", 0.0) ?: 0.0
                Log.farm("家庭任务🏠捐步做公益🚶[${userCount}步]#兑换已提交${amount}元公益金")
                val updatedMemberState =
                    findCurrentFamilyMemberState(queryFamilyTreadMillState(), currentUid)
                if (updatedMemberState?.optBoolean("alreadyDonate", false) == true) {
                    Status.exchangeToday(currentUid)
                    syncFamilyStatusIntimacy(groupId)
                } else {
                    Log.farm("家庭任务🏠捐步做公益#兑换已提交但家庭状态未确认")
                }
                return
            }

            Log.farm("家庭任务🏠捐步做公益失败: ${exchangeJo.optString("resultDesc", exchangeResponse)}")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyDonateStep err:", t)
        }
    }

    /**
     * 同步家庭亲密度状态
     */
    private fun syncFamilyStatusIntimacy(groupId: String) {
        try {
            val currentUserId = UserMap.currentUid
            if (currentUserId.isNullOrBlank()) {
                return
            }
            val jo = JSONObject(AntFarmRpcCall.syncFamilyStatus(groupId, "INTIMACY_VALUE", currentUserId))
            if (!ResChecker.checkRes(TAG, jo)) {
                Log.farm("家庭任务🏠同步亲密度状态失败")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "syncFamilyStatusIntimacy err:", t)
        }
    }

    /**
     * 从服务端当前可选库存中构造恰好满足请客人数的菜品明细。
     * 保留服务端返回的菜品标识及其余字段，避免把整份库存或本地猜测的菜品提交给请客接口。
     */
    fun queryRecentFarmFood(queryNum: Int): JSONArray? {
        if (queryNum <= 0) {
            return null
        }
        try {
            val preferStock = AntFarm.instance?.specialFoodSelection?.value == 1
            var pageNo = 1
            val candidates = mutableListOf<FamilyCuisineCandidate>()
            val seenCuisineIds = mutableSetOf<String>()
            var totalAvailableCount = 0
            do {
                val jo = JSONObject(AntFarmRpcCall.queryRecentFarmFood(pageNo))
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.error(TAG, "家庭美食库存查询失败 pageNo=$pageNo raw=$jo")
                    return null
                }
                val page = jo.optJSONArray("cuisines") ?: return null
                val previousSize = seenCuisineIds.size
                for (i in 0 until page.length()) {
                    val cuisine = page.optJSONObject(i) ?: continue
                    val cuisineId =
                        sequenceOf(
                            cuisine.optString("cuisineId"),
                            cuisine.optString("cuisineNo"),
                            cuisine.optString("id"),
                        ).firstOrNull { it.isNotBlank() } ?: continue
                    if (!seenCuisineIds.add(cuisineId) || cuisine.optString("cookbookId").startsWith("AIKitchen")) continue
                    val availableCount = cuisine.optInt("count", 0)
                    if (availableCount <= 0) continue
                    totalAvailableCount += availableCount
                    candidates.add(
                        FamilyCuisineCandidate(
                            cuisine = cuisine,
                            cuisineId = cuisineId,
                            availableCount = availableCount,
                            // 仅使用 useFarmFood 回查已学习的收益；未知收益不按零进度猜测。
                            knownEggProduce = AntFarm.instance?.getKnownSpecialFoodProduce(cuisineId),
                        ),
                    )
                }
                if (!jo.optBoolean("hasMore") || !preferStock && totalAvailableCount >= queryNum) break
                if (seenCuisineIds.size == previousSize) {
                    Log.error(TAG, "家庭美食分页无新菜品但仍有后续页 pageNo=$pageNo raw=$jo")
                    return null
                }
                pageNo++
            } while (!ApplicationHookConstants.isOffline())
            if (ApplicationHookConstants.isOffline()) return null
            if (totalAvailableCount < queryNum) {
                Log.farm("家庭任务🏠请客#服务端可选美食库存不足，需要${queryNum}份，缺少${queryNum - totalAvailableCount}份")
                return null
            }

            val candidatesInPriority = if (preferStock) {
                candidates.sortedWith(compareByDescending<FamilyCuisineCandidate> { it.availableCount }.thenBy { it.cuisineId })
            } else {
                candidates.sortedWith(
                    compareByDescending<FamilyCuisineCandidate> { it.availableCount }
                        .thenBy { it.knownEggProduce ?: Double.POSITIVE_INFINITY }
                        .thenBy { it.cuisineId },
                )
            }
            var remainingCount = queryNum
            val selectedCuisines = JSONArray()
            for (candidate in candidatesInPriority) {
                if (remainingCount <= 0) {
                    break
                }
                val selectedCount = min(candidate.availableCount, remainingCount)
                selectedCuisines.put(
                    JSONObject(candidate.cuisine.toString()).put("count", selectedCount),
                )
                remainingCount -= selectedCount
            }
            if (remainingCount == 0) {
                if (selectedCuisines.length() > 1) {
                    Log.farm("家庭任务🏠请客#按库存与已知产蛋进度组合${selectedCuisines.length()}种美食")
                }
                return selectedCuisines
            }
            Log.farm("家庭任务🏠请客#未能构造足量美食组合，需要${queryNum}份，缺少${remainingCount}份")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryRecentFarmFood err:", t)
        }
        return null
    }

    /**
     * 家庭「道早安」任务
     *
     *
     *
     * 1）先通过 familyTaskTips 判断今日是否还有「道早安」任务：
     *    - 请求方法：com.alipay.antfarm.familyTaskTips
     *    - 请求体关键字段：
     *        animals      -> 直接复用 enterFamily 返回的家庭 animals 列表
     *        taskSceneCode-> "ANTFARM_FAMILY_TASK"
     *        sceneCode    -> "ANTFARM"
     *        source       -> "H5"
     *        requestType  -> "NORMAL"
     *        timeZoneId   -> "Asia/Shanghai"
     *    - 响应 familyTaskTips 数组中存在 bizKey="GREETING" 且 taskStatus="TODO" 时，说明可以道早安
     *
     * 2）未完成早安任务时，按顺序调用以下 RPC 获取 AI 文案并发送：
     *    a. com.alipay.antfarm.deliverSubjectRecommend
     *       -> 入参：friendUserIds（家庭其他成员 userId 列表），sceneCode="ChickFamily"，source="H5"
     *       -> 取出：ariverRpcTraceId、eventId、eventName、sceneId、sceneName 等上下文
     *    b. com.alipay.antfarm.DeliverContentExpand
     *       -> 入参：上一步取到的 ariverRpcTraceId / eventId / eventName / sceneId / sceneName 等 + friendUserIds
     *       -> 返回：AI 生成的 content 以及 deliverId
     *    c. com.alipay.antfarm.QueryExpandContent
     *       -> 入参：deliverId
     *       -> 用于再次确认 content 与场景（可选安全校验）
     *    d. com.alipay.antfarm.DeliverMsgSend
     *       -> 入参：content、deliverId、friendUserIds、groupId（家庭 groupId）、sceneCode="ANTFARM"、spaceType="ChickFamily" 等
     *
     *   额外增加保护：
     *  - 仅在每天 06:00~10:00 之间执行
     *  - 每日仅发送一次（本地 Status 标记 + 远端 familyTaskTips 双重判断）
     *  - 自动从家庭成员列表中移除自己，避免接口报参数错误
     *
     * @param familyUserIds 家庭成员 userId 列表（包含自己，方法内部会移除当前账号）
     */
    fun deliverMsgSend(familyUserIds: MutableList<String>) {
        try {
            // 1. 时间窗口控制：仅允许在「早安时间段」内自动发送（06:00 ~ 10:00）
            val now = Calendar.getInstance()
            val startTime =
                Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 6)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
            val endTime =
                Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 10)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
            if (now.before(startTime) || now.after(endTime)) {
                Log.farm("家庭任务🏠道早安#当前时间不在 06:00-10:00，跳过")
                return
            }

            // groupId 是 enterFamily 返回的家庭 ID，如果为空说明当前账号未开通家庭
            if (groupId.isEmpty()) {
                Log.farm("家庭任务🏠道早安#未检测到家庭 groupId，可能尚未加入家庭，跳过")
                return
            }

            // 本地去重：一天只发送一次，避免重复打扰
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FAMILY_DELIVER_MSG_SEND)) {
                Log.farm("家庭任务🏠道早安#今日已在本地发送过，跳过")
                return
            }

            // 2. 远端任务状态校验：确认「道早安」任务是否仍为 TODO
            try {
                val taskTipsRes = JSONObject(AntFarmRpcCall.familyTaskTips(familyAnimals))
                if (!ResChecker.checkRes(TAG, taskTipsRes)) {
                    Log.error(TAG, "家庭任务🏠道早安#familyTaskTips 调用失败，跳过")
                    return
                }

                val taskTips = taskTipsRes.optJSONArray("familyTaskTips")
                if (taskTips == null || taskTips.length() == 0) {
                    // familyTaskTips 为空：要么今天已经完成，要么当前无早安任务
                    Log.farm("家庭任务🏠道早安#远端无 GREETING 任务，可能今日已完成，跳过")
                    Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_DELIVER_MSG_SEND)
                    return
                }

                var hasGreetingTodo = false
                for (i in 0 until taskTips.length()) {
                    val item = taskTips.getJSONObject(i)
                    val bizKey = item.optString("bizKey")
                    val taskStatus = item.optString("taskStatus")
                    if ("GREETING" == bizKey && "TODO" == taskStatus) {
                        hasGreetingTodo = true
                        break
                    }
                }

                if (!hasGreetingTodo) {
                    Log.farm("家庭任务🏠道早安#GREETING 任务非 TODO 状态，跳过")
                    Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_DELIVER_MSG_SEND)
                    return
                }
            } catch (e: Throwable) {
                // safety：远端任务判断异常时，为了避免误刷，多数情况下选择跳过
                Log.printStackTrace(TAG, "familyTaskTips 解析失败，出于安全考虑跳过道早安：", e)
                return
            }

            // 3. 构建好友 userId 列表（去掉自己）
            // 先移除当前用户自己的 ID，否则 DeliverMsgSend 等接口会因为参数不合法而报错
            familyUserIds.remove(UserMap.currentUid)
            if (familyUserIds.isEmpty()) {
                Log.farm("家庭任务🏠道早安#家庭成员仅自己一人，跳过")
                return
            }

            val userIds =
                JSONArray().apply {
                    for (userId in familyUserIds) {
                        put(userId)
                    }
                }

            // 4. 确认 AI 隐私协议（OpenAIPrivatePolicy 抓包见看我.txt 中 deliverChickInfoVO.privatePolicyId）
            val resp0 = JSONObject(AntFarmRpcCall.OpenAIPrivatePolicy())
            if (!ResChecker.checkRes(TAG, resp0)) {
                Log.error(TAG, "家庭任务🏠道早安#OpenAIPrivatePolicy 调用失败")
                return
            }

            // 5. 请求推荐早安场景（deliverSubjectRecommend）以获取事件上下文
            val resp1 = JSONObject(AntFarmRpcCall.deliverSubjectRecommend(userIds))
            if (!ResChecker.checkRes(TAG, resp1)) {
                Log.error(TAG, "家庭任务🏠道早安#deliverSubjectRecommend 调用失败")
                return
            }

            // 提取后续调用所需的关键字段（均为动态值，绝不可写死）
            val ariverRpcTraceId = resp1.getString("ariverRpcTraceId")
            val eventId = resp1.getString("eventId")
            val eventName = resp1.getString("eventName")
            val memo = resp1.optString("memo")
            val resultCode = resp1.optString("resultCode")
            val sceneId = resp1.getString("sceneId")
            val sceneName = resp1.getString("sceneName")
            val success = resp1.optBoolean("success", true)

            // 6. 调用 DeliverContentExpand，实际向 AI 请求生成完整早安文案
            val resp2 =
                JSONObject(
                    AntFarmRpcCall.deliverContentExpand(
                        ariverRpcTraceId,
                        eventId,
                        eventName,
                        memo,
                        resultCode,
                        sceneId,
                        sceneName,
                        success,
                        userIds,
                    ),
                )
            if (!ResChecker.checkRes(TAG, resp2)) {
                Log.error(TAG, "家庭任务🏠道早安#DeliverContentExpand 调用失败")
                return
            }

            val deliverId = resp2.getString("deliverId")

            // 7. 使用 deliverId 再次确认扩展内容，得到最终的早安文案
            val resp3 = JSONObject(AntFarmRpcCall.QueryExpandContent(deliverId))
            val content =
                if (ResChecker.checkRes(TAG, resp3)) {
                    extractGreetingContent(resp3)
                } else {
                    val fallbackContent = extractGreetingContent(resp2)
                    if (fallbackContent.isBlank()) {
                        Log.error(TAG, "家庭任务🏠道早安#QueryExpandContent 调用失败")
                        return
                    }
                    Log.farm("家庭任务🏠道早安#QueryExpandContent 调用失败，已回退到 DeliverContentExpand 文案")
                    fallbackContent
                }
            if (content.isBlank()) {
                Log.error(TAG, "家庭任务🏠道早安#未获取到可发送文案，跳过")
                return
            }

            // 8. 最终发送早安消息：DeliverMsgSend
            val resp4 = JSONObject(AntFarmRpcCall.deliverMsgSend(groupId, userIds, content, deliverId))
            if (ResChecker.checkRes(TAG, resp4)) {
                Log.farm("家庭任务🏠道早安: $content 🌈")
                Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_DELIVER_MSG_SEND)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "deliverMsgSend err:", t)
        }
    }

    /**
     * 好友分享家庭
     * @param familyUserIds 当前家庭成员列表
     * @param familyShareList 好友分享规则
     * @param familyShareMode 规则解析结果的动作模式
     */
    private fun familyShareToFriends(
        familyUserIds: MutableList<String>,
        familyShareList: FriendSelectionModelField,
        familyShareMode: Int,
    ) {
        try {
            if (Status.hasFlagToday(StatusFlags.FLAG_FARM_FAMILY_SHARE_TO_FRIENDS)) {
                return
            }
            if (familyUserIds.size >= FAMILY_MEMBER_LIMIT) {
                Log.farm(
                    "家庭任务🏠分享好友跳过: FAMILY_MEMBER_LIMIT_REACHED " +
                        "familyMemberCount=${familyUserIds.size}",
                )
                return
            }

            val configuredIds = familyShareList.resolvedIds()
            val normalizedMode =
                if (familyShareMode == FamilyShareMode.DONT_INVITE_SELECTED) {
                    FamilyShareMode.DONT_INVITE_SELECTED
                } else {
                    FamilyShareMode.INVITE_SELECTED
                }
            val modeName =
                if (normalizedMode == FamilyShareMode.DONT_INVITE_SELECTED) {
                    "选中不邀请"
                } else {
                    "选中邀请"
                }
            val candidateIds =
                if (normalizedMode == FamilyShareMode.INVITE_SELECTED) {
                    if (configuredIds.isEmpty()) {
                        Log.farm("家庭任务🏠分享好友跳过: NO_CONFIGURED_INVITE_FRIENDS mode=$modeName")
                        return
                    }
                    configuredIds.toList()
                } else {
                    var allUsers = FriendSelectionResolver.availableFriendOptions()
                    if (allUsers.isEmpty()) {
                        FriendRepository.mergeFromUserMap()
                        allUsers = FriendSelectionResolver.availableFriendOptions()
                    }
                    if (allUsers.isEmpty()) {
                        Log.farm(
                            "家庭任务🏠分享好友延后: NO_AVAILABLE_MUTUAL_FRIENDS " +
                                "mode=$modeName familyMemberCount=${familyUserIds.size} excludedCount=${configuredIds.size}",
                        )
                        return
                    }
                    allUsers.map { it.id }.filterNot(configuredIds::contains)
                }
            val familyMemberIds =
                familyUserIds
                    .mapNotNull { it.trim().takeIf { userId -> userId.isNotEmpty() } }
                    .toSet()
            val inviteUserIds =
                candidateIds
                    .asSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .filterNot(familyMemberIds::contains)
                    .distinct()
                    .toList()
                    .shuffled()
                    .take(6)

            if (inviteUserIds.isEmpty()) {
                Log.farm(
                    "家庭任务🏠分享好友延后: NO_ELIGIBLE_FAMILY_FRIENDS " +
                        "mode=$modeName configuredCount=${configuredIds.size} " +
                        "candidateCount=${candidateIds.size} familyMemberCount=${familyMemberIds.size}",
                )
                return
            }

            val inviteList = JSONArray()
            inviteUserIds.forEach(inviteList::put)
            Log.farm(
                "家庭任务🏠分享好友提交: mode=$modeName configuredCount=${configuredIds.size} " +
                    "inviteCount=${inviteList.length()}",
            )

            val jo = JSONObject(AntFarmRpcCall.inviteFriendVisitFamily(inviteList))
            when (AntFarmRpcCall.confirmFamilyInviteVisitOutcome(jo)) {
                AntFarmRpcCall.FamilyInviteVisitOutcome.SUBMITTED -> {
                    Log.farm("家庭任务🏠分享好友")
                    Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_SHARE_TO_FRIENDS)
                    syncFamilyStatusIntimacy(groupId)
                }

                AntFarmRpcCall.FamilyInviteVisitOutcome.ALREADY_COMPLETED_CONFIRMED -> {
                    Log.farm("家庭任务🏠分享好友已完成，家庭任务快照已确认")
                    Status.setFlagToday(StatusFlags.FLAG_FARM_FAMILY_SHARE_TO_FRIENDS)
                    syncFamilyStatusIntimacy(groupId)
                }

                AntFarmRpcCall.FamilyInviteVisitOutcome.RETRY_LATER -> {
                    Log.farm("家庭任务🏠分享好友未确认完成，保留后续重试: $jo")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyShareToFriends err:", t)
        }
    }

    /**
     * 自动购买家具
     */
    fun autoExchangeFamilyDecoration() {
        Log.farm("[家庭装扮] 启动分类购买任务...")
        try {
            // 获取活动 ID
            val familyRes = AntFarmRpcCall.enterFamily()
            val familyJo = JSONObject(familyRes)
            if (!ResChecker.checkRes(TAG, familyJo)) return

            val activityId = familyJo.optString("decorationCoinActivityId", "20250808")
            Log.farm("[家庭装扮] 当前活动 ID: $activityId")
            val todayFlag = StatusFlags.FLAG_FARM_FAMILY_DECORATION_CHECK_DONE_PREFIX + activityId
            if (Status.hasFlagToday(todayFlag)) {
                Log.farm("[家庭装扮] 今日已完成活动检查，跳过 activityId=$activityId")
                return
            }

            // 分类列表
            val labelTypes =
                listOf(
                    "",
                    "recentlyAdded",
                    "sofa",
                    "seat2",
                    "seat4",
                    "seat5",
                    "seat3",
                    "curtain",
                    "table",
                    "carpet",
                    "mattress",
                    "bed3",
                    "bed4",
                    "bed5",
                    "ceiling",
                    "windowView",
                    "firstFloor",
                    "firstWall",
                    "secondFloor",
                    "secondWall",
                    "leftWallDecoration",
                    "rightWallDecoration",
                    "treadmill",
                    "slide",
                )

            var currentBalance = 0
            val purchasedDecorationKeys = LinkedHashSet<String>()
            var scanCompleted = true
            var purchasedCount = 0

            labelLoop@ for (label in labelTypes) {
                var startIndex = 0
                var hasMore = true
                Log.farm("[家庭装扮] 正在检查分类: ${if (label.isEmpty()) "新品" else label}")

                while (hasMore) {
                    val itemListRes = AntFarmRpcCall.getFitmentItemList(activityId, 10, label, startIndex)
                    val itemJo = JSONObject(itemListRes)
                    if (!ResChecker.checkRes(TAG, itemJo)) {
                        scanCompleted = false
                        break@labelLoop
                    }

                    // 解析实时装修金余额
                    val accountInfo = itemJo.optJSONObject("mallAccountInfoVO")
                    val holdingCount = accountInfo?.optJSONObject("holdingCount")
                    if (holdingCount == null || !holdingCount.has("cent")) {
                        scanCompleted = false
                        Log.error(TAG, "[家庭装扮] 缺少装修金余额字段，今日不落完成标识")
                        break@labelLoop
                    }
                    currentBalance = holdingCount.optInt("cent")

                    val items = itemJo.optJSONArray("itemInfoVOList")
                    val hasMoreField = itemJo.optBoolean("hasMore", false)
                    if (items == null || items.length() == 0 && hasMoreField) {
                        scanCompleted = false
                        Log.error(TAG, "[家庭装扮] 商品列表缺失或非末页为空: label=$label startIndex=$startIndex count=${items?.length()} hasMore=$hasMoreField，今日不落完成标识")
                        break@labelLoop
                    }
                    if (items.length() == 0) break

                    for (j in 0 until items.length()) {
                        val item = items.getJSONObject(j)
                        val spuId = item.getString("spuId")
                        val spuName = item.optString("spuName", spuId)

                        val itemStatusList = item.optJSONArray("itemStatusList")
                        val canBuy = itemStatusList == null || itemStatusList.length() == 0
                        val minPrice = item.optJSONObject("minPrice")
                        val price = minPrice?.takeIf { it.has("cent") }?.optInt("cent")

                        if (canBuy && price == null) {
                            scanCompleted = false
                            Log.error(TAG, "[家庭装扮] 未拥有家具[$spuName]缺少价格字段，今日不落完成标识")
                            break@labelLoop
                        }

                        if (canBuy && price != null && currentBalance >= price) {
                            val skuList = item.optJSONArray("skuModelList")
                            if (skuList != null && skuList.length() > 0) {
                                val skuId = skuList.getJSONObject(0).getString("skuId")
                                val exchangeKey = "$spuId|$skuId|$activityId"
                                if (purchasedDecorationKeys.contains(exchangeKey)) {
                                    Log.farm("[家庭装扮] 跳过已购买家具: $spuName")
                                    continue
                                }
                                Log.farm("[家庭装扮] 发现未拥有家具: $spuName")

                                val exchangeRes = AntFarmRpcCall.exchangeBenefit(spuId, skuId, activityId)
                                val exchangeJo = JSONObject(exchangeRes)

                                if (ResChecker.checkRes(TAG, exchangeJo)) {
                                    val confirmation = confirmFamilyDecorationExchange(
                                        activityId = activityId,
                                        label = label,
                                        startIndex = startIndex,
                                        spuId = spuId,
                                        balanceBefore = currentBalance,
                                        price = price,
                                    )
                                    if (!confirmation.confirmed) {
                                        scanCompleted = false
                                        Log.error(TAG, "家庭装扮[$spuName]购买成功但服务端回查未确认，今日不落完成标识")
                                        break@labelLoop
                                    }
                                    Log.farm("家庭装扮💸#成功购买[$spuName]#消耗[${price / 100}装修金]")
                                    purchasedDecorationKeys.add(exchangeKey)
                                    purchasedCount++
                                    currentBalance = confirmation.balanceCent ?: (currentBalance - price)
                                }
                            } else {
                                scanCompleted = false
                                Log.error(TAG, "[家庭装扮] 未拥有家具[$spuName]缺少skuId，今日不落完成标识")
                                break@labelLoop
                            }
                        }
                    }

                    val nextIndex = itemJo.optInt("nextStartIndex", -1)
                    if (hasMoreField) {
                        if (nextIndex <= startIndex) {
                            scanCompleted = false
                            Log.error(TAG, "[家庭装扮] 分页未前进: label=$label startIndex=$startIndex nextStartIndex=$nextIndex hasMore=$hasMoreField，今日不落完成标识")
                            break@labelLoop
                        }
                        startIndex = nextIndex
                    } else {
                        hasMore = false
                    }
                }
            }
            if (scanCompleted) {
                Status.setFlagToday(todayFlag)
            }
            Log.farm("[家庭装扮] 全量检查任务执行完毕")
            if (scanCompleted) {
                Log.farm("[家庭装扮] 今日检查已确认完成，购买${purchasedCount}件，剩余装修金${currentBalance / 100}")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "autoExchangeFamilyDecoration 失败", t)
        }
    }

    private fun confirmFamilyDecorationExchange(
        activityId: String,
        label: String,
        startIndex: Int,
        spuId: String,
        balanceBefore: Int,
        price: Int,
    ): DecorationExchangeConfirmation {
        return try {
            val response = JSONObject(AntFarmRpcCall.getFitmentItemList(activityId, 10, label, startIndex))
            if (!ResChecker.checkRes(TAG, response)) {
                return DecorationExchangeConfirmation(false, null)
            }
            val balance = response.optJSONObject("mallAccountInfoVO")
                ?.optJSONObject("holdingCount")
                ?.optInt("cent")
            val itemList = response.optJSONArray("itemInfoVOList")
            var statusConfirmed = false
            if (itemList != null) {
                for (index in 0 until itemList.length()) {
                    val item = itemList.optJSONObject(index) ?: continue
                    if (item.optString("spuId") != spuId) continue
                    val itemStatusList = item.optJSONArray("itemStatusList")
                    statusConfirmed = itemStatusList != null && itemStatusList.length() > 0
                    break
                }
            }
            val balanceConfirmed = price > 0 && balance != null && balance <= balanceBefore - price
            DecorationExchangeConfirmation(statusConfirmed || balanceConfirmed, balance)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "confirmFamilyDecorationExchange 失败", t)
            DecorationExchangeConfirmation(false, null)
        }
    }

    /**
     * 通用时间差格式化（自动区分过去/未来）
     * @param diffMillis 任意时间戳（毫秒）
     * @return 易读字符串，如 "刚刚", "5分钟后", "3天前"
     */
    fun formatDuration(diffMillis: Long): String {
        val absSeconds = abs(diffMillis) / 1000

        val (value, unit) =
            when {
                absSeconds < 60 -> Pair(absSeconds, "秒")
                absSeconds < 3600 -> Pair(absSeconds / 60, "分钟")
                absSeconds < 86400 -> Pair(absSeconds / 3600, "小时")
                absSeconds < 2592000 -> Pair(absSeconds / 86400, "天")
                absSeconds < 31536000 -> Pair(absSeconds / 2592000, "个月")
                else -> Pair(absSeconds / 31536000, "年")
            }

        return when {
            absSeconds < 1 -> "刚刚"
            diffMillis > 0 -> "$value$unit 后"
            else -> "$value$unit 前"
        }
    }
}
