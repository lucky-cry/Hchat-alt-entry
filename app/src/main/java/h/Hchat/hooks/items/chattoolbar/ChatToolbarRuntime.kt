package h.Hchat.hooks.items.chattoolbar

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.TextView
import android.widget.Toast
import h.Hchat.dexkit.locators.ChatToolbarLocators
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 聊天工具栏运行时。
 *
 * 注入方式：Hook 微信 ChatFooter 的构造/挂载生命周期，在 footer 输入区容器顶部插入一条自绘
 * 工具条；工具来源是当前 footer 中 AppPanel 的 MMFlipper -> GridView 分页，点击时把事件转给
 * GridView 自己保存的 OnItemClickListener，因此行为与用户点微信 “+” 面板一致。
 *
 * 约束：
 * - 不直接调用 DexKit，类名/字段全部用 KavaReflector 反射定位；
 * - 所有 View 操作都切主线程，任何异常只写 HLog，不得影响微信；
 * - footer / 注入视图之间只用弱引用，功能关闭立即移除已注入工具条。
 */
class ChatToolbarRuntime(
    private val context: FeatureContext
) {
    private val hostContext: Context = context.hostContext()
    private val classLoader: ClassLoader = context.hostClassLoader()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** footer -> 注入状态。key 弱引用 footer，避免切聊天后泄漏。 */
    private val bindings = Collections.synchronizedMap(WeakHashMap<View, FooterBinding>())

    /** 曾见过的 footer（即使当时功能关闭也记录），设置开启后可立即补注入。 */
    private val knownFooters = Collections.synchronizedMap(WeakHashMap<View, Boolean>())

    private var messageListRef: WeakReference<View>? = null
    private var messageListBasePadding = -1
    private var loggedMessageListMissing = false

    @Volatile private var hooksInstalled = false

    @Volatile private var destroyed = false

    init {
        synchronized(liveRuntimes) { liveRuntimes[this] = true }
    }

    /** 幂等安装：功能未开启时返回 true（等设置开启后再装），Hook 安装失败才返回 false 交给调度器重试。 */
    @Synchronized
    fun install(): Boolean {
        if (destroyed) return true
        if (!isFeatureEnabled()) {
            logDebug("install: 功能未开启，暂不 Hook；设置开启后由 notifySettingsChanged 安装")
            return true
        }
        return ensureHooksInstalled()
    }

    fun destroy() {
        destroyed = true
        synchronized(liveRuntimes) { liveRuntimes.remove(this) }
        runOnMain {
            val snapshot = synchronized(bindings) {
                bindings.values.toList().also { bindings.clear() }
            }
            synchronized(knownFooters) { knownFooters.clear() }
            snapshot.forEach(::removeToolbarView)
        }
        logDebug("destroy: 运行时已清理")
    }

    // ---------------------------------------------------------------------
    // Hook 安装
    // ---------------------------------------------------------------------

    @Synchronized
    private fun ensureHooksInstalled(): Boolean {
        if (hooksInstalled) return true
        val footerClass = KavaReflector.loadClass(CHAT_FOOTER_CLASS, classLoader)
        if (footerClass == null) {
            logError("安装失败: footer 类未找到 " + CHAT_FOOTER_CLASS, null)
            return false
        }
        val constructorHooks = installConstructorHooks(footerClass)
        if (constructorHooks <= 0) {
            logError("安装失败: footer 构造器未找到 class=" + footerClass.name, null)
            return false
        }
        val attachedHook = installLifecycleHook(footerClass, "onAttachedToWindow", 0) { footer ->
            onFooterReady(footer, "attached")
        }
        val detachHook = installLifecycleHook(footerClass, "onDetachedFromWindow", 0) { footer ->
            onFooterDetached(footer)
        }
        val measureHook = installLifecycleHook(footerClass, "onMeasure", 2) { footer ->
            onFooterMeasured(footer)
        }
        val windowVisibilityHook = installLifecycleHook(footerClass, "onWindowVisibilityChanged", 1) { footer ->
            onFooterWindowVisibilityChanged(footer)
        }
        val chattingHook = installChattingResumeHook()
        val launcherHook = installLauncherResumeHook()
        val startChattingHook = installStartChattingHook()
        hooksInstalled = true
        logDebug(
            "安装完成: constructors=" + constructorHooks +
                " attached=" + attachedHook +
                " detached=" + detachHook +
                " measure=" + measureHook +
                " chatting=" + chattingHook +
                " launcher=" + launcherHook +
                " startChatting=" + startChattingHook
        )
        val current = WeChatApis.currentActivity()?.currentActivity() as? Activity
        if (current != null) {
            mainHandler.postDelayed({ bindFooterInDecor(current, "install-scan") }, 400L)
        }
        return true
    }

    /** 所有聊天入口都会走 LauncherUI.startChatting，进入后延迟绑定 footer。 */
    private fun installStartChattingHook(): Boolean {
        val launcherClass = runCatching { KavaReflector.loadClass(LAUNCHER_UI_CLASS, classLoader) }.getOrNull() ?: return false
        var method: java.lang.reflect.Method? = null
        var current: Class<*>? = launcherClass
        while (current != null && current != Any::class.java && method == null) {
            method = current.declaredMethods.firstOrNull { candidate ->
                candidate.name == "startChatting" &&
                    candidate.parameterTypes.size == 3 &&
                    candidate.parameterTypes[0] == java.lang.String::class.java
            }
            current = current.superclass
        }
        val target = method ?: run {
            logDebug("startChatting 未找到")
            return false
        }
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(target) ?: target, object : HookCallback {
                override fun after(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    mainHandler.postDelayed({ bindFooterInDecor(activity, "start-chatting") }, 250L)
                }
            })
            true
        }.getOrElse {
            logError("startChatting Hook 失败", it)
            false
        }
    }

    /** 微信首页 onResume：聊天页仍在时补绑工具条（从相册等返回），真正回首页时才移除。 */
    private fun installLauncherResumeHook(): Boolean {
        val launcherClass = runCatching { KavaReflector.loadClass(LAUNCHER_UI_CLASS, classLoader) }.getOrNull() ?: return false
        val method = findMethodInHierarchy(launcherClass, "onResume") ?: return false
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : HookCallback {
                override fun after(param: HookParam) {
                    if (destroyed) return
                    val activity = param.thisObject as? Activity
                    mainHandler.postDelayed({
                        if (destroyed) return@postDelayed
                        if (activity == null) {
                            removeAllToolbars()
                        } else {
                            bindFooterInDecor(activity, "launcher-resume")
                        }
                    }, 200L)
                }
            })
            true
        }.getOrElse {
            logError("首页 onResume Hook 失败", it)
            false
        }
    }

    /** 聊天页 onResume 时补绑 footer：覆盖微信预加载导致构造 Hook 错过的情况。 */
    private fun installChattingResumeHook(): Boolean {
        val chattingClass = runCatching { KavaReflector.loadClass(CHATTING_UI_CLASS, classLoader) }.getOrNull()
        if (chattingClass == null) {
            logDebug("聊天页类未找到: " + CHATTING_UI_CLASS)
            return false
        }
        val method = findMethodInHierarchy(chattingClass, "onResume") ?: run {
            logDebug("聊天页 onResume 未找到")
            return false
        }
        return runCatching {
            HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : HookCallback {
                override fun after(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    mainHandler.postDelayed({ bindFooterInDecor(activity, "chatting-resume") }, 120L)
                }
            })
            true
        }.getOrElse {
            logError("聊天页 onResume Hook 失败", it)
            false
        }
    }

    private fun findMethodInHierarchy(clazz: Class<*>, name: String): java.lang.reflect.Method? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            current.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }?.let { return it }
            current = current.superclass
        }
        return null
    }

    private fun bindFooterInDecor(activity: Activity, reason: String) {
        if (destroyed) return
        if (!isFeatureEnabled()) {
            removeAllToolbars()
            return
        }
        val decor = activity.window?.decorView
        val footer = decor?.let { findFirstView(it) { view -> view.javaClass.name == CHAT_FOOTER_CLASS } }
        if (footer == null || !footer.isShown) {
            // 聊天页不可见（回首页）时移除，避免残留。
            removeAllToolbars()
            logDebug("footer 不可见，移除工具条: reason=" + reason)
            return
        }
        bindFooter(footer, reason)
    }

    private fun installConstructorHooks(footerClass: Class<*>): Int {
        val constructors = runCatching {
            KavaReflector.declaredConstructors(footerClass)
                .filter { it.declaringClass == footerClass }
        }.getOrElse {
            logError("安装失败: 读取 footer 构造器异常: " + (it.message ?: ""), it)
            return 0
        }
        var installed = 0
        val callback = object : HookCallback {
            override fun after(param: HookParam) {
                safe("footer-constructor", "构造器回调异常") {
                    val footer = param.thisObject as? View ?: return@safe
                    onFooterReady(footer, "constructor")
                }
            }
        }
        for (constructor in constructors) {
            val handle = runCatching { HookRegistry.get().hook(constructor, callback) }.getOrNull()
            if (handle != null) installed++
        }
        return installed
    }

    /** 按方法名 + 参数个数在 footer 类上找 framework override（onMeasure 等不会被混淆）。 */
    private fun installLifecycleHook(
        footerClass: Class<*>,
        methodName: String,
        paramCount: Int,
        onAfter: (View) -> Unit
    ): Boolean {
        val method = runCatching {
            KavaReflector.declaredMethods(footerClass).firstOrNull { candidate ->
                candidate.name == methodName &&
                    candidate.returnType == Void.TYPE &&
                    candidate.parameterTypes.size == paramCount
            }
        }.getOrNull()
        if (method == null) {
            logError("安装失败: footer 生命周期方法未找到 " + methodName + "/" + paramCount, null)
            return false
        }
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    safe("footer-" + methodName, methodName + " 回调异常") {
                        val footer = param.thisObject as? View ?: return@safe
                        onAfter(footer)
                    }
                }
            })
            true
        }.getOrElse {
            logError("安装失败: " + methodName + " Hook 异常: " + (it.message ?: ""), it)
            false
        }
    }

    // ---------------------------------------------------------------------
    // footer 生命周期
    // ---------------------------------------------------------------------

    private fun onFooterReady(footer: View, stage: String) {
        synchronized(knownFooters) { knownFooters[footer] = true }
        if (destroyed) return
        if (!isFeatureEnabled()) {
            logDebug("功能未开启，跳过注入 stage=" + stage)
            return
        }
        runOnMain {
            if (destroyed || !isFeatureEnabled()) return@runOnMain
            bindFooter(footer, stage)
        }
    }

    /** 聊天页窗口不可见（极速返回首页）时立刻隐藏工具条，避免首页闪现。 */
    private fun onFooterWindowVisibilityChanged(footer: View) {
        runOnMain {
            val binding = synchronized(bindings) { bindings[footer] } ?: return@runOnMain
            val toolbar = binding.toolbar ?: return@runOnMain
            if (footer.windowVisibility != View.VISIBLE) {
                toolbar.visibility = View.GONE
                logDebug("工具条隐藏: 窗口不可见")
            }
        }
    }

    private fun onFooterMeasured(footer: View) {
        if (destroyed || !isFeatureEnabled()) return
        val binding = synchronized(bindings) { bindings[footer] } ?: return
        if (binding.nativeToolCount > 0) return
        val now = SystemClock.uptimeMillis()
        if (now - binding.lastMeasureRefreshAt < MEASURE_REFRESH_INTERVAL_MS) return
        binding.lastMeasureRefreshAt = now
        runOnMain {
            if (!destroyed && isFeatureEnabled() && isCurrentBinding(footer, binding)) {
                refreshBinding(binding, "footer-measure")
            }
        }
    }

    private fun onFooterDetached(footer: View) {
        if (destroyed) return
        runOnMain {
            val binding = synchronized(bindings) { bindings.remove(footer) }
            synchronized(knownFooters) { knownFooters.remove(footer) }
            if (binding != null) removeToolbarView(binding)
            logDebug("footer 移除: 清理已注入工具条")
        }
    }

    private fun bindFooter(footer: View, reason: String) {
        if (destroyed || !isFeatureEnabled()) return
        val binding = synchronized(bindings) {
            bindings[footer] ?: FooterBinding(WeakReference(footer)).also { bindings[footer] = it }
        }
        ensureToolbarInjected(binding)
        refreshBinding(binding, reason)
        scheduleDelayedRefreshes(binding)
    }

    private fun isCurrentBinding(footer: View, binding: FooterBinding): Boolean =
        synchronized(bindings) { bindings[footer] === binding }

    private fun scheduleDelayedRefreshes(binding: FooterBinding) {
        if (binding.delayedRefreshScheduled) return
        binding.delayedRefreshScheduled = true
        for (delay in DELAYED_REFRESH_DELAYS_MS) {
            mainHandler.postDelayed({
                val footer = binding.footer.get() ?: return@postDelayed
                if (destroyed || !isFeatureEnabled()) return@postDelayed
                if (binding.nativeToolCount > 0) return@postDelayed
                if (!isCurrentBinding(footer, binding)) return@postDelayed
                refreshBinding(binding, "delayed-" + delay)
            }, delay)
        }
    }

    // ---------------------------------------------------------------------
    // 工具条注入与刷新
    // ---------------------------------------------------------------------

    private fun ensureToolbarInjected(binding: FooterBinding): Boolean {
        val footer = binding.footer.get() ?: return false
        val existing = binding.toolbar
        if (existing != null && existing.parent != null) return true
        val container = findInputContainer(footer)
        if (container == null) {
            if (!binding.loggedNoContainer) {
                binding.loggedNoContainer = true
                logError("注入失败: 输入区容器未找到 footer=" + footer.javaClass.name, null)
            }
            return false
        }
        val stale = container.findViewWithTag<View>(TOOLBAR_VIEW_TAG)
        if (stale != null) {
            (stale.parent as? ViewGroup)?.removeView(stale)
        }
        val toolbar = createToolbar(footer.context)
        // 插进输入容器占真实高度：输入区被抬高，消息列表不会被工具条遮挡。
        val host = container
        val toolbarHeight = dp(footer.context, TOOLBAR_HEIGHT_DP)
        val params = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            toolbarHeight
        )
        val added = runCatching { container.addView(toolbar, 0, params) }.isSuccess
        if (!added) {
            logError("注入失败: 工具条添加异常 host=" + host.javaClass.simpleName, null)
            return false
        }
        binding.overlayHost = WeakReference(host)
        binding.fallbackOverlay = true
        binding.toolbar = toolbar
        updateFallbackOffset(binding)
        host.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (binding.fallbackOverlay) updateFallbackOffset(binding)
        }
        binding.container = WeakReference(container)
        binding.loggedNoContainer = false
        logDebug(
            "注入工具条: footer=" + footer.javaClass.simpleName +
                " container=" + container.javaClass.simpleName +
                " index=0 height=" + TOOLBAR_HEIGHT_DP + "dp"
        )
        toolbar.requestLayout()
        var layoutParent: View? = container
        var layoutDepth = 0
        while (layoutParent != null && layoutDepth < 8) {
            layoutParent.requestLayout()
            layoutParent = layoutParent.parent as? View
            layoutDepth++
        }
        mainHandler.postDelayed({
            var parent: View? = container
            var depth = 0
            while (parent != null && depth < 8) {
                parent.requestLayout()
                parent = parent.parent as? View
                depth++
            }
        }, 200L)
        dumpContainerChain(footer, container)
        logToolbarGeometry(binding)
        ensureVisibleFallback(binding)
        return true
    }

    private fun refreshBinding(binding: FooterBinding, reason: String) {
        if (destroyed) return
        val footer = binding.footer.get() ?: return
        if (!isFeatureEnabled()) {
            removeToolbarView(binding)
            return
        }
        if (binding.toolbar == null || binding.toolbar?.parent == null) {
            if (!ensureToolbarInjected(binding)) return
        }
        val toolbar = binding.toolbar ?: return
        val displayMode = runCatching { ChatToolbarSettings.displayMode(hostContext) }
            .getOrDefault(ChatToolbarDisplayMode.ICON_AND_TEXT)
        val visibleTools = runCatching { ChatToolbarSettings.visibleTools(hostContext) }
            .getOrDefault(emptyList())
        val targets = scanPanelToolTargets(binding, footer)
        binding.nativeToolCount = targets.size
        val items = ArrayList<Pair<ChatToolbarTool, NativeToolTarget?>>()
        for (tool in visibleTools) {
            when (tool.id) {
                ChatToolbarTools.QUICK_REPLY -> items.add(tool to null)
                ChatToolbarTools.SYSTEM_CAMERA -> targets[ALBUM_TOOL_ID]?.let { items.add(tool to it) }
                else -> targets[tool.id]?.let { items.add(tool to it) }
            }
        }
        renderToolbarItems(binding, items, displayMode)
        ensureMessageListPadding(footer)
        if (items.isEmpty()) {
            // 原生面板网格还没生成时，先用配置的工具占位，避免聊天工具栏长时间不出现。
            val placeholder = if (binding.gridForceScheduled) {
                visibleTools.map { tool -> tool to null }
            } else {
                emptyList()
            }
            if (placeholder.isNotEmpty()) {
                renderToolbarItems(binding, placeholder, displayMode)
                toolbar.visibility = View.VISIBLE
                logDebug("工具条占位: reason=" + reason + " count=" + placeholder.size)
            } else {
                toolbar.visibility = View.GONE
                logDebug(
                    "工具条隐藏: reason=" + reason +
                        " visible=" + visibleTools.joinToString(",") { it.id } +
                        " native=" + targets.keys.joinToString(",")
                )
            }
        } else {
            toolbar.visibility = View.VISIBLE
            logDebug(
                "工具条刷新: reason=" + reason +
                    " mode=" + displayMode.value +
                    " native=" + targets.keys.joinToString(",") +
                    " shown=" + items.joinToString(",") { it.first.id }
            )
        }
    }

    private fun renderToolbarItems(
        binding: FooterBinding,
        items: List<Pair<ChatToolbarTool, NativeToolTarget?>>,
        displayMode: ChatToolbarDisplayMode
    ) {
        val toolbar = binding.toolbar ?: return
        val row = toolbar.getChildAt(0) as? LinearLayout ?: return
        val footer = binding.footer.get() ?: return
        val palette = toolbarPalette(footer.context)
        row.removeAllViews()
        for ((tool, target) in items) {
            val icon = if (tool.id == ChatToolbarTools.QUICK_REPLY) null else target?.icon
            val itemView = createToolItem(footer.context, tool, displayMode, icon, palette) {
                safe("toolbar-click-" + tool.id, "工具点击异常 tool=" + tool.id) {
                    when {
                        tool.id == ChatToolbarTools.QUICK_REPLY -> showQuickReplyDialog(binding)
                        tool.id == ChatToolbarTools.SYSTEM_CAMERA -> triggerSystemCamera(target)
                        target != null -> triggerNativeClick(tool.id, target)
                        else -> logError("点击失败: 工具当前不可用 tool=" + tool.id, null)
                    }
                }
            }
            row.addView(itemView)
        }
    }

    private data class ToolbarPalette(
        val background: Int,
        val stroke: Int,
        val pill: Int,
        val text: Int,
        val icon: Int
    )

    private fun toolbarPalette(context: Context): ToolbarPalette {
        val night = (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        // 参照聊天面板样式：浅灰底 + 白色胶囊 + 黑色填充图标/文字；深色模式反向。
        return if (night) {
            ToolbarPalette(
                0xFF111111.toInt(), 0xFF1F1F1F.toInt(), 0xFF262626.toInt(),
                0xFFF0F0F0.toInt(), 0xFFF0F0F0.toInt()
            )
        } else {
            ToolbarPalette(
                0xFFF2F2F2.toInt(), 0xFFE6E6E6.toInt(), 0xFFFFFFFF.toInt(),
                0xFF111111.toInt(), 0xFF111111.toInt()
            )
        }
    }

    private fun createToolbar(context: Context): HorizontalScrollView {
        val scroll = HorizontalScrollView(context)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        // 跟随深浅色：深色模式用深色底，避免聊天工具栏在夜间仍是白块。
        val palette = toolbarPalette(context)
        scroll.background = GradientDrawable().apply {
            setColor(palette.background)
            setStroke(dp(context, 1), palette.stroke)
        }
        scroll.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, TOOLBAR_HEIGHT_DP)
        )
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 8), 0, dp(context, 8), 0)
        }
        scroll.addView(
            row,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        scroll.tag = TOOLBAR_VIEW_TAG
        return scroll
    }

    private fun createToolItem(
        context: Context,
        tool: ChatToolbarTool,
        displayMode: ChatToolbarDisplayMode,
        icon: Drawable?,
        palette: ToolbarPalette,
        onClick: () -> Unit
    ): View {
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            isClickable = true
            isFocusable = true
            contentDescription = tool.label
            background = pillBackground(context, palette)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(context, 34)
            ).apply { marginEnd = dp(context, 8) }
        }
        if (displayMode != ChatToolbarDisplayMode.TEXT_ONLY) {
            val iconView: View = if (icon != null) {
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(icon)
                    setColorFilter(palette.icon, android.graphics.PorterDuff.Mode.SRC_IN)
                }
            } else {
                TextView(context).apply {
                    text = fallbackGlyph(tool.id)
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(palette.icon)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
            }
            val size = dp(context, 20)
            item.addView(iconView, LinearLayout.LayoutParams(size, size))
        }
        if (displayMode != ChatToolbarDisplayMode.ICON_ONLY) {
            val label = TextView(context).apply {
                text = tool.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(palette.text)
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            if (displayMode == ChatToolbarDisplayMode.ICON_AND_TEXT) {
                params.marginStart = dp(context, 6)
            }
            item.addView(label, params)
        }
        return item
    }

    /** 每个工具使用独立圆角胶囊背景，避免所有工具连成一片。 */
    private fun pillBackground(context: Context, palette: ToolbarPalette): Drawable {
        val shape = GradientDrawable().apply {
            cornerRadius = dp(context, 10).toFloat()
            setColor(palette.pill)
        }
        return runCatching {
            android.content.res.ColorStateList.valueOf(0x1A000000)
                .let { ripple -> android.graphics.drawable.RippleDrawable(ripple, shape, null) }
        }.getOrDefault(shape)
    }

    private fun restoreMessageListPadding() {
        val list = messageListRef?.get() ?: return
        if (messageListBasePadding >= 0 && list.paddingBottom != messageListBasePadding) {
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, messageListBasePadding)
        }
        messageListRef = null
        messageListBasePadding = -1
    }

    private fun removeToolbarView(binding: FooterBinding) {
        val toolbar = binding.toolbar ?: return
        binding.toolbar = null
        runCatching { (toolbar.parent as? ViewGroup)?.removeView(toolbar) }
        binding.container = null
    }

    private fun removeAllToolbars() {
        val snapshot = synchronized(bindings) { bindings.values.toList() }
        snapshot.forEach(::removeToolbarView)
    }

    // ---------------------------------------------------------------------
    // 原生 “+” 面板抓取
    // ---------------------------------------------------------------------

    private fun scanPanelToolTargets(
        binding: FooterBinding,
        footer: View
    ): Map<String, NativeToolTarget> {
        val appPanel = findAppPanel(footer)
        if (appPanel == null) {
            if (!binding.loggedNoPanel) {
                binding.loggedNoPanel = true
                logError("抓取失败: AppPanel 未找到 footer=" + footer.javaClass.name, null)
            }
            return emptyMap()
        }
        val flipper = findMMFlipper(appPanel)
        if (flipper == null) {
            if (!binding.loggedNoPanel) {
                binding.loggedNoPanel = true
                logError("抓取失败: MMFlipper 未找到 panel=" + appPanel.javaClass.name, null)
            }
            return emptyMap()
        }
        val grids = ArrayList<GridView>()
        for (index in 0 until flipper.childCount) {
            (flipper.getChildAt(index) as? GridView)?.let { grids.add(it) }
        }
        if (grids.isEmpty()) {
            // MMFlipper 子视图可能懒加载：在整个面板里再找一遍 GridView。
            forEachView(appPanel) { view ->
                if (view is GridView && view !in grids) grids.add(view)
            }
        }
        if (grids.isEmpty()) {
            requestForceGridInit(appPanel, footer, binding)
            if (!binding.loggedNoGrid) {
                binding.loggedNoGrid = true
                logError(
                    "抓取失败: GridView 未找到 flipper=" + flipper.javaClass.name +
                        " children=" + flipper.childCount,
                    null
                )
                dumpViewTree("panel", appPanel, binding)
                dumpPanelApi(appPanel, footer)
            }
            return emptyMap()
        }
        return collectTargetsFromGrids(grids, footer, binding)
    }

    private fun collectTargetsFromGrids(
        grids: List<GridView>,
        footer: View,
        binding: FooterBinding
    ): Map<String, NativeToolTarget> {
        val result = LinkedHashMap<String, NativeToolTarget>()
        for (grid in grids) {
            val adapter = runCatching { grid.adapter }.getOrNull() ?: continue
            val clickListener = readListener(grid, AdapterView.OnItemClickListener::class.java)
                as? AdapterView.OnItemClickListener
            if (clickListener == null) {
                if (!binding.loggedNoListener) {
                    binding.loggedNoListener = true
                    logError(
                        "抓取失败: GridView OnItemClickListener 字段未找到 grid=" +
                            grid.javaClass.name,
                        null
                    )
                }
                continue
            }
            val longClickListener = readListener(
                grid,
                AdapterView.OnItemLongClickListener::class.java
            ) as? AdapterView.OnItemLongClickListener
            val count = runCatching { adapter.count }.getOrDefault(0)
            if (count <= 0) continue
            for (index in 0 until count) {
                val itemView = createAdapterItemView(adapter, index, grid)
                    ?: grid.getChildAt(index)
                    ?: continue
                val label = findToolLabel(itemView) ?: continue
                val tool = ChatToolbarTools.byLabel(label) ?: continue
                if (result.containsKey(tool.id)) continue
                result[tool.id] = NativeToolTarget(
                    tool = tool,
                    gridRef = WeakReference(grid),
                    itemView = itemView,
                    index = index,
                    clickListener = clickListener,
                    longClickListener = longClickListener,
                    icon = copyToolIcon(itemView, footer.resources)
                )
            }
        }
        if (result.isEmpty()) {
            if (!binding.loggedEmptyGrid) {
                binding.loggedEmptyGrid = true
                logError(
                    "抓取失败: 面板已存在但未解析到工具 grids=" + grids.size +
                        " 请检查面板文字是否与已知工具名一致",
                    null
                )
            }
        } else {
            binding.loggedNoPanel = false
            binding.loggedNoGrid = false
            binding.loggedNoListener = false
            binding.loggedEmptyGrid = false
        }
        return result
    }

    /** 一次性转储视图树，帮助定位懒加载面板的真实结构。 */
    private fun dumpViewTree(tag: String, root: View, binding: FooterBinding) {
        if (binding.loggedTree) return
        binding.loggedTree = true
        val sb = StringBuilder()
        fun walk(view: View, depth: Int) {
            if (depth > 6) return
            sb.append('\n').append("  ".repeat(depth))
                .append(view.javaClass.name).append(" c=")
                .append((view as? ViewGroup)?.childCount ?: 0)
                .append(" v=").append(view.visibility)
            val group = view as? ViewGroup ?: return
            for (index in 0 until group.childCount) walk(group.getChildAt(index), depth + 1)
        }
        walk(root, 0)
        logDebug("视图树[" + tag + "]:" + sb)
    }

    /** 一次性打印 AppPanel/footer 的相关 API，帮助找到主动填充面板的入口。 */
    private fun dumpPanelApi(appPanel: View, footer: View) {
        runCatching {
            val panelMethods = KavaReflector.declaredMethods(appPanel.javaClass)
                .filter { m -> listOf("grid", "flipper", "init", "show", "panel", "update", "data", "load", "refresh", "attach").any { m.name.lowercase().contains(it) } }
                .map { m -> m.name + "(" + m.parameterTypes.joinToString(",") { it.simpleName } + ")" }
            logDebug("AppPanel API[" + appPanel.javaClass.name + "]: " + panelMethods.joinToString("; "))
            val footerMethods = footer.javaClass.methods.toList()
                .filter { m -> listOf("panel", "show", "hide", "more", "app").any { m.name.lowercase().contains(it) } }
                .map { m -> m.name + "(" + m.parameterTypes.joinToString(",") { it.simpleName } + ")" }
            logDebug("ChatFooter API(panel): " + footerMethods.distinct().joinToString("; "))
        }.onFailure { logDebug("dumpPanelApi 失败: " + it.message) }
    }

    /** 主动调用 AppPanel.initAppGrid()，生成懒加载的 + 面板网格（参考 WeKit）。 */
    private fun requestForceGridInit(appPanel: View, footer: View, binding: FooterBinding) {
        if (binding.gridForceScheduled) return
        binding.gridForceScheduled = true
        binding.gridForceAttempts = 0
        mainHandler.postDelayed({ forceInitAppGrid(appPanel, footer, binding) }, GRID_FIRST_DELAY_MS)
    }

    private fun retryForceGridLater(appPanel: View, footer: View, binding: FooterBinding, reason: String) {
        if (binding.gridForceAttempts >= GRID_MAX_ATTEMPTS) {
            binding.gridForceScheduled = false
            logDebug("forceGrid: 放弃重试 reason=" + reason + " attempts=" + binding.gridForceAttempts)
            return
        }
        binding.gridForceAttempts++
        logDebug("forceGrid: 重试 reason=" + reason + " attempt=" + binding.gridForceAttempts)
        mainHandler.postDelayed({ forceInitAppGrid(appPanel, footer, binding) }, GRID_RETRY_DELAY_MS)
    }

    private fun forceInitAppGrid(appPanel: View, footer: View, binding: FooterBinding) {
        if (destroyed) return
        val flipper = runCatching { findViewByChildIndexes(appPanel, 0, 0, 0) }.getOrNull() as? ViewGroup
        if (flipper == null) {
            retryForceGridLater(appPanel, footer, binding, "面板布局尚未生成")
            return
        }
        if (flipper.childCount > 0) {
            refreshBinding(binding, "grid-ready")
            return
        }
        val method = locateInitAppGrid() ?: run {
            logError("forceGrid: initAppGrid 未定位到", null)
            return
        }
        invokePanelMeasure(appPanel)
        val ok = runCatching {
            if (java.lang.reflect.Modifier.isStatic(method.modifiers)) method.invoke(null, appPanel)
            else method.invoke(appPanel)
        }.onFailure { logError("forceGrid: initAppGrid 调用失败", it) }.isSuccess
        logDebug("forceGrid: ok=" + ok + " children=" + flipper.childCount)
        mainHandler.postDelayed({
            if (destroyed) return@postDelayed
            logDebug("forceGrid: 延迟检查 children=" + flipper.childCount)
            if (flipper.childCount > 0) {
                binding.gridForceScheduled = false
                refreshBinding(binding, "force-grid")
            } else {
                retryForceGridLater(appPanel, footer, binding, "网格仍为空")
            }
        }, GRID_INIT_RESULT_DELAY_MS)
    }

    @Volatile private var initAppGridMethod: java.lang.reflect.Method? = null
    @Volatile private var initAppGridLocated = false
    @Volatile private var panelMeasureMethod: java.lang.reflect.Method? = null
    @Volatile private var panelMeasureLocated = false

    private fun locateInitAppGrid(): java.lang.reflect.Method? {
        initAppGridMethod?.let { return it }
        synchronized(this) {
            initAppGridMethod?.let { return it }
            if (initAppGridLocated) return null
            initAppGridLocated = true
            runCatching {
                val found = ChatToolbarLocators.findInitAppGrid(context)
                val method = found.mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }.firstOrNull()
                initAppGridMethod = method
                logDebug("initAppGrid 定位: " + (method?.name ?: "miss"))
            }.onFailure { logError("initAppGrid 定位异常", it) }
            return initAppGridMethod
        }
    }

    private fun locatePanelMeasure(): java.lang.reflect.Method? {
        panelMeasureMethod?.let { return it }
        synchronized(this) {
            panelMeasureMethod?.let { return it }
            if (panelMeasureLocated) return null
            panelMeasureLocated = true
            runCatching {
                val found = ChatToolbarLocators.findAppPanelMeasurer(context)
                panelMeasureMethod = found.mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
                    .firstOrNull { m -> m.parameterTypes.size == 2 && m.parameterTypes.all { it == Integer.TYPE } }
                logDebug("appPanelMeasure 定位: " + (panelMeasureMethod?.name ?: "miss"))
            }.onFailure { logError("appPanelMeasure 定位异常", it) }
            return panelMeasureMethod
        }
    }

    /** 按 WeKit 的做法先调用测量方法，把屏幕宽度与面板高度喂给 initAppGrid。 */
    private fun invokePanelMeasure(appPanel: View) {
        val method = locatePanelMeasure() ?: return
        runCatching {
            val metrics = appPanel.resources.displayMetrics
            val width = metrics.widthPixels
            val fallbackDp = if (metrics.widthPixels < metrics.heightPixels) 215 else 158
            val container = findViewByChildIndexes(appPanel, 0, 0)
            val containerHeight = (container?.layoutParams?.height ?: 0).takeIf { it > 0 }
                ?: (fallbackDp * metrics.density).toInt()
            val height = (containerHeight - (22 * metrics.density).toInt()).coerceAtLeast(1)
            val measurerClass = method.declaringClass
            val instance = runCatching {
                val ctor = measurerClass.declaredConstructors.firstOrNull { c ->
                    c.parameterTypes.size == 1 && c.parameterTypes[0].isAssignableFrom(appPanel.javaClass)
                }
                ctor?.isAccessible = true
                ctor?.newInstance(appPanel)
            }.getOrNull()
            if (java.lang.reflect.Modifier.isStatic(method.modifiers)) method.invoke(null, width, height)
            else method.invoke(instance, width, height)
            logDebug("appPanelMeasure 调用: w=" + width + " h=" + height)
        }.onFailure { logDebug("appPanelMeasure 调用失败: " + (it.message ?: "")) }
    }


    private fun findAppPanel(footer: View): View? {
        val getter = runCatching {
            KavaReflector.findMethodRecursive(footer.javaClass, "getAppPanel")
        }.getOrNull()
        val fromGetter = runCatching { KavaReflector.invoke(getter, footer) as? View }.getOrNull()
        if (fromGetter != null) return fromGetter
        return findFirstView(footer) { isClassNamed(it, APP_PANEL_CLASS) }
    }

    private fun findMMFlipper(appPanel: View): ViewGroup? {
        val found = findFirstView(appPanel) { isClassNamed(it, MM_FLIPPER_CLASS) }
        if (found is ViewGroup) return found
        val fallback = findViewByChildIndexes(appPanel, 0, 0, 0)
        if (fallback is ViewGroup && hasGridViewChild(fallback)) return fallback
        return null
    }

    private fun hasGridViewChild(group: ViewGroup): Boolean {
        for (index in 0 until group.childCount) {
            if (group.getChildAt(index) is GridView) return true
        }
        return false
    }

    private fun createAdapterItemView(adapter: ListAdapter, index: Int, grid: GridView): View? {
        return runCatching { adapter.getView(index, null, grid) }.getOrElse {
            logDebug("读取面板 itemView 失败 index=" + index + ": " + (it.message ?: ""))
            null
        }
    }

    private fun findToolLabel(itemView: View): String? {
        var matched: String? = null
        forEachView(itemView) { view ->
            if (matched != null) return@forEachView
            val text = (view as? TextView)?.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && ChatToolbarTools.byLabel(text) != null) {
                matched = text
            }
        }
        return matched
    }

    private fun copyToolIcon(itemView: View, resources: Resources): Drawable? {
        val imageView = findFirstView(itemView) { view ->
            view is ImageView && view.drawable != null
        } as? ImageView ?: return null
        val drawable = imageView.drawable ?: return null
        // 复制而不是复用：同一 Drawable 同时被原生面板和工具条使用会互相影响 bounds/alpha。
        return runCatching {
            drawable.constantState?.newDrawable(resources)?.mutate()
        }.getOrNull()
    }

    /**
     * 在 GridView 及父类里找类型可赋给 [target] 的监听器字段。
     *
     * 同一类可能同时存在“声明了但为空”的字段和真正生效的框架字段（AdapterView），
     * 因此逐个读取，返回第一个非空值；只读字段类型，不依赖混淆后的字段名。
     */
    private fun readListener(grid: GridView, target: Class<*>): Any? {
        var current: Class<*>? = grid.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (KavaReflector.isStatic(field)) continue
                if (!target.isAssignableFrom(field.type)) continue
                val value = runCatching { KavaReflector.readField(field, grid) }.getOrNull()
                if (value != null) return value
            }
            current = current.superclass
        }
        return null
    }

    // ---------------------------------------------------------------------
    // 点击分发
    // ---------------------------------------------------------------------

    private fun triggerNativeClick(toolId: String, target: NativeToolTarget) {
        val grid = target.gridRef.get()
        if (grid == null) {
            logError("点击失败: GridView 已回收 tool=" + toolId, null)
            return
        }
        runCatching {
            target.clickListener.onItemClick(grid, target.itemView, target.index, 0)
        }.onSuccess {
            logDebug(
                "点击原生工具: tool=" + toolId +
                    " grid=" + grid.javaClass.simpleName +
                    " index=" + target.index
            )
        }.onFailure {
            logError(
                "点击异常: tool=" + toolId +
                    " index=" + target.index +
                    " listener=" + target.clickListener.javaClass.name +
                    ": " + (it.message ?: ""),
                it
            )
        }
    }

    /** 系统拍摄不是独立面板项，等于长按 “相册” 项；微信只读 position，view 参数可以传 null。 */
    private fun triggerSystemCamera(target: NativeToolTarget?) {
        if (target == null) {
            logError("系统拍摄失败: 面板中未找到相册项", null)
            return
        }
        val listener = target.longClickListener
        if (listener == null) {
            logError("系统拍摄失败: OnItemLongClickListener 字段未找到", null)
            return
        }
        runCatching { listener.onItemLongClick(null, null, 0, 0) }
            .onSuccess { logDebug("系统拍摄: 已调用相册长按动作") }
            .onFailure { logError("系统拍摄异常: " + (it.message ?: ""), it) }
    }

    // ---------------------------------------------------------------------
    // 快捷回复
    // ---------------------------------------------------------------------

    private fun showQuickReplyDialog(binding: FooterBinding) {
        val footer = binding.footer.get() ?: return
        val activity = findActivity(footer.context)
        if (activity == null || activity.isFinishing) {
            logError("快捷回复失败: 未找到可用 Activity", null)
            return
        }
        val replies = runCatching { ChatToolbarSettings.quickReplies(hostContext) }
            .getOrDefault(emptyList())
        if (replies.isEmpty()) {
            logDebug("快捷回复: 尚未配置内容")
            showDialogSafe(activity) {
                AlertDialog.Builder(activity)
                    .setTitle("快捷回复")
                    .setMessage("还没有快捷回复。请在 Hchat 设置 > 聊天工具栏中添加。")
                    .setPositiveButton("知道了", null)
                    .show()
            }
            return
        }
        showDialogSafe(activity) {
            AlertDialog.Builder(activity)
                .setTitle("快捷回复")
                .setItems(replies.toTypedArray()) { _, which ->
                    val text = replies.getOrNull(which) ?: return@setItems
                    safe("quick-reply-send", "快捷回复发送异常") {
                        sendQuickReply(footer, text)
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun showDialogSafe(activity: Activity, block: () -> Unit) {
        val shown = runCatching {
            if (!activity.isFinishing) block()
            true
        }.getOrElse {
            logError("快捷回复弹窗失败: " + (it.message ?: ""), it)
            false
        }
        if (!shown) {
            toast(activity, "快捷回复弹窗打开失败")
        }
    }

    private fun sendQuickReply(footer: View, rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        val talker = runCatching { WeChatApis.chatPage()?.currentTalker() }
            .getOrNull().orEmpty()
        if (talker.isBlank()) {
            logError("快捷回复发送失败: 未获取当前会话 talker", null)
            fillInputForManualSend(footer, text)
            return
        }
        val sender = runCatching { WeChatApis.message().sender() }.getOrNull()
        if (sender != null && sender.isAvailable) {
            val ok = runCatching { sender.sendText(talker, text) }.getOrElse {
                logError("快捷回复发送异常: talker=" + talker, it)
                false
            }
            if (ok) {
                logDebug("快捷回复发送成功: talker=" + talker + " len=" + text.length)
                return
            }
            logError("快捷回复发送失败: sendText 返回 false talker=" + talker, null)
        } else {
            logError("快捷回复发送失败: 发消息 API 未就绪 talker=" + talker, null)
        }
        fillInputForManualSend(footer, text)
    }

    /**
     * 发消息 API 不可用时的兜底：把内容写进当前输入框，只在能唯一识别 “发送” 按钮时点击；
     * 识别不到就保留文本让用户手动发送，避免误点微信其他按钮。
     */
    private fun fillInputForManualSend(footer: View, text: String) {
        val input = findFirstView(footer) { it is EditText } as? EditText
        if (input == null) {
            logError("快捷回复失败: footer 内未找到输入框，无法回填", null)
            return
        }
        val filler = runCatching {
            input.setText(text)
            input.setSelection(input.text.length)
        }
        if (filler.isFailure) {
            logError("快捷回复回填输入框异常: " + (filler.exceptionOrNull()?.message ?: ""), filler.exceptionOrNull())
            return
        }
        logDebug("快捷回复已回填输入框 len=" + text.length)
        if (!clickSendButtonIfUnique(footer)) {
            toast(footer.context, "已填入输入框，请手动发送")
        }
    }

    private fun clickSendButtonIfUnique(footer: View): Boolean {
        val candidates = ArrayList<Button>()
        forEachView(footer) { view ->
            val button = view as? Button ?: return@forEachView
            val label = button.text?.toString()?.trim().orEmpty()
            if (label == "发送" && button.isShown && button.isEnabled) {
                candidates.add(button)
            }
        }
        if (candidates.size != 1) {
            logError("未自动点击发送按钮: 候选=" + candidates.size, null)
            return false
        }
        return runCatching {
            candidates[0].performClick()
            logDebug("已点击唯一发送按钮")
            true
        }.getOrElse {
            logError("点击发送按钮异常: " + (it.message ?: ""), it)
            false
        }
    }

    // ---------------------------------------------------------------------
    // 设置变化
    // ---------------------------------------------------------------------

    private fun onSettingsChanged() {
        if (destroyed) return
        if (!isFeatureEnabled()) {
            logDebug("设置关闭: 移除全部注入工具条")
            restoreMessageListPadding()
            removeAllToolbars()
            return
        }
        if (!hooksInstalled) {
            val ok = ensureHooksInstalled()
            logDebug("设置开启: 安装 Hook ok=" + ok)
            if (!ok) {
                mainHandler.postDelayed({
                    if (!destroyed && isFeatureEnabled()) onSettingsChanged()
                }, INSTALL_RETRY_DELAY_MS)
                return
            }
        }
        rebuildAll("settings")
    }

    private fun rebuildAll(reason: String) {
        val footerSnapshot = synchronized(knownFooters) { knownFooters.keys.toList() }
        for (footer in footerSnapshot) {
            if (!footer.isAttachedToWindow) continue
            runCatching { bindFooter(footer, reason) }.onFailure {
                logError("设置变更注入失败: " + (it.message ?: ""), it)
            }
        }
        val bindingsSnapshot = synchronized(bindings) { bindings.keys.toList() }
        for (footer in bindingsSnapshot) {
            val binding = synchronized(bindings) { bindings[footer] } ?: continue
            if (!isFeatureEnabled()) {
                removeToolbarView(binding)
                continue
            }
            runCatching { refreshBinding(binding, reason) }.onFailure {
                logError("设置变更刷新失败: " + (it.message ?: ""), it)
            }
        }
    }

    // ---------------------------------------------------------------------
    // 通用工具
    // ---------------------------------------------------------------------

    private fun isFeatureEnabled(): Boolean =
        runCatching { ChatToolbarSettings.enabled(hostContext) }.getOrDefault(false)

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    private fun safe(stage: String, message: String, block: () -> Unit) {
        runCatching(block).onFailure {
            logError(stage + ": " + message + ": " + (it.message ?: ""), it)
        }
    }

    private fun logDebug(message: String) {
        HLog.d(TAG + " " + message)
    }

    private fun logError(message: String, throwable: Throwable?) {
        HLog.e(TAG + " " + message, throwable)
    }

    private fun toast(context: Context, message: String) {
        runOnMain {
            runCatching {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 容器内不可见时退到顶层浮层兜底。 */
    private fun ensureVisibleFallback(binding: FooterBinding) {
        mainHandler.postDelayed({
            if (destroyed) return@postDelayed
            val toolbar = binding.toolbar ?: return@postDelayed
            val footer = binding.footer.get() ?: return@postDelayed
            if (toolbar.isShown && toolbar.width > 0) return@postDelayed
            val activity = findActivity(footer.context) ?: return@postDelayed
            val decor = activity.window?.decorView as? android.view.ViewGroup ?: return@postDelayed
            (toolbar.parent as? android.view.ViewGroup)?.removeView(toolbar)
            val params = android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                dp(footer.context, TOOLBAR_HEIGHT_DP)
            )
            params.gravity = android.view.Gravity.TOP
            if (!runCatching { decor.addView(toolbar, params) }.isSuccess) return@postDelayed
            binding.overlayHost = WeakReference(decor)
            updateFallbackOffset(binding)
            startVisibilitySync(binding)
            logDebug("工具条回退: 容器内不可见，改为顶层浮层")
        }, 500L)
    }

    /** 定时同步工具条可见性：聊天页不可见（回首页）时隐藏，避免残留在会话列表。 */
    private fun startVisibilitySync(binding: FooterBinding) {
        val sync = object : Runnable {
            override fun run() {
                if (destroyed) return
                val toolbar = binding.toolbar ?: return
                val footer = binding.footer.get() ?: return
                if (toolbar.parent == null) return
                if (!isFeatureEnabled()) {
                    toolbar.visibility = View.GONE
                    return
                }
                val visible = isFooterOnScreen(footer)
                toolbar.visibility = if (visible) View.VISIBLE else View.GONE
                if (visible) updateFallbackOffset(binding)
                mainHandler.postDelayed(this, 400L)
            }
        }
        mainHandler.postDelayed(sync, 400L)
    }

    private fun isFooterOnScreen(footer: View): Boolean {
        if (!footer.isShown || footer.width <= 0 || footer.height <= 0) return false
        val location = IntArray(2)
        footer.getLocationOnScreen(location)
        val screenHeight = hostContext.resources.displayMetrics.heightPixels
        val screenWidth = hostContext.resources.displayMetrics.widthPixels
        return location[0] >= 0 && location[0] < screenWidth &&
            location[1] >= 0 && location[1] < screenHeight
    }

    /** 给消息列表补底部内边距，让最后一条消息能完整滚到工具条上方。 */
    private fun ensureMessageListPadding(footer: View) {
        runCatching {
            val activity = findActivity(footer.context) ?: return
            val decor = activity.window?.decorView ?: return
            val list = messageListRef?.get()?.takeIf { it.isAttachedToWindow } ?: findMessageListView(decor) ?: return
            messageListRef = WeakReference(list)
            if (messageListBasePadding < 0) messageListBasePadding = list.paddingBottom
            val target = messageListBasePadding + dp(footer.context, TOOLBAR_HEIGHT_DP)
            if (list.paddingBottom != target) {
                list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, target)
                (list as? ViewGroup)?.clipToPadding = false
                scrollMessageListToEnd(list)
                logDebug("消息列表补底部内边距: base=" + messageListBasePadding + " target=" + target)
            }
        }.onFailure { logError("消息列表内边距处理失败", it) }
    }

    private fun findMessageListView(root: View): View? {
        var best: View? = null
        var bestScore = 0
        var bestHeight = 0
        val tall = ArrayList<View>()
        val stack = ArrayList<View>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeAt(stack.lastIndex)
            val name = view.javaClass.name
            if (view.isShown && view.height > bestHeight) {
                tall.add(view)
                bestHeight = view.height
            }
            if (view.isShown && view.height > 300) {
                val scrollable = view.canScrollVertically(1) || view.canScrollVertically(-1)
                val looksLikeList = name.contains("RecyclerView", true) || name.contains("ListView", true)
                if (scrollable || looksLikeList) {
                    val score = view.height * (if (scrollable) 2 else 1)
                    if (score > bestScore) {
                        bestScore = score
                        best = view
                    }
                }
            }
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) stack.add(view.getChildAt(index))
            }
        }
        if (best == null && !loggedMessageListMissing) {
            loggedMessageListMissing = true
            val summary = tall.sortedByDescending { it.height }.take(6)
                .joinToString("; ") { it.javaClass.simpleName + "(" + it.height + ")" }
            logDebug("消息列表未找到，高个子视图: " + summary)
        }
        if (best != null) loggedMessageListMissing = false
        return best
    }

    private fun scrollMessageListToEnd(list: View) {
        runCatching {
            val adapter = KavaReflector.invokeMethod(list, "getAdapter") ?: return
            val count = (KavaReflector.invokeMethod(adapter, "getItemCount") as? Number)?.toInt() ?: return
            if (count <= 0) return
            KavaReflector.invokeMethod(list, "scrollToPosition", count - 1)
        }
    }

    /** 从 footer 向上找到 decor 下的聊天内容根容器。 */
    private fun findChatContentHost(footer: View, decor: android.view.ViewGroup?): android.view.ViewGroup? {
        if (decor == null) return null
        var current: View = footer
        var depth = 0
        while (depth < 12) {
            val parent = current.parent as? android.view.ViewGroup ?: return null
            if (parent === decor) return current as? android.view.ViewGroup
            current = parent
            depth++
        }
        return null
    }

    /** 覆盖层位置：贴在输入框上方。 */
    private fun updateFallbackOffset(binding: FooterBinding) {
        val toolbar = binding.toolbar ?: return
        val footer = binding.footer.get() ?: return
        if (toolbar.parent is android.widget.LinearLayout) return
        val host = binding.overlayHost?.get() ?: (toolbar.parent as? android.view.ViewGroup) ?: return
        val toolbarParams = toolbar.layoutParams as? android.widget.FrameLayout.LayoutParams ?: return
        val editText = findFirstView(footer) { it is EditText } ?: return
        val hostLocation = IntArray(2)
        val editLocation = IntArray(2)
        host.getLocationOnScreen(hostLocation)
        editText.getLocationOnScreen(editLocation)
        val topMargin = (editLocation[1] - hostLocation[1] - toolbarParams.height).coerceAtLeast(0)
        if (toolbarParams.topMargin != topMargin) {
            toolbarParams.topMargin = topMargin
            toolbar.layoutParams = toolbarParams
        }
        logDebug("工具条覆盖层: topMargin=" + topMargin + " editTop=" + editLocation[1] + " hostTop=" + hostLocation[1])
    }

    /** 诊断：输出 footer 与输入容器的层级、可见性和尺寸。 */
    private fun dumpContainerChain(footer: View, container: View) {
        runCatching {
            val footerInfo = describeView(footer, 0)
            val containerInfo = describeView(container, 0)
            logDebug("层级[footer]: " + footerInfo)
            logDebug("层级[container]: " + containerInfo)
            val chain = StringBuilder()
            var current: View? = container
            var depth = 0
            while (current != null && depth < 10) {
                chain.append(describeView(current, depth)).append(" <- ")
                current = current.parent as? View
                depth++
            }
            logDebug("层级[父链]: " + chain)
        }.onFailure { logError("层级诊断异常", it) }
    }

    private fun describeView(view: View, depth: Int): String {
        val visibility = when (view.visibility) {
            View.VISIBLE -> "V"
            View.INVISIBLE -> "I"
            else -> "G"
        }
        return "#" + depth + ":" + view.javaClass.simpleName +
            "(vis=" + visibility +
            ",w=" + view.width + "(" + (view.layoutParams?.width ?: -999) + ")" +
            ",h=" + view.height + "(" + (view.layoutParams?.height ?: -999) + "))"
    }

    /** 诊断：注入后主线程再读一次实际屏幕坐标，确认是否在可见区域。 */
    private fun logToolbarGeometry(binding: FooterBinding) {
        mainHandler.postDelayed({
            val toolbar = binding.toolbar ?: return@postDelayed
            if (toolbar.parent == null) return@postDelayed
            runCatching {
                val location = IntArray(2)
                toolbar.getLocationOnScreen(location)
                val footer = binding.footer.get()
                val footerLocation = IntArray(2)
                footer?.getLocationOnScreen(footerLocation)
                logDebug(
                    "工具条几何: shown=" + toolbar.isShown +
                        " vis=" + toolbar.visibility +
                        " w=" + toolbar.width + " h=" + toolbar.height +
                        " x=" + location[0] + " y=" + location[1] +
                        " screenH=" + hostContext.resources.displayMetrics.heightPixels +
                        " footerY=" + (footerLocation[1]) + " footerH=" + (footer?.height ?: 0) +
                        " parent=" + (toolbar.parent as? View)?.javaClass?.simpleName
                )
            }.onFailure { logError("工具条几何诊断异常", it) }
        }, 300L)
    }

    private fun findInputContainer(footer: View): ViewGroup? {
        val preferred = findViewByChildIndexes(footer, 0, 1)
        if (preferred is ViewGroup && preferred !== footer && containsEditText(preferred)) {
            if (preferred !is LinearLayout || preferred.orientation == LinearLayout.VERTICAL) {
                return preferred
            }
        }
        val editText = findFirstView(footer) { it is EditText }
        if (editText == null) return null
        var best: ViewGroup? = null
        var current: View? = editText
        var depth = 0
        while (current != null && current !== footer && depth < 32) {
            if (current is LinearLayout && current.orientation == LinearLayout.VERTICAL) {
                best = current
            }
            current = current.parent as? View
            depth++
        }
        return best ?: editText.parent as? ViewGroup
    }

    private fun containsEditText(root: View): Boolean =
        findFirstView(root) { it is EditText } != null

    private fun findViewByChildIndexes(root: View, vararg indexes: Int): View? {
        var current: View = root
        for (index in indexes) {
            current = (current as? ViewGroup)?.getChildAt(index) ?: return null
        }
        return current
    }

    private fun findFirstView(root: View, predicate: (View) -> Boolean): View? {
        val stack = ArrayList<View>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeAt(stack.lastIndex)
            if (predicate(view)) return view
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) {
                    stack.add(view.getChildAt(index))
                }
            }
        }
        return null
    }

    private inline fun forEachView(root: View, action: (View) -> Unit) {
        val stack = ArrayList<View>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val view = stack.removeAt(stack.lastIndex)
            action(view)
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) {
                    stack.add(view.getChildAt(index))
                }
            }
        }
    }

    private fun isClassNamed(view: View, target: String): Boolean {
        var current: Class<*>? = view.javaClass
        while (current != null && current != Any::class.java) {
            if (current.name == target) return true
            current = current.superclass
        }
        return false
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        var depth = 0
        while (current != null && depth < 10) {
            if (current is Activity) return current
            current = (current as? ContextWrapper)?.baseContext
            depth++
        }
        return null
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun fallbackGlyph(toolId: String): String = when (toolId) {
        ChatToolbarTools.QUICK_REPLY -> "回"
        ChatToolbarTools.SYSTEM_CAMERA -> "拍"
        "album" -> "册"
        "camera" -> "拍"
        "video_call" -> "视"
        "voice_call" -> "话"
        "transfer" -> "转"
        "favorites" -> "收"
        "location" -> "位"
        "red_packet" -> "包"
        "gift" -> "礼"
        "voice_input" -> "音"
        "solitaire" -> "龙"
        "contact_card" -> "片"
        "file" -> "件"
        "music" -> "乐"
        else -> "•"
    }

    // ---------------------------------------------------------------------

    private class FooterBinding(val footer: WeakReference<View>) {
        var fallbackOverlay: Boolean = false
        var overlayHost: WeakReference<android.view.ViewGroup>? = null
        var toolbar: HorizontalScrollView? = null
        var container: WeakReference<ViewGroup>? = null
        var nativeToolCount = 0
        var loggedTree = false
        var gridForceScheduled = false
        var gridForceAttempts = 0
        var delayedRefreshScheduled = false
        var lastMeasureRefreshAt = 0L
        var loggedNoContainer = false
        var loggedNoPanel = false
        var loggedNoGrid = false
        var loggedNoListener = false
        var loggedEmptyGrid = false
    }

    private class NativeToolTarget(
        val tool: ChatToolbarTool,
        val gridRef: WeakReference<GridView>,
        val itemView: View,
        val index: Int,
        val clickListener: AdapterView.OnItemClickListener,
        val longClickListener: AdapterView.OnItemLongClickListener?,
        val icon: Drawable?
    )

    companion object {
        private const val TAG = "[Hchat:ChatToolbar]"
        private const val CHAT_FOOTER_CLASS = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"
        private const val CHATTING_UI_CLASS = "com.tencent.mm.ui.chatting.ChattingUI"
        private const val LAUNCHER_UI_CLASS = "com.tencent.mm.ui.LauncherUI"
        private const val APP_PANEL_CLASS = "com.tencent.mm.pluginsdk.ui.chat.AppPanel"
        private const val MM_FLIPPER_CLASS = "com.tencent.mm.ui.base.MMFlipper"
        private const val GRID_FIRST_DELAY_MS = 120L
        private const val GRID_RETRY_DELAY_MS = 150L
        private const val GRID_MAX_ATTEMPTS = 8
        private const val GRID_INIT_RESULT_DELAY_MS = 250L
        private const val ALBUM_TOOL_ID = "album"
        private const val TOOLBAR_VIEW_TAG = "HchatChatToolbarView"
        private const val TOOLBAR_HEIGHT_DP = 46
        private const val MEASURE_REFRESH_INTERVAL_MS = 500L
        private const val INSTALL_RETRY_DELAY_MS = 1500L
        private val DELAYED_REFRESH_DELAYS_MS = longArrayOf(300L, 900L, 1800L, 3500L)

        /** 存活运行时（弱引用）；设置页保存后通过 notifySettingsChanged 找到它们重建工具条。 */
        private val liveRuntimes =
            Collections.synchronizedMap(WeakHashMap<ChatToolbarRuntime, Boolean>())

        /** 设置保存后通知已安装的输入框重建工具栏。 */
        fun notifySettingsChanged(context: Context) {
            val snapshot = synchronized(liveRuntimes) { liveRuntimes.keys.toList() }
            HLog.d(TAG + " notifySettingsChanged: runtime=" + snapshot.size)
            Handler(Looper.getMainLooper()).post {
                snapshot.forEach { runtime ->
                    runCatching { runtime.onSettingsChanged() }.onFailure {
                        HLog.e(
                            TAG + " 设置变更处理异常: " + (it.message ?: ""),
                            it
                        )
                    }
                }
            }
        }
    }
}
