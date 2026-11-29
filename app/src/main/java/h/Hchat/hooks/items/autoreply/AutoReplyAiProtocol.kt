package h.Hchat.hooks.items.autoreply

import org.json.JSONArray
import org.json.JSONObject

/** AutoReply AI 接口 URL 与模型列表解析。 */
internal object AutoReplyAiProtocol {
    fun finalUrl(config: AutoReplyAiConfig): String {
        val base = config.apiBaseUrl.trim().trimEnd('/')
        val path = config.apiPath.trim().ifBlank { AutoReplySettings.DEFAULT_AI_API_PATH }
        return base + if (path.startsWith("/")) path else "/$path"
    }

    fun candidateModelUrls(apiBaseUrl: String): List<String> {
        val base = apiBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return emptyList()
        val primary = if (base.endsWith("/chat/completions")) {
            base.removeSuffix("/chat/completions") + "/models"
        } else if (base.endsWith("/models")) {
            base
        } else {
            "$base/models"
        }
        val alt = primary.removeSuffix("/models").removeSuffix("/v1") + "/v1/models"
        return listOf(primary, alt).distinct()
    }

    fun parseModelList(text: String): List<String> {
        return runCatching {
            val obj = JSONObject(text)
            val result = linkedSetOf<String>()
            fun addArray(array: JSONArray?) {
                if (array == null) return
                for (i in 0 until array.length()) {
                    val item = array.opt(i)
                    val id = when (item) {
                        is JSONObject -> item.optString("id").ifBlank { item.optString("name") }
                        is String -> item
                        else -> ""
                    }.trim()
                    if (id.isNotEmpty()) result += id
                }
            }
            addArray(obj.optJSONArray("data"))
            addArray(obj.optJSONArray("models"))
            addArray(obj.optJSONArray("result"))
            result.sorted()
        }.getOrDefault(emptyList())
    }
}
