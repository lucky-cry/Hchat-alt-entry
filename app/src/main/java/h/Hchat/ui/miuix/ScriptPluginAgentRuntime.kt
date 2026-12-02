package h.Hchat.ui.miuix

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSession
import h.Hchat.hooks.items.script.agent.ScriptPluginAgentSessionStore
import java.util.LinkedHashSet

internal object ScriptPluginAgentRuntime {
private val sessions = java.util.concurrent.ConcurrentHashMap<String, ScriptPluginAgentSessionRuntimeState>()

@Volatile
private var resumeSessionId: String? = null

fun createSession(): ScriptPluginAgentSessionRuntimeState {
    return stateFor(ScriptPluginAgentSessionStore.newSession())
}

fun stateFor(session: ScriptPluginAgentSession): ScriptPluginAgentSessionRuntimeState {
    return sessions.computeIfAbsent(session.id) { ScriptPluginAgentSessionRuntimeState(session) }
}

fun consumeResumeSession(context: Context): ScriptPluginAgentSessionRuntimeState? {
    val id = resumeSessionId
    resumeSessionId = null
    if (id != null) {
        return sessions[id] ?: ScriptPluginAgentSessionStore.load(context, id)?.let(::stateFor)
    }
    val interrupted = ScriptPluginAgentSessionStore.list(context).firstOrNull { session ->
        val checkpoint = session.resumeState?.takeIf { it.autoOpen } ?: return@firstOrNull false
        session.messages.any { message ->
            message.turnId == checkpoint.turnId &&
                (message.status == "interrupted" || message.status == "error" ||
                    message.toolEvents.any { it.status == "interrupted" })
        }
    }
    return interrupted?.let(::stateFor)
}

fun resumeOnNextEntry(sessionId: String) {
    resumeSessionId = sessionId
}

fun snapshots(): List<ScriptPluginAgentSession> {
    return sessions.values
        .map { it.snapshot() }
        .filter { ScriptPluginAgentSessionStore.hasConversation(it.messages) }
}

fun isBusy(sessionId: String): Boolean {
    return sessions[sessionId]?.isBusy() == true
}

fun workingSessionIds(): Set<String> {
    return sessions.values
        .filter { it.isWorking() }
        .mapTo(LinkedHashSet()) { it.id }
}

fun updateMetadata(session: ScriptPluginAgentSession) {
    sessions[session.id]?.let { state ->
        state.title.value = session.title
        state.pinned.value = session.pinned
        state.locked.value = session.locked
        state.sortOrder.value = session.sortOrder
    }
}

fun remove(sessionId: String) {
    sessions.remove(sessionId)
    if (resumeSessionId == sessionId) resumeSessionId = null
}
}
