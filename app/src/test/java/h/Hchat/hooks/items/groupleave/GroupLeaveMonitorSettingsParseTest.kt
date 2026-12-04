package h.Hchat.hooks.items.groupleave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 进退群回复模板 JSON 解析：空/非法输入必须安全返回空列表，正常输入保留字段。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GroupLeaveMonitorSettingsParseTest {
    @Test
    fun nullOrBlankReturnsEmpty() {
        assertTrue(GroupLeaveMonitorSettings.parseTemplates(null).isEmpty())
        assertTrue(GroupLeaveMonitorSettings.parseTemplates("  ").isEmpty())
    }

    @Test
    fun invalidJsonReturnsEmpty() {
        assertTrue(GroupLeaveMonitorSettings.parseTemplates("{not-json}").isEmpty())
    }

    @Test
    fun encodeThenParseRoundTripsTemplates() {
        val original = GroupLeaveMonitorSettings.GroupLeaveReplyTemplate(
            id = "t1",
            name = "模板一",
            enabled = true,
            joinEnabled = true,
            leftEnabled = false,
            promptType = GroupLeaveMonitorSettings.PROMPT_CARD,
            bothOrder = GroupLeaveMonitorSettings.BOTH_TEXT_FIRST,
            joinText = "欢迎 %userWxid%",
            leftText = "再见 %userWxid%",
            joinCardTitle = "欢迎：%userName%",
            joinCardDesc = "ID：%userWxid%",
            leftCardTitle = "离群：%userName%",
            leftCardDesc = "ID：%userWxid%",
            mediaMode = GroupLeaveMonitorSettings.MODE_GLOBAL,
            mediaOrder = GroupLeaveMonitorSettings.DEFAULT_MEDIA_ORDER,
            mediaSequence = GroupLeaveMonitorSettings.DEFAULT_MEDIA_SEQUENCE,
            joinImages = "", leftImages = "", joinVoices = "", leftVoices = "",
            joinEmojis = "", leftEmojis = "", joinVideos = "", leftVideos = "",
            joinFiles = "", leftFiles = "", joinFavorites = "", leftFavorites = "",
            delayMode = GroupLeaveMonitorSettings.MODE_GLOBAL,
            promptDelayMs = GroupLeaveMonitorSettings.DEFAULT_PROMPT_DELAY_MS,
            imageDelayMs = GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
            voiceDelayMs = GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
            emojiDelayMs = GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
            videoDelayMs = GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
            fileDelayMs = GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS,
            favoriteDelayMs = GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS
        )
        val restored = GroupLeaveMonitorSettings.parseTemplates(
            GroupLeaveMonitorSettings.encodeTemplates(listOf(original))
        )
        assertEquals(1, restored.size)
        assertEquals(original.id, restored[0].id)
        assertEquals(original.name, restored[0].name)
        assertEquals(original.joinText, restored[0].joinText)
        assertEquals(original.leftText, restored[0].leftText)
        assertEquals(original.enabled, restored[0].enabled)
    }

    @Test
    fun validTemplateKeepsFields() {
        val json = """[{"id":"t1","name":"模板一","joinText":"欢迎 %userWxid%","leftText":"再见","enabled":true}]"""
        val templates = GroupLeaveMonitorSettings.parseTemplates(json)
        assertEquals(1, templates.size)
        assertEquals("t1", templates[0].id)
        assertEquals("模板一", templates[0].name)
        assertEquals("欢迎 %userWxid%", templates[0].joinText)
        assertEquals("再见", templates[0].leftText)
        assertTrue(templates[0].enabled)
    }
}
