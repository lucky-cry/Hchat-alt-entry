package h.Hchat.hooks.items.hchatextra

import android.view.View
import java.util.WeakHashMap

/** 消息详情绑定代次令牌，防止旧异步回调覆盖新绑定。 */
internal object MessageDetailsBindTokens {
    private val tokens = WeakHashMap<View, Any>()

    fun token(root: View): Any = synchronized(tokens) {
        tokens.getOrPut(root) { Any() }
    }

    fun isCurrent(root: View, token: Any, enabled: Boolean): Boolean {
        return enabled && synchronized(tokens) { tokens[root] === token }
    }

    fun reset() {
        synchronized(tokens) { tokens.clear() }
    }
}
