package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 脚本 Agent 校验器回归：目录名清理、代码栅栏剥离、必填项/进程/路径/风险检查。 */
class ScriptPluginAgentValidatorTest {
    private fun draft(
        name: String = "测试插件",
        id: String = "test_plugin",
        info: String = "name=测试插件\nversion=1.0\nauthor=tester\nprocess=main",
        code: String = "void onLoad() { }",
        summary: String = " 摘要 "
    ) = ScriptPluginAgentDraft(name, id, info, code, summary)

    private fun messages(draft: ScriptPluginAgentDraft) =
        ScriptPluginAgentValidator.validate(draft).issues.map { it.message }

    @Test
    fun safePluginIdReplacesIllegalCharsAndTrims() {
        assertEquals("a_b_c", ScriptPluginAgentValidator.safePluginId(" a/b:c "))
        assertEquals("版本_1", ScriptPluginAgentValidator.safePluginId("版本 1"))
        assertEquals("x", ScriptPluginAgentValidator.safePluginId("...x..."))
        assertEquals("ai_plugin", ScriptPluginAgentValidator.safePluginId("   "))
        assertEquals(64, ScriptPluginAgentValidator.safePluginId("a".repeat(100)).length)
    }

    @Test
    fun cleanFencedTextStripsMarkdownFence() {
        assertEquals("line1\nline2", ScriptPluginAgentValidator.cleanFencedText("```java\nline1\nline2\n```"))
        assertEquals("plain", ScriptPluginAgentValidator.cleanFencedText("plain"))
        assertEquals("", ScriptPluginAgentValidator.cleanFencedText("```\n```"))
    }

    @Test
    fun normalizeFillsIdFromInfoNameAndTrimsFields() {
        val normalized = ScriptPluginAgentValidator.normalize(
            draft(id = "", info = "```properties\nname=信息名\nversion=1\nauthor=a\nprocess=main\n```", code = "```\nvoid onLoad() { }\n```")
        )
        assertEquals("测试插件", normalized.pluginName)
        assertEquals("测试插件", normalized.pluginId)
        assertFalse(normalized.mainJava.contains("```"))
        assertEquals("摘要", normalized.summary)

        val fromInfo = ScriptPluginAgentValidator.normalize(draft(name = " ", id = ""))
        assertEquals("测试插件", fromInfo.pluginName)
        assertEquals("测试插件", fromInfo.pluginId)
    }

    @Test
    fun validDraftHasNoErrors() {
        val issues = ScriptPluginAgentValidator.validate(draft()).issues
        assertTrue(issues.none { it.level == ScriptPluginAgentIssueLevel.ERROR })
    }

    @Test
    fun invalidDraftReportsExpectedErrors() {
        val messages = messages(draft(id = "bad/id", info = "name=\nversion=\nprocess=weird", code = ""))
        assertTrue(messages.any { it.contains("插件目录名包含路径") })
        assertTrue(messages.any { it.contains("main.java 不能为空") })
        assertTrue(messages.any { it.contains("info.prop 缺少 name") })
        assertTrue(messages.any { it.contains("info.prop 缺少 version") })
        assertTrue(messages.any { it.contains("info.prop 缺少 author") })
        assertTrue(messages.any { it.contains("process 只支持") })
    }

    @Test
    fun unsafeAbsolutePathIsError() {
        val messages = messages(draft(code = "void onLoad() { new File(\"/tmp/x\"); }"))
        assertTrue(messages.any { it.contains("绝对路径") })
    }

    @Test
    fun riskyCallsProduceWarnings() {
        val issues = ScriptPluginAgentValidator.validate(draft(
            code = "void onLoad() { Runtime.getRuntime().exec(\"ls\"); new java.net.URL(\"http://x\"); }"
        )).issues
        assertTrue(issues.any { it.message.contains("执行系统进程") })
        assertTrue(issues.any { it.message.contains("网络访问") })
        assertTrue(issues.filter { it.risky }.isNotEmpty())
        assertTrue(issues.none { it.level == ScriptPluginAgentIssueLevel.ERROR })
    }

    @Test
    fun additionalCodeIssuesArePrefixedWithPath() {
        val issues = ScriptPluginAgentValidator.validateAdditionalCode(
            "extra/helper.java",
            "class Helper { void run() { Runtime.getRuntime().exec(\"ls\"); } }"
        )
        assertTrue(issues.any { it.message.startsWith("extra/helper.java: ") })
        val riskyPath = ScriptPluginAgentValidator.validateAdditionalCode(
            "extra/other.java",
            "class Other { void run() { new File(\"/data/x\"); } }"
        )
        assertTrue(riskyPath.any { it.message.contains("extra/other.java 包含绝对路径") })
    }

    @Test
    fun validationDeduplicatesIssues() {
        val validation = ScriptPluginAgentValidator.validate(draft(code = "void onLoad() { Runtime.getRuntime().exec(\"ls\"); Runtime.getRuntime().exec(\"ls\"); }"))
        val riskMessages = validation.issues.filter { it.risky }.map { it.message }
        assertEquals(riskMessages.size, riskMessages.distinct().size)
    }
}
