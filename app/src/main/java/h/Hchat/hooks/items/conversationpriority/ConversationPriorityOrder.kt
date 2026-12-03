package h.Hchat.hooks.items.conversationpriority

/**
 * 会话排序覆盖规则：置顶优先，其次按用户设置的优先级降序。
 * 返回 null 表示不覆盖微信原生比较结果。
 */
internal object ConversationPriorityOrder {
    fun compare(
        currentPinned: Boolean,
        otherPinned: Boolean,
        currentPriority: Int,
        otherPriority: Int
    ): Int? {
        if (currentPinned != otherPinned) return if (currentPinned) -1 else 1
        if (currentPriority != otherPriority) return otherPriority.compareTo(currentPriority)
        return null
    }
}
