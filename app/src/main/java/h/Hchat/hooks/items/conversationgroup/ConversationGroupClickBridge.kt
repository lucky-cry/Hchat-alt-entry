package h.Hchat.hooks.items.conversationgroup

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.recyclerview.widget.RecyclerView
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 8.0.80 首页是 RecyclerView；分组运行时在部分机型上会卡在首页投影定位，
 * 这里单独装一个最小点击桥，保证已存在的虚拟分组行能进入分组页，
 * 而不是把 wxid_hchat_group_... 当普通联系人打开。
 */
internal object ConversationGroupClickBridge {
    private const val TAG = "[Hchat:ConversationGroup]"
    private const val VIRTUAL_PREFIX = "wxid_hchat_group_"
    private const val CHATTING_UI = "com.tencent.mm.ui.chatting.ChattingUI"
    private const val CHAT_USER = "Chat_User"

    private val installedViews = Collections.newSetFromMap(WeakHashMap<RecyclerView, Boolean>())
    private val activeOverlays = Collections.synchronizedMap(WeakHashMap<Activity, View>())
    private val backCallbacks = Collections.synchronizedMap(
        WeakHashMap<Activity, OnBackPressedCallback>()
    )
    private val backGuardUntil = Collections.synchronizedMap(WeakHashMap<Activity, Long>())
    private val activeGroupTalkers = Collections.synchronizedMap(WeakHashMap<Activity, String>())
    private val closedGroupPages = Collections.synchronizedMap(WeakHashMap<Activity, Boolean>())
    private val pendingUserTalkers = Collections.synchronizedSet(HashSet<String>())
    private val nativeGroupTalkers = Collections.synchronizedSet(HashSet<String>())
    private val pendingChattingFinish = Collections.synchronizedSet(HashSet<Activity>())
    private val nativeGroupOpenAt = Collections.synchronizedMap(HashMap<String, Long>())
    @Volatile private var nativeGroupReturnGuardUntil = 0L
    private val avatarClient by lazy { OkHttpClient() }
    private val avatarCache = ConcurrentHashMap<String, Bitmap>()
    private val avatarExecutor = Executors.newFixedThreadPool(2)
    @Volatile private var installed = false

