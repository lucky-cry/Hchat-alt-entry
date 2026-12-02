package h.Hchat.crash

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class CrashReportSettingsProvider : SimpleFeatureSettingsProvider(
    ID,
    "日志与异常",
    "模块调试日志开关、异常捕获与日志导出",
    FeatureSettingsProvider.CATEGORY_ENTERTAINMENT
) {
    companion object {
        const val ID = "crash_report"
    }
}
