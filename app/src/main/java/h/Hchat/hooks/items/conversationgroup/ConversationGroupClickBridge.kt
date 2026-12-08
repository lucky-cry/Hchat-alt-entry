package h.Hchat.hooks.items.conversationgroup

import android.app.Activity
import android.app.Application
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
import android.widget.Toast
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
import java.util.concurrent.atomic.AtomicInteger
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
    private val lastGroupCloseAt = Collections.synchronizedMap(WeakHashMap<Activity, Long>())
    private const val TRANSITION_MASK_TAG = "hchat_group_transition_mask"
    /** 已由 startChatting 拦截打开原生分组页的 talker，其他路径只清理 Fragment，不能再打开页面。 */
    private val nativeGroupHandledAt = ConcurrentHashMap<String, Long>()
    /** 返回首页时控制列表重排频率，避免快速切换会话时过渡动画期间重排列表导致闪白。 */
    private var lastHomeRefreshAt = 0L
    /** 最近一次通过 startChatting 打开原生分组页的时间；返回首页时据此推迟列表刷新，避免白屏。 */
    private var lastNativeGroupOpenAt = 0L
    /** 分组页在后台恢复时回首页：记录“无其他微信页面在前台时被切后台”的分组页实例。 */
    private const val NATIVE_GROUP_HANDLED_WINDOW_MS = 5_000L

    private fun markNativeGroupHandled(talker: String) {
        nativeGroupHandledAt[talker] = System.currentTimeMillis()
    }

    private fun wasNativeGroupHandled(talker: String): Boolean {
        val at = nativeGroupHandledAt[talker] ?: return false
        return System.currentTimeMillis() - at < NATIVE_GROUP_HANDLED_WINDOW_MS
    }
    private val pendingUserTalkers = Collections.synchronizedSet(HashSet<String>())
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
                            if (!ConversationGroupRuntime.isActive()) return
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
        HLog.i("$TAG 点击桥早期安装: ctor/setAdapter=$ok legacy=$legacyInstalled")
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
        if (installed) HLog.i("$TAG 分组 Intent 启动重定向已安装")
        return installed
    }


    /** 首页点击会话的根源入口：LauncherUI.startChatting。虚拟分组在这里直接改开原生分组页，避免创建 ChattingUIFragment。 */
    fun installStartChattingHook(classLoader: ClassLoader): Boolean {
        val launcherClass = KavaReflector.loadClass("com.tencent.mm.ui.LauncherUI", classLoader) ?: return false
        var installed = false
        KavaReflector.declaredMethods(launcherClass).forEach { method ->
            if (method.name != "startChatting") return@forEach
            val params = method.parameterTypes
            if (params.isEmpty() || params[0] != String::class.java) return@forEach
            runCatching {
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun before(param: HookParam) {
                        if (!ConversationGroupRuntime.isActive()) return
                        val activity = param.thisObject as? Activity ?: return
                        val talker = param.args?.getOrNull(0) as? String ?: return
                        if (!ConversationGroupRuntime.isVirtualTalker(talker)) return
                        HLog.d("$TAG 拦截 startChatting: talker=" + talker)
                        pendingUserTalkers.add(talker)
                        markNativeGroupHandled(talker)
                        lastNativeGroupOpenAt = System.currentTimeMillis()
                        // 跳过微信原生聊天页创建，直接在 LauncherUI 内显示分组页，避免 Activity 切换造成白闪。
                        param.result = null
                        runCatching { showGroupPageOverlay(activity, talker, userOpen = true) }
                            .onFailure { HLog.e("$TAG 显示分组页失败: ${it.message}", it) }
                    }
                })
                installed = true
            }
        }
        if (installed) HLog.i("$TAG 首页会话点击拦截已安装(startChatting)")
        return installed
    }

    /** 虚拟分组被当普通会话打开时，ChattingUI 直接转去原生分组页。 */
    fun installChattingRedirect(classLoader: ClassLoader): Boolean {
        val chattingClass = KavaReflector.loadClass(CHATTING_UI, classLoader) ?: return false
        var owner: Class<*>? = chattingClass
        var onCreate: java.lang.reflect.Method? = null
        while (owner != null && onCreate == null) {
            onCreate = KavaReflector.declaredMethods(owner).firstOrNull {
                it.name == "onCreate" && it.parameterTypes.size == 1
            }
            owner = owner.superclass
        }
        if (onCreate == null) {
            HLog.e("$TAG 找不到 ChattingUI.onCreate")
            return false
        }
        return runCatching {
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
                        activity.finish()
                    }.onFailure {
                        HLog.e("$TAG 转原生分组页失败: ${it.message}", it)
                    }
                }
            })
        }.isSuccess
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
                    // 聊天分组未启用时，模块不应在每次 Fragment.onResume 上做任何扫描。
                    if (!ConversationGroupRuntime.isActive()) return
                    val startedAt = android.os.SystemClock.uptimeMillis()
                    val fragment = param.thisObject ?: return
                    val fragmentActivity = KavaReflector.invokeMethod(fragment, "getActivity") as? Activity
                    if (fragmentActivity != null && activeOverlays.containsKey(fragmentActivity)) {
                        ensureBackCallback(fragmentActivity)
                    }
                    val talker = findVirtualField(fragment) ?: run {
                        logSlow("Fragment观察器", startedAt, fragment.javaClass.name)
                        return
                    }
                    HLog.d("$TAG Fragment 观察器命中: ${fragment.javaClass.name} talker=$talker")
                    val activity = KavaReflector.invokeMethod(fragment, "getActivity") as? Activity
                        ?: return
                    // ConvBoxServiceConversationUI 本身就是微信原生分组会话页：
                    // 让原生列表负责滑动、排序、预览和头像样式，不能再盖自绘浮层。
                    if (fragment.javaClass.name.startsWith(
                            "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
                        )
                    ) {
                        removeTransitionMask(activity)
                        HLog.d("$TAG 原生分组页使用原生列表: talker=$talker")
                        return@after
                    }
                    // ConvBoxServiceConversationUI 内部也可能挂载 ChattingUIFragment；
                    // 此时仍属于原生分组页，不能再盖自绘浮层，否则第二次进入会覆盖原生列表。
                    if (activity.javaClass.name.contains("ConvBoxServiceConversationUI")) {
                        HLog.d("$TAG 原生分组页内跳过自绘浮层: fragment=${fragment.javaClass.name} talker=$talker")
                        return@after
                    }
                    if (wasNativeGroupHandled(talker)) {
                        HLog.d("$TAG 已由 startChatting 处理，关闭残留聊天页: talker=" + talker)
                        runCatching { KavaReflector.invokeMethod(fragment, "finish") }
                        runCatching { KavaReflector.invokeMethod(activity, "closeChatting", false) }
                        return
                    }

                    // ChattingUIFragment 的 onResume 早于聊天内容最终布局；立即挂浮层
                    // 会被随后渲染的原生“非好友”页盖住。延后一拍再显示，并在
                    // 后续 onResume 中把已有浮层提到最前。
                    ensureTransitionMask(activity)
                    showGroupPageOverlay(activity, talker)
                    activeOverlays[activity]?.bringToFront()
                }
            })
        }.isSuccess
    }

    /** 原生分组页（ConvBoxServiceConversationUI）的返回：虚拟分组页一次返回直接回首页。 */
    fun installNativeGroupBackHook(classLoader: ClassLoader): Boolean {
        val clazz = KavaReflector.loadClass(
            "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI",
            classLoader
        ) ?: return false
        val dispatch = KavaReflector.declaredMethods(clazz).firstOrNull {
            it.name == "dispatchKeyEvent" && it.parameterTypes.size == 1
        } ?: return false
        return runCatching {
            HookRegistry.get().hook(dispatch, object : HookCallback {
                override fun before(param: HookParam) {
                    val event = param.args?.getOrNull(0) as? android.view.KeyEvent ?: return
                    if (event.keyCode != android.view.KeyEvent.KEYCODE_BACK) return
                    if (event.action != android.view.KeyEvent.ACTION_DOWN) return
                    val activity = param.thisObject as? Activity ?: return
                    val talker = activity.intent?.getStringExtra("Contact_User").orEmpty()
                    if (!ConversationGroupRuntime.isVirtualTalker(talker)) return
                    val current = runCatching { WeChatApis.chatPage()?.currentTalker() }.getOrNull().orEmpty()
                    if (current.isNotBlank() && !ConversationGroupRuntime.isVirtualTalker(current)) return
                    HLog.d("$TAG 原生分组页返回，直接回首页: talker=$talker")
                    runCatching { activity.finish() }
                    param.result = true
                }
            })
        }.isSuccess
    }

    /** MMActivity.onBackPressed 兜底：原生分组页返回直接回首页。 */
    fun installMMActivityBackHook(classLoader: ClassLoader): Boolean {
        val clazz = KavaReflector.loadClass("com.tencent.mm.ui.MMActivity", classLoader) ?: return false
        val onBack = KavaReflector.declaredMethods(clazz).firstOrNull {
            it.name == "onBackPressed" && it.parameterTypes.isEmpty()
        } ?: return false
        return runCatching {
            HookRegistry.get().hook(onBack, object : HookCallback {
                override fun before(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (!activity.javaClass.name.contains("ConvBoxServiceConversationUI")) return
                    val talker = activity.intent?.getStringExtra("Contact_User").orEmpty()
                    if (!ConversationGroupRuntime.isVirtualTalker(talker)) return
                    HLog.d("$TAG MMActivity 返回拦截，原生分组页直接回首页: talker=$talker")
                    runCatching { activity.finish() }
                }

                override fun after(param: HookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (!activity.javaClass.name.contains("ConvBoxServiceConversationUI")) return
                    if (activity.isFinishing) return
                    val talker = activity.intent?.getStringExtra("Contact_User").orEmpty()
                    if (!ConversationGroupRuntime.isVirtualTalker(talker)) return
                    runCatching { activity.finish() }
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
                                HLog.d("$TAG dispatch 返回键接管")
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
                    // 分组未启用时，回首页不应触发同步/投影刷新/适配器重排。
                    if (!ConversationGroupRuntime.isActive()) return
                    val startedAt = android.os.SystemClock.uptimeMillis()
                    // 从原生分组页返回时，返回动画期间重写虚拟行/重排适配器会闪白屏；
                    // 这条路径整体延后到动画结束后再同步与刷新。
                    val fromNativeGroup =
                        System.currentTimeMillis() - lastNativeGroupOpenAt < 3000L
                    if (!fromNativeGroup) {
                        // 从子聊天/设置页回到首页时强制同步一次，保证删除分组、
                        // 新消息预览都能立即落到微信首页。
                        ConversationGroupRuntime.syncAsync(activity)
                        // 返回首页时微信可能只更新行内容而不重排；强制让首页投影重读 SQL，
                        // 否则分组行会保持旧顺序，直到用户滑动触发原生重查询。
                        ConversationGroupHomeProjection.refresh()
                    }
                    HLog.d("$TAG Launcher onResume 刷新首页分组顺序 fromNativeGroup=" + fromNativeGroup)
                    val closedAt = lastGroupCloseAt[activity] ?: 0L
                    if (System.currentTimeMillis() - closedAt < 1500L) {
                        ensureTransitionMask(activity)
                        activity.window?.decorView?.postDelayed({ runCatching { removeTransitionMask(activity) } }, 300L)
                    }
                    // 原生首页列表在内存里更新内容但不会重排；返回首页后主动刷新适配器，
                    // 复刻滑动触发的重新分页，否则分组顺序会停留在旧位置。
                    // 但快速切换会话时每次返回都重排会在过渡动画里闪白，这里节流并避开动画窗口。
                    val decor = activity.window?.decorView
                    val now = System.currentTimeMillis()
                    if (decor != null && now - lastHomeRefreshAt >= 1500L) {
                        lastHomeRefreshAt = now
                        val delay = if (fromNativeGroup) 1200L else 450L
                        decor.postDelayed({
                            runCatching {
                                if (fromNativeGroup) {
                                    ConversationGroupRuntime.syncAsync(activity)
                                    ConversationGroupHomeProjection.refresh()
                                }
                                refreshHomeListAdapter(activity)
                            }
                        }, delay)
                    }
                    if (activeOverlays.containsKey(activity)) {
                        ensureBackCallback(activity)
                        activeGroupTalkers[activity]?.let { talker ->
                            // 从群聊返回时重建分组页，刷新最新消息/时间/未读。
                            showGroupPageOverlay(activity, talker, refresh = true)
                        }
                    }
                    logSlow("LauncherResume分组刷新", startedAt, activity.javaClass.simpleName)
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

    /** 返回首页后刷新原生会话列表适配器，触发重新分页/排序。 */
    private fun refreshHomeListAdapter(activity: Activity) {
        // 宿主 ClassLoader 下的 RecyclerView 与模块内的 androidx 类不是同一个类，
        // installedViews 里的 as RecyclerView 在 8.0.80 上不可靠，统一按类名反射遍历。
        val recyclerClass = KavaReflector.loadClass(
            "androidx.recyclerview.widget.RecyclerView",
            activity.classLoader
        )
        val found = arrayListOf<Pair<String, Any>>()
        fun walk(view: View) {
            if (recyclerClass != null && recyclerClass.isInstance(view)) {
                val adapter = runCatching { KavaReflector.invokeMethod(view, "getAdapter") }.getOrNull()
                if (adapter != null) found += view.javaClass.name to adapter
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) walk(view.getChildAt(index))
            }
        }
        runCatching { walk(activity.window.decorView) }
        HLog.d("$TAG 首页适配器反射候选: " + found.size)
        found.forEach { (name, adapter) ->
            HLog.d("$TAG 首页适配器反射刷新: recycler=" + name + " adapter=" + adapter.javaClass.name)
            if (ConversationGroupHomeProjection.refreshFromAdapter(adapter)) {
                HLog.d("$TAG 首页适配器反射刷新完成")
                return
            }
        }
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
        HLog.d("$TAG 注册系统返回回调")
    }

    private fun showHomeTab(activity: Activity) {
        KavaReflector.invokeMethod(activity, "closeChatting", false)
    }

    private fun removeGroupPage(activity: Activity?): Boolean {
        activity ?: return false
        closedGroupPages[activity] = true
        activeGroupTalkers.remove(activity)
        backCallbacks.remove(activity)?.remove()
        lastGroupCloseAt[activity] = System.currentTimeMillis()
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
            // 分组未启用时不要在每次进聊天都做深度字段扫描。
            if (!ConversationGroupRuntime.isActive()) return
            // onInit/onEnterBegin/onEnterEnd 会对同一个 proxy 连续回调，1.5s 内只扫一次。
            val now = android.os.SystemClock.uptimeMillis()
            val last = proxyScanMemo[proxy]
            if (last != null && now - last < 1_500L) return
            proxyScanMemo[proxy] = now
            val startedAt = now
            val talker = findVirtualFieldDeep(proxy) ?: run {
                logSlow("ChattingProxy扫描", startedAt, proxy.javaClass.name)
                return
            }
            val activity = findActivityDeep(proxy)
                ?: (WeChatApis.currentActivity()?.currentActivity() as? Activity)
                ?: return
            if (wasNativeGroupHandled(talker)) {
                HLog.d("$TAG 已由 startChatting 处理，跳过 Proxy 浮层: talker=" + talker)
                return
            }
            HLog.d("$TAG ChattingUIProxy 命中虚拟分组: talker=$talker")
            pendingUserTalkers.add(talker)
            if (activity.javaClass.name.contains("ConvBoxServiceConversationUI")) {
                HLog.d("$TAG 原生分组页内跳过自绘浮层: proxy talker=$talker")
                return
            }
            showGroupPageOverlay(activity, talker)
            activeOverlays[activity]?.bringToFront()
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
                override fun before(param: HookParam) {
                    // 尽早遮住底层页面：onInit 阶段微信还没把「非好友」页画出来。
                    if (!ConversationGroupRuntime.isActive()) return
                    val proxy = param.thisObject ?: return
                    val talker = findVirtualFieldDeep(proxy) ?: return
                    if (!ConversationGroupRuntime.isVirtualTalker(talker)) return
                    val activity = findActivityDeep(proxy)
                        ?: (WeChatApis.currentActivity()?.currentActivity() as? Activity)
                        ?: return
                    // 走 startChatting 拦截直接打开原生分组页时不需要遮罩。
                    if (activity.javaClass.name.contains("ConvBoxServiceConversationUI")) return
                    ensureTransitionMask(activity)
                }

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
        return installed
    }

    private fun findVirtualFieldDeep(target: Any, depth: Int = 2): String? {
        if (depth < 0) return null
        findVirtualField(target)?.let { return it }
        if (isFrameworkClass(target.javaClass)) return null
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in fieldsOf(current)) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                if (field.type.isPrimitive || field.type == String::class.java) continue
                if (isFrameworkClass(field.type)) continue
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
                            val activity = KavaReflector.invokeMethod(fragment, "getActivity") as? Activity
                                ?: return
                            if (wasNativeGroupHandled(talker)) {
                                HLog.d("$TAG 已由 startChatting 处理，关闭残留聊天 Fragment: talker=" + talker)
                                runCatching { KavaReflector.invokeMethod(fragment, "finish") }
                                return
                            }
                            HLog.e("$TAG 聊天 Fragment 命中虚拟分组: talker=$talker")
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
        HLog.i("$TAG 聊天 Fragment 重定向: $ok")
        return ok
    }

    /** 自绘分组页没有微信原生菜单，长按行时弹模块自己的快捷菜单（微信菜单观感）。 */
    private fun showGroupRowMenu(activity: Activity, anchor: View, groupTalker: String, groupId: String, conversationId: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val group = ConversationGroupStore.load(activity).firstOrNull { it.id == groupId } ?: return
        val pinned = conversationId in group.pinnedConversationIds
        val bottom = conversationId in group.bottomConversationIds
        val options = ConversationGroupRowMenuPopup.options(pinned, bottom)
        ConversationGroupRowMenuPopup.show(activity, anchor, options.map { it.label }) { index ->
            val option = options.getOrNull(index) ?: return@show
            performGroupRowAction(activity, groupTalker, groupId, conversationId, option.action)
        }
    }

    private fun performGroupRowAction(
        activity: Activity,
        groupTalker: String,
        groupId: String,
        conversationId: String,
        action: ConversationGroupRowMenuPopup.Action
    ) {
        when (action) {
            ConversationGroupRowMenuPopup.Action.REMOVE -> {
                val success = ConversationGroupStore.setConversationGroup(activity, conversationId, null)
                HLog.i("$TAG 长按菜单: action=REMOVE ok=" + success + " id=" + conversationId)
                Toast.makeText(activity, if (success) "已移出当前分组" else "移出会话失败", Toast.LENGTH_SHORT).show()
                if (success) refreshGroupOverlay(activity, groupTalker)
            }
            ConversationGroupRowMenuPopup.Action.MOVE -> ConversationGroupQuickDialog.show(
                activity = activity,
                talker = conversationId,
                onChanged = { refreshGroupOverlay(activity, groupTalker) }
            )
            ConversationGroupRowMenuPopup.Action.PIN, ConversationGroupRowMenuPopup.Action.UNPIN -> {
                val pin = action == ConversationGroupRowMenuPopup.Action.PIN
                val success = ConversationGroupStore.setConversationPinned(activity, groupId, conversationId, pin)
                HLog.i("$TAG 长按菜单: action=" + action.name + " ok=" + success)
                Toast.makeText(
                    activity,
                    when {
                        !success -> "更新分组置顶失败"
                        pin -> "已在当前分组置顶"
                        else -> "已取消当前分组置顶"
                    },
                    Toast.LENGTH_SHORT
                ).show()
                if (success) refreshGroupOverlay(activity, groupTalker)
            }
            ConversationGroupRowMenuPopup.Action.BOTTOM, ConversationGroupRowMenuPopup.Action.UNBOTTOM -> {
                val bottom = action == ConversationGroupRowMenuPopup.Action.BOTTOM
                val success = ConversationGroupStore.setConversationBottom(activity, groupId, conversationId, bottom)
                HLog.i("$TAG 长按菜单: action=" + action.name + " ok=" + success)
                Toast.makeText(
                    activity,
                    when {
                        !success -> "更新分组置底失败"
                        bottom -> "已在当前分组置底"
                        else -> "已取消当前分组置底"
                    },
                    Toast.LENGTH_SHORT
                ).show()
                if (success) refreshGroupOverlay(activity, groupTalker)
            }
        }
    }

    private fun refreshGroupOverlay(activity: Activity, groupTalker: String) {
        showGroupPageOverlay(activity, groupTalker, refresh = true)
        runCatching { ConversationGroupHomeProjection.refresh() }
    }

    private data class GroupPagePalette(
        val background: Int,
        val primary: Int,
        val secondary: Int,
        val tertiary: Int,
        val divider: Int
    )

    /** 自绘分组页配色：跟随系统深浅色。 */
    private fun groupPagePalette(activity: Activity): GroupPagePalette {
        val night = (activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return if (night) {
            GroupPagePalette(0xFF191919.toInt(), 0xFFE6E6E6.toInt(), 0xFF9A9A9A.toInt(), 0xFF8A8A8A.toInt(), 0xFF2A2A2A.toInt())
        } else {
            GroupPagePalette(0xFFFFFFFF.toInt(), 0xFF202020.toInt(), 0xFF969696.toInt(), 0xFFAAAAAA.toInt(), 0xFFEBEBEB.toInt())
        }
    }

    /** 过渡遮罩：虚拟分组打开/返回瞬间用聊天背景色盖住底层页面，避免闪出「非好友」页。 */
    private fun ensureTransitionMask(activity: Activity): android.view.View? {
        val decor = activity.window?.decorView as? ViewGroup ?: return null
        decor.findViewWithTag<android.view.View>(TRANSITION_MASK_TAG)?.let { return it }
        val mask = android.view.View(activity).apply {
            tag = TRANSITION_MASK_TAG
            isClickable = false
            isFocusable = false
            setBackgroundColor(transitionMaskColor(activity))
        }
        runCatching {
            decor.addView(
                mask,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }.onFailure { return null }
        decor.postDelayed({ runCatching { removeTransitionMask(activity) } }, 1200L)
        return mask
    }

    private fun removeTransitionMask(activity: Activity) {
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val mask = decor.findViewWithTag<android.view.View>(TRANSITION_MASK_TAG) ?: return
        (mask.parent as? ViewGroup)?.removeView(mask)
    }

    private fun transitionMaskColor(activity: Activity): Int {
        val night = (activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return if (night) Color.rgb(25, 25, 25) else Color.rgb(237, 237, 237)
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
        ensureTransitionMask(activity)
        val group = ConversationGroupStore.load(activity)
            .firstOrNull { ConversationGroupRuntime.virtualTalker(it.id) == talker } ?: return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val previous = activeOverlays[activity]
        if (previous != null && !refresh) {
            previous.bringToFront()
            ensureBackCallback(activity)
            removeTransitionMask(activity)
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
            .sortedWith(
                compareBy<String> { id ->
                    when {
                        id in group.pinnedConversationIds -> 0
                        id in group.bottomConversationIds -> 2
                        else -> 1
                    }
                }.thenByDescending { id ->
                    (details[id]?.get("conversationTime") as? Number)?.toLong() ?: 0L
                }
            )
            .map { id ->
                id to (contacts?.getDisplayName(id)?.takeIf { it.isNotBlank() } ?: id)
            }
        activity.runOnUiThread {
            val palette = groupPagePalette(activity)
            val page = FrameLayout(activity).apply {
                setBackgroundColor(palette.background)
                isClickable = true
                setPadding(0, dp(40), 0, 0)
            }
            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette.background)
            }
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setBackgroundColor(palette.background)
            }
            header.addView(TextView(activity).apply {
                text = "‹"
                textSize = 32f
                gravity = Gravity.CENTER
                setTextColor(palette.primary)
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
                setTextColor(palette.primary)
            }, LinearLayout.LayoutParams(0, dp(52), 1f))
            header.addView(TextView(activity).apply {
                text = "⋯"
                textSize = 24f
                gravity = Gravity.CENTER
                setTextColor(palette.primary)
                setOnClickListener {
                    HLog.d("$TAG 打开分组菜单: group=" + group.id)
                    ConversationGroupMenu.show(activity, group.id) {
                        refreshGroupOverlay(activity, talker)
                    }
                }
            }, LinearLayout.LayoutParams(dp(44), dp(52)))
            content.addView(header, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(64)
            ))
            content.addView(View(activity).apply {
                setBackgroundColor(palette.divider)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
            val list = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(palette.background)
            }
            rows.forEach { (id, name) ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    minimumHeight = dp(68)
                    isClickable = true
                    setOnLongClickListener {
                        HLog.i("$TAG 长按分组行: id=$id group=" + group.id)
                        showGroupRowMenu(activity, it, talker, group.id, id)
                        true
                    }
                    setOnClickListener {
                        HLog.i("$TAG 点击分组行: id=$id")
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
                val digest = ConversationGroupRowPreview.preview(
                    content = (detail["content"] as? String).orEmpty(),
                    msgType = (detail["msgType"] as? Number)?.toInt() ?: 0,
                    nativeDigest = (detail["digest"] as? String).orEmpty(),
                    digestUser = (detail["digestUser"] as? String).orEmpty(),
                    chatId = id,
                    contacts = contacts
                )
                fun logSnippet(value: String?): String =
                    value.orEmpty().replace('\n', ' ').replace('\r', ' ').take(100)
                HLog.d(
                    "$TAG 分组行摘要: id=" + id +
                        " msgType=" + (detail["msgType"] ?: "null") +
                        " digest=" + logSnippet(detail["digest"] as? String) +
                        " digestUser=" + logSnippet(detail["digestUser"] as? String) +
                        " content=" + logSnippet(detail["content"] as? String) +
                        " -> " + logSnippet(digest)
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
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = dp(6).toFloat()
                        setColor(avatarColor)
                    }
                }
                val avatarFallback = TextView(activity).apply {
                    text = name.take(1)
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = dp(6).toFloat()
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
                    setTextColor(palette.primary)
                    maxLines = 1
                })
                text.addView(TextView(activity).apply {
                    this.text = digest
                    textSize = 13f
                    setTextColor(palette.secondary)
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
                    setTextColor(palette.tertiary)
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
                    setBackgroundColor(palette.divider)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
            }
            val scroll = android.widget.ScrollView(activity).apply {
                isFillViewport = true
                isNestedScrollingEnabled = true
                // 防止底层微信 RecyclerView/父容器抢走纵向滑动。
                setOnTouchListener { view, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    false
                }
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
            // 自绘分组页入场动画：轻微右移 + 淡入，返回保持即时移除以免白帧。
            if (previous == null) {
                page.alpha = 0f
                page.translationX = dp(28).toFloat()
                page.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(190L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                    .start()
            }
        decor.postDelayed({ runCatching { removeTransitionMask(activity) } }, 220L)
            activeGroupTalkers[activity] = talker
            page.bringToFront()
            ensureBackCallback(activity)
            HLog.d("$TAG 分组页已显示: ${rows.size} 行")
        }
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

    private fun findVirtualField(target: Any): String? {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in fieldsOf(current)) {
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
            HLog.d("$TAG 点击桥 install 进入")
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
        pendingUserTalkers.add(talker)
        runCatching {
            activity.startActivity(
                Intent().setClassName(activity, CHATTING_UI).also {
                    it.putExtra(CHAT_USER, talker)
                }
            )
        }.onFailure {
            HLog.e("$TAG 点击桥打开分组失败: ${it.message}", it)
        }
    }

    /** 类 -> 声明字段缓存：反射扫描时避免反复 getDeclaredFields。 */
    private val declaredFieldsCache =
        java.util.concurrent.ConcurrentHashMap<Class<*>, List<java.lang.reflect.Field>>()

    private fun fieldsOf(clazz: Class<*>): List<java.lang.reflect.Field> =
        declaredFieldsCache.getOrPut(clazz) { KavaReflector.declaredFields(clazz) }

    /** 框架类不可能持有微信的虚拟会话 talker，深度扫描时直接跳过。 */
    private fun isFrameworkClass(clazz: Class<*>): Boolean {
        val name = clazz.name
        return name.startsWith("java.") || name.startsWith("android.") ||
            name.startsWith("androidx.") || name.startsWith("kotlin.")
    }

    /** 同一个 ChattingUIProxy 在一次进入里会被多次回调，扫描结果短时间内复用。 */
    private val proxyScanMemo = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Long>())

    /** 只记录超过阈值的耗时，避免日志刷屏；用于定位"打开聊天/回首页"卡顿。 */
    private fun logSlow(event: String, startedAt: Long, detail: String?) {
        val cost = android.os.SystemClock.uptimeMillis() - startedAt
        if (cost >= 4L) {
            HLog.e("$TAG 耗时 $event: ${cost}ms" + (detail?.let { " ($it)" } ?: ""))
        }
    }

    private fun attach(recyclerView: RecyclerView) {
        // 分组未启用时不要给全 App 的 RecyclerView 都挂监听。
        if (!ConversationGroupRuntime.isActive()) return
        if (!installedViews.add(recyclerView)) return
        HLog.d("$TAG 点击桥挂载 RecyclerView: ${recyclerView.javaClass.name}")
        recyclerView.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (!ConversationGroupRuntime.isActive()) return false
                if (e.action != MotionEvent.ACTION_UP) return false
                val child = rv.findChildViewUnder(e.x, e.y) ?: return false
                val position = rv.getChildAdapterPosition(child)
                if (position < 0) return false
                val adapter = rv.adapter ?: return false
                val data = KavaReflector.invokeMethod(adapter, "getData") as? List<*> ?: return false
                val talker = virtualTalker(data.getOrNull(position)) ?: return false
                val activity = findActivity(rv.context) ?: return false
                HLog.i("$TAG 点击桥命中: talker=$talker")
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
        val data = KavaReflector.invokeMethod(adapter, "getData") as? List<*> ?: return
        val talker = virtualTalker(data.getOrNull(position)) ?: return
        pendingUserTalkers.add(talker)
        HLog.e("$TAG 触摸记录分组点击: talker=$talker")
    }

    private fun virtualTalker(item: Any?): String? {
        if (item == null) return null
        var current: Class<*>? = item.javaClass
        while (current != null && current != Any::class.java) {
            for (field in KavaReflector.declaredFields(current)) {
                if (field.type != String::class.java) continue
                val value = KavaReflector.readField(field, item) as? String ?: continue
                if (value.startsWith(VIRTUAL_PREFIX)) return value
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
