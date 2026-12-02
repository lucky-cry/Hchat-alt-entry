package h.Hchat.hooks.items.script.agent

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import h.Hchat.utils.HLog
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.UUID

object ScriptPluginAgentClient {
    fun generate(
        context: Context,
        config: ScriptPluginAgentConfig,
        request: ScriptPluginAgentRequest
    ): Result<ScriptPluginAgentTurn> {
        return generate(
            context,
            config,
            request,
            ScriptPluginAgentCancellation(),
            { ScriptPluginAgentWorkspaceWriteDecision.APPROVE_ONCE }
        ) { }
    }

    fun generate(
        context: Context,
        config: ScriptPluginAgentConfig,
        request: ScriptPluginAgentRequest,
        cancellation: ScriptPluginAgentCancellation,
        onWorkspaceWriteConfirmation: (
            ScriptPluginAgentWorkspaceToolConfirmation
        ) -> ScriptPluginAgentWorkspaceWriteDecision,
        onUpdate: (ScriptPluginAgentStreamUpdate) -> Unit
    ): Result<ScriptPluginAgentTurn> {
        var workspace: ScriptPluginAgentWorkspaceTools.Workspace? = null
        var workspaceTransferred = false
        var workspaceWriteApprovalMode = config.workspaceWriteApprovalMode
        return runCatching<ScriptPluginAgentTurn> {
            cancellation.throwIfCancelled()
            require(config.apiBaseUrl.isNotBlank()) { "请填写 API 地址" }
            require(config.model.isNotBlank()) { "请填写模型" }
            require(request.messages.any { it.role == "user" && it.content.isNotBlank() }) { "请先发送消息" }
            val turnId = request.turnId.ifBlank { UUID.randomUUID().toString() }
            var activeStreamId = ""
            val sourceUserMessage = request.messages.lastOrNull {
                it.role == "user" && it.turnId == turnId
            } ?: request.messages.lastOrNull { it.role == "user" }
            var activeParentMessageId = sourceUserMessage?.id.orEmpty()
            fun publish(update: ScriptPluginAgentStreamUpdate) {
                onUpdate(
                    update.copy(
                        streamId = update.streamId.ifBlank { activeStreamId },
                        turnId = update.turnId.ifBlank { turnId },
                        parentMessageId = update.parentMessageId.ifBlank { activeParentMessageId }
                    )
                )
            }
            fun publishWorking(text: String) {
                publish(ScriptPluginAgentStreamUpdate(phase = "working", progress = text))
            }
            var workspaceRestoreFailure = ""
            request.workspaceCheckpoint?.let { checkpoint ->
                runCatching {
                    ScriptPluginAgentWorkspaceTools.restore(context, checkpoint)
                }.onSuccess { restored ->
                    workspace = restored
                }.onFailure { error ->
                    workspaceRestoreFailure = error.message ?: "恢复点无效"
                    ScriptPluginAgentWorkspaceTools.discard(context, checkpoint)
                }
            }
            workspace?.let { restored ->
                val readyChange = runCatching { restored.buildChange() }.getOrNull()
                if (readyChange != null) {
                    val now = System.currentTimeMillis()
                    publish(
                        ScriptPluginAgentStreamUpdate(
                            phase = "checkpoint",
                            resumeState = ScriptPluginAgentResumeState(
                                turnId = turnId,
                                sourceUserMessageId = sourceUserMessage?.id.orEmpty(),
                                taskGoal = request.lockedTaskGoal,
                                workContext = request.agentWorkContext,
                                workspaceCheckpoint = restored.checkpoint(),
                                startedAt = request.workspaceCheckpoint?.updatedAt ?: now,
                                updatedAt = now
                            ),
                            checkpointNativeToolHistory = request.nativeToolHistory,
                            checkpointProtocolTranscript = request.protocolTranscript,
                            checkpointConversationSummary = request.conversationSummary,
                            checkpointCompactedMessageCount = request.compactedMessageCount
                        )
                    )
                    workspaceTransferred = true
                    return@runCatching ScriptPluginAgentTurn(
                        status = "workspace_ready",
                        reply = "已恢复到上次中断前的插件修改，等待确认提交。",
                        draft = readyChange.draft,
                        diff = readyChange.diff,
                        targetPluginId = readyChange.pluginId,
                        taskGoal = request.lockedTaskGoal,
                        nativeToolHistory = request.nativeToolHistory,
                        protocolTranscript = request.protocolTranscript,
                        workspaceChange = readyChange
                    )
                }
            }
            val enabledMcpServers = config.mcpServers.filter { it.enabled }
            val mcpClients = enabledMcpServers.takeIf { it.isNotEmpty() }
                ?.let { ScriptPluginAgentMcpClients(it, cancellation) }
            if (mcpClients != null) {
                publishWorking("正在读取 MCP 工具列表")
            }
            val mcpTools = mcpClients?.listTools().orEmpty()
            val localTools = ScriptPluginAgentLocalReverseTools.toolCatalog()
            val workspaceTools = ScriptPluginAgentWorkspaceTools.toolCatalog()
            val latestUserText = sourceUserMessage?.content.orEmpty()
            val allUserText = request.messages.asSequence()
                .filter { it.role == "user" }
                .joinToString("\n") { it.content }
            val allowedLocalRoots = (
                request.allowedLocalPaths.map(::File) +
                    ScriptPluginAgentLocalFiles.extractMentionedPaths(allUserText)
                ).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
            val initialLocalFiles = ScriptPluginAgentLocalFiles.readMentioned(latestUserText)
            var currentRequest = request.copy(
                mcpToolsContext = mcpTools,
                localToolsContext = localTools,
                workspaceToolsContext = workspaceTools,
                skillsContext = runCatching { ScriptPluginAgentSkills.catalog(context) }.getOrElse {
                    "Skill 目录读取失败：${it.message.orEmpty().take(300)}。需要时调用 hchat.skills.list 检查。"
                },
                localFileContext = ScriptPluginAgentNativeHistory.appendLocalContext(request.localFileContext, initialLocalFiles.context),
                localImagePaths = (request.localImagePaths + initialLocalFiles.imagePaths).distinct(),
                targetPluginId = workspace?.pluginId ?: request.targetPluginId,
                workspaceCheckpoint = workspace?.checkpoint(),
                agentWorkContext = when {
                    workspace != null -> ScriptPluginAgentNativeHistory.appendWorkContext(
                        request.agentWorkContext,
                        "已恢复插件 ${workspace?.pluginId} 的暂存工作区 revision ${workspace?.revision}。继续使用当前工作区和已完成工具结果，不要重新执行已经成功的写入。"
                    )
                    workspaceRestoreFailure.isNotBlank() -> ScriptPluginAgentNativeHistory.appendWorkContext(
                        request.agentWorkContext,
                        "上次插件工作区恢复失败：$workspaceRestoreFailure。恢复点已丢弃，修改前重新读取真实插件状态。"
                    )
                    else -> request.agentWorkContext
                }
            )
            fun updateProtocolTranscript(encoded: String) {
                if (encoded.isBlank() || encoded == currentRequest.protocolTranscript) return
                currentRequest = currentRequest.copy(protocolTranscript = encoded)
                publish(
                    ScriptPluginAgentStreamUpdate(
                        phase = "protocol_checkpoint",
                        checkpointProtocolTranscript = encoded
                    )
                )
            }
            var attempt = 0
            val toolNotes = ArrayList<String>().apply { addAll(initialLocalFiles.notes) }
            val toolEvents = ArrayList<ScriptPluginAgentToolEvent>()
            val toolEventLock = Any()
            val toolEventRunId = UUID.randomUUID().toString()
            var responseParseRetries = 0
            var workspaceCompletionRetries = 0
            var transientRequestRetries = 0
            var forceJsonResponse = false
            val runStartedAt = System.currentTimeMillis()
            fun publishToolEvent(event: ScriptPluginAgentToolEvent) {
                val isNew = synchronized(toolEventLock) {
                    val index = toolEvents.indexOfFirst { it.id == event.id }
                    if (index >= 0) {
                        toolEvents[index] = event
                        false
                    } else {
                        toolEvents += event
                        true
                    }
                }
                publish(
                    ScriptPluginAgentStreamUpdate(
                        phase = if (isNew) "tool_start" else "tool_update",
                        toolEvents = listOf(event),
                        toolEventId = event.id,
                        parentMessageId = event.parentAssistantMessageId
                    )
                )
            }
            fun currentToolEvent(event: ScriptPluginAgentToolEvent): ScriptPluginAgentToolEvent {
                return synchronized(toolEventLock) {
                    toolEvents.firstOrNull { it.id == event.id } ?: event
                }
            }
            fun beginToolEvent(
                kind: String,
                name: String,
                arguments: String,
                status: String = "running",
                progress: String = "正在执行",
                toolCallId: String = "",
                protocolName: String = "",
                providerMetadata: String = ""
            ): ScriptPluginAgentToolEvent {
                return ScriptPluginAgentToolEvent(
                    id = "$toolEventRunId-${attempt + 1}-${toolEvents.size + 1}",
                    kind = kind,
                    name = name,
                    arguments = arguments.trim().take(if (kind == "workspace") 96_000 else 4_000),
                    status = status,
                    startedAt = if (status == "queued") 0L else System.currentTimeMillis(),
                    progress = progress,
                    turnId = turnId,
                    toolCallId = toolCallId,
                    protocolName = protocolName,
                    providerMetadata = providerMetadata,
                    parentAssistantMessageId = activeStreamId
                ).also(::publishToolEvent)
            }
            fun updateToolProgress(
                event: ScriptPluginAgentToolEvent,
                progress: String,
                status: String = "running"
            ): ScriptPluginAgentToolEvent {
                val current = currentToolEvent(event)
                return current.copy(
                    status = status,
                    progress = progress,
                    startedAt = current.startedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                ).also(::publishToolEvent)
            }
            fun confirmWorkspaceWrite(
                active: ScriptPluginAgentWorkspaceTools.Workspace,
                toolName: String,
                arguments: JSONObject,
                event: ScriptPluginAgentToolEvent
            ) {
                if (!ScriptPluginAgentWorkspaceTools.requiresWriteApproval(toolName)) return
                val diff = active.diffForTool(toolName, arguments)
                val waiting = currentToolEvent(event).copy(
                    diff = diff,
                    progress = if (workspaceWriteApprovalMode == ScriptPluginAgentSettings.WRITE_APPROVAL_ASK) {
                        "等待确认修改"
                    } else {
                        "已记录代码差异"
                    }
                )
                publishToolEvent(waiting)
                if (workspaceWriteApprovalMode != ScriptPluginAgentSettings.WRITE_APPROVAL_ASK) return
                val decision = onWorkspaceWriteConfirmation(
                    ScriptPluginAgentWorkspaceToolConfirmation(
                        eventId = event.id,
                        toolName = ScriptPluginAgentWorkspaceTools.displayName(toolName),
                        pluginId = active.pluginId,
                        diff = diff
                    )
                )
                cancellation.throwIfCancelled()
                if (decision == ScriptPluginAgentWorkspaceWriteDecision.CANCEL) {
                    throw CancellationException("已取消插件文件修改")
                }
                if (decision == ScriptPluginAgentWorkspaceWriteDecision.ALWAYS_ALLOW) {
                    workspaceWriteApprovalMode = ScriptPluginAgentSettings.WRITE_APPROVAL_ALWAYS_ALLOW
                }
                updateToolProgress(event, "已确认修改，继续执行")
            }
            fun finishToolEvent(
                event: ScriptPluginAgentToolEvent,
                status: String,
                result: String
            ): ScriptPluginAgentToolResultStore.StoredResult {
                val storage = runCatching {
                    ScriptPluginAgentToolResultStore.store(
                        context,
                        request.sessionId,
                        result,
                        alreadyPaged = ScriptPluginAgentLocalReverseTools.isToolResultReader(event.name)
                    )
                }
                val stored = storage.getOrElse { error ->
                    HLog.e("$TAG 保存完整工具结果失败: ${error.message}", error)
                    val failure = JSONObject().apply {
                        put("isError", true)
                        put("message", "保存完整工具结果失败: ${error.message ?: error.javaClass.simpleName}")
                    }.toString()
                    ScriptPluginAgentToolResultStore.StoredResult(
                        preview = failure,
                        modelContent = failure,
                        handle = "",
                        totalChars = failure.length,
                        truncated = false,
                        nextOffset = 0
                    )
                }
                val effectiveStatus = if (storage.isFailure) "error" else status
                val current = currentToolEvent(event)
                publishToolEvent(
                    current.copy(
                        status = effectiveStatus,
                        result = stored.preview,
                        finishedAt = System.currentTimeMillis(),
                        progress = when (effectiveStatus) {
                            "success" -> if (
                                event.kind == "workspace" &&
                                runCatching { JSONObject(result).optBoolean("staged", false) }.getOrDefault(false)
                            ) {
                                "已暂存，尚未提交"
                            } else {
                                "执行完成"
                            }
                            "interrupted" -> "已中断"
                            else -> "执行失败"
                        },
                        resultHandle = stored.handle,
                        resultLength = stored.totalChars,
                        truncated = stored.truncated,
                        nextOffset = stored.nextOffset
                    )
                )
                return stored
            }
            fun workspaceCompletionFailure(reason: String): ScriptPluginAgentTurn? {
                workspaceCompletionRetries++
                if (workspaceCompletionRetries < MAX_WORKSPACE_COMPLETION_RETRIES) return null
                publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                return ScriptPluginAgentTurn(
                    status = "clarify",
                    reply = "插件修改没有进入可提交状态：$reason。已停止自动重试，请重新发送修改要求。",
                    draft = null,
                    progress = "插件工作区结束校验失败",
                    taskGoal = currentRequest.lockedTaskGoal,
                    toolEvents = toolEvents.toList(),
                    nativeToolHistory = currentRequest.nativeToolHistory
                )
            }
            fun publishCheckpoint() {
                val workspaceCheckpoint = workspace?.checkpoint()
                currentRequest = currentRequest.copy(workspaceCheckpoint = workspaceCheckpoint)
                publish(
                    ScriptPluginAgentStreamUpdate(
                        phase = "checkpoint",
                        resumeState = ScriptPluginAgentResumeState(
                            turnId = turnId,
                            sourceUserMessageId = sourceUserMessage?.id.orEmpty(),
                            taskGoal = currentRequest.lockedTaskGoal,
                            workContext = currentRequest.agentWorkContext,
                            workspaceCheckpoint = workspaceCheckpoint,
                            startedAt = runStartedAt,
                            updatedAt = System.currentTimeMillis()
                        ),
                        checkpointNativeToolHistory = currentRequest.nativeToolHistory,
                        checkpointProtocolTranscript = currentRequest.protocolTranscript,
                        checkpointConversationSummary = currentRequest.conversationSummary
                    )
                )
            }
            fun locallyCompletedWorkspaceTurn(): ScriptPluginAgentTurn? {
                val activeWorkspace = workspace ?: return null
                val readyChange = runCatching { activeWorkspace.buildChange() }.getOrNull() ?: return null
                workspaceTransferred = true
                publishCheckpoint()
                return ScriptPluginAgentTurn(
                    status = "workspace_ready",
                    reply = "插件修改和本地校验已完成，等待确认提交。",
                    draft = readyChange.draft,
                    progress = "已根据工作区校验结果完成收尾",
                    diff = readyChange.diff,
                    targetPluginId = readyChange.pluginId,
                    taskGoal = currentRequest.lockedTaskGoal,
                    toolEvents = toolEvents.toList(),
                    nativeToolHistory = currentRequest.nativeToolHistory,
                    protocolTranscript = currentRequest.protocolTranscript,
                    workspaceChange = readyChange
                )
            }
            fun locallyValidatedWorkspaceTurn(): ScriptPluginAgentTurn? {
                val activeWorkspace = workspace ?: return null
                val readyChange = runCatching { activeWorkspace.buildLocallyValidatedChange() }.getOrNull()
                    ?: return null
                workspaceTransferred = true
                publishCheckpoint()
                return ScriptPluginAgentTurn(
                    status = "workspace_ready",
                    reply = "模型收尾格式异常；已根据暂存文件完成本地校验，等待确认提交。",
                    draft = readyChange.draft,
                    progress = "已自动完成工作区状态和完整差异校验",
                    diff = readyChange.diff,
                    targetPluginId = readyChange.pluginId,
                    taskGoal = currentRequest.lockedTaskGoal,
                    toolEvents = toolEvents.toList(),
                    nativeToolHistory = currentRequest.nativeToolHistory,
                    protocolTranscript = currentRequest.protocolTranscript,
                    workspaceChange = readyChange
                )
            }
            var lastCompactionAttemptTokens = -1
            fun compactIfNeeded() {
                if (!config.autoCompactEnabled) return
                val transcript = ScriptPluginAgentProtocolTranscript.closePendingToolCalls(currentRequest.protocolTranscript).ifBlank {
                    val prompt = ScriptPluginAgentPrompt.buildParts(context, currentRequest, config.webSearchEnabled, true)
                    ScriptPluginAgentProtocol.protocolTranscriptForRequest(currentRequest, prompt, config.webSearchEnabled, true)
                }
                val before = ScriptPluginAgentContext.estimateTokens(
                    currentRequest.conversationSummary, currentRequest.messages, currentRequest.currentDraft,
                    currentRequest.nativeToolHistory, transcript
                )
                if (!ScriptPluginAgentContext.shouldCompact(before, config.compactTokenThreshold, lastCompactionAttemptTokens)) return
                lastCompactionAttemptTokens = before
                publish(ScriptPluginAgentStreamUpdate(phase = "compaction_start", progress = "正在压缩上下文"))
                try {
                    val summary = compact(
                        config, currentRequest.conversationSummary, currentRequest.messages,
                        currentRequest.currentDraft, currentRequest.targetPluginId, cancellation,
                        protocolTranscript = transcript,
                        workContext = buildString {
                            append(currentRequest.agentWorkContext)
                            currentRequest.workspaceCheckpoint?.let { state ->
                                append("\n客户端暂存工作区：plugin_id=").append(state.pluginId)
                                append("，revision=").append(state.revision)
                                append("，已检查 revision=").append(state.checkedRevision)
                                append("，已查看完整 Diff revision=").append(state.shownRevision)
                                append("。暂存区继续保留，已完成工具不得因压缩而重放。")
                            }
                        },
                        taskGoal = currentRequest.lockedTaskGoal
                    ).getOrThrow()
                    cancellation.throwIfCancelled()
                    // A new cache cycle is created only after all summary chunks succeed.
                    // The active workspace/revision and completed tool events are kept intact.
                    var candidate = currentRequest.copy(
                        messages = listOfNotNull(sourceUserMessage),
                        conversationSummary = summary,
                        nativeToolHistory = "",
                        protocolTranscript = "",
                        nativeToolHistoryAfterCurrentUser = false,
                        searchContext = "",
                        mcpResultContext = "",
                        localToolResultContext = "",
                        workspaceToolResultContext = "",
                        localFileContext = ""
                    )
                    val prompt = ScriptPluginAgentPrompt.buildParts(context, candidate, config.webSearchEnabled, true)
                    candidate = candidate.copy(protocolTranscript = ScriptPluginAgentProtocol.protocolTranscriptForRequest(
                        candidate, prompt, config.webSearchEnabled, true
                    ))
                    val after = ScriptPluginAgentContext.estimateTokens(
                        summary, candidate.messages, candidate.currentDraft, "", candidate.protocolTranscript
                    )
                    if (after >= before) {
                        publish(ScriptPluginAgentStreamUpdate(
                            phase = "compaction_end", progress = "压缩未减少上下文，已保留原上下文"
                        ))
                        return
                    }
                    currentRequest = candidate
                    lastCompactionAttemptTokens = after
                    publish(ScriptPluginAgentStreamUpdate(
                        phase = "context_compacted",
                        progress = "已自动压缩上下文：估算 $before → $after Token",
                        checkpointConversationSummary = summary,
                        checkpointNativeToolHistory = "",
                        checkpointProtocolTranscript = candidate.protocolTranscript
                    ))
                    publishCheckpoint()
                } catch (error: Throwable) {
                    if (cancellation.isCancellation(error)) throw error
                    publish(ScriptPluginAgentStreamUpdate(
                        phase = "compaction_end", progress = "自动压缩失败，已保留原上下文和暂存修改"
                    ))
                }
            }
            while (!cancellation.isCancelled) {
                cancellation.throwIfCancelled()
                publishCheckpoint()
                // Runs between complete tool batches, including when continuing a checkpoint.
                compactIfNeeded()
                activeStreamId = UUID.randomUUID().toString()
                publish(
                    ScriptPluginAgentStreamUpdate(
                        phase = "assistant_start"
                    )
                )
                val turn = try {
                    callOnce(
                        context,
                        config,
                        currentRequest,
                        cancellation,
                        { update ->
                            publish(update)
                        },
                        enforceJsonResponse = forceJsonResponse,
                        onProtocolTranscriptChanged = ::updateProtocolTranscript
                    )
                } catch (error: AgentResponseParseException) {
                    locallyCompletedWorkspaceTurn()?.let { completed ->
                        publish(
                            ScriptPluginAgentStreamUpdate(
                                phase = "assistant_reset",
                                progress = "模型收尾格式异常，已使用本地校验结果"
                            )
                        )
                        return@runCatching completed
                    }
                    if (responseParseRetries < MAX_RESPONSE_PARSE_RETRIES) {
                        responseParseRetries++
                        publish(
                            ScriptPluginAgentStreamUpdate(
                                phase = "assistant_reset",
                                progress = "正在校正 AI 控制响应（${responseParseRetries}/$MAX_RESPONSE_PARSE_RETRIES）"
                            )
                        )
                        forceJsonResponse = true
                        attempt++
                        continue
                    }
                    publish(
                        ScriptPluginAgentStreamUpdate(
                            phase = "assistant_reset",
                            progress = "控制响应解析失败"
                        )
                    )
                    val completedToolCount = toolEvents.count { it.status == "success" }
                    if (workspace?.hasChanges() == true) {
                        locallyValidatedWorkspaceTurn()?.let { completed ->
                            publish(
                                ScriptPluginAgentStreamUpdate(
                                    phase = "assistant_reset",
                                    progress = "模型收尾格式异常，已自动完成本地校验"
                                )
                            )
                            return@runCatching completed
                        }
                        publishCheckpoint()
                        throw IllegalStateException(
                            "AI 收尾响应格式无效；本轮已完成 $completedToolCount 个工具调用，暂存修改已保留，请继续任务。",
                            error
                        )
                    }
                    return@runCatching ScriptPluginAgentTurn(
                        status = "clarify",
                        reply = if (completedToolCount > 0) {
                            "AI 收尾响应格式无效；本轮已完成 $completedToolCount 个工具调用，工具结果已保留。请重试本轮请求。"
                        } else {
                            "AI 返回的控制响应格式无效，本轮尚未执行工具。请重试本轮请求。"
                        },
                        draft = null,
                        progress = "控制响应解析失败",
                        taskGoal = currentRequest.lockedTaskGoal,
                        toolEvents = toolEvents.toList(),
                        nativeToolHistory = currentRequest.nativeToolHistory,
                        protocolTranscript = currentRequest.protocolTranscript
                    )
                } catch (error: Throwable) {
                    if (!cancellation.isCancellation(error) && ScriptPluginAgentRetry.isTransientRequestFailure(error) &&
                        transientRequestRetries < MAX_TRANSIENT_REQUEST_RETRIES
                    ) {
                        transientRequestRetries++
                        publish(
                            ScriptPluginAgentStreamUpdate(
                                phase = "assistant_reset",
                                progress = "连接中断，正在重试（$transientRequestRetries/$MAX_TRANSIENT_REQUEST_RETRIES）"
                            )
                        )
                        ScriptPluginAgentRetry.waitBeforeRetry(cancellation, transientRequestRetries, error)
                        continue
                    }
                    publishCheckpoint()
                    throw error
                }
                transientRequestRetries = 0
                responseParseRetries = 0
                forceJsonResponse = false
                val workspaceFinalStatus = turn.status.lowercase() in setOf(
                    "workspace_done",
                    "answer",
                    "ready",
                    "delete"
                )
                val activeWorkspaceHasChanges = workspaceFinalStatus && workspace?.hasChanges() == true
                if (workspaceFinalStatus && activeWorkspaceHasChanges) {
                    val activeWorkspace = requireNotNull(workspace)
                    val readyChange = runCatching { activeWorkspace.buildChange() }.getOrNull()
                    if (readyChange != null) {
                        workspaceTransferred = true
                        return@runCatching turn.copy(
                            status = "workspace_ready",
                            draft = readyChange.draft,
                            targetPluginId = readyChange.pluginId,
                            diff = readyChange.diff,
                            taskGoal = currentRequest.lockedTaskGoal.ifBlank { turn.taskGoal },
                            toolEvents = toolEvents.toList(),
                            nativeToolHistory = currentRequest.nativeToolHistory,
                            workspaceChange = readyChange
                        )
                    }
                }
                val returnedGoal = turn.taskGoal.trim()
                val lockedGoal = currentRequest.lockedTaskGoal.trim()
                val taskGoalRequired = ScriptPluginAgentNativeHistory.requiresTaskGoal(turn.status)
                if (!activeWorkspaceHasChanges && lockedGoal.isBlank() && taskGoalRequired) {
                    if (returnedGoal.isBlank()) {
                        currentRequest = currentRequest.copy(
                            agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                                currentRequest.agentWorkContext,
                                "上一轮准备执行 ${turn.status}，但没有声明具体 taskGoal。请先确定一个目标，再继续同一任务。"
                            )
                        )
                        publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                        attempt++
                        continue
                    }
                    currentRequest = currentRequest.copy(
                        lockedTaskGoal = returnedGoal,
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            "已锁定任务目标：$returnedGoal"
                        )
                    )
                } else if (!activeWorkspaceHasChanges && taskGoalRequired &&
                    lockedGoal.isNotBlank() && returnedGoal != lockedGoal
                ) {
                    currentRequest = currentRequest.copy(
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            "上一轮偏离了锁定目标，已拒绝该结果。必须继续：$lockedGoal"
                        )
                    )
                    publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                    attempt++
                    continue
                }
                if (currentRequest.workspaceToolsContext.isNotBlank() &&
                    (turn.status.lowercase() in setOf("inspect", "delete") ||
                        (turn.status.equals("ready", ignoreCase = true) && !activeWorkspaceHasChanges))
                ) {
                    currentRequest = currentRequest.copy(
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            when {
                                turn.status.equals("delete", ignoreCase = true) ->
                                    "当前客户端要求删除也必须作为可见工具调用。请调用 hchat.workspace.delete_plugin，随后依次调用 workspace_status、show_diff(path=\".\") 并返回 workspace_done。"
                                else ->
                                    "当前客户端要求插件文件的读取和修改全部使用 hchat.workspace.* 工具。请从 list_files/read_file/search_files 开始，不要返回 inspect、ready 或完整代码。"
                            }
                        )
                    )
                    publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                    attempt++
                    continue
                }
                if (turn.status.equals("native_tools", ignoreCase = true) && turn.nativeToolCalls.isNotEmpty()) {
                    val eventsByCall = LinkedHashMap<String, ScriptPluginAgentToolEvent>()
                    turn.nativeToolCalls.forEach { call ->
                        eventsByCall[call.id] = beginToolEvent(
                            kind = call.kind,
                            name = when (call.kind) {
                                "workspace" -> ScriptPluginAgentWorkspaceTools.displayName(call.originalName)
                                "reverse" -> call.originalName.removePrefix("hchat.reverse.")
                                "skill" -> if (call.originalName == "hchat.skills.list") "列出 Skills" else "读取 Skill"
                                "search" -> if (call.originalName == "fetch") "读取网页" else "联网搜索"
                                else -> call.originalName
                            },
                            arguments = call.arguments,
                            status = "queued",
                            progress = "排队等待执行",
                            toolCallId = call.id,
                            protocolName = call.protocolName,
                            providerMetadata = call.providerMetadata
                        )
                    }
                    fun executeNativeCall(call: ScriptPluginAgentNativeToolCall): NativeToolExecution {
                        val event = eventsByCall.getValue(call.id)
                        cancellation.throwIfCancelled()
                        updateToolProgress(event, "开始执行")
                        val fileResult = runCatching {
                            when (call.kind) {
                                "skill" -> ScriptPluginAgentSkills.call(
                                    context, call.originalName, JSONObject(call.arguments)
                                ) to null
                                "reverse" -> ScriptPluginAgentLocalReverseTools.call(
                                    call.originalName,
                                    JSONObject(call.arguments),
                                    cancellation,
                                    onProgress = { stage -> updateToolProgress(event, stage) },
                                    context = context,
                                    allowedExternalApkRoots = allowedLocalRoots
                                ) to null
                                "search" -> {
                                    if (!config.webSearchEnabled) {
                                        JSONObject().apply {
                                            put("isError", true)
                                            put("message", "联网搜索已关闭")
                                        }.toString() to null
                                    } else {
                                        val arguments = JSONObject(call.arguments)
                                        if (call.originalName == "fetch") {
                                            updateToolProgress(event, "读取公开网页")
                                            ScriptPluginAgentWebSearch.readPage(
                                                arguments.optString("url", ""),
                                                cancellation
                                            ) to null
                                        } else {
                                            updateToolProgress(event, "搜索公开资料")
                                            ScriptPluginAgentWebSearch.search(
                                                arguments.optString("query", ""),
                                                cancellation
                                            ) to null
                                        }
                                    }
                                }
                                "mcp" -> {
                                    val clients = mcpClients
                                    if (clients == null) {
                                        JSONObject().apply {
                                            put("isError", true)
                                            put("message", "当前没有启用 MCP")
                                        }.toString() to null
                                    } else {
                                        updateToolProgress(event, "调用 MCP 服务")
                                        clients.callTool(
                                            call.originalName,
                                            JSONObject(call.arguments)
                                        ) to null
                                    }
                                }
                                "file" -> {
                                    updateToolProgress(event, "读取本地文件")
                                    val path = JSONObject(call.arguments).optString("path", "").trim()
                                    val read = ScriptPluginAgentLocalFiles.readRequested(path, allowedLocalRoots)
                                    read.context to read
                                }
                                "workspace" -> {
                                    val arguments = JSONObject(call.arguments)
                                    val pluginId = arguments.optString("plugin_id", "").trim()
                                    val existingWorkspace = workspace
                                    if (ScriptPluginAgentWorkspaceTools.isPreWorkspaceTool(call.originalName)) {
                                        require(existingWorkspace == null || existingWorkspace.accepts(pluginId)) {
                                            "本轮已经在操作插件 ${existingWorkspace?.pluginId}，不能同时切换到 $pluginId"
                                        }
                                        updateToolProgress(event, ScriptPluginAgentWorkspaceTools.displayName(call.originalName))
                                        ScriptPluginAgentWorkspaceTools.callPreWorkspaceTool(
                                            context,
                                            call.originalName,
                                            arguments
                                        ) to null
                                    } else {
                                        val active = existingWorkspace ?: ScriptPluginAgentWorkspaceTools.open(context, pluginId).also {
                                            workspace = it
                                        }
                                        require(active.accepts(pluginId)) {
                                            "本轮已经在操作插件 ${active.pluginId}，不能同时切换到 $pluginId"
                                        }
                                        if (ScriptPluginAgentWorkspaceTools.mutatesWorkspace(call.originalName)) {
                                            updateToolProgress(event, "检查真实插件目录")
                                            active.ensureCommitReady()
                                        }
                                        updateToolProgress(event, "操作插件暂存工作区")
                                        val output = active.call(call.originalName, arguments, cancellation)
                                        confirmWorkspaceWrite(active, call.originalName, arguments, event)
                                        workspaceCompletionRetries = 0
                                        output to null
                                    }
                                }
                                else -> JSONObject().apply {
                                    put("isError", true)
                                    put("message", "未知工具类型: ${call.kind}")
                                }.toString() to null
                            }
                        }.fold(
                            onSuccess = { it },
                            onFailure = { error ->
                                if (cancellation.isCancellation(error)) {
                                    finishToolEvent(event, "interrupted", error.message.orEmpty())
                                    throw CancellationException("Agent 已中断")
                                }
                                JSONObject().apply {
                                    put("isError", true)
                                    put("message", error.message ?: error.javaClass.simpleName)
                                }.toString() to null
                            }
                        )
                        cancellation.throwIfCancelled()
                        updateToolProgress(event, "保存结果")
                        val failed = ScriptPluginAgentNativeHistory.toolResultIsError(fileResult.first) ||
                            (call.kind == "search" && ScriptPluginAgentWebSearch.isError(fileResult.first))
                        val stored = finishToolEvent(
                            event,
                            if (failed) "error" else "success",
                            fileResult.first
                        )
                        return NativeToolExecution(
                            call = call,
                            eventId = event.id,
                            rawResult = fileResult.first,
                            stored = stored,
                            fileResult = fileResult.second,
                            failed = failed || ScriptPluginAgentNativeHistory.toolResultIsError(stored.modelContent)
                        )
                    }
                    val executions = LinkedHashMap<String, NativeToolExecution>()
                    var executor: ExecutorService? = null
                    try {
                        var callIndex = 0
                        while (callIndex < turn.nativeToolCalls.size) {
                            val call = turn.nativeToolCalls[callIndex]
                            val parallelSafe = call.kind == "search" || call.kind == "file"
                            if (!parallelSafe) {
                                executions[call.id] = executeNativeCall(call)
                                callIndex++
                                continue
                            }
                            val batch = ArrayList<ScriptPluginAgentNativeToolCall>()
                            while (callIndex < turn.nativeToolCalls.size) {
                                val candidate = turn.nativeToolCalls[callIndex]
                                if (candidate.kind != "search" && candidate.kind != "file") break
                                batch += candidate
                                callIndex++
                            }
                            if (batch.size == 1) {
                                executions[batch[0].id] = executeNativeCall(batch[0])
                                continue
                            }
                            if (executor == null) {
                                executor = Executors.newFixedThreadPool(3)
                            }
                            val futures = batch.map { parallelCall ->
                                parallelCall to executor!!.submit<NativeToolExecution> {
                                    executeNativeCall(parallelCall)
                                }
                            }
                            futures.forEach { (call, future) ->
                                try {
                                    executions[call.id] = future.get()
                                } catch (error: ExecutionException) {
                                    val cause = error.cause ?: error
                                    if (cancellation.isCancellation(cause)) throw CancellationException("Agent 已中断")
                                    throw cause
                                }
                            }
                        }
                    } catch (error: Throwable) {
                        val interruptedResult = ScriptPluginAgentProtocol.interruptedToolResult()
                        updateProtocolTranscript(
                            ScriptPluginAgentProtocol.appendProtocolNativeToolResults(
                                currentRequest.protocolTranscript,
                                turn.nativeToolCalls,
                                turn.nativeToolCalls.associate { call ->
                                    call.id to (executions[call.id]?.stored?.modelContent ?: interruptedResult)
                                }
                            )
                        )
                        if (cancellation.isCancellation(error)) {
                            eventsByCall.values.forEach { event ->
                                val current = currentToolEvent(event)
                                if (current.status == "queued" || current.status == "running") {
                                    finishToolEvent(current, "interrupted", "Agent 已中断")
                                }
                            }
                        }
                        throw error
                    } finally {
                        executor?.shutdownNow()
                    }
                    val orderedExecutions = turn.nativeToolCalls.mapNotNull { executions[it.id] }
                    var nextRequest = currentRequest
                    orderedExecutions.forEach { execution ->
                        val resultRecord = JSONObject().apply {
                            put("tool", execution.call.originalName)
                            put(
                                "arguments",
                                runCatching { JSONObject(execution.call.arguments) }
                                    .getOrElse { execution.call.arguments }
                            )
                            put(
                                "result",
                                runCatching { JSONObject(execution.stored.modelContent) }
                                    .getOrElse { execution.stored.modelContent }
                            )
                            put("eventId", execution.eventId)
                            if (!ScriptPluginAgentLocalReverseTools.isToolResultReader(execution.call.originalName)) {
                                put("truncated", execution.stored.truncated)
                                if (execution.stored.truncated) {
                                    put("resultHandle", execution.stored.handle)
                                    put("nextOffset", execution.stored.nextOffset)
                                }
                            }
                        }.toString()
                        nextRequest = when (execution.call.kind) {
                            "reverse", "skill" -> nextRequest.copy(
                                localToolResultContext = ScriptPluginAgentNativeHistory.appendToolContext(nextRequest.localToolResultContext, resultRecord)
                            )
                            "mcp" -> nextRequest.copy(
                                mcpResultContext = ScriptPluginAgentNativeHistory.appendToolContext(nextRequest.mcpResultContext, resultRecord)
                            )
                            "search" -> nextRequest.copy(
                                searchContext = ScriptPluginAgentNativeHistory.appendToolContext(nextRequest.searchContext, execution.stored.modelContent)
                            )
                            "file" -> nextRequest.copy(
                                localFileContext = ScriptPluginAgentNativeHistory.appendLocalContext(
                                    nextRequest.localFileContext,
                                    if (execution.stored.truncated) {
                                        execution.stored.modelContent
                                    } else {
                                        execution.fileResult?.context.orEmpty()
                                    }
                                ),
                                localImagePaths = (
                                    nextRequest.localImagePaths + execution.fileResult?.imagePaths.orEmpty()
                                ).distinct()
                            )
                            "workspace" -> nextRequest.copy(
                                workspaceToolResultContext = ScriptPluginAgentNativeHistory.appendToolContext(
                                    nextRequest.workspaceToolResultContext,
                                    resultRecord
                                ),
                                targetPluginId = workspace?.pluginId.orEmpty()
                            )
                            else -> nextRequest
                        }
                        nextRequest = nextRequest.copy(
                            agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                                nextRequest.agentWorkContext,
                                if (execution.failed) {
                                    "工具执行失败：${execution.call.originalName}"
                                } else {
                                    "已完成工具调用：${execution.call.originalName}"
                                }
                            )
                        )
                    }
                    currentRequest = nextRequest.copy(
                        nativeToolHistory = ScriptPluginAgentNativeHistory.appendNativeToolResults(
                            currentRequest.nativeToolHistory,
                            turn.nativeToolCalls,
                            orderedExecutions.associate { it.call.id to it.stored.modelContent }
                        ),
                        nativeToolHistoryAfterCurrentUser = true
                    )
                    updateProtocolTranscript(
                        ScriptPluginAgentProtocol.appendProtocolImages(
                            ScriptPluginAgentProtocol.appendProtocolNativeToolResults(
                                currentRequest.protocolTranscript,
                                turn.nativeToolCalls,
                                orderedExecutions.associate { it.call.id to it.stored.modelContent }
                            ),
                            orderedExecutions.flatMap { it.fileResult?.imagePaths.orEmpty() }
                        )
                    )
                    if (orderedExecutions.isNotEmpty()) {
                        activeParentMessageId = ScriptPluginAgentEventIds.toolGroup(turnId, activeStreamId)
                    }
                    attempt++
                    continue
                }
                val localToolStatus = turn.status.equals("local_tool", ignoreCase = true) ||
                    turn.status.equals("reverse", ignoreCase = true) ||
                    ((turn.status.equals("mcp", ignoreCase = true) ||
                        turn.status.equals("tool", ignoreCase = true)) &&
                        turn.localToolName.isNotBlank())
                if (localToolStatus) {
                    cancellation.throwIfCancelled()
                    val toolName = turn.localToolName.trim()
                    if (toolName.isBlank()) {
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "模型没有提供本地工具名称，无法继续。",
                            draft = null,
                            progress = "本地工具名称为空",
                            toolEvents = toolEvents.toList()
                        )
                    }
                    val arguments = runCatching {
                        JSONObject(turn.localToolArguments.ifBlank { "{}" })
                    }.getOrElse {
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "模型提供的本地工具参数不是合法 JSON。",
                            draft = null,
                            progress = "本地工具参数无效: $toolName",
                            toolEvents = toolEvents.toList()
                        )
                    }
                    val workspaceTool = ScriptPluginAgentWorkspaceTools.isKnownToolName(toolName)
                    val skillTool = ScriptPluginAgentSkills.isKnownToolName(toolName)
                    publishWorking(
                        when {
                            workspaceTool -> "正在操作插件工作区"
                            skillTool -> "正在读取 Skill"
                            else -> "正在调用内置逆向工具: $toolName"
                        }
                    )
                    val event = beginToolEvent(
                        when { workspaceTool -> "workspace"; skillTool -> "skill"; else -> "reverse" },
                        if (workspaceTool) {
                            ScriptPluginAgentWorkspaceTools.displayName(toolName)
                        } else if (skillTool) {
                            if (toolName == "hchat.skills.list") "列出 Skills" else "读取 Skill"
                        } else {
                            toolName.removePrefix("hchat.reverse.")
                        },
                        arguments.toString()
                    )
                    val result = try {
                        if (skillTool) {
                            ScriptPluginAgentSkills.call(context, toolName, arguments)
                        } else if (workspaceTool) {
                            val pluginId = arguments.optString("plugin_id", "").trim()
                            val existingWorkspace = workspace
                            if (ScriptPluginAgentWorkspaceTools.isPreWorkspaceTool(toolName)) {
                                require(existingWorkspace == null || existingWorkspace.accepts(pluginId)) {
                                    "本轮已经在操作插件 ${existingWorkspace?.pluginId}，不能同时切换到 $pluginId"
                                }
                                updateToolProgress(event, ScriptPluginAgentWorkspaceTools.displayName(toolName))
                                ScriptPluginAgentWorkspaceTools.callPreWorkspaceTool(context, toolName, arguments)
                            } else {
                                val active = existingWorkspace ?: ScriptPluginAgentWorkspaceTools.open(context, pluginId).also {
                                    workspace = it
                                }
                                require(active.accepts(pluginId)) {
                                    "本轮已经在操作插件 ${active.pluginId}，不能同时切换到 $pluginId"
                                }
                                if (ScriptPluginAgentWorkspaceTools.mutatesWorkspace(toolName)) {
                                    updateToolProgress(event, "检查真实插件目录")
                                    active.ensureCommitReady()
                                }
                                updateToolProgress(event, "操作插件暂存工作区")
                                active.call(toolName, arguments, cancellation).also {
                                    confirmWorkspaceWrite(active, toolName, arguments, event)
                                    workspaceCompletionRetries = 0
                                }
                            }
                        } else {
                            ScriptPluginAgentLocalReverseTools.call(
                                toolName,
                                arguments,
                                cancellation,
                                onProgress = { stage -> updateToolProgress(event, stage) },
                                context = context,
                                allowedExternalApkRoots = allowedLocalRoots
                            )
                        }
                    } catch (error: Throwable) {
                        if (cancellation.isCancellation(error)) {
                            finishToolEvent(event, "interrupted", error.message.orEmpty())
                            throw error
                        }
                        JSONObject().apply {
                            put("isError", true)
                            put("message", error.message ?: error.javaClass.simpleName)
                        }.toString()
                    }
                    val stored = finishToolEvent(event, if (ScriptPluginAgentNativeHistory.toolResultIsError(result)) "error" else "success", result)
                    activeParentMessageId = ScriptPluginAgentEventIds.toolGroup(turnId, event.parentAssistantMessageId)
                    val resultRecord = JSONObject().apply {
                        put("tool", toolName)
                        put("arguments", arguments)
                        put("result", runCatching { JSONObject(stored.modelContent) }.getOrElse { stored.modelContent })
                        if (!ScriptPluginAgentLocalReverseTools.isToolResultReader(toolName)) {
                            put("truncated", stored.truncated)
                            if (stored.truncated) {
                                put("resultHandle", stored.handle)
                                put("nextOffset", stored.nextOffset)
                            }
                        }
                    }.toString()
                    currentRequest = currentRequest.copy(
                        localToolResultContext = if (workspaceTool) {
                            currentRequest.localToolResultContext
                        } else {
                            ScriptPluginAgentNativeHistory.appendToolContext(currentRequest.localToolResultContext, resultRecord)
                        },
                        workspaceToolResultContext = if (workspaceTool) {
                            ScriptPluginAgentNativeHistory.appendToolContext(currentRequest.workspaceToolResultContext, resultRecord)
                        } else {
                            currentRequest.workspaceToolResultContext
                        },
                        targetPluginId = if (workspaceTool) workspace?.pluginId.orEmpty() else currentRequest.targetPluginId,
                        nativeToolHistory = ScriptPluginAgentNativeHistory.appendNativeToolResult(
                            currentRequest.nativeToolHistory,
                            turn,
                            stored.modelContent
                        ),
                        nativeToolHistoryAfterCurrentUser = true,
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            ScriptPluginAgentNativeHistory.workRecord(
                                turn,
                                if (ScriptPluginAgentNativeHistory.toolResultIsError(result)) "工具调用失败：$toolName，请根据错误处理。"
                                else "已完成本地工具调用：$toolName"
                            )
                        )
                    )
                    updateProtocolTranscript(
                        ScriptPluginAgentProtocol.appendProtocolControlToolResult(
                            currentRequest.protocolTranscript,
                            toolName,
                            arguments,
                            stored.modelContent
                        )
                    )
                    attempt++
                    continue
                }
                if (turn.status.equals("search", ignoreCase = true)) {
                    cancellation.throwIfCancelled()
                    if (!config.webSearchEnabled) {
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "当前会话已关闭联网搜索，请在输入区快捷选项中开启后重试。",
                            draft = null,
                            progress = "联网搜索已关闭",
                            toolEvents = toolEvents.toList()
                        )
                    }
                    val query = turn.searchQuery.trim()
                    publishWorking("正在联网搜索: $query")
                    val event = beginToolEvent("search", "联网搜索", query)
                    val results = try {
                        ScriptPluginAgentWebSearch.search(query, cancellation)
                    } catch (error: Throwable) {
                        finishToolEvent(
                            event,
                            if (cancellation.isCancellation(error)) "interrupted" else "error",
                            error.message.orEmpty()
                        )
                        throw error
                    }
                    val searchFailed = ScriptPluginAgentWebSearch.isError(results)
                    if (searchFailed && !ScriptPluginAgentWebSearch.hasSearchFallback(results)) {
                        finishToolEvent(event, "error", results)
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = results.removePrefix(ScriptPluginAgentWebSearch.ERROR_PREFIX).trim()
                                .ifBlank { "联网搜索失败，请换一个关键词或直接补充资料。" },
                            draft = null,
                            progress = "联网搜索失败: $query",
                            searchQuery = query
                        )
                    }
                    val stored = finishToolEvent(event, if (searchFailed) "error" else "success", results)
                    activeParentMessageId = ScriptPluginAgentEventIds.toolGroup(turnId, event.parentAssistantMessageId)
                    currentRequest = currentRequest.copy(
                        searchContext = stored.modelContent,
                        nativeToolHistory = ScriptPluginAgentNativeHistory.appendNativeToolResult(
                            currentRequest.nativeToolHistory,
                            turn,
                            stored.modelContent
                        ),
                        nativeToolHistoryAfterCurrentUser = true,
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            ScriptPluginAgentNativeHistory.workRecord(turn, "已完成联网搜索：$query")
                        )
                    )
                    updateProtocolTranscript(
                        ScriptPluginAgentProtocol.appendProtocolControlToolResult(
                            currentRequest.protocolTranscript,
                            "search",
                            JSONObject().put("query", query),
                            stored.modelContent
                        )
                    )
                    attempt++
                    continue
                }
                if (turn.status.equals("mcp", ignoreCase = true)) {
                    cancellation.throwIfCancelled()
                    val clients = mcpClients
                        ?: return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "当前没有启用 MCP，无法调用这个工具。",
                            draft = null,
                            progress = "MCP 未启用"
                        )
                    val toolName = turn.mcpToolName.trim()
                    if (toolName.isBlank()) {
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "模型没有提供 MCP 工具名称，无法继续调用。",
                            draft = null,
                            progress = "MCP 工具名称为空",
                            toolEvents = toolEvents.toList()
                        )
                    }
                    val arguments = runCatching {
                        JSONObject(turn.mcpArguments.ifBlank { "{}" })
                    }.getOrElse {
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "MCP 工具参数不是合法 JSON，无法继续调用。",
                            draft = null,
                            progress = "MCP 参数解析失败: $toolName",
                            toolEvents = toolEvents.toList()
                        )
                    }
                    publishWorking("正在调用 MCP 工具: $toolName")
                    val event = beginToolEvent("mcp", toolName, arguments.toString())
                    val result = try {
                        clients.callTool(toolName, arguments)
                    } catch (error: Throwable) {
                        if (cancellation.isCancellation(error)) {
                            finishToolEvent(event, "interrupted", error.message.orEmpty())
                            throw error
                        }
                        JSONObject().apply {
                            put("isError", true)
                            put("message", error.message ?: error.javaClass.simpleName)
                        }.toString()
                    }
                    val stored = finishToolEvent(event, if (ScriptPluginAgentNativeHistory.toolResultIsError(result)) "error" else "success", result)
                    activeParentMessageId = ScriptPluginAgentEventIds.toolGroup(turnId, event.parentAssistantMessageId)
                    val resultRecord = JSONObject().apply {
                        put("tool", toolName)
                        put("arguments", arguments)
                        put("result", runCatching { JSONObject(stored.modelContent) }.getOrElse { stored.modelContent })
                        put("truncated", stored.truncated)
                        if (stored.truncated) {
                            put("resultHandle", stored.handle)
                            put("nextOffset", stored.nextOffset)
                        }
                    }.toString()
                    currentRequest = currentRequest.copy(
                        mcpResultContext = ScriptPluginAgentNativeHistory.appendToolContext(currentRequest.mcpResultContext, resultRecord),
                        nativeToolHistory = ScriptPluginAgentNativeHistory.appendNativeToolResult(
                            currentRequest.nativeToolHistory,
                            turn,
                            stored.modelContent
                        ),
                        nativeToolHistoryAfterCurrentUser = true,
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            ScriptPluginAgentNativeHistory.workRecord(turn, if (ScriptPluginAgentNativeHistory.toolResultIsError(result)) {
                                "MCP 工具调用失败：$toolName。不能假定远端未执行，不要盲目重试有副作用的工具。"
                            } else "已完成 MCP 工具调用：$toolName")
                        )
                    )
                    updateProtocolTranscript(
                        ScriptPluginAgentProtocol.appendProtocolControlToolResult(
                            currentRequest.protocolTranscript,
                            toolName,
                            arguments,
                            stored.modelContent
                        )
                    )
                    attempt++
                    continue
                }
                if (turn.status.equals("read_file", ignoreCase = true)) {
                    cancellation.throwIfCancelled()
                    val path = turn.filePath.trim()
                    if (path.isBlank()) {
                        return@runCatching ScriptPluginAgentTurn(
                            status = "clarify",
                            reply = "模型没有提供要读取的文件路径。",
                            draft = null,
                            progress = "本地文件路径为空"
                        )
                    }
                    publishWorking("正在读取文件: $path")
                    val event = beginToolEvent("file", "读取文件", path)
                    val localResult = try {
                        ScriptPluginAgentLocalFiles.readRequested(path, allowedLocalRoots)
                    } catch (error: Throwable) {
                        finishToolEvent(event, "error", error.message.orEmpty())
                        throw error
                    }
                    val stored = finishToolEvent(
                        event,
                        "success",
                        localResult.context.ifBlank {
                            localResult.notes.joinToString("；").ifBlank { "文件读取完成" }
                        }
                    )
                    activeParentMessageId = ScriptPluginAgentEventIds.toolGroup(turnId, event.parentAssistantMessageId)
                    currentRequest = currentRequest.copy(
                        localFileContext = ScriptPluginAgentNativeHistory.appendLocalContext(
                            currentRequest.localFileContext,
                            if (stored.truncated) stored.modelContent else localResult.context
                        ),
                        localImagePaths = (currentRequest.localImagePaths + localResult.imagePaths).distinct(),
                        nativeToolHistory = ScriptPluginAgentNativeHistory.appendNativeToolResult(
                            currentRequest.nativeToolHistory,
                            turn,
                            stored.modelContent
                        ),
                        nativeToolHistoryAfterCurrentUser = true,
                        agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                            currentRequest.agentWorkContext,
                            ScriptPluginAgentNativeHistory.workRecord(turn, "已读取本地路径：$path")
                        )
                    )
                    updateProtocolTranscript(
                        ScriptPluginAgentProtocol.appendProtocolImages(
                            ScriptPluginAgentProtocol.appendProtocolControlToolResult(
                                currentRequest.protocolTranscript,
                                "read_file",
                                JSONObject().put("path", path),
                                stored.modelContent
                            ),
                            localResult.imagePaths
                        )
                    )
                    attempt++
                    continue
                }
                if (!turn.status.equals("inspect", ignoreCase = true)) {
                    val activeWorkspace = workspace
                    if (turn.status.equals("workspace_done", ignoreCase = true)) {
                        if (activeWorkspace == null) {
                            workspaceCompletionFailure("本轮没有实际打开插件暂存工作区")?.let {
                                return@runCatching it
                            }
                            currentRequest = currentRequest.copy(
                                agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                                    currentRequest.agentWorkContext,
                                    "尚未调用插件工作区工具，不能结束文件修改。请先读取或创建目标插件工作区。"
                                )
                            )
                            publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                            attempt++
                            continue
                        }
                        val changeResult = runCatching { activeWorkspace.buildChange() }
                        val change = changeResult.getOrNull()
                        if (changeResult.isFailure) {
                            val failureReason = changeResult.exceptionOrNull()?.message.orEmpty()
                            workspaceCompletionFailure(failureReason.ifBlank { "当前 revision 未完成结束校验" })?.let {
                                return@runCatching it
                            }
                            currentRequest = currentRequest.copy(
                                agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                                    currentRequest.agentWorkContext,
                                    "插件工作区尚不能提交：$failureReason。请按错误继续修正或调用缺少的检查工具；完成后依次调用 workspace_status 和 show_diff(path=\".\")。"
                                )
                            )
                            publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                            attempt++
                            continue
                        }
                        if (change == null) {
                            return@runCatching turn.copy(
                                status = "answer",
                                reply = turn.reply.ifBlank { "插件工作区没有产生文件变更。" },
                                targetPluginId = activeWorkspace.pluginId,
                                taskGoal = currentRequest.lockedTaskGoal.ifBlank { turn.taskGoal },
                                toolEvents = toolEvents.toList(),
                                nativeToolHistory = currentRequest.nativeToolHistory
                            )
                        }
                        workspaceTransferred = true
                        return@runCatching turn.copy(
                            status = "workspace_ready",
                            draft = change.draft,
                            targetPluginId = change.pluginId,
                            diff = change.diff,
                            taskGoal = currentRequest.lockedTaskGoal.ifBlank { turn.taskGoal },
                            toolEvents = toolEvents.toList(),
                            nativeToolHistory = currentRequest.nativeToolHistory,
                            workspaceChange = change
                        )
                    }
                    if (activeWorkspace?.hasChanges() == true) {
                        workspaceCompletionFailure("当前 revision 尚未完成 workspace_status 和完整 show_diff")?.let {
                            return@runCatching it
                        }
                        currentRequest = currentRequest.copy(
                            agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                                currentRequest.agentWorkContext,
                                "插件工作区已有未提交变更。完成前必须依次调用 workspace_status 和 show_diff(path=\".\")，确认通过后返回 workspace_done；不能直接返回 ready、answer 或完整代码草稿。"
                            )
                        )
                        publish(ScriptPluginAgentStreamUpdate(phase = "assistant_reset"))
                        attempt++
                        continue
                    }
                    val targetId = if (turn.status.equals("delete", ignoreCase = true)) {
                        turn.targetPluginId
                    } else {
                        turn.targetPluginId.ifBlank {
                            val returnedDraftId = turn.draft?.pluginId.orEmpty()
                            if (turn.status.equals("ready", ignoreCase = true) &&
                                returnedDraftId.isNotBlank() &&
                                currentRequest.targetPluginId.isNotBlank() &&
                                !returnedDraftId.equals(currentRequest.targetPluginId, ignoreCase = true)
                            ) {
                                ""
                            } else {
                                currentRequest.targetPluginId
                            }
                        }
                    }
                    if (turn.status.equals("ready", ignoreCase = true) &&
                        targetId.isNotBlank() &&
                        currentRequest.existing == null &&
                        currentRequest.currentDraft == null
                    ) {
                        val event = beginToolEvent("plugin", "读取插件", targetId)
                        val existing = ScriptPluginAgentJson.readExistingPlugin(context, targetId)
                        if (existing != null) {
                            finishToolEvent(event, "success", "已读取 ${existing.pluginId}")
                            currentRequest = currentRequest.copy(
                                existing = existing,
                                targetPluginId = existing.pluginId
                            )
                            attempt++
                            continue
                        }
                        finishToolEvent(event, "error", "没有找到目标插件")
                    }
                    val fixedDraft = turn.draft?.let { draft ->
                        if (targetId.isNotBlank()) draft.copy(pluginId = targetId) else draft
                    }
                    val actualDiff = fixedDraft?.let { draft ->
                        ScriptPluginAgentDiff.between(
                            currentRequest.currentDraft ?: currentRequest.existing?.asDraft(),
                            draft
                        )
                    }.orEmpty()
                    return@runCatching turn.copy(
                        draft = fixedDraft,
                        targetPluginId = targetId,
                        progress = turn.progress,
                        diff = actualDiff,
                        taskGoal = currentRequest.lockedTaskGoal.ifBlank { turn.taskGoal },
                        toolEvents = toolEvents.toList(),
                        nativeToolHistory = currentRequest.nativeToolHistory
                    )
                }
                val event = beginToolEvent("plugin", "读取插件", turn.targetPluginId)
                val existing = ScriptPluginAgentJson.readExistingPlugin(context, turn.targetPluginId)
                if (existing == null) {
                    finishToolEvent(event, "error", "没有找到目标插件")
                    return@runCatching ScriptPluginAgentTurn(
                        status = "clarify",
                        reply = "没有找到要修改的插件，请告诉我插件列表中的准确名称。",
                        draft = null,
                        progress = "目标插件未找到",
                        toolEvents = toolEvents.toList()
                    )
                }
                finishToolEvent(event, "success", "已读取 ${existing.pluginId}")
                currentRequest = currentRequest.copy(
                    existing = existing,
                    targetPluginId = existing.pluginId,
                    agentWorkContext = ScriptPluginAgentNativeHistory.appendWorkContext(
                        currentRequest.agentWorkContext,
                        ScriptPluginAgentNativeHistory.workRecord(turn, "已读取现有插件：${existing.pluginId}")
                    )
                )
                attempt++
            }
            throw CancellationException("Agent 已中断")
        }.also { result ->
            val failure = result.exceptionOrNull()
            val keepForResume = failure != null &&
                !cancellation.isCancellation(failure) &&
                runCatching { workspace?.hasChanges() == true }.getOrDefault(false)
            if (!workspaceTransferred && !keepForResume) workspace?.close()
        }.onFailure {
            if (!cancellation.isCancellation(it)) {
                HLog.e("$TAG 插件生成失败: ${it.message}", it)
            }
        }
    }

}
