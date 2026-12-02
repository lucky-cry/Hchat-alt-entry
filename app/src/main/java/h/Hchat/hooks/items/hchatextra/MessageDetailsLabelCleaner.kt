package h.Hchat.hooks.items.hchatextra

import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** 消息详情标签清理。 */
internal object MessageDetailsLabelCleaner {
    private const val TAG = "hchat_message_details_view"

    fun clearExcludedMessageDetails(root: View) {
        MessageDetailsListenerQueues.attach.cancel(root)
        MessageDetailsListenerQueues.retry.cancel(root)
        MessageDetailsBindTokens.token(root)
        removeMessageDetailsFromRoot(root)
    }

    fun removeMessageDetailsLabel(label: TextView) {
        MessageDetailsListenerQueues.color.cancel(label)
        MessageDetailsBindingRegistry.remove(label)
        (label.parent as? ViewGroup)?.removeView(label)
        if (label.tag == TAG) label.tag = null
    }

    fun removeMessageDetailsFromRoot(root: View) {
        var removed = false
        if (root is ViewGroup) {
            while (true) {
                val label = root.findViewWithTag(TAG) as? TextView ?: break
                removeMessageDetailsLabel(label)
                removed = true
            }
        }
        if (removed) return
        MessageDetailsBindingRegistry.labelsForRoot(root).forEach { removeMessageDetailsLabel(it) }
    }
}
