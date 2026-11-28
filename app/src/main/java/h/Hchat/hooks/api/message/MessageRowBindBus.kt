package h.Hchat.hooks.api.message

import android.view.View
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 聊天消息行绑定事件的共享总线。
 *
 * HchatExtra 负责安装 Adapter 绑定 Hook，安装完成后通过这里广播；
 * 其他功能只订阅事件，不再自行安装兜底绑定 Hook。
 */
object MessageRowBindBus {
    private val listeners = CopyOnWriteArrayList<(View, Any?) -> Unit>()

    @Volatile
    private var hookReady = false

    @Volatile
    private var lastRoot: View? = null

    @Volatile
    private var lastDispatchAt = 0L

    fun addListener(listener: (View, Any?) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun dispatch(root: View, message: Any?) {
        if (listeners.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (lastRoot === root && now - lastDispatchAt < 150L) return
            lastRoot = root
            lastDispatchAt = now
        }
        listeners.forEach { listener ->
            runCatching { listener(root, message) }
        }
    }

    fun markHookReady(ready: Boolean) {
        hookReady = ready
    }

    fun isHookReady(): Boolean = hookReady
}
