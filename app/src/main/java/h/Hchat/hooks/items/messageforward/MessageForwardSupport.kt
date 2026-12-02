package h.Hchat.hooks.items.messageforward

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.sns.PreparedSnsForward
import h.Hchat.hooks.api.sns.PreparedSnsImage
import h.Hchat.hooks.api.sns.SnsForwardContentResolver
import h.Hchat.hooks.api.sns.SnsForwardSnapshot
import h.Hchat.hooks.api.media.FavoriteMenuItemResolver
import h.Hchat.hooks.api.media.FavoriteMenuLocator
import h.Hchat.hooks.api.message.MultiSelectMessageMenuLocator
import h.Hchat.hooks.api.message.MultiSelectMessageResolver
import h.Hchat.hooks.api.message.MultiSelectMessageUi
import h.Hchat.hooks.api.message.SingleMessageMenuLocator
import h.Hchat.hooks.api.model.WeChatMessage
import h.Hchat.hooks.api.model.WeChatMessageTypes
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.hooks.items.conversationgroup.ConversationGroupPickerSupport
import h.Hchat.hooks.items.grouplabel.GroupChatLabelStore
import h.Hchat.hooks.items.selectedmessages.SelectedMessageContactRepository
import h.Hchat.hooks.items.selectedmessages.SelectedMessageSendHandle
import h.Hchat.hooks.items.selectedmessages.SelectedMessageSnapshot
import h.Hchat.hooks.items.selectedmessages.SelectedMessagesRuntimeCoordinator
import h.Hchat.hooks.items.selectedmessages.SelectedMessagesSettings
import h.Hchat.hooks.items.scheduledtask.ScheduledTaskContentItem
import h.Hchat.hooks.items.scheduledtask.ScheduledTaskSettings
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.VoiceForwardMiuixDialog
import h.Hchat.utils.KavaReflector
import h.Hchat.utils.HLog
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal val bindingsByItem = Collections.synchronizedMap(WeakHashMap<MenuItem, MessageBinding>())
internal val bindingsByGroup = ConcurrentHashMap<Int, MessageBinding>()
internal val messageIdMethods = ConcurrentHashMap<Class<*>, Method>()
internal fun menuIconResId(view: View?, iconName: String): Int {
    val iconContext = view?.context ?: WeChatApis.currentActivity()?.currentActivity() ?: return 0
    val resources = iconContext.resources
    val packageName = iconContext.packageName
    for (type in arrayOf("raw", "drawable")) {
        val id = resources.getIdentifier(iconName, type, packageName)
        if (id != 0) return id
    }
    return 0
}

internal fun readMenuGroupId(menu: Any): Int {
    val size = (KavaReflector.invokeMethod(menu, "size") as? Number)?.toInt() ?: 0
    for (index in 0 until size) {
        val item = KavaReflector.invokeMethod(menu, "getItem", index) as? MenuItem ?: continue
        return item.groupId
    }
    return 0
}

internal fun resolveNativeMessage(source: Any?): Any? {
    val tag = if (source is View) source.tag else source
    if (tag == null) return null
    if (isNativeMessageClass(tag.javaClass) && messageId(tag) > 0L) return tag
    var current: Class<*>? = tag.javaClass
    while (current != null && current != Any::class.java) {
        for (field in KavaReflector.declaredFields(current)) {
            if (KavaReflector.isStatic(field) || !isNativeMessageClass(field.type)) continue
            val value = KavaReflector.readField(field, tag) ?: continue
            if (messageId(value) > 0L) return value
        }
        current = current.superclass
    }
    current = tag.javaClass
    while (current != null && current != Any::class.java) {
        for (method in KavaReflector.declaredMethods(current)) {
            if (KavaReflector.isStatic(method) || method.parameterTypes.isNotEmpty()) continue
            if (!isNativeMessageClass(method.returnType)) continue
            val value = KavaReflector.invoke(method, tag) ?: continue
            if (messageId(value) > 0L) return value
        }
        current = current.superclass
    }
    return null
}

internal fun isNativeMessageClass(clazz: Class<*>): Boolean {
    return clazz.name.startsWith("com.tencent.mm.storage.")
}

internal fun nativeMessageType(message: Any): Int? {
    val type = (KavaReflector.invokeMethod(message, "getType") as? Number)?.toInt()
        ?: (KavaReflector.readField(message, "field_type") as? Number)?.toInt()
        ?: (KavaReflector.readField(message, "type") as? Number)?.toInt()
        ?: return null
    return WeChatMessageTypes.normalize(type)
}

internal fun messageId(message: Any): Long {
    messageIdMethods[message.javaClass]?.let { method ->
        (KavaReflector.invoke(method, message) as? Number)?.toLong()?.let { return it }
    }
    val method = KavaReflector.declaredMethods(message.javaClass).firstOrNull { candidate ->
        candidate.parameterTypes.isEmpty() &&
            candidate.name in setOf("getMsgId", "getMsgID", "getId") &&
            (candidate.returnType == java.lang.Long.TYPE || candidate.returnType == java.lang.Long::class.java)
    }
    if (method != null) {
        messageIdMethods.putIfAbsent(message.javaClass, method)
        (KavaReflector.invoke(method, message) as? Number)?.toLong()?.let { return it }
    }
    for (name in arrayOf("field_msgId", "msgId", "msgID")) {
        (KavaReflector.readField(message, name) as? Number)?.toLong()?.let { return it }
    }
    return 0L
}
internal fun consumeBinding(item: MenuItem): MessageBinding? {
    val binding = bindingsByItem.remove(item) ?: bindingsByGroup.remove(item.groupId)
    clearBindings()
    return binding
}

internal fun clearBindings() {
    bindingsByItem.clear()
    bindingsByGroup.clear()
}
internal fun findActivity(context: Context?): Activity? {
    var current = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

internal fun currentActivity(): Activity? {
    return (WeChatApis.currentActivity()?.currentActivity() as? Activity)
        ?.takeUnless { it.isFinishing || it.isDestroyed }
}
