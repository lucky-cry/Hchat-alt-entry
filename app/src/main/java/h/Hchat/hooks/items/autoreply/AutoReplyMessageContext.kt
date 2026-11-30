package h.Hchat.hooks.items.autoreply

/** 自动回复规则匹配上下文。 */
internal data class MessageContext(
    val talker: String,
    val sender: String,
    val content: String = "",
    val msgId: Long = 0L,
    val group: Boolean = false,
    val atMe: Boolean = false,
    val atAll: Boolean = false,
    val patMe: Boolean = false
)
