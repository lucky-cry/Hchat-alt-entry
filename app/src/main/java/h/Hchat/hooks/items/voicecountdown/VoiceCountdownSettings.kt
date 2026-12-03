package h.Hchat.hooks.items.voicecountdown

import android.content.Context
import h.Hchat.preferences.HchatStorage

internal object VoiceCountdownSettings {
    const val PREFS_NAME = "Hchat_voice_countdown"
    const val KEY_ENABLE = "enabled"

    fun enabled(context: Context): Boolean =
        HchatStorage.preferences(context, PREFS_NAME).getBoolean(KEY_ENABLE, false)

    fun setEnabled(context: Context, enabled: Boolean): Boolean =
        HchatStorage.preferences(context, PREFS_NAME).edit().putBoolean(KEY_ENABLE, enabled).commit()
}
