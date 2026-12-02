package h.Hchat.hooks.items.conversationgroup

import android.app.Activity
import android.content.Context
import android.content.Intent
import h.Hchat.utils.HLog
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal object ConversationGroupDocumentBridge {
    private const val TAG = "[Hchat:ConversationGroup]"
    private const val MAX_IMPORT_BYTES = 8 * 1024 * 1024
    private const val REQUEST_CODE_START = 0x7510
    private const val REQUEST_CODE_END = 0x75ff
    private val nextRequestCode = AtomicInteger(REQUEST_CODE_START)
    private val pending = ConcurrentHashMap<Int, Pending>()
    private val requests = ConcurrentHashMap<Int, ConversationGroupFileRequest<DocumentResult>>()
    private val hooks = ConversationGroupFileResultHooks(::onResult, ::onHostFailure)

    fun launchExport(activity: Activity, json: String, callback: (DocumentResult) -> Unit) {
        val fileName = "Hchat_chat_groups_" +
            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".json"
        launch(activity, Operation.Export(json), Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, fileName)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity), callback)
    }

    fun launchImport(activity: Activity, callback: (DocumentResult) -> Unit) {
        launch(activity, Operation.Import(ConversationGroupStore.accountKey()), Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.preferSystemDocumentsUi(activity), callback) {
            Intent.createChooser(Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "选择聊天分组文件")
        }
    }

    private fun launch(
        activity: Activity,
        operation: Operation,
        intent: Intent,
        callback: (DocumentResult) -> Unit,
        fallback: (() -> Intent)? = null
    ): Unit = synchronized(hooks) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!hooks.ensure(activity.javaClass)) {
            cancelAll()
            callback(DocumentResult("无法接收文件选择结果"))
            return
        }
        val requestCode = allocateRequestCode()
        val request = ConversationGroupFileRequest.create(activity, callback) {
            synchronized(hooks) {
                pending.remove(requestCode)
                requests.remove(requestCode)
                if (pending.isEmpty()) hooks.clear()
            }
        }
        if (request == null) {
            if (pending.isEmpty()) hooks.clear()
            callback(DocumentResult("聊天分组文件任务较多，请稍后重试"))
            return
        }
        requests[requestCode] = request
        pending[requestCode] = Pending(request, operation)
        runCatching { activity.startActivityForResult(intent, requestCode) }.onFailure { firstError ->
            val fallbackIntent = runCatching { fallback?.invoke() }.getOrNull()
            val secondError = if (fallbackIntent == null) firstError
                else runCatching { activity.startActivityForResult(fallbackIntent, requestCode) }.exceptionOrNull()
            if (secondError != null) {
                pending.remove(requestCode)
                request.deliver(DocumentResult("当前系统不支持选择文件"))
                HLog.e("$TAG 启动文档选择器失败: ${secondError.message}", secondError)
            }
        }
    }

    fun cancelAll() = synchronized(hooks) {
        requests.values.toList().forEach { it.cancel() }
        pending.clear()
        hooks.clear()
    }

    private fun allocateRequestCode(): Int {
        repeat(REQUEST_CODE_END - REQUEST_CODE_START + 1) {
            val candidate = nextRequestCode.updateAndGet { current ->
                if (current >= REQUEST_CODE_END) REQUEST_CODE_START else current + 1
            }
            if (!requests.containsKey(candidate)) return candidate
        }
        error("文件选择请求已满")
    }

    private fun onHostFailure(activity: Activity, code: Int) {
        val value = pending[code] ?: return
        if (value.request.activity.get() === activity && pending.remove(code, value)) value.request.cancel()
    }

    private fun onResult(activity: Activity, code: Int, resultCode: Int, data: Intent?) {
        val value = pending[code] ?: return
        val request = value.request
        if (request.activity.get() !== activity || !pending.remove(code, value)) return
        try {
            val uri = data?.data
            if (resultCode != Activity.RESULT_OK || uri == null) {
                request.deliver(DocumentResult(""))
                return
            }
            val context = activity.applicationContext
            val operation = value.operation
            request.execute(
                task = { canceled -> process(context, operation, uri, canceled) },
                failure = { error ->
                    HLog.e("$TAG 处理聊天分组文件失败: ${error.message}", error)
                    DocumentResult(error.message ?: "处理聊天分组文件失败")
                }
            )
        } catch (error: Throwable) {
            request.cancel()
            HLog.e("$TAG 处理文件选择结果失败", error)
        }
    }

    private fun process(context: Context, operation: Operation, uri: android.net.Uri, canceled: AtomicBoolean): DocumentResult {
        checkActive(canceled)
        return when (operation) {
            is Operation.Export -> {
                context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                    checkActive(canceled)
                    output.write(operation.json.toByteArray(Charsets.UTF_8))
                } ?: error("无法写入所选文件")
                checkActive(canceled)
                DocumentResult("聊天分组已导出")
            }
            is Operation.Import -> {
                val json = readText(context, uri, canceled)
                checkActive(canceled)
                val imported = ConversationGroupStore.importCurrentAccount(context, json, operation.account) { canceled.get() }
                DocumentResult(imported.message, imported.success)
            }
        }
    }

    private fun checkActive(canceled: AtomicBoolean) {
        if (canceled.get()) throw java.util.concurrent.CancellationException()
    }

    private fun readText(context: Context, uri: android.net.Uri, canceled: AtomicBoolean): String {
        return context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                checkActive(canceled)
                val count = input.read(buffer)
                checkActive(canceled)
                if (count < 0) break
                total += count
                require(total <= MAX_IMPORT_BYTES) { "聊天分组文件不能超过 8 MB" }
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        } ?: error("无法读取所选文件")
    }

    private fun Intent.preferSystemDocumentsUi(context: Context): Intent {
        for (packageName in listOf("com.google.android.documentsui", "com.android.documentsui")) {
            val copy = Intent(this).setPackage(packageName)
            if (runCatching { context.packageManager.queryIntentActivities(copy, 0) }.getOrDefault(emptyList()).isNotEmpty()) {
                setPackage(packageName)
                break
            }
        }
        return this
    }

    private data class Pending(val request: ConversationGroupFileRequest<DocumentResult>, val operation: Operation)
    private sealed class Operation {
        data class Export(val json: String) : Operation()
        data class Import(val account: String) : Operation()
    }
}

internal data class DocumentResult(
    val message: String,
    val changed: Boolean = false
)
