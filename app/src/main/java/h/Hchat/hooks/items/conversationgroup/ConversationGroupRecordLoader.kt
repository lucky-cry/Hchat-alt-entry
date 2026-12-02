package h.Hchat.hooks.items.conversationgroup

import h.Hchat.hooks.api.core.WeChatApis

/** 分组会话行读取。 */
internal object ConversationGroupRecordLoader {
    fun loadRecords(ids: Collection<String>): Map<String, ConversationGroupRuntime.ConversationRecord> {
        if (ids.isEmpty()) return emptyMap()
        val database = WeChatApis.database() ?: throw IllegalStateException("消息数据库不可用，保留现有归属")
        val conversationApi = WeChatApis.conversations()
        val result = linkedMapOf<String, ConversationGroupRuntime.ConversationRecord>()
        ids.filter { it.isNotBlank() }.distinct().chunked(400).forEach { chunk ->
            val placeholders = List(chunk.size) { "?" }.joinToString(",")
            val cursor = database.rawQuery(
                "SELECT username,unReadCount,unReadMuteCount,status,isSend,conversationTime,content,msgType,flag,digest,digestUser " +
                    "FROM rconversation WHERE username IN ($placeholders)",
                chunk.toTypedArray()
            ) ?: throw IllegalStateException("读取分组会话失败，保留现有归属")
            try {
                while (cursor.moveToNext()) {
                    val row = cursor.columnNames.mapIndexedNotNull { index, column ->
                        ConversationGroupRowSupport.cursorValue(cursor, index)?.let { column to it }
                    }.toMap()
                    val username = ConversationGroupUtils.value(row, "username")
                    if (username.isBlank()) continue
                    val unreadCount = ConversationGroupUtils.intValue(row, "unReadCount").coerceAtLeast(0)
                    val unreadMuteCount = ConversationGroupUtils.intValue(row, "unReadMuteCount").coerceAtLeast(0)
                    val totalUnreadCount = maxOf(unreadCount, unreadMuteCount)
                    val wechatMuted = if (totalUnreadCount > 0) {
                        runCatching { conversationApi?.getWechatDoNotDisturbState(username) }
                            .getOrNull() ?: (unreadMuteCount > 0)
                    } else {
                        false
                    }
                    val record = ConversationGroupRuntime.ConversationRecord(
                        username = username,
                        unreadCount = totalUnreadCount,
                        wechatMuted = wechatMuted,
                        status = ConversationGroupUtils.intValue(row, "status"),
                        isSend = ConversationGroupUtils.intValue(row, "isSend"),
                        conversationTime = ConversationGroupUtils.longValue(row, "conversationTime"),
                        content = ConversationGroupUtils.value(row, "content"),
                        messageType = ConversationGroupUtils.intValue(row, "msgType"),
                        flag = ConversationGroupUtils.longValue(row, "flag"),
                        digest = ConversationGroupUtils.value(row, "digest"),
                        digestUser = ConversationGroupUtils.value(row, "digestUser")
                    )
                    result[record.username] = record
                }
            } finally {
                cursor.close()
            }
        }
        return result
    }


}
