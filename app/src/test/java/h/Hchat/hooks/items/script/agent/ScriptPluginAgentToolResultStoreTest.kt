package h.Hchat.hooks.items.script.agent

import android.content.Context
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 工具结果分页回归：短结果直通、长结果落盘/分页/读取/删除与非法 handle。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentToolResultStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val session = "test-session"

    @After
    fun tearDown() {
        ScriptPluginAgentToolResultStore.deleteSession(context, session)
    }

    @Test
    fun shortResultIsReturnedDirectly() {
        val stored = ScriptPluginAgentToolResultStore.store(context, session, "hello")
        assertFalse(stored.truncated)
        assertEquals("hello", stored.modelContent)
        assertEquals("hello", stored.preview)
        assertEquals("", stored.handle)
        assertEquals(0, stored.nextOffset)
    }

    @Test
    fun alreadyPagedResultPassesThrough() {
        val content = "x".repeat(50_000)
        val stored = ScriptPluginAgentToolResultStore.store(context, session, content, alreadyPaged = true)
        assertFalse(stored.truncated)
        assertEquals(content, stored.modelContent)
        assertEquals("", stored.handle)
    }

    @Test
    fun longResultIsPersistedAndPaged() {
        val content = (1..5_000).joinToString("\n") { "line$it" }
        assertTrue(content.length > ScriptPluginAgentToolResultStore.DEFAULT_PAGE_CHARS)
        val stored = ScriptPluginAgentToolResultStore.store(context, session, content)
        assertTrue(stored.truncated)
        assertTrue(stored.handle.contains(":"))
        assertEquals(content.length, stored.totalChars)
        assertEquals(ScriptPluginAgentToolResultStore.DEFAULT_PAGE_CHARS, stored.nextOffset)
        assertTrue(stored.preview.contains("完整内容可分页读取"))
        assertTrue(stored.modelContent.contains(stored.handle))
        assertTrue(stored.modelContent.contains("line1"))
    }

    @Test
    fun readPageReturnsRequestedSlice() {
        val content = (1..4_000).joinToString("\n") { "row-" + it.toString().padStart(4, '0') }
        val stored = ScriptPluginAgentToolResultStore.store(context, session, content)
        val first = ScriptPluginAgentToolResultStore.readPage(context, JSONObject().put("handle", stored.handle))
        assertTrue("first=" + first.take(200), first.contains(stored.handle))

        val offset = JSONObject()
            .put("handle", stored.handle)
            .put("offset", stored.nextOffset)
            .put("max_chars", 2_000)
        val second = ScriptPluginAgentToolResultStore.readPage(context, offset)
        assertTrue(second.contains(stored.handle))

        val all = ScriptPluginAgentToolResultStore.readAll(context, stored.handle).getOrThrow()
        assertEquals(content, all)
    }

    @Test
    fun invalidHandlesAreRejected() {
        assertTrue(ScriptPluginAgentToolResultStore.readPage(context, JSONObject()).contains("handle 为空"))
        assertTrue(
            ScriptPluginAgentToolResultStore.readPage(context, JSONObject().put("handle", "missing:abc"))
                .contains("不存在")
        )
        assertTrue(ScriptPluginAgentToolResultStore.readAll(context, "bad-handle").isFailure)
        assertTrue(ScriptPluginAgentToolResultStore.readAll(context, "../../etc:passwd").isFailure)
    }

    @Test
    fun deleteHandleAndSessionRemoveFiles() {
        val content = "y".repeat(30_000)
        val stored = ScriptPluginAgentToolResultStore.store(context, session, content)
        val readBack = ScriptPluginAgentToolResultStore.readAll(context, stored.handle)
        assertTrue("handle=" + stored.handle + " err=" + readBack.exceptionOrNull(), readBack.isSuccess)
        ScriptPluginAgentToolResultStore.deleteHandle(context, stored.handle)
        assertTrue(ScriptPluginAgentToolResultStore.readAll(context, stored.handle).isFailure)

        val another = ScriptPluginAgentToolResultStore.store(context, session, content)
        assertTrue(ScriptPluginAgentToolResultStore.readAll(context, another.handle).isSuccess)
        ScriptPluginAgentToolResultStore.deleteSession(context, session)
        assertTrue(ScriptPluginAgentToolResultStore.readAll(context, another.handle).isFailure)
    }
}
