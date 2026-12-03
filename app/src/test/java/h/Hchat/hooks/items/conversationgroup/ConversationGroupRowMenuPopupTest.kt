package h.Hchat.hooks.items.conversationgroup

import org.junit.Assert.assertEquals
import org.junit.Test

/** 分组页长按菜单选项回归：顺序固定、置顶/置底文案随状态切换。 */
class ConversationGroupRowMenuPopupTest {
    @Test
    fun normalRowShowsPinAndBottomActions() {
        val options = ConversationGroupRowMenuPopup.options(pinned = false, bottom = false)
        assertEquals(
            listOf(
                ConversationGroupRowMenuPopup.Action.REMOVE to "移出",
                ConversationGroupRowMenuPopup.Action.MOVE to "移至",
                ConversationGroupRowMenuPopup.Action.PIN to "置顶聊天",
                ConversationGroupRowMenuPopup.Action.BOTTOM to "置底聊天"
            ),
            options.map { it.action to it.label }
        )
    }

    @Test
    fun pinnedRowShowsUnpinLabel() {
        val options = ConversationGroupRowMenuPopup.options(pinned = true, bottom = false)
        assertEquals(ConversationGroupRowMenuPopup.Action.UNPIN, options[2].action)
        assertEquals("取消置顶", options[2].label)
    }

    @Test
    fun bottomRowShowsUnbottomLabel() {
        val options = ConversationGroupRowMenuPopup.options(pinned = false, bottom = true)
        assertEquals(ConversationGroupRowMenuPopup.Action.UNBOTTOM, options[3].action)
        assertEquals("取消置底", options[3].label)
    }
}
