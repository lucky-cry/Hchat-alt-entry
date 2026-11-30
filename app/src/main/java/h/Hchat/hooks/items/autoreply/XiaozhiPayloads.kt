package h.Hchat.hooks.items.autoreply

import org.json.JSONObject

/** 小智 WebSocket JSON payload 构造。 */
internal object XiaozhiPayloads {
    fun hello(config: AutoReplyXiaozhiConfig, mcpEnabledForRequest: Boolean): JSONObject {
        return JSONObject().apply {
            put("type", "hello")
            put("version", 1)
            if (mcpEnabledForRequest && config.mcpEndpointUrl.trim().isBlank()) {
                put("features", JSONObject().apply {
                    put("mcp", true)
                })
            }
            put("transport", "websocket")
            put("audio_params", JSONObject().apply {
                put("format", "opus")
                put("sample_rate", 16000)
                put("channels", 1)
                put("frame_duration", 60)
            })
            putVoiceRole(config)
        }
    }

    fun detect(sessionId: String, question: String, config: AutoReplyXiaozhiConfig): JSONObject {
        return JSONObject().apply {
            put("session_id", sessionId)
            put("type", "listen")
            put("state", "detect")
            put("mode", "manual")
            put("text", question)
            putVoiceRole(config)
        }
    }

    fun listenState(sessionId: String, state: String, config: AutoReplyXiaozhiConfig): JSONObject {
        return JSONObject().apply {
            put("session_id", sessionId)
            put("type", "listen")
            put("state", state)
            put("mode", "manual")
            putVoiceRole(config)
        }
    }

    private fun JSONObject.putVoiceRole(config: AutoReplyXiaozhiConfig) {
        config.voiceRole.trim().takeIf { it.isNotBlank() }?.let {
            put("tts_voice", it)
            put("voice", it)
        }
    }
}
