package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject

internal class AgentResponseParseException(cause: Throwable) :
    IllegalStateException("AI 控制响应解析失败: ${cause.message.orEmpty()}", cause)

/** Agent 流式部分内容与最终 turn 解析。 */
internal object ScriptPluginAgentTurnParser {
    fun readContentValue(value: Any?): String {
        return when (value) {
            is String -> value
            is JSONArray -> buildString {
                for (index in 0 until value.length()) {
                    val item = value.opt(index)
                    if (item is JSONObject) append(item.optString("text")) else append(item.toString())
                }
            }
            else -> ""
        }
    }

    fun streamUpdate(
        content: String,
        reasoning: String
    ): ScriptPluginAgentStreamUpdate {
        val reply = extractPartialStringField(content, "reply")
            .orEmpty()
            .takeUnless(::isControlReply)
            .orEmpty()
        val progress = extractPartialStringField(content, "progress").orEmpty()
        return ScriptPluginAgentStreamUpdate(reply = reply, progress = progress, reasoning = reasoning)
    }

    fun isControlReply(value: String): Boolean {
        val text = value.trim()
        return text.startsWith("准备调用") ||
            text.startsWith("准备分析") ||
            text.startsWith("准备读取") ||
            text.startsWith("正在联网") ||
            text.startsWith("正在调用") ||
            text.startsWith("正在读取")
    }

    fun extractPartialStringField(content: String, field: String): String? {
        val marker = "\"$field\""
        val keyStart = content.indexOf(marker)
        if (keyStart < 0) return null
        var index = keyStart + marker.length
        while (index < content.length && content[index].isWhitespace()) index++
        if (index >= content.length || content[index] != ':') return null
        index++
        while (index < content.length && content[index].isWhitespace()) index++
        if (index >= content.length || content[index] != '\"') return null
        index++
        val result = StringBuilder()
        while (index < content.length) {
            val char = content[index++]
            if (char == '\"') return result.toString()
            if (char != '\\') {
                result.append(char)
                continue
            }
            if (index >= content.length) break
            when (val escaped = content[index++]) {
                '\"' -> result.append('\"')
                '\\' -> result.append('\\')
                '/' -> result.append('/')
                'b' -> result.append('\b')
                'f' -> result.append('\u000c')
                'n' -> result.append('\n')
                'r' -> result.append('\r')
                't' -> result.append('\t')
                'u' -> {
                    if (index + 4 > content.length) break
                    val hex = content.substring(index, index + 4)
                    val code = hex.toIntOrNull(16) ?: break
                    result.append(code.toChar())
                    index += 4
                }
                else -> result.append(escaped)
            }
        }
        return result.toString()
    }

