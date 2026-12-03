package h.Hchat.hooks.items.chattoolbar

import android.content.Context
import h.Hchat.preferences.HchatStorage
import org.json.JSONArray

/** 工具栏显示方式。 */
enum class ChatToolbarDisplayMode(val value: String, val label: String) {
    ICON_AND_TEXT("icon_and_text", "图标和文字"),
    ICON_ONLY("icon_only", "仅图标"),
    TEXT_ONLY("text_only", "仅文字");

    companion object {
        fun fromValue(value: String?): ChatToolbarDisplayMode =
            entries.firstOrNull { it.value == value } ?: ICON_AND_TEXT
    }
}

/**
 * 工具栏工具定义。
 *
 * [nativeType] 对应微信原生 "+" 面板 AppGrid.initAppGrid 的内部类型；null 表示不是原生
 * 网格项（系统拍摄=相册长按，快捷回复=Hchat 自定义）。
 */
data class ChatToolbarTool(
    val id: String,
    val label: String,
    val summary: String,
    val nativeType: Int? = null
)

internal object ChatToolbarTools {
    const val QUICK_REPLY = "quick_reply"
    const val SYSTEM_CAMERA = "system_camera"

    val quickReply = ChatToolbarTool(
        id = QUICK_REPLY,
        label = "快捷回复",
        summary = "从自定义文本中选择并发送"
    )
    val systemCamera = ChatToolbarTool(
        id = SYSTEM_CAMERA,
        label = "系统拍摄",
        summary = "调用微信拍照入口的长按拍摄动作"
    )

    /** 原生 "+" 面板工具，顺序与界面参考一致。 */
    val nativeTools: List<ChatToolbarTool> = listOf(
        ChatToolbarTool("album", "相册", "调用微信原生工具", 0),
        ChatToolbarTool("camera", "拍摄", "调用微信原生工具", 1),
        ChatToolbarTool("video_call", "视频通话", "调用微信原生工具", 2),
        ChatToolbarTool("voice_call", "语音通话", "调用微信原生工具", 3),
        ChatToolbarTool("transfer", "转账", "调用微信原生工具", 9),
        ChatToolbarTool("favorites", "收藏", "调用微信原生工具", 12),
        ChatToolbarTool("location", "位置", "调用微信原生工具", 6),
        ChatToolbarTool("red_packet", "红包", "调用微信原生工具", 7),
        ChatToolbarTool("gift", "礼物", "调用微信原生工具", 8),
        ChatToolbarTool("voice_input", "语音输入", "调用微信原生工具", 11),
        ChatToolbarTool("solitaire", "接龙", "调用微信原生工具", 14),
        ChatToolbarTool("contact_card", "个人名片", "调用微信原生工具", 16),
        ChatToolbarTool("file", "文件", "调用微信原生工具", 20),
        ChatToolbarTool("music", "音乐", "调用微信原生工具", 22)
    )

    /** 默认顺序（快捷回复与系统拍摄在最前）。 */
    val all: List<ChatToolbarTool> = listOf(quickReply, systemCamera) + nativeTools

    private val nativeTypeToTool: Map<Int, ChatToolbarTool> = buildMap {
        nativeTools.forEach { tool -> tool.nativeType?.let { put(it, tool) } }
        // 语音通话存在两个原生类型：3 多人通话、4 语音通话，统一映射到语音通话。
        put(4, nativeTools.first { it.id == "voice_call" })
    }

    fun byId(id: String): ChatToolbarTool? = all.firstOrNull { it.id == id }

    fun byNativeType(type: Int): ChatToolbarTool? = nativeTypeToTool[type]

    /**
     * 按微信原生 “+” 面板 itemView 的可见文字识别工具。
     *
     * 只匹配 [nativeTools]：快捷回复与系统拍摄不是原生网格项，不能从面板文字反推。
     * 目标版本（8.0.80 / 3220）使用中文微信，标签与 [nativeTools] 的 label 一致；
     * 其他语言/版本未验证，未命中时运行时会记录日志并跳过该工具。
     */
    fun byLabel(label: String?): ChatToolbarTool? {
        val key = label?.trim().orEmpty()
        if (key.isEmpty()) return null
        return labelToNativeTool[key]
    }

    private val labelToNativeTool: Map<String, ChatToolbarTool> =
        nativeTools.associateBy { it.label }

