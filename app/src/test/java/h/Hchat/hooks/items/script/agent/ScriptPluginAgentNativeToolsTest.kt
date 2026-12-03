package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 原生工具回归：provider 元数据、字段读取、名称解析与工具 JSON 生成。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentNativeToolsTest {
    @Test
    fun providerMetadataOnlyWhenExtraContentPresent() {
        assertEquals("", ScriptPluginAgentNativeTools.openAiToolProviderMetadata(JSONObject()))
        val metadata = JSONObject(
            ScriptPluginAgentNativeTools.openAiToolProviderMetadata(
                JSONObject().put("extra_content", JSONObject().put("google", JSONObject().put("thought", true)))
            )
        )
        assertTrue(metadata.getJSONObject("extra_content").getJSONObject("google").getBoolean("thought"))
    }

    @Test
    fun toolCallStringNormalizesNullAndObjects() {
        assertEquals("", ScriptPluginAgentNativeTools.toolCallString(null, "x"))
        assertEquals("", ScriptPluginAgentNativeTools.toolCallString(JSONObject().put("x", JSONObject.NULL), "x"))
        assertEquals("", ScriptPluginAgentNativeTools.toolCallString(JSONObject().put("x", "null"), "x"))
        assertEquals("text", ScriptPluginAgentNativeTools.toolCallString(JSONObject().put("x", "text"), "x"))
        assertEquals("42", ScriptPluginAgentNativeTools.toolCallString(JSONObject().put("x", 42), "x"))
        assertEquals(
            "{\"a\":1}",
            ScriptPluginAgentNativeTools.toolCallString(JSONObject().put("x", JSONObject().put("a", 1)), "x")
        )
    }

    @Test
    fun resolveBindingMatchesExactNames() {
        val bindings = listOf(
            NativeToolBinding("hchat_workspace_list_files", "workspace", "list_files"),
            NativeToolBinding("hchat_reverse_probe", "reverse", "probe")
        )
        assertEquals("hchat_workspace_list_files", ScriptPluginAgentNativeTools.resolveNativeToolBinding(
            bindings, "hchat_workspace_list_files"
        )?.protocolName)
        assertEquals("hchat_workspace_list_files", ScriptPluginAgentNativeTools.resolveNativeToolBinding(
            bindings, "list_files"
        )?.protocolName)
        assertNull(ScriptPluginAgentNativeTools.resolveNativeToolBinding(bindings, "  "))
    }

    @Test
    fun resolveBindingUsesCanonicalNameAfterPrefixes() {
        val bindings = listOf(NativeToolBinding("hchat_workspace_read_file", "workspace", "read_file"))
        assertEquals(
            "hchat_workspace_read_file",
            ScriptPluginAgentNativeTools.resolveNativeToolBinding(bindings, "functions.hchat_workspace_read_file")?.protocolName
        )
        assertEquals(
            "hchat_workspace_read_file",
            ScriptPluginAgentNativeTools.resolveNativeToolBinding(bindings, "hchat-workspace-read-file")?.protocolName
        )
        assertNull(ScriptPluginAgentNativeTools.resolveNativeToolBinding(bindings, "unknown"))
    }

    @Test
    fun toolsJsonIncludesCatalogAndSyntheticTools() {
        val workspaceCatalog = JSONObject().put(
            "tools",
            JSONArray().put(
                JSONObject()
                    .put("name", "list_files")
                    .put("description", "列出文件")
                    .put("inputSchema", JSONObject().put("type", "object"))
            )
        ).toString()
        val request = ScriptPluginAgentRequest(
            existing = null,
            messages = emptyList(),
            currentDraft = null,
            workspaceToolsContext = workspaceCatalog
        )
        val bindings = listOf(
            NativeToolBinding("hchat_workspace_list_files", "workspace", "list_files"),
            NativeToolBinding("hchat_read_file", "file", "read_file")
        )
        val tools = ScriptPluginAgentNativeTools.nativeToolsJson(request, bindings)
        assertEquals(2, tools.length())
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getJSONObject("function").optString("name") }
        assertTrue(names.contains("hchat_workspace_list_files"))
        assertTrue(names.contains("hchat_read_file"))
        val listTool = tools.getJSONObject(names.indexOf("hchat_workspace_list_files"))
        assertEquals("列出文件", listTool.getJSONObject("function").optString("description"))
    }
}