    /** 在 ModuleEntry.bootstrap 阶段调用：早于微信首页 RecyclerView 创建。 */
    fun installEarly(classLoader: ClassLoader): Boolean {
        if (installed) return true
        val recyclerClass = KavaReflector.loadClass(
            "androidx.recyclerview.widget.RecyclerView",
            classLoader
        ) ?: return false
        var ok = false
        KavaReflector.declaredConstructors(recyclerClass).forEach { ctor ->
            if (runCatching {
                    HookRegistry.get().hook(ctor, object : HookCallback {
                        override fun after(param: HookParam) {
                            (param.thisObject as? RecyclerView)?.let(::attach)
                        }
                    })
                }.isSuccess
            ) ok = true
        }
        // 记录真实点击过的虚拟分组行。微信 8.0.80 的首页点击不一定走
        // 我们的 OnItemTouchListener，因此额外在 RecyclerView 触摸分发层兜底。
        listOf("dispatchTouchEvent", "onTouchEvent").forEach { name ->
            KavaReflector.declaredMethods(recyclerClass).firstOrNull {
                it.name == name && it.parameterTypes.size == 1
            }?.let { touchMethod ->
                runCatching {
                    HookRegistry.get().hook(touchMethod, object : HookCallback {
                        override fun before(param: HookParam) {
                            val rv = param.thisObject as? RecyclerView ?: return
                            val event = param.args?.getOrNull(0) as? MotionEvent ?: return
                            if (event.action != MotionEvent.ACTION_UP) return
                            markPendingGroupTouch(rv, event)
                        }
                    })
                }
            }
        }
        val setAdapter = KavaReflector.declaredMethods(recyclerClass).firstOrNull {
            it.name == "setAdapter" && it.parameterTypes.size == 1
        }
        if (setAdapter != null && runCatching {
                HookRegistry.get().hook(setAdapter, object : HookCallback {
                    override fun after(param: HookParam) {
                        (param.thisObject as? RecyclerView)?.let(::attach)
                    }
                })
            }.isSuccess
        ) ok = true
        // 8.0.80 首页可能仍保留 b3.onItemClick 作为兼容点击入口。
        val legacyClickClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.conversation.b3",
            classLoader
        )
        val legacyClick = legacyClickClass?.let { clazz ->
            KavaReflector.declaredMethods(clazz).firstOrNull {
                it.name == "onItemClick" &&
                    it.parameterTypes.size == 4 &&
                    it.parameterTypes[2] == java.lang.Integer.TYPE
            }
        }
        val legacyInstalled = legacyClick?.let { method ->
            runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun before(param: HookParam) {
                        val adapter = param.args?.getOrNull(0) as? android.widget.AdapterView<*> ?: return
                        val position = (param.args?.getOrNull(2) as? Int) ?: return
                        val item = runCatching { adapter.getItemAtPosition(position) }.getOrNull() ?: return
                        val talker = virtualTalker(item) ?: return
                        HLog.e("$TAG 旧点击入口命中: talker=$talker")
                        val activity = findActivity(adapter.context) ?: return
                        param.result = null
                        openGroup(activity, talker)
                    }
                })
            }.isSuccess
        } ?: false
        if (ok || legacyInstalled) installed = true
        HLog.e("$TAG 点击桥早期安装: ctor/setAdapter=$ok legacy=$legacyInstalled")
        return ok || legacyInstalled
    }

    /**
     * 在 Activity.startActivity 阶段把“虚拟分组 -> ChattingUI”的 Intent 直接改写成
     * 原生分组页，避免先创建 ChattingUI 再 finish 时微信组件尚未初始化导致 onDestroy 崩溃。
     * 脚本/其他插件通过 startActivity 打开分组时也走这里。
     */
    fun installIntentRedirect(classLoader: ClassLoader): Boolean {
        val activityClass = KavaReflector.loadClass("android.app.Activity", classLoader) ?: return false
        var installed = false
        KavaReflector.declaredMethods(activityClass).forEach { method ->
            if (method.name != "startActivity" && method.name != "startActivityForResult") return@forEach
            if (method.parameterTypes.isEmpty() ||
                method.parameterTypes[0] != Intent::class.java
            ) return@forEach
            runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun before(param: HookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val intent = param.args?.getOrNull(0) as? Intent ?: return
                        if (intent.component?.className != CHATTING_UI) return
                        val talker = intent.getStringExtra(CHAT_USER)
                            ?: intent.getStringExtra("Contact_User")
                            ?: return
                        if (!talker.startsWith(VIRTUAL_PREFIX)) return
                        intent.setClassName(
                            activity.packageName,
                            "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
                        )
                        intent.putExtra("Contact_User", talker)
                        HLog.e("$TAG 启动前重定向虚拟分组: talker=$talker")
                    }
                })
                installed = true
            }
        }
        if (installed) HLog.e("$TAG 分组 Intent 启动重定向已安装")
        return installed
    }

    /** 虚拟分组被当普通会话打开时，ChattingUI 直接转去原生分组页。 */
    fun installChattingRedirect(classLoader: ClassLoader): Boolean {
        val chattingClass = KavaReflector.loadClass(CHATTING_UI, classLoader) ?: return false
        var owner: Class<*>? = chattingClass
        var onCreate: java.lang.reflect.Method? = null
        var onResume: java.lang.reflect.Method? = null
        while (owner != null && (onCreate == null || onResume == null)) {
            if (onCreate == null) {
                onCreate = KavaReflector.declaredMethods(owner).firstOrNull {
                    it.name == "onCreate" && it.parameterTypes.size == 1
                }
            }
            if (onResume == null) {
                onResume = KavaReflector.declaredMethods(owner).firstOrNull {
                    it.name == "onResume" && it.parameterTypes.isEmpty()
                }
            }
            owner = owner.superclass
        }
        if (onCreate == null) {
            HLog.e("$TAG 找不到 ChattingUI.onCreate")
            return false
        }
        var installed = false
        if (onResume != null) {
            installed = runCatching {
                HookRegistry.get().hook(onResume, object : HookCallback {
                    override fun after(param: HookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (pendingChattingFinish.remove(activity)) {
                            HLog.e("$TAG ChattingUI 已初始化，安全结束兜底页面")
                            activity.finish()
                        }
                    }
                })
                true
            }.getOrDefault(false)
        }
        installed = runCatching {
            HookRegistry.get().hook(onCreate, object : HookCallback {
                override fun after(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val talker = activity.intent?.getStringExtra(CHAT_USER) ?: return
                    if (!talker.startsWith(VIRTUAL_PREFIX)) return
                    pendingUserTalkers.add(talker)
                    HLog.e("$TAG 拦截虚拟分组会话: talker=$talker")
                    runCatching {
                        activity.startActivity(
                            Intent().setClassName(
                                activity,
                                "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
                            ).putExtra("Contact_User", talker)
                        )
                        // 不能在 onCreate 后立即 finish：ChattingUI 的组件还没初始化，
                        // onDestroy 会空指针。等 onResume 后再安全结束。
                        pendingChattingFinish.add(activity)
                        if (onResume == null) {
                            activity.window?.decorView?.postDelayed({
                                if (pendingChattingFinish.remove(activity) && !activity.isFinishing) {
                                    activity.finish()
                                }
                            }, 1500L)
                        }
                    }.onFailure {
                        HLog.e("$TAG 转原生分组页失败: ${it.message}", it)
                    }
                }
            })
            installed = true
            true
        }.getOrDefault(installed)
        return installed
    }

    /** 测试版诊断：记录分组相关 Activity 的真实生命周期和 finish 调用。 */
    fun installActivityDiagnostics(classLoader: ClassLoader): Boolean {
        val activityClass = KavaReflector.loadClass("android.app.Activity", classLoader) ?: return false
        var installed = false
        listOf("performResume", "performPause", "performDestroy", "finish").forEach { name ->
            val eventName = name
            val method = KavaReflector.declaredMethods(activityClass).firstOrNull {
                it.name == eventName && it.parameterTypes.isEmpty()
            } ?: return@forEach
            runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun after(param: HookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val className = activity.javaClass.name
                        if (className.contains("ConvBoxServiceConversationUI") ||
                            className.contains("chatting.ChattingUI") ||
                            className.contains("ui.LauncherUI")
                        ) {
                            HLog.e("$TAG [Diag] Activity $eventName: $className " +
                                "finishing=${activity.isFinishing} destroyed=${activity.isDestroyed}")
                            if (eventName == "finish" &&
                                className.contains("ConvBoxServiceConversationUI")
                            ) {
                                nativeGroupReturnGuardUntil = System.currentTimeMillis() + 2500L
                            }
                        }
                    }
                })
                installed = true
            }
        }
        return installed
    }

    /**
     * 通用 Fragment 观察器：不依赖具体聊天 Fragment 混淆名。
     * 任何 Fragment 的字段里出现虚拟 talker 时，直接跳原生分组页并移除该 Fragment。
     */
    fun installFragmentWatcher(classLoader: ClassLoader): Boolean {
        val fragmentClass = KavaReflector.loadClass(
            "androidx.fragment.app.Fragment",
            classLoader
        ) ?: return false
        val onResume = KavaReflector.declaredMethods(fragmentClass).firstOrNull {
            it.name == "onResume" && it.parameterTypes.isEmpty()
        } ?: return false
        return runCatching {
            HookRegistry.get().hook(onResume, object : HookCallback {
                override fun after(param: HookParam) {
                    val fragment = param.thisObject ?: return
                    val fragmentActivity = KavaReflector.invokeMethod(fragment, "getActivity") as? Activity
                    if (fragmentActivity != null && activeOverlays.containsKey(fragmentActivity)) {
                        ensureBackCallback(fragmentActivity)
                    }
                    val talker = findVirtualField(fragment) ?: return
                    val activity = KavaReflector.invokeMethod(fragment, "getActivity") as? Activity
                        ?: return
                    HLog.e(
                        "$TAG [Diag] Fragment命中: fragment=${fragment.javaClass.name} " +
                            "activity=${activity.javaClass.name} talker=$talker " +
                            "added=${isFragmentAdded(fragment)} resumed=${isFragmentResumed(fragment)}"
                    )
                    // ConvBoxServiceConversationUI 本身就是微信原生分组会话页：
                    // 让原生列表负责滑动、排序、预览和头像样式，不能再盖自绘浮层。
                    if (fragment.javaClass.name.startsWith(
                            "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
                        )
                    ) {
                        nativeGroupTalkers.add(talker)
                        HLog.e("$TAG 原生分组页使用原生列表: talker=$talker")
                        return@after
                    }
                    // ConvBoxServiceConversationUI 内部也可能挂载 ChattingUIFragment；
                    // 此时属于原生分组页自身，不能移除，也不能重定向。
                    if (activity.javaClass.name.contains("ConvBoxServiceConversationUI")) {
                        nativeGroupTalkers.add(talker)
                        HLog.e("$TAG 原生分组页内部 Fragment，跳过处理: fragment=${fragment.javaClass.name} talker=$talker")
                        return@after
                    }
                    // 已经走过原生分组页的虚拟分组，后续不要再回退到自绘浮层。
                    if (talker in nativeGroupTalkers &&
                        fragment.javaClass.name == "com.tencent.mm.ui.chatting.ChattingUIFragment"
                    ) {
                        HLog.e("$TAG 已使用原生分组页，重定向 ChattingUIFragment: talker=$talker")
                        openNativeGroup(activity, talker)
                        finishUnderlyingVirtualChat(activity, fragment)
                        return@after
                    }
                    // 统一走原生分组列表：不再创建自绘浮层。
                    HLog.e("$TAG 虚拟分组转原生列表: fragment=${fragment.javaClass.name} talker=$talker")
                    openNativeGroup(activity, talker)
                    finishUnderlyingVirtualChat(activity, fragment)
                }
            })
        }.isSuccess
    }

    /** 在 Activity 分发层吃掉系统返回，避免继续退出桌面。 */
    fun installDispatchBackHook(classLoader: ClassLoader): Boolean {
        val launcherClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.LauncherUI",
            classLoader
        ) ?: return false
        val dispatchKey = KavaReflector.declaredMethods(launcherClass).firstOrNull {
            it.name == "dispatchKeyEvent" && it.parameterTypes.size == 1
        } ?: return false
        return runCatching {
            HookRegistry.get().hook(dispatchKey, object : HookCallback {
                override fun before(param: HookParam) {
                    val event = param.args?.getOrNull(0) as? android.view.KeyEvent ?: return
                    if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                        val activity = param.thisObject as? Activity ?: return
                        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                            if (removeGroupPage(activity)) {
                                HLog.e("$TAG dispatch 返回键接管")
                                showHomeTab(activity)
                                backGuardUntil[activity] = System.currentTimeMillis() + 800L
                                param.result = true
                            }
                        } else if (event.action == android.view.KeyEvent.ACTION_UP) {
                            val guard = backGuardUntil[activity] ?: 0L
                            if (System.currentTimeMillis() < guard) {
                                param.result = true
                            }
                        }
                    }
                }
            })
        }.isSuccess
    }

    /** 从子聊天页返回 LauncherUI 时，恢复分组页的返回回调。 */
    fun installLauncherResumeHook(classLoader: ClassLoader): Boolean {
        val launcherClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.LauncherUI",
            classLoader
        ) ?: return false
        val onResume = KavaReflector.declaredMethods(launcherClass).firstOrNull {
            it.name == "onResume" && it.parameterTypes.isEmpty()
        } ?: return false
        return runCatching {
            HookRegistry.get().hook(onResume, object : HookCallback {
                override fun after(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    // 从子聊天/设置页回到首页时强制同步一次，保证删除分组、
                    // 新消息预览都能立即落到微信首页。
                    ConversationGroupRuntime.syncAsync(activity)
                }
            })
        }.isSuccess
    }

    /** 分组页显示时，按返回先收起分组页，让微信自己回首页。 */
    fun installBackHandler(classLoader: ClassLoader): Boolean {
        val launcherClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.LauncherUI",
            classLoader
        ) ?: return false
        val onBackPressed = KavaReflector.declaredMethods(launcherClass).firstOrNull {
            it.name == "onBackPressed" && it.parameterTypes.isEmpty()
        } ?: return false
        var installed = runCatching {
            HookRegistry.get().hook(onBackPressed, object : HookCallback {
                override fun before(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (removeGroupPage(activity)) {
                        KavaReflector.invokeMethod(activity, "closeChatting", false)
                    }
                }
            })
        }.isSuccess
        val dispatchKey = KavaReflector.declaredMethods(launcherClass).firstOrNull {
            it.name == "dispatchKeyEvent" && it.parameterTypes.size == 1
        }
        dispatchKey?.let { method ->
            installed = runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun before(param: HookParam) {
                        val event = param.args?.getOrNull(0) as? android.view.KeyEvent ?: return
                        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                            event.action == android.view.KeyEvent.ACTION_UP
                        ) {
                            val activity = param.thisObject as? Activity ?: return
                            if (removeGroupPage(activity)) {
                                KavaReflector.invokeMethod(activity, "closeChatting", false)
                                param.result = true
                            }
                        }
                    }
                })
            }.isSuccess || installed
        }
        return installed
    }

    private fun ensureBackCallback(activity: Activity) {
        backCallbacks[activity]?.let { if (it.isEnabled) return }
        backCallbacks.remove(activity)?.remove()
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                HLog.e("$TAG 系统返回回调触发")
                if (removeGroupPage(activity)) {
                    showHomeTab(activity)
                }
            }
        }
        (activity as? ComponentActivity)?.onBackPressedDispatcher?.addCallback(
            activity as ComponentActivity,
            callback
        )
        backCallbacks[activity] = callback
        HLog.e("$TAG 注册系统返回回调")
    }

    private fun showHomeTab(activity: Activity) {
        KavaReflector.invokeMethod(activity, "closeChatting", false)
    }

    private fun removeGroupPage(activity: Activity?): Boolean {
        activity ?: return false
        closedGroupPages[activity] = true
        activeGroupTalkers.remove(activity)
        backCallbacks.remove(activity)?.remove()
        val view = activeOverlays.remove(activity) ?: return false
        (view.parent as? ViewGroup)?.removeView(view)
        return true
    }

    /** 每次打开聊天都会走 ChattingUIProxy.onInit，用它覆盖第二次及以后打开。 */
    fun installChattingProxyHook(classLoader: ClassLoader): Boolean {
        val proxyClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.chatting.ChattingUIProxy",
            classLoader
        ) ?: return false
        // 最早拦截点：ChattingUIProxy 构造时还没有布局聊天页，先打开原生分组列表
        // 并移除宿主 ChattingUIFragment，避免返回时露出“非好友”页或进入时闪屏。
        var ctorInstalled = false
        KavaReflector.declaredConstructors(proxyClass).firstOrNull {
            it.parameterTypes.size == 2 && Activity::class.java.isAssignableFrom(it.parameterTypes[0])
        }?.let { ctor ->
            ctorInstalled = runCatching {
                HookRegistry.get().hook(ctor, object : HookCallback {
                    override fun before(param: HookParam) {
                        val args = param.args ?: return
                        val activity = args.getOrNull(0) as? Activity ?: return
                        val fragment = args.getOrNull(1) ?: return
                        val talker = findVirtualField(fragment) ?: return
                        HLog.e("$TAG [Diag] Proxy构造前拦截: talker=$talker activity=${activity.javaClass.name} " +
                            "fragment=${fragment.javaClass.name} added=${isFragmentAdded(fragment)} " +
                            "resumed=${isFragmentResumed(fragment)}")
                        nativeGroupTalkers.add(talker)
                        openNativeGroup(activity, talker)
                        finishUnderlyingVirtualChat(activity, fragment)
                    }
                })
                true
            }.getOrDefault(false)
        }
        val methods = KavaReflector.declaredMethods(proxyClass)
        val onInit = methods.firstOrNull { it.name == "onInit" } ?: return false
        val onEnterBegin = methods.firstOrNull {
            it.name == "onEnterBegin" && it.parameterTypes.isEmpty()
        }
        val onEnterEnd = methods.firstOrNull {
            it.name == "onEnterEnd" && it.parameterTypes.isEmpty()
        }
        val onExitEnd: java.lang.reflect.Method? = null
        fun show(proxy: Any) {
            val talker = findVirtualFieldDeep(proxy) ?: return
            val activity = findActivityDeep(proxy)
                ?: (WeChatApis.currentActivity()?.currentActivity() as? Activity)
                ?: return
            HLog.e("$TAG [Diag] ChattingUIProxy 命中: talker=$talker activity=${activity.javaClass.name} " +
                "nativeKnown=${talker in nativeGroupTalkers}")
            pendingUserTalkers.add(talker)
            if (activity.javaClass.name.contains("ConvBoxServiceConversationUI")) {
                nativeGroupTalkers.add(talker)
                HLog.e("$TAG 原生分组页内跳过自绘浮层: proxy talker=$talker")
                return
            }
            if (talker in nativeGroupTalkers) {
                HLog.e("$TAG 已使用原生分组页，重定向 ChattingUIProxy: talker=$talker")
                openNativeGroup(activity, talker)
                finishUnderlyingVirtualChat(activity, null)
                return
            }
            // 统一走原生分组列表：不再创建自绘浮层。
            openNativeGroup(activity, talker)
            finishUnderlyingVirtualChat(activity, null)
        }
        onEnterBegin?.let { method ->
            runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun after(param: HookParam) {
                        param.thisObject?.let(::show)
                    }
                })
            }
        }
        var installed = runCatching {
            HookRegistry.get().hook(onInit, object : HookCallback {
                override fun after(param: HookParam) {
                    param.thisObject?.let(::show)
                }
            })
        }.isSuccess
        onEnterEnd?.let { method ->
            installed = runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun after(param: HookParam) {
                        param.thisObject?.let(::show)
                    }
                })
            }.isSuccess || installed
        }
        onExitEnd?.let { method ->
            installed = runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun after(param: HookParam) {
                        val proxy = param.thisObject ?: return
                        val activity = findActivityDeep(proxy)
                            ?: (WeChatApis.currentActivity()?.currentActivity() as? Activity)
                            ?: return
                        activeOverlays.remove(activity)?.let { view ->
                            (view.parent as? ViewGroup)?.removeView(view)
                        }
                    }
                })
            }.isSuccess || installed
        }
        return installed || ctorInstalled
    }

    private fun findVirtualFieldDeep(target: Any, depth: Int = 2): String? {
        if (depth < 0) return null
        findVirtualField(target)?.let { return it }
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                if (field.type.isPrimitive || field.type == String::class.java) continue
                val value = runCatching { KavaReflector.readField(field, target) }.getOrNull() ?: continue
                if (value is android.app.Activity) continue
                findVirtualFieldDeep(value, depth - 1)?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    private fun findActivityDeep(target: Any): Activity? {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                val value = runCatching { KavaReflector.readField(field, target) }.getOrNull() ?: continue
                if (value is Activity) return value
                if (value.javaClass.name.contains("MMFragmentActivity")) {
                    return value as? Activity
                }
            }
            current = current.superclass
        }
        return null
    }

    /** 新版微信聊天页是 LauncherUI 内的 ChattingUIFragment。 */
    fun installChattingFragmentRedirect(classLoader: ClassLoader): Boolean {
        val fragmentClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.chatting.ChattingUIFragment",
            classLoader
        ) ?: return false
        val candidates = KavaReflector.declaredMethods(fragmentClass).filter {
            it.parameterTypes.size == 1 && it.parameterTypes[0] == android.os.Bundle::class.java
        }
        if (candidates.isEmpty()) return false
        var ok = false
        candidates.forEach { method ->
            if (runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            val fragment = param.thisObject ?: return
                            val talker = findVirtualField(fragment) ?: return
                            HLog.e("$TAG 聊天 Fragment 命中虚拟分组: talker=$talker")
                            val activity = KavaReflector.invokeMethod(fragment, "getActivity") as? Activity
                                ?: return
                            runCatching {
                                activity.startActivity(
                                    Intent().setClassName(
                                        activity,
                                        "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
                                    ).putExtra("Contact_User", talker)
                                )
                                KavaReflector.invokeMethod(fragment, "finish")
                            }.onFailure {
                                HLog.e("$TAG 聊天 Fragment 转分组页失败: ${it.message}", it)
                            }
                        }
                    })
                }.isSuccess
            ) ok = true
        }
        HLog.e("$TAG 聊天 Fragment 重定向: $ok")
        return ok
    }

    private fun showGroupPageOverlay(
        activity: Activity,
        talker: String,
        refresh: Boolean = false,
        userOpen: Boolean = false
    ) {
        val requestedByUser = userOpen || pendingUserTalkers.remove(talker)
        if (requestedByUser) {
            closedGroupPages.remove(activity)
        } else if (closedGroupPages[activity] == true) {
            return
        }
        val group = ConversationGroupStore.load(activity)
            .firstOrNull { ConversationGroupRuntime.virtualTalker(it.id) == talker } ?: return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val previous = activeOverlays[activity]
        if (previous != null && !refresh) {
            previous.bringToFront()
            ensureBackCallback(activity)
            return
        }
        val contacts = WeChatApis.contact()?.contacts()
        val details = runCatching {
            val ids = group.conversationIds
            if (ids.isEmpty()) return@runCatching emptyMap()
            val placeholders = ids.joinToString(",") { "?" }
            WeChatApis.database()?.query(
                "SELECT username, content, conversationTime, msgType, digest, digestUser, " +
                    "IFNULL(unReadCount,0) AS unReadCount, " +
                    "IFNULL(unReadMuteCount,0) AS unReadMuteCount " +
                    "FROM rconversation WHERE username IN ($placeholders)",
                ids.toTypedArray()
            ).orEmpty().mapNotNull { row ->
                val username = row["username"] as? String ?: return@mapNotNull null
                username to row
            }.toMap()
        }.getOrDefault(emptyMap())
        // 分组内按会话最新消息时间倒序，和微信首页一致。
        val rows = group.conversationIds
            .sortedWith(compareByDescending { id ->
                (details[id]?.get("conversationTime") as? Number)?.toLong() ?: 0L
            })
            .map { id ->
                id to (contacts?.getDisplayName(id)?.takeIf { it.isNotBlank() } ?: id)
            }
        activity.runOnUiThread {
            val page = FrameLayout(activity).apply {
                setBackgroundColor(Color.WHITE)
                isClickable = true
                setPadding(0, dp(40), 0, 0)
            }
            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.WHITE)
            }
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setBackgroundColor(Color.WHITE)
            }
            header.addView(TextView(activity).apply {
                text = "‹"
                textSize = 32f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(32, 32, 32))
                setPadding(dp(6), 0, dp(10), 0)
                setOnClickListener {
                    removeGroupPage(activity)
                    KavaReflector.invokeMethod(activity, "closeChatting", false)
                }
            }, LinearLayout.LayoutParams(dp(44), dp(52)))
            header.addView(TextView(activity).apply {
                text = group.name.ifBlank { "聊天分组" }
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(32, 32, 32))
            }, LinearLayout.LayoutParams(0, dp(52), 1f))
            header.addView(View(activity), LinearLayout.LayoutParams(dp(44), dp(1)))
            content.addView(header, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(64)
            ))
            content.addView(View(activity).apply {
                setBackgroundColor(Color.rgb(235, 235, 235))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
            val list = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.WHITE)
            }
            rows.forEach { (id, name) ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    minimumHeight = dp(68)
                    isClickable = true
                    setOnClickListener {
                        HLog.e("$TAG 点击分组行: id=$id")
                        // 保持分组页在底下，等目标聊天 Activity 盖上来；
                        // 先移除会露出原生“非好友”页，造成闪烁。
                        runCatching {
                            activity.startActivity(
                                Intent().setClassName(activity, CHATTING_UI).also {
                                    it.putExtra(CHAT_USER, id)
                                }
                            )
                        }.onFailure {
                            HLog.e("$TAG 打开分组会话失败: ${it.message}", it)
                        }
                    }
                }
                val detail = details[id].orEmpty()
                val digest = formatGroupDigest(
                    (detail["content"] as? String).orEmpty(),
                    (detail["msgType"] as? Number)?.toInt() ?: 0,
                    id,
                    contacts
                )
                val conversationTime = (detail["conversationTime"] as? Number)?.toLong() ?: 0L
                val unread = maxOf(
                    (detail["unReadCount"] as? Number)?.toInt() ?: 0,
                    (detail["unReadMuteCount"] as? Number)?.toInt() ?: 0
                )
                val muted = runCatching {
                    WeChatApis.conversations()?.getWechatDoNotDisturbState(id)
                }.getOrNull() ?: (((detail["unReadMuteCount"] as? Number)?.toInt() ?: 0) > 0)
                val avatarUrl = contacts?.getAvatarUrl(id).orEmpty()
                val avatarColor =
                    if (id.endsWith("@chatroom")) Color.rgb(87, 160, 92)
                    else Color.rgb(76, 132, 200)
                val avatarImage = ImageView(activity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(avatarColor)
                    }
                }
                val avatarFallback = TextView(activity).apply {
                    text = name.take(1)
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(avatarColor)
                    }
                }
                val avatarBox = FrameLayout(activity).apply {
                    addView(avatarImage, FrameLayout.LayoutParams(dp(48), dp(48)))
                    addView(avatarFallback, FrameLayout.LayoutParams(dp(48), dp(48)))
                }
                loadAvatar(activity, avatarUrl, avatarImage, avatarFallback)
                row.addView(avatarBox, LinearLayout.LayoutParams(dp(48), dp(48)))
                val text = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                }
                text.addView(TextView(activity).apply {
                    this.text = name
                    textSize = 17f
                    setTextColor(Color.rgb(32, 32, 32))
                    maxLines = 1
                })
                text.addView(TextView(activity).apply {
                    this.text = digest
                    textSize = 13f
                    setTextColor(Color.rgb(150, 150, 150))
                    maxLines = 1
                    setPadding(0, dp(3), 0, 0)
                })
                row.addView(text, LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ))
                val right = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    setPadding(dp(8), 0, 0, 0)
                }
                right.addView(TextView(activity).apply {
                    this.text = formatConversationTime(conversationTime)
                    textSize = 11f
                    gravity = Gravity.END
                    setTextColor(Color.rgb(170, 170, 170))
                })
                if (unread > 0) {
                    if (muted) {
                        // 免打扰会话和微信首页一致：只显示红点，不显示数字。
                        right.addView(View(activity).apply {
                            background = android.graphics.drawable.GradientDrawable().apply {
                                shape = android.graphics.drawable.GradientDrawable.OVAL
                                setColor(Color.rgb(230, 70, 70))
                            }
                        }, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                            topMargin = dp(4)
                        })
                    } else {
                        right.addView(TextView(activity).apply {
                            this.text = if (unread > 99) "99+" else unread.toString()
                            textSize = 10f
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            background = android.graphics.drawable.GradientDrawable().apply {
                                shape = android.graphics.drawable.GradientDrawable.OVAL
                                setColor(Color.rgb(230, 70, 70))
                            }
                        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                            topMargin = dp(4)
                        })
                    }
                }
                row.addView(right, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ))
                list.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ))
                list.addView(View(activity).apply {
                    setBackgroundColor(Color.rgb(235, 235, 235))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
            }
            val scroll = android.widget.ScrollView(activity).apply {
                isFillViewport = true
                addView(list, android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            content.addView(scroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ))
            page.addView(content, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            // 列表自身在 ScrollView 中处理滑动和行点击；页面只负责拦截底层点击。
            page.isClickable = true
            decor.addView(page, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ))
            if (previous != null && previous !== page) {
                decor.removeView(previous)
            }
            activeOverlays[activity] = page
            activeGroupTalkers[activity] = talker
            page.bringToFront()
            ensureBackCallback(activity)
            val observer = decor.viewTreeObserver
            val preDraw = android.view.ViewTreeObserver.OnPreDrawListener {
                activeOverlays[activity]?.bringToFront()
                true
            }
            observer.addOnPreDrawListener(preDraw)
            page.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    runCatching { observer.removeOnPreDrawListener(preDraw) }
                }
            })
            HLog.e("$TAG 分组页已显示: ${rows.size} 行")
        }
    }

    private fun renderGroupPage(fragment: Any, activity: Activity, talker: String) {
        val group = ConversationGroupStore.load(activity)
            .firstOrNull { ConversationGroupRuntime.virtualTalker(it.id) == talker } ?: return
        val root = KavaReflector.invokeMethod(fragment, "getView") as? ViewGroup ?: return
        if (root.tag == "hchat_group_page") return
        root.tag = "hchat_group_page"
        val contacts = WeChatApis.contact()?.contacts()
        val rows = group.conversationIds.map { id ->
            id to (contacts?.getDisplayName(id)?.takeIf { it.isNotBlank() } ?: id)
        }
        root.removeAllViews()
        root.setBackgroundColor(Color.WHITE)
        val list = android.widget.ListView(activity).apply {
            divider = android.graphics.drawable.ColorDrawable(Color.rgb(235, 235, 235))
            dividerHeight = 1
            adapter = object : android.widget.BaseAdapter() {
                override fun getCount() = rows.size
                override fun getItem(position: Int) = rows[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                    val row = (convertView as? LinearLayout) ?: LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(10), dp(16), dp(10))
                        minimumHeight = dp(68)
                    }
                    row.removeAllViews()
                    val (id, name) = rows[position]
                    val avatar = TextView(activity).apply {
                        text = name.take(1)
                        textSize = 20f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        background = android.graphics.drawable.GradientDrawable().apply {
                            shape = android.graphics.drawable.GradientDrawable.OVAL
                            setColor(if (id.endsWith("@chatroom")) Color.rgb(87, 160, 92) else Color.rgb(76, 132, 200))
                        }
                    }
                    row.addView(avatar, LinearLayout.LayoutParams(dp(48), dp(48)))
                    val text = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), 0, 0, 0)
                    }
                    text.addView(TextView(activity).apply {
                        this.text = name
                        textSize = 17f
                        setTextColor(Color.rgb(32, 32, 32))
                        maxLines = 1
                    })
                    text.addView(TextView(activity).apply {
                        this.text = if (id.endsWith("@chatroom")) "群聊" else "会话"
                        textSize = 13f
                        setTextColor(Color.rgb(150, 150, 150))
                        setPadding(0, dp(3), 0, 0)
                    })
                    row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    return row
                }
            }
            setOnItemClickListener { _, _, position, _ ->
                val child = rows.getOrNull(position)?.first ?: return@setOnItemClickListener
                runCatching {
                    activity.startActivity(
                        Intent().setClassName(activity, CHATTING_UI).also {
                            it.putExtra(CHAT_USER, child)
                        }
                    )
                }.onFailure { HLog.e("$TAG 打开分组会话失败: ${it.message}", it) }
            }
        }
        root.addView(list, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        HLog.e("$TAG 分组页已渲染: ${rows.size} 行")
    }

    private fun formatGroupDigest(
        raw: String,
        msgType: Int,
        chatId: String,
        contacts: h.Hchat.hooks.api.contact.WeChatContactApi?
    ): String {
        if (raw.isBlank()) return if (chatId.endsWith("@chatroom")) "群聊" else "会话"
        var text = raw.trim()
        var senderId: String? = null
        // 群聊 rconversation.content 常见格式为“发送者: 内容”，发送者可能是中文备注。
        Regex("^([^:\\n]{1,80}):\\s*", RegexOption.DOT_MATCHES_ALL)
            .find(text)
            ?.let { match ->
                senderId = match.groupValues.getOrNull(1)?.trim()
                text = text.substring(match.range.last + 1)
            }
        // 非文本消息不能直接展示 rconversation 的内部编码（例如语音的 8560:0）。
        val typeLabel = when (msgType) {
            3 -> "[图片]"
            34 -> "[语音]"
            43, 62 -> "[视频]"
            47 -> "[动画表情]"
            48 -> "[位置]"
            49 -> null
            10000 -> null
            1 -> null
            in 1..10000 -> "[消息]"
            else -> null
        }
        if (typeLabel != null) {
            text = typeLabel
        } else if (text.contains("<msg") || text.contains("<content")) {
            val content = Regex("<content>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
                .find(text)?.groupValues?.getOrNull(1)
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                .find(text)?.groupValues?.getOrNull(1)
            text = content ?: title ?: ""
        }
        text = text
            .replace(Regex("<[^>]+>"), " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isBlank()) text = "[消息]"
        val sender = senderId
        if (sender.isNullOrBlank()) return text
        val senderName = runCatching {
            if (chatId.endsWith("@chatroom")) {
                contacts?.getGroupMemberDisplayName(chatId, sender)
                    ?.takeIf { it.isNotBlank() && it != sender }
            } else null
        }.getOrNull()
            ?: runCatching { contacts?.getDisplayName(sender) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
            ?: sender
        return "$senderName: $text"
    }

    private fun loadAvatar(
        activity: Activity,
        url: String,
        image: ImageView,
        fallback: TextView
    ) {
        if (url.isBlank()) return
        avatarCache[url]?.let {
            image.setImageBitmap(it)
            fallback.visibility = View.GONE
            return
        }
        image.tag = url
        avatarExecutor.execute {
            val bitmap = runCatching {
                avatarClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body?.byteStream()?.use(BitmapFactory::decodeStream)
                }
            }.getOrNull() ?: return@execute
            avatarCache[url] = bitmap
            activity.runOnUiThread {
                if (image.tag == url) {
                    image.setImageBitmap(bitmap)
                    fallback.visibility = View.GONE
                }
            }
        }
    }

    private fun formatConversationTime(value: Long): String {
        if (value <= 0L) return ""
        val millis = if (value < 10_000_000_000L) value * 1000L else value
        val now = java.util.Calendar.getInstance()
        val target = java.util.Calendar.getInstance().apply { timeInMillis = millis }
        val pattern = if (now.get(java.util.Calendar.YEAR) == target.get(java.util.Calendar.YEAR) &&
            now.get(java.util.Calendar.DAY_OF_YEAR) == target.get(java.util.Calendar.DAY_OF_YEAR)
        ) {
            "HH:mm"
        } else {
            "MM-dd"
        }
        return java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
            .format(java.util.Date(millis))
    }

    private fun dp(value: Int): Int =
        (value * android.content.res.Resources.getSystem().displayMetrics.density).toInt()

    private fun showGroupDialog(activity: Activity, talker: String) {
        HLog.e("$TAG 准备显示分组列表: talker=$talker")
        val all = ConversationGroupStore.load(activity)
        HLog.e("$TAG 分组数量=${all.size} ids=${all.joinToString { it.id }}")
        val group = all.firstOrNull { ConversationGroupRuntime.virtualTalker(it.id) == talker }
        if (group == null) {
            HLog.e("$TAG 找不到 talker 对应分组: $talker")
            return
        }
        HLog.e("$TAG 分组子会话=${group.conversationIds.size}")
        val contacts = WeChatApis.contact()?.contacts()
        val names = group.conversationIds.map { conversation ->
            contacts?.getDisplayName(conversation)?.takeIf { it.isNotBlank() } ?: conversation
        }
        if (names.isEmpty()) {
            HLog.e("$TAG 分组内没有会话")
            return
        }
        activity.runOnUiThread {
            runCatching {
                val decor = activity.window?.decorView as? ViewGroup ?: return@runOnUiThread
                if (activeOverlays.containsKey(activity)) return@runOnUiThread
                val density = activity.resources.displayMetrics.density
                fun dp(value: Int) = (value * density).toInt()
                val overlay = FrameLayout(activity).apply {
                    setBackgroundColor(Color.argb(150, 0, 0, 0))
                    isClickable = true
                }
                val panel = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.WHITE)
                    setPadding(dp(18), dp(14), dp(18), dp(10))
                }
                panel.addView(TextView(activity).apply {
                    text = group.name.ifBlank { "聊天分组" }
                    textSize = 18f
                    setTextColor(Color.BLACK)
                    setPadding(0, 0, 0, dp(8))
                })
                group.conversationIds.forEachIndexed { index, child ->
                    panel.addView(TextView(activity).apply {
                        text = names.getOrNull(index) ?: child
                        textSize = 16f
                        setTextColor(Color.BLACK)
                        setPadding(0, dp(12), 0, dp(12))
                        isClickable = true
                        setOnClickListener {
                            decor.removeView(overlay)
                            activeOverlays.remove(activity)
                            runCatching {
                                activity.startActivity(
                                    Intent().setClassName(activity, CHATTING_UI).also {
                                        it.putExtra(CHAT_USER, child)
                                    }
                                )
                            }.onFailure {
                                HLog.e("$TAG 打开分组会话失败: ${it.message}", it)
                            }
                        }
                    })
                }
                panel.addView(TextView(activity).apply {
                    text = "关闭"
                    textSize = 15f
                    gravity = Gravity.END
                    setTextColor(Color.DKGRAY)
                    setPadding(0, dp(10), 0, 0)
                    isClickable = true
                    setOnClickListener {
                        decor.removeView(overlay)
                        activeOverlays.remove(activity)
                    }
                })
                overlay.addView(panel, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.CENTER
                    leftMargin = dp(20)
                    rightMargin = dp(20)
                })
                decor.addView(overlay, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ))
                activeOverlays[activity] = overlay
                HLog.e("$TAG 分组列表浮层已显示")
            }.onFailure {
                HLog.e("$TAG 分组列表浮层失败: ${it.message}", it)
            }
        }
    }

    private fun findVirtualField(target: Any): String? {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (field.type != String::class.java) continue
                val value = KavaReflector.readField(field, target) as? String ?: continue
                if (value.startsWith(VIRTUAL_PREFIX)) return value
            }
            current = current.superclass
        }
        return null
    }

    fun install(context: FeatureContext): Boolean {
        if (installed) return true
        synchronized(this) {
            if (installed) return true
            HLog.e("$TAG 点击桥 install 进入")
            val adapterClass = KavaReflector.loadClass(
                "com.tencent.mm.view.recyclerview.WxRecyclerAdapter",
                context.hostClassLoader()
            ) ?: run {
                HLog.e("$TAG 点击桥找不到 WxRecyclerAdapter")
                return false
            }
            val attach = KavaReflector.declaredMethods(adapterClass).firstOrNull {
                it.name == "onAttachedToRecyclerView" && it.parameterTypes.size == 1
            } ?: run {
                HLog.e("$TAG 点击桥找不到 onAttachedToRecyclerView")
                return false
            }
            val attachInstalled = runCatching {
                HookRegistry.get().hook(attach, object : HookCallback {
                    override fun after(param: HookParam) {
                        (param.args?.getOrNull(0) as? RecyclerView)?.let(::attach)
                    }
                })
            }.isSuccess
            val bind = KavaReflector.declaredMethods(adapterClass).firstOrNull { method ->
                method.name == "O" &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[1] == java.lang.Integer.TYPE
            }
            val bindInstalled = bind?.let { method ->
                runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            val holder = param.args?.getOrNull(0) ?: return
                            val itemView = KavaReflector.readField(holder, "itemView") as? View ?: return
                            itemView.post {
                                (itemView.parent as? RecyclerView)?.let(::attach)
                            }
                        }
                    })
                }.isSuccess
            } ?: false
            val viewAttached = KavaReflector.declaredMethods(adapterClass).firstOrNull {
                it.name == "onViewAttachedToWindow" && it.parameterTypes.size == 1
            }
            val viewAttachedInstalled = viewAttached?.let { method ->
                runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            val holder = param.args?.getOrNull(0) ?: return
                            val itemView = KavaReflector.readField(holder, "itemView") as? View ?: return
                            (itemView.parent as? RecyclerView)?.let(::attach)
                        }
                    })
                }.isSuccess
            } ?: false
            // 首页 RecyclerView 在桥安装前已经 attach，onAttached 不会再触发；
            // 再挂一个 onLayout，保证现有 RecyclerView 也能补上监听。
            val recyclerClass = KavaReflector.loadClass(
                "androidx.recyclerview.widget.RecyclerView",
                context.hostClassLoader()
            )
            val constructorInstalled = recyclerClass?.let { clazz ->
                KavaReflector.declaredConstructors(clazz).count { ctor ->
                    runCatching {
                        HookRegistry.get().hook(ctor, object : HookCallback {
                            override fun after(param: HookParam) {
                                (param.thisObject as? RecyclerView)?.let(::attach)
                            }
                        })
                    }.isSuccess
                } > 0
            } ?: false
            val setAdapter = recyclerClass?.let { clazz ->
                KavaReflector.declaredMethods(clazz).firstOrNull {
                    it.name == "setAdapter" && it.parameterTypes.size == 1
                }
            }
            val setAdapterInstalled = setAdapter?.let { method ->
                runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            (param.thisObject as? RecyclerView)?.let(::attach)
                        }
                    })
                }.isSuccess
            } ?: false
            val onLayout = recyclerClass?.let { clazz ->
                KavaReflector.declaredMethods(clazz).firstOrNull {
                    it.name == "onLayout" && it.parameterTypes.size == 4
                }
            }
            val layoutInstalled = onLayout?.let { method ->
                runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            (param.thisObject as? RecyclerView)?.let(::attach)
                        }
                    })
                }.isSuccess
            } ?: false
            installed = attachInstalled || bindInstalled || layoutInstalled ||
                viewAttachedInstalled || setAdapterInstalled || constructorInstalled
            HLog.e(
                "$TAG 点击桥: attach=$attachInstalled bind=$bindInstalled layout=$layoutInstalled " +
                    "viewAttached=$viewAttachedInstalled setAdapter=$setAdapterInstalled " +
                    "ctor=$constructorInstalled"
            )
            val launcherClass = KavaReflector.loadClass(
                "com.tencent.mm.ui.LauncherUI",
                context.hostClassLoader()
            )
            var resumeOwner: Class<*>? = launcherClass
            var onResume: java.lang.reflect.Method? = null
            while (resumeOwner != null && onResume == null) {
                onResume = KavaReflector.declaredMethods(resumeOwner).firstOrNull {
                    it.name == "onResume" && it.parameterTypes.isEmpty()
                }
                resumeOwner = resumeOwner.superclass
            }
            onResume?.let { method ->
                runCatching {
                    HookRegistry.get().hook(method, object : HookCallback {
                        override fun after(param: HookParam) {
                            (param.thisObject as? Activity)?.let(::attachActivity)
                        }
                    })
                }
            }
            val main = Handler(Looper.getMainLooper())
            listOf(500L, 1500L, 3000L).forEach { delay ->
                main.postDelayed({ attachCurrentWindow() }, delay)
            }
            return installed
        }
    }

    private fun attachCurrentWindow() {
        val activity = WeChatApis.currentActivity()?.currentActivity() as? Activity ?: return
        attachActivity(activity)
    }

    private fun attachActivity(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        walk(decor)
    }

    private fun walk(view: View) {
        if (view is RecyclerView) {
            attach(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
    }

    private fun openGroup(activity: Activity, talker: String) {
        openNativeGroup(activity, talker)
    }

    /**
     * 原生分组页启动后清掉下面那层虚拟 ChattingUI/ChattingUIFragment，
     * 否则按返回会先漏出“非好友”页，再按一次才回首页。
     */
    private fun finishUnderlyingVirtualChat(activity: Activity, fragment: Any?) {
        HLog.e(
            "$TAG [Diag] 清理底层开始: activity=${activity.javaClass.name} " +
                "fragment=${fragment?.javaClass?.name ?: "null"} " +
                "fragmentAdded=${fragment != null && isFragmentAdded(fragment)}"
        )
        if (fragment != null &&
            fragment.javaClass.name == "com.tencent.mm.ui.chatting.ChattingUIFragment"
        ) {
            val removed = runCatching {
                val manager = KavaReflector.invokeMethod(fragment, "getParentFragmentManager")
                val transaction = KavaReflector.invokeMethod(manager, "beginTransaction")
                KavaReflector.invokeMethod(transaction, "remove", fragment)
                KavaReflector.invokeMethod(transaction, "commitAllowingStateLoss")
                true
            }.getOrElse {
                HLog.e("$TAG 移除底层 ChattingUIFragment 失败: ${it.message}", it)
                false
            }
            if (!removed) {
                runCatching { KavaReflector.invokeMethod(fragment, "finish") }
            } else {
                HLog.e("$TAG 已移除底层 ChattingUIFragment")
            }
        }
        if (!activity.javaClass.name.contains("com.tencent.mm.ui.chatting.ChattingUI")) {
            HLog.e("$TAG [Diag] 底层宿主不是 ChattingUI Activity: ${activity.javaClass.name}")
            return
        }
        pendingChattingFinish.add(activity)
        activity.window?.decorView?.postDelayed({
            if (pendingChattingFinish.remove(activity) && !activity.isFinishing) {
                HLog.e("$TAG 清理底层虚拟 ChattingUI: activity=${activity.javaClass.name}")
                runCatching { activity.finish() }
            }
        }, 700L)
    }

    private fun isFragmentAdded(fragment: Any): Boolean =
        (runCatching { KavaReflector.invokeMethod(fragment, "isAdded") }.getOrNull() as? Boolean) == true

    private fun isFragmentResumed(fragment: Any): Boolean =
        (runCatching { KavaReflector.invokeMethod(fragment, "isResumed") }.getOrNull() as? Boolean) == true

    private fun openNativeGroup(activity: Activity, talker: String) {
        pendingUserTalkers.add(talker)
        HLog.e("$TAG [Diag] 打开原生分组: activity=${activity.javaClass.name} talker=$talker")
        if (activity.javaClass.name.contains("ConvBoxServiceConversationUI")) return
        val now = System.currentTimeMillis()
        if (now < nativeGroupReturnGuardUntil) {
            HLog.e("$TAG [Diag] 返回首页保护期内，不重开原生分组: talker=$talker")
            return
        }
        val last = nativeGroupOpenAt[talker] ?: 0L
        if (now - last < 3000L) {
            HLog.e("$TAG [Diag] 打开原生分组被 3s 去重: talker=$talker")
            return
        }
        nativeGroupOpenAt[talker] = now
        if (nativeGroupOpenAt.size > 200) {
            nativeGroupOpenAt.entries.removeAll { now - it.value > 60_000L }
        }
        runCatching {
            activity.startActivity(
                Intent().setClassName(
                    activity,
                    "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
                ).putExtra("Contact_User", talker)
            )
        }.onFailure {
            HLog.e("$TAG 打开原生分组列表失败: ${it.message}", it)
        }
    }

    private fun attach(recyclerView: RecyclerView) {
        if (!installedViews.add(recyclerView)) return
        HLog.e("$TAG 点击桥挂载 RecyclerView: ${recyclerView.javaClass.name}")
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (e.action != MotionEvent.ACTION_UP) return false
                val child = rv.findChildViewUnder(e.x, e.y) ?: return false
                val position = rv.getChildAdapterPosition(child)
                if (position < 0) return false
                val adapter = rv.adapter ?: return false
                val data = KavaReflector.invokeMethod(adapter, "getData") as? List<*>
                val item = data?.getOrNull(position)
                    ?: KavaReflector.invokeMethod(adapter, "getItem", position)
                    ?: return false
                val talker = virtualTalker(item) ?: return false
                val activity = findActivity(rv.context) ?: return false
                HLog.e("$TAG [Diag] 点击桥命中: adapter=${adapter.javaClass.name} " +
                    "position=$position item=${item.javaClass.name} talker=$talker")
                openGroup(activity, talker)
                return true
            }
        })
    }

    private fun markPendingGroupTouch(rv: RecyclerView, event: MotionEvent) {
        val child = rv.findChildViewUnder(event.x, event.y) ?: return
        val position = rv.getChildAdapterPosition(child)
        if (position < 0) return
        val adapter = rv.adapter ?: return
        val data = KavaReflector.invokeMethod(adapter, "getData") as? List<*>
        val item = data?.getOrNull(position)
            ?: KavaReflector.invokeMethod(adapter, "getItem", position)
            ?: return
        val talker = virtualTalker(item) ?: return
        pendingUserTalkers.add(talker)
        HLog.e("$TAG 触摸记录分组点击: talker=$talker")
    }

    private fun virtualTalker(item: Any?): String? {
        return virtualTalkerDeep(item, 3)
    }

    private fun virtualTalkerDeep(item: Any?, depth: Int): String? {
        if (item == null || depth < 0) return null
        if (item is String) {
            return item.takeIf { it.startsWith(VIRTUAL_PREFIX) }
        }
        if (item is Activity || item is Context || item is Number || item is Boolean) return null
        var current: Class<*>? = item.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                val value = runCatching { KavaReflector.readField(field, item) }.getOrNull() ?: continue
                if (field.type == String::class.java) {
                    (value as? String)?.takeIf { it.startsWith(VIRTUAL_PREFIX) }?.let { return it }
                    continue
                }
                if (field.type.isPrimitive || java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                virtualTalkerDeep(value, depth - 1)?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        while (current != null) {
            if (current is Activity) return current
            current = (current as? ContextWrapper)?.baseContext
        }
        return null
    }
}
