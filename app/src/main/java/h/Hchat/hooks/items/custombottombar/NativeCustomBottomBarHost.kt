package h.Hchat.hooks.items.custombottombar

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import h.Hchat.utils.KavaReflector
import java.util.concurrent.atomic.AtomicBoolean

internal data class NativeCustomBottomBarConfig(
val modifyIcons: Boolean,
val modifyTitles: Boolean,
val hideTitles: Boolean,
val hideBar: Boolean,
val titles: List<String>,
val iconPaths: List<String>
)

internal class NativeCustomBottomBarHost(
activity: Activity,
private val bottomTab: ViewGroup,
val config: NativeCustomBottomBarConfig,
private val clearBottomBlur: (View) -> Unit,
private val restoreBottomBlur: (View) -> Unit,
private val logger: (String, Throwable?) -> Unit,
private val onRestored: () -> Unit
) : View.OnAttachStateChangeListener {
private val applied = AtomicBoolean(false)
private val originalVisibility = bottomTab.visibility
private val originalBackground = bottomTab.background
private val navigationAppearance = BottomBarNavigationAppearance(activity.window)
private var observedRoot = bottomTab.rootView
private val tabs = ArrayList<NativeTabState>(4)
private val hiddenChildren = ArrayList<NativeHiddenChild>()
private var preDrawObserver: ViewTreeObserver? = null
private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
    if (applied.get() && !enforce()) bottomTab.post(::restoreOnMain)
    true
}

fun install(): Boolean {
    check(Looper.myLooper() == Looper.getMainLooper())
    if (applied.get()) return true
    return runCatching {
        if (config.hideBar) {
            for (index in 0 until bottomTab.childCount) {
                val child = bottomTab.getChildAt(index)
                hiddenChildren += NativeHiddenChild(child, child.visibility)
            }
        } else if (config.modifyIcons || config.modifyTitles || config.hideTitles) {
            for (index in 0..3) {
                val tabRoot = findTaggedTab(bottomTab, index)
                    ?: error("未找到索引 $index 的底栏标签")
                val label = findTabLabel(tabRoot)
                if ((config.modifyTitles || config.hideTitles) && label == null) {
                    error("未找到索引 $index 的底栏标题")
                }
                val icon = findTabIcon(tabRoot)
                val bitmap = if (config.modifyIcons) {
                    CustomBottomBarIconStore.loadBitmap(config.iconPaths.getOrNull(index))
                } else {
                    null
                }
                tabs += NativeTabState(
                    root = tabRoot,
                    label = label,
                    icon = icon,
                    originalText = label?.text?.toString(),
                    originalLabelVisibility = label?.visibility,
                    originalIconVisibility = icon?.visibility,
                    bitmap = bitmap
                )
            }
        }
        bottomTab.addOnAttachStateChangeListener(this)
        observedRoot = bottomTab.rootView
        observePreDraw(observedRoot)
        applied.set(true)
        enforce()
        true
    }.getOrElse {
        logger("应用原生自定义底栏失败", it)
        restoreAfterFailedInstall()
        false
    }
}

fun isApplied(): Boolean = applied.get()

fun enforce(): Boolean {
    if (!applied.get()) return false
    if (config.hideBar) {
        bottomTab.background = null
        for (index in 0 until bottomTab.childCount) {
            val child = bottomTab.getChildAt(index)
            if (hiddenChildren.none { it.view === child }) {
                hiddenChildren += NativeHiddenChild(child, child.visibility)
            }
            if (child.visibility != View.GONE) child.visibility = View.GONE
        }
        clearBottomBlur(observedRoot)
        navigationAppearance.enforce()
        return true
    }
    if (tabs.any { !isDescendant(bottomTab, it.root) }) return false
    tabs.forEachIndexed { index, tab -> applyTab(index, tab) }
    return true
}

fun restore() {
    if (Looper.myLooper() == Looper.getMainLooper()) restoreOnMain() else bottomTab.post(::restoreOnMain)
}

override fun onViewAttachedToWindow(view: View) {
    val currentRoot = bottomTab.rootView
    if (currentRoot !== observedRoot) {
        if (config.hideBar) restoreBottomBlur(observedRoot)
        observedRoot = currentRoot
    }
    observePreDraw(observedRoot)
    enforce()
}

override fun onViewDetachedFromWindow(view: View) {
    removePreDrawObserver()
}

private fun observePreDraw(root: View) {
    val observer = root.viewTreeObserver
    if (preDrawObserver === observer) return
    removePreDrawObserver()
    if (observer.isAlive) {
        observer.addOnPreDrawListener(preDrawListener)
        preDrawObserver = observer
    }
}

private fun removePreDrawObserver() {
    preDrawObserver?.let { observer ->
        if (observer.isAlive) observer.removeOnPreDrawListener(preDrawListener)
    }
    preDrawObserver = null
}

private fun applyTab(index: Int, tab: NativeTabState) {
    tab.label?.let { label ->
        if (config.modifyTitles) {
            val title = config.titles.getOrElse(index) { CustomBottomBarSettings.DEFAULT_TITLES[index] }
            if (label.text?.toString() != title) label.text = title
        }
        if (config.hideTitles && label.visibility != View.GONE) {
            label.visibility = View.GONE
        }
    }

    val icon = tab.icon ?: return
    val bitmap = tab.bitmap ?: return
    val parent = icon.parent as? ViewGroup ?: return
    var customIcon = tab.customIcon
    if (customIcon == null || customIcon.parent !== parent) {
        (customIcon?.parent as? ViewGroup)?.removeView(customIcon)
        customIcon = ImageView(bottomTab.context).apply {
            tag = CUSTOM_ICON_TAG_PREFIX + index
            contentDescription = config.titles.getOrNull(index)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setImageDrawable(BitmapDrawable(resources, bitmap))
        }
        val iconIndex = parent.indexOfChild(icon).coerceAtLeast(0)
        val layoutParams = icon.layoutParams?.let(::copyLayoutParams) ?: ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        parent.addView(customIcon, (iconIndex + 1).coerceAtMost(parent.childCount), layoutParams)
        tab.customIcon = customIcon
    }
    syncCustomIconSlot(icon, customIcon)
    val hiddenVisibility = if (parent is RelativeLayout) View.INVISIBLE else View.GONE
    if (icon.visibility != hiddenVisibility) icon.visibility = hiddenVisibility
    if (customIcon.visibility != View.VISIBLE) customIcon.visibility = View.VISIBLE
}

