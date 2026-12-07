package h.Hchat.hooks.items.conversationgroup

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/**
 * 聊天分组自绘页的行快捷菜单。
 *
 * 自绘页不是微信原生分组页，拿不到原生 ContextMenu；这里用 PopupWindow 复刻微信长按菜单的观感：
 * 白底圆角卡片、居中选项、细分割线、点击外部关闭，而不是系统 AlertDialog。
 */
internal object ConversationGroupRowMenuPopup {
    private const val WIDTH_DP = 200
    private const val ITEM_HEIGHT_DP = 50

    enum class Action { REMOVE, MOVE, PIN, UNPIN, BOTTOM, UNBOTTOM }

    data class Option(val action: Action, val label: String)

    /** 行菜单选项（顺序即展示顺序），按当前置顶/置底状态切换文案。 */
    fun options(pinned: Boolean, bottom: Boolean): List<Option> = listOf(
        Option(Action.REMOVE, "移出"),
        Option(Action.MOVE, "移至"),
        if (pinned) Option(Action.UNPIN, "取消置顶") else Option(Action.PIN, "置顶聊天"),
        if (bottom) Option(Action.UNBOTTOM, "取消置底") else Option(Action.BOTTOM, "置底聊天")
    )

    fun show(activity: Activity, anchor: View, labels: List<String>, onSelected: (Int) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val night = (activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val cardColor = if (night) 0xFF2C2C2C.toInt() else Color.WHITE
        val textColor = if (night) 0xFFE6E6E6.toInt() else Color.rgb(25, 25, 25)
        val dividerColor = if (night) 0xFF3A3A3A.toInt() else Color.rgb(238, 238, 238)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(cardColor)
            }
            elevation = dp(6).toFloat()
        }
        lateinit var popupRef: PopupWindow
        labels.forEachIndexed { index, label ->
            card.addView(TextView(activity).apply {
                text = label
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(textColor)
                isClickable = true
                setOnClickListener {
                    popupRef.dismiss()
                    onSelected(index)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ITEM_HEIGHT_DP)))
            if (index != labels.lastIndex) {
                card.addView(View(activity).apply { setBackgroundColor(dividerColor) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
            }
        }
        card.measure(
            View.MeasureSpec.makeMeasureSpec(dp(WIDTH_DP), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val popup = PopupWindow(card, dp(WIDTH_DP), card.measuredHeight, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            isFocusable = true
            elevation = dp(6).toFloat()
        }
        popupRef = popup

        val location = IntArray(2)
        anchor.getLocationOnScreen(location)
        val metrics = activity.resources.displayMetrics
        val width = dp(WIDTH_DP)
        // 水平居中（不贴左右边缘），纵向贴着长按行下方/上方。
        val x = (metrics.widthPixels - width) / 2
        var y = location[1] + anchor.height - dp(6)
        val maxY = metrics.heightPixels - card.measuredHeight - dp(80)
        if (y > maxY) {
            y = (location[1] - card.measuredHeight + dp(6)).coerceAtLeast(dp(80))
        }
        popup.showAtLocation(anchor, Gravity.TOP or Gravity.START, x, y)
    }
}
