package h.Hchat.hooks.items.autoreply

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** 自动回复限流回归：次数上限、按会话/发送者隔离、冷却时间与推进。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoReplyReplyLimiterTest {
    private fun rule(id: String, max: Int = 0, cooldown: Long = 0L) = AutoReplyRule(
        id = id,
        maxReplyCount = max,
        cooldownSeconds = cooldown
    )

    @Test
    fun unlimitedRuleAlwaysAllows() {
        val unlimited = rule("unlimited")
        repeat(5) { assertTrue(AutoReplyReplyLimiter.countAndCheck(unlimited, MessageContext("wxid_a", "wxid_s"))) }
    }

    @Test
    fun countStopsAtMaxAndIsolatesKeys() {
        val limited = rule("limited", max = 2)
        val ctx = MessageContext("wxid_a", "wxid_s")
        assertTrue(AutoReplyReplyLimiter.countAndCheck(limited, ctx))
        assertTrue(AutoReplyReplyLimiter.countAndCheck(limited, ctx))
        assertFalse(AutoReplyReplyLimiter.countAndCheck(limited, ctx))
        // 不同会话/发送者/规则互不影响
        assertTrue(AutoReplyReplyLimiter.countAndCheck(limited, MessageContext("wxid_b", "wxid_s")))
        assertTrue(AutoReplyReplyLimiter.countAndCheck(limited, MessageContext("wxid_a", "wxid_s2")))
        assertTrue(AutoReplyReplyLimiter.countAndCheck(rule("limited-other", max = 1), ctx))
    }

    @Test
    fun noCooldownWhenDisabled() {
        val rule = rule("cooldown-zero", cooldown = 0L)
        assertFalse(AutoReplyReplyLimiter.isCoolingDown(rule, "wxid_a"))
        AutoReplyReplyLimiter.markCooldown(rule, "wxid_a")
        assertFalse(AutoReplyReplyLimiter.isCoolingDown(rule, "wxid_a"))
    }

    @Test
    fun cooldownExpiresAfterConfiguredSeconds() {
        val rule = rule("cooldown", cooldown = 30L)
        val talker = "wxid_cooldown"
        assertFalse(AutoReplyReplyLimiter.isCoolingDown(rule, talker))
        AutoReplyReplyLimiter.markCooldown(rule, talker)
        assertTrue(AutoReplyReplyLimiter.isCoolingDown(rule, talker))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(29))
        assertTrue(AutoReplyReplyLimiter.isCoolingDown(rule, talker))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        assertFalse(AutoReplyReplyLimiter.isCoolingDown(rule, talker))
    }

    @Test
    fun cooldownIsPerTalker() {
        val rule = rule("cooldown-key", cooldown = 60L)
        AutoReplyReplyLimiter.markCooldown(rule, "wxid_a")
        assertTrue(AutoReplyReplyLimiter.isCoolingDown(rule, "wxid_a"))
        assertFalse(AutoReplyReplyLimiter.isCoolingDown(rule, "wxid_b"))
    }
}
