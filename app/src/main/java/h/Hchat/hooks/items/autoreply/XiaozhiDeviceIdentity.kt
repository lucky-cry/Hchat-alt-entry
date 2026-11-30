package h.Hchat.hooks.items.autoreply

import android.content.Context
import android.provider.Settings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/** 小智设备身份与 OTA 绑定。 */
internal object XiaozhiDeviceIdentity {
    private const val TAG = "[Hchat:AutoReply]"

    fun uuid(context: Context): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "default_android_id"
        return UUID.nameUUIDFromBytes(androidId.toByteArray()).toString()
    }

    fun mac(context: Context): String {
        return runCatching {
            val uuid = UUID.fromString(uuid(context))
            val bytes = ByteArray(16)
            val most = uuid.mostSignificantBits
            val least = uuid.leastSignificantBits
            for (i in 0 until 8) bytes[i] = ((most ushr (8 * (7 - i))) and 0xFF).toByte()
            for (i in 8 until 16) bytes[i] = ((least ushr (8 * (15 - i))) and 0xFF).toByte()
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            hash.take(6).joinToString(":") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
        }.getOrElse {
            h.Hchat.utils.HLog.e("$TAG 生成小智设备 MAC 失败: ${it.message}", it)
            "00:00:00:00:00:00"
        }
    }

    fun bind(context: Context, config: AutoReplyXiaozhiConfig, client: OkHttpClient): String {
        val otaUrl = config.otaUrl.trim()
        if (otaUrl.isBlank()) return "请先填写 OTA 地址"
        val deviceUuid = uuid(context)
        val deviceMac = mac(context)
        val body = JSONObject().apply {
            put("application", JSONObject().apply {
                put("name", "xiaozhi-web-test")
                put("version", "1.0.0")
                put("idf_version", "1.0.0")
            })
            put("ota", JSONObject().apply {
                put("label", "xiaozhi-web")
            })
            put("mac_address", deviceMac)
        }
        return runCatching {
            val request = Request.Builder()
                .url(otaUrl)
                .addHeader("Content-Type", "application/json")
                .addHeader("client-id", deviceUuid)
                .addHeader("device-id", deviceMac)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful || text.isBlank()) {
                    return@use "请求失败: HTTP ${response.code}"
                }
                val obj = JSONObject(text)
                when {
                    obj.has("activation") -> {
                        val activation = obj.optJSONObject("activation")
                        val code = activation?.optString("code").orEmpty()
                        "验证码: $code\n控制台: ${config.consoleUrl.ifBlank { AutoReplySettings.DEFAULT_XIAOZHI_CONSOLE_URL }}"
                    }
                    obj.has("firmware") -> {
                        val version = obj.optJSONObject("firmware")?.optString("version").orEmpty()
                        if (version.isBlank()) "设备已绑定" else "设备已绑定\n固件版本: $version"
                    }
                    obj.has("error") -> "出现错误: ${obj.optString("error")}"
                    else -> text.take(500)
                }
            }
        }.getOrElse {
            h.Hchat.utils.HLog.e("$TAG 小智设备绑定失败: ${it.message}", it)
            "绑定失败: ${it.message}"
        }
    }
}
