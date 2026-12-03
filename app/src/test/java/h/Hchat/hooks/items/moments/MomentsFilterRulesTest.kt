package h.Hchat.hooks.items.moments

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 朋友圈过滤纯判定回归：关键词大小写、作者黑名单/仅看模式与自己例外。 */
class MomentsFilterRulesTest {
    @Test
    fun keywordMatchesIgnoreCaseAndBlankInput() {
        assertTrue(MomentsFilterRules.keywordMatches("今天 Promo 活动", setOf("promo")))
        assertTrue(MomentsFilterRules.keywordMatches("广告文案", setOf("无关", "广告")))
        assertFalse(MomentsFilterRules.keywordMatches("正常内容", setOf("广告")))
        assertFalse(MomentsFilterRules.keywordMatches("", setOf("广告")))
        assertFalse(MomentsFilterRules.keywordMatches("任意", emptySet()))
    }

    @Test
    fun blacklistModeHidesTargetsExceptSelf() {
        val targets = setOf("wxid_a", "wxid_self")
        assertTrue(MomentsFilterRules.hidesAuthor("wxid_a", "wxid_self", targets, 0))
        assertFalse(MomentsFilterRules.hidesAuthor("wxid_b", "wxid_self", targets, 0))
        assertFalse("自己永远不隐藏", MomentsFilterRules.hidesAuthor("wxid_self", "wxid_self", targets, 0))
    }

    @Test
    fun includeOnlyModeHidesEveryoneElseExceptSelf() {
        val targets = setOf("wxid_a")
        assertTrue(MomentsFilterRules.hidesAuthor("wxid_b", "wxid_self", targets, MomentsContactFilterSettings.MODE_INCLUDE_ONLY))
        assertFalse(MomentsFilterRules.hidesAuthor("wxid_a", "wxid_self", targets, MomentsContactFilterSettings.MODE_INCLUDE_ONLY))
        assertFalse("仅看模式下自己也不隐藏", MomentsFilterRules.hidesAuthor("wxid_self", "wxid_self", targets, MomentsContactFilterSettings.MODE_INCLUDE_ONLY))
    }

    @Test
    fun emptyOrUnknownInputsDoNotHide() {
        assertFalse(MomentsFilterRules.hidesAuthor("", "wxid_self", setOf("wxid_a"), 0))
        assertFalse(MomentsFilterRules.hidesAuthor("wxid_a", "wxid_self", emptySet(), 0))
        // 未知 wxid 时没有自己例外，按名单判断
        assertTrue(MomentsFilterRules.hidesAuthor("wxid_a", "", setOf("wxid_a"), 0))
        assertFalse(MomentsFilterRules.hidesAuthor("wxid_b", "", setOf("wxid_a"), 0))
    }
}
