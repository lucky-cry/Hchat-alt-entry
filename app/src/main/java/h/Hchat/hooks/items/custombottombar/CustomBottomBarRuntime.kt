package h.Hchat.hooks.items.custombottombar

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.dexkit.DexMethodCache
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.preferences.HchatStorage
import h.Hchat.utils.KavaReflector
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

internal class CustomBottomBarRuntime(
private val hostContext: Context,
private val hostClassLoader: ClassLoader,
private var dexKitProvider: (() -> DexKitBridge)?,
private val logger: (String, Throwable?) -> Unit
) {
constructor(context: FeatureContext, logger: (String, Throwable?) -> Unit) : this(
    context.hostContext(),
    context.hostClassLoader(),
    { context.dexKitBridge() },
    logger
)

private val customPrefs = HchatStorage.preferences(hostContext, CustomBottomBarSettings.PREFS_NAME)
private val floatingPrefs = HchatStorage.preferences(hostContext, FloatingBottomBarSettings.PREFS_NAME)
private val methodPrefs = DexMethodCache.prefs(hostContext, METHOD_CACHE_PREFS)
private val knownViews = Collections.synchronizedMap(
    WeakHashMap<ViewGroup, WeakReference<Activity>>()
)
private val observedBottomTabs = Collections.synchronizedMap(
    WeakHashMap<ViewGroup, Unit>()
)
private val floatingHosts = Collections.synchronizedMap(
    WeakHashMap<ViewGroup, CustomBottomBarHost>()
)
private val nativeHosts = Collections.synchronizedMap(
    WeakHashMap<ViewGroup, NativeCustomBottomBarHost>()
)
private val originalBottomBlurHeights = Collections.synchronizedMap(
    WeakHashMap<View, Int>()
)
private val suppressedBottomBlurRoots = Collections.synchronizedMap(
    WeakHashMap<View, Unit>()
)
private val failedViews = Collections.synchronizedMap(WeakHashMap<ViewGroup, Unit>())

private val bottomTabClass by lazy {
    KavaReflector.loadClass(BOTTOM_TAB_CLASS, hostClassLoader)
}
private val getCurIdxMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_CUR_IDX)
}
private val setToMethod by lazy {
    KavaReflector.findMethod(
        bottomTabClass,
        SET_TO,
        Int::class.javaPrimitiveType!!
    )
}
private val getMainTabUnreadMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_MAIN_TAB_UNREAD)
}
private val getContactTabUnreadMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_CONTACT_TAB_UNREAD)
}
private val getFriendTabUnreadMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_FRIEND_TAB_UNREAD)
}
private val getShowFriendPointMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_SHOW_FRIEND_POINT)
}
private val getSettingsTabUnreadMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_SETTINGS_TAB_UNREAD)
}
private val getSettingsPointMethod by lazy {
    KavaReflector.findMethod(bottomTabClass, GET_SETTINGS_POINT)
}
@Volatile
private var frostedMembers: FrostedMembers? = null

@Volatile
private var frostedUnavailable = false
private val customPreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
    if (key in CUSTOM_CONFIG_KEYS) refreshKnownViews()
}
private val floatingPreferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
    if (key in FLOATING_CONFIG_KEYS) refreshKnownViews()
}

@Volatile
private var createHookInstalled = false

@Volatile
private var resumeHookInstalled = false

@Volatile
private var bottomTabStateHooksInstalled = false

@Volatile
private var bottomTabConstructorHooksInstalled = false

@Volatile
private var frostedDrawHookInstalled = false

@Volatile
private var lastLauncherActivity = WeakReference<Activity>(null)

private val bottomTabAttachListener = object : View.OnAttachStateChangeListener {
    override fun onViewAttachedToWindow(view: View) {
        applyObservedBottomTab(view as? ViewGroup)
    }

    override fun onViewDetachedFromWindow(view: View) = Unit
}

init {
    customPrefs.registerOnSharedPreferenceChangeListener(customPreferenceListener)
    floatingPrefs.registerOnSharedPreferenceChangeListener(floatingPreferenceListener)
}

fun attachDexKit(context: FeatureContext) {
    dexKitProvider = { context.dexKitBridge() }
}

