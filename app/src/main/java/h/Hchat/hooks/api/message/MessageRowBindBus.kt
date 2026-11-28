package h.Hchat.hooks.api.message

import android.view.View
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 聊天消息行绑定事件的共享总线。
 *
 * 防撤回等只读标记功能不应直接依赖 HchatExtra 的实例状态；
 * HchatExtra 负责安装 Adapter 绑定 Hook，安装完成后通过这里广播。
 */
object MessageRowBindBus {
    private val listeners = CopyOnWriteArrayList<(View, Any?) -> Unit>()

    @Volatile
    private var hookReady = false

    fun addListener(listener: (View, Any?) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun dispatch(root: View, message: Any?) {
        if (listeners.isEmpty()) return
        listeners.forEach { listener ->
            runCatching { listener(root, message) }
        }
    }

    fun markHookReady(ready: Boolean) {
        hookReady = ready
    }

    fun isHookReady(): Boolean = hookReady
}
