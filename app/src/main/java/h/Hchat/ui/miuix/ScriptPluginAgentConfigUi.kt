package h.Hchat.ui.miuix

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.items.script.agent.CodexSettings
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentMcpServer
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentReasoning
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSettings
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentProfile
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import java.net.URL

internal fun promptCacheModeChoices(): List<PopupChoice<String>> = listOf(
PopupChoice("自动", ScriptPluginAgentSettings.PROMPT_CACHE_AUTO),
PopupChoice("强制", ScriptPluginAgentSettings.PROMPT_CACHE_FORCE),
PopupChoice("关闭", ScriptPluginAgentSettings.PROMPT_CACHE_OFF)
)

internal fun promptCacheModeSummary(mode: String, endpointMode: String): String {
if (endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI) {
    return "Gemini 不使用 OpenAI 或 Anthropic 的显式缓存字段"
}
return when (mode) {
    ScriptPluginAgentSettings.PROMPT_CACHE_FORCE ->
        "向兼容接口发送稳定缓存标识，不支持时自动回退"
    ScriptPluginAgentSettings.PROMPT_CACHE_OFF ->
        "不发送显式缓存字段"
    else -> "官方接口显式缓存，其他接口使用服务端默认策略"
}
}

@Composable
internal fun ScriptPluginAgentConfigPage(
profiles: List<ScriptPluginAgentProfile>,
activeProfileId: String,
activeProfileName: String,
testingConnection: Boolean,
apiBase: String,
endpointMode: String,
apiKey: String,
customHeaders: Map<String, String>,
allowAuthHeaderOverride: Boolean,
onRequestHeadersChange: (Map<String, String>, Boolean) -> Unit,
model: String,
reasoningEffort: String,
mcpServers: List<ScriptPluginAgentMcpServer>,
autoCompactEnabled: Boolean,
compactTokenThreshold: String,
promptCacheMode: String,
onApiBaseChange: (String) -> Unit,
onEndpointModeChange: (String) -> Unit,
onApiKeyChange: (String) -> Unit,
onModelChange: (String) -> Unit,
onReasoningEffortChange: (String) -> Unit,
onMcpServersChange: (List<ScriptPluginAgentMcpServer>) -> Unit,
onAutoCompactEnabledChange: (Boolean) -> Unit,
onCompactTokenThresholdChange: (String) -> Unit,
onPromptCacheModeChange: (String) -> Unit,
onProfileSelected: (ScriptPluginAgentProfile) -> Unit,
onCreateProfile: (String) -> Unit,
onRenameProfile: (String) -> Unit,
onDeleteProfile: () -> Unit,
onTestConnection: () -> Unit,
onOpenModels: () -> Unit,
onOpenSkills: () -> Unit,
onCompact: () -> Unit,
codexProfile: CodexSettings.Profile,
codexProfiles: List<CodexSettings.Profile>,
onCodexProfileChange: (CodexSettings.Profile) -> Unit,
onCodexProfileSelected: (String) -> Unit,
onCodexCreateProfile: (String) -> Unit,
onCodexRenameProfile: (String) -> Unit,
onCodexDeleteProfile: () -> Unit,
onCodexOpenModels: () -> Unit,
onCodexTestConnection: () -> Unit,
testingCodexConnection: Boolean,
settingsTab: Int,
onSettingsTabSelected: (Int) -> Unit,
onCodexSave: () -> Unit,
onSave: () -> Unit,
onBack: () -> Unit
) {
var showRequestHeaders by remember(activeProfileId) { mutableStateOf(false) }
var profileDialog by remember { mutableStateOf("") }
var profileNameDraft by remember(activeProfileName, profileDialog) {
    mutableStateOf(if (profileDialog == "rename") activeProfileName else "")
}
var showDeleteConfirm by remember { mutableStateOf(false) }
var codexProfileDialog by remember { mutableStateOf("") }
var codexProfileNameDraft by remember(codexProfile.name, codexProfileDialog) {
    mutableStateOf(if (codexProfileDialog == "rename") codexProfile.name else "")
}
var codexDeleteConfirm by remember { mutableStateOf(false) }
val resolvedEndpoint = remember(apiBase, endpointMode, model) {
    ScriptPluginAgentSettings.requestUrl(apiBase, endpointMode, model)
}

if (showRequestHeaders) {
    ScriptPluginAgentRequestHeadersDialog(
        headers = customHeaders,
        allowOverride = allowAuthHeaderOverride,
        onApply = { headers, allowOverride ->
            onRequestHeadersChange(headers, allowOverride)
            showRequestHeaders = false
        },
        onDismiss = { showRequestHeaders = false }
    )
}
if (profileDialog.isNotBlank()) {
    WindowDialog(
        show = true,
        title = if (profileDialog == "rename") "重命名配置" else "新建配置",
        onDismissRequest = { profileDialog = "" },
        content = {
            Column {
                InputRow(
                    title = "配置名称",
                    summary = "用于区分不同服务和模型",
                    value = profileNameDraft,
                    onValueChange = { profileNameDraft = it.take(32) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { profileDialog = "" },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = "确认",
                        onClick = {
                            if (profileNameDraft.isNotBlank()) {
                                if (profileDialog == "rename") {
                                    onRenameProfile(profileNameDraft)
                                } else {
                                    onCreateProfile(profileNameDraft)
                                }
                                profileDialog = ""
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}
if (showDeleteConfirm) {
    WindowDialog(
        show = true,
        title = "删除配置",
        onDismissRequest = { showDeleteConfirm = false },
        content = {
            Column {
                Text(
                    text = "确定删除“$activeProfileName”吗？",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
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
                            onDeleteProfile()
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}
if (codexProfileDialog.isNotBlank()) {
    WindowDialog(
        show = true,
        title = if (codexProfileDialog == "rename") "重命名 codex 配置" else "新建 codex 配置",
        onDismissRequest = { codexProfileDialog = "" },
        content = {
            Column {
                InputRow(
                    title = "配置名称",
                    summary = "用于区分不同服务和模型",
                    value = codexProfileNameDraft,
                    onValueChange = { codexProfileNameDraft = it.take(32) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { codexProfileDialog = "" },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = "确认",
                        onClick = {
                            if (codexProfileNameDraft.isNotBlank()) {
                                if (codexProfileDialog == "rename") {
                                    onCodexRenameProfile(codexProfileNameDraft)
                                } else {
                                    onCodexCreateProfile(codexProfileNameDraft)
                                }
                                codexProfileDialog = ""
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}
if (codexDeleteConfirm) {
    WindowDialog(
        show = true,
        title = "删除 codex 配置",
        onDismissRequest = { codexDeleteConfirm = false },
        content = {
            Column {
                Text(
                    text = "确定删除“${codexProfile.name}”吗？",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { codexDeleteConfirm = false },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = "删除",
                        onClick = {
                            codexDeleteConfirm = false
                            onCodexDeleteProfile()
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}

val listState = rememberLazyListState()
val scrollBehavior = MiuixScrollBehavior()
PageScaffold(
    title = "Agent 配置",
    largeTitle = "Agent 配置",
    scrollBehavior = scrollBehavior,
    bottomBar = {
        BottomActionBar(
            primaryText = if (settingsTab == 1) "保存 codex 配置" else "保存配置",
            onPrimaryClick = if (settingsTab == 1) onCodexSave else onSave,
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
            TabRow(
                tabs = listOf("Agent 设置", "codex 设置"),
                selectedTabIndex = settingsTab,
                onTabSelected = { onSettingsTabSelected(it) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (settingsTab == 1) {
            codexTabItems(
                profile = codexProfile,
                profiles = codexProfiles,
                onProfileChange = onCodexProfileChange,
                onProfileSelected = onCodexProfileSelected,
                onCreateProfile = { codexProfileDialog = "create" },
                onRenameProfile = { codexProfileDialog = "rename" },
                onDeleteProfile = { codexDeleteConfirm = true },
                onTestConnection = onCodexTestConnection,
                testingConnection = testingCodexConnection,
                onOpenModels = onCodexOpenModels
            )
        } else {
            item { SmallTitle(text = "模型配置") }
            item {
                SettingsCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "选择模型配置",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            text = "+ 新建",
                            onClick = {
                                profileNameDraft = ""
                                profileDialog = "create"
                            },
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                            cornerRadius = 10.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                    }
                    PopupChoiceRow(
                        title = "当前配置",
                        summary = activeProfileName,
                        options = profiles.map { PopupChoice(it.name, it.id) },
                        currentValue = activeProfileId,
                        onValueChanged = { id -> profiles.firstOrNull { it.id == id }?.let(onProfileSelected) }
                    )
                    InsetDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            text = "重命名",
                            onClick = {
                                profileNameDraft = activeProfileName
                                profileDialog = "rename"
                            },
                            modifier = Modifier.weight(1f),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                            cornerRadius = 10.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                        TextButton(
                            text = "删除",
                            onClick = { showDeleteConfirm = true },
                            enabled = profiles.size > 1,
                            modifier = Modifier.weight(1f),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                            cornerRadius = 10.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                        TextButton(
                            text = if (testingConnection) "测试中" else "测试连接",
                            onClick = onTestConnection,
                            enabled = !testingConnection,
                            modifier = Modifier.weight(1f),
                            minWidth = 0.dp,
                            minHeight = 34.dp,
                            cornerRadius = 10.dp,
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "API 设置") }
            item {
                SettingsCard {
                    PopupChoiceRow(
                        title = "接口类型",
                        summary = ScriptPluginAgentSettings.endpointModeLabel(endpointMode),
                        options = listOf(
                            PopupChoice("OpenAI 兼容", ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI_COMPATIBLE),
                            PopupChoice("OpenAI", ScriptPluginAgentSettings.ENDPOINT_MODE_OPENAI),
                            PopupChoice("DeepSeek", ScriptPluginAgentSettings.ENDPOINT_MODE_DEEPSEEK),
                            PopupChoice("OpenRouter", ScriptPluginAgentSettings.ENDPOINT_MODE_OPENROUTER),
                            PopupChoice("硅基流动", ScriptPluginAgentSettings.ENDPOINT_MODE_SILICONFLOW),
                            PopupChoice("Gemini", ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI),
                            PopupChoice("Anthropic", ScriptPluginAgentSettings.ENDPOINT_MODE_ANTHROPIC),
                            PopupChoice("自定义请求链接", ScriptPluginAgentSettings.ENDPOINT_MODE_CUSTOM_URL)
                        ),
                        currentValue = endpointMode,
                        onValueChanged = onEndpointModeChange
                    )
                    InsetDivider()
                    InputRow(
                        if (endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_CUSTOM_URL) {
                            "请求链接"
                        } else {
                            "API 地址"
                        },
                        if (endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_GEMINI) {
                            "自动补全 Gemini 模型与 generateContent 请求路径"
                        } else if (endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_ANTHROPIC) {
                            "自动补全 /v1/messages"
                        } else if (endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_CUSTOM_URL) {
                            "手动填写完整 URL，不会自动补全或改写"
                        } else {
                            "可填写域名、/v1 地址或完整 /chat/completions 地址"
                        },
                        apiBase,
                        onValueChange = onApiBaseChange
                    )
                    if (resolvedEndpoint.isNotBlank()) {
                        InsetDivider()
                        ScriptPluginAgentEndpointPreview(resolvedEndpoint)
                    }
                    InsetDivider()
                    InputRow("API Key", "可留空，或通过自定义请求头鉴权", apiKey, onValueChange = onApiKeyChange)
                    InsetDivider()
                    ActionRow(
                        "自定义请求头",
                        if (customHeaders.isEmpty()) "未设置" else {
                            "${customHeaders.size} 项 · ${if (allowAuthHeaderOverride) "允许覆盖鉴权头" else "仅追加"}"
                        }
                    ) { showRequestHeaders = true }
                    InsetDivider()
                    InputRow("模型 ID", "可直接填写，无需先获取模型列表", model, onValueChange = onModelChange)
                    InsetDivider()
                    ScriptPluginAgentReasoningRow(endpointMode, model, reasoningEffort, onReasoningEffortChange)
                    InsetDivider()
                    ActionRow("选择模型", "手动输入模型 ID 或从接口获取列表") { onOpenModels() }
                    InsetDivider()
                    PopupChoiceRow(
                        title = "提示缓存",
                        summary = promptCacheModeSummary(promptCacheMode, endpointMode),
                        options = promptCacheModeChoices(),
                        currentValue = promptCacheMode,
                        onValueChanged = onPromptCacheModeChange
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "上下文") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = autoCompactEnabled,
                        title = "自动压缩上下文",
                        summary = "达到设定阈值后压缩较早对话",
                        onCheckedChange = onAutoCompactEnabledChange
                    )
                    if (autoCompactEnabled) {
                        InsetDivider()
                        InputRow(
                            "压缩阈值",
                            "Token 估算值，范围 2000 到 1000000",
                            compactTokenThreshold,
                            onValueChange = onCompactTokenThresholdChange
                        )
                    }
                    InsetDivider()
                    ActionRow("立即压缩当前会话", "保留本地历史和当前代码草稿") { onCompact() }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "技能") }
            item {
                SettingsCard {
                    ActionRow("Skill 管理", "编写或导入技能，让 Agent 按任务读取专用指南") { onOpenSkills() }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "MCP 工具") }
            item {
                SettingsCard {
                    ActionRow("添加 MCP", "可同时启用多个远程 MCP 服务器") {
                        val nextIndex = mcpServers.size + 1
                        onMcpServersChange(
                            mcpServers + ScriptPluginAgentMcpServer(
                                id = java.util.UUID.randomUUID().toString().replace("-", ""),
                                name = "MCP $nextIndex"
                            )
                        )
                    }
                }
            }
            mcpServers.forEachIndexed { index, server ->
                item(key = "agent-mcp-${server.id}") {
                    SettingsCard(modifier = Modifier.padding(top = 8.dp)) {
                        InputRow(
                            "名称",
                            "用于区分工具来源",
                            server.name,
                            onValueChange = { value ->
                                onMcpServersChange(
                                    mcpServers.map { if (it.id == server.id) it.copy(name = value.take(32)) else it }
                                )
                            }
                        )
                        InsetDivider()
                        SwitchRow(
                            checked = server.enabled,
                            title = "启用 ${server.name.ifBlank { "MCP ${index + 1}" }}",
                            summary = if (server.enabled) "此服务器的工具可供 Agent 调用" else "此服务器不会连接或提供工具",
                            onCheckedChange = { enabled ->
                                onMcpServersChange(
                                    mcpServers.map { if (it.id == server.id) it.copy(enabled = enabled) else it }
                                )
                            }
                        )
                        if (server.enabled) {
                            InsetDivider()
                            InputRow(
                                "MCP Endpoint",
                                "例如 https://example.com/mcp",
                                server.endpoint,
                                onValueChange = { value ->
                                    onMcpServersChange(
                                        mcpServers.map { if (it.id == server.id) it.copy(endpoint = value) else it }
                                    )
                                }
                            )
                            InsetDivider()
                            InputRow(
                                "Authorization",
                                "可选，例如 Bearer token",
                                server.authorization,
                                onValueChange = { value ->
                                    onMcpServersChange(
                                        mcpServers.map {
                                            if (it.id == server.id) it.copy(authorization = value) else it
                                        }
                                    )
                                }
                            )
                        }
                        InsetDivider()
                        ActionRow("删除 MCP", "移除此服务器配置") {
                            onMcpServersChange(mcpServers.filterNot { it.id == server.id })
                        }
                    }
                }
            }
        }
    }
}
}

internal fun LazyListScope.codexTabItems(
profile: CodexSettings.Profile,
profiles: List<CodexSettings.Profile>,
onProfileChange: (CodexSettings.Profile) -> Unit,
onProfileSelected: (String) -> Unit,
onCreateProfile: () -> Unit,
onRenameProfile: () -> Unit,
onDeleteProfile: () -> Unit,
onTestConnection: () -> Unit,
testingConnection: Boolean,
onOpenModels: () -> Unit
) {
item { SmallTitle(text = "模型配置") }
item {
    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "选择模型配置",
                color = MiuixTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                text = "+ 新建",
                onClick = onCreateProfile,
                minWidth = 0.dp,
                minHeight = 34.dp,
                cornerRadius = 10.dp,
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
        }
        PopupChoiceRow(
            title = "当前配置",
            summary = profile.name,
            options = profiles.map { PopupChoice(it.name, it.id) },
            currentValue = profile.id,
            onValueChanged = { id ->
                profiles.firstOrNull { it.id == id }?.let { onProfileSelected(it.id) }
            }
        )
        InsetDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(
                text = "重命名",
                onClick = onRenameProfile,
                modifier = Modifier.weight(1f),
                minWidth = 0.dp,
                minHeight = 34.dp,
                cornerRadius = 10.dp,
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
            TextButton(
                text = "删除",
                onClick = onDeleteProfile,
                enabled = profiles.size > 1,
                modifier = Modifier.weight(1f),
                minWidth = 0.dp,
                minHeight = 34.dp,
                cornerRadius = 10.dp,
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
            TextButton(
                text = if (testingConnection) "测试中" else "测试连接",
                onClick = onTestConnection,
                enabled = !testingConnection,
                modifier = Modifier.weight(1f),
                minWidth = 0.dp,
                minHeight = 34.dp,
                cornerRadius = 10.dp,
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
        }
    }
}
item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "codex 配置") }
item {
    SettingsCard {
        InputRow(
            "API 地址",
            "可填写域名、/v1 地址或完整接口地址",
            profile.baseUrl,
            onValueChange = { onProfileChange(profile.copy(baseUrl = it)) }
        )
        val resolvedCodexEndpoint = remember(profile.baseUrl) { CodexSettings.resolvedBaseUrl(profile.baseUrl) }
        if (resolvedCodexEndpoint.isNotBlank()) {
            InsetDivider()
            ScriptPluginAgentEndpointPreview(resolvedCodexEndpoint)
        }
        InsetDivider()
        InputRow(
            "API Key",
            "模型密钥",
            profile.apiKey,
            onValueChange = { onProfileChange(profile.copy(apiKey = it)) }
        )
        InsetDivider()
        InputRow(
            "模型",
            "填接口里的模型名，也可以点下面「选择模型」拉取",
            profile.model,
            onValueChange = { onProfileChange(profile.copy(model = it)) }
        )
        InsetDivider()
        ActionRow("选择模型", "手动输入模型名，或从接口拉取模型列表") { onOpenModels() }
        InsetDivider()
        PopupChoiceRow(
            title = "思考程度",
            summary = ScriptPluginAgentReasoning.label(profile.effort),
            options = CodexSettings.EFFORT_OPTIONS.map { PopupChoice(it.second, it.first) },
            currentValue = profile.effort,
            onValueChanged = { onProfileChange(profile.copy(effort = it)) }
        )
    }
}
item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "MCP 服务") }
item {
    SettingsCard {
        ActionRow("添加 MCP", "远程 MCP 服务器，保存后写入 codex 配置") {
            val next = profile.mcpServers.size + 1
            onProfileChange(
                profile.copy(mcpServers = profile.mcpServers + CodexSettings.McpServer(name = "MCP $next"))
            )
        }
    }
}
profile.mcpServers.forEachIndexed { index, server ->
    item(key = "codex-mcp-${server.id}") {
        SettingsCard(modifier = Modifier.padding(top = 8.dp)) {
            InputRow(
                "名称",
                "只能是字母数字，写入 codex 配置时作为服务器名",
                server.name,
                onValueChange = { value ->
                    onProfileChange(
                        profile.copy(
                            mcpServers = profile.mcpServers.map {
                                if (it.id == server.id) it.copy(name = value.take(32)) else it
                            }
                        )
                    )
                }
            )
            InsetDivider()
            SwitchRow(
                checked = server.enabled,
                title = "启用 ${server.name.ifBlank { "MCP ${index + 1}" }}",
                summary = if (server.enabled) "保存后写入 codex 配置" else "不会写入 codex 配置",
                onCheckedChange = { enabled ->
                    onProfileChange(
                        profile.copy(
                            mcpServers = profile.mcpServers.map {
                                if (it.id == server.id) it.copy(enabled = enabled) else it
                            }
                        )
                    )
                }
            )
            if (server.enabled) {
                InsetDivider()
                InputRow(
                    "MCP Endpoint",
                    "例如 https://example.com/mcp",
                    server.url,
                    onValueChange = { value ->
                        onProfileChange(
                            profile.copy(
                                mcpServers = profile.mcpServers.map {
                                    if (it.id == server.id) it.copy(url = value) else it
                                }
                            )
                        )
                    }
                )
                InsetDivider()
                InputRow(
                    "访问令牌",
                    "可选，按环境变量注入，不写进配置文件",
                    server.token,
                    onValueChange = { value ->
                        onProfileChange(
                            profile.copy(
                                mcpServers = profile.mcpServers.map {
                                    if (it.id == server.id) it.copy(token = value) else it
                                }
                            )
                        )
                    }
                )
            }
            InsetDivider()
            ActionRow("删除 MCP", "移除此服务器配置") {
                onProfileChange(profile.copy(mcpServers = profile.mcpServers.filterNot { it.id == server.id }))
            }
        }
    }
}
item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "Ubuntu 终端环境") }
item { ScriptPluginAgentTerminalCard() }
}
