package io.github.aoguai.sesameag.task.antOcean

import io.github.aoguai.sesameag.hook.RequestManager
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.RandomUtil
import org.json.JSONArray
import org.json.JSONObject

/**
 * 神奇海洋 RPC调用
 */
object AntOceanRpcCall {
    private const val VERSION = "20241203"
    private const val TASK_TYPE_BUSINESS_LIGHTS03 = "BUSINESS_LIGHTS03"
    private const val SOURCE_APP_CENTER = "chInfo_ch_appcenter__chsub_9patch"
    private const val SOURCE_ATLAS = "chInfo_ch_url-https://2021003115672468.h5app.alipay.com/www/atlasOcean.html"
    private const val SOURCE_AI_FISH_STATUS = "chInfo_ch_appcollect__chsub_my-recentlyUsed"
    private const val SOURCE_AI_FISH = "ANT_OCEAN"
    private const val SOURCE_FOREST = "ANT_FOREST"
    private const val SOURCE_OCEAN = "ANTFOCEAN"
    private const val SOURCE_TASK_FINISH_H5 = "ANTOCEAN"
    private const val SOURCE_REPLICA = "senlinzuoshangjiao"
    private const val SOURCE_SEA_AREA_LIST = "seaAreaList"
    
    private fun getUniqueId(): String {
        return "${System.currentTimeMillis()}${RandomUtil.nextLong()}"
    }

    private fun getRandomHex(length: Int): String {
        val hexChars = "0123456789abcdef"
        return buildString(length) {
            repeat(length) {
                append(hexChars[RandomUtil.nextInt(0, hexChars.length)])
            }
        }
    }

    private fun buildFinishTaskPayload(sceneCode: String, taskType: String): JSONObject {
        val payload = JSONObject().apply {
            put("outBizNo", buildTaskOutBizNo(taskType))
            put("requestType", "RPC")
            put("sceneCode", sceneCode)
            put("taskType", taskType)
        }
        if (taskType == TASK_TYPE_BUSINESS_LIGHTS03) {
            payload.put("source", "ADBASICLIB")
        } else {
            payload.put("source", SOURCE_OCEAN)
            payload.put("uniqueId", getUniqueId())
        }
        return payload
    }

    private fun buildTaskOutBizNo(taskType: String): String {
        return if (taskType == TASK_TYPE_BUSINESS_LIGHTS03) {
            "${taskType}_${System.currentTimeMillis()}_${getRandomHex(8)}"
        } else {
            "${taskType}_${RandomUtil.nextDouble()}"
        }
    }

    private fun buildGameFinishTaskPayload(sceneCode: String, taskType: String): JSONObject =
        JSONObject()
            .put("outBizNo", buildTaskOutBizNo(taskType))
            .put("requestType", "H5")
            .put("sceneCode", sceneCode)
            .put("source", SOURCE_TASK_FINISH_H5)
            .put("taskType", taskType)
    
