package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Agent 上下文估算回归：Token 估算、压缩边界、跨轮工具消息裁剪、压缩触发条件。 */
class ScriptPluginAgentContextTest {
    private fun message(
        role: String,
        content: String = "",
        status: String = "complete",
        streamId: String = "",
        reasoning: String = "",
        turnId: String = "",
        toolEvents: List<ScriptPluginAgentToolEvent> = emptyList(),
        attachments: List<ScriptPluginAgentAttachment> = emptyList(),
        diff: String = ""
    ) = ScriptPluginAgentChatMessage(
        role = role,
        content = content,
        status = status,
        streamId = streamId,
        reasoning = reasoning,
        turnId = turnId,
        toolEvents = toolEvents,
        attachments = attachments,
        diff = diff
    )

    private fun event(kind: String, protocolName: String = "") = ScriptPluginAgentToolEvent(
        id = "e1",
        kind = kind,
        name = "tool",
        protocolName = protocolName
    )

    @Test
    fun textTokenEstimateCountsCjkConservatively() {
        assertEquals(0, ScriptPluginAgentContext.estimateTextTokens(""))
        assertEquals(1, ScriptPluginAgentContext.estimateTextTokens("a"))
        assertEquals(1, ScriptPluginAgentContext.estimateTextTokens("abc"))
        assertEquals(2, ScriptPluginAgentContext.estimateTextTokens("abcd"))
        // 每个非 ASCII 字符按 2 token 计，避免中文被低估
        assertEquals(4, ScriptPluginAgentContext.estimateTextTokens("你好"))
        assertEquals(4 + 1, ScriptPluginAgentContext.estimateTextTokens("你好abc"))
    }

    @Test
    fun compactionBoundarySkipsReusableStreamingPlaceholder() {
        assertEquals(0, ScriptPluginAgentContext.compactionBoundary(emptyList()))
        val messages = listOf(message("user", "hi"), message("assistant", "hello"))
        assertEquals(2, ScriptPluginAgentContext.compactionBoundary(messages))
        val placeholder = message("assistant", status = "streaming")
        assertEquals(1, ScriptPluginAgentContext.compactionBoundary(listOf(message("user", "hi"), placeholder)))
        // 已有 streamId / 内容 / 推理 / 工具事件时不能当作可复用占位
        assertEquals(2, ScriptPluginAgentContext.compactionBoundary(
            listOf(message("user", "hi"), message("assistant", status = "streaming", streamId = "s"))
        ))
        assertEquals(2, ScriptPluginAgentContext.compactionBoundary(
            listOf(message("user", "hi"), message("assistant", status = "streaming", content = "x"))
        ))
        assertEquals(2, ScriptPluginAgentContext.compactionBoundary(
            listOf(message("user", "hi"), message("assistant", status = "streaming", reasoning = "r"))
        ))
        assertEquals(2, ScriptPluginAgentContext.compactionBoundary(
            listOf(message("user", "hi"), message("assistant", status = "streaming", toolEvents = listOf(event("file"))))
        ))
    }

    @Test
    fun modelMessagesDropCrossTurnWorkspaceOnlyTools() {
        val workspaceOnly = message("tool", turnId = "old", toolEvents = listOf(event("workspace")))
        val hchatWorkspace = message("tool", turnId = "old", toolEvents = listOf(event("file", "hchat_workspace_read_file")))
        val mixed = message(
            "tool",
            turnId = "old",
            toolEvents = listOf(event("workspace"), event("file", "read_file"))
        )
        val currentTurn = message("tool", turnId = "current", toolEvents = listOf(event("workspace")))
        val user = message("user", "hi")
        val result = ScriptPluginAgentContext.modelMessagesForTurn(
            listOf(user, workspaceOnly, hchatWorkspace, mixed, currentTurn),
            "current"
        )
        assertEquals(listOf("user", "tool", "tool"), result.map { it.role })
        assertTrue(result[1].toolEvents.none { it.kind == "workspace" })
        assertEquals(1, result[1].toolEvents.size)
        assertEquals(1, result[2].toolEvents.size)
    }

    @Test
    fun shouldCompactRequiresThresholdAndProgress() {
        assertFalse(ScriptPluginAgentContext.shouldCompact(estimatedTokens = 99, threshold = 100, lastAttemptTokens = -1))
        assertTrue(ScriptPluginAgentContext.shouldCompact(estimatedTokens = 100, threshold = 100, lastAttemptTokens = -1))
        // 上一次压缩没有让估算值增长足够多 -> 不再重试
        assertFalse(ScriptPluginAgentContext.shouldCompact(estimatedTokens = 600, threshold = 1000, lastAttemptTokens = 500))
        assertTrue(ScriptPluginAgentContext.shouldCompact(estimatedTokens = 2000, threshold = 1000, lastAttemptTokens = 500))
    }

    @Test
    fun estimateTokensIncludesMessagesDraftAndAttachments() {
        val empty = ScriptPluginAgentContext.estimateTokens("", emptyList(), null)
        assertEquals(1, empty)

        val textAttachment = ScriptPluginAgentAttachment(name = "a.txt", path = "/tmp/a.txt", mimeType = "text/plain", size = 1_000L)
        val imageAttachment = ScriptPluginAgentAttachment(name = "a.png", path = "/tmp/a.png", mimeType = "image/png", size = 8_000L)
        val withText = ScriptPluginAgentContext.estimateTokens(
            "",
            listOf(message("user", "hello", attachments = listOf(textAttachment))),
            null
        )
        val withImage = ScriptPluginAgentContext.estimateTokens(
            "",
            listOf(message("user", "hello", attachments = listOf(imageAttachment))),
            null
        )
        assertTrue("图片应显著增加估算: text=$withText image=$withImage", withImage > withText)
        assertTrue(withImage - withText >= 3_500)

        val draft = ScriptPluginAgentDraft(pluginName = "插件", pluginId = "id", infoProp = "", mainJava = "", summary = "摘要")
        val withDraft = ScriptPluginAgentContext.estimateTokens("", emptyList(), draft)
        assertTrue(withDraft > 64)
    }
}
