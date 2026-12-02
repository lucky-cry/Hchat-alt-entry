package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject

/** Agent 原生工具历史与上下文组装。 */
internal object ScriptPluginAgentNativeHistory {
fun appendNativeToolResult(
    current: String,
    turn: ScriptPluginAgentTurn,
    result: String
): String {
    if (turn.nativeToolCallId.isBlank() || turn.nativeToolCallName.isBlank()) return current
    val history = runCatching { if (current.isBlank()) JSONArray() else JSONArray(current) }
        .getOrElse { JSONArray() }
    history.put(JSONObject().apply {
        put("role", "assistant")
        put("tool_calls", JSONArray().put(JSONObject().apply {
            put("id", turn.nativeToolCallId)
            put("type", "function")
            put("function", JSONObject().apply {
                put("name", turn.nativeToolCallName)
                put("arguments", turn.nativeToolCallArguments.ifBlank { "{}" })
            })
        }))
    })
    history.put(JSONObject().apply {
        put("role", "tool")
        put("tool_call_id", turn.nativeToolCallId)
        put("content", result)
    })
    return trimNativeToolHistory(history)
}

fun appendNativeToolResults(
    current: String,
    calls: List<ScriptPluginAgentNativeToolCall>,
    results: Map<String, String>
): String {
    if (calls.isEmpty()) return current
    val history = runCatching { if (current.isBlank()) JSONArray() else JSONArray(current) }
        .getOrElse { JSONArray() }
    history.put(JSONObject().apply {
        put("role", "assistant")
        put("tool_calls", JSONArray().apply {
            calls.forEach { call ->
                put(JSONObject().apply {
                    put("id", call.id)
                    put("type", "function")
                    if (call.providerMetadata.isNotBlank()) put("provider_metadata", call.providerMetadata)
                    put("function", JSONObject().apply {
                        put("name", call.protocolName)
                        put("arguments", call.arguments.ifBlank { "{}" })
                    })
                })
            }
        })
    })
    calls.forEach { call ->
        history.put(JSONObject().apply {
            put("role", "tool")
            put("tool_call_id", call.id)
            put("content", results[call.id].orEmpty())
        })
    }
    return trimNativeToolHistory(history)
}

fun nativeAssistantCount(history: JSONArray): Int {
    var count = 0
    for (index in 0 until history.length()) {
        if (history.optJSONObject(index)?.optString("role") == "assistant") count++
    }
    return count
}

fun trimNativeToolHistory(history: JSONArray): String {
    while (nativeAssistantCount(history) > 1 && history.toString().length > 120_000) {
        val first = history.optJSONObject(0)
        val toolCount = if (first?.optString("role") == "assistant") {
            first.optJSONArray("tool_calls")?.length() ?: 0
        } else {
            0
        }
        history.remove(0)
        repeat(toolCount.coerceAtMost(history.length())) { history.remove(0) }
    }
    return history.toString()
}

fun appendToolContext(current: String, next: String): String {
    return listOf(current, next)
        .filter { it.isNotBlank() }
        .joinToString("\n")
        .takeLast(96_000)
}

fun appendLocalContext(current: String, next: String): String {
    return listOf(current, next)
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
        .takeLast(120_000)
}

fun appendWorkContext(current: String, next: String): String {
    return listOf(current, next)
        .filter { it.isNotBlank() }
        .joinToString("\n")
        .takeLast(16_000)
}

fun workRecord(turn: ScriptPluginAgentTurn, completed: String): String {
    return buildString {
        append(completed)
        if (turn.reply.isNotBlank() && !ScriptPluginAgentTurnParser.isControlReply(turn.reply)) {
            append("；说明：").append(turn.reply.take(500))
        }
    }
}

fun requiresTaskGoal(status: String): Boolean {
    return status.equals("native_tools", ignoreCase = true) ||
        status.equals("search", ignoreCase = true) ||
        status.equals("mcp", ignoreCase = true) ||
        status.equals("local_tool", ignoreCase = true) ||
        status.equals("read_file", ignoreCase = true) ||
        status.equals("inspect", ignoreCase = true) ||
        status.equals("workspace_done", ignoreCase = true) ||
        status.equals("ready", ignoreCase = true) ||
        status.equals("delete", ignoreCase = true)
}

fun toolResultIsError(result: String): Boolean {
    return runCatching {
        val json = JSONObject(result)
        json.optBoolean("isError", false) ||
            json.optBoolean("error", false) ||
            (json.has("ok") && !json.optBoolean("ok", true))
    }.getOrDefault(false)
}
}
