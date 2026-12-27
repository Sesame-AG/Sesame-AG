package io.github.aoguai.sesameag.task.antOrchard


import io.github.aoguai.sesameag.data.Status
import io.github.aoguai.sesameag.data.StatusFlags
import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.hook.internal.SecurityBodyHelper
import io.github.aoguai.sesameag.task.TaskExecutionOutcome
import io.github.aoguai.sesameag.task.TaskExecutionReport
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.util.Log
import io.github.aoguai.sesameag.util.TaskBlacklist
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

internal suspend fun AntOrchard.runOrchardRewardWorkflow(
    indexJson: JSONObject,
    userId: String,
    dailyState: TaskFlowExecutionState,
) {
    tryReceiveSpreadManureActivityAward(indexJson)

    if (receiveSevenDayGift.value == true) {
        if (indexJson.has("lotteryPlusInfo")) {
            drawLotteryPlus(indexJson.getJSONObject("lotteryPlusInfo"))
        } else {
            checkLotteryPlus()
        }
    }

    extraInfoGet("entry")
    if (orchardRabbitGain.value == true) collectOrchardRabbitFertilizer()
    if (orchardAdFertilizer.value == true) collectOrchardAdFertilizers()
    if (orchardChangeSeed.value == true) tryChangeOrchardSeed(indexJson, userId)
    if (orchardLinkCuisine.value == true && (orchardSpreadManureCountMain.value ?: 0) != 0) runFarmOrchardLink(userId)
    if (orchardTeamIntimacy.value == true) claimOrchardTeamIntimacy(userId)
    orchardSpreadManure(dailyState, useExistingManureOnly = true)

    doOrchardGameCenterTasks()

    if (receiveOrchardTaskAward.value == true) {
        syncTaobaoLimitBalloon()
        doOrchardDailyTask(userId, dailyState)
        doOrchardHomeGameTasks()
        receiveLeyuanDailyTaskAwards()
        runCampTakeover(dailyState)
    }

    if (orchardChouChouLe.value == true) {
        when (runOrchardChouChouLe(userId)) {
            TaskExecutionOutcome.CANCELLED -> return
            TaskExecutionOutcome.FAILED -> TaskExecutionReport.current()?.recordException()
            else -> Unit
        }
    }

    receiveMoneyTreeReward()

    if (!Status.hasFlagToday(StatusFlags.FLAG_ANTORCHARD_WIDGET_DAILY_AWARD)) {
        receiveOrchardVisitAward()
    }

    limitedTimeChallenge(dailyState)
}

internal fun AntOrchard.runOrchardCultivationWorkflow(dailyState: TaskFlowExecutionState) {
    if (orchardBreakthrough219.value == true) tryOrchardBreakthrough219()
    if ((orchardSpreadManureCountMain.value ?: 0) != 0 || (orchardSpreadManureCountYeb.value ?: 0) != 0) {
        orchardSpreadManure(dailyState)
        tryReceiveSpreadManureActivityAwardByQueryIndex()
    }

    val wateredMain = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
    if (wateredMain in 3..<10) {
        querySubplotsActivity(3)
    } else if (wateredMain >= 10) {
        querySubplotsActivity(10)
    }

    orchardAssistFriend()
    if (receiveOrchardTaskAward.value == true) runSupportAgriScratchCards()
}


private fun AntOrchard.mtopOrchardOk(response: String): Boolean {
    return try {
        val jo = JSONObject(response)
        val ret = jo.optJSONArray("ret")
        val retOk = ret == null || ret.length() == 0 || ret.optString(0).startsWith("SUCCESS")
        retOk && (jo.optJSONObject("data") != null || jo.has("succeed") || jo.has("success") || jo.has("resultCode"))
    } catch (_: Throwable) {
        false
    }
}

private fun AntOrchard.unpackOrchardMtop(raw: String): JSONObject? {
    return try {
        var node: JSONObject? = JSONObject(raw)
        repeat(4) {
            if (node == null) return null
            if (node!!.has("outerInstanceId") || node!!.has("shopStrategyCode") || node!!.has("currentCost") ||
                node!!.has("benefitCode") || node!!.has("itemList") || node!!.has("statistics") ||
                node!!.has("currentStage") || node!!.has("selfProduct")
            ) return node
            val data = node!!.optJSONObject("data")
            if (data == null) return node
            node = data
        }
        node
    } catch (_: Throwable) {
        null
    }
}

