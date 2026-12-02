package h.Hchat.ui.miuix

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentAttachment
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentChatMessage
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentContext
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentMcpServer
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSettings
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentProfile
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentQuotedMessage
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSpeech
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentTextMerge
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

internal fun scriptPluginAgentRenderedMessages(
messages: List<ScriptPluginAgentChatMessage>
): List<ScriptPluginAgentRenderedMessage> {
val firstToolIndexByTurn = HashMap<String, Int>()
messages.forEachIndexed { index, message ->
    if (message.role == "tool" && message.turnId.isNotBlank()) {
        firstToolIndexByTurn.putIfAbsent(message.turnId, index)
    }
}
val eventsByTurn = messages.asSequence()
    .filter { it.role == "tool" && it.turnId.isNotBlank() }
    .groupBy { it.turnId }
    .mapValues { (_, groups) -> groups.flatMap { it.toolEvents }.distinctBy { it.id } }
return buildList {
    messages.forEachIndexed { index, message ->
        if (message.role != "tool" || message.turnId.isBlank()) {
            add(ScriptPluginAgentRenderedMessage(index, message))
            return@forEachIndexed
        }
        if (firstToolIndexByTurn[message.turnId] != index) return@forEachIndexed
        val events = eventsByTurn[message.turnId].orEmpty()
        val hasPending = events.any { it.status == "queued" || it.status == "running" }
        val wasInterrupted = events.any { it.status == "interrupted" }
        add(
            ScriptPluginAgentRenderedMessage(
                sourceIndex = index,
                message = message.copy(
                    toolEvents = events,
                    status = when {
                        hasPending -> "streaming"
                        wasInterrupted -> "interrupted"
                        else -> "complete"
                    },
                    completedAt = events.maxOfOrNull { it.finishedAt } ?: message.completedAt
                )
            )
        )
    }
}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScriptPluginAgentChatPage(
title: String,
messages: List<ScriptPluginAgentChatMessage>,
messageInput: String,
pendingAttachments: List<ScriptPluginAgentAttachment>,
pendingQuotedMessage: ScriptPluginAgentQuotedMessage?,
pendingMessages: List<ScriptPluginAgentPendingMessage>,
pendingMessagesExpanded: Boolean,
activeProfileName: String,
activeModel: String,
enabled: Boolean,
inputEnabled: Boolean,
generating: Boolean,
contextCompacting: Boolean,
workingStartedAt: Long,
workingLabel: String,
showWorking: Boolean,
pendingConfirmationLabel: String?,
onMessageInputChange: (String) -> Unit,
onSend: () -> Unit,
onQueue: () -> Unit,
onCancel: () -> Unit,
onAttach: () -> Unit,
onRemoveAttachment: (String) -> Unit,
onClearQuotedMessage: () -> Unit,
onPendingMessagesExpandedChange: (Boolean) -> Unit,
onEditPendingMessage: (Long) -> Unit,
onDeletePendingMessage: (Long) -> Unit,
onSendPendingMessageNow: (Long) -> Unit,
onOpenProfilePicker: () -> Unit,
onOpenModelPicker: () -> Unit,
onOpenQuickOptions: () -> Unit,
onOpenPendingConfirmation: () -> Unit,
onCompact: () -> Unit,
onOpenHistory: () -> Unit,
onOpenConfig: () -> Unit,
onEditAndResend: (Int) -> Unit,
onQuoteMessage: (Int) -> Unit,
onContinueMessage: (Int) -> Unit,
onRegenerateMessage: (Int) -> Unit,
onRollback: (String) -> Unit,
onDeleteMessage: (Int) -> Unit,
onCreateBranch: (Int) -> Unit,
onBack: () -> Unit
) {
val context = LocalContext.current
val scope = rememberCoroutineScope()
val listState = rememberLazyListState()
val scrollBehavior = MiuixScrollBehavior()
val imeVisible = WindowInsets.isImeVisible
var actionMessageId by remember { mutableStateOf<String?>(null) }
var infoMessageId by remember { mutableStateOf<String?>(null) }
var showScrollToBottom by remember { mutableStateOf(false) }
var autoFollowOutput by remember { mutableStateOf(true) }
var previousRenderedMessageCount by remember { mutableStateOf(-1) }
val actionMessage = actionMessageId?.let { id -> messages.firstOrNull { it.id == id } }
val infoMessage = infoMessageId?.let { id -> messages.firstOrNull { it.id == id } }
val renderedMessages = remember(messages) {
    scriptPluginAgentRenderedMessages(messages)
}
var showTerminal by remember { mutableStateOf(false) }
if (showTerminal) {
    ScriptPluginAgentTerminalDialog(onDismiss = { showTerminal = false })
}

fun consumeActionMessageIndex(): Int? {
    val messageId = actionMessageId
    actionMessageId = null
    return messageId?.let { id -> messages.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
}

DisposableEffect(context) {
    val window = findAgentActivity(context)?.window
    val originalSoftInputMode = window?.attributes?.softInputMode
    if (window != null && originalSoftInputMode != null) {
        val state = originalSoftInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE
        window.setSoftInputMode(state or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }
    onDispose {
        if (window != null && originalSoftInputMode != null) {
            window.setSoftInputMode(originalSoftInputMode)
        }
    }
}

if (actionMessage != null) {
    ScriptPluginAgentMessageMenu(
        message = actionMessage,
        onDismiss = { actionMessageId = null },
        onCopy = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("插件 Agent 消息", actionMessage.content))
            Toast.makeText(context, "消息已复制", Toast.LENGTH_SHORT).show()
            actionMessageId = null
        },
        onReadAloud = {
            ScriptPluginAgentSpeech.speak(context, actionMessage.content)
            Toast.makeText(context, "开始朗读", Toast.LENGTH_SHORT).show()
            actionMessageId = null
        },
        onQuote = {
            val index = consumeActionMessageIndex()
            if (index != null) onQuoteMessage(index)
        },
        onRegenerate = if (actionMessage.role == "assistant" && actionMessage.status != "streaming") {
            {
                val index = consumeActionMessageIndex()
                if (index != null) onRegenerateMessage(index)
            }
        } else {
            null
        },
        onEditAndResend = if (actionMessage.role == "user") {
            {
                val index = consumeActionMessageIndex()
                if (index != null) onEditAndResend(index)
            }
        } else {
            null
        },
        onRollback = {
            val messageId = actionMessageId
            actionMessageId = null
            if (messageId != null) {
                val renderedIndex = renderedMessages.indexOfFirst { it.message.id == messageId }
                if (renderedIndex >= 0) listState.requestScrollToItem(renderedIndex)
                onRollback(messageId)
            }
        },
        onDelete = {
            val index = consumeActionMessageIndex()
            if (index != null) onDeleteMessage(index)
        },
        onCreateBranch = {
            val index = consumeActionMessageIndex()
            if (index != null) onCreateBranch(index)
        },
        onInfo = {
            infoMessageId = actionMessageId
            actionMessageId = null
        }
    )
}
if (infoMessage != null) {
    ScriptPluginAgentMessageInfoDialog(
        message = infoMessage,
        onDismiss = { infoMessageId = null }
    )
}
LaunchedEffect(renderedMessages.size) {
    val previousCount = previousRenderedMessageCount
    previousRenderedMessageCount = renderedMessages.size
    if (messages.isNotEmpty()) {
        autoFollowOutput = true
        if (previousCount >= 0 && renderedMessages.size < previousCount) {
            listState.requestScrollToItem(renderedMessages.size)
        } else {
            delay(80L)
            listState.animateScrollToLatest(renderedMessages.size)
        }
    }
}
LaunchedEffect(
    messages.lastOrNull()?.content,
    messages.lastOrNull()?.reasoning,
    messages.lastOrNull()?.toolEvents?.size,
    messages.lastOrNull()?.progress
) {
    if (messages.isNotEmpty() && autoFollowOutput) {
        delay(40L)
        listState.scrollToLatest(renderedMessages.size)
    }
}
LaunchedEffect(listState, messages.isNotEmpty()) {
    snapshotFlow { listState.isScrollInProgress to listState.isNearBottom() }.collect { (scrolling, atBottom) ->
        if (atBottom) autoFollowOutput = true
        else if (scrolling) autoFollowOutput = false
        showScrollToBottom = !atBottom && messages.isNotEmpty()
    }
}
LaunchedEffect(imeVisible) {
    if (imeVisible && autoFollowOutput && messages.isNotEmpty()) {
        delay(180L)
        listState.scrollToLatest(renderedMessages.size)
    }
}
LaunchedEffect(contextCompacting) {
    if (contextCompacting && !generating && messages.isNotEmpty()) {
        autoFollowOutput = true
        delay(40L)
        listState.animateScrollToLatest(renderedMessages.size)
    }
}
PageScaffold(
    title = title.ifBlank { "插件 Agent" },
    largeTitle = "",
    scrollBehavior = scrollBehavior,
    onBack = onBack,
    topBarActions = {
        Image(
            imageVector = NavIcons.Terminal,
            contentDescription = "Ubuntu 终端",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
            modifier = Modifier.size(24.dp).responsiveTap(onClick = { showTerminal = true })
        )
        Image(
            imageVector = NavIcons.Compact,
            contentDescription = "压缩上下文",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
            modifier = Modifier.padding(start = 14.dp).size(24.dp).responsiveTap(onClick = onCompact)
        )
        Image(
            imageVector = NavIcons.History,
            contentDescription = "会话历史",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
            modifier = Modifier.padding(start = 14.dp).size(24.dp).responsiveTap(onClick = onOpenHistory)
        )
        Image(
            imageVector = NavIcons.Settings,
            contentDescription = "Agent 配置",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurface),
            modifier = Modifier.padding(start = 14.dp).size(24.dp).responsiveTap(onClick = onOpenConfig)
        )
    },
) { padding ->
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                state = listState,
                verticalArrangement = Arrangement.Bottom,
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = 8.dp
                )
            ) {
                if (messages.isEmpty()) {
                    item {
                        Text(
                            text = "开始一个新会话",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    renderedMessages.forEach { rendered ->
                        val index = rendered.sourceIndex
                        val message = rendered.message
                        item(key = message.id) {
                            ScriptPluginAgentMessageBlock(
                                message = message,
                                showWorking = showWorking && index == messages.lastIndex,
                                workingStartedAt = workingStartedAt,
                                workingLabel = workingLabel,
                                longPressEnabled = enabled && message.role != "tool",
                                onLongPress = { actionMessageId = message.id },
                                onContinue = if (
                                    !generating &&
                                    (message.status == "interrupted" || message.status == "error") &&
                                    messages.drop(index + 1).none { it.role == "user" }
                                ) {
                                    { onContinueMessage(index) }
                                } else null,
                                onRetry = if (
                                    !generating && message.role == "assistant" &&
                                    (message.status == "interrupted" || message.status == "error")
                                ) {
                                    { onRegenerateMessage(index) }
                                } else null
                            )
                        }
                    }
                    if (contextCompacting && !generating) {
                        item(key = "agent-context-compaction") {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                ScriptPluginAgentWorkingIndicator(
                                    startedAt = workingStartedAt,
                                    label = workingLabel
                                )
                            }
                        }
                    }
                    item(key = "agent-message-tail") {
                        Spacer(modifier = Modifier.height(1.dp))
                    }
                }
            }
            if (showScrollToBottom && messages.isNotEmpty()) {
                Image(
                    imageVector = NavIcons.MoveDown,
                    contentDescription = "回到底部",
                    colorFilter = ColorFilter.tint(Color.White),
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 8.dp)
                        .size(36.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MiuixTheme.colorScheme.primary)
                        .clickable {
                            showScrollToBottom = false
                            autoFollowOutput = true
                            scope.launch { listState.animateScrollToLatest(renderedMessages.size) }
                        }
                        .padding(7.dp)
                )
            }
        }
        if (pendingConfirmationLabel != null) {
            ScriptPluginAgentPendingConfirmationBar(
                label = pendingConfirmationLabel,
                onClick = onOpenPendingConfirmation
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth()
                .padding(bottom = padding.calculateBottomPadding())
        ) {
            ScriptPluginAgentComposer(
                value = messageInput,
                attachments = pendingAttachments,
                quotedMessage = pendingQuotedMessage,
                pendingMessages = pendingMessages,
                pendingMessagesExpanded = pendingMessagesExpanded,
                activeProfileName = activeProfileName,
                activeModel = activeModel,
                enabled = inputEnabled,
                generating = generating || contextCompacting,
                onValueChange = onMessageInputChange,
                onSend = onSend,
                onQueue = onQueue,
                onCancel = onCancel,
                onAttach = onAttach,
                onRemoveAttachment = onRemoveAttachment,
                onClearQuotedMessage = onClearQuotedMessage,
                onPendingMessagesExpandedChange = onPendingMessagesExpandedChange,
                onEditPendingMessage = onEditPendingMessage,
                onDeletePendingMessage = onDeletePendingMessage,
                onSendPendingMessageNow = onSendPendingMessageNow,
                onOpenProfilePicker = onOpenProfilePicker,
                onOpenModelPicker = onOpenModelPicker,
                onOpenQuickOptions = onOpenQuickOptions
            )
        }
    }
}
}

