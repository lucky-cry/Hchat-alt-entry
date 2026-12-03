package h.Hchat.hooks.items.payment.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 红包解析回归：关键词/标题过滤、nativeUrl 参数、群聊判断与 scene 推导。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RedPacketParserTest {
    @Test
    fun nativeUrlParamsAreParsed() {
        val url = "weixin://weixinluckyMoney/?channel=1&sceneid=1005&union_source=true"
        assertEquals("1005", RedPacketParser.getNativeUrlParam(url, "sceneid"))
        assertEquals("true", RedPacketParser.getNativeUrlParam(url, "union_source"))
        assertNull(RedPacketParser.getNativeUrlParam(url, "missing"))
        assertNull(RedPacketParser.getNativeUrlParam("", "sceneid"))
        assertNull(RedPacketParser.getNativeUrlParam(url, ""))
        assertEquals("v", RedPacketParser.getNativeUrlParam("key=v", "key"))
    }

    @Test
    fun redPacketMarkersAreDetected() {
        assertTrue(RedPacketParser.containsRedBagMarker("https://wxapp.tc.qq.com/receivehongbao/x"))
        assertTrue(RedPacketParser.containsRedBagMarker("weixin://weixinunionhongbao/abc"))
        assertTrue(RedPacketParser.containsRedBagMarker("<msg><nativeurl>weixin://</nativeurl></msg>"))
        assertFalse(RedPacketParser.containsRedBagMarker("普通聊天"))
        assertFalse(RedPacketParser.containsRedBagMarker(""))
    }

    @Test
    fun keywordTextExtractsWishingAndVisibleTags() {
        val xml = "<msg><appmsg><wcpayinfo><sendertitle>微信红包</sendertitle>" +
            "<wishing>恭喜发财</wishing><memo>新年快乐</memo>" +
            "<sendertitle>专属红包</sendertitle></wcpayinfo></appmsg></msg>"
        val text = RedPacketParser.redPacketKeywordText(xml)
        assertTrue(text.contains("恭喜发财"))
        assertTrue(text.contains("新年快乐"))
        assertTrue("通用标题应被跳过", !text.contains("微信红包"))
    }

    @Test
    fun keywordTextStripsMessagePrefixAndFallsBackToPlainText() {
        val prefixed = "wxid_sender:\n<msg><wishing>大吉大利</wishing></msg>"
        assertEquals("大吉大利", RedPacketParser.redPacketKeywordText(prefixed))
        assertEquals("普通文本", RedPacketParser.redPacketKeywordText("普通文本"))
    }

    @Test
    fun containsKeywordSupportsSeparators() {
        val xml = "<msg><wishing>恭喜发财</wishing></msg>"
        assertTrue(RedPacketParser.containsKeyword(xml, "发财"))
        assertTrue(RedPacketParser.containsKeyword(xml, "无关,发财"))
        assertTrue(RedPacketParser.containsKeyword(xml, "无关，恭喜"))
        assertFalse(RedPacketParser.containsKeyword(xml, "无关"))
        assertFalse(RedPacketParser.containsKeyword("", "发财"))
        assertFalse(RedPacketParser.containsKeyword(xml, ""))
        // 纯 XML 但只有通用标题：没有可匹配的关键词文本
        assertFalse(RedPacketParser.containsKeyword("<msg><sendertitle>微信红包</sendertitle></msg>", "红包"))
    }

    @Test
    fun groupTalkerDetection() {
        assertTrue(RedPacketParser.isGroupTalker("123@chatroom"))
        assertTrue(RedPacketParser.isGroupTalker("456@im.chatroom"))
        assertTrue(RedPacketParser.isGroupTalker("789@openim"))
        assertFalse(RedPacketParser.isGroupTalker("wxid_friend"))
        assertFalse(RedPacketParser.isGroupTalker(""))
    }

    @Test
    fun normalizeUsernameTrimsTrailingPunctuationAndNewline() {
        assertEquals("wxid_a", RedPacketParser.normalizeUsername(" wxid_a ]"))
        assertEquals("wxid_b", RedPacketParser.normalizeUsername("wxid_b,)"))
        assertEquals("wxid_c", RedPacketParser.normalizeUsername("wxid_c\n第二行"))
        assertEquals("", RedPacketParser.normalizeUsername(null))
        assertEquals("", RedPacketParser.normalizeUsername("   "))
    }

    @Test
    fun safeParseIntFallsBack() {
        assertEquals(42, RedPacketParser.safeParseInt("42", 0))
        assertEquals(7, RedPacketParser.safeParseInt("bad", 7))
        assertEquals(9, RedPacketParser.safeParseInt("999999999999", 9))
        assertEquals(3, RedPacketParser.safeParseInt("", 3))
    }

    @Test
    fun sceneAndUnionDetection() {
        assertTrue(RedPacketParser.isUnionLuckyMoney("", "123@openim", ""))
        assertTrue(RedPacketParser.isUnionLuckyMoney("", "wxid_a", "weixin://weixinunionhongbao/abc"))
        assertTrue(RedPacketParser.isUnionLuckyMoney("", "wxid_a", "weixin://x/?sceneid=1005"))
        assertTrue(RedPacketParser.isUnionLuckyMoney("<msg><union_source>1</union_source></msg>", "wxid_a", ""))
        assertFalse(RedPacketParser.isUnionLuckyMoney("<msg></msg>", "wxid_a", "weixin://lucky/?sceneid=1"))

        assertEquals(1005, RedPacketParser.getLuckyMoneySceneId("", "123@openim", ""))
        assertEquals(1003, RedPacketParser.getLuckyMoneySceneId("<msg><sceneid>1003</sceneid></msg>", "wxid_a", ""))
        assertEquals(1002, RedPacketParser.getLuckyMoneySceneId("<msg></msg>", "wxid_a", "weixin://lucky/"))
    }
}