internal fun AntOrchard.collectOrchardRabbitFertilizer() {
    try {
        if (ApplicationHookConstants.isOffline()) return
        val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (nowHour < 6) return
        val used = Status.getIntFlagToday("orchardRabbitGain::count") ?: 0
        if (used >= 8) return
        val snapshot = JSONObject(AntOrchardRpcCall.orchardExtraGet())
        val snapshotData = unpackOrchardMtop(snapshot.toString())
        var self = snapshotData?.optJSONObject("selfProduct")
            ?: snapshotData?.optJSONObject("extraData")?.optJSONObject("selfProduct")
        if (self == null) {
            val fallback = JSONObject(AntOrchardRpcCall.extraInfoGet("entry", "ch_appcenter__chsub_9patch"))
            val data = fallback.optJSONObject("data")
            self = data?.optJSONObject("extraData")?.optJSONObject("selfProduct")
        }
        val amount = self?.optString("amount")?.toDoubleOrNull() ?: -1.0
        val maxAmount = self?.optInt("maxAmount", -1) ?: -1
        if (amount >= 0 && maxAmount > 0 && amount + 0.01 < maxAmount) {
            Log.orchard("兔子肥料[未满${amount}/$maxAmount]")
            return
        }
        val receipt = JSONObject(AntOrchardRpcCall.orchardExtraCollect())
        val data = unpackOrchardMtop(receipt.toString())
        val collected = data?.optDouble("colletedAmount", 0.0) ?: 0.0
        val left = data?.optString("amount").orEmpty()
        val ret = receipt.optJSONArray("ret")
        val okRet = ret == null || ret.length() == 0 || ret.optString(0).startsWith("SUCCESS")
        if (ApplicationHookConstants.isOffline()) return
        TaskExecutionReport.current()?.ensureCurrent()
        if (okRet && receipt.opt("success") != false && data?.opt("success") != false &&
            (collected > 0 || amount > 0 && left.toDoubleOrNull() == 0.0)
        ) {
            Status.setIntFlagToday("orchardRabbitGain::count", used + 1)
            if (collected > 0) Log.orchard("兔子肥料收取[${collected.toInt()}g]")
            else Log.orchard("兔子肥料余量已清零，实际收取量未返回")
        } else {
            TaskExecutionReport.current()?.recordException()
            Log.error("AntOrchard", "兔子肥料收取未确认 ret=$ret")
        }
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        Log.printStackTrace("AntOrchard", "兔子肥料异常:", t)
        TaskExecutionReport.current()?.recordException()
    }
}

