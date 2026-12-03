package h.Hchat.hooks.items.autoreply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自动回复规则匹配回归：关键词/正则/任意消息、@ 与拍一拍触发、目标与群成员过滤。 */
class AutoReplyRuleMatcherTest {
    private fun rule(
        matchType: Int = AutoReplySettings.MATCH_FUZZY,
        keyword: String = "",
        excludedKeywords: String = "",
        atTrigger: Int = AutoReplySettings.AT_NONE,
        patTrigger: Int = AutoReplySettings.PAT_NONE,
        targetIds: Set<String> = emptySet(),
        includedGroupMembers: Set<String> = emptySet()
    ) = AutoReplyRule(
        matchType = matchType,
        keyword = keyword,
        excludedKeywords = excludedKeywords,
        atTrigger = atTrigger,
        patTrigger = patTrigger,
        targetIds = targetIds,
        includedGroupMembers = includedGroupMembers
    )

    private fun ctx(group: Boolean = false, atMe: Boolean = false, atAll: Boolean = false, patMe: Boolean = false) =
        MessageContext(
            talker = if (group) "123@chatroom" else "wxid_a",
            sender = "wxid_sender",
            group = group,
            atMe = atMe,
            atAll = atAll,
            patMe = patMe
        )

    @Test
    fun fuzzyKeywordMatchesContainAny() {
        val fuzzy = rule(keyword = "你好|在吗")
        assertTrue(AutoReplyRuleMatcher.keywordMatches(fuzzy, "你好呀", isText = true, isPat = false))
        assertTrue(AutoReplyRuleMatcher.keywordMatches(fuzzy, "请问在吗？", isText = true, isPat = false))
        assertFalse(AutoReplyRuleMatcher.keywordMatches(fuzzy, "再见", isText = true, isPat = false))
        assertFalse(AutoReplyRuleMatcher.keywordMatches(fuzzy, "你好", isText = false, isPat = false))
    }

    @Test
    fun exactAndRegexModes() {
        val exact = rule(matchType = AutoReplySettings.MATCH_EXACT, keyword = "你好")
        assertTrue(AutoReplyRuleMatcher.keywordMatches(exact, "你好", isText = true, isPat = false))
        assertFalse(AutoReplyRuleMatcher.keywordMatches(exact, "你好呀", isText = true, isPat = false))
        val regex = rule(matchType = AutoReplySettings.MATCH_REGEX, keyword = "\\d{4}")
        assertTrue(AutoReplyRuleMatcher.keywordMatches(regex, "订单 1234", isText = true, isPat = false))
        assertFalse(AutoReplyRuleMatcher.keywordMatches(regex, "订单 12", isText = true, isPat = false))
        val brokenRegex = rule(matchType = AutoReplySettings.MATCH_REGEX, keyword = "[")
        assertFalse(AutoReplyRuleMatcher.keywordMatches(brokenRegex, "任意", isText = true, isPat = false))
    }

    @Test
    fun anyModeHonorsExcludedKeywords() {
        val any = rule(matchType = AutoReplySettings.MATCH_ANY, excludedKeywords = "广告,推广")
        assertTrue(AutoReplyRuleMatcher.keywordMatches(any, "你好", isText = true, isPat = false))
        assertFalse(AutoReplyRuleMatcher.keywordMatches(any, "这是广告", isText = true, isPat = false))
        assertTrue("非文本消息在任意模式放行", AutoReplyRuleMatcher.keywordMatches(any, "", isText = false, isPat = false))
    }

    @Test
    fun patTriggerBypassesKeyword() {
        val pat = rule(matchType = AutoReplySettings.MATCH_EXACT, keyword = "不匹配", patTrigger = AutoReplySettings.PAT_ME)
        assertTrue(AutoReplyRuleMatcher.keywordMatches(pat, "任意内容", isText = true, isPat = true))
        assertFalse(AutoReplyRuleMatcher.keywordMatches(pat, "任意内容", isText = true, isPat = false))
    }

    @Test
    fun groupAtTriggers() {
        val atMe = rule(atTrigger = AutoReplySettings.AT_ME)
        assertFalse(AutoReplyRuleMatcher.triggerMatches(atMe, ctx(group = true), isPat = false))
        assertTrue(AutoReplyRuleMatcher.triggerMatches(atMe, ctx(group = true, atMe = true), isPat = false))
        assertFalse("私聊不支持 @ 触发", AutoReplyRuleMatcher.triggerMatches(atMe, ctx(group = false, atMe = true), isPat = false))
        val atAll = rule(atTrigger = AutoReplySettings.AT_ALL)
        assertTrue(AutoReplyRuleMatcher.triggerMatches(atAll, ctx(group = true, atAll = true), isPat = false))
        assertFalse(AutoReplyRuleMatcher.triggerMatches(atAll, ctx(group = true), isPat = false))
    }

    @Test
    fun patMeTriggerNeedsPatEvent() {
        val pat = rule(patTrigger = AutoReplySettings.PAT_ME)
        assertTrue(AutoReplyRuleMatcher.triggerMatches(pat, ctx(patMe = true), isPat = true))
        assertFalse(AutoReplyRuleMatcher.triggerMatches(pat, ctx(patMe = true), isPat = false))
        assertFalse(AutoReplyRuleMatcher.triggerMatches(pat, ctx(patMe = false), isPat = true))
        val none = rule()
        assertTrue(AutoReplyRuleMatcher.triggerMatches(none, ctx(), isPat = false))
    }

    @Test
    fun targetIdValidation() {
        assertTrue(AutoReplyRuleMatcher.isValidTargetId("wxid_a"))
        assertTrue(AutoReplyRuleMatcher.isValidTargetId("123@chatroom/wxid_a"))
        assertFalse(AutoReplyRuleMatcher.isValidTargetId(""))
        assertFalse(AutoReplyRuleMatcher.isValidTargetId("   "))
        assertFalse(AutoReplyRuleMatcher.isValidTargetId("a@@b"))
        assertFalse(AutoReplyRuleMatcher.isValidTargetId("wxid_a/"))
    }

    @Test
    fun includedTargetsMatchTalkerMemberAndGroupMember() {
        val specific = rule(
            targetIds = setOf("123@chatroom/wxid_sender", "wxid_other"),
            includedGroupMembers = setOf("wxid_sender")
        )
        assertTrue(AutoReplyRuleMatcher.includedTargetMatches(specific, ctx(group = true)))
        assertTrue(AutoReplyRuleMatcher.includedTargetMatches(rule(targetIds = setOf("wxid_a")), ctx()))
        assertFalse(AutoReplyRuleMatcher.includedTargetMatches(rule(targetIds = setOf("wxid_other")), ctx()))
        val invalidOnly = rule(targetIds = setOf("a@@b"))
        assertFalse(AutoReplyRuleMatcher.includedTargetMatches(invalidOnly, ctx()))
    }

    @Test
    fun secondOfDayParsing() {
        assertEquals(8 * 3600 + 30 * 60, parseSecondOfDay("8:30"))
        assertEquals(23 * 3600 + 59 * 60 + 59, parseSecondOfDay("23:59:59"))
        assertEquals(23 * 3600, parseSecondOfDay("24:00"))
        assertEquals(0, parseSecondOfDay("0:0"))
        assertEquals(null, parseSecondOfDay("abc"))
        assertEquals(null, parseSecondOfDay("1:2:3:4"))
        assertEquals(null, parseSecondOfDay(""))
    }
}
