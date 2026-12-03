package h.Hchat.hooks.items.automessageforward

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 自动转发规则持久化契约：新规则默认关闭、缺省消息类型=全部、编解码往返。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoMessageForwardSettingsTest {
    @Test
    fun blankOrBrokenConfigParsesToEmpty() {
        assertEquals(emptyList<AutoMessageForwardRule>(), AutoMessageForwardSettings.parseRules(""))
        assertEquals(emptyList<AutoMessageForwardRule>(), AutoMessageForwardSettings.parseRules("   "))
        assertEquals(emptyList<AutoMessageForwardRule>(), AutoMessageForwardSettings.parseRules("[]"))
        assertEquals(emptyList<AutoMessageForwardRule>(), AutoMessageForwardSettings.parseRules("{oops"))
    }

    @Test
    fun minimalRuleStaysDisabledByDefault() {
        val rules = AutoMessageForwardSettings.parseRules("""[{"id":"r1","name":"规则"}]""")
        assertEquals(1, rules.size)
        val rule = rules.first()
        assertFalse(rule.enabled)
        assertFalse(rule.forwardOwnMessages)
        assertFalse(rule.followSourceRecall)
        assertFalse(rule.delayEnabled)
        assertEquals(0L, rule.delaySeconds)
        assertEquals(
            "缺省消息类型视为全部支持类型",
            AutoMessageForwardSettings.supportedKinds,
            rule.messageKinds
        )
    }

    @Test
    fun ruleSurvivesEncodeDecodeRoundTrip() {
        val original = AutoMessageForwardRule(
            id = "rule-1",
            name = "转发到群",
            enabled = true,
            forwardOwnMessages = true,
            followSourceRecall = true,
            sourceIds = setOf("wxid_a"),
            targetIds = setOf("room@chatroom"),
            messageKinds = setOf("text", "image"),
            delayEnabled = true,
            delaySeconds = 5L,
            includeKeywordsEnabled = true,
            includeKeywords = "发货|物流",
            excludeKeywordsEnabled = true,
            excludeKeywords = "广告"
        )
        val decoded = AutoMessageForwardSettings.parseRules(
            AutoMessageForwardSettings.encodeRules(listOf(original))
        ).single()
        assertEquals(original.id, decoded.id)
        assertEquals(original.name, decoded.name)
        assertTrue(decoded.enabled)
        assertTrue(decoded.forwardOwnMessages)
        assertTrue(decoded.followSourceRecall)
        assertEquals(original.sourceIds, decoded.sourceIds)
        assertEquals(original.targetIds, decoded.targetIds)
        assertEquals(original.messageKinds, decoded.messageKinds)
        assertTrue(decoded.delayEnabled)
        assertEquals(original.delaySeconds, decoded.delaySeconds)
        assertEquals(original.includeKeywords, decoded.includeKeywords)
        assertEquals(original.excludeKeywords, decoded.excludeKeywords)
    }

    @Test
    fun unknownMessageKindsAreDroppedOnDecode() {
        val rules = AutoMessageForwardSettings.parseRules(
            """[{"id":"r1","messageKinds":["text","not-a-kind"]}]"""
        )
        assertEquals(setOf("text"), rules.single().messageKinds)
    }
}
