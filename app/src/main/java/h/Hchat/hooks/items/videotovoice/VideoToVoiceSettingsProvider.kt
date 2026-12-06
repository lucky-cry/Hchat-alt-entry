package h.Hchat.hooks.items.videotovoice

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class VideoToVoiceSettingsProvider : SimpleFeatureSettingsProvider(
    VideoToVoiceFeature.ID,
    "视频转语音",
    "长按聊天里的视频消息，把视频声音转成语音消息发到当前聊天",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
