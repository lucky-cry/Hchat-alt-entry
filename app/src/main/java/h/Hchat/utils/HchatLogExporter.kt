package h.Hchat.utils

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import h.Hchat.BuildConfig
import h.Hchat.crash.CrashReportRuntime
import h.Hchat.libxposed.HchatModule
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 导出 Hchat 自身日志，避免从 LSPosed 导出时混入微信和其他模块日志。 */
object HchatLogExporter {
    data class ExportResult(
        val label: String,
        val uri: Uri? = null
    )

    fun export(context: Context): Result<ExportResult> = runCatching {
        HLog.flushLogFile()
        val currentLogs = HLog.snapshotLogs()
        val previousLogs = HLog.readPreviousProcessLogs()
        val crashReport = runCatching {
            CrashReportRuntime.allReports(context)
        }.getOrNull()
        if (currentLogs.isBlank() && previousLogs.isBlank() && crashReport.isNullOrBlank()) {
            error("暂无 Hchat 日志，请先复现问题")
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "Hchat-log-$stamp.txt"
        val content = buildString {
            appendLine("Hchat 模块日志")
            appendLine("Hchat 版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("微信版本: ${wechatVersion(context)}")
            appendLine("LSPosed: ${HchatModule.frameworkLabel}")
            appendLine("设备: ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("导出时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("本轮日志条数: ${HLog.bufferedCount()}")
            appendLine()
            crashReport?.takeIf { it.isNotBlank() }?.let { report ->
                appendLine("================ 最近一次主进程崩溃 ================")
                appendLine(report)
                appendLine()
            }
            if (previousLogs.isNotBlank()) {
                appendLine("================ 上一次进程日志 ================")
                appendLine(previousLogs)
                appendLine()
            }
            appendLine("================ 本轮日志 ================")
            appendLine(currentLogs)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToDownloads(context, fileName, content)
        } else {
            saveToExternalFiles(context, fileName, content)
        }
    }

    private fun wechatVersion(context: Context): String {
        return runCatching {
            val info = context.packageManager.getPackageInfo("com.tencent.mm", 0)
            "${info.versionName} (${info.versionCode})"
        }.getOrDefault("未知")
    }

    /** 只导出崩溃记录（含 Java/Native/子进程），不掺杂普通日志。 */
    fun exportCrashReport(context: Context): Result<ExportResult> = runCatching {
        HLog.flushLogFile()
        val report = runCatching { CrashReportRuntime.allReports(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: error("暂无崩溃记录：请先在「日志与异常」开启崩溃捕获并复现一次")
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val fileName = "Hchat-crash-$stamp.txt"
        val content = buildString {
            appendLine("Hchat 崩溃记录")
            appendLine("Hchat 版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("微信版本: ${wechatVersion(context)}")
            appendLine("导出时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine()
            appendLine(report)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToDownloads(context, fileName, content)
        } else {
            saveToExternalFiles(context, fileName, content)
        }
    }

    /** 调起系统分享；导出成功但分享失败时返回 false。 */
    fun share(context: Context, result: ExportResult): Boolean = runCatching {
        val intent = if (result.uri != null) {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, result.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "Hchat 日志已导出到：${result.label}")
            }
        }
        val chooser = Intent.createChooser(intent, "分享 Hchat 日志").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    /** 分享已导出的崩溃记录文件。 */
    fun shareCrashReport(context: Context, result: ExportResult): Boolean = runCatching {
        val intent = if (result.uri != null) {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, result.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "Hchat 崩溃记录已导出到：${result.label}")
            }
        }
        val chooser = Intent.createChooser(intent, "分享 Hchat 崩溃记录").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    private fun saveToDownloads(context: Context, fileName: String, content: String): ExportResult {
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
        return ExportResult("下载/HchatLogs/$fileName", uri)
    }

    private fun saveToExternalFiles(context: Context, fileName: String, content: String): ExportResult {
        val dir = context.getExternalFilesDir("HchatLogs") ?: context.filesDir
        dir.mkdirs()
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return ExportResult(file.absolutePath)
    }
}
