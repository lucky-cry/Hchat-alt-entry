package h.Hchat.hooks.items.script.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Agent 返回文本的 JSON 容错解析、内容/推理提取。 */
internal object ScriptPluginAgentJson {
    fun readExistingPlugin(context: Context, value: String): ScriptPluginAgentExisting? {
        val target = value.trim()
        if (target.isBlank()) return null
        val plugin = h.Hchat.hooks.items.script.ScriptPluginRuntime.listPlugins(context).firstOrNull {
            it.id.equals(target, ignoreCase = true) ||
                it.name.equals(target, ignoreCase = true) ||
                it.displayName?.equals(target, ignoreCase = true) == true
        } ?: return null
        return ScriptPluginAgentExisting(
            pluginId = plugin.id,
            pluginName = plugin.displayName ?: plugin.name,
            infoProp = runCatching { java.io.File(plugin.dir, "info.prop").readText(Charsets.UTF_8) }.getOrDefault(""),
            mainJava = runCatching { plugin.mainFile.readText(Charsets.UTF_8) }.getOrDefault("")
        )
    }

    fun extractContent(config: ScriptPluginAgentConfig, text: String): String {
        val root = JSONObject(text)
        ScriptPluginAgentProviderAdapter.nativeResponseContent(config, root)?.let { return it }
        val choice = root.optJSONArray("choices")?.optJSONObject(0)
            ?: throw IllegalStateException("AI 返回缺少 choices")
        val message = choice.optJSONObject("message")
            ?: throw IllegalStateException("AI 返回缺少 message")
        val content = message.opt("content")
        return when (content) {
            null -> message.optString("reasoning_content", "")
            is String -> content
            is JSONArray -> buildString {
                for (index in 0 until content.length()) {
                    val item = content.opt(index)
                    if (item is JSONObject) append(item.optString("text")) else append(item.toString())
                }
            }
            else -> message.optString("reasoning_content", "")
        }.trim()
    }

    fun extractResponseReasoning(text: String): String {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return ""
        root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.let { message ->
            readReasoningValue(message).takeIf { it.isNotBlank() }?.let { return it }
        }
        root.optJSONArray("content")?.let { blocks ->
            return buildString {
                for (index in 0 until blocks.length()) {
                    val block = blocks.optJSONObject(index) ?: continue
                    if (block.optString("type") == "thinking") append(block.optString("thinking"))
                }
            }
        }
        val parts = root.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return buildString {
            for (index in 0 until parts.length()) {
                val part = parts.optJSONObject(index) ?: continue
                if (part.optBoolean("thought", false)) append(part.optString("text"))
            }
        }
    }

    fun readReasoningValue(delta: JSONObject): String {
        return listOf(
            "reasoning_content",
            "reasoning",
            "reasoning_details",
            "thinking",
            "thinking_blocks",
            "analysis"
        ).fold("") { current, key ->
            val next = readTextValue(delta.opt(key))
            if (next.isBlank()) current else ScriptPluginAgentTextMerge.appendStream(current, next)
        }
    }

    fun parseJsonObject(content: String): JSONObject {
        val cleaned = ScriptPluginAgentValidator.cleanFencedText(content).trim()
        val candidates = LinkedHashSet<String>().apply {
            if (cleaned.isNotBlank()) add(cleaned)
            addAll(extractJsonObjectCandidates(cleaned))
        }
        val parsed = ArrayList<JSONObject>()
        var lastError: Throwable? = null
        candidates.forEach { candidate ->
            jsonVariants(candidate).forEach { variant ->
                runCatching { JSONObject(variant) }
                    .onSuccess { parsed += it }
                    .onFailure { lastError = it }
            }
        }
        parsed.firstOrNull { it.has("status") }?.let { return it }
        parsed.firstOrNull()?.let { return it }
        throw IllegalStateException(
            lastError?.message?.let { "AI 返回不是合法 JSON: $it" } ?: "AI 返回不是合法 JSON"
        )
    }

    private fun readTextValue(value: Any?): String {
        return when (value) {
            is String -> value
            is JSONObject -> listOf("text", "content", "summary", "thinking", "analysis")
                .asSequence()
                .map { key -> readTextValue(value.opt(key)) }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
            is JSONArray -> buildString {
                for (index in 0 until value.length()) {
                    val text = readTextValue(value.opt(index))
                    if (text.isBlank()) continue
                    if (isNotEmpty() && !endsWith('\n') && !text.startsWith('\n')) append('\n')
                    append(text)
                }
            }
            else -> ""
        }
    }

    private fun extractJsonObjectCandidates(value: String): List<String> {
        if (value.isBlank()) return emptyList()
        val result = ArrayList<String>()
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false
        value.forEachIndexed { index, char ->
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                return@forEachIndexed
            }
            when (char) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = index
                    depth++
                }
                '}' -> {
                    if (depth <= 0) return@forEachIndexed
                    depth--
                    if (depth == 0 && start >= 0) {
                        result += value.substring(start, index + 1)
                        start = -1
                    }
                }
            }
        }
        return result
    }

    private fun jsonVariants(candidate: String): List<String> {
        val variants = LinkedHashSet<String>()
        variants += candidate
        val controlsEscaped = escapeRawControlCharacters(candidate)
        variants += controlsEscaped
        variants += removeTrailingCommas(candidate)
        variants += removeTrailingCommas(controlsEscaped)
        return variants.toList()
    }

    private fun escapeRawControlCharacters(value: String): String {
        val result = StringBuilder(value.length)
        var inString = false
        var escaped = false
        value.forEach { char ->
            if (!inString) {
                result.append(char)
                if (char == '"') inString = true
                return@forEach
            }
            if (escaped) {
                if (char.code < 0x20) {
                    result.append("\\u").append(char.code.toString(16).padStart(4, '0'))
                } else {
                    result.append(char)
                }
                escaped = false
                return@forEach
            }
            when {
                char == '\\' -> {
                    result.append(char)
                    escaped = true
                }
                char == '"' -> {
                    result.append(char)
                    inString = false
                }
                char.code < 0x20 -> when (char) {
                    '\n' -> result.append("\\n")
                    '\r' -> result.append("\\r")
                    '\t' -> result.append("\\t")
                    '\b' -> result.append("\\b")
                    '\u000C' -> result.append("\\f")
                    else -> result.append("\\u").append(char.code.toString(16).padStart(4, '0'))
                }
                else -> result.append(char)
            }
        }
        return result.toString()
    }

    private fun removeTrailingCommas(value: String): String {
        val result = StringBuilder(value.length)
        var inString = false
        var escaped = false
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (inString) {
                result.append(char)
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                index++
                continue
            }
            if (char == '"') {
                inString = true
                result.append(char)
                index++
                continue
            }
            if (char == ',') {
                var next = index + 1
                while (next < value.length && value[next].isWhitespace()) next++
                if (next < value.length && (value[next] == '}' || value[next] == ']')) {
                    index++
                    continue
                }
            }
            result.append(char)
            index++
        }
        return result.toString()
    }
}
