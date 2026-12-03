package h.Hchat.hooks.items.keywordnotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 关键词通知规则编解码回归：数组/旧对象格式、去重、空白过滤与坏 JSON 容错。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeywordNotificationSettingsCodecTest {
    @Test
    fun parseArrayFormatKeepsWholeWordAndDedupes() {
        val rules = KeywordNotificationSettings.parseKeywords(
            """[{"keyword":" 广告 ","wholeWord":true},{"keyword":"促销"},{"keyword":""},"客服"]"""
        )
        assertEquals(
            listOf(KeywordRule("广告", true), KeywordRule("促销", false), KeywordRule("客服", false)),
            rules
        )
    }

    @Test
    fun parseLegacyObjectFormatMapsWholeWord() {
        val rules = KeywordNotificationSettings.parseKeywords("""{"广告":true,"促销":false}""")
        assertEquals(setOf(KeywordRule("广告", true), KeywordRule("促销", false)), rules.toSet())
    }

    @Test
    fun encodeThenParseRoundTrip() {
        val values = listOf(KeywordRule("广告", true), KeywordRule("促销", false), KeywordRule("广告", false))
        val parsed = KeywordNotificationSettings.parseKeywords(KeywordNotificationSettings.encodeKeywords(values))
        assertEquals(listOf(KeywordRule("广告", true), KeywordRule("促销", false)), parsed)
    }

    @Test
    fun parseKeywordsToleratesBrokenInput() {
        assertTrue(KeywordNotificationSettings.parseKeywords(null).isEmpty())
        assertTrue(KeywordNotificationSettings.parseKeywords("").isEmpty())
        assertTrue(KeywordNotificationSettings.parseKeywords("not-json").isEmpty())
    }

    @Test
    fun stringSetHelpersTrimDedupeAndFilter() {
        assertEquals(
            setOf("wxid_a", "wxid_b"),
            KeywordNotificationSettings.parseStringSet("""[" wxid_a ","wxid_b","","wxid_a"]""")
        )
        assertTrue(KeywordNotificationSettings.parseStringSet("bad").isEmpty())
        val encoded = KeywordNotificationSettings.encodeStringSet(setOf(" wxid_a ", "", "wxid_b", "wxid_b"))
        assertEquals(setOf("wxid_a", "wxid_b"), KeywordNotificationSettings.parseStringSet(encoded))
    }
}
