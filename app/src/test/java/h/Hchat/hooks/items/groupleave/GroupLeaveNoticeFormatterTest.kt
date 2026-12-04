package h.Hchat.hooks.items.groupleave

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupLeaveNoticeFormatterTest {
    @Test
    fun templateWithTimeTokenKeepsRenderedText() {
        assertEquals(
            "张三 退出了群聊\n时间：2026-12-04 09:00:00",
            GroupLeaveNoticeFormatter.ensureTimeLine(
                "%displayName% 退出了群聊\n时间：%time%",
                "张三 退出了群聊\n时间：2026-12-04 09:00:00",
                "2026-12-04 09:00:00"
            )
        )
    }

    @Test
    fun templateWithoutTimeTokenAppendsTimeLine() {
        assertEquals(
            "张三 退出了群聊\n时间：2026-12-04 09:00:00",
            GroupLeaveNoticeFormatter.ensureTimeLine(
                "%displayName% 退出了群聊",
                "张三 退出了群聊",
                "2026-12-04 09:00:00"
            )
        )
    }

    @Test
    fun blankRenderedAndBlankTimeAreHandled() {
        assertEquals("时间：2026-12-04 09:00:00", GroupLeaveNoticeFormatter.ensureTimeLine("", "", "2026-12-04 09:00:00"))
        assertEquals("", GroupLeaveNoticeFormatter.ensureTimeLine("", "", ""))
    }
}