@Composable
internal fun ScriptPluginAgentAlwaysAllowRow(
checked: Boolean,
summary: String,
onCheckedChange: (Boolean) -> Unit
) {
SwitchRow(
    checked = checked,
    title = "始终允许",
    summary = summary,
    onCheckedChange = onCheckedChange
)
}

@Composable
internal fun ScriptPluginAgentPendingConfirmationBar(label: String, onClick: () -> Unit) {
Row(
    modifier = Modifier.fillMaxWidth()
        .background(MiuixTheme.colorScheme.surfaceVariant)
        .responsiveTap(onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Image(
        imageVector = NavIcons.Modules,
        contentDescription = null,
        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.primary),
        modifier = Modifier.size(20.dp)
    )
    Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
        Text(
            text = "待确认的插件修改",
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = label,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    Text(
        text = "查看 Diff",
        color = MiuixTheme.colorScheme.primary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 10.dp)
    )
}
}

internal suspend fun LazyListState.animateScrollToLatest(index: Int) {
animateScrollToItem(index)
}

internal suspend fun LazyListState.scrollToLatest(index: Int) {
scrollToItem(index)
}

internal fun LazyListState.isNearBottom(thresholdPx: Int = 120): Boolean {
val info = layoutInfo
if (info.totalItemsCount == 0) return true
val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return true
if (lastVisible.index < info.totalItemsCount - 1) return false
return lastVisible.offset + lastVisible.size <= info.viewportEndOffset + thresholdPx
}