    /** 默认启用的工具：快捷回复、系统拍摄、礼物默认关闭，其余开启。 */
    val defaultEnabledIds: Set<String> = all
        .filterNot { it.id in setOf(QUICK_REPLY, SYSTEM_CAMERA, "gift") }
        .map { it.id }
        .toSet()
}

/** 聊天工具栏设置读写。 */
internal object ChatToolbarSettings {
    const val PREFS_NAME = "Hchat_chat_toolbar"
    const val KEY_ENABLE = "enabled"
    const val KEY_DISPLAY_MODE = "display_mode"
    const val KEY_ORDER = "order"
    const val KEY_ENABLED_ITEMS = "enabled_items"

    /** 快捷回复内容，JSON 字符串数组；设置页编辑入口由设置页补充。 */
    const val KEY_QUICK_REPLIES = "quick_replies"

    fun enabled(context: Context): Boolean =
        HchatStorage.preferences(context, PREFS_NAME).getBoolean(KEY_ENABLE, false)

    fun displayMode(context: Context): ChatToolbarDisplayMode = ChatToolbarDisplayMode.fromValue(
        HchatStorage.preferences(context, PREFS_NAME).getString(KEY_DISPLAY_MODE, null)
    )

    fun order(context: Context): List<String> = normalizeOrder(
        HchatStorage.preferences(context, PREFS_NAME).getString(KEY_ORDER, null)
    )

    fun enabledIds(context: Context): Set<String> = normalizeEnabled(
        HchatStorage.preferences(context, PREFS_NAME).getString(KEY_ENABLED_ITEMS, null)
    )

    /** 最终按顺序展示、且已启用的工具列表；未在原生面板出现的工具由运行时按 [nativeType] 再过滤。 */
    fun visibleTools(context: Context): List<ChatToolbarTool> {
        val order = order(context)
        val enabledIds = enabledIds(context)
        return order.mapNotNull(ChatToolbarTools::byId).filter { it.id in enabledIds }
    }

    fun normalizeOrder(raw: String?): List<String> {
        val supported = ChatToolbarTools.all.map { it.id }
        val supportedSet = supported.toSet()
        val saved = raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val result = LinkedHashSet<String>()
        saved.forEach { if (it in supportedSet) result.add(it) }
        supported.forEach { result.add(it) }
        return result.toList()
    }

    fun normalizeEnabled(raw: String?): Set<String> {
        if (raw == null) return ChatToolbarTools.defaultEnabledIds
        val supportedSet = ChatToolbarTools.all.map { it.id }.toSet()
        return raw.split(',').map { it.trim() }.filter { it in supportedSet }.toSet()
    }

    fun save(
        context: Context,
        enabled: Boolean,
        displayMode: ChatToolbarDisplayMode,
        order: List<String>,
        enabledIds: Set<String>
    ): Boolean {
        return HchatStorage.preferences(context, PREFS_NAME).edit()
            .putBoolean(KEY_ENABLE, enabled)
            .putString(KEY_DISPLAY_MODE, displayMode.value)
            .putString(KEY_ORDER, normalizeOrder(order.joinToString(",")).joinToString(","))
            .putString(KEY_ENABLED_ITEMS, normalizeEnabled(enabledIds.joinToString(",")).joinToString(","))
            .commit()
    }

    /** 读取快捷回复列表；格式非法时回退为按行拆分的旧格式，不让异常影响聊天。 */
    fun quickReplies(context: Context): List<String> {
        val raw = HchatStorage.preferences(context, PREFS_NAME).getString(KEY_QUICK_REPLIES, null)
        return decodeQuickReplies(raw)
    }

    /** 保存快捷回复列表（JSON 数组，允许内容包含逗号/换行）。 */
    fun saveQuickReplies(context: Context, replies: List<String>): Boolean {
        return HchatStorage.preferences(context, PREFS_NAME).edit()
            .putString(KEY_QUICK_REPLIES, encodeQuickReplies(replies))
            .commit()
    }

    internal fun encodeQuickReplies(replies: List<String>): String {
        val array = JSONArray()
        replies.map { it.trim() }.filter { it.isNotEmpty() }.forEach(array::put)
        return array.toString()
    }

    internal fun decodeQuickReplies(raw: String?): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        if (text.startsWith("[")) {
            val parsed = runCatching {
                val array = JSONArray(text)
                (0 until array.length()).mapNotNull { index ->
                    (array.opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                }
            }.getOrNull()
            if (parsed != null) return parsed
        }
        // 兼容非 JSON 的手写配置：一行一条。
        return text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }
}
