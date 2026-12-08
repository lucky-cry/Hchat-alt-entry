package h.Hchat.hooks.items.groupathighlight

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class GroupAtHighlightSettingsProvider : SimpleFeatureSettingsProvider(
    GroupAtHighlightFeature.ID,
    "@高亮",
    "群聊消息里的 @昵称 文字高亮显示",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