fun destroy() {
    customPrefs.unregisterOnSharedPreferenceChangeListener(customPreferenceListener)
    floatingPrefs.unregisterOnSharedPreferenceChangeListener(floatingPreferenceListener)
    synchronized(knownViews) { knownViews.clear() }
    val observed = synchronized(observedBottomTabs) {
        observedBottomTabs.keys.toList().also { observedBottomTabs.clear() }
    }
    observed.forEach { it.removeOnAttachStateChangeListener(bottomTabAttachListener) }
    lastLauncherActivity = WeakReference<Activity>(null)
    val activeFloatingHosts = synchronized(floatingHosts) {
        floatingHosts.values.toList().also { floatingHosts.clear() }
    }
    val activeNativeHosts = synchronized(nativeHosts) {
        nativeHosts.values.toList().also { nativeHosts.clear() }
    }
    activeFloatingHosts.forEach(CustomBottomBarHost::restore)
    activeNativeHosts.forEach(NativeCustomBottomBarHost::restore)
    restoreAllBottomBlurAreas()
}

@Synchronized
fun install(allowDexSearch: Boolean): Boolean {
    val resumeInstalled = installLauncherResumeHook()
    val createInstalled = installMainTabCreateHook(allowDexSearch)
    val constructorHooksInstalled = installBottomTabConstructorHooks()
    val stateHooksInstalled = installBottomTabStateHooks()
    installFrostedDrawHook(finalAttempt = allowDexSearch)
    return resumeInstalled && createInstalled && constructorHooksInstalled && stateHooksInstalled
}

fun refreshCurrentActivity() {
    val current = WeChatApis.currentActivity()?.currentActivity()
    val target = current?.takeIf(::isLauncherActivity) ?: lastLauncherActivity.get()
    if (target == null || target.isFinishing || target.isDestroyed) return
    val decor = target.window?.decorView ?: return
    decor.post { applyFromActivity(target) }
}

private fun installBottomTabConstructorHooks(): Boolean {
    if (bottomTabConstructorHooksInstalled) return true
    val clazz = bottomTabClass ?: return false
    val constructors = KavaReflector.declaredConstructors(clazz)
    if (constructors.isEmpty()) return false
    return runCatching {
        constructors.forEach { constructor ->
            HookRegistry.get().hook(constructor, object : HookCallback {
                override fun after(param: HookParam) {
                    observeBottomTab(param.thisObject as? ViewGroup)
                }
            })
        }
        bottomTabConstructorHooksInstalled = true
        true
    }.getOrElse {
        logger("微信底栏构造 Hook 安装失败", it)
        false
    }
}

private fun installFrostedDrawHook(finalAttempt: Boolean) {
    if (frostedDrawHookInstalled) return
    val method = resolveFrostedMembers(finalAttempt)?.dispatchDraw
    if (method == null) {
        if (frostedUnavailable) frostedDrawHookInstalled = true
        return
    }
    runCatching {
        HookRegistry.get().hook(method, object : HookCallback {
            override fun before(param: HookParam) {
                val view = param.thisObject as? View ?: return
                if (!isBottomBlurSuppressed(view.rootView)) return
                clearBottomBlurView(view, invalidate = false)
            }
        })
        frostedDrawHookInstalled = true
    }.onFailure {
        logger("微信底部磨砂绘制 Hook 安装失败: ${method.toGenericString()}", it)
    }
}

private fun installBottomTabStateHooks(): Boolean {
    if (bottomTabStateHooksInstalled) return true
    val clazz = bottomTabClass ?: return false
    val exactSetTo = setToMethod ?: return false
    val methods = (KavaReflector.declaredMethods(clazz).filter(::isBottomTabStateUpdateMethod) +
        exactSetTo).distinctBy(Method::toGenericString)
    return runCatching {
        methods.forEach { method ->
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    val selectedIndex = if (method == exactSetTo) {
                        param.args.getOrNull(0) as? Int
                    } else {
                        null
                    }
                    syncFloatingHost(param.thisObject as? ViewGroup, selectedIndex)
                }
            })
        }
        bottomTabStateHooksInstalled = true
        true
    }.getOrElse {
        logger("微信底栏角标更新 Hook 安装失败", it)
        false
    }
}

private fun isBottomTabStateUpdateMethod(method: Method): Boolean {
    if (method.returnType != Void.TYPE ||
        !Modifier.isPublic(method.modifiers) ||
        Modifier.isStatic(method.modifiers) ||
        Modifier.isAbstract(method.modifiers)
    ) {
        return false
    }
    val parameters = method.parameterTypes
    return (parameters.size == 1 &&
        (parameters[0] == Int::class.javaPrimitiveType ||
            parameters[0] == Boolean::class.javaPrimitiveType)) ||
        (parameters.size == 2 &&
            parameters[0] == Boolean::class.javaPrimitiveType &&
            parameters[1] == String::class.java)
}

