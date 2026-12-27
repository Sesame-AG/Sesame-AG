package io.github.aoguai.sesameag.task.antOcean

import io.github.aoguai.sesameag.task.antFarm.AntFarmRpcCall

import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.entity.AlipayBeach
import io.github.aoguai.sesameag.entity.friend.FriendCapabilityState
import io.github.aoguai.sesameag.hook.Toast
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.model.BaseModel
import io.github.aoguai.sesameag.model.ModelFields
import io.github.aoguai.sesameag.model.ModelGroup
import io.github.aoguai.sesameag.model.modelFieldExt.BooleanModelField
import io.github.aoguai.sesameag.model.modelFieldExt.ChoiceModelField
import io.github.aoguai.sesameag.model.modelFieldExt.FriendSelectionModelField
import io.github.aoguai.sesameag.model.modelFieldExt.SelectAndCountModelField
import io.github.aoguai.sesameag.model.withDesc
import io.github.aoguai.sesameag.task.ModelTask
import io.github.aoguai.sesameag.task.TaskCommon
import io.github.aoguai.sesameag.task.TaskStatus
import io.github.aoguai.sesameag.task.antForest.AntForest
import io.github.aoguai.sesameag.task.common.DeferredReason
import io.github.aoguai.sesameag.task.common.GameCenterPlayRpcCall
import io.github.aoguai.sesameag.task.common.NonDurationGameTask
import io.github.aoguai.sesameag.task.common.TaskFlowAction
import io.github.aoguai.sesameag.task.common.TaskFlowActionResult
import io.github.aoguai.sesameag.task.common.TaskFlowAdapter
import io.github.aoguai.sesameag.task.common.TaskFlowEngine
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.task.common.TaskFlowItem
import io.github.aoguai.sesameag.task.common.TaskFlowPhase
import io.github.aoguai.sesameag.task.common.TaskFlowRunResult
import io.github.aoguai.sesameag.task.common.TaskRpcFailureType
import io.github.aoguai.sesameag.task.exchange.ExchangeEffectNeed
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenishResult
import io.github.aoguai.sesameag.task.exchange.ExchangeReplenisher
import io.github.aoguai.sesameag.util.FriendGuard
import io.github.aoguai.sesameag.util.JsonUtil
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.ResChecker
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.TimeUtil
import io.github.aoguai.sesameag.util.friend.FriendCapabilityRecorder
import io.github.aoguai.sesameag.util.maps.BeachMap
import io.github.aoguai.sesameag.util.maps.IdMapManager
import io.github.aoguai.sesameag.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.HashSet

class AntOcean : ModelTask() {
    /**
     * 申请动作枚举
     */
    enum class ApplyAction(
        val code: Int,
        val desc: String,
    ) {
        AVAILABLE(0, "可用"),
        NO_STOCK(1, "无库存"),
        ENERGY_LACK(2, "能量不足"),
        ;

    }

    /**
     * 保护类型接口常量
     */
    object ProtectType {
        const val DONT_PROTECT = 0
        const val PROTECT_ALL = 1
        const val PROTECT_BEACH = 2
        val nickNames = arrayOf("不保护", "保护全部", "仅保护沙滩")
    }

    /**
     * 清理类型接口常量
     */
    object CleanOceanType {
        const val CLEAN = 0
        const val DONT_CLEAN = 1
        val nickNames = arrayOf("选中清理", "选中不清理")
    }

    companion object {
        private const val TAG = "AntOcean"
        private const val TASK_BLACKLIST_MODULE = "神奇海洋"
        private const val AI_FISH_SCENE_CODE = "ANTAIFISH"
        private const val AI_FISH_RESTORE_SCENE_CODE = "ANTAIFISH_RESCUE_AND_RESTORE"
        private const val AI_FISH_STATUS_DEFAULT = "DEFAULT_AI_FISH"
        private const val AI_FISH_STATUS_CAPTURED = "CAPTURED"
        private const val AI_FISH_IMAGE_URL =
            "https://mdn.alipayobjects.com/afts/img/Sf7tTLHp8D4AAAAAQIAAAAgA9KBtAQJr/original?bz=ai_fish"

        /**
         * 保护类型字段（静态）
         */
        private var userprotectType: ChoiceModelField? = null
    }

    private data class OceanCultivation(
        val cultivationCode: String,
        val templateSubType: String,
        val projectCode: String,
        val cultivationName: String,
        val applyAction: String,
        val energy: Int,
    ) {
        fun matchesProtectionType(protectionType: Int): Boolean =
            when (protectionType) {
                ProtectType.PROTECT_ALL -> true
                ProtectType.PROTECT_BEACH -> templateSubType == "BEACH"
                else -> false
            }
    }

    private data class SeaAreaAdvanceState(
        val hasOpenedUnfinishedExtraCollect: Boolean,
        val canCreateExtraCollect: Boolean,
        val hasPendingLockedSeaArea: Boolean,
        val allOpenedSeaAreasCompleted: Boolean,
    ) {
        val canRepairNextSeaArea: Boolean
            get() =
                allOpenedSeaAreasCompleted &&
                    hasPendingLockedSeaArea &&
                    !hasOpenedUnfinishedExtraCollect &&
                    !canCreateExtraCollect

        val currentChapterFullyCompleted: Boolean
            get() =
                allOpenedSeaAreasCompleted &&
                    !hasPendingLockedSeaArea &&
                    !hasOpenedUnfinishedExtraCollect &&
                    !canCreateExtraCollect
    }

    private data class FishPropTarget(
        val name: String,
        val order: Int,
        val pieceIds: LinkedHashSet<Int>,
    )

    private data class FriendCleanAttemptResult(
        val cleaned: Boolean,
        val limitReached: Boolean = false,
        val stopResponse: JSONObject? = null,
    )

    private enum class OceanNoticeScene {
        HOME_FULL,
        TASK_AND_GAME,
        GAME_ONLY,
    }

    /**
     * 海洋任务
     */
    private var dailyOceanTask: BooleanModelField? = null
    private var oceanTaskExecutionState = TaskFlowExecutionState()

    /**
     * 清理 | 开启
     */
    private var cleanOcean: BooleanModelField? = null

    /**
     * 清理 | 动作
     */
    private var cleanOceanType: ChoiceModelField? = null

    /**
     * 清理 | 好友列表
     */
    private var cleanOceanList: FriendSelectionModelField? = null

    /**
     * 清理 | 帮助好友
     */
    private var cleanOceanFriend: BooleanModelField? = null

    /**
     * 神奇海洋 | 制作万能拼图
     */
    private var exchangeProp: BooleanModelField? = null

    /**
     * 神奇海洋 | 使用万能拼图
     */
    private var usePropByType: BooleanModelField? = null

    /**
     * 保护 | 海洋列表
     */
    private var protectOceanList: SelectAndCountModelField? = null

    private var PDL_task: BooleanModelField? = null
    private var aiFishEnable: BooleanModelField? = null
    private var aiFishAutoTask: BooleanModelField? = null
    private var aiFishExchangeCertificate: BooleanModelField? = null

    private val loggedMessages = HashSet<String>()

    private fun buildOceanTaskBizKey(
        sceneCode: String,
        taskType: String,
        taskTitle: String,
    ): String = "$sceneCode|$taskType|$taskTitle"

    private var currentOceanUserId: String? = null
    private var currentSeaAreaCode: String? = null
    private var lastKnownRubbishNumber: Int = -1
    private var selfOceanCleanRetried = false
    private var oceanHomeRefreshNeeded = false

    override fun getName(): String = "海洋"

    override fun getGroup(): ModelGroup = ModelGroup.FOREST

    override fun getIcon(): String = "AntOcean.png"

    override fun getFields(): ModelFields {
        val modelFields = ModelFields()
        modelFields.addField(
            BooleanModelField("dailyOceanTask", "海洋任务 | 开启", false)
                .withDesc(
                    "完成海洋每日任务并领取碎片等奖励。需要帮好友清理的任务还受清理设置限制。",
                ).also { dailyOceanTask = it },
        )
        modelFields.addField(
            BooleanModelField("cleanOcean", "清理 | 开启", false)
                .withDesc(
                    "清理自己海域的垃圾。要帮好友清理，还需打开“帮助好友”。",
                ).also { cleanOcean = it },
        )
        modelFields.addField(
            ChoiceModelField(
                "cleanOceanType",
                "清理 | 动作",
                CleanOceanType.CLEAN,
                CleanOceanType.nickNames,
            ).withDesc("“选中清理”只帮名单中的好友；“选中不清理”会帮名单以外的好友。").also { cleanOceanType = it },
        )
        modelFields.addField(
            FriendSelectionModelField(
                "cleanOceanList",
                "清理 | 好友列表",
            ).withDesc("按上方动作选择要帮助或跳过的好友。选中不清理时，空名单表示不排除任何好友。").also { cleanOceanList = it },
        )
        modelFields.addField(
            BooleanModelField("cleanOceanFriend", "清理 | 帮助好友", false)
                .withDesc(
                    "需同时开启清理。按好友名单帮助清理海域，成功后还可能向好友赠送碎片。",
                ).also { cleanOceanFriend = it },
        )
        modelFields.addField(
            BooleanModelField("exchangeProp", "万能拼图 | 制作", false)
                .withDesc(
                    "用重复的海洋碎片制作万能拼图。想保留重复碎片时请关闭。",
                ).also { exchangeProp = it },
        )
        modelFields.addField(
            BooleanModelField("usePropByType", "万能拼图 | 使用", false)
                .withDesc(
                    "当万能拼图足以补齐鱼类所缺碎片时，自动消耗拼图完成合成。",
                ).also { usePropByType = it },
        )
        modelFields.addField(
            ChoiceModelField(
                "userprotectType",
                "海洋生态保护 | 范围",
                ProtectType.DONT_PROTECT,
                ProtectType.nickNames,
            ).withDesc("可关闭申请，或从所选项目中申请全部类型或仅沙滩项目。申请会消耗能量。").also { userprotectType = it },
        )
        modelFields.addField(
            SelectAndCountModelField(
                "protectOceanList",
                "海洋生态保护 | 列表与目标证书数",
                LinkedHashMap(),
                AlipayBeach::getListAsMapperEntity,
            ).withDesc("填写各项目希望持有的证书总数，不是每天新增的数量。达到目标或填 0 后不再申请。").also { protectOceanList = it },
        )
        modelFields.addField(
            BooleanModelField("PDL_task", "潘多拉任务 | 开启", false)
                .withDesc(
                    "单独完成潘多拉活动任务并领取奖励，无需开启每日海洋任务。",
                ).also { PDL_task = it },
        )
        modelFields.addField(
            BooleanModelField("aiFishEnable", "海洋摸鱼 | 开启", false)
                .withDesc(
                    "会尝试开通画鱼、解救被困的鱼，并用掉可用的摸鱼次数。",
                ).also { aiFishEnable = it },
        )
        modelFields.addField(
            BooleanModelField("aiFishAutoTask", "海洋摸鱼 | 自动做任务", false)
                .withDesc(
                    "开启“海洋摸鱼”后，额外做任务并领奖，获得更多摸鱼机会。",
                ).also { aiFishAutoTask = it },
        )
        modelFields.addField(
            BooleanModelField("aiFishExchangeCertificate", "海洋摸鱼 | 自动兑换科学证书", false)
                .withDesc("开启“海洋摸鱼”后，自动兑换当前等级可领取的科学证书。")
                .also { aiFishExchangeCertificate = it },
        )
        return modelFields
    }

    override fun check(): Boolean =
        when {
            TaskCommon.IS_ENERGY_TIME -> {
                Log.ocean("⏸ 当前为只收能量时间【" + BaseModel.energyTime.value + "】，停止执行" + getName() + "任务！")
                false
            }

            TaskCommon.IS_MODULE_SLEEP_TIME -> {
                Log.ocean("💤 模块休眠时间【" + BaseModel.modelSleepTime.value + "】停止执行" + getName() + "任务！")
                false
            }

            else -> {
                true
            }
        }

