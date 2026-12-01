package h.Hchat.hooks.items.hchatextra

import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.model.WeChatMessage
import h.Hchat.hooks.api.model.WeChatMessageTypes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 消息详情标签文案、相对时间、@ 列表等纯格式化逻辑。 */
internal object HchatExtraMessageLabelFormatter {
    private val AT_USER_LIST_PATTERN = Regex(
        "<atuserlist><!\\[CDATA\\[(.*?)]]></atuserlist>|<atuserlist>(.*?)</atuserlist>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun format(
        details: MessageDetails,
        format: String,
        timeFormatter: DateTimeFormatter
    ): String {
        val createTime = details.createTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        var formattedTime: String? = null
        fun formatTime(): String {
            return formattedTime ?: LocalDateTime
                .ofInstant(Instant.ofEpochMilli(createTime), ZoneId.systemDefault())
                .format(timeFormatter)
                .also { formattedTime = it }
        }
        if (format == HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT) return formatTime()
        return replaceTokens(format) { name ->
            when (name) {
                "time" -> formatTime()
                "relativeTime" -> relativeTime(createTime)
                "type" -> MessageTypeLabels.label(details.type, details.content, details.body)
                "appType" -> MessageTypeLabels.subtype(details.type, details.content, details.body)?.toString().orEmpty()
                "baseType" -> WeChatMessageTypes.normalize(details.type).toString()
                "direction" -> if (details.isSelf) "发出" else "收到"
                "talker" -> details.talker
                "createTime" -> details.createTime.takeIf { it > 0L }?.toString().orEmpty()
                "typeDec" -> details.type.toString()
                "typeHex" -> "0x" + Integer.toUnsignedString(details.type, 16)
                "msgId" -> details.id.toString()
                "msgSvrId" -> details.serverId.toString()
                "atUserList" -> semanticAtUserList(details)
                "rawAtUserList" -> details.atUserList
                "mentionedUsers" -> mentionedUsersLabel(details)
                else -> null
            }
        }
    }

    fun relativeTime(createTime: Long): String {
        val zone = ZoneId.systemDefault()
        val days = LocalDate.now(zone).toEpochDay() -
            Instant.ofEpochMilli(createTime).atZone(zone).toLocalDate().toEpochDay()
        if (days > 1L) return "${days}天前"
        if (days == 1L) return "昨天"
        val diff = System.currentTimeMillis() - createTime
        if (diff <= 0L) return "刚刚"
        val minutes = diff / 60000L
        val hours = diff / 3600000L
        return when {
            minutes < 1L -> "刚刚"
            hours < 1L -> "${minutes}分钟前"
            else -> "${hours.coerceAtLeast(1L)}小时前"
        }
    }

    fun mentionedUsersLabel(details: MessageDetails): String {
        return when (atMentionType(details)) {
            WeChatMessage.AtMentionType.AT_ALL -> "@所有人"
            WeChatMessage.AtMentionType.ANNOUNCEMENT_ALL -> "群公告"
            WeChatMessage.AtMentionType.AT_ME -> "@我"
            WeChatMessage.AtMentionType.OTHERS -> "@${parseAtUserIds(details.atUserList).size}人"
            WeChatMessage.AtMentionType.NONE -> ""
        }
    }

    fun semanticAtUserList(details: MessageDetails): String {
        return when (atMentionType(details)) {
            WeChatMessage.AtMentionType.AT_ALL -> "@所有人"
            WeChatMessage.AtMentionType.ANNOUNCEMENT_ALL -> "群公告全体"
            else -> details.atUserList
        }
    }

    fun mentionTargets(details: MessageDetails): List<String> {
        return when (atMentionType(details)) {
            WeChatMessage.AtMentionType.AT_ALL -> listOf("@所有人（全体群成员）")
            WeChatMessage.AtMentionType.ANNOUNCEMENT_ALL -> listOf("群公告全体")
            else -> parseAtUserIds(details.atUserList)
                .filterNot { it == "announcement@all" || it == "notify@all" }
        }
    }

    fun atUserList(msgSource: String, content: String): String {
        val source = msgSource.ifBlank { content }
        val fromXml = AT_USER_LIST_PATTERN
            .find(source)
            ?.let { match -> match.groupValues.getOrNull(1).orEmpty().ifBlank { match.groupValues.getOrNull(2).orEmpty() } }
            ?.trim()
            .orEmpty()
        if (fromXml.isNotBlank()) return fromXml
        WeChatMessage.msgSourceValue(source, ".msgsource.atuserlist").takeIf { it.isNotBlank() }?.let { return it }
        WeChatMessage.msgSourceValue(source, "atuserlist").takeIf { it.isNotBlank() }?.let { return it }
        return when {
            source.contains("announcement@all") -> "announcement@all"
            source.contains("notify@all") -> "notify@all"
            else -> ""
        }
    }

    private fun atMentionType(details: MessageDetails): WeChatMessage.AtMentionType {
        return WeChatMessage.classifyAtMention(
            details.msgSource,
            details.body,
            WeChatApis.account()?.selfWxId().orEmpty()
        )
    }

    private fun parseAtUserIds(atUserList: String): List<String> {
        return atUserList.split(',', ';', '|', ' ')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    private fun replaceTokens(source: String, valueFor: (String) -> String?): String {
        return MessageDetailsConfigStore.tokenPattern.replace(source) { match ->
            val name = match.groups[1]?.value ?: match.groups[2]?.value.orEmpty()
            valueFor(name) ?: match.value
        }
    }
}
