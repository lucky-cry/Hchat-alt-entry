package h.Hchat.hooks.items.conversationtabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 标签过滤回归：各标签类型的接受规则、容器/虚拟分组排除，以及 SQL 重写不破坏原查询。 */
class ConversationTabFilterTest {
    private fun tab(kind: ConversationTabKind, ids: Set<String> = emptySet()) =
        ConversationTab(id = kind.name.lowercase(), name = kind.title, kind = kind, conversationIds = ids)

    private fun filter(kind: ConversationTabKind, ids: Set<String> = emptySet()) =
        ConversationTabFilter(tab(kind, ids))

    @Test
    fun allTabAcceptsEverythingAndDoesNotRewriteSql() {
        val all = filter(ConversationTabKind.ALL)
        assertFalse(all.active)
        assertTrue(all.accepts("wxid_a", 0, 0, 0))
        assertTrue(all.accepts("gh_official", 0, 0, 0))
        val sql = "SELECT * FROM rconversation LIMIT 30"
        assertEquals(sql, all.query(sql))
    }

    @Test
    fun unreadTabRequiresUnreadOrMutedUnread() {
        val unread = filter(ConversationTabKind.UNREAD)
        assertTrue(unread.accepts("wxid_a", 1, 0, 0))
        assertTrue(unread.accepts("wxid_a", 0, 2, 0))
        assertFalse(unread.accepts("wxid_a", 0, 0, 0))
    }

    @Test
    fun groupTabMatchesChatroomsOnly() {
        val group = filter(ConversationTabKind.GROUP)
        assertTrue(group.accepts("123@chatroom", 0, 0, 0))
        assertTrue(group.accepts("456@im.chatroom", 0, 0, 0))
        assertFalse(group.accepts("wxid_friend", 0, 0, 0))
    }

    @Test
    fun privateTabExcludesGroupsOfficialsAndSystemAccounts() {
        val private = filter(ConversationTabKind.PRIVATE)
        assertTrue(private.accepts("wxid_friend", 0, 0, 0))
        assertFalse(private.accepts("123@chatroom", 0, 0, 0))
        assertFalse(private.accepts("gh_official", 0, 0, 0))
        assertFalse(private.accepts("wxid_verified", 0, 0, 8))
        assertFalse(private.accepts("fmessage", 0, 0, 0))
        assertFalse(private.accepts("medianote", 0, 0, 0))
    }

    @Test
    fun officialTabMatchesGhPrefixOrVerifyFlag() {
        val official = filter(ConversationTabKind.OFFICIAL)
        assertTrue(official.accepts("gh_abc", 0, 0, 0))
        assertTrue(official.accepts("wxid_abc", 0, 0, 3))
        assertFalse(official.accepts("wxid_friend", 0, 0, 0))
    }

    @Test
    fun customTabUsesConfiguredIdsOnly() {
        val custom = filter(ConversationTabKind.CUSTOM, setOf("wxid_a", "123@chatroom"))
        assertTrue(custom.accepts("wxid_a", 0, 0, 0))
        assertTrue(custom.accepts("123@chatroom", 0, 0, 0))
        assertFalse(custom.accepts("wxid_b", 0, 0, 0))
    }

    @Test
    fun activeTabsRejectVirtualGroupsAndContainers() {
        listOf(
            ConversationTabKind.UNREAD to setOf<String>(),
            ConversationTabKind.CUSTOM to setOf("wxid_hchat_group_abc", "officialaccounts")
        ).forEach { (kind, ids) ->
            val tabFilter = filter(kind, ids)
            assertFalse(tabFilter.accepts("wxid_hchat_group_abc", 5, 0, 0))
            assertFalse(tabFilter.accepts("officialaccounts", 5, 0, 0))
        }
    }

    @Test
    fun queryAddsWherePredicateWhenMissing() {
        val unread = filter(ConversationTabKind.UNREAD)
        val sql = "SELECT * FROM rconversation LIMIT 20"
        val rewritten = unread.query(sql)
        assertTrue(rewritten.contains(" WHERE ("))
        assertTrue(rewritten.contains("unReadCount>0"))
        assertTrue(rewritten.endsWith(" LIMIT 20"))
    }

    @Test
    fun queryKeepsExistingWhereAndOrder() {
        val group = filter(ConversationTabKind.GROUP)
        val sql = "SELECT * FROM rconversation WHERE flag=0 ORDER BY flag DESC LIMIT 20"
        val rewritten = group.query(sql)
        assertTrue(rewritten.contains("(flag=0)"))
        assertTrue(rewritten.contains("AND ("))
        assertTrue(rewritten.contains("ORDER BY flag DESC LIMIT 20"))
    }

    @Test
    fun queryKeepsQualifierFromAlias() {
        val unread = filter(ConversationTabKind.UNREAD)
        val sql = "SELECT c.username FROM rconversation AS c WHERE c.flag=0"
        val rewritten = unread.query(sql).lowercase()
        // alias 词法会被转成大写（SQLite 标识符大小写不敏感），统一小写比较。
        assertTrue(rewritten.contains("c.unreadcount>0"))
        assertTrue(rewritten.contains("c.unreadmutecount>0"))
    }

    @Test
    fun queryExpandsParentRefFolding() {
        val privateTab = filter(ConversationTabKind.PRIVATE)
        val sql = "SELECT * FROM rconversation WHERE parentRef='x'"
        val rewritten = privateTab.query(sql)
        assertTrue(rewritten.contains("CASE WHEN"))
        assertTrue(rewritten.contains("THEN NULL"))
    }

    @Test
    fun queryLeavesUnsupportedStatementsUntouched() {
        val group = filter(ConversationTabKind.GROUP)
        val union = "SELECT * FROM rconversation UNION SELECT * FROM rconversation"
        assertEquals(union, group.query(union))
        val update = "UPDATE rconversation SET flag=0"
        assertEquals(update, group.query(update))
    }

    @Test
    fun configNormalizeKeepsAllTabFirstAndDropsCustomKinds() {
        val config = ConversationTabsConfig(enabled = true, tabs = emptyList())
        val normalized = ConversationTabsConfig.normalize(config)
        assertEquals(ConversationTabKind.ALL, normalized.tabs.first().kind)
        assertTrue(normalized.tabs.none { it.kind == ConversationTabKind.CUSTOM })
    }

    @Test
    fun configNormalizeTrimsNamesAndDeduplicatesIds() {
        val config = ConversationTabsConfig(
            enabled = true,
            tabs = listOf(
                ConversationTab(id = "dup", name = "  群聊  ", kind = ConversationTabKind.GROUP),
                ConversationTab(id = "dup", name = "重复", kind = ConversationTabKind.PRIVATE),
                ConversationTab(id = " ", name = "空", kind = ConversationTabKind.UNREAD),
                ConversationTab(id = "custom", name = "   ", kind = ConversationTabKind.CUSTOM)
            )
        )
        val normalized = ConversationTabsConfig.normalize(config)
        val custom = normalized.tabs.first { it.kind == ConversationTabKind.CUSTOM }
        assertEquals("自定义", custom.name)
        assertEquals(1, normalized.tabs.count { it.id == "dup" })
        assertFalse(normalized.tabs.any { it.id == " " })
    }
}
