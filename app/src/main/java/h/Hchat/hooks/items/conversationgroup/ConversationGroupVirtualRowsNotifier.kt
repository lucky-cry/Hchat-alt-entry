package h.Hchat.hooks.items.conversationgroup

import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector

/** 通知微信原生虚拟分组行刷新。 */
internal object ConversationGroupVirtualRowsNotifier {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun notify(
        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,
        groups: List<Pair<ConversationGroup, GroupSnapshot>>,
        parentUpdateMethod: java.lang.reflect.Method?,
        conversationStorage: Any?,
        virtualTalkerOf: (String) -> String
    ) {
        if (groups.isEmpty()) return
        val method = parentUpdateMethod ?: return
        val receiver = conversationStorage?.takeIf(method.declaringClass::isInstance)
            ?: database.storageObjectForMethod(method)
            ?: return
        groups.groupBy { (group, _) -> group.parentId?.let(virtualTalkerOf).orEmpty() }
            .forEach { (parentRef, states) ->
                states.map { (group, _) -> virtualTalkerOf(group.id) }
                    .chunked(200)
                    .forEach { talkers ->
                        runCatching {
                            val usernames = talkers.toTypedArray()
                            if (method.parameterTypes.size == 2) {
                                KavaReflector.invokeOrThrow(method, receiver, usernames, parentRef)
                            } else {
                                KavaReflector.invokeOrThrow(
                                    method,
                                    receiver,
                                    usernames,
                                    parentRef,
                                    true,
                                    parentRef.isNotBlank()
                                )
                            }
                        }.onFailure {
                            HLog.e(
                                "$TAG 通知虚拟分组会话刷新失败: count=${talkers.size} " +
                                    "parent=$parentRef ${it.message}",
                                it
                            )
                        }
                    }
            }
    }


}
