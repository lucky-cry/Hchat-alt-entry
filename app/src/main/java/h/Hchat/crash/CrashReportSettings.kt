package h.Hchat.crash

import android.content.Context
import h.Hchat.preferences.HchatStorage

object CrashReportSettings {
    const val PREFS_NAME = "Hchat_crash_report_config"
    const val KEY_ENABLE = "crash_report_enable"
    const val DEFAULT_ENABLE = false

    @JvmStatic
    fun isEnabled(context: Context): Boolean {
        return HchatStorage.preferences(context, PREFS_NAME)
            .getBoolean(KEY_ENABLE, DEFAULT_ENABLE)
    }

    /** 用户是否显式设置过（用于测试版"默认开启、可手动关闭"的判定）。 */
    @JvmStatic
    fun isConfigured(context: Context): Boolean {
        return HchatStorage.preferences(context, PREFS_NAME).contains(KEY_ENABLE)
    }
}
