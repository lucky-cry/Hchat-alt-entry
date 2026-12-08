package h.Hchat.hooks.items.hchatextra

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.dexkit.DexMethodCache
import h.Hchat.dexkit.locators.MessageDetailsLocators
import h.Hchat.event.Events
import h.Hchat.hooks.api.model.WeChatMessage
import h.Hchat.hooks.api.model.WeChatMessageTypes
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.hooks.items.hideavatar.HideChatAvatarSettings
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.VoiceForwardMiuixDialog
import h.Hchat.utils.KavaReflector
import org.json.JSONObject
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

class HchatExtraFeature : BaseFeature() {
    private var hooker: HchatExtraHooker? = null

    override fun featureId(): String = ID

    override fun name(): String = "分支扩展功能"

    override fun onFeatureInit(context: FeatureContext) {
        HchatExtraSettings.migrateLegacyPreferences(context.hostContext())
        registerSettingsProvider(MessageDetailsSettingsProvider())
        registerSettingsProvider(GroupMemberHistorySettingsProvider())
        registerSettingsProvider(GroupMemberInviterSettingsProvider())
        registerSettingsProvider(RedPacketDetailsSettingsProvider())
        registerSettingsProvider(SkipWebRiskSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        hooker = HchatExtraHooker(context, ::logError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) {
            scheduleInstall()
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker?.destroy()
        hooker = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            hooker?.install() == true
        }
        DexInstallScheduler.schedule("hchat_extra_message_details", "消息显示时间") {
            hooker?.installMessageDetails() == true
        }
        DexInstallScheduler.schedule("hchat_extra_forwarded_types", "聊天记录消息类型") {
            hooker?.installForwardedRecordTypes() == true
        }
    }

    companion object {
        const val ID = "hchat_extra"

        /** 其他功能可以监听聊天消息行绑定，用于在原消息上叠加标记。 */
        fun addMessageBindListener(listener: (View, Any?) -> Unit): AutoCloseable =
            h.Hchat.hooks.api.message.MessageRowBindBus.addListener(listener)

        internal fun dispatchMessageBind(root: View, message: Any?) {
            h.Hchat.hooks.api.message.MessageRowBindBus.dispatch(root, message)
        }
    }
}

private class HchatExtraHooker(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val prefs = HchatStorage.preferences(context.hostContext(), HchatExtraSettings.PREFS_NAME)
    private val hideAvatarPrefs = HchatStorage.preferences(
        context.hostContext(),
        HideChatAvatarSettings.PREFS_NAME
    )
    private val methodPrefs = DexMethodCache.prefs(context.hostContext(), "Hchat_extra_method_cache")
    private val hookedClasses = Collections.newSetFromMap(ConcurrentHashMap<Class<*>, Boolean>())
    private val messageDetailsBindStates = ThreadLocal<ArrayDeque<MessageDetailsBindState>>()
    @Volatile private var messageDetailsConfig = MessageDetailsConfigStore.read(prefs)
    @Volatile private var hideSelfAvatar = hideAvatarPrefs.getBoolean(
        HideChatAvatarSettings.KEY_HIDE_SELF,
        HideChatAvatarSettings.DEFAULT_HIDE_SELF
    )
    @Volatile private var hideOtherAvatar = hideAvatarPrefs.getBoolean(
        HideChatAvatarSettings.KEY_HIDE_OTHER,
        HideChatAvatarSettings.DEFAULT_HIDE_OTHER
    )
    private val forwardedRecordTypes = ForwardedRecordTypeLabels(
        context,
        enabled = { messageDetailsConfig.enabled && "type" in messageDetailsConfig.tokens },
        styleLabel = { label, text -> MessageDetailsViewSupport.applyForwardedRecordLabel(label, text, messageDetailsConfig) },
        logger = logger
    )
    private val messageDetailsPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key in MessageDetailsConfigStore.configKeys) {
            messageDetailsConfig = MessageDetailsConfigStore.read(prefs)
            forwardedRecordTypes.refresh()
        }
        when {
            key in MessageDetailsConfigStore.colorKeys -> refreshAttachedMessageDetailsLabels()
            key in MessageDetailsConfigStore.rebindKeys -> refreshAttachedMessageDetailsLayouts()
        }
    }
    private val hideAvatarPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == HideChatAvatarSettings.KEY_HIDE_SELF || key == HideChatAvatarSettings.KEY_HIDE_OTHER) {
            hideSelfAvatar = hideAvatarPrefs.getBoolean(
                HideChatAvatarSettings.KEY_HIDE_SELF,
                HideChatAvatarSettings.DEFAULT_HIDE_SELF
            )
            hideOtherAvatar = hideAvatarPrefs.getBoolean(
                HideChatAvatarSettings.KEY_HIDE_OTHER,
                HideChatAvatarSettings.DEFAULT_HIDE_OTHER
            )
            refreshAttachedMessageDetailsLayouts()
        }
    }
    private val bindLocator = MessageBindLocator(context, methodPrefs, logger) { methodCacheKey() }

    init {
        MessageDetailsConfigStore.migrate(prefs)
        messageDetailsConfig = MessageDetailsConfigStore.read(prefs)
        prefs.registerOnSharedPreferenceChangeListener(messageDetailsPrefsListener)
        hideAvatarPrefs.registerOnSharedPreferenceChangeListener(hideAvatarPrefsListener)
    }

    fun destroy() {
        forwardedRecordTypes.destroy()
        prefs.unregisterOnSharedPreferenceChangeListener(messageDetailsPrefsListener)
        hideAvatarPrefs.unregisterOnSharedPreferenceChangeListener(hideAvatarPrefsListener)
        val labels = MessageDetailsBindingRegistry.labels()
        labels.forEach { MessageDetailsLabelCleaner.removeMessageDetailsLabel(it) }
        val containers = MessageDetailsPaddingRegistry.containers()
        containers.forEach { MessageDetailsPaddingRegistry.restore(it) }
        MessageDetailsListenerQueues.attach.clear()
        MessageDetailsListenerQueues.retry.clear()
        MessageDetailsListenerQueues.color.clear()
        MessageDetailsBindTokens.reset()
    }

    fun installForwardedRecordTypes(): Boolean = forwardedRecordTypes.install()

    fun install(): Boolean {
        var hooked = 0
        runCatching {
            if (installSkipWebRisk()) hooked++
            if (installRedPacketDetails()) hooked++
            if (installGroupMemberHistory()) hooked++
        }.onFailure {
            logger("Hchat扩展功能安装异常", it)
        }
        return hooked > 0
    }

    private fun enabled(key: String, def: Boolean): Boolean =
        prefs.getBoolean(key, def)

    private fun installSkipWebRisk(): Boolean {
        var hooked = false
        val intercept = locateMethod(
            "web_risk_intercept_enabled",
            listOf("MicroMsg.WebViewHighRiskAdH5Interceptor", "isInterceptEnabled, expt=")
        ) ?: return false
        hooked = HchatExtraHookSupport.hookOnce(intercept) { param ->
            if (enabled(HchatExtraSettings.KEY_SKIP_WEB_RISK, HchatExtraSettings.DEFAULT_SKIP_WEB_RISK)) {
                param.result = false
            }
        } || hooked
        val safe = locateMethodsInClass(
            "web_risk_url_safe",
            intercept.declaringClass,
            listOf("http", "https")
        ).firstOrNull { it.returnType == java.lang.Boolean.TYPE || it.returnType == java.lang.Boolean::class.java }
            ?: return hooked
        hooked = HchatExtraHookSupport.hookOnce(safe) { param ->
            if (enabled(HchatExtraSettings.KEY_SKIP_WEB_RISK, HchatExtraSettings.DEFAULT_SKIP_WEB_RISK)) {
                param.result = true
            }
        } || hooked
        return hooked
    }

    private fun installRedPacketDetails(): Boolean {
        var hooked = false
        locateRedPacketTimeFormatterMethod()?.let { method ->
            hooked = HchatExtraHookSupport.hookAfterOnce(method) { param ->
                if (!enabled(HchatExtraSettings.KEY_RED_PACKET_DETAILS, HchatExtraSettings.DEFAULT_RED_PACKET_DETAILS)) return@hookAfterOnce
                val timestamp = (param.args?.getOrNull(1) as? Number)?.toLong()
                    ?.takeIf { it in RED_PACKET_TIME_MILLIS_RANGE }
                    ?: return@hookAfterOnce
                param.result = HchatExtraTimeFormatter.formatRecordTime(timestamp)
            } || hooked
        }
        val bindMethod = locateMethod(
            "lucky_money_detail_bind_direct",
            listOf("MicroMsg.LuckyMoneyDetailUI", "try get user contact: %s")
        )
        if (bindMethod != null) {
            hooked = HchatExtraHookSupport.hookAfterOnce(bindMethod) { param ->
                if (!enabled(HchatExtraSettings.KEY_RED_PACKET_DETAILS, HchatExtraSettings.DEFAULT_RED_PACKET_DETAILS)) return@hookAfterOnce
                HchatExtraRedPacketTimeBinder.bindRecord(param.args?.getOrNull(0), param.args?.getOrNull(1), context.hostContext(), { enabled(HchatExtraSettings.KEY_RED_PACKET_DETAILS, HchatExtraSettings.DEFAULT_RED_PACKET_DETAILS) }, MessageDetailsHolderLocator::findRootView, HchatExtraReflection::methodsRecursive, HchatExtraReflection::fieldsRecursive)
            } || hooked
        }

        val classes = locateClasses(
            "lucky_money_scene_classes",
            listOf(
                listOf("MicroMsg.NetSceneOpenLuckyMoney", "/cgi-bin/mmpay-bin/openwxhb"),
                listOf("MicroMsg.NetSceneLuckyMoneyDetail", "/cgi-bin/mmpay-bin/qrydetailwxhb")
            )
        )
        classes.forEach { clazz ->
            KavaReflector.declaredMethods(clazz)
                .firstOrNull { method ->
                    method.name == "onGYNetEnd" &&
                        method.parameterTypes.size == 3 &&
                        method.parameterTypes[0] == Integer.TYPE &&
                        method.parameterTypes[1] == String::class.java &&
                        JSONObject::class.java.isAssignableFrom(method.parameterTypes[2])
                }?.let { method ->
                    hooked = HchatExtraHookSupport.hookOnce(method) { param ->
                        if (!enabled(HchatExtraSettings.KEY_RED_PACKET_DETAILS, HchatExtraSettings.DEFAULT_RED_PACKET_DETAILS)) return@hookOnce
                        val json = param.args?.getOrNull(2) as? JSONObject ?: return@hookOnce
                        HchatExtraRedPacketData.processRedPacketJson(json)
                    } || hooked
                }
        }
        return hooked
    }

    private fun locateRedPacketTimeFormatterMethod(): Method? {
        val methodCacheKey = methodCacheKey()
        DexMethodCache.load(methodPrefs, methodCacheKey, context.hostClassLoader(), "lucky_money_time_formatter")
            ?.takeIf { HchatExtraRedPacketTimeBinder.isRedPacketTimeFormatterMethod(it) }
            ?.let { return it }
        val method = runCatching {
            MessageDetailsLocators.findRedPacketTimeFormatter(context)
                .mapNotNull { it.toRuntimeMethodOrNull() }
                .firstOrNull { HchatExtraRedPacketTimeBinder.isRedPacketTimeFormatterMethod(it) }
        }.getOrElse {
            logger("红包详情时间格式化定位失败", it)
            null
        }
        if (method != null) DexMethodCache.save(methodPrefs, methodCacheKey, "lucky_money_time_formatter", method)
        else DexMethodCache.clear(methodPrefs, methodCacheKey, "lucky_money_time_formatter")
        return method
    }

    private fun installGroupMemberHistory(): Boolean {
        var hooked = false
        val clazz = KavaReflector.loadClass("com.tencent.mm.plugin.profile.ui.ContactInfoUI", context.hostClassLoader())
            ?: return false
        val firstInstall = hookedClasses.add(clazz)
        KavaReflector.findMethodRecursive(clazz, "initView")?.let { method ->
            hooked = HchatExtraHookSupport.hookAfterOnce(method) { param ->
                val activity = param.thisObject as? Activity ?: return@hookAfterOnce
                if (enabled(HchatExtraSettings.KEY_GROUP_MEMBER_HISTORY, HchatExtraSettings.DEFAULT_GROUP_MEMBER_HISTORY)) {
                    HchatExtraGroupHistory.installFromList(activity, context)
                }
                if (enabled(HchatExtraSettings.KEY_GROUP_MEMBER_INVITER, HchatExtraSettings.DEFAULT_GROUP_MEMBER_INVITER)) {
                    HchatExtraGroupInviter.installFromList(activity, context)
                }
            } || hooked
        }
        HchatExtraReflection.methodsRecursive(clazz).firstOrNull { it.name == "onPreferenceTreeClick" }?.let { method ->
            hooked = HchatExtraHookSupport.hookOnce(method) { param ->
                val activity = param.thisObject as? Activity ?: return@hookOnce
                if (!enabled(HchatExtraSettings.KEY_GROUP_MEMBER_HISTORY, HchatExtraSettings.DEFAULT_GROUP_MEMBER_HISTORY)) return@hookOnce
                val pref = HchatExtraGroupHistory.clickedPreference(param.args)
                    ?: return@hookOnce
                HchatExtraGroupHistory.open(activity, context)
                param.result = true
            } || hooked
        }
        if (!hooked && firstInstall) hookedClasses.remove(clazz)
        return hooked
    }

    fun installMessageDetails(): Boolean {
        return MessageDetailsHookInstaller(
            logger,
            bindLocator,
            object : MessageDetailsHookListener {
                override fun before(
                    param: HookParam,
                    bind: Method,
                    isAdapterBind: Boolean,
                    adapterClass: Class<*>?
                ) {
                    val state = runCatching {
                        captureMessageDetailsBindState(param.args)
                    }.getOrElse {
                        logger("消息显示时间绑定前状态读取失败", it)
                        MessageDetailsBindState(null)
                    }
                    val stack = messageDetailsBindStates.get()
                        ?: ArrayDeque<MessageDetailsBindState>().also(messageDetailsBindStates::set)
                    stack.addLast(state)
                }

                override fun after(
                    param: HookParam,
                    bind: Method,
                    isAdapterBind: Boolean,
                    adapterClass: Class<*>?
                ) {
                    val stack = messageDetailsBindStates.get()
                    val state = stack?.pollLast() ?: MessageDetailsBindState(null)
                    val outer = stack?.lastOrNull { state.root != null && it.root === state.root }
                    if (outer != null && state.message != null) outer.message = state.message
                    if (stack?.isEmpty() == true) messageDetailsBindStates.remove()
                    state.root?.let { root ->
                        HchatExtraFeature.dispatchMessageBind(root, state.message)
                    }
                    if (outer != null || !messageDetailsConfig.enabled || param.hasThrowable) return
                    runCatching {
                        bindBottomMessageDetails(
                            param.thisObject, param.args, 0,
                            state.holder, state.message, state.root
                        )
                    }.onFailure { logger("消息显示时间绑定失败", it) }
                }
            }
        ).install()
    }

    private fun captureMessageDetailsBindState(args: Array<Any?>?): MessageDetailsBindState {
        val (adapterHolder, holderRoot) = HchatExtraMessageResolver.bindHolderAndRoot(args, MessageDetailsHolderLocator::findRootView)
            ?: return MessageDetailsBindState(null)
        if (HchatExtraAvatarLocator.isScrollingContainer(holderRoot)) return MessageDetailsBindState(null)
        val root = MessageDetailsViewSupport.messageRowRoot(holderRoot)
        val holder = holderRoot.tag?.takeIf { MessageDetailsHolderLocator.isMessageDetailsHolder(it, root) }
        val state = MessageDetailsBindState(holder, root, HchatExtraMessageResolver.resolveFromBindArgs(args))
        // A full/payload adapter bind invokes the item hook synchronously. Clean each row
        // once and mount from its outermost hook after all native mutations finish.
        if (messageDetailsBindStates.get()?.any { it.root === root } == true) return state
        MessageDetailsListenerQueues.attach.cancel(root)
        MessageDetailsBindTokens.token(root)
        MessageDetailsListenerQueues.retry.cancel(root)
        MessageDetailsLabelCleaner.removeMessageDetailsFromRoot(root)
        return state
    }

    private fun locateMethod(cacheName: String, strings: List<String>, searchPackage: String? = null): Method? {
        val methodCacheKey = methodCacheKey()
        DexMethodCache.load(methodPrefs, methodCacheKey, context.hostClassLoader(), cacheName)?.let { return it }
        val method = runCatching {
            MessageDetailsLocators.findMethodByStrings(context, strings, searchPackage)
                .firstNotNullOfOrNull { it.toRuntimeMethodOrNull() }
        }.getOrElse {
            logger("DexKit定位失败: $cacheName", it)
            null
        }
        if (method != null) DexMethodCache.save(methodPrefs, methodCacheKey, cacheName, method)
        else DexMethodCache.clear(methodPrefs, methodCacheKey, cacheName)
        return method
    }

    private fun locateMethodsInClass(cacheName: String, clazz: Class<*>, strings: List<String>): List<Method> {
        val methodCacheKey = methodCacheKey()
        val cached = DexMethodCache.loadList(methodPrefs, methodCacheKey, context.hostClassLoader(), cacheName)
            .filter { it.declaringClass == clazz }
        if (cached.isNotEmpty()) return cached
        val methods = runCatching {
            MessageDetailsLocators.findMethodsInClass(context, clazz, strings)
                .mapNotNull { it.toRuntimeMethodOrNull() }
        }.getOrElse {
            logger("DexKit定位失败: $cacheName", it)
            emptyList()
        }
        if (methods.isNotEmpty()) DexMethodCache.saveList(methodPrefs, methodCacheKey, cacheName, methods)
        else DexMethodCache.clear(methodPrefs, methodCacheKey, cacheName)
        return methods
    }

    private fun MethodData.toRuntimeMethodOrNull(): Method? {
        return runCatching { getMethodInstance(context.hostClassLoader()) }.getOrNull()
    }

    private fun locateClasses(cacheName: String, stringGroups: List<List<String>>): List<Class<*>> {
        val methodCacheKey = methodCacheKey()
        val cached = DexMethodCache.prefs(context.hostContext(), "Hchat_extra_class_cache")
        val classes = linkedSetOf<Class<*>>()
        stringGroups.forEachIndexed { index, strings ->
            val key = "${cacheName}_$index"
            val preferenceKey = HchatExtraCacheKey.forLookup(methodCacheKey, key)
            preferenceKey?.let { cached.getString(it, null) }?.let { name ->
                KavaReflector.loadClass(name, context.hostClassLoader())?.let { classes += it }
            }
            if (classes.size > index) return@forEachIndexed
            val clazz = runCatching {
                context.dexKitBridge().findClass(
                    FindClass().apply {
                        matcher(ClassMatcher().apply { usingStrings(strings) })
                    }
                ).firstOrNull()?.let { KavaReflector.loadClass(it.name, context.hostClassLoader()) }
            }.getOrElse {
                logger("DexKit定位类失败: $key", it)
                null
            }
            if (clazz != null) {
                classes += clazz
                preferenceKey?.let { cached.edit().putString(it, clazz.name).apply() }
            } else if (preferenceKey != null) {
                cached.edit().remove(preferenceKey).apply()
            }
        }
        return classes.toList()
    }

    private fun methodCacheKey(): String {
        return DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
    }

    private fun messageDetails(
        message: Any,
        knownType: Int? = null,
        includeContent: Boolean = false
    ): MessageDetails = HchatExtraMessageDetailsFactory.create(
        message,
        knownType,
        includeContent,
        messageDetailsConfig.tokens
    )

    private fun bindBottomMessageDetails(
        bindObject: Any?,
        args: Array<Any?>?,
        attempt: Int,
        capturedHolder: Any? = null,
        capturedMessage: Any? = null,
        capturedRoot: View? = null
    ): Boolean {
        // 绑定前状态里已经反射解析过 holder 与行根容器，命中时直接复用，
        // 不再为每条消息重复 findRootView / 父链遍历。重试路径仍走完整解析。
        val holder: Any
        val holderRoot: View
        if (capturedRoot != null) {
            holderRoot = capturedRoot
            // 捕获阶段 holder 可能没解析出来（行 tag 不是 holder），这不算失败，补一次解析。
            holder = capturedHolder
                ?: HchatExtraMessageResolver.bindHolderAndRoot(args, MessageDetailsHolderLocator::findRootView)?.first
                ?: return false
        } else {
            val resolved = HchatExtraMessageResolver.bindHolderAndRoot(args, MessageDetailsHolderLocator::findRootView) ?: return false
            holder = resolved.first
            holderRoot = resolved.second
            if (HchatExtraAvatarLocator.isScrollingContainer(holderRoot)) return false
        }
        val root = capturedRoot ?: MessageDetailsViewSupport.messageRowRoot(holderRoot)
        MessageDetailsListenerQueues.retry.cancel(root)
        val nativeMessage = capturedMessage ?: HchatExtraMessageResolver.resolveFromBindArgs(args)
            ?: HchatExtraMessageResolver.resolveFromAdapter(bindObject, HchatExtraMessageResolver.bindPosition(args), bindLocator.locateChattingDataAdapterClass())
        if (nativeMessage == null) {
            if (attempt >= MESSAGE_DETAILS_MAX_RETRY) {
                MessageDetailsLabelCleaner.removeMessageDetailsFromRoot(root)
                MessageDetailsBindingDiagnostics.logFailure("message", holder, root)
            }
            scheduleMessageDetailsRetry(root, bindObject, args, attempt, capturedHolder)
            return false
        }
        val messageType = HchatExtraMessageResolver.messageType(nativeMessage)
        if (!MessageDetailsVisibility.shouldShow(messageType)) {
            MessageDetailsLabelCleaner.clearExcludedMessageDetails(root)
            return true
        }
        val details = messageDetails(nativeMessage, knownType = messageType)
        val viewTag = holderRoot.tag?.takeIf { MessageDetailsHolderLocator.isMessageDetailsHolder(it, root) }
            ?: capturedHolder?.takeIf { MessageDetailsHolderLocator.isMessageDetailsHolder(it, root) }
            ?: holder
        val label = MessageDetailsHolderLocator.findTimeTextView(viewTag)
        val inserted = insertMessageDetailsLabel(root, label, viewTag, details, nativeMessage = nativeMessage)
        if (!inserted) {
            if (attempt >= MESSAGE_DETAILS_MAX_RETRY) {
                MessageDetailsLabelCleaner.removeMessageDetailsFromRoot(root)
                MessageDetailsBindingDiagnostics.logFailure("layout", viewTag, root)
            }
            scheduleMessageDetailsRetry(root, bindObject, args, attempt, viewTag, nativeMessage)
        }
        return inserted
    }

    private fun scheduleMessageDetailsRetry(
        root: View,
        bindObject: Any?,
        args: Array<Any?>?,
        attempt: Int,
        holder: Any?,
        nativeMessage: Any? = null
    ) {
        if (attempt >= MESSAGE_DETAILS_MAX_RETRY) return
        val nextAttempt = attempt + 1
        val token = MessageDetailsBindTokens.token(root)
        val bindArgs = args?.copyOf()
        MessageDetailsListenerQueues.retry.schedule(root, root) {
            if (MessageDetailsBindTokens.isCurrent(root, token, messageDetailsConfig.enabled)) {
                bindBottomMessageDetails(bindObject, bindArgs, nextAttempt, holder, nativeMessage)
            }
        }
    }

    private fun showMessageDetailsDialog(context: Context, details: MessageDetails) {
        val raw = HchatExtraReflection.stripGroupSenderPrefix(details.content).ifBlank { details.body }.ifBlank { details.msgSource }
        val shouldFormat = prefs.getBoolean(
                HchatExtraSettings.KEY_MESSAGE_DETAILS_FORMAT_CONTENT,
                HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT_CONTENT
            ) || looksLikeXml(raw)
        val initialText = if (shouldFormat) {
            HchatExtraReflection.formatXmlLikeContent(raw)
        } else {
            raw
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padH = HchatExtraReflection.dp(context, 8f)
            val padTop = HchatExtraReflection.dp(context, 4f)
            setPadding(padH, padTop, padH, 0)
        }

        val searchStatusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val status = TextView(context).apply {
            textSize = 11f
            setTextColor(Color.GRAY)
            text = "搜索"
        }
        val closeSearchButton = TextView(context).apply {
            text = "×"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(33, 150, 243))
            visibility = View.GONE
        }
        searchStatusRow.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchStatusRow.addView(closeSearchButton, LinearLayout.LayoutParams(HchatExtraReflection.dp(context, 40f), ViewGroup.LayoutParams.WRAP_CONTENT))

        val searchPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, HchatExtraReflection.dp(context, 4f), 0, 0)
        }
        searchPanel.addView(searchStatusRow)
        val searchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val searchInput = EditText(context).apply {
            hint = "搜索"
            setSingleLine(true)
            textSize = 12f
        }
        val replaceInput = EditText(context).apply {
            hint = "替换为"
            setSingleLine(true)
            textSize = 12f
        }
        searchRow.addView(searchInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(replaceInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchPanel.addView(searchRow)
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun compactAction(title: String): TextView = TextView(context).apply {
            text = title
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(33, 150, 243))
            val padH = HchatExtraReflection.dp(context, 8f)
            val padV = HchatExtraReflection.dp(context, 4f)
            setPadding(padH, padV, padH, padV)
        }
        val prevButton = compactAction("上一个")
        val nextButton = compactAction("下一个")
        val replaceButton = compactAction("替换")
        val replaceAllButton = compactAction("全部替换")
        actionRow.addView(prevButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actionRow.addView(nextButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actionRow.addView(replaceButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actionRow.addView(replaceAllButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchPanel.addView(actionRow)
        root.addView(searchPanel)

        val mentionTargets = HchatExtraMessageLabelFormatter.mentionTargets(details)
        if (mentionTargets.isNotEmpty()) {
            val mentionedUsersText = TextView(context).apply {
                text = buildString {
                    append("艾特对象")
                    mentionTargets.forEach { target -> append('\n').append(target) }
                }
                setTextIsSelectable(true)
                textSize = 13f
                setTextColor(Color.GRAY)
                includeFontPadding = true
                setPadding(0, HchatExtraReflection.dp(context, 4f), 0, HchatExtraReflection.dp(context, 8f))
            }
            root.addView(
                ScrollView(context).apply {
                    isVerticalScrollBarEnabled = mentionTargets.size > 4
                    overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                    addView(
                        mentionedUsersText,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    )
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    minOf(HchatExtraReflection.dp(context, 120f), HchatExtraReflection.dp(context, 30f + mentionTargets.size * 20f))
                )
            )
        }

        val contentHeight = if (initialText.length > 600) {
            minOf(HchatExtraReflection.dp(context, 720f), (context.resources.displayMetrics.heightPixels * 0.78f).toInt())
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        val viewText = TextView(context).apply {
            text = initialText
            setTextIsSelectable(true)
            textSize = 18f
            typeface = Typeface.DEFAULT
            includeFontPadding = true
            setPadding(0, 0, 0, 0)
        }
        val viewScroll = ScrollView(context).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(
                viewText,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val editor = EditText(context).apply {
            setText(initialText)
            setSelectAllOnFocus(false)
            setHorizontallyScrolling(false)
            minLines = 14
            maxLines = 24
            textSize = 18f
            typeface = Typeface.DEFAULT
            background = null
            setPadding(0, 0, 0, 0)
            includeFontPadding = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.START or Gravity.TOP
        }
        root.addView(
            viewScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                contentHeight
            )
        )

        var currentMatch = -1
        var editMode = false
        var lastSelectedEditorText = ""
        lateinit var dialog: AlertDialog
        fun updateLastSelectedEditorText() {
            val allText = editor.text?.toString().orEmpty()
            val start = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
            val end = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtMost(allText.length)
            if (end > start) {
                lastSelectedEditorText = allText.substring(start, end)
            }
        }
        fun editedPayload(): String {
            val displayText = editor.text?.toString().orEmpty()
            return if (displayText == initialText) raw else HchatExtraReflection.unformatXmlLikeContent(displayText)
        }
        fun updateButtons() {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.text = if (editMode) "搜索" else "编辑"
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.text = if (editMode) "发送" else "关闭"
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.text = "复制"
        }
        fun enterEditMode() {
            if (editMode) return
            editMode = true
            val previousScrollY = viewScroll.scrollY
            val visibleOffset = visibleTextOffset(viewText, previousScrollY)
            root.removeView(viewScroll)
            root.addView(
                editor,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    contentHeight
                )
            )
            editor.requestFocus()
            editor.setSelection(visibleOffset.coerceIn(0, editor.text?.length ?: 0))
            editor.post {
                editor.scrollTo(0, previousScrollY)
            }
            status.text = "编辑"
            updateButtons()
        }
        fun matchPositions(): List<Int> {
            val query = searchInput.text?.toString().orEmpty()
            if (query.isEmpty()) return emptyList()
            val text = editor.text?.toString().orEmpty()
            val result = ArrayList<Int>()
            var from = 0
            while (from <= text.length) {
                val index = text.indexOf(query, from)
                if (index < 0) break
                result += index
                from = index + query.length
            }
            return result
        }
        fun showSearchPanel(show: Boolean) {
            if (show && !editMode) enterEditMode()
            searchPanel.visibility = if (show) View.VISIBLE else View.GONE
            closeSearchButton.visibility = if (show) View.VISIBLE else View.GONE
            if (contentHeight > 0 && editMode) {
                editor.layoutParams = (editor.layoutParams as LinearLayout.LayoutParams).apply {
                    height = if (show) {
                        (contentHeight - HchatExtraReflection.dp(context, 96f)).coerceAtLeast(HchatExtraReflection.dp(context, 420f))
                    } else {
                        contentHeight
                    }
                }
            }
            if (show) {
                updateLastSelectedEditorText()
                val allText = editor.text?.toString().orEmpty()
                val selectedText = lastSelectedEditorText.takeIf { it.isNotEmpty() && allText.contains(it) }.orEmpty()
                if (selectedText.isNotEmpty()) {
                    searchInput.setText(selectedText)
                    searchInput.setSelection(searchInput.text?.length ?: 0)
                    currentMatch = -1
                }
                searchInput.requestFocus()
                status.text = "搜索结果: ${matchPositions().size}"
            } else {
                status.text = "搜索"
            }
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentMatch = -1
                status.text = "搜索结果: ${matchPositions().size}"
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        fun selectMatch(next: Boolean) {
            val query = searchInput.text?.toString().orEmpty()
            if (query.isEmpty()) {
                status.text = "请输入搜索内容"
                return
            }
            val matches = matchPositions()
            status.text = "搜索结果: ${matches.size}"
            if (matches.isEmpty()) {
                currentMatch = -1
                status.text = "未找到: $query"
                return
            }
            currentMatch = if (currentMatch < 0) {
                if (next) 0 else matches.lastIndex
            } else if (next) {
                (currentMatch + 1) % matches.size
            } else {
                (currentMatch - 1 + matches.size) % matches.size
            }
            val start = matches[currentMatch]
            editor.setSelection(start, start + query.length)
            status.text = "${currentMatch + 1}/${matches.size}"
        }
        prevButton.setOnClickListener { selectMatch(false) }
        nextButton.setOnClickListener { selectMatch(true) }
        replaceButton.setOnClickListener {
            val query = searchInput.text?.toString().orEmpty()
            if (query.isEmpty()) {
                status.text = "请输入搜索内容"
                return@setOnClickListener
            }
            val start = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
            val end = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(start)
            val selected = editor.text?.subSequence(start, end)?.toString().orEmpty()
            if (selected != query) {
                selectMatch(true)
                return@setOnClickListener
            }
            val replacement = replaceInput.text?.toString().orEmpty()
            editor.text?.replace(start, end, replacement)
            currentMatch = -1
            status.text = "已替换 1 处"
            selectMatch(true)
        }
        replaceAllButton.setOnClickListener {
            val query = searchInput.text?.toString().orEmpty()
            if (query.isEmpty()) {
                status.text = "请输入搜索内容"
                return@setOnClickListener
            }
            val replacement = replaceInput.text?.toString().orEmpty()
            val oldText = editor.text?.toString().orEmpty()
            val count = matchPositions().size
            status.text = "搜索结果: $count"
            if (count <= 0) {
                status.text = "未找到: $query"
                return@setOnClickListener
            }
            editor.setText(oldText.replace(query, replacement))
            editor.setSelection(0)
            currentMatch = -1
            status.text = "已替换 $count 处"
        }

        dialog = AlertDialog.Builder(context)
            .setTitle(details.nativeClassName.ifBlank { "消息详情" })
            .setView(root)
            .setNeutralButton("编辑", null)
            .setNegativeButton("复制", null)
            .setPositiveButton("关闭", null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnLongClickListener {
            if (editMode) showSearchPanel(searchPanel.visibility != View.VISIBLE) else enterEditMode()
            true
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            if (editMode) showSearchPanel(searchPanel.visibility != View.VISIBLE) else enterEditMode()
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
            if (editMode) {
                val allText = editor.text?.toString().orEmpty()
                val start = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
                val end = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtMost(allText.length)
                val hasSelection = end > start
                val selected = if (hasSelection) allText.substring(start, end) else editedPayload()
                copyMessageDetails(context, selected)
                if (hasSelection) {
                    status.text = "已复制选中内容"
                } else {
                    dialog.dismiss()
                }
            } else {
                val allText = viewText.text?.toString().orEmpty()
                val start = minOf(viewText.selectionStart, viewText.selectionEnd).coerceAtLeast(0)
                val end = maxOf(viewText.selectionEnd, viewText.selectionStart).coerceAtMost(allText.length)
                if (end > start) {
                    copyMessageDetails(context, allText.substring(start, end))
                    Toast.makeText(context, "已复制选中内容", Toast.LENGTH_SHORT).show()
                } else {
                    copyMessageDetails(context, raw)
                    dialog.dismiss()
                }
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            if (!editMode) {
                dialog.dismiss()
            } else {
                val sent = sendEditedMessageDetails(context, details, editedPayload())
                if (sent) dialog.dismiss()
            }
        }
        status.setOnClickListener {
            showSearchPanel(searchPanel.visibility != View.VISIBLE)
        }
        status.setOnLongClickListener {
            showSearchPanel(searchPanel.visibility != View.VISIBLE)
            true
        }
        closeSearchButton.setOnClickListener {
            showSearchPanel(false)
        }
        closeSearchButton.setOnLongClickListener {
            showSearchPanel(false)
            true
        }
    }

    private fun copyMessageDetails(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("消息详情", text))
    }

    private fun visibleTextOffset(textView: TextView, scrollY: Int): Int {
        val textLength = textView.text?.length ?: 0
        val layout = textView.layout ?: return 0
        if (layout.lineCount <= 0) return 0
        val line = layout.getLineForVertical(scrollY.coerceAtLeast(0))
            .coerceIn(0, layout.lineCount - 1)
        return layout.getLineStart(line).coerceIn(0, textLength)
    }

    private fun sendEditedMessageDetails(context: Context, details: MessageDetails, text: String): Boolean {
        val payload = text.trim()
        val talker = details.talker.ifBlank { WeChatApis.chatPage()?.currentTalker().orEmpty() }
        if (talker.isBlank() || payload.isBlank()) {
            Toast.makeText(context, "发送失败：会话或内容为空", Toast.LENGTH_SHORT).show()
            return false
        }
        val lower = payload.lowercase()
        if (isImageXml(lower)) {
            Toast.makeText(context, "图片 XML 不能直接发送，请下载后走图片发送", Toast.LENGTH_SHORT).show()
            return false
        }
        val sender = WeChatApis.message().sender()
        val ok = when {
            isAppMsgXml(lower) -> sender?.sendXml(talker, payload) == true
            looksLikeXml(payload) -> {
                Toast.makeText(context, "当前只支持 AppMsg 卡片 XML 发送", Toast.LENGTH_SHORT).show()
                return false
            }
            else -> sender?.sendText(talker, payload) == true
        }
        Toast.makeText(context, if (ok) "已发送" else "发送失败", Toast.LENGTH_SHORT).show()
        return ok
    }

    private fun isAppMsgXml(lower: String): Boolean {
        return lower.contains("<appmsg") && lower.contains("</appmsg>")
    }

    private fun isImageXml(lower: String): Boolean {
        return lower.contains("<img") && !isAppMsgXml(lower)
    }

    private fun looksLikeXml(text: String): Boolean {
        val value = text.trim()
        return value.startsWith("<") && value.endsWith(">") && value.indexOf('>') > 1
    }

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is android.content.ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private fun insertMessageDetailsLabel(
        root: View,
        nativeTimeLabel: TextView?,
        holder: Any,
        details: MessageDetails,
        preferredLabel: TextView? = null,
        nativeMessage: Any? = null
    ): Boolean {
        // Preference refreshes and deferred layout/attachment callbacks use this entry too.
        if (!MessageDetailsVisibility.shouldShow(details.type)) {
            MessageDetailsLabelCleaner.clearExcludedMessageDetails(root)
            return true
        }
        val configuredAvatarHidden = HchatExtraAvatarLocator.configuredHidden(
            details.isSelf, hideSelfAvatar, hideOtherAvatar
        )
        val avatarAnchor = HchatExtraAvatarLocator.findAvatarAnchor(
            root, holder, configuredAvatarHidden, MessageDetailsViewSupport::isViewWithinRoot
        )
        if (avatarAnchor == null) {
            MessageDetailsLabelCleaner.removeMessageDetailsFromRoot(root)
            return false
        }
        val label = preferredLabel?.takeIf { it.tag == TAG_MESSAGE_DETAILS_VIEW }
            ?: MessageDetailsViewSupport.attachedMessageDetailsLabel(root)
            ?: TextView(nativeTimeLabel?.context ?: root.context).also {
                it.tag = TAG_MESSAGE_DETAILS_VIEW
            }
        // 点击时间标签查看消息详情；关闭该选项时不拦截点击，避免影响消息行。
        if (enabled(HchatExtraSettings.KEY_MESSAGE_DETAILS_CLICK, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_CLICK)) {
            label.isClickable = true
            label.setOnClickListener { anchor ->
                val binding = MessageDetailsBindingRegistry.get(label)
                val baseDetails = binding?.details ?: details
                val native = binding?.nativeMessage ?: nativeMessage
                val resolved = if (native != null) {
                    messageDetails(native, baseDetails.type, includeContent = true)
                } else {
                    baseDetails
                }
                showMessageDetailsDialog(anchor.context, resolved)
            }
        } else if (label.isClickable) {
            label.setOnClickListener(null)
            label.isClickable = false
        }
        MessageDetailsViewSupport.configureMessageDetailsLabel(label)
        MessageDetailsViewSupport.applyLabel(label, details, messageDetailsConfig)
        val container = MessageDetailsViewSupport.attachLabel(
            root,
            avatarAnchor.positionView,
            nativeTimeLabel,
            label,
            details.isSelf,
            messageDetailsConfig,
            TAG_MESSAGE_DETAILS_LAYOUT
        )
            ?: run {
                MessageDetailsLabelCleaner.removeMessageDetailsLabel(label)
                return false
            }
        MessageDetailsBindingRegistry.remember(label, root, nativeTimeLabel, holder, container, nativeMessage, details)
        observeMessageDetailsAttachment(root, label)
        return true
    }

    /** 取消息行里已经挂过的标签，复用同一实例，避免每次 bind 新建 TextView。 */
    private fun observeMessageDetailsAttachment(root: View, label: TextView) {
        val reference = WeakReference(label)
        val token = MessageDetailsBindTokens.token(root)
        MessageDetailsListenerQueues.attach.observe(root) { attached ->
            if (!MessageDetailsBindTokens.isCurrent(attached, token, messageDetailsConfig.enabled)) return@observe
            val currentLabel = reference.get() ?: return@observe
            val binding = MessageDetailsBindingRegistry.get(currentLabel)
                ?: return@observe
            if (binding.root !== attached) return@observe
            runCatching {
                insertMessageDetailsLabel(
                    attached, binding.nativeTimeLabel, binding.holder, binding.details,
                    preferredLabel = currentLabel, nativeMessage = binding.nativeMessage
                )
            }.onFailure { logger("消息详情重新附着校验失败", it) }
        }
    }

    private fun refreshAttachedMessageDetailsLabels() {
        val bindings = MessageDetailsBindingRegistry.entries()
        bindings.forEach { (label, binding) ->
            binding.root.post {
                if (label.parent === binding.root) MessageDetailsViewSupport.applyMessageDetailsColors(label, messageDetailsConfig)
            }
        }
    }

    private fun refreshAttachedMessageDetailsLayouts() {
        val bindings = MessageDetailsBindingRegistry.entries()
        bindings.forEach { (label, binding) ->
            binding.root.post {
                val currentBinding = MessageDetailsBindingRegistry.get(label)
                if (currentBinding !== binding) return@post
                if (!messageDetailsConfig.enabled) {
                    MessageDetailsListenerQueues.attach.cancel(binding.root)
                    MessageDetailsListenerQueues.retry.cancel(binding.root)
                    MessageDetailsLabelCleaner.removeMessageDetailsLabel(label)
                    return@post
                }
                if (label.parent === binding.root) {
                    val details = binding.nativeMessage?.let { messageDetails(it) } ?: binding.details
                    insertMessageDetailsLabel(
                        binding.root,
                        binding.nativeTimeLabel,
                        binding.holder,
                        details,
                        preferredLabel = label,
                        nativeMessage = binding.nativeMessage
                    )
                }
            }
        }
    }

    companion object {
        private const val PREF_GROUP_MEMBER_HISTORY = "hchat_group_member_history"
        internal const val TAG_MESSAGE_DETAILS_VIEW = "hchat_message_details_view"

        /** 记录上次布局参数签名，命中时跳过 setLayoutParams 与同步测量。 */
        private const val TAG_MESSAGE_DETAILS_LAYOUT = 0x4A484354
                private val RED_PACKET_TIME_MILLIS_RANGE = 1_262_304_000_000L..4_102_444_800_000L
        private const val PREF_PROFILE_ID = "hchat_profile_id"
        private const val MESSAGE_DETAILS_MAX_RETRY = 2

        /** 预留行高时允许少量视觉交叠，避免消息间距被时间标签撑得过大。 */
        private const val MESSAGE_DETAILS_PADDING_OVERLAP_DP = 4f
    }
}

internal object HchatExtraHookSupport {
    private val hookedMethods = Collections.newSetFromMap(ConcurrentHashMap<Method, Boolean>())

    fun hookOnce(method: Method, block: (HookParam) -> Unit): Boolean {
        if (!HchatExtraHookSupport.hookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun before(param: HookParam) {
                    runCatching { block(param) }.onFailure { h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook执行失败: ${method.name}", it) }
                }
            })
            true
        }.getOrElse {
            HchatExtraHookSupport.hookedMethods.remove(method)
            h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook安装失败: ${method.name}", it)
            false
        }
    }

    fun hookAfterOnce(method: Method, block: (HookParam) -> Unit): Boolean {
        if (!HchatExtraHookSupport.hookedMethods.add(method)) return true
        return runCatching {
            HookRegistry.get().hook(method, object : HookCallback {
                override fun after(param: HookParam) {
                    runCatching { block(param) }.onFailure { h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook执行失败: ${method.name}", it) }
                }
            })
            true
        }.getOrElse {
            HchatExtraHookSupport.hookedMethods.remove(method)
            h.Hchat.utils.HLog.e("[Hchat:HchatExtra] Hook安装失败: ${method.name}", it)
            false
        }
    }


}
