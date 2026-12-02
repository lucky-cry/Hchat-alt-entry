package h.Hchat.hooks.items.custombottombar

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import h.Hchat.ui.miuix.EmbeddedComposeOwnerInstaller
import h.Hchat.ui.miuix.EmbeddedComposeRuntime
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

internal class CustomBottomBarHost(
private val activity: Activity,
private val bottomTab: ViewGroup,
private val parent: FrameLayout,
private val sourceView: View,
private val clickListener: View.OnClickListener,
private val getCurIdxMethod: Method,
private val getMainTabUnreadMethod: Method,
private val getContactTabUnreadMethod: Method,
private val getFriendTabUnreadMethod: Method,
private val getShowFriendPointMethod: Method,
private val getSettingsTabUnreadMethod: Method,
private val getSettingsPointMethod: Method,
initialConfig: CustomBottomBarConfig,
private val clearBottomBlur: (View) -> Unit,
private val restoreBottomBlur: (View) -> Unit,
private val logger: (String, Throwable?) -> Unit,
private val onRestored: () -> Unit
) : View.OnAttachStateChangeListener {
private val applied = AtomicBoolean(false)
private val originalChildren = ArrayList<OriginalChild>()
private val originalVisibility = bottomTab.visibility
private val originalBackground: Drawable? = bottomTab.background
private val originalLayoutParams = bottomTab.layoutParams
private val originalClipChildren = parent.clipChildren
private val originalClipToPadding = parent.clipToPadding
private val root = bottomTab.rootView
private val navigationAppearance = BottomBarNavigationAppearance(activity.window)
private val owner = BottomBarComposeOwner()
private val clickTargets = arrayOfNulls<ViewGroup>(4)
private val configState = mutableStateOf(initialConfig)
private val state = readInitialState()
private val touchState = FloatingBottomBarTouchState()
private val composeView = ComposeView(activity).apply {
    tag = touchState
    owner.install(this)
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
}
private val composeHost = object : FrameLayout(activity) {
    init {
        tag = CustomBottomBarFeature.FLOATING_BOTTOM_BAR_TAG
        owner.install(this)
        clipChildren = false
        clipToPadding = false
        addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM
            )
        )
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        owner.install(this)
        owner.install(composeView)
        owner.installComposition(composeView)
    }
}
private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
    if (applied.get()) {
        if (enforce()) {
            val now = SystemClock.uptimeMillis()
            if (now - lastStateSyncAt >= STATE_SYNC_FALLBACK_INTERVAL_MS) syncState()
        } else {
            bottomTab.post(::restoreOnMain)
        }
    }
    true
}
private var pendingSelectedIndex: Int? = null
private var pendingSelectedAt = 0L
private var lastStateSyncAt = 0L
private val pendingSelectionTimeout = Runnable {
    if (pendingSelectedIndex != null &&
        SystemClock.uptimeMillis() - pendingSelectedAt >= PENDING_SELECTION_TIMEOUT_MS
    ) {
        pendingSelectedIndex = null
        syncState()
    }
}

fun install(): Boolean {
    check(Looper.myLooper() == Looper.getMainLooper())
    if (applied.get()) return true
    return runCatching {
        for (index in 0 until bottomTab.childCount) {
            val child = bottomTab.getChildAt(index)
            originalChildren += OriginalChild(child, child.visibility)
        }
        for (index in clickTargets.indices) {
            val target = findTaggedTab(bottomTab, index)
                ?: error("未找到索引 $index 的微信原生底栏标签")
            if (findNativeTabIcon(target) == null) {
                error("索引 $index 的微信原生底栏标签缺少 TabIconView")
            }
            clickTargets[index] = target
        }
        if (clickTargets.distinct().size != clickTargets.size) {
            error("微信原生底栏标签索引重复")
        }
        owner.attach()
        composeView.setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                CustomBottomBarRoot(
                    activity = activity,
                    sourceView = sourceView,
                    state = state,
                    config = configState.value,
                    touchState = touchState,
                    onTabClicked = ::onTabClicked
                )
            }
        }
        bottomTab.background = null
        hideNativeTabChildren()
        parent.clipChildren = false
        parent.clipToPadding = false
        attachComposeHost()
        bottomTab.addOnAttachStateChangeListener(this)
        val observer = root.viewTreeObserver
        if (observer.isAlive) observer.addOnPreDrawListener(preDrawListener)
        applied.set(true)
        enforce()
        syncState()
        composeHost.postOnAnimation {
            if (applied.get()) syncState()
        }
        true
    }.getOrElse {
        logger("自定义底栏挂载失败", it)
        restoreAfterFailedInstall()
        false
    }
}

