package h.Hchat.hooks.items.payment.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 红包规则纯逻辑回归：绑定目标匹配优先级、分隔符、随机延迟边界、静默时段开关。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RedPacketRuleConfigTest {
    @Test
    fun targetMatchesPrefersTalkerAndNormalizesUsernames() {
        assertTrue(RedPacketRuleConfig.targetMatches("wxid_a", "wxid_a", "wxid_other"))
        assertFalse(RedPacketRuleConfig.targetMatches("wxid_a", "wxid_b", "wxid_other"))
        assertFalse(RedPacketRuleConfig.targetMatches("wxid_a", "wxid_b", "wxid_a"))
        assertTrue(RedPacketRuleConfig.targetMatches("wxid_a", "", "wxid_a"))
        assertTrue(RedPacketRuleConfig.targetMatches("wxid_a", "wxid_a ]", ""))
        assertTrue(RedPacketRuleConfig.targetMatches("wxid_a", "", "wxid_a\n第二行"))
        assertFalse(RedPacketRuleConfig.targetMatches("", "wxid_a", "wxid_a"))
        assertFalse(RedPacketRuleConfig.targetMatches(null, "wxid_a", "wxid_a"))
    }

    @Test
    fun splitTokensSupportsCommonSeparators() {
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            RedPacketRuleConfig.splitTokens(" a |b,c，d\ne\r")
        )
        assertTrue(RedPacketRuleConfig.splitTokens(null).isEmpty())
        assertTrue(RedPacketRuleConfig.splitTokens(" , | ").isEmpty())
    }

    @Test
    fun fixedDelayIsClampedToZero() {
        assertEquals(1500L, testRedPacketRule(delayMode = 0, delayMs = 1500L).nextDelayMillis())
        assertEquals(0L, testRedPacketRule(delayMode = 0, delayMs = -10L).nextDelayMillis())
    }

    @Test
    fun randomDelayStaysWithinBounds() {
        val rule = testRedPacketRule(delayMode = RedPacketRuleConfig.DELAY_RANDOM, randomMinMs = 100L, randomMaxMs = 300L)
        repeat(100) {
            val value = rule.nextDelayMillis()
            assertTrue("随机延迟应在范围内: $value", value in 100L..301L)
        }
        val degenerate = testRedPacketRule(delayMode = RedPacketRuleConfig.DELAY_RANDOM, randomMinMs = 500L, randomMaxMs = 100L)
        assertEquals(500L, degenerate.nextDelayMillis())
    }

    @Test
    fun quietTimeDisabledNeverBlocks() {
        assertFalse(testRedPacketRule(quietEnabled = false, quietStartSecond = 0, quietEndSecond = 86399).isInQuietTime())
    }

    @Test
    fun quietTimeFullDayBlocks() {
        assertTrue(testRedPacketRule(quietEnabled = true, quietStartSecond = 0, quietEndSecond = 86399).isInQuietTime())
    }
}
