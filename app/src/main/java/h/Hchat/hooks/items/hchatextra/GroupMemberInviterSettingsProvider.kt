package h.Hchat.hooks.items.hchatextra

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class GroupMemberInviterSettingsProvider : SimpleFeatureSettingsProvider(
    FEATURE_ID,
    "群成员邀请人",
    "在群成员资料页显示邀请人",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
) {
    companion object {
        const val FEATURE_ID = "hchat_group_member_inviter"
    }
}
