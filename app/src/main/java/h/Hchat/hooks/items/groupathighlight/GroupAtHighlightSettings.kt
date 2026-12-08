package h.Hchat.hooks.items.groupathighlight

import android.content.Context
import h.Hchat.preferences.ConfigStore

object GroupAtHighlightSettings {
    const val KEY_ENABLE = "enable"
    const val DEFAULT_ENABLE = true

    fun isEnabled(context: Context): Boolean =
        ConfigStore(context).getBoolean(GroupAtHighlightFeature.ID, KEY_ENABLE, DEFAULT_ENABLE)
}
