package h.Hchat.hooks.items.hchatextra

import android.view.View
import android.widget.TextView
import java.util.WeakHashMap

/** 消息详情标签绑定表。 */
internal object MessageDetailsBindingRegistry {
    private val bindings = WeakHashMap<TextView, MessageDetailsBinding>()

    fun remember(
        label: TextView,
        root: View,
        nativeTimeLabel: TextView?,
        holder: Any,
        container: View?,
        nativeMessage: Any?,
        details: MessageDetails
    ) {
        synchronized(bindings) {
            bindings[label] = MessageDetailsBinding(root, nativeTimeLabel, holder, container, nativeMessage, details)
        }
    }

    fun get(label: TextView): MessageDetailsBinding? = synchronized(bindings) { bindings[label] }

    fun labels(): List<TextView> = synchronized(bindings) { bindings.keys.toList() }

    fun entries(): List<Pair<TextView, MessageDetailsBinding>> =
        synchronized(bindings) { bindings.entries.map { it.key to it.value } }

    fun labelsForRoot(root: View): List<TextView> =
        synchronized(bindings) { bindings.entries.filter { it.value.root === root }.map { it.key } }

    fun remove(label: TextView): MessageDetailsBinding? = synchronized(bindings) { bindings.remove(label) }
}
