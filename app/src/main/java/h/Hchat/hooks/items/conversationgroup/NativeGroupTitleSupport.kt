package h.Hchat.hooks.items.conversationgroup

import android.content.Context
import android.widget.Adapter
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector

/** 微信原生分组页标题更新。 */
internal object NativeGroupTitleSupport {
    private const val TAG = "[Hchat:ConversationGroup]"

    fun updateNativeGroupTitle(fragment: Any?, context: Context) {
        val target = fragment ?: return
        val talker = nativeGroupTalker(target) ?: return
        val groupName = ConversationGroupStore.load(context)
            .firstOrNull { ConversationGroupRuntime.virtualTalker(it.id) == talker }
            ?.name ?: return
        setNativeGroupTitle(target, talker, groupName, KavaReflector.readField(target, "adapter"))
    }

    fun setNativeGroupTitle(target: Any, talker: String, groupName: String, adapter: Any?) {
        val count = (adapter as? Adapter)?.count
        val title = count?.let { "$groupName ($it)" } ?: groupName
        val titleMethod = KavaReflector.findMethodRecursive(
            target.javaClass,
            "setMMTitle",
            String::class.java
        )
        if (!KavaReflector.invokeSuccessfully(titleMethod, target, title)) {
            HLog.e("$TAG 设置微信原生分组页标题失败: talker=$talker title=$title")
        }
    }

    fun nativeGroupTalker(fragment: Any?): String? {
        if (fragment == null) return null
        val getterValue = KavaReflector.invokeMethod(fragment, "getUserName") as? String
        if (ConversationGroupRuntime.isVirtualTalker(getterValue)) return getterValue
        val fieldValue = KavaReflector.readField(fragment, "superUsername") as? String
        return fieldValue?.takeIf(ConversationGroupRuntime::isVirtualTalker)
    }


}
