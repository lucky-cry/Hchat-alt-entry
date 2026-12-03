package h.Hchat.hooks.items.conversationgroup

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationParentsTest {
    @Test
    fun officialIdsUsesStoredVerifyFlagOrCurrentParent() {
        val parents = ConversationParents(
            parents = mapOf("wxid_a" to "chatroom", "wxid_b" to "officialaccounts"),
            verifyFlags = mapOf("wxid_a" to 8)
        )
        assertEquals(setOf("wxid_a", "wxid_b"), parents.officialIds(emptyMap()))
    }

    @Test
    fun officialIdsAlsoChecksOriginalParentFallback() {
        val parents = ConversationParents(
            parents = mapOf("wxid_a" to "chatroom"),
            verifyFlags = emptyMap()
        )
        assertEquals(
            setOf("wxid_a"),
            parents.officialIds(mapOf("wxid_a" to "photoaccounts"))
        )
    }
}
