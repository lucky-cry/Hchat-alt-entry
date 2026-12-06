package h.Hchat.hooks.items.stepmodify

import android.os.Handler
import android.os.Looper
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.HLog

/** 修改步数：按设置的步数上报微信运动，可每天自动上传一次。 */
internal class StepModifyRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val host = context.hostContext()
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        if (!StepModifySettings.autoDaily(host)) return
        if (StepModifySettings.uploadedToday(host)) return
        main.postDelayed({ upload(StepModifySettings.resolveSteps(host), "auto") }, AUTO_UPLOAD_DELAY_MS)
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
    }

    private fun upload(steps: Int, source: String) {
        val api = WeChatApis.messages()
        if (api == null) {
            logger("修改步数: 消息 API 未就绪", null)
            return
        }
        val ok = runCatching { api.uploadDeviceStep(steps.toLong()) }.getOrElse {
            logger("修改步数: 上传异常", it)
            false
        }
        if (ok) {
            StepModifySettings.markUploaded(host)
            HLog.d("$TAG 步数上传成功($source): steps=$steps")
        } else {
            HLog.e("$TAG 步数上传失败($source): steps=$steps", null)
        }
    }

    companion object {
        const val TAG = "[Hchat:StepModify]"
        private const val AUTO_UPLOAD_DELAY_MS = 4_000L
    }
}
