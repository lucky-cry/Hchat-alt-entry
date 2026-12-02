package h.Hchat.hooks.items.conversationgroup

import android.view.ContextMenu
import android.view.MenuItem
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Modifier

/** 会话菜单辅助。 */
internal object ConversationGroupMenuSupport {
    fun conversationMenuTalker(listener: Any?): String? {
        listener ?: return null
        val database = WeChatApis.database() ?: return null
        var current: Class<*>? = listener.javaClass
        while (current != null && current != Any::class.java) {
            val talker = KavaReflector.declaredFields(current)
                .asSequence()
                .filter { field ->
                    field.type == String::class.java && !Modifier.isStatic(field.modifiers)
                }
                .mapNotNull { field -> KavaReflector.readField(field, listener) as? String }
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .firstOrNull { candidate ->
                    database.queryFirstString(
                        "SELECT username FROM rconversation WHERE username=? LIMIT 1",
                        arrayOf(candidate),
                        "username"
                    ) == candidate
                }
            if (talker != null) return talker
            current = current.superclass
        }
        return null
    }

    fun moveMenuItemToFront(menu: ContextMenu, item: MenuItem, menuItemId: Int) {
        var current: Class<*>? = menu.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (!java.util.List::class.java.isAssignableFrom(field.type)) continue
                @Suppress("UNCHECKED_CAST")
                val items = KavaReflector.readField(field, menu) as? MutableList<Any?> ?: continue
                val index = items.indexOfFirst { candidate ->
                    candidate === item || (candidate as? MenuItem)?.itemId == menuItemId
                }
                if (index > 0) {
                    runCatching {
                        val moved = items.removeAt(index)
                        items.add(0, moved)
                    }
                }
                if (index >= 0) return
            }
            current = current.superclass
        }
    }


}
