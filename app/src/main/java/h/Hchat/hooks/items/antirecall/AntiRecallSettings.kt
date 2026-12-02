package h.Hchat.hooks.items.antirecall

object AntiRecallSettings {
    const val PREFS_NAME = "Hchat_anti_recall_config"
    const val KEY_ENABLE = "anti_recall_enable"
    const val KEY_KEEP_SELF_RECALL = "anti_recall_keep_self"
    const val KEY_SHOW_NOTICE = "anti_recall_show_notice"
    const val KEY_RECALLED_KEYS = "anti_recall_recalled_keys"

    const val DEFAULT_ENABLE = false
    const val DEFAULT_KEEP_SELF_RECALL = false
    const val DEFAULT_SHOW_NOTICE = false
}