internal fun AntOrchard.claimOrchardTeamIntimacy(userId: String) {
    try {
        if (ApplicationHookConstants.isOffline()) return
        if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 6) return
        if (Status.hasFlagToday("orchardTeamIntimacy::claim")) return
        var scene = "FUGUO"
        var post = false
        fun tryInfo(s: String, p: Boolean): JSONObject? {
            val raw = AntOrchardRpcCall.orchardTeamTaskInfo(s, p)
            val json = runCatching { JSONObject(raw) }.getOrNull()
            return if (json != null && mtopOrchardOk(raw)) json else {
                val ret = json?.optJSONArray("ret")?.optString(0).orEmpty()
                if (ret.contains("NotInTeamPlantError")) json else null
            }
        }
        var info = tryInfo(scene, post)
        if (info == null || !mtopOrchardOk(info.toString())) {
            val combos = listOf("FUGUO" to true, "ORCHARD" to false, "ORCHARD" to true)
            for ((s, p) in combos) {
                val candidate = tryInfo(s, p)
                if (candidate != null && mtopOrchardOk(candidate.toString())) {
                    info = candidate; scene = s; post = p; break
                }
            }
        }
        val infoObj = info ?: return
        val ret = infoObj.optJSONArray("ret")?.optString(0).orEmpty()
        if (!mtopOrchardOk(infoObj.toString())) {
            if (ret.contains("NotInTeamPlantError")) {
                Status.setFlagToday("orchardTeamIntimacy::claim")
                Log.orchard("小队亲密度[非合种队伍]")
            } else {
                Log.orchard("小队亲密度[队伍查询未成功]$ret")
            }
            return
        }
        val data = infoObj.optJSONObject("data")
        if (data == null) {
            Status.setFlagToday("orchardTeamIntimacy::claim")
            return
        }
        if (data.has("captain")) {
            val captain = data.optBoolean("captain", false)
            Status.setFlagToday(if (captain) "orchardTeamRole::captain_$userId" else "orchardTeamRole::member_$userId")
        }
        if (!data.optBoolean("enableIntimacy", false)) {
            Status.setFlagToday("orchardTeamIntimacy::claim")
            return
        }
        fun pendingCount(list: JSONArray?): Int {
            if (list == null) return 0
            var n = 0
            for (i in 0 until list.length()) {
                val reward = list.optJSONObject(i) ?: continue
                if (reward.optBoolean("canReward", false) && !reward.optBoolean("hasRewarded", true)) n++
            }
            return n
        }
        var left = data.optInt("totalTeamCanRewardAmount", 0)
        if (left <= 0 || pendingCount(data.optJSONArray("rewardList")) <= 0) {
            Status.setFlagToday("orchardTeamIntimacy::claim")
            Log.orchard("小队亲密度[今日无可领]${data.optInt("intimacy", 0)}/${data.optInt("maxIntimacy", 0)}")
            return
        }
        var gained = 0
        var rounds = 0
        while (rounds < 5 && left > 0) {
            rounds++
            val receiptRaw = AntOrchardRpcCall.orchardTeamRewardIntimacy(scene, post)
            if (!mtopOrchardOk(receiptRaw)) {
                Log.orchard("小队亲密度[领取未成功]$receiptRaw")
                break
            }
            val afterRaw = AntOrchardRpcCall.orchardTeamTaskInfo(scene, post)
            val after = runCatching { JSONObject(afterRaw) }.getOrNull()
            val afterData = after?.optJSONObject("data") ?: break
            val newLeft = afterData.optInt("totalTeamCanRewardAmount", left)
            if (newLeft >= left) {
                Log.orchard("小队亲密度[额度未变${left}g][停止重试]")
                break
            }
            gained += left - newLeft
            left = newLeft
            if (pendingCount(afterData.optJSONArray("rewardList")) <= 0) break
        }
        if (gained > 0) {
            Status.setFlagToday("orchardTeamIntimacy::claim")
            Log.orchard("小队亲密度领取[${gained}g][剩余${left}g]")
        } else if (left <= 0) {
            Status.setFlagToday("orchardTeamIntimacy::claim")
        }
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        Log.printStackTrace("AntOrchard", "小队亲密度异常:", t)
        TaskExecutionReport.current()?.recordException()
    }
}

internal fun AntOrchard.runFarmOrchardLink(userId: String) {
    try {
        if (ApplicationHookConstants.isOffline()) return
        if (Status.hasFlagToday("FarmOrchardLink::done")) return
        fun queryTask(): Pair<String, String>? {
            val jo = JSONObject(AntOrchardRpcCall.orchardLazyIndexForCuisine())
            if (!isOrchardRpcSuccessResponse(jo)) return null
            val rights = jo.optJSONObject("rightsSendTask") ?: return null
            return rights.optString("taskStatus") to rights.optString("taskId")
        }
        val initialTask = queryTask()
        if (initialTask == null) {
            Status.setFlagToday("FarmOrchardLink::done")
            Log.orchard("庄园互通美食[未下发]")
            return
        }
        var task = initialTask
        if (task.first == "RECEIVED" || task.second != "CUISINE_TASK") {
            Status.setFlagToday("FarmOrchardLink::done")
            return
        }
        if (task.first == "TODO") {
            val wua = runCatching { SecurityBodyHelper.getSecurityBodyData(4).toString() }.getOrDefault("")
            val spread = JSONObject(AntOrchardRpcCall.spreadManureForCuisine(wua))
            if (!isOrchardRpcSuccessResponse(spread)) {
                val desc = spread.optString("resultDesc")
                if (desc.contains("次数用完") || desc.contains("次数已经用完")) {
                    Status.setFlagToday("FarmOrchardLink::done")
                    Log.orchard("庄园互通美食[施肥次数用尽]")
                } else {
                    Log.orchard("庄园互通美食[施肥未成功]$desc")
                }
                return
            }
            val currentCount = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
            Status.setIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT, currentCount + 1)
            task = queryTask() ?: return
        }
        if (task.first == "FINISHED") {
            val claim = JSONObject(AntOrchardRpcCall.receiveTaskAward("ANTFARM_ORCHARD_TASK_V2", "CUISINE_TASK"))
            if (isOrchardRpcSuccessResponse(claim) || claim.optInt("incAwardCount", 0) > 0) {
                Status.setFlagToday("FarmOrchardLink::done")
                Log.orchard("庄园互通美食领取[成功]")
            } else {
                Log.error("AntOrchard", "庄园互通美食领取未确认 raw=$claim")
            }
        }
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        Log.printStackTrace("AntOrchard", "庄园互通美食异常:", t)
        TaskExecutionReport.current()?.recordException()
    }
}

