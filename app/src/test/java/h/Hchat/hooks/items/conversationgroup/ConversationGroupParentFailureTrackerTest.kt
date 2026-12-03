package h.Hchat.hooks.items.conversationgroup

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 父级失败历史回归：同一 key 在 TTL 内只记录一次，clear 后可重新记录。 */
class ConversationGroupParentFailureTrackerTest {
    @After
    fun tearDown() {
        ConversationGroupParentFailureTracker.clear()
    }

    @Test
    fun sameKeyIsRememberedOnce() {
        val key = "wxid_a|t1"
        assertTrue(ConversationGroupParentFailureTracker.remember(key))
        assertFalse(ConversationGroupParentFailureTracker.remember(key))
    }

    @Test
    fun differentKeysAreIndependent() {
        assertTrue(ConversationGroupParentFailureTracker.remember("wxid_a|t1"))
        assertTrue(ConversationGroupParentFailureTracker.remember("wxid_a|t2"))
        assertTrue(ConversationGroupParentFailureTracker.remember("wxid_b|t1"))
    }

    @Test
    fun clearAllowsRememberAgain() {
        val key = "wxid_a|t1"
        assertTrue(ConversationGroupParentFailureTracker.remember(key))
        assertFalse(ConversationGroupParentFailureTracker.remember(key))
        ConversationGroupParentFailureTracker.clear()
        assertTrue(ConversationGroupParentFailureTracker.remember(key))
    }
}
