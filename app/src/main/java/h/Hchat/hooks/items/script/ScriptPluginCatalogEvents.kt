package h.Hchat.hooks.items.script

import java.util.concurrent.CopyOnWriteArrayList

/** 脚本插件目录变更监听。 */
internal object ScriptPluginCatalogEvents {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun add(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun remove(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyChanged() {
        if (listeners.isEmpty()) return
        listeners.forEach { listener ->
            runCatching { listener() }
        }
    }
}
