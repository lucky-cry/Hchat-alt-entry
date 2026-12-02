package h.Hchat.hooks.items.customnotify

import android.app.ActivityManager
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.items.customfriendavatar.CustomFriendAvatarSettings
import h.Hchat.hooks.items.customfriendavatar.CustomFriendAvatarStore
import h.Hchat.hooks.items.notification.NotificationNameResolver
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest
import java.util.Calendar
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal const val MARK_HCHAT = "hchat_custom_notification"
internal const val MARK_KEYWORD_NOTIFICATION = "hchat_keyword_notification"
internal const val CHANNEL_PREFIX = "Hchat_custom_notification_"
internal const val KEYWORD_CHANNEL_PREFIX = "Hchat_keyword_notification_"
internal val notifySeq = AtomicInteger(0)
internal val mainHandler = Handler(Looper.getMainLooper())
internal val avatarCache = ConcurrentHashMap<String, Bitmap?>()
@Volatile internal var lastManualSoundAt: Long = 0L

@Volatile internal var avatarRoot: String? = null

internal fun isCurrentChatVisible(context: Context, talker: String): Boolean {
    val chatPage = WeChatApis.interaction().chatPage()
    val current = chatPage?.currentTalker().orEmpty()
    if (current != talker || chatPage?.isInChatPage() != true) return false
    return isWechatProcessVisible(context)
}

internal fun isWechatProcessVisible(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
    val pid = android.os.Process.myPid()
    return runCatching {
        manager.runningAppProcesses?.firstOrNull { it.pid == pid }?.let {
            it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
                it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        } ?: true
    }.getOrDefault(true)
}

internal fun isInMuteWindow(rule: CustomNotificationRule): Boolean {
    if (!rule.muteEnable) return false
    val start = CustomNotificationSettings.parseTimeToSecond(rule.muteStart)
    val end = CustomNotificationSettings.parseTimeToSecond(rule.muteEnd)
    if (start < 0 || end < 0) return false
    if (start == end) return true
    val calendar = Calendar.getInstance()
    val now = calendar.get(Calendar.HOUR_OF_DAY) * 3600 +
        calendar.get(Calendar.MINUTE) * 60 + calendar.get(Calendar.SECOND)
    return if (start < end) now in start until end else now >= start || now < end
}

internal fun wechatDoNotDisturbState(
    rule: CustomNotificationRule,
    talker: String
): Boolean? {
    if (rule.ignoreWechatDnd) return false
    return runCatching {
        WeChatApis.conversations()?.getWechatDoNotDisturbState(talker)
    }.getOrNull()
}

internal fun isHchatNotification(notification: Notification): Boolean {
    val extras = notification.extras
    return extras?.getBoolean(MARK_HCHAT, false) == true ||
        extras?.getBoolean(MARK_KEYWORD_NOTIFICATION, false) == true ||
        (Build.VERSION.SDK_INT >= 26 &&
            (notification.channelId?.startsWith(CHANNEL_PREFIX) == true ||
                notification.channelId?.startsWith(KEYWORD_CHANNEL_PREFIX) == true))
}

internal fun displayName(talker: String): String {
    return NotificationNameResolver.displayName(talker)
}

internal fun soundUri(value: String): Uri? {
    return runCatching {
        if (value.isBlank()) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        else Uri.parse(value)
    }.getOrNull()
}

fun freezeRingtoneUri(context: Context, rawUri: String): String {
    if (rawUri.isBlank()) return ""
    val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return rawUri
    val scheme = uri.scheme.orEmpty()
    if (!scheme.equals("content", ignoreCase = true)) return rawUri
    return runCatching {
        val dir = File(context.getExternalFilesDir(null), "custom_notification_ringtones").apply { mkdirs() }
        val base = uri.lastPathSegment
            ?.let { Uri.decode(it) }
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            ?.takeIf { it.isNotBlank() }
            ?: "ringtone_${System.currentTimeMillis()}"
        val name = if (base.contains('.')) base else "$base.mp3"
        val dst = File(dir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dst, false).use { output -> input.copyTo(output) }
        } ?: return@runCatching rawUri
        Uri.fromFile(dst).toString()
    }.getOrDefault(rawUri)
}

internal fun playManualNotificationSound(context: Context, uri: Uri?) {
    if (uri == null) return
    val now = System.currentTimeMillis()
    if (now - lastManualSoundAt < 1200L) return
    lastManualSoundAt = now
    mainHandler.post {
        val ringtone = runCatching { RingtoneManager.getRingtone(context, uri) }.getOrNull() ?: return@post
        runCatching {
            @Suppress("DEPRECATION")
            ringtone.setStreamType(android.media.AudioManager.STREAM_NOTIFICATION)
        }
        runCatching { ringtone.play() }
        mainHandler.postDelayed({ stopRingtone(ringtone) }, 3500L)
    }
}

