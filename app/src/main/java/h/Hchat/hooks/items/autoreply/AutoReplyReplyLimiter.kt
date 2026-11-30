package h.Hchat.hooks.items.autoreply

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/** 自动回复次数限制与冷却。 */
internal object AutoReplyReplyLimiter {
    private val replyCounts = ConcurrentHashMap<String, Int>()
    private val lastReplyTimes = ConcurrentHashMap<String, Long>()

    fun countAndCheck(rule: AutoReplyRule, ctx: MessageContext): Boolean {
        if (rule.maxReplyCount <= 0) return true
        val key = "${rule.id}|${ctx.talker}|${ctx.sender}"
        val current = replyCounts[key] ?: 0
        if (current >= rule.maxReplyCount) return false
        replyCounts[key] = current + 1
        return true
    }

    fun isCoolingDown(rule: AutoReplyRule, talker: String): Boolean {
        if (rule.cooldownSeconds <= 0L) return false
        val key = replyCooldownKey(rule, talker)
        val lastReplyAt = lastReplyTimes[key] ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now >= lastReplyAt && now - lastReplyAt < replyCooldownMillis(rule)) return true
        lastReplyTimes.remove(key, lastReplyAt)
        return false
    }

    fun markCooldown(rule: AutoReplyRule, talker: String) {
        if (rule.cooldownSeconds <= 0L) return
        lastReplyTimes[replyCooldownKey(rule, talker)] = SystemClock.elapsedRealtime()
    }

    private fun replyCooldownKey(rule: AutoReplyRule, talker: String): String =
        "${rule.id}|$talker"

    private fun replyCooldownMillis(rule: AutoReplyRule): Long =
        rule.cooldownSeconds.coerceAtMost(Long.MAX_VALUE / 1000L) * 1000L
}
