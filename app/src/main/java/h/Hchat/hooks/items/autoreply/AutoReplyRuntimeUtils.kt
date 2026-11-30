package h.Hchat.hooks.items.autoreply

import android.content.Context
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val audioExtensions = setOf("mp3", "wav", "ogg", "aac", "m4a", "silk")

internal fun trimHistory(history: MutableList<AiMessage>, contextLimit: Int) {
    val max = contextLimit.coerceAtLeast(0) * 2 + if (history.firstOrNull()?.role == "system") 1 else 0
    if (max <= 0) {
        history.clear()
        return
    }
    while (history.size > max) {
        val removeIndex = if (history.firstOrNull()?.role == "system") 1 else 0
        if (removeIndex in history.indices) history.removeAt(removeIndex) else break
    }
}

internal fun splitReplies(value: String): List<String> =
    value.split('|').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(value).filter { it.isNotBlank() } }

internal fun splitMulti(value: String): List<String> =
    value.split(";;;")
        .flatMap { it.split('\n') }
        .flatMap { it.split('|') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }

internal fun ensureXml(content: String): String {
    val text = content.trim()
    if (text.startsWith("<")) return content
    val safe = content.replace("]]>", "]]]]><![CDATA[>")
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><msg><appmsg appid=\"\" sdkver=\"0\"><title><![CDATA[$safe]]></title><des><![CDATA[$safe]]></des><type>1</type><content><![CDATA[$safe]]></content></appmsg></msg>"
}

internal fun splitSavedNames(value: String): List<String> =
    value.split(";;;", "|", "\n")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

internal fun formatDate(pattern: String, fallback: String): String {
    val clean = pattern.trim().ifBlank { fallback }
    return runCatching { SimpleDateFormat(clean, Locale.getDefault()).format(Date()) }
        .getOrElse { SimpleDateFormat(fallback, Locale.getDefault()).format(Date()) }
}

internal fun showToast(context: Context, text: String) {
    runCatching { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
}

internal fun sleep(ms: Long) {
    if (ms <= 0L) return
    runCatching { Thread.sleep(ms) }
}

internal fun String.cleanAiText(): String = replace("\u0000", "")
    .replace(Regex("(?i)^null"), "")
    .replace(Regex("(?i)null$"), "")
    .trim()