private fun syncFloatingHost(bottomTab: ViewGroup?, selectedIndex: Int? = null) {
    val target = bottomTab ?: return
    val host = synchronized(floatingHosts) { floatingHosts[target] }
    if (host == null) {
        applyObservedBottomTab(target)
        return
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        host.syncState(selectedIndex)
    } else {
        target.post { host.syncState(selectedIndex) }
    }
}

private fun installLauncherResumeHook(): Boolean {
    if (resumeHookInstalled) return true
    val launcherClass = KavaReflector.loadClass(LAUNCHER_UI_CLASS, hostClassLoader)
        ?: return false
    val onResume = KavaReflector.declaredMethods(launcherClass).singleOrNull {
        it.name == "onResume" &&
            it.returnType == Void.TYPE &&
            it.parameterTypes.isEmpty() &&
            !Modifier.isStatic(it.modifiers) &&
            !Modifier.isAbstract(it.modifiers)
    } ?: return false
    return runCatching {
        HookRegistry.get().hook(onResume, object : HookCallback {
            override fun after(param: HookParam) {
                applyFromActivity(param.thisObject as? Activity)
            }
        })
        resumeHookInstalled = true
        true
    }.getOrElse {
        logger("微信底栏恢复入口 Hook 安装失败", it)
        false
    }
}

private fun installMainTabCreateHook(allowDexSearch: Boolean): Boolean {
    if (createHookInstalled) return true
    val method = locateMainTabCreateMethod(allowDexSearch) ?: return false
    return runCatching {
        HookRegistry.get().hook(method, object : HookCallback {
            override fun after(param: HookParam) {
                applyFromActivity(findActivity(param.thisObject))
            }
        })
        createHookInstalled = true
        true
    }.getOrElse {
        logger("微信底栏创建入口 Hook 安装失败: ${method.toGenericString()}", it)
        false
    }
}

private fun locateMainTabCreateMethod(allowDexSearch: Boolean): Method? {
    val cacheKey = methodCacheKey()
    val cached = DexMethodCache.load(
        methodPrefs,
        cacheKey,
        hostClassLoader,
        CACHE_MAIN_TAB_CREATE
    )
    if (cached != null) {
        if (isMainTabCreateMethod(cached)) return cached
        DexMethodCache.clear(methodPrefs, cacheKey, CACHE_MAIN_TAB_CREATE)
    }
    val directMethod = locateKnownMainTabCreateMethod()
    if (directMethod != null) {
        DexMethodCache.save(methodPrefs, cacheKey, CACHE_MAIN_TAB_CREATE, directMethod)
        return directMethod
    }
    if (!allowDexSearch) return null

    val dexKit = dexKitProvider?.invoke() ?: return null
    val candidates = runCatching {
        dexKit.findMethod(
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        usingEqStrings(MAIN_TAB_LOG_TAG, MAIN_TAB_CREATE_LOG)
                    }
                )
            }
        ).mapNotNull { data ->
            runCatching { data.getMethodInstance(hostClassLoader) }.getOrNull()
        }.filter(::isMainTabCreateMethod)
            .distinctBy(Method::toGenericString)
    }.getOrElse {
        logger("定位微信底栏创建入口失败", it)
        emptyList()
    }

    val method = candidates.singleOrNull()
    if (method != null) {
        DexMethodCache.save(methodPrefs, cacheKey, CACHE_MAIN_TAB_CREATE, method)
    } else {
        DexMethodCache.clear(methodPrefs, cacheKey, CACHE_MAIN_TAB_CREATE)
        if (candidates.size > 1) {
            logger(
                "微信底栏创建入口定位结果不唯一: ${candidates.joinToString { it.toGenericString() }}",
                null
            )
        }
    }
    return method
}

private fun locateKnownMainTabCreateMethod(): Method? {
    val mainTabClass = KavaReflector.loadClass(MAIN_TAB_UI_CLASS, hostClassLoader)
        ?: return null
    return KavaReflector.declaredMethods(mainTabClass).singleOrNull {
        it.name == MAIN_TAB_CREATE_METHOD && isMainTabCreateMethod(it)
    }
}

private fun isMainTabCreateMethod(method: Method): Boolean {
    return method.declaringClass.name == MAIN_TAB_UI_CLASS &&
        method.returnType == Void.TYPE &&
        method.parameterTypes.isEmpty() &&
        !Modifier.isStatic(method.modifiers) &&
        !Modifier.isAbstract(method.modifiers)
}

