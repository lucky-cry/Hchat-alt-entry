package h.Hchat.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 关键词替换回归：编解码清理、大小写/最长优先、正则转义与空输入。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeywordReplacementRulesTest {
    @Test
    fun decodeSkipsBlankKeywordsAndBrokenJson() {
        assertEquals(emptyList<KeywordReplacementRule>(), KeywordReplacementRules.decode(""))
        assertEquals(emptyList<KeywordReplacementRule>(), KeywordReplacementRules.decode("{oops"))
        val decoded = KeywordReplacementRules.decode(
            """[{"keyword":" 发货 ","replacement":"已发货"},{"keyword":"  ","replacement":"x"}]"""
        )
        assertEquals(listOf(KeywordReplacementRule("发货", "已发货")), decoded)
    }

    @Test
    fun encodeDecodeRoundTripTrimsKeywords() {
        val rules = listOf(KeywordReplacementRule(" 价格 ", " 100 "), KeywordReplacementRule(" ", "ignored"))
        val decoded = KeywordReplacementRules.decode(KeywordReplacementRules.encode(rules))
        assertEquals(listOf(KeywordReplacementRule("价格", " 100 ")), decoded)
    }

    @Test
    fun applyIsCaseInsensitive() {
        val rules = listOf(KeywordReplacementRule("abc", "X"))
        assertEquals("X-X", KeywordReplacementRules.apply("abc-ABC", rules))
    }

    @Test
    fun applyPrefersLongestKeyword() {
        val rules = listOf(
            KeywordReplacementRule("发货", "A"),
            KeywordReplacementRule("发货时间", "B")
        )
        assertEquals("B", KeywordReplacementRules.apply("发货时间", rules))
        assertEquals("A", KeywordReplacementRules.apply("发货", rules))
    }

    @Test
    fun applyEscapesRegexCharacters() {
        val rules = listOf(KeywordReplacementRule("a+b", "ok"))
        assertEquals("ok", KeywordReplacementRules.apply("a+b", rules))
        assertEquals("aab", KeywordReplacementRules.apply("aab", rules))
    }

    @Test
    fun applyKeepsContentWhenNothingToDo() {
        assertEquals("原文", KeywordReplacementRules.apply("原文", emptyList()))
        assertEquals("", KeywordReplacementRules.apply("", listOf(KeywordReplacementRule("a", "b"))))
        assertEquals("原文", KeywordReplacementRules.apply("原文", listOf(KeywordReplacementRule(" ", "b"))))
    }

    @Test
    fun laterRuleWinsForSameKeyword() {
        val rules = listOf(
            KeywordReplacementRule("价格", "A"),
            KeywordReplacementRule("价格", "B")
        )
        assertTrue(KeywordReplacementRules.apply("价格", rules) == "B")
    }
}
