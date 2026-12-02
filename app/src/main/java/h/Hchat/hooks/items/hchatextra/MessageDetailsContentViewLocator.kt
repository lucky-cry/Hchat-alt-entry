package h.Hchat.hooks.items.hchatextra

import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** Message 详情底部内容 View 定位。 */
internal object MessageDetailsContentViewLocator {
    private val holderClickAreaFieldCache = ConcurrentHashMap<Class<*>, Field>()
    private val holderMainContainerMethodCache = ConcurrentHashMap<Class<*>, Method>()
    private val holderWithoutMainContainerMethod = ConcurrentHashMap.newKeySet<Class<*>>()
    private val holderContentFieldCache = ConcurrentHashMap<Class<*>, List<Field>>()

    fun MessageDetailsContentViewLocator.holderMainContentView(holder: Any, parent: ViewGroup): View? {
        val holderClass = holder.javaClass
        val method = holderMainContainerMethodCache[holderClass] ?: run {
            if (holderWithoutMainContainerMethod.contains(holderClass)) return null
            val resolved = HchatExtraReflection.methodsRecursive(holderClass).firstOrNull { candidate ->
                candidate.name == "getMainContainerView" &&
                    candidate.parameterTypes.isEmpty() &&
                    View::class.java.isAssignableFrom(candidate.returnType)
            }
            if (resolved == null) {
                holderWithoutMainContainerMethod += holderClass
                return null
            }
            holderMainContainerMethodCache[holderClass] = resolved
            resolved
        }
        val view = KavaReflector.invoke(method, holder) as? View ?: return null
        if (view.visibility == View.GONE || !MessageDetailsViewSupport.isViewWithinRoot(view, parent)) return null
        val clickArea = MessageDetailsHolderLocator.findHolderView(holder, "clickArea", holderClickAreaFieldCache)
        if (view === clickArea && !MessageDetailsViewSupport.hasMessageSizedBounds(view, parent)) return null
        return view
    }

    fun avatarDetailsContentView(holder: Any, parent: RelativeLayout): View? {
        MessageDetailsContentViewLocator.holderMainContentView(holder, parent)?.let { return it }
        return MessageDetailsContentViewLocator.messageContentView(holder, parent)
    }

    fun MessageDetailsContentViewLocator.messageContentView(holder: Any, parent: ViewGroup, excluded: View? = null): View? {
        val rootView = MessageDetailsHolderLocator.findRootView(holder)
        val clickArea = MessageDetailsHolderLocator.findHolderView(holder, "clickArea", holderClickAreaFieldCache)
        val fields = holderContentFieldCache.getOrPut(holder.javaClass) {
            HchatExtraReflection.fieldsRecursive(holder.javaClass)
                .filter { View::class.java.isAssignableFrom(it.type) }
                .filterNot { MessageDetailsViewSupport.isAuxiliaryMessageViewField(it.name) }
        }
        return fields
            .asSequence()
            .mapNotNull { KavaReflector.readField(it, holder) as? View }
            .distinct()
            .filter {
                it !== excluded && it !== rootView && it !== clickArea &&
                    it.visibility != View.GONE && MessageDetailsViewSupport.isViewWithinRoot(it, parent)
            }
            .maxByOrNull { MessageDetailsViewSupport.viewScoreForBottomDetails(it) }
            ?.takeIf { MessageDetailsViewSupport.viewScoreForBottomDetails(it) > 0 }
    }



    fun findClickArea(holder: Any): View? =
        MessageDetailsHolderLocator.findHolderView(holder, "clickArea", holderClickAreaFieldCache)
}
