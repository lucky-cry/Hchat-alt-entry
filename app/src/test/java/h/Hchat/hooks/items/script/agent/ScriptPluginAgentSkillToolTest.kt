package h.Hchat.hooks.items.script.agent

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 技能工具回归：list 分页、read 分页/停用/路径穿越/目录读取。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentSkillToolTest {
    private val tempDirs = mutableListOf<File>()

    private fun store(): ScriptPluginAgentSkillStore {
        val parent = Files.createTempDirectory("hchat-skill-tool-").toFile()
        tempDirs += parent
        return ScriptPluginAgentSkillStore(File(parent, "skills"))
    }

    private fun document(name: String, body: String = "正文内容") =
        "---\nname: " + name + "\ndescription: 描述-" + name + "\n---\n" + body

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun listToolPaginatesSkills() {
        val store = store()
        store.saveDocument(null, document("alpha"))
        store.saveDocument(null, document("beta"))
        val first = JSONObject(store.call("hchat.skills.list", JSONObject().put("limit", 1)))
        assertEquals(2, first.getInt("total"))
        assertEquals(1, first.getJSONArray("skills").length())
        assertEquals(1, first.getInt("nextOffset"))
        val second = JSONObject(store.call("hchat.skills.list", JSONObject().put("offset", 1).put("limit", 1)))
        assertTrue(second.isNull("nextOffset"))
        assertEquals("beta", second.getJSONArray("skills").getJSONObject(0).optString("id"))
    }

    @Test
    fun listToolRejectsInvalidLimit() {
        val store = store()
        try {
            store.call("hchat.skills.list", JSONObject().put("limit", 0))
            fail("应拒绝非法 limit")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("limit"))
        }
    }

    @Test
    fun readToolReturnsPagedText() {
        val store = store()
        store.saveDocument(null, document("alpha", body = "abcdefghij"))
        val page = JSONObject(
            store.call("hchat.skills.read", JSONObject().put("skill_id", "alpha").put("offset", 0).put("max_chars", 5))
        )
        assertEquals("text", page.optString("type"))
        assertEquals("alpha", page.optString("skillId"))
        assertEquals(5, page.optInt("nextOffset"))
        assertEquals(5, page.optString("content").length)
        assertTrue(page.optString("content").startsWith("---"))
        assertTrue(page.getJSONArray("files").length() >= 1)
    }

    @Test
    fun readToolRejectsDisabledAndTraversal() {
        val store = store()
        store.saveDocument(null, document("alpha"))
        store.setEnabled("alpha", false)
        try {
            store.call("hchat.skills.read", JSONObject().put("skill_id", "alpha"))
            fail("停用技能不应可读")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("已停用"))
        }
        store.setEnabled("alpha", true)
        try {
            store.call("hchat.skills.read", JSONObject().put("skill_id", "alpha").put("path", "../escape"))
            fail("路径穿越应被拒绝")
        } catch (error: IllegalArgumentException) {
            val message = error.message.orEmpty()
            assertTrue(message.contains("越界") || message.contains("无效"))
        }
    }

    @Test
    fun readToolSupportsDirectoryListing() {
        val store = store()
        store.saveDocument(null, document("alpha"))
        val directory = JSONObject(
            store.call("hchat.skills.read", JSONObject().put("skill_id", "alpha").put("path", "."))
        )
        assertEquals("directory", directory.optString("type"))
        assertTrue(directory.getJSONArray("files").length() >= 1)
        assertTrue(directory.getBoolean("readOnly"))
        assertTrue(!directory.getBoolean("scriptsExecuted"))
    }
}
