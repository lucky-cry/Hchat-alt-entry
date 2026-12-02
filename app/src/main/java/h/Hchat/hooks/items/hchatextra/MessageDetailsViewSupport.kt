package h.Hchat.hooks.items.hchatextra

import android.content.Context
import android.content.res.Configuration
import android.text.TextUtils
import android.util.TypedValue
import android.graphics.Color
import android.graphics.Rect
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


    fun messageRowRoot(view: View): View {
        var current = view
        repeat(10) {
            val parent = current.parent as? ViewGroup ?: return view
            if (HchatExtraAvatarLocator.isScrollingContainer(parent)) return current
            current = parent
        }
        return view
    }

    fun hasMessageSizedBounds(view: View, parent: ViewGroup): Boolean {
        if (view.width <= 0 || parent.width <= 0 || !MessageDetailsViewSupport.isViewWithinRoot(view, parent)) return false
        val bounds = Rect(0, 0, view.width, view.height)
        parent.offsetDescendantRectToMyCoords(view, bounds)
        val inset = HchatExtraReflection.dp(view.context, 8f)
        return bounds.width() < parent.width - parent.paddingLeft - parent.paddingRight - inset ||
            bounds.left > parent.paddingLeft + inset ||
            bounds.right < parent.width - parent.paddingRight - inset
    }

    fun isAuxiliaryMessageViewField(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "timetv" ||
            lower == "avatariv" ||
            lower == "usertv" ||
            lower == "clickarea" ||
            lower.contains("time") ||
            lower.contains("avatar") ||
            lower.contains("click") ||
            lower.contains("history") ||
            lower.contains("nomore") ||
            lower.contains("mask") ||
            lower.contains("checkbox") ||
            lower.contains("check")
    }

    fun viewScoreForBottomDetails(view: View): Int {
        val params = view.layoutParams
        val width = view.width.takeIf { it > 0 }
            ?: view.measuredWidth.takeIf { it > 0 }
            ?: params?.width?.takeIf { it > 0 }
            ?: 0
        val height = view.height.takeIf { it > 0 }
            ?: view.measuredHeight.takeIf { it > 0 }
            ?: params?.height?.takeIf { it > 0 }
            ?: 0
        var score = width.coerceAtMost(HchatExtraReflection.dp(view.context, 420f)) + height.coerceAtMost(HchatExtraReflection.dp(view.context, 420f))
        if (view is TextView) score += 80
        if (view is ViewGroup) score += view.childCount.coerceAtMost(8) * 20
        if (params?.width == ViewGroup.LayoutParams.WRAP_CONTENT || params?.width == ViewGroup.LayoutParams.MATCH_PARENT) score += 40
        if (view.contentDescription?.toString().orEmpty().contains("avatar", ignoreCase = true)) score -= 600
        if (width in 1..HchatExtraReflection.dp(view.context, 72f) && height in 1..HchatExtraReflection.dp(view.context, 72f)) score -= 500
        return score
    }


    fun applyLabel(label: TextView, details: MessageDetails, config: MessageDetailsConfigStore.MessageDetailsConfig) {
        val text = HchatExtraMessageLabelFormatter.format(details, config.format, config.timeFormatter)
        if (!TextUtils.equals(label.text, text)) {
            label.text = text
        }
        applyMessageDetailsColors(label, config)
        if (label.alpha != 1f) label.alpha = 1f
        if (!label.includeFontPadding) label.includeFontPadding = true
        val horizontalPadding = HchatExtraReflection.dp(label.context, 4f)
        val verticalPadding = HchatExtraReflection.dp(label.context, 2f)
        if (label.paddingLeft != horizontalPadding || label.paddingTop != verticalPadding ||
            label.paddingRight != horizontalPadding || label.paddingBottom != verticalPadding
        ) {
            label.setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
        }
        val textSize = config.textSizeSp
        if (kotlin.math.abs(label.textSize / label.resources.displayMetrics.scaledDensity - textSize) > 0.01f) {
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize)
        }
    }

}
