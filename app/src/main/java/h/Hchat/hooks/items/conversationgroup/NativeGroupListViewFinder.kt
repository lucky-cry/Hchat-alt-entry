package h.Hchat.hooks.items.conversationgroup

import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import h.Hchat.utils.KavaReflector

/**
 * 微信原生分组页的会话列表查找（8.0.80 列表字段名不稳定）。
 *
 * 先读字段 appbrandMessageLV，再扫描 fragment 字段里的 AdapterView，最后遍历视图树兜底。
 * 抽成独立对象便于 Gradle 单测覆盖视图树兜底逻辑。
 */
internal object NativeGroupListViewFinder {
    fun find(fragment: Any?): List<AdapterView<*>> {
        if (fragment == null) return emptyList()
        val found = LinkedHashMap<AdapterView<*>, String>()
        KavaReflector.readField(fragment, "appbrandMessageLV")?.let { value ->
            (value as? AdapterView<*>)?.let { found[it] = "field:appbrandMessageLV" }
        }
        runCatching {
            KavaReflector.declaredFields(fragment.javaClass).forEach { field ->
                val value = KavaReflector.readField(field, fragment) ?: return@forEach
                (value as? AdapterView<*>)?.let { found.putIfAbsent(it, "field:" + field.name) }
            }
        }
        val view = runCatching { KavaReflector.invokeMethod(fragment, "getView") as? View }.getOrNull()
        view?.let { root ->
            findInViewTree(root).forEach { list ->
                found.putIfAbsent(list, "view:" + list.javaClass.simpleName)
            }
        }
        return found.keys.toList()
    }

    /** 视图树里是否存在 RecyclerView（8.0.80 分组页可能已换成 RecyclerView，用于诊断）。 */
    fun hasRecyclerView(fragment: Any?): Boolean {
        val view = runCatching {
            h.Hchat.utils.KavaReflector.invokeMethod(fragment, "getView") as? View
        }.getOrNull() ?: return false
        val queue = ArrayDeque<View>().apply { add(view) }
        val visited = HashSet<View>()
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            if (current.javaClass.name.contains("RecyclerView")) return true
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) current.getChildAt(index)?.let(queue::add)
            }
        }
        return false
    }

    /** BFS 遍历视图树，返回所有 AdapterView（深度优先/广度优先均可，保持出现顺序）。 */
    fun findInViewTree(root: View): List<AdapterView<*>> {
        val result = ArrayList<AdapterView<*>>()
        val visited = HashSet<View>()
        val queue = ArrayDeque<View>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            (current as? AdapterView<*>)?.let(result::add)
            if (current is ViewGroup) {
                for (index in 0 until current.childCount) {
                    current.getChildAt(index)?.let(queue::add)
                }
            }
        }
        return result
    }
}
