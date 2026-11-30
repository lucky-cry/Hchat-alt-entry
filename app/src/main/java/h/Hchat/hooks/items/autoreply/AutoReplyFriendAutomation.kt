package h.Hchat.hooks.items.autoreply

import h.Hchat.hooks.api.core.WeChatApis

internal data class FriendAutomationKeys(
    val labelNewFriendEnable: String,
    val labelDateEnable: String,
    val labelDateFormat: String,
    val labelExistingEnable: String,
    val labelSelectedNames: String,
    val remarkNewFriendEnable: String,
    val remarkNicknameSuffixEnable: String,
    val remarkDateEnable: String,
    val remarkDateFormat: String,
    val remarkCustomEnable: String,
    val remarkCustomText: String
)

internal fun modifyLabelIfNeeded(wxid: String, enabled: Boolean, label: String) {
    if (!enabled || wxid.isBlank() || label.isBlank()) return
    runCatching { WeChatApis.contact().contacts()?.modifyContactLabelList(wxid, label) }
}

internal fun applyFriendLabels(settings: AutoReplySettings, wxid: String, keys: FriendAutomationKeys) {
    if (wxid.isBlank()) return
    val labels = linkedSetOf<String>()
    if (settings.getBoolean(keys.labelNewFriendEnable, false)) {
        labels += "新加好友"
    }
    if (settings.getBoolean(keys.labelDateEnable, false)) {
        labels += formatDate(settings.getString(keys.labelDateFormat, "yyyy-MM-dd"), "yyyy-MM-dd")
    }
    if (settings.getBoolean(keys.labelExistingEnable, false)) {
        labels += splitSavedNames(settings.getString(keys.labelSelectedNames, ""))
    }
    if (labels.isEmpty()) return
    val contacts = WeChatApis.contact().contacts() ?: return
    labels.forEach { label ->
        runCatching { contacts.addContactLabel(label) }
            .onFailure { h.Hchat.utils.HLog.e("[Hchat:AutoReply] 创建好友标签失败: $label ${it.message}", it) }
    }
    runCatching { contacts.modifyContactLabelList(wxid, labels.toList()) }
        .onFailure { h.Hchat.utils.HLog.e("[Hchat:AutoReply] 修改好友标签失败: ${it.message}", it) }
}

internal fun applyFriendRemark(settings: AutoReplySettings, wxid: String, keys: FriendAutomationKeys) {
    if (wxid.isBlank()) return
    val parts = mutableListOf<String>()
    if (settings.getBoolean(keys.remarkNewFriendEnable, false)) {
        parts += "新加好友"
    }
    if (settings.getBoolean(keys.remarkDateEnable, false)) {
        parts += formatDate(settings.getString(keys.remarkDateFormat, "yyMMdd"), "yyMMdd")
    }
    if (settings.getBoolean(keys.remarkCustomEnable, false)) {
        settings.getString(keys.remarkCustomText, "").trim()
            .takeIf { it.isNotBlank() }
            ?.let { parts += it }
    }
    if (parts.isEmpty()) return
    val contacts = WeChatApis.contact().contacts() ?: return
    val suffix = parts.joinToString("")
    val nickname = contacts.getContact(wxid)?.let { contact ->
        contact.nickname.ifBlank { contact.displayName() }.ifBlank { wxid }
    } ?: wxid
    val remark = if (settings.getBoolean(keys.remarkNicknameSuffixEnable, false)) {
        nickname + suffix
    } else {
        suffix
    }
    runCatching { contacts.modifyContactRemark(wxid, remark) }
        .onFailure { h.Hchat.utils.HLog.e("[Hchat:AutoReply] 修改好友备注失败: ${it.message}", it) }
}
