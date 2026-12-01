package h.Hchat.hooks.items.hchatextra

import java.nio.ByteBuffer

/** 从原生消息对象构建 MessageDetails。 */
internal object HchatExtraMessageDetailsFactory {
    private const val LV_BUFFER_STRING_MAX_LENGTH = 3072

    fun create(
        message: Any,
        knownType: Int? = null,
        includeContent: Boolean = false,
        tokens: Set<String>
    ): MessageDetails {
        val needsAtUsers = includeContent || tokens.any {
            it == "atUserList" || it == "rawAtUserList" || it == "mentionedUsers"
        }
        val needsContent = includeContent || needsAtUsers || "type" in tokens || "appType" in tokens
        val content = if (needsContent) {
            HchatExtraReflection.readMessageString(message, "getContent", "field_content", "content")
        } else {
            ""
        }
        val talker = if (includeContent || "talker" in tokens) {
            HchatExtraReflection.readMessageString(message, "getTalker", "field_talker", "talker")
        } else {
            ""
        }
        val msgSource = if (needsAtUsers) {
            HchatExtraReflection.readMessageString(message, "getMsgSource", "field_msgSource", "msgSource")
                .ifBlank { readMessageSourceFromLvBuffer(message) }
        } else {
            ""
        }
        val body = if (needsContent) HchatExtraReflection.stripGroupSenderPrefix(content) else ""
        val serverId = if (includeContent || "msgSvrId" in tokens) {
            HchatExtraReflection.parseLong(
                HchatExtraReflection.readMessageValue(message, "getMsgSvrId", "field_msgSvrId", "msgSvrId")
            ) ?: 0L
        } else {
            0L
        }
        val messageId = if ("msgId" in tokens) HchatExtraMessageResolver.messageId(message) else 0L
        val createTime = if ("time" in tokens || "relativeTime" in tokens || "createTime" in tokens) {
            HchatExtraReflection.parseLong(
                HchatExtraReflection.readMessageValue(message, "getCreateTime", "field_createTime", "createTime")
            ) ?: 0L
        } else {
            0L
        }
        return MessageDetails(
            type = knownType ?: HchatExtraMessageResolver.messageType(message),
            id = messageId,
            serverId = serverId,
            talker = talker,
            sender = HchatExtraReflection.senderOf(talker, content),
            content = content,
            body = body,
            msgSource = msgSource,
            atUserList = if (needsAtUsers) HchatExtraMessageLabelFormatter.atUserList(msgSource, content) else "",
            nativeClassName = message.javaClass.simpleName,
            createTime = createTime,
            isSelf = (
                HchatExtraReflection.parseInt(
                    HchatExtraReflection.readMessageValue(message, "isSend", "field_isSend", "isSend")
                ) ?: HchatExtraReflection.parseInt(
                    HchatExtraReflection.readMessageValue(message, "getIsSend", "field_isSend", "isSend")
                ) ?: HchatExtraReflection.readInt(message, "field_isSend", "isSend")
                ) == 1
        )
    }

    private fun readMessageSourceFromLvBuffer(message: Any): String {
        val buffer = HchatExtraReflection.readMessageValue(
            message,
            "getLvBuffer",
            "field_lvbuffer",
            "lvbuffer"
        ) as? ByteArray ?: return ""
        if (buffer.size < 9 || buffer.first() != '{'.code.toByte() || buffer.last() != '}'.code.toByte()) {
            return ""
        }
        return runCatching {
            val bytes = ByteBuffer.wrap(buffer).apply { position(1) }
            val firstLength = readLvBufferLength(bytes) ?: return@runCatching ""
            if (bytes.remaining() < firstLength) return@runCatching ""
            bytes.position(bytes.position() + firstLength)
            if (bytes.remaining() < 4) return@runCatching ""
            bytes.position(bytes.position() + 4)
            val sourceLength = readLvBufferLength(bytes) ?: return@runCatching ""
            if (sourceLength == 0 || bytes.remaining() < sourceLength) return@runCatching ""
            val sourceBytes = ByteArray(sourceLength)
            bytes.get(sourceBytes)
            sourceBytes.toString(Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun readLvBufferLength(buffer: ByteBuffer): Int? {
        if (buffer.remaining() < 2) return null
        val length = buffer.short.toInt() and 0xffff
        return length.takeIf { it <= LV_BUFFER_STRING_MAX_LENGTH }
    }
}
