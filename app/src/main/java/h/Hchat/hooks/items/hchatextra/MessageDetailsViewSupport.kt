package h.Hchat.hooks.items.hchatextra

import android.content.Context
import android.content.res.Configuration
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** 消息详情标签的 View 查找辅助。 */
internal object MessageDetailsViewSupport {
    private const val TAG_MESSAGE_DETAILS_VIEW = "hchat_message_details_view"
    fun attachedMessageDetailsLabel(root: View): TextView? {
        val group = root as? ViewGroup ?: return null
        return group.findViewWithTag(TAG_MESSAGE_DETAILS_VIEW) as? TextView
    }


    fun directChildWithin(root: ViewGroup, view: View): View? {
        if (view === root || !isViewWithinRoot(view, root)) return null
        var current = view
        while (current.parent !== root) {
            current = current.parent as? View ?: return null
        }
        return current
    }


    fun ensureViewId(view: View): Int {
        if (view.id == View.NO_ID) view.id = View.generateViewId()
        return view.id
    }


    fun isViewWithinRoot(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === root) return true
            current = current.parent as? View
        }
        return false
    }



    fun configureMessageDetailsLabel(label: TextView) {
        if (label.maxLines != 1) {
            label.setSingleLine(true)
            label.maxLines = 1
            label.setHorizontallyScrolling(false)
        }
        if (label.ellipsize != TextUtils.TruncateAt.END) label.ellipsize = TextUtils.TruncateAt.END
        if (label.minWidth != 0) label.minWidth = 0
        if (label.maxWidth != Int.MAX_VALUE) label.maxWidth = Int.MAX_VALUE
    }

    fun resolvedTextColor(context: Context, config: MessageDetailsConfigStore.MessageDetailsConfig): Int {
        return if (isNightMode(context)) config.darkTextColor else config.lightTextColor
    }

    fun resolvedBgColor(context: Context, config: MessageDetailsConfigStore.MessageDetailsConfig): Int {
        return if (isNightMode(context)) config.darkBgColor else config.lightBgColor
    }

    fun isNightMode(context: Context): Boolean {
        return (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