private fun findActivity(owner: Any?): Activity? {
    if (owner is Activity) return owner
    if (owner is Context) {
        var context: Context? = owner
        while (context is ContextWrapper) {
            if (context is Activity) return context
            val base = context.baseContext
            if (base === context) break
            context = base
        }
    }
    val target = owner ?: return null
    var current: Class<*>? = target.javaClass
    while (current != null && current != Any::class.java) {
        KavaReflector.declaredFields(current).firstOrNull { field ->
            !Modifier.isStatic(field.modifiers) && Activity::class.java.isAssignableFrom(field.type)
        }?.let { field ->
            return KavaReflector.readField(field, target) as? Activity
        }
        current = current.superclass
    }
    return null
}

private fun applyFromActivity(activity: Activity?) {
    val target = activity ?: return
    if (!isLauncherActivity(target) || target.isFinishing || target.isDestroyed) return
    lastLauncherActivity = WeakReference(target)
    val root = target.window?.decorView ?: return
    val bottomTab = findBottomTab(root) ?: return
    applyBottomTab(target, bottomTab)
}

private fun applyBottomTab(activity: Activity, bottomTab: ViewGroup) {
    lastLauncherActivity = WeakReference(activity)
    cleanupDetachedHosts(bottomTab)
    synchronized(knownViews) { knownViews[bottomTab] = WeakReference(activity) }
    configureBottomTab(activity, bottomTab)
}

private fun observeBottomTab(bottomTab: ViewGroup?) {
    val target = bottomTab ?: return
    val added = synchronized(observedBottomTabs) {
        if (observedBottomTabs.containsKey(target)) false else {
            observedBottomTabs[target] = Unit
            true
        }
    }
    if (added) target.addOnAttachStateChangeListener(bottomTabAttachListener)
    applyObservedBottomTab(target)
}

private fun applyObservedBottomTab(bottomTab: ViewGroup?) {
    val target = bottomTab ?: return
    val apply = apply@{
        if (!target.isAttachedToWindow) return@apply
        val activity = findActivity(target.context)
            ?: lastLauncherActivity.get()?.takeIf { target.rootView === it.window?.decorView }
            ?: return@apply
        applyBottomTab(activity, target)
    }
    if (Looper.myLooper() == Looper.getMainLooper()) apply() else target.post { apply() }
}

private fun isLauncherActivity(activity: Activity): Boolean {
    return activity.javaClass.name == LAUNCHER_UI_CLASS
}

private fun cleanupDetachedHosts(current: ViewGroup) {
    val staleFloating = synchronized(floatingHosts) {
        floatingHosts.entries
            .filter { (view, _) -> view !== current && !view.isAttachedToWindow }
            .map { (view, host) -> view to host }
            .onEach { (view, _) -> floatingHosts.remove(view) }
            .map { it.second }
    }
    val staleNative = synchronized(nativeHosts) {
        nativeHosts.entries
            .filter { (view, _) -> view !== current && !view.isAttachedToWindow }
            .map { (view, host) -> view to host }
            .onEach { (view, _) -> nativeHosts.remove(view) }
            .map { it.second }
    }
    staleFloating.forEach(CustomBottomBarHost::restore)
    staleNative.forEach(NativeCustomBottomBarHost::restore)
}

private fun findBottomTab(view: View): ViewGroup? {
    if (view.javaClass.name == BOTTOM_TAB_CLASS) return view as? ViewGroup
    if (view !is ViewGroup) return null
    for (index in 0 until view.childCount) {
        findBottomTab(view.getChildAt(index))?.let { return it }
    }
    return null
}

