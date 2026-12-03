package h.Hchat.hooks.items.script.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 原生工具历史重建/合并回归：过滤未完成事件、按调用 ID 去重、保留未重建组、容错。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentNativeHistoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun event(
        callId: String,
        name: String = "hchat.workspace.list_files",
        status: String = "success",
        result: String = "ok",
        arguments: String = "{}"
    ) = ScriptPluginAgentToolEvent(
        id = "event-$callId",
        kind = "tool",
        name = name,
        arguments = arguments,
        result = result,
        status = status,
        toolCallId = callId,
        protocolName = name
    )

    private fun message(vararg events: ScriptPluginAgentToolEvent) = ScriptPluginAgentChatMessage(
        role = "assistant",
        content = "",
        toolEvents = events.toList()
    )

    @After
    fun tearDown() {
        ScriptPluginAgentToolResultStore.deleteSession(context, "history-test")
    }

    @Test
    fun rebuildSkipsUnfinishedEventsAndBuildsPairs() {
        val rebuilt = JSONArray(
            ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(
                context,
                listOf(
                    message(event("a", status = "success")),
                    message(event("b", status = "running")),
                    message(event("c", status = "interrupted")),
                    message(event("d", result = "done"))
                )
            )
        )
        assertEquals(4, rebuilt.length())
        val assistant = rebuilt.getJSONObject(0)
        assertEquals("assistant", assistant.optString("role"))
        assertEquals("a", assistant.getJSONArray("tool_calls").getJSONObject(0).optString("id"))
        val tool = rebuilt.getJSONObject(1)
        assertEquals("tool", tool.optString("role"))
        assertEquals("a", tool.optString("tool_call_id"))
        assertEquals("ok", tool.optString("content"))
        assertEquals("d", rebuilt.getJSONObject(3).optString("tool_call_id"))
    }

    @Test
    fun rebuildDedupesByToolCallId() {
        val rebuilt = JSONArray(
            ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(
                context,
                listOf(message(event("same")), message(event("same", result = "second")))
            )
        )
        assertEquals(2, rebuilt.length())
        assertEquals("ok", rebuilt.getJSONObject(1).optString("content"))
    }

    @Test
    fun rebuildReturnsEmptyWithoutEvents() {
        assertEquals("", ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(context, emptyList()))
    }

    @Test
    fun mergePreservesUnrebuiltGroupsAndAppendsRebuilt() {
        val current = JSONArray().apply {
            put(JSONObject().put("role", "assistant").put(
                "tool_calls",
                JSONArray().put(JSONObject().put("id", "old"))
            ))
            put(JSONObject().put("role", "tool").put("tool_call_id", "old").put("content", "old-result"))
            put(JSONObject().put("role", "user").put("content", "中间消息"))
        }.toString()
        val merged = JSONArray(
            ScriptPluginAgentToolResultStore.mergeNativeToolHistory(
                context,
                current,
                listOf(message(event("new")))
            )
        )
        val ids = buildSet {
            for (index in 0 until merged.length()) {
                val item = merged.getJSONObject(index)
                if (item.optString("role") == "assistant") {
                    item.optJSONArray("tool_calls")?.let { calls ->
                        for (callIndex in 0 until calls.length()) add(calls.getJSONObject(callIndex).optString("id"))
                    }
                }
            }
        }
        assertTrue(ids.contains("old"))
        assertTrue(ids.contains("new"))
        assertEquals(5, merged.length())
    }

    @Test
    fun mergeReplacesExistingGroupWhenCallIdRebuilt() {
        val current = JSONArray().apply {
            put(JSONObject().put("role", "assistant").put(
                "tool_calls",
                JSONArray().put(JSONObject().put("id", "same"))
            ))
            put(JSONObject().put("role", "tool").put("tool_call_id", "same").put("content", "stale"))
        }.toString()
        val merged = JSONArray(
            ScriptPluginAgentToolResultStore.mergeNativeToolHistory(
                context,
                current,
                listOf(message(event("same", result = "fresh")))
            )
        )
        assertEquals(2, merged.length())
        assertEquals("fresh", merged.getJSONObject(1).optString("content"))
    }

    @Test
    fun mergeToleratesInvalidCurrentJson() {
        val merged = ScriptPluginAgentToolResultStore.mergeNativeToolHistory(
            context,
            "not-json",
            listOf(message(event("only")))
        )
        assertEquals(2, JSONArray(merged).length())
        // 无重建结果且 current 非法 -> 返回空串
        assertEquals("", ScriptPluginAgentToolResultStore.mergeNativeToolHistory(context, "not-json", emptyList()))
    }
}
