package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 统一 diff 生成回归：新增/删除/修改/无行级变化/多 hunk/CRLF 归一化。 */
class ScriptPluginAgentUnifiedDiffTest {
    private fun diff(path: String, before: String?, after: String?) =
        ScriptPluginAgentUnifiedDiff.textDiff(path, before, after)

    @Test
    fun addFileUsesDevNullAndAddLines() {
        val text = diff("new.txt", null, "a\nb\n")
        assertTrue(text.startsWith("diff --git a/new.txt b/new.txt"))
        assertTrue(text.contains("--- /dev/null"))
        assertTrue(text.contains("+++ b/new.txt"))
        assertTrue(text.contains("@@ -0,0 +1,2 @@"))
        assertTrue(text.contains("+a"))
        assertTrue(text.contains("+b"))
    }

    @Test
    fun deleteFileEmitsRemovedLines() {
        val text = diff("old.txt", "a\nb\n", null)
        assertTrue(text.contains("--- a/old.txt"))
        assertTrue(text.contains("+++ /dev/null"))
        assertTrue(text.contains("@@ -1,2 +0,0 @@"))
        assertTrue(text.contains("-a"))
        assertTrue(text.contains("-b"))
    }

    @Test
    fun modifyMiddleLineKeepsContext() {
        val text = diff("m.txt", "a\nb\nc\n", "a\nB\nc\n")
        assertTrue(text.contains("@@ -1,3 +1,3 @@"))
        assertTrue(text.contains(" a"))
        assertTrue(text.contains("-b"))
        assertTrue(text.contains("+B"))
        assertTrue(text.contains(" c"))
    }

    @Test
    fun identicalTextReportsNoLineLevelChange() {
        val text = diff("same.txt", "same\n", "same\n")
        assertTrue(text.contains("File bytes changed without line-level text changes"))
    }

    @Test
    fun emptyFilesReportNoLineLevelChange() {
        val text = diff("empty.txt", "", "")
        assertTrue(text.contains("File bytes changed without line-level text changes"))
    }

    @Test
    fun crlfInputsAreNormalizedBeforeDiff() {
        val text = diff("crlf.txt", "a\r\nb\r\n", "a\nB\n")
        assertTrue(text.contains("-b"))
        assertTrue(text.contains("+B"))
    }

    @Test
    fun distantChangesProduceMultipleHunks() {
        val before = (1..20).joinToString("\n") { "line$it" } + "\n"
        val after = before
            .replace("line2\n", "line2changed\n")
            .replace("line18\n", "line18changed\n")
        val text = diff("multi.txt", before, after)
        assertEquals(2, Regex("(?m)^@@ ").findAll(text).count())
        assertTrue(text.contains("-line2"))
        assertTrue(text.contains("+line2changed"))
        assertTrue(text.contains("-line18"))
        assertTrue(text.contains("+line18changed"))
    }
}