private fun configureBottomTab(activity: Activity, bottomTab: ViewGroup) {
    val customEnabled = isCustomEnabled()
    val floatingEnabled = !customEnabled && isFloatingEnabled()
    if (!customEnabled && !floatingEnabled) {
        synchronized(floatingHosts) { floatingHosts.remove(bottomTab) }?.restore()
        synchronized(nativeHosts) { nativeHosts.remove(bottomTab) }?.restore()
        synchronized(failedViews) { failedViews.remove(bottomTab) }
        restoreBottomBlurAreas(bottomTab.rootView)
        return
    }

    if (customEnabled) {
        synchronized(floatingHosts) { floatingHosts.remove(bottomTab) }?.restore()
        configureNativeBottomTab(activity, bottomTab, readNativeConfig())
        return
    }

    synchronized(nativeHosts) { nativeHosts.remove(bottomTab) }?.restore()
    val config = readFloatingConfig()
    val active = synchronized(floatingHosts) { floatingHosts[bottomTab] }
    if (active?.updateConfig(config) == true) return
    if (active != null) {
        synchronized(floatingHosts) {
            if (floatingHosts[bottomTab] === active) floatingHosts.remove(bottomTab)
        }
        active.restore()
    }

    val parent = bottomTab.parent as? FrameLayout
    val sourceView = parent?.let { findContentSource(it, bottomTab) }
    val clickListener = findBottomTabClickListener(bottomTab)
    val missing = buildList {
        if (parent == null) add("悬浮父容器")
        if (sourceView == null) add("内容视图")
        if (clickListener == null) add("原生点击监听")
        if (getCurIdxMethod == null) add(GET_CUR_IDX)
        if (getMainTabUnreadMethod == null) add(GET_MAIN_TAB_UNREAD)
        if (getContactTabUnreadMethod == null) add(GET_CONTACT_TAB_UNREAD)
        if (getFriendTabUnreadMethod == null) add(GET_FRIEND_TAB_UNREAD)
        if (getShowFriendPointMethod == null) add(GET_SHOW_FRIEND_POINT)
        if (getSettingsTabUnreadMethod == null) add(GET_SETTINGS_TAB_UNREAD)
        if (getSettingsPointMethod == null) add(GET_SETTINGS_POINT)
    }
    if (missing.isNotEmpty()) {
        val firstFailure = synchronized(failedViews) {
            if (failedViews.containsKey(bottomTab)) false else {
                failedViews[bottomTab] = Unit
                true
            }
        }
        if (firstFailure) logger("无法接管微信底栏，缺少: ${missing.joinToString()}", null)
        return
    }

    var createdHost: CustomBottomBarHost? = null
    val host = runCatching {
        CustomBottomBarHost(
            activity = activity,
            bottomTab = bottomTab,
            parent = parent!!,
            sourceView = sourceView!!,
            clickListener = clickListener!!,
            getCurIdxMethod = getCurIdxMethod!!,
            getMainTabUnreadMethod = getMainTabUnreadMethod!!,
            getContactTabUnreadMethod = getContactTabUnreadMethod!!,
            getFriendTabUnreadMethod = getFriendTabUnreadMethod!!,
            getShowFriendPointMethod = getShowFriendPointMethod!!,
            getSettingsTabUnreadMethod = getSettingsTabUnreadMethod!!,
            getSettingsPointMethod = getSettingsPointMethod!!,
            initialConfig = config,
            clearBottomBlur = ::clearBottomBlurAreas,
            restoreBottomBlur = ::restoreBottomBlurAreas,
            logger = logger,
            onRestored = {
                synchronized(floatingHosts) {
                    if (floatingHosts[bottomTab] === createdHost) floatingHosts.remove(bottomTab)
                }
                if (bottomTab.isAttachedToWindow && (isCustomEnabled() || isFloatingEnabled())) {
                    runAfterCurrentFrame(bottomTab) { configureBottomTab(activity, bottomTab) }
                }
            }
        )
    }.getOrElse {
        logger("自定义底栏宿主创建失败", it)
        return
    }
    createdHost = host
    if (host.install()) {
        synchronized(floatingHosts) { floatingHosts[bottomTab] = host }
        synchronized(failedViews) { failedViews.remove(bottomTab) }
    }
}

private fun configureNativeBottomTab(
    activity: Activity,
    bottomTab: ViewGroup,
    config: NativeCustomBottomBarConfig
) {
    val active = synchronized(nativeHosts) { nativeHosts[bottomTab] }
    if (active?.config == config && active.isApplied()) {
        if (active.enforce()) return
    }
    if (active != null) {
        synchronized(nativeHosts) {
            if (nativeHosts[bottomTab] === active) nativeHosts.remove(bottomTab)
        }
        active.restore()
    }
    var createdHost: NativeCustomBottomBarHost? = null
    val host = NativeCustomBottomBarHost(
        activity = activity,
        bottomTab = bottomTab,
        config = config,
        clearBottomBlur = ::clearBottomBlurAreas,
        restoreBottomBlur = ::restoreBottomBlurAreas,
        logger = logger,
        onRestored = {
            synchronized(nativeHosts) {
                if (nativeHosts[bottomTab] === createdHost) nativeHosts.remove(bottomTab)
            }
        }
    )
    createdHost = host
    if (host.install()) {
        synchronized(nativeHosts) { nativeHosts[bottomTab] = host }
        synchronized(failedViews) { failedViews.remove(bottomTab) }
    }
}

