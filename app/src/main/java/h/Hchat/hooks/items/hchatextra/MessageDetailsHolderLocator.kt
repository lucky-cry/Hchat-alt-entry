package h.Hchat.hooks.items.hchatextra

import android.view.View
import android.widget.TextView
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

/** Message 详情 holder 根 View 定位。 */
internal object MessageDetailsHolderLocator {
    private val rootFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val rootMissing = ConcurrentHashMap.newKeySet<Class<*>>()

    fun findRootView(holder: Any): View? {
        val clazz = holder.javaClass
        rootFieldCache[clazz]?.let { return KavaReflector.readField(it, holder) as? View }
        if (rootMissing.contains(clazz)) return null
        (KavaReflector.readField(holder, "itemView") as? View)?.let { view ->
            findItemViewField(clazz)?.let { field -> rootFieldCache[clazz] = field }
            return view
        }
        val field = findRootField(clazz)
        if (field == null) {
            rootMissing.add(clazz)
            return null
        }
        rootFieldCache[clazz] = field
        return KavaReflector.readField(field, holder) as? View
    }

    fun findItemViewField(clazz: Class<*>): Field? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            KavaReflector.declaredFields(current).firstOrNull { it.name == "itemView" }?.let { return it }
            current = current.superclass
        }
        return null
    }

    fun findRootField(clazz: Class<*>): Field? {
        rootFieldCache[clazz]?.let { return it }
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            val field = KavaReflector.declaredFields(current).firstOrNull {
                it.name == "itemView" || it.type == View::class.java
            }
            if (field != null) {
                rootFieldCache[clazz] = field
                return field
            }
            current = current.superclass
        }
        return null
    }

    fun findHolderTextView(holder: Any, fieldName: String, cache: ConcurrentHashMap<Class<*>, Field>): TextView? {
        cache[holder.javaClass]?.let { return KavaReflector.readField(it, holder) as? TextView }
        val field = HchatExtraReflection.fieldsRecursive(holder.javaClass).firstOrNull {
            it.name == fieldName && TextView::class.java.isAssignableFrom(it.type)
        } ?: return null
        cache[holder.javaClass] = field
        return KavaReflector.readField(field, holder) as? TextView
    }

    fun findHolderView(
        holder: Any,
        fieldName: String,
        cache: ConcurrentHashMap<Class<*>, Field>
    ): View? {
        cache[holder.javaClass]?.let { return KavaReflector.readField(it, holder) as? View }
        val field = HchatExtraReflection.fieldsRecursive(holder.javaClass).firstOrNull {
            it.name == fieldName && View::class.java.isAssignableFrom(it.type)
        } ?: return null
        cache[holder.javaClass] = field
        return KavaReflector.readField(field, holder) as? View
    }


    private val timeFieldCache = ConcurrentHashMap<Class<*>, Field>()

    fun findTimeTextView(holder: Any): TextView? =
        findHolderTextView(holder, "timeTV", timeFieldCache)

    fun isMessageDetailsHolder(holder: Any, root: View): Boolean {
        val timeView = findTimeTextView(holder) ?: return false
        return MessageDetailsViewSupport.isViewWithinRoot(timeView, root)
    }
}