private fun AntOrchard.tryChangeOrchardSeed(indexJson: JSONObject, userId: String) {
    try {
        if (ApplicationHookConstants.isOffline()) return
        if (Status.hasFlagToday("Orchard::changeSeedNoChance")) return
        val taobao = indexJson.optString("taobaoData").takeIf { it.isNotBlank() }?.let { JSONObject(it) } ?: return
        val plantInfo = taobao.optJSONObject("gameInfo")?.optJSONObject("plantInfo") ?: return
        val seedStage = plantInfo.optJSONObject("seedStage") ?: return
        val level = seedStage.optInt("stageLevel", -1)
        val totalPoints = seedStage.optInt("totalValue", 0)
        val serverPercent = seedStage.optDouble("currentLevelProgressPercentage", 0.0)
        val priceValue = seedStage.optString("priceValue")
        val price = seedStage.optString("virtualValue").toDoubleOrNull() ?: -1.0
        val currentSeed = seedStage.optString("seedCode")
        val currentName = seedStage.optString("seedName", currentSeed)
        val changeSeedInfo = taobao.optJSONObject("gameInfo")?.optJSONObject("changeSeedInfo")
            ?: plantInfo.optJSONObject("changeSeedInfo")
        val canChange = changeSeedInfo?.let { if (it.has("canChangeSeed")) it.optBoolean("canChangeSeed") else null }
        var captain = false
        val members = indexJson.optJSONArray("teamMembers")
        if (members != null) for (i in 0 until members.length()) {
            val member = members.optJSONObject(i) ?: continue
            if (member.optBoolean("self", false) && member.optBoolean("captain", false)) {
                captain = true
                break
            }
        }
        if (!captain) captain = Status.hasFlagToday("orchardTeamRole::captain_$userId")
        if (!captain) return
        val enumTier = when {
            priceValue.uppercase().contains("TWENTY") -> 20
            priceValue.uppercase().contains("ELEVEN") -> 10
            priceValue.uppercase().contains("FIVE") -> 5
            else -> 0
        }
        val tier = if (enumTier != 0) enumTier else when {
            price >= 20.0 -> 20
            price >= 10.0 -> 10
            price > 0.0 -> 5
            else -> 0
        }
        if (tier != 20 || level < 12) return
        val pct = if (serverPercent > 0.0) serverPercent else (totalPoints % 10000) / 100.0
        if (pct < 30.0 || canChange == false) return
        if (Status.hasFlagToday("Orchard::changeSeedNoChance")) return
        val listRaw = AntOrchardRpcCall.changeSeedList("farmPlant10")
        val listRoot = JSONObject(listRaw)
        val ret = listRoot.optJSONArray("ret")?.optString(0).orEmpty()
        if (ret.isNotEmpty() && !ret.startsWith("SUCCESS")) {
            Log.orchard("换种[种子列表失败]$ret")
            return
        }
        val seedList = findOrchardArray(listRoot, "seedList") ?: return
        if (seedList.length() == 0) return
        if (findOrchardInt(listRoot, "restChangeCount", -1) == 0) {
            Status.setFlagToday("Orchard::changeSeedNoChance")
            return
        }
        var targetCode = ""
        var targetName = ""
        var targetPrice = -1.0
        for (i in 0 until seedList.length()) {
            val item = seedList.optJSONObject(i) ?: continue
            val code = item.optString("seedCode")
            if (code.isBlank() || code.equals(currentSeed, ignoreCase = true)) continue
            val status = item.optString("goodsStatus").uppercase()
            if (status.contains("SOLD") || status.contains("OFF") || status.contains("EMPTY")) continue
            val p = item.optString("virtualValue").toDoubleOrNull()
                ?: item.optString("promotionPriceYuan").toDoubleOrNull() ?: -1.0
            val itemTier = when {
                p >= 20.0 -> 20
                p >= 10.0 -> 10
                p > 0.0 -> 5
                else -> when {
                    item.optString("priceValue").uppercase().contains("TWENTY") -> 20
                    item.optString("priceValue").uppercase().contains("ELEVEN") -> 10
                    else -> 0
                }
            }
            if (itemTier != 10) continue
            if (targetCode.isBlank() || p > targetPrice) {
                targetCode = code
                targetName = item.optString("title", item.optString("seedName", code))
                targetPrice = p
            }
        }
        if (targetCode.isBlank()) return
        val popRaw = AntOrchardRpcCall.changeSeedApi("plantTree.changeSeedPop", targetCode)
        val popRet = JSONObject(popRaw).optJSONArray("ret")?.optString(0).orEmpty()
        if (popRet.isNotEmpty() && !popRet.startsWith("SUCCESS")) {
            Log.orchard("换种[弹窗失败]$popRet")
            return
        }
        val changeRaw = AntOrchardRpcCall.changeSeedApi("plantTree.changeSeed", targetCode)
        val changeRoot = JSONObject(changeRaw)
        val changeRet = changeRoot.optJSONArray("ret")?.optString(0).orEmpty()
        val success = changeRoot.optBoolean("succeed", changeRoot.optBoolean("success", false))
        if (!success || (changeRet.isNotEmpty() && !changeRet.startsWith("SUCCESS"))) {
            Log.orchard("换种[执行失败]${if (changeRet.isNotBlank()) changeRet else changeRoot.optString("resultDesc")}")
            return
        }
        Log.orchard("换种成功[$currentName -> $targetName]")
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        Log.printStackTrace("AntOrchard", "换种异常:", t)
        TaskExecutionReport.current()?.recordException()
    }
}

