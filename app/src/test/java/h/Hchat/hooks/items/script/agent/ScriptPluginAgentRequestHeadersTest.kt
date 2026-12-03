package h.Hchat.hooks.items.script.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 自定义请求头解析/合并回归：格式校验、保留头、敏感头与大小写覆盖规则。 */
class ScriptPluginAgentRequestHeadersTest {
    private fun config(
        headers: Map<String, String> = emptyMap(),
        allowAuthOverride: Boolean = false
    ) = ScriptPluginAgentConfig(
        apiBaseUrl = "https://api.example.com/v1",
        apiPath = "/chat/completions",
        apiKey = "k",
        model = "m",
        customHeaders = headers,
        allowAuthHeaderOverride = allowAuthOverride
    )

    @Test
    fun parseAcceptsValidHeadersAndSkipsBlankLines() {
        val parsed = ScriptPluginAgentRequestHeaders.parse(
            "X-Trace: abc\r\n\n X-Empty:  \nAccept-Language: zh-CN\t"
        )
        assertEquals("abc", parsed["X-Trace"])
        assertEquals("", parsed["X-Empty"])
        assertEquals("zh-CN", parsed["Accept-Language"])
    }

    @Test
    fun parseRejectsMalformedHeaders() {
        fun message(text: String): String = try {
            ScriptPluginAgentRequestHeaders.parse(text)
            fail("应当抛异常")
            ""
        } catch (error: IllegalArgumentException) {
            error.message.orEmpty()
        }
        assertTrue(message("no-colon").contains("名称: 值"))
        assertTrue(message("Bad Name: v").contains("名称无效"))
        assertTrue(message("Host: example.com").contains("由客户端管理"))
        assertTrue(message("Content-Type: text/plain").contains("由客户端管理"))
        assertTrue(message("X-Test: 值").contains("无效字符"))
        assertTrue(message("X-Test: ok\nX-Test: dup").contains("名称重复"))
        assertTrue(message("X-Test: ok\nx-test: dup").contains("名称重复"))
    }

    @Test
    fun sensitiveNamesAreCaseInsensitive() {
        assertTrue(ScriptPluginAgentRequestHeaders.isSensitiveName("Authorization"))
        assertTrue(ScriptPluginAgentRequestHeaders.isSensitiveName("X-Api-Key"))
        assertTrue(ScriptPluginAgentRequestHeaders.isSensitiveName("COOKIE"))
        assertFalse(ScriptPluginAgentRequestHeaders.isSensitiveName("X-Trace"))
    }

    @Test
    fun mergeWithoutCustomHeadersKeepsDefaults() {
        val defaults = mapOf("Authorization" to "Bearer default")
        assertEquals(defaults, ScriptPluginAgentRequestHeaders.merge(defaults, config()))
    }

    @Test
    fun mergeAddsNewHeadersAndRejectsReservedOrInvalid() {
        val merged = ScriptPluginAgentRequestHeaders.merge(
            mapOf("Accept" to "application/json"),
            config(mapOf("X-Trace" to "abc"))
        )
        assertEquals("abc", merged["X-Trace"])
        assertEquals("application/json", merged["Accept"].orEmpty())

        val reserved = try {
            ScriptPluginAgentRequestHeaders.merge(emptyMap(), config(mapOf("host" to "evil")))
            fail("应当拒绝保留头")
            ""
        } catch (error: IllegalArgumentException) {
            error.message.orEmpty()
        }
        assertTrue(reserved.contains("自定义请求头无效"))

        val invalidValue = try {
            ScriptPluginAgentRequestHeaders.merge(emptyMap(), config(mapOf("X-Test" to "中文")))
            fail("应当拒绝非法值")
            ""
        } catch (error: IllegalArgumentException) {
            error.message.orEmpty()
        }
        assertTrue(invalidValue.contains("自定义请求头无效"))
    }

    @Test
    fun mergeOnlyOverridesAuthHeadersWhenAllowed() {
        val defaults = mapOf("Authorization" to "Bearer default", "X-Trace" to "old")
        val overridden = ScriptPluginAgentRequestHeaders.merge(
            defaults,
            config(mapOf("authorization" to "Bearer custom"), allowAuthOverride = true)
        )
        assertEquals("Bearer custom", overridden["Authorization"])

        val notAllowed = ScriptPluginAgentRequestHeaders.merge(
            defaults,
            config(mapOf("Authorization" to "Bearer custom"))
        )
        assertEquals("Bearer default", notAllowed["Authorization"])

        // 非鉴权头即使允许 override 也不覆盖
        val trace = ScriptPluginAgentRequestHeaders.merge(
            defaults,
            config(mapOf("x-trace" to "new"), allowAuthOverride = true)
        )
        assertEquals("old", trace["X-Trace"])
    }
}
