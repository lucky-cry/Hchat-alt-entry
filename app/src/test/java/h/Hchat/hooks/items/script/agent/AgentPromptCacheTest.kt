package h.Hchat.hooks.items.script.agent

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Prompt 缓存键与 OpenAI 缓存能力判断回归。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AgentPromptCacheTest {
    private fun config(
        base: String = "https://api.openai.com/v1",
        path: String = "/chat/completions",
        model: String = "gpt-4o",
        mode: String = ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI,
        cacheMode: String = ScriptPluginAgentSettings.PROMPT_CACHE_FORCE
    ) = ScriptPluginAgentConfig(
        apiBaseUrl = base,
        apiPath = path,
        apiKey = "key",
        model = model,
        endpointMode = mode,
        promptCacheMode = cacheMode
    )

    private fun tools(vararg names: String): JSONArray = JSONArray().apply {
        names.forEach { put(JSONObject().put("name", it)) }
    }

    @Test
    fun keyIsStableAndWellFormed() {
        val first = AgentPromptCache.key("gpt-4o", "prompt", tools("a"))
        val second = AgentPromptCache.key("gpt-4o", "prompt", tools("a"))
        assertEquals(first, second)
        assertTrue(first.startsWith("hchat-agent-"))
        assertEquals("hchat-agent-".length + 40, first.length)
        assertTrue(first.removePrefix("hchat-agent-").all { it in "0123456789abcdef" })
    }

    @Test
    fun keyChangesWithModelPromptOrTools() {
        val base = AgentPromptCache.key("gpt-4o", "prompt", tools("a"))
        assertNotEquals(base, AgentPromptCache.key("gpt-4.1", "prompt", tools("a")))
        assertNotEquals(base, AgentPromptCache.key("gpt-4o", "prompt2", tools("a")))
        assertNotEquals(base, AgentPromptCache.key("gpt-4o", "prompt", tools("b")))
    }

    @Test
    fun capabilityKeyTracksConfigChanges() {
        val base = AgentPromptCache.capabilityKey(config())
        assertEquals(base, AgentPromptCache.capabilityKey(config()))
        assertNotEquals(base, AgentPromptCache.capabilityKey(config(model = "gpt-4.1")))
        assertNotEquals(base, AgentPromptCache.capabilityKey(config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_DEEPSEEK)))
    }

    @Test
    fun cacheOffAlwaysUnsupported() {
        assertFalse(AgentPromptCache.supportsOpenAi(config(cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_OFF)))
        assertFalse(
            AgentPromptCache.supportsOpenAi(
                config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI, cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_OFF)
            )
        )
    }

    @Test
    fun anthropicAndGeminiNeverSupportOpenAiCache() {
        assertFalse(
            AgentPromptCache.supportsOpenAi(
                config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_ANTHROPIC, cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_FORCE)
            )
        )
        assertFalse(
            AgentPromptCache.supportsOpenAi(
                config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI, cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_FORCE)
            )
        )
    }

    @Test
    fun forceModeSupportsOpenAi() {
        assertTrue(
            AgentPromptCache.supportsOpenAi(
                config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_CUSTOM_URL, cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_FORCE)
            )
        )
    }

    @Test
    fun autoModeOnlyForOfficialOpenAiHost() {
        assertTrue(
            AgentPromptCache.supportsOpenAi(
                config(
                    base = "https://api.openai.com/v1",
                    mode = ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI,
                    cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_AUTO
                )
            )
        )
        assertFalse(
            AgentPromptCache.supportsOpenAi(
                config(
                    base = "https://proxy.example.com/v1",
                    mode = ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI,
                    cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_AUTO
                )
            )
        )
        assertFalse(
            AgentPromptCache.supportsOpenAi(
                config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI_COMPATIBLE, cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_AUTO)
            )
        )
        assertFalse(
            AgentPromptCache.supportsOpenAi(
                config(mode = ScriptPluginAgentSettings.ENDPOINT_MODE_DEEPSEEK, cacheMode = ScriptPluginAgentSettings.PROMPT_CACHE_AUTO)
            )
        )
    }
}