private fun findOrchardArray(node: Any?, key: String): JSONArray? {
    when (node) {
        is JSONArray -> for (i in 0 until node.length()) findOrchardArray(node.opt(i), key)?.let { return it }
        is JSONObject -> {
            node.optJSONArray(key)?.let { return it }
            val names = node.names() ?: return null
            for (i in 0 until names.length()) findOrchardArray(node.opt(names.optString(i)), key)?.let { return it }
        }
    }
    return null
}

private fun findOrchardInt(node: Any?, key: String, default: Int): Int {
    when (node) {
        is JSONArray -> for (i in 0 until node.length()) {
            val v = findOrchardInt(node.opt(i), key, Int.MIN_VALUE)
            if (v != Int.MIN_VALUE) return v
        }
        is JSONObject -> {
            if (node.has(key)) return node.optInt(key, default)
            val names = node.names() ?: return Int.MIN_VALUE
            for (i in 0 until names.length()) {
                val v = findOrchardInt(node.opt(names.optString(i)), key, Int.MIN_VALUE)
                if (v != Int.MIN_VALUE) return v
            }
        }
    }
    return Int.MIN_VALUE
}

internal fun AntOrchard.tryOrchardBreakthrough219() {
    try {
        if (ApplicationHookConstants.isOffline()) return
        if (Status.hasFlagToday("orchard::breakthrough219Done") || Status.hasFlagToday("orchard::breakthrough219Failed")) return
        val index = JSONObject(AntOrchardRpcCall.orchardIndex())
        if (!isOrchardRpcSuccessResponse(index)) return
        val left = index.optString("taobaoData").takeIf { it.isNotBlank() }?.let { JSONObject(it) }
            ?.optJSONObject("gameInfo")?.optJSONObject("accountInfo")?.optInt("wateringLeftTimes", 999) ?: 999
        if (left > 1) return
        val bagRaw = AntOrchardRpcCall.queryOrchardBag()
        val bag = unpackOrchardMtop(bagRaw) ?: run {
            Status.setFlagToday("orchard::breakthrough219Failed")
            return
        }
        val strategyCode = bag.optString("shopStrategyCode")
        var benefitCode = ""
        val shopList = bag.optJSONArray("shopItemList")
        if (shopList != null) for (i in 0 until shopList.length()) {
            val item = shopList.optJSONObject(i) ?: continue
            if (item.optString("itemCode") == "watering_times_20") {
                benefitCode = item.optJSONObject("benefitInfo")?.optString("code").orEmpty()
                break
            }
        }
        var itemId = ""
        val itemList = bag.optJSONArray("itemList")
        if (itemList != null) for (i in 0 until itemList.length()) {
            val item = itemList.optJSONObject(i) ?: continue
            if (item.optString("itemCode") == "watering_times_20" && item.optInt("count", 0) > 0) {
                itemId = item.optString("id").ifBlank { item.optString("outerInstanceId") }
                break
            }
        }
        if (itemId.isBlank()) {
            if (benefitCode.isBlank() || strategyCode.isBlank()) {
                Status.setFlagToday("orchard::breakthrough219Failed")
                return
            }
            val issueRaw = AntOrchardRpcCall.exchangeOrchardItem(strategyCode, benefitCode)
            val issued = unpackOrchardMtop(issueRaw)
            itemId = issued?.optString("outerInstanceId").orEmpty()
            if (itemId.isBlank()) {
                Log.error("AntOrchard", "道具施肥[兑换未成功] raw=$issueRaw")
                Status.setFlagToday("orchard::breakthrough219Failed")
                return
            }
        }
        runCatching { AntOrchardRpcCall.queryOrchardItem("watering_times_20", itemId) }
        val waterRaw = AntOrchardRpcCall.useOrchardItemWatering(itemId, 20)
        val water = JSONObject(waterRaw)
        val ret = water.optJSONArray("ret")?.optString(0).orEmpty()
        val desc = water.optString("resultDesc")
        if ((ret.isNotBlank() && !ret.startsWith("SUCCESS")) || desc.contains("OverMaxWaterCount") || desc.contains("超过一键施肥最大次数")) {
            Log.error("AntOrchard", "道具施肥未成功 ret=$ret desc=$desc")
            Status.setFlagToday("orchard::breakthrough219Failed")
            return
        }
        val payload = unpackOrchardMtop(waterRaw)
        val count = payload?.optJSONObject("statistics")?.optInt("dailyAppWateringCount", -1)
            ?: payload?.optString("taobaoData")?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
                ?.optJSONObject("statistics")?.optInt("dailyAppWateringCount", -1) ?: -1
        val current = Status.getIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT) ?: 0
        Status.setIntFlagToday(StatusFlags.FLAG_ANTORCHARD_SPREAD_MANURE_COUNT, if (count > 0) count else current + 20)
        Status.setFlagToday("orchard::breakthrough219Done")
        Log.orchard("道具施肥[成功][20次]")
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        Log.printStackTrace("AntOrchard", "道具施肥异常:", t)
        TaskExecutionReport.current()?.recordException()
    }
}