    fun parseTurn(content: String): ScriptPluginAgentTurn {
        val json = try {
            ScriptPluginAgentJson.parseJsonObject(content)
        } catch (error: Throwable) {
            recoverLocalToolTurn(content)?.let { return it }
            if (error is AgentResponseParseException) throw error
            throw AgentResponseParseException(error)
        }
        val declaredStatus = json.optString("status", "").trim()
        val reply = json.optString("reply", json.optString("summary", "")).trim()
        val progress = json.optString("progress", "").trim()
        val diff = json.optString("diff", "").trim()
        val targetPluginId = json.optString("targetPluginId", "").trim()
        val title = json.optString("title", "").trim()
        val searchQuery = json.optString("searchQuery", json.optString("query", "")).trim()
        fun argumentText(vararg keys: String): String {
            return keys.firstNotNullOfOrNull { key ->
                json.opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()
            }.orEmpty()
        }
        val genericToolName = json.optString(
            "toolName",
            json.optString("tool_name", json.optString("name", ""))
        ).trim()
        val mcpToolName = json.optString(
            "mcpToolName",
            json.optString("mcp_tool_name", genericToolName)
        ).trim()
        val genericArguments = argumentText("arguments", "parameters", "input")
        val mcpArguments = argumentText("mcpArguments", "mcp_arguments")
            .ifBlank { genericArguments }
        val localToolMarker = json.opt("local_tool")
        val localToolPayload = json.optJSONObject("local_tool")
        val explicitLocalToolName = json.optString(
            "localToolName",
            json.optString("local_tool_name", "")
        ).trim().ifBlank {
            localToolPayload?.let { payload ->
                payload.optString(
                    "localToolName",
                    payload.optString(
                        "toolName",
                        payload.optString("name", "")
                    )
                )
            }.orEmpty().trim()
        }.ifBlank {
            (localToolMarker as? String)
                ?.trim()
                ?.takeIf(::isKnownLocalToolName)
                .orEmpty()
        }
        val localToolName = explicitLocalToolName.ifBlank {
            mcpToolName.takeIf(::isKnownLocalToolName).orEmpty()
        }
        val localToolArguments = argumentText("localToolArguments", "local_tool_arguments")
            .ifBlank {
                localToolPayload?.let { payload ->
                    listOf("localToolArguments", "arguments", "parameters", "input")
                        .firstNotNullOfOrNull { key ->
                            payload.opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()
                        }
                }.orEmpty()
            }
            .ifBlank { if (localToolName.isNotBlank()) mcpArguments else "" }
        val status = declaredStatus.ifBlank {
            val hasLocalToolMarker = localToolMarker != null &&
                localToolMarker != JSONObject.NULL &&
                localToolMarker != false &&
                (localToolMarker !is String || localToolMarker.isNotBlank())
            if (hasLocalToolMarker &&
                isKnownLocalToolName(localToolName)
            ) {
                "local_tool"
            } else {
                "ready"
            }
        }
        val filePath = json.optString("filePath", json.optString("path", "")).trim()
        val taskGoal = json.optString("taskGoal", json.optString("task_goal", "")).trim()
        if (status.equals("inspect", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "inspect",
                reply = reply.ifBlank { "正在读取目标插件。" },
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                taskGoal = taskGoal
            )
        }
        if (status.equals("search", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "search",
                reply = reply.takeUnless(::isControlReply).orEmpty(),
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                searchQuery = searchQuery,
                taskGoal = taskGoal
            )
        }
        if (status.lowercase() in setOf("mcp", "tool", "tool_call", "function", "call") &&
            isKnownLocalToolName(mcpToolName)
        ) {
            return ScriptPluginAgentTurn(
                status = "local_tool",
                reply = reply.takeUnless(::isControlReply).orEmpty(),
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                localToolName = mcpToolName,
                localToolArguments = mcpArguments,
                taskGoal = taskGoal
            )
        }
        if (status.equals("mcp", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "mcp",
                reply = reply.takeUnless(::isControlReply).orEmpty(),
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                mcpToolName = mcpToolName,
                mcpArguments = mcpArguments,
                taskGoal = taskGoal
            )
        }
        if (status.equals("local_tool", ignoreCase = true) ||
            status.equals("reverse", ignoreCase = true)
        ) {
            return ScriptPluginAgentTurn(
                status = "local_tool",
                reply = reply.takeUnless(::isControlReply).orEmpty(),
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                localToolName = localToolName,
                localToolArguments = localToolArguments,
                taskGoal = taskGoal
            )
        }
        if (status.equals("read_file", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "read_file",
                reply = reply.takeUnless(::isControlReply).orEmpty(),
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                filePath = filePath,
                taskGoal = taskGoal
            )
        }
        if (status.equals("workspace_done", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "workspace_done",
                reply = reply.ifBlank { "已完成插件工作区修改。" },
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                taskGoal = taskGoal
            )
        }
        if (status.equals("answer", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "answer",
                reply = reply.ifBlank { "内置开发指南中没有可显示的答案。" },
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                taskGoal = taskGoal
            )
        }
        if (status.equals("clarify", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "clarify",
                reply = reply.ifBlank { "请补充更具体的插件需求。" },
                draft = null,
                progress = progress,
                diff = diff,
                targetPluginId = targetPluginId,
                title = title,
                taskGoal = taskGoal
            )
        }
        if (status.equals("delete", ignoreCase = true)) {
            return ScriptPluginAgentTurn(
                status = "delete",
                reply = reply.ifBlank { "准备删除目标插件。" },
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                taskGoal = taskGoal
            )
        }
        val mainJava = json.optString("mainJava", json.optString("main_java", ""))
        val infoProp = json.optString("infoProp", json.optString("info_prop", ""))
        val draft = ScriptPluginAgentDraft(
            pluginName = json.optString("pluginName", json.optString("plugin_name", "")).trim(),
            pluginId = json.optString("pluginId", json.optString("plugin_id", "")).trim(),
            infoProp = ScriptPluginAgentValidator.cleanFencedText(infoProp),
            mainJava = ScriptPluginAgentValidator.cleanFencedText(mainJava),
            summary = json.optString("summary", "").trim()
        )
        if (draft.mainJava.isBlank() || draft.infoProp.isBlank()) {
            return ScriptPluginAgentTurn(
                status = "clarify",
                reply = reply.ifBlank { "还需要补充信息后才能生成完整插件。" },
                draft = null,
                progress = progress,
                targetPluginId = targetPluginId,
                title = title,
                taskGoal = taskGoal
            )
        }
        return ScriptPluginAgentTurn(
            status = "ready",
            reply = reply.ifBlank { draft.summary.ifBlank { "已更新插件草稿。" } },
            draft = draft,
            progress = progress,
            diff = diff,
            targetPluginId = targetPluginId,
            title = title,
            taskGoal = taskGoal
        )
    }

