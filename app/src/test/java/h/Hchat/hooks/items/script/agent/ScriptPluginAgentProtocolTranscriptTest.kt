package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 协议记录回归：有效性、字段剥离、消息标记、工具调用 ID、补中断结果。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentProtocolTranscriptTest {
    private fun assistantWithCall(id: String) = JSONObject().put("role", "assistant")
        .put("tool_calls", JSONArray().put(JSONObject().put("id", id)))

    private fun toolResult(id: String) = JSONObject().put("role", "tool")
        .put("tool_call_id", id)
        .put("content", "ok")

    private fun transcript(vararg messages: JSONObject) = JSONArray().apply { messages.forEach { put(it) } }.toString()

    @Test
    fun isValidAcceptsBlankAndObjectArraysOnly() {
        assertTrue(ScriptPluginAgentProtocolTranscript.isValid(""))
        assertTrue(ScriptPluginAgentProtocolTranscript.isValid("""[{"role":"user"}]"""))
        assertFalse(ScriptPluginAgentProtocolTranscript.isValid("not-json"))
        assertFalse(ScriptPluginAgentProtocolTranscript.isValid("""[1,2]"""))
    }

    @Test
    fun providerMessagesStripsHchatFields() {
        val encoded = """[{"role":"user","content":"hi","hchat_message_id":"m1","hchat_runtime_state":"s"}]"""
        val provider = ScriptPluginAgentProtocolTranscript.providerMessages(encoded)
        val message = provider.getJSONObject(0)
        assertEquals("user", message.optString("role"))
        assertEquals("hi", message.optString("content"))
        assertFalse(message.has("hchat_message_id"))
        assertFalse(message.has("hchat_runtime_state"))
    }

    @Test
    fun containsMessageAndLatestRuntimeState() {
        val encoded = """[
            {"role":"user","hchat_message_id":"m1","hchat_runtime_state":"r1"},
            {"role":"user","hchat_message_id":"m2"},
            {"role":"user","hchat_runtime_state":"r2"}
        ]"""
        assertTrue(ScriptPluginAgentProtocolTranscript.containsMessage(encoded, "m1"))
        assertTrue(ScriptPluginAgentProtocolTranscript.containsMessage(encoded, "m2"))
        assertFalse(ScriptPluginAgentProtocolTranscript.containsMessage(encoded, "m3"))
        assertFalse(ScriptPluginAgentProtocolTranscript.containsMessage(encoded, ""))
        assertEquals("r2", ScriptPluginAgentProtocolTranscript.latestRuntimeState(encoded))
        assertEquals("", ScriptPluginAgentProtocolTranscript.latestRuntimeState("""[{"role":"user"}]"""))
    }

    @Test
    fun toolCallIdsCollectAllIds() {
        val encoded = transcript(assistantWithCall("a"), assistantWithCall("b"), toolResult("a"))
        assertEquals(setOf("a", "b"), ScriptPluginAgentProtocolTranscript.toolCallIds(encoded))
        assertTrue(ScriptPluginAgentProtocolTranscript.toolCallIds("").isEmpty())
        assertTrue(ScriptPluginAgentProtocolTranscript.toolCallIds("bad").isEmpty())
    }

    @Test
    fun appendAndAppendAllAddMessagesWithMetadata() {
        val appended = ScriptPluginAgentProtocolTranscript.append(
            "[]",
            JSONObject().put("role", "user"),
            messageId = "m1",
            runtimeState = "r1"
        )
        val first = JSONArray(appended).getJSONObject(0)
        assertEquals("m1", first.optString("hchat_message_id"))
        assertEquals("r1", first.optString("hchat_runtime_state"))

        assertEquals("[]", ScriptPluginAgentProtocolTranscript.appendAll("[]", emptyList()))
        val all = ScriptPluginAgentProtocolTranscript.appendAll(
            "[]",
            listOf(JSONObject().put("role", "user"), JSONObject().put("role", "assistant"))
        )
        assertEquals(2, JSONArray(all).length())
    }

    @Test
    fun closePendingToolCallsAddsInterruptedResultOnce() {
        val pending = transcript(assistantWithCall("a"))
        val closed = ScriptPluginAgentProtocolTranscript.closePendingToolCalls(pending)
        val messages = JSONArray(closed)
        assertEquals(2, messages.length())
        val tool = messages.getJSONObject(1)
        assertEquals("tool", tool.optString("role"))
        assertEquals("a", tool.optString("tool_call_id"))
        assertTrue(tool.optString("content").contains("\"isError\":true"))

        // 已有结果时不再补
        val completed = transcript(assistantWithCall("a"), toolResult("a"))
        assertEquals(completed, ScriptPluginAgentProtocolTranscript.closePendingToolCalls(completed))
        // 空/非法输入原样返回
        assertEquals("", ScriptPluginAgentProtocolTranscript.closePendingToolCalls(""))
        assertEquals("bad", ScriptPluginAgentProtocolTranscript.closePendingToolCalls("bad"))
    }

    @Test
    fun fromMessagesTagsOnlyLastUserMessage() {
        val source = JSONArray()
            .put(JSONObject().put("role", "user").put("content", "first"))
            .put(JSONObject().put("role", "assistant").put("content", "ok"))
            .put(JSONObject().put("role", "user").put("content", "second"))
        val encoded = ScriptPluginAgentProtocolTranscript.fromMessages(source, "m-last", "state")
        val messages = JSONArray(encoded)
        assertFalse(messages.getJSONObject(0).has("hchat_message_id"))
        assertEquals("m-last", messages.getJSONObject(2).optString("hchat_message_id"))
        assertEquals("state", messages.getJSONObject(2).optString("hchat_runtime_state"))
        // 没有用户消息时不标记
        val noUser = ScriptPluginAgentProtocolTranscript.fromMessages(
            JSONArray().put(JSONObject().put("role", "assistant")),
            "m",
            "s"
        )
        assertFalse(JSONArray(noUser).getJSONObject(0).has("hchat_message_id"))
    }
}
