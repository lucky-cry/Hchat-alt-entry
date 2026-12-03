package h.Hchat.hooks.items.script.agent

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 本地文件工具回归：图片类型、路径白名单、目录列表、文本/二进制读取。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentLocalFilesTest {
    private val tempDirs = mutableListOf<File>()

    private fun tempDir(): File = Files.createTempDirectory("hchat-local-files-").toFile().also { tempDirs += it }

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun imageMimeTypeUsesDeclaredThenExtension() {
        assertEquals("image/custom", ScriptPluginAgentLocalFiles.imageMimeType("a.bin", "image/custom"))
        assertEquals("image/jpeg", ScriptPluginAgentLocalFiles.imageMimeType("a.jpg"))
        assertEquals("image/jpeg", ScriptPluginAgentLocalFiles.imageMimeType("a.JPEG"))
        assertEquals("image/png", ScriptPluginAgentLocalFiles.imageMimeType("a.png"))
        assertEquals("image/webp", ScriptPluginAgentLocalFiles.imageMimeType("a.webp"))
        assertEquals("image/gif", ScriptPluginAgentLocalFiles.imageMimeType("a.gif"))
        assertEquals("", ScriptPluginAgentLocalFiles.imageMimeType("a.txt"))
        assertEquals("", ScriptPluginAgentLocalFiles.imageMimeType("noext"))
    }

    @Test
    fun readRequestedReadsTextInsideAllowedRoot() {
        val root = tempDir()
        val file = File(root, "note.txt").apply { writeText("hello world") }
        val result = ScriptPluginAgentLocalFiles.readRequested(file.path, listOf(root))
        assertTrue(result.context.contains("hello world"))
        assertTrue(result.context.contains("<local_file path="))
        assertTrue(result.notes.any { it.startsWith("读取文件") })
        assertTrue(result.imagePaths.isEmpty())
    }

    @Test
    fun readRequestedRejectsOutsideAllowedRoot() {
        val root = tempDir()
        val outsideDir = tempDir()
        val outside = File(outsideDir, "secret.txt").apply { writeText("secret") }
        val result = ScriptPluginAgentLocalFiles.readRequested(outside.path, listOf(root))
        assertTrue(result.context.contains("只能读取用户消息中明确提供的路径"))
        assertTrue(result.context.contains("读取失败") || result.notes.any { it.startsWith("读取失败") })
    }

    @Test
    fun readRequestedListsDirectorySortedWithDirsFirst() {
        val root = tempDir()
        File(root, "b.txt").writeText("b")
        File(root, "a-dir").mkdirs()
        File(root, "a.txt").writeText("a")
        val result = ScriptPluginAgentLocalFiles.readRequested(root.path, listOf(root))
        assertTrue(result.notes.any { it.startsWith("读取目录") })
        val context = result.context
        assertTrue(context.contains("a-dir/"))
        assertTrue(context.contains("a.txt"))
        assertTrue(context.contains("b.txt"))
        assertTrue(context.indexOf("a-dir/") < context.indexOf("a.txt"))
    }

    @Test
    fun binaryFileIsMarkedNotRead() {
        val root = tempDir()
        val binary = File(root, "data.bin").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val result = ScriptPluginAgentLocalFiles.readRequested(binary.path, listOf(root))
        assertTrue(result.context.contains("二进制文件"))
        assertTrue(result.notes.any { it.startsWith("检查文件") })
    }

    @Test
    fun imageFileIsReturnedAsImagePath() {
        val root = tempDir()
        val image = File(root, "photo.png").apply { writeBytes(ByteArray(64) { 1 }) }
        val result = ScriptPluginAgentLocalFiles.readRequested(image.path, listOf(root))
        assertEquals(listOf(image.canonicalPath), result.imagePaths)
        assertTrue(result.context.contains("图片，类型=image/png"))
    }

    @Test
    fun extractMentionedPathsFindsPathTokens() {
        // 提取的是"路径样式"的 token，不要求路径真的存在（存在性由读取阶段判定）
        val paths = ScriptPluginAgentLocalFiles.extractMentionedPaths(
            "请读取 /storage/emulated/0/Download/示例.txt 和 /sdcard/other.bin"
        ).map { it.path }
        assertTrue(paths.any { it.endsWith("示例.txt") })
        assertTrue(paths.any { it.endsWith("other.bin") })
        assertTrue(ScriptPluginAgentLocalFiles.extractMentionedPaths("").isEmpty())
    }

    @Test
    fun missingFileProducesNotFoundSection() {
        val root = tempDir()
        val target = File(root, "missing.txt")
        val result = ScriptPluginAgentLocalFiles.readRequested(target.path, listOf(root))
        assertTrue(result.context.contains("文件不存在"))
    }
}
