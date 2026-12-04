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