private fun findContentSource(parent: ViewGroup, bottomTab: ViewGroup): View? {
    return (0 until parent.childCount)
        .map(parent::getChildAt)
        .filter { it !== bottomTab && it.visibility != View.GONE }
        .maxByOrNull { view ->
            val width = view.width.coerceAtLeast(view.measuredWidth).coerceAtLeast(1)
            val height = view.height.coerceAtLeast(view.measuredHeight).coerceAtLeast(1)
            width.toLong() * height.toLong()
        }
}

private fun findBottomTabClickListener(bottomTab: ViewGroup): View.OnClickListener? {
    val listeners = ArrayList<View.OnClickListener>()
    var current: Class<*>? = bottomTab.javaClass
    while (current != null && current != Any::class.java) {
        KavaReflector.declaredFields(current).forEach { field ->
            if (!Modifier.isStatic(field.modifiers) &&
                View.OnClickListener::class.java.isAssignableFrom(field.type)
            ) {
                val listener = KavaReflector.readField(field, bottomTab) as? View.OnClickListener
                if (listener != null && listeners.none { it === listener }) listeners += listener
            }
        }
        current = current.superclass
    }
    return listeners.singleOrNull()
}

private fun clearBottomBlurAreas(root: View) {
    val alreadySuppressed = synchronized(suppressedBottomBlurRoots) {
        val present = suppressedBottomBlurRoots.containsKey(root)
        suppressedBottomBlurRoots[root] = Unit
        present
    }
    if (alreadySuppressed && frostedDrawHookInstalled) return
    val targetClass = resolveFrostedMembers(finalAttempt = false)?.clazz ?: return
    val frostedViews = ArrayList<View>()
    collectFrostedContentViews(root, targetClass, frostedViews)
    frostedViews.forEach { clearBottomBlurView(it, invalidate = true) }
}

private fun clearBottomBlurView(view: View, invalidate: Boolean) {
    val members = resolveFrostedMembers(finalAttempt = false) ?: return
    val current = KavaReflector.invoke(members.getBottomBlurAreaHeight, view) as? Int ?: return
    if (current > 0) {
        synchronized(originalBottomBlurHeights) {
            val saved = originalBottomBlurHeights[view]
            if (saved == null || saved <= 0) originalBottomBlurHeights[view] = current
        }
    }
    if (current != 0 &&
        KavaReflector.invokeSuccessfully(members.setBottomBlurAreaHeight, view, 0) &&
        invalidate
    ) {
        view.invalidate()
    }
}

private fun restoreBottomBlurAreas(root: View) {
    synchronized(suppressedBottomBlurRoots) { suppressedBottomBlurRoots.remove(root) }
    val entries = synchronized(originalBottomBlurHeights) {
        originalBottomBlurHeights.entries
            .filter { (view, _) -> view.rootView === root }
            .map { it.key to it.value }
            .also { restored -> restored.forEach { originalBottomBlurHeights.remove(it.first) } }
    }
    entries.forEach { (view, height) ->
        if (writeBottomBlurAreaHeight(view, height)) view.invalidate()
    }
}

private fun restoreAllBottomBlurAreas() {
    synchronized(suppressedBottomBlurRoots) { suppressedBottomBlurRoots.clear() }
    val entries = synchronized(originalBottomBlurHeights) {
        originalBottomBlurHeights.entries.map { it.key to it.value }
            .also { originalBottomBlurHeights.clear() }
    }
    entries.forEach { (view, height) ->
        val restore = {
            if (writeBottomBlurAreaHeight(view, height)) view.invalidate()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) restore() else view.post { restore() }
    }
}

private fun collectFrostedContentViews(
    view: View,
    targetClass: Class<*>,
    output: MutableList<View>
) {
    if (targetClass.isInstance(view)) {
        output += view
        return
    }
    if (view !is ViewGroup) return
    for (index in 0 until view.childCount) {
        collectFrostedContentViews(view.getChildAt(index), targetClass, output)
    }
}

private fun writeBottomBlurAreaHeight(view: View, height: Int): Boolean {
    val method = resolveFrostedMembers(finalAttempt = false)?.setBottomBlurAreaHeight ?: return false
    return KavaReflector.invokeSuccessfully(method, view, height)
}

