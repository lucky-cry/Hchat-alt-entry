package h.Hchat.hooks.core

/**
 * 功能 id → 该功能自己设置页开关的 key。
 *
 * 由源码里的各 *Settings.KEY_ENABLE 常量汇总生成。
 * 用于"用户打开某个功能的开关后，下次启动要安装该功能"，避免按 key 前缀猜错。
 */
object FeatureEnableKeys {
    val BY_FEATURE: Map<String, String> = mapOf(
        "anti_recall" to "anti_recall_enable",
        "auto_original_image" to "auto_original_image_enable",
        "auto_view_original" to "auto_view_original_enable",
        "block_typing_report" to "block_typing_report_enable",
        "call_media_limit" to "call_media_limit_enable",
        "chat_time_style" to "chat_time_enable",
        "disable_hot_update" to "disable_hot_update_enable",
        "disable_pat" to "disable_pat_enable",
        "edit_message" to "edit_message_enable",
        "emoji_save" to "emoji_save_enable",
        "fake_location" to "fake_location_enable",
        "fake_mini_program_base_lib" to "fake_mini_program_base_lib_enable",
        "fake_scan_camera" to "fake_scan_camera_enable",
        "fake_voice_duration" to "fake_voice_duration_enable",
        "finder_media_download" to "enable",
        "hide_chat_menu" to "hide_chat_menu_enable",
        "hide_windows_online" to "hide_windows_online_enable",
        "home_text_color" to "home_text_color_enable",
        "input_hint" to "input_hint_enable",
        "message_affix" to "message_affix_enable",
        "message_bubble" to "message_bubble_enable",
        "message_text_color" to "message_text_color_enable",
        "moments_auto_comment" to "comment_enable",
        "moments_auto_forward" to "enable",
        "moments_auto_like" to "enable",
        "moments_auto_refresh" to "enable",
        "moments_bottom_detail" to "moments_bottom_detail_enable",
        "moments_contact_filter" to "moments_contact_filter_enable",
        "moments_keyword_block" to "moments_keyword_block_enable",
        "moments_post_notification" to "enable",
        "moments_upload_tail" to "enable",
        "multi_recall" to "multi_recall_enable",
        "original_moments_upload" to "original_moments_upload_enable",
        "profile_id" to "profile_id_enable",
        "quick_contact_edit" to "quick_contact_edit_enable",
        "quick_group_chat_label" to "enable",
        "quick_moments" to "quick_moments_enable",
        "quick_terminate" to "quick_terminate_enable",
        "quote_delete_clear" to "quote_delete_clear_enable",
        "remove_forward_limit" to "remove_forward_limit_enable",
        "remove_moments_ads" to "remove_moments_ads_enable",
        "restore_legacy_chat_input" to "legacy_chat_input_enable",
        "selected_messages" to "selected_messages_enable",
        "skip_global_mini_program_splash_ads" to "skip_global_mini_program_splash_ads_enable",
        "skip_mini_program_video_ads" to "skip_mini_program_video_ads_enable",
        "sns_anti_recall" to "sns_anti_recall_enable",
        "status_text_limit" to "status_text_limit_enable",
        "voice_preview" to "voice_preview_enable",
        "wechat_tablet" to "tablet_enable",
    )

    fun keysOf(featureId: String): List<String> =
        listOfNotNull(BY_FEATURE[featureId]) + EXTRA_KEYS[featureId].orEmpty()

    /** 子开关：某些功能的开关分散在多个键上（语音转发、扩展功能等）。 */
    val EXTRA_KEYS: Map<String, List<String>> = mapOf(
        "voice_forward" to listOf(
            "voice_forward_chat_save", "voice_forward_chat_forward",
            "voice_forward_chat_multi_forward", "voice_forward_chat_multi_merge",
            "voice_forward_favorite_forward", "voice_forward_favorite_save"
        ),
        "hchat_extra" to listOf(
            "group_member_history", "sns_custom_mark", "sns_comment_custom_mark",
            "sns_comment_anti_recall", "message_details", "forwarded_record_types"
        ),
        "chat_time_style" to listOf("chat_time")
    )
}