internal fun stopRingtone(ringtone: Ringtone) {
    runCatching {
        if (ringtone.isPlaying) ringtone.stop()
    }
}

internal fun chatPendingIntent(context: Context, talker: String, id: Int): PendingIntent? {
    val intents = buildChatOpenIntents(context, talker)
    if (intents.isEmpty()) return null
    var flags = PendingIntent.FLAG_UPDATE_CURRENT
    if (Build.VERSION.SDK_INT >= 23) flags = flags or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getActivities(context, id, intents.toTypedArray(), flags)
}

internal fun buildChatOpenIntents(context: Context, talker: String): List<Intent> {
    val result = ArrayList<Intent>()
    val home = Intent().apply {
        component = ComponentName(context.packageName, "com.tencent.mm.ui.LauncherUI")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    result += home
    if (talker.isNotBlank()) {
        result += Intent().apply {
            component = ComponentName(context.packageName, "com.tencent.mm.ui.chatting.ChattingUI")
            putExtra("Chat_User", talker)
            putExtra("Chat_Mode", 1)
            putExtra("finish_direct", true)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
    }
    return result
}

internal fun nextNotifyId(talker: String): Int {
    val seq = notifySeq.updateAndGet { if (it >= 999999) 1 else it + 1 }
    val raw = 0x4A000000L or ((talker.hashCode().toLong() and 0x3ffL) shl 20) or (seq.toLong() and 0xfffffL)
    return (raw and 0x7fffffffL).toInt()
}

internal fun mergedNotifyId(talker: String): Int {
    return 0x4B000000 or (talker.hashCode() and 0x00ffffff)
}


internal fun loadAvatarBitmap(context: Context, talker: String): Bitmap? {
    if (talker.isBlank()) return null
    if (CustomFriendAvatarSettings.notificationsEnabled(context)) {
        CustomFriendAvatarStore.loadBitmap(context, talker)?.let { return it }
    }
    if (avatarCache.containsKey(talker)) return avatarCache[talker]
    val contacts = WeChatApis.contact().contacts()
    val primary = contacts?.getAvatarUrl(talker, true).orEmpty()
    val backup = contacts?.getAvatarUrl(talker, false).orEmpty()
    val bitmap = avatarSources(context, talker, primary, backup).firstNotNullOfOrNull { source ->
        loadBitmap(source)
    }
    avatarCache[talker] = bitmap
    return bitmap
}

internal fun avatarSources(context: Context, wxId: String, primary: String, backup: String): List<String> {
    val result = LinkedHashSet<String>()
    if (primary.isNotBlank()) result += primary
    if (backup.isNotBlank()) result += backup
    localAvatarPath(context, wxId, hd = false)?.let { result += it }
    localAvatarPath(context, wxId, hd = true)?.let { result += it }
    return result.toList()
}

internal fun localAvatarPath(context: Context, wxId: String, hd: Boolean): String? {
    val root = avatarRoot ?: resolveAvatarRoot().also { avatarRoot = it } ?: return null
    val hash = md5Lower(wxId) ?: return null
    return buildString {
        append(root.trimEnd('/'))
        append('/')
        append(hash.substring(0, 2))
        append('/')
        append(hash.substring(2, 4))
        append("/user_")
        if (hd) append("hd_")
        append(hash)
        append(".png")
    }.takeIf { File(it).exists() }
}

internal fun resolveAvatarRoot(): String? {
    val database = WeChatApis.database() ?: return null
    val rows = runCatching { database.query("PRAGMA database_list", null) }.getOrDefault(emptyList())
    for (row in rows) {
        val filePath = row["file"]?.toString().orEmpty()
        if (filePath.isBlank()) continue
        val parent = File(filePath).parentFile ?: continue
        val avatarDir = File(parent, "avatar")
        if (avatarDir.isDirectory || parent.isDirectory) return avatarDir.absolutePath
    }
    return null
}

internal fun loadBitmap(value: String): Bitmap? {
    return runCatching {
        if (value.startsWith("http://") || value.startsWith("https://")) {
            val connection = URL(value).openConnection()
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.getInputStream().use { BitmapFactory.decodeStream(it) }
        } else {
            File(value).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        }
    }.getOrNull()
}

internal fun md5Lower(value: String): String? {
    return runCatching {
        val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
        buildString(digest.size * 2) {
            for (b in digest) {
                append(((b.toInt() ushr 4) and 0xF).toString(16))
                append((b.toInt() and 0xF).toString(16))
            }
        }
    }.getOrNull()
}