    override suspend fun runSuspend() {
        try {
            Log.ocean("执行开始-" + getName())
            loggedMessages.clear()
            currentOceanUserId = null
            currentSeaAreaCode = null
            lastKnownRubbishNumber = -1
            selfOceanCleanRetried = false
            oceanHomeRefreshNeeded = false
            oceanTaskExecutionState = TaskFlowExecutionState()
            if (!queryOceanStatus()) {
                return
            }

            if (dailyOceanTask?.value == true) {
                receiveTaskAward() // 先推进任务接口，避免好友清理真实次数先被消耗
            }
            queryHomePage()

            if (dailyOceanTask?.value == true) {
                receiveTaskAward() // 统一回查主页、清理和公告带来的任务进展
            }

            if (userprotectType?.value != ProtectType.DONT_PROTECT) {
                protectOcean() // 保护
            }

            // 日常清理和任务奖励完成后，先做一轮当前系列直连合成。
            querySeaAreaDetailList(allowAdvance = false)

            // 制作万能碎片
            if (exchangeProp?.value == true) {
                exchangeProp()
            }

            // 使用万能拼图
            if (usePropByType?.value == true) {
                usePropByType()
            }

            if (PDL_task?.value == true) {
                doOceanPDLTask() // 潘多拉任务领取
            }
            // 所有清理、任务、万能拼图处理完成后，再统一推进当前海域/系列。
            querySeaAreaDetailList(allowAdvance = true)

            if (aiFishEnable?.value == true) {
                runAiFish()
            }
        } catch (e: CancellationException) {
            Log.runtime(TAG, "AntOcean 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.runtime(TAG, "start.run err:")
            Log.printStackTrace(TAG, t)
        } finally {
            Log.ocean("执行结束-" + getName())
        }
    }

    /**
     * 刷新当前服务端可申请的海洋生态项目。缓存键必须与详情、申请 RPC 的
     * cultivationCode 一致，避免配置项把展示字段误当成行为参数。
     */
    fun initBeach() {
        val beachMap = IdMapManager.getInstance(BeachMap::class.java)
        try {
            val response = AntOceanRpcCall.queryCultivationList()
            val jsonResponse = JsonUtil.parseJSONObjectOrNull(response) ?: return
            if (!ResChecker.checkRes(TAG, jsonResponse)) {
                Log.runtime(TAG, "刷新海洋生态候选失败: ${jsonResponse.optString("resultDesc", "未知错误")}")
                return
            }
            val cultivationList =
                jsonResponse.optJSONArray("cultivationItemVOList") ?: run {
                    Log.runtime(TAG, "刷新海洋生态候选失败: 缺少cultivationItemVOList")
                    return
                }

            beachMap.clear()
            var availableCount = 0
            for (i in 0 until cultivationList.length()) {
                val cultivation = parseOceanCultivation(cultivationList.optJSONObject(i)) ?: continue
                if (cultivation.applyAction != ApplyAction.AVAILABLE.name) {
                    continue
                }
                beachMap.add(
                    cultivation.cultivationCode,
                    "${cultivation.cultivationName}(${cultivation.energy}g)",
                )
                availableCount++
            }
            beachMap.save()
            Log.runtime(TAG, "刷新海洋生态候选成功[$availableCount]")
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "刷新海洋生态候选JSON错误：", e)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "刷新海洋生态候选出错", e)
        }
    }

    private fun parseOceanCultivation(item: JSONObject?): OceanCultivation? {
        if (item == null) {
            return null
        }
        val cultivationCode = item.optString("cultivationCode").trim()
        val projectCode =
            item
                .optJSONObject("projectConfigVO")
                ?.optString("code")
                .orEmpty()
                .trim()
        if (cultivationCode.isEmpty() || projectCode.isEmpty()) {
            Log.runtime(
                TAG,
                "跳过缺少海洋生态身份字段的候选[cultivationCode=$cultivationCode, projectCode=$projectCode]",
            )
            return null
        }
        return OceanCultivation(
            cultivationCode = cultivationCode,
            templateSubType = item.optString("templateSubType").trim(),
            projectCode = projectCode,
            cultivationName = item.optString("cultivationName", cultivationCode),
            applyAction = item.optString("applyAction").trim(),
            energy = item.optInt("energy", 0),
        )
    }

    private suspend fun queryOceanStatus(): Boolean {
        return try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryOceanStatus()) ?: return false
            if (ResChecker.checkRes(TAG, jo)) {
                if (!jo.optBoolean("opened", false)) {
                    Log.ocean("神奇海洋🌊[未开通或未完成引导，本轮跳过]")
                    false
                } else {
                    initBeach()
                    true
                }
            } else {
                false
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryOceanStatus err:")
            Log.printStackTrace(TAG, t)
            false
        }
    }

    private fun queryHomePageData(showTaskPanel: Boolean = false): JSONObject? {
        val joHomePage = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryHomePage(showTaskPanel)) ?: return null
        if (!ResChecker.checkRes(TAG, joHomePage)) {
            Log.runtime(TAG, extractOceanResultDesc(joHomePage))
            return null
        }
        return joHomePage
    }

    private fun rememberSelfOceanState(userInfoVO: JSONObject?) {
        if (userInfoVO == null) {
            return
        }
        val userId = userInfoVO.optString("userId")
        if (userId.isNotBlank()) {
            currentOceanUserId = userId
        }
        if (userInfoVO.has("rubbishNumber")) {
            lastKnownRubbishNumber = userInfoVO.optInt("rubbishNumber", 0).coerceAtLeast(0)
        }
    }

    private fun rememberCurrentSeaAreaCode(container: JSONObject?) {
        val seaAreaCode = extractCurrentSeaAreaCode(container)
        if (seaAreaCode.isNotBlank()) {
            currentSeaAreaCode = seaAreaCode
        }
    }

    private fun extractCurrentSeaAreaCode(container: JSONObject?): String {
        if (container == null) {
            return ""
        }
        listOf(
            container.optJSONObject("displaySeaAreaVO")?.optString("code").orEmpty(),
            container.optJSONObject("currentSeaAreaVO")?.optString("code").orEmpty(),
            container.optJSONObject("seaAreaVO")?.optString("code").orEmpty(),
            container.optString("currentSeaAreaCode"),
        ).firstOrNull { it.isNotBlank() }?.let { return it }

        val seaAreaVOs = container.optJSONArray("seaAreaVOs") ?: return ""
        for (index in 0 until seaAreaVOs.length()) {
            val seaAreaVO = seaAreaVOs.optJSONObject(index) ?: continue
            if (!isSeaAreaLocked(seaAreaVO)) {
                return seaAreaVO.optString("code")
            }
        }
        return seaAreaVOs.optJSONObject(0)?.optString("code").orEmpty()
    }

    private fun buildOceanMiscQueryBizTypes(includeActivityProbe: Boolean): List<String> =
        if (includeActivityProbe) {
            listOf(
                "KNOWLEDGE_TIPS",
                "EMERGENCY",
                "HOME_TIPS_REFRESH",
                "NEW_SEA_AREA_CAN_BE_REPAIRED_TIP",
            )
        } else {
            listOf("HOME_TIPS_REFRESH")
        }

    private fun buildNoticeRequest(
        noticeType: String,
        fromAct: String? = null,
    ): JSONObject =
        JSONObject().apply {
            put("needDetail", false)
            put("noticeType", noticeType)
            if (!fromAct.isNullOrBlank()) {
                put("extInfo", JSONObject().put("fromAct", fromAct))
            }
        }

    private fun buildOceanNoticeReqList(scene: OceanNoticeScene): JSONArray {
        val requests = JSONArray()
        when (scene) {
            OceanNoticeScene.HOME_FULL -> {
                requests.put(buildNoticeRequest("INDEX_TASK_NOTICE", fromAct = "dynamic_task"))
                requests.put(buildNoticeRequest("CULTIVATION_LIST_ENTRANCE"))
                requests.put(buildNoticeRequest("INDEX_GAME_ENTRY_NOTICE"))
                requests.put(buildNoticeRequest("INTERACT_RECEIVE_PIECE"))
            }

            OceanNoticeScene.TASK_AND_GAME -> {
                requests.put(buildNoticeRequest("INDEX_TASK_NOTICE", fromAct = "dynamic_task"))
                requests.put(buildNoticeRequest("INDEX_GAME_ENTRY_NOTICE"))
            }

            OceanNoticeScene.GAME_ONLY -> {
                requests.put(buildNoticeRequest("INDEX_GAME_ENTRY_NOTICE"))
            }
        }
        return requests
    }

    private fun logOceanActivityEntranceDetected() {
        logOceanTaskOnce("神奇海洋🌊[检测到海洋活动入口]")
    }

    private fun extractOceanResultDesc(jo: JSONObject): String =
        jo.optString("resultDesc").ifBlank {
            jo.optString("memo").ifBlank {
                jo.optString("desc").ifBlank {
                    jo.optString("errorMsg").ifBlank {
                        jo.toString()
                    }
                }
            }
        }

    private fun isHelpCleanLimit(jo: JSONObject): Boolean {
        val resultCode = extractOceanTaskFailureCode(jo)
        return resultCode == "HELP_CLEAN_LIMIT" || resultCode == "HELP_CLEAN_ALL_FRIEND_LIMIT"
    }

    private fun isOceanFriendNotOpen(jo: JSONObject): Boolean {
        val resultCode = extractOceanTaskFailureCode(jo)
        return resultCode == "USER_NOT_OPEN" || resultCode == "NOT_OPEN"
    }

    private fun markHelpCleanLimit(jo: JSONObject) {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) {
            return
        }
        Status.setFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)
        Log.ocean("神奇海洋🌊今日帮助清理已达上限：${extractOceanResultDesc(jo)}")
    }

    private fun isSelfCleanTask(taskType: String): Boolean = taskType == "CLEAN_RUBBISH_2_EVERY_DAY"

    private fun isHelpFriendCleanTask(taskType: String): Boolean {
        val normalizedTaskType = taskType.uppercase()
        return normalizedTaskType.contains("HELP_CLEAN") ||
            normalizedTaskType.contains("FRIENDRUBBISHCLEAN") ||
            normalizedTaskType.contains("FRIEND_RUBBISH_CLEAN") ||
            normalizedTaskType.contains("CLEAN_FRIEND")
    }

    private fun isConsecutiveVisitTask(
        taskType: String,
    ): Boolean = taskType == "VISISIT_3DAYS_CONSECUTIVE"

    private fun isOceanQuestionTask(taskType: String): Boolean = taskType == "ANTOCEAN_DATI_PINTU_722_new"

    private fun isOceanActionTask(
        taskType: String,
    ): Boolean =
        !isHelpFriendCleanTask(taskType) &&
            (
                isSelfCleanTask(taskType) ||
                    taskType.startsWith("CLEAN_")
            )

    private fun markOceanHomeRefreshNeeded() {
        oceanHomeRefreshNeeded = true
    }

    private suspend fun refreshOceanHomeIfNeeded(reason: String) {
        if (!oceanHomeRefreshNeeded) {
            return
        }
        oceanHomeRefreshNeeded = false
        val refreshedHomePage = queryHomePageData(showTaskPanel = true)
        if (refreshedHomePage == null) {
            Log.runtime(TAG, "神奇海洋🌊[$reason]刷新主页失败，保留当前收球结果")
            return
        }
        Log.ocean("神奇海洋🌊[$reason]刷新主页，检查新增能量球")
        extractBubbleVOList(refreshedHomePage)?.let { collectEnergy(it) }
        rememberSelfOceanState(refreshedHomePage.optJSONObject("userInfoVO"))
        rememberCurrentSeaAreaCode(refreshedHomePage)
    }

    private fun isActiveExtraCollect(extraCollectVO: JSONObject?): Boolean {
        if (extraCollectVO == null) {
            return false
        }
        val status = extraCollectVO.optString("status")
        if (status.isBlank()) {
            return extraCollectVO.has("expireAt") || extraCollectVO.has("expireAtLeftDays")
        }
        return status != "FINISHED" &&
            status != "UNOPEN" &&
            status != "NOT_OPEN" &&
            status != "WAIT_OPEN" &&
            status != "TO_OPEN"
    }

    private fun getFishList(container: JSONObject?): JSONArray? {
        if (container == null) {
            return null
        }
        return container.optJSONArray("fishVO") ?: container.optJSONArray("fishVOList")
    }

    private fun isSeaAreaLocked(seaAreaVO: JSONObject): Boolean =
        when (seaAreaVO.optString("status")) {
            "WAIT_FOR_UNLOCK", "LOCKED", "TO_OPEN", "NOT_OPEN" -> true
            else -> false
        }

    private fun isFishUnlocked(fish: JSONObject): Boolean {
        if (fish.optBoolean("unlock", false)) {
            return true
        }
        return when (fish.optString("status").uppercase()) {
            "UNLOCK", "UNLOCKED", "OBTAINED", "FINISHED" -> true
            else -> false
        }
    }

    private fun areAllFishUnlocked(fishVOs: JSONArray?): Boolean {
        if (fishVOs == null || fishVOs.length() == 0) {
            return true
        }
        for (i in 0 until fishVOs.length()) {
            val fish = fishVOs.optJSONObject(i) ?: return false
            if (!isFishUnlocked(fish)) {
                return false
            }
        }
        return true
    }

    private fun isSeaAreaFullyCompleted(seaAreaVO: JSONObject): Boolean {
        if (isSeaAreaLocked(seaAreaVO)) {
            return false
        }
        if (!areAllFishUnlocked(getFishList(seaAreaVO))) {
            return false
        }
        val extraCollectVO = seaAreaVO.optJSONObject("seaAreaExtraCollectVO") ?: return true
        val extraFishList = getFishList(extraCollectVO)
        if (isActiveExtraCollect(extraCollectVO)) {
            return areAllFishUnlocked(extraFishList)
        }
        if (extraFishList != null && extraFishList.length() > 0) {
            return areAllFishUnlocked(extraFishList)
        }
        return extraCollectVO.optString("status").equals("FINISHED", ignoreCase = true)
    }

    private fun buildSeaAreaAdvanceState(
        jo: JSONObject,
        seaAreaVOs: JSONArray,
    ): SeaAreaAdvanceState {
        var hasOpenedUnfinishedExtraCollect = false
        var hasPendingLockedSeaArea = false
        var allOpenedSeaAreasCompleted = true

        for (i in 0 until seaAreaVOs.length()) {
            val seaAreaVO = seaAreaVOs.optJSONObject(i) ?: continue
            if (isSeaAreaLocked(seaAreaVO)) {
                hasPendingLockedSeaArea = true
                continue
            }
            val extraCollectVO = seaAreaVO.optJSONObject("seaAreaExtraCollectVO")
            if (isActiveExtraCollect(extraCollectVO)) {
                hasOpenedUnfinishedExtraCollect = true
            }
            if (!isSeaAreaLocked(seaAreaVO) && !isSeaAreaFullyCompleted(seaAreaVO)) {
                allOpenedSeaAreasCompleted = false
            }
        }

        return SeaAreaAdvanceState(
            hasOpenedUnfinishedExtraCollect = hasOpenedUnfinishedExtraCollect,
            canCreateExtraCollect = jo.optBoolean("awardSeaAreaCanCreateExtraCollect", false),
            hasPendingLockedSeaArea = hasPendingLockedSeaArea,
            allOpenedSeaAreasCompleted = allOpenedSeaAreasCompleted,
        )
    }

    private fun retrySelfOceanCleanIfNeeded(taskTitle: String): Boolean {
        if (cleanOcean?.value != true) {
            return false
        }
        if (selfOceanCleanRetried) {
            return false
        }
        val userId = currentOceanUserId
        if (userId.isNullOrBlank()) {
            return false
        }
        selfOceanCleanRetried = true
        val joHomePage = queryHomePageData(showTaskPanel = true) ?: return false
        val userInfoVO = joHomePage.optJSONObject("userInfoVO")
        rememberSelfOceanState(userInfoVO)
        val refreshedUserId = userInfoVO?.optString("userId").orEmpty().ifBlank { userId }
        val refreshedRubbishNumber = userInfoVO?.optInt("rubbishNumber", 0)?.coerceAtLeast(0) ?: 0
        if (refreshedRubbishNumber <= 0) {
            return false
        }
        Log.ocean("神奇海洋🌊[$taskTitle]触发自清理补偿刷新：$refreshedRubbishNumber 次")
        cleanOcean(refreshedUserId, refreshedRubbishNumber)
        return true
    }

    private suspend fun queryHomePage() {
        try {
            val joHomePage = queryHomePageData(showTaskPanel = true) ?: return
            extractBubbleVOList(joHomePage)?.let { collectEnergy(it) }
            val userInfoVO = joHomePage.optJSONObject("userInfoVO")
            rememberSelfOceanState(userInfoVO)
            rememberCurrentSeaAreaCode(joHomePage)
            if (cleanOcean?.value == true) {
                val rubbishNumber = lastKnownRubbishNumber.coerceAtLeast(0)
                val userId = currentOceanUserId.orEmpty()
                cleanOcean(userId, rubbishNumber)
            }
            val ipVO = userInfoVO?.optJSONObject("ipVO")
            if (ipVO != null) {
                val surprisePieceNum = ipVO.optInt("surprisePieceNum", 0)
                if (surprisePieceNum > 0) {
                    ipOpenSurprise()
                }
            }
            queryMiscInfo(includeActivityProbe = true)
            queryNotice(OceanNoticeScene.HOME_FULL)
            queryRefinedMaterial()
            queryReplicaHome()
            if (cleanOcean?.value == true) {
                queryUserRanking() // 清理
            }
            refreshOceanHomeIfNeeded("能量/清理流程")
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryHomePage err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun appraiseAiFish() {
        val uid = UserMap.currentUid?.takeIf { it.isNotBlank() } ?: return
        val day = TimeUtil.getDateStr()
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_AIFISH_APPRAISE_LIMIT)) return
        var earned = 0
        val attempted = mutableSetOf<String>()
        try {
            while (!io.github.aoguai.sesameag.hook.ApplicationHookConstants.isOffline() && !Thread.currentThread().isInterrupted) {
                val response = JSONObject(AntOceanRpcCall.queryNeedAppraiseFishList())
                if (!ResChecker.checkRes(TAG, "AI翻牌列表查询失败:", response)) return
                if (UserMap.currentUid != uid || TimeUtil.getDateStr() != day) return
                if (response.optInt("appraiseRewardRemainNum", -1) == 0) {
                    Status.setFlagToday(StatusFlags.FLAG_ANTOCEAN_AIFISH_APPRAISE_LIMIT, expectedUserId = uid)
                    return
                }
                val fishes = response.getJSONArray("fishList")
                var acted = false
                for (index in 0 until fishes.length()) {
                    if (UserMap.currentUid != uid || TimeUtil.getDateStr() != day) return
                    val fish = fishes.getJSONObject(index)
                    if (fish.optJSONObject("appraiseVO")?.optBoolean("canAppraise") != true) continue
                    val identity = "${fish.getString("seasonId")}:${fish.getString("imageId")}:${fish.getString("userId")}"
                    if (!attempted.add(identity)) continue
                    val result = JSONObject(AntOceanRpcCall.fishAppraise(fish))
                    if (!ResChecker.checkRes(TAG, "AI翻牌失败:", result)) return
                    val rewards = result.optJSONArray("appraiseRewardList")
                    val amount = (0 until (rewards?.length() ?: 0)).sumOf { i ->
                        val info = rewards?.optJSONObject(i)?.optJSONObject("extInfo")
                        if (info?.optString("rewardType") == "energy") info.optJSONObject("popup")?.optInt("rightsNums") ?: 0 else 0
                    }
                    earned += amount
                    acted = true
                    if (UserMap.currentUid != uid || TimeUtil.getDateStr() != day) return
                    if (result.optInt("appraiseRewardRemainNum", -1) == 0) {
                        Status.setFlagToday(StatusFlags.FLAG_ANTOCEAN_AIFISH_APPRAISE_LIMIT, expectedUserId = uid)
                        return
                    }
                    if (amount <= 0) return
                }
                if (!acted) break
            }
        } finally {
            if (earned > 0) {
                Log.ocean("AI翻牌获得绿色能量${earned}g")
                markOceanHomeRefreshNeeded()
            }
        }
    }

    private suspend fun runAiFish() {
        try {
            val statusJo = queryAiFishStatus() ?: return
            if (statusJo.optString("fishStatus") == AI_FISH_STATUS_DEFAULT) {
                drawAiFish()
            }

            val initialHome = queryAiFishHomepage(logSummary = true) ?: return
            var homeJo: JSONObject? = initialHome
            if (extractAiFishInteractStatus(initialHome) == AI_FISH_STATUS_CAPTURED && rescueAiFish()) {
                val refreshed = queryAiFishHomepage(logSummary = true) ?: return
                homeJo = refreshed
                val state = extractAiFishInteractStatus(refreshed)
                if (state.isBlank() || state == AI_FISH_STATUS_CAPTURED) {
                    Log.error(TAG, "海洋摸鱼解救后未确认脱困，当前状态=$state")
                } else {
                    val remaining = extractAiFishRemainTouchChance(refreshed)
                    Log.ocean("海洋摸鱼🐟解救成功[状态:$state][剩余次数:${remaining ?: "未知"}]")
                    Toast.show("海洋摸鱼🐟解救成功")
                }
            }

            val graffitiedNow = homeJo?.optJSONObject("myFish")?.optJSONObject("interactVO")
                ?.opt("graffitiedFlag") == true
            if (aiFishAutoTask?.value == true) {
                if (graffitiedNow) {
                    val restore = runAiFishTaskFlow(AI_FISH_RESTORE_SCENE_CODE)
                    if (restore?.progressChanged == true) homeJo = queryAiFishHomepage(logSummary = false)
                }
                val taskResult = runAiFishTaskFlow(AI_FISH_SCENE_CODE)
                if (taskResult?.progressChanged == true) {
                    homeJo = queryAiFishHomepage(logSummary = false)
                }
            }

            if (graffitiedNow) {
                val graffitied = homeJo?.optJSONObject("myFish")?.optJSONObject("interactVO")
                    ?.opt("graffitiedFlag") as? Boolean
                when (graffitied) {
                    false -> Log.ocean("海洋摸鱼🐟主页已确认自己的鱼涂鸦已清除")
                    true -> Log.ocean("海洋摸鱼🐟自己的鱼仍有涂鸦")
                    null -> Log.ocean("海洋摸鱼🐟未能回查自己的鱼涂鸦状态")
                }
            }
            val likedBubbles = homeJo?.optJSONArray("bubbleList")
            val userId = UserMap.currentUid
            if (likedBubbles != null && !userId.isNullOrBlank() &&
                getModel(AntForest::class.java)?.isCollectEnergyEnabled() == true) {
                val bubbleIds = JSONArray()
                for (index in 0 until likedBubbles.length()) {
                    val bubble = likedBubbles.optJSONObject(index) ?: continue
                    if (bubble.optString("bizType") == "yubeizan" && bubble.optString("channel") == "aifish") {
                        val id = bubble.optString("id")
                        if (id.isNotBlank()) bubbleIds.put(id)
                    }
                }
                if (bubbleIds.length() > 0) {
                    val raw = AntOceanRpcCall.collectAiFishEnergy(bubbleIds, userId)
                    val collected = JsonUtil.parseJSONObjectOrNull(raw)
                    if (collected == null) {
                        Log.error(TAG, "海洋摸鱼被赞能量领取返回无效：$raw")
                    } else if (ResChecker.checkRes(TAG, "海洋摸鱼被赞能量领取失败：", collected)) {
                        val bubbles = collected.optJSONArray("bubbles")
                        val energy = if (bubbles == null) 0 else (0 until bubbles.length()).sumOf {
                            bubbles.optJSONObject(it)?.optInt("collectedEnergy", 0) ?: 0
                        }
                        if (energy > 0) {
                            Log.ocean("海洋摸鱼🐟被点赞能量已收取${energy}g")
                            markOceanHomeRefreshNeeded()
                        } else {
                            Log.error(TAG, "海洋摸鱼被赞能量领取未确认入账：$collected")
                        }
                        if ((collected.optJSONArray("failedBubbleIds")?.length() ?: 0) > 0) {
                            Log.error(TAG, "海洋摸鱼部分被赞能量领取失败：$collected")
                        }
                    }
                }
            }
            homeJo?.let(::touchAiFish)
            appraiseAiFish()
            if (aiFishExchangeCertificate?.value == true) {
                exchangeAiFishCertificates()
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "runAiFish err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun exchangeAiFishCertificates() {
        var previousStates: List<String>? = null
        var exchangeResult: JSONObject? = null
        while (!Thread.currentThread().isInterrupted) {
            val detail = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryAiFishProject())
            if (detail == null) {
                Log.error(TAG, "海洋摸鱼证书查询返回空")
                return
            }
            if (!ResChecker.checkRes(TAG, "海洋摸鱼证书查询失败：", detail)) return
            val phases = detail.optJSONObject("project")?.optJSONArray("phaseList")
            if (phases == null) {
                Log.error(TAG, "海洋摸鱼证书查询缺少阶段状态：$detail")
                return
            }
            val states = (0 until phases.length()).map { phases.getJSONObject(it).getString("exchangeStatus") }
            val previous = previousStates
            if (previous != null) {
                val confirmed = previous.indices.any {
                    previous[it] == "canExchange" && states.getOrNull(it)?.let { state -> state != "canExchange" } == true
                }
                if (!confirmed) {
                    Log.error(TAG, "海洋摸鱼证书兑换后的阶段状态未确认，停止继续兑换")
                    return
                }
                val properties = exchangeResult?.optJSONObject("properties")
                val name = properties?.optString("certificateName").orEmpty().ifBlank { "科学证书" }
                Log.ocean("海洋摸鱼🐟已兑换[$name]")
            }
            if (states.none { it == "canExchange" }) return
            val result = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.exchangeAiFishProject())
            if (result == null) {
                Log.error(TAG, "海洋摸鱼证书兑换返回空")
                return
            }
            if (!ResChecker.checkRes(TAG, "海洋摸鱼证书兑换失败：", result)) return
            previousStates = states
            exchangeResult = result
        }
    }

    private fun queryAiFishStatus(): JSONObject? {
        val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.aiFishStatus()) ?: return null
        if (!ResChecker.checkRes(TAG, "海洋摸鱼状态查询失败:", jo)) {
            Log.ocean("海洋摸鱼🐟状态查询失败：${extractOceanResultDesc(jo)}")
            return null
        }
        return jo
    }

    private fun queryAiFishHomepage(logSummary: Boolean): JSONObject? {
        val raw = AntOceanRpcCall.aiFishHomepage()
        val jo = JsonUtil.parseJSONObjectOrNull(raw) ?: run {
            Log.error(TAG, "海洋摸鱼主页返回空或无法解析 raw=$raw")
            return null
        }
        if (!ResChecker.checkRes(TAG, "海洋摸鱼主页查询失败:", jo)) {
            Log.ocean("海洋摸鱼🐟主页查询失败：${extractOceanResultDesc(jo)}")
            return null
        }
        if (logSummary) {
            logAiFishHomepageSummary(jo)
        }
        return jo
    }

    private fun logAiFishHomepageSummary(homeJo: JSONObject) {
        val myFish = homeJo.optJSONObject("myFish")
        val interactVO = myFish?.optJSONObject("interactVO")
        val owner = interactVO?.optJSONObject("owner")
        val currentSeasonInfo = homeJo.optJSONObject("currentSeasonInfo")
        val project = homeJo.optJSONObject("project")
        val seasonTitle =
            currentSeasonInfo
                ?.optJSONObject("extInfo")
                ?.optString("seasonTitle")
                .orEmpty()
        val seasonId = currentSeasonInfo?.optString("seasonId").orEmpty()
        val projectName = project?.optString("projectName").orEmpty()
        val region = project?.optString("region").orEmpty()
        val nickName = myFish?.optString("nickName").orEmpty()
        val fishLevelName = myFish?.optJSONObject("currentLevel")?.optString("name").orEmpty()
        val fishInteractStatus = interactVO?.optString("fishInteractStatus").orEmpty()
        val remainTouchChance = interactVO?.optInt("remainTouchChance", 0) ?: 0
        val touchTotal = interactVO?.optInt("touchTotal", 0) ?: 0
        val touchEnergy = myFish?.optInt("touchEnergy", 0) ?: 0
        val totalEnergy = homeJo.optLong("energy", 0L)
        val ownerSuffix =
            owner
                ?.optString("nickName")
                ?.takeIf { it.isNotBlank() }
                ?.let { " 主人[$it]" }
                .orEmpty()
        Log.ocean(
            "海洋摸鱼🐟赛季[$seasonTitle]($seasonId)项目[$projectName]($region)用户[$nickName]" +
                "状态[$fishInteractStatus]等级[$fishLevelName]可摸鱼${remainTouchChance}次" +
                "累计摸${touchTotal}次累计获得${touchEnergy}g(总${totalEnergy}g)$ownerSuffix",
        )
    }

    private fun drawAiFish(): Boolean {
        return try {
            val imgUrl = AI_FISH_IMAGE_URL
            val start = imgUrl.indexOf("img/")
            val end = imgUrl.indexOf("/original")
            if (start < 0 || end <= start) {
                Log.error(TAG, "海洋摸鱼🐟画鱼资源缺少 imgId：$imgUrl")
                return false
            }
            val imgId = imgUrl.substring(start + 4, end)
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.drawAiFish(imgId, imgUrl, penCount = 5, colorCount = 1)) ?: return false
            if (!ResChecker.checkRes(TAG, "海洋摸鱼开通画鱼失败:", jo)) {
                Log.ocean("海洋摸鱼🐟开通画鱼失败：${extractOceanResultDesc(jo)}")
                return false
            }
            val home = queryAiFishHomepage(logSummary = false) ?: return false
            val fish = home.optJSONObject("myFish")
            if (fish?.optString("image") != imgUrl || fish.optString("displayFishImgUrl").isBlank()) {
                Log.error(TAG, "海洋摸鱼🐟画鱼已提交，首页图片尚未确认 raw=$home")
                return false
            }
            Log.ocean("海洋摸鱼🐟画鱼图片已确认")
            Toast.show("海洋摸鱼🐟画鱼成功")
            true
        } catch (t: Throwable) {
            Log.runtime(TAG, "drawAiFish err:")
            Log.printStackTrace(TAG, t)
            false
        }
    }

    private fun rescueAiFish(): Boolean {
        return try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.rescueAiFish()) ?: return false
            if (!ResChecker.checkRes(TAG, "海洋摸鱼解救失败:", jo)) {
                Log.ocean("海洋摸鱼🐟解救失败：${extractOceanResultDesc(jo)}")
                return false
            }
            true
        } catch (t: Throwable) {
            Log.runtime(TAG, "rescueAiFish err:")
            Log.printStackTrace(TAG, t)
            false
        }
    }

    private fun runAiFishTaskFlow(sceneCode: String): TaskFlowRunResult? =
        try {
            TaskFlowEngine(AiFishTaskFlowAdapter(sceneCode), roundSleepMs = 425L).run()
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.runtime(TAG, "runAiFishTaskFlow err:")
            Log.printStackTrace(TAG, t)
            null
        }

    private inner class AiFishTaskFlowAdapter(private val sceneCode: String) : TaskFlowAdapter {
        private val restoreScene = sceneCode == AI_FISH_RESTORE_SCENE_CODE
        override val moduleName: String = TASK_BLACKLIST_MODULE
        override val flowName: String = if (restoreScene) "海洋摸鱼去涂鸦任务" else "海洋摸鱼任务"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun query(): JSONObject {
            val response = AntOceanRpcCall.aiFishListTask(sceneCode)
            return JsonUtil.parseJSONObjectOrNull(response) ?: JSONObject()
                .put("success", false)
                .put("resultDesc", "aiFishListTask返回空或无法解析")
        }

        override fun isQuerySuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) && response.optJSONArray("taskInfoList") != null

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val taskInfoList = response.optJSONArray("taskInfoList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until taskInfoList.length()) {
                val taskInfo = taskInfoList.optJSONObject(i) ?: continue
                val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: continue
                val taskType = taskBaseInfo.optString("taskType").trim()
                val taskScene = taskBaseInfo.optString("sceneCode").ifBlank { sceneCode }
                if (taskType.isBlank() || taskScene != sceneCode) {
                    continue
                }
                val bizInfo = parseJSONObject(taskBaseInfo.opt("bizInfo")) ?: JSONObject()
                val taskRights = taskInfo.optJSONObject("taskRights") ?: JSONObject()
                val taskTitle = bizInfo.optString("taskTitle", taskType).trim().ifBlank { taskType }
                val taskStatus = taskBaseInfo.optString("taskStatus").trim()
                val awardCount = taskRights.optInt("awardCount", 0)
                val raw =
                    JSONObject()
                        .put("taskInfo", taskInfo)
                        .put("taskBaseInfo", taskBaseInfo)
                    .put("bizInfo", bizInfo)
                        .put("taskRights", taskRights)
                        .put("awardCount", awardCount)
                        .put("taskMode", taskBaseInfo.optString("taskMode"))

                items.add(
                    TaskFlowItem(
                        id = taskType,
                        title = taskTitle,
                        status = taskStatus,
                        type = taskType,
                        sceneCode = taskScene,
                        actionType = if (restoreScene) taskBaseInfo.optString("taskProdPlayType") else "",
                        blacklistKeys = listOf(taskType, taskTitle),
                        raw = raw,
                        current = parseOceanTaskProgressInt(taskRights, "rightsTimes"),
                        limit = parseOceanTaskProgressInt(taskRights, "rightsTimesLimit")?.takeIf { it > 0 },
                        progress = "progress=${taskBaseInfo.opt("taskProgress")}/${taskBaseInfo.opt("taskRequire")} " +
                            "rights=${taskRights.opt("rightsTimes")}/${taskRights.opt("rightsTimesLimit")} " +
                            "received=${taskRights.opt("alreadyReceiveAwardCount")} award=$awardCount",
                    ),
                )
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase =
            when {
                isRewardReadyStatus(item.status) -> {
                    val rights = item.raw?.optJSONObject("taskRights")
                    if (restoreScene && rights?.optBoolean("directReceiveAward") == true) {
                        TaskFlowPhase.BUSINESS_ACTION
                    } else TaskFlowPhase.REWARD_READY
                }

                isRewardReceivedStatus(item.status) ||
                    item.status == "DONE" ||
                    item.status == "COMPLETED" -> TaskFlowPhase.TERMINAL

                !restoreScene && item.raw?.optJSONObject("taskRights")?.let { rights ->
                    val received = rights.optInt("alreadyReceiveAwardCount", -1)
                    received >= 0 && rights.optInt("rightsTimes", -1) > received &&
                        rights.opt("directReceiveAward") == false
                } == true -> TaskFlowPhase.REWARD_READY

                item.status == TaskStatus.TODO.name -> {
                    // 转化任务由游戏推进，摸鱼列表返回可领取后才执行领奖。
                    if (!restoreScene && GameCenterPlayRpcCall.describeTask(item.raw).isGameTask &&
                        GameCenterPlayRpcCall.resolveTaskAction(item.raw).action in setOf(
                            GameCenterPlayRpcCall.TaskAction.DEFERRED,
                            GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                        )
                    ) TaskFlowPhase.BUSINESS_ACTION else TaskFlowPhase.READY_TO_COMPLETE
                }

                else -> TaskFlowPhase.UNKNOWN
            }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            val response = AntOceanRpcCall.aiFishReceiveTaskAward(item.type, item.sceneCode)
            val result =
                JsonUtil.parseJSONObjectOrNull(response) ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "aiFishReceiveTaskAward返回空或无法解析",
                    rpc = "AntOceanRpcCall.aiFishReceiveTaskAward",
                    raw = response,
                    detail = aiFishTaskActionDetail(item, "receiveTaskAward"),
                )
            return aiFishTaskActionResult(item, result, "AntOceanRpcCall.aiFishReceiveTaskAward", "receiveTaskAward")
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            if (restoreScene) return handleAiFishFinishTask(item)
            val gameDecision = GameCenterPlayRpcCall.resolveTaskAction(item.raw)
            if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.EXTERNAL_BROWSE) {
                return GameCenterPlayRpcCall.advanceExternalBrowseTask("oceanFishBrowse:${item.id}", item.raw)
            }
            val contract = gameDecision.contract
            val mappedTask = gameDecision.mappedTask
            if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.DURATION_ONLY && contract != null) {
                val duration = GameCenterPlayRpcCall.submitForAck(contract)
                if (!duration.accepted) {
                    return TaskFlowActionResult.failure(
                        failureType = duration.failureType,
                        message = "摸鱼游戏时长上报失败",
                        rpc = "GameCenterPlayRpcCall.submit",
                        raw = duration.raw,
                        detail = aiFishTaskActionDetail(item, "playDuration"),
                    )
                }
                Log.ocean("摸鱼任务🧾️[${item.title}]时长已上报")
                // 抓包中时长上报后任务列表直接转为 FINISHED，再由原任务列表确认与领奖，不额外提交普通完成动作。
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.STATE_CONFIRMATION,
                    message = "摸鱼游戏时长已上报，回查任务列表及奖励",
                    rpc = "GameCenterPlayRpcCall.submit",
                    raw = duration.raw,
                    detail = aiFishTaskActionDetail(item, "playDuration"),
                    refreshAfterAction = true,
                ).copy(submissionStarted = true)
            }
            if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT && mappedTask != null) {
                return kotlinx.coroutines.runBlocking {
                    NonDurationGameTask.advance(mappedTask, item.raw,
                        detail = aiFishTaskActionDetail(item, "gameReport"), logger = Log::ocean)
                }
            }
            if (gameDecision.action in setOf(GameCenterPlayRpcCall.TaskAction.DEFERRED, GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS) &&
                GameCenterPlayRpcCall.describeTask(item.raw).isGameTask) {
                return TaskFlowActionResult.defer(DeferredReason.PREREQUISITE_PENDING, gameDecision.reason)
                    .copy(submissionStarted = false)
            }
            return handleAiFishFinishTask(item)
        }

        private fun handleAiFishFinishTask(item: TaskFlowItem): TaskFlowActionResult {
            val response = AntOceanRpcCall.aiFishFinishTask(item.type, item.sceneCode)
            val parsed = JsonUtil.parseJSONObjectOrNull(response)
            val result =
                parsed ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "aiFishFinishTask返回空或无法解析",
                    rpc = "AntOceanRpcCall.aiFishFinishTask",
                    raw = response,
                    detail = aiFishTaskActionDetail(item, "finishTask"),
                )
            return aiFishTaskActionResult(item, result, "AntOceanRpcCall.aiFishFinishTask", "finishTask")
        }

        private fun aiFishTaskActionResult(
            item: TaskFlowItem,
            result: JSONObject,
            rpc: String,
            action: String,
        ): TaskFlowActionResult {
            val detail = aiFishTaskActionDetail(item, action)
            if (!isOceanTaskRpcSuccess(result)) {
                return TaskFlowActionResult.failure(
                    failureType = classifyOceanTaskFailure(result),
                    code = extractOceanTaskFailureCode(result),
                    message = extractOceanTaskFailureMessage(result),
                    rpc = rpc, raw = result.toString(), detail = detail,
                    continueCurrentRoundOnFailure = true,
                )
            }
            val rightsFailed = result.opt("provideRightsSuccess") == false
            if (rightsFailed && (action == "receiveTaskAward" ||
                    item.raw?.optJSONObject("taskRights")?.optBoolean("directReceiveAward") == true)
            ) {
                return TaskFlowActionResult.failure(
                    failureType = classifyOceanTaskFailure(result),
                    code = extractOceanTaskFailureCode(result),
                    message = result.optString("errorMsg").ifBlank { "摸鱼任务权益发放失败" },
                    rpc = rpc, raw = result.toString(), detail = detail, continueCurrentRoundOnFailure = true,
                ).copy(submissionStarted = true)
            }
            val graffitied = if (restoreScene) queryAiFishHomepage(logSummary = false)
                ?.optJSONObject("myFish")?.optJSONObject("interactVO")?.opt("graffitiedFlag") as? Boolean else null
            val delta = maxOf(result.optInt("incAwardCount"),
                result.optJSONObject("finishAwardResultVO")?.optInt("deltaAwardCount") ?: 0)
            val increased = delta > 0 && !rightsFailed
            if (increased && !restoreScene) Log.ocean("海洋摸鱼任务[${item.title}]奖励增加 $delta")
            return TaskFlowActionResult.success(
                refreshAfterAction = true,
                progressChanged = increased || restoreScene && graffitied == false,
            ).copy(
                rpc = rpc, raw = result.toString(), detail = detail,
                stopCurrentRound = restoreScene && graffitied != true,
            )
        }

        override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            val beforeBase = previous.raw?.optJSONObject("taskBaseInfo") ?: return false
            val afterBase = current.raw?.optJSONObject("taskBaseInfo") ?: return false
            val beforeRights = previous.raw?.optJSONObject("taskRights") ?: return false
            val afterRights = current.raw?.optJSONObject("taskRights") ?: return false
            if (mapPhase(previous) == TaskFlowPhase.REWARD_READY) {
                val received = beforeRights.optInt("alreadyReceiveAwardCount", -1)
                return received >= 0 && afterRights.optInt("alreadyReceiveAwardCount", -1) > received
            }
            return listOf("taskProgress", "rightsTimes", "alreadyReceiveAwardCount").any { key ->
                val before = if (key == "taskProgress") beforeBase else beforeRights
                val after = if (key == "taskProgress") afterBase else afterRights
                val value = before.optInt(key, -1)
                value >= 0 && after.optInt(key, -1) > value
            }
        }

        override fun actionKey(item: TaskFlowItem, action: TaskFlowAction): String {
            if (restoreScene) return "${action.logName}:${item.sceneCode}:${item.type}"
            val game = GameCenterPlayRpcCall.describeTask(item.raw)
            return "${action.logName}:${item.sceneCode}:${item.type}:" +
                "${game.gameAppId}:${game.source}:${game.gameTaskType}:${game.contract?.playTime}:${item.progress}"
        }

        override fun logInfo(message: String) {
            Log.ocean(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }
    }

    private fun aiFishTaskActionDetail(
        item: TaskFlowItem,
        action: String,
    ): String {
        val awardCount = item.raw?.optInt("awardCount", 0) ?: 0
        val taskMode = item.raw?.optString("taskMode").orEmpty()
        return buildString {
            append("sceneCode=")
            append(item.sceneCode)
            append(" taskType=")
            append(item.type)
            append(" action=")
            append(action)
            append(" awardCount=")
            append(awardCount)
            if (taskMode.isNotBlank()) {
                append(" taskMode=")
                append(taskMode)
            }
        }
    }

    private fun touchAiFish(homeJo: JSONObject) {
        try {
            var remainTouchChance = extractAiFishRemainTouchChance(homeJo) ?: run {
                Log.error(TAG, "海洋摸鱼🐟未返回剩余次数")
                return
            }
            if (remainTouchChance <= 0) {
                Log.ocean("海洋摸鱼🐟当前无可用摸鱼次数")
                return
            }
            val maxAttempts = remainTouchChance + 3
            var touchCount = 0
            var attempts = 0
            var totalEnergy = 0
            while (remainTouchChance > 0 && attempts < maxAttempts) {
                attempts += 1
                val response = AntOceanRpcCall.touchAiFish()
                val result = JsonUtil.parseJSONObjectOrNull(response) ?: break
                if (result.optString("resultCode") in setOf("USER_CAPTURED", "FISH_ALREADY_CAPTURED")) {
                    Log.error(TAG, "海洋摸鱼🐟当前鱼已不可操作，停止本轮摸鱼 code=${result.optString("resultCode")}")
                    break
                }
                if (!ResChecker.checkRes(TAG, "海洋摸鱼执行失败:", result)) {
                    Log.ocean("海洋摸鱼🐟摸鱼失败：${extractOceanResultDesc(result)}")
                    break
                }
                val rewardName = extractAiFishRewardName(result)
                val energyGain = extractAiFishRewardEnergy(result)
                val captureName =
                    result
                        .optJSONObject("captureInfoVO")
                        ?.optString("nickName")
                        .orEmpty()
                        .ifBlank {
                            result
                                .optJSONObject("captureInfoVO")
                                ?.optString("userId")
                                .orEmpty()
                        }
                if (energyGain > 0) {
                    totalEnergy += energyGain
                    if (captureName.isNotBlank() && result.optString("touchType") == "touchFish") {
                        Log.ocean("海洋摸鱼🐟摸到了[$captureName]的鱼获得${energyGain}g能量")
                    } else {
                        Log.ocean("海洋摸鱼🐟[$rewardName]${energyGain}g")
                    }
                    Toast.show("海洋摸鱼🐟获得${energyGain}g能量")
                }

                val nextRemainTouchChance = extractAiFishRemainTouchChance(result)
                    ?: queryAiFishHomepage(logSummary = false)?.let(::extractAiFishRemainTouchChance)
                if (nextRemainTouchChance == null || nextRemainTouchChance >= remainTouchChance) {
                    if (energyGain > 0) touchCount++
                    Log.ocean("海洋摸鱼🐟未确认次数减少，停止本轮摸鱼")
                    break
                }
                touchCount++
                remainTouchChance = nextRemainTouchChance
            }
            if (touchCount > 0) {
                Log.ocean("海洋摸鱼🐟本次共摸鱼${touchCount}次获得${totalEnergy}g能量")
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "touchAiFish err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun extractAiFishRemainTouchChance(payload: JSONObject): Int? =
        payload
            .optJSONObject("myFish")
            ?.optJSONObject("interactVO")
            ?.let { parseOceanTaskProgressInt(it, "remainTouchChance") }?.takeIf { it >= 0 }

    private fun extractAiFishInteractStatus(payload: JSONObject): String =
        payload
            .optJSONObject("myFish")
            ?.optJSONObject("interactVO")
            ?.optString("fishInteractStatus")
            .orEmpty()

    private fun extractAiFishRewardName(payload: JSONObject): String {
        val touchRewardList = payload.optJSONArray("touchRewardList") ?: return "奖励"
        for (i in 0 until touchRewardList.length()) {
            val reward = touchRewardList.optJSONObject(i) ?: continue
            val popup = reward.optJSONObject("extInfo")?.optJSONObject("popup") ?: continue
            val name = popup.optString("name")
            if (name.isNotBlank()) {
                return name
            }
        }
        return "奖励"
    }

    private fun extractAiFishRewardEnergy(payload: JSONObject): Int {
        val touchRewardList = payload.optJSONArray("touchRewardList") ?: return 0
        var totalEnergy = 0
        for (i in 0 until touchRewardList.length()) {
            val reward = touchRewardList.optJSONObject(i) ?: continue
            val popup = reward.optJSONObject("extInfo")?.optJSONObject("popup") ?: continue
            totalEnergy += popup.optInt("rightsNums", 0)
        }
        return totalEnergy
    }

    private fun queryMiscInfo(
        includeActivityProbe: Boolean = false,
        targetUserId: String? = null,
    ) {
        try {
            val s =
                AntOceanRpcCall.queryMiscInfo(
                    queryBizTypes = buildOceanMiscQueryBizTypes(includeActivityProbe),
                    targetUserId = targetUserId,
                )
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                val miscHandlerVOMap = jo.optJSONObject("miscHandlerVOMap") ?: return
                val emergency = miscHandlerVOMap.optJSONObject("EMERGENCY")
                if (emergency?.optBoolean("showEmergency") == true || emergency?.optBoolean("showIntroduceBubble") == true) {
                    logOceanActivityEntranceDetected()
                }
            } else {
                Log.runtime(TAG, extractOceanResultDesc(jo))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryMiscInfo err:")
            Log.printStackTrace(TAG, t)
        }
    }

    // 最新 queryHomePage 把能量球挪到了 resData.bubbleVOList（userInfoVO 等仍在顶层）；优先取 resData，回退顶层兼容旧结构
    private fun extractBubbleVOList(homePage: JSONObject): JSONArray? =
        homePage.optJSONObject("resData")?.optJSONArray("bubbleVOList")
            ?: homePage.optJSONArray("bubbleVOList")

    private fun collectEnergy(bubbleVOList: JSONArray) {
        val antForest = getModel(AntForest::class.java)
//        复用森林收取能量总开关 当没有打开时，不执行
        if (antForest == null || !antForest.isCollectEnergyEnabled()) {
            Log.runtime(TAG, "神奇海洋🌊能量球 收能量未开启，跳过收取")
            return
        }
        // 逐条处理：单个能量球字段缺失/结构变化只跳过该条并记录，不再因一个异常中断整段收取（根因A）
        for (i in 0 until bubbleVOList.length()) {
            try {
                val bubble = bubbleVOList.optJSONObject(i) ?: continue
                if ("AVAILABLE" != bubble.optString("collectStatus")) {
                    continue
                }
                val bubbleId = bubble.optLong("id")
                val userId = bubble.optString("userId")
                if (bubbleId <= 0L || userId.isBlank()) {
                    continue
                }
                val energy = bubble.optInt("fullEnergy", bubble.optInt("energy", -1))
                if (energy < 0) {
                    Log.runtime(TAG, "神奇海洋🌊能量球[$bubbleId]缺少有效能量值，跳过收取")
                    continue
                }
                if (!antForest.shouldCollectSelfBubble(energy)) {
                    Log.runtime(TAG, "神奇海洋🌊能量球[$bubbleId]能量值低于阈值，跳过收取")
                    continue
                }
                val s = AntOceanRpcCall.collectEnergy(bubbleId.toString(), userId)
                val jo = JsonUtil.parseJSONObjectOrNull(s) ?: continue
                if (ResChecker.checkRes(TAG, jo)) {
                    val retBubbles = jo.optJSONArray("bubbles")
                    if (retBubbles != null) {
                        for (j in 0 until retBubbles.length()) {
                            val retBubble = retBubbles.optJSONObject(j) ?: continue
                            val collectedEnergy = retBubble.optInt("collectedEnergy")
                            Log.ocean("神奇海洋🌊收取[${UserMap.getMaskName(userId)}]#${collectedEnergy}g")
                            Toast.show("海洋能量🌊收取[${UserMap.getMaskName(userId)}]#${collectedEnergy}g")
                        }
                        markOceanHomeRefreshNeeded()
                    }
                } else {
                    Log.runtime(TAG, jo.optString("resultDesc"))
                }
            } catch (t: Throwable) {
                Log.runtime(TAG, "collectEnergy item err:")
                Log.printStackTrace(TAG, t)
            }
        }
    }

    private fun cleanOcean(
        userId: String,
        rubbishNumber: Int,
    ) {
        if (userId.isBlank() || rubbishNumber <= 0) {
            return
        }
        try {
            var cleanedTimes = 0
            for (i in 0 until rubbishNumber) {
                val s = AntOceanRpcCall.cleanOcean(userId)
                val jo = JsonUtil.parseJSONObjectOrNull(s) ?: continue
                if (ResChecker.checkRes(TAG, jo)) {
                    val cleanRewardVOS = jo.optJSONArray("cleanRewardVOS")
                    checkReward(cleanRewardVOS)
                    Log.ocean("神奇海洋🌊[清理:${UserMap.getMaskName(userId)}海域]")
                    markOceanHomeRefreshNeeded()
                    cleanedTimes += 1
                } else {
                    Log.runtime(TAG, extractOceanResultDesc(jo))
                    break
                }
            }
            if (cleanedTimes > 0 && lastKnownRubbishNumber >= 0) {
                lastKnownRubbishNumber = (lastKnownRubbishNumber - cleanedTimes).coerceAtLeast(0)
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "cleanOcean err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun ipOpenSurprise() {
        try {
            val s = AntOceanRpcCall.ipOpenSurprise()
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                val rewardVOS = jo.optJSONArray("surpriseRewardVOS")
                checkReward(rewardVOS)
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "ipOpenSurprise err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun combineFish(fishId: String) {
        try {
            val s = AntOceanRpcCall.combineFish(fishId)
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                val fishDetailVO = jo.getJSONObject("fishDetailVO")
                val name = fishDetailVO.getString("name")
                Log.ocean("神奇海洋🌊[$name]合成成功")
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "combineFish err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun checkReward(rewards: JSONArray?) {
        if (rewards == null) return
        try {
            for (i in 0 until rewards.length()) {
                val reward = rewards.optJSONObject(i)
                if (reward == null) {
                    Log.error(TAG, "海洋奖励条目格式错误[index=$i] raw=${rewards.opt(i)}")
                    continue
                }
                val name = reward.optString("name", "未知奖励")
                val attachReward = reward.optJSONArray("attachRewardBOList") ?: continue
                if (attachReward.length() > 0) {
                    Log.ocean("神奇海洋🌊[获得:" + name + "碎片]")
                    var canCombine = true
                    for (j in 0 until attachReward.length()) {
                        val detail = attachReward.optJSONObject(j)
                        val count = detail?.opt("count")?.toString()?.toIntOrNull()
                        if (count == null || count <= 0) {
                            canCombine = false
                            break
                        }
                    }
                    if (canCombine && shouldCombineFish(reward)) {
                        val fishId = reward.opt("id")?.toString().orEmpty()
                        if (fishId.isBlank()) {
                            continue
                        }
                        combineFish(fishId)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "checkReward err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun collectReplicaAsset(canCollectAssetNum: Int) {
        try {
            for (i in 0 until canCollectAssetNum) {
                val s = AntOceanRpcCall.collectReplicaAsset()
                val jo = JsonUtil.parseJSONObjectOrNull(s) ?: continue
                if (ResChecker.checkRes(TAG, jo)) {
                    Log.ocean("神奇海洋🌊[学习海洋科普知识]#潘多拉能量+1")
                } else {
                    Log.runtime(TAG, jo.getString("resultDesc"))
                }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "collectReplicaAsset err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun unLockReplicaPhase(
        replicaCode: String,
        replicaPhaseCode: String,
    ) {
        try {
            val s = AntOceanRpcCall.unLockReplicaPhase(replicaCode, replicaPhaseCode)
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                val name = jo.getJSONObject("currentPhaseInfo").getJSONObject("extInfo").getString("name")
                Log.ocean("神奇海洋🌊迎回[$name]")
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "unLockReplicaPhase err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun queryReplicaHome() {
        try {
            val s = AntOceanRpcCall.queryReplicaHome()
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                if (jo.has("userReplicaAssetVO")) {
                    val userReplicaAssetVO = jo.getJSONObject("userReplicaAssetVO")
                    val canCollectAssetNum = userReplicaAssetVO.getInt("canCollectAssetNum")
                    collectReplicaAsset(canCollectAssetNum)
                }
                if (jo.has("userCurrentPhaseVO")) {
                    val userCurrentPhaseVO = jo.getJSONObject("userCurrentPhaseVO")
                    val phaseCode = userCurrentPhaseVO.getString("phaseCode")
                    val code = jo.getJSONObject("userReplicaInfoVO").getString("code")
                    if ("COMPLETED" == userCurrentPhaseVO.getString("phaseStatus")) {
                        unLockReplicaPhase(code, phaseCode)
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryReplicaHome err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun queryOceanPropList() {
        try {
            val s = AntOceanRpcCall.queryOceanPropList()
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                repairSeaArea()
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryOceanPropList err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun repairSeaArea() {
        try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.repairSeaArea()) ?: return
            val resultCode = jo.optString("resultCode")
            val resultDesc = jo.optString("resultDesc")
            if (resultCode == "SEA_AREA_EXTRA_COLLECT_COLLECTING" ||
                resultDesc.contains("先结束正在进行的限时挑战")
            ) {
                Log.ocean("神奇海洋[限时挑战进行中，跳过开启下一海域]")
                return
            }
            if (ResChecker.checkRes(TAG, jo)) {
                val seaAreaName =
                    jo.optJSONObject("currentSeaAreaVO")?.optString("name")
                        ?: jo.optJSONObject("seaAreaVO")?.optString("name")
                        ?: jo.optJSONObject("seaAreaInfoVO")?.optString("name")
                        ?: jo.optString("seaAreaName")
                if (seaAreaName.isNotBlank()) {
                    Log.ocean("神奇海洋🌊[开启修复:$seaAreaName]")
                } else {
                    Log.ocean("神奇海洋🌊[开启新海域修复]")
                }
            } else {
                Log.runtime(TAG, resultDesc.ifBlank { jo.toString() })
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "repairSeaArea err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun createSeaAreaExtraCollect(seaAreaCode: String) {
        try {
            val jo =
                JsonUtil.parseJSONObjectOrNull(
                    AntOceanRpcCall.createSeaAreaExtraCollect(seaAreaCode),
                ) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                val extraCollectVO = jo.optJSONObject("seaAreaExtraCollectVO")
                val extraCollectName =
                    extraCollectVO?.optJSONObject("seaAreaVO")?.optString("name")
                        ?: extraCollectVO?.optString("name")
                        ?: "限时挑战"
                Log.ocean("神奇海洋🌊[开启限时挑战:$extraCollectName]")
            } else {
                Log.runtime(TAG, jo.optString("resultDesc").ifBlank { jo.toString() })
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "createSeaAreaExtraCollect err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun switchOceanChapter(currentChapterFullyCompleted: Boolean) {
        if (!currentChapterFullyCompleted) {
            return
        }
        val s = AntOceanRpcCall.queryOceanChapterList()
        try {
            var jo = JsonUtil.parseJSONObjectOrNull(s) ?: return
            if (ResChecker.checkRes(TAG, jo)) {
                val currentChapterCode = jo.getString("currentChapterCode")
                val chapterVOs = jo.getJSONArray("userChapterDetailVOList")
                var hasReachedCurrentChapter = false
                var dstChapterCode = ""
                var dstChapterName = ""
                for (i in 0 until chapterVOs.length()) {
                    val chapterVO = chapterVOs.getJSONObject(i)
                    val repairedSeaAreaNum = chapterVO.getInt("repairedSeaAreaNum")
                    val seaAreaNum = chapterVO.getInt("seaAreaNum")
                    if (chapterVO.getString("chapterCode") == currentChapterCode) {
                        hasReachedCurrentChapter = true
                    } else {
                        if (repairedSeaAreaNum >= seaAreaNum || !chapterVO.getBoolean("chapterOpen")) {
                            continue
                        }
                        if (!hasReachedCurrentChapter) {
                            continue
                        }
                        dstChapterName = chapterVO.getString("chapterName")
                        dstChapterCode = chapterVO.getString("chapterCode")
                        break
                    }
                }
                if (dstChapterCode.isNotEmpty()) {
                    val switchS = AntOceanRpcCall.switchOceanChapter(dstChapterCode)
                    jo = JsonUtil.parseJSONObjectOrNull(switchS) ?: return
                    if (ResChecker.checkRes(TAG, jo)) {
                        Log.ocean("神奇海洋🌊切换到[$dstChapterName]系列")
                    } else {
                        Log.runtime(TAG, jo.getString("resultDesc"))
                    }
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryUserRanking err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun querySeaAreaDetailList(allowAdvance: Boolean) {
        try {
            var detailJo = querySeaAreaDetailData() ?: return
            val firstSeaAreaVOs = detailJo.optJSONArray("seaAreaVOs") ?: return
            var combinedAnyFish = false
            for (i in 0 until firstSeaAreaVOs.length()) {
                val seaAreaVO = firstSeaAreaVOs.optJSONObject(i) ?: continue
                combinedAnyFish = combineCompletedFish(getFishList(seaAreaVO)) || combinedAnyFish
                val seaAreaExtraCollectVO = seaAreaVO.optJSONObject("seaAreaExtraCollectVO")
                if (seaAreaExtraCollectVO != null) {
                    combinedAnyFish = combineCompletedFish(getFishList(seaAreaExtraCollectVO)) || combinedAnyFish
                }
            }

            if (!allowAdvance) {
                return
            }

            if (combinedAnyFish) {
                detailJo = querySeaAreaDetailData() ?: return
            }
            val seaAreaVOs = detailJo.optJSONArray("seaAreaVOs") ?: return
            val advanceState = buildSeaAreaAdvanceState(detailJo, seaAreaVOs)

            if (advanceState.canCreateExtraCollect) {
                val seaAreaCode =
                    currentSeaAreaCode.orEmpty().ifBlank {
                        extractCurrentSeaAreaCode(detailJo)
                    }
                if (seaAreaCode.isBlank()) {
                    Log.runtime(TAG, "createSeaAreaExtraCollect skip: currentSeaAreaCode为空")
                    return
                }
                querySeaAreaDetailData(seaAreaCode) ?: return
                createSeaAreaExtraCollect(seaAreaCode)
                return
            }
            if (advanceState.canRepairNextSeaArea) {
                queryOceanPropList()
                return
            }
            switchOceanChapter(advanceState.currentChapterFullyCompleted)
        } catch (t: Throwable) {
            Log.runtime(TAG, "querySeaAreaDetailList err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun querySeaAreaDetailData(seaAreaCode: String = ""): JSONObject? {
        val s = AntOceanRpcCall.querySeaAreaDetailList(seaAreaCode)
        val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return null
        if (!ResChecker.checkRes(TAG, jo)) {
            Log.runtime(TAG, extractOceanResultDesc(jo))
            return null
        }
        rememberCurrentSeaAreaCode(jo)
        return jo
    }

    private suspend fun combineCompletedFish(fishVOs: JSONArray?): Boolean {
        if (fishVOs == null) {
            return false
        }
        var attemptedCombine = false
        for (j in 0 until fishVOs.length()) {
            val fishVO = fishVOs.optJSONObject(j) ?: continue
            if (!shouldCombineFish(fishVO)) {
                continue
            }
            val fishId = fishVO.opt("id")?.toString().orEmpty()
            if (fishId.isNotBlank()) {
                attemptedCombine = true
                combineFish(fishId)
            }
        }
        return attemptedCombine
    }

    private fun shouldCombineFish(fish: JSONObject): Boolean {
        if (fish.optBoolean("unlock", false)) {
            return false
        }
        if (fish.optBoolean("isCombine", false)) {
            return true
        }

        val status = fish.optString("status")
        if (
            status.equals("COMPLETED", ignoreCase = true) ||
            status.equals("CAN_COMBINE", ignoreCase = true) ||
            status.equals("COMBINABLE", ignoreCase = true)
        ) {
            return true
        }

        val pieces = fish.optJSONArray("pieces")
        if (pieces != null && pieces.length() > 0) {
            var completedPieceCount = 0
            for (i in 0 until pieces.length()) {
                if (pieces.optJSONObject(i)?.optInt("num", 0) ?: 0 > 0) {
                    completedPieceCount++
                }
            }
            if (completedPieceCount >= pieces.length()) {
                return true
            }
            val obtainedPieces = fish.optInt("obtainedPieces", -1)
            if (obtainedPieces >= pieces.length()) {
                return true
            }
        }

        val attachRewardBOList = fish.optJSONArray("attachRewardBOList")
        if (attachRewardBOList != null && attachRewardBOList.length() > 0) {
            for (i in 0 until attachRewardBOList.length()) {
                if (attachRewardBOList.optJSONObject(i)?.optInt("count", 0) ?: 0 <= 0) {
                    return false
                }
            }
            return true
        }
        return false
    }

    private fun extractNestedJsonArray(
        container: JSONObject,
        key: String,
    ): JSONArray? = container.optJSONArray(key) ?: container.optJSONObject("resData")?.optJSONArray(key)

    private fun shouldCleanFriend(userId: String): Boolean {
        if (FriendGuard.shouldSkipFriend(userId, TAG, "神奇海洋好友清理")) {
            return false
        }
        var isOceanClean = cleanOceanList?.contains(userId) == true
        if (cleanOceanType?.value == CleanOceanType.DONT_CLEAN) {
            isOceanClean = !isOceanClean
        }
        return isOceanClean
    }

    private fun giveFriendPiece(friendIds: JSONArray) {
        try {
            for (index in 0 until friendIds.length()) {
                val userId = friendIds.optString(index)
                if (userId.isBlank()) continue
                val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.giveFriendPiece(userId)) ?: return
                if (isFriendPieceAlreadyGiven(jo)) {
                    Log.ocean("神奇海洋🌊[本次碎片已送出，不重复赠送]")
                    return
                }
                if (!ResChecker.checkRes(TAG, jo)) {
                    if (isFriendPieceReceiveLimit(jo)) {
                        Log.error(TAG, "神奇海洋🌊[送碎片]#好友=$userId 接收已达限，继续尝试本次其他候选 raw=$jo")
                        continue
                    }
                    Log.error(TAG, "神奇海洋🌊[送碎片]#好友=$userId 请求失败:" + extractOceanTaskFailureMessage(jo) + " raw=$jo")
                    return
                }
                Log.ocean("神奇海洋🌊[送碎片给:${UserMap.getMaskName(userId) ?: userId}]")
                extractNestedJsonArray(jo, "normalRewardVOS")?.let { checkReward(it) }
                return
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "giveFriendPiece err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun refreshOceanPropListState() {
        try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryOceanPropList()) ?: return
            ResChecker.checkRes(TAG, jo)
        } catch (t: Throwable) {
            Log.runtime(TAG, "refreshOceanPropListState err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun refreshUserRankingState() {
        try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryUserRanking()) ?: return
            if (!ResChecker.checkRes(TAG, jo)) {
                if (isHelpCleanLimit(jo)) {
                    markHelpCleanLimit(jo)
                }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "refreshUserRankingState err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun refreshUserDynamicStatisticsState() {
        try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryUserDynamicStatistics()) ?: return
            ResChecker.checkRes(TAG, jo)
        } catch (t: Throwable) {
            Log.runtime(TAG, "refreshUserDynamicStatisticsState err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun cleanFriendByUserId(userId: String): FriendCleanAttemptResult {
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) {
            return FriendCleanAttemptResult(cleaned = false, limitReached = true)
        }
        if (!shouldCleanFriend(userId)) {
            return FriendCleanAttemptResult(cleaned = false)
        }
        try {
            val friendPageResponse =
                AntOceanRpcCall.queryFriendPage(
                    userId = userId,
                    fromAct = "SAIL_AWAY",
                )
            var jo = JsonUtil.parseJSONObjectOrNull(friendPageResponse) ?: return FriendCleanAttemptResult(cleaned = false)
            if (RpcDailyCircuit.isStopResponse(jo) || RpcOfflineRisk.isHardBlocked(jo)) {
                Log.error(TAG, "好友清理停止[rpc=alipay.antocean.ocean.h5.queryFriendPage friend=$userId]: $jo")
                return FriendCleanAttemptResult(cleaned = false, stopResponse = jo)
            }
            if (!ResChecker.checkRes(TAG, jo)) {
                if (isHelpCleanLimit(jo)) {
                    markHelpCleanLimit(jo)
                    return FriendCleanAttemptResult(cleaned = false, limitReached = true)
                }
                if (isOceanFriendNotOpen(jo)) {
                    FriendCapabilityRecorder.record(
                        userId,
                        "OCEAN",
                        FriendCapabilityState.NOT_OPEN,
                        "AntOcean.queryFriendPage",
                        extractOceanResultDesc(jo),
                    )
                }
                Log.runtime(TAG, extractOceanResultDesc(jo))
                return FriendCleanAttemptResult(cleaned = false)
            }

            FriendCapabilityRecorder.record(userId, "OCEAN", FriendCapabilityState.OPEN, "AntOcean.queryFriendPage")
            queryMiscInfo(includeActivityProbe = true, targetUserId = userId)
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) {
                return FriendCleanAttemptResult(cleaned = false, limitReached = true)
            }

            jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.cleanFriendOcean(userId))
                ?: return FriendCleanAttemptResult(cleaned = false)
            if (RpcDailyCircuit.isStopResponse(jo) || RpcOfflineRisk.isHardBlocked(jo)) {
                Log.error(TAG, "好友清理停止[rpc=alipay.antocean.ocean.h5.cleanFriendOcean friend=$userId]: $jo")
                return FriendCleanAttemptResult(cleaned = false, stopResponse = jo)
            }
            if (!ResChecker.checkRes(TAG, jo)) {
                if (isHelpCleanLimit(jo)) {
                    markHelpCleanLimit(jo)
                    return FriendCleanAttemptResult(cleaned = false, limitReached = true)
                }
                Log.runtime(TAG, extractOceanResultDesc(jo))
                return FriendCleanAttemptResult(cleaned = false)
            }

            val maskName = UserMap.getMaskName(userId) ?: userId
            Log.ocean("神奇海洋🌊[帮助:${maskName}清理海域]")
            extractNestedJsonArray(jo, "cleanRewardVOS")?.let { checkReward(it) }
            extractNestedJsonArray(jo, "friendIds")?.let { giveFriendPiece(it) }
            markOceanHomeRefreshNeeded()
            return FriendCleanAttemptResult(cleaned = true)
        } catch (t: Throwable) {
            Log.runtime(TAG, "cleanFriendByUserId err:")
            Log.printStackTrace(TAG, t)
        }
        return FriendCleanAttemptResult(cleaned = false)
    }

    @Suppress("ReturnCount")
    private fun cleanFriendOcean(fillFlag: JSONObject): FriendCleanAttemptResult {
        if (!fillFlag.optBoolean("canClean")) {
            return FriendCleanAttemptResult(cleaned = false)
        }
        val userId = fillFlag.optString("userId")
        if (userId.isBlank()) {
            return FriendCleanAttemptResult(cleaned = false)
        }
        return cleanFriendByUserId(userId)
    }

    private fun fillUserFlagAndClean(
        userIds: List<String>,
        maxSuccessfulCleans: Int = Int.MAX_VALUE,
        knownFlags: Map<String, JSONObject> = emptyMap(),
    ): Int? {
        if (userIds.isEmpty() || maxSuccessfulCleans <= 0) return 0
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) return 0

        val flagsById = knownFlags.toMutableMap()
        val ja = JSONArray()
        for (id in userIds) {
            if (id.isNotBlank() && !FriendGuard.shouldSkipFriend(id, TAG, "神奇海洋好友清理")) {
                if (!flagsById.containsKey(id)) {
                    ja.put(id)
                }
            }
        }
        if (ja.length() > 0) {
            val s = AntOceanRpcCall.fillUserFlag(ja)
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return 0
            if (RpcDailyCircuit.isStopResponse(jo) || RpcOfflineRisk.isHardBlocked(jo)) {
                Log.error(TAG, "好友清理停止[rpc=alipay.antocean.ocean.h5.fillUserFlag]: $jo")
                return null
            }
            if (!ResChecker.checkRes(TAG, jo)) {
                if (isHelpCleanLimit(jo)) {
                    markHelpCleanLimit(jo)
                } else {
                    Log.runtime(TAG, extractOceanResultDesc(jo))
                }
                return 0
            }

            val fillFlagVOList = jo.optJSONArray("fillFlagVOList")
            if (fillFlagVOList != null) {
                for (i in 0 until fillFlagVOList.length()) {
                    val flag = fillFlagVOList.getJSONObject(i)
                    flagsById[flag.optString("userId")] = flag
                }
            }
        }
        var successfulCleans = 0
        // 复用首屏详情，并按随机候选顺序消费补全响应。
        for (userId in userIds) {
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) return successfulCleans
            val flag = flagsById[userId] ?: continue
            val result = cleanFriendOcean(flag)
            if (result.stopResponse != null) return null
            if (result.cleaned) successfulCleans++
            if (successfulCleans >= maxSuccessfulCleans) {
                return successfulCleans
            }
        }
        return successfulCleans
    }

    private fun queryUserRanking(maxSuccessfulCleans: Int = Int.MAX_VALUE): Int {
        var successfulCleans = 0
        try {
            if (cleanOcean?.value != true || maxSuccessfulCleans <= 0) {
                return 0
            }
            if (cleanOceanFriend?.value != true) {
                Log.ocean("海域清理[好友]帮助好友清理未开启，跳过好友海域清理")
                return 0
            }
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) {
                return 0
            }
            val s = AntOceanRpcCall.queryUserRanking()
            val jo = JsonUtil.parseJSONObjectOrNull(s) ?: return 0
            if (!ResChecker.checkRes(TAG, jo)) {
                if (isHelpCleanLimit(jo)) {
                    markHelpCleanLimit(jo)
                } else {
                    Log.runtime(TAG, extractOceanResultDesc(jo))
                }
                return 0
            }

            val candidateIds = linkedSetOf<String>()
            val knownFlags = mutableMapOf<String, JSONObject>()
            val currentUid = UserMap.currentUid
            val firstFillFlags = jo.optJSONArray("fillFlagVOList")
            if (firstFillFlags != null) {
                for (i in 0 until firstFillFlags.length()) {
                    val flag = firstFillFlags.getJSONObject(i)
                    val userId = flag.optString("userId")
                    if (userId.isNotBlank() && userId != currentUid) {
                        candidateIds.add(userId)
                        knownFlags[userId] = flag
                    }
                }
            }

            val allRankingList = jo.optJSONArray("allRankingList")
            if (allRankingList != null) {
                for (pos in 0 until allRankingList.length()) {
                    val friend = allRankingList.optJSONObject(pos)
                    val userId = friend?.optString("userId").orEmpty()
                    if (userId.isNotBlank() && userId != currentUid) {
                        candidateIds.add(userId)
                    }
                }
            }
            val pageSize = jo.optInt("pageSize", 20).takeIf { it in 1..50 } ?: 20
            // 首屏与后续好友一起随机，避免有限清理次数固定消耗在首屏。
            for (idList in candidateIds.shuffled().chunked(pageSize)) {
                if (successfulCleans >= maxSuccessfulCleans ||
                    Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)
                ) {
                    break
                }
                successfulCleans +=
                    fillUserFlagAndClean(
                        idList,
                        maxSuccessfulCleans - successfulCleans,
                        knownFlags,
                    ).let { it ?: return successfulCleans }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryUserRanking err:")
            Log.printStackTrace(TAG, t)
        }
        return successfulCleans
    }

    private suspend fun receiveTaskAward(): TaskFlowRunResult? {
        try {
            val result = TaskFlowEngine(
                adapter = OceanTaskFlowAdapter(),
                roundSleepMs = 425L,
                executionState = oceanTaskExecutionState,
            ).run()
            refreshOceanHomeIfNeeded("任务领奖/清理后")
            return result
        } catch (e: JSONException) {
            Log.runtime(TAG, "JSON解析错误: " + (e.message ?: ""))
            Log.printStackTrace(TAG, e)
        } catch (t: Throwable) {
            Log.runtime(TAG, "receiveTaskAward err:")
            Log.printStackTrace(TAG, t)
        }
        return null
    }

    internal fun expressTaskFlowAdapter(): TaskFlowAdapter {
        var entered = false
        return object : TaskFlowAdapter by OceanTaskFlowAdapter(rewardSource = "ANT_FOREST") {
            override val flowName = "快递海洋碎片"
            override val stateScope: String = flowName

            override fun query(): JSONObject {
                if (!entered) {
                    val home = JSONObject(AntOceanRpcCall.queryHomePage(
                        source = "wodekuaidiquanyi", firstTaskType = "DAOLIU_WODEKUAIDIQUANYI",
                    ))
                    if (!ResChecker.checkRes(TAG, home)) return home
                    entered = true
                }
                val response = JSONObject(AntOceanRpcCall.queryTaskList("wodekuaidiquanyi", "DAOLIU_WODEKUAIDIQUANYI"))
                if (!ResChecker.checkRes(TAG, response)) return response
                val tasks = response.optJSONArray("antOceanTaskVOList") ?: return response
                val selected = JSONArray()
                for (i in 0 until tasks.length()) {
                    val task = tasks.optJSONObject(i) ?: continue
                    if (task.optString("taskType") == "DAOLIU_WODEKUAIDIQUANYI") selected.put(task)
                }
                return response.put("antOceanTaskVOList", selected)
            }
        }
    }

    private inner class OceanTaskFlowAdapter(private val rewardSource: String? = null) : TaskFlowAdapter {
        private val handledChannelGames = mutableSetOf<String>()

        override val moduleName: String = TASK_BLACKLIST_MODULE
        override val flowName: String = "神奇海洋任务"
        override val continueCurrentRoundOnRetryableFailure: Boolean = true

        override fun query(): JSONObject {
            val response = AntOceanRpcCall.queryTaskList()
            return JsonUtil.parseJSONObjectOrNull(response) ?: JSONObject()
                .put("success", false)
                .put("resultDesc", "queryTaskList返回空或无法解析")
        }

        override fun isQuerySuccess(response: JSONObject): Boolean =
            ResChecker.checkRes(TAG, response) && response.optJSONArray("antOceanTaskVOList") != null

        override fun isQueryComplete(response: JSONObject): Boolean {
            val tasks = response.optJSONArray("antOceanTaskVOList") ?: return false
            return (0 until tasks.length()).all { !tasks.optJSONObject(it)?.optString("taskType").isNullOrBlank() }
        }

        override fun extractItems(response: JSONObject): List<TaskFlowItem> {
            val taskList = response.optJSONArray("antOceanTaskVOList") ?: return emptyList()
            val items = mutableListOf<TaskFlowItem>()
            for (i in 0 until taskList.length()) {
                val task = taskList.optJSONObject(i) ?: continue
                val bizInfo = parseJSONObject(task.opt("bizInfo")) ?: JSONObject()
                val extendInfo = parseJSONObject(task.opt("extend")) ?: JSONObject()
                val prodPlayParam = parseJSONObject(task.opt("prodPlayParam")) ?: JSONObject()
                val taskType = task.optString("taskType").trim()
                if (taskType.isBlank()) continue
                val taskTitle = bizInfo.optString("taskTitle", taskType).trim().ifBlank { taskType }
                val sceneCode = task.optString("sceneCode").trim()
                val taskStatus = task.optString("taskStatus").trim()
                val awardCount =
                    bizInfo
                        .optString("awardCount", task.optString("awardCount", "0"))
                        .trim()
                        .ifBlank { "0" }
                val taskProgress = parseOceanTaskProgressInt(task, "taskProgress")
                val taskRequire = parseOceanTaskProgressInt(task, "taskRequire")?.takeIf { it > 0 }
                val rightsTimes = parseOceanTaskProgressInt(task, "rightsTimes")
                val rightsTimesLimit = parseOceanTaskProgressInt(task, "rightsTimesLimit")?.takeIf { it > 0 }
                val receivedCount = parseOceanTaskProgressInt(extendInfo, "alreadyReceiveAwardCount")
                val raw =
                    JSONObject()
                        .put("task", task)
                        .put("bizInfo", bizInfo)
                        .put("awardCount", awardCount)
                        .put("extend", extendInfo)
                        .put("prodPlayParam", prodPlayParam)
                        .put("rightsTimes", task.opt("rightsTimes"))
                        .put("rightsTimesLimit", task.opt("rightsTimesLimit"))
                        .put("alreadyReceiveAwardCount", extendInfo.opt("alreadyReceiveAwardCount"))
                        .put("iepTaskTracer", task.optString("iepTaskTracer"))

                items.add(
                    TaskFlowItem(
                        id = taskType,
                        title = taskTitle,
                        status = taskStatus,
                        type = taskType,
                        sceneCode = sceneCode,
                        actionType =
                            task.optString("actionType").ifBlank {
                                bizInfo.optString("actionType")
                            },
                        blacklistKeys = listOf(taskType),
                        raw = raw,
                        progress = "progress=$taskProgress/$taskRequire rights=$rightsTimes/$rightsTimesLimit received=$receivedCount",
                        current = if (isConsecutiveVisitTask(taskType)) taskProgress else rightsTimes ?: taskProgress,
                        limit = if (isConsecutiveVisitTask(taskType)) taskRequire else rightsTimesLimit ?: taskRequire,
                    ),
                )
            }
            if (items.any { isConsecutiveVisitTaskWaitingForLaterDay(it, mapPhase(it)) }) {
                Status.setFlagToday(StatusFlags.FLAG_ANTOCEAN_CONSECUTIVE_VISIT_DONE)
            }
            return items
        }

        override fun mapPhase(item: TaskFlowItem): TaskFlowPhase {
            val rightsTimes = item.raw?.optString("rightsTimes")?.toIntOrNull()
            val rightsLimit = item.raw?.optString("rightsTimesLimit")?.toIntOrNull()?.takeIf { it > 0 }
            val receivedCount = item.raw?.optString("alreadyReceiveAwardCount")?.toIntOrNull()
            return when {
                isRewardReadyStatus(item.status) ||
                    (rightsTimes != null && receivedCount != null && rightsTimes > receivedCount) -> {
                    TaskFlowPhase.REWARD_READY
                }

                rightsLimit != null && receivedCount != null && receivedCount >= rightsLimit -> {
                    TaskFlowPhase.TERMINAL
                }

                isRewardReceivedStatus(item.status) && rightsTimes != null &&
                    rightsLimit != null && rightsTimes < rightsLimit -> {
                    TaskFlowPhase.READY_TO_COMPLETE
                }

                isRewardReceivedStatus(item.status) ||
                    item.status == "HAS_RECEIVED" ||
                    item.status == "DONE" ||
                    item.status == "COMPLETED" -> {
                    TaskFlowPhase.TERMINAL
                }

                item.status == TaskStatus.TODO.name && isConsecutiveVisitTask(item.type) -> {
                    mapConsecutiveVisitPhase(item)
                }

                item.status == TaskStatus.TODO.name && isHelpFriendCleanTask(item.type) -> {
                    TaskFlowPhase.READY_TO_COMPLETE
                }

                item.status == TaskStatus.TODO.name && isSelfCleanTask(item.type) -> {
                    TaskFlowPhase.READY_TO_COMPLETE
                }

                item.status == TaskStatus.TODO.name && item.type == "KBXY_QDRW_HAIYANG" &&
                    GameCenterPlayRpcCall.resolveTaskAction(item.raw).action == GameCenterPlayRpcCall.TaskAction.DEFERRED -> {
                    TaskFlowPhase.BUSINESS_ACTION
                }

                item.status == TaskStatus.TODO.name && isOceanActionTask(item.type) -> {
                    TaskFlowPhase.BUSINESS_ACTION
                }

                item.status == TaskStatus.TODO.name -> {
                    TaskFlowPhase.READY_TO_COMPLETE
                }

                else -> {
                    TaskFlowPhase.UNKNOWN
                }
            }.let { phase ->
                if (phase != TaskFlowPhase.READY_TO_COMPLETE) return@let phase
                val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
                when {
                    descriptor.objects.any { it.optString("categorizationThirdLevel") == "Playground" } -> phase
                    descriptor.isGameTask && GameCenterPlayRpcCall.resolveTaskAction(item.raw).action in setOf(
                        GameCenterPlayRpcCall.TaskAction.DEFERRED,
                        GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                    ) -> TaskFlowPhase.BUSINESS_ACTION
                    descriptor.externalGameCenterUrl != null -> phase
                    descriptor.objects.any { it.opt("autoCompleteTask") == false } &&
                        descriptor.objects.any { it.optString("categorizationFirstLevel") == "Exchange" } &&
                        descriptor.objects.none { it.optBoolean("isStrollTask") } -> TaskFlowPhase.BUSINESS_ACTION
                    item.type in setOf("DAOLIU_MAYIAFU", "DAOLIU_diantao", "XDDQ_QDRW_HAIYANG") &&
                        !descriptor.isGameTask && descriptor.objects.any {
                            it.optString("taskJumpUrl").isNotBlank() &&
                                (it.opt("autoCompleteTask") == false || it.optBoolean("finishJump"))
                        } -> TaskFlowPhase.BUSINESS_ACTION
                    else -> phase
                }
            }
        }

        override fun isPendingActionResolved(
            item: TaskFlowItem,
            action: TaskFlowAction,
            response: JSONObject,
            items: List<TaskFlowItem>,
            submitted: JSONObject?,
        ): Boolean? {
            if (action != TaskFlowAction.RECEIVE) return null
            val receipt = submitted?.optString("raw")?.let(::parseJSONObject)
            if (receipt?.optBoolean("provideRightsSuccess") == true && receipt.optInt("incAwardCount") > 0) {
                return true
            }
            val refreshed = items.singleOrNull { isSameTask(item, it) } ?: return false
            if (isRewardReceivedStatus(refreshed.status)) return true
            val before = item.raw?.optString("alreadyReceiveAwardCount")?.toIntOrNull() ?: return false
            val after = refreshed.raw?.optString("alreadyReceiveAwardCount")?.toIntOrNull() ?: return false
            return after > before
        }

        override fun hasProgress(previous: TaskFlowItem, current: TaskFlowItem): Boolean {
            val beforeReceived = previous.raw?.optInt("alreadyReceiveAwardCount", -1) ?: -1
            val afterReceived = current.raw?.optInt("alreadyReceiveAwardCount", -1) ?: -1
            if (beforeReceived >= 0 && afterReceived > beforeReceived) return true
            val previousTask = previous.raw?.optJSONObject("task") ?: return false
            val currentTask = current.raw?.optJSONObject("task") ?: return false
            return listOf("taskProgress", "rightsTimes").any { field ->
                val before = parseOceanTaskProgressInt(previousTask, field)
                val after = parseOceanTaskProgressInt(currentTask, field)
                before != null && after != null && after > before
            }
        }

        override fun shouldSkipByTodayState(item: TaskFlowItem): Boolean {
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_CONSECUTIVE_VISIT_DONE) &&
                isConsecutiveVisitTaskWaitingForLaterDay(item, mapPhase(item))
            ) {
                return true
            }
            if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT) &&
                isHelpFriendCleanTask(item.type) &&
                !isRewardReadyStatus(item.status) &&
                !isRewardReceivedStatus(item.status) &&
                item.status != TaskStatus.TODO.name
            ) {
                logOceanTaskOnce("海洋任务🌊[${item.title}]帮助清理次数已达上限，当前状态[${item.status}]不可补完成")
                return true
            }
            return false
        }

        override fun isBlacklisted(item: TaskFlowItem, autoBlacklist: Set<String>?): Boolean {
            if (shouldBypassOceanBlacklist(item)) {
                return false
            }
            val blacklisted = super<TaskFlowAdapter>.isBlacklisted(item, autoBlacklist)
            if (blacklisted) {
                logOceanTaskOnce("海洋任务🌊[${item.title}]已在黑名单中，跳过处理")
            }
            return blacklisted
        }

        override fun receive(item: TaskFlowItem): TaskFlowActionResult {
            if (mapPhase(item) == TaskFlowPhase.TERMINAL) {
                logOceanTaskOnce("海洋任务🌊[${item.title}]已处于领奖终态，跳过重复领奖")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.TERMINAL_DONE,
                    code = "ALREADY_RECEIVED_STATE",
                    message = "任务已处于已领奖终态，跳过重复领奖",
                    rpc = "AntOcean.receive.guard",
                    detail = oceanTaskActionDetail(item, "receiveGuard", "decision=MARK_HANDLED"),
                )
            }
            val response = if (rewardSource == null) {
                AntOceanRpcCall.receiveTaskAward(item.sceneCode, item.type)
            } else {
                AntOceanRpcCall.receiveTaskAward(item.sceneCode, item.type, rewardSource)
            }
            val result =
                JsonUtil.parseJSONObjectOrNull(response) ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "receiveTaskAward返回空或无法解析",
                    rpc = "AntOceanRpcCall.receiveTaskAward",
                    raw = response,
                    detail = oceanTaskActionDetail(item, "receiveTaskAward"),
                )
            if (isOceanTaskRewardNotReady(result)) {
                logOceanTaskOnce("海洋任务🌊[${item.title}]奖励未就绪，等待服务端刷新后再领取")
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    code = extractOceanTaskFailureCode(result),
                    message = extractOceanTaskFailureMessage(result),
                    rpc = "AntOceanRpcCall.receiveTaskAward",
                    raw = result.toString(),
                    detail = oceanTaskActionDetail(item, "receiveTaskAward"),
                )
            }
            if (isOceanTaskRpcSuccess(result) && result.opt("provideRightsSuccess") != false) {
                val awardCount = item.raw?.optString("awardCount", "0") ?: "0"
                Log.ocean("海洋奖励🌊[${item.title}]领取请求已受理，回查 $awardCount 拼图奖励")
                markOceanHomeRefreshNeeded()
                return TaskFlowActionResult.defer(
                    DeferredReason.STATE_CONFIRMATION,
                    message = "海洋奖励领取已受理，回查任务及奖励",
                    rpc = "AntOceanRpcCall.receiveTaskAward",
                    raw = response,
                    refreshAfterAction = true,
                    progressChanged = result.optInt("incAwardCount") > 0,
                )
            }
            return oceanTaskActionFailureResult(
                item = item,
                response = result,
                rpc = "AntOceanRpcCall.receiveTaskAward",
                detail = oceanTaskActionDetail(item, "receiveTaskAward"),
            )
        }

        override fun complete(item: TaskFlowItem): TaskFlowActionResult {
            if (isHelpFriendCleanTask(item.type)) {
                return completeHelpFriendCleanTask(item)
            }

            if (isConsecutiveVisitTask(item.type)) {
                mapConsecutiveVisitPhase(item)
                return TaskFlowActionResult.success(progressChanged = false)
            }

            if (isSelfCleanTask(item.type)) {
                return if (retrySelfOceanCleanIfNeeded(item.title)) {
                    TaskFlowActionResult.success()
                } else {
                    val detail = oceanTaskActionDetail(item, "retrySelfOceanCleanIfNeeded")
                    logOceanTaskOnce("海洋任务🌊[${item.title}]自清理业务动作当前无可推进垃圾，$detail")
                    TaskFlowActionResult.defer(
                        deferredReason = DeferredReason.NO_PROGRESS_COOLDOWN,
                        message = "自清理当前无可推进垃圾",
                        rpc = "AntOcean.retrySelfOceanCleanIfNeeded",
                        detail = detail,
                    )
                }
            }

            if (isOceanQuestionTask(item.type)) {
                return if (answerQuestion()) {
                    TaskFlowActionResult.success()
                } else {
                    TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                        message = "答题流程未完成",
                        rpc = "AntOcean.answerQuestion",
                        detail = oceanTaskActionDetail(item, "answerQuestion"),
                    )
                }
            }

            val descriptor = GameCenterPlayRpcCall.describeTask(item.raw)
            if (descriptor.externalGameCenterUrl != null) {
                return GameCenterPlayRpcCall.advanceExternalBrowseTask("oceanBrowse:${item.id}", item.raw)
            }
            if (descriptor.objects.any { it.optString("categorizationThirdLevel") == "Playground" }) {
                return finishOceanChannelGameTask(item, descriptor, handledChannelGames)
            }
            val gameDecision = GameCenterPlayRpcCall.resolveTaskAction(item.raw)
            if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.LEGACY_EXTERNAL_REPORT) {
                val mappedTask = gameDecision.mappedTask
                if (mappedTask != null) {
                    return kotlinx.coroutines.runBlocking {
                        NonDurationGameTask.advance(mappedTask, item.raw,
                            detail = oceanTaskActionDetail(item, "gameReport"), logger = Log::ocean)
                    }
                }
            }
            if (gameDecision.action == GameCenterPlayRpcCall.TaskAction.DURATION_ONLY) {
                val contract = gameDecision.contract ?: return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.PREREQUISITE_PENDING,
                    message = "海洋游戏缺少完整时长上报合同",
                    rpc = "GameCenterPlayRpcCall.resolveTaskAction",
                    detail = oceanTaskActionDetail(item, "playDuration", "missingFields=${gameDecision.missingFields.joinToString(",")}"),
                )
                return finishOceanGameTask(item, contract)
            }
            if (descriptor.isGameTask && gameDecision.action in setOf(
                    GameCenterPlayRpcCall.TaskAction.DEFERRED,
                    GameCenterPlayRpcCall.TaskAction.OWNER_BUSINESS,
                )) {
                return TaskFlowActionResult.defer(
                    DeferredReason.PREREQUISITE_PENDING,
                    message = gameDecision.reason,
                    detail = oceanTaskActionDetail(item, "businessProgress"),
                )
            }
            return finishOceanTask(item)
        }

        override fun actionKey(
            item: TaskFlowItem,
            action: TaskFlowAction,
        ): String {
            val game = GameCenterPlayRpcCall.describeTask(item.raw)
            return "${action.logName}:${buildOceanTaskBizKey(item.sceneCode, item.type, item.title)}:" +
                "${game.gameAppId}:${game.source}:${game.gameTaskType}:${game.contract?.playTime}:${item.progress}"
        }

        override fun onQueryFailed(response: JSONObject) {
            val code = extractOceanTaskFailureCode(response).ifBlank { "未知" }
            val missingList = if (response.optJSONArray("antOceanTaskVOList") == null) "，未返回任务列表" else ""
            logError("$flowName[任务查询失败] code=$code$missingList")
        }

        override fun onUnknownPhase(
            item: TaskFlowItem,
            phase: TaskFlowPhase,
        ) {
            Log.error(
                TAG,
                "$flowName[未知状态：${item.title}] taskId=${item.id.ifBlank { "UNKNOWN" }} " +
                    "status=${item.status.ifBlank { "UNKNOWN" }} actionType=${item.actionType.ifBlank { "UNKNOWN" }}",
            )
        }

        override fun logInfo(message: String) {
            Log.ocean(message)
        }

        override fun logError(message: String) {
            Log.error(TAG, message)
        }

        private fun isConsecutiveVisitTaskWaitingForLaterDay(
            item: TaskFlowItem,
            phase: TaskFlowPhase,
        ): Boolean {
            val limit = item.limit ?: return false
            val current = item.current ?: return false
            return phase == TaskFlowPhase.BUSINESS_ACTION &&
                item.status == TaskStatus.TODO.name &&
                isConsecutiveVisitTask(item.type) &&
                current < limit
        }
    }

    private fun mapConsecutiveVisitPhase(item: TaskFlowItem): TaskFlowPhase {
        val current = item.current ?: 0
        val limit = item.limit
        val progressMessage =
            when {
                limit == null -> "缺少有效进度[${item.progress}]，等待服务端刷新"
                current < limit -> "进度未满[$current/$limit]，等待连续访问进度推进"
                else -> "进度已满[$current/$limit]，等待服务端刷新为可领奖状态"
            }
        logOceanTaskOnce("海洋任务🌊[${item.title}]$progressMessage，不调用finishTask")
        return TaskFlowPhase.BUSINESS_ACTION
    }

    private fun shouldBypassOceanBlacklist(item: TaskFlowItem): Boolean =
        isRewardReceivedStatus(item.status) ||
            isHelpFriendCleanTask(item.type) ||
            isConsecutiveVisitTask(item.type)

    private fun completeHelpFriendCleanTask(item: TaskFlowItem): TaskFlowActionResult {
        if (cleanOcean?.value != true) {
            logOceanTaskOnce("海洋任务🌊[${item.title}]好友清理未开启，等待手动完成")
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.PREREQUISITE_PENDING,
                message = "好友清理未开启，等待手动完成",
                rpc = "AntOcean.completeHelpFriendCleanTask",
                detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
            )
        }
        if (cleanOceanFriend?.value != true) {
            logOceanTaskOnce("海洋任务🌊[${item.title}]帮助好友清理未开启，等待手动完成")
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.PREREQUISITE_PENDING,
                message = "帮助好友清理未开启，等待手动完成",
                rpc = "AntOcean.completeHelpFriendCleanTask",
                detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
            )
        }
        if (Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) {
            logOceanTaskOnce("海洋任务🌊[${item.title}]帮助清理次数已达上限，等待后续任务状态刷新")
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.CAPACITY_LIMIT,
                message = "帮助清理次数已达上限",
                rpc = "AntOcean.completeHelpFriendCleanTask",
                detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
            )
        }

        val taskEntryHomePage =
            queryHomePageData(showTaskPanel = true)
                ?: return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "任务入口主页刷新失败",
                    rpc = "AntOcean.queryHomePageData",
                    detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                )
        rememberSelfOceanState(taskEntryHomePage.optJSONObject("userInfoVO"))
        rememberCurrentSeaAreaCode(taskEntryHomePage)
        logOceanTaskOnce("海洋任务🌊[${item.title}]从任务面板入口触发一次好友清理")

        val skipUsers = JSONObject()
        repeat(20) {
            val sailingAwayResponse = AntOceanRpcCall.sailingAway(skipUsers)
            val sailingAwayResult =
                JsonUtil.parseJSONObjectOrNull(sailingAwayResponse)
                    ?: return TaskFlowActionResult.failure(
                        failureType = TaskRpcFailureType.RETRYABLE_RPC,
                        message = "sailingAway返回空或无法解析",
                        rpc = "AntOceanRpcCall.sailingAway",
                        raw = sailingAwayResponse,
                        detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                    )
            if (!ResChecker.checkRes(TAG, sailingAwayResult)) {
                if (isHelpCleanLimit(sailingAwayResult)) {
                    markHelpCleanLimit(sailingAwayResult)
                    return TaskFlowActionResult.defer(
                        deferredReason = DeferredReason.CAPACITY_LIMIT,
                        message = "帮助清理次数已达上限",
                        rpc = "AntOceanRpcCall.sailingAway",
                        detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                    )
                }
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    code = extractOceanTaskFailureCode(sailingAwayResult),
                    message = extractOceanResultDesc(sailingAwayResult),
                    rpc = "AntOceanRpcCall.sailingAway",
                    raw = sailingAwayResult.toString(),
                    detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                )
            }

            val friendUserId =
                sailingAwayResult.optString("friendId").ifBlank {
                    sailingAwayResult.optJSONObject("resData")?.optString("friendId").orEmpty()
                }
            if (friendUserId.isBlank()) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.PREREQUISITE_PENDING,
                    message = "任务入口未返回可清理好友",
                    rpc = "AntOceanRpcCall.sailingAway",
                    detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                )
            }
            if (!shouldCleanFriend(friendUserId)) {
                skipUsers.put(friendUserId, "clean")
                return@repeat
            }

            val cleanResult = cleanFriendByUserId(friendUserId)
            cleanResult.stopResponse?.let { response ->
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    code = extractOceanTaskFailureCode(response),
                    message = extractOceanResultDesc(response),
                    rpc = response.optString("rpcMethod").ifBlank { "AntOcean.cleanFriendByUserId" },
                    raw = response.toString(),
                    detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                    stopCurrentRound = true,
                )
            }
            if (cleanResult.cleaned) {
                queryMiscInfo()
                refreshOceanPropListState()
                queryNotice(OceanNoticeScene.TASK_AND_GAME)
                refreshUserRankingState()
                refreshUserDynamicStatisticsState()
                return TaskFlowActionResult.success(refreshAfterAction = true)
            }
            if (cleanResult.limitReached || Status.hasFlagToday(StatusFlags.FLAG_ANTOCEAN_HELP_CLEAN_ALL_FRIEND_LIMIT)) {
                return TaskFlowActionResult.defer(
                    deferredReason = DeferredReason.CAPACITY_LIMIT,
                    message = "帮助清理次数已达上限",
                    rpc = "AntOcean.completeHelpFriendCleanTask",
                    detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
                )
            }
            skipUsers.put(friendUserId, "clean")
        }

        return TaskFlowActionResult.defer(
            deferredReason = DeferredReason.PREREQUISITE_PENDING,
            message = "任务入口未找到符合清理规则的好友，等待手动完成",
            rpc = "AntOcean.completeHelpFriendCleanTask",
            detail = oceanTaskActionDetail(item, "helpFriendCleanTask"),
        )
    }

    private fun finishOceanTask(item: TaskFlowItem): TaskFlowActionResult =
        handleOceanTaskFinish(
            item = item,
            response = AntOceanRpcCall.finishTask(item.sceneCode, item.type),
            rpc = "AntOceanRpcCall.finishTask",
        )

    private fun finishOceanChannelGameTask(
        item: TaskFlowItem,
        descriptor: GameCenterPlayRpcCall.GameTaskDescriptor,
        handledGames: MutableSet<String>,
    ): TaskFlowActionResult {
        val source = descriptor.source
        val trafficDriverId = descriptor.urlParameters["trafficDriverId"].orEmpty().ifBlank { source }
        if (source.isBlank()) {
            return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "海洋游戏入口缺少来源",
                rpc = "GameCenterPlayRpcCall.describeTask",
                detail = oceanTaskActionDetail(item, "channelGame"),
            )
        }
        val home = GameCenterPlayRpcCall.queryGameCenterHome(source, trafficDriverId)
        if (!home.accepted) {
            return TaskFlowActionResult.failure(
                failureType = home.failureType,
                message = "海洋游戏列表查询失败",
                rpc = "GameCenterPlayRpcCall.queryGameCenterHome",
                raw = home.raw,
            )
        }
        val games = home.response?.optJSONObject("data")?.optJSONObject("usedGameModule")?.optJSONArray("gameList")
            ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW,
                message = "海洋游戏首页缺少游戏列表",
                rpc = "GameCenterPlayRpcCall.queryGameCenterHome",
                raw = home.raw,
            )
        var completedAny = false
        var firstFailure: TaskFlowActionResult? = null
        var lastRaw = ""
        for (index in 0 until games.length()) {
            val game = games.optJSONObject(index) ?: continue
            val gameId = game.optString("gameId")
            val appId = game.optString("appId")
            if (gameId.isBlank() || appId.isBlank() || !handledGames.add("${item.id}:${item.progress}:$gameId")) continue
            val gameModuleId = game.optString("gameModuleId").ifBlank { game.optString("moduleId") }.ifBlank { source }
            val consult = GameCenterPlayRpcCall.consultGameFloatingBall(gameId, gameModuleId, source, trafficDriverId)
            if (!consult.accepted) {
                if (firstFailure == null) firstFailure = TaskFlowActionResult.failure(
                    failureType = consult.failureType,
                    message = "海洋游戏浮球查询失败",
                    rpc = "GameCenterPlayRpcCall.consultGameFloatingBall",
                    raw = consult.raw,
                )
                continue
            }
            val types = consult.response?.optJSONObject("data")?.optJSONArray("floatingBallTypeList") ?: continue
            if ((0 until types.length()).none { types.optString(it) == "CHANNEL_FLOATING_BALL" }) continue
            val seconds = consult.timeSeconds ?: continue
            val duration = GameCenterPlayRpcCall.submitForAck(
                GameCenterPlayRpcCall.Contract(appId, (seconds.toLong() + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), source),
            )
            if (!duration.accepted) {
                if (firstFailure == null) firstFailure = TaskFlowActionResult.failure(
                    failureType = duration.failureType,
                    message = "海洋游戏时长上报失败",
                    rpc = "GameCenterPlayRpcCall.submit",
                    raw = duration.raw,
                )
                continue
            }
            val complete = GameCenterPlayRpcCall.completeGameFloatingBall(
                gameId, gameModuleId, source, trafficDriverId, JSONArray().put("CHANNEL_FLOATING_BALL"),
            )
            lastRaw = complete.raw
            if (!complete.accepted) {
                if (firstFailure == null) firstFailure = TaskFlowActionResult.failure(
                    failureType = complete.failureType,
                    message = "海洋游戏浮球完成失败",
                    rpc = "GameCenterPlayRpcCall.completeGameFloatingBall",
                    raw = complete.raw,
                )
                continue
            }
            completedAny = true
            Log.ocean("海洋任务🌊[${item.title}]频道游戏[$gameId]浮球请求已受理，等待任务列表确认进度")
        }
        if (completedAny) {
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.STATE_CONFIRMATION,
                message = "海洋游戏浮球请求已受理，刷新任务列表确认进度",
                rpc = "GameCenterPlayRpcCall.completeGameFloatingBall",
                raw = lastRaw,
                detail = oceanTaskActionDetail(item, "channelGame"),
                refreshAfterAction = true,
            ).copy(submissionStarted = true)
        }
        firstFailure?.let { return it }
        return TaskFlowActionResult.defer(
            deferredReason = DeferredReason.NO_PROGRESS_COOLDOWN,
            message = "本次查询未找到可用频道浮球，未提交试玩",
            rpc = "GameCenterPlayRpcCall.consultGameFloatingBall",
            detail = oceanTaskActionDetail(item, "channelGame"),
        ).copy(submissionStarted = false)
    }

    private fun finishOceanGameTask(
        item: TaskFlowItem,
        contract: GameCenterPlayRpcCall.Contract,
    ): TaskFlowActionResult {
        val durationAck =
            try {
                GameCenterPlayRpcCall.submitForAck(contract)
            } catch (t: Throwable) {
                return TaskFlowActionResult.failure(
                    failureType = TaskRpcFailureType.RETRYABLE_RPC,
                    message = "海洋游戏时长上报异常",
                    rpc = "GameCenterPlayRpcCall.submit",
                    detail = oceanTaskActionDetail(item, "playDuration") + " error=${t.message}",
                )
            }
        val durationResponse = durationAck.response
            ?: return TaskFlowActionResult.failure(
                failureType = durationAck.failureType,
                message = "海洋游戏时长动作响应无法解析",
                rpc = "GameCenterPlayRpcCall.submit",
                raw = durationAck.raw,
                detail = oceanTaskActionDetail(item, "playDuration"),
            )
        if (!durationAck.accepted) {
            return TaskFlowActionResult.failure(
                failureType = durationAck.failureType,
                code = durationResponse.optString("resultCode", durationResponse.optString("errorCode")),
                message = durationResponse.optString("resultDesc", durationResponse.optString("desc", durationAck.raw)),
                rpc = "GameCenterPlayRpcCall.submit",
                raw = durationAck.raw,
                detail = oceanTaskActionDetail(item, "playDuration"),
                continueCurrentRoundOnFailure = durationAck.failureType == TaskRpcFailureType.RETRYABLE_RPC,
            )
        }
        Log.ocean("海洋任务🌊[${item.title}]时长已上报")
        // 抓包显示时长上报后原任务列表即可转为 FINISHED；保持刷新确认，不额外提交普通完成动作。
        return TaskFlowActionResult.defer(
            deferredReason = DeferredReason.STATE_CONFIRMATION,
            message = "海洋游戏时长已上报，刷新任务列表确认进度",
            rpc = "GameCenterPlayRpcCall.submit",
            raw = durationAck.raw,
            detail = oceanTaskActionDetail(item, "playDuration"),
            refreshAfterAction = true,
        ).copy(submissionStarted = true)
    }

    private fun handleOceanTaskFinish(
        item: TaskFlowItem,
        response: String,
        rpc: String,
    ): TaskFlowActionResult {
        val result =
            JsonUtil.parseJSONObjectOrNull(response) ?: return TaskFlowActionResult.failure(
                failureType = TaskRpcFailureType.RETRYABLE_RPC,
                message = "finishTask返回空或无法解析",
                rpc = rpc,
                raw = response,
                detail = oceanTaskActionDetail(item, "finishTask"),
            )
        if (isOceanTaskRpcSuccess(result)) {
            Log.ocean("海洋任务🌊完成请求已受理[${item.title}]，等待任务列表确认")
            return TaskFlowActionResult.defer(
                deferredReason = DeferredReason.STATE_CONFIRMATION,
                message = "finishTask已返回成功，刷新海洋任务列表及奖励",
                rpc = rpc,
                raw = result.toString(),
                detail = oceanTaskActionDetail(item, "finishTask"),
                refreshAfterAction = true,
                progressChanged = result.optInt("incAwardCount") > 0 ||
                    (result.optJSONObject("finishAwardResultVO")?.optInt("deltaAwardCount") ?: 0) > 0,
            )
        }
        val failure = oceanTaskActionFailureResult(
            item = item,
            response = result,
            rpc = rpc,
            detail = oceanTaskActionDetail(item, "finishTask"),
        )
        return failure
    }

    private fun oceanTaskActionFailureResult(
        item: TaskFlowItem,
        response: JSONObject,
        rpc: String,
        detail: String,
    ): TaskFlowActionResult {
        val failureType = classifyOceanTaskFailure(response)
        return TaskFlowActionResult.failure(
            failureType = failureType,
            code = extractOceanTaskFailureCode(response),
            message = extractOceanTaskFailureMessage(response),
            rpc = rpc,
            raw = response.toString(),
            detail = detail,
        )
    }

    private fun oceanTaskActionDetail(
        item: TaskFlowItem,
        action: String,
        extra: String = "",
    ): String {
        val rightsTimes = item.raw?.opt("rightsTimes")
        val rightsTimesLimit = item.raw?.opt("rightsTimesLimit")
        val alreadyReceiveAwardCount = item.raw?.opt("alreadyReceiveAwardCount")
        val iepTaskTracer = item.raw?.optString("iepTaskTracer").orEmpty()
        return buildString {
            append("taskType=")
            append(item.type)
            append(" sceneCode=")
            append(item.sceneCode)
            append(" action=")
            append(action)
            if (rightsTimes != null && rightsTimes != JSONObject.NULL) {
                append(" rightsTimes=")
                append(rightsTimes)
            }
            if (rightsTimesLimit != null && rightsTimesLimit != JSONObject.NULL) {
                append(" rightsTimesLimit=")
                append(rightsTimesLimit)
            }
            if (alreadyReceiveAwardCount != null && alreadyReceiveAwardCount != JSONObject.NULL) {
                append(" alreadyReceiveAwardCount=")
                append(alreadyReceiveAwardCount)
            }
            if (iepTaskTracer.isNotBlank()) {
                append(" iepTaskTracer=")
                append(iepTaskTracer)
            }
            if (extra.isNotBlank()) {
                append(" ")
                append(extra)
            }
        }
    }

    private fun isOceanTaskRpcSuccess(response: JSONObject): Boolean {
        if (response.opt("success") == false || response.opt("isSuccess") == false) return false
        if (response.optBoolean("success") || response.optBoolean("isSuccess")) {
            return true
        }
        if (response.optString("code") == "100000000") {
            return true
        }
        when (val resultCode = response.opt("resultCode")) {
            is Number -> {
                if (resultCode.toInt() == 100 || resultCode.toInt() == 200) return true
            }

            is String -> {
                if (
                    resultCode.equals("SUCCESS", ignoreCase = true) ||
                    resultCode == "100" ||
                    resultCode == "200"
                ) {
                    return true
                }
            }
        }
        return response.optString("memo").equals("SUCCESS", ignoreCase = true)
    }

    private fun classifyOceanTaskFailure(response: JSONObject): TaskRpcFailureType {
        val code = extractOceanTaskFailureCode(response)
        return when {
            code in
                setOf(
                    "400000030",
                    "400000012",
                    "RECEIVE_REWARD_REPEATED",
                    "TASK_ALREADY_FINISHED",
                    "TASK_HAS_FINISHED",
                    "REPEAT_FINISH",
                    "REPEAT_REWARD",
                ) -> {
                TaskRpcFailureType.TERMINAL_DONE
            }

            code in
                setOf(
                    "CAMP_TRIGGER_ERROR",
                    "HELP_CLEAN_LIMIT",
                    "HELP_CLEAN_ALL_FRIEND_LIMIT",
                    "RECEIVE_PIECE_LIMIT",
                ) -> {
                TaskRpcFailureType.BUSINESS_LIMIT
            }

            code == "400000040" -> {
                // 当前任务类型不支持该RPC完成，自动加入黑名单；领奖阶段不受黑名单影响。
                TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE
            }

            code in setOf("20020012", "TASK_ID_INVALID", "ILLEGAL_ARGUMENT", "PROMISE_TEMPLATE_NOT_EXIST") -> {
                TaskRpcFailureType.NON_RETRYABLE_INVALID
            }

            code in
                setOf(
                    "3000",
                    "400000004",
                    "REMOTE_INVOKE_EXCEPTION",
                    "OP_REPEAT_CHECK",
                    "SYSTEM_BUSY",
                    "NETWORK_ERROR",
                    "1009",
                    "I07",
                    "USER_FREQUENTLY_LOCK",
                ) ||
                isOceanFailureMarkedRetryable(response) -> {
                TaskRpcFailureType.RETRYABLE_RPC
            }

            else -> {
                TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW
            }
        }
    }

    private fun isFriendPieceAlreadyGiven(response: JSONObject): Boolean =
        extractOceanTaskFailureCode(response) == "PIECE_HAVE_GAVE"

    private fun isFriendPieceReceiveLimit(response: JSONObject): Boolean =
        extractOceanTaskFailureCode(response) == "RECEIVE_PIECE_LIMIT"

    private fun extractOceanTaskFailureCode(response: JSONObject): String =
        response
            .optString("code")
            .ifBlank { response.optString("errorCode") }
            .ifBlank { response.optString("resultCode") }

    private fun extractOceanTaskFailureMessage(response: JSONObject): String =
        response
            .optString("desc")
            .ifBlank { response.optString("errorMsg") }
            .ifBlank { response.optString("resultDesc") }
            .ifBlank { response.optString("memo") }
            .ifBlank { response.optString("message") }
            .ifBlank { response.toString() }

    private fun isOceanFailureMarkedRetryable(response: JSONObject): Boolean {
        response.optJSONObject("resData")?.let {
            return isOceanFailureMarkedRetryable(it)
        }
        return listOf("retryable", "retriable", "canRetry").any { key ->
            response.has(key) && response.optBoolean(key, false)
        }
    }

    private fun logOceanTaskOnce(message: String) {
        if (loggedMessages.add(message)) {
            Log.ocean(message)
        }
    }

    private fun isRewardReadyStatus(taskStatus: String): Boolean =
        taskStatus == TaskStatus.FINISHED.name ||
            taskStatus == "COMPLETE" ||
            taskStatus == "WAIT_RECEIVE" ||
            taskStatus == "TO_RECEIVE"

    private fun isRewardReceivedStatus(taskStatus: String): Boolean =
        taskStatus == TaskStatus.RECEIVED.name ||
            taskStatus == "HAS_RECEIVED"

    private fun isOceanTaskRewardNotReady(jo: JSONObject): Boolean =
        extractOceanTaskFailureCode(jo) == "400000004"

    private fun parseOceanTaskProgressInt(
        task: JSONObject,
        key: String,
    ): Int? =
        when (val value = task.opt(key)) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            null -> null
            else -> value.toString().trim().toIntOrNull()
        }

    private fun parseJSONObject(value: Any?): JSONObject? =
        when (value) {
            is JSONObject -> value
            is String -> JsonUtil.parseJSONObjectOrNull(value)
            else -> null
        }

    private fun logOceanPdlAwardFailure(
        taskType: String,
        taskTitle: String,
        response: JSONObject,
    ) {
        val failureType = classifyOceanTaskFailure(response)
        val code = extractOceanTaskFailureCode(response).ifBlank { "UNKNOWN" }
        val message = extractOceanTaskFailureMessage(response).ifBlank { "UNKNOWN" }
        val detail =
            "module=神奇海洋 taskType=$taskType taskName=$taskTitle " +
                "action=PDLreceiveTaskAward code=$code msg=$message raw=$response"
        val logMessage =
            "潘多拉海洋任务[$taskTitle] classification=$failureType " +
                "decision=${oceanPdlDecisionText(failureType)} $detail"
        if (failureType == TaskRpcFailureType.TERMINAL_DONE) {
            Log.ocean(logMessage)
        } else {
            Log.error(TAG, logMessage)
        }
    }

    private fun oceanPdlDecisionText(failureType: TaskRpcFailureType): String =
        when (failureType) {
            TaskRpcFailureType.TERMINAL_DONE -> "MARK_HANDLED"

            TaskRpcFailureType.BUSINESS_LIMIT -> "STOP_TODAY_OR_CURRENT_CHAIN"

            TaskRpcFailureType.UNSUPPORTED_NO_CLOSURE,
            TaskRpcFailureType.NON_RETRYABLE_INVALID,
            -> "LOG_ONLY"

            TaskRpcFailureType.RETRYABLE_RPC -> "RETRY_LATER"

            TaskRpcFailureType.UNKNOWN_NEEDS_REVIEW -> "LOG_ONLY"
        }

    private fun queryNotice(scene: OceanNoticeScene) {
        try {
            val jo =
                JsonUtil.parseJSONObjectOrNull(
                    AntOceanRpcCall.queryNotice(buildOceanNoticeReqList(scene)),
                ) ?: return
            if (!ResChecker.checkRes(TAG, jo)) {
                return
            }
            val noticeInfoList = jo.optJSONArray("noticeInfoList") ?: return
            var needQueryPopup = false
            for (index in 0 until noticeInfoList.length()) {
                val noticeInfo = noticeInfoList.optJSONObject(index) ?: continue
                val noticeType = noticeInfo.optString("noticeType")
                val haveNotice = noticeInfo.optBoolean("haveNotice")
                val extendInfo = parseJSONObject(noticeInfo.opt("extendInfo"))
                when (noticeType) {
                    "INDEX_TASK_NOTICE" -> {
                        val todoTaskNum = extendInfo?.optInt("todoTaskNum", 0) ?: 0
                        val taskCanReceiveRewardNum = extendInfo?.optInt("taskCanReceiveRewardNum", 0) ?: 0
                        if (haveNotice || todoTaskNum > 0 || taskCanReceiveRewardNum > 0) {
                            Log.ocean("海洋任务🌊[待完成:$todoTaskNum,待领取:$taskCanReceiveRewardNum]")
                        }
                    }

                    "CULTIVATION_LIST_ENTRANCE" -> {
                        if (haveNotice) {
                            needQueryPopup = true
                            logOceanActivityEntranceDetected()
                        }
                    }

                    "INDEX_GAME_ENTRY_NOTICE" -> {
                        val todoTaskNum = extendInfo?.optInt("todoTaskNum", -1) ?: -1
                        if (haveNotice || todoTaskNum > 0) {
                            if (todoTaskNum >= 0) Log.ocean("海洋游戏🌊[入口汇总待办:$todoTaskNum]")
                            needQueryPopup = true
                        }
                    }

                    "INTERACT_RECEIVE_PIECE" -> {
                        if (haveNotice) {
                            Log.ocean("海洋拼图🌊[存在可领取互动拼图]")
                        }
                    }
                }
            }
            if (needQueryPopup) {
                queryPopupWin()
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryNotice err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun queryPopupWin() {
        try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.popupWin()) ?: return
            if (!ResChecker.checkRes(TAG, jo)) {
                return
            }
            val refinedOpsVOList = jo.optJSONArray("refinedOpsVOList") ?: return
            for (index in 0 until refinedOpsVOList.length()) {
                val item = refinedOpsVOList.optJSONObject(index) ?: continue
                val renderValue = item.optJSONObject("renderValue")
                val jumpUrl = renderValue?.optString("jumpUrl").orEmpty()
                if (jumpUrl.contains("cultivationDetail") || jumpUrl.contains("projectCode")) {
                    logOceanActivityEntranceDetected()
                    return
                }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryPopupWin err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun queryRefinedMaterial() {
        try {
            val jo = JsonUtil.parseJSONObjectOrNull(AntOceanRpcCall.queryRefinedMaterial()) ?: return
            if (!ResChecker.checkRes(TAG, jo)) {
                return
            }
            val userDynamicsVOList = jo.optJSONArray("userDynamicsVOList") ?: return
            if (userDynamicsVOList.length() > 0) {
                Log.ocean("海洋动态🌊[检测到${userDynamicsVOList.length()}条精炼物料动态]")
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryRefinedMaterial err:")
            Log.printStackTrace(TAG, t)
        }
    }

    // 海洋答题任务
    private fun answerQuestion(): Boolean {
        try {
            val questionResponse = AntOceanRpcCall.getQuestion()
            val questionJson = JsonUtil.parseJSONObjectOrNull(questionResponse) ?: return false
            if (questionJson.getBoolean("answered")) {
                Log.runtime(TAG, "问题已经被回答过，跳过答题流程")
                return false
            }
            if (questionJson.getInt("resultCode") == 200) {
                val questionId = questionJson.getString("questionId")
                val options = questionJson.getJSONArray("options")
                val answer = options.getString(0)
                val submitResponse = AntOceanRpcCall.submitAnswer(answer, questionId)
                val submitJson = JsonUtil.parseJSONObjectOrNull(submitResponse) ?: return false
                if (submitJson.getInt("resultCode") == 200) {
                    Log.ocean("🌊海洋答题成功")
                    return true
                } else {
                    Log.error(TAG, "海洋答题失败：$submitJson")
                }
            } else {
                Log.error(TAG, "海洋获取问题失败：$questionJson")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "海洋答题错误", t)
        }
        return false
    }

    /**
     * 潘多拉海洋任务领取
     */
    private suspend fun doOceanPDLTask() {
        try {
            Log.runtime(TAG, "执行潘多拉海域任务")
            val homeResponse = AntOceanRpcCall.PDLqueryReplicaHome()
            val homeJson = JsonUtil.parseJSONObjectOrNull(homeResponse) ?: return
            if (ResChecker.checkRes(TAG, homeJson)) {
                val taskListResponse = AntOceanRpcCall.PDLqueryTaskList()
                val taskListJson = JsonUtil.parseJSONObjectOrNull(taskListResponse) ?: return
                val antOceanTaskVOList = taskListJson.optJSONArray("antOceanTaskVOList") ?: return
                for (i in 0 until antOceanTaskVOList.length()) {
                    val task = antOceanTaskVOList.optJSONObject(i) ?: continue
                    val taskStatus = task.optString("taskStatus")
                    if (isRewardReadyStatus(taskStatus)) {
                        val bizInfo = parseJSONObject(task.opt("bizInfo")) ?: JSONObject()
                        val taskTitle = bizInfo.optString("taskTitle", task.optString("taskType"))
                        val awardCount = bizInfo.optString("awardCount", task.optString("awardCount", "0"))
                        val taskType = task.getString("taskType")
                        val receiveTaskResponse = AntOceanRpcCall.PDLreceiveTaskAward(taskType)
                        val receiveTaskJson = JsonUtil.parseJSONObjectOrNull(receiveTaskResponse) ?: continue
                        if (isOceanTaskRpcSuccess(receiveTaskJson)) {
                            Log.ocean("海洋奖励🌊[领取:$taskTitle]获得潘多拉能量x$awardCount")
                        } else {
                            logOceanPdlAwardFailure(taskType, taskTitle, receiveTaskJson)
                        }
                    }
                }
            } else {
                Log.ocean("PDLqueryReplicaHome调用失败: ${homeJson.optString("message")}")
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "doOceanPDLTask err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun protectOcean() {
        val protectionType = userprotectType?.value ?: return
        val configuredTargets = protectOceanList?.value ?: return
        val selectedCodes =
            configuredTargets
                .mapNotNull { (code, count) ->
                    code
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.takeIf { (count ?: 0) > 0 }
                }.toSet()
        if (selectedCodes.isEmpty()) {
            Log.ocean("海洋生态保护列表未配置有效目标，跳过申请")
            return
        }

        try {
            val response = AntOceanRpcCall.queryCultivationList()
            val responseJson =
                JsonUtil.parseJSONObjectOrNull(response) ?: run {
                    Log.error(TAG, "海洋生态保护查询失败: 响应不可解析")
                    return
                }
            if (!ResChecker.checkRes(TAG, responseJson)) {
                Log.error(
                    TAG,
                    "海洋生态保护查询失败[resultDesc=${responseJson.optString("resultDesc")}, raw=$responseJson]",
                )
                return
            }
            val cultivationList =
                responseJson.optJSONArray("cultivationItemVOList") ?: run {
                    Log.error(TAG, "海洋生态保护查询失败: 缺少cultivationItemVOList")
                    return
                }

            val skippedCodes = selectedCodes.toMutableSet()
            for (i in 0 until cultivationList.length()) {
                val cultivation = parseOceanCultivation(cultivationList.optJSONObject(i)) ?: continue
                if (cultivation.cultivationCode !in selectedCodes) {
                    continue
                }
                if (!cultivation.matchesProtectionType(protectionType) ||
                    cultivation.applyAction != ApplyAction.AVAILABLE.name
                ) {
                    continue
                }
                val targetCount = configuredTargets[cultivation.cultivationCode] ?: continue
                if (targetCount <= 0) {
                    continue
                }
                skippedCodes.remove(cultivation.cultivationCode)
                oceanExchangeTree(
                    cultivation.cultivationCode,
                    cultivation.projectCode,
                    cultivation.cultivationName,
                    targetCount,
                )
            }
            if (skippedCodes.isNotEmpty()) {
                Log.ocean(
                    "海洋生态保护跳过配置项[${skippedCodes.joinToString()}]：不在当前范围、不可申请或未出现在当前候选中",
                )
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "protectOcean err:")
            Log.printStackTrace(TAG, t)
        }
    }

    private suspend fun oceanExchangeTree(
        cultivationCode: String,
        projectCode: String,
        itemName: String,
        count: Int,
    ) {
        try {
            var appliedTimes = queryCultivationDetail(cultivationCode, projectCode, count)
            if (appliedTimes < 0) return

            while (appliedTimes in 1..count) {
                val response = AntOceanRpcCall.oceanExchangeTree(cultivationCode, projectCode)
                val responseJson = JsonUtil.parseJSONObjectOrNull(response)
                if (responseJson == null) {
                    Log.error(
                        TAG,
                        "海洋生态申请失败[cultivationCode=$cultivationCode, projectCode=$projectCode, itemName=$itemName]: 响应不可解析",
                    )
                    break
                }
                if (!ResChecker.checkRes(TAG, responseJson)) {
                    Log.error(
                        TAG,
                        "海洋生态申请失败[cultivationCode=$cultivationCode, projectCode=$projectCode, itemName=$itemName, resultDesc=${responseJson.optString(
                            "resultDesc",
                        )}, raw=$responseJson]",
                    )
                    break
                }
                val awards =
                    buildString {
                        responseJson.optJSONArray("rewardItemVOs")?.let { awardInfos ->
                            for (i in 0 until awardInfos.length()) {
                                val award = awardInfos.optJSONObject(i)
                                if (award != null) {
                                    val name = award.optString("name")
                                    if (name.isNotEmpty()) {
                                        if (isNotEmpty()) append(";")
                                        append(name).append("*").append(award.optInt("num", 0))
                                    }
                                }
                            }
                        }
                    }
                val resultMessage =
                    if (awards.isEmpty()) {
                        "保护海洋生态🏖️[$itemName]#第${appliedTimes}次申请成功，奖励明细未返回"
                    } else {
                        "保护海洋生态🏖️[$itemName]#第${appliedTimes}次-获得奖励$awards"
                    }
                Log.ocean(resultMessage)

                val nextAppliedTimes = queryCultivationDetail(cultivationCode, projectCode, count)
                if (nextAppliedTimes < 0) {
                    break
                }
                if (nextAppliedTimes <= appliedTimes) {
                    Log.error(
                        TAG,
                        "海洋生态申请后未确认进展[cultivationCode=$cultivationCode, projectCode=$projectCode, itemName=$itemName, expectedNext=$appliedTimes, actualNext=$nextAppliedTimes]",
                    )
                    break
                }
                appliedTimes = nextAppliedTimes
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "海洋生态申请错误:", t)
        }
    }

    private suspend fun queryCultivationDetail(
        cultivationCode: String,
        projectCode: String,
        count: Int,
    ): Int {
        try {
            val response = AntOceanRpcCall.queryCultivationDetail(cultivationCode, projectCode)
            val responseJson =
                JsonUtil.parseJSONObjectOrNull(response) ?: run {
                    Log.error(
                        TAG,
                        "海洋生态详情查询失败[cultivationCode=$cultivationCode, projectCode=$projectCode]: 响应不可解析",
                    )
                    return -1
                }
            if (!ResChecker.checkRes(TAG, responseJson)) {
                Log.error(
                    TAG,
                    "海洋生态详情查询失败[cultivationCode=$cultivationCode, projectCode=$projectCode, resultDesc=${responseJson.optString(
                        "resultDesc",
                    )}, raw=$responseJson]",
                )
                return -1
            }
            val userInfo =
                responseJson.optJSONObject("userInfoVO") ?: run {
                    Log.error(TAG, "海洋生态详情查询失败[cultivationCode=$cultivationCode]: 缺少userInfoVO")
                    return -1
                }
            val cultivationDetail =
                responseJson.optJSONObject("cultivationDetailVO") ?: run {
                    Log.error(TAG, "海洋生态详情查询失败[cultivationCode=$cultivationCode]: 缺少cultivationDetailVO")
                    return -1
                }
            val itemName = cultivationDetail.optString("cultivationName", cultivationCode)
            val currentEnergy = userInfo.optInt("currentEnergy", 0)
            val energy = cultivationDetail.optInt("energy", 0)
            val certNum = cultivationDetail.optInt("certNum", 0)
            when {
                cultivationDetail.optString("applyAction") != ApplyAction.AVAILABLE.name -> {
                    Log.ocean("保护海洋🏖️[$itemName]#当前不可申请")
                    return -1
                }

                currentEnergy < energy -> {
                    Log.ocean("保护海洋🏖️[$itemName]#能量不足停止申请")
                    return -1
                }

                certNum >= count -> {
                    return -1
                }

                else -> {
                    return certNum + 1
                }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "queryCultivationDetail err:")
            Log.printStackTrace(TAG, t)
            return -1
        }
    }

    // 制作万能碎片
    private suspend fun exchangeProp() {
        try {
            var shouldContinue = true
            while (shouldContinue) {
                // 获取道具兑换列表的JSON数据
                val propListJson = AntOceanRpcCall.exchangePropList()
                val propListObj = JsonUtil.parseJSONObjectOrNull(propListJson) ?: return
                // 检查是否成功获取道具列表
                if (ResChecker.checkRes(TAG, propListObj)) {
                    // 获取道具重复数量
                    val duplicatePieceNum = propListObj.getInt("duplicatePieceNum")
                    // 如果道具重复数量小于10，直接返回并停止循环
                    if (duplicatePieceNum < 10) {
                        return
                    }
                    // 如果道具重复数量大于等于10，则执行道具兑换操作
                    val exchangeResultJson = AntOceanRpcCall.exchangeProp()
                    val exchangeResultObj = JsonUtil.parseJSONObjectOrNull(exchangeResultJson) ?: return
                    // 获取兑换后的碎片数量和兑换数量
                    val exchangedPieceNum = exchangeResultObj.getString("duplicatePieceNum")
                    val exchangeNum = exchangeResultObj.getString("exchangeNum")
                    // 检查道具兑换操作是否成功
                    if (ResChecker.checkRes(TAG, exchangeResultObj)) {
                        // 输出日志信息
                        Log.ocean("神奇海洋🏖️[万能拼图]制作${exchangeNum}张,剩余${exchangedPieceNum}张碎片")
                    }
                } else {
                    // 如果未成功获取道具列表，停止循环
                    shouldContinue = false
                }
            }
        } catch (t: Throwable) {
            // 捕获并记录异常
            Log.runtime(TAG, "exchangeProp error:")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun findCurrentChapterPropTarget(
        detailJo: JSONObject,
        maxPieceCount: Int,
        extraCollectOnly: Boolean,
    ): FishPropTarget? {
        if (maxPieceCount <= 0) {
            return null
        }
        val seaAreaVOs = detailJo.optJSONArray("seaAreaVOs") ?: return null
        for (i in 0 until seaAreaVOs.length()) {
            val seaAreaVO = seaAreaVOs.optJSONObject(i) ?: continue
            if (isSeaAreaLocked(seaAreaVO) || isSeaAreaFullyCompleted(seaAreaVO)) {
                continue
            }
            if (extraCollectOnly) {
                val extraCollectVO = seaAreaVO.optJSONObject("seaAreaExtraCollectVO")
                if (!isActiveExtraCollect(extraCollectVO)) {
                    return null
                }
                return buildFishPropTarget(getFishList(extraCollectVO), maxPieceCount)
            }
            return buildFishPropTarget(getFishList(seaAreaVO), maxPieceCount)
        }
        return null
    }

    private fun buildFishPropTarget(
        fishVOs: JSONArray?,
        maxPieceCount: Int,
    ): FishPropTarget? {
        if (fishVOs == null || maxPieceCount <= 0) {
            return null
        }
        for (i in 0 until fishVOs.length()) {
            val fish = fishVOs.optJSONObject(i) ?: continue
            if (isFishUnlocked(fish) || shouldCombineFish(fish)) {
                continue
            }
            val order = fish.optInt("order", 0)
            if (order <= 0) {
                continue
            }
            val pieces = fish.optJSONArray("pieces") ?: continue
            val pieceIds = LinkedHashSet<Int>()
            for (j in 0 until pieces.length()) {
                val piece = pieces.optJSONObject(j) ?: continue
                if (piece.optInt("num", 0) > 0) {
                    continue
                }
                val pieceId = piece.opt("id")?.toString()?.toIntOrNull() ?: continue
                pieceIds.add(pieceId)
                if (pieceIds.size >= maxPieceCount) {
                    break
                }
            }
            if (pieceIds.isNotEmpty()) {
                return FishPropTarget(
                    name = fish.optString("name").ifBlank { "未知鱼类" },
                    order = order,
                    pieceIds = pieceIds,
                )
            }
        }
        return null
    }

    // 使用万能拼图
    private suspend fun usePropByType(allowReplenish: Boolean = true) {
        try {
            val propListJson = AntOceanRpcCall.usePropByTypeList()
            val propListObj = JsonUtil.parseJSONObjectOrNull(propListJson) ?: return
            if (!ResChecker.checkRes(TAG, propListObj)) {
                Log.runtime(TAG, extractOceanResultDesc(propListObj))
                return
            }
            val propInfos = ArrayList<JSONObject>()
            val oceanPropVOList = propListObj.optJSONArray("oceanPropVOList")
            if (oceanPropVOList != null) {
                for (i in 0 until oceanPropVOList.length()) {
                    val propInfo = oceanPropVOList.optJSONObject(i) ?: continue
                    if (propInfo.optString("type") == "UNIVERSAL_PIECE") {
                        propInfos.add(propInfo)
                    }
                }
            } else {
                val oceanPropVOByTypeList = propListObj.optJSONArray("oceanPropVOByTypeList") ?: return
                for (i in 0 until oceanPropVOByTypeList.length()) {
                    val propInfo = oceanPropVOByTypeList.optJSONObject(i) ?: continue
                    if (propInfo.optString("type") == "UNIVERSAL_PIECE") {
                        propInfos.add(propInfo)
                    }
                }
            }
            val hasUsableUniversalPiece = propInfos.any { it.optInt("holdsNum", 0) > 0 }
            if (!hasUsableUniversalPiece && allowReplenish) {
                val target =
                    querySeaAreaDetailData()?.let { detailJo ->
                        findCurrentChapterPropTarget(detailJo, maxPieceCount = 1, extraCollectOnly = false)
                    }
                if (target != null) {
                    val replenishResult =
                        ExchangeReplenisher.replenish(
                            need = ExchangeEffectNeed.OCEAN_UNIVERSAL_PIECE,
                            reason = "神奇海洋万能拼图不足",
                            maxCount = 1,
                        ) {
                            AntOceanRpcCall.usePropByTypeList()
                        }
                    if (replenishResult == ExchangeReplenishResult.EXCHANGED) {
                        Log.ocean("神奇海洋🏖️[万能拼图]已触发缺货补兑，重新查询道具列表")
                        usePropByType(allowReplenish = false)
                        return
                    }
                    val randomPieceResult =
                        ExchangeReplenisher.replenish(
                            need = ExchangeEffectNeed.OCEAN_RANDOM_PIECE,
                            reason = "神奇海洋随机拼图推进",
                            maxCount = 1,
                        ) {
                            AntOceanRpcCall.querySeaAreaDetailList()
                        }
                    if (randomPieceResult == ExchangeReplenishResult.EXCHANGED) {
                        Log.ocean("神奇海洋🏖️[随机拼图]已触发补兑，后续重新查询海域进度")
                        return
                    }
                }
            }
            propInfos.sortByDescending { it.optString("code") == "LIMIT_TIME_UNIVERSAL_PIECE" }
            for (propInfo in propInfos) {
                val propCode = propInfo.optString("code").ifBlank { "UNIVERSAL_PIECE" }
                val propName =
                    propInfo.optString("name").ifBlank {
                        if (propCode == "LIMIT_TIME_UNIVERSAL_PIECE") "限时万能拼图" else "万能拼图"
                    }
                var holdsNum = propInfo.optInt("holdsNum", 0)
                if (holdsNum <= 0) {
                    continue
                }
                val extraCollectOnly = propCode == "LIMIT_TIME_UNIVERSAL_PIECE"
                while (holdsNum > 0) {
                    val detailJo = querySeaAreaDetailData() ?: break
                    val target = findCurrentChapterPropTarget(detailJo, holdsNum, extraCollectOnly) ?: break
                    val useCount = target.pieceIds.size
                    val usePropResult = AntOceanRpcCall.usePropByType(propCode, target.order, target.pieceIds) ?: break
                    val usePropResultObj = JsonUtil.parseJSONObjectOrNull(usePropResult) ?: break
                    if (!ResChecker.checkRes(TAG, usePropResultObj)) {
                        Log.runtime(
                            TAG,
                            usePropResultObj.optString("resultDesc").ifBlank {
                                usePropResultObj.optString("memo").ifBlank { usePropResultObj.toString() }
                            },
                        )
                        break
                    }
                    holdsNum -= useCount
                    Log.ocean("神奇海洋🏖️[$propName]使用${useCount}张，获得[${target.name}]剩余${holdsNum}张")
                }
            }
        } catch (t: Throwable) {
            Log.runtime(TAG, "usePropByType error:")
            Log.printStackTrace(TAG, t)
        }
    }
}
