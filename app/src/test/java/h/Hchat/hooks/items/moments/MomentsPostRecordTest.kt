package h.Hchat.hooks.items.moments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 朋友圈记录回归：id/关键词解析、发布记录 key 归一化、时间窗口与时间线文本提取。 */
class MomentsPostRecordTest {
    private fun localMillis(hour: Int, minute: Int = 0): Long = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, hour)
        set(java.util.Calendar.MINUTE, minute)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun parseMomentsIdsSupportsSeparatorsAndDedupes() {
        assertEquals(
            setOf("wxid_a", "wxid_b", "room@chatroom"),
            parseMomentsIds("wxid_a,wxid_b|room@chatroom;wxid_a\n")
        )
        assertEquals(emptySet<String>(), parseMomentsIds(null))
        assertEquals(emptySet<String>(), parseMomentsIds("  ,  |  "))
    }

    @Test
    fun parseMomentsKeywordsTrimsAndLowercases() {
        assertEquals(setOf("广告", "promo"), parseMomentsKeywords(" 广告 , PROMO；广告"))
        assertEquals(emptySet<String>(), parseMomentsKeywords(""))
    }

    @Test
    fun recordKeyNormalizesQuotedAndUnsignedIds() {
        assertEquals("123", MomentsPostRecord.keyOf("123"))
        assertEquals("123", MomentsPostRecord.keyOf("  '123' "))
        assertEquals("18446744073709551615", MomentsPostRecord.keyOf("18446744073709551615"))
        assertNull(MomentsPostRecord.keyOf(""))
        assertNull(MomentsPostRecord.keyOf("not-a-number"))
        assertNull(MomentsPostRecord.keyOf(null))
    }

    @Test
    fun timeWindowUsesInjectedNow() {
        // 09:00 - 18:00
        val inDay = localMillis(12)
        val beforeOpen = localMillis(8)
        val afterClose = localMillis(19)
        assertTrue(isInMomentsTimeWindow("09:00", "18:00", inDay))
        assertFalse(isInMomentsTimeWindow("09:00", "18:00", beforeOpen))
        assertFalse(isInMomentsTimeWindow("09:00", "18:00", afterClose))
    }

    @Test
    fun timeWindowHandlesCrossMidnightAndInvalidValues() {
        val lateNight = localMillis(23)
        val earlyMorning = localMillis(2)
        assertTrue(isInMomentsTimeWindow("22:00", "06:00", lateNight))
        assertTrue(isInMomentsTimeWindow("22:00", "06:00", earlyMorning))
        assertFalse(isInMomentsTimeWindow("22:00", "06:00", localMillis(12)))
        // 相等/非法配置视为"不限制"
        assertTrue(isInMomentsTimeWindow("10:00", "10:00", localMillis(3)))
        assertTrue(isInMomentsTimeWindow("bad", "18:00", localMillis(3)))
        assertTrue(isInMomentsTimeWindow("", "", localMillis(3)))
    }

    private class FakeTimeline(val contentDesc: String)

    private class FakeSnsInfo(private val timeline: FakeTimeline?) {
        fun getTimeLine(): Any? = timeline
        fun getUserName(): String = "wxid_author"
    }

    @Test
    fun timelineTextAndUserAreExtracted() {
        assertEquals("今天真开心", momentsTimelineText(FakeSnsInfo(FakeTimeline("今天真开心"))))
        assertEquals("wxid_author", momentsTimelineUserName(FakeSnsInfo(FakeTimeline("x"))))
        assertEquals("", momentsTimelineText(FakeSnsInfo(null)))
    }
}
