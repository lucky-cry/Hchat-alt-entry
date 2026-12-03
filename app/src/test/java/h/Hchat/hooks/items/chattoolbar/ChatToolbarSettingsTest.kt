package h.Hchat.hooks.items.chattoolbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 聊天工具栏模型回归：顺序归一化、启停集合、显示方式与原生类型映射。 */
class ChatToolbarSettingsTest {
    @Test
    fun displayModeFallsBackToIconAndText() {
        assertEquals(ChatToolbarDisplayMode.ICON_AND_TEXT, ChatToolbarDisplayMode.fromValue(null))
        assertEquals(ChatToolbarDisplayMode.ICON_AND_TEXT, ChatToolbarDisplayMode.fromValue("bad"))
        assertEquals(ChatToolbarDisplayMode.ICON_ONLY, ChatToolbarDisplayMode.fromValue("icon_only"))
        assertEquals("图标和文字", ChatToolbarDisplayMode.ICON_AND_TEXT.label)
    }

    @Test
    fun defaultOrderContainsEveryToolOnce() {
        val order = ChatToolbarSettings.normalizeOrder(null)
        assertEquals(ChatToolbarTools.all.map { it.id }, order)
        assertEquals(order.size, order.distinct().size)
    }

    @Test
    fun normalizeOrderKeepsSavedOrderAndAppendsMissingTools() {
        val order = ChatToolbarSettings.normalizeOrder("file,album,file,unknown")
        assertEquals(listOf("file", "album"), order.take(2))
        assertEquals(ChatToolbarTools.all.size, order.size)
        assertEquals(order.size, order.distinct().size)
        assertTrue(order.contains("quick_reply"))
    }

    @Test
    fun defaultEnabledExcludesOptionalTools() {
        val enabled = ChatToolbarSettings.normalizeEnabled(null)
        assertFalse(enabled.contains(ChatToolbarTools.QUICK_REPLY))
        assertFalse(enabled.contains(ChatToolbarTools.SYSTEM_CAMERA))
        assertFalse(enabled.contains("gift"))
        assertTrue(enabled.contains("album"))
        assertTrue(enabled.contains("file"))
        assertEquals(ChatToolbarTools.defaultEnabledIds, enabled)
    }

    @Test
    fun normalizeEnabledFiltersUnknownAndEmpty() {
        assertTrue(ChatToolbarSettings.normalizeEnabled("").isEmpty())
        assertEquals(setOf("album", "file"), ChatToolbarSettings.normalizeEnabled("album,file,unknown,album"))
    }

    @Test
    fun nativeTypeMappingIsStable() {
        assertEquals("album", ChatToolbarTools.byNativeType(0)?.id)
        assertEquals("camera", ChatToolbarTools.byNativeType(1)?.id)
        assertEquals("video_call", ChatToolbarTools.byNativeType(2)?.id)
        assertEquals("voice_call", ChatToolbarTools.byNativeType(3)?.id)
        assertEquals("voice_call", ChatToolbarTools.byNativeType(4)?.id)
        assertNull(ChatToolbarTools.byNativeType(999))
    }

    @Test
    fun byIdCoversQuickReplyAndNativeTools() {
        assertEquals(ChatToolbarTools.quickReply, ChatToolbarTools.byId(ChatToolbarTools.QUICK_REPLY))
        assertEquals("相册", ChatToolbarTools.byId("album")?.label)
        assertNull(ChatToolbarTools.byId("missing"))
    }
}
