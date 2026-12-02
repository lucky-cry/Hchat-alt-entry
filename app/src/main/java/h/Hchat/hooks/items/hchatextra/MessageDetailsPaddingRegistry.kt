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

    /** RelativeLayout 的相对规则必须引用根容器的直接子 View。 */
    /** 只补偿头像容器的顶部空间，避免撑高整条消息；回收时恢复原始 padding。 */
    fun apply(container: View, labelHeight: Int, config: MessageDetailsConfigStore.MessageDetailsConfig) {
        if (labelHeight <= 0) return
        val original = MessageDetailsPaddingRegistry.originalPadding(container)
        val verticalMargin = HchatExtraReflection.dp(
            container.context,
            (config.marginTopDp + config.marginBottomDp).toFloat()
        )
        val reserved = (
            labelHeight + verticalMargin - HchatExtraReflection.dp(container.context, 4f)
            ).coerceAtLeast(0)
        val top = maxOf(original[1], reserved)
        if (container.paddingLeft == original[0] && container.paddingTop == top &&
            container.paddingRight == original[2] && container.paddingBottom == original[3]
        ) {
            return
        }
        container.setPadding(original[0], top, original[2], original[3])
    }

    fun restore(container: View?) {
        if (container == null) return
        val original = MessageDetailsPaddingRegistry.remove(container) ?: return
        if (container.paddingLeft == original[0] && container.paddingTop == original[1] &&
            container.paddingRight == original[2] && container.paddingBottom == original[3]
        ) {
            return
        }
        container.setPadding(original[0], original[1], original[2], original[3])
    }

}
