package h.Hchat.hooks.items.friendremark

import android.content.Context
import android.content.SharedPreferences
import h.Hchat.preferences.HchatStorage

object FriendRemarkSettings {
    const val PREFS_NAME = "Hchat_friend_remark_config"
    const val KEY_ENABLE = "enable"
    const val KEY_TEMPLATE = "template"
    const val KEY_ONLY_IF_EMPTY = "only_if_empty"
    const val KEY_WAIT_SECONDS = "wait_seconds"

    const val DEFAULT_ENABLE = false
    const val DEFAULT_TEMPLATE = "{nickname}-{date:yyMMdd}"
    const val DEFAULT_ONLY_IF_EMPTY = true
    const val DEFAULT_WAIT_SECONDS = 5
    const val MIN_WAIT_SECONDS = 1
    const val MAX_WAIT_SECONDS = 15

    fun preferences(context: Context): SharedPreferences =
        HchatStorage.preferences(context, PREFS_NAME)

    fun isEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_ENABLE, DEFAULT_ENABLE)

    fun template(prefs: SharedPreferences): String =
        prefs.getString(KEY_TEMPLATE, DEFAULT_TEMPLATE).orEmpty().ifBlank { DEFAULT_TEMPLATE }

    fun onlyIfEmpty(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_ONLY_IF_EMPTY, DEFAULT_ONLY_IF_EMPTY)

    fun waitSeconds(prefs: SharedPreferences): Int =
        prefs.getInt(KEY_WAIT_SECONDS, DEFAULT_WAIT_SECONDS).coerceIn(MIN_WAIT_SECONDS, MAX_WAIT_SECONDS)

    fun reset(prefs: SharedPreferences) {
        prefs.edit()
            .putString(KEY_TEMPLATE, DEFAULT_TEMPLATE)
            .putBoolean(KEY_ONLY_IF_EMPTY, DEFAULT_ONLY_IF_EMPTY)
            .putInt(KEY_WAIT_SECONDS, DEFAULT_WAIT_SECONDS)
            .apply()
    }
}
