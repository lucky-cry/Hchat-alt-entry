package h.Hchat.hooks.items.autoreply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 自动回复规则编解码回归：往返保真、非法 JSON 容错、步骤/延迟边界。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoReplySettingsCodecTest {
    private fun sampleRule() = AutoReplyRule(
        id = "r1",
        name = "群聊问候",
        enabled = true,
        keyword = "你好|在吗",
        excludedKeywords = "广告",
        matchType = AutoReplySettings.MATCH_REGEX,
        targetMode = AutoReplySettings.TARGET_SPECIFIC,
        targetIds = setOf("123@chatroom", " wxid_a "),
        excludedIds = setOf("wxid_blocked"),
        includedGroupMembers = setOf("wxid_member"),
        excludedGroupMembers = setOf("wxid_bad"),
        atTrigger = AutoReplySettings.AT_ME,
        patTrigger = AutoReplySettings.PAT_ME,
        startTime = "09:00",
        endTime = "18:00",
        maxReplyCount = 5,
        cooldownSeconds = 30L,
        replyAsQuote = true,
        steps = listOf(
            AutoReplyStep(id = "s1", mode = AutoReplySettings.REPLY_TEXT, content = "你好呀", delayMs = 1000L),
            AutoReplyStep(id = "s2", mode = AutoReplySettings.REPLY_AI, content = "", delayMs = 500L)
        )
    )

    @Test
    fun encodeThenParseKeepsFields() {
        val parsed = AutoReplySettings.parseRules(AutoReplySettings.encodeRules(listOf(sampleRule())))
        assertEquals(1, parsed.size)
        val rule = parsed.first()
        assertEquals("r1", rule.id)
        assertEquals("群聊问候", rule.name)
        assertTrue(rule.enabled)
        assertEquals("你好|在吗", rule.keyword)
        assertEquals(AutoReplySettings.MATCH_REGEX, rule.matchType)
        assertEquals(AutoReplySettings.TARGET_SPECIFIC, rule.targetMode)
        assertEquals(setOf("123@chatroom", "wxid_a"), rule.targetIds)
        assertEquals(setOf("wxid_blocked"), rule.excludedIds)
        assertEquals(setOf("wxid_member"), rule.includedGroupMembers)
        assertEquals(setOf("wxid_bad"), rule.excludedGroupMembers)
        assertEquals(AutoReplySettings.AT_ME, rule.atTrigger)
        assertEquals(AutoReplySettings.PAT_ME, rule.patTrigger)
        assertEquals("09:00", rule.startTime)
        assertEquals("18:00", rule.endTime)
        assertEquals(5, rule.maxReplyCount)
        assertEquals(30L, rule.cooldownSeconds)
        assertTrue(rule.replyAsQuote)
        assertEquals(2, rule.steps.size)
        assertEquals("你好呀", rule.steps[0].content)
    }

    @Test
    fun parseRulesToleratesBrokenInputAndClampsCounters() {
        assertTrue(AutoReplySettings.parseRules(null).isEmpty())
        assertTrue(AutoReplySettings.parseRules("").isEmpty())
        assertTrue(AutoReplySettings.parseRules("not-json").isEmpty())
        val parsed = AutoReplySettings.parseRules(
            """[{"maxReplyCount":-5,"cooldownSeconds":-9,"targetIds":[""," a ","a"]}]"""
        )
        val rule = parsed.single()
        assertTrue(rule.id.isNotBlank())
        assertTrue(rule.name.isNotBlank())
        assertEquals(0, rule.maxReplyCount)
        assertEquals(0L, rule.cooldownSeconds)
        assertEquals(setOf("a"), rule.targetIds)
        assertEquals(AutoReplySettings.MATCH_FUZZY, rule.matchType)
        assertEquals(AutoReplySettings.TARGET_ALL, rule.targetMode)
    }

    @Test
    fun parseStepsSkipsEmptyTextButKeepsAiModes() {
        val steps = AutoReplySettings.parseSteps(
            """[
                {"mode":${AutoReplySettings.REPLY_TEXT},"content":"  "},
                {"mode":${AutoReplySettings.REPLY_TEXT},"content":"你好","delayMs":7200000},
                {"mode":${AutoReplySettings.REPLY_AI},"content":""}
            ]"""
        )
        assertEquals(2, steps.size)
        assertEquals("你好", steps[0].content)
        assertEquals(600000L, steps[0].delayMs)
        assertEquals(AutoReplySettings.REPLY_AI, steps[1].mode)
    }

    @Test
    fun encodeStepsClampsDelay() {
        val parsed = AutoReplySettings.parseSteps(
            AutoReplySettings.encodeSteps(
                listOf(AutoReplyStep(id = "s", mode = AutoReplySettings.REPLY_TEXT, content = "x", delayMs = -50L))
            )
        )
        assertEquals(0L, parsed.single().delayMs)
    }

    @Test
    fun stringSetHelpersTrimAndFilter() {
        assertEquals(setOf("a", "b"), AutoReplySettings.parseStringSet("""[" a ","b","","a"]"""))
        assertTrue(AutoReplySettings.parseStringSet("bad").isEmpty())
        val encoded = AutoReplySettings.encodeStringSet(setOf(" a ", " ", "b", "b"))
        assertEquals(2, encoded.length())
        assertTrue(encoded.toString().contains("a"))
        assertTrue(encoded.toString().contains("b"))
    }

    @Test
    fun aiReplyModeDetection() {
        assertTrue(AutoReplySettings.isAiReplyMode(AutoReplySettings.REPLY_AI))
        assertTrue(AutoReplySettings.isAiReplyMode(AutoReplySettings.REPLY_XIAOZHI_AI))
        assertTrue(AutoReplySettings.isAiReplyMode(AutoReplySettings.REPLY_XIAOZHI_VOICE))
        assertTrue(!AutoReplySettings.isAiReplyMode(AutoReplySettings.REPLY_TEXT))
    }
}
