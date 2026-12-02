package h.Hchat.hooks.items.conversationgroup

import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector

/** 原生会话归拢写入。 */
internal object ConversationGroupParentWriter {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun update(
        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,
        talkers: List<String>,
        parentRef: String,
        parentUpdateMethod: java.lang.reflect.Method?,
        conversationStorage: Any?
    ): Boolean {
        if (talkers.isEmpty()) return true
        val method = parentUpdateMethod ?: return false
        val receiver = conversationStorage?.takeIf(method.declaringClass::isInstance)
            ?: database.storageObjectForMethod(method)
        if (receiver == null) return false
        return runCatching {
            val usernames = talkers.toTypedArray()
            if (method.parameterTypes.size == 2) {
                KavaReflector.invokeOrThrow(method, receiver, usernames, parentRef)
            } else {
                KavaReflector.invokeOrThrow(method, receiver, usernames, parentRef, true, true)
            }
            val placeholders = List(talkers.size) { "?" }.joinToString(",")
            val args = (talkers + parentRef).toTypedArray()
            val matched = database.queryFirstString(
                "SELECT COUNT(*) AS matched FROM rconversation " +
                    "WHERE username IN ($placeholders) AND IFNULL(parentRef,'')=?",
                args,
                "matched"
            ).toIntOrNull() ?: 0
            if (matched != talkers.size) {
                throw IllegalStateException("数据库仅更新 $matched/${talkers.size} 条会话")
            }
            true
        }.onFailure {
            HLog.e("$TAG 调用微信原生会话归拢失败: count=${talkers.size} ${it.message}", it)
        }.getOrDefault(false)
    }


}
