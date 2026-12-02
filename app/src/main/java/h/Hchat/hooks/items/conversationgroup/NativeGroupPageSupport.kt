package h.Hchat.hooks.items.conversationgroup

import android.os.Bundle
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector

/** 微信原生分组页未读数、会话打开和 Fragment 识别。 */
internal object NativeGroupPageSupport {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun updateNativeGroupUnread(fragment: Any?) {
        val target = fragment ?: return
        val talker = NativeGroupTitleSupport.nativeGroupTalker(target) ?: return
        val unread = WeChatApis.database()?.queryFirstString(
            "SELECT IFNULL(unReadCount,0) AS unReadCount FROM rconversation " +
                "WHERE username=? LIMIT 1",
            arrayOf(talker),
            "unReadCount"
        )?.toIntOrNull()?.coerceAtLeast(0) ?: return
        val method = KavaReflector.findCompatibleMethod(
            target.javaClass,
            "setUnread",
            unread,
            true
        )
        if (!KavaReflector.invokeSuccessfully(method, target, unread, true)) {
            HLog.e("$TAG 同步微信原生分组页未读数失败: talker=$talker unread=$unread")
        }
    }

    fun openNativeGroupConversation(fragment: Any, talker: String): Boolean {
        val ui = KavaReflector.readField(fragment, "ui") ?: return false
        val bundle = Bundle().apply { putBoolean("finish_direct", false) }
        val method = KavaReflector.findCompatibleMethod(
            ui.javaClass,
            "startChatting",
            talker,
            bundle,
            true
        )
        return KavaReflector.invokeSuccessfully(method, ui, talker, bundle, true)
    }

    fun nativeGroupFragmentFromListener(listener: Any?): Any? {
        if (listener == null) return null
        var current: Class<*>? = listener.javaClass
        while (current != null && current != Any::class.java) {
            KavaReflector.declaredFields(current).forEach { field ->
                if (field.type.name == "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI\$ConvBoxServiceConversationFmUI") {
                    return KavaReflector.readField(field, listener)
                }
            }
            current = current.superclass
        }
        return null
    }


}
