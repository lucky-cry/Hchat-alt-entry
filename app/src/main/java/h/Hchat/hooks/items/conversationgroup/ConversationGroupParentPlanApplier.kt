package h.Hchat.hooks.items.conversationgroup

import android.content.SharedPreferences
import h.Hchat.utils.HLog

/** 应用父级归拢计划。 */
internal object ConversationGroupParentPlanApplier {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun apply(
        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,
        prefs: SharedPreferences,
        account: String,
        plan: ConversationGroupParentPolicy.Plan,
        parentUpdateMethod: java.lang.reflect.Method?,
        conversationStorage: Any?
    ): Set<String> {
        check(account == ConversationGroupStore.accountKey()) { "账号已切换，停止分组写入" }
        plan.unresolved.forEach { talker ->
            if (ConversationGroupParentFailureTracker.remember("$account|$talker")) {
                HLog.e("$TAG 缺少可信原始父级，保留当前会话归属: talker=$talker")
            }
        }
        // Recovery information must reach disk before any native parent mutation.
        ConversationGroupParentRestoreStore.save(prefs, account, plan.originalParents, forceWrite = plan.updates.isNotEmpty())
        val successful = linkedSetOf<String>()
        plan.updates.entries.groupBy({ it.value }, { it.key }).forEach { (parent, talkers) ->
            talkers.chunked(200).forEach { chunk ->
                check(account == ConversationGroupStore.accountKey()) { "账号已切换，停止分组写入" }
                if (ConversationGroupParentWriter.update(database, chunk, parent, parentUpdateMethod, conversationStorage)) successful.addAll(chunk)
            }
        }
        val remaining = plan.originalParents - successful.intersect(plan.restoring)
        ConversationGroupParentRestoreStore.save(prefs, account, remaining)
        return successful
    }


}
