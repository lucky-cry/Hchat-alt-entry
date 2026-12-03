package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Agent JSON 容错解析回归：栅栏/前后文本/尾逗号/控制字符、内容与推理提取。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentJsonTest {
    private fun config() = ScriptPluginAgentConfig(
        apiBaseUrl = "https://api.example.com/v1",
        apiPath = "/chat/completions",
        apiKey = "k",
        model = "m"
    )

    @Test
    fun parseJsonObjectHandlesPlainFencedAndSurroundedJson() {
        assertEquals("ready", ScriptPluginAgentJson.parseJsonObject("""{"status":"ready"}""").optString("status"))
        assertEquals(
            "ready",
            ScriptPluginAgentJson.parseJsonObject("```json\n{\"status\":\"ready\"}\n```").optString("status")
        )
        assertEquals(
            "ready",
            ScriptPluginAgentJson.parseJsonObject("说明文字\n{\"status\":\"ready\"}\n结尾").optString("status")
        )
    }

    @Test
    fun parseJsonObjectRepairsTrailingCommaAndControlCharacters() {
        assertEquals("ready", ScriptPluginAgentJson.parseJsonObject("""{"status":"ready",}""").optString("status"))
        val withNewline = "{\"status\":\"ready\",\"reply\":\"line1\nline2\"}"
        assertEquals("line1\nline2", ScriptPluginAgentJson.parseJsonObject(withNewline).optString("reply"))
    }

    @Test
    fun parseJsonObjectPrefersObjectWithStatus() {
        val parsed = ScriptPluginAgentJson.parseJsonObject("""{"foo":1}{"status":"ready"}""")
        assertEquals("ready", parsed.optString("status"))
    }

    @Test
    fun parseJsonObjectRejectsNonJson() {
        try {
            ScriptPluginAgentJson.parseJsonObject("not json")
            fail("应当抛异常")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("不是合法 JSON"))
        }
    }

    @Test
    fun extractContentSupportsStringArrayAndReasoningFallback() {
        val stringContent = JSONObject()
            .put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("content", "hello"))))
        assertEquals("hello", ScriptPluginAgentJson.extractContent(config(), stringContent.toString()))

        val arrayContent = JSONObject().put(
            "choices",
            JSONArray().put(JSONObject().put("message", JSONObject().put(
                "content",
                JSONArray().put(JSONObject().put("text", "a")).put("b")
            )))
        )
        assertEquals("ab", ScriptPluginAgentJson.extractContent(config(), arrayContent.toString()))

        val fallback = JSONObject().put(
            "choices",
            JSONArray().put(JSONObject().put("message", JSONObject().put("reasoning_content", "thinking")))
        )
        assertEquals("thinking", ScriptPluginAgentJson.extractContent(config(), fallback.toString()))
    }

    @Test
    fun extractContentRejectsMissingChoices() {
        try {
            ScriptPluginAgentJson.extractContent(config(), """{"foo":1}""")
            fail("应当抛异常")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("choices"))
        }
    }

    @Test
    fun extractResponseReasoningSupportsOpenAiAnthropicAndGemini() {
        val openAi = """{"choices":[{"message":{"reasoning_content":"因为"}}]}"""
        assertEquals("因为", ScriptPluginAgentJson.extractResponseReasoning(openAi))

        val anthropic = """{"content":[{"type":"thinking","thinking":"思考"},{"type":"text","text":"答案"}]}"""
        assertEquals("思考", ScriptPluginAgentJson.extractResponseReasoning(anthropic))

        val gemini = """{"candidates":[{"content":{"parts":[{"thought":true,"text":"推理"},{"text":"答案"}]}}]}"""
        assertEquals("推理", ScriptPluginAgentJson.extractResponseReasoning(gemini))

        assertEquals("", ScriptPluginAgentJson.extractResponseReasoning("not-json"))
    }

    @Test
    fun readReasoningValueMergesStreamFields() {
        val delta = JSONObject()
            .put("reasoning_content", "先")
            .put("reasoning", "后")
        assertEquals("先后", ScriptPluginAgentJson.readReasoningValue(delta))

        val objectValue = JSONObject().put("thinking", JSONObject().put("text", "对象"))
        assertEquals("对象", ScriptPluginAgentJson.readReasoningValue(objectValue))

        val arrayValue = JSONObject().put("analysis", JSONArray().put("a").put("b"))
        assertEquals("a\nb", ScriptPluginAgentJson.readReasoningValue(arrayValue))
    }
}
