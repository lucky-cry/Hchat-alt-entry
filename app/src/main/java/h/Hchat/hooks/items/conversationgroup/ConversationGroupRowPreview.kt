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
        val body = formatted.substringAfterLast(": ")
        val generic = formatted.isBlank() || body == "会话" || body == "群聊" || body == "[消息]"
        if (!generic) return formatted
        val group = chatId.endsWith("@chatroom")
        val sender = if (group && digestUser.isNotBlank()) {
            resolveSenderName(chatId, digestUser, contacts).ifBlank { digestUser }
        } else ""
        val digest = nativeDigest.trim().let { raw ->
            if (raw.isBlank()) {
                ""
            } else if (raw.contains('%') && sender.isNotBlank()) {
                raw.replace("%1\$s", sender).replace("%s", sender)
            } else {
                raw
            }
        }
        val resolved = digest.ifBlank { inferTypeLabel(content, msgType) ?: formatted.substringAfterLast(": ") }
        return if (group && sender.isNotBlank() && !resolved.startsWith(sender)) sender + ": " + resolved else resolved
    }

    private fun inferTypeLabel(content: String, msgType: Int): String? {
        return when {
            msgType == 3 || content.contains("<img", ignoreCase = true) -> "[图片]"
            msgType == 34 || content.contains("<voicemsg", ignoreCase = true) -> "[语音]"
            msgType == 43 || msgType == 62 || content.contains("<videomsg", ignoreCase = true) -> "[视频]"
            msgType == 47 || content.contains("<emoji", ignoreCase = true) -> "[动画表情]"
            msgType == 48 || content.contains("<location", ignoreCase = true) -> "[位置]"
            else -> null
        }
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
