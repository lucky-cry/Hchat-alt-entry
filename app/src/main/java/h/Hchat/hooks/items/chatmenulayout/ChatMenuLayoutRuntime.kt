package h.Hchat.hooks.items.chatmenulayout

import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog

/** 聊天长按菜单布局：重排行列、限制可见行数并整体缩放。 */
internal class ChatMenuLayoutRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val prefs = ChatMenuLayoutSettings.preferences(context.hostContext())
    @Volatile private var installed = false
    private val appliedRoots = java.util.WeakHashMap<View, Boolean>()

    fun install(): Boolean {
        if (installed) return true
        var count = 0
        runCatching {
            val clazz = Class.forName("android.widget.PopupWindow")
            clazz.declaredMethods.filter {
                it.name == "showAtLocation" || it.name == "showAsDropDown"
            }.forEach { method ->
                runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            if (!ChatMenuLayoutSettings.isEnabled(prefs)) return
                            val popup = param.thisObject as? PopupWindow ?: return
                            val content = popup.contentView ?: return
                            content.postDelayed({
                                runCatching {
                                    if (isChatMenu(content)) applyLayout(popup, content)
                                }.onFailure { logger("应用菜单布局失败", it) }
                            }, 60L)
                        }
                    })
                    count++
                }
            }
        }.onFailure { logger("PopupWindow Hook 安装失败", it) }
        installed = count > 0
        HLog.d("[Hchat:ChatMenuLayout] PopupWindow Hook: " + count)
        return installed
    }

    private fun isChatMenu(root: View): Boolean {
        var matches = 0
        walk(root) { view ->
            if (view is TextView) {
                val text = view.text?.toString()?.trim().orEmpty()
                if (text in MENU_LABELS) matches++
            }
        }
        return matches >= 2
    }

    private fun applyLayout(popup: PopupWindow, root: View) {
        synchronized(appliedRoots) {
            if (appliedRoots.containsKey(root)) return
        }
        val itemRoots = ArrayList<View>()
        walk(root) { view -> if (isItemRoot(view)) itemRoots.add(view) }
        if (itemRoots.size < 2) return
        val items = itemRoots.mapNotNull { it.parent as? View }.distinct()
        val rowViews = items.mapNotNull { it.parent as? ViewGroup }.distinct()
        if (items.isEmpty() || rowViews.isEmpty()) return
        val container = rowViews.first().parent as? ViewGroup ?: return
        if (container.tag == CONTAINER_TAG) return
        synchronized(appliedRoots) { appliedRoots[root] = true }

        val columns = ChatMenuLayoutSettings.columns(prefs)
        val rows = ChatMenuLayoutSettings.rows(prefs)
        val scale = ChatMenuLayoutSettings.scale(prefs)
        val density = root.resources.displayMetrics.density
        val itemHeight = items.first().height.takeIf { it > 0 } ?: (96 * density).toInt()
        val dividerSource = rowViews.first().parent?.let { parent ->
            (parent as? ViewGroup)?.children()?.firstOrNull { it !is LinearLayout } as? View
        }
        val dividerHeight = dividerSource?.height?.takeIf { it > 0 } ?: 1

        for (item in items) (item.parent as? ViewGroup)?.removeView(item)
        container.removeAllViews()

        val columnCount = columns.coerceAtLeast(1)
        val finalRows = LinearLayout(root.context).apply {
            orientation = LinearLayout.VERTICAL
            tag = CONTAINER_TAG
        }
        var index = 0
        var rowIndex = 0
        while (index < items.size) {
            if (rowIndex > 0) finalRows.addView(makeDivider(root, dividerSource, dividerHeight))
            val rowView = LinearLayout(root.context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            for (column in 0 until columnCount) {
                if (index >= items.size) break
                rowView.addView(
                    items[index++],
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            finalRows.addView(rowView)
            rowIndex++
        }

        val totalRows = (items.size + columnCount - 1) / columnCount
        val visibleRows = rows.coerceAtLeast(1)
        if (totalRows > visibleRows) {
            val maxHeight = (visibleRows * itemHeight + (visibleRows - 1) * dividerHeight + 4 * density).toInt()
            container.addView(
                ScrollView(root.context).apply {
                    isVerticalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                    addView(
                        finalRows,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight)
                }
            )
        } else {
            container.addView(
                finalRows,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val factor = scale / 100f
        root.pivotX = root.width / 2f
        root.pivotY = 0f
        root.scaleX = factor
        root.scaleY = factor
        popup.update()
        HLog.d(
            "[Hchat:ChatMenuLayout] applied items=" + items.size +
                " columns=" + columns + " rows=" + rows + " scale=" + scale
        )
    }

    private fun makeDivider(root: View, source: View?, height: Int): View {
        return View(root.context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
            background = source?.background
            if (background == null) setBackgroundColor(Color.argb(40, 128, 128, 128))
        }
    }

    private fun isItemRoot(view: View): Boolean {
        if (view !is LinearLayout || view.childCount < 2) return false
        var hasIcon = false
        var hasLabel = false
        for (index in 0 until view.childCount) {
            val child = view.getChildAt(index)
            if (child is android.widget.ImageView) hasIcon = true
            if (child is TextView && child.text?.toString()?.trim() in MENU_LABELS) hasLabel = true
        }
        return hasIcon && hasLabel
    }

    private fun walk(view: View, visitor: (View) -> Unit) {
        visitor(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) walk(view.getChildAt(index), visitor)
        }
    }

    private fun ViewGroup.children(): List<View> = (0 until childCount).map { getChildAt(it) }

    companion object {
        private const val CONTAINER_TAG = "HchatChatMenuLayoutRows"
        private val MENU_LABELS = setOf(
            "复制", "收藏", "删除", "转发", "多选", "引用", "提醒", "翻译", "搜一搜",
            "转发[H]", "保存[H]", "听筒播放", "背景播放", "转文字", "连续朗读", "预览语音[H]"
        )
    }
}
