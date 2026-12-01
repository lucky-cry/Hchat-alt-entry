package h.Hchat.hooks.items.script.agent

import java.io.IOException

internal class TransientAgentHttpException(
    message: String,
    val retryAfterMillis: Long? = null
) : IOException(message)

/** Agent HTTP 请求重试判定与等待。 */
internal object ScriptPluginAgentRetry {
    fun isTransientRequestFailure(error: Throwable): Boolean {
        return error is IOException || error.cause?.let(::isTransientRequestFailure) == true
    }

    fun waitBeforeRetry(
        cancellation: ScriptPluginAgentCancellation,
        retryNumber: Int,
        error: Throwable
    ) {
        val retryAfter = generateSequence(error) { it.cause }
            .filterIsInstance<TransientAgentHttpException>()
            .firstOrNull()
            ?.retryAfterMillis
            ?: 0L
        val exponential = listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 20_000L)
            .getOrElse((retryNumber - 1).coerceAtLeast(0)) { 20_000L }
        var remaining = maxOf(exponential, retryAfter)
        while (remaining > 0L) {
            cancellation.throwIfCancelled()
            val sleep = remaining.coerceAtMost(100L)
            Thread.sleep(sleep)
            remaining -= sleep
        }
    }
}
