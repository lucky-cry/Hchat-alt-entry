package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject

/** 原生工具绑定、schema 和名称解析。 */
internal data class NativeToolBinding(
    val protocolName: String,
    val kind: String,
    val originalName: String
)

internal object ScriptPluginAgentNativeTools {
    fun openAiToolProviderMetadata(call: JSONObject): String {
        val extraContent = call.optJSONObject("extra_content") ?: return ""
        return JSONObject().put("extra_content", extraContent).toString()
    }

    fun toolCallString(source: JSONObject?, key: String): String {
        val value = source?.opt(key)
        return when {
            value == null || value === JSONObject.NULL -> ""
            value is String && value.equals("null", ignoreCase = true) -> ""
            value is String -> value
            else -> value.toString()
        }
    }

    fun nativeToolBindings(
        request: ScriptPluginAgentRequest,
        webSearchEnabled: Boolean
    ): List<NativeToolBinding> {
        val bindings = ArrayList<NativeToolBinding>()
        fun addCatalog(raw: String, kind: String) {
            val tools = runCatching { JSONObject(raw).optJSONArray("tools") }.getOrNull() ?: return
            for (index in 0 until tools.length()) {
                val source = tools.optJSONObject(index) ?: continue
                val originalName = source.optString("name", "").trim()
                if (originalName.isBlank()) continue
                bindings += NativeToolBinding(
                    protocolName = AgentJsonProtocol.nativeFunctionName(originalName),
                    kind = kind,
                    originalName = originalName
                )
            }
        }
        addCatalog(request.localToolsContext, "reverse")
        addCatalog(request.workspaceToolsContext, "workspace")
        addCatalog(ScriptPluginAgentSkills.toolCatalog(), "skill")
        addCatalog(request.mcpToolsContext, "mcp")
        if (webSearchEnabled) {
            bindings += NativeToolBinding("hchat_web_search", "search", "search")
            bindings += NativeToolBinding("hchat_web_fetch", "search", "fetch")
        }
        bindings += NativeToolBinding("hchat_read_file", "file", "read_file")
        return bindings
            .distinctBy { it.protocolName }
            .sortedBy { it.protocolName }
    }

    fun nativeToolsJson(
        request: ScriptPluginAgentRequest,
        bindings: List<NativeToolBinding>
    ): JSONArray {
        val result = JSONArray()
        val sources = LinkedHashMap<String, JSONObject>()
        fun collect(raw: String) {
            val tools = runCatching { JSONObject(raw).optJSONArray("tools") }.getOrNull() ?: return
            for (index in 0 until tools.length()) {
                val source = tools.optJSONObject(index) ?: continue
                val originalName = source.optString("name", "").trim()
                val binding = bindings.firstOrNull { it.originalName == originalName } ?: continue
                sources.putIfAbsent(binding.protocolName, source)
            }
        }
        collect(request.localToolsContext)
        collect(request.workspaceToolsContext)
        collect(ScriptPluginAgentSkills.toolCatalog())
        collect(request.mcpToolsContext)
        bindings.forEach { binding ->
            val tool = when (binding.kind) {
                "search" -> if (binding.originalName == "fetch") {
                    AgentJsonProtocol.functionTool(
                        binding.protocolName,
                        "读取给定公开 HTTP(S) 网页或 GitHub 地址的正文，返回最终地址和可核验内容。",
                        JSONObject().put("type", "object").put(
                            "properties",
                            JSONObject().put(
                                "url",
                                JSONObject().put("type", "string")
                                    .put("description", "需要读取的完整 HTTP(S) URL")
                            )
                        ).put("required", JSONArray().put("url"))
                    )
                } else {
                    AgentJsonProtocol.functionTool(
                        binding.protocolName,
                        "搜索公开资料或读取 GitHub 仓库，返回带来源的候选结果。已知具体网页 URL 时改用 hchat_web_fetch。",
                        JSONObject().put("type", "object").put(
                            "properties",
                            JSONObject().put(
                                "query",
                                JSONObject().put("type", "string")
                                    .put("description", "owner/repo 或搜索关键词")
                            )
                        ).put("required", JSONArray().put("query"))
                    )
                }
                "file" -> AgentJsonProtocol.functionTool(
                    "hchat_read_file",
                    "读取用户明确提供的本地文件或目录内容。",
                    JSONObject().put("type", "object").put(
                        "properties",
                        JSONObject().put(
                            "path",
                            JSONObject().put("type", "string")
                                .put("description", "用户提供的绝对路径或其子路径")
                        )
                    ).put("required", JSONArray().put("path"))
                )
                else -> sources[binding.protocolName]?.let { source ->
                    val parameters = source.optJSONObject("inputSchema")
                        ?: source.optJSONObject("parameters")
                        ?: JSONObject().put("type", "object")
                    AgentJsonProtocol.functionTool(
                        binding.protocolName,
                        source.optString("description", "可调用工具"),
                        AgentJsonProtocol.canonicalObject(parameters)
                    )
                }
            }
            if (tool != null) result.put(tool)
        }
        return result
    }

    fun resolveNativeToolBinding(
        bindings: List<NativeToolBinding>,
        requestedName: String
    ): NativeToolBinding? {
        val requested = requestedName.trim()
        if (requested.isBlank()) return null
        bindings.firstOrNull { it.protocolName == requested }?.let { return it }
        bindings.firstOrNull { it.originalName == requested }?.let { return it }

        val withoutPrefix = requested
            .removePrefix("functions.")
            .removePrefix("function.")
            .removePrefix("tools.")
        val canonical = AgentJsonProtocol.canonicalToolName(withoutPrefix)
        val fullMatches = bindings.filter { binding ->
            AgentJsonProtocol.canonicalToolName(binding.protocolName) == canonical ||
                AgentJsonProtocol.canonicalToolName(binding.originalName) == canonical
        }
        if (fullMatches.size == 1) return fullMatches.single()

        val shortMatches = bindings.filter { binding ->
            AgentJsonProtocol.canonicalToolName(binding.originalName.substringAfterLast('.')) == canonical
        }
        return shortMatches.singleOrNull()
    }
}
