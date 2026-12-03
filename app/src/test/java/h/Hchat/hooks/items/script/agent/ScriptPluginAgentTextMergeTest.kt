package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 流式文本合并回归：增量/累计两种服务端格式的拼接与"已发布前缀"计算。 */
class ScriptPluginAgentTextMergeTest {
    @Test
    fun appendStreamHandlesEmptySameAndPrefixCases() {
        assertEquals("abc", ScriptPluginAgentTextMerge.appendStream("abc", ""))
        assertEquals("abc", ScriptPluginAgentTextMerge.appendStream("", "abc"))
        assertEquals("abc", ScriptPluginAgentTextMerge.appendStream("abc", "abc"))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.appendStream("abc", "abcdef"))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.appendStream("abcdef", "abc"))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.appendStream("abc", "def"))
    }

    @Test
    fun mergeReplyDelegatesToAppendStream() {
        assertEquals("abcdef", ScriptPluginAgentTextMerge.mergeReply("abc", "def"))
        assertEquals("abc", ScriptPluginAgentTextMerge.mergeReply("abc", ""))
    }

    @Test
    fun appendOnlyDeltaReturnsOnlyNewText() {
        assertEquals("", ScriptPluginAgentTextMerge.appendOnlyDelta("abc", ""))
        assertEquals("", ScriptPluginAgentTextMerge.appendOnlyDelta("abc", "abc"))
        assertEquals("", ScriptPluginAgentTextMerge.appendOnlyDelta("abcdef", "abc"))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.appendOnlyDelta("", "abcdef"))
        assertEquals("def", ScriptPluginAgentTextMerge.appendOnlyDelta("abc", "abcdef"))
        assertEquals("def", ScriptPluginAgentTextMerge.appendOnlyDelta("abc", "def"))
    }

    @Test
    fun streamRevisionRequiresLengthThreshold() {
        assertFalse(ScriptPluginAgentTextMerge.isStreamRevision("", "abc"))
        assertFalse(ScriptPluginAgentTextMerge.isStreamRevision("abc", ""))
        assertFalse(ScriptPluginAgentTextMerge.isStreamRevision("abc", "abcdef"))
        assertFalse(ScriptPluginAgentTextMerge.isStreamRevision("abcdef", "abc"))
        val long = "x".repeat(40)
        assertTrue(ScriptPluginAgentTextMerge.isStreamRevision(long, "y".repeat(40)))
        assertFalse(ScriptPluginAgentTextMerge.isStreamRevision(long, "y".repeat(10)))
    }

    @Test
    fun mergeCumulativeTextChoosesLongerPrefixOrRevision() {
        assertEquals("abc", ScriptPluginAgentTextMerge.mergeCumulativeText("abc", ""))
        assertEquals("abc", ScriptPluginAgentTextMerge.mergeCumulativeText("", "abc"))
        assertEquals("abc", ScriptPluginAgentTextMerge.mergeCumulativeText("abc", "abc"))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.mergeCumulativeText("abc", "abcdef"))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.mergeCumulativeText("abcdef", "abc"))
        val long = "x".repeat(40)
        assertEquals("y".repeat(40), ScriptPluginAgentTextMerge.mergeCumulativeText(long, "y".repeat(40)))
        assertEquals("abcdef", ScriptPluginAgentTextMerge.mergeCumulativeText("abc", "def"))
    }
}
