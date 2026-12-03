package h.Hchat.hooks.items.conversationgroup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分组行摘要回归：内容解析退化时回退微信原生 digest（图片/语音等）。 */
class ConversationGroupRowPreviewTest {
    @Test
    fun degradedContentFallsBackToNativeDigestWithSender() {
        val preview = ConversationGroupRowPreview.preview(
            content = "<msg><img/></msg>",
            msgType = 0,
            nativeDigest = "[图片]",
            digestUser = "wxid_mr",
            chatId = "123@chatroom",
            contacts = null
        )
        assertEquals("wxid_mr: [图片]", preview)
    }

    @Test
    fun groupDigestPrefixIsNotDuplicated() {
        val preview = ConversationGroupRowPreview.preview(
            content = "<msg></msg>",
            msgType = 0,
            nativeDigest = "wxid_mr: [图片]",
            digestUser = "wxid_mr",
            chatId = "123@chatroom",
            contacts = null
        )
        assertEquals("wxid_mr: [图片]", preview)
    }

    @Test
    fun privateChatUsesDigestWithoutSenderPrefix() {
        val preview = ConversationGroupRowPreview.preview(
            content = "<msg></msg>",
            msgType = 0,
            nativeDigest = "[图片]",
            digestUser = "wxid_self",
            chatId = "wxid_friend",
            contacts = null
        )
        assertEquals("[图片]", preview)
    }

    @Test
    fun normalTextKeepsFormattedContent() {
        val preview = ConversationGroupRowPreview.preview(
            content = "你好世界",
            msgType = 1,
            nativeDigest = "[图片]",
            digestUser = "wxid_mr",
            chatId = "wxid_friend",
            contacts = null
        )
        assertEquals("你好世界", preview)
    }

    @Test
    fun blankRawContentStillReturnsTypeFallback() {
        assertEquals(
            "群聊",
            ConversationGroupRowPreview.preview("", 0, "", "", "123@chatroom", null)
        )
        assertEquals(
            "会话",
            ConversationGroupRowPreview.formatContent("", 3, "wxid_friend", null)
        )
    }

    @Test
    fun mentionedSenderPrefixSurvives() {
        val preview = ConversationGroupRowPreview.formatContent(
            "小叮当: @Lily-莉莉 好",
            1,
            "123@chatroom",
            null
        )
        assertTrue(preview.startsWith("小叮当: "))
        assertTrue(preview.contains("@Lily-莉莉 好"))
    }

    @Test
    fun emptyDigestInfersImageLabelFromType() {
        val preview = ConversationGroupRowPreview.preview(
            content = "<msg><img/></msg>",
            msgType = 0,
            nativeDigest = "",
            digestUser = "wxid_mr",
            chatId = "123@chatroom",
            contacts = null
        )
        assertEquals("wxid_mr: [图片]", preview)
    }

    @Test
    fun digestTemplatePercentIsReplacedWithSender() {
        val preview = ConversationGroupRowPreview.preview(
            content = "<msg></msg>",
            msgType = 0,
            nativeDigest = "%s: [图片]",
            digestUser = "wxid_mr",
            chatId = "123@chatroom",
            contacts = null
        )
        assertEquals("wxid_mr: [图片]", preview)
    }

    @Test
    fun inferredVoiceAndVideoLabels() {
        assertEquals(
            "wxid_mr: [语音]",
            ConversationGroupRowPreview.preview("<msg><voicemsg/></msg>", 0, "", "wxid_mr", "1@chatroom", null)
        )
        assertEquals(
            "wxid_mr: [视频]",
            ConversationGroupRowPreview.preview("<msg><videomsg/></msg>", 0, "", "wxid_mr", "1@chatroom", null)
        )
    }

    @Test
    fun virtualRowFlagSortsPinnedByTimeAndLeavesNormalToNative() {
        assertEquals(0L, ConversationGroupRowSupport.virtualRowFlag(pinned = false, conversationTime = 123L))
        val top = 1L shl 62
        assertEquals(top + 123L, ConversationGroupRowSupport.virtualRowFlag(pinned = true, conversationTime = 123L))
        assertTrue(
            ConversationGroupRowSupport.virtualRowFlag(true, 200L) >
                ConversationGroupRowSupport.virtualRowFlag(true, 100L)
        )
        assertEquals(top, ConversationGroupRowSupport.virtualRowFlag(true, -5L))
    }
}
