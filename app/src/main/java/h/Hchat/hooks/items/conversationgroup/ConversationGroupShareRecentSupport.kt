package h.Hchat.hooks.items.conversationgroup

import android.database.Cursor
import android.database.MatrixCursor
import android.os.SystemClock
import h.Hchat.hooks.core.HookParam
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/** 分享“最近会话”查询展开与重入保护。 */
internal object ConversationGroupShareRecentSupport {
    private const val TAG = "[Hchat:ConversationGroup]"
    private const val ERROR_LOG_COOLDOWN_MS = 10_000L
    private val queryDepth = ThreadLocal<Int>()
    private val expanding = ThreadLocal<Boolean>()
    private val errorLogAt = AtomicLong(0L)

    fun flattenShareRecentCursor(
        rootCursor: Cursor,
        expandedCursor: Cursor?,
        groupedIds: Set<String>
    ): Cursor {
        val usernameIndex = rootCursor.getColumnIndex("username")
        if (usernameIndex < 0) {
            expandedCursor?.let { runCatching { it.close() } }
            return rootCursor
        }
        val rootTalkers = linkedSetOf<String>()
        while (rootCursor.moveToNext()) {
            rootCursor.getString(usernameIndex)
                ?.takeIf { it.isNotBlank() && !ConversationGroupRuntime.isVirtualTalker(it) }
                ?.let(rootTalkers::add)
        }
        val source = expandedCursor ?: rootCursor
        source.moveToPosition(-1)
        val sourceUsernameIndex = source.getColumnIndex("username")
        if (sourceUsernameIndex < 0) {
            rootCursor.moveToPosition(-1)
            expandedCursor?.let { runCatching { it.close() } }
            return rootCursor
        }
        val allowedTalkers = rootTalkers + groupedIds
        val columns = source.columnNames
        val rows = arrayListOf<Array<Any?>>()
        while (source.moveToNext()) {
            val talker = source.getString(sourceUsernameIndex).orEmpty()
            if (!ConversationGroupRuntime.isVirtualTalker(talker) && talker in allowedTalkers) {
                rows += Array(columns.size) { column -> ConversationGroupRowSupport.cursorValue(source, column) }
            }
        }
        if (source !== rootCursor) runCatching { source.close() }
        runCatching { rootCursor.close() }
        return MatrixCursor(columns, rows.size).apply { rows.forEach { addRow(it) } }
    }

    fun expandShareRecentQuery(
        method: Method,
        param: HookParam,
        parentArgumentIndex: Int,
        groupedIds: Set<String>,
        candidateListArgumentIndex: Int? = null
    ): Cursor? {
        if (groupedIds.isEmpty()) return null
        val args = param.args?.copyOf() ?: return null
        if (parentArgumentIndex !in args.indices || args[parentArgumentIndex] != null) return null
        if (candidateListArgumentIndex != null) {
            val candidates = args.getOrNull(candidateListArgumentIndex) as? List<*> ?: return null
            args[candidateListArgumentIndex] = candidates
                .asSequence()
                .filterIsInstance<String>()
                .plus(groupedIds.asSequence())
                .distinct()
                .toList()
        }
        args[parentArgumentIndex] = ""
        expanding.set(true)
        return try {
            KavaReflector.invokeOrThrow(method, param.thisObject, *args) as? Cursor
        } catch (throwable: Throwable) {
            logShareRecentExpandFailure(throwable)
            null
        } finally {
            expanding.remove()
        }
    }

    fun enterShareRecentQuery() {
        queryDepth.set((queryDepth.get() ?: 0) + 1)
    }

    fun leaveShareRecentQuery() {
        val depth = queryDepth.get() ?: return
        if (depth <= 1) queryDepth.remove() else queryDepth.set(depth - 1)
    }

    fun isShareRecentQuery(): Boolean = (queryDepth.get() ?: 0) > 0

    fun isExpandingShareRecentQuery(): Boolean = expanding.get() == true

    fun logShareRecentExpandFailure(throwable: Throwable) {
        val now = SystemClock.elapsedRealtime()
        while (true) {
            val previous = errorLogAt.get()
            if (previous != 0L && now - previous < ERROR_LOG_COOLDOWN_MS) return
            if (errorLogAt.compareAndSet(previous, now)) break
        }
        HLog.e("$TAG 展开分享最近会话查询失败: ${throwable.message}", throwable)
    }



    fun reset() {
        queryDepth.remove()
        expanding.remove()
    }

    fun shareGroupedConversationIds(
        context: android.content.Context,
        effective: Map<String, List<String>>
    ): Set<String> {
        val groups = ConversationGroupStore.load(context)
        val configured = groups.asSequence()
            .flatMap { group -> (effective[group.id] ?: group.conversationIds).asSequence() }
            .filter { it.isNotBlank() && !ConversationGroupRuntime.isVirtualTalker(it) }
            .toSet()
        val persisted = h.Hchat.hooks.api.core.WeChatApis.database()?.query(
            "SELECT username FROM rconversation WHERE parentRef LIKE ?",
            arrayOf("wxid_hchat_group_%")
        ).orEmpty().asSequence()
            .map { row -> ConversationGroupUtils.value(row, "username") }
            .filter { it.isNotBlank() && !ConversationGroupRuntime.isVirtualTalker(it) }
            .toSet()
        return persisted + configured
    }
}
