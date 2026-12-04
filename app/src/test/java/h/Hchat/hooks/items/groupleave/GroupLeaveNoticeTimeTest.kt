package h.Hchat.hooks.items.groupleave

import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

/** 进退群提示时间格式：固定时区断言，避免依赖机器默认时区。 */
class GroupLeaveNoticeTimeTest {
    @Test
    fun formatsEpochInUtc() {
        assertEquals(
            "1970-01-01 00:00:00",
            GroupLeaveNoticeTime.format(0L, TimeZone.getTimeZone("UTC"), Locale.US)
        )
    }

    @Test
    fun formatsEpochInShanghai() {
        assertEquals(
            "1970-01-01 08:00:00",
            GroupLeaveNoticeTime.format(0L, TimeZone.getTimeZone("Asia/Shanghai"), Locale.US)
        )
    }

    @Test
    fun fixedTimestamp() {
        assertEquals(
            "2023-11-14 22:13:20",
            GroupLeaveNoticeTime.format(1_700_000_000_000L, TimeZone.getTimeZone("UTC"), Locale.US)
        )
    }
}
