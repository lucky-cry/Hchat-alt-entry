package h.Hchat.hooks.items.conversationgroup

import android.content.SharedPreferences
import org.json.JSONObject

/** 原始 parentRef 持久化。 */
internal object ConversationGroupParentRestoreStore {
    private const val KEY_ORIGINAL_PARENT_REFS = "original_parent_refs"

    fun load(
        prefs: SharedPreferences,
        account: String
    ): Map<String, String> {
        val root = JSONObject(prefs.getString(KEY_ORIGINAL_PARENT_REFS, "{}").orEmpty().ifBlank { "{}" })
        if (!root.has(account)) return emptyMap()
        val accountObject = root.getJSONObject(account)
        return buildMap {
            val keys = accountObject.keys()
            while (keys.hasNext()) {
                val talker = keys.next()
                val parent = accountObject.get(talker)
                require(parent is String) { "原始会话父级格式异常: account=$account talker=$talker" }
                if (talker.isNotBlank()) put(talker, parent)
            }
        }
    }

    fun save(
        prefs: SharedPreferences,
        account: String,
        values: Map<String, String>,
        forceWrite: Boolean = false
    ) {
        val root = JSONObject(prefs.getString(KEY_ORIGINAL_PARENT_REFS, "{}").orEmpty().ifBlank { "{}" })
        if (values.isEmpty()) {
            root.remove(account)
        } else {
            val accountObject = JSONObject()
            values.forEach { (talker, parentRef) -> accountObject.put(talker, parentRef) }
            root.put(account, accountObject)
        }
        val updated = root.toString()
        if (!forceWrite && updated == prefs.getString(KEY_ORIGINAL_PARENT_REFS, "{}")) return
        check(prefs.edit().putString(KEY_ORIGINAL_PARENT_REFS, updated).commit()) {
            "保存原始 parentRef 失败: account=$account"
        }
    }


}
