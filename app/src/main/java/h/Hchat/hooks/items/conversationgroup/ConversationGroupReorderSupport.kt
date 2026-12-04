package h.Hchat.hooks.items.conversationgroup

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import h.Hchat.utils.HLog

/** 分组列表排序辅助。 */
internal object ConversationGroupReorderSupport {
    private const val CONVERSATION_TOP_FLAG = 1L shl 62

    fun reorderNativeGroupCursor(
        context: Context,
        parentTalker: String,
        cursor: Cursor,
        virtualTalkerOf: (String) -> String,
        isVirtual: (String?) -> Boolean
    ): Cursor {
        val groups = ConversationGroupStore.load(context)
        val parent = groups.firstOrNull { virtualTalkerOf(it.id) == parentTalker }
        val pinned = parent?.pinnedConversationIds.orEmpty()
        val bottom = parent?.bottomConversationIds.orEmpty()
        val conversationOrder = parent?.conversationOrderIds.orEmpty()
        if (cursor.count <= 0) return cursor
        val usernameIndex = cursor.getColumnIndex("username")
        if (usernameIndex < 0) return cursor
        val flagIndex = cursor.getColumnIndex("flag")
        val pinnedRanks = pinned.withIndex().associate { (index, talker) -> talker to index }
        val bottomRanks = bottom.withIndex().associate { (index, talker) -> talker to index }
        val customRanks = conversationOrder.withIndex().associate { (index, talker) -> talker to index }
        val columns = cursor.columnNames
        val rows = arrayListOf<Triple<Int, Int, Array<Any?>>>()
        var originalIndex = 0
        while (cursor.moveToNext()) {
            val row = Array<Any?>(columns.size) { column -> ConversationGroupRowSupport.cursorValue(cursor, column) }
            val talker = row[usernameIndex]?.toString().orEmpty()
            if (flagIndex >= 0) {
                val originalFlag = (row[flagIndex] as? Number)?.toLong() ?: 0L
                row[flagIndex] = if (talker in pinnedRanks) {
                    originalFlag or CONVERSATION_TOP_FLAG
                } else {
                    originalFlag and CONVERSATION_TOP_FLAG.inv()
                }
            }
            val section = when (talker) {
                in pinnedRanks -> 0
                in bottomRanks -> 2
                else -> 1
            }
            val rank = if (customRanks.isNotEmpty()) {
                customRanks[talker] ?: customRanks.size + originalIndex
            } else {
                when (section) {
                    0 -> pinnedRanks[talker] ?: originalIndex
                    2 -> bottomRanks[talker] ?: originalIndex
                    else -> originalIndex
                }
            }
            rows += Triple(section, rank, row)
            originalIndex++
        }
        runCatching { cursor.close() }
        val orderedRows = if (customRanks.isEmpty()) {
            rows.sortedWith(
                compareBy<Triple<Int, Int, Array<Any?>>> { it.first }.thenBy { it.second }
            )
        } else {
            (0..2).flatMap { section ->
                val sectionRows = rows.filter { it.first == section }
                val orderedConversations = sectionRows
                    .filterNot { row ->
                        isVirtual(row.third[usernameIndex]?.toString())
                    }
                    .sortedBy { it.second }
                    .iterator()
                sectionRows.map { row ->
                    if (isVirtual(row.third[usernameIndex]?.toString())) {
                        row
                    } else {
                        orderedConversations.next()
                    }
                }
            }
        }
        val reordered = MatrixCursor(columns, rows.size).apply {
            orderedRows.forEach { addRow(it.third) }
        }
        val childGroups = parent?.let { target -> groups.filter { it.parentId == target.id } }.orEmpty()
        return reorderVirtualGroupRows(reordered, childGroups, virtualTalkerOf)
    }

