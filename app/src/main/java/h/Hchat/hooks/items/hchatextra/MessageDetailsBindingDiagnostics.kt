package h.Hchat.hooks.items.hchatextra

import android.view.View
import h.Hchat.utils.HLog
import java.util.concurrent.ConcurrentHashMap

/** 消息详情绑定失败诊断。 */
internal object MessageDetailsBindingDiagnostics {
    private val failureKeys = ConcurrentHashMap.newKeySet<String>()

    fun logFailure(reason: String, holder: Any, root: View) {
        val key = "$reason|${holder.javaClass.name}"
        if (!failureKeys.add(key)) return
        val hasTime = MessageDetailsHolderLocator.findTimeTextView(holder) != null
        val hasAvatar = HchatExtraAvatarLocator.findHolderAvatarView(holder) != null ||
            HchatExtraAvatarLocator.findChattingAvatarView(root) != null
        val hasClickArea = MessageDetailsContentViewLocator.findClickArea(holder) != null
        HLog.e(
            "[Hchat:HchatExtra] 消息详情绑定失败 reason=$reason holder=${holder.javaClass.name} " +
                "root=${root.javaClass.name} time=$hasTime avatar=$hasAvatar clickArea=$hasClickArea"
        )
    }
}
