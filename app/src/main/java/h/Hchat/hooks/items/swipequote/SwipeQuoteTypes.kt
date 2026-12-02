package h.Hchat.hooks.items.swipequote

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import h.Hchat.dexkit.locators.QuoteLocators
import h.Hchat.hooks.api.message.SingleMessageMenuLocator
import h.Hchat.hooks.api.model.WeChatMessage

internal data class QuoteHit(val row: View, val target: QuoteTarget)

internal data class QuoteTarget(val talker: String, val msgId: Long, val nativeMessage: Any?)

internal data class RepeatMessageSelection(
    val message: WeChatMessage,
    val storedMessage: WeChatMessage?,
    val nativeMessage: WeChatMessage?
)

internal enum class SwipeDirection {
    NONE,
    LEFT_QUOTE,
    RIGHT_REPEAT
}

internal class TouchState {
    var downX = 0f
    var downY = 0f
    var hit: QuoteHit? = null
    var visualRow: View? = null
    var startTranslationX = 0f
    var direction = SwipeDirection.NONE
    var tracking = false
    var dragging = false
    var armed = false
    var hapticSent = false
    var triggered = false
    var lastEventTime = 0L
    var lastAction = -1
}

internal const val CHAT_FOOTER = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"
internal const val MSG_RETRANSMIT_UI = QuoteLocators.MSG_RETRANSMIT_UI
internal const val EXTRA_HCHAT_SILENT_REPEAT = "hchat_silent_repeat"
internal const val MENU_REPEAT_ID = SingleMessageMenuLocator.HCHAT_REPEAT_MENU_ITEM_ID
internal const val MENU_REPEAT_TITLE = "复读[H]"
internal const val DEFAULT_VOICE_DURATION_MS = 1000
internal val RECYCLER_VIEW_CLASSES = arrayOf(
    "androidx.recyclerview.widget.RecyclerView",
    "android.support.v7.widget.RecyclerView"
)

internal class RepeatMenuIconDrawable(context: android.content.Context) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if ((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        ) {
            Color.WHITE
        } else {
            Color.rgb(51, 51, 51)
        }
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = paint.color
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val size = minOf(bounds.width(), bounds.height()).toFloat()
        if (size <= 0f) return
        val centerX = bounds.exactCenterX()
        val centerY = bounds.exactCenterY()
        paint.strokeWidth = maxOf(1.6f * density, size * 0.065f)
        canvas.drawCircle(centerX, centerY, size * 0.38f, paint)
        textPaint.textSize = size * 0.34f
        val metrics = textPaint.fontMetrics
        val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText("+1", centerX, baseline, textPaint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        textPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = (32f * density).toInt()

    override fun getIntrinsicHeight(): Int = (32f * density).toInt()
}
