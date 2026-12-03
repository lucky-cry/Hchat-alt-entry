package h.Hchat.hooks.items.payment.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 转账消息解析回归：字段别名、CDATA/前缀剥离、金额回退与 pending 语义。 */
class TransferMessageParserTest {
    private fun xml(
        body: String,
        transactionTag: String = "transcationid",
        transactionId: String = "100001",
        transferTag: String = "transferid",
        transferId: String = "200002"
    ): String = "<msg><appmsg><wcpayinfo><$transactionTag>$transactionId</$transactionTag>" +
        "<$transferTag>$transferId</$transferTag>$body</wcpayinfo></appmsg></msg>"

    @Test
    fun nonTransferContentIsRejected() {
        assertNull(TransferMessageParser.parse(null, "wxid_a"))
        assertNull(TransferMessageParser.parse("", "wxid_a"))
        assertNull(TransferMessageParser.parse("普通文本消息", "wxid_a"))
        assertFalse(TransferMessageParser.isLikelyTransferText("普通文本消息"))
        // 没有 wcpayinfo 不认
        assertFalse(TransferMessageParser.isLikelyTransferText("<msg><transferid>1</transferid></msg>"))
    }

    @Test
    fun parsesCommonFieldsAndPrefixStripping() {
        val content = "wxid_sender:\n" + xml(
            "<payer_username>wxid_payer</payer_username>" +
                "<receiver_username>wxid_receiver</receiver_username>" +
                "<invalidtime>1700000000</invalidtime>" +
                "<total_fee>1234</total_fee>" +
                "<paysubtype>1</paysubtype>" +
                "<transfer_attach>备注</transfer_attach>"
        )
        val info = TransferMessageParser.parse(content, "wxid_fallback")!!
        assertEquals("100001", info.transactionId)
        assertEquals("200002", info.transId)
        assertEquals("wxid_payer", info.payerUsername)
        assertEquals("wxid_receiver", info.receiverUsername)
        assertEquals(1700000000, info.invalidTime)
        assertEquals(1234, info.totalFee)
        assertEquals(12.34, info.amount, 0.001)
        assertEquals("1", info.paySubtype)
        assertEquals("备注", info.transferAttach)
    }

    @Test
    fun supportsAlternateTagSpellingsAndCdata() {
        val content = "<msg><appmsg><wcpayinfo>" +
            "<transaction_id><![CDATA[tx-1]]></transaction_id>" +
            "<trans_id>tr-1</trans_id>" +
            "<fromusername>wxid_from</fromusername>" +
            "<tousername>wxid_to</tousername>" +
            "<feederval>500</feederval>" +
            "<transferattach>alt</transferattach>" +
            "</wcpayinfo></appmsg></msg>"
        val info = TransferMessageParser.parse(content, "wxid_fallback")!!
        assertEquals("tx-1", info.transactionId)
        assertEquals("tr-1", info.transId)
        assertEquals("wxid_from", info.payerUsername)
        assertEquals("wxid_to", info.receiverUsername)
        assertEquals(500, info.totalFee)
        assertEquals(5.0, info.amount, 0.001)
        assertEquals("alt", info.transferAttach)
    }

    @Test
    fun payerFallsBackWhenAbsent() {
        val info = TransferMessageParser.parse(xml(""), "wxid_fallback")!!
        assertEquals("wxid_fallback", info.payerUsername)
        assertEquals(0, info.totalFee)
        assertEquals(0.0, info.amount, 0.001)
    }

    @Test
    fun amountFallsBackToFeedesc() {
        val info = TransferMessageParser.parse(xml("<feedesc>¥8.88</feedesc>"), "wxid_a")!!
        assertEquals(8.88, info.amount, 0.001)
        assertEquals(888, info.totalFee)
    }

    @Test
    fun pendingSemantics() {
        val blank = TransferMessageParser.parse(xml(""), "wxid_a")!!
        assertTrue("无 paysubtype 视为待收款", blank.pending)
        assertTrue(TransferMessageParser.parse(xml("<paysubtype>7</paysubtype>"), "wxid_a")!!.pending)
        assertFalse(TransferMessageParser.parse(xml("<paysubtype>3</paysubtype>"), "wxid_a")!!.pending)
    }

    @Test
    fun containsKeywordsSupportsSeparatorsAndIgnoresCase() {
        assertTrue(TransferMessageParser.containsKeywords("订单 发货 时间", "发货|其他"))
        assertTrue(TransferMessageParser.containsKeywords("Pay Now", "pay"))
        assertTrue(TransferMessageParser.containsKeywords("内容", "无关, 内容"))
        assertTrue(TransferMessageParser.containsKeywords("内容", "无关，内容"))
        assertFalse(TransferMessageParser.containsKeywords("内容", "无关"))
        assertFalse(TransferMessageParser.containsKeywords("内容", ""))
        assertFalse(TransferMessageParser.containsKeywords("", "内容"))
    }
}
