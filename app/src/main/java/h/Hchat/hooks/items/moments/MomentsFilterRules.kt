package h.Hchat.hooks.items.moments

import java.util.Locale

/** 朋友圈过滤的纯判定：关键词命中与作者过滤（黑名单/仅看模式 + 自己例外）。 */
internal object MomentsFilterRules {
    fun keywordMatches(text: String, keywords: Set<String>): Boolean {
        if (text.isBlank() || keywords.isEmpty()) return false
        return keywords.any { text.contains(it, ignoreCase = true) }
    }

    fun hidesAuthor(author: String, selfWxId: String, targets: Set<String>, mode: Int): Boolean {
        if (author.isBlank() || targets.isEmpty()) return false
        val hiddenByList = when (mode) {
            MomentsContactFilterSettings.MODE_INCLUDE_ONLY -> author !in targets
            else -> author in targets
        }
        if (selfWxId.isBlank()) return hiddenByList
        return hiddenByList && author != selfWxId
    }
}
