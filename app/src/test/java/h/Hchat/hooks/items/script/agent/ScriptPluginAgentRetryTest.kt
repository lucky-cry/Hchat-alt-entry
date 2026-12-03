package h.Hchat.hooks.items.script.agent

import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Agent 重试判定回归：IO/嵌套 cause 视为可重试，业务异常不重试。 */
class ScriptPluginAgentRetryTest {
    @Test
    fun ioFailuresAreTransient() {
        assertTrue(ScriptPluginAgentRetry.isTransientRequestFailure(IOException("boom")))
        assertTrue(ScriptPluginAgentRetry.isTransientRequestFailure(SocketTimeoutException("timeout")))
        assertTrue(ScriptPluginAgentRetry.isTransientRequestFailure(TransientAgentHttpException("503")))
    }

    @Test
    fun nestedIoCauseIsTransient() {
        assertTrue(ScriptPluginAgentRetry.isTransientRequestFailure(RuntimeException(IOException("inner"))))
        assertTrue(
            ScriptPluginAgentRetry.isTransientRequestFailure(
                IllegalStateException(RuntimeException(IOException("deep")))
            )
        )
    }

    @Test
    fun nonIoFailuresAreNotTransient() {
        assertFalse(ScriptPluginAgentRetry.isTransientRequestFailure(RuntimeException("logic")))
        assertFalse(ScriptPluginAgentRetry.isTransientRequestFailure(IllegalArgumentException("bad")))
    }
}
