package h.Hchat.hooks.items.conversationpriority

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 会话优先级排序回归：置顶优先，其次按优先级降序，其余交给原生比较。 */
class ConversationPriorityOrderTest {
    @Test
    fun pinnedAlwaysWinsRegardlessOfPriority() {
        assertEquals(-1, ConversationPriorityOrder.compare(true, false, 0, 100))
        assertEquals(1, ConversationPriorityOrder.compare(false, true, 100, 0))
    }

    @Test
    fun higherPrioritySortsFirst() {
        assertEquals(-1, ConversationPriorityOrder.compare(false, false, 5, 1))
        assertEquals(1, ConversationPriorityOrder.compare(false, false, 1, 5))
        // 置顶之间也按优先级排序
        assertEquals(-1, ConversationPriorityOrder.compare(true, true, 3, 2))
    }

    @Test
    fun equalPriorityKeepsNativeOrder() {
        assertNull(ConversationPriorityOrder.compare(false, false, 0, 0))
        assertNull(ConversationPriorityOrder.compare(false, false, 7, 7))
        assertNull(ConversationPriorityOrder.compare(true, true, 2, 2))
    }
}
