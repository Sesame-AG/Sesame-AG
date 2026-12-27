package io.github.aoguai.sesameag.task.antMember

import io.github.aoguai.sesameag.entity.RpcEntity
import io.github.aoguai.sesameag.hook.ApplicationHook
import io.github.aoguai.sesameag.hook.RequestManager
import io.github.aoguai.sesameag.hook.AccountSessionCoordinator
import io.github.aoguai.sesameag.util.maps.UserMap
import io.github.aoguai.sesameag.util.RandomUtil
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

object AntMemberRpcCall {
    internal const val GAME_CENTER_SOURCE = "ch_appcollect__chsub_my-recentlyUsed"
    internal const val GAME_CENTER_P2E_SOURCE = "ch_appcenter__chsub_recentUSE"
    // P2E 页面协议参数，与任务目标小游戏的 appId 和版本无关。
    private const val GAME_CENTER_P2E_APP_ID = "2021003125685383"
    private const val GAME_CENTER_P2E_FRONT_END_VERSION = "20260820"
    internal const val GAME_CENTER_GIT = "9e159d58cce04c13a"
    internal const val INSURED_GOLD_DEFAULT_ENTRANCE = "cfsy"
    private const val INSURED_GOLD_PRODUCT_CODE = "GIFT_UNIVERSAL_COVERAGE"
    private const val BEAN_POSITION_ENTRANCE = "insplatform_mine_anxindou"
    private const val BEAN_POSITION_SCENE = "POSITION"
    private const val BEAN_PAGE_URL = "https://render.alipay.com/p/yuyan/180020010001266083/blueBean.html"
    private const val BEAN_TASK_CENTER_SCENARIO = "AXD_TAK_LIST_AP15241780"
    private const val METHOD_QUERY_MULTI_SCENE_WAIT_TO_GAIN_LIST =
        "com.alipay.insgiftbff.insgiftMain.queryMultiSceneWaitToGainList"
    private const val METHOD_GAIN_MY_AND_FAMILY_SUM_INSURED =
        "com.alipay.insgiftbff.insgiftMain.gainMyAndFamilySumInsured"

    fun queryMerchantActivityTasks(taskCenInfo: String): String = RequestManager.requestString(
        "alipay.promoprod.task.listQuery",
        JSONArray().put(JSONObject().put("consultAccessFlag", true).put("taskCenInfo", taskCenInfo)).toString()
    )

    fun triggerMerchantActivityTask(taskId: String, stage: String, taskCenInfo: String): String =
        RequestManager.requestString(
            "alipay.promoprod.applet.trigger",
            JSONArray().put(JSONObject()
                .put("appletId", taskId)
                .put("outbizno", taskId + io.github.aoguai.sesameag.util.TimeUtil.getDateStr2().replace("-", ""))
                .put("stageCode", stage)
                .put("taskCenInfo", taskCenInfo)).toString()
        )

    fun queryExpressTasks(recommended: Boolean): String = RequestManager.requestString(
        "alipay.promoprod.task.listQuery",
        JSONArray().put(JSONObject().put("consultAccessFlag", true)
            .put("taskCenInfo", if (recommended) "MZVPQ0DScvD6NjaPJzk8iCCWtq%2FRt4kh" else "MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA")
            .apply { if (recommended) put("extInfo", JSONObject().put("componentCode", "musi_test")) }).toString(),
    )

    fun queryGameGift(appId: String): String = RequestManager.requestString(
        "com.alipay.gameclub.biz.rpc.gift.queryGameGift",
        JSONArray().put(JSONObject().put("appId", appId).put("giftType", "common")
            .put("source", GAME_CENTER_SOURCE)).toString(),
    )

    fun receiveGameGift(appId: String, giftId: String): String = RequestManager.requestString(
        "com.alipay.gameopenpromo.biz.rpc.gift.receiveGameGift",
        JSONArray().put(JSONObject().put("appId", appId).put("giftId", giftId)
            .put("source", GAME_CENTER_SOURCE)).toString(),
    )

    fun queryParcelMapRewards(): String = RequestManager.requestString(
        "alipay.mobile.logisticsinteraction.game.parcelMap.queryAllRewards",
        "[{}]",
    )

    fun queryParcelMapTaskRewards(): String = RequestManager.requestString(
        "alipay.mobile.logisticsinteraction.game.parcelMap.queryTaskRewards",
        "[{}]",
    )

    fun receiveAllParcelRewards(): String = RequestManager.requestString(
        "alipay.mobile.logisticsinteraction.game.parcelMap.receiveAllRewards",
        "[{}]",
    )

    fun queryParcelPointAccount(): String = RequestManager.requestString(
        "alipay.mobile.logisticsinteraction.account.queryPointAccount",
        "[{}]",
    )

    fun queryParcelPromoTasks(taskCenInfo: String): String = RequestManager.requestString(
        "alipay.promoprod.task.listQuery",
        JSONArray().put(JSONObject().put("consultAccessFlag", true).put("taskCenInfo", taskCenInfo)).toString(),
    )

    fun triggerParcelPromoTask(taskId: String, stage: String, taskCenInfo: String): String =
        RequestManager.requestString(
            "alipay.promoprod.applet.trigger",
            JSONArray().put(JSONObject().put("appletId", taskId).put("retryFlag", "true")
                .put("stageCode", stage).put("taskCenInfo", taskCenInfo)).toString(),
        )

    fun triggerExpressTask(taskId: String, stage: String): String = RequestManager.requestString(
        "alipay.promoprod.applet.trigger",
        JSONArray().put(JSONObject().put("appletId", taskId).put("stageCode", stage)
            .put("taskCenInfo", "MZVPQ0DScvD6NjaPJzk8iNRgSSvWpCuA")).toString(),
    )

    private fun getUniqueId(): String = System.currentTimeMillis().toString() + RandomUtil.nextLong()

    private fun normalizeInsuredGoldEntrance(entrance: String?): String =
        entrance?.takeIf { it.isNotBlank() } ?: INSURED_GOLD_DEFAULT_ENTRANCE

    private fun buildInsuredGoldRightNoList(): JSONArray =
        JSONArray().apply {
            put("UNIVERSAL_ACCIDENT")
            put("UNIVERSAL_HOSPITAL")
            put("UNIVERSAL_OUTPATIENT")
            put("UNIVERSAL_SERIOUSNESS")
            put("UNIVERSAL_WEALTH")
            put("UNIVERSAL_TRANS")
            put("UNIVERSAL_FRAUD_LIABILITY")
        }

    private fun buildInsuredGoldGainWaitParam(giftProdCode: String): JSONObject =
        JSONObject().apply {
            put("giftProdCode", giftProdCode)
            put("rightNoList", buildInsuredGoldRightNoList())
        }

    private fun buildBeanPositionFactors(): JSONObject = JSONObject().put("entrance", BEAN_POSITION_ENTRANCE)

    private fun buildBeanPageHeaders(bizScenario: String? = null): Map<String, String> =
        linkedMapOf<String, String>().apply {
            put("appPage", BEAN_PAGE_URL)
            put("clientVersion", "AP/${ApplicationHook.alipayVersion.versionString}")
            if (!bizScenario.isNullOrBlank()) {
                put("bizScenario", bizScenario)
            }
        }

    private fun requestBeanPageRpc(
        method: String,
        requestData: String,
        bizScenario: String? = null,
    ): String =
        RequestManager.requestString(
            RpcEntity(
                requestMethod = method,
                requestData = requestData,
                headers = buildBeanPageHeaders(bizScenario),
            ),
        )

    private fun buildMemberSourcePassMap(): JSONObject =
        JSONObject().apply {
            put("innerSource", "")
            put("source", "mytab")
            put("unid", "")
        }

    private fun copyMemberSourcePassMap(sourcePassMap: JSONObject?): JSONObject =
        if (sourcePassMap == null) {
            buildMemberSourcePassMap()
        } else {
            JSONObject(sourcePassMap.toString())
        }

