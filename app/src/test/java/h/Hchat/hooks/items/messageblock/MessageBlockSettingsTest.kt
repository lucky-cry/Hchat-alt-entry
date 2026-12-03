package h.Hchat.hooks.items.messageblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 消息屏蔽配置的持久化契约：新增/迁移出来的名单默认关闭，编解码可无损往返。
 * 用 Robolectric 是为了拿到可用的 org.json（Gradle 单测里的 android.jar 是桩）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageBlockSettingsTest {
    private fun binding(enabled: Boolean = false) = MessageBlockBinding(
        id = "contact|room@chatroom",
        targetType = MessageBlockSettings.TARGET_CONTACT,
        targetId = "room@chatroom",
        label = "群聊",
        enabled = enabled,
        action = MessageBlockSettings.ACTION_BLOCK,
        templateIds = setOf("base"),
        customRules = true,
        typeAll = false,
        types = setOf("text", "image"),
        textKeywords = "广告|推广",
        quickBlockAll = false
    )

    @Test
    fun parseBindingsDefaultsNewEntriesToDisabled() {
        val json = """[{"targetType":"contact","targetId":"room@chatroom","label":"群聊","action":"block"}]"""
        val parsed = MessageBlockSettings.parseBindings(json)
        assertEquals(1, parsed.size)
        assertFalse("缺失 enabled 字段时默认关闭", parsed.first().enabled)
    }

    @Test
    fun bindingsSurviveEncodeDecodeRoundTrip() {
        val original = binding(enabled = true)
        val decoded = MessageBlockSettings.parseBindings(MessageBlockSettings.encodeBindings(listOf(original)))
        assertEquals(1, decoded.size)
        val item = decoded.first()
        assertEquals(original.targetType, item.targetType)
        assertEquals(original.targetId, item.targetId)
        assertEquals(original.label, item.label)
        assertTrue("显式 enabled=true 必须保留", item.enabled)
        assertEquals(original.action, item.action)
        assertEquals(original.templateIds, item.templateIds)
        assertTrue(item.customRules)
        assertEquals(original.types, item.types)
        assertEquals(original.textKeywords, item.textKeywords)
    }

    @Test
    fun encodedBindingsDeduplicateByTarget() {
        val encoded = MessageBlockSettings.encodeBindings(listOf(binding(), binding(enabled = true)))
        val decoded = MessageBlockSettings.parseBindings(encoded)
        assertEquals("同一 target 只保留一条", 1, decoded.size)
    }

    @Test
    fun defaultRulesStartDisabled() {
        val group = MessageBlockSettings.defaultRule(group = true)
        val official = MessageBlockSettings.defaultRule(group = false, official = true)
        assertFalse(group.enabled)
        assertFalse(official.enabled)
        assertFalse(group.customRules)
        assertFalse(official.typeAll)
        assertTrue(group.group)
        assertTrue(official.official)
    }

    @Test
    fun parseDefaultRuleWithoutPayloadStaysDisabled() {
        val rule = MessageBlockSettings.parseDefaultRule(null, group = true)
        assertFalse(rule.enabled)
        assertEquals("默认群聊规则", rule.label)
    }

    @Test
    fun targetMatchesPlainTalkerAndSender() {
        val settings = MessageBlockSettings(null)
        assertTrue(settings.targetMatches("room@chatroom", "room@chatroom", "wxid_a"))
        assertTrue(settings.targetMatches("wxid_a", "room@chatroom", "wxid_a"))
        assertFalse(settings.targetMatches("wxid_b", "room@chatroom", "wxid_a"))
    }

    @Test
    fun targetMatchesGroupMemberTokenOnlyForThatMember() {
        val settings = MessageBlockSettings(null)
        val token = "room@chatroom:wxid_a"
        assertTrue(settings.targetMatches(token, "room@chatroom", "wxid_a"))
        assertFalse(settings.targetMatches(token, "room@chatroom", "wxid_b"))
        assertFalse(settings.targetMatches(token, "other@chatroom", "wxid_a"))
    }

    @Test
    fun targetMatchesRejectsBlankInputs() {
        val settings = MessageBlockSettings(null)
        assertFalse(settings.targetMatches("", "room@chatroom", "wxid_a"))
        assertFalse(settings.targetMatches("room@chatroom", null, "wxid_a"))
        assertFalse(settings.targetMatches("room@chatroom", "room@chatroom", null))
    }
}