private fun AntOrchard.adRightsSuccess(jo: JSONObject): Boolean =
    jo.optBoolean("success") || jo.optString("resultCode") == "100" || jo.optString("resultCode") == "SUCCESS" ||
        jo.optString("errCode") == "0"

internal fun AntOrchard.collectOrchardAdFertilizers() {
    try {
        if (ApplicationHookConstants.isOffline()) return
        // 扩展广告：每次创建→结束均需服务端返回奖励信息，失败即停止本轮。
        var extraDone = 0
        for (round in 1..5) {
            if (ApplicationHookConstants.isOffline()) return
            val create = JSONObject(AntOrchardRpcCall.createAdInteraction("BABA_FARM_EXPAND_FEEDS"))
            if (!adRightsSuccess(create)) break
            val frequency = create.optJSONObject("frequencyLimitInfo")
            if (frequency?.optBoolean("reachFrequencyLimit", false) == true) break
            val playBizId = create.optString("playBizId").ifBlank {
                create.optJSONObject("data")?.optString("playBizId").orEmpty()
            }
            if (playBizId.isBlank()) break
            val finish = JSONObject(AntOrchardRpcCall.finishAdInteraction(playBizId))
            if (!adRightsSuccess(finish)) {
                Log.error("AntOrchard", "扩展广告领奖未通过 raw=$finish")
                break
            }
            val reward = finish.optJSONArray("rewardInfo")?.optJSONObject(0)?.optInt("rewardPrice", 0) ?: 0
            extraDone++
            Log.orchard("广告肥料[扩展广告第${round}次 +${reward}g]")
        }
        if (extraDone > 0) Log.orchard("广告肥料[扩展广告完成${extraDone}次]")
        // 业务上限和服务端拒绝分开记录，受限响应即使携带奖励信息也不能继续。
        val giftKey = "SFLBQFDC_FEEDS_20250221144710"
        if (!Status.hasFlagToday("orchard::sflbqfdc_done") && !TaskBlacklist.isTaskInBlacklist(getName(), giftKey)) {
            for (round in 1..50) {
                if (ApplicationHookConstants.isOffline()) return
                val jo = JSONObject(AntOrchardRpcCall.xlightPluginFeeds(giftKey))
                val data = jo.optJSONObject("resData")
                val rejection = listOfNotNull(jo, data).firstOrNull {
                    it.opt("success") == false || it.optString("errorMsg").contains("cheating traffic", ignoreCase = true) ||
                        !it.isNull("errorMsg") && it.optString("errorMsg").isNotBlank() && !it.optBoolean("success")
                }
                if (rejection != null) {
                    if (ApplicationHookConstants.isOffline()) return
                    TaskExecutionReport.current()?.ensureCurrent()
                    Log.error("AntOrchard", "施肥礼包请求被拒绝：${rejection.optString("errorMsg")} code=${rejection.optString("errorCode")}")
                    TaskExecutionReport.current()?.recordException()
                    TaskBlacklist.addToBlacklist(getName(), giftKey, "施肥礼包")
                    break
                }
                val playing = jo.optJSONObject("playingResult") ?: data?.optJSONObject("playingResult") ?: break
                val playBizId = playing.optString("playingBizId")
                val rewardList = playing.optJSONObject("eventRewardDetail")?.optJSONArray("eventRewardInfoList")
                val playEventInfo = rewardList?.optJSONObject(0)
                if (playBizId.isBlank() || playEventInfo == null) break
                val finish = JSONObject(AntOrchardRpcCall.finishAdInteractionEvent(
                    playBizId, giftKey, playEventInfo,
                ))
                if (ApplicationHookConstants.isOffline()) return
                TaskExecutionReport.current()?.ensureCurrent()
                val code = finish.optString("errCode").ifBlank { finish.optString("resultCode") }
                if (code == "602") {
                    Status.setFlagToday("orchard::sflbqfdc_done")
                } else if (finish.opt("success") != false && finish.optString("errCode") in setOf("", "0") &&
                    adRightsSuccess(finish) && (finish.isNull("errorMsg") || finish.optString("errorMsg").isBlank())
                ) {
                    Log.orchard("施肥礼包[第${round}次请求已受理，到账未确认]")
                    continue
                } else {
                    Log.error("AntOrchard", "施肥礼包未确认 code=$code msg=${finish.optString("errorMsg")}")
                    TaskExecutionReport.current()?.recordException()
                    TaskBlacklist.addToBlacklist(getName(), giftKey, "施肥礼包")
                }
                break
            }
        }
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        Log.printStackTrace("AntOrchard", "广告肥料异常:", t)
        TaskExecutionReport.current()?.recordException()
    }
}

