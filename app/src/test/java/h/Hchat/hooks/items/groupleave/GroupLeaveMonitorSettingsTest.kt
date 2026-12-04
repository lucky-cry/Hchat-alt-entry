package h.Hchat.hooks.items.groupleave

import org.junit.Assert.assertTrue
import org.junit.Test

/** 默认提示模板必须保留关键占位符，否则渲染后会丢昵称/wxid/邀请人数。 */
class GroupLeaveMonitorSettingsTest {
    @Test
    fun leaveTemplateKeepsCorePlaceholders() {
        val template = GroupLeaveMonitorSettings.DEFAULT_LEAVE_NOTICE_TEXT
        assertTrue(template.contains("%displayName%"))
        assertTrue(template.contains("%userWxid%"))
    }

    @Test
    fun inviteTemplateKeepsCorePlaceholders() {
        val template = GroupLeaveMonitorSettings.DEFAULT_INVITE_NOTICE_TEXT
        assertTrue(template.contains("%inviterName%"))
        assertTrue(template.contains("%inviteeName%"))
        assertTrue(template.contains("%inviteCount%"))
    }

    @Test
    fun replyDefaultTemplateHasExpectedTokens() {
        val template = GroupLeaveMonitorSettings.DEFAULT_LEFT_TEXT
        assertTrue(template.contains("%time%"))
        assertTrue(template.contains("%groupName%"))
        assertTrue(template.contains("%userWxid%"))
    }
}