@Synchronized
private fun resolveFrostedMembers(finalAttempt: Boolean): FrostedMembers? {
    frostedMembers?.let { return it }
    if (frostedUnavailable) return null
    val clazz = KavaReflector.loadClass(FROSTED_CONTENT_VIEW_CLASS, hostClassLoader)
    if (clazz == null) {
        if (finalAttempt) frostedUnavailable = true
        return null
    }
    val getHeight = KavaReflector.findMethod(clazz, GET_BOTTOM_BLUR_AREA_HEIGHT)
    val setHeight = KavaReflector.findMethod(
        clazz,
        SET_BOTTOM_BLUR_AREA_HEIGHT,
        Int::class.javaPrimitiveType!!
    )
    val dispatchDraw = KavaReflector.findMethod(clazz, DISPATCH_DRAW, Canvas::class.java)
    if (getHeight == null || setHeight == null || dispatchDraw == null) {
        if (finalAttempt) frostedUnavailable = true
        return null
    }
    return FrostedMembers(clazz, getHeight, setHeight, dispatchDraw).also {
        frostedMembers = it
    }
}

private fun refreshKnownViews() {
    val entries = synchronized(knownViews) {
        knownViews.entries.mapNotNull { (view, activity) ->
            activity.get()?.let { view to it }
        }
    }
    entries.forEach { (view, activity) ->
        runAfterCurrentFrame(view) { configureBottomTab(activity, view) }
    }
    refreshCurrentActivity()
}

private fun runAfterCurrentFrame(view: View, action: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        view.postOnAnimation { action() }
    } else {
        view.post { view.postOnAnimation { action() } }
    }
}

private fun isBottomBlurSuppressed(root: View): Boolean {
    return synchronized(suppressedBottomBlurRoots) {
        suppressedBottomBlurRoots.containsKey(root)
    }
}

private fun isCustomEnabled(): Boolean = customPrefs.getBoolean(
    CustomBottomBarSettings.KEY_ENABLE,
    CustomBottomBarSettings.DEFAULT_ENABLE
)

private fun isFloatingEnabled(): Boolean = floatingPrefs.getBoolean(
    FloatingBottomBarSettings.KEY_ENABLE,
    FloatingBottomBarSettings.DEFAULT_ENABLE
) && floatingPrefs.getString(
    FloatingBottomBarSettings.KEY_STYLE,
    FloatingBottomBarSettings.LEGACY_STYLE_FLOATING
) == FloatingBottomBarSettings.LEGACY_STYLE_FLOATING

private fun readFloatingConfig(): CustomBottomBarConfig {
    return CustomBottomBarConfig(
        glass = floatingPrefs.getBoolean(
            FloatingBottomBarSettings.KEY_GLASS,
            FloatingBottomBarSettings.DEFAULT_GLASS
        ),
        blurRadius = FloatingBottomBarSettings.normalizeBlurRadius(
            floatingPrefs.getInt(
                FloatingBottomBarSettings.KEY_BLUR_RADIUS,
                FloatingBottomBarSettings.DEFAULT_BLUR_RADIUS
            )
        ),
        hideLabels = floatingPrefs.getBoolean(
            FloatingBottomBarSettings.KEY_HIDE_LABELS,
            FloatingBottomBarSettings.DEFAULT_HIDE_LABELS
        ),
        showBadges = floatingPrefs.getBoolean(
            FloatingBottomBarSettings.KEY_SHOW_BADGES,
            FloatingBottomBarSettings.DEFAULT_SHOW_BADGES
        ),
        vibrationEnabled = floatingPrefs.getBoolean(
            FloatingBottomBarSettings.KEY_VIBRATION_ENABLED,
            FloatingBottomBarSettings.DEFAULT_VIBRATION_ENABLED
        ),
        vibrationStrength = FloatingBottomBarSettings.normalizeVibrationStrength(
            floatingPrefs.getInt(
                FloatingBottomBarSettings.KEY_VIBRATION_STRENGTH,
                FloatingBottomBarSettings.DEFAULT_VIBRATION_STRENGTH
            )
        )
    )
}