private fun AntOrchard.runSupportAgriScratchCards() {
    var actionKey: String? = null
    try {
        val index = JSONObject(AntOrchardRpcCall.orchardLazyIndex())
        if (index.optString("resultCode") != "100") {
            Log.error("AntOrchard", "助农活动入口查询失败 raw=$index")
            return
        }
        val periodId = index.optJSONObject("supportAgriInfo")?.optJSONObject("activity")
            ?.optString("periodId").orEmpty()
        if (periodId.isBlank()) return
        var query = JSONObject(AntOrchardRpcCall.querySupportAgriActivity(periodId))
        val attemptedStages = mutableSetOf<String>()
        while (!io.github.aoguai.sesameag.hook.ApplicationHookConstants.isOffline()) {
            if (query.optString("resultCode") != "100") {
                Log.error("AntOrchard", "助农活动查询失败 periodId=$periodId raw=$query")
                return
            }
            val stages = query.optJSONObject("personal")?.optJSONArray("stages")
            if (stages != null) for (i in 0 until stages.length()) {
                val stage = stages.optJSONObject(i) ?: continue
                val stageId = stage.optString("stageId")
                if (!stage.optBoolean("claimable") || stageId.isBlank() || !attemptedStages.add(stageId)) continue
                val rewardKey = "supportAgriReward:$periodId:$stageId"
                if (TaskBlacklist.isTaskInBlacklist(getName(), rewardKey)) continue
                actionKey = rewardKey
                val receipt = JSONObject(AntOrchardRpcCall.claimSupportAgriReward(periodId, stageId))
                if (io.github.aoguai.sesameag.hook.ApplicationHookConstants.isOffline()) return
                // 警告：领奖失败不回查、不重领，独立奖励按原业务身份进入当日名单。
                if (!isOrchardRpcSuccessResponse(receipt)) {
                    Log.error("AntOrchard", "助农成就奖励领取失败 stageId=$stageId raw=$receipt")
                    TaskBlacklist.addToBlacklist(getName(), rewardKey, "助农成就奖励")
                    io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                    actionKey = null
                    continue
                }
                query = JSONObject(AntOrchardRpcCall.querySupportAgriActivity(periodId))
                val refreshedStages = query.optJSONObject("personal")?.optJSONArray("stages")
                val received = query.optString("resultCode") == "100" && refreshedStages != null &&
                    (0 until refreshedStages.length()).any {
                        val current = refreshedStages.optJSONObject(it)
                        current?.optString("stageId") == stageId &&
                            current.optString("unclaimableReason") == "ALREADY_COMPLETED" && !current.optBoolean("claimable")
                    }
                if (received) Log.orchard("助农成就奖励🎖️[$stageId]#回查确认领取")
                else {
                    Log.error("AntOrchard", "助农成就奖励未确认领取 stageId=$stageId receipt=$receipt query=$query")
                    TaskBlacklist.addToBlacklist(getName(), rewardKey, "助农成就奖励")
                    io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                }
                actionKey = null
                if (query.optString("resultCode") != "100") return
            }
            val personal = query.optJSONObject("personal")
            val available = personal?.optInt("availableDrawTimes", -1) ?: -1
            if (available < 0) {
                Log.error("AntOrchard", "助农刮卡缺少服务端库存 raw=$query")
                return
            }
            if (available == 0) return
            val activity = query.optJSONObject("activity")
            val activityId = activity?.optString("drawActivityId").orEmpty()
            val sceneCode = activity?.optString("drawScene").orEmpty()
            if (activityId.isBlank() || sceneCode.isBlank()) {
                Log.error("AntOrchard", "助农刮卡缺少活动参数 raw=$query")
                return
            }
            val drawKey = "supportAgriDraw:$periodId"
            if (TaskBlacklist.isTaskInBlacklist(getName(), drawKey)) return
            actionKey = drawKey
            val times = if (available >= 5) 5 else 1
            val draw = JSONObject(AntOrchardRpcCall.drawSupportAgriCard(activityId, sceneCode, times))
            if (!draw.optBoolean("success")) {
                Log.error("AntOrchard", "助农刮卡失败 periodId=$periodId raw=$draw")
                TaskBlacklist.addToBlacklist(getName(), drawKey, "助农刮卡")
                io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                return
            }
            if (io.github.aoguai.sesameag.hook.ApplicationHookConstants.isOffline()) return
            query = JSONObject(AntOrchardRpcCall.querySupportAgriActivity(periodId))
            val remaining = query.optJSONObject("personal")?.optInt("availableDrawTimes", -1) ?: -1
            if (query.optString("resultCode") != "100" || remaining < 0 || remaining >= available) {
                Log.error("AntOrchard", "助农刮卡后库存未确认减少 before=$available raw=$query")
                TaskBlacklist.addToBlacklist(getName(), drawKey, "助农刮卡")
                io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
                return
            }
            actionKey = null
            Log.orchard("助农刮刮乐🎁[消耗${available - remaining}张，剩余${remaining}张]")
        }
    } catch (t: Throwable) {
        if (t is kotlinx.coroutines.CancellationException || t is InterruptedException) throw t
        if (!io.github.aoguai.sesameag.hook.ApplicationHookConstants.isOffline()) {
            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.ensureCurrent()
            actionKey?.let { TaskBlacklist.addToBlacklist(getName(), it, "助农奖励") }
            io.github.aoguai.sesameag.task.TaskExecutionReport.current()?.recordException()
        }
        Log.printStackTrace("AntOrchard", "助农刮卡处理异常:", t)
    }
}
