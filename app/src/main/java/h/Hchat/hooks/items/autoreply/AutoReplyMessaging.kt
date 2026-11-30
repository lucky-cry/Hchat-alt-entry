package h.Hchat.hooks.items.autoreply

import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.message.WeChatMessageObserveApi
import java.io.File
import java.util.Calendar

internal const val AT_ALL_WXID = "notify@all"

internal fun plainContent(message: WeChatMessageObserveApi.ObservedMessage): String {
    val raw = message.content.ifBlank { message.getContent() }.ifBlank { message.xml }
    val groupPrefix = Regex("""^[^\s:]{3,80}:\n""")
    return raw.replace(groupPrefix, "").trim()
}

internal fun resolveSender(message: WeChatMessageObserveApi.ObservedMessage, talker: String, group: Boolean): String {
    val direct = message.sender.ifBlank { message.getSendTalker() }
    if (direct.isNotBlank()) return direct
    if (!group) return talker
    return Regex("""^([^\s:]{3,80}):\n""")
        .find(message.content.ifBlank { message.getContent() })
        ?.groupValues
        ?.getOrNull(1)
        .orEmpty()
}

internal fun format(template: String, ctx: MessageContext): String {
    val contacts = WeChatApis.contact().contacts()
    val senderName = if (ctx.group) {
        contacts?.getGroupMemberDisplayName(ctx.talker, ctx.sender).orEmpty()
    } else {
        contacts?.getDisplayName(ctx.sender).orEmpty()
    }.ifBlank { ctx.sender }
    val groupName = if (ctx.group) contacts?.getDisplayName(ctx.talker).orEmpty() else ""
    return template
        .replace("%friendName%", senderName)
        .replace("%senderName%", senderName)
        .replace("%senderWxid%", ctx.sender)
        .replace("%talker%", ctx.talker)
        .replace("%groupName%", groupName)
        .replace("%content%", ctx.content)
        .replace("%atSender%", "[AtWx=${ctx.sender}]")
        .replace("%atAll%", if (ctx.group) "[AtWx=$AT_ALL_WXID]" else "@所有人")
}

internal fun sendText(talker: String, content: String): Boolean {
    if (talker.isBlank() || content.isBlank()) return false
    val sender = WeChatApis.message().sender() ?: return false
    val atRegex = Regex("""\[AtWx=([^\]]+)]""")
    val atList = atRegex.findAll(content).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.toList()
    val text = atRegex.replace(content) { match ->
        val wxid = match.groupValues[1].trim()
        val name = if (wxid == AT_ALL_WXID) {
            "所有人"
        } else {
            val contacts = WeChatApis.contact().contacts()
            contacts?.getGroupMemberDisplayName(talker, wxid).orEmpty()
                .ifBlank { contacts?.getDisplayName(wxid).orEmpty() }
                .ifBlank { wxid }
        }
        "@$name\u2005"
    }
    return if (atList.isEmpty()) sender.sendText(talker, text) else sender.sendTextWithAtList(talker, text, atList)
}

internal fun sendPaths(value: String, sender: (String) -> Boolean): Boolean {
    var ok = false
    for (path in splitMulti(value)) {
        val file = File(path)
        if (file.isFile && sender(path)) ok = true
        sleep(300L)
    }
    return ok
}

internal fun sendFavorites(value: String, sender: (String) -> Boolean): Boolean {
    var ok = false
    for (localId in splitMulti(value)) {
        if (sender(localId)) ok = true
        sleep(300L)
    }
    return ok
}

internal fun randomAudioFile(folderPath: String): String? {
    val directFiles = splitMulti(folderPath)
        .map { File(it) }
        .filter { it.isFile && it.extension.lowercase() in audioExtensions }
    if (directFiles.isNotEmpty()) return directFiles.random().absolutePath
    val folder = File(folderPath)
    if (!folder.isDirectory) return null
    val files = folder.listFiles { file ->
        file.isFile && file.extension.lowercase() in audioExtensions
    }.orEmpty()
    return files.randomOrNull()?.absolutePath
}

internal fun inTimeRange(start: String, end: String): Boolean {
    if (start.isBlank() || end.isBlank()) return true
    val startSecond = parseSecondOfDay(start) ?: return true
    val endSecond = parseSecondOfDay(end) ?: return true
    val now = Calendar.getInstance()
    val current = now.get(Calendar.HOUR_OF_DAY) * 3600 +
        now.get(Calendar.MINUTE) * 60 + now.get(Calendar.SECOND)
    return if (endSecond < startSecond) {
        current >= startSecond || current < endSecond
    } else {
        current >= startSecond && current < endSecond
    }
}

internal fun parseSecondOfDay(value: String): Int? {
    val parts = value.split(':')
    if (parts.size !in 2..3) return null
    val hour = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: return null
    val minute = parts[1].toIntOrNull()?.coerceIn(0, 59) ?: return null
    val second = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    return hour * 3600 + minute * 60 + second
}
