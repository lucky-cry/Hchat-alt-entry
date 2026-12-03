package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.fail

/** 统一补丁解析回归：新增/删除/更新/移动与非法补丁拒绝。 */
class ScriptPluginAgentUnifiedPatchTest {
    private fun plan(patch: String, files: MutableMap<String, String> = mutableMapOf()) =
        ScriptPluginAgentUnifiedPatch.plan(
            patch,
            normalizePath = { it.trim() },
            readText = { path -> files[path] }
        )

    @Test
    fun addFileProducesContent() {
        val result = plan("""
            *** Begin Patch
            *** Add File: b.txt
            +hello
            +world
            *** End Patch
        """.trimIndent())
        val change = result.changes.single()
        assertEquals("b.txt", change.path)
        assertEquals("hello\nworld\n", change.content)
        assertEquals("add", change.operation)
    }

    @Test
    fun deleteFileRequiresExistingFile() {
        val files = mutableMapOf("a.txt" to "x\n")
        val result = plan("""
            *** Begin Patch
            *** Delete File: a.txt
            *** End Patch
        """.trimIndent(), files)
        assertNull(result.changes.single().content)
        assertEquals("delete", result.changes.single().operation)
    }

    @Test
    fun updateHunkReplacesLines() {
        val files = mutableMapOf("a.txt" to "old\n")
        val result = plan("""
            *** Begin Patch
            *** Update File: a.txt
            @@
            -old
            +new
            *** End Patch
        """.trimIndent(), files)
        val change = result.changes.single()
        assertEquals("update", change.operation)
        assertEquals("new\n", change.content)
    }

    @Test
    fun moveProducesSourceAndDestinationChanges() {
        val files = mutableMapOf("a.txt" to "content\n")
        val result = plan("""
            *** Begin Patch
            *** Update File: a.txt
            *** Move to: c.txt
            *** End Patch
        """.trimIndent(), files)
        assertEquals(2, result.changes.size)
        val source = result.changes.first { it.operation == "move-source" }
        val target = result.changes.first { it.operation == "move" }
        assertNull(source.content)
        assertEquals("c.txt", target.path)
        assertEquals("content\n", target.content)
    }

    @Test
    fun rejectsMalformedPatches() {
        fun message(patch: String, files: MutableMap<String, String> = mutableMapOf()): String {
            return try {
                plan(patch, files)
                fail("应当抛出异常")
                ""
            } catch (error: RuntimeException) {
                error.message.orEmpty()
            }
        }
        assertTrue(message("*** Add File: b.txt\n*** End Patch").contains("Begin Patch"))
        assertTrue(message("*** Begin Patch\n*** Delete File: missing.txt\n*** End Patch").contains("不存在"))
        assertTrue(message("*** Begin Patch\n*** Add File: a.txt\n+dup\n*** End Patch",
            mutableMapOf("a.txt" to "x\n")).contains("已存在"))
        assertTrue(message("*** Begin Patch\n*** Update File: missing.txt\n@@\n-x\n+y\n*** End Patch")
            .contains("不存在"))
        assertTrue(message("*** Begin Patch\n*** Unknown: x\n*** End Patch").contains("未知"))
        assertTrue(message("*** Begin Patch\n*** Update File: a.txt\n*** End Patch",
            mutableMapOf("a.txt" to "x\n")).contains("缺少补丁区块"))
    }

    @Test
    fun moveWithHunkAppliesChangesBeforeMoving() {
        val files = mutableMapOf("a.txt" to "old\n")
        val result = plan("""
            *** Begin Patch
            *** Update File: a.txt
            *** Move to: b.txt
            @@
            -old
            +new
            *** End Patch
        """.trimIndent(), files)
        val target = result.changes.first { it.operation == "move" }
        assertEquals("b.txt", target.path)
        assertEquals("new\n", target.content)
    }

    @Test
    fun sequentialUpdatesToSameFileSeeOverlayContent() {
        val files = mutableMapOf("a.txt" to "one\n")
        val result = plan("""
            *** Begin Patch
            *** Update File: a.txt
            @@
            -one
            +two
            *** Update File: a.txt
            @@
            -two
            +three
            *** End Patch
        """.trimIndent(), files)
        assertEquals("three\n", result.changes.single().content)
    }

    @Test
    fun fuzzyWhitespaceMatchIsAllowedWhenUnique() {
        val files = mutableMapOf("a.txt" to "  old\n")
        val result = plan("""
            *** Begin Patch
            *** Update File: a.txt
            @@
            -old
            +new
            *** End Patch
        """.trimIndent(), files)
        assertEquals("new\n", result.changes.single().content)
    }

    @Test
    fun ambiguousWhitespaceMatchIsRejected() {
        val files = mutableMapOf("a.txt" to "  old\ntext\n    old\n")
        val message = try {
            plan("""
                *** Begin Patch
                *** Update File: a.txt
                @@
                -old
                +new
                *** End Patch
            """.trimIndent(), files)
            fail("应当拒绝歧义匹配")
            ""
        } catch (error: RuntimeException) {
            error.message.orEmpty()
        }
        assertTrue(message.contains("找不到匹配上下文"))
    }

    @Test
    fun crlfSourceKeepsCrlfSeparator() {
        val files = mutableMapOf("a.txt" to "old\r\n")
        val result = plan("""
            *** Begin Patch
            *** Update File: a.txt
            @@
            -old
            +new
            *** End Patch
        """.trimIndent(), files)
        assertEquals("new\r\n", result.changes.single().content)
    }

    @Test
    fun addFileWithoutBodyCreatesEmptyFile() {
        val result = plan("""
            *** Begin Patch
            *** Add File: empty.txt
            *** End Patch
        """.trimIndent())
        assertEquals("", result.changes.single().content)
    }

    @Test
    fun moveToExistingTargetIsRejected() {
        val files = mutableMapOf("a.txt" to "x\n", "b.txt" to "y\n")
        val message = try {
            plan("""
                *** Begin Patch
                *** Update File: a.txt
                *** Move to: b.txt
                *** End Patch
            """.trimIndent(), files)
            fail("应当拒绝移动目标已存在")
            ""
        } catch (error: RuntimeException) {
            error.message.orEmpty()
        }
        assertTrue(message.contains("移动目标已存在") || message.contains("已存在"))
    }
}