fun isApplied(): Boolean = applied.get()

fun updateConfig(config: CustomBottomBarConfig): Boolean {
    if (!applied.get() || !isHierarchyCurrent()) return false
    if (configState.value != config) configState.value = config
    enforce()
    syncState()
    return true
}

fun enforce(): Boolean {
    if (!applied.get() || !isHierarchyCurrent()) return false
    bottomTab.background = null
    hideNativeTabChildren()
    parent.clipChildren = false
    parent.clipToPadding = false
    val showOverlay = shouldShowOverlay()
    if (showOverlay) clearBottomBlur(root) else restoreBottomBlur(root)
    navigationAppearance.enforce()
    composeHost.visibility = if (showOverlay) View.VISIBLE else View.GONE
    if (composeHost.parent !== parent && parent.isAttachedToWindow) {
        attachComposeHost()
    }
    return true
}

fun syncState(selectedIndexHint: Int? = null) {
    if (!applied.get()) return
    lastStateSyncAt = SystemClock.uptimeMillis()
    val selectedIndex = selectedIndexHint
        ?: (KavaReflector.invoke(getCurIdxMethod, bottomTab) as? Int)
    val mainUnread = KavaReflector.invoke(getMainTabUnreadMethod, bottomTab) as? Int
    val contactUnread = KavaReflector.invoke(getContactTabUnreadMethod, bottomTab) as? Int
    val discoveryUnread = KavaReflector.invoke(getFriendTabUnreadMethod, bottomTab) as? Int
    val showDiscoveryDot = KavaReflector.invoke(getShowFriendPointMethod, bottomTab) as? Boolean
    val settingsUnread = KavaReflector.invoke(getSettingsTabUnreadMethod, bottomTab) as? Int
    val showSettingsDot = KavaReflector.invoke(getSettingsPointMethod, bottomTab) as? Boolean
    if (selectedIndex != null && selectedIndex in clickTargets.indices) {
        val pending = pendingSelectedIndex
        val pendingAge = SystemClock.uptimeMillis() - pendingSelectedAt
        val effectiveIndex = when {
            pending == null -> selectedIndex
            selectedIndex == pending -> {
                pendingSelectedIndex = null
                selectedIndex
            }
            pendingAge < PENDING_SELECTION_TIMEOUT_MS -> pending
            else -> {
                pendingSelectedIndex = null
                selectedIndex
            }
        }
        if (state.selectedIndex != effectiveIndex) state.selectedIndex = effectiveIndex
    }
    if (mainUnread != null && state.mainUnread != mainUnread) state.mainUnread = mainUnread
    if (contactUnread != null && state.contactUnread != contactUnread) {
        state.contactUnread = contactUnread
    }
    if (discoveryUnread != null && state.discoveryUnread != discoveryUnread) {
        state.discoveryUnread = discoveryUnread
    }
    if (showDiscoveryDot != null && state.showDiscoveryDot != showDiscoveryDot) {
        state.showDiscoveryDot = showDiscoveryDot
    }
    if (settingsUnread != null && state.settingsUnread != settingsUnread) {
        state.settingsUnread = settingsUnread
    }
    if (showSettingsDot != null && state.showSettingsDot != showSettingsDot) {
        state.showSettingsDot = showSettingsDot
    }
}

fun restore() {
    if (Looper.myLooper() == Looper.getMainLooper()) restoreOnMain() else bottomTab.post(::restoreOnMain)
}

override fun onViewAttachedToWindow(view: View) {
    if (!isHierarchyCurrent()) {
        bottomTab.post(::restoreOnMain)
        return
    }
    val observer = bottomTab.rootView.viewTreeObserver
    if (observer.isAlive) observer.addOnPreDrawListener(preDrawListener)
    enforce()
    syncState()
    bottomTab.postOnAnimation {
        if (applied.get()) syncState()
    }
}

override fun onViewDetachedFromWindow(view: View) {
    val observer = root.viewTreeObserver
    if (observer.isAlive) observer.removeOnPreDrawListener(preDrawListener)
    composeHost.visibility = View.GONE
    restoreBottomBlur(root)
}

private fun attachComposeHost() {
    if (composeHost.parent === parent) return
    (composeHost.parent as? ViewGroup)?.removeView(composeHost)
    parent.addView(
        composeHost,
        FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM
        )
    )
}

