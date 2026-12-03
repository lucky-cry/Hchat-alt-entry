package h.Hchat.hooks.items.hchatextra

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 消息详情标签格式化回归：@列表提取、占位符、默认时间格式与相对时间。 */
class HchatExtraMessageLabelFormatterTest {
    private fun details(
        type: Int = 1,
        id: Long = 11L,
        serverId: Long = 22L,
        talker: String = "talker_a",
        createTime: Long = 0L,
        isSelf: Boolean = true,
        msgSource: String = "",
        atUserList: String = "wxid_a,wxid_b"
    ) = MessageDetails(
        type = type,
        id = id,
        serverId = serverId,
        talker = talker,
        sender = "sender_a",
        content = "content",
        body = "body",
        msgSource = msgSource,
        atUserList = atUserList,
        nativeClassName = "Native",
        createTime = createTime,
        isSelf = isSelf
    )

    private fun localMillis(hour: Int, minute: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun atUserListExtractsCdataAndPlainXml() {
        assertEquals(
            "wxid_a,wxid_b",
            HchatExtraMessageLabelFormatter.atUserList(
                "<msgsource><atuserlist><![CDATA[wxid_a,wxid_b]]></atuserlist></msgsource>",
                ""
            )
        )
        assertEquals(
            "wxid_c",
            HchatExtraMessageLabelFormatter.atUserList(
                "<msgsource><atuserlist>wxid_c</atuserlist></msgsource>",
                ""
            )
        )
        assertEquals("announcement@all", HchatExtraMessageLabelFormatter.atUserList("", "announcement@all"))
        assertEquals("", HchatExtraMessageLabelFormatter.atUserList("", ""))
    }

    @Test
    fun customFormatReplacesKnownTokensAndKeepsUnknown() {
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val formatted = HchatExtraMessageLabelFormatter.format(
            details(),
            "\${talker}|\${direction}|\${typeDec}|\${msgId}|\${msgSvrId}|\${rawAtUserList}|\${unknown}",
            formatter
        )
        assertEquals("talker_a|发出|1|11|22|wxid_a,wxid_b|\${unknown}", formatted)
    }

    @Test
    fun defaultFormatUsesTimeFormatter() {
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val millis = localMillis(9, 30)
        val formatted = HchatExtraMessageLabelFormatter.format(
            details(createTime = millis),
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT,
            formatter
        )
        assertEquals("09:30", formatted)
    }

    @Test
    fun relativeTimeLabels() {
        val zone = ZoneId.systemDefault()
        val todayStart = java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("3天前", HchatExtraMessageLabelFormatter.relativeTime(todayStart - 3L * 24 * 3600 * 1000))
        assertEquals("昨天", HchatExtraMessageLabelFormatter.relativeTime(todayStart - 24L * 3600 * 1000))
        assertEquals("刚刚", HchatExtraMessageLabelFormatter.relativeTime(System.currentTimeMillis() + 60_000L))
        val recent = HchatExtraMessageLabelFormatter.relativeTime(System.currentTimeMillis() - 5L * 60 * 1000)
        assertTrue("最近时间应为分钟/小时/昨天/刚刚: " + recent, recent.endsWith("前") || recent == "刚刚" || recent == "昨天")
    }

    @Test
    fun formatUsesNowWhenCreateTimeMissing() {
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val formatted = HchatExtraMessageLabelFormatter.format(
            details(createTime = 0L),
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT,
            formatter
        )
        assertEquals(LocalDateTime.now().format(formatter), formatted)
    }
}
