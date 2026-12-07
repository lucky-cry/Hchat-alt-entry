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
import h.Hchat.hooks.items.editmsg.EditMessageRepository
import h.Hchat.hooks.items.hideavatar.HideChatAvatarSettings
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.EditMessageMiuixDialog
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
                if (!enabled(HchatExtraSettings.KEY_GROUP_MEMBER_HISTORY, HchatExtraSettings.DEFAULT_GROUP_MEMBER_HISTORY)) return@hookAfterOnce
                HchatExtraGroupHistory.installFromList(activity, context)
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

    /** 点击消息时间标签时展示消息详情（原始内容 + 编辑/复制/关闭）。 */
    private fun showMessageDetailsDialog(context: Context, details: MessageDetails, nativeMessage: Any?) {
        runCatching {
            val activity = findActivity(context) ?: return
            val resolved = if (nativeMessage != null) {
                messageDetails(nativeMessage, details.type, includeContent = true)
            } else {
                details
            }
            val msgId = when {
                resolved.id > 0L -> resolved.id
                nativeMessage != null -> runCatching { HchatExtraMessageResolver.messageId(nativeMessage) }.getOrDefault(0L)
                else -> 0L
            }
            val rawContent = resolved.content.ifBlank { resolved.body }
            val raw = when {
                rawContent.isBlank() -> "（无内容）"
                rawContent.trimStart().startsWith("<") -> rawContent
                else -> buildTextMessageXml(resolved, msgId, rawContent)
            }
            val night = (activity.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val content = TextView(activity).apply {
                text = raw
                textSize = 13f
                setTextColor(if (night) 0xFFE6E6E6.toInt() else 0xFF111111.toInt())
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(32, 24, 32, 24)
            }
            val scroll = ScrollView(activity).apply { addView(content) }
            AlertDialog.Builder(activity)
                .setTitle("消息详情")
                .setView(scroll)
                .setNeutralButton("编辑") { dialog, _ ->
                    dialog.dismiss()
                    openEditMessageDialog(activity, msgId, nativeMessage)
                }
                .setNegativeButton("复制") { dialog, _ ->
                    copyMessageDetails(activity, raw)
                    dialog.dismiss()
                }
                .setPositiveButton("关闭", null)
                .show()
        }.onFailure { logger("打开消息详情失败", it) }
    }

    /** 文字消息没有 XML 原文，按微信消息结构包装展示。 */
    private fun buildTextMessageXml(details: MessageDetails, msgId: Long, content: String): String {
        fun escape(value: String): String = value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        return buildString {
            append("<msg>\n")
            append("  <type>").append(details.type).append("</type>\n")
            if (msgId > 0L) append("  <msgId>").append(msgId).append("</msgId>\n")
            if (details.createTime > 0L) append("  <createTime>").append(details.createTime).append("</createTime>\n")
            if (details.talker.isNotBlank()) append("  <talker>").append(escape(details.talker)).append("</talker>\n")
            if (details.sender.isNotBlank()) append("  <sender>").append(escape(details.sender)).append("</sender>\n")
            append("  <content>").append(escape(content)).append("</content>\n")
            append("</msg>")
        }
    }

    private fun copyMessageDetails(activity: Activity, text: String) {
        runCatching {
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            clipboard.setPrimaryClip(ClipData.newPlainText("消息详情", text))
            Toast.makeText(activity, "已复制", Toast.LENGTH_SHORT).show()
        }.onFailure { logger("复制消息详情失败", it) }
    }

    private fun openEditMessageDialog(activity: Activity, msgId: Long, nativeMessage: Any?) {
        runCatching {
            if (msgId <= 0L) {
                Toast.makeText(activity, "消息不可修改", Toast.LENGTH_SHORT).show()
                return
            }
            val editable = EditMessageRepository.editableMessage(activity, msgId)
            if (editable == null) {
                Toast.makeText(activity, "消息不可修改", Toast.LENGTH_SHORT).show()
                return
            }
            EditMessageMiuixDialog.show(
                activity = activity,
                message = editable,
                onSave = { reply, quoted ->
                    val update = EditMessageRepository.saveWithResult(activity, editable.msgId, reply, quoted, nativeMessage)
                    Toast.makeText(
                        activity,
                        when {
                            !update.success -> "修改失败"
                            update.requiresReload -> "已修改，退出重进聊天后生效"
                            else -> "已修改"
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                    update.success
                },
                onRestore = {
                    val update = EditMessageRepository.restoreWithResult(activity, editable.msgId, nativeMessage)
                    update.success
                }
            )
        }.onFailure { logger("打开修改聊天记录失败", it) }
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
                showMessageDetailsDialog(
                    anchor.context,
                    binding?.details ?: details,
                    binding?.nativeMessage ?: nativeMessage
                )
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