private fun syncCustomIconSlot(icon: View, customIcon: ImageView) {
    val width = icon.width.coerceAtLeast(icon.measuredWidth)
    val height = icon.height.coerceAtLeast(icon.measuredHeight)
    if (width <= 0 || height <= 0) return
    val layoutParams = customIcon.layoutParams ?: return
    if (layoutParams.width == width && layoutParams.height == height) return
    layoutParams.width = width
    layoutParams.height = height
    customIcon.layoutParams = layoutParams
}

private fun restoreOnMain() {
    if (!applied.compareAndSet(true, false)) return
    bottomTab.removeOnAttachStateChangeListener(this)
    removePreDrawObserver()
    restoreState()
    onRestored()
}

private fun restoreAfterFailedInstall() {
    applied.set(false)
    bottomTab.removeOnAttachStateChangeListener(this)
    removePreDrawObserver()
    runCatching(::restoreState).onFailure { logger("原生自定义底栏失败后恢复失败", it) }
}

private fun restoreState() {
    tabs.forEach { tab ->
        tab.customIcon?.let { custom -> (custom.parent as? ViewGroup)?.removeView(custom) }
        tab.customIcon = null
        tab.label?.let { label ->
            tab.originalText?.let { label.text = it }
            tab.originalLabelVisibility?.let { label.visibility = it }
        }
        tab.icon?.let { icon -> tab.originalIconVisibility?.let { icon.visibility = it } }
        tab.bitmap?.takeUnless { it.isRecycled }?.recycle()
    }
    tabs.clear()
    if (config.hideBar) {
        hiddenChildren.forEach { child ->
            if (child.view.parent === bottomTab) child.view.visibility = child.visibility
        }
        hiddenChildren.clear()
        bottomTab.background = originalBackground
        bottomTab.visibility = originalVisibility
        restoreBottomBlur(observedRoot)
    }
    navigationAppearance.restore()
}

private fun findTaggedTab(view: View, index: Int): ViewGroup? {
    if (view !== bottomTab && view.tag == index && view is ViewGroup) return view
    if (view !is ViewGroup) return null
    for (childIndex in 0 until view.childCount) {
        findTaggedTab(view.getChildAt(childIndex), index)?.let { return it }
    }
    return null
}

private fun findTabIcon(view: View): View? {
    if (view.javaClass.name == TAB_ICON_VIEW_CLASS) return view
    if (view !is ViewGroup) return null
    for (index in 0 until view.childCount) {
        findTabIcon(view.getChildAt(index))?.let { return it }
    }
    return null
}

private fun findTabLabel(view: View): TextView? {
    val labels = ArrayList<TextView>()
    collectTextViews(view, labels)
    labels.firstOrNull { resourceEntryName(it) == TAB_LABEL_RESOURCE_NAME }?.let { return it }
    return labels.firstOrNull { label ->
        val value = label.text?.toString()?.trim().orEmpty()
        value.isNotEmpty() && value.length <= 12 && value.any(Char::isLetter)
    }
}

private fun collectTextViews(view: View, output: MutableList<TextView>) {
    if (view is TextView) output += view
    if (view !is ViewGroup) return
    for (index in 0 until view.childCount) collectTextViews(view.getChildAt(index), output)
}

private fun resourceEntryName(view: View): String? {
    if (view.id == View.NO_ID || view.id == 0) return null
    return runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
}

private fun isDescendant(parent: ViewGroup, child: View): Boolean {
    var current: Any? = child
    while (current is View) {
        if (current === parent) return true
        current = current.parent
    }
    return false
}

private fun copyLayoutParams(source: ViewGroup.LayoutParams): ViewGroup.LayoutParams {
    return when (source) {
        is RelativeLayout.LayoutParams -> RelativeLayout.LayoutParams(source)
        is FrameLayout.LayoutParams -> FrameLayout.LayoutParams(source)
        is LinearLayout.LayoutParams -> LinearLayout.LayoutParams(source)
        is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(source)
        else -> KavaReflector.newInstanceByArgs(source.javaClass, arrayOf<Any?>(source))
            as? ViewGroup.LayoutParams ?: ViewGroup.LayoutParams(source)
    }
}

internal data class NativeTabState(
    val root: ViewGroup,
    val label: TextView?,
    val icon: View?,
    val originalText: CharSequence?,
    val originalLabelVisibility: Int?,
    val originalIconVisibility: Int?,
    val bitmap: Bitmap?,
    var customIcon: ImageView? = null
)

internal data class NativeHiddenChild(
    val view: View,
    val visibility: Int
)

private companion object {
    const val TAB_ICON_VIEW_CLASS = "com.tencent.mm.ui.TabIconView"
    const val TAB_LABEL_RESOURCE_NAME = "icon_tv"
    const val CUSTOM_ICON_TAG_PREFIX = "Hchat.CustomBottomBar.Icon."
}
}
