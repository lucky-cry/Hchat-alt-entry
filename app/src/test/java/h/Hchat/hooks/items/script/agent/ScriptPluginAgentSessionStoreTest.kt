package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Agent 会话存储纯逻辑回归：有效对话判定、标题生成、排序、新会话默认值。 */
class ScriptPluginAgentSessionStoreTest {
    private fun message(
        role: String,
        content: String,
        attachments: List<ScriptPluginAgentAttachment> = emptyList()
    ) = ScriptPluginAgentChatMessage(role = role, content = content, attachments = attachments)

    private fun session(
        id: String,
        pinned: Boolean = false,
        sortOrder: Long = 0L,
        updatedAt: Long = 0L,
        messages: List<ScriptPluginAgentChatMessage> = emptyList()
    ) = ScriptPluginAgentSession(
        id = id,
        title = id,
        createdAt = 0L,
        updatedAt = updatedAt,
        messages = messages,
        draft = null,
        pinned = pinned,
        sortOrder = sortOrder
    )

    @Test
    fun hasConversationRequiresUserContentOrAttachments() {
        assertTrue(ScriptPluginAgentSessionStore.hasConversation(listOf(message("user", "hi"))))
        assertFalse(ScriptPluginAgentSessionStore.hasConversation(listOf(message("user", "  "))))
        assertFalse(ScriptPluginAgentSessionStore.hasConversation(listOf(message("user", ""))))
        assertFalse(ScriptPluginAgentSessionStore.hasConversation(listOf(message("assistant", "hi"))))
        assertFalse(ScriptPluginAgentSessionStore.hasConversation(emptyList()))
        val attachment = ScriptPluginAgentAttachment(name = "a.png", path = "/tmp/a.png", mimeType = "image/png", size = 1L)
        assertTrue(ScriptPluginAgentSessionStore.hasConversation(listOf(message("user", "", listOf(attachment)))))
    }

    @Test
    fun titleFromFirstUserMessageNormalizedAndTruncated() {
        assertEquals(
            "你好 世界",
            ScriptPluginAgentSessionStore.titleFrom(listOf(message("assistant", "先回复"), message("user", "  你好\n世界  ")))
        )
        assertEquals("a".repeat(32), ScriptPluginAgentSessionStore.titleFrom(listOf(message("user", "a".repeat(50)))))
        assertEquals("新对话", ScriptPluginAgentSessionStore.titleFrom(emptyList()))
        assertEquals("兜底", ScriptPluginAgentSessionStore.titleFrom(listOf(message("assistant", "hi")), "兜底"))
    }

    @Test
    fun sortedPutsPinnedFirstThenSortOrderThenUpdatedAt() {
        val sessions = listOf(
            session("plain-old", sortOrder = 1L, updatedAt = 10L),
            session("pinned", pinned = true, sortOrder = 0L, updatedAt = 1L),
            session("plain-new", sortOrder = 5L, updatedAt = 20L),
            session("plain-mid", sortOrder = 3L, updatedAt = 30L)
        )
        assertEquals(
            listOf("pinned", "plain-new", "plain-mid", "plain-old"),
            ScriptPluginAgentSessionStore.sorted(sessions).map { it.id }
        )
    }

    @Test
    fun newSessionHasUniqueIdAndEmptyConversation() {
        val first = ScriptPluginAgentSessionStore.newSession()
        val second = ScriptPluginAgentSessionStore.newSession()
        assertFalse(first.id == second.id)
        assertEquals(32, first.id.length)
        assertEquals("新对话", first.title)
        assertEquals(first.createdAt, first.updatedAt)
        assertTrue(first.messages.isEmpty())
        assertEquals(first.updatedAt, first.sortOrder)
    }
}
