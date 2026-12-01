package h.Hchat.hooks.items.script.agent

/**
 * 合并兼容 OpenAI 接口的两种流格式：增量片段和截至当前的完整内容。
 */
object ScriptPluginAgentTextMerge {
    fun appendStream(current: String, incoming: String): String {
        if (incoming.isEmpty()) return current
        if (current.isEmpty()) return incoming
        if (incoming == current) return current
        if (incoming.startsWith(current)) return incoming
        if (current.startsWith(incoming)) return current
        return current + incoming
    }

    fun mergeReply(current: String, incoming: String): String {
        return appendStream(current, incoming)
    }

    fun appendOnlyDelta(published: String, cumulative: String): String {
        if (cumulative.isEmpty() || cumulative == published || published.startsWith(cumulative)) return ""
        if (published.isEmpty()) return cumulative
        if (cumulative.startsWith(published)) return cumulative.substring(published.length)
        val merged = appendStream(published, cumulative)
        return merged.removePrefix(published)
    }

    fun isStreamRevision(current: String, incoming: String): Boolean {
        if (current.isBlank() || incoming.isBlank()) return false
        if (incoming.startsWith(current) || current.startsWith(incoming)) return false
        return incoming.length >= maxOf(32, current.length / 2)
    }

    fun mergeCumulativeText(current: String, incoming: String): String {
        if (incoming.isBlank()) return current
        if (current.isBlank() || incoming == current) return if (current.isBlank()) incoming else current
        if (incoming.startsWith(current) || current.startsWith(incoming)) {
            return if (incoming.length >= current.length) incoming else current
        }
        if (isStreamRevision(current, incoming)) return incoming
        return appendStream(current, incoming)
    }
}