private fun hideNativeTabChildren() {
    for (index in 0 until bottomTab.childCount) {
        val child = bottomTab.getChildAt(index)
        if (originalChildren.none { it.view === child }) {
            originalChildren += OriginalChild(child, child.visibility)
        }
        if (child.visibility != View.GONE) child.visibility = View.GONE
    }
}

private fun isHierarchyCurrent(): Boolean {
    return bottomTab.parent === parent &&
        bottomTab.rootView === root &&
        parent.rootView === root &&
        sourceView.rootView === root &&
        clickTargets.filterNotNull().all { isDescendant(bottomTab, it) }
}

private fun shouldShowOverlay(): Boolean {
    return bottomTab.isAttachedToWindow &&
        bottomTab.windowVisibility == View.VISIBLE &&
        bottomTab.isShown
}

private fun onTabClicked(index: Int) {
    if (!applied.get() || index !in clickTargets.indices) return
    val target = clickTargets[index] ?: return
    val previousIndex = state.selectedIndex
    val config = configState.value
    performBottomBarHaptic(
        composeHost,
        config.vibrationEnabled,
        config.vibrationStrength
    )
    pendingSelectedIndex = index
    pendingSelectedAt = SystemClock.uptimeMillis()
    composeHost.removeCallbacks(pendingSelectionTimeout)
    composeHost.postDelayed(pendingSelectionTimeout, PENDING_SELECTION_TIMEOUT_MS)
    state.selectedIndex = index
    runCatching {
        clickListener.onClick(target)
    }
        .onFailure {
            pendingSelectedIndex = null
            composeHost.removeCallbacks(pendingSelectionTimeout)
            state.selectedIndex = previousIndex
            logger("调用微信原生底栏点击失败: index=$index", it)
        }
    composeView.post {
        syncState()
    }
}

private fun readInitialState(): CustomBottomBarUiState {
    return CustomBottomBarUiState(
        selectedIndex = (KavaReflector.invoke(getCurIdxMethod, bottomTab) as? Int)
            ?.coerceIn(0, 3) ?: 0,
        mainUnread = (KavaReflector.invoke(getMainTabUnreadMethod, bottomTab) as? Int) ?: 0,
        contactUnread = (KavaReflector.invoke(getContactTabUnreadMethod, bottomTab) as? Int) ?: 0,
        discoveryUnread = (KavaReflector.invoke(getFriendTabUnreadMethod, bottomTab) as? Int) ?: 0,
        showDiscoveryDot = (KavaReflector.invoke(getShowFriendPointMethod, bottomTab) as? Boolean)
            ?: false,
        settingsUnread = (KavaReflector.invoke(getSettingsTabUnreadMethod, bottomTab) as? Int) ?: 0,
        showSettingsDot = (KavaReflector.invoke(getSettingsPointMethod, bottomTab) as? Boolean)
            ?: false
    )
}

private fun restoreOnMain() {
    if (!applied.compareAndSet(true, false)) return
    bottomTab.removeOnAttachStateChangeListener(this)
    val observer = root.viewTreeObserver
    if (observer.isAlive) observer.removeOnPreDrawListener(preDrawListener)
    restoreHierarchy()
    onRestored()
}

private fun restoreAfterFailedInstall() {
    applied.set(false)
    bottomTab.removeOnAttachStateChangeListener(this)
    val observer = root.viewTreeObserver
    if (observer.isAlive) observer.removeOnPreDrawListener(preDrawListener)
    runCatching { restoreHierarchy() }
        .onFailure { logger("自定义底栏挂载失败后恢复原底栏失败", it) }
}