private fun readNativeConfig(): NativeCustomBottomBarConfig {
    return NativeCustomBottomBarConfig(
        modifyIcons = customPrefs.getBoolean(
            CustomBottomBarSettings.KEY_MODIFY_ICONS,
            CustomBottomBarSettings.DEFAULT_MODIFY_ICONS
        ),
        modifyTitles = customPrefs.getBoolean(
            CustomBottomBarSettings.KEY_MODIFY_TITLES,
            CustomBottomBarSettings.DEFAULT_MODIFY_TITLES
        ),
        hideTitles = customPrefs.getBoolean(
            CustomBottomBarSettings.KEY_HIDE_TITLES,
            CustomBottomBarSettings.DEFAULT_HIDE_TITLES
        ),
        hideBar = customPrefs.getBoolean(
            CustomBottomBarSettings.KEY_HIDE_BAR,
            CustomBottomBarSettings.DEFAULT_HIDE_BAR
        ),
        titles = CustomBottomBarSettings.TITLE_KEYS.mapIndexed { index, key ->
            CustomBottomBarSettings.normalizeTitle(index, customPrefs.getString(key, null))
        },
        iconPaths = CustomBottomBarSettings.ICON_KEYS.map { key ->
            customPrefs.getString(key, null)?.trim().orEmpty()
        }
    )
}

private fun methodCacheKey(): String {
    return DexMethodCache.runtimeKey(hostContext, hostClassLoader)
        .takeIf(String::isNotBlank)
        ?.let { "$it|$CACHE_SCHEMA" }
        .orEmpty()
}

internal data class FrostedMembers(
    val clazz: Class<*>,
    val getBottomBlurAreaHeight: Method,
    val setBottomBlurAreaHeight: Method,
    val dispatchDraw: Method
)

private companion object {
    const val METHOD_CACHE_PREFS = "Hchat_custom_bottom_bar_method_cache"
    const val CACHE_SCHEMA = "custom_bottom_bar_v1_main_tab"
    const val CACHE_MAIN_TAB_CREATE = "main_tab_create_method"
    const val MAIN_TAB_CREATE_METHOD = "d"
    const val LAUNCHER_UI_CLASS = "com.tencent.mm.ui.LauncherUI"
    const val MAIN_TAB_UI_CLASS = "com.tencent.mm.ui.MainTabUI"
    const val BOTTOM_TAB_CLASS = "com.tencent.mm.ui.LauncherUIBottomTabView"
    const val FROSTED_CONTENT_VIEW_CLASS = "com.tencent.mm.ui.FrostedContentView"
    const val GET_BOTTOM_BLUR_AREA_HEIGHT = "getBottomBlurAreaHeight"
    const val SET_BOTTOM_BLUR_AREA_HEIGHT = "setBottomBlurAreaHeight"
    const val DISPATCH_DRAW = "dispatchDraw"
    const val GET_CUR_IDX = "getCurIdx"
    const val SET_TO = "setTo"
    const val GET_MAIN_TAB_UNREAD = "getMainTabUnread"
    const val GET_CONTACT_TAB_UNREAD = "getContactTabUnread"
    const val GET_FRIEND_TAB_UNREAD = "getFriendTabUnread"
    const val GET_SHOW_FRIEND_POINT = "getShowFriendPoint"
    const val GET_SETTINGS_TAB_UNREAD = "getSettingsTabUnread"
    const val GET_SETTINGS_POINT = "getSettingsPoint"
    const val MAIN_TAB_LOG_TAG = "MicroMsg.LauncherUI.MainTabUI"
    const val MAIN_TAB_CREATE_LOG = "doOnCreate"

    val CUSTOM_CONFIG_KEYS = setOf(
        CustomBottomBarSettings.KEY_ENABLE,
        CustomBottomBarSettings.KEY_MODIFY_ICONS,
        CustomBottomBarSettings.KEY_MODIFY_TITLES,
        CustomBottomBarSettings.KEY_HIDE_TITLES,
        CustomBottomBarSettings.KEY_HIDE_BAR,
        *CustomBottomBarSettings.TITLE_KEYS.toTypedArray(),
        *CustomBottomBarSettings.ICON_KEYS.toTypedArray()
    )
    val FLOATING_CONFIG_KEYS = setOf(
        FloatingBottomBarSettings.KEY_ENABLE,
        FloatingBottomBarSettings.KEY_STYLE,
        FloatingBottomBarSettings.KEY_GLASS,
        FloatingBottomBarSettings.KEY_BLUR_RADIUS,
        FloatingBottomBarSettings.KEY_HIDE_LABELS,
        FloatingBottomBarSettings.KEY_SHOW_BADGES,
        FloatingBottomBarSettings.KEY_VIBRATION_ENABLED,
        FloatingBottomBarSettings.KEY_VIBRATION_STRENGTH
    )
}
}
