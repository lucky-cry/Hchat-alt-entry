package h.Hchat.hooks.items.script.agent

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 技能存储回归：SKILL.md 校验、新增/更新/删除、启用状态、目录穿越拒绝、文本导入。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentSkillStoreTest {
    private val tempDirs = mutableListOf<File>()

    private fun storeDir(): File {
        // skills-state.json 位于技能目录的父目录，测试必须使用独立的父目录，避免状态跨用例污染
        val parent = Files.createTempDirectory("hchat-skills-").toFile()
        tempDirs += parent
        return File(parent, "skills")
    }

    private fun store(): ScriptPluginAgentSkillStore = ScriptPluginAgentSkillStore(storeDir())

    private fun document(name: String = "demo-skill", description: String = "演示技能") =
        "---\nname: $name\ndescription: $description\n---\n正文".replace("$name", name).replace("$description", description)

    @After
    fun tearDown() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun saveAndListDocument() {
        val store = store()
        val saved = store.saveDocument(null, document())
        assertEquals("demo-skill", saved.id)
        assertEquals("演示技能", saved.description)
        assertTrue(saved.enabled)

        val listed = store.list().single()
        assertEquals("demo-skill", listed.id)
        assertTrue(store.readDocument("demo-skill").contains("正文"))
    }

    @Test
    fun duplicateIdIsRejected() {
        val store = store()
        store.saveDocument(null, document())
        try {
            store.saveDocument(null, document())
            fail("应拒绝重复 ID")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("已存在同 ID"))
        }
    }

    @Test
    fun updateExistingDocument() {
        val store = store()
        store.saveDocument(null, document())
        val updated = store.saveDocument("demo-skill", document(description = "更新后的描述"))
        assertEquals("更新后的描述", updated.description)
        assertTrue(store.readDocument("demo-skill").contains("更新后的描述"))
    }

    @Test
    fun setEnabledPersistsAcrossInstances() {
        val dir = storeDir()
        val first = ScriptPluginAgentSkillStore(dir)
        first.saveDocument(null, document())
        first.setEnabled("demo-skill", false)
        val second = ScriptPluginAgentSkillStore(dir)
        assertFalse(second.list().single().enabled)
        second.setEnabled("demo-skill", true)
        assertTrue(ScriptPluginAgentSkillStore(dir).list().single().enabled)
    }

    @Test
    fun deleteRemovesSkill() {
        val store = store()
        store.saveDocument(null, document())
        store.delete("demo-skill")
        assertTrue(store.list().isEmpty())
        try {
            store.delete("demo-skill")
            fail("应提示技能不存在")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("Skill 不存在"))
        }
    }

    @Test
    fun invalidDocumentsAreRejected() {
        val store = store()
        fun fails(content: String): String = try {
            store.saveDocument(null, content)
            fail("应拒绝无效文档")
            ""
        } catch (error: Exception) {
            error.message.orEmpty()
        }
        assertTrue(fails("正文没有 YAML").contains("YAML"))
        assertTrue(fails("---\nname: Bad Name\ndescription: d\n---\n").contains("name"))
        assertTrue(fails("---\nname: ok\n---\n").contains("description"))
        assertTrue(fails("---\nname: ../evil\ndescription: d\n---\n").contains("name"))
    }

    @Test
    fun importTextStreamCreatesSkill() {
        val store = store()
        val installed = store.importStream(ByteArrayInputStream(document(name = "imported").toByteArray()))
        assertEquals("imported", installed.single().id)
        assertEquals("imported", store.list().single().id)
    }

    @Test
    fun catalogDescribesEnabledValidSkillsOnly() {
        val store = store()
        assertTrue(store.catalog().isEmpty())
        store.saveDocument(null, document())
        assertTrue(store.catalog().contains("demo-skill"))
        store.setEnabled("demo-skill", false)
        assertTrue(store.catalog().isEmpty())
    }
}
