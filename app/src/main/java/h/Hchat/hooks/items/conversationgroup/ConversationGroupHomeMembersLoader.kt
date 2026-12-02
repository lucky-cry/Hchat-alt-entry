package h.Hchat.hooks.items.conversationgroup

import h.Hchat.hooks.api.runtime.WeChatDatabaseApi
import h.Hchat.utils.HLog

/** 原生公众号汇总成员读取。 */
internal object ConversationGroupHomeMembersLoader {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun load(database: WeChatDatabaseApi): Map<String, Set<String>>? {
        val nativeParents = ConversationGroupHomeVisibility.nativeParents.toList()
        return runCatching {
            val cursor = database.rawQuery(
                "SELECT username,parentRef FROM rconversation WHERE parentRef IN (?,?,?)",
                nativeParents.toTypedArray()
            ) ?: throw IllegalStateException("读取原生公众号汇总成员失败")
            try {
                val username = cursor.getColumnIndexOrThrow("username")
                val parent = cursor.getColumnIndexOrThrow("parentRef")
                val result = linkedMapOf<String, MutableSet<String>>()
                while (cursor.moveToNext()) {
                    val talker = cursor.getString(username).orEmpty()
                    val parentRef = cursor.getString(parent).orEmpty()
                    if (talker.isNotBlank() && parentRef in ConversationGroupHomeVisibility.nativeParents) {
                        result.getOrPut(parentRef) { linkedSetOf() }.add(talker)
                    }
                }
                result.mapValues { it.value.toSet() }
            } finally {
                cursor.close()
            }
        }.onFailure {
            HLog.e("$TAG 读取原生公众号汇总成员失败", it)
        }.getOrNull()
    }
}
