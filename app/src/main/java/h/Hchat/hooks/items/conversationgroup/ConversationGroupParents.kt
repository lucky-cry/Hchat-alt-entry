package h.Hchat.hooks.items.conversationgroup

import h.Hchat.hooks.api.runtime.WeChatDatabaseApi

/** 分组会话父级读取。 */
internal data class ConversationParents(
    val parents: Map<String, String>,
    val verifyFlags: Map<String, Int>
) {
    fun officialIds(originals: Map<String, String>): Set<String> = parents.keys.filterTo(linkedSetOf()) { talker ->
        ConversationGroupParentPolicy.isOfficial(talker, verifyFlags[talker] ?: 0, parents[talker]) ||
            ConversationGroupParentPolicy.isOfficial(talker, 0, originals[talker])
    }
}

internal object ConversationGroupParentsLoader {
    fun load(
        database: WeChatDatabaseApi,
        assignedTalkers: Set<String>,
        isVirtual: (String?) -> Boolean
    ): ConversationParents {
        val parents = linkedMapOf<String, String>()
        val verifyFlags = linkedMapOf<String, Int>()
        fun read(where: String, args: Array<String>) {
            val cursor = database.rawQuery(
                "SELECT c.username,c.parentRef,r.verifyFlag FROM rconversation c " +
                    "LEFT JOIN rcontact r ON r.username=c.username WHERE $where",
                args
            ) ?: throw IllegalStateException("读取真实会话父级失败，停止分组写入")
            try {
                val username = cursor.getColumnIndexOrThrow("username")
                val parent = cursor.getColumnIndexOrThrow("parentRef")
                val verified = cursor.getColumnIndexOrThrow("verifyFlag")
                while (cursor.moveToNext()) {
                    val talker = cursor.getString(username).orEmpty()
                    if (talker.isBlank() || isVirtual(talker)) continue
                    parents[talker] = cursor.getString(parent).orEmpty()
                    verifyFlags[talker] = if (cursor.isNull(verified)) 0 else cursor.getInt(verified)
                }
            } finally {
                cursor.close()
            }
        }
        read("c.parentRef LIKE ? OR c.parentRef LIKE ?", arrayOf("hchat_conv_group:%", "wxid_hchat_group_%"))
        assignedTalkers.chunked(400).forEach { ids ->
            read("c.username IN (${List(ids.size) { "?" }.joinToString(",")})", ids.toTypedArray())
        }
        return ConversationParents(parents, verifyFlags)
    }
}