@Composable
internal fun ScriptPluginAgentMessageBlock(
message: ScriptPluginAgentChatMessage,
showWorking: Boolean,
workingStartedAt: Long,
workingLabel: String,
longPressEnabled: Boolean,
onLongPress: () -> Unit,
onContinue: (() -> Unit)?,
onRetry: (() -> Unit)?
) {
if (message.phase == "assistant_tool_call" && message.content.isBlank()) return
val context = LocalContext.current
val waitingForReply = message.role == "assistant" &&
    message.status == "streaming" &&
    message.content.isBlank()
if (waitingForReply && !showWorking && message.reasoning.isBlank() && message.toolEvents.isEmpty()) return
val longPressModifier = Modifier.agentMessageLongPress(
    key = message.id.hashCode().toLong(),
    enabled = longPressEnabled,
    onLongPress = onLongPress
)
if (message.role == "user") {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Box(
            modifier = Modifier
                .then(longPressModifier)
                .clip(RoundedCornerShape(18.dp))
                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Column {
                message.quotedMessage?.let { quoted ->
                    ScriptPluginAgentQuotedMessagePreview(
                        quotedMessage = quoted,
                        maxLines = 3,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Text(text = message.content, color = MiuixTheme.colorScheme.onSurface, fontSize = 14.sp)
                if (message.attachments.isNotEmpty()) {
                    Text(
                        text = message.attachments.joinToString("\n") { "附件: ${it.name}" },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
} else {
    Column(
        modifier = Modifier.fillMaxWidth().then(longPressModifier)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        if (waitingForReply) {
            if (showWorking) {
                ScriptPluginAgentWorkingIndicator(
                    startedAt = workingStartedAt.takeIf { it > 0L } ?: message.createdAt,
                    label = workingLabel
                )
            }
        } else if (message.role == "tool") {
            Text(
                text = "工具调用",
                color = MiuixTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        ScriptPluginAgentReasoningGroup(message)
        ScriptPluginAgentToolGroup(message)
        if (message.role != "tool" && message.content.isBlank() && !waitingForReply) {
            Text(
                text = when (message.status) {
                    "interrupted" -> "已中断，尚未收到回复"
                    else -> "本轮没有返回可显示内容"
                },
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = if (message.toolEvents.isNotEmpty()) 8.dp else 4.dp)
            )
        } else if (message.role != "tool") {
            if (message.status == "streaming") {
                Text(
                    text = message.content,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else {
                MarkdownUi.Content(
                    context = context,
                    markdown = message.content,
                    contentPadding = PaddingValues(top = if (message.toolEvents.isNotEmpty()) 8.dp else 4.dp),
                    bodyFontSize = 14.sp,
                    onCopyCode = { code ->
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Agent 代码", code))
                        Toast.makeText(context, "代码已复制", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
        if (message.status == "interrupted" || message.status == "error") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (message.status == "interrupted") "已中断" else "请求失败",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                if (onContinue != null) {
                    TextButton(
                        text = "继续任务",
                        onClick = onContinue,
                        minWidth = 0.dp,
                        minHeight = 30.dp,
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
                if (onRetry != null) {
                    TextButton(
                        text = "重新开始",
                        onClick = onRetry,
                        minWidth = 0.dp,
                        minHeight = 30.dp,
                        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
        if (message.role != "tool" && message.diff.isNotBlank()) {
            ScriptPluginAgentDiffGroup("message:${message.createdAt}", message.diff)
        }
    }
}
}

internal fun isScriptPluginAgentControlPreview(content: String): Boolean {
return content.trim().startsWith("准备调用")
}

@Composable
internal fun ScriptPluginAgentWorkingIndicator(startedAt: Long, label: String = "") {
var elapsedSeconds by remember(startedAt) {
    mutableStateOf(((System.currentTimeMillis() - startedAt).coerceAtLeast(0L) / 1_000L))
}
LaunchedEffect(startedAt) {
    while (true) {
        elapsedSeconds = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L) / 1_000L
        delay(1_000L)
    }
}
val elapsedText = if (elapsedSeconds < 60L) {
    "${elapsedSeconds}s"
} else {
    "${elapsedSeconds / 60L}m ${elapsedSeconds % 60L}s"
}
Text(
    text = buildString {
        append("Working (").append(elapsedText).append(')')
        if (label.isNotBlank()) append(" · ").append(label)
    },
    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    fontSize = 13.sp,
    fontWeight = FontWeight.Medium
)
}

fun findAgentActivity(context: Context): Activity? {
var current: Context? = context
while (current is ContextWrapper) {
    if (current is Activity) return current
    current = current.baseContext
}
return current as? Activity
}

@Composable
internal fun ScriptPluginAgentReasoningGroup(message: ScriptPluginAgentChatMessage) {
val context = LocalContext.current
val reasoning = message.reasoning
if (reasoning.isEmpty()) return
var expanded by rememberSaveable(message.createdAt, "reasoning") {
    mutableStateOf(false)
}
val rotation by animateFloatAsState(
    targetValue = if (expanded) 90f else 0f,
    animationSpec = tween(220),
    label = "agentReasoningArrow"
)
Column(modifier = Modifier.fillMaxWidth().padding(top = 5.dp).animateContentSize()) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
            .responsiveTap(onClick = {
                expanded = !expanded
            })
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            imageVector = NavIcons.Expand,
            contentDescription = if (expanded) "收起思考过程" else "展开思考过程",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rotation }
        )
        Text(
            text = if (message.status == "streaming") "思考中" else "思考过程",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 7.dp)
        )
    }
    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(120))
    ) {
        MarkdownUi.Text(
            context = context,
            text = reasoning,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(start = 25.dp, bottom = 6.dp)
        )
    }
}
}

@Composable
internal fun ScriptPluginAgentQuotedMessagePreview(
quotedMessage: ScriptPluginAgentQuotedMessage,
maxLines: Int,
modifier: Modifier = Modifier,
onClear: (() -> Unit)? = null
) {
Row(
    modifier = modifier.fillMaxWidth()
        .clip(RoundedCornerShape(4.dp))
        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.05f))
        .padding(start = 8.dp, top = 6.dp, end = if (onClear == null) 8.dp else 4.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = if (quotedMessage.role == "assistant") "引用 Agent" else "引用用户",
            color = MiuixTheme.colorScheme.primary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = quotedMessage.content,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 11.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
    if (onClear != null) {
        Image(
            imageVector = NavIcons.Close,
            contentDescription = "取消引用",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.padding(start = 6.dp).size(24.dp)
                .clip(RoundedCornerShape(4.dp))
                .clickable(onClick = onClear)
                .padding(5.dp)
        )
    }
}
}

@Composable
internal fun ScriptPluginAgentMessageMenu(
message: ScriptPluginAgentChatMessage,
onDismiss: () -> Unit,
onCopy: () -> Unit,
onReadAloud: () -> Unit,
onQuote: () -> Unit,
onRegenerate: (() -> Unit)?,
onEditAndResend: (() -> Unit)?,
onRollback: () -> Unit,
onDelete: () -> Unit,
onCreateBranch: () -> Unit,
onInfo: () -> Unit
) {
WindowDialog(
    show = true,
    title = "消息操作",
    onDismissRequest = onDismiss,
    content = {
        Column {
            ScriptPluginAgentMessageActionRow(NavIcons.Copy, "复制消息", onCopy)
            InsetDivider()
            ScriptPluginAgentMessageActionRow(NavIcons.Volume, "朗读消息", onReadAloud)
            InsetDivider()
            ScriptPluginAgentMessageActionRow(NavIcons.Quote, "引用消息", onQuote)
            if (onRegenerate != null) {
                InsetDivider()
                ScriptPluginAgentMessageActionRow(NavIcons.Refresh, "重新生成", onRegenerate)
            }
            if (onEditAndResend != null) {
                InsetDivider()
                ScriptPluginAgentMessageActionRow(NavIcons.Edit, "编辑并重发", onEditAndResend)
            }
            InsetDivider()
            ScriptPluginAgentMessageActionRow(NavIcons.History, "回滚到此处", onRollback)
            InsetDivider()
            ScriptPluginAgentMessageActionRow(NavIcons.Delete, "删除", onDelete)
            InsetDivider()
            ScriptPluginAgentMessageActionRow(NavIcons.Branch, "创建分支", onCreateBranch)
            InsetDivider()
            ScriptPluginAgentMessageActionRow(NavIcons.Info, "信息", onInfo)
            if (message.content.isBlank()) {
                Text(
                    text = "当前消息没有正文",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
)
}

@Composable
internal fun ScriptPluginAgentMessageActionRow(
icon: ImageVector,
text: String,
onClick: () -> Unit
) {
Row(
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
        .responsiveTap(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Image(
        imageVector = icon,
        contentDescription = null,
        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
        modifier = Modifier.size(22.dp)
    )
    Text(
        text = text,
        color = MiuixTheme.colorScheme.onSurface,
        fontSize = 14.sp,
        modifier = Modifier.padding(start = 14.dp)
    )
}
}

@Composable
internal fun ScriptPluginAgentMessageInfoDialog(
message: ScriptPluginAgentChatMessage,
onDismiss: () -> Unit
) {
val status = when (message.status) {
    "streaming" -> "生成中"
    "interrupted" -> "已中断"
    "error" -> "请求失败"
    else -> "已完成"
}
WindowDialog(
    show = true,
    title = "消息信息",
    onDismissRequest = onDismiss,
    content = {
        Column {
            InfoRow(
                "角色",
                when (message.role) {
                    "user" -> "用户"
                    "tool" -> "工具"
                    else -> "Agent"
                }
            )
            InsetDivider()
            InfoRow("时间", scheduledTaskTimeText(message.createdAt))
            InsetDivider()
            InfoRow("状态", status)
            InsetDivider()
            InfoRow("字符数", message.content.length.toString())
            InsetDivider()
            InfoRow(
                "Token 估算",
                ScriptPluginAgentContext.estimateTokens("", listOf(message), null).toString()
            )
            if (message.attachments.isNotEmpty()) {
                InsetDivider()
                InfoRow("附件", message.attachments.size.toString())
            }
            TextButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
        }
    }
)
}

internal fun mergeScriptPluginAgentProgress(current: String, next: String): String {
val cleanNext = next.trim()
return cleanNext.ifBlank { current }
}

internal fun mergeScriptPluginAgentReply(current: String, incoming: String): String {
if (incoming.isBlank()) return current
return ScriptPluginAgentTextMerge.mergeReply(current, incoming)
}

internal fun Modifier.agentMessageLongPress(
key: Long,
enabled: Boolean,
onLongPress: () -> Unit
): Modifier = pointerInput(key, enabled) {
if (!enabled) return@pointerInput
awaitEachGesture {
    val down = awaitFirstDown(
        requireUnconsumed = false,
        pass = PointerEventPass.Initial
    )
    val releasedOrMoved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
                ?: return@withTimeoutOrNull true
            if (!change.pressed) return@withTimeoutOrNull true
            if (
                abs(change.position.x - down.position.x) > viewConfiguration.touchSlop ||
                abs(change.position.y - down.position.y) > viewConfiguration.touchSlop
            ) {
                return@withTimeoutOrNull true
            }
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }
    if (releasedOrMoved == null) {
        onLongPress()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            change?.consume()
            if (change == null || !change.pressed) break
        }
    }
}
}

@Composable
internal fun ScriptPluginAgentQuickProfileDialog(
profiles: List<ScriptPluginAgentProfile>,
activeProfileId: String,
onSelected: (ScriptPluginAgentProfile) -> Unit,
onDismiss: () -> Unit
) {
WindowDialog(
    show = true,
    title = "切换模型配置",
    onDismissRequest = onDismiss,
    content = {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            profiles.forEach { profile ->
                item(key = profile.id) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onSelected(profile) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = profile.name,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = profile.config.model.ifBlank { "未设置模型" },
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (profile.id == activeProfileId) {
                            Text(
                                text = "当前",
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
)
}

@Composable
internal fun ScriptPluginAgentQuickOptionsDialog(
webSearchEnabled: Boolean,
workspaceWriteApprovalMode: String,
promptCacheMode: String,
endpointMode: String,
model: String,
reasoningEffort: String,
onReasoningEffortChanged: (String) -> Unit,
mcpServers: List<ScriptPluginAgentMcpServer>,
onWebSearchChanged: (Boolean) -> Unit,
onWorkspaceWriteApprovalChanged: (String) -> Unit,
onPromptCacheModeChanged: (String) -> Unit,
onMcpChanged: (String, Boolean) -> Unit,
onOpenSkills: () -> Unit,
onDismiss: () -> Unit
) {
WindowDialog(
    show = true,
    title = "快捷选项",
    onDismissRequest = onDismiss,
    content = {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            ScriptPluginAgentReasoningRow(
                endpointMode = endpointMode,
                model = model,
                effort = reasoningEffort,
                onValueChanged = onReasoningEffortChanged
            )
            InsetDivider()
            SwitchRow(
                checked = webSearchEnabled,
                title = "联网搜索",
                summary = if (webSearchEnabled) "允许 Agent 按需查询公开资料" else "已关闭，Agent 不会发起搜索",
                onCheckedChange = onWebSearchChanged
            )
            InsetDivider()
            PopupChoiceRow(
                title = "插件文件修改确认",
                summary = if (workspaceWriteApprovalMode == ScriptPluginAgentSettings.WRITE_APPROVAL_ASK) {
                    "每次询问工具写入和最终提交"
                } else {
                    "始终允许并自动提交"
                },
                options = listOf(
                    PopupChoice("每次询问", ScriptPluginAgentSettings.WRITE_APPROVAL_ASK),
                    PopupChoice("始终允许", ScriptPluginAgentSettings.WRITE_APPROVAL_ALWAYS_ALLOW)
                ),
                currentValue = workspaceWriteApprovalMode,
                onValueChanged = onWorkspaceWriteApprovalChanged
            )
            InsetDivider()
            PopupChoiceRow(
                title = "提示缓存",
                summary = promptCacheModeSummary(promptCacheMode, endpointMode),
                options = promptCacheModeChoices(),
                currentValue = promptCacheMode,
                onValueChanged = onPromptCacheModeChanged
            )
            InsetDivider()
            ActionRow("Skill 管理", "启用技能、编辑指南或从文件导入") { onOpenSkills() }
            if (mcpServers.isNotEmpty()) {
                InsetDivider()
                Text(
                    text = "MCP 服务器",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                mcpServers.forEachIndexed { index, server ->
                    if (index > 0) InsetDivider()
                    SwitchRow(
                        checked = server.enabled,
                        title = server.name.ifBlank { "MCP ${index + 1}" },
                        summary = server.endpoint.ifBlank { "未配置 Endpoint" },
                        onCheckedChange = { onMcpChanged(server.id, it) }
                    )
                }
            } else {
                Text(
                    text = "暂无 MCP 服务器，请先在 Agent 配置中添加。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
)
}

@Composable
internal fun ScriptPluginAgentPendingMessagePanel(
messages: List<ScriptPluginAgentPendingMessage>,
expanded: Boolean,
onExpandedChange: (Boolean) -> Unit,
onEdit: (Long) -> Unit,
onDelete: (Long) -> Unit,
onSendNow: (Long) -> Unit
) {
if (messages.isEmpty()) return
Column(
    modifier = Modifier.fillMaxWidth()
        .padding(start = 10.dp, top = 8.dp, end = 10.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(MiuixTheme.colorScheme.secondaryVariant)
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onExpandedChange(!expanded) }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "待发送 ${messages.size}",
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Image(
            imageVector = if (expanded) NavIcons.MoveUp else NavIcons.MoveDown,
            contentDescription = if (expanded) "收起待发送消息" else "展开待发送消息",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.size(18.dp)
        )
    }
    if (expanded) {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp)) {
            messages.forEachIndexed { index, message ->
                item(key = message.id) {
                    if (index > 0) InsetDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = buildString {
                                if (message.quotedMessage != null) append("引用 · ")
                                append(message.content.ifBlank { "${message.attachments.size} 个附件" })
                            },
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        ScriptPluginAgentPendingMessageAction(
                            icon = NavIcons.Edit,
                            description = "编辑待发送消息"
                        ) { onEdit(message.id) }
                        ScriptPluginAgentPendingMessageAction(
                            icon = NavIcons.Send,
                            description = "立即发送"
                        ) { onSendNow(message.id) }
                        ScriptPluginAgentPendingMessageAction(
                            icon = NavIcons.Delete,
                            description = "删除待发送消息"
                        ) { onDelete(message.id) }
                    }
                }
            }
        }
    }
}
}

@Composable
internal fun ScriptPluginAgentPendingMessageAction(
icon: ImageVector,
description: String,
onClick: () -> Unit
) {
Image(
    imageVector = icon,
    contentDescription = description,
    colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
    modifier = Modifier.padding(start = 4.dp).size(26.dp)
        .clip(RoundedCornerShape(4.dp))
        .clickable(onClick = onClick)
        .padding(5.dp)
)
}

@Composable
internal fun ScriptPluginAgentQuickChoice(
label: String,
value: String,
enabled: Boolean,
modifier: Modifier = Modifier,
onClick: () -> Unit
) {
Row(
    modifier = modifier.height(28.dp)
        .clip(RoundedCornerShape(6.dp))
        .background(MiuixTheme.colorScheme.secondaryVariant)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 8.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Text(
        text = "$label · $value",
        color = if (enabled) {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        } else {
            MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
        },
        fontSize = 11.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f)
    )
    Image(
        imageVector = NavIcons.MoveDown,
        contentDescription = null,
        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
        modifier = Modifier.padding(start = 3.dp).size(14.dp)
    )
}
}

@Composable
internal fun ScriptPluginAgentComposer(
value: String,
attachments: List<ScriptPluginAgentAttachment>,
quotedMessage: ScriptPluginAgentQuotedMessage?,
pendingMessages: List<ScriptPluginAgentPendingMessage>,
pendingMessagesExpanded: Boolean,
activeProfileName: String,
activeModel: String,
enabled: Boolean,
generating: Boolean,
onValueChange: (String) -> Unit,
onSend: () -> Unit,
onQueue: () -> Unit,
onCancel: () -> Unit,
onAttach: () -> Unit,
onRemoveAttachment: (String) -> Unit,
onClearQuotedMessage: () -> Unit,
onPendingMessagesExpandedChange: (Boolean) -> Unit,
onEditPendingMessage: (Long) -> Unit,
onDeletePendingMessage: (Long) -> Unit,
onSendPendingMessageNow: (Long) -> Unit,
onOpenProfilePicker: () -> Unit,
onOpenModelPicker: () -> Unit,
onOpenQuickOptions: () -> Unit
) {
val canSend = value.isNotBlank() || attachments.isNotEmpty()
val actionEnabled = enabled && canSend
val actionBackground = MiuixTheme.colorScheme.primary
val actionTint = Color.White
Column(
    modifier = Modifier.fillMaxWidth()
        .background(MiuixTheme.colorScheme.background.copy(alpha = 0.96f))
) {
    quotedMessage?.let { quoted ->
        ScriptPluginAgentQuotedMessagePreview(
            quotedMessage = quoted,
            maxLines = 1,
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp),
            onClear = onClearQuotedMessage
        )
    }
    ScriptPluginAgentPendingMessagePanel(
        messages = pendingMessages,
        expanded = pendingMessagesExpanded,
        onExpandedChange = onPendingMessagesExpandedChange,
        onEdit = onEditPendingMessage,
        onDelete = onDeletePendingMessage,
        onSendNow = onSendPendingMessageNow
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 8.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ScriptPluginAgentQuickChoice(
            label = "配置",
            value = activeProfileName.ifBlank { "默认配置" },
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onOpenProfilePicker
        )
        ScriptPluginAgentQuickChoice(
            label = "模型",
            value = activeModel.ifBlank { "未设置" },
            enabled = enabled,
            modifier = Modifier.weight(1f),
            onClick = onOpenModelPicker
        )
        Image(
            imageVector = NavIcons.Settings,
            contentDescription = "快捷选项",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MiuixTheme.colorScheme.secondaryVariant)
                .clickable(enabled = enabled, onClick = onOpenQuickOptions)
                .padding(6.dp)
        )
    }
    if (attachments.isNotEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(start = 12.dp, top = 8.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            attachments.forEach { attachment ->
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .background(MiuixTheme.colorScheme.secondaryVariant)
                        .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = attachment.name,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.sizeIn(maxWidth = 180.dp)
                    )
                    Image(
                        imageVector = NavIcons.Close,
                        contentDescription = "移除附件",
                        colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
                        modifier = Modifier.padding(start = 4.dp).size(18.dp)
                            .responsiveTap(onClick = { onRemoveAttachment(attachment.path) })
                    )
                }
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.secondaryVariant)
            .padding(start = 8.dp, top = 9.dp, end = 12.dp, bottom = 9.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Image(
            imageVector = NavIcons.Attach,
            contentDescription = "添加附件",
            colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
            modifier = Modifier.padding(end = 8.dp, bottom = 1.dp).size(24.dp)
                .responsiveTap(onClick = onAttach)
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            minLines = 1,
            maxLines = 4,
            textStyle = TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = 14.sp),
            modifier = Modifier.weight(1f).align(Alignment.Top).heightIn(min = 34.dp),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isBlank()) {
                        Text(
                            text = "输入消息",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 14.sp
                        )
                    }
                    innerTextField()
                }
            }
        )
        if (generating) {
            Image(
                imageVector = NavIcons.Stop,
                contentDescription = "停止生成",
                colorFilter = ColorFilter.tint(Color(0xFFD93025)),
                modifier = Modifier.padding(start = 6.dp).size(30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color.White)
                    .clickable(onClick = onCancel)
                    .padding(7.dp)
            )
        }
        if (!generating || canSend) {
            Image(
                imageVector = if (generating) NavIcons.Add else NavIcons.Send,
                contentDescription = if (generating) "加入待发送队列" else "发送",
                colorFilter = ColorFilter.tint(actionTint),
                modifier = Modifier.padding(start = 6.dp)
                    .size(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(actionBackground)
                    .clickable(enabled = actionEnabled) {
                        if (generating) onQueue() else onSend()
                    }
                    .padding(7.dp)
            )
        }
    }
}
}
