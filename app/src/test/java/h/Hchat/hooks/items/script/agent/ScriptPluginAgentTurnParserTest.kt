package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Agent 响应解析回归：内容字段、控制语过滤、部分 JSON 字符串、turn 状态分派。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentTurnParserTest {
    @Test
    fun readContentValueHandlesStringAndArrays() {
        assertEquals("abc", ScriptPluginAgentTurnParser.readContentValue("abc"))
        assertEquals("", ScriptPluginAgentTurnParser.readContentValue(null))
        assertEquals("", ScriptPluginAgentTurnParser.readContentValue(42))
        val array = JSONArray().put(JSONObject().put("text", "a")).put("b")
        assertEquals("ab", ScriptPluginAgentTurnParser.readContentValue(array))
    }

    @Test
    fun controlRepliesAreDetected() {
        assertTrue(ScriptPluginAgentTurnParser.isControlReply("准备调用工具"))
        assertTrue(ScriptPluginAgentTurnParser.isControlReply("正在联网搜索"))
        assertTrue(ScriptPluginAgentTurnParser.isControlReply(" 正在读取文件 "))
        assertFalse(ScriptPluginAgentTurnParser.isControlReply("这是一段正常回复"))
        assertFalse(ScriptPluginAgentTurnParser.isControlReply(""))
    }

    @Test
    fun extractPartialStringFieldDecodesEscapesAndUnicode() {
        assertEquals(
            "he said \"hi\"\nline",
            ScriptPluginAgentTurnParser.extractPartialStringField(
                """{"reply":"he said \"hi\"\nline"}""",
                "reply"
            )
        )
        assertEquals(
            "你好	世界",
            ScriptPluginAgentTurnParser.extractPartialStringField(
                """{"reply":"\u4f60\u597d\t\u4e16\u754c"}""",
                "reply"
            )
        )
        // 流式未闭合字符串返回已收到的部分
        assertEquals("partial", ScriptPluginAgentTurnParser.extractPartialStringField("""{"reply":"partial""", "reply"))
        assertNull(ScriptPluginAgentTurnParser.extractPartialStringField("""{"other":"x"}""", "reply"))
        assertNull(ScriptPluginAgentTurnParser.extractPartialStringField("""{"reply":123}""", "reply"))
    }

    @Test
    fun streamUpdateFiltersControlReplyAndKeepsProgress() {
        val update = ScriptPluginAgentTurnParser.streamUpdate(
            """{"reply":"正在读取文件","progress":"读取中"}""",
            "思考"
        )
        assertEquals("", update.reply)
        assertEquals("读取中", update.progress)
        assertEquals("思考", update.reasoning)

        val normal = ScriptPluginAgentTurnParser.streamUpdate("""{"reply":"你好"}""", "")
        assertEquals("你好", normal.reply)
    }

    @Test
    fun parseTurnDispatchesKnownLocalTool() {
        val turn = ScriptPluginAgentTurnParser.parseTurn(
            """{"status":"mcp","reply":"hi","progress":"p","targetPluginId":"id","title":"t",
               "searchQuery":"q","mcpToolName":"hchat.workspace.list_files","mcpArguments":"{\"path\":\".\"}"}"""
        )
        assertEquals("local_tool", turn.status)
        assertEquals("hi", turn.reply)
        assertEquals("p", turn.progress)
        assertEquals("id", turn.targetPluginId)
        assertEquals("hchat.workspace.list_files", turn.localToolName)
        assertEquals("{\"path\":\".\"}", turn.localToolArguments)
    }

    @Test
    fun parseTurnKeepsUnknownMcpToolAsMcp() {
        val turn = ScriptPluginAgentTurnParser.parseTurn(
            """{"status":"mcp","mcpToolName":"unknown.tool","mcpArguments":"{}"}"""
        )
        assertEquals("mcp", turn.status)
        assertEquals("unknown.tool", turn.mcpToolName)
        assertEquals("{}", turn.mcpArguments)
    }

    @Test
    fun parseTurnHandlesSearchAndInspect() {
        val search = ScriptPluginAgentTurnParser.parseTurn(
            """{"status":"search","searchQuery":"关键词","progress":"检索中"}"""
        )
        assertEquals("search", search.status)
        assertEquals("关键词", search.searchQuery)
        val inspect = ScriptPluginAgentTurnParser.parseTurn("""{"status":"inspect"}""")
        assertEquals("inspect", inspect.status)
        assertTrue(inspect.reply.isNotBlank())
    }

    @Test
    fun malformedJsonThrowsParseException() {
        val error = try {
            ScriptPluginAgentTurnParser.parseTurn("not json at all")
            null
        } catch (error: AgentResponseParseException) {
            error
        }
        assertTrue(error != null)
    }

    @Test
    fun knownLocalToolNamesAreRecognized() {
        assertTrue(ScriptPluginAgentTurnParser.isKnownLocalToolName("hchat.workspace.list_files"))
        assertTrue(ScriptPluginAgentTurnParser.isKnownLocalToolName("local.hchat.workspace.read_file"))
        assertFalse(ScriptPluginAgentTurnParser.isKnownLocalToolName("hchat.workspace.not_a_tool"))
        assertFalse(ScriptPluginAgentTurnParser.isKnownLocalToolName(""))
    }

    @Test
    fun extractPartialJsonValueHandlesObjectsAndStrings() {
        assertEquals(
            "{\"path\":\".\"}",
            ScriptPluginAgentTurnParser.extractPartialJsonValue("""{"arguments":{"path":"."}}""", "arguments")
        )
        assertEquals(
            "plain",
            ScriptPluginAgentTurnParser.extractPartialJsonValue("""{"arguments":"plain"}""", "arguments")
        )
        assertNull(ScriptPluginAgentTurnParser.extractPartialJsonValue("""{"other":1}""", "arguments"))
        assertNull(ScriptPluginAgentTurnParser.extractPartialJsonValue("""{"arguments":123}""", "arguments"))
        // 未闭合对象返回已收到的部分
        val partial = ScriptPluginAgentTurnParser.extractPartialJsonValue("""{"arguments":{"a":1""", "arguments")
        assertTrue(partial != null && partial.startsWith("{") && partial.contains("\"a\":1"))
    }

    @Test
    fun recoversLocalToolTurnFromDirectFields() {
        val turn = ScriptPluginAgentTurnParser.recoverLocalToolTurn(
            """{"status":"local_tool","localToolName":"hchat.workspace.list_files",
               "localToolArguments":"{\"path\":\".\"}","reply":"好的","progress":"p"}"""
        )
        val recovered = requireNotNull(turn)
        assertEquals("local_tool", recovered.status)
        assertEquals("hchat.workspace.list_files", recovered.localToolName)
        assertEquals("{\"path\":\".\"}", recovered.localToolArguments)
        assertEquals("好的", recovered.reply)
        assertEquals("p", recovered.progress)
    }

    @Test
    fun recoversLocalToolTurnFromNestedPayload() {
        val turn = ScriptPluginAgentTurnParser.recoverLocalToolTurn(
            """{"local_tool":{"name":"hchat.workspace.read_file","arguments":"{\"path\":\"a\"}"}}"""
        )
        val recovered = requireNotNull(turn)
        assertEquals("local_tool", recovered.status)
        assertEquals("hchat.workspace.read_file", recovered.localToolName)
        assertEquals("{\"path\":\"a\"}", recovered.localToolArguments)
        assertEquals("完成用户当前插件任务", recovered.taskGoal)
    }

    @Test
    fun recoveryRejectsUnknownToolOrDisallowedStatus() {
        assertNull(
            ScriptPluginAgentTurnParser.recoverLocalToolTurn("""{"localToolName":"unknown.tool"}""")
        )
        assertNull(
            ScriptPluginAgentTurnParser.recoverLocalToolTurn(
                """{"status":"ready","localToolName":"hchat.workspace.list_files"}"""
            )
        )
    }
}
