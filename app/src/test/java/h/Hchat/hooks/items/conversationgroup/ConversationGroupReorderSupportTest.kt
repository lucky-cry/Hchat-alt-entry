package h.Hchat.hooks.items.conversationgroup

import android.database.MatrixCursor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 根分组排序回归：置顶优先，其余按最新会话时间倒序。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversationGroupReorderSupportTest {
    private fun virtualTalker(id: String) = "wxid_hchat_group_$id"

    private fun group(id: String, pinned: Boolean = false, order: Int = 0) = ConversationGroup(
        id = id,
        name = id,
        pinned = pinned,
        order = order
    )

    private fun cursor(rows: List<Triple<String, Long, Long>>): MatrixCursor {
        val cursor = MatrixCursor(arrayOf<String>("username", "conversationTime", "flag"))
        rows.forEach { (username, time, flag) -> cursor.addRow(arrayOf<Any?>(username, time, flag)) }
        return cursor
    }

    private fun orderOf(cursor: android.database.Cursor): List<String> {
        val result = mutableListOf<String>()
        cursor.moveToPosition(-1)
        while (cursor.moveToNext()) {
            result += cursor.getString(cursor.getColumnIndexOrThrow("username"))
        }
        return result
    }

    @Test
    fun nonPinnedGroupsSortByLatestConversationTime() {
        val siblings = listOf(group("a"), group("b"), group("c"))
        val rows = listOf(
            Triple(virtualTalker("a"), 100L, 1L),
            Triple(virtualTalker("b"), 300L, 1L),
            Triple(virtualTalker("c"), 200L, 1L)
        )
        val reordered = ConversationGroupReorderSupport.reorderVirtualGroupRows(
            cursor(rows), siblings, ::virtualTalker
        )
        assertEquals(listOf(virtualTalker("b"), virtualTalker("c"), virtualTalker("a")), orderOf(reordered))
    }

    @Test
    fun pinnedGroupsStayFirstAndKeepConfiguredOrder() {
        val siblings = listOf(
            group("normal-new", order = 0),
            group("pinned-2", pinned = true, order = 5),
            group("pinned-1", pinned = true, order = 1),
            group("normal-old", order = 1)
        )
        val rows = listOf(
            Triple(virtualTalker("normal-new"), 900L, 1L),
            Triple(virtualTalker("pinned-2"), 10L, 1L),
            Triple(virtualTalker("pinned-1"), 20L, 1L),
            Triple(virtualTalker("normal-old"), 100L, 1L)
        )
        val reordered = ConversationGroupReorderSupport.reorderVirtualGroupRows(
            cursor(rows), siblings, ::virtualTalker
        )
        assertEquals(
            listOf(
                virtualTalker("pinned-1"),
                virtualTalker("pinned-2"),
                virtualTalker("normal-new"),
                virtualTalker("normal-old")
            ),
            orderOf(reordered)
        )
    }

    @Test
    fun rootNonPinnedGroupsInterleaveByConversationTime() {
        val groups = listOf(group("g"))
        val top = 1L shl 62
        val rows = listOf(
            Triple("pinned-friend", 50L, top or 5L),
            Triple("friend-new", 300L, 0L),
            Triple(virtualTalker("g"), 250L, 0L),
            Triple("friend-mid", 200L, 0L),
            Triple("friend-old", 100L, 0L)
        )
        val reordered = ConversationGroupReorderSupport.reorderRootGroupRows(
            cursor(rows), groups, ::virtualTalker
        )
        assertEquals(
            listOf("pinned-friend", "friend-new", virtualTalker("g"), "friend-mid", "friend-old"),
            orderOf(reordered)
        )
    }

    @Test
    fun rootGroupWithoutMessagesGoesAfterNormalConversations() {
        val groups = listOf(group("g"))
        val rows = listOf(
            Triple("friend-new", 300L, 0L),
            Triple(virtualTalker("g"), 0L, 0L),
            Triple("friend-old", 100L, 0L)
        )
        val reordered = ConversationGroupReorderSupport.reorderRootGroupRows(
            cursor(rows), groups, ::virtualTalker
        )
        assertEquals(listOf("friend-new", "friend-old", virtualTalker("g")), orderOf(reordered))
    }

    @Test
    fun singleSiblingOrSingleRowIsUnchanged() {
        val single = cursor(listOf(Triple(virtualTalker("a"), 1L, 1L)))
        assertEquals(
            listOf(virtualTalker("a")),
            orderOf(ConversationGroupReorderSupport.reorderVirtualGroupRows(single, listOf(group("a")), ::virtualTalker))
        )
    }
}
