package h.Hchat.hooks.items.payment.detect

import h.Hchat.hooks.items.payment.core.RedPacketEffectiveRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 红包过滤规则回归：专属红包、自己发的、白/黑名单、关键词。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RedPacketFilterTest {
    private fun rule(
        enabled: Boolean = true,
        listMode: Int = 0,
        whitelist: String = "",
        blacklist: String = "",
        keywordMode: Int = 0,
        keywords: String = "",
        quietEnabled: Boolean = false,
        skipSelf: Boolean = true
    ) = h.Hchat.hooks.items.payment.core.testRedPacketRule(
        enabled = enabled,
        listMode = listMode,
        whitelist = whitelist,
        blacklist = blacklist,
        keywordMode = keywordMode,
        keywords = keywords,
        quietEnabled = quietEnabled,
        skipSelf = skipSelf
    )

    private val filter = RedPacketFilter(h.Hchat.hooks.items.payment.core.RedPacketSettings(null))

    @Test
    fun disabledRuleRejects() {
        assertEquals("规则已关闭", filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me", rule(enabled = false)))
    }

    @Test
    fun exclusiveRedPacketForSomeoneElseRejects() {
        assertEquals(
            "不是发给我的专属红包",
            filter.getRejectReason("wxid_payer", "room@chatroom", "", "wxid_other", "wxid_me", rule())
        )
        assertNull(filter.getRejectReason("wxid_payer", "room@chatroom", "", "wxid_me", "wxid_me", rule()))
    }

    @Test
    fun ownRedPacketIsSkipped() {
        assertEquals(
            "自己发的红包",
            filter.getRejectReason("wxid_me", "room@chatroom", "", null, "wxid_me", rule(skipSelf = true))
        )
        assertNull(filter.getRejectReason("wxid_me", "room@chatroom", "", null, "wxid_me", rule(skipSelf = false)))
    }

    @Test
    fun whitelistChecksSenderAndGroup() {
        assertEquals(
            "非白名单",
            filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me",
                rule(listMode = 1, whitelist = "wxid_other"))
        )
        assertNull(filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me",
            rule(listMode = 1, whitelist = "wxid_payer")))
        assertNull(filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me",
            rule(listMode = 1, whitelist = "room@chatroom")))
    }

    @Test
    fun blacklistChecksSenderAndGroup() {
        assertEquals(
            "黑名单",
            filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me",
                rule(listMode = 2, blacklist = "wxid_payer"))
        )
        assertEquals(
            "黑名单",
            filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me",
                rule(listMode = 2, blacklist = "room@chatroom"))
        )
        assertNull(filter.getRejectReason("wxid_payer", "room@chatroom", "", null, "wxid_me",
            rule(listMode = 2, blacklist = "wxid_other")))
    }

    @Test
    fun keywordModes() {
        val content = "<msg><wishing>恭喜发财</wishing></msg>"
        assertEquals(
            "未包含指定关键词",
            filter.getRejectReason("wxid_payer", "room@chatroom", content, null, "wxid_me",
                rule(keywordMode = 1, keywords = "无关"))
        )
        assertNull(filter.getRejectReason("wxid_payer", "room@chatroom", content, null, "wxid_me",
            rule(keywordMode = 1, keywords = "发财")))
        assertEquals(
            "包含屏蔽关键词",
            filter.getRejectReason("wxid_payer", "room@chatroom", content, null, "wxid_me",
                rule(keywordMode = 2, keywords = "发财"))
        )
        assertNull(filter.getRejectReason("wxid_payer", "room@chatroom", content, null, "wxid_me",
            rule(keywordMode = 2, keywords = "无关")))
    }
}
