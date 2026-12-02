package h.Hchat.ui.miuix

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.items.script.agent.CodexSettings
import h.Hchat.hooks.items.script.agent.fetchModels
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentConfig
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentReasoning
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun ScriptPluginAgentTerminalCard() {
val context = LocalContext.current
val scope = rememberCoroutineScope()
var status by remember {
    mutableStateOf(h.Hchat.hooks.items.script.agent.ProotEnvironment.refreshStatus(context))
}
var diskText by remember { mutableStateOf("") }
var showDeleteConfirm by remember { mutableStateOf(false) }
var showTerminal by remember { mutableStateOf(false) }
// 终端显示字体（未下载的先按需下载，下载后切换即时生效）
var fontId by remember {
    mutableStateOf(h.Hchat.hooks.items.script.agent.TerminalFonts.selectedId(context))
}
// 内置 codex 更新（服务器清单驱动，不依赖官方 chatgpt.com 通道）
var codexVersion by remember { mutableStateOf("") }
var codexRemote by remember { mutableStateOf<h.Hchat.hooks.items.script.agent.CodexUpdater.Release?>(null) }
var codexBusy by remember { mutableStateOf(false) }
var codexProgress by remember { mutableStateOf("") }
var codexMessage by remember { mutableStateOf("") }
var showCodexConfirm by remember { mutableStateOf(false) }
// codex 网页版：在手机浏览器里用内置 codex
var webInstalled by remember { mutableStateOf(false) }
var webRunning by remember { mutableStateOf(false) }
var webBusy by remember { mutableStateOf(false) }
var webProgress by remember { mutableStateOf("") }
var webMessage by remember { mutableStateOf("") }
var webAutoKeep by remember { mutableStateOf(false) }
var webRestarts by remember { mutableStateOf(0) }

fun refreshDisk() {
    scope.launch(Dispatchers.IO) {
        val bytes = h.Hchat.hooks.items.script.agent.ProotEnvironment.diskUsage(context)
        withContext(Dispatchers.Main) {
            diskText = when {
                bytes <= 0 -> ""
                bytes >= 1073741824L -> String.format(Locale.US, "占用 %.2f GB", bytes / 1073741824.0)
                else -> String.format(Locale.US, "占用 %.0f MB", bytes / 1048576.0)
            }
        }
    }
}

LaunchedEffect(Unit) {
    status = h.Hchat.hooks.items.script.agent.ProotEnvironment.refreshStatus(context)
    refreshDisk()
}

fun refreshCodex() {
    scope.launch(Dispatchers.IO) {
        val inst = h.Hchat.hooks.items.script.agent.CodexUpdater.installed(context)
        val remote = h.Hchat.hooks.items.script.agent.CodexUpdater.check(context).getOrNull()
        val need = remote != null && h.Hchat.hooks.items.script.agent.CodexUpdater.needsUpdate(context, remote)
        withContext(Dispatchers.Main) {
            codexVersion = inst?.version.orEmpty()
            if (need) codexRemote = remote
            if (h.Hchat.hooks.items.script.agent.CodexUpdater.isBusy()) {
                codexMessage = "后台下载中 ${h.Hchat.hooks.items.script.agent.CodexUpdater.progress()}%"
            }
        }
    }
}

fun checkCodexUpdate() {
    if (codexBusy) return
    scope.launch(Dispatchers.IO) {
        val remote = h.Hchat.hooks.items.script.agent.CodexUpdater.check(context).getOrElse { error ->
            val inst = h.Hchat.hooks.items.script.agent.CodexUpdater.installed(context)
            withContext(Dispatchers.Main) {
                codexVersion = inst?.version.orEmpty()
                codexMessage = "检查失败：${error.message.orEmpty()}"
            }
            return@launch
        }
        val inst = h.Hchat.hooks.items.script.agent.CodexUpdater.installed(context)
        val need = h.Hchat.hooks.items.script.agent.CodexUpdater.needsUpdate(context, remote)
        withContext(Dispatchers.Main) {
            codexVersion = inst?.version.orEmpty()
            codexRemote = if (need) remote else null
            if (need) {
                codexMessage = ""
                showCodexConfirm = true
            } else {
                codexMessage = "已是最新版本 ${inst?.version.orEmpty()}"
            }
        }
    }
}

fun runCodexUpdate(release: h.Hchat.hooks.items.script.agent.CodexUpdater.Release) {
    if (codexBusy) return
    showCodexConfirm = false
    codexBusy = true
    codexProgress = "准备下载"
    codexMessage = ""
    scope.launch(Dispatchers.IO) {
        val updater = h.Hchat.hooks.items.script.agent.CodexUpdater
        if (!updater.isBusy() && !updater.start(context, release)) {
            withContext(Dispatchers.Main) {
                codexBusy = false
                codexProgress = ""
                codexMessage = "已有下载任务在进行"
            }
            return@launch
        }
        // 下载在模块后台线程，这里只刷新进度；断了下次从断点续传
        while (updater.isBusy()) {
            val pct = updater.progress()
            val stage = updater.stage()
            withContext(Dispatchers.Main) { codexProgress = "$stage（$pct%）" }
            delay(500)
        }
        val inst = updater.installed(context)
        val failed = updater.lastError()
        withContext(Dispatchers.Main) {
            codexBusy = false
            codexProgress = ""
            codexVersion = inst?.version.orEmpty()
            codexRemote = null
            codexMessage = if (failed.isBlank()) "已更新到 ${inst?.version.orEmpty()}"
            else "更新失败：$failed"
        }
    }
}

fun refreshWeb() {
    scope.launch(Dispatchers.IO) {
        val updater = h.Hchat.hooks.items.script.agent.CodexWebUpdater
        val server = h.Hchat.hooks.items.script.agent.CodexWebServer
        val guard = h.Hchat.hooks.items.script.agent.CodexWebGuard
        val installed = updater.isInstalled(context)
        val running = server.isRunning()
        val busy = updater.isBusy()
        val pct = updater.progress()
        val autoKeep = guard.isEnabled(context)
        val restarts = guard.restartCount()
        withContext(Dispatchers.Main) {
            webInstalled = installed
            webRunning = running
            webAutoKeep = autoKeep
            webRestarts = restarts
            if (busy) webMessage = "后台下载中 $pct%"
        }
    }
}

// 一次点击走完：没装就先下载运行环境 → 启动服务 → 打开浏览器
fun openCodexWeb() {
    if (webBusy) return
    webBusy = true
    webMessage = ""
    scope.launch(Dispatchers.IO) {
        val updater = h.Hchat.hooks.items.script.agent.CodexWebUpdater
        val server = h.Hchat.hooks.items.script.agent.CodexWebServer
        val installed = updater.isInstalled(context)
        val release = updater.check(context).getOrNull()
        val needPrepare = !installed ||
            (release != null && updater.needsUpdate(context, release))
        if (needPrepare) {
            if (updater.isBusy()) {
                // 上次没下完（下载在模块线程，关页面不中断），接着等它
            } else if (release == null) {
                withContext(Dispatchers.Main) {
                    webBusy = false
                    webMessage = "获取运行环境清单失败，请检查插件仓库地址"
                }
                return@launch
            } else if (!updater.start(context, release)) {
                withContext(Dispatchers.Main) {
                    webBusy = false
                    webMessage = "已有下载任务在进行"
                }
                return@launch
            }
            withContext(Dispatchers.Main) { webProgress = "准备下载" }
            // 只刷新进度，下载本身在后台线程；中途断了下次从断点续传
            while (updater.isBusy()) {
                val pct = updater.progress()
                val stage = updater.stage()
                withContext(Dispatchers.Main) { webProgress = "$stage（$pct%）" }
                delay(500)
            }
            if (!updater.isInstalled(context)) {
                withContext(Dispatchers.Main) {
                    webBusy = false
                    webProgress = ""
                    webInstalled = false
                    webMessage = "安装失败：${updater.lastError().ifBlank { "下载未完成" }}"
                }
                return@launch
            }
        }
        withContext(Dispatchers.Main) {
            webInstalled = true
            webProgress = "正在启动服务…"
        }
        val started = server.start(context)
        if (started.isSuccess) {
            // 手动启动即视为要保活：不给用户留“下次还得自己点”的坑
            h.Hchat.hooks.items.script.agent.CodexWebGuard.enable(context)
        }
        withContext(Dispatchers.Main) {
            webBusy = false
            webProgress = ""
            webRunning = server.isRunning()
            if (started.isSuccess) {
                webAutoKeep = true
                webMessage = "已启动，正在打开浏览器"
                server.openInBrowser(context)
            } else {
                webMessage = "启动失败：${started.exceptionOrNull()?.message.orEmpty()}"
            }
        }
    }
}

fun stopCodexWeb() {
    if (webBusy) return
    scope.launch(Dispatchers.IO) {
        val server = h.Hchat.hooks.items.script.agent.CodexWebServer
        // 手动停止同时关掉保活，否则会被自动拉起
        h.Hchat.hooks.items.script.agent.CodexWebGuard.disable(context)
        server.stop(context)
        val running = server.isRunning()
        withContext(Dispatchers.Main) {
            webRunning = running
            webAutoKeep = false
            webMessage = "已停止服务"
        }
    }
}

// 进页面时读一次内置 codex 版本，并顺带查服务器有无新版（失败静默，不打扰用户）
LaunchedEffect(Unit) { refreshCodex() }
LaunchedEffect(Unit) { refreshWeb() }

val installing = status.state ==
    h.Hchat.hooks.items.script.agent.ProotEnvironment.State.INSTALLING
val ready = status.state ==
    h.Hchat.hooks.items.script.agent.ProotEnvironment.State.READY

fun startInstall(force: Boolean) {
    if (installing) return
    scope.launch(Dispatchers.IO) {
        h.Hchat.hooks.items.script.agent.ProotEnvironment.install(context, force = force) { pct, msg ->
            scope.launch(Dispatchers.Main) {
                status = h.Hchat.hooks.items.script.agent.ProotEnvironment.currentStatus()
            }
        }
        val done = h.Hchat.hooks.items.script.agent.ProotEnvironment.refreshStatus(context)
        withContext(Dispatchers.Main) {
            status = done
            refreshDisk()
        }
    }
}

if (showDeleteConfirm) {
    WindowDialog(
        show = true,
        title = "删除终端环境",
        onDismissRequest = { showDeleteConfirm = false },
        content = {
            Column {
                Text(
                    text = "将删除已下载的 Ubuntu 环境并释放磁盘空间。下次使用需重新下载。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { showDeleteConfirm = false },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = "删除",
                        onClick = {
                            showDeleteConfirm = false
                            scope.launch(Dispatchers.IO) {
                                h.Hchat.hooks.items.script.agent.TermuxSessions.closeAll(context)
                                h.Hchat.hooks.items.script.agent.ProotEnvironment.uninstall(context)
                                val s = h.Hchat.hooks.items.script.agent.ProotEnvironment.refreshStatus(context)
                                withContext(Dispatchers.Main) {
                                    status = s
                                    refreshDisk()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors()
                    )
                }
            }
        }
    )
}

SettingsCard {
    val stateSummary = when (status.state) {
        h.Hchat.hooks.items.script.agent.ProotEnvironment.State.READY ->
            "已就绪${if (diskText.isNotBlank()) "，$diskText" else ""}"
        h.Hchat.hooks.items.script.agent.ProotEnvironment.State.INSTALLING ->
            if (status.progress in 0..100) "安装中 ${status.progress}% · ${status.message}"
            else "安装中 · ${status.message}"
        h.Hchat.hooks.items.script.agent.ProotEnvironment.State.ERROR ->
            status.message.ifBlank { "安装失败" }
        h.Hchat.hooks.items.script.agent.ProotEnvironment.State.DEGRADED ->
            "降级模式，部分功能不可用"
        else -> "未安装，run_command 需要此环境（约 290MB 下载，已内置 codex 与 DexClub）"
    }
    InfoRow(
        label = "环境状态",
        value = stateSummary
    )
    InsetDivider()
    if (!ready) {
        ActionRow(
            if (installing) "正在安装…" else "安装 Ubuntu 终端",
            "首次需联网下载，完成后 Agent 可用 run_command"
        ) { if (!installing) startInstall(false) }
    } else {
        ActionRow("打开终端", "在 Ubuntu 环境里直接敲命令") { showTerminal = true }
        InsetDivider()
        ActionRow(
            title = if (webRunning) "codex 网页版 · 运行中" else "codex 网页版",
            summary = when {
                webBusy -> webProgress.ifBlank { "准备中…" }
                webMessage.isNotBlank() -> webMessage
                !webInstalled -> "点按下载运行环境（约 214MB），之后在手机浏览器里用 codex"
                webRunning -> "在手机浏览器里使用，点按直接打开"
                else -> "点按启动并在浏览器里打开"
            }
        ) { openCodexWeb() }
        if (webInstalled && webRunning) {
            InsetDivider()
            ActionRow("停止网页版服务", "关闭后台运行的服务，释放内存") { stopCodexWeb() }
        }
        if (webInstalled) {
            InsetDivider()
            SwitchRow(
                checked = webAutoKeep,
                title = "后台保活",
                summary = when {
                    !webAutoKeep -> "关闭后服务掉线需要手动重新启动"
                    webRunning && webRestarts > 0 -> "掉线自动重启，本次已恢复 $webRestarts 次"
                    webRunning -> "服务掉线自动重启，微信重启后自动恢复"
                    else -> "已开启，正在拉起服务…"
                },
                onCheckedChange = { on ->
                    webAutoKeep = on
                    scope.launch(Dispatchers.IO) {
                        val guard = h.Hchat.hooks.items.script.agent.CodexWebGuard
                        if (on) guard.enable(context) else guard.disable(context)
                        delay(600)
                        withContext(Dispatchers.Main) { refreshWeb() }
                    }
                }
            )
        }
        InsetDivider()
        PopupChoiceRow(
            title = "终端字体",
            summary = "终端显示字体，未下载的需联网获取（每个约 200KB）",
            options = h.Hchat.hooks.items.script.agent.TerminalFonts.ALL.map {
                PopupChoice(it.label, it.id)
            },
            currentValue = fontId,
            onValueChanged = { id ->
                val fonts = h.Hchat.hooks.items.script.agent.TerminalFonts
                val font = fonts.byId(id)
                if (font.fileName.isEmpty() || fonts.isDownloaded(context, font)) {
                    fontId = id
                    fonts.select(context, id)
                } else {
                    val activity = context as? Activity
                        ?: WeChatApis.currentActivity()?.currentActivity() as? Activity
                    if (activity != null) {
                        VoiceForwardMiuixDialog.showConfirm(
                            activity = activity,
                            title = "下载字体",
                            message = "「${font.label}」尚未下载（约 ${font.sizeKb}KB），需要联网下载后使用，是否下载？",
                            onResult = { ok ->
                                if (ok) {
                                    fonts.download(context, font,
                                        onSuccess = {
                                            fontId = id
                                            fonts.select(context, id)
                                        },
                                        onError = { msg ->
                                            Toast.makeText(context, "字体下载失败：$msg", Toast.LENGTH_SHORT).show()
                                        })
                                }
                            },
                            onDismiss = {}
                        )
                    }
                }
            }
        )
        InsetDivider()
        ActionRow(
            title = when {
                codexBusy -> "正在更新 codex…"
                codexRemote != null -> "更新 codex 到 ${codexRemote?.version}"
                codexVersion.isBlank() -> "内置 codex"
                else -> "内置 codex ${codexVersion}"
            },
            summary = when {
                codexBusy -> codexProgress.ifBlank { "准备中…" }
                codexMessage.isNotBlank() -> codexMessage
                codexVersion.isBlank() -> "点按检查服务器上的新版 codex"
                else -> "点按检查更新"
            }
        ) {
            if (codexRemote != null) showCodexConfirm = true else checkCodexUpdate()
        }
        InsetDivider()
        ActionRow("重新安装", "重新下载并解压 Ubuntu 环境") {
            if (!installing) {
                // 换 rootfs 前先关掉所有常驻会话（否则跑着的 shell 挂的是旧挂载，且旧 dexclub 会指向已删路径）
                h.Hchat.hooks.items.script.agent.TermuxSessions.closeAll(context)
                startInstall(true)
            }
        }
        InsetDivider()
        ActionRow("删除终端环境", "释放磁盘空间") { showDeleteConfirm = true }
    }
}

if (showCodexConfirm) {
    codexRemote?.let { release ->
        WindowDialog(
            show = true,
            title = "更新内置 codex ${release.version}",
            onDismissRequest = { showCodexConfirm = false },
            content = {
                Column {
                    Text(
                        text = release.notes.ifBlank { "有新的 codex 版本可用。" },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "包大小 ${formatFileSize(release.size)}，下载解压期间请勿退出微信。",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TextButton(
                            text = "取消",
                            onClick = { showCodexConfirm = false },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                        TextButton(
                            text = "更新",
                            onClick = { runCodexUpdate(release) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColors()
                        )
                    }
                }
            }
        )
    }
}

if (showTerminal) {
    ScriptPluginAgentTerminalDialog(onDismiss = { showTerminal = false })
}
}

@Composable
internal fun ScriptPluginAgentEndpointPreview(endpoint: String) {
Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
    Text(
        text = "实际请求地址",
        color = MiuixTheme.colorScheme.onSurface,
        fontWeight = FontWeight.Medium
    )
    Text(
        text = endpoint,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 4.dp)
    )
}
}

@Composable
internal fun ScriptPluginAgentReasoningRow(
endpointMode: String,
model: String,
effort: String,
onValueChanged: (String) -> Unit
) {
val options = ScriptPluginAgentReasoning.options(endpointMode, model)
PopupChoiceRow(
    title = "推理强度",
    summary = ScriptPluginAgentReasoning.description(endpointMode, model),
    options = options.map { (value, label) -> PopupChoice(label, value) },
    currentValue = ScriptPluginAgentReasoning.effectiveEffort(endpointMode, model, effort),
    onValueChanged = onValueChanged
)
}

@Composable
internal fun CodexModelPickerPage(
baseUrl: String,
apiKey: String,
currentModel: String,
currentEffort: String,
onSetModel: (String, String) -> Unit,
onBack: () -> Unit
) {
val context = LocalContext.current
val scope = rememberCoroutineScope()
val listState = rememberLazyListState()
val scrollBehavior = MiuixScrollBehavior()
var models by remember(baseUrl, apiKey) { mutableStateOf<List<String>>(emptyList()) }
var pendingModel by remember(currentModel) { mutableStateOf(currentModel) }
var pendingEffort by remember(currentEffort) { mutableStateOf(currentEffort) }
var query by remember { mutableStateOf("") }
var loading by remember { mutableStateOf(false) }
var resultText by remember { mutableStateOf("") }
val visibleModels = remember(models, query) {
    val keyword = query.trim()
    if (keyword.isBlank()) models else models.filter { it.contains(keyword, ignoreCase = true) }
}

fun loadModels() {
    if (loading) return
    loading = true
    resultText = "正在拉取模型"
    scope.launch {
        val outcome = withContext(Dispatchers.IO) { CodexSettings.fetchModels(baseUrl, apiKey) }
        loading = false
        outcome.onSuccess { fetched ->
            models = fetched
            resultText = if (fetched.isEmpty()) "未获取到模型，可手动填写" else "已获取 ${fetched.size} 个模型"
        }.onFailure {
            resultText = "拉取失败：" + (it.message ?: "未知错误")
        }
    }
}

PageScaffold(
    title = "选择模型",
    largeTitle = "选择模型",
    scrollBehavior = scrollBehavior,
    bottomBar = {
        BottomActionBar(
            primaryText = "使用该模型",
            onPrimaryClick = {
                val selected = pendingModel.trim()
                if (selected.isBlank()) {
                    Toast.makeText(context, "请输入或选择模型", Toast.LENGTH_SHORT).show()
                } else {
                    onSetModel(selected, CodexSettings.normalizeEffort(pendingEffort))
                }
            },
            secondaryText = "返回",
            onSecondaryClick = onBack
        )
    }
) { padding ->
    LazyColumn(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        state = listState,
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 84.dp
        )
    ) {
        item {
            SettingsCard {
                InputRow(
                    "模型",
                    "可直接手动填写，不依赖拉取结果",
                    pendingModel,
                    onValueChange = { pendingModel = it }
                )
                InsetDivider()
                PopupChoiceRow(
                    title = "思考程度",
                    summary = ScriptPluginAgentReasoning.label(pendingEffort),
                    options = CodexSettings.EFFORT_OPTIONS.map { PopupChoice(it.second, it.first) },
                    currentValue = pendingEffort,
                    onValueChanged = { pendingEffort = it }
                )
            }
        }
        item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "从列表选择（可选）") }
        item {
            SettingsCard {
                ActionRow(
                    "拉取模型列表",
                    resultText.ifBlank { "从当前 API 地址获取模型列表" }
                ) { loadModels() }
                if (models.isNotEmpty()) {
                    InsetDivider()
                    InputRow("搜索", "输入模型名称", query, onValueChange = { query = it })
                }
            }
        }
        visibleModels.take(300).forEach { modelName ->
            item(key = modelName) {
                SettingsCard(modifier = Modifier.padding(top = 6.dp)) {
                    ActionRow(
                        title = modelName,
                        summary = when {
                            modelName == pendingModel.trim() -> "已选择"
                            modelName == currentModel -> "当前模型"
                            else -> ""
                        }
                    ) { pendingModel = modelName }
                }
            }
        }
    }
}
}

