package h.Hchat.hooks.items.hchatextra

import android.content.Context
import android.content.res.Configuration
import android.text.TextUtils
import android.util.TypedValue
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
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

    fun applyForwardedRecordLabel(label: TextView, text: String, config: MessageDetailsConfigStore.MessageDetailsConfig) {
        if (!TextUtils.equals(label.text, text)) label.text = text
        applyMessageDetailsColors(label, config)
        label.alpha = 1f
        label.includeFontPadding = true
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, config.textSizeSp)
        label.setPadding(HchatExtraReflection.dp(label.context, 4f), HchatExtraReflection.dp(label.context, 2f), HchatExtraReflection.dp(label.context, 4f), HchatExtraReflection.dp(label.context, 2f))
    }

    fun applyMessageDetailsColors(label: TextView, config: MessageDetailsConfigStore.MessageDetailsConfig) {
        val textColor = MessageDetailsViewSupport.resolvedTextColor(label.context, config)
        if (label.currentTextColor != textColor) label.setTextColor(textColor)
        val bgColor = MessageDetailsViewSupport.resolvedBgColor(label.context, config)
        val currentBgColor = (label.background as? ColorDrawable)?.color
        if (currentBgColor != bgColor && !(currentBgColor == null && bgColor == Color.TRANSPARENT)) {
            label.setBackgroundColor(bgColor)
        }
    }

}
