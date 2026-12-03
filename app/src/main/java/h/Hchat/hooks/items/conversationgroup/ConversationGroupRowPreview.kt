package h.Hchat.hooks.items.conversationgroup

import h.Hchat.hooks.api.contact.WeChatContactApi

/** 分组页/首页分组行摘要生成：优先按 content 解析，解析退化时回退到微信原生 digest。 */
internal object ConversationGroupRowPreview {
    fun preview(
        content: String,
        msgType: Int,
        nativeDigest: String,
        digestUser: String,
        chatId: String,
        contacts: WeChatContactApi?
    ): String {
        val formatted = formatContent(content, msgType, chatId, contacts)
        val generic = formatted.isBlank() || formatted == "会话" || formatted == "群聊" || formatted == "[消息]"
        if (!generic) return formatted
        val digest = nativeDigest.trim()
        if (digest.isBlank()) return formatted
        if (chatId.endsWith("@chatroom") && digestUser.isNotBlank()) {
            val sender = resolveSenderName(chatId, digestUser, contacts).ifBlank { digestUser }
            return if (digest.startsWith(sender)) digest else sender + ": " + digest
        }
        return digest
    }

    fun formatContent(
        raw: String,
        msgType: Int,
        chatId: String,
        contacts: WeChatContactApi?
    ): String {
        if (raw.isBlank()) return if (chatId.endsWith("@chatroom")) "群聊" else "会话"
        var text = raw.trim()
        var senderId: String? = null
        // 群聊 rconversation.content 常见格式为“发送者: 内容”，发送者可能是中文备注。
        Regex("^([^:\\n]{1,80}):\\s*", RegexOption.DOT_MATCHES_ALL)
            .find(text)
            ?.let { match ->
                senderId = match.groupValues.getOrNull(1)?.trim()
                text = text.substring(match.range.last + 1)
            }
        // 非文本消息不能直接展示 rconversation 的内部编码（例如语音的 8560:0）。
        val typeLabel = when (msgType) {
            3 -> "[图片]"
            34 -> "[语音]"
            43, 62 -> "[视频]"
            47 -> "[动画表情]"
            48 -> "[位置]"
            49 -> null
            10000 -> null
            1 -> null
            in 1..10000 -> "[消息]"
            else -> null
        }
        if (typeLabel != null) {
            text = typeLabel
        } else if (text.contains("<msg") || text.contains("<content")) {
            val content = Regex("<content>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
                .find(text)?.groupValues?.getOrNull(1)
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                .find(text)?.groupValues?.getOrNull(1)
            text = content ?: title ?: ""
        }
        text = text
            .replace(Regex("<[^>]+>"), " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isBlank()) text = "[消息]"
        val sender = senderId
        if (sender.isNullOrBlank()) return text
        val senderName = resolveSenderName(chatId, sender, contacts).ifBlank { sender }
        return senderName + ": " + text
    }

    private fun resolveSenderName(chatId: String, sender: String, contacts: WeChatContactApi?): String {
        return runCatching {
            if (chatId.endsWith("@chatroom")) {
                contacts?.getGroupMemberDisplayName(chatId, sender)
                    ?.takeIf { it.isNotBlank() && it != sender }
            } else null
        }.getOrNull()
            ?: runCatching { contacts?.getDisplayName(sender) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
            ?: sender
    }
}
