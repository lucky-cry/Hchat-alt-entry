package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 压缩摘要分片回归：上限校验、空输入、分片编号、跨消息合并、代理对不拆分。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentCompactionTest {
    private fun message(role: String, content: String) = ScriptPluginAgentChatMessage(role = role, content = content)

    @Test
    fun rejectsTooSmallChunkLimit() {
        try {
            ScriptPluginAgentCompaction.chunks(listOf(message("user", "hi")), maxChars = 63)
            fail("应拒绝过小的片段上限")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("至少为 64"))
        }
    }

    @Test
    fun emptyMessagesProduceNoChunks() {
        assertTrue(ScriptPluginAgentCompaction.chunks(emptyList()).isEmpty())
    }

    @Test
    fun shortMessageBecomesSingleLabeledChunk() {
        val chunks = ScriptPluginAgentCompaction.chunks(listOf(message("user", "hello")), maxChars = 200)
        assertEquals(1, chunks.size)
        assertTrue(chunks.single().contains("### 消息 1 · 片段 1/1"))
        assertTrue(chunks.single().contains("hello"))
    }

    @Test
    fun longMessageSplitsIntoNumberedPages() {
        val content = "x".repeat(500)
        val chunks = ScriptPluginAgentCompaction.chunks(listOf(message("user", content)), maxChars = 120)
        assertTrue("长消息应拆成多片", chunks.size > 1)
        assertTrue(chunks.all { it.length <= 120 })
        assertTrue(chunks.first().contains("片段 1/"))
        assertTrue(chunks.last().contains("片段 " + chunks.size + "/" + chunks.size))
        // 所有内容字符都被保留
        val joined = chunks.joinToString("").filter { it == 'x' }.length
        assertEquals(500, joined)
    }

    @Test
    fun multipleMessagesShareOrSplitChunks() {
        val two = listOf(message("user", "first"), message("assistant", "second"))
        val combined = ScriptPluginAgentCompaction.chunks(two, maxChars = 400)
        assertEquals(1, combined.size)
        assertTrue(combined.single().contains("消息 1"))
        assertTrue(combined.single().contains("消息 2"))

        val big = listOf(message("user", "a".repeat(150)), message("assistant", "b".repeat(150)))
        val split = ScriptPluginAgentCompaction.chunks(big, maxChars = 200)
        assertTrue(split.size >= 2)
        assertTrue(split.any { it.contains("消息 1") })
        assertTrue(split.any { it.contains("消息 2") })
    }

    @Test
    fun surrogatePairsAreNotSplitAcrossChunks() {
        val emoji = "😀"
        val content = "a".repeat(80) + emoji + "b".repeat(80)
        val chunks = ScriptPluginAgentCompaction.chunks(listOf(message("user", content)), maxChars = 100)
        chunks.forEach { chunk ->
            assertTrue("片段不应以高代理项结尾", chunk.isEmpty() || !chunk.last().isHighSurrogate())
            assertTrue("片段不应以低代理项开头", chunk.isEmpty() || !chunk.first().isLowSurrogate())
        }
        val count = chunks.joinToString("").count { it == emoji[0] || it == emoji[1] }
        assertEquals(2, count)
    }

}
