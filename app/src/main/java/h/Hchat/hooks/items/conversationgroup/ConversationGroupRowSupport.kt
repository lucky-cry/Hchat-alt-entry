package h.Hchat.hooks.items.conversationgroup

import android.content.ContentValues
import android.database.Cursor
import h.Hchat.hooks.api.core.WeChatApis

/** 会话分组数据库行/摘要辅助。 */
internal object ConversationGroupRowSupport {
fun cursorValue(cursor: Cursor, column: Int): Any? {
    return when (cursor.getType(column)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(column)
        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(column)
        Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(column)
        else -> cursor.getString(column)
    }
}

/**
 * 分组虚拟行的首页排序标记。
 *
 * 实测微信普通会话的 flag 也是 "TOP 位 + 最新会话时间(ms)"，不是 0；
 * 非置顶分组写 0 会被 flag DESC 排到所有普通会话之后。因此置顶/非置顶都使用
 * 同一个 TOP 位 + 时间格式，交给微信按时间与普通会话混排；置顶分组另外依赖
 * 模块自己的分组配置展示，不再靠伪造 flag 区分。
 */
fun virtualRowFlag(pinned: Boolean, conversationTime: Long): Long {
    val top = 1L shl 62
    return top + conversationTime.coerceAtLeast(0L)
}

fun aggregateDigest(record: ConversationGroupRuntime.ConversationRecord): String {
    val raw = record.digest.ifBlank {
        when (record.messageType) {
            1, 10000 -> record.content
            3 -> "[图片]"
            34 -> "[语音]"
            43, 62 -> "[视频]"
            47 -> "[动画表情]"
            48 -> "[位置]"
            else -> "[消息]"
        }
    }
    val resolved = if (record.digestUser.isBlank() || !raw.contains('%')) {
        raw
    } else {
        val sender = runCatching {
            WeChatApis.contact().contacts()?.getContact(record.digestUser)?.displayName()
        }.getOrNull().orEmpty().ifBlank { record.digestUser }
        runCatching { String.format(raw, sender) }.getOrElse {
            raw.replace("%1\$s", sender).replace("%s", sender)
        }
    }
    val body = resolved.trim().ifBlank { "[消息]" }.replace("%", "%%")
    return "%s: $body"
}

fun rowMatches(row: Map<String, Any>, values: ContentValues): Boolean {
    return values.keySet().all { key -> databaseValueEquals(row[key], values.get(key)) }
}

    fun databaseValueEquals(actual: Any?, expected: Any?): Boolean {
        if (actual is ByteArray && expected is ByteArray) return actual.contentEquals(expected)
        if (actual is Number && expected is Number) {
            val floatingPoint = actual is Float || actual is Double ||
                expected is Float || expected is Double
            return if (floatingPoint) actual.toDouble() == expected.toDouble()
            else actual.toLong() == expected.toLong()
        }
        return actual == expected
    }
}
