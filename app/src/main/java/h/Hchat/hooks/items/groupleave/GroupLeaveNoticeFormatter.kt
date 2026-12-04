package h.Hchat.hooks.items.groupleave

/** 进退群系统提示文案辅助：模板没有时间占位符时自动补一行时间。 */
internal object GroupLeaveNoticeFormatter {
    /**
     * @param template 用户配置的原始模板（用于判断是否已包含 %time%）
     * @param rendered 已完成变量替换的文案
     * @param timeText 与运行时一致的本地时间字符串
     */
    fun ensureTimeLine(template: String, rendered: String, timeText: String): String {
        if (template.contains("%time%")) return rendered
        if (timeText.isBlank()) return rendered
        val trimmed = rendered.trimEnd()
        return if (trimmed.isEmpty()) "时间：$timeText" else trimmed + "\n时间：" + timeText
    }
}