    // ant member point
    @JvmStatic
    fun queryPointCert(
        page: Int,
        pageSize: Int,
    ): String {
        val args1 = """[{"page":$page,"pageSize":$pageSize}]"""
        return RequestManager.requestString("alipay.antmember.biz.rpc.member.h5.queryPointCert", args1)
    }

    @JvmStatic
    fun receivePointByUser(certId: String): String {
        val args1 = """[{"certId":$certId}]"""
        return RequestManager.requestString("alipay.antmember.biz.rpc.member.h5.receivePointByUser", args1)
    }

    @JvmStatic
    @Throws(JSONException::class)
    fun receiveAllPointByUser(): String {
        val args =
            JSONObject().apply {
                put("bizSource", "mytab")
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        val params = "[$args]"
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.pointcert.h5.receiveAllPointByUser", params)
    }

    @JvmStatic
    fun queryPointCertV2(
        page: Int,
        pageSize: Int,
    ): String {
        val args =
            JSONObject().apply {
                put("abTestInfo", JSONArray())
                put("dbExpireDt", 0)
                put("dbId", 0)
                put("pageNum", page)
                put("pageSize", pageSize)
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.pointcert.h5.queryPointCertV2",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryMemberSigninCalendar(autoSignIn: Boolean): String {
        val args =
            JSONObject().apply {
                put("autoSignIn", autoSignIn)
                put("chInfo", "memberHomePage_ch_mytab")
                put("invitorUserId", "")
                put("sceneCode", "QUERY")
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.amic.biz.rpc.signin.h5.queryMemberSigninCalendar",
            JSONArray().put(args).toString(),
        )
    }

    // 商家开门打卡任务
    @JvmStatic
    fun signIn(activityNo: String): String =
        RequestManager.requestString(
            "alipay.merchant.kmdk.signIn",
            """[{"activityNo":"$activityNo"}]""",
        )

    @JvmStatic
    fun signUp(activityNo: String): String =
        RequestManager.requestString(
            "alipay.merchant.kmdk.signUp",
            """[{"activityNo":"$activityNo"}]""",
        )

    // 商家服务
    @JvmStatic
    fun transcodeCheck(): String =
        RequestManager.requestString(
            "alipay.mrchservbase.mrchbusiness.sign.transcode.check",
            "[{}]",
        )

    @JvmStatic
    fun merchantSign(): String =
        RequestManager.requestString(
            "alipay.mrchservbase.mrchpoint.sqyj.homepage.signin.v1",
            """[{"signScene":"TASK_LIST_SIGN"}]""",
        )

    @JvmStatic
    fun merchantHomePage(): String =
        RequestManager.requestString(
            "alipay.mrchservbase.mrchpoint.sqyj.homepage.v5",
            """[{"context":{"dispenseTaskItemCode":"ZDH_CONTINUE_QY_ZJ","isGuide":"true","miniAppVersion":20260601,"underTakeTrace":"NULL"}}]""",
        )

    @JvmStatic
    fun zcjSignInQuery(): String =
        RequestManager.requestString(
            "alipay.mrchservbase.zcj.view.invoke",
            """[{"compId":"ZCJ_SIGN_IN_QUERY"}]""",
        )

    @JvmStatic
    fun zcjSignInExecute(): String =
        RequestManager.requestString(
            "alipay.mrchservbase.zcj.view.invoke",
            """[{"compId":"ZCJ_SIGN_IN_EXECUTE"}]""",
        )

    @JvmStatic
    fun taskMoreQuery(orderTaskCode: String = ""): String {
        val args =
            JSONObject().apply {
                put(
                    "paramMap",
                    JSONObject().apply {
                        put("orderTaskCode", orderTaskCode)
                        put("platform", "Android")
                        put("version", "2.0")
                    },
                )
                put("taskItemCode", "")
            }
        return RequestManager.requestString(
            "alipay.mrchservbase.task.more.query",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun taskServiceQuery(orderTaskCode: String = ""): String {
        val args =
            JSONObject().apply {
                put(
                    "paramMap",
                    JSONObject().apply {
                        put("orderTaskCode", orderTaskCode)
                        put("platform", "Android")
                        put("showFinishStageTask", "true")
                        put("version", "2.0")
                    },
                )
                put("taskItemCode", "")
            }
        return RequestManager.requestString(
            "alipay.mrchservbase.task.service.query",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryActivity(): String =
        RequestManager.requestString(
            "alipay.merchant.kmdk.query.activity",
            """[{"scene":"activityCenter"}]""",
        )

    // 商家服务任务
    @JvmStatic
    fun taskFinish(
        bizId: String,
        includeExtendInfo: Boolean = false,
    ): String {
        val args =
            JSONObject().apply {
                put("bizId", bizId)
                if (includeExtendInfo) {
                    put("extendInfo", JSONObject())
                }
            }
        return RequestManager.requestString(
            "com.alipay.adtask.biz.mobilegw.service.task.finish",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun adTaskApplayerQuery(spaceCode: String): String {
        val args =
            JSONObject().apply {
                put("spaceCode", spaceCode)
            }
        return RequestManager.requestString(
            "com.alipay.adtask.biz.mobilegw.service.applayer.query",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun taskReceive(taskCode: String): String =
        RequestManager.requestString(
            "alipay.mrchservbase.sqyj.task.receive",
            """[{"compId":"ZTS_TASK_RECEIVE","extInfo":{"taskCode":"$taskCode"}}]""",
        )

    @JvmStatic
    fun actioncode(actionCode: String): String =
        RequestManager.requestString(
            "alipay.mrchservbase.task.query.by.actioncode",
            """[{"actionCode":"$actionCode"}]""",
        )

    @JvmStatic
    fun produce(
        actionCode: String,
        channel: String? = null,
    ): String {
        val args =
            JSONObject().apply {
                put("actionCode", actionCode)
                if (!channel.isNullOrBlank()) {
                    put("channel", channel)
                }
            }
        return RequestManager.requestString(
            "alipay.mrchservbase.biz.task.action.produce",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun merchantExamPage(taskCode: String): String {
        val args =
            JSONObject().apply {
                put("taskCode", taskCode)
            }
        return RequestManager.requestString(
            "alipay.mrchservbase.business.exam.page",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun merchantBallQuery(userPath: String = "undertakeVisit"): String {
        val args =
            JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put("dispenseTaskItemCode", "ZDH_CONTINUE_QY_ZJ")
                        put("isGuide", "true")
                        put("underTakeTrace", "NULL")
                        put("userPath", userPath)
                    },
                )
            }
        return RequestManager.requestString(
            "alipay.mrchservbase.mrchpoint.ball.query.v1",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun ballReceive(ballIds: String): String =
        RequestManager.requestString(
            "alipay.mrchservbase.mrchpoint.ball.receive",
            """[{"ballIds":["$ballIds"],"channel":"MRCH_SELF","outBizNo":"${getUniqueId()}"}]""",
        )

    @JvmStatic
    fun queryMemberTaskList(): String {
        val args =
            JSONObject().apply {
                put("source", "signInAd")
            }
        return RequestManager.requestString(
            "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.queryAllStatusTaskList",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun signPageTaskList(pageNo: Int = 1, session: String = java.util.UUID.randomUUID().toString()): String = RequestManager.requestString(
        "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.signPageTaskList",
        JSONArray().put(JSONObject().put("pageNo", pageNo).put("pageSize", 8)
            .put("session", session).put("switchNormal", true).put("source", "antmember")
            .put("sourcePassMap", buildMemberSourcePassMap())
            .put("spaceCode", "ant_member_xlight_task").put("taskTopConfigId", "")).toString(),
    )

    @JvmStatic
    fun queryGameEntranceInfo(): String = RequestManager.requestString(
        "com.alipay.amic.biz.rpc.game.h5.GameCenterQueryFacade.queryGameEntranceInfo",
        JSONArray().put(JSONObject().put("sourcePassMap", buildMemberSourcePassMap())).toString(),
    )

    @JvmStatic
    fun batchApplyMemberTasks(taskConfigIds: List<String>): String = RequestManager.requestString(
        "com.alipay.amic.memtask.h5.MemTaskManagerFacade.batchApplyTask",
        JSONArray().put(JSONObject().put("pageMark", "adFeeds")
            .put("sourcePassMap", buildMemberSourcePassMap())
            .put("taskConfigIdList", JSONArray(taskConfigIds))).toString(),
    )

    fun applyAdTask(bizId: String, adId: String, awardNum: Int?, extMap: JSONObject): String =
        RequestManager.requestString(
            "com.alipay.amic.memtask.h5.MemTaskAdFacade.applyAdTask",
            JSONArray().put(JSONObject()
                .put("adBizId", bizId).put("bizNo", bizId).put("extMap", extMap)
                .put("scene", "TASK_WALL").put("sourcePassMap", buildMemberSourcePassMap())
                .put("spaceCode", extMap.optString("spaceCode"))
                .put("subScene", "")
                .put("userId", AccountSessionCoordinator.currentUserId() ?: UserMap.currentUid)
                .apply {
                    if (adId.isNotBlank()) put("adId", adId)
                    if (awardNum != null) put("awardNum", awardNum)
                }).toString(),
        )

    @JvmStatic
    fun applyMemberTask(taskConfigId: String): String {
        val args =
            JSONObject().apply {
                put("alipayGrowthTask", false)
                put("source", "antmember")
                put("sourcePassMap", buildMemberSourcePassMap())
                put("taskConfigId", taskConfigId)
            }
        return RequestManager.requestString(
            "com.alipay.amic.memtask.h5.MemTaskManagerFacade.applyTask",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun querySignFloatingBall(): String {
        val args =
            JSONObject().apply {
                put("extMap", JSONObject())
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBall",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun triggerSignFloatingBall(
        bizNo: String,
        taskType: String,
    ): String {
        val args =
            JSONObject().apply {
                put("bizNo", bizNo)
                put("extMap", JSONObject())
                put("sourcePassMap", buildMemberSourcePassMap())
                put("taskType", taskType)
            }
        return RequestManager.requestString(
            "com.alipay.amic.biz.rpc.signin.h5.triggerSignFloatingBall",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun querySignFloatingBallAdTask(
        bizNo: String,
        adType: String = "AD_VIDEO_TASK",
    ): String {
        val args =
            JSONObject().apply {
                put("adType", adType)
                put("bizNo", bizNo)
                put("extMap", JSONObject())
                put("sourceInfo", "signin")
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBallAdTask",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryMemberTaskProcessList(): String {
        val args =
            JSONObject().apply {
                put("relatedChannel", "MEMBERPOINT")
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.membertask.h5.queryTaskList",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun executeMemberTask(
        bizParam: String,
        bizSubType: String,
        bizType: String,
    ): String {
        val args =
            JSONObject().apply {
                put("bizParam", bizParam)
                put("bizSubType", bizSubType)
                put("bizType", bizType)
                put("outBizNo", System.currentTimeMillis().toString())
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.amic.memtask.h5.MemTaskManagerFacade.executeTask",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun querySingleTaskProcessDetail(taskProcessId: String): String {
        val args =
            JSONObject().apply {
                put("sourcePassMap", buildMemberSourcePassMap())
                put("taskProcessId", taskProcessId)
            }
        return RequestManager.requestString(
            "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.querySingleTaskProcessDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun querySingleAdTaskProcessDetail(
        taskConfigId: String,
        adBizId: String,
        continueComplete: Boolean = false,
        spaceCode: String = "",
    ): String {
        val args =
            JSONObject().apply {
                put("adBizId", adBizId)
                put("adTaskFlag", true)
                put("alipayGrowthFlag", false)
                put("configId", taskConfigId)
                put("continueComplete", continueComplete)
                if (spaceCode.isNotBlank()) put("spaceCode", spaceCode)
                put("sourcePassMap", buildMemberSourcePassMap())
                put("taskProcessId", "")
            }
        return RequestManager.requestString(
            "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.querySingleTaskProcessDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun awardMemberTaskProcess(
        awardRelatedOutBizNo: String,
        taskProcessId: String,
    ): String {
        val args =
            JSONObject().apply {
                put("awardRelatedOutBizNo", awardRelatedOutBizNo)
                put("taskProcessId", taskProcessId)
                put("sourcePassMap", buildMemberSourcePassMap())
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.membertask.h5.award",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 黄金票收取
     *
     * @param str signInfo
     * @return 结果
     */
    @JvmStatic
    fun goldBillCollect(str: String): String =
        RequestManager.requestString(
            "com.alipay.wealthgoldtwa.goldbill.v2.index.collect",
            """[{$str"trigger":"Y"}]""",
        )

    @JvmStatic
    fun goldBillCollect(
        campId: String? = null,
        campScene: String? = null,
        from: String? = null,
        directModeDisableCollect: Boolean? = null,
    ): String {
        val args =
            JSONObject().apply {
                if (!campId.isNullOrBlank()) {
                    put("campId", campId)
                }
                if (!campScene.isNullOrBlank()) {
                    put("campScene", campScene)
                }
                if (!from.isNullOrBlank()) {
                    put("from", from)
                }
                if (directModeDisableCollect != null) {
                    put("directModeDisableCollect", directModeDisableCollect)
                }
                put("trigger", "Y")
            }
        return RequestManager.requestString(
            "com.alipay.wealthgoldtwa.goldbill.v2.index.collect",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心签到查询
     */
    @JvmStatic
    fun querySignInBall(): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.v3.querySignInBall",
            """[{"__git":"$GAME_CENTER_GIT","source":"$GAME_CENTER_SOURCE"}]""",
        )

    /**
     * 游戏中心签到
     */
    @JvmStatic
    fun continueSignIn(): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.continueSignIn",
            """[{"__git":"$GAME_CENTER_GIT","sceneId":"GAME_CENTER","signType":"NORMAL_SIGN","source":"$GAME_CENTER_SOURCE"}]""",
        )

    /**
     * 游戏中心任务列表
     */
    @JvmStatic
    fun queryGameCenterTaskList(): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.v4.queryTaskList",
            """[{"__git":"$GAME_CENTER_GIT","source":"$GAME_CENTER_SOURCE"}]""",
        )

    /**
     * 游戏中心普通平台任务完成（如貔貅任务）
     */
    @JvmStatic
    fun doTaskSend(taskId: String): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSend",
            """[{"__git":"$GAME_CENTER_GIT","taskId":"$taskId"}]""",
        )

    /**
     * 游戏中心签到类平台任务完成（needSignUp = true）
     */
    @JvmStatic
    fun doTaskSignup(taskId: String): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSignup",
            """[{"__git":"$GAME_CENTER_GIT","source":"$GAME_CENTER_SOURCE","taskId":"$taskId"}]""",
        )

    /**
     * 游戏中心查询待领取乐豆列表
     */
    @JvmStatic
    fun queryPointBallList(): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.v3.queryPointBallList",
            """[{"__git":"$GAME_CENTER_GIT","source":"$GAME_CENTER_SOURCE"}]""",
        )

    /**
     * 游戏中心全部领取
     */
    @JvmStatic
    fun batchReceivePointBall(): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.v3.batchReceivePointBall",
            "[{\"__git\":\"$GAME_CENTER_GIT\"}]",
        )

    /**
     * 游戏中心赚现金首页
     */
    @JvmStatic
    fun queryGameCenterP2eHomePage(source: String = GAME_CENTER_SOURCE, zhimaAppId: String? = null): String {
        val args =
            JSONObject().apply {
                put("canAddHome", true)
                put("frontEndVersion", GAME_CENTER_P2E_FRONT_END_VERSION)
                put("appId", zhimaAppId)
                put("p2eVersion", if (zhimaAppId == null) "" else "ZHIMA")
                put("deviceLevel", "high")
                put("screenType", 10)
                put("source", source)
                put("subscribePanelCheck", true)
                put("__git", GAME_CENTER_GIT)
                put("unityDeviceLevel", "high")
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.queryHomePage",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心赚现金任务列表
     */
    @JvmStatic
    fun queryGameCenterP2eTaskList(
        source: String = GAME_CENTER_P2E_SOURCE,
        sessionId: String = System.currentTimeMillis().toString(),
        zhimaAppId: String? = null,
    ): String {
        val args =
            JSONObject().apply {
                put("deviceLevel", "high")
                put("frontEndVersion", GAME_CENTER_P2E_FRONT_END_VERSION)
                put("appId", zhimaAppId)
                put("p2eVersion", if (zhimaAppId == null) "" else "ZHIMA")
                put("panelLaunchableCheckMap", JSONObject().put("SET_HEAD_TASK", true))
                put("sessionId", sessionId)
                put("setHeadPanelCheck", true)
                put("source", source)
                put("subscribePanelCheck", true)
                put("__git", GAME_CENTER_GIT)
                put("unityDeviceLevel", "high")
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.queryTaskList",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心赚现金曝光任务上报
     */
    @JvmStatic
    fun reportGameCenterP2eExposedTasks(tasks: JSONArray): String {
        val exposedTaskList = JSONArray()
        for (i in 0 until tasks.length()) {
            val task = tasks.optJSONObject(i) ?: continue
            val taskId = task.optString("taskId")
            val taskType = task.optString("taskType")
            if (taskId.isBlank() || taskType.isBlank()) {
                continue
            }
            exposedTaskList.put(
                JSONObject()
                    .put("taskId", taskId)
                    .put("taskType", taskType),
            )
        }
        val args =
            JSONObject().apply {
                put("exposedTaskList", exposedTaskList)
                put("__git", GAME_CENTER_GIT)
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.reportExposedTasks",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心赚现金平台任务报名
     */
    @JvmStatic
    fun gameCenterP2ePlatformTaskSignUp(
        taskId: String,
        taskToken: String,
        actionChannel: String,
        source: String,
    ): String {
        val args =
            JSONObject().apply {
                put("actionChannel", actionChannel)
                put("activityId", "P2E_PLATFORM_TASK")
                put("source", source)
                put("taskId", taskId)
                put("taskToken", taskToken)
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.platformTaskSignUp",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心赚现金平台任务完成
     */
    @JvmStatic
    fun gameCenterP2ePlatformTaskComplete(
        taskId: String,
        taskToken: String,
        actionChannel: String,
        source: String,
    ): String {
        val args =
            JSONObject().apply {
                put("actionChannel", actionChannel)
                put("activityId", "P2E_PLATFORM_TASK")
                put("source", source)
                put("taskId", taskId)
                put("taskToken", taskToken)
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.platformTaskComplete",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心赚现金任务领奖
     */
    fun queryGameCenterBonusTasks(source: String, zhimaAppId: String? = null): String = RequestManager.requestString(
        "com.alipay.gameucdp.space.queryBySpaceCodeList",
        JSONArray().put(JSONObject()
            .put("__git", GAME_CENTER_GIT).put("appId", zhimaAppId ?: GAME_CENTER_P2E_APP_ID)
            .put("bizExtInfo", JSONObject().put("appId", zhimaAppId ?: GAME_CENTER_P2E_APP_ID)
                .put("p2eVersion", if (zhimaAppId == null) "" else "ZHIMA").put("subscribePanelCheck", "true"))
            .put("deviceLevel", "high").put("unityDeviceLevel", "high")
            .put("p2eVersion", if (zhimaAppId == null) "" else "ZHIMA").put("source", source).put("sourceTab", "p2e")
            .put("spaceCodeList", JSONArray().put("p2e_ucdp_layer"))).toString(),
    )

    fun receiveGameCenterBonusPrize(task: JSONObject, zhimaAppId: String? = null): String = RequestManager.requestString(
        "com.alipay.gamecenteruprod.biz.rpc.p2e.receiveBonusTaskPrize",
        JSONArray().put(JSONObject().put("appId", zhimaAppId ?: GAME_CENTER_P2E_APP_ID)
            .put("p2eVersion", if (zhimaAppId == null) "" else "ZHIMA")
            .put("outBizNo", task.getString("outBizNo")).put("sign", task.getString("sign"))).toString(),
    )

    @JvmStatic
    fun receiveGameCenterMilestone(task: JSONObject, source: String, oriChInfo: String, zhimaAppId: String? = null): String =
        RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.receiveTaskMileStoneReward",
            JSONArray().put(JSONObject().put("taskMileStoneId", task.optString("taskMileStoneId"))
                .apply { if (zhimaAppId != null) put("appId", zhimaAppId).put("p2eVersion", "ZHIMA") }
                .put("outBizNo", task.optString("outBizNo")).put("sign", task.optString("sign"))
                .put("source", source).put("oriChInfo", oriChInfo)).toString(),
        )

    @JvmStatic
    fun gameCenterP2eTaskReceive(
        task: JSONObject,
        actionChannel: String,
        source: String,
        oriChInfo: String,
        zhimaAppId: String? = null,
    ): String {
        val args =
            JSONObject().apply {
                if (zhimaAppId != null) put("appId", zhimaAppId).put("p2eVersion", "ZHIMA")
                put("actionChannel", actionChannel)
                put("activityId", task.optString("activityId").ifBlank { "P2E_PLATFORM_TASK" })
                put("__git", GAME_CENTER_GIT)
                put("oriChInfo", oriChInfo)
                put("source", source)
                put("taskId", task.optString("taskId"))
                put("taskToken", task.optString("taskToken"))
                put("taskType", task.optString("taskType"))
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.gameP2eTaskReceive",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 游戏中心赚现金签到
     */
    @JvmStatic
    fun gameCenterP2eSignIn(
        date: String,
        index: Int,
        signSequenceId: String,
        source: String = GAME_CENTER_SOURCE,
        zhimaAppId: String? = null,
    ): String {
        val args =
            JSONObject().apply {
                put("date", date)
                put("appId", zhimaAppId ?: GAME_CENTER_P2E_APP_ID)
                put("p2eVersion", if (zhimaAppId == null) "" else "ZHIMA")
                put("index", index)
                put("signSequenceId", signSequenceId)
                put("source", source)
                put("__git", GAME_CENTER_GIT)
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.signIn",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun drawGameCenterP2eGold(zhimaAppId: String? = null): String {
        val args = JSONObject().put("__git", GAME_CENTER_GIT)
        if (zhimaAppId != null) args.put("appId", zhimaAppId).put("p2eVersion", "ZHIMA")
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.drawGold",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryGameCenterP2eGoldExchangePrizePage(): String {
        val args = JSONObject().put("__git", GAME_CENTER_GIT)
            .put("appId", GAME_CENTER_P2E_APP_ID).put("p2eVersion", "")
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.queryGoldExgPrizePage",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun doGameCenterP2eGoldExchangePrize(prize: JSONObject): String {
        val args =
            JSONObject().apply {
                put("__git", GAME_CENTER_GIT)
                listOf("outBizNo", "prizeConfigId", "sendSign", "sendSignNew", "withdrawalTierType")
                    .forEach { key -> put(key, prize.optString(key)) }
            }
        return RequestManager.requestString(
            "com.alipay.gamecenteruprod.biz.rpc.p2e.doGoldExchangePrize",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 获取所有可领取的保障金
     */
    @JvmStatic
    fun queryAvailableCollectInsuredGold(entrance: String = INSURED_GOLD_DEFAULT_ENTRANCE): String {
        val normalizedEntrance = normalizeInsuredGoldEntrance(entrance)
        val args =
            JSONObject().apply {
                put("entrance", normalizedEntrance)
                put("eventToWaitParamDTO", buildInsuredGoldGainWaitParam(INSURED_GOLD_PRODUCT_CODE))
                put("helpChildParamDTO", buildInsuredGoldGainWaitParam("GIFT_HEALTH_GOLD_CHILD"))
                put("priorityChannelParamDTO", buildInsuredGoldGainWaitParam(INSURED_GOLD_PRODUCT_CODE))
                put("signInParamDTO", buildInsuredGoldGainWaitParam(INSURED_GOLD_PRODUCT_CODE))
            }
        return RequestManager.requestString(
            METHOD_QUERY_MULTI_SCENE_WAIT_TO_GAIN_LIST,
            JSONArray().put(args).toString(),
            "insgiftbff",
            "queryMultiSceneWaitToGainList",
            "insgiftMain",
        )
    }

    @JvmStatic
    fun queryInsuredOpenAndAllowAndUpgrade(entrance: String = INSURED_GOLD_DEFAULT_ENTRANCE): String {
        val normalizedEntrance = normalizeInsuredGoldEntrance(entrance)
        val args =
            JSONObject().apply {
                put("entrance", normalizedEntrance)
                put("giftProdCode", INSURED_GOLD_PRODUCT_CODE)
                put(
                    "pageRenderRequest",
                    JSONObject().apply {
                        put("channelType", normalizedEntrance)
                        put("contentKey", "couponId")
                        put("sceneCode", "INSGIFT_APP")
                        put("templateCode", "INSGIFT_APP_NEW_OPEN")
                    },
                )
                put("rightNoList", buildInsuredGoldRightNoList())
            }
        return RequestManager.requestString(
            "com.alipay.insgiftbff.insgiftMain.queryOpenAndAllowAndUpgrade",
            JSONArray().put(args).toString(),
            "insgiftbff",
            "queryOpenAndAllowAndUpgrade",
            "insgiftMain",
        )
    }

    @JvmStatic
    fun queryInsuredOpenAndAllow(entrance: String = INSURED_GOLD_DEFAULT_ENTRANCE): String {
        val normalizedEntrance = normalizeInsuredGoldEntrance(entrance)
        val args =
            JSONObject().apply {
                put("entrance", normalizedEntrance)
                put("giftProdCode", INSURED_GOLD_PRODUCT_CODE)
                put("rightNoList", buildInsuredGoldRightNoList())
            }
        return RequestManager.requestString(
            "com.alipay.insgiftbff.insgiftMain.queryOpenAndAllow",
            JSONArray().put(args).toString(),
            "insgiftbff",
            "queryOpenAndAllow",
            "insgiftMain",
        )
    }

    @JvmStatic
    fun queryInsuredGiftHomeRender(entrance: String = INSURED_GOLD_DEFAULT_ENTRANCE): String {
        val normalizedEntrance = normalizeInsuredGoldEntrance(entrance)

        fun buildPageOptions() =
            JSONObject().apply {
                put("channelType", normalizedEntrance)
                put("greatPromoPrefetchRPCFlag", true)
            }

        val args =
            JSONObject().apply {
                put(
                    "configPageRenderParam",
                    JSONObject().apply {
                        put("pageOptions", buildPageOptions())
                        put("sceneCode", "INSGIFT_APP_CONFIG")
                    },
                )
                put(
                    "pageRenderParam",
                    JSONObject().apply {
                        put("pageOptions", buildPageOptions())
                        put("sceneCode", "INSGIFT_APP")
                    },
                )
                put(
                    "trackCardParam",
                    JSONObject().apply {
                        put("pageOptions", buildPageOptions())
                    },
                )
                put(
                    "vicePageRenderParam",
                    JSONObject().apply {
                        put("pageOptions", buildPageOptions())
                        put("sceneCode", "INSGIFT_APP_VICE")
                    },
                )
                put(
                    "voucherQuery",
                    JSONObject().apply {
                        put("entrance", normalizedEntrance)
                        put("mktPrizeType", "VOUCHER_QUERY")
                        put("voucherQueryDTO", JSONObject())
                    },
                )
            }
        return RequestManager.requestString(
            "com.alipay.insgiftbff.insgiftMain.giftHomeRender",
            JSONArray().put(args).toString(),
            "insgiftbff",
            "giftHomeRender",
            "insgiftMain",
        )
    }

    /**
     * 领取保障金
     */
    @JvmStatic
    fun collectInsuredGold(goldBallObj: JSONObject): String =
        RequestManager.requestString(
            METHOD_GAIN_MY_AND_FAMILY_SUM_INSURED,
            JSONArray().put(goldBallObj).toString(),
            "insgiftbff",
            "gainMyAndFamilySumInsured",
            "insgiftMain",
        )

    @JvmStatic
    fun queryInsuredTaskListV2(
        taskCenterId: String,
        sceneCode: String,
        entrance: String,
        controlSolutionSceneCode: String? = null,
    ): String {
        val normalizedEntrance = normalizeInsuredGoldEntrance(entrance)
        val args =
            JSONObject().apply {
                put("bizData", JSONObject())
                if (!controlSolutionSceneCode.isNullOrBlank()) {
                    put("controlSolutionSceneCode", controlSolutionSceneCode)
                    put("displayTaskCount", 30)
                }
                put("entrance", normalizedEntrance)
                put("sceneCode", sceneCode)
                put("taskCenterId", taskCenterId)
            }
        return RequestManager.requestString(
            "com.alipay.insgiftbff.insgiftTask.queryTaskListv2",
            JSONArray().put(args).toString(),
            "insgiftbff",
            "queryTaskListv2",
            "insgiftTask",
        )
    }

    @JvmStatic
    fun triggerInsuredTaskV2(
        appletId: String,
        taskCenterId: String,
        sceneCode: String,
        stageCode: String,
    ): String {
        val args =
            JSONObject().apply {
                put("appletId", appletId)
                put("sceneCode", sceneCode)
                put("stageCode", stageCode)
                put("taskCenId", taskCenterId)
            }
        return RequestManager.requestString(
            "com.alipay.insgiftbff.insgiftTask.taskTriggerv2",
            JSONArray().put(args).toString(),
            "insgiftbff",
            "taskTriggerv2",
            "insgiftTask",
        )
    }

    @JvmStatic
    fun consultInsuredTaskCenterById(
        taskCenterId: String,
        taskId: String,
    ): String {
        val args =
            JSONObject().apply {
                put("taskCenterId", taskCenterId)
                put("taskId", taskId)
            }
        return RequestManager.requestString(
            "com.alipay.insgiftbff.insgiftTask.taskCenterConsultById",
            JSONArray().put(args).toString(),
            "insgiftbff",
            "taskCenterConsultById",
            "insgiftTask",
        )
    }

    // 安心豆
    @JvmStatic
    fun querySignInProcess(
        appletId: String,
        scene: String,
    ): String {
        val args =
            JSONObject().apply {
                put("appletId", appletId)
                put(
                    "bizData",
                    JSONObject().apply {
                        put("checkMultiAccountFrequency", "true")
                    },
                )
                put("scene", scene)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.querySignInProcess",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun signInTrigger(
        appletId: String,
        scene: String,
    ): String =
        RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.signInTrigger",
            """[{"appletId":"$appletId","scene":"$scene"}]""",
        )

    @JvmStatic
    fun beanCampConsult(planId: String): String {
        val args =
            JSONObject().apply {
                put("planId", planId)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.campConsult",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun beanTriggerDrawPrize(
        campId: String,
        planId: String,
        lastDrawTime: Long,
    ): String {
        val args =
            JSONObject().apply {
                put("campId", campId)
                put("lastDrawTime", lastDrawTime)
                put("planId", planId)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.triggerDrawPrize",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryGuardianGradeAwards(): String {
        val args =
            JSONObject().apply {
                put("entrance", BEAN_POSITION_ENTRANCE)
                put("queryAwardStatus", true)
                put("sceneCode", BEAN_POSITION_SCENE)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.guardian.queryGradeAwards",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun guardianAwardSend(skuId: String): String {
        val args =
            JSONObject().apply {
                put("entrance", BEAN_POSITION_ENTRANCE)
                put("sceneCode", BEAN_POSITION_SCENE)
                put("skuId", skuId)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.guardian.awardSend",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun guardianAnswerConsult(consultScene: String = "ANXINDOU"): String {
        val args =
            JSONObject().apply {
                put("consultScene", consultScene)
            }
        return requestBeanPageRpc(
            "com.alipay.insmarketingbff.guardian.answerConsult",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryUserQuestionDrama(
        userId: String,
        channel: String = "ANXINDOU",
    ): String {
        val args =
            JSONObject().apply {
                put("channel", channel)
                put("userId", userId)
            }
        return requestBeanPageRpc(
            "com.alipay.inscontentplatform.question.queryUserQuestionDrama",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun addAskAnswerRecord(
        askAnswerId: String,
        userId: String,
        answerResult: String = "rightAnswer",
    ): String {
        val args =
            JSONObject().apply {
                put("answerResult", answerResult)
                put("askAnswerId", askAnswerId)
                put("userId", userId)
            }
        return RequestManager.requestString(
            "com.alipay.mfinsnsprod.biz.service.gw.qa.api.AskAnswerGwManager.addAskAnswerRecord",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun answerQuestionDrama(
        dramaId: String,
        scriptId: String,
        userDramaId: String,
        userId: String,
        channel: String = "ANXINDOU",
        answerResult: String = "SUCCESS",
    ): String {
        val args =
            JSONObject().apply {
                put("answerResult", answerResult)
                put("channel", channel)
                put("dramaId", dramaId)
                put("scriptId", scriptId)
                put("userDramaId", userDramaId)
                put("userId", userId)
            }
        return requestBeanPageRpc(
            "com.alipay.inscontentplatform.question.answerQuestionDrama",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun beanTaskTrigger(appletId: String, sceneCode: String, taskCenterId: String, stageCode: String): String =
        RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.taskTrigger",
            JSONArray().put(JSONObject().put("appletId", appletId).put("sceneCode", sceneCode)
                .put("taskCenId", taskCenterId).put("stageCode", stageCode)).toString(),
        )

    @JvmStatic
    fun beanTaskCenterConsult(
        taskCenterId: String,
        sceneCode: String,
        entrance: String = BEAN_POSITION_ENTRANCE,
    ): String {
        val args =
            JSONObject().apply {
                put("bizData", JSONObject())
                put("bizTaskSortParams", JSONObject())
                put("displayTaskCount", 30)
                put("entrance", entrance)
                put("sceneCode", sceneCode)
                put("taskCenterId", taskCenterId)
            }
        return requestBeanPageRpc(
            "com.alipay.insmarketingbff.bean.taskCenterConsult",
            JSONArray().put(args).toString(),
            bizScenario = BEAN_TASK_CENTER_SCENARIO,
        )
    }

    @JvmStatic
    fun queryAccountSummaryPoint(entrance: String = BEAN_POSITION_ENTRANCE): String {
        val args =
            JSONObject().apply {
                put("bizScene", BEAN_POSITION_SCENE)
                put("entrance", entrance)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.queryAccountSummaryPoint",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun filterValidBizProperty(): String {
        val args =
            JSONObject().apply {
                put("userAccountFilter", false)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.filterValidBizProperty",
            JSONArray().put(args).toString(),
        )
    }

    /**
     * 查询会员信息
     */
    @JvmStatic
    fun queryMemberInfo(): String {
        val data = """[{"needExpirePoint":true,"needGrade":true,"needPoint":true,"queryScene":"POINT_EXCHANGE_SCENE","source":"POINT_EXCHANGE_SCENE","sourcePassMap":{"innerSource":"","source":"","unid":""}}]"""
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.member.h5.queryMemberInfo", data)
    }

    /**
     * 查询0元兑公益道具列表
     *
     * @param userId       userId
     * @param pointBalance 当前可用会员积分
     */
    @JvmStatic
    fun queryShandieEntityList(
        _userId: String,
        pointBalance: String,
        pageNum: Int = 1,
        pageSize: Int = 18,
    ): String {
        val deliveryId = "94000SR2025120515775004"
        val uniqueId = "${System.currentTimeMillis()}${UUID.randomUUID()}$deliveryId"
        val point = pointBalance.toIntOrNull() ?: 0
        val args =
            JSONObject().apply {
                put("blackIds", JSONArray())
                put("deliveryIdList", JSONArray().put(deliveryId))
                put("filterCityCode", false)
                put("filterExchangeTime", true)
                put("filterPointNoEnough", false)
                put("filterStockNoEnough", false)
                put("filterTimesLimit", true)
                put("filterTimesLimitForPromo", true)
                put("pageNum", pageNum)
                put("pageSize", pageSize)
                put("point", point)
                put("previewCopyDbId", "")
                put("queryType", "DELIVERY_ID_LIST")
                put("shandieComponentId", "")
                put("source", "member_day")
                put(
                    "sourcePassMap",
                    JSONObject().apply {
                        put("innerSource", "")
                        put("source", "0yuandui")
                        put("unid", "")
                    },
                )
                put("topIds", JSONArray())
                put("uniqueId", uniqueId)
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.config.h5.queryShandieEntityList",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryDeliveryZoneDetail(
        pointBalance: String,
        pageNum: Int = 1,
        pageSize: Int = 18,
        uniqueId: String = "",
    ): String {
        val deliveryIds =
            JSONArray().apply {
                put("94000SR2024110510425045")
                put("94000SR2025091714812006")
                put("94000SR2023102305988003")
            }
        val requestUniqueId =
            uniqueId.ifBlank {
                "${System.currentTimeMillis()}and99999999INTELLIGENT_SORT5000551494000SR2024110510425045,94000SR2025091714812006,94000SR2023102305988003"
            }
        val args =
            JSONObject().apply {
                put("deliveryIdList", deliveryIds)
                put("lowerPoint", 0)
                put("pageNum", pageNum)
                put("pageSize", pageSize)
                put("queryNoReserve", true)
                put("resourceCardChannel", "ZERO_EXCHANGE_CHANNEL")
                put(
                    "sourcePassMap",
                    JSONObject().apply {
                        put("innerSource", "")
                        put("source", "")
                        put("unid", "")
                    },
                )
                put("startPageFirstQuery", pageNum == 1)
                put("topIdList", JSONArray().put("202412231259661040"))
                put("uniqueId", requestUniqueId)
                put("upperPoint", 99999999)
                put("withPointRange", false)
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.config.h5.queryDeliveryZoneDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryIndexNaviBenefitFlowV2(naviCode: String, pageNum: Int, pageSize: Int, uniqueId: String): String {
        val args = JSONObject().apply {
            put("adCopyId", "")
            put("fastTag", "")
            put("benefitFlowSource", "REC")
            put("cityCode", "")
            put("exposeChannel", "antmember")
            put("lowerPoint", 0)
            put("upperPoint", 99999999)
            put("withPointRange", false)
            put("lowerPrice", 0)
            put("upperPrice", 9999999)
            put("withPriceRange", false)
            put("naviCode", naviCode)
            put("pageNum", pageNum)
            put("pageSize", pageSize)
            put("sortStrategy", "INTELLIGENT_SORT")
            put("requestSourceInfo", "-|feeds")
            put("sourcePassMap", JSONObject().put("source", "mytab").put("innerSource", "").put("unid", "").put("dhNewItem", "true"))
            put("stickyIdList", JSONArray())
            put("uniqueId", uniqueId)
        }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.config.h5.queryIndexNaviBenefitFlowV2",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun querySingleBenefitDetail(
        benefitId: String,
        cityCode: String,
        requestSourceInfo: String = "",
        sourcePassMap: JSONObject? = null,
    ): String {
        val args =
            JSONObject().apply {
                put("benefitId", benefitId)
                put("cityCode", cityCode)
                put("miniAppId", "")
                if (requestSourceInfo.isNotBlank()) {
                    put("requestSourceInfo", requestSourceInfo)
                }
                put("sourcePassMap", copyMemberSourcePassMap(sourcePassMap))
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.config.h5.querySingleBenefitDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryPromoBenefitOrderConfirmInfo(
        benefitId: String,
        requestSourceInfo: String = "",
        sourcePassMap: JSONObject? = null,
    ): String {
        val args =
            JSONObject().apply {
                put("benefitId", benefitId)
                if (requestSourceInfo.isNotBlank()) {
                    put("requestSourceInfo", requestSourceInfo)
                }
                put("sourcePassMap", copyMemberSourcePassMap(sourcePassMap))
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.config.h5.queryPromoBenefitOrderConfirmInfo",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun exchangeMemberBenefit(
        benefitId: String,
        itemId: String,
        cityCode: String,
        requestSourceInfo: String = "",
        sourcePassMap: JSONObject? = null,
    ): String {
        val exchangeSourcePassMap =
            copyMemberSourcePassMap(sourcePassMap).apply {
                put("alipayClientVersion", "10.8.20.8000")
                put("mobileOsType", "Android")
            }
        val args =
            JSONObject().apply {
                put("benefitId", benefitId)
                put("cityCode", cityCode)
                put("exchangeType", "POINT_PAY")
                if (itemId.isNotBlank()) {
                    put("itemId", itemId)
                }
                put("miniAppId", "")
                put("orderSource", "")
                put("requestId", "requestId${System.currentTimeMillis()}")
                if (requestSourceInfo.isNotBlank()) {
                    put("requestSourceInfo", requestSourceInfo)
                }
                put("sourcePassMap", exchangeSourcePassMap)
                put("userOutAccount", "")
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.exchange.h5.exchangeBenefit",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun querySingleExchangeOrderDetail(
        benefitId: String,
        bizType: String,
        outBizNo: String,
        sourcePassMap: JSONObject? = null,
    ): String {
        val args =
            JSONObject().apply {
                put("benefitId", benefitId)
                put("bizType", bizType)
                put("miniAppId", "")
                put("outBizNo", outBizNo)
                put("sourcePassMap", copyMemberSourcePassMap(sourcePassMap))
            }
        return RequestManager.requestString(
            "com.alipay.alipaymember.biz.rpc.exchange.h5.querySingleExchangeOrderDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun rightsRecommend(
        pageStartIndex: Int = 0,
        pageSize: Int = 6,
        bizProperty: String = "",
    ): String {
        val isDefaultFirstPage = pageStartIndex == 0 && bizProperty.isBlank()
        val args =
            JSONObject().apply {
                put("bizScene", "BLUE_BEAN_POSITION")
                if (bizProperty.isNotBlank()) {
                    put("bizProperty", bizProperty)
                }
                put("factors", buildBeanPositionFactors())
                put("pageSize", pageSize)
                put("pageStartIndex", pageStartIndex)
                put("riskScore", 0)
                put("strategyId", "feeds1209")
                put("userAccountConsult", if (isDefaultFirstPage) 1 else 0)
                put("userAccountFilter", if (isDefaultFirstPage) 1 else 0)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.rightsRecommend",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryRightsDetail(rightsId: String): String {
        val args =
            JSONObject().apply {
                put("factors", buildBeanPositionFactors())
                put("rightsCode", rightsId)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.queryRightsDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryRightsPreExchangeFlows(
        pageStartIndex: Int = 0,
        pageSize: Int = 99,
    ): String {
        val args =
            JSONObject().apply {
                put("bizScene", "BLUE_BEAN_POSITION")
                put("factors", buildBeanPositionFactors())
                put("pageSize", pageSize)
                put("pageStartIndex", pageStartIndex)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.queryRightsPreExchangeFlows",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryRightsExchangeFlows(
        pageStartIndex: Int = 0,
        pageSize: Int = 20,
    ): String {
        val args =
            JSONObject().apply {
                put("exchangeType", "ONLY_BLUE_BEAN")
                put("pageSize", pageSize)
                put("pageStartIndex", pageStartIndex)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.queryRightsExchangeFlows",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun rightsExchange(
        rightsId: String,
        assetAmount: Int,
        needOrder: Int,
    ): String {
        val args =
            JSONObject().apply {
                put("assetAmount", assetAmount)
                put("bizScene", "BLUE_BEAN_POSITION")
                put("factors", buildBeanPositionFactors())
                put("needOrder", needOrder)
                put("rightsId", rightsId)
            }
        return RequestManager.requestString(
            "com.alipay.insmarketingbff.bean.rightsExchange",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryGoldTicketHome(taskId: String = ""): String? =
        try {
            val args =
                JSONObject().apply {
                    put("bizScene", "goldpage")
                    put("chInfo", "goldpage")
                    put("taskId", taskId)
                }
            RequestManager.requestString(
                "com.alipay.wealthgoldtwa.needle.v2.index",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun queryGoldTicketGuess(symbol: String, chipId: String? = null): String {
        val args = JSONObject().put("symbol", symbol)
        if (chipId == null) {
            args.put("guessStage", "rewardStage1")
        } else {
            args.put("guessStage", "rewardStage2").put("chipId", chipId)
                .put("refer", "goldTickets").put("source", "MODAL")
        }
        return RequestManager.requestString(
            "com.alipay.finscbff.needle.stock.detail.predictTrend.general.query",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun submitGoldTicketGuess(symbol: String, guessDay: String, direction: String, isAdmitGoldTickets: Boolean): String =
        RequestManager.requestString(
            "com.alipay.finscbff.needle.stock.detail.predictTrend.general.guess",
            JSONArray().put(JSONObject().put("symbol", symbol).put("guessDay", guessDay)
                .put("direction", direction).put("isAdmitGoldTickets", isAdmitGoldTickets)).toString(),
        )

    @JvmStatic
    fun goldTicketIndexCollect(
        triggerCollect: Boolean = true,
        directModeDisableCollect: Boolean = false,
    ): String? =
        try {
            val args =
                JSONObject().apply {
                    if (triggerCollect) {
                        put("trigger", "Y")
                    } else if (directModeDisableCollect) {
                        put("directModeDisableCollect", 1)
                    }
                }
            RequestManager.requestString(
                "com.alipay.wealthgoldtwa.needle.index.collect",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun goldTicketTriggerBigPrize(): String? =
        try {
            RequestManager.requestString(
                "com.alipay.wealthgoldtwa.needle.task.triggerBigPrize",
                "[null]",
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun queryWelfareHome(): String? =
        try {
            val args =
                JSONObject().apply {
                    put("isResume", true)
                }
            RequestManager.requestString(
                "com.alipay.finaggexpbff.needle.welfareCenter.index",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun welfareCenterTrigger(type: String): String =
        try {
            val args =
                JSONObject().apply {
                    put("type", type)
                }
            RequestManager.requestString(
                "com.alipay.finaggexpbff.needle.welfareCenter.trigger",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            ""
        }

    @JvmStatic
    fun welfareCenterUpdate(modeBitMask: Int = 9): String? =
        try {
            val args =
                JSONObject().apply {
                    put("modeBitMask", modeBitMask)
                }
            RequestManager.requestString(
                "com.alipay.finaggexpbff.needle.welfareCenter.update",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun queryConsumeHome(): String? {
        val args = JSONObject()
            .put("tabBubbleDeliverParam", JSONObject())
            .put("tabTypeDeliverParam", JSONObject())
        return RequestManager.requestString(
            "com.alipay.wealthgoldtwa.needle.consume.query",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun submitConsume(
        amount: Int,
        productId: String,
        bonusAmount: Int,
    ): String? {
        val args = JSONObject()
            .put("exchangeAmount", amount)
            .put("exchangeMoney", String.format("%.2f", amount / 1000.0))
            .put("prizeType", "GOLD")
            .put("productId", productId)
            .put("bonusAmount", bonusAmount)
        return RequestManager.requestString(
            "com.alipay.wealthgoldtwa.needle.consume.submit",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryConsumeResult(writeOffNo: String): String? =
        RequestManager.requestString(
            "com.alipay.wealthgoldtwa.goldbill.v4.consume.result",
            JSONArray().put(JSONObject().put("writeOffNo", writeOffNo)).toString(),
        )

    @JvmStatic
    fun taskQueryPush(taskId: String): String? =
        try {
            val args =
                JSONObject().apply {
                    put("mode", 1)
                    put("taskId", taskId)
                }
            RequestManager.requestString(
                "com.alipay.wealthgoldtwa.needle.taskQueryPush",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun goldBillTaskTrigger(taskId: String): String? =
        try {
            val args =
                JSONObject().apply {
                    put("taskId", taskId)
                }
            RequestManager.requestString(
                "com.alipay.wealthgoldtwa.goldbill.v4.task.trigger",
                JSONArray().put(args).toString(),
            )
        } catch (e: Exception) {
            null
        }

    @JvmStatic
    fun queryStickerCanReceiveList(
        year: String,
        month: String,
    ): String {
        val data = """[{"month":"$month","year":"$year"}]"""
        return RequestManager.requestString("alipay.memberasset.sticker.queryStickerCanReceive", data)
    }

    @JvmStatic
    fun ackStickerCanReceiveFirstShow(): String {
        val data = """[{"isFirstShow":"false"}]"""
        return RequestManager.requestString("alipay.memberasset.sticker.queryStickerCanReceive", data)
    }

    @JvmStatic
    fun receiveSticker(
        year: String,
        month: String,
        stickerIds: List<String>,
        stickerCfgIds: List<String>,
    ): String {
        if (stickerIds.isEmpty()) return ""
        val args =
            JSONObject().apply {
                put("month", month)
                put(
                    "stickerCfgIds",
                    JSONArray().apply {
                        stickerCfgIds.filter { it.isNotBlank() }.distinct().forEach { put(it) }
                    },
                )
                put(
                    "stickerIds",
                    JSONArray().apply {
                        stickerIds.forEach { put(it) }
                    },
                )
                put("year", year)
            }
        return RequestManager.requestString(
            "alipay.memberasset.sticker.receiveSticker",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryStickerHomePage(
        year: String,
        month: String,
        day: String,
    ): String {
        val args =
            JSONObject().apply {
                put("day", day)
                put("gmtBiz", "")
                put("month", month)
                put("scene", "")
                put("source", "")
                put("stickerConfigId", "")
                put("year", year)
            }
        return RequestManager.requestString(
            "alipay.memberasset.sticker.queryHomePage",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun upgradeStickerBatch(upgradeReqList: JSONArray): String {
        val args =
            JSONObject().apply {
                put("upgradeReqList", upgradeReqList)
            }
        return RequestManager.requestString(
            "alipay.memberasset.sticker.upgradeStickerBatch",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryStickerDetailPage(
        year: String,
        month: String,
        stickerConfigId: String,
    ): String {
        val args =
            JSONObject().apply {
                put("month", month)
                put("stickerConfigId", stickerConfigId)
                put("stickerStatus", "received")
                put("year", year)
            }
        return RequestManager.requestString(
            "alipay.memberasset.sticker.queryDetailPage",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun triggerStickerUpgradePrize(stickerConfigId: String): String {
        val args =
            JSONObject().apply {
                put("levelCode", "")
                put("stickerCfgId", stickerConfigId)
            }
        return RequestManager.requestString(
            "alipay.memberasset.sticker.triggerUpgradePrize",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryBillCoinShop(): String = RequestManager.requestString(
        "alipay.memberasset.sticker.prize.coin.shop.home", "[{}]",
    )

    @JvmStatic
    fun queryBillCoinProducts(pageNo: Int): String = RequestManager.requestString(
        "alipay.memberasset.sticker.prize.query.product.list",
        JSONArray().put(JSONObject().put("pageNo", pageNo).put("pageSize", 20).put("queryType", "COIN")).toString(),
    )

    @JvmStatic
    fun queryStickerPrizeHomePage(): String {
        val args =
            JSONObject().apply {
                put("externParams", JSONObject())
            }
        return RequestManager.requestString(
            "alipay.memberasset.sticker.prize.home.page",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun triggerStickerDrawing(prizeQuotaRecordId: String): String {
        val args =
            JSONObject().apply {
                put("prizeQuotaRecordId", prizeQuotaRecordId)
                put("type", "Drawing")
            }
        return RequestManager.requestString(
            "alipay.memberasset.prize.trigger",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun queryBillBlockWorldHome(): String = RequestManager.requestString("alipay.memberasset.block.queryBlockHome", "[{}]")

    @JvmStatic
    fun queryBillBlockWorldWarehouse(seasonId: String): String = RequestManager.requestString(
        "alipay.memberasset.block.queryWarehouseBlocks",
        JSONArray().put(JSONObject().put("seasonId", seasonId)).toString(),
    )

    @JvmStatic
    fun reportBillBlockViewed(): String = RequestManager.requestString("alipay.memberasset.block.reportBlockViewed", "[{}]")

    @JvmStatic
    fun queryBillBlockWorldDetail(blockConfigId: String, year: String, month: String): String {
        val args = JSONObject()
            .put("blockConfigId", blockConfigId)
            .put("year", year)
            .put("month", month)
        return RequestManager.requestString(
            "alipay.memberasset.block.queryBlockDetail",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun collectBillBlockWorldDailyProductCoin(): String =
        RequestManager.requestString("alipay.memberasset.block.collectDailyProductCoin", "[null]")

    @JvmStatic
    fun batchCollectBillBlockWorldBlocks(
        seasonId: String,
        blockItems: JSONArray,
    ): String {
        val args =
            JSONObject().apply {
                put("blockItems", blockItems)
                put("seasonId", seasonId)
            }
        return RequestManager.requestString(
            "alipay.memberasset.block.batchCollectBlock",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun syncBillBlockWorldCanvas(
        seasonId: String,
        blockPositions: JSONArray,
    ): String {
        val args =
            JSONObject().apply {
                put("blockPositions", blockPositions)
                put("seasonId", seasonId)
            }
        return RequestManager.requestString(
            "alipay.memberasset.block.syncCanvas",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun mergeBillBlockWorldBlocks(
        mainBlockId: String,
        mergedBlockIds: List<String>,
        posX: Int,
        posY: Int,
    ): String {
        val args =
            JSONObject().apply {
                put("mainBlockId", mainBlockId)
                put("mergedBlockIds", JSONArray(mergedBlockIds))
                put("posX", posX)
                put("posY", posY)
            }
        return RequestManager.requestString(
            "alipay.memberasset.block.mergeBlock",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun reclaimBillBlockWorldBlock(blockRecordId: String): String {
        val args = JSONObject().put("blockRecordId", blockRecordId)
        return RequestManager.requestString(
            "alipay.memberasset.block.reclaimBlock",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun placeBillBlockWorldBlock(
        blockRecordId: String,
        posX: Int,
        posY: Int,
    ): String {
        val args =
            JSONObject().apply {
                put("blockRecordId", blockRecordId)
                put("posX", posX)
                put("posY", posY)
            }
        return RequestManager.requestString(
            "alipay.memberasset.block.placeBlock",
            JSONArray().put(args).toString(),
        )
    }

    @JvmStatic
    fun advanceBillBlockWorldChapter(chapterId: String): String {
        val args = JSONObject().put("chapterId", chapterId)
        return RequestManager.requestString(
            "alipay.memberasset.block.advanceChapter",
            JSONArray().put(args).toString(),
        )
    }
}
