package h.Hchat.hooks.items.script.agent

import org.json.JSONObject

/** Agent 请求 URL 与模型列表解析。 */
internal object ScriptPluginAgentEndpoint {
    fun finalUrl(config: ScriptPluginAgentConfig, stream: Boolean): String {
        val url = ScriptPluginAgentSettings.requestUrl(config, stream)
        require(ScriptPluginAgentSettings.isValidRequestUrl(config)) {
            if (config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_CUSTOM_URL) {
                "请填写完整的 HTTP(S) 请求链接"
            } else {
                "API 地址无效"
            }
        }
        return url
    }

    fun candidateModelUrls(apiBaseUrl: String): List<String> {
        val base = apiBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return emptyList()
        val primary = when {
            base.endsWith("/chat/completions") -> base.removeSuffix("/chat/completions") + "/models"
            base.endsWith("/models") -> base
            else -> "$base/models"
        }
        val alternate = primary.removeSuffix("/models").removeSuffix("/v1") + "/v1/models"
        return listOf(primary, alternate).distinct()
    }

    fun parseModelList(config: ScriptPluginAgentConfig, text: String): List<String> {
        return runCatching {
            val root = JSONObject(text)
            val result = LinkedHashSet<String>()
            listOf("data", "models", "result").forEach { key ->
                val array = root.optJSONArray(key) ?: return@forEach
                for (index in 0 until array.length()) {
                    val item = array.opt(index)
                    if (config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI &&
                        item is JSONObject && key == "models"
                    ) {
                        val methods = item.optJSONArray("supportedGenerationMethods")
                        val supported = methods != null && (0 until methods.length()).any { methodIndex ->
                            methods.optString(methodIndex).equals("generateContent", ignoreCase = true)
                        }
                        if (!supported) continue
                    }
                    val id = when (item) {
                        is JSONObject -> item.optString("id").ifBlank { item.optString("name") }
                        is String -> item
                        else -> ""
                    }.trim()
                    if (id.isNotBlank()) {
                        result += if (config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI) {
                            id.removePrefix("models/")
                        } else {
                            id
                        }
                    }
                }
            }
            result.toList()
        }.getOrDefault(emptyList())
    }
}
