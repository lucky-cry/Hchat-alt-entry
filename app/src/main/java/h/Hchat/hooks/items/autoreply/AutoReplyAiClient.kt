package h.Hchat.hooks.items.autoreply

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 自动回复 AI 的非流式/流式请求。 */
internal object AutoReplyAiClient {
    fun callOnce(client: OkHttpClient, config: AutoReplyAiConfig, history: List<AiMessage>): String? {
        return runCatching {
            val body = requestBody(config, history, false)
            val response = client.newCall(
                Request.Builder()
                    .url(AutoReplyAiProtocol.finalUrl(config))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Authorization", "Bearer ${config.apiKey}")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute()
            response.use {
                val text = it.body?.string().orEmpty()
                if (!it.isSuccessful || text.isBlank()) return@runCatching null
                JSONObject(text).optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { value -> value.isNotBlank() }
            }
        }.getOrNull()
    }

    fun callStream(client: OkHttpClient, config: AutoReplyAiConfig, history: List<AiMessage>): String? {
        return runCatching {
            val body = requestBody(config, history, true)
            val response = client.newCall(
                Request.Builder()
                    .url(AutoReplyAiProtocol.finalUrl(config))
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Authorization", "Bearer ${config.apiKey}")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute()
            response.use {
                if (!it.isSuccessful) return@runCatching null
                val reader = it.body?.byteStream()?.bufferedReader(Charsets.UTF_8) ?: return@runCatching null
                val out = StringBuilder()
                reader.useLines { lines ->
                    lines.forEach { line ->
                        val data = line.trim().removePrefix("data:").trim()
                        if (data.isBlank() || data == line.trim() || data == "[DONE]") return@forEach
                        val obj = runCatching { JSONObject(data) }.getOrNull() ?: return@forEach
                        val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: return@forEach
                        val delta = choice.optJSONObject("delta")
                        val piece = delta?.optString("content").orEmpty()
                        if (piece.isNotBlank() && !piece.equals("null", ignoreCase = true)) out.append(piece)
                    }
                }
                out.toString().takeIf { value -> value.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun requestBody(config: AutoReplyAiConfig, history: List<AiMessage>, stream: Boolean): JSONObject {
        return JSONObject().apply {
            put("model", config.model)
            put("temperature", 0.7)
            put("stream", stream)
            put("messages", JSONArray().apply {
                history.forEach { msg ->
                    put(JSONObject().apply {
                        put("role", msg.role)
                        put("content", msg.content)
                    })
                }
            })
        }
    }
}
