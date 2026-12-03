package h.Hchat.hooks.items.conversationgroup

import h.Hchat.hooks.api.core.WeChatApis

/** 清理不再需要的虚拟会话行。 */
internal object ConversationGroupVirtualRowsCleaner {
    fun cleanup(
        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,
        desiredTalkers: Set<String>,
        removeAvatarSource: (String) -> Unit
    ) {
        val existing = linkedSetOf<String>()
        listOf("rconversation", "rcontact", "img_flag").forEach { table ->
            database.query(
                "SELECT username FROM $table WHERE username LIKE ?",
                arrayOf("wxid_hchat_group_%")
            ).forEach { row ->
                ConversationGroupUtils.value(row, "username")
                    .takeIf(ConversationGroupRuntime::isVirtualTalker)
                    ?.let(existing::add)
            }
        }
        val obsolete = existing - desiredTalkers
        if (existing.isNotEmpty() || obsolete.isNotEmpty()) {
            h.Hchat.utils.HLog.d(
                "[Hchat:ConversationGroup] 虚拟行清理: existing=" + existing.size + " removed=" + obsolete.size
            )
        }
        obsolete.forEach { talker ->
            removeAvatarSource(talker)
            runCatching { WeChatApis.conversations()?.deleteConversation(talker) }
            database.delete("rconversation", "username=?", arrayOf(talker))
            database.delete("rcontact", "username=?", arrayOf(talker))
            database.delete("img_flag", "username=?", arrayOf(talker))
        }
    }
}
