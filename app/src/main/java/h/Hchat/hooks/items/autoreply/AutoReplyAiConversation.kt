package h.Hchat.hooks.items.autoreply

import android.content.Context
import h.Hchat.utils.HLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "[Hchat:AutoReply]"

/** 自动回复 AI 历史、模型发现和请求。 */
internal object AutoReplyAiConversation {
    private val httpClient = OkHttpClient.Builder()
        .pingInterval(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val aiHistories = ConcurrentHashMap<String, MutableList<AiMessage>>()

    fun clear() {
        aiHistories.clear()
    }

fun fetchModels(apiBaseUrl: String, apiKey: String): List<String> {
    val urls = AutoReplyAiProtocol.candidateModelUrls(apiBaseUrl)
    for (url in urls) {
        val models = runCatching {
            val request = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .apply {
                    if (apiKey.isNotBlank()) addHeader("Authorization", "Bearer $apiKey")
                }
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful || text.isBlank()) return@use emptyList<String>()
                AutoReplyAiProtocol.parseModelList(text)
            }
        }.getOrElse {
            HLog.e("$TAG 拉取模型列表失败: ${it.message}", it)
            emptyList()
        }
        if (models.isNotEmpty()) return models
    }
    return emptyList()
}

fun testConnectivity(config: AutoReplyAiConfig): String {
    if (config.apiKey.isBlank() || config.apiBaseUrl.isBlank() || config.model.isBlank()) {
        return "请先填写 API Key、API 地址和模型"
    }
    val history = listOf(
        AiMessage("system", config.systemPrompt.ifBlank { AutoReplySettings.DEFAULT_AI_SYSTEM_PROMPT }),
        AiMessage("user", "请只回复 OK")
    )
    val nonStreamOk = AutoReplyAiClient.callOnce(httpClient, config.copy(stream = false), history).orEmpty().isNotBlank()
    val streamOk = AutoReplyAiClient.callStream(httpClient, config.copy(stream = true), history).orEmpty().isNotBlank()
    return when {
        nonStreamOk && streamOk -> "流式、非流式都可用"
        nonStreamOk -> "非流式可用，流式不可用"
        streamOk -> "流式可用，非流式不可用"
        else -> "流式、非流式都不可用"
    }
}

fun question(message: MessageContext): String =
    message.content.replace(Regex("""@[^\s]+\s+"""), "").trim()

fun request(talker: String, config: AutoReplyAiConfig, question: String): String {
    val history = aiHistories.getOrPut(talker) {
        mutableListOf<AiMessage>().also {
            if (config.systemPrompt.isNotBlank()) it += AiMessage("system", config.systemPrompt)
        }
    }
    synchronized(history) {
        if (history.firstOrNull()?.role == "system" && history.first().content != config.systemPrompt) {
            if (config.systemPrompt.isBlank()) history.removeAt(0) else history[0] = AiMessage("system", config.systemPrompt)
        } else if (history.none { it.role == "system" } && config.systemPrompt.isNotBlank()) {
            history.add(0, AiMessage("system", config.systemPrompt))
        }
        history += AiMessage("user", question)
        trimHistory(history, config.contextLimit)
        val answer = if (config.stream) {
            AutoReplyAiClient.callStream(httpClient, config, history) ?: AutoReplyAiClient.callOnce(httpClient, config, history)
        } else {
            AutoReplyAiClient.callOnce(httpClient, config, history) ?: AutoReplyAiClient.callStream(httpClient, config, history)
        }.orEmpty().cleanAiText()
        if (answer.isNotBlank()) {
            history += AiMessage("assistant", answer)
            trimHistory(history, config.contextLimit)
        }
        return answer
    }
}
}
