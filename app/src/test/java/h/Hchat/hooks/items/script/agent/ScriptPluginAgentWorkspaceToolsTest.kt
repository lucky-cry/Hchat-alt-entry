package h.Hchat.hooks.items.script.agent

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 工作区工具回归：名称识别、写入审批、工作区变异与预检工具分类，catalog 结构完整。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentWorkspaceToolsTest {
    @Test
    fun knownToolNamesAcceptPrefixAndLocalAlias() {
        assertTrue(ScriptPluginAgentWorkspaceTools.isKnownToolName("hchat.workspace.list_files"))
        assertTrue(ScriptPluginAgentWorkspaceTools.isKnownToolName("local.hchat.workspace.read_file"))
        assertTrue(ScriptPluginAgentWorkspaceTools.isKnownToolName("hchat.workspace.apply_patch"))
        assertFalse(ScriptPluginAgentWorkspaceTools.isKnownToolName("hchat.workspace.unknown_tool"))
        assertFalse(ScriptPluginAgentWorkspaceTools.isKnownToolName("hchat.reverse.something"))
        assertFalse(ScriptPluginAgentWorkspaceTools.isKnownToolName(""))
    }

    @Test
    fun writeApprovalOnlyForMutatingEdits() {
        listOf("write_file", "apply_patch", "replace_text", "run_shell", "run_command").forEach { name ->
            assertTrue("应要求写入审批: " + name, ScriptPluginAgentWorkspaceTools.requiresWriteApproval(name))
            assertTrue(
                "带前缀也应要求审批: " + name,
                ScriptPluginAgentWorkspaceTools.requiresWriteApproval("hchat.workspace." + name)
            )
        }
        listOf("list_files", "read_file", "search_files", "show_diff", "workspace_status").forEach { name ->
            assertFalse("不应要求写入审批: " + name, ScriptPluginAgentWorkspaceTools.requiresWriteApproval(name))
        }
    }

    @Test
    fun mutatingToolsAreClassified() {
        listOf("create_directory", "write_file", "apply_patch", "replace_text", "run_shell", "move_path", "delete_path", "restore_path", "reset_workspace", "delete_plugin")
            .forEach { assertTrue("应视为修改工作区: " + it, ScriptPluginAgentWorkspaceTools.mutatesWorkspace(it)) }
        listOf("list_files", "read_file", "search_files", "show_diff", "workspace_status", "check_access")
            .forEach { assertFalse("不应视为修改工作区: " + it, ScriptPluginAgentWorkspaceTools.mutatesWorkspace(it)) }
    }

    @Test
    fun preWorkspaceToolsAreLimited() {
        assertTrue(ScriptPluginAgentWorkspaceTools.isPreWorkspaceTool("check_access"))
        assertTrue(ScriptPluginAgentWorkspaceTools.isPreWorkspaceTool("runtime_diagnostics"))
        assertTrue(ScriptPluginAgentWorkspaceTools.isPreWorkspaceTool("hchat.workspace.check_access"))
        assertFalse(ScriptPluginAgentWorkspaceTools.isPreWorkspaceTool("write_file"))
    }

    @Test
    fun catalogIsValidJsonWithDocumentedTools() {
        val catalog = JSONObject(ScriptPluginAgentWorkspaceTools.toolCatalog())
        assertTrue(catalog.optString("instructions").isNotBlank())
        val tools = catalog.getJSONArray("tools")
        assertTrue(tools.length() >= 10)
        val names = buildSet {
            for (index in 0 until tools.length()) {
                val tool = tools.getJSONObject(index)
                val name = tool.optString("name")
                assertTrue("工具名不能为空", name.isNotBlank())
                assertTrue("工具描述不能为空: " + name, tool.optString("description").isNotBlank())
                assertTrue("工具 schema 必须是对象: " + name, tool.optJSONObject("inputSchema") != null)
                add(name)
            }
        }
        assertTrue(names.contains("hchat.workspace.read_file"))
        assertTrue(names.contains("hchat.workspace.apply_patch"))
        assertTrue(names.contains("hchat.workspace.workspace_status"))
    }
}
