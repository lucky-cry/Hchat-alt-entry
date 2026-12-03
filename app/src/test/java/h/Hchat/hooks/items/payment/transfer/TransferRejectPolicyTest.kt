package h.Hchat.hooks.items.payment.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 自动收款拒绝规则回归：禁收时段、名单、金额条件与关键词。 */
class TransferRejectPolicyTest {
    private fun input(
        quiet: Boolean = false,
        listMode: Int = 0,
        payer: String = "wxid_payer",
        talker: String = "wxid_friend",
        group: Boolean = false,
        whitelist: String = "",
        blacklist: String = "",
        amountEnabled: Boolean = false,
        amountCondition: Int = 0,
        amountLimitRaw: String = "",
        amountAction: Int = 0,
        amount: Double = 10.0,
        keywordMode: Int = 0,
        keywords: String = "",
        content: String = ""
    ) = TransferRejectPolicy.Input(
        quiet, listMode, payer, talker, group, whitelist, blacklist,
        amountEnabled, amountCondition, amountLimitRaw, amountAction, amount,
        keywordMode, keywords, content
    )

    @Test
    fun quietTimeRejectsFirst() {
        assertEquals("当前处于禁收时段", TransferRejectPolicy.reason(input(quiet = true)))
    }

    @Test
    fun whitelistAndBlacklist() {
        assertEquals("非白名单", TransferRejectPolicy.reason(input(listMode = 1, whitelist = "wxid_other")))
        assertNull(TransferRejectPolicy.reason(input(listMode = 1, whitelist = "wxid_payer")))
        assertEquals(
            "非白名单",
            TransferRejectPolicy.reason(input(listMode = 1, payer = "wxid_payer2", group = true, talker = "room@chatroom", whitelist = "wxid_payer"))
        )
        assertNull(
            TransferRejectPolicy.reason(input(listMode = 1, group = true, talker = "room@chatroom", whitelist = "room@chatroom"))
        )
        assertEquals("黑名单", TransferRejectPolicy.reason(input(listMode = 2, blacklist = "wxid_payer")))
        assertNull(TransferRejectPolicy.reason(input(listMode = 2, blacklist = "wxid_other")))
    }

    @Test
    fun amountConditions() {
        // condition 0: amount > limit 命中
        assertEquals("金额规则", TransferRejectPolicy.reason(input(amountEnabled = true, amountCondition = 0, amountLimitRaw = "5", amountAction = 0, amount = 10.0)))
        assertNull(TransferRejectPolicy.reason(input(amountEnabled = true, amountCondition = 0, amountLimitRaw = "20", amountAction = 0, amount = 10.0)))
        // condition 2: 等于（容差 0.01）
        assertEquals("金额规则", TransferRejectPolicy.reason(input(amountEnabled = true, amountCondition = 2, amountLimitRaw = "10", amountAction = 0, amount = 10.0)))
        // condition 1: amount < limit
        assertEquals("金额规则", TransferRejectPolicy.reason(input(amountEnabled = true, amountCondition = 1, amountLimitRaw = "20", amountAction = 0, amount = 10.0)))
        // action=1: 不匹配才拒绝
        assertEquals("金额规则", TransferRejectPolicy.reason(input(amountEnabled = true, amountCondition = 0, amountLimitRaw = "20", amountAction = 1, amount = 10.0)))
        assertNull(TransferRejectPolicy.reason(input(amountEnabled = true, amountCondition = 0, amountLimitRaw = "5", amountAction = 1, amount = 10.0)))
    }

    @Test
    fun keywordModes() {
        val content = "<msg><memo>货款</memo></msg>"
        assertEquals("缺少关键词", TransferRejectPolicy.reason(input(keywordMode = 1, keywords = "工资", content = content)))
        assertNull(TransferRejectPolicy.reason(input(keywordMode = 1, keywords = "货款", content = content)))
        assertEquals("关键词规则", TransferRejectPolicy.reason(input(keywordMode = 2, keywords = "货款", content = content)))
        assertNull(TransferRejectPolicy.reason(input(keywordMode = 2, keywords = "工资", content = content)))
    }

    @Test
    fun passesWhenNoRuleMatches() {
        assertNull(TransferRejectPolicy.reason(input()))
    }
}
