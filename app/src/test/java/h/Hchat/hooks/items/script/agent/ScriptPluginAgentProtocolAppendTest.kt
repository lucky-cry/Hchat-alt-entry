package h.Hchat.hooks.items.script.agent

import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 协议消息追加回归：助手内容/工具调用、工具结果、控制结果、图片与原生历史合并。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentProtocolAppendTest {
    private val tempFiles = mutableListOf<File>()

    @After
    fun tearDown() {
        tempFiles.forEach { it.delete() }
    }

    private fun call(
        id: String = "call-1",
        name: String = "hchat.workspace.list_files",
        arguments: String = "{}",
        metadata: String = ""
    ) = ScriptPluginAgentNativeToolCall(
        id = id,
        protocolName = name,
        kind = "tool",
        originalName = "list_files",
        arguments = arguments,
        providerMetadata = metadata
    )

    @Test
    fun assistantContentIncludesReasoningOnlyWhenPresent() {
        val withReasoning = JSONArray(
            ScriptPluginAgentProtocol.appendProtocolAssistantContent("[]", "answer", "because")
        ).getJSONObject(0)
        assertEquals("assistant", withReasoning.optString("role"))
        assertEquals("answer", withReasoning.optString("content"))
        assertEquals("because", withReasoning.optString("reasoning_content"))

        val withoutReasoning = JSONArray(
            ScriptPluginAgentProtocol.appendProtocolAssistantContent("[]", "answer", "")
        ).getJSONObject(0)
        assertFalse(withoutReasoning.has("reasoning_content"))
    }

    @Test
    fun assistantToolCallsExposeFunctionAndMetadata() {
        val transcript = ScriptPluginAgentProtocol.appendProtocolAssistantToolCalls(
            "[]",
            listOf(call(arguments = " ", metadata = "{\"x\":1}")),
            content = "calling",
            reasoning = "think"
        )
        val message = JSONArray(transcript).getJSONObject(0)
        assertEquals("calling", message.optString("content"))
        assertEquals("think", message.optString("reasoning_content"))
        val toolCall = message.getJSONArray("tool_calls").getJSONObject(0)
        assertEquals("call-1", toolCall.optString("id"))
        assertEquals("function", toolCall.optString("type"))
        assertEquals("{\"x\":1}", toolCall.optString("provider_metadata"))
        assertEquals("hchat.workspace.list_files", toolCall.getJSONObject("function").optString("name"))
        assertEquals("{}", toolCall.getJSONObject("function").optString("arguments"))
    }

    @Test
    fun emptyToolCallsLeaveTranscriptUnchanged() {
        assertEquals("[]", ScriptPluginAgentProtocol.appendProtocolAssistantToolCalls("[]", emptyList(), "", ""))
    }

    @Test
    fun nativeToolResultsMapContentById() {
        val transcript = ScriptPluginAgentProtocol.appendProtocolNativeToolResults(
            "[]",
            listOf(call("a"), call("b")),
            mapOf("a" to "result-a")
        )
        val messages = JSONArray(transcript)
        assertEquals(2, messages.length())
        assertEquals("tool", messages.getJSONObject(0).optString("role"))
        assertEquals("result-a", messages.getJSONObject(0).optString("content"))
        assertEquals("", messages.getJSONObject(1).optString("content"))
    }

    @Test
    fun controlToolResultEmbedsJsonOrText() {
        val jsonResult = ScriptPluginAgentProtocol.appendProtocolControlToolResult("[]", "tool.a", "{}", "{\"ok\":true}")
        val message = JSONArray(jsonResult).getJSONObject(0)
        assertEquals("user", message.optString("role"))
        assertTrue(message.optString("content").contains("<hchat_tool_result>"))
        assertTrue(message.optString("content").contains("\"ok\":true"))

        val textResult = JSONArray(
            ScriptPluginAgentProtocol.appendProtocolControlToolResult("[]", "tool.a", "{}", "plain")
        ).getJSONObject(0)
        assertTrue(textResult.optString("content").contains("plain"))
    }

    @Test
    fun interruptedToolResultIsMarkedError() {
        val parsed = JSONObject(ScriptPluginAgentProtocol.interruptedToolResult())
        assertTrue(parsed.getBoolean("isError"))
        assertTrue(parsed.getBoolean("interrupted"))
        assertTrue(parsed.optString("message").isNotBlank())
    }

    @Test
    fun imagesAppendUserMessageOnlyWhenProvided() {
        assertEquals("[]", ScriptPluginAgentProtocol.appendProtocolImages("[]", emptyList()))
        val image = Files.createTempFile("hchat-image-", ".png").toFile().apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        }
        tempFiles += image
        val transcript = ScriptPluginAgentProtocol.appendProtocolImages("[]", listOf(image.absolutePath))
        val message = JSONArray(transcript).getJSONObject(0)
        assertEquals("user", message.optString("role"))
        val content = message.optString("content")
        assertTrue(content.contains("image_url"))
        assertTrue(content.contains("base64,"))
    }

    @Test
    fun appendNativeToolHistorySkipsBlankAndInvalid() {
        val target = JSONArray()
        ScriptPluginAgentProtocol.appendNativeToolHistory(target, "")
        ScriptPluginAgentProtocol.appendNativeToolHistory(target, "bad-json")
        assertEquals(0, target.length())

        ScriptPluginAgentProtocol.appendNativeToolHistory(
            target,
            """[{"role":"assistant"},{"role":"tool"}]"""
        )
        assertEquals(2, target.length())
    }
}