    @JvmStatic
    fun queryOceanStatus(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryOceanStatus",
            "[{\"source\":\"$SOURCE_APP_CENTER\"}]"
        )
    }
    
    @JvmStatic
    fun queryHomePage(
        showTaskPanel: Boolean = false,
        source: String = SOURCE_APP_CENTER,
        firstTaskType: String? = null,
    ): String {
        val payload = StringBuilder()
            .append("[{\"source\":\"")
            .append(source)
            .append("\",\"uniqueId\":\"")
            .append(getUniqueId())
            .append("\",\"version\":\"")
            .append(VERSION)
            .append("\"")
        if (showTaskPanel) {
            payload.append(",\"showTaskPanel\":\"yes\"")
        }
        if (!firstTaskType.isNullOrBlank()) {
            payload.append(",\"firstTaskType\":").append(JSONObject.quote(firstTaskType))
        }
        payload.append("}]")
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryHomePage",
            payload.toString()
        )
    }

    @JvmStatic
    fun aiFishStatus(): String {
        return RequestManager.requestString(
            "alipay.antaifish.h5.status",
            "[{\"source\":\"$SOURCE_AI_FISH_STATUS\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun aiFishHomepage(): String {
        return RequestManager.requestString(
            "alipay.antaifish.h5.homepage",
            "[{\"source\":\"$SOURCE_AI_FISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun collectAiFishEnergy(bubbleIds: JSONArray, userId: String): String = RequestManager.requestString(
        "alipay.antmember.forest.h5.collectEnergy",
        JSONArray().put(JSONObject().put("bizType", "yubeizan").put("bubbleIds", bubbleIds)
            .put("channel", "aifish").put("source", SOURCE_AI_FISH)
            .put("uniqueId", getUniqueId()).put("userId", userId)).toString(),
    )

    @JvmStatic
    fun drawAiFish(imgId: String, imgUrl: String, penCount: Int, colorCount: Int): String {
        return RequestManager.requestString(
            "alipay.antaifish.h5.drawFish",
            "[{\"imgId\":\"$imgId\",\"imgUrl\":\"$imgUrl\",\"penCount\":$penCount,\"colorCount\":$colorCount,\"source\":\"$SOURCE_AI_FISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun rescueAiFish(): String {
        return RequestManager.requestString(
            "alipay.antaifish.h5.rescueFish",
            "[{\"source\":\"$SOURCE_AI_FISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun touchAiFish(): String {
        return RequestManager.requestString(
            "alipay.antaifish.h5.touchfish",
            "[{\"source\":\"$SOURCE_AI_FISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun queryAiFishProject(): String = RequestManager.requestString(
        "alipay.antaifish.h5.queryProjectDetail",
        "[{\"source\":\"$SOURCE_AI_FISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
    )

    @JvmStatic
    fun exchangeAiFishProject(): String = RequestManager.requestString(
        "alipay.antaifish.h5.exchangeProject",
        "[{\"source\":\"$SOURCE_AI_FISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
    )

    @JvmStatic
    fun queryNeedAppraiseFishList(): String = RequestManager.requestString(
        "alipay.antaifish.h5.queryNeedAppraiseFishList",
        JSONArray().put(JSONObject().put("source", SOURCE_AI_FISH).put("uniqueId", getUniqueId())).toString(),
    )

    @JvmStatic
    fun fishAppraise(fish: JSONObject): String = RequestManager.requestString(
        "alipay.antaifish.h5.fishAppraise",
        JSONArray().put(JSONObject().put("appraiseType", "LIKE").put("imageId", fish.getString("imageId"))
            .put("seasonId", fish.getString("seasonId")).put("targetUserId", fish.getString("userId"))
            .put("source", SOURCE_AI_FISH).put("uniqueId", getUniqueId())).toString(),
    )

    @JvmStatic
    fun aiFishListTask(sceneCode: String): String {
        return RequestManager.requestString(
            "com.alipay.antieptask.listTaskopengreen",
            "[{\"extend\":{\"appMode\":\"normal\"},\"requestType\":\"RPC\",\"sceneCode\":\"$sceneCode\",\"source\":\"ANTAIFISH\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun aiFishFinishTask(taskType: String, sceneCode: String): String {
        return RequestManager.requestString(
            "com.alipay.antiep.finishTask",
            "[{\"outBizNo\":\"${taskType}_${RandomUtil.nextDouble()}\",\"requestType\":\"H5\",\"sceneCode\":\"$sceneCode\",\"source\":\"ANTAIFISH\",\"taskType\":\"$taskType\"}]"
        )
    }

    @JvmStatic
    fun aiFishReceiveTaskAward(taskType: String, sceneCode: String): String {
        return RequestManager.requestString(
            "com.alipay.antieptask.receiveTaskAwardopengreen",
            "[{\"ignoreLimit\":false,\"requestType\":\"RPC\",\"sceneCode\":\"$sceneCode\",\"source\":\"ANTAIFISH\",\"taskType\":\"$taskType\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun cleanOcean(userId: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.cleanOcean",
            "[{\"cleanedUserId\":\"$userId\",\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun ipOpenSurprise(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.ipOpenSurprise",
            "[{\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun collectReplicaAsset(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.collectReplicaAsset",
            "[{\"replicaCode\":\"avatar\",\"source\":\"$SOURCE_REPLICA\",\"uniqueId\":\"${getUniqueId()}\",\"version\":\"$VERSION\"}]"
        )
    }
    
    @JvmStatic
    fun receiveTaskAward(sceneCode: String, taskType: String, source: String = SOURCE_OCEAN): String {
        return RequestManager.requestString(
            "com.alipay.antiep.receiveTaskAward",
            JSONArray().put(JSONObject().put("ignoreLimit", false).put("requestType", "RPC")
                .put("sceneCode", sceneCode).put("source", source).put("taskType", taskType)
                .put("uniqueId", getUniqueId())).toString()
        )
    }
    
    @JvmStatic
    fun finishTask(sceneCode: String, taskType: String): String {
        return RequestManager.requestString(
            "com.alipay.antiep.finishTask",
            "[${buildFinishTaskPayload(sceneCode, taskType)}]"
        )
    }

    /** Captured H5 completion contract for game tasks returned by ANTOCEAN_TASK. */
    @JvmStatic
    fun finishGameTask(sceneCode: String, taskType: String): String {
        return RequestManager.requestString(
            "com.alipay.antiep.finishTask",
            "[${buildGameFinishTaskPayload(sceneCode, taskType)}]"
        )
    }
    
    @JvmStatic
    fun unLockReplicaPhase(replicaCode: String, replicaPhaseCode: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.unLockReplicaPhase",
            "[{\"replicaCode\":\"$replicaCode\",\"replicaPhaseCode\":\"$replicaPhaseCode\",\"source\":\"$SOURCE_REPLICA\",\"uniqueId\":\"${getUniqueId()}\",\"version\":\"20220707\"}]"
        )
    }
    
    @JvmStatic
    fun queryReplicaHome(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryReplicaHome",
            "[{\"replicaCode\":\"avatar\",\"source\":\"$SOURCE_REPLICA\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun repairSeaArea(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.repairSeaArea",
            "[{\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun queryOceanPropList(propTypeList: String? = "UNIVERSAL_PIECE", skipPropId: Boolean = false): String {
        val payload = StringBuilder("[{")
            .append("\"skipPropId\":")
            .append(skipPropId)
        if (!propTypeList.isNullOrBlank()) {
            payload.append(",\"propTypeList\":\"").append(propTypeList).append("\"")
        }
        payload.append(",\"source\":\"")
            .append(SOURCE_APP_CENTER)
            .append("\",\"uniqueId\":\"")
            .append(getUniqueId())
            .append("\"}]")
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryOceanPropList",
            payload.toString()
        )
    }

    @JvmStatic
    fun createSeaAreaExtraCollect(seaAreaCode: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.createSeaAreaExtraCollect",
            "[{\"seaAreaCode\":\"$seaAreaCode\",\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun querySeaAreaDetailList(seaAreaCode: String = ""): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.querySeaAreaDetailList",
            "[{\"seaAreaCode\":\"$seaAreaCode\",\"source\":\"$SOURCE_APP_CENTER\",\"targetUserId\":\"\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun queryOceanChapterList(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryOceanChapterList",
            "[{\"source\":\"$SOURCE_ATLAS\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun switchOceanChapter(chapterCode: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.switchOceanChapter",
            "[{\"chapterCode\":\"$chapterCode\",\"source\":\"$SOURCE_ATLAS\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun queryMiscInfo(
        queryBizTypes: List<String>,
        targetUserId: String? = null
    ): String {
        val includeEmergency = queryBizTypes.any { it == "EMERGENCY" }
        val queryBizTypeArray = JSONArray().apply {
            for (queryBizType in queryBizTypes) {
                put(queryBizType)
            }
        }
        val payload = JSONObject().apply {
            put("queryBizTypes", queryBizTypeArray)
            put("source", SOURCE_APP_CENTER)
            put("uniqueId", getUniqueId())
            if (!targetUserId.isNullOrBlank()) {
                put("targetUserId", targetUserId)
            }
            if (includeEmergency) {
                put(
                    "extInfo",
                    JSONObject().apply {
                        put("EMERGENCY", RandomUtil.nextInt(10000, 100000))
                    }
                )
            }
        }
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryMiscInfo",
            "[$payload]"
        )
    }

    @JvmStatic
    fun queryNotice(noticeReqList: JSONArray): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.notice",
            "[{\"noticeReqList\":$noticeReqList,\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\",\"version\":\"$VERSION\"}]"
        )
    }

    @JvmStatic
    fun popupWin(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.popupWin",
            "[{\"actionCodes\":[\"OCEAN_HOME\",\"OCEAN_POP_UP\"],\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun queryRefinedMaterial(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryRefinedMaterial",
            "[{\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun combineFish(fishId: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.combineFish",
            "[{\"fishId\":\"$fishId\",\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun collectEnergy(bubbleId: String, userId: String): String {
        return RequestManager.requestString(
            "alipay.antmember.forest.h5.collectEnergy",
            "[{\"bubbleIds\":[$bubbleId],\"channel\":\"ocean\",\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\",\"userId\":\"$userId\"}]"
        )
    }
    
    @JvmStatic
    fun cleanFriendOcean(userId: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.cleanFriendOcean",
            "[{\"cleanedUserId\":\"$userId\",\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun sailingAway(skipUsers: JSONObject = JSONObject()): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.sailingAway",
            "[{\"skipUsers\":$skipUsers,\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun giveFriendPiece(friendUserId: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.giveFriendPiece",
            "[{\"friendUserId\":\"$friendUserId\",\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    @JvmStatic
    fun queryFriendPage(
        userId: String,
        fromAct: String? = null,
        interactFlags: String = "",
    ): String {
        val payload = JSONObject().apply {
            put("friendUserId", userId)
            put("interactFlags", interactFlags)
            put("source", SOURCE_APP_CENTER)
            put("uniqueId", getUniqueId())
            put("version", VERSION)
            if (!fromAct.isNullOrBlank()) {
                put("fromAct", fromAct)
            }
            put("userId", userId)
        }
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryFriendPage",
            "[$payload]"
        )
    }
    
    @JvmStatic
    fun queryUserRanking(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryUserRanking",
            "[{\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\",\"version\":\"$VERSION\"}]"
        )
    }

    @JvmStatic
    fun queryUserDynamicStatistics(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryUserDynamicStatistics",
            "[{\"showDynamic\":true,\"source\":\"$SOURCE_APP_CENTER\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }

    /**
     * 补全好友可清理标记（用于翻页/扩展清理名单）
     */
    @JvmStatic
    fun fillUserFlag(userIdList: JSONArray): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.fillUserFlag",
            "[{\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\",\"userIdList\":$userIdList}]"
        )
    }
    
    // ==================== 保护海洋净滩行动 ====================
    
    @JvmStatic
    fun queryCultivationList(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryCultivationList",
            "[{\"source\":\"$SOURCE_FOREST\",\"version\":\"20231031\"}]"
        )
    }
    
    @JvmStatic
    fun queryCultivationDetail(cultivationCode: String, projectCode: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryCultivationDetail",
            "[{\"cultivationCode\":\"$cultivationCode\",\"projectCode\":\"$projectCode\",\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun oceanExchangeTree(cultivationCode: String, projectCode: String): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.exchangeTree",
            "[{\"cultivationCode\":\"$cultivationCode\",\"projectCode\":\"$projectCode\",\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    // ==================== 答题 ====================
    
    @JvmStatic
    fun getQuestion(): String {
        return RequestManager.requestString(
            "com.alipay.reading.game.dada.openDailyAnswer.getQuestion",
            "[{\"activityId\":\"363\",\"dadaVersion\":\"1.3.0\",\"version\":1}]"
        )
    }
    
    @JvmStatic
    fun record(): String {
        return RequestManager.requestString(
            "com.alipay.reading.game.dada.mdap.record",
            "[{\"behavior\":\"visit\",\"dadaVersion\":\"1.3.0\",\"version\":\"1\"}]"
        )
    }
    
    @JvmStatic
    fun submitAnswer(answer: String, questionId: String): String {
        val args = JSONObject()
            .put("activityId", "363")
            .put("answer", answer)
            .put("dadaVersion", "1.3.0")
            .put("outBizId", "ANTOCEAN_DATI_PINTU_722_new")
            .put("questionId", questionId)
            .put("version", "1")
        return RequestManager.requestString(
            "com.alipay.reading.game.dada.openDailyAnswer.submitAnswer",
            JSONArray().put(args).toString()
        )
    }
    
    // ==================== 潘多拉任务 ====================
    
    @JvmStatic
    fun PDLqueryReplicaHome(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryReplicaHome",
            "[{\"replicaCode\":\"avatar\",\"source\":\"$SOURCE_SEA_AREA_LIST\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    @JvmStatic
    fun queryTaskList(source: String = SOURCE_APP_CENTER, firstTaskType: String? = null): String {
        val extend = JSONObject().put("taskEntranceSubscript", true)
        if (!firstTaskType.isNullOrBlank()) extend.put("firstTaskType", firstTaskType)
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryTaskList",
            JSONArray().put(JSONObject().put("extend", extend).put("fromAct", "dynamic_task")
                .put("sceneCode", "ANTOCEAN_TASK").put("source", source).put("uniqueId", getUniqueId())
                .put("version", VERSION)).toString()
        )
    }
    
    @JvmStatic
    fun PDLqueryTaskList(): String {
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.queryTaskList",
            "[{\"fromAct\":\"dynamic_task\",\"sceneCode\":\"ANTOCEAN_AVATAR_TASK\",\"source\":\"$SOURCE_SEA_AREA_LIST\",\"uniqueId\":\"${getUniqueId()}\",\"version\":\"$VERSION\"}]"
        )
    }
    
    @JvmStatic
    fun PDLreceiveTaskAward(taskType: String): String {
        return RequestManager.requestString(
            "com.alipay.antiep.receiveTaskAward",
            "[{\"ignoreLimit\":\"false\",\"requestType\":\"RPC\",\"sceneCode\":\"ANTOCEAN_AVATAR_TASK\",\"source\":\"$SOURCE_OCEAN\",\"taskType\":\"$taskType\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    // ==================== 制作万能拼图 ====================
    
    @JvmStatic
    fun exchangePropList(): String {
        return queryOceanPropList(propTypeList = null, skipPropId = false)
    }
    
    @JvmStatic
    fun exchangeProp(): String {
        val timestamp = System.currentTimeMillis()
        return RequestManager.requestString(
            "alipay.antocean.ocean.h5.exchangeProp",
            "[{\"bizNo\":$timestamp,\"exchangeNum\":1,\"propCode\":\"UNIVERSAL_PIECE\",\"propType\":\"UNIVERSAL_PIECE\",\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\"}]"
        )
    }
    
    // ==================== 使用万能拼图 ====================
    
    @JvmStatic
    fun usePropByTypeList(): String {
        return queryOceanPropList()
    }
    
    @JvmStatic
    fun usePropByType(propCode: String, assets: Int, attachAssetsSet: Set<Int>): String? {
        return try {
            if (attachAssetsSet.isNotEmpty()) {
                val jsonArray = JSONArray()
                for (attachAssets in attachAssetsSet) {
                    val jsonObject = JSONObject().apply {
                        put("assets", assets)
                        put("assetsNum", 1)
                        put("attachAssets", attachAssets)
                        put("propCode", propCode)
                    }
                    jsonArray.put(jsonObject)
                }
                RequestManager.requestString(
                    "alipay.antocean.ocean.h5.usePropByType",
                    "[{\"assetsDetails\":$jsonArray,\"propCode\":\"$propCode\",\"propType\":\"UNIVERSAL_PIECE\",\"source\":\"$SOURCE_FOREST\",\"uniqueId\":\"${getUniqueId()}\"}]"
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
            null
        }
    }
}

