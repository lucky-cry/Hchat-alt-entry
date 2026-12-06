package h.Hchat.hooks.items.videotovoice

import android.content.Context
import android.content.SharedPreferences
import h.Hchat.preferences.HchatStorage

object VideoToVoiceSettings {
    const val PREFS_NAME = "Hchat_video_to_voice_config"
    const val KEY_ENABLE = "enable"
    const val DEFAULT_ENABLE = true

    fun preferences(context: Context): SharedPreferences =
        HchatStorage.preferences(context, PREFS_NAME)

    fun enabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_ENABLE, DEFAULT_ENABLE)
}
