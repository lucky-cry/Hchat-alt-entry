package h.Hchat.hooks.items.autoreply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** AI 接口地址推导与模型列表解析回归。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoReplyAiProtocolTest {
    private fun config(base: String, path: String) = AutoReplyAiConfig(
        apiKey = "k",
        apiBaseUrl = base,
        apiPath = path,
        model = "m",
        systemPrompt = "",
        contextLimit = 1,
        stream = false
    )

    @Test
    fun finalUrlJoinsBaseAndPath() {
        assertEquals("https://api.x.com/v1/chat/completions", AutoReplyAiProtocol.finalUrl(config("https://api.x.com/v1", "/chat/completions")))
        assertEquals("https://api.x.com/v1/chat/completions", AutoReplyAiProtocol.finalUrl(config("https://api.x.com/v1/", "chat/completions")))
        val defaultPath = AutoReplyAiProtocol.finalUrl(config("https://api.x.com", " "))
        assertTrue(defaultPath.startsWith("https://api.x.com/"))
        assertTrue(defaultPath.endsWith(AutoReplySettings.DEFAULT_AI_API_PATH))
    }

    @Test
    fun candidateModelUrlsDeriveFromChatCompletions() {
        assertEquals(
            listOf("https://api.x.com/v1/models"),
            AutoReplyAiProtocol.candidateModelUrls("https://api.x.com/v1/chat/completions")
        )
        assertEquals(
            listOf("https://api.x.com/v1/models"),
            AutoReplyAiProtocol.candidateModelUrls("https://api.x.com/v1")
        )
        assertTrue(AutoReplyAiProtocol.candidateModelUrls(" ").isEmpty())
    }

    @Test
    fun parseModelListSupportsDataModelsAndResult() {
        assertEquals(
            listOf("a", "b"),
            AutoReplyAiProtocol.parseModelList("""{"data":[{"id":"b"},{"id":"a"},{"id":""}]}""")
        )
        assertEquals(
            listOf("c", "d"),
            AutoReplyAiProtocol.parseModelList("""{"models":["c",{"name":"d"}]}""")
        )
        assertEquals(
            listOf("e"),
            AutoReplyAiProtocol.parseModelList("""{"result":["e"]}""")
        )
    }

    @Test
    fun parseModelListHandlesBrokenJson() {
        assertTrue(AutoReplyAiProtocol.parseModelList("not-json").isEmpty())
        assertTrue(AutoReplyAiProtocol.parseModelList("""{"data":null}""").isEmpty())
        assertTrue(AutoReplyAiProtocol.parseModelList("").isEmpty())
    }
}
