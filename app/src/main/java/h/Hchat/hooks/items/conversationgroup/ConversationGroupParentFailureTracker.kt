package h.Hchat.hooks.items.conversationgroup

/** 父级恢复失败历史，避免重复写日志。 */
internal object ConversationGroupParentFailureTracker {
    private const val HISTORY_MAX = 4096
    private const val HISTORY_TTL_MS = 24 * 60 * 60 * 1000L
    private val failures = LinkedHashMap<String, Long>(128, 0.75f, true)

    fun remember(key: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(failures) {
            val previous = failures[key]
            if (previous != null && now - previous < HISTORY_TTL_MS) return false
            failures.remove(key)
            failures[key] = now
            while (failures.size > HISTORY_MAX) {
                failures.entries.iterator().let { iterator ->
                    if (iterator.hasNext()) {
                        iterator.next()
                        iterator.remove()
                    }
                }
            }
            return true
        }
    }

    fun clear() {
        synchronized(failures) { failures.clear() }
    }
}
