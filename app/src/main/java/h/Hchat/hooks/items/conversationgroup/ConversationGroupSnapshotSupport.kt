package h.Hchat.hooks.items.conversationgroup

/** 分组会话快照与后代会话 ID 计算。 */
internal object ConversationGroupSnapshotSupport {
    fun snapshot(
        groups: List<ConversationGroup>,
        groupId: String,
        records: Map<String, ConversationGroupRuntime.ConversationRecord>,
        effectiveConversationIds: Map<String, List<String>>
    ): GroupSnapshot {
        val ids = descendantConversationIds(groups, groupId, effectiveConversationIds)
        val groupRecords = ids.mapNotNull(records::get)
        return GroupSnapshot(
            totalConversations = groupRecords.size,
            unreadCount = groupRecords.sumOf { it.unreadCount.coerceAtLeast(0).toLong() }
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt(),
            mutedUnreadCount = groupRecords.sumOf {
                if (it.wechatMuted) it.unreadCount.coerceAtLeast(0).toLong() else 0L
            }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            latest = groupRecords.maxByOrNull { it.conversationTime }
        )
    }

    fun descendantConversationIds(
        groups: List<ConversationGroup>,
        rootId: String,
        effectiveConversationIds: Map<String, List<String>> = emptyMap()
    ): Set<String> {
        val byParent = groups.groupBy { it.parentId }
        val byId = groups.associateBy { it.id }
        val result = linkedSetOf<String>()
        val visited = hashSetOf<String>()
        fun collect(id: String) {
            if (!visited.add(id)) return
            val group = byId[id]
            (effectiveConversationIds[id] ?: group?.conversationIds).orEmpty()
                .forEach { if (it.isNotBlank()) result.add(it) }
            byParent[id].orEmpty().forEach { collect(it.id) }
        }
        collect(rootId)
        return result
    }


}

internal data class GroupSnapshot(
    val totalConversations: Int,
    val unreadCount: Int,
    val mutedUnreadCount: Int,
    val latest: ConversationGroupRuntime.ConversationRecord?
)
