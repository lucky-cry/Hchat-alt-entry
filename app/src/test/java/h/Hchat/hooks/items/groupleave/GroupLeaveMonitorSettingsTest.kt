package h.Hchat.hooks.items.groupleave

import org.junit.Assert.assertEquals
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
    fun normalizeHelpersFallBackToDefaults() {
        assertEquals(GroupLeaveMonitorSettings.PROMPT_CARD, GroupLeaveMonitorSettings.normalizePromptType(GroupLeaveMonitorSettings.PROMPT_CARD))
        assertEquals(GroupLeaveMonitorSettings.DEFAULT_PROMPT_TYPE, GroupLeaveMonitorSettings.normalizePromptType("bogus"))
        assertEquals(GroupLeaveMonitorSettings.BOTH_CARD_FIRST, GroupLeaveMonitorSettings.normalizeBothOrder(GroupLeaveMonitorSettings.BOTH_CARD_FIRST))
        assertEquals(GroupLeaveMonitorSettings.DEFAULT_BOTH_ORDER, GroupLeaveMonitorSettings.normalizeBothOrder("bogus"))
        assertEquals(GroupLeaveMonitorSettings.MODE_CUSTOM, GroupLeaveMonitorSettings.normalizeMediaMode(GroupLeaveMonitorSettings.MODE_CUSTOM))
        assertEquals(GroupLeaveMonitorSettings.MODE_GLOBAL, GroupLeaveMonitorSettings.normalizeMediaMode("bogus"))
        assertEquals(GroupLeaveMonitorSettings.MEDIA_AFTER, GroupLeaveMonitorSettings.normalizeMediaOrder(GroupLeaveMonitorSettings.MEDIA_AFTER))
        assertEquals(GroupLeaveMonitorSettings.DEFAULT_MEDIA_ORDER, GroupLeaveMonitorSettings.normalizeMediaOrder("bogus"))
        assertEquals(GroupLeaveMonitorSettings.MODE_CUSTOM, GroupLeaveMonitorSettings.normalizeMode(GroupLeaveMonitorSettings.MODE_CUSTOM))
        assertEquals(GroupLeaveMonitorSettings.MODE_GLOBAL, GroupLeaveMonitorSettings.normalizeMode("bogus"))
    }

    @Test
    fun replyDefaultTemplateHasExpectedTokens() {
        val template = GroupLeaveMonitorSettings.DEFAULT_LEFT_TEXT
        assertTrue(template.contains("%time%"))
        assertTrue(template.contains("%groupName%"))
        assertTrue(template.contains("%userWxid%"))
    }
}
