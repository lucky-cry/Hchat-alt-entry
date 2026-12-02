package h.Hchat.hooks.items.script.agent

import android.os.SystemClock
import java.io.BufferedReader
import java.io.IOException
import org.json.JSONObject

/** Agent SSE 流式响应读取与增量解析。 */
internal object ScriptPluginAgentStreamReader {
    private const val STREAM_UPDATE_INTERVAL_MS = 60L

fun readStream(
    config: ScriptPluginAgentConfig,
    reader: BufferedReader,
    cancellation: ScriptPluginAgentCancellation,
    onUpdate: (ScriptPluginAgentStreamUpdate) -> Unit,
    firstLine: String? = null
): ScriptPluginAgentClient.StreamCapture {
    val content = StringBuilder()
    val reasoning = StringBuilder()
    val nativeToolCalls = LinkedHashMap<String, NativeToolCallBuilder>()
    var lastPublishedAt = 0L
    var publishedReply = ""
    var publishedReasoning = ""
    var pendingUpdate: ScriptPluginAgentStreamUpdate? = null
    var streamCompleted = false
    fun dispatch(update: ScriptPluginAgentStreamUpdate) {
        val replyRevision = ScriptPluginAgentTextMerge.isStreamRevision(publishedReply, update.reply)
        val reasoningRevision = ScriptPluginAgentTextMerge.isStreamRevision(publishedReasoning, update.reasoning)
        val replyDelta = if (replyRevision) update.reply else ScriptPluginAgentTextMerge.appendOnlyDelta(publishedReply, update.reply)
        val reasoningDelta = if (reasoningRevision) update.reasoning else ScriptPluginAgentTextMerge.appendOnlyDelta(publishedReasoning, update.reasoning)
        if (update.reply.isNotEmpty()) {
            publishedReply = ScriptPluginAgentTextMerge.mergeCumulativeText(publishedReply, update.reply)
        }
        if (update.reasoning.isNotEmpty()) {
            publishedReasoning = ScriptPluginAgentTextMerge.mergeCumulativeText(publishedReasoning, update.reasoning)
        }
        onUpdate(
            update.copy(
                reply = replyDelta,
                reasoning = reasoningDelta,
                replyRevision = replyRevision,
                reasoningRevision = reasoningRevision
            )
        )
    }
    fun publish(update: ScriptPluginAgentStreamUpdate, force: Boolean = false) {
        pendingUpdate = update
        val now = SystemClock.uptimeMillis()
        if (force || now - lastPublishedAt >= STREAM_UPDATE_INTERVAL_MS) {
            pendingUpdate?.let(::dispatch)
            pendingUpdate = null
            lastPublishedAt = now
        }
    }
    fun consume(line: String) {
        cancellation.throwIfCancelled()
        val data = line.trim().takeIf { it.startsWith("data:") }
            ?.removePrefix("data:")?.trim().orEmpty()
        if (data.isBlank()) return
        if (data == "[DONE]") {
            streamCompleted = true
            return
        }
        val payload = runCatching { JSONObject(data) }.getOrNull() ?: return
        val providerDelta = ScriptPluginAgentProviderAdapter.nativeStreamDelta(config, payload)
        val delta = if (providerDelta != null) {
            if (providerDelta.completed) streamCompleted = true
            StreamDelta(
                providerDelta.content,
                providerDelta.reasoning,
                providerDelta.toolCalls.map { call ->
                    NativeToolDelta(call.index, call.id, call.name, call.arguments, call.providerMetadata)
                }
            )
        } else {
            val choices = payload.optJSONArray("choices")
            if (choices != null) {
                for (index in 0 until choices.length()) {
                    val finishReason = choices.optJSONObject(index)?.opt("finish_reason")
                    if (finishReason != null && finishReason != JSONObject.NULL && finishReason.toString().isNotBlank()) {
                        streamCompleted = true
                    }
                }
            }
            runCatching { streamDelta(payload) }.getOrNull() ?: return
        }
        delta.toolCalls.forEach { toolDelta ->
            val aggregationKey = if (
                config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI &&
                toolDelta.id.isNotBlank()
            ) {
                "id:${toolDelta.id}"
            } else {
                "index:${toolDelta.index}"
            }
            val current = nativeToolCalls[aggregationKey]
            nativeToolCalls[aggregationKey] = NativeToolCallBuilder(
                id = ScriptPluginAgentTextMerge.appendStream(current?.id.orEmpty(), toolDelta.id),
                name = ScriptPluginAgentTextMerge.appendStream(current?.name.orEmpty(), toolDelta.name),
                arguments = ScriptPluginAgentTextMerge.appendStream(
                    current?.arguments.orEmpty(),
                    toolDelta.arguments
                ),
                providerMetadata = toolDelta.providerMetadata.ifBlank { current?.providerMetadata.orEmpty() }
            )
        }
        if (delta.reasoning.isNotBlank()) {
            reasoning.replace(
                0,
                reasoning.length,
                ScriptPluginAgentTextMerge.mergeCumulativeText(reasoning.toString(), delta.reasoning)
            )
        }
        if (delta.content.isNotEmpty()) {
            content.replace(0, content.length, ScriptPluginAgentTextMerge.mergeCumulativeText(content.toString(), delta.content))
            publish(ScriptPluginAgentTurnParser.streamUpdate(content.toString(), reasoning.toString()))
        } else if (delta.reasoning.isNotBlank()) {
            publish(
                ScriptPluginAgentStreamUpdate(
                    reasoning = reasoning.toString()
                )
            )
        }
    }
    firstLine?.let(::consume)
    reader.useLines { lines -> lines.forEach(::consume) }
    pendingUpdate?.let { publish(it, force = true) }
    if (!streamCompleted) throw IOException("AI 流式响应意外中断")
    return ScriptPluginAgentClient.StreamCapture(
        content = content.toString(),
        reasoning = reasoning.toString(),
        nativeToolCalls = nativeToolCalls.values.mapNotNull { call ->
            call.name.takeIf { it.isNotBlank() }?.let {
                ScriptPluginAgentClient.NativeToolCall(call.id, it, call.arguments.ifBlank { "{}" }, call.providerMetadata)
            }
        }
    )
}

internal data class NativeToolCallBuilder(
    val id: String = "",
    val name: String = "",
    val arguments: String = "",
    val providerMetadata: String = ""
)

internal data class NativeToolDelta(
    val index: Int,
    val id: String,
    val name: String,
    val arguments: String,
    val providerMetadata: String = ""
)

internal data class StreamDelta(
    val content: String,
    val reasoning: String,
    val toolCalls: List<NativeToolDelta> = emptyList()
)

fun streamDelta(root: JSONObject): StreamDelta {
    val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return StreamDelta("", "")
    val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return StreamDelta("", "")
    val content = ScriptPluginAgentTurnParser.readContentValue(delta.opt("content"))
    val reasoning = ScriptPluginAgentJson.readReasoningValue(delta)
    val toolCalls = delta.optJSONArray("tool_calls")?.let { calls ->
        buildList {
            for (index in 0 until calls.length()) {
                val call = calls.optJSONObject(index) ?: continue
                val function = call.optJSONObject("function")
                add(
                    NativeToolDelta(
                        index = call.optInt("index", index),
                        id = ScriptPluginAgentNativeTools.toolCallString(call, "id"),
                        name = ScriptPluginAgentNativeTools.toolCallString(function, "name"),
                        arguments = ScriptPluginAgentNativeTools.toolCallString(function, "arguments"),
                        providerMetadata = ScriptPluginAgentNativeTools.openAiToolProviderMetadata(call)
                    )
                )
            }
        }
    }.orEmpty()
    return StreamDelta(content, reasoning, toolCalls)
}
}