    fun reorderVirtualGroupRows(
        cursor: Cursor,
        siblings: List<ConversationGroup>,
        virtualTalkerOf: (String) -> String
    ): Cursor {
        if (cursor.count <= 1 || siblings.size <= 1) return cursor
        val usernameIndex = cursor.getColumnIndex("username")
        if (usernameIndex < 0) return cursor
        val timeIndex = cursor.getColumnIndex("conversationTime")
        val columns = cursor.columnNames
        val rows = arrayListOf<Array<Any?>>()
        val groupPositions = arrayListOf<Int>()
        val siblingTalkers = siblings.map { virtualTalkerOf(it.id) }.toSet()
        while (cursor.moveToNext()) {
            val row = Array<Any?>(columns.size) { column -> ConversationGroupRowSupport.cursorValue(cursor, column) }
            val talker = row[usernameIndex]?.toString().orEmpty()
            if (talker in siblingTalkers) groupPositions += rows.size
            rows += row
        }
        // 根分组按“置顶优先，其次最新会话时间倒序”排序；置顶组之间保持用户配置顺序。
        val timeByTalker = rows.associate { row ->
            (row[usernameIndex]?.toString().orEmpty()) to
                ((row.getOrNull(timeIndex) as? Number)?.toLong() ?: 0L)
        }
        val ordered = siblings
            .sortedWith(Comparator { left, right ->
                if (left.pinned != right.pinned) return@Comparator if (left.pinned) -1 else 1
                if (left.pinned) return@Comparator left.order.compareTo(right.order)
                val leftTime = timeByTalker[virtualTalkerOf(left.id)] ?: 0L
                val rightTime = timeByTalker[virtualTalkerOf(right.id)] ?: 0L
                if (leftTime != rightTime) return@Comparator rightTime.compareTo(leftTime)
                left.order.compareTo(right.order)
            })
        HLog.d("[Hchat:ConversationGroup] 分组排序: " + ordered.map { group ->
            virtualTalkerOf(group.id).takeLast(6) + "@" + (timeByTalker[virtualTalkerOf(group.id)] ?: 0L)
        }.joinToString(", "))
        val ranks = ordered
            .mapIndexed { index, group -> virtualTalkerOf(group.id) to index }
            .toMap()
        if (groupPositions.size <= 1) {
            cursor.moveToPosition(-1)
            return cursor
        }
        val orderedGroups = groupPositions
            .map(rows::get)
            .sortedBy { row -> ranks[row[usernameIndex]?.toString().orEmpty()] ?: Int.MAX_VALUE }
        groupPositions.forEachIndexed { index, position -> rows[position] = orderedGroups[index] }
        runCatching { cursor.close() }
        return MatrixCursor(columns, rows.size).apply { rows.forEach { addRow(it) } }
    }

    internal data class RootRowInfo(val talker: String, val time: Long, val flag: Long)

    /**
     * 根分组目标顺序：置顶会话/置顶分组保持原生段；非置顶分组按最新会话时间
     * 插回普通会话中间，真实会话相对顺序不变。
     */
    fun reorderRootIndexes(rows: List<RootRowInfo>, groupPinned: Map<String, Boolean>): List<Int> {
        val pending = rows.indices
            .filter { groupPinned[rows[it].talker] == false }
            .sortedWith(
                compareByDescending<Int> { rows[it].time }
                    .thenBy { rows[it].talker }
            )
        if (pending.isEmpty()) return rows.indices.toList()
        val order = arrayListOf<Int>()
        var next = 0
        rows.forEachIndexed { index, row ->
            if (groupPinned[row.talker] == false) return@forEachIndexed
            val pinnedReal = (row.flag and (1L shl 62)) != 0L
            if (!pinnedReal) {
                while (next < pending.size && rows[pending[next]].time >= row.time) {
                    order += pending[next]
                    next++
                }
            }
            order += index
        }
        while (next < pending.size) {
            order += pending[next]
            next++
        }
        return order
    }

    fun reorderRootGroupRows(
        cursor: Cursor,
        rootGroups: List<ConversationGroup>,
        virtualTalkerOf: (String) -> String
    ): Cursor {
        if (cursor.count <= 1 || rootGroups.isEmpty()) return cursor
        val usernameIndex = cursor.getColumnIndex("username")
        val timeIndex = cursor.getColumnIndex("conversationTime")
        val flagIndex = cursor.getColumnIndex("flag")
        if (usernameIndex < 0 || timeIndex < 0) return cursor
        val groupPinned = rootGroups.associate { virtualTalkerOf(it.id) to it.pinned }
        val columns = cursor.columnNames
        val rows = arrayListOf<Array<Any?>>()
        val infos = arrayListOf<RootRowInfo>()
        while (cursor.moveToNext()) {
            val row = Array<Any?>(columns.size) { column -> ConversationGroupRowSupport.cursorValue(cursor, column) }
            val talker = row[usernameIndex]?.toString().orEmpty()
            rows += row
            infos += RootRowInfo(
                talker = talker,
                time = (row.getOrNull(timeIndex) as? Number)?.toLong() ?: 0L,
                flag = (row.getOrNull(flagIndex) as? Number)?.toLong() ?: 0L
            )
        }
        val order = reorderRootIndexes(infos, groupPinned)
        if (order.indices.all { order[it] == it }) {
            cursor.moveToPosition(-1)
            return cursor
        }
        val groupCount = groupPinned.values.count { !it }
        HLog.d(
            "[Hchat:ConversationGroup] 首页分组混排: groups=" + groupCount +
                " order=" + order.joinToString(",")
        )
        runCatching { cursor.close() }
        return MatrixCursor(columns, order.size).apply {
            order.forEach { addRow(rows[it]) }
        }
    }

}
