package io.github.aoguai.sesameag.task.antMember

import io.github.aoguai.sesameag.hook.ApplicationHookConstants
import io.github.aoguai.sesameag.task.common.TaskFlowExecutionState
import io.github.aoguai.sesameag.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

internal data class AntMemberPointWorkflowPlan(
    val claimTaskAwards: Boolean,
    val claimMemberPoints: Boolean
)

internal fun AntMember.prepareMemberPointWorkflows(
    scope: CoroutineScope,
    deferredTasks: MutableList<Deferred<Unit>>,
    stageAwards: TaskFlowExecutionState,
): AntMemberPointWorkflowPlan {
    val plan = AntMemberPointWorkflowPlan(
        claimTaskAwards = memberTask?.value == true,
        claimMemberPoints = memberSign?.value == true || memberTask?.value == true
    )

    if (memberSign?.value == true) {
        deferredTasks.add(scope.async(Dispatchers.IO) { doMemberSign(stageAwards) })
    }

    if (memberTask?.value == true) {
        deferredTasks.add(scope.async(Dispatchers.IO) { doAllMemberAvailableTaskCompat() })
    }

    if (memberSign?.value == true || memberTask?.value == true) {
        deferredTasks.add(scope.async(Dispatchers.IO) {
            memberFloatingBallQueue.submit { doMemberGameEntrance() }
        })
    }

    if (yebExpGold?.value == true) {
        deferredTasks.add(scope.async(Dispatchers.IO) { handleYebExpGoldTasks() })
    }

    return plan
}

internal suspend fun AntMember.finishMemberPointWorkflows(
    plan: AntMemberPointWorkflowPlan,
    stageAwards: TaskFlowExecutionState,
) {
    if (plan.claimTaskAwards) {
        if (ApplicationHookConstants.isOffline()) {
            Log.member("⏭️ 当前处于离线模式，跳过会员阶段奖励领取")
        } else {
            val confirmedCount = collectMemberTaskProcessAwards(stageAwards)
            if (confirmedCount > 0) {
                Log.member("🎯 会员阶段奖励已领取，共${confirmedCount}项")
            }
        }
    }

    if (plan.claimMemberPoints) {
        if (ApplicationHookConstants.isOffline()) {
            Log.member("⏭️ 当前处于离线模式，跳过统一领取会员积分")
        } else {
            Log.member("🎯 会员流程执行完成，开始统一领取会员积分")
            AntMember.queryPointCert(1, 20)
        }
    }
    if (memberPointExchangeBenefit?.value == true && !ApplicationHookConstants.isOffline()) {
        memberPointExchangeBenefit()
    }
}
