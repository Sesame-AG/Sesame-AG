package io.github.aoguai.sesameag.task.antOrchard

import io.github.aoguai.sesameag.hook.RequestManager
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.internal.MtopTaskCall
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.rpc.RpcDailyCircuit
import io.github.aoguai.sesameag.hook.rpc.capture.RpcTrafficCapture
import io.github.aoguai.sesameag.hook.rpc.intervallimit.RpcIntervalLimit
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.util.RpcOfflineRisk
import io.github.aoguai.sesameag.util.WorkflowRootGuard
import io.github.aoguai.sesameag.util.RandomUtil
import org.json.JSONArray
import org.json.JSONObject

object AntOrchardRpcCall {
    private const val VERSION = "20261022.01"
    private const val CHARITY_GAME_CENTER_VERSION = "10.8.20"
    private const val ENTRY_SOURCE = "ch_appcenter__chsub_9patch"
    private const val ACTION_SOURCE = "gonggexiguan"
    private const val YEB_SOURCE = "yaoqianshu_qiehuan"
    private const val ANIMAL_SHOW_SOURCE = "ANTORCHARD"

    fun querySupportAgriActivity(periodId: String): String = RequestManager.requestString(
        "com.alipay.antorchard.querySupportAgriActivity",
        JSONArray().put(JSONObject().put("periodId", periodId).put("requestType", "NORMAL")
            .put("sceneCode", "ORCHARD").put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun drawSupportAgriCard(activityId: String, sceneCode: String, times: Int): String {
        val args = JSONObject().put("activityId", activityId).put("requestType", "NORMAL")
            .put("sceneCode", sceneCode).put("source", "antorchard").put("version", VERSION)
        if (times == 5) args.put("times", times)
        return RequestManager.requestString(
            if (times == 5) "com.alipay.antiepdrawprod.batchDrawantorchard" else "com.alipay.antiepdrawprod.drawantorchard",
            JSONArray().put(args).toString(),
        )
    }

    fun claimSupportAgriReward(periodId: String, stageId: String): String = RequestManager.requestString(
        "com.alipay.antorchard.claimSupportAgriReward",
        JSONArray().put(JSONObject().put("periodId", periodId).put("stageId", stageId)
            .put("requestType", "NORMAL").put("sceneCode", "ORCHARD")
            .put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun orchardIndex(
        source: String = ENTRY_SOURCE,
        wua: String = "",
    ): String {
        val requestData =
            JSONObject().apply {
                put("appMode", "normal")
                put(
                    "commonDegradeResult",
                    JSONObject().apply {
                        put("deviceLevel", "high")
                        put("resultReason", 0)
                        put("resultType", 0)
                    },
                )
                put(
                    "darwinSceneList",
                    JSONArray()
                        .put("gameListTwoOptimize")
                        .put("hd_mode")
                        .put("yebTreeTalk")
                        .put("transferPopupYebSwitchMainTree")
                        .put("yebLotteryPlus")
                        .put("teamPlantNewStyle")
                        .put("taskDarwGroup2")
                        .put("awardPreviewExp")
                        .put("unifiedVoucher")
                        .put("indexFeedsAB")
                        .put("goldenBeanSwiper")
                        .put("goldenBeanEventBubble")
                        .put("quickWaterOptimize")
                        .put("hideLeafCollectAniAB")
                        .put("farmButlerRouteBubble")
                        .put("useLowFrameRate"),
                )
                put("growthExtInfo", "")
                put("growthTask", "")
                put("inHomepage", true)
                put("requestType", "NORMAL")
                put("sceneCode", "ORCHARD")
                put("source", source)
                put("version", VERSION)
                if (source == YEB_SOURCE && wua.isNotBlank()) {
                    put("useWua", true)
                    put("wua", wua)
                } else {
                    put("useWua", "")
                }
            }
        return RequestManager.requestString(
            "com.alipay.antfarm.orchardIndex",
            JSONArray().put(requestData).toString(),
        )
    }

    fun queryGameCenter(): String = RequestManager.requestString(
        "com.alipay.antorchard.queryGameCenter",
        JSONArray().put(JSONObject().put("requestType", "NORMAL").put("sceneCode", "ORCHARD")
            .put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun orchardSeedList(): String = RequestManager.requestString(
        "com.alipay.antfarm.orchardSeedList",
        JSONArray().put(JSONObject().put("from", "SEED_LIST").put("page", 0)
            .put("requestType", "NORMAL").put("sceneCode", "ORCHARD")
            .put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun orchardSelectSeed(seedCode: String): String = RequestManager.requestString(
        "com.alipay.antfarm.orchardSelectSeed",
        JSONArray().put(JSONObject().put("seedCode", seedCode).put("requestType", "NORMAL")
            .put("sceneCode", "ORCHARD").put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun orchardGrownRecords(): JSONObject? {
        val method = "mtop.tmall.farm.commonapi.get"
        val identity = RpcDailyCircuit.captureIdentity()
        TaskExecutionReport.current()?.ensureSessionActive()
        return RpcIntervalLimit.dispatch(method) {
            if (!RpcDailyCircuit.isSameSession(identity) || ApplicationHookConstants.shouldBlockRpc() ||
                RpcDailyCircuit.isBlockedToday(identity.userId, method) || !WorkflowRootGuard.isExecutionAllowed()
            ) return@dispatch null
            val loader = ApplicationHook.classLoader ?: return@dispatch null
            val agentClass = Class.forName("com.alipay.mobile.framework.LauncherApplicationAgent", false, loader)
            val agent = agentClass.getMethod("getInstance").invoke(null)
            val context = agent.javaClass.getMethod("getMicroApplicationContext").invoke(agent)
            val service = context.javaClass.getMethod("findServiceByInterface", String::class.java)
                .invoke(context, "com.alipay.android.phone.mobilesdk.mtop.MtopService") ?: return@dispatch null
            val jsonClass = Class.forName("com.alibaba.fastjson.JSONObject", false, loader)
            val payload = JSONObject().put("bizParam", "{}").put("bizType", "plantTree.showFruitList").toString()
            val args = linkedMapOf<String, Any>(
                "apiName" to method, "apiVersion" to "1.0", "dataText" to payload,
                "type" to "originaljson", "timeout" to 15000, "needHttps" to true,
                "needSpdy" to true, "needWua" to false, "needEcodeSign" to false,
                "shouldSkipAutoLogin" to false, "ignore_aliauth_autologin" to false,
                "isvOpenAppkey" to "DEFAULT_AUTH", "isvAccessToken" to "", "customHost" to "",
                "ttid" to "", "tb_eagleeyex_scm_project" to "",
                "headers" to jsonClass.getDeclaredConstructor().newInstance(),
                "usePost" to Class.forName("mtopsdk.mtop.domain.MethodEnum", false, loader).getField("GET").get(null),
            )
            if (!RpcDailyCircuit.isSameSession(identity) || ApplicationHookConstants.shouldBlockRpc()) return@dispatch null
            val call = service.javaClass.getMethod("syncRequestFastJson", Map::class.java)
            val startedAt = System.currentTimeMillis()
            val requestId = RpcTrafficCapture.recordModuleRequest(method, payload)
            val pair = call.invoke(service, args) ?: return@dispatch null
            val raw = pair.javaClass.getField("second").get(pair)?.toString() ?: return@dispatch null
            RpcTrafficCapture.recordModuleResponse(method, raw, System.currentTimeMillis() - startedAt, requestId, null)
            if (!RpcDailyCircuit.isCurrent(identity)) return@dispatch null
            val response = JSONObject(raw)
            if (RpcOfflineRisk.isHardBlocked(response)) RpcDailyCircuit.markBlockedToday(identity, method)
            RpcOfflineRisk.enterOfflineIfNeeded("AntOrchard.grownRecords", response)
            response
        }
    }

    /**
     * 获取额外信息（包含每日肥料、施肥礼盒）
     * @param from 来源：entry(首页), water(施肥后)
     */
    fun extraInfoGet(
        from: String = "entry",
        source: String = ENTRY_SOURCE,
    ): String =
        RequestManager.requestString(
            "com.alipay.antorchard.extraInfoGet",
            "[{\"from\":\"$from\",\"requestType\":\"NORMAL\",\"sceneCode\":\"FUGUO\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    fun refinedOperation(
        actionId: String,
        source: String = ACTION_SOURCE,
    ): String =
        RequestManager.requestString(
            "com.alipay.antorchard.refinedOperation",
            "[{\"actionId\":\"$actionId\",\"appMode\":\"normal\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    fun extraInfoSet(source: String = ENTRY_SOURCE): String =
        RequestManager.requestString(
            "com.alipay.antorchard.extraInfoSet",
            "[{\"bizCode\":\"fertilizerPacket\",\"bizParam\":{\"action\":\"queryCollectFertilizerPacket\"},\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    // 修改：增加 LIMITED_TIME_CHALLENGE 和 LOTTERY_PLUS 类型
    fun querySubplotsActivity(treeLevel: String): String =
        RequestManager.requestString(
            "com.alipay.antorchard.querySubplotsActivity",
            "[{\"activityType\":[\"WISH\",\"BATTLE\",\"HELP_FARMER\",\"DEFOLIATION\",\"CAMP_TAKEOVER\",\"LIMITED_TIME_CHALLENGE\",\"LOTTERY_PLUS\"],\"appMode\":\"normal\",\"inHomepage\":true,\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$ENTRY_SOURCE\",\"treeLevel\":\"$treeLevel\",\"version\":\"$VERSION\"}]",
        )

    fun choosePrize(sendOrderId: String): String = RequestManager.requestString(
        "com.alipay.antfarmlite.choosePrize",
        JSONArray().put(JSONObject().put("requestType", "NORMAL").put("sceneCode", "ORCHARD")
            .put("sendOrderId", sendOrderId).put("source", "ANTFARM_ORCHARD")).toString(),
    )

    fun triggerSubplotsActivity(
        activityId: String,
        activityType: String,
        optionKey: String,
    ): String =
        RequestManager.requestString(
            "com.alipay.antorchard.triggerSubplotsActivity",
            "[{\"activityId\":\"$activityId\",\"activityType\":\"$activityType\",\"optionKey\":\"$optionKey\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$ENTRY_SOURCE\",\"version\":\"$VERSION\"}]",
        )

    fun receiveOrchardRights(
        activityId: String,
        activityType: String,
    ): String =
        RequestManager.requestString(
            "com.alipay.antorchard.receiveOrchardRights",
            "[{\"activityId\":\"$activityId\",\"activityType\":\"$activityType\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$ENTRY_SOURCE\",\"version\":\"$VERSION\"}]",
        )

    // 七日礼包
    fun drawLottery(): String =
        RequestManager.requestString(
            "com.alipay.antorchard.drawLottery",
            "[{\"lotteryScene\":\"receiveLotteryPlus\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$ENTRY_SOURCE\",\"version\":\"$VERSION\"}]",
        )

    /**
     * 切换种植场景
     * @param plantScene main(果树) 或 yeb(摇钱树)
     */
    fun switchPlantScene(
        plantScene: String,
        source: String = ENTRY_SOURCE,
    ): String =
        RequestManager.requestString(
            "com.alipay.antorchard.switchPlantScene",
            "[{\"plantScene\":\"$plantScene\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    /**
     * 施肥
     * @param wua 用户标识
     * @param source 来源标识，可自定义
     * @param useBatchSpread 一键5次
     * @param plantScene 场景：main 或 yeb
     */
    fun orchardSpreadManure(
        wua: String,
        source: String,
        useBatchSpread: Boolean = false,
        plantScene: String = "main",
    ): String =
        RequestManager.requestString(
            "com.alipay.antfarm.orchardSpreadManure",
            "[{\"plantScene\":\"$plantScene\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"useBatchSpread\":$useBatchSpread,\"version\":\"$VERSION\",\"wua\":\"$wua\"}]",
        )

    fun receiveTaskAward(
        sceneCode: String,
        taskType: String,
        source: String = ACTION_SOURCE,
        ignoreLimit: Boolean = false,
    ): String =
        RequestManager.requestString(
            "com.alipay.antiep.receiveTaskAward",
            "[{\"ignoreLimit\":$ignoreLimit,\"requestType\":\"NORMAL\",\"sceneCode\":\"$sceneCode\",\"source\":\"$source\",\"taskType\":\"$taskType\",\"version\":\"$VERSION\"}]",
        )

    fun queryOptionalPlay(): String {
        val requestData =
            JSONObject().apply {
                put("bizType", "ANTORCHARD")
                put(
                    "commonDegradeFilterRequest",
                    JSONObject().apply {
                        put("appMode", "normal")
                        put("deviceLevel", "high")
                        put("h5Version", VERSION)
                        put("unityDeviceLevel", "high")
                    },
                )
                put("playTypeList", JSONArray().put("TOP_UP_COUPON").put("TASK_TRIGGER"))
                put("requestType", "RPC")
                put("sceneCode", "ORCHARD")
                put("source", "H5")
                put("version", CHARITY_GAME_CENTER_VERSION)
            }
        return RequestManager.requestString(
            "com.alipay.charitygamecenter.queryOptionalPlay",
            JSONArray().put(requestData).toString(),
        )
    }

    fun receiveTaskAwardAntOrchard(
        sceneCode: String,
        taskType: String,
        awardCountForReceive: Int,
    ): String {
        val requestData =
            JSONObject().apply {
                put("awardCountForReceive", awardCountForReceive)
                put("ignoreLimit", true)
                put("requestType", "RPC")
                put("sceneCode", sceneCode)
                put("source", "antorchard")
                put("taskType", taskType)
                put("version", VERSION)
            }
        return RequestManager.requestString(
            "com.alipay.antieptask.receiveTaskAwardantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun enterDrawActivity(activityId: String = ""): String {
        val requestData = JSONObject().apply {
            put("activityId", activityId)
            put("context", JSONObject().put("appMode", "normal"))
            put("requestType", "RPC")
            put("sceneCode", "ANTORCHARD_DRAW_TIMES")
            put("source", "antorchard")
        }
        return RequestManager.requestString(
            "com.alipay.antiepdrawprod.enterDrawActivityantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun listDrawTasks(): String {
        val requestData = JSONObject().apply {
            put("extend", JSONObject().put("appMode", "normal"))
            put("requestType", "RPC")
            put("sceneCode", "ANTORCHARD_DRAW_TIMES_TASK")
            put("source", "antorchard")
        }
        return RequestManager.requestString(
            "com.alipay.antieptask.listTaskantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun finishDrawTask(sceneCode: String, taskType: String): String {
        val requestData = JSONObject().apply {
            put("outBizNo", "${taskType}_${System.currentTimeMillis()}_${RandomUtil.getRandomString(8)}")
            put("sceneCode", sceneCode)
            put("source", "antorchard")
            put("taskType", taskType)
        }
        return RequestManager.requestString(
            "com.alipay.antieptask.finishTaskantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun receiveDrawTaskAward(sceneCode: String, taskType: String): String {
        val requestData = JSONObject().apply {
            put("ignoreLimit", true)
            put("requestType", "RPC")
            put("sceneCode", sceneCode)
            put("source", "antorchard")
            put("taskType", taskType)
        }
        return RequestManager.requestString(
            "com.alipay.antieptask.receiveTaskAwardantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun syncDrawBalance(activityId: String): String {
        val requestData = JSONObject().apply {
            put("activityId", activityId)
            put("context", JSONObject().put("appMode", "normal"))
            put("requestType", "RPC")
            put("sceneCode", "ANTORCHARD_DRAW_TIMES")
            put("source", "taskaward")
        }
        return RequestManager.requestString(
            "com.alipay.antiepdrawprod.drawSyncantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun batchDraw(activityId: String, times: Int, userId: String): String {
        val requestData = JSONObject().apply {
            put("activityId", activityId)
            put("requestType", "RPC")
            put("sceneCode", "ANTORCHARD_DRAW_TIMES")
            put("source", "antorchard")
            put("times", times)
            put("userId", userId)
        }
        return RequestManager.requestString(
            "com.alipay.antiepdrawprod.batchDrawantorchard",
            JSONArray().put(requestData).toString(),
        )
    }

    fun orchardListTask(source: String = ENTRY_SOURCE): String =
        RequestManager.requestString(
            "com.alipay.antfarm.orchardListTask",
            "[{\"addWidget\":false,\"appMode\":\"normal\",\"enableSwitchSceneList\":[\"main\",\"yeb\"],\"enableTeamType\":[\"help\",\"team\"],\"hasYebActivityEntrance\":true,\"plantHiddenMMC\":\"false\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    fun orchardSign(): String =
        RequestManager.requestString(
            "com.alipay.antfarm.orchardSign",
            "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"signScene\":\"ANTFARM_ORCHARD_SIGN_V2\",\"source\":\"$ENTRY_SOURCE\",\"version\":\"$VERSION\"}]",
        )

    fun queryAnimalShowInfo(userId: String): String =
        RequestManager.requestString(
            "com.alipay.antfarm.queryAnimalShowInfo",
            "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$ANIMAL_SHOW_SOURCE\",\"userId\":\"$userId\",\"version\":\"$VERSION\"}]",
        )

    /**
     * 收取「庄园鸡屎/肥料」(芭芭农场里的肥料池)。
     */
    fun collectManurePot(
        manurePotNOs: String,
        source: String = ACTION_SOURCE,
    ): String =
        RequestManager.requestString(
            "com.alipay.antfarm.collectManurePot",
            "[{\"manurePotNOs\":\"$manurePotNOs\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    fun listTaskByIds(taskIds: List<String>, sceneCode: String): String = RequestManager.requestString(
        "com.alipay.antieptask.listTaskByIdsantorchard",
        JSONArray().put(JSONObject().put("extend", JSONObject().put("plantScene", "MAIN"))
            .put("requestType", "NORMAL").put("sceneCode", sceneCode).put("source", ENTRY_SOURCE)
            .put("taskTypeList", JSONArray(taskIds)).put("version", VERSION)).toString(),
    )

    fun listStarTasks(): String = RequestManager.requestString(
        "com.alipay.antiep.listTask",
        JSONArray().put(JSONObject().put("extend", JSONObject().put("taskIdList", JSONArray(listOf(
            "ORCHARD_NORMAL_STAR", "ORCHARD_NCLY_STAR30s_NCMXY", "ORCHARD_NCLY_STAR30s_NCDDP",
            "ORCHARD_NCLY_STAR30s_MSQYJ", "ORCHARD_NCLY_STAR30s_NCZPT",
        )))).put("requestType", "NORMAL").put("sceneCode", "ANTFARM_ORCHARD_TASK_V2")
            .put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun finishTask(
        userId: String,
        sceneCode: String,
        taskType: String,
        source: String = ENTRY_SOURCE,
        outBizNo: String = "${userId}${System.currentTimeMillis()}",
        requestType: String = "NORMAL",
    ): String = RequestManager.requestString(
        "com.alipay.antiep.finishTask",
        JSONArray().put(JSONObject().put("outBizNo", outBizNo).put("requestType", requestType)
            .put("sceneCode", sceneCode).put("source", source).put("taskType", taskType)
            .apply {
                if (requestType == "NORMAL") put("version", VERSION)
                if (userId.isNotBlank()) put("userId", userId)
            }).toString(),
    )

    fun triggerTbTask(
        taskId: String,
        taskPlantType: String,
        source: String = ENTRY_SOURCE,
    ): String =
        RequestManager.requestString(
            "com.alipay.antfarm.triggerTbTask",
            "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"taskId\":\"$taskId\",\"taskPlantType\":\"$taskPlantType\",\"version\":\"$VERSION\"}]",
        )

    fun orchardLazyIndex(
        currentPlantScene: String = "main",
        source: String = ENTRY_SOURCE,
    ): String =
        RequestManager.requestString(
            "com.alipay.antorchard.orchardLazyIndex",
            "[{\"appMode\":\"normal\",\"currentPlantScene\":\"$currentPlantScene\",\"hasWaitExchange\":false,\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\",\"source\":\"$source\",\"version\":\"$VERSION\"}]",
        )

    fun orchardSimple(
        source: String,
        version: String = "",
    ): String {
        val requestData =
            JSONObject().apply {
                put("requestType", "NORMAL")
                put("sceneCode", "ORCHARD")
                put("source", source)
                put("version", version)
            }
        return RequestManager.requestString(
            "com.alipay.antorchard.orchardSimple",
            JSONArray().put(requestData).toString(),
        )
    }

    // 砸蛋
    fun smashedGoldenEgg(count: Int): String {
        val jsonArgs =
            """
            [
                {
                    "batchSmashCount": $count,
                    "requestType": "NORMAL",
                    "sceneCode": "ORCHARD",
                    "source": "$ENTRY_SOURCE",
                    "version": "$VERSION"
                }
            ]
            """.trimIndent()

        return RequestManager.requestString(
            "com.alipay.antorchard.smashedGoldenEgg",
            jsonArgs,
        )
    }

    /**
     * 查询或确认收取果园回访奖励。
     * 首次调用不携带 manualReceive；服务端明确要求时才进入确认领取。
     */
    fun receiveOrchardVisitAward(
        diversionSource: String,
        source: String,
        manualReceive: Boolean = false,
    ): String {
        val requestData =
            JSONObject().apply {
                put("diversionSource", diversionSource)
                if (manualReceive) {
                    put("manualReceive", true)
                }
                put("requestType", "NORMAL")
                put("sceneCode", "ORCHARD")
                put("source", source)
                put("version", VERSION)
            }
        return RequestManager.requestString(
            "com.alipay.antorchard.receiveOrchardVisitAward",
            JSONArray().put(requestData).toString(),
        )
    }

    fun orchardSyncIndex(
        wua: String,
        syncIndexTypes: String = "LIMITED_TIME_CHALLENGE",
        balloonScene: String? = null,
        source: String = ACTION_SOURCE,
    ): String {
        val requestData =
            JSONObject().apply {
                put("appMode", "normal")
                put("requestType", "NORMAL")
                put("sceneCode", "ORCHARD")
                put("source", source)
                put("syncIndexTypes", syncIndexTypes)
                put("useWua", true)
                put("version", VERSION)
                put("wua", wua)
                if (!balloonScene.isNullOrBlank()) {
                    put("balloonScene", balloonScene)
                }
            }

        return RequestManager.requestString(
            "com.alipay.antorchard.orchardSyncIndex",
            JSONArray().put(requestData).toString(),
        )
    }

    fun orchardIndexFeeds(): String = RequestManager.requestString(
        "com.alipay.antorchard.indexFeeds",
        JSONArray().put(JSONObject().put("pageNum", 1).put("requestType", "NORMAL")
            .put("sceneCode", "ORCHARD").put("source", ENTRY_SOURCE).put("version", VERSION)
            .put("filterItemList", JSONArray()
                .put(JSONObject().put("itemType", "qianyi").put("itemIdList", JSONArray()))
                .put(JSONObject().put("itemType", "game").put("itemIdList", JSONArray())))).toString(),
    )

    fun orchardIndexDelivery(): String = RequestManager.requestString(
        "com.alipay.antorchard.orchardIndexDelivery",
        JSONArray().put(JSONObject().put("requestType", "NORMAL").put("sceneCode", "ORCHARD")
            .put("source", ENTRY_SOURCE).put("version", VERSION)).toString(),
    )

    fun enterHomeGame(appId: String): String = RequestManager.requestString(
        "com.alipay.gamecenteruprod.biz.rpc.v3.submitUserAction",
        JSONArray().put(JSONObject().put("actionCode", "enterGame").put("gameId", appId)
            .put("source", "gameFramework")).toString(),
    )

    fun reportHomeGameEvent(appId: String, eventId: String, eventKey: String, elapsedMs: Long = 0): String {
        val attributes = JSONObject().put("CH_INFO", "lianyun_nc_sydb")
            .put("PLAY_SCENE", "NORMAL").put("SCENE_ID", "nongchangleyuan")
        if (eventId == "GAME_FIRST_FRAME") attributes.put("ALIVE_ENTER", "0")
        // 此键保留目标应用客户端的协议拼写，已由实际 submitEvent 请求及成功响应确认。
        if (elapsedMs > 0) attributes.put("GAME_ELAPASED_TIME", elapsedMs)
        val source = when (eventId) {
            "GAME_FIRST_FRAME" -> "paladinx_auto"
            "loading_completed" -> "my.reportLoadingCompleted"
            else -> "my.reportGamePlay"
        }
        return RequestManager.requestString("com.alipay.gameevent.biz.rpc.submitEvent",
            JSONArray().put(JSONObject().put("appId", appId).put("eventId", eventId)
                .put("eventAttrMap", attributes).put("idempotentNo", eventKey).put("source", source)).toString())
    }

    fun noticeGame(appId: String, source: String = ACTION_SOURCE): String {
        val jsonArgs =
            """
             [{
                "appId": "$appId",
                "requestType": "NORMAL",
                "sceneCode": "ORCHARD",
                "source": "$source",
                "version": "$VERSION"
            }]
            """.trimIndent()

        return RequestManager.requestString(
            "com.alipay.antorchard.noticeGame",
            jsonArgs,
        )
    }

    fun achieveBeShareP2P(shareId: String): String =
        RequestManager.requestString(
            "com.alipay.antiep.achieveBeShareP2P",
            "[{\"requestType\":\"NORMAL\",\"sceneCode\":\"ANTFARM_ORCHARD_SHARE_P2P\",\"shareId\":\"$shareId\",\"source\":\"share\",\"version\":\"$VERSION\"}]",
        )

    private const val TAOBAO_REFERER = "https://pages-fast.m.taobao.com/wow/z/hdwk/farm-ssr/tmfarm"
    private const val ORCHARD_EXTRA_VERSION = "20260721.01"
    private const val ORCHARD_EXTRA_SOURCE = "ch_appcenter__chsub_9patch"
    private const val TAOBAO_TTID = "1568860058617@taobao_android_10.62.10"

    private fun mtop(api: String, data: JSONObject, usePost: Boolean = false, onInvoked: () -> Unit = {}): String =
        MtopTaskCall.call(api, data, TAOBAO_REFERER, usePost = usePost, ttid = TAOBAO_TTID, onInvoked = onInvoked)

    fun orchardLazyIndexForCuisine(): String = RequestManager.requestString(
        "com.alipay.antorchard.orchardLazyIndex",
        "[{\"appMode\":\"normal\",\"canAddHome\":false,\"currentPlantScene\":\"main\"," +
            "\"diversionSource\":\"DEFAULT\",\"hasWaitExchange\":false," +
            "\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\"," +
            "\"source\":\"ZHUANGYUAN_QIPAO_GJSL\",\"version\":\"$VERSION\"}]",
    )

    fun spreadManureForCuisine(wua: String): String {
        val wuaField = if (wua.isBlank()) "" else ",\"wua\":\"$wua\""
        return RequestManager.requestString(
            "com.alipay.antfarm.orchardSpreadManure",
            "[{\"plantScene\":\"main\",\"requestType\":\"NORMAL\",\"sceneCode\":\"ORCHARD\"," +
                "\"source\":\"ZHUANGYUAN_QIPAO_GJSL\",\"useBatchSpread\":false," +
                "\"version\":\"$VERSION\"$wuaField}]",
        )
    }

    fun orchardExtraSet(bizCode: String, bizParam: JSONObject, onInvoked: () -> Unit = {}): String {
        val data = JSONObject().put("sceneCode", "FUGUO").put("bizCode", bizCode)
            .put("bizParam", bizParam.toString())
        return mtop("mtop.tmall.farm.orchard.extra.set", data, onInvoked = onInvoked)
    }

    fun orchardExtraGet(onInvoked: () -> Unit = {}): String {
        val data = JSONObject().put("from", "entry").put("requestType", "NORMAL")
            .put("sceneCode", "FUGUO").put("source", ORCHARD_EXTRA_SOURCE)
            .put("version", ORCHARD_EXTRA_VERSION)
        return mtop("mtop.tmall.farm.orchard.extra.get", data, onInvoked = onInvoked)
    }

    fun orchardExtraCollect(onInvoked: () -> Unit = {}): String {
        val data = JSONObject().put("requestType", "NORMAL").put("sceneCode", "ORCHARD")
            .put("source", ORCHARD_EXTRA_SOURCE).put("version", ORCHARD_EXTRA_VERSION)
        return mtop("mtop.tmall.farm.orchard.extra.set.security", data, onInvoked = onInvoked)
    }

    fun orchardTeamTaskInfo(scene: String = "FUGUO", post: Boolean = false, onInvoked: () -> Unit = {}): String {
        val data = JSONObject().put("plantMode", "team").put("requestType", "NORMAL")
            .put("sceneCode", scene).put("source", ORCHARD_EXTRA_SOURCE).put("version", ORCHARD_EXTRA_VERSION)
        return mtop("mtop.tmall.farm.orchard.team.getTeamTaskInfo", data, usePost = post, onInvoked = onInvoked)
    }

    fun orchardTeamRewardIntimacy(scene: String = "FUGUO", post: Boolean = false, onInvoked: () -> Unit = {}): String {
        val data = JSONObject().put("plantMode", "team").put("requestType", "NORMAL")
            .put("sceneCode", scene).put("source", ORCHARD_EXTRA_SOURCE).put("version", ORCHARD_EXTRA_VERSION)
        return mtop("mtop.tmall.farm.orchard.team.rewardTeamIntimacy", data, usePost = post, onInvoked = onInvoked)
    }

    fun exchangeOrchardItem(strategyCode: String, benefitCode: String, onInvoked: () -> Unit = {}): String {
        val extra = JSONObject().put("reason", "exchange_farm_item")
        val data = JSONObject().put("sceneCode", "FUGUO").put("strategyCode", strategyCode)
            .put("channel", "lafite_babafarm_beibao").put("asac", "")
            .put("selectedBenefitCode", benefitCode).put("extraData", extra.toString())
        return mtop("mtop.latour2.strategy.issue", data, onInvoked = onInvoked)
    }

    fun queryOrchardItem(itemCode: String, instanceId: String, onInvoked: () -> Unit = {}): String {
        val bizParam = JSONObject().put("action", "queryItem").put("itemCode", itemCode).put("itemId", instanceId)
        return orchardExtraSet("farmItem", bizParam, onInvoked)
    }

    fun useOrchardItemWatering(itemId: String, times: Int, onInvoked: () -> Unit = {}): String {
        val extra = JSONObject().put("itemId", itemId)
        val data = JSONObject().put("sceneCode", "FUGUO").put("asac", "2A19C16IJIE4Y2W1JV7FR3")
            .put("from", "tmall_farm_shouye").put("bizType", "").put("bizToken", "")
            .put("extraParams", extra.toString()).put("waterTimes", times.toString())
        return mtop("mtop.tmall.farm.orchard.plant.watering", data, onInvoked = onInvoked)
    }

    fun queryOrchardBag(onInvoked: () -> Unit = {}): String {
        val bizParam = JSONObject().put("action", "queryBagInfo").put("resetTip", false)
        return orchardExtraSet("farmItem", bizParam, onInvoked)
    }

    fun changeSeedList(deliveryCode: String, onInvoked: () -> Unit = {}): String {
        val bizParam = JSONObject().put("sceneCode", "FUGUO").put("pvuuid", System.currentTimeMillis())
            .put("deliveryCode", deliveryCode).put("page", 0)
        val data = JSONObject().put("sceneCode", "FUGUO").put("bizType", "plantTree.changeSeedList")
            .put("bizParam", bizParam.toString())
        return mtop("mtop.tmall.farm.commonapi.get", data, onInvoked = onInvoked)
    }

    fun changeSeedApi(bizType: String, seedCode: String, plantId: String = "SP_2025", onInvoked: () -> Unit = {}): String {
        val bizParam = JSONObject().put("sceneCode", "FUGUO").put("plantId", plantId)
            .put("hdFrom", "tmall_farm_shouye").put("seedCode", seedCode).put("plantType", "ITEM")
        val data = JSONObject().put("sceneCode", "FUGUO").put("bizType", bizType)
            .put("bizParam", bizParam.toString())
        return mtop("mtop.tmall.farm.commonapi.get", data, onInvoked = onInvoked)
    }

    private const val AD_INTERACTION_SOURCE = "staticLinkFeed"
    private const val XLIGHT_AD_SDK_VERSION = "4.31.4"
    private const val XLIGHT_AD_UNION_APP_ID = "2060090000304921"
    private const val XLIGHT_AD_PAGE_FROM = "ch_url-https://render.alipay.com/p/yuyan/180020010001263018/game.html"
    private const val XLIGHT_AD_PAGE_URL = "https://render.alipay.com/p/yuyan/180020010001256918/multi-stage-task.html?caprMode=sync"

    fun createAdInteraction(spaceCode: String): String = RequestManager.requestString(
        "com.alipay.adtask.biz.mobilegw.service.interaction.create",
        "[{\"source\":\"$AD_INTERACTION_SOURCE\",\"spaceCode\":\"$spaceCode\"}]",
    )

    fun finishAdInteraction(playBizId: String): String = RequestManager.requestString(
        "com.alipay.adtask.biz.mobilegw.service.interaction.finish",
        "[{\"playBizId\":\"$playBizId\",\"source\":\"$AD_INTERACTION_SOURCE\"}]",
    )

    fun xlightPluginFeeds(spaceCode: String): String {
        val positionRequest = JSONObject().put("extMap", JSONObject()).put("referInfo", JSONObject())
            .put("searchInfo", JSONObject()).put("spaceCode", spaceCode)
        val sdkPageInfo = JSONObject().put("adComponentType", "FEEDS")
            .put("adComponentVersion", XLIGHT_AD_SDK_VERSION).put("enableFusion", true)
            .put("networkType", "WIFI").put("pageFrom", XLIGHT_AD_PAGE_FROM).put("pageNo", 1)
            .put("pageUrl", "$XLIGHT_AD_PAGE_URL&spaceCodeFeeds=$spaceCode&usePlayLink=true")
            .put("session", "u_sf1fe_" + java.lang.Long.toHexString(System.currentTimeMillis()))
            .put("unionAppId", XLIGHT_AD_UNION_APP_ID).put("usePlayLink", "true")
            .put("xlightRuntimeSDKversion", XLIGHT_AD_SDK_VERSION).put("xlightSDKType", "h5")
            .put("xlightSDKVersion", XLIGHT_AD_SDK_VERSION)
        val req = JSONObject().put("positionRequest", positionRequest).put("sdkPageInfo", sdkPageInfo)
        return RequestManager.requestString(
            "com.alipay.adexchange.ad.facade.xlightPlugin", JSONArray().put(req).toString(),
        )
    }

    fun finishAdInteractionEvent(playBizId: String, iepTaskType: String, playEventInfo: JSONObject): String {
        val extendInfo = JSONObject().put("iepTaskSceneCode", "").put("iepTaskType", iepTaskType)
        val req = JSONObject().put("extendInfo", extendInfo).put("playBizId", playBizId)
            .put("playEventInfo", playEventInfo).put("source", AD_INTERACTION_SOURCE)
        return RequestManager.requestString(
            "com.alipay.adtask.biz.mobilegw.service.interaction.finish", JSONArray().put(req).toString(),
        )
    }

    // 摇钱树收余额奖励
    fun moneyTreeTrigger(): String =
        RequestManager.requestString(
            "com.alipay.yebbffweb.needle.yebHome.moneyTree.trigger",
            "[{\"sceneType\":\"default\",\"type\":\"trigger\"}]",
        )
}
