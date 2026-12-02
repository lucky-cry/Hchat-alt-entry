package h.Hchat.hooks.items.conversationgroup

import android.content.ContentValues
import h.Hchat.hooks.api.runtime.WeChatDatabaseApi

/** 虚拟分组行写入。 */
internal object ConversationGroupRowWriter {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun upsertRow(
        database: WeChatDatabaseApi,
        table: String,
        talker: String,
        values: ContentValues
    ): UpsertResult {
        val columns = values.keySet().toList()
        val existing = queryRow(database, table, talker, columns)
        if (existing != null && ConversationGroupRowSupport.rowMatches(existing, values)) {
            return UpsertResult(success = true, changed = false)
        }
        val success = if (existing != null) {
            database.update(table, values, "username=?", arrayOf(talker)) > 0 ||
                queryRow(database, table, talker, columns)?.let { ConversationGroupRowSupport.rowMatches(it, values) } == true
        } else {
            database.insert(table, "username", values) >= 0L ||
                queryRow(database, table, talker, columns)?.let { ConversationGroupRowSupport.rowMatches(it, values) } == true
        }
        if (!success) h.Hchat.utils.HLog.e("$TAG 写入虚拟分组入口失败: table=$table talker=$talker")
        return UpsertResult(success = success, changed = success)
    }

    private fun queryRow(
        database: WeChatDatabaseApi,
        table: String,
        talker: String,
        columns: List<String>
    ): Map<String, Any>? {
        if (columns.isEmpty()) return null
        return database.query(
            "SELECT ${columns.joinToString(",")} FROM $table WHERE username=? LIMIT 1",
            arrayOf(talker)
        ).firstOrNull()
    }
}

internal data class UpsertResult(
    val success: Boolean,
    val changed: Boolean
)
