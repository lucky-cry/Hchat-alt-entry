package h.Hchat.hooks.items.friendremark

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class FriendRemarkSettingsProvider : SimpleFeatureSettingsProvider(
    FriendRemarkFeature.ID,
    "新好友自动备注",
    "通过好友申请后自动写入备注，支持模板与仅空备注策略",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
