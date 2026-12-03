package h.Hchat.hooks.items.messageblock

import android.content.Context
import h.Hchat.hooks.api.model.WeChatParsedMessage
import h.Hchat.preferences.HchatStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 消息屏蔽规则回归：直接跑生产的 [MessageBlockRules]，不再依赖源码切片脚本。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageBlockRulesTest {
    private lateinit var context: Context
    private lateinit var settings: MessageBlockSettings

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        HchatStorage.preferences(context, MessageBlockSettings.PREFS_NAME).edit().clear().commit()
        settings = MessageBlockSettings(context)
    }

    private fun configure(
        bindings: List<MessageBlockBinding>,
        templates: List<MessageBlockTemplate> = emptyList(),
        defaultRule: MessageBlockDefaultRule = MessageBlockSettings.defaultRule(group = true)
    ) {
        HchatStorage.preferences(context, MessageBlockSettings.PREFS_NAME).edit()
            .putString(MessageBlockSettings.KEY_TEMPLATES, MessageBlockSettings.encodeTemplates(templates))
            .putString(MessageBlockSettings.KEY_BINDINGS, MessageBlockSettings.encodeBindings(bindings))
            .putString(
                MessageBlockSettings.KEY_DEFAULT_GROUP,
                MessageBlockSettings.encodeDefaultRule(defaultRule, group = true)
            )
            .commit()
    }

    private fun message(type: Int, content: String, source: String = "") = WeChatParsedMessage(
        "member:\n$content", content, "room@chatroom", "self", "member", "room@chatroom",
        "", "", true, false, type, 1L, 10L, source, "self"
    )

    private fun binding() = MessageBlockBinding(
        "contact|room@chatroom", MessageBlockSettings.TARGET_CONTACT, "room@chatroom", "群聊", true,
        MessageBlockSettings.ACTION_BLOCK, setOf("base"), customRules = true
    )

    private fun template() = MessageBlockTemplate("base", "基础模板", true, 0, "", "", "", "", true, emptySet(), "")

    @Test
    fun customBindingRulesDoNotDependOnTemplates() {
        val image = message(3, "<msg><img/></msg>")
        val text = message(1, "普通文字")
        val link = message(49, "<msg><appmsg><title>链接</title><type>5</type></appmsg></msg>")
        for (templates in listOf(listOf(template().copy(enabled = false)), emptyList(), listOf(template()))) {
            for ((type, sample) in listOf("text" to text, "image" to image, "link" to link)) {
                configure(listOf(binding().copy(types = setOf(type))), templates)
                assertTrue("专属${type}规则不能受模板启停/丢失影响", MessageBlockRules.shouldBlock(settings, sample))
            }
            configure(listOf(binding().copy(typeAll = true)), templates)
            for (sample in listOf(text, image, link)) {
                assertTrue("专属所有消息不能依赖模板", MessageBlockRules.shouldBlock(settings, sample))
            }
        }
    }

    @Test
    fun customBindingRulesRespectConfiguredTypesAndKeywords() {
        val text = message(1, "普通文字")
        configure(listOf(binding().copy(types = setOf("image"))))
        assertFalse("专属规则必须按自己勾选的类型匹配", MessageBlockRules.shouldBlock(settings, text))
        configure(listOf(binding().copy(types = setOf("text"), textKeywords = "命中")))
        assertFalse("专属文字关键词仍限制普通文字", MessageBlockRules.shouldBlock(settings, text))
        assertTrue("专属关键词命中应屏蔽", MessageBlockRules.shouldBlock(settings, message(1, "这里命中关键词")))
    }

    @Test
    fun disabledBindingDoesNotBlockOrFallBack() {
        val image = message(3, "<msg><img/></msg>")
        configure(listOf(binding().copy(enabled = false, typeAll = true)), listOf(template()))
        assertFalse("关闭名单仍不屏蔽", MessageBlockRules.shouldBlock(settings, image))
        val defaultRule = MessageBlockSettings.defaultRule(group = true)
            .copy(enabled = true, customRules = true, typeAll = true)
        configure(listOf(binding().copy(enabled = false)), defaultRule = defaultRule)
        assertFalse("关闭名单不能回落到默认屏蔽", MessageBlockRules.shouldBlock(settings, image))
    }

    @Test
    fun plainTemplateBindingFollowsEnabledTemplates() {
        val image = message(3, "<msg><img/></msg>")
        for (templates in listOf(listOf(template().copy(enabled = false)), emptyList())) {
            configure(listOf(binding().copy(customRules = false)), templates)
            assertFalse("普通模板绑定不能启用已关闭/缺失模板", MessageBlockRules.shouldBlock(settings, image))
        }
        configure(listOf(binding().copy(customRules = false)), listOf(template()))
        assertTrue("普通绑定仍跟随启用模板", MessageBlockRules.shouldBlock(settings, image))
    }

    @Test
    fun excludeBindingsTakePriorityOverBlockBindings() {
        val image = message(3, "<msg><img/></msg>")
        val excludeMember = binding().copy(
            id = "contact|member", targetId = "member", customRules = false,
            action = MessageBlockSettings.ACTION_EXCLUDE
        )
        configure(listOf(binding().copy(typeAll = true), excludeMember), listOf(template()))
        assertFalse("有效排除名单仍优先于专属屏蔽", MessageBlockRules.shouldBlock(settings, image))
        for (templates in listOf(listOf(template().copy(enabled = false)), emptyList(), listOf(template()))) {
            for (ids in listOf(setOf("base"), emptySet())) {
                val customExclude = excludeMember.copy(customRules = true, templateIds = ids)
                configure(listOf(binding().copy(typeAll = true), customExclude), templates)
                assertFalse("专属排除名单必须独立于旧模板并优先于专属屏蔽", MessageBlockRules.shouldBlock(settings, image))
                configure(
                    listOf(binding().copy(typeAll = true), customExclude.copy(enabled = false)),
                    templates
                )
                assertTrue("已关闭的专属排除不能覆盖生效的屏蔽规则", MessageBlockRules.shouldBlock(settings, image))
            }
        }
    }

    @Test
    fun defaultRuleAppliesWhenNoBindingMatches() {
        val image = message(3, "<msg><img/></msg>")
        val defaultRule = MessageBlockSettings.defaultRule(group = true)
            .copy(enabled = true, customRules = true, typeAll = true)
        configure(emptyList(), defaultRule = defaultRule)
        assertTrue("未配置名单仍跟随默认规则", MessageBlockRules.shouldBlock(settings, image))
        configure(
            listOf(binding().copy(customRules = false, templateIds = emptySet())),
            defaultRule = defaultRule
        )
        assertTrue("无规则空名单仍跟随默认规则", MessageBlockRules.shouldBlock(settings, image))
        configure(listOf(binding().copy(customRules = false)), defaultRule = defaultRule)
        assertFalse("无效模板绑定不能回落到默认屏蔽", MessageBlockRules.shouldBlock(settings, image))
    }

    @Test
    fun ownMessagesAreNeverBlocked() {
        configure(listOf(binding().copy(typeAll = true)))
        val own = WeChatParsedMessage(
            "自己消息", "", "self", "room@chatroom", "self", "room@chatroom",
            "", "", true, false, 1, 1L, 11L, "", "self"
        )
        assertFalse("不能屏蔽自己的消息", MessageBlockRules.shouldBlock(settings, own))
    }

    @Test
    fun decisionExplainsQuickBlockAndDisabledBindings() {
        configure(bindings = listOf(binding().copy(quickBlockAll = true)))
        assertEquals("binding.quick-block-all", MessageBlockRules.decide(settings, message(1, "hi")).reason)

        configure(bindings = listOf(binding().copy(enabled = false)))
        val disabled = MessageBlockRules.decide(settings, message(1, "hi"))
        assertFalse(disabled.blocked)
        assertEquals("binding.disabled", disabled.reason)
    }

    @Test
    fun decisionExplainsDefaultRuleOutcome() {
        configure(
            bindings = emptyList(),
            defaultRule = MessageBlockSettings.defaultRule(group = true).copy(
                enabled = true,
                customRules = true,
                typeAll = true
            )
        )
        assertEquals("default.group", MessageBlockRules.decide(settings, message(3, "<msg><img/></msg>")).reason)

        configure(
            bindings = emptyList(),
            defaultRule = MessageBlockSettings.defaultRule(group = true).copy(
                enabled = true,
                customRules = true,
                typeAll = false
            )
        )
        val noMatch = MessageBlockRules.decide(settings, message(3, "<msg><img/></msg>"))
        assertFalse(noMatch.blocked)
        assertEquals("default.group.no-match", noMatch.reason)
    }

    @Test
    fun decisionWithoutAnyRuleReportsNoRule() {
        configure(
            bindings = emptyList(),
            templates = emptyList(),
            defaultRule = MessageBlockSettings.defaultRule(group = true)
        )
        val decision = MessageBlockRules.decide(settings, message(1, "hi"))
        assertFalse(decision.blocked)
        assertEquals("no-rule", decision.reason)
    }
}
