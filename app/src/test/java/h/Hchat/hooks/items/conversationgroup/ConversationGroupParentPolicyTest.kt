package h.Hchat.hooks.items.conversationgroup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话分组父级规划回归：只做规划、不写存储。覆盖分组写入、保护、恢复与 unresolved 四类分支。
 */
class ConversationGroupParentPolicyTest {
    @Test
    fun moduleParentPrefixesAreRecognized() {
        assertTrue(ConversationGroupParentPolicy.isModuleParent("hchat_conv_group:abc"))
        assertTrue(ConversationGroupParentPolicy.isModuleParent("wxid_hchat_group_abc"))
        assertFalse(ConversationGroupParentPolicy.isModuleParent("officialaccounts"))
        assertFalse(ConversationGroupParentPolicy.isModuleParent(""))
    }

    @Test
    fun officialAccountsAreDetectedByFlagTalkerOrParent() {
        assertTrue(ConversationGroupParentPolicy.isOfficial("gh_abc", 0, null))
        assertTrue(ConversationGroupParentPolicy.isOfficial("wxid_x", 8, null))
        assertTrue(ConversationGroupParentPolicy.isOfficial("wxid_x", 0, "officialaccounts"))
        assertTrue(ConversationGroupParentPolicy.isOfficial("wxid_x", 0, "photoaccounts"))
        assertFalse(ConversationGroupParentPolicy.isOfficial("wxid_x", 0, "chatroom"))
        assertFalse(ConversationGroupParentPolicy.isOfficial("wxid_x", 0, null))
    }

    @Test
    fun assigningGroupWritesDesiredParentAndRemembersOriginal() {
        val plan = ConversationGroupParentPolicy.plan(
            assigned = mapOf("t1" to "hchat_conv_group:g1"),
            current = mapOf("t1" to "chatroom"),
            protected = emptySet(),
            originals = emptyMap()
        )
        assertEquals(mapOf("t1" to "hchat_conv_group:g1"), plan.updates)
        assertEquals(mapOf("t1" to "chatroom"), plan.originalParents)
        assertTrue(plan.restoring.isEmpty())
        assertTrue(plan.unresolved.isEmpty())
    }

    @Test
    fun unchangedGroupDoesNotEmitUpdate() {
        val plan = ConversationGroupParentPolicy.plan(
            assigned = mapOf("t1" to "hchat_conv_group:g1"),
            current = mapOf("t1" to "hchat_conv_group:g1"),
            protected = emptySet(),
            originals = mapOf("t1" to "chatroom")
        )
        assertTrue(plan.updates.isEmpty())
        assertEquals(mapOf("t1" to "chatroom"), plan.originalParents)
    }

    @Test
    fun protectedTalkerDropsStaleBackupInsteadOfRestoring() {
        val plan = ConversationGroupParentPolicy.plan(
            assigned = mapOf("t1" to "hchat_conv_group:g1"),
            current = mapOf("t1" to "chatroom"),
            protected = setOf("t1"),
            originals = mapOf("t1" to "old_parent")
        )
        assertTrue(plan.updates.isEmpty())
        assertFalse(plan.originalParents.containsKey("t1"))
    }

    @Test
    fun cleanupRestoresKnownOriginalParent() {
        val plan = ConversationGroupParentPolicy.plan(
            assigned = emptyMap(),
            current = mapOf("t1" to "hchat_conv_group:g1"),
            protected = emptySet(),
            originals = mapOf("t1" to "chatroom")
        )
        assertEquals(mapOf("t1" to "chatroom"), plan.updates)
        assertTrue(plan.restoring.contains("t1"))
    }

    @Test
    fun moduleParentWithoutOriginalIsUnresolved() {
        val plan = ConversationGroupParentPolicy.plan(
            assigned = mapOf("t1" to "hchat_conv_group:g1"),
            current = mapOf("t1" to "hchat_conv_group:g1"),
            protected = emptySet(),
            originals = emptyMap()
        )
        assertTrue(plan.updates.isEmpty())
        assertTrue(plan.unresolved.contains("t1"))
    }

    @Test
    fun missingCurrentRowIsUnresolvedEvenWhenAssigned() {
        val plan = ConversationGroupParentPolicy.plan(
            assigned = mapOf("t1" to "hchat_conv_group:g1"),
            current = emptyMap(),
            protected = emptySet(),
            originals = emptyMap()
        )
        assertTrue(plan.updates.isEmpty())
        assertTrue(plan.unresolved.contains("t1"))
    }
}