    fun recoverLocalToolTurn(content: String): ScriptPluginAgentTurn? {
        val localToolPayload = extractPartialJsonValue(content, "local_tool")
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
        val status = extractPartialStringField(content, "status")
            .orEmpty()
            .trim()
            .lowercase()
            .ifBlank { if (localToolPayload != null) "local_tool" else "" }
        val directToolName = listOf(
            "localToolName",
            "local_tool_name",
            "mcpToolName",
            "mcp_tool_name",
            "toolName",
            "tool_name"
        ).asSequence()
            .mapNotNull { extractPartialStringField(content, it)?.trim() }
            .firstOrNull(::isKnownLocalToolName)
        val nestedToolName = localToolPayload?.let { payload ->
            listOf("localToolName", "local_tool_name", "toolName", "tool_name", "name")
                .asSequence()
                .mapNotNull { payload.optString(it, "").trim().takeIf { value -> value.isNotBlank() } }
                .firstOrNull(::isKnownLocalToolName)
        }
        val toolName = directToolName ?: nestedToolName ?: return null
        if (status.isNotBlank() && status !in setOf(
                "local_tool", "reverse", "mcp", "tool", "tool_call", "function", "call"
            )
        ) {
            return null
        }
        val directArguments = listOf(
            "localToolArguments",
            "local_tool_arguments",
            "mcpArguments",
            "mcp_arguments",
            "arguments",
            "parameters",
            "input"
        ).asSequence()
            .mapNotNull { extractPartialJsonValue(content, it) }
            .firstOrNull()
        val nestedArguments = localToolPayload?.let { payload ->
            listOf("localToolArguments", "local_tool_arguments", "arguments", "parameters", "input")
                .firstNotNullOfOrNull { key ->
                    payload.opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()
                }
        }
        val arguments = (directArguments ?: nestedArguments)
            .orEmpty()
            .ifBlank { "{}" }
        return ScriptPluginAgentTurn(
            status = "local_tool",
            reply = extractPartialStringField(content, "reply")
                .orEmpty()
                .takeUnless(::isControlReply)
                .orEmpty(),
            draft = null,
            progress = extractPartialStringField(content, "progress").orEmpty(),
            localToolName = toolName,
            localToolArguments = arguments,
            taskGoal = (extractPartialStringField(content, "taskGoal")
                ?: extractPartialStringField(content, "task_goal"))
                .orEmpty()
                .ifBlank { "完成用户当前插件任务" }
        )
    }

    fun isKnownLocalToolName(name: String): Boolean {
        return ScriptPluginAgentLocalReverseTools.isKnownToolName(name) ||
            ScriptPluginAgentWorkspaceTools.isKnownToolName(name) ||
            ScriptPluginAgentSkills.isKnownToolName(name)
    }

    fun extractPartialJsonValue(content: String, field: String): String? {
        val marker = "\"$field\""
        val keyStart = content.indexOf(marker)
        if (keyStart < 0) return null
        var index = keyStart + marker.length
        while (index < content.length && content[index].isWhitespace()) index++
        if (index >= content.length || content[index] != ':') return null
        index++
        while (index < content.length && content[index].isWhitespace()) index++
        if (index >= content.length) return null
        if (content[index] == '"') return extractPartialStringField(content, field)
        if (content[index] != '{') return null
        val start = index
        var depth = 0
        var inString = false
        var escaped = false
        while (index < content.length) {
            val char = content[index++]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }
            when (char) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return content.substring(start, index)
                }
            }
        }
        return content.substring(start).takeIf { it.isNotBlank() }
    }

}
