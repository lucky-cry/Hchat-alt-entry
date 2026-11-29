package h.Hchat.hooks.items.script.agent

import android.net.Uri
import org.json.JSONArray
import java.security.MessageDigest

/** Agent 请求的提示缓存键与 OpenAI 兼容能力判断。 */
internal object AgentPromptCache {
    fun key(model: String, stablePrompt: String, tools: JSONArray): String {
        val source = buildString {
            append(model.trim())
            append('\n')
            append(stablePrompt)
            append('\n')
            append(tools.toString())
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "hchat-agent-${digest.take(40)}"
    }

    fun capabilityKey(config: ScriptPluginAgentConfig): String {
        return listOf(
            config.endpointMode,
            config.promptCacheMode,
            ScriptPluginAgentSettings.requestUrl(config, stream = true),
            config.model.trim()
        ).joinToString("|")
    }

    fun supportsOpenAi(config: ScriptPluginAgentConfig): Boolean {
        if (config.promptCacheMode == ScriptPluginAgentSettings.PROMPT_CACHE_OFF) return false
        if (config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_ANTHROPIC ||
            config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI
        ) {
            return false
        }
        if (config.promptCacheMode == ScriptPluginAgentSettings.PROMPT_CACHE_FORCE) return true
        if (config.endpointMode != ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI) return false
        val address = ScriptPluginAgentSettings.normalizedApiAddress(
            config.apiBaseUrl,
            config.endpointMode,
            config.apiPath
        )
        return Uri.parse(address).host.equals("api.openai.com", ignoreCase = true)
    }
}
