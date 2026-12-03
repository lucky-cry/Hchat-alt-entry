package h.Hchat.hooks.items.conversationgroup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页可见性回归：原生父级仅在成员全部归拢时隐藏，SQL 过滤要转义引号。 */
class ConversationGroupHomeVisibilityTest {
    @Test
    fun projectedIdsAreAlwaysHidden() {
        assertEquals(setOf("a", "b"), ConversationGroupHomeVisibility.hidden(setOf("a", "b"), emptyMap()))
        assertTrue(ConversationGroupHomeVisibility.hidden(emptySet(), emptyMap()).isEmpty())
    }

    @Test
    fun nativeParentHiddenOnlyWhenAllMembersProjected() {
        val native = mapOf("officialaccounts" to setOf("a", "b"))
        assertEquals(
            setOf("a", "b", "officialaccounts"),
            ConversationGroupHomeVisibility.hidden(setOf("a", "b"), native)
        )
        assertEquals(
            setOf("a"),
            ConversationGroupHomeVisibility.hidden(setOf("a"), native)
        )
    }

    @Test
    fun nonNativeParentAndEmptyMembersAreNotHidden() {
        val parents = mapOf("chatroom" to setOf("a"), "photoaccounts" to emptySet<String>())
        assertEquals(setOf("a"), ConversationGroupHomeVisibility.hidden(setOf("a"), parents))
    }

    @Test
    fun rootWhereWithoutHiddenIdsIsUnchanged() {
        val original = "SELECT * FROM rconversation WHERE flag=0"
        assertEquals(original, ConversationGroupHomeVisibility.rootWhere(original, emptySet()))
    }

    @Test
    fun rootWhereEscapesQuotesAndSortsIds() {
        val sql = ConversationGroupHomeVisibility.rootWhere(
            "SELECT * FROM rconversation",
            setOf("b", "a'o", "c")
        )
        assertTrue(sql.startsWith("(SELECT * FROM rconversation) AND rconversation.username NOT IN ("))
        assertTrue(sql.contains("'a''o'"))
        assertFalse(sql.contains("'a'o'"))
        // 排序稳定：a'o < b < c
        assertTrue(sql.indexOf("'a''o'") < sql.indexOf("'b'"))
        assertTrue(sql.indexOf("'b'") < sql.indexOf("'c'"))
    }
}
