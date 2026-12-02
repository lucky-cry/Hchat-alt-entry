package h.Hchat.hooks.items.hchatextra

import android.view.View
import java.util.WeakHashMap

/** 消息详情预留行高时保存的原始 padding。 */
internal object MessageDetailsPaddingRegistry {
    private val paddings = WeakHashMap<View, IntArray>()

    fun containers(): List<View> = synchronized(paddings) { paddings.keys.toList() }

    fun originalPadding(container: View): IntArray = synchronized(paddings) {
        paddings.getOrPut(container) {
            intArrayOf(
                container.paddingLeft,
                container.paddingTop,
                container.paddingRight,
                container.paddingBottom
            )
        }
    }

    fun remove(container: View): IntArray? = synchronized(paddings) { paddings.remove(container) }
}
