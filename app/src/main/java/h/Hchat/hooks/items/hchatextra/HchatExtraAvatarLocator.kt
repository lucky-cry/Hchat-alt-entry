package h.Hchat.hooks.items.hchatextra

import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

/** 消息行头像定位、隐藏判断和滚动容器识别。 */
internal object HchatExtraAvatarLocator {
    private const val MASK_LAYOUT_CLASS = "com.tencent.mm.ui.base.MaskLayout"
    private const val CHATTING_AVATAR_VIEW_CLASS = "com.tencent.mm.ui.chatting.view.ChattingAvatarImageView"
    private val holderAvatarFieldCache = ConcurrentHashMap<Class<*>, Field>()

    fun configuredHidden(isSelf: Boolean, hideSelf: Boolean, hideOther: Boolean): Boolean =
        if (isSelf) hideSelf else hideOther

    fun findHolderAvatarView(holder: Any): View? {
        holderAvatarFieldCache[holder.javaClass]?.let {
            return KavaReflector.readField(it, holder) as? View
        }
        val fields = fieldsRecursive(holder.javaClass)
            .filter { View::class.java.isAssignableFrom(it.type) }
        val field = fields.firstOrNull { it.name.equals("avatarIV", ignoreCase = true) }
            ?: fields.firstOrNull { it.name.contains("avatar", ignoreCase = true) }
            ?: return null
        holderAvatarFieldCache[holder.javaClass] = field
        return KavaReflector.readField(field, holder) as? View
    }

    fun findAvatarAnchor(
        root: View,
        holder: Any,
        expectedHidden: Boolean,
        isWithinRoot: (View, View) -> Boolean
    ): AvatarDetailsAnchor? {
        val holderAvatar = findHolderAvatarView(holder)?.takeIf { isWithinRoot(it, root) }
        val avatar = holderAvatar?.takeIf {
            it.javaClass.name == CHATTING_AVATAR_VIEW_CLASS &&
                (expectedHidden || isVisibleAvatar(it))
        } ?: findChattingAvatarView(root)
            ?: holderAvatar
            ?: return null
        var child = avatar
        var relativeParent: RelativeLayout? = null
        var mask: View? = null
        val directParent = avatar.parent as? View
        while (child !== root) {
            val parent = child.parent as? ViewGroup ?: return null
            if (parent.javaClass.name == MASK_LAYOUT_CLASS) {
                mask = parent
            }
            if (parent is RelativeLayout) {
                relativeParent = parent
            }
            if (parent === root) {
                val targetParent = relativeParent ?: return null
                val hidden = expectedHidden || avatar.visibility != View.VISIBLE || mask?.layoutParams?.width == 0
                val positionView = if (hidden) mask ?: directParent ?: avatar else avatar
                return AvatarDetailsAnchor(targetParent, positionView, hidden)
            }
            if (isScrollingContainer(parent)) return null
            child = parent
        }
        return null
    }

    fun findChattingAvatarView(root: View): View? {
        findChattingAvatarView(root, visibleOnly = true)?.let { return it }
        return findChattingAvatarView(root, visibleOnly = false)
    }

    fun isScrollingContainer(view: View): Boolean {
        val name = view.javaClass.name
        return name.contains("RecyclerView") || name.contains("ListView") || name.contains("ScrollView")
    }

    private fun findChattingAvatarView(root: View, visibleOnly: Boolean): View? {
        if (root.javaClass.name == CHATTING_AVATAR_VIEW_CLASS && (!visibleOnly || isVisibleAvatar(root))) {
            return root
        }
        if (root !is ViewGroup) return null
        for (index in 0 until root.childCount) {
            findChattingAvatarView(root.getChildAt(index), visibleOnly)?.let { return it }
        }
        return null
    }

    private fun isVisibleAvatar(view: View): Boolean {
        return view.visibility == View.VISIBLE &&
            (view.width > 0 || view.measuredWidth > 0) &&
            (view.height > 0 || view.measuredHeight > 0)
    }

    private fun fieldsRecursive(clazz: Class<*>?): List<Field> {
        val fields = ArrayList<Field>()
        var current = clazz
        while (current != null && current != Any::class.java) {
            fields += KavaReflector.declaredFields(current)
            current = current.superclass
        }
        return fields
    }
}
