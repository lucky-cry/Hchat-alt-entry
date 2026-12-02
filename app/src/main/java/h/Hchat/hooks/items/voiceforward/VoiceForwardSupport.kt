package h.Hchat.hooks.items.voiceforward

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ListAdapter
import android.widget.ListView
import android.widget.Toast
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.dexkit.DexMethodCache
import h.Hchat.dexkit.locators.VoiceForwardLocators
import h.Hchat.event.Events
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.media.FavoriteMenuItemResolver
import h.Hchat.hooks.api.media.FavoriteMenuLocator
import h.Hchat.hooks.api.media.VoiceMessageDurationResolver
import h.Hchat.hooks.api.message.MultiSelectMessageMenuLocator
import h.Hchat.hooks.api.message.MultiSelectMessageResolver
import h.Hchat.hooks.api.message.MultiSelectMessageUi
import h.Hchat.hooks.api.model.WeChatContact
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.hooks.items.messageforward.MessageForwardSettings
import h.Hchat.hooks.items.selectedmessages.ForwardSendPolicy
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.miuix.VoiceForwardMiuixDialog
import h.Hchat.ui.miuix.pickerDisplayName
import h.Hchat.utils.KavaReflector
import h.Hchat.utils.WeChatIdRules
import me.yun.silk.AacCodec
import me.yun.silk.SilkCodec
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal fun unwrapActivity(context: Context?): Activity? {
    var current = context
    repeat(6) {
        when (current) {
            is Activity -> return current
            is ContextWrapper -> current = current.baseContext
            else -> return null
        }
    }
    return null
}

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

internal data class ContactRow(
    val id: String,
    val label: String,
    val group: Boolean,
    val avatarUrl: String,
    val avatarBackupUrl: String,
    val labels: List<String>,
    val searchAliases: List<String>
)

internal data class CachedContacts(
    val contacts: List<ContactRow>,
    val cachedAt: Long
) {
    fun isValid(): Boolean = contacts.isNotEmpty() && System.currentTimeMillis() - cachedAt <= 60_000L
}

internal data class VoiceSource(
    val path: String,
    val durationMillis: Int,
    val deleteAfterUse: Boolean = false
)
internal data class SaveResult(val success: Boolean, val file: File?, val error: String)

internal val FAVORITE_SEARCH_UI_NAMES = setOf(
    "com.tencent.mm.plugin.fav.ui.FavSearchUI",
    "com.tencent.mm.plugin.fav.ui.FavFilterUI"
)
internal const val FAVORITE_SELECT_UI_CLASS = "com.tencent.mm.plugin.fav.ui.FavSelectUI"
internal val FAVORITE_SELECTOR_UI_NAMES = setOf(
    FAVORITE_SELECT_UI_CLASS,
    "com.tencent.mm.plugin.fav.ui.FavSearchUI",
    "com.tencent.mm.plugin.fav.ui.FavFilterUI"
)
internal const val DEFAULT_VOICE_DURATION_MS = 1000
internal const val MULTI_VOICE_NATIVE_FORWARD_ID = 0x4843564d
internal const val MULTI_VOICE_NATIVE_FORWARD_TITLE = "逐条转发语音[H]"
internal const val MULTI_VOICE_MERGE_ID = 0x4843564e
internal const val MULTI_VOICE_MERGE_TITLE = "合并语音[H]"
internal const val MENU_FORWARD_ID = 0x48435646
internal const val MENU_SAVE_ID = 0x48435653
internal const val MENU_FORWARD_TITLE = "转发[H]"
internal const val MENU_SAVE_TITLE = "保存[H]"
internal const val SAVE_MP3_HZ = 24000
internal const val FILE_TYPE_SILK = 1
internal const val FAVORITE_VOICE_TYPE = 3

