package h.Hchat.hooks.items.chattoolbar

import android.content.Context
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.HLog

/** 聊天工具栏运行时：在聊天输入框上方注入工具条，并把点击转给微信原生“+”面板。 */
class ChatToolbarRuntime(
    private val context: FeatureContext,
    private val log: (String, Throwable?) -> Unit
) {
    @Volatile private var installed = false

    fun install(): Boolean {
        if (installed) return true
        if (!ChatToolbarSettings.enabled(context.hostContext())) {
            HLog.d("$TAG 功能未开启，跳过安装")
            return false
        }
        // 具体注入逻辑在下一阶段实现；先保证功能骨架与设置页可用。
        HLog.d("$TAG 运行时占位安装")
        installed = true
        return true
    }

    fun destroy() {
        installed = false
    }

    companion object {
        private const val TAG = "[Hchat:ChatToolbar]"

        /** 设置保存后通知已安装的输入框重建工具栏。 */
        fun notifySettingsChanged(context: Context) {
            HLog.d("$TAG 设置已更新")
        }
    }
}
