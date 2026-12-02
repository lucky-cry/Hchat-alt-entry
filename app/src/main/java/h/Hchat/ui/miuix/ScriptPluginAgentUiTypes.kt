package h.Hchat.ui.miuix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentAttachment
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentChatMessage
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentCancellation
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentDraft
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSession
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSessionStore
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentQuotedMessage
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWorkspaceChange
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWorkspaceToolConfirmation
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentWorkspaceWriteDecision
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal data class ScriptPluginAgentPendingWrite(
val messageIndex: Int,
val draft: ScriptPluginAgentDraft,
val diff: String,
val isNewPlugin: Boolean,
val confirmsCreation: Boolean,
val risky: Boolean
)

internal data class ScriptPluginAgentPendingDelete(
val messageIndex: Int,
val pluginId: String,
val pluginName: String
)

internal data class ScriptPluginAgentPendingWorkspaceChange(
val messageIndex: Int,
val change: ScriptPluginAgentWorkspaceChange,
val isNewPlugin: Boolean,
val hasDeletedPaths: Boolean,
val risky: Boolean,
val applyError: String = ""
)

internal class ScriptPluginAgentWorkspaceToolApproval(
val confirmation: ScriptPluginAgentWorkspaceToolConfirmation
) {
private val decision = AtomicReference<ScriptPluginAgentWorkspaceWriteDecision?>(null)
private val latch = CountDownLatch(1)

fun resolve(value: ScriptPluginAgentWorkspaceWriteDecision) {
    if (decision.compareAndSet(null, value)) latch.countDown()
}

fun await(cancellation: ScriptPluginAgentCancellation): ScriptPluginAgentWorkspaceWriteDecision {
    while (!latch.await(200L, TimeUnit.MILLISECONDS)) cancellation.throwIfCancelled()
    cancellation.throwIfCancelled()
    return decision.get() ?: ScriptPluginAgentWorkspaceWriteDecision.CANCEL
}
}

internal data class ScriptPluginAgentPendingMessage(
val id: Long,
val content: String,
val attachments: List<ScriptPluginAgentAttachment>,
val quotedMessage: ScriptPluginAgentQuotedMessage?
)

internal data class ScriptPluginAgentRenderedMessage(
val sourceIndex: Int,
val message: ScriptPluginAgentChatMessage
)

internal class ScriptPluginAgentSessionRuntimeState(session: ScriptPluginAgentSession) {
val id = session.id
val title = mutableStateOf(session.title)
val createdAt = mutableStateOf(session.createdAt)
val messages = mutableStateOf(session.messages)
val draft = mutableStateOf(session.draft)
val targetPluginId = mutableStateOf(session.targetPluginId)
val workspaceSessionId = mutableStateOf(session.id)
val conversationSummary = mutableStateOf(session.conversationSummary)
val nativeToolHistory = mutableStateOf(session.nativeToolHistory)
val protocolTranscript = mutableStateOf(session.protocolTranscript)
val compactedMessageCount = mutableStateOf(session.compactedMessageCount)
val pinned = mutableStateOf(session.pinned)
val locked = mutableStateOf(session.locked)
val sortOrder = mutableStateOf(session.sortOrder)
val resumeState = mutableStateOf(session.resumeState)
val messageInput = mutableStateOf("")
val pendingAttachments = mutableStateOf<List<ScriptPluginAgentAttachment>>(emptyList())
val pendingQuotedMessage = mutableStateOf<ScriptPluginAgentQuotedMessage?>(null)
val pendingMessages = mutableStateOf<List<ScriptPluginAgentPendingMessage>>(emptyList())
val pendingMessagesExpanded = mutableStateOf(true)
val nextPendingMessageId = mutableStateOf(1L)
val generating = mutableStateOf(false)
val generationStartedAt = mutableStateOf(0L)
val generationHasVisibleReply = mutableStateOf(false)
val contextCompacting = mutableStateOf(false)
val contextCompactionStartedAt = mutableStateOf(0L)
val applyingFileOperation = mutableStateOf(false)
val pendingWrite = mutableStateOf<ScriptPluginAgentPendingWrite?>(null)
val pendingDelete = mutableStateOf<ScriptPluginAgentPendingDelete?>(null)
val pendingWorkspaceChange = mutableStateOf<ScriptPluginAgentPendingWorkspaceChange?>(null)
val pendingToolApproval = mutableStateOf<ScriptPluginAgentWorkspaceToolApproval?>(null)
val showPendingWorkspaceDialog = mutableStateOf(false)
val showPendingWriteDialog = mutableStateOf(false)
val showPendingDeleteDialog = mutableStateOf(false)
val showToolApprovalDialog = mutableStateOf(false)
val activeGenerationId = mutableStateOf("")
val activeAssistantIndex = mutableStateOf(-1)
val activeCancellation = mutableStateOf<ScriptPluginAgentCancellation?>(null)
private val lastSnapshotAt = AtomicLong(session.updatedAt)
private val checkpointSeq = AtomicLong(session.checkpointSeq)

fun snapshot(updatedAt: Long = nextSnapshotAt()): ScriptPluginAgentSession {
    val workspaceBelongsToSession = workspaceSessionId.value == id
    return ScriptPluginAgentSession(
        id = id,
        title = title.value,
        createdAt = createdAt.value,
        updatedAt = updatedAt,
        messages = messages.value,
        draft = draft.value.takeIf { workspaceBelongsToSession },
        targetPluginId = targetPluginId.value.takeIf { workspaceBelongsToSession }.orEmpty(),
        conversationSummary = conversationSummary.value,
        nativeToolHistory = nativeToolHistory.value,
        protocolTranscript = protocolTranscript.value,
        compactedMessageCount = compactedMessageCount.value.coerceIn(0, messages.value.size),
        pinned = pinned.value,
        locked = locked.value,
        sortOrder = sortOrder.value,
        resumeState = resumeState.value,
        checkpointSeq = checkpointSeq.incrementAndGet()
    )
}

private fun nextSnapshotAt(): Long {
    return lastSnapshotAt.updateAndGet { previous ->
        maxOf(System.currentTimeMillis(), previous + 1L)
    }
}

fun isBusy(): Boolean {
    return isWorking() ||
        pendingToolApproval.value != null || pendingWorkspaceChange.value != null ||
        pendingWrite.value != null || pendingDelete.value != null
}

fun isWorking(): Boolean {
    return generating.value || contextCompacting.value || applyingFileOperation.value
}
}

internal class ScriptPluginAgentSessionCheckpointSaver(
context: Context,
private val state: ScriptPluginAgentSessionRuntimeState
) {
private val appContext = context.applicationContext ?: context
private val handler = Handler(Looper.getMainLooper())
private var scheduled = false
private var lastQueuedAt = 0L
private val saveRunnable = Runnable {
    scheduled = false
    persist()
}

fun schedule(force: Boolean = false) {
    val now = SystemClock.uptimeMillis()
    if (force || now - lastQueuedAt >= 600L) {
        handler.removeCallbacks(saveRunnable)
        scheduled = false
        persist()
        return
    }
    if (!scheduled) {
        scheduled = true
        handler.postDelayed(saveRunnable, (600L - (now - lastQueuedAt)).coerceAtLeast(1L))
    }
}

private fun persist() {
    if (!ScriptPluginAgentSessionStore.hasConversation(state.messages.value)) return
    lastQueuedAt = SystemClock.uptimeMillis()
    ScriptPluginAgentSessionStore.saveAsync(appContext, state.snapshot())
}
}
