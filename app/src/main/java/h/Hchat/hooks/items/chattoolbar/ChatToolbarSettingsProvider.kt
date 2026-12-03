package h.Hchat.hooks.items.chattoolbar

import h.Hchat.ui.FeatureSettingsProvider
import h.Hchat.ui.SimpleFeatureSettingsProvider

class ChatToolbarSettingsProvider : SimpleFeatureSettingsProvider(
    ChatToolbarFeature.ID,
    "聊天工具栏",
    "在聊天输入框上方显示常用工具；工具来源跟随当前聊天的微信原生“+”面板动态显示",
    FeatureSettingsProvider.CATEGORY_PRACTICAL
)