@Composable
internal fun ScriptPluginAgentModelPickerPage(
config: ScriptPluginAgentConfig,
currentModel: String,
onSelected: (String, String) -> Unit,
onBack: () -> Unit
) {
val context = LocalContext.current
val scope = rememberCoroutineScope()
val listState = rememberLazyListState()
val scrollBehavior = MiuixScrollBehavior()
var models by remember(config.apiBaseUrl, config.apiKey, config.endpointMode) {
    mutableStateOf<List<String>>(emptyList())
}
var pendingModel by remember(currentModel) { mutableStateOf(currentModel) }
var pendingReasoningEffort by remember(config.reasoningEffort) {
    mutableStateOf(config.reasoningEffort)
}
var query by remember { mutableStateOf("") }
var loading by remember { mutableStateOf(false) }
var loadError by remember { mutableStateOf("") }
val visibleModels = remember(models, query) {
    val keyword = query.trim()
    if (keyword.isBlank()) models else models.filter { it.contains(keyword, ignoreCase = true) }
}

fun loadModels() {
    if (loading) return
    loading = true
    loadError = ""
    scope.launch {
        val result = withContext(Dispatchers.IO) { fetchModels(config) }
        loading = false
        result.onSuccess { fetched ->
            models = fetched
            if (fetched.isEmpty()) loadError = "未获取到模型"
        }.onFailure {
            loadError = it.message ?: "拉取模型失败"
        }
    }
}

PageScaffold(
    title = "模型选择",
    largeTitle = "模型选择",
    scrollBehavior = scrollBehavior,
    bottomBar = {
        BottomActionBar(
            primaryText = "应用模型设置",
            onPrimaryClick = {
                val selectedModel = pendingModel.trim()
                if (selectedModel.isBlank()) {
                    Toast.makeText(context, "请输入或选择模型 ID", Toast.LENGTH_SHORT).show()
                } else {
                    onSelected(
                        selectedModel,
                        ScriptPluginAgentReasoning.effectiveEffort(
                            config.endpointMode, selectedModel, pendingReasoningEffort
                        )
                    )
                }
            },
            secondaryText = "返回",
            onSecondaryClick = onBack
        )
    }
) { padding ->
    LazyColumn(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        state = listState,
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 84.dp
        )
    ) {
        item {
            SettingsCard {
                InputRow(
                    "模型 ID",
                    "可手动输入；列表获取失败或未包含该模型时仍可使用",
                    pendingModel,
                    onValueChange = { pendingModel = it }
                )
                InsetDivider()
                ScriptPluginAgentReasoningRow(
                    config.endpointMode,
                    pendingModel,
                    pendingReasoningEffort,
                    onValueChanged = { pendingReasoningEffort = it }
                )
            }
        }
        item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "从列表选择（可选）") }
        item {
            SettingsCard {
                ActionRow(
                    "获取模型列表",
                    when {
                        loading -> "正在拉取模型"
                        loadError.isNotBlank() -> loadError
                        models.isEmpty() -> "按需从当前接口获取，不影响手动输入"
                        else -> "已获取 ${models.size} 个模型"
                    }
                ) { loadModels() }
                if (models.isNotEmpty()) {
                    InsetDivider()
                    InputRow("搜索", "输入模型名称", query) { query = it }
                }
            }
        }
        visibleModels.take(300).forEach { modelName ->
            item(key = modelName) {
                SettingsCard(modifier = Modifier.padding(top = 6.dp)) {
                    ActionRow(
                        title = modelName,
                        summary = when {
                            modelName == pendingModel.trim() -> "已选择"
                            modelName == currentModel -> "当前模型"
                            else -> ""
                        }
                    ) { pendingModel = modelName }
                }
            }
        }
    }
}
}
