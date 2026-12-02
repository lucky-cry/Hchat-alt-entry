package h.Hchat.ui.miuix

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.items.script.ScriptPluginRuntime
import h.Hchat.hooks.items.script.agent.CodexSettings
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentClient
import h.Hchat.hooks.items.script.agent.compact
import h.Hchat.hooks.items.script.agent.testConnection
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentAttachment
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentChatMessage
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentConfig
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentCancellation
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentContext
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentDiff
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentDraft
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentEventIds
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentLocalFiles
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentReasoning
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentRequest
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentResumeState
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSession
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSessionStore
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSettings
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentProfile
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentQuotedMessage
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentTextMerge
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentToolResultStore
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentValidator
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWorkspaceChange
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWorkspaceWriteDecision
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWorkspaceTools
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWriter
import h.Hchat.utils.HLog
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Composable
fun ScriptPluginAgentWorkspacePage(
context: Context,
onBack: () -> Unit,
onExitHandlerChanged: ((() -> Unit)?) -> Unit
) {
val initialSessionState = remember(context) {
    ScriptPluginAgentRuntime.consumeResumeSession(context) ?: ScriptPluginAgentRuntime.createSession()
}
var activeSessionState by remember { mutableStateOf(initialSessionState) }
val renderedSessionState = activeSessionState
val activeSessionId = renderedSessionState.id
var sessionTitle by renderedSessionState.title
var sessionMessages by renderedSessionState.messages
var sessionDraft by renderedSessionState.draft
var targetPluginId by renderedSessionState.targetPluginId
var workspaceSessionId by renderedSessionState.workspaceSessionId
var conversationSummary by renderedSessionState.conversationSummary
var nativeToolHistory by renderedSessionState.nativeToolHistory
var protocolTranscript by renderedSessionState.protocolTranscript
var compactedMessageCount by renderedSessionState.compactedMessageCount
var sessionPinned by renderedSessionState.pinned
var sessionLocked by renderedSessionState.locked
var sessionSortOrder by renderedSessionState.sortOrder
var resumeState by renderedSessionState.resumeState
var messageInput by renderedSessionState.messageInput
var pendingAttachments by renderedSessionState.pendingAttachments
var pendingQuotedMessage by renderedSessionState.pendingQuotedMessage
var pendingMessages by renderedSessionState.pendingMessages
var pendingMessagesExpanded by renderedSessionState.pendingMessagesExpanded
var nextPendingMessageId by renderedSessionState.nextPendingMessageId
val initialProfile = remember(context) { ScriptPluginAgentSettings.loadActiveProfile(context) }
val savedConfig = initialProfile.config
var activeProfileId by remember { mutableStateOf(initialProfile.id) }
var activeProfileName by remember { mutableStateOf(initialProfile.name) }
var apiBase by remember { mutableStateOf(savedConfig.apiBaseUrl) }
var endpointMode by remember { mutableStateOf(savedConfig.endpointMode) }
var apiKey by remember { mutableStateOf(savedConfig.apiKey) }
var customHeaders by remember { mutableStateOf(savedConfig.customHeaders) }
var allowAuthHeaderOverride by remember { mutableStateOf(savedConfig.allowAuthHeaderOverride) }
var model by remember { mutableStateOf(savedConfig.model) }
var reasoningEffort by remember { mutableStateOf(savedConfig.reasoningEffort) }
var mcpServers by remember { mutableStateOf(savedConfig.mcpServers) }
var autoCompactEnabled by remember { mutableStateOf(savedConfig.autoCompactEnabled) }
var webSearchEnabled by remember { mutableStateOf(savedConfig.webSearchEnabled) }
var workspaceWriteApprovalMode by remember { mutableStateOf(savedConfig.workspaceWriteApprovalMode) }
var promptCacheMode by remember { mutableStateOf(savedConfig.promptCacheMode) }
var compactTokenThreshold by remember { mutableStateOf(savedConfig.compactTokenThreshold.toString()) }
var codexProfiles by remember(context) { mutableStateOf(CodexSettings.profiles(context)) }
var codexProfile by remember(context) { mutableStateOf(CodexSettings.active(context)) }
var showCodexModels by remember { mutableStateOf(false) }
var settingsTab by remember { mutableStateOf(0) }
var testingCodexConnection by remember { mutableStateOf(false) }
var showHistory by remember { mutableStateOf(false) }
var showConfig by remember { mutableStateOf(false) }
var showModelPicker by remember { mutableStateOf(false) }
var showQuickProfilePicker by remember { mutableStateOf(false) }
var showQuickOptions by remember { mutableStateOf(false) }
var showSkills by remember { mutableStateOf(false) }
var openSkillsAfterQuickOptions by remember { mutableStateOf(false) }
var skillBackHandler by remember { mutableStateOf<(() -> Unit)?>(null) }
var generating by renderedSessionState.generating
var generationStartedAt by renderedSessionState.generationStartedAt
var generationHasVisibleReply by renderedSessionState.generationHasVisibleReply
var contextCompacting by renderedSessionState.contextCompacting
var contextCompactionStartedAt by renderedSessionState.contextCompactionStartedAt
var applyingFileOperation by renderedSessionState.applyingFileOperation
var pendingWrite by renderedSessionState.pendingWrite
var pendingDelete by renderedSessionState.pendingDelete
var pendingWorkspaceChange by renderedSessionState.pendingWorkspaceChange
var pendingToolApproval by renderedSessionState.pendingToolApproval
var showPendingWorkspaceDialog by renderedSessionState.showPendingWorkspaceDialog
var showPendingWriteDialog by renderedSessionState.showPendingWriteDialog
var showPendingDeleteDialog by renderedSessionState.showPendingDeleteDialog
var showToolApprovalDialog by renderedSessionState.showToolApprovalDialog
var testingConnection by remember { mutableStateOf(false) }
var activeGenerationId by renderedSessionState.activeGenerationId
var activeAssistantIndex by renderedSessionState.activeAssistantIndex
var activeCancellation by renderedSessionState.activeCancellation
var historyVersion by remember { mutableStateOf(0) }
var profileVersion by remember { mutableStateOf(0) }
val sessions = remember(historyVersion, showHistory) {
    if (showHistory) ScriptPluginAgentSessionStore.list(context) else emptyList()
}
val profiles = remember(profileVersion) { ScriptPluginAgentSettings.loadProfiles(context) }
val checkpointSaver = remember(renderedSessionState) {
    ScriptPluginAgentSessionCheckpointSaver(context, renderedSessionState)
}
val exitPrepared = remember { AtomicBoolean(false) }

fun hasPendingConfirmation(): Boolean {
    return pendingToolApproval != null ||
        pendingWorkspaceChange != null ||
        pendingWrite != null ||
        pendingDelete != null
}

fun showPendingConfirmation(): Boolean {
    when {
        pendingToolApproval != null -> showToolApprovalDialog = true
        pendingWorkspaceChange != null -> showPendingWorkspaceDialog = true
        pendingWrite != null -> showPendingWriteDialog = true
        pendingDelete != null -> showPendingDeleteDialog = true
        else -> return false
    }
    return true
}

fun saveCurrentSession() {
    if (!ScriptPluginAgentSessionStore.hasConversation(sessionMessages)) {
        val emptySessionId = activeSessionId
        ScriptPluginAgentRuntime.remove(emptySessionId)
        Thread({
            runCatching {
                ScriptPluginAgentSessionStore.discardEmptySession(context, emptySessionId)
            }.onFailure { error ->
                h.Hchat.utils.HLog.e(
                    "[Hchat:ScriptAgent] 清理空会话失败: $emptySessionId",
                    error
                )
            }
        }, "Hchat-Agent-Empty-Session-Delete").start()
        return
    }
    ScriptPluginAgentSessionStore.revive(activeSessionId)
    ScriptPluginAgentSessionStore.saveAsync(context, renderedSessionState.snapshot())
    historyVersion++
}

fun openSession(session: ScriptPluginAgentSession, saveCurrent: Boolean = true) {
    if (saveCurrent) {
        if (!generating) {
            resumeState = resumeState?.copy(autoOpen = false, updatedAt = System.currentTimeMillis())
        }
        saveCurrentSession()
    }
    activeSessionState = ScriptPluginAgentRuntime.stateFor(session)
    showConfig = false
    showModelPicker = false
    showQuickProfilePicker = false
    showQuickOptions = false
    showSkills = false
    showHistory = false
}

fun newSession(saveCurrent: Boolean = true) {
    if (saveCurrent) {
        if (!generating) {
            resumeState = resumeState?.copy(autoOpen = false, updatedAt = System.currentTimeMillis())
        }
        saveCurrentSession()
    }
    activeSessionState = ScriptPluginAgentRuntime.createSession()
    showConfig = false
    showModelPicker = false
    showQuickProfilePicker = false
    showQuickOptions = false
    showSkills = false
    showHistory = false
}

fun currentConfig(): ScriptPluginAgentConfig {
    return ScriptPluginAgentConfig(
        apiBaseUrl = ScriptPluginAgentSettings.normalizedApiAddress(apiBase, endpointMode),
        apiPath = "",
        apiKey = apiKey.trim(),
        customHeaders = customHeaders,
        allowAuthHeaderOverride = allowAuthHeaderOverride,
        model = model.trim(),
        mcpServers = mcpServers,
        autoCompactEnabled = autoCompactEnabled,
        compactTokenThreshold = compactTokenThreshold.toIntOrNull()
            ?.coerceIn(2_000, 1_000_000)
            ?: ScriptPluginAgentSettings.DEFAULT_COMPACT_TOKEN_THRESHOLD,
        webSearchEnabled = webSearchEnabled,
        workspaceWriteApprovalMode = workspaceWriteApprovalMode,
        promptCacheMode = promptCacheMode,
        endpointMode = endpointMode,
        reasoningEffort = ScriptPluginAgentReasoning.effectiveEffort(endpointMode, model, reasoningEffort)
    )
}

fun endpointError(config: ScriptPluginAgentConfig): String {
    if (ScriptPluginAgentSettings.isValidRequestUrl(config)) return ""
    return if (config.endpointMode == ScriptPluginAgentSettings.ENDPOINT_MODE_CUSTOM_URL) {
        "请填写完整的 HTTP(S) 请求链接"
    } else {
        "API 地址无效"
    }
}

fun applyProfile(profile: ScriptPluginAgentProfile) {
    activeProfileId = profile.id
    activeProfileName = profile.name
    apiBase = profile.config.apiBaseUrl
    endpointMode = profile.config.endpointMode
    apiKey = profile.config.apiKey
    customHeaders = profile.config.customHeaders
    allowAuthHeaderOverride = profile.config.allowAuthHeaderOverride
    model = profile.config.model
    reasoningEffort = profile.config.reasoningEffort
    mcpServers = profile.config.mcpServers
    autoCompactEnabled = profile.config.autoCompactEnabled
    webSearchEnabled = profile.config.webSearchEnabled
    workspaceWriteApprovalMode = profile.config.workspaceWriteApprovalMode
    promptCacheMode = profile.config.promptCacheMode
    compactTokenThreshold = profile.config.compactTokenThreshold.toString()
}

fun selectAttachments() {
    if (applyingFileOperation) return
    val activity = context as? Activity
    if (activity == null) {
        Toast.makeText(context, "当前页面无法打开文件选择器", Toast.LENGTH_SHORT).show()
        return
    }
    ScriptPluginAgentAttachmentPickerBridge.launch(
        activity,
        ScriptPluginAgentSessionStore.attachmentDir(context, activeSessionId)
    ) { selected ->
        val retained = (pendingAttachments + selected)
            .distinctBy { it.sourceUri.ifBlank { it.path } }
            .take(12)
        val retainedPaths = retained.mapTo(HashSet()) { it.path }
        ScriptPluginAgentSessionStore.cleanupAttachments(
            context,
            selected.filterNot { it.path in retainedPaths }
        )
        pendingAttachments = retained
    }
}

fun cancelGeneration() {
    val cancellation = activeCancellation ?: return
    val cancelledTurnId = activeGenerationId
    pendingToolApproval?.resolve(ScriptPluginAgentWorkspaceWriteDecision.CANCEL)
    pendingToolApproval = null
    showToolApprovalDialog = false
    cancellation.cancel()
    resumeState = resumeState?.copy(autoOpen = false, updatedAt = System.currentTimeMillis())
    val indices = if (activeAssistantIndex in sessionMessages.indices) {
        setOf(activeAssistantIndex)
    } else {
        sessionMessages.indices.filter { sessionMessages[it].turnId == activeGenerationId }.toSet()
    }
    if (indices.isNotEmpty()) {
        val interruptedAt = System.currentTimeMillis()
        sessionMessages = sessionMessages.toMutableList().also { messages ->
            indices.forEach { index ->
                val current = messages[index]
                messages[index] = current.copy(
                    status = "interrupted",
                    completedAt = interruptedAt,
                    progress = mergeScriptPluginAgentProgress(current.progress, "已中断"),
                    toolEvents = current.toolEvents.map { event ->
                        if (event.status == "running" || event.status == "queued") {
                            event.copy(
                                status = "interrupted",
                                progress = "已中断",
                                finishedAt = interruptedAt
                            )
                        } else {
                            event
                        }
                    }
                )
            }
        }
        nativeToolHistory = ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(
            context,
            ScriptPluginAgentContext.modelMessagesForTurn(
                sessionMessages.drop(compactedMessageCount.coerceIn(0, sessionMessages.size)),
                cancelledTurnId
            )
        )
    }
    checkpointSaver.schedule(force = true)
    activeCancellation = null
    activeGenerationId = ""
    activeAssistantIndex = -1
    generating = false
    contextCompacting = false
    contextCompactionStartedAt = 0L
    generationStartedAt = 0L
    generationHasVisibleReply = false
}

fun recordFileOperation(messageIndex: Int, progress: String) {
    val current = sessionMessages.getOrNull(messageIndex) ?: return
    sessionMessages = sessionMessages.toMutableList().also {
        it[messageIndex] = current.copy(
            progress = mergeScriptPluginAgentProgress(current.progress, progress),
            status = "complete"
        )
    }
    saveCurrentSession()
}

fun appendWorkspaceStatusMessage(
    messageIndex: Int,
    content: String,
    progress: String = "",
    draftSnapshot: ScriptPluginAgentDraft? = null,
    clearsDraft: Boolean = false
) {
    val source = sessionMessages.getOrNull(messageIndex) ?: return
    val now = System.currentTimeMillis()
    sessionMessages = sessionMessages + ScriptPluginAgentChatMessage(
        role = "assistant",
        content = content,
        turnId = source.turnId,
        parentMessageId = source.id,
        phase = "workspace_status",
        progress = progress,
        status = "complete",
        draftSnapshot = draftSnapshot,
        clearsDraft = clearsDraft,
        createdAt = now,
        completedAt = now
    )
    saveCurrentSession()
}

fun applyWorkspaceChange(messageIndex: Int, change: ScriptPluginAgentWorkspaceChange) {
    if (applyingFileOperation) return
    applyingFileOperation = true
    recordFileOperation(
        messageIndex,
        if (change.deletePlugin) "正在删除插件: ${change.pluginId}" else "正在提交插件工作区变更"
    )
    Thread({
        val result = ScriptPluginAgentWorkspaceTools.apply(context, change)
        Handler(Looper.getMainLooper()).post {
            applyingFileOperation = false
            result.onSuccess {
                resumeState = null
                val nextDraft = change.draft
                val clearsCurrentDraft = change.deletePlugin &&
                    (sessionDraft?.pluginId.equals(change.pluginId, ignoreCase = true) ||
                        targetPluginId.equals(change.pluginId, ignoreCase = true))
                if (clearsCurrentDraft) {
                    sessionDraft = null
                    targetPluginId = ""
                } else if (nextDraft != null) {
                    sessionDraft = nextDraft
                    targetPluginId = nextDraft.pluginId
                }
                appendWorkspaceStatusMessage(
                    messageIndex = messageIndex,
                    content = when {
                        change.deletePlugin -> "插件已删除。"
                        change.existed -> "插件修改已提交到真实插件目录。"
                        else -> "插件已创建并写入真实插件目录。"
                    },
                    progress = when {
                        change.deletePlugin -> "已删除插件: ${change.pluginId}"
                        change.existed -> "已更新插件: ${change.pluginId}"
                        else -> "已创建插件: ${change.pluginId}"
                    },
                    draftSnapshot = sessionDraft,
                    clearsDraft = clearsCurrentDraft
                )
                Toast.makeText(
                    context,
                    when {
                        change.deletePlugin -> "插件已删除"
                        change.existed -> "插件已更新，当前为禁用状态"
                        else -> "插件已创建，当前为禁用状态"
                    },
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { error ->
                val reason = error.message ?: "未知错误"
                pendingWorkspaceChange = ScriptPluginAgentPendingWorkspaceChange(
                    messageIndex = messageIndex,
                    change = change,
                    isNewPlugin = !change.existed,
                    hasDeletedPaths = change.deletePlugin || change.deletedPaths.isNotEmpty(),
                    risky = change.warnings.any { it.risky },
                    applyError = reason
                )
                showPendingWorkspaceDialog = true
                appendWorkspaceStatusMessage(
                    messageIndex = messageIndex,
                    content = "插件修改尚未提交：$reason",
                    progress = "提交失败，暂存变更已保留，可直接重试"
                )
                Toast.makeText(context, "$reason\n暂存修改已保留，可直接重试", Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Script-Agent-Workspace-Apply").start()
}

fun prepareWorkspaceChange(
    messageIndex: Int,
    change: ScriptPluginAgentWorkspaceChange,
    requireConfirmation: Boolean
) {
    appendWorkspaceStatusMessage(
        messageIndex = messageIndex,
        content = if (change.deletePlugin) {
            "插件删除操作已暂存，尚未提交。"
        } else {
            "插件修改已暂存，尚未写入真实插件目录。"
        }
    )
    if (!requireConfirmation) {
        applyWorkspaceChange(messageIndex, change)
        return
    }
    val isNewPlugin = !change.existed
    val hasDeletedPaths = change.deletePlugin || change.deletedPaths.isNotEmpty()
    val risky = change.warnings.any { it.risky }
    pendingWorkspaceChange = ScriptPluginAgentPendingWorkspaceChange(
        messageIndex = messageIndex,
        change = change,
        isNewPlugin = isNewPlugin,
        hasDeletedPaths = hasDeletedPaths,
        risky = risky
    )
    showPendingWorkspaceDialog = true
    recordFileOperation(
        messageIndex,
        when {
            change.deletePlugin -> "等待确认删除插件"
            isNewPlugin && risky -> "等待确认创建插件和高风险代码"
            isNewPlugin -> "等待确认创建插件"
            hasDeletedPaths && risky -> "等待确认删除路径和高风险代码"
            hasDeletedPaths -> "等待确认删除插件路径"
            risky -> "等待确认高风险修改"
            else -> "等待确认插件修改"
        }
    )
}

fun writeAgentDraft(messageIndex: Int, draft: ScriptPluginAgentDraft, isNewPlugin: Boolean) {
    if (applyingFileOperation) return
    applyingFileOperation = true
    recordFileOperation(messageIndex, if (isNewPlugin) "正在创建插件" else "正在写入插件修改")
    Thread({
        val result = ScriptPluginAgentWriter.save(context, draft, overwrite = !isNewPlugin)
        Handler(Looper.getMainLooper()).post {
            applyingFileOperation = false
            result.onSuccess {
                resumeState = null
                sessionDraft = draft
                targetPluginId = draft.pluginId
                val current = sessionMessages.getOrNull(messageIndex)
                if (current != null) {
                    sessionMessages = sessionMessages.toMutableList().also { messages ->
                        messages[messageIndex] = current.copy(
                            progress = mergeScriptPluginAgentProgress(
                                current.progress,
                                if (isNewPlugin) "已创建插件: ${draft.pluginId}" else "已更新插件: ${draft.pluginId}"
                            ),
                            status = "complete",
                            draftSnapshot = draft,
                            clearsDraft = false
                        )
                    }
                }
                saveCurrentSession()
                Toast.makeText(
                    context,
                    if (isNewPlugin) "插件已创建，当前为禁用状态" else "插件已更新，当前为禁用状态",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { error ->
                recordFileOperation(messageIndex, "写入失败: ${error.message ?: "未知错误"}")
                Toast.makeText(context, error.message ?: "写入插件失败", Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Script-Agent-Write").start()
}

fun prepareAgentDraft(
    messageIndex: Int,
    draft: ScriptPluginAgentDraft,
    modifyingExisting: Boolean,
    requireConfirmation: Boolean
) {
    val validation = ScriptPluginAgentValidator.validate(draft)
    if (!validation.canSave) {
        val errors = validation.errors.joinToString("；") { it.message }
        recordFileOperation(messageIndex, "静态检查未通过，未写入: $errors")
        Toast.makeText(context, errors, Toast.LENGTH_LONG).show()
        return
    }
    val isNewPlugin = !File(ScriptPluginRuntime.scriptDir(context), draft.pluginId).exists()
    val confirmsCreation = isNewPlugin || !modifyingExisting
    val risky = validation.warnings.any { it.risky }
    if (!requireConfirmation) {
        writeAgentDraft(messageIndex, draft, isNewPlugin)
        return
    }
    pendingWrite = ScriptPluginAgentPendingWrite(
        messageIndex = messageIndex,
        draft = draft,
        diff = sessionMessages.getOrNull(messageIndex)?.diff.orEmpty(),
        isNewPlugin = isNewPlugin,
        confirmsCreation = confirmsCreation,
        risky = risky
    )
    showPendingWriteDialog = true
    recordFileOperation(
        messageIndex,
        when {
            isNewPlugin && risky -> "等待确认创建插件和高风险代码"
            confirmsCreation && risky -> "等待确认替换同名插件和高风险代码"
            isNewPlugin -> "等待确认创建插件"
            confirmsCreation -> "等待确认替换同名插件"
            risky -> "等待确认高风险代码"
            else -> "等待确认插件修改"
        }
    )
}

fun deleteAgentPlugin(messageIndex: Int, pluginId: String) {
    if (applyingFileOperation) return
    applyingFileOperation = true
    recordFileOperation(messageIndex, "正在删除插件: $pluginId")
    Thread({
        val result = ScriptPluginAgentWriter.delete(context, pluginId)
        Handler(Looper.getMainLooper()).post {
            applyingFileOperation = false
            result.onSuccess {
                resumeState = null
                val clearsCurrentDraft = sessionDraft?.pluginId.equals(pluginId, ignoreCase = true) ||
                    targetPluginId.equals(pluginId, ignoreCase = true)
                if (clearsCurrentDraft) {
                    sessionDraft = null
                    targetPluginId = ""
                }
                val current = sessionMessages.getOrNull(messageIndex)
                if (current != null) {
                    sessionMessages = sessionMessages.toMutableList().also { messages ->
                        messages[messageIndex] = current.copy(
                            progress = mergeScriptPluginAgentProgress(current.progress, "已删除插件: $pluginId"),
                            status = "complete",
                            draftSnapshot = sessionDraft,
                            clearsDraft = clearsCurrentDraft
                        )
                    }
                }
                saveCurrentSession()
                Toast.makeText(context, "插件已删除", Toast.LENGTH_LONG).show()
            }.onFailure { error ->
                recordFileOperation(messageIndex, "删除失败: ${error.message ?: "未知错误"}")
                Toast.makeText(context, error.message ?: "删除插件失败", Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Script-Agent-Delete").start()
}

fun preparePluginDelete(messageIndex: Int, requestedId: String, requireConfirmation: Boolean) {
    val plugin = ScriptPluginRuntime.listPlugins(context).firstOrNull {
        it.id.equals(requestedId.trim(), ignoreCase = true)
    }
    if (plugin == null) {
        recordFileOperation(messageIndex, "未找到插件目录，未执行删除")
        Toast.makeText(context, "未找到要删除的插件", Toast.LENGTH_LONG).show()
        return
    }
    if (!requireConfirmation) {
        deleteAgentPlugin(messageIndex, plugin.id)
        return
    }
    pendingDelete = ScriptPluginAgentPendingDelete(
        messageIndex = messageIndex,
        pluginId = plugin.id,
        pluginName = plugin.displayName ?: plugin.name
    )
    showPendingDeleteDialog = true
    recordFileOperation(messageIndex, "等待确认删除插件: ${plugin.id}")
}

fun discardResumeWorkspace(state: ScriptPluginAgentResumeState? = resumeState) {
    val checkpoint = state?.workspaceCheckpoint ?: return
    Thread({
        runCatching { ScriptPluginAgentWorkspaceTools.discard(context, checkpoint) }
            .onFailure { error ->
                h.Hchat.utils.HLog.e("[Hchat:ScriptAgent] 清理恢复工作区失败", error)
            }
    }, "Hchat-Script-Agent-Workspace-Discard").start()
}

fun sendMessage(
    content: String = messageInput,
    attachments: List<ScriptPluginAgentAttachment> = pendingAttachments,
    quotedMessage: ScriptPluginAgentQuotedMessage? = pendingQuotedMessage,
    consumeComposer: Boolean = true,
    resumeFrom: ScriptPluginAgentResumeState? = null
): Boolean {
    if (showPendingConfirmation()) return false
    if (generating || contextCompacting || applyingFileOperation) return false
    val message = content.trim()
    if (message.isBlank() && attachments.isEmpty()) {
        Toast.makeText(context, "请输入消息", Toast.LENGTH_SHORT).show()
        return false
    }
    val config = currentConfig()
    if (config.apiBaseUrl.isBlank() || config.model.isBlank()) {
        showConfig = true
        Toast.makeText(context, "请先完成 Agent 配置", Toast.LENGTH_SHORT).show()
        return false
    }
    endpointError(config).takeIf { it.isNotBlank() }?.let { error ->
        showConfig = true
        Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
        return false
    }
    if (config.mcpServers.any { it.enabled && it.endpoint.isBlank() }) {
        showConfig = true
        Toast.makeText(context, "请填写已启用 MCP 的 Endpoint", Toast.LENGTH_SHORT).show()
        return false
    }
    ScriptPluginAgentSettings.save(context, config)
    val startedAt = System.currentTimeMillis()
    val resumeSource = resumeFrom?.let { checkpoint ->
        sessionMessages.lastOrNull { it.role == "user" && it.id == checkpoint.sourceUserMessageId }
            ?: sessionMessages.lastOrNull { it.role == "user" && it.turnId == checkpoint.turnId }
    }
    if (resumeFrom != null && resumeSource == null) {
        Toast.makeText(context, "原任务记录已不存在，无法继续", Toast.LENGTH_LONG).show()
        return false
    }
    val runId = resumeFrom?.turnId?.takeIf { it.isNotBlank() }
        ?: java.util.UUID.randomUUID().toString()
    val userMessageId = resumeSource?.id ?: java.util.UUID.randomUUID().toString()
    val nextMessages = if (resumeSource != null) {
        sessionMessages
    } else {
        sessionMessages + ScriptPluginAgentChatMessage(
            role = "user",
            content = message.ifBlank { "请分析附件内容" },
            id = userMessageId,
            turnId = runId,
            phase = "user",
            attachments = attachments,
            quotedMessage = quotedMessage,
            createdAt = startedAt,
            completedAt = startedAt
        )
    }
    if (sessionMessages.isEmpty()) sessionTitle = ScriptPluginAgentSessionStore.titleFrom(nextMessages)
    val assistantIndex = nextMessages.size
    sessionMessages = nextMessages + ScriptPluginAgentChatMessage(
        role = "assistant",
        content = "",
        turnId = runId,
        parentMessageId = userMessageId,
        phase = "assistant",
        progress = "正在连接模型",
        status = "streaming",
        createdAt = startedAt
    )
    if (resumeFrom == null) discardResumeWorkspace()
    resumeState = resumeFrom?.copy(
        turnId = runId,
        sourceUserMessageId = userMessageId,
        autoOpen = true,
        updatedAt = startedAt
    ) ?: ScriptPluginAgentResumeState(
        turnId = runId,
        sourceUserMessageId = userMessageId,
        startedAt = startedAt,
        updatedAt = startedAt
    )
    if (consumeComposer) {
        messageInput = ""
        pendingAttachments = emptyList()
        pendingQuotedMessage = null
    }
    saveCurrentSession()
    val previousSummary = conversationSummary
    val previousProtocolTranscript = protocolTranscript
    val previousCompactedCount = compactedMessageCount.coerceIn(0, nextMessages.size)
    val workspaceBelongsToSession = workspaceSessionId == activeSessionId
    val draftSnapshot = sessionDraft.takeIf { workspaceBelongsToSession }
    val targetSnapshot = targetPluginId.takeIf { workspaceBelongsToSession }.orEmpty()
    val cancellation = ScriptPluginAgentCancellation()
    val liveAssistantIndex = AtomicInteger(assistantIndex)
    activeGenerationId = runId
    activeAssistantIndex = assistantIndex
    activeCancellation = cancellation
    generationStartedAt = startedAt
    generationHasVisibleReply = false
    generating = true
    Thread({
        var requestSummary = previousSummary
        var requestCompactedCount = previousCompactedCount
        var requestProtocolTranscript = previousProtocolTranscript
        var compactProgress = ""
        var compactApplied = false
        var compactBoundary = previousCompactedCount
        fun modelMessagesFrom(startIndex: Int): List<ScriptPluginAgentChatMessage> {
            val modeled = ScriptPluginAgentContext.modelMessagesForTurn(
                nextMessages.drop(startIndex),
                runId
            ).filterNot { message ->
                resumeSource != null && message.role == "assistant" && message.turnId == runId &&
                    (message.status == "error" || message.status == "interrupted")
            }
            val source = resumeSource ?: return modeled
            return if (modeled.any { it.id == source.id }) modeled else listOf(source) + modeled
        }
        if (cancellation.isCancelled) return@Thread
        val requestMessages = modelMessagesFrom(requestCompactedCount)
        var requestNativeToolHistory = ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(
            context,
            requestMessages
        )
        val request = ScriptPluginAgentRequest(
            existing = null,
            messages = requestMessages,
            currentDraft = draftSnapshot,
            targetPluginId = targetSnapshot,
            conversationSummary = requestSummary,
            compactedMessageCount = requestCompactedCount,
            nativeToolHistory = requestNativeToolHistory,
            protocolTranscript = requestProtocolTranscript,
            lockedTaskGoal = resumeFrom?.taskGoal.orEmpty(),
            agentWorkContext = resumeFrom?.workContext.orEmpty().let { previous ->
                if (resumeFrom == null) previous else listOf(
                    previous,
                    if (resumeFrom.workspaceCheckpoint != null) {
                        "上一轮任务意外中断。客户端将校验并恢复已保存的插件暂存工作区；继续同一目标和执行位置，不得重新执行已成功的工具调用或写入。"
                    } else {
                        "上一轮任务意外中断。继续同一目标并复用已完成的工具结果，不得自动重放已成功的 MCP 或未知副作用操作。"
                    }
                ).filter { it.isNotBlank() }.joinToString("\n").takeLast(16_000)
            },
            workspaceCheckpoint = resumeFrom?.workspaceCheckpoint,
            sessionId = activeSessionId,
            turnId = runId,
            allowedLocalPaths = ScriptPluginAgentLocalFiles.extractMentionedPaths(
                nextMessages.asSequence()
                    .filter { it.role == "user" }
                    .joinToString("\n") { it.content }
            ).map { it.path }
        )
        val result = ScriptPluginAgentSessionStore.withMaterializedAttachments(
            context,
            request.messages.flatMap { it.attachments }
        ) {
            ScriptPluginAgentClient.generate(
                context,
                config,
                request,
                cancellation,
                { confirmation ->
                    val approval = ScriptPluginAgentWorkspaceToolApproval(confirmation)
                    Handler(Looper.getMainLooper()).post {
                        if (activeGenerationId == runId) {
                            pendingToolApproval = approval
                            showToolApprovalDialog = true
                        } else {
                            approval.resolve(ScriptPluginAgentWorkspaceWriteDecision.CANCEL)
                        }
                    }
                    try {
                        approval.await(cancellation)
                    } finally {
                        Handler(Looper.getMainLooper()).post {
                            if (pendingToolApproval === approval) {
                                pendingToolApproval = null
                                showToolApprovalDialog = false
                            }
                        }
                    }
                }
            ) { update ->
                Handler(Looper.getMainLooper()).post {
                    if (activeGenerationId != runId) return@post
                    when (update.phase) {
                    "compaction_start" -> {
                        // All preceding tool/assistant events are already enqueued before this boundary.
                        compactBoundary = ScriptPluginAgentContext.compactionBoundary(sessionMessages)
                        contextCompacting = true
                        contextCompactionStartedAt = System.currentTimeMillis()
                    }

                    "compaction_end" -> {
                        contextCompacting = false
                        contextCompactionStartedAt = 0L
                        compactProgress = update.progress
                    }

                    "context_compacted" -> {
                        contextCompacting = false
                        contextCompactionStartedAt = 0L
                        compactApplied = true
                        compactProgress = update.progress
                        requestSummary = update.checkpointConversationSummary ?: requestSummary
                        requestProtocolTranscript = update.checkpointProtocolTranscript ?: requestProtocolTranscript
                        requestNativeToolHistory = update.checkpointNativeToolHistory ?: requestNativeToolHistory
                        requestCompactedCount = compactBoundary.coerceIn(0, sessionMessages.size)
                        conversationSummary = requestSummary
                        protocolTranscript = requestProtocolTranscript
                        nativeToolHistory = requestNativeToolHistory
                        compactedMessageCount = requestCompactedCount
                        checkpointSaver.schedule(force = true)
                    }

                    "checkpoint" -> {
                        update.resumeState?.let { resumeState = it }
                        update.checkpointNativeToolHistory?.let {
                            nativeToolHistory = it
                            requestNativeToolHistory = it
                        }
                        update.checkpointProtocolTranscript?.let {
                            protocolTranscript = it
                            requestProtocolTranscript = it
                        }
                        update.checkpointConversationSummary?.let {
                            conversationSummary = it
                            requestSummary = it
                        }
                        update.checkpointCompactedMessageCount?.let {
                            compactedMessageCount = it.coerceIn(0, sessionMessages.size)
                            requestCompactedCount = compactedMessageCount
                        }
                        checkpointSaver.schedule(force = true)
                    }

                    "protocol_checkpoint" -> {
                        update.checkpointProtocolTranscript?.let {
                            protocolTranscript = it
                            requestProtocolTranscript = it
                        }
                        checkpointSaver.schedule(force = true)
                    }

                    "assistant_start" -> {
                        val streamId = update.streamId
                        var index = if (streamId.isNotBlank()) {
                            sessionMessages.indexOfLast { message ->
                                message.role == "assistant" && message.streamId == streamId
                            }
                        } else {
                            liveAssistantIndex.get()
                        }
                        if (index !in sessionMessages.indices) {
                            val placeholderIndex = liveAssistantIndex.get()
                            val placeholder = sessionMessages.getOrNull(placeholderIndex)
                            val canAdoptPlaceholder = placeholderIndex == sessionMessages.lastIndex &&
                                placeholder?.role == "assistant" &&
                                placeholder.status == "streaming" &&
                                placeholder.streamId.isBlank() &&
                                placeholder.content.isBlank() &&
                                placeholder.reasoning.isBlank() &&
                                placeholder.toolEvents.isEmpty()
                            if (canAdoptPlaceholder) {
                                index = placeholderIndex
                            } else {
                                val previousIndex = liveAssistantIndex.get()
                                val previous = sessionMessages.getOrNull(previousIndex)
                                if (previous != null && previous.role == "assistant" && previous.status == "streaming") {
                                    sessionMessages = sessionMessages.toMutableList().also { messages ->
                                        messages[previousIndex] = previous.copy(
                                            status = "complete",
                                            completedAt = System.currentTimeMillis()
                                        )
                                    }
                                }
                            }
                        }
                        if (index !in sessionMessages.indices) {
                            sessionMessages = sessionMessages.toMutableList().also { messages ->
                                messages += ScriptPluginAgentChatMessage(
                                    role = "assistant",
                                    content = "",
                                    turnId = update.turnId,
                                    parentMessageId = update.parentMessageId,
                                    phase = "assistant",
                                    status = "streaming",
                                    streamId = streamId
                                )
                            }
                            index = sessionMessages.lastIndex
                        }
                        liveAssistantIndex.set(index)
                        activeAssistantIndex = index
                        val assistant = sessionMessages[index]
                        val next = assistant.copy(
                            id = streamId.ifBlank { assistant.id },
                            turnId = update.turnId.ifBlank { assistant.turnId },
                            parentMessageId = update.parentMessageId.ifBlank { assistant.parentMessageId },
                            phase = "assistant",
                            status = "streaming",
                            streamId = streamId.ifBlank { assistant.streamId }
                        )
                        if (next != assistant) sessionMessages = sessionMessages.toMutableList().also {
                            it[index] = next
                        }
                        checkpointSaver.schedule()
                    }

                    "assistant_reset" -> {
                        val index = if (update.streamId.isNotBlank()) {
                            sessionMessages.indexOfLast { message ->
                                message.role == "assistant" && message.streamId == update.streamId
                            }
                        } else {
                            liveAssistantIndex.get()
                        }
                        val current = sessionMessages.getOrNull(index)
                        if (current != null && current.role == "assistant") {
                            sessionMessages = sessionMessages.toMutableList().also { messages ->
                                messages.removeAt(index)
                            }
                            liveAssistantIndex.set(-1)
                            activeAssistantIndex = -1
                            checkpointSaver.schedule()
                        }
                    }

                    "working" -> {
                        // Working is a transport state. Keep it out of the assistant message body.
                    }

                    "tool_start", "tool_update" -> {
                        val event = update.toolEvents?.firstOrNull() ?: return@post
                        if (update.phase == "tool_start") {
                            val index = if (update.streamId.isNotBlank()) {
                                sessionMessages.indexOfLast { message ->
                                    message.role == "assistant" && message.streamId == update.streamId
                                }
                            } else {
                                liveAssistantIndex.get()
                            }
                            val current = sessionMessages.getOrNull(index)
                            if (current != null && current.role == "assistant") {
                                sessionMessages = sessionMessages.toMutableList().also { messages ->
                                    if (index == messages.lastIndex &&
                                        (current.content.isBlank() ||
                                            isScriptPluginAgentControlPreview(current.content)) &&
                                        current.diff.isBlank()
                                    ) {
                                        messages[index] = current.copy(
                                            content = "",
                                            status = "complete",
                                            phase = "assistant_tool_call",
                                            completedAt = System.currentTimeMillis()
                                        )
                                    } else {
                                        messages[index] = current.copy(
                                            status = "complete",
                                            completedAt = System.currentTimeMillis()
                                        )
                                    }
                                }
                            }
                            liveAssistantIndex.set(-1)
                        }
                        val existingToolIndex = sessionMessages.indexOfLast { message ->
                            message.role == "tool" &&
                                (message.toolEvents.any { it.id == update.toolEventId } ||
                                    (event.turnId.isNotBlank() &&
                                        message.turnId == event.turnId &&
                                        message.parentMessageId == event.parentAssistantMessageId))
                        }
                        val toolIndex = if (existingToolIndex >= 0) {
                            sessionMessages = sessionMessages.toMutableList().also { messages ->
                                val current = messages[existingToolIndex]
                                val nextEvents = current.toolEvents.toMutableList().apply {
                                    val eventIndex = indexOfFirst { it.id == event.id }
                                    if (eventIndex >= 0) set(eventIndex, event) else add(event)
                                }
                                val hasPending = nextEvents.any {
                                    it.status == "running" || it.status == "queued"
                                }
                                messages[existingToolIndex] = current.copy(
                                    turnId = event.turnId.ifBlank { current.turnId },
                                    parentMessageId = event.parentAssistantMessageId,
                                    phase = "tool",
                                    toolEvents = nextEvents,
                                    status = if (hasPending) {
                                        "streaming"
                                    } else {
                                        "complete"
                                    },
                                    completedAt = if (hasPending) 0L else nextEvents.maxOfOrNull {
                                        it.finishedAt
                                    } ?: event.finishedAt
                                )
                            }
                            existingToolIndex
                        } else {
                            sessionMessages = sessionMessages + ScriptPluginAgentChatMessage(
                                role = "tool",
                                content = "",
                                id = ScriptPluginAgentEventIds.toolGroup(
                                    event.turnId,
                                    event.parentAssistantMessageId
                                ),
                                turnId = event.turnId,
                                parentMessageId = event.parentAssistantMessageId,
                                phase = "tool",
                                toolEvents = listOf(event),
                                status = if (event.status == "running" || event.status == "queued") {
                                    "streaming"
                                } else {
                                    "complete"
                                },
                                completedAt = event.finishedAt,
                                streamId = update.streamId
                            )
                            sessionMessages.lastIndex
                        }
                        activeAssistantIndex = toolIndex
                        checkpointSaver.schedule(
                            force = event.status != "running" && event.status != "queued"
                        )
                    }

                    else -> {
                        if (update.reply.isNotBlank()) generationHasVisibleReply = true
                        val index = if (update.streamId.isNotBlank()) {
                            sessionMessages.indexOfLast { message ->
                                message.role == "assistant" && message.streamId == update.streamId
                            }
                        } else {
                            liveAssistantIndex.get()
                        }
                        if (index !in sessionMessages.indices) return@post
                        val current = sessionMessages[index]
                        val next = current.copy(
                            content = if (update.replyRevision) {
                                update.reply
                            } else {
                                mergeScriptPluginAgentReply(current.content, update.reply)
                            },
                            reasoning = if (update.reasoningRevision) {
                                update.reasoning
                            } else {
                                ScriptPluginAgentTextMerge.mergeReply(current.reasoning, update.reasoning)
                            },
                            status = "streaming"
                        )
                        if (next != current) sessionMessages = sessionMessages.toMutableList().also {
                            it[index] = next
                        }
                        checkpointSaver.schedule()
                    }
                    }
                }
            }
        }
        Handler(Looper.getMainLooper()).post {
            if (activeGenerationId != runId) return@post
            generating = false
            contextCompacting = false
            contextCompactionStartedAt = 0L
            generationStartedAt = 0L
            generationHasVisibleReply = false
            activeCancellation = null
            activeGenerationId = ""
            activeAssistantIndex = -1
            pendingToolApproval = null
            showToolApprovalDialog = false
            conversationSummary = requestSummary
            compactedMessageCount = requestCompactedCount
            nativeToolHistory = requestNativeToolHistory
            protocolTranscript = requestProtocolTranscript
            result.onSuccess { turn ->
                if (turn.protocolTranscript.isNotBlank()) {
                    protocolTranscript = turn.protocolTranscript
                }
                if (turn.nativeToolHistory.isNotBlank()) {
                    nativeToolHistory = turn.nativeToolHistory
                } else {
                    nativeToolHistory = ScriptPluginAgentToolResultStore.mergeNativeToolHistory(
                        context,
                        requestNativeToolHistory,
                        ScriptPluginAgentContext.modelMessagesForTurn(
                            sessionMessages.drop(requestCompactedCount),
                            runId
                        )
                    )
                }
                var finalAssistantIndex = liveAssistantIndex.get()
                val finalMessage = sessionMessages.getOrNull(finalAssistantIndex)
                if (finalAssistantIndex !in sessionMessages.indices ||
                    finalMessage?.role != "assistant" ||
                    finalAssistantIndex != sessionMessages.lastIndex
                ) {
                    sessionMessages = sessionMessages + ScriptPluginAgentChatMessage(
                        role = "assistant",
                        content = "",
                        turnId = runId,
                        parentMessageId = userMessageId,
                        phase = "assistant",
                        status = "streaming"
                    )
                    finalAssistantIndex = sessionMessages.lastIndex
                    liveAssistantIndex.set(finalAssistantIndex)
                }
                val previousDraft = sessionDraft
                val nextDraft = turn.draft?.let { value ->
                    ScriptPluginAgentValidator.normalize(
                        if (turn.targetPluginId.isNotBlank()) value.copy(pluginId = turn.targetPluginId) else value
                    )
                }
                val actualDiff = nextDraft?.let { ScriptPluginAgentDiff.between(previousDraft, it) }.orEmpty()
                val currentMessage = sessionMessages.getOrNull(finalAssistantIndex)
                val displayedToolEventIds = sessionMessages.asSequence()
                    .flatMap { message -> message.toolEvents.asSequence() }
                    .map { event -> event.id }
                    .toSet()
                val missingToolEvents = turn.toolEvents.filterNot { event ->
                    event.id in displayedToolEventIds
                }
                val completedMessage = (currentMessage ?: ScriptPluginAgentChatMessage("assistant", ""))
                    .copy(
                    content = mergeScriptPluginAgentReply(currentMessage?.content.orEmpty(), turn.reply),
                    progress = listOf(
                        compactProgress.takeIf { compactApplied }.orEmpty(),
                        turn.progress
                    ).fold(currentMessage?.progress.orEmpty()) {
                        current, next -> mergeScriptPluginAgentProgress(current, next)
                    },
                    diff = turn.diff.ifBlank { actualDiff },
                    toolEvents = (currentMessage?.toolEvents.orEmpty() + missingToolEvents)
                        .distinctBy { event -> event.id },
                    status = "complete",
                    completedAt = System.currentTimeMillis(),
                    phase = "assistant",
                    draftSnapshot = null,
                    clearsDraft = false
                )
                sessionMessages = sessionMessages.toMutableList().also {
                    if (finalAssistantIndex in it.indices) it[finalAssistantIndex] = completedMessage
                    else it += completedMessage
                }
                val awaitsFileOperation =
                    (turn.status.equals("workspace_ready", ignoreCase = true) && turn.workspaceChange != null) ||
                        turn.status.equals("delete", ignoreCase = true) ||
                        (turn.status.equals("ready", ignoreCase = true) && nextDraft != null)
                if (!awaitsFileOperation) resumeState = null
                if (turn.title.isNotBlank() && sessionMessages.count { it.role == "user" } <= 1) {
                    sessionTitle = turn.title.take(32)
                }
                when {
                    turn.status.equals("workspace_ready", ignoreCase = true) && turn.workspaceChange != null -> {
                        prepareWorkspaceChange(
                            finalAssistantIndex,
                            turn.workspaceChange,
                            workspaceWriteApprovalMode == ScriptPluginAgentSettings.WRITE_APPROVAL_ASK
                        )
                    }
                    turn.status.equals("delete", ignoreCase = true) -> {
                        preparePluginDelete(
                            finalAssistantIndex,
                            turn.targetPluginId,
                            workspaceWriteApprovalMode == ScriptPluginAgentSettings.WRITE_APPROVAL_ASK
                        )
                    }
                    turn.status.equals("ready", ignoreCase = true) && nextDraft != null -> {
                        val modifyingExisting = turn.targetPluginId.isNotBlank() ||
                            sessionDraft?.pluginId.equals(nextDraft.pluginId, ignoreCase = true)
                        prepareAgentDraft(
                            finalAssistantIndex,
                            nextDraft,
                            modifyingExisting,
                            workspaceWriteApprovalMode == ScriptPluginAgentSettings.WRITE_APPROVAL_ASK
                        )
                    }
                    else -> {
                        if (turn.targetPluginId.isNotBlank()) targetPluginId = turn.targetPluginId
                        saveCurrentSession()
                    }
                }
            }.onFailure { error ->
                var failureIndex = liveAssistantIndex.get()
                val failureMessage = sessionMessages.getOrNull(failureIndex)
                if (failureIndex !in sessionMessages.indices ||
                    failureMessage?.role != "assistant" ||
                    failureIndex != sessionMessages.lastIndex
                ) {
                    sessionMessages = sessionMessages + ScriptPluginAgentChatMessage(
                        role = "assistant",
                        content = "",
                        turnId = runId,
                        parentMessageId = userMessageId,
                        phase = "assistant",
                        status = "error"
                    )
                    failureIndex = sessionMessages.lastIndex
                }
                val currentMessage = sessionMessages.getOrNull(failureIndex)
                if (currentMessage != null) {
                    sessionMessages = sessionMessages.toMutableList().also { messages ->
                        messages[failureIndex] = currentMessage.copy(
                            status = if (cancellation.isCancellation(error)) "interrupted" else "error",
                            completedAt = System.currentTimeMillis(),
                            progress = mergeScriptPluginAgentProgress(
                                currentMessage.progress,
                                if (cancellation.isCancellation(error)) "已中断" else "请求失败"
                            )
                        )
                    }
                }
                nativeToolHistory = ScriptPluginAgentToolResultStore.mergeNativeToolHistory(
                    context,
                    requestNativeToolHistory,
                    ScriptPluginAgentContext.modelMessagesForTurn(
                        sessionMessages.drop(requestCompactedCount),
                        runId
                    )
                )
                saveCurrentSession()
                if (!cancellation.isCancellation(error)) {
                    Toast.makeText(context, error.message ?: "请求失败", Toast.LENGTH_LONG).show()
                }
            }
        }
    }, "Hchat-Script-Agent-Chat").start()
    return true
}

fun queueMessage() {
    if (!generating || applyingFileOperation) return
    val message = messageInput.trim()
    if (message.isBlank() && pendingAttachments.isEmpty()) return
    pendingMessages = pendingMessages + ScriptPluginAgentPendingMessage(
        id = nextPendingMessageId++,
        content = message,
        attachments = pendingAttachments,
        quotedMessage = pendingQuotedMessage
    )
    pendingMessagesExpanded = true
    messageInput = ""
    pendingAttachments = emptyList()
    pendingQuotedMessage = null
    Toast.makeText(context, "已加入待发送队列", Toast.LENGTH_SHORT).show()
}

fun editPendingMessage(id: Long) {
    val pending = pendingMessages.firstOrNull { it.id == id } ?: return
    pendingMessages = pendingMessages.filterNot { it.id == id }
    messageInput = pending.content
    pendingAttachments = pending.attachments
    pendingQuotedMessage = pending.quotedMessage
}

fun sendPendingMessageNow(id: Long) {
    val pending = pendingMessages.firstOrNull { it.id == id } ?: return
    pendingMessages = listOf(pending) + pendingMessages.filterNot { it.id == id }
    if (generating) cancelGeneration()
}

fun compactContext() {
    if (generating || contextCompacting || applyingFileOperation) return
    if (showPendingConfirmation()) return
    val start = compactedMessageCount.coerceIn(0, sessionMessages.size)
    val messagesToCompact = sessionMessages.drop(start)
    if (messagesToCompact.isEmpty()) {
        Toast.makeText(context, "没有需要压缩的新上下文", Toast.LENGTH_SHORT).show()
        return
    }
    val config = currentConfig()
    val summarySnapshot = conversationSummary
    val protocolTranscriptSnapshot = protocolTranscript
    val draftSnapshot = sessionDraft
    val targetSnapshot = targetPluginId
    val compactedSize = sessionMessages.size
    val runId = "compact:${java.util.UUID.randomUUID()}"
    val cancellation = ScriptPluginAgentCancellation()
    contextCompacting = true
    contextCompactionStartedAt = System.currentTimeMillis()
    activeGenerationId = runId
    activeAssistantIndex = -1
    activeCancellation = cancellation
    Toast.makeText(context, "正在压缩上下文", Toast.LENGTH_SHORT).show()
    Thread({
        val nativeHistorySnapshot = ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(
            context,
            messagesToCompact
        )
        val estimatedTokensBefore = ScriptPluginAgentContext.estimateTokens(
            summarySnapshot,
            messagesToCompact,
            draftSnapshot,
            nativeHistorySnapshot,
            protocolTranscriptSnapshot
        )
        val result = compact(
            config = config,
            previousSummary = summarySnapshot,
            messages = messagesToCompact,
            currentDraft = draftSnapshot,
            targetPluginId = targetSnapshot,
            cancellation = cancellation,
            protocolTranscript = protocolTranscriptSnapshot
        )
        Handler(Looper.getMainLooper()).post {
            if (activeGenerationId != runId) return@post
            contextCompacting = false
            contextCompactionStartedAt = 0L
            activeGenerationId = ""
            activeAssistantIndex = -1
            activeCancellation = null
            result.onSuccess { summary ->
                val estimatedTokensAfter = ScriptPluginAgentContext.estimateTokens(
                    summary,
                    emptyList(),
                    draftSnapshot,
                    ""
                )
                if (estimatedTokensAfter < estimatedTokensBefore) {
                    conversationSummary = summary
                    nativeToolHistory = ""
                    protocolTranscript = ""
                    compactedMessageCount = compactedSize.coerceAtMost(sessionMessages.size)
                    saveCurrentSession()
                    Toast.makeText(
                        context,
                        "上下文已压缩：估算 $estimatedTokensBefore → $estimatedTokensAfter Token",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        "压缩结果未减少上下文，已保留原上下文",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.onFailure {
                Toast.makeText(context, it.message ?: "上下文压缩失败", Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Script-Agent-Compact").start()
}

fun saveConfig() {
    val threshold = compactTokenThreshold.toIntOrNull()
    if (threshold == null || threshold !in 2_000..1_000_000) {
        Toast.makeText(context, "自动压缩阈值需为 2000 到 1000000", Toast.LENGTH_SHORT).show()
        return
    }
    val config = currentConfig()
    if (config.apiBaseUrl.isBlank() || config.model.isBlank()) {
        Toast.makeText(context, "API 地址和模型不能为空", Toast.LENGTH_SHORT).show()
        return
    }
    endpointError(config).takeIf { it.isNotBlank() }?.let { error ->
        Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
        return
    }
    if (config.mcpServers.any { it.enabled && it.endpoint.isBlank() }) {
        Toast.makeText(context, "已启用 MCP 的 Endpoint 不能为空", Toast.LENGTH_SHORT).show()
        return
    }
    ScriptPluginAgentSettings.save(context, config)
    apiBase = config.apiBaseUrl
    model = config.model
    reasoningEffort = config.reasoningEffort
    val activeProfile = ScriptPluginAgentSettings.loadActiveProfile(context)
    activeProfileId = activeProfile.id
    activeProfileName = activeProfile.name
    profileVersion++
    showConfig = false
    Toast.makeText(context, "Agent 配置已保存", Toast.LENGTH_SHORT).show()
}

fun refreshCodexProfiles() {
    codexProfiles = CodexSettings.profiles(context)
    codexProfile = CodexSettings.active(context)
}

fun saveCodexConfig() {
    if (codexProfile.baseUrl.isBlank() || codexProfile.model.isBlank()) {
        Toast.makeText(context, "codex 的 API 地址和模型不能为空", Toast.LENGTH_SHORT).show()
        return
    }
    CodexSettings.save(context, codexProfile)
    refreshCodexProfiles()
    Toast.makeText(context, "codex 配置已保存", Toast.LENGTH_SHORT).show()
}

fun selectCodexProfile(id: String) {
    CodexSettings.setActive(context, id)
    refreshCodexProfiles()
}

fun createCodexProfile(name: String) {
    CodexSettings.createProfile(context, name)
    refreshCodexProfiles()
}

fun renameCodexProfile(name: String) {
    CodexSettings.renameProfile(context, codexProfile.id, name)
    refreshCodexProfiles()
}

fun deleteCodexProfile() {
    CodexSettings.deleteProfile(context, codexProfile.id)
    refreshCodexProfiles()
}

fun testCodexConnection() {
    if (testingCodexConnection) return
    val profile = codexProfile
    if (profile.baseUrl.isBlank() || profile.apiKey.isBlank()) {
        Toast.makeText(context, "请先填写 API 地址和模型密钥", Toast.LENGTH_SHORT).show()
        return
    }
    testingCodexConnection = true
    Toast.makeText(context, "正在测试连接", Toast.LENGTH_SHORT).show()
    Thread({
        val result = CodexSettings.testConnection(profile.baseUrl, profile.apiKey)
        Handler(Looper.getMainLooper()).post {
            testingCodexConnection = false
            result.onSuccess {
                Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, CodexSettings.friendlyError(it), Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Codex-Test").start()
}

fun selectProfile(profile: ScriptPluginAgentProfile) {
    if (profile.id == activeProfileId) return
    val appliesToNextRequest = generating
    ScriptPluginAgentSettings.save(context, currentConfig())
    ScriptPluginAgentSettings.setActiveProfile(context, profile.id)
    applyProfile(ScriptPluginAgentSettings.loadActiveProfile(context))
    profileVersion++
    Toast.makeText(
        context,
        if (appliesToNextRequest) "已切换配置，将用于下一次请求" else "已切换配置",
        Toast.LENGTH_SHORT
    ).show()
}

fun setWebSearchEnabled(enabled: Boolean) {
    val nextConfig = currentConfig().copy(webSearchEnabled = enabled)
    webSearchEnabled = enabled
    ScriptPluginAgentSettings.save(context, nextConfig)
    profileVersion++
}

fun setMcpServerEnabled(id: String, enabled: Boolean) {
    val nextServers = mcpServers.map { server ->
        if (server.id == id) server.copy(enabled = enabled) else server
    }
    mcpServers = nextServers
    ScriptPluginAgentSettings.save(context, currentConfig().copy(mcpServers = nextServers))
    profileVersion++
}

fun setWorkspaceWriteApprovalMode(mode: String) {
    workspaceWriteApprovalMode = mode
    ScriptPluginAgentSettings.save(
        context,
        currentConfig().copy(workspaceWriteApprovalMode = mode)
    )
    profileVersion++
}

fun setPromptCacheMode(mode: String) {
    promptCacheMode = mode
    ScriptPluginAgentSettings.save(
        context,
        currentConfig().copy(promptCacheMode = mode)
    )
    profileVersion++
}

fun setReasoningEffort(effort: String) {
    val selected = ScriptPluginAgentReasoning.effectiveEffort(endpointMode, model, effort)
    ScriptPluginAgentSettings.save(context, currentConfig().copy(reasoningEffort = selected))
    reasoningEffort = selected
    profileVersion++
    Toast.makeText(context, "推理强度已保存，将用于下一次请求", Toast.LENGTH_SHORT).show()
}

fun createProfile(name: String) {
    runCatching {
        ScriptPluginAgentSettings.save(context, currentConfig())
        val created = ScriptPluginAgentSettings.createProfile(context, name)
        applyProfile(created)
        profileVersion++
    }.onFailure {
        Toast.makeText(context, it.message ?: "新建配置失败", Toast.LENGTH_SHORT).show()
    }
}

fun renameProfile(name: String) {
    runCatching {
        val renamed = ScriptPluginAgentSettings.renameProfile(context, activeProfileId, name)
        activeProfileName = renamed.name
        profileVersion++
    }.onFailure {
        Toast.makeText(context, it.message ?: "重命名失败", Toast.LENGTH_SHORT).show()
    }
}

fun deleteActiveProfile() {
    runCatching {
        ScriptPluginAgentSettings.save(context, currentConfig())
        val next = ScriptPluginAgentSettings.deleteProfile(context, activeProfileId)
        applyProfile(next)
        profileVersion++
    }.onFailure {
        Toast.makeText(context, it.message ?: "删除配置失败", Toast.LENGTH_SHORT).show()
    }
}

fun testAgentConnection() {
    if (testingConnection) return
    val config = currentConfig()
    if (config.apiBaseUrl.isBlank() || config.model.isBlank()) {
        Toast.makeText(context, "请先填写 API 地址和模型", Toast.LENGTH_SHORT).show()
        return
    }
    endpointError(config).takeIf { it.isNotBlank() }?.let { error ->
        Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
        return
    }
    testingConnection = true
    Toast.makeText(context, "正在测试连接", Toast.LENGTH_SHORT).show()
    Thread({
        val result = testConnection(config)
        Handler(Looper.getMainLooper()).post {
            testingConnection = false
            result.onSuccess {
                Toast.makeText(context, "连接成功", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, it.message ?: "连接失败", Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Script-Agent-Test").start()
}

fun draftForMessages(messages: List<ScriptPluginAgentChatMessage>): ScriptPluginAgentDraft? {
    return messages.asReversed()
        .firstOrNull { it.draftSnapshot != null || it.clearsDraft }
        ?.draftSnapshot
}

fun rebuildNativeHistory(messages: List<ScriptPluginAgentChatMessage>): String {
    return ScriptPluginAgentToolResultStore.rebuildNativeToolHistory(context, messages)
}

fun deleteToolResults(messages: List<ScriptPluginAgentChatMessage>) {
    messages.asSequence()
        .flatMap { it.toolEvents.asSequence() }
        .map { it.resultHandle }
        .filter { it.isNotBlank() }
        .distinct()
        .forEach { ScriptPluginAgentToolResultStore.deleteHandle(context, it) }
}

fun prepareMessageHistoryChange(
    retainedMessages: List<ScriptPluginAgentChatMessage>,
    removedMessages: List<ScriptPluginAgentChatMessage>,
    actionName: String,
    onReady: (String) -> Boolean
) {
    val mutationState = renderedSessionState
    val sourceMessages = mutationState.messages.value
    mutationState.applyingFileOperation.value = true
    Thread({
        val historyResult = runCatching { rebuildNativeHistory(retainedMessages) }
        Handler(Looper.getMainLooper()).post {
            if (mutationState.messages.value !== sourceMessages) {
                mutationState.applyingFileOperation.value = false
                Toast.makeText(context, "会话内容已变化，请重试", Toast.LENGTH_SHORT).show()
                return@post
            }
            historyResult.fold(
                onSuccess = { restoredHistory ->
                    mutationState.applyingFileOperation.value = false
                    val applied = runCatching { onReady(restoredHistory) }
                        .onFailure { error ->
                            h.Hchat.utils.HLog.e(
                                "[Hchat:ScriptAgent] ${actionName}失败",
                                error
                            )
                            Toast.makeText(context, "${actionName}失败，请重试", Toast.LENGTH_SHORT).show()
                        }
                        .getOrDefault(false)
                    if (applied) {
                        val snapshot = mutationState.snapshot()
                        val sessionId = mutationState.id
                        Thread({
                            val saveResult = runCatching {
                                if (ScriptPluginAgentSessionStore.hasConversation(snapshot.messages)) {
                                    ScriptPluginAgentSessionStore.revive(sessionId)
                                    ScriptPluginAgentSessionStore.save(context, snapshot)
                                } else {
                                    ScriptPluginAgentSessionStore.delete(context, sessionId)
                                }
                            }
                            saveResult.onSuccess {
                                runCatching {
                                    if (removedMessages.isNotEmpty()) deleteToolResults(removedMessages)
                                }.onFailure { error ->
                                    h.Hchat.utils.HLog.e(
                                        "[Hchat:ScriptAgent] ${actionName}清理工具结果失败",
                                        error
                                    )
                                }
                            }.onFailure { error ->
                                h.Hchat.utils.HLog.e(
                                    "[Hchat:ScriptAgent] ${actionName}保存会话失败",
                                    error
                                )
                                Handler(Looper.getMainLooper()).post {
                                    Toast.makeText(
                                        context,
                                        "${actionName}已完成，但会话保存失败",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }, "Hchat-Agent-History-Save").start()
                    }
                },
                onFailure = { error ->
                    mutationState.applyingFileOperation.value = false
                    h.Hchat.utils.HLog.e("[Hchat:ScriptAgent] ${actionName}重建历史失败", error)
                    Toast.makeText(context, "${actionName}失败，请重试", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }, "Hchat-Agent-History-Change").start()
}

fun removeMessageTree(index: Int): Pair<List<ScriptPluginAgentChatMessage>, List<ScriptPluginAgentChatMessage>> {
    val root = sessionMessages[index]
    val removedIds = linkedSetOf(root.id)
    var changed: Boolean
    do {
        changed = false
        sessionMessages.forEach { message ->
            if (message.id !in removedIds && message.parentMessageId in removedIds) {
                removedIds += message.id
                changed = true
            }
        }
    } while (changed)
    return sessionMessages.partition { it.id !in removedIds }
}

fun createMessageBranch(index: Int) {
    if (generating || contextCompacting || applyingFileOperation || hasPendingConfirmation() ||
        index !in sessionMessages.indices
    ) return
    val sourceMessages = sessionMessages.take(index + 1)
    val sourceSessionId = activeSessionId
    val sourceTitle = sessionTitle
    val sourceTargetPluginId = targetPluginId
    val branchId = java.util.UUID.randomUUID().toString().replace("-", "")
    applyingFileOperation = true
    Thread({
        val result = runCatching {
            val branchMessages = ScriptPluginAgentToolResultStore.copySessionResults(
                context,
                sourceSessionId,
                branchId,
                sourceMessages
            )
            val branchDraft = draftForMessages(branchMessages)
            val now = System.currentTimeMillis()
            ScriptPluginAgentSession(
                id = branchId,
                title = (sourceTitle.ifBlank { "新对话" } + " 分支").take(32),
                createdAt = now,
                updatedAt = now,
                messages = branchMessages,
                draft = branchDraft,
                targetPluginId = branchDraft?.pluginId?.ifBlank { sourceTargetPluginId }
                    ?: sourceTargetPluginId,
                conversationSummary = "",
                nativeToolHistory = rebuildNativeHistory(branchMessages),
                protocolTranscript = "",
                compactedMessageCount = 0
            ).also { branch -> ScriptPluginAgentSessionStore.save(context, branch) }
        }
        Handler(Looper.getMainLooper()).post {
            applyingFileOperation = false
            result.onSuccess { branch ->
                openSession(branch)
                Toast.makeText(context, "已从此处创建分支", Toast.LENGTH_SHORT).show()
                historyVersion++
            }.onFailure { error ->
                h.Hchat.utils.HLog.e("[Hchat:ScriptAgent] 创建会话分支失败", error)
                Toast.makeText(context, error.message ?: "创建分支失败", Toast.LENGTH_LONG).show()
            }
        }
    }, "Hchat-Agent-Create-Branch").start()
}

fun editAndResendMessage(index: Int) {
    if (generating || contextCompacting || applyingFileOperation || hasPendingConfirmation() ||
        index !in sessionMessages.indices
    ) return
    val selected = sessionMessages[index]
    if (selected.role != "user") return
    val sourceMessages = sessionMessages
    val retainedMessages = sourceMessages.take(index)
    val removedMessages = sourceMessages.drop(index)
    val restoredDraft = draftForMessages(retainedMessages)
    val previousResumeState = resumeState
    prepareMessageHistoryChange(
        retainedMessages = retainedMessages,
        removedMessages = removedMessages,
        actionName = "编辑重发"
    ) { restoredHistory ->
        sessionMessages = retainedMessages
        sessionDraft = restoredDraft
        conversationSummary = ""
        nativeToolHistory = restoredHistory
        protocolTranscript = ""
        discardResumeWorkspace(previousResumeState)
        resumeState = null
        compactedMessageCount = 0
        messageInput = selected.content
        pendingAttachments = selected.attachments
        pendingQuotedMessage = selected.quotedMessage
        if (retainedMessages.isEmpty()) historyVersion++
        Toast.makeText(context, "已覆盖后续记录并填入原消息", Toast.LENGTH_SHORT).show()
        true
    }
}

fun quoteAgentMessage(index: Int) {
    val selected = sessionMessages.getOrNull(index) ?: return
    val quotedContent = selected.content.trim()
    if (quotedContent.isBlank()) {
        Toast.makeText(context, "当前消息没有可引用内容", Toast.LENGTH_SHORT).show()
        return
    }
    pendingQuotedMessage = ScriptPluginAgentQuotedMessage(
        role = selected.role,
        content = quotedContent.take(24_000),
        createdAt = selected.createdAt
    )
}

fun regenerateAssistantMessage(index: Int) {
    if (generating || contextCompacting || applyingFileOperation || hasPendingConfirmation() ||
        index !in sessionMessages.indices
    ) return
    val selected = sessionMessages[index]
    val sourceIndex = (index - 1 downTo 0).firstOrNull { sessionMessages[it].role == "user" } ?: return
    val source = sessionMessages[sourceIndex]
    if (selected.role != "assistant") return
    val config = currentConfig()
    if (config.apiBaseUrl.isBlank() || config.model.isBlank()) {
        showConfig = true
        Toast.makeText(context, "请先完成 Agent 配置", Toast.LENGTH_SHORT).show()
        return
    }
    endpointError(config).takeIf { it.isNotBlank() }?.let { error ->
        showConfig = true
        Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
        return
    }
    if (config.mcpServers.any { it.enabled && it.endpoint.isBlank() }) {
        showConfig = true
        Toast.makeText(context, "请填写已启用 MCP 的 Endpoint", Toast.LENGTH_SHORT).show()
        return
    }
    val sourceMessages = sessionMessages
    val retainedMessages = sourceMessages.take(sourceIndex)
    val removedMessages = sourceMessages.drop(sourceIndex)
    val restoredDraft = draftForMessages(retainedMessages)
    val previousResumeState = resumeState
    prepareMessageHistoryChange(
        retainedMessages = retainedMessages,
        removedMessages = removedMessages,
        actionName = "重新生成"
    ) { restoredHistory ->
        sessionMessages = retainedMessages
        sessionDraft = restoredDraft
        targetPluginId = restoredDraft?.pluginId.orEmpty()
        conversationSummary = ""
        nativeToolHistory = restoredHistory
        protocolTranscript = ""
        discardResumeWorkspace(previousResumeState)
        resumeState = null
        compactedMessageCount = 0
        val started = sendMessage(
            content = source.content,
            attachments = source.attachments,
            quotedMessage = source.quotedMessage,
            consumeComposer = false
        )
        if (started) Toast.makeText(context, "正在重新生成", Toast.LENGTH_SHORT).show()
        started
    }
}

fun continueInterruptedTask(index: Int) {
    if (generating || contextCompacting || applyingFileOperation || index !in sessionMessages.indices) return
    val selected = sessionMessages[index]
    val turnInterrupted = selected.status == "interrupted" || selected.status == "error" ||
        sessionMessages.any { message ->
            message.turnId == selected.turnId && (
                message.status == "interrupted" || message.status == "error" ||
                    message.toolEvents.any { it.status == "interrupted" }
            )
        }
    if (!turnInterrupted) return
    val sourceIndex = (index downTo 0).firstOrNull { candidate ->
        val message = sessionMessages[candidate]
        message.role == "user" && (
            selected.turnId.isBlank() || message.turnId == selected.turnId
        )
    } ?: return
    val source = sessionMessages[sourceIndex]
    val savedCheckpoint = resumeState?.takeIf { it.turnId == selected.turnId }
    val hasLaterTurnMessages = sessionMessages.drop(index + 1).any {
        it.turnId == selected.turnId
    }
    if (savedCheckpoint == null && hasLaterTurnMessages) {
        Toast.makeText(context, "该中断记录已经继续处理", Toast.LENGTH_SHORT).show()
        return
    }
    val checkpoint = savedCheckpoint
        ?: ScriptPluginAgentResumeState(
            turnId = selected.turnId,
            sourceUserMessageId = source.id,
            startedAt = source.createdAt,
            updatedAt = System.currentTimeMillis()
        )
    val started = sendMessage(
        content = source.content,
        attachments = emptyList(),
        quotedMessage = null,
        consumeComposer = false,
        resumeFrom = checkpoint
    )
    if (started) Toast.makeText(context, "正在从已保存进度继续", Toast.LENGTH_SHORT).show()
}

fun rollbackToMessage(messageId: String) {
    val index = sessionMessages.indexOfFirst { it.id == messageId }
    if (generating || contextCompacting || applyingFileOperation || hasPendingConfirmation() ||
        index < 0
    ) return
    val sourceMessages = sessionMessages
    val retainedMessages = sourceMessages.take(index + 1)
    val removedMessages = sourceMessages.drop(index + 1)
    val restoredDraft = draftForMessages(retainedMessages)
    val rollbackResumeState = resumeState
    prepareMessageHistoryChange(
        retainedMessages = retainedMessages,
        removedMessages = removedMessages,
        actionName = "回滚会话"
    ) { restoredHistory ->
        sessionMessages = retainedMessages
        sessionDraft = restoredDraft
        conversationSummary = ""
        nativeToolHistory = restoredHistory
        protocolTranscript = ""
        discardResumeWorkspace(rollbackResumeState)
        resumeState = null
        compactedMessageCount = 0
        Toast.makeText(context, "已回滚到所选消息", Toast.LENGTH_SHORT).show()
        true
    }
}

fun deleteAgentMessage(index: Int) {
    if (generating || contextCompacting || applyingFileOperation || hasPendingConfirmation() ||
        index !in sessionMessages.indices
    ) return
    val hadLaterMessages = index < sessionMessages.lastIndex
    val (remainingMessages, removedMessages) = removeMessageTree(index)
    val restoredDraft = draftForMessages(remainingMessages)
    val nextDraft = if (restoredDraft != null || !hadLaterMessages) restoredDraft else sessionDraft
    val previousResumeState = resumeState
    prepareMessageHistoryChange(
        retainedMessages = remainingMessages,
        removedMessages = removedMessages,
        actionName = "删除消息"
    ) { restoredHistory ->
        sessionMessages = remainingMessages
        sessionDraft = nextDraft
        conversationSummary = ""
        nativeToolHistory = restoredHistory
        protocolTranscript = ""
        discardResumeWorkspace(previousResumeState)
        resumeState = null
        compactedMessageCount = 0
        if (remainingMessages.isEmpty()) {
            historyVersion++
        }
        Toast.makeText(context, "消息已删除", Toast.LENGTH_SHORT).show()
        true
    }
}

fun currentSessionSnapshot(updatedAt: Long = System.currentTimeMillis()): ScriptPluginAgentSession {
    return renderedSessionState.snapshot(updatedAt)
}

fun persistSession(session: ScriptPluginAgentSession) {
    ScriptPluginAgentSessionStore.save(context, session)
    ScriptPluginAgentRuntime.updateMetadata(session)
    if (session.id == activeSessionId) {
        sessionTitle = session.title
        sessionPinned = session.pinned
        sessionLocked = session.locked
        sessionSortOrder = session.sortOrder
    }
    historyVersion++
}

fun renameSession(session: ScriptPluginAgentSession, title: String) {
    val cleanTitle = title.replace(Regex("\\s+"), " ").trim().take(32)
    if (cleanTitle.isBlank()) return
    val source = if (session.id == activeSessionId) {
        currentSessionSnapshot(session.updatedAt)
    } else {
        session
    }
    persistSession(source.copy(title = cleanTitle))
}

fun setSessionPinned(session: ScriptPluginAgentSession, pinned: Boolean) {
    val source = if (session.id == activeSessionId) {
        currentSessionSnapshot(session.updatedAt)
    } else {
        session
    }
    val nextOrder = if (pinned) {
        (ScriptPluginAgentSessionStore.list(context).maxOfOrNull { it.sortOrder } ?: source.sortOrder) + 1L
    } else {
        source.sortOrder
    }
    persistSession(source.copy(pinned = pinned, sortOrder = nextOrder))
}

fun setSessionLocked(session: ScriptPluginAgentSession, locked: Boolean) {
    val source = if (session.id == activeSessionId) {
        currentSessionSnapshot(session.updatedAt)
    } else {
        session
    }
    persistSession(source.copy(locked = locked))
}

fun persistSessionOrder(ordered: List<ScriptPluginAgentSession>) {
    val topOrder = (ordered.maxOfOrNull { it.sortOrder } ?: System.currentTimeMillis()) + ordered.size + 1L
    val reordered = ordered.mapIndexed { index, item -> item.copy(sortOrder = topOrder - index) }
    reordered.firstOrNull { it.id == activeSessionId }?.let { sessionSortOrder = it.sortOrder }
    Thread({
        runCatching {
            reordered.forEach { ScriptPluginAgentSessionStore.save(context, it) }
        }.onSuccess {
            Handler(Looper.getMainLooper()).post { historyVersion++ }
        }.onFailure { error ->
            h.Hchat.utils.HLog.e("[Hchat:ScriptAgent] 保存历史会话排序失败", error)
        }
    }, "Hchat-Agent-Session-Order").start()
}

fun deleteSession(session: ScriptPluginAgentSession) {
    if (session.locked) {
        Toast.makeText(context, "请先解锁该对话", Toast.LENGTH_SHORT).show()
        return
    }
    if (ScriptPluginAgentRuntime.isBusy(session.id)) {
        Toast.makeText(context, "该对话正在运行或有待确认操作，请先处理后再删除", Toast.LENGTH_SHORT).show()
        return
    }
    discardResumeWorkspace(
        if (session.id == activeSessionId) resumeState else session.resumeState
    )
    ScriptPluginAgentSessionStore.delete(context, session.id)
    ScriptPluginAgentRuntime.remove(session.id)
    historyVersion++
    if (session.id == activeSessionId) {
        val next = ScriptPluginAgentSessionStore.list(context).firstOrNull()
        if (next == null) newSession(saveCurrent = false) else openSession(next, saveCurrent = false)
    }
}

fun prepareForExit() {
    if (!exitPrepared.compareAndSet(false, true)) return
    val hasConversation = ScriptPluginAgentSessionStore.hasConversation(sessionMessages)
    saveCurrentSession()
    if (hasConversation) ScriptPluginAgentRuntime.resumeOnNextEntry(activeSessionId)
}

fun exitPage() {
    prepareForExit()
    onBack()
}

val latestExitHandler = rememberUpdatedState(newValue = {
    if (showSkills) {
        skillBackHandler?.invoke() ?: run { showSkills = false }
    } else {
        exitPage()
    }
})
val latestPrepareForExit = rememberUpdatedState(newValue = { prepareForExit() })
DisposableEffect(onExitHandlerChanged) {
    val handler = { latestExitHandler.value.invoke() }
    onExitHandlerChanged(handler)
    onDispose {
        onExitHandlerChanged(null)
        latestPrepareForExit.value.invoke()
    }
}

LaunchedEffect(
    generating,
    applyingFileOperation,
    pendingWrite,
    pendingDelete,
    pendingWorkspaceChange,
    showConfig,
    showModelPicker,
    showQuickProfilePicker,
    showQuickOptions,
    showSkills,
    pendingMessages
) {
    if (
        !generating &&
        !applyingFileOperation &&
        pendingWrite == null &&
        pendingDelete == null &&
        pendingWorkspaceChange == null &&
        !showConfig &&
        !showModelPicker &&
        !showQuickProfilePicker &&
        !showQuickOptions &&
        !showSkills &&
        pendingMessages.isNotEmpty()
    ) {
        delay(250L)
        val next = pendingMessages.firstOrNull() ?: return@LaunchedEffect
        if (
            sendMessage(
                content = next.content,
                attachments = next.attachments,
                quotedMessage = next.quotedMessage,
                consumeComposer = false
            )
        ) {
            pendingMessages = pendingMessages.filterNot { it.id == next.id }
        }
    }
}

if (showToolApprovalDialog) {
    pendingToolApproval?.let { approval ->
        var alwaysAllow by remember(approval.confirmation.eventId) { mutableStateOf(false) }
        WindowDialog(
            show = true,
            title = approval.confirmation.toolName,
            onDismissRequest = { showToolApprovalDialog = false },
            content = {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = "Agent 正在修改插件 ${approval.confirmation.pluginId}，确认后继续执行。",
                            color = MiuixTheme.colorScheme.onSurface,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "代码差异",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        ScriptPluginAgentDiffCodeBlock(
                            approval.confirmation.diff.ifBlank { "无代码变化" }
                        )
                    }
                    ScriptPluginAgentAlwaysAllowRow(
                        checked = alwaysAllow,
                        summary = "确认后，本轮后续写入和最终提交不再询问",
                        onCheckedChange = { alwaysAllow = it }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TextButton(
                            text = "取消修改",
                            onClick = {
                                showToolApprovalDialog = false
                                pendingToolApproval = null
                                approval.resolve(ScriptPluginAgentWorkspaceWriteDecision.CANCEL)
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                        TextButton(
                            text = "确认并继续",
                            onClick = {
                                if (alwaysAllow) {
                                    setWorkspaceWriteApprovalMode(
                                        ScriptPluginAgentSettings.WRITE_APPROVAL_ALWAYS_ALLOW
                                    )
                                }
                                showToolApprovalDialog = false
                                pendingToolApproval = null
                                approval.resolve(
                                    if (alwaysAllow) {
                                        ScriptPluginAgentWorkspaceWriteDecision.ALWAYS_ALLOW
                                    } else {
                                        ScriptPluginAgentWorkspaceWriteDecision.APPROVE_ONCE
                                    }
                                )
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColorsPrimary()
                        )
                    }
                }
            }
        )
    }
}
if (showPendingWorkspaceDialog) pendingWorkspaceChange?.let { pending ->
    var alwaysAllow by remember(pending.change.stagingPath) { mutableStateOf(false) }
    fun dismissWorkspaceChange() {
        showPendingWorkspaceDialog = false
        pendingWorkspaceChange = null
        resumeState = null
        Thread({
            ScriptPluginAgentWorkspaceTools.discard(context, pending.change)
        }, "Hchat-Script-Agent-Workspace-Discard").start()
        recordFileOperation(pending.messageIndex, "已取消插件工作区变更")
    }
    WindowDialog(
        show = true,
        title = when {
            pending.change.deletePlugin -> "删除插件"
            pending.isNewPlugin -> "创建插件"
            pending.hasDeletedPaths -> "确认删除路径"
            pending.risky -> "确认高风险修改"
            else -> "确认修改"
        },
        onDismissRequest = { showPendingWorkspaceDialog = false },
        content = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = buildString {
                            when {
                                pending.change.deletePlugin -> append(
                                    "Agent 将删除插件“${pending.change.pluginName}”（${pending.change.pluginId}）。"
                                )
                                pending.isNewPlugin -> append(
                                    "Agent 将创建插件“${pending.change.pluginName}”（${pending.change.pluginId}）。"
                                )
                                else -> append("Agent 将更新插件 ${pending.change.pluginId}。")
                            }
                            if (!pending.change.deletePlugin) append("提交后插件保持禁用。")
                            if (pending.applyError.isNotBlank()) {
                                append("\n\n上次提交失败：").append(pending.applyError)
                                append("\n暂存修改仍在，可直接重试；若目标代码文件已被其它操作修改，请取消后让 Agent 重新读取。")
                            }
                            val summaries = buildList {
                                if (pending.change.createdPaths.isNotEmpty()) {
                                    add("新增 ${pending.change.createdPaths.size} 项")
                                }
                                if (pending.change.modifiedPaths.isNotEmpty()) {
                                    add("修改 ${pending.change.modifiedPaths.size} 项")
                                }
                                if (pending.change.deletedPaths.isNotEmpty()) {
                                    add("删除 ${pending.change.deletedPaths.size} 项")
                                }
                            }
                            if (summaries.isNotEmpty()) {
                                append("\n\n").append(summaries.joinToString("，"))
                            }
                            val changedPaths = (
                                pending.change.createdPaths +
                                    pending.change.modifiedPaths +
                                    pending.change.deletedPaths
                                ).distinct().take(6)
                            if (changedPaths.isNotEmpty()) {
                                append("\n").append(changedPaths.joinToString("\n") { "- $it" })
                            }
                            if (pending.risky) {
                                append("\n\n静态检查发现高风险代码：")
                                append(
                                    pending.change.warnings.filter { it.risky }
                                        .joinToString("；") { it.message }
                                )
                            }
                        },
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "代码差异",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    ScriptPluginAgentDiffCodeBlock(pending.change.diff.ifBlank { "无代码变化" })
                }
                ScriptPluginAgentAlwaysAllowRow(
                    checked = alwaysAllow,
                    summary = "确认后，后续插件修改不再询问",
                    onCheckedChange = { alwaysAllow = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { dismissWorkspaceChange() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = when {
                            pending.change.deletePlugin -> "确认删除"
                            pending.isNewPlugin -> "确认创建"
                            pending.applyError.isNotBlank() -> "重试提交"
                            else -> "确认提交"
                        },
                        onClick = {
                            if (alwaysAllow) {
                                setWorkspaceWriteApprovalMode(
                                    ScriptPluginAgentSettings.WRITE_APPROVAL_ALWAYS_ALLOW
                                )
                            }
                            showPendingWorkspaceDialog = false
                            pendingWorkspaceChange = null
                            applyWorkspaceChange(pending.messageIndex, pending.change)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}
if (showPendingWriteDialog) pendingWrite?.let { pending ->
    var alwaysAllow by remember(pending.messageIndex, pending.draft.pluginId) { mutableStateOf(false) }
    fun dismissPendingWrite() {
        showPendingWriteDialog = false
        pendingWrite = null
        resumeState = null
        recordFileOperation(
            pending.messageIndex,
            when {
                pending.isNewPlugin -> "已取消创建插件"
                pending.confirmsCreation -> "已取消替换同名插件"
                pending.risky -> "已取消高风险修改"
                else -> "已取消插件修改"
            }
        )
    }
    WindowDialog(
        show = true,
        title = when {
            pending.isNewPlugin -> "创建插件"
            pending.confirmsCreation -> "替换同名插件"
            pending.risky -> "确认高风险修改"
            else -> "确认修改"
        },
        onDismissRequest = { showPendingWriteDialog = false },
        content = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = buildString {
                            if (pending.isNewPlugin) {
                                append("Agent 将创建插件“${pending.draft.pluginName}”（${pending.draft.pluginId}）。创建后默认禁用。")
                            } else if (pending.confirmsCreation) {
                                append("目录 ${pending.draft.pluginId} 已存在。继续会把它作为同名插件更新，并保持禁用。")
                            } else {
                                append("Agent 将直接修改插件 ${pending.draft.pluginId}，写入后插件会保持禁用。")
                            }
                            if (pending.risky) {
                                append("\n\n静态检查发现网络、反射、Hook、文件删除或进程执行等高风险代码，请确认代码来源和用途。")
                            }
                        },
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "代码差异",
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    ScriptPluginAgentDiffCodeBlock(pending.diff.ifBlank { "无代码变化" })
                }
                ScriptPluginAgentAlwaysAllowRow(
                    checked = alwaysAllow,
                    summary = "确认后，后续插件修改不再询问",
                    onCheckedChange = { alwaysAllow = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { dismissPendingWrite() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = when {
                            pending.isNewPlugin -> "确认创建"
                            pending.confirmsCreation -> "确认替换"
                            else -> "确认修改"
                        },
                        onClick = {
                            if (alwaysAllow) {
                                setWorkspaceWriteApprovalMode(
                                    ScriptPluginAgentSettings.WRITE_APPROVAL_ALWAYS_ALLOW
                                )
                            }
                            showPendingWriteDialog = false
                            pendingWrite = null
                            writeAgentDraft(pending.messageIndex, pending.draft, pending.isNewPlugin)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}
if (showPendingDeleteDialog) pendingDelete?.let { pending ->
    var alwaysAllow by remember(pending.messageIndex, pending.pluginId) { mutableStateOf(false) }
    fun dismissPendingDelete() {
        showPendingDeleteDialog = false
        pendingDelete = null
        resumeState = null
        recordFileOperation(pending.messageIndex, "已取消删除插件")
    }
    WindowDialog(
        show = true,
        title = "删除插件",
        onDismissRequest = { showPendingDeleteDialog = false },
        content = {
            Column {
                Text(
                    text = "确定删除插件“${pending.pluginName}”（${pending.pluginId}）吗？插件目录内的全部文件都会被删除，此操作无法撤销。",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 13.sp
                )
                ScriptPluginAgentAlwaysAllowRow(
                    checked = alwaysAllow,
                    summary = "确认后，后续插件修改不再询问",
                    onCheckedChange = { alwaysAllow = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { dismissPendingDelete() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                    TextButton(
                        text = "确认删除",
                        onClick = {
                            if (alwaysAllow) {
                                setWorkspaceWriteApprovalMode(
                                    ScriptPluginAgentSettings.WRITE_APPROVAL_ALWAYS_ALLOW
                                )
                            }
                            showPendingDeleteDialog = false
                            pendingDelete = null
                            deleteAgentPlugin(pending.messageIndex, pending.pluginId)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    )
}
if (showQuickProfilePicker) {
    ScriptPluginAgentQuickProfileDialog(
        profiles = profiles,
        activeProfileId = activeProfileId,
        onSelected = {
            selectProfile(it)
            showQuickProfilePicker = false
        },
        onDismiss = { showQuickProfilePicker = false }
    )
}
if (showQuickOptions) {
    ScriptPluginAgentQuickOptionsDialog(
        webSearchEnabled = webSearchEnabled,
        workspaceWriteApprovalMode = workspaceWriteApprovalMode,
        promptCacheMode = promptCacheMode,
        endpointMode = endpointMode,
        model = model,
        reasoningEffort = reasoningEffort,
        mcpServers = mcpServers,
        onReasoningEffortChanged = { setReasoningEffort(it) },
        onWebSearchChanged = { setWebSearchEnabled(it) },
        onWorkspaceWriteApprovalChanged = { setWorkspaceWriteApprovalMode(it) },
        onPromptCacheModeChanged = { setPromptCacheMode(it) },
        onMcpChanged = { id, enabled -> setMcpServerEnabled(id, enabled) },
        onOpenSkills = {
            showQuickOptions = false
            openSkillsAfterQuickOptions = true
        },
        onDismiss = { showQuickOptions = false }
    )
}
LaunchedEffect(showQuickOptions, openSkillsAfterQuickOptions) {
    if (!showQuickOptions && openSkillsAfterQuickOptions) {
        // Wait until WindowDialog has left composition before opening the next page.
        val activity = findAgentActivity(context)
        val decor = activity?.window?.decorView
        val openPage = Runnable {
            openSkillsAfterQuickOptions = false
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                showSkills = true
            }
        }
        if (decor != null) {
            decor.postOnAnimation(openPage)
            try {
                awaitCancellation()
            } finally {
                decor.removeCallbacks(openPage)
            }
        } else {
            openSkillsAfterQuickOptions = false
        }
    }
}

Box(modifier = Modifier.fillMaxSize()) {
    when {
        showModelPicker -> ScriptPluginAgentModelPickerPage(
            config = currentConfig(),
            currentModel = model,
            onSelected = { selectedModel, selectedEffort ->
                val appliesToNextRequest = generating
                ScriptPluginAgentSettings.save(
                    context,
                    currentConfig().copy(model = selectedModel, reasoningEffort = selectedEffort)
                )
                model = selectedModel
                reasoningEffort = selectedEffort
                profileVersion++
                showModelPicker = false
                Toast.makeText(
                    context,
                    if (appliesToNextRequest) "已应用模型设置，将用于下一次请求" else "已应用模型设置",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onBack = { showModelPicker = false }
        )
        showCodexModels -> CodexModelPickerPage(
            baseUrl = codexProfile.baseUrl,
            apiKey = codexProfile.apiKey,
            currentModel = codexProfile.model,
            currentEffort = codexProfile.effort,
            onSetModel = { selectedModel, selectedEffort ->
                codexProfile = codexProfile.copy(model = selectedModel, effort = selectedEffort)
                showCodexModels = false
            },
            onBack = { showCodexModels = false }
        )
        showConfig -> ScriptPluginAgentConfigPage(
            profiles = profiles,
            activeProfileId = activeProfileId,
            activeProfileName = activeProfileName,
            testingConnection = testingConnection,
            apiBase = apiBase,
            endpointMode = endpointMode,
            apiKey = apiKey,
            customHeaders = customHeaders,
            allowAuthHeaderOverride = allowAuthHeaderOverride,
            onRequestHeadersChange = { headers, allowOverride ->
                customHeaders = headers
                allowAuthHeaderOverride = allowOverride
            },
            model = model,
            reasoningEffort = reasoningEffort,
            mcpServers = mcpServers,
            autoCompactEnabled = autoCompactEnabled,
            compactTokenThreshold = compactTokenThreshold,
            promptCacheMode = promptCacheMode,
            onApiBaseChange = { apiBase = it },
            onEndpointModeChange = { mode ->
                endpointMode = mode
                ScriptPluginAgentSettings.presetRequestUrl(mode)
                    .takeIf { it.isNotBlank() }
                    ?.let { apiBase = it }
            },
            onApiKeyChange = { apiKey = it },
            onModelChange = { model = it },
            onReasoningEffortChange = { reasoningEffort = it },
            onMcpServersChange = { mcpServers = it },
            onAutoCompactEnabledChange = { autoCompactEnabled = it },
            onCompactTokenThresholdChange = { compactTokenThreshold = it.filter(Char::isDigit) },
            onPromptCacheModeChange = { promptCacheMode = it },
            codexProfile = codexProfile,
            codexProfiles = codexProfiles,
            onCodexProfileChange = { codexProfile = it },
            onCodexProfileSelected = { selectCodexProfile(it) },
            onCodexCreateProfile = { createCodexProfile(it) },
            onCodexRenameProfile = { renameCodexProfile(it) },
            onCodexDeleteProfile = { deleteCodexProfile() },
            onCodexOpenModels = { showCodexModels = true },
            onCodexTestConnection = { testCodexConnection() },
            testingCodexConnection = testingCodexConnection,
            settingsTab = settingsTab,
            onSettingsTabSelected = { settingsTab = it },
            onCodexSave = { saveCodexConfig() },
            onProfileSelected = { selectProfile(it) },
            onCreateProfile = { createProfile(it) },
            onRenameProfile = { renameProfile(it) },
            onDeleteProfile = { deleteActiveProfile() },
            onTestConnection = { testAgentConnection() },
            onOpenModels = { showModelPicker = true },
            onOpenSkills = { showSkills = true },
            onCompact = { compactContext() },
            onSave = { saveConfig() },
            onBack = { showConfig = false }
        )
        else -> ScriptPluginAgentChatPage(
            title = sessionTitle,
            messages = sessionMessages,
            messageInput = messageInput,
            pendingAttachments = pendingAttachments,
            pendingQuotedMessage = pendingQuotedMessage,
            pendingMessages = pendingMessages,
            pendingMessagesExpanded = pendingMessagesExpanded,
            activeProfileName = activeProfileName,
            activeModel = model,
            enabled = !generating && !contextCompacting && !applyingFileOperation &&
                !hasPendingConfirmation(),
            inputEnabled = !contextCompacting && !applyingFileOperation &&
                !hasPendingConfirmation(),
            generating = generating,
            contextCompacting = contextCompacting,
            workingStartedAt = if (contextCompacting) contextCompactionStartedAt else generationStartedAt,
            workingLabel = when {
                contextCompacting && generating -> "正在自动压缩上下文"
                contextCompacting -> "正在压缩上下文"
                else -> ""
            },
            showWorking = generating && !generationHasVisibleReply,
            pendingConfirmationLabel = when {
                pendingToolApproval != null -> "${pendingToolApproval?.confirmation?.toolName}待确认"
                pendingWorkspaceChange != null -> "最终插件修改待确认"
                pendingWrite != null -> "最终插件写入待确认"
                pendingDelete != null -> "删除插件待确认"
                else -> null
            },
            onMessageInputChange = { messageInput = it },
            onSend = { sendMessage() },
            onQueue = { queueMessage() },
            onCancel = { cancelGeneration() },
            onAttach = { selectAttachments() },
            onRemoveAttachment = { path ->
                val removed = pendingAttachments.filter { it.path == path }
                pendingAttachments = pendingAttachments.filterNot { it.path == path }
                ScriptPluginAgentSessionStore.cleanupAttachments(context, removed)
            },
            onClearQuotedMessage = { pendingQuotedMessage = null },
            onPendingMessagesExpandedChange = { pendingMessagesExpanded = it },
            onEditPendingMessage = { editPendingMessage(it) },
            onDeletePendingMessage = { id ->
                pendingMessages.firstOrNull { it.id == id }?.let { pending ->
                    ScriptPluginAgentSessionStore.cleanupAttachments(context, pending.attachments)
                }
                pendingMessages = pendingMessages.filterNot { it.id == id }
            },
            onSendPendingMessageNow = { sendPendingMessageNow(it) },
            onOpenProfilePicker = { showQuickProfilePicker = true },
            onOpenModelPicker = { showModelPicker = true },
            onOpenQuickOptions = { showQuickOptions = true },
            onOpenPendingConfirmation = { showPendingConfirmation() },
            onCompact = { compactContext() },
            onOpenHistory = { showHistory = true },
            onOpenConfig = {
                if (!generating && !contextCompacting && !applyingFileOperation &&
                    !showPendingConfirmation()
                ) {
                    showConfig = true
                }
            },
            onEditAndResend = { editAndResendMessage(it) },
            onQuoteMessage = { quoteAgentMessage(it) },
            onContinueMessage = { continueInterruptedTask(it) },
            onRegenerateMessage = { regenerateAssistantMessage(it) },
            onRollback = { rollbackToMessage(it) },
            onDeleteMessage = { deleteAgentMessage(it) },
            onCreateBranch = { createMessageBranch(it) },
            onBack = { exitPage() }
        )
    }
    AnimatedVisibility(
        visible = showSkills,
        enter = slideInHorizontally(tween(240)) { it } + fadeIn(tween(160)),
        exit = slideOutHorizontally(tween(220)) { it } + fadeOut(tween(140))
    ) {
        ScriptPluginAgentSkillsPage(
            context = context,
            onBack = { showSkills = false },
            onBackHandlerChanged = { skillBackHandler = it },
            onUse = { name ->
                messageInput = "\$$name " + messageInput
                showSkills = false
                showConfig = false
            }
        )
    }
    if (showHistory) {
        val workingSessionIds = ScriptPluginAgentRuntime.workingSessionIds()
        val visibleSessions = if (ScriptPluginAgentSessionStore.hasConversation(sessionMessages)) {
            val currentSession = currentSessionSnapshot()
            (sessions.filterNot { it.id == activeSessionId } + currentSession).distinctBy { it.id }
        } else {
            sessions.filterNot { it.id == activeSessionId }
        }
        val runtimeSessions = ScriptPluginAgentRuntime.snapshots()
        ScriptPluginAgentHistoryDrawer(
            sessions = ScriptPluginAgentSessionStore.sorted(
                (visibleSessions + runtimeSessions).distinctBy { it.id }
            ),
            activeId = activeSessionId,
            workingSessionIds = workingSessionIds,
            enabled = true,
            onNewSession = { newSession() },
            onSelect = { openSession(it) },
            onRename = { session, title -> renameSession(session, title) },
            onCommitOrder = { persistSessionOrder(it) },
            onSetPinned = { session, pinned -> setSessionPinned(session, pinned) },
            onSetLocked = { session, locked -> setSessionLocked(session, locked) },
            onDelete = { deleteSession(it) },
            onClose = { showHistory = false }
        )
    }
}
}
