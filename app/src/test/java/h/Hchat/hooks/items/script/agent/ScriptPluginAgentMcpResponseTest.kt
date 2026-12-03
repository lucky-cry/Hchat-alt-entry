package h.Hchat.hooks.items.script.agent

import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** MCP 响应解析回归：JSON/SSE、ID 匹配、JSON-RPC 校验、大小上限与取消。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScriptPluginAgentMcpResponseTest {
    private fun input(text: String) = ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))

    private fun message(text: String, type: String = "application/json", id: Long = 1L, cancelled: () -> Unit = {}) =
        ScriptPluginAgentMcpResponse.read(input(text), type, id, cancelled)

    private fun failure(block: () -> Unit): String = try {
        block()
        fail("应当抛异常")
        ""
    } catch (error: Exception) {
        error.message.orEmpty()
    }

    @Test
    fun plainJsonResultIsParsed() {
        val result = message("""{"jsonrpc":"2.0","id":1,"result":{"ok":true}}""")
        assertEquals(1L, result.getLong("id"))
        assertTrue(result.getJSONObject("result").getBoolean("ok"))
    }

    @Test
    fun rejectsIdMismatchAndInvalidJsonRpc() {
        assertTrue(failure { message("""{"jsonrpc":"2.0","id":2,"result":{}}""") }.contains("ID 不匹配"))
        assertTrue(failure { message("""{"jsonrpc":"1.0","id":1,"result":{}}""") }.contains("JSON-RPC"))
    }

    @Test
    fun requiresExactlyOneOfResultOrError() {
        assertTrue(failure { message("""{"jsonrpc":"2.0","id":1}""") }.contains("result/error"))
        assertTrue(failure { message("""{"jsonrpc":"2.0","id":1,"result":{},"error":{}}""") }.contains("result/error"))
    }

    @Test
    fun rejectsBlankBody() {
        assertTrue(failure { message("   ") }.contains("返回为空"))
    }

    @Test
    fun eventStreamSkipsNotificationsAndEchoes() {
        val sse = """
            : keep-alive
            data: {"jsonrpc":"2.0","method":"notifications/message","params":{}}

            data: {"jsonrpc":"2.0","id":1,
            data: "result":{"ok":true}}

        """.trimIndent() + "\n"
        val result = message(sse, type = "text/event-stream")
        assertTrue(result.getJSONObject("result").getBoolean("ok"))
    }

    @Test
    fun eventStreamWithoutBlankLineIsIncomplete() {
        val sse = "data: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}"
        assertTrue(failure { message(sse, type = "text/event-stream") }.contains("没有完整"))
    }

    @Test
    fun oversizedResponseIsRejected() {
        val huge = ByteArray(ScriptPluginAgentMcpResponse.MAX_RESPONSE_BYTES + 16) { 'a'.code.toByte() }
        assertTrue(failure {
            ScriptPluginAgentMcpResponse.read(ByteArrayInputStream(huge), "application/json", 1L)
        }.contains("超过"))
    }

    @Test
    fun cancellationIsPropagated() {
        var calls = 0
        val result = try {
            ScriptPluginAgentMcpResponse.read(
                input("""{"jsonrpc":"2.0","id":1,"result":{}}"""),
                "application/json",
                1L
            ) {
                calls++
                if (calls > 1) throw CancellationException("cancelled")
            }
            null
        } catch (error: CancellationException) {
            error
        }
        assertTrue(result != null)
    }
}
