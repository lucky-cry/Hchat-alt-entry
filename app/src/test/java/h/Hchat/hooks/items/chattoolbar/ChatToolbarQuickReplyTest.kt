package h.Hchat.hooks.items.chattoolbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 聊天工具栏运行时依赖的纯逻辑回归：面板文字匹配与快捷回复编解码。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatToolbarQuickReplyTest {
    @Test
    fun nativeToolsMatchPanelLabel() {
        assertEquals("album", ChatToolbarTools.byLabel("相册")?.id)
        assertEquals("file", ChatToolbarTools.byLabel(" 文件 ")?.id)
        assertEquals("voice_call", ChatToolbarTools.byLabel("语音通话")?.id)
        assertNull(ChatToolbarTools.byLabel("快捷回复"))
        assertNull(ChatToolbarTools.byLabel(""))
        assertNull(ChatToolbarTools.byLabel(null))
    }

    @Test
    fun quickReplyCodecKeepsCommaAndNewline() {
        val replies = listOf("你好, 世界", "第一行\n第二行", "  ")
        val encoded = ChatToolbarSettings.encodeQuickReplies(replies)
        assertEquals(listOf("你好, 世界", "第一行\n第二行"), ChatToolbarSettings.decodeQuickReplies(encoded))
    }

    @Test
    fun quickReplyDecodeFallsBackToLineFormat() {
        assertEquals(listOf("a", "b"), ChatToolbarSettings.decodeQuickReplies("a\nb\n"))
        assertEquals(emptyList<String>(), ChatToolbarSettings.decodeQuickReplies(null))
        assertEquals(emptyList<String>(), ChatToolbarSettings.decodeQuickReplies("  "))
    }
}
