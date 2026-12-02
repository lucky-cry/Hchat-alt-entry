package h.Hchat.hooks.items.conversationgroup

import android.content.Context
import android.database.Cursor
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.utils.HLog

/** 首页公众号分组投影。 */
internal object ConversationGroupOfficialProjectionSupport {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun filter(context: Context, cursor: Cursor, snapshot: ConversationGroupRuntime.EffectiveConversationSnapshot?, virtualTalkerOf: (String) -> String): Cursor {
        if (ConversationGroupHomeProjection.hasTabFilterInQuery()) return cursor
        val active = snapshot ?: return cursor
        return runCatching {
            ConversationGroupOfficialCursor.filter(cursor, active.hiddenHomeIds)
        }.onFailure { HLog.e("$TAG 过滤首页公众号分组投影失败", it) }.getOrDefault(cursor)
    }

    fun merge(
        context: Context,
        parentTalker: String,
        cursor: Cursor,
        excluded: Set<String>,
        limit: Int,
        snapshot: ConversationGroupRuntime.EffectiveConversationSnapshot?,
        virtualTalkerOf: (String) -> String
    ): Cursor {
        val active = snapshot ?: return cursor
        val group = active.groups.firstOrNull { virtualTalkerOf(it.id) == parentTalker } ?: return cursor
        val ids = active.conversationIds[group.id].orEmpty()
            .filter { it in active.projectedOfficialIds && it !in excluded }
        if (ids.isEmpty()) return cursor
        val database = WeChatApis.database() ?: return cursor
        val extras = arrayListOf<Cursor>()
        return try {
            ids.distinct().chunked(400).forEach { chunk ->
                val placeholders = List(chunk.size) { "?" }.joinToString(",")
                extras += database.rawQuery(
                    "SELECT * FROM rconversation WHERE username IN ($placeholders) " +
                        "ORDER BY flag DESC, conversationTime DESC",
                    chunk.toTypedArray()
                ) ?: throw IllegalStateException("读取分组公众号会话失败")
            }
            if (active.account != ConversationGroupStore.accountKey()) {
                throw IllegalStateException("查询公众号期间账号已切换")
            }
            ConversationGroupOfficialCursor.merge(cursor, extras, limit)
        } catch (error: Throwable) {
            extras.forEach { runCatching { it.close() } }
            HLog.e("$TAG 补入分组公众号会话失败", error)
            cursor
        }
    }


}
