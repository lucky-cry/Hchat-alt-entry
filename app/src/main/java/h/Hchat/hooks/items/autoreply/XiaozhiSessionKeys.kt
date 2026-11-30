package h.Hchat.hooks.items.autoreply

import java.security.MessageDigest
import kotlin.random.Random

/** 小智会话、连接签名与 sessionId 生成。 */
internal object XiaozhiSessionKeys {
    fun sessionKey(config: AutoReplyXiaozhiConfig, talker: String): String {
        return "${config.serveUrl.trim()}|${config.consoleAgentId.trim()}|$talker"
    }

    fun newSessionId(talker: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$talker:${System.currentTimeMillis()}:${Random.nextLong()}".toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return "hchat_$digest"
    }

    fun socketSignature(config: AutoReplyXiaozhiConfig, mcpEnabledForRequest: Boolean): String {
        return listOf(
            config.serveUrl.trim(),
            config.consoleAgentId.trim(),
            config.voiceRole.trim(),
            mcpEnabledForRequest.toString(),
            config.mcpEndpointUrl.trim().isBlank().toString()
        ).joinToString("|")
    }
}
