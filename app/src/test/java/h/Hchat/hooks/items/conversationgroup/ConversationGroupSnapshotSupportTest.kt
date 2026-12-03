package h.Hchat.hooks.items.conversationgroup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分组快照回归：后代会话收集、未读汇总（含免打扰）、最新消息选择。 */
class ConversationGroupSnapshotSupportTest {
    private fun group(id: String, parent: String? = null, convs: List<String> = emptyList()) =
        ConversationGroup(id = id, name = id, parentId = parent, conversationIds = convs)

    private fun record(
        username: String,
        unread: Int = 0,
        muted: Boolean = false,
        time: Long = 0L,
        content: String = ""
    ) = ConversationGroupRuntime.ConversationRecord(
        username = username,
        unreadCount = unread,
        wechatMuted = muted,
        status = 0,
        isSend = 0,
        conversationTime = time,
        content = content,
        messageType = 1,
        flag = 0L,
        digest = "",
        digestUser = ""
    )

    @Test
    fun descendantIdsIncludeNestedGroupsAndSkipBlanks() {
        val groups = listOf(
            group("g1", convs = listOf("a", " ")),
            group("g2", parent = "g1", convs = listOf("b")),
            group("g3", parent = "g2", convs = listOf("c", "a"))
        )
        assertEquals(setOf("a", "b", "c"), ConversationGroupSnapshotSupport.descendantConversationIds(groups, "g1"))
        assertEquals(setOf("b", "c", "a"), ConversationGroupSnapshotSupport.descendantConversationIds(groups, "g2"))
        assertTrue(ConversationGroupSnapshotSupport.descendantConversationIds(groups, "missing").isEmpty())
    }

    @Test
    fun descendantIdsUseEffectiveOverrideAndSurviveCycles() {
        val groups = listOf(
            group("g1", parent = "g2", convs = listOf("a")),
            group("g2", parent = "g1", convs = listOf("b"))
        )
        val effective = mapOf("g1" to listOf("x"), "g2" to listOf("y"))
        assertEquals(setOf("x", "y"), ConversationGroupSnapshotSupport.descendantConversationIds(groups, "g1", effective))
    }

    @Test
    fun snapshotAggregatesUnreadMutedAndLatest() {
        val groups = listOf(
            group("g1", convs = listOf("a", "b")),
            group("g2", parent = "g1", convs = listOf("c"))
        )
        val records = mapOf(
            "a" to record("a", unread = 2, time = 100L, content = "早"),
            "b" to record("b", unread = 3, muted = true, time = 300L, content = "新"),
            "c" to record("c", unread = 1, muted = true, time = 200L, content = "中间")
        )
        val snapshot = ConversationGroupSnapshotSupport.snapshot(groups, "g1", records, emptyMap())
        assertEquals(3, snapshot.totalConversations)
        assertEquals(6, snapshot.unreadCount)
        assertEquals(4, snapshot.mutedUnreadCount)
        assertEquals("b", snapshot.latest?.username)
    }

    @Test
    fun snapshotIgnoresMissingRecordsAndClampsUnread() {
        val groups = listOf(group("g1", convs = listOf("a", "missing")))
        val records = mapOf("a" to record("a", unread = -5))
        val snapshot = ConversationGroupSnapshotSupport.snapshot(groups, "g1", records, emptyMap())
        assertEquals(1, snapshot.totalConversations)
        assertEquals(0, snapshot.unreadCount)
        assertEquals(0, snapshot.mutedUnreadCount)

        val huge = mapOf("a" to record("a", unread = Int.MAX_VALUE), "b" to record("b", unread = Int.MAX_VALUE))
        val groups2 = listOf(group("g2", convs = listOf("a", "b")))
        assertEquals(Int.MAX_VALUE, ConversationGroupSnapshotSupport.snapshot(groups2, "g2", huge, emptyMap()).unreadCount)
    }

    @Test
    fun emptyGroupHasNoLatest() {
        val snapshot = ConversationGroupSnapshotSupport.snapshot(emptyList(), "g1", emptyMap(), emptyMap())
        assertEquals(0, snapshot.totalConversations)
        assertNull(snapshot.latest)
    }
}
