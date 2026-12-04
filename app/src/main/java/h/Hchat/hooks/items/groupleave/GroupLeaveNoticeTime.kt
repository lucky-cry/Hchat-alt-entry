package h.Hchat.hooks.items.groupleave

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 进退群提示模板 %time% 使用的时间格式；抽出来便于单测与统一修改。 */
internal object GroupLeaveNoticeTime {
    fun format(
        now: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale)
        formatter.timeZone = timeZone
        return formatter.format(Date(now))
    }
}
