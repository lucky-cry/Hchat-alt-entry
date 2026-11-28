package h.Hchat.utils

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import h.Hchat.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 导出 Hchat 自身日志，避免从 LSPosed 导出时混入微信和其他模块日志。 */
object HchatLogExporter {
    fun export(context: Context): Result<String> = runCatching {
        val logs = HLog.snapshotLogs()
        if (logs.isBlank()) error("暂无 Hchat 日志，请先复现问题")
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "Hchat-log-$stamp.txt"
        val header = buildString {
            appendLine("Hchat 模块日志")
            appendLine("版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("设备: ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("导出时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("日志条数: ${HLog.bufferedCount()}")
            appendLine("=".repeat(48))
        }
        val content = header + logs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToDownloads(context, fileName, content)
        } else {
            saveToExternalFiles(context, fileName, content)
        }
    }

    private fun saveToDownloads(context: Context, fileName: String, content: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/HchatLogs")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("无法创建导出文件")
        resolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            ?: error("无法写入导出文件")
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return "下载/HchatLogs/$fileName"
    }

    private fun saveToExternalFiles(context: Context, fileName: String, content: String): String {
        val dir = context.getExternalFilesDir("HchatLogs") ?: context.filesDir
        dir.mkdirs()
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return file.absolutePath
    }
}