private fun restoreHierarchy() {
    composeHost.removeCallbacks(pendingSelectionTimeout)
    pendingSelectedIndex = null
    runCatching { composeView.disposeComposition() }
    runCatching { (composeHost.parent as? ViewGroup)?.removeView(composeHost) }
        .onFailure { logger("移除悬浮底栏宿主失败", it) }
    runCatching { (composeView.parent as? ViewGroup)?.removeView(composeView) }
        .onFailure { logger("移除悬浮底栏 ComposeView 失败", it) }
    runCatching { owner.clear(composeView) }
        .onFailure { logger("清理悬浮底栏 ComposeView Owner 失败", it) }
    runCatching { owner.clear(composeHost) }
        .onFailure { logger("清理悬浮底栏宿主 Owner 失败", it) }
    runCatching { owner.destroy() }
        .onFailure { logger("销毁悬浮底栏 Compose Owner 失败", it) }

    originalChildren.forEach { child ->
        if (child.view.parent === bottomTab) child.view.visibility = child.visibility
    }
    bottomTab.background = originalBackground
    bottomTab.layoutParams = originalLayoutParams
    bottomTab.visibility = originalVisibility
    parent.clipChildren = originalClipChildren
    parent.clipToPadding = originalClipToPadding
    clickTargets.fill(null)
    restoreBottomBlur(root)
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

private fun findNativeTabIcon(view: View): View? {
    if (view.javaClass.name == NATIVE_TAB_ICON_VIEW_CLASS) return view
    if (view !is ViewGroup) return null
    for (index in 0 until view.childCount) {
        findNativeTabIcon(view.getChildAt(index))?.let { return it }
    }
    return null
}

private fun isDescendant(parent: ViewGroup, child: View): Boolean {
    var current: Any? = child
    while (current is View) {
        if (current === parent) return true
        current = current.parent
    }
    return false
}

internal data class OriginalChild(
    val view: View,
    val visibility: Int
)

private companion object {
    const val NATIVE_TAB_ICON_VIEW_CLASS = "com.tencent.mm.ui.TabIconView"
    const val STATE_SYNC_FALLBACK_INTERVAL_MS = 500L
    const val PENDING_SELECTION_TIMEOUT_MS = 1_200L
}
}

internal class BottomBarNavigationAppearance(private val window: Window) {
private val originalSystemUiVisibility = window.decorView.systemUiVisibility
private val originalNavigationBarColor = window.navigationBarColor
private val originalDrawsSystemBarBackgrounds =
    (window.attributes.flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS) != 0
private val originalContrastEnforced = if (Build.VERSION.SDK_INT >= 29) {
    window.isNavigationBarContrastEnforced
} else {
    false
}
private var applied = false

fun enforce() {
    val decor = window.decorView
    val layoutFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    if ((decor.systemUiVisibility and layoutFlags) != layoutFlags) {
        decor.systemUiVisibility = decor.systemUiVisibility or layoutFlags
    }
    if (!originalDrawsSystemBarBackgrounds) {
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    }
    if (window.navigationBarColor != Color.TRANSPARENT) {
        window.navigationBarColor = Color.TRANSPARENT
    }
    if (Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced) {
        window.isNavigationBarContrastEnforced = false
    }
    applied = true
}

fun restore() {
    if (!applied) return
    window.decorView.systemUiVisibility = originalSystemUiVisibility
    window.navigationBarColor = originalNavigationBarColor
    if (!originalDrawsSystemBarBackgrounds) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    }
    if (Build.VERSION.SDK_INT >= 29) {
        window.isNavigationBarContrastEnforced = originalContrastEnforced
    }
    applied = false
}
}

internal class BottomBarComposeOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner,
NavigationEventDispatcherOwner {
private val lifecycleRegistry = LifecycleRegistry(this)
private val savedStateRegistryController = SavedStateRegistryController.create(this)
private val store = ViewModelStore()
private val navigationDispatcher = NavigationEventDispatcher()
private val composeRuntime = lazy(LazyThreadSafetyMode.NONE) {
    EmbeddedComposeRuntime(lifecycleRegistry)
}
private var restored = false

override val lifecycle: Lifecycle
    get() = lifecycleRegistry

override val savedStateRegistry: SavedStateRegistry
    get() = savedStateRegistryController.savedStateRegistry

override val viewModelStore: ViewModelStore
    get() = store

override val navigationEventDispatcher: NavigationEventDispatcher
    get() = navigationDispatcher

fun install(view: View) {
    EmbeddedComposeOwnerInstaller.install(view, this, this, this, this)
}

fun clear(view: View) {
    EmbeddedComposeOwnerInstaller.clear(view)
}

fun installComposition(view: ComposeView) {
    composeRuntime.value.install(view)
}

fun attach() {
    if (!restored) {
        savedStateRegistryController.performRestore(Bundle.EMPTY)
        restored = true
    }
    lifecycleRegistry.currentState = Lifecycle.State.CREATED
    lifecycleRegistry.currentState = Lifecycle.State.STARTED
    lifecycleRegistry.currentState = Lifecycle.State.RESUMED
}

fun destroy() {
    if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
    }
    if (composeRuntime.isInitialized()) composeRuntime.value.destroy()
    navigationDispatcher.dispose()
    store.clear()
}
}
