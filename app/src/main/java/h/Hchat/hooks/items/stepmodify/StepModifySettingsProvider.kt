package h.Hchat.hooks.items.stepmodify

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class StepModifySettingsProvider : SimpleFeatureSettingsProvider(
    StepModifyFeature.ID,
    "修改步数",
    "按设置的步数上报微信运动，可每天自动上传一次",
    FeatureSettingsProvider.CATEGORY_ENHANCE
)
