package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject

/** Agent 工具 schema 与 JSON 规范化辅助。 */
internal object AgentJsonProtocol {
    private val ORDER_INSENSITIVE_SCHEMA_ARRAY_KEYS = setOf("required", "enum", "type")

    fun canonicalObject(source: JSONObject): JSONObject {
        return JSONObject().apply {
            source.keys().asSequence().toList().sorted().forEach { key ->
                put(key, canonicalValue(source.opt(key), key))
            }
        }
    }

    fun canonicalValue(value: Any?, parentKey: String = ""): Any? {
        return when (value) {
            is JSONObject -> canonicalObject(value)
            is JSONArray -> JSONArray().apply {
                val values = (0 until value.length()).map { index ->
                    canonicalValue(value.opt(index))
                }
                val normalized = if (
                    parentKey in ORDER_INSENSITIVE_SCHEMA_ARRAY_KEYS &&
                    values.all { it !is JSONObject && it !is JSONArray }
                ) {
                    values.sortedBy { it.toString() }
                } else {
                    values
                }
                normalized.forEach { item -> put(item) }
            }
            else -> value
        }
    }

    fun functionTool(name: String, description: String, parameters: JSONObject): JSONObject {
        return JSONObject().apply {
            put("type", "function")
            put("function", JSONObject().apply {
                put("name", name)
                put("description", description)
                put("parameters", parameters)
            })
        }
    }

    fun nativeFunctionName(name: String): String {
        val clean = name.replace(Regex("[^A-Za-z0-9_-]"), "_")
        if (clean.length <= 64) return clean
        return clean.take(54) + "_" + Integer.toHexString(name.hashCode()).takeLast(9)
    }

    fun canonicalToolName(value: String): String {
        return value
            .replace(Regex("([a-z0-9])([A-Z])"), "\$1_\$2")
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .lowercase()
    }
}
