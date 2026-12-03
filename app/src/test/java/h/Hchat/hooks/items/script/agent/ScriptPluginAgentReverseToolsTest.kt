package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 反向工具回归：名称识别与 catalog 一致性（catalog 里的工具必须都能被识别）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentReverseToolsTest {
    @Test
    fun knownToolNamesAcceptPrefixAndLocalAlias() {
        assertTrue(ScriptPluginAgentLocalReverseTools.isKnownToolName("hchat.reverse.open_target_session"))
        assertTrue(ScriptPluginAgentLocalReverseTools.isKnownToolName("local.hchat.reverse.find_methods"))
        assertTrue(ScriptPluginAgentLocalReverseTools.isKnownToolName("hchat.reverse.inspect_method"))
        assertFalse(ScriptPluginAgentLocalReverseTools.isKnownToolName("hchat.reverse.not_a_tool"))
        assertFalse(ScriptPluginAgentLocalReverseTools.isKnownToolName("hchat.workspace.list_files"))
        assertFalse(ScriptPluginAgentLocalReverseTools.isKnownToolName(""))
    }

    @Test
    fun catalogToolsAreConsistentWithKnownNames() {
        val catalog = org.json.JSONObject(ScriptPluginAgentLocalReverseTools.toolCatalog())
        assertTrue(catalog.optString("instructions").isNotBlank())
        val tools = catalog.getJSONArray("tools")
        assertTrue("反向工具目录不能为空", tools.length() >= 10)
        val names = buildSet {
            for (index in 0 until tools.length()) {
                val tool = tools.getJSONObject(index)
                val name = tool.optString("name")
                assertTrue("工具名不能为空", name.isNotBlank())
                assertTrue("工具名必须带 hchat.reverse. 前缀: " + name, name.startsWith("hchat.reverse."))
                assertTrue("工具描述不能为空: " + name, tool.optString("description").isNotBlank())
                assertTrue("工具 schema 必须是对象: " + name, tool.optJSONObject("inputSchema") != null)
                assertTrue("catalog 工具必须能被 isKnownToolName 识别: " + name, ScriptPluginAgentLocalReverseTools.isKnownToolName(name))
                add(name)
            }
        }
        assertTrue(names.contains("hchat.reverse.open_target_session"))
        assertTrue(names.contains("hchat.reverse.find_methods_using_strings"))
        assertTrue(names.contains("hchat.reverse.inspect_method"))
    }
}
