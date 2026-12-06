package h.Hchat.hooks.items.videotovoice

import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.FeatureContext

class VideoToVoiceFeature : BaseFeature() {
    private var runtime: VideoToVoiceRuntime? = null

    override fun featureId(): String = ID

    override fun name(): String = "视频转语音"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(VideoToVoiceSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime = VideoToVoiceRuntime(context, ::logError).also { it.install() }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        runtime?.destroy()
        runtime = null
    }

    companion object {
        const val ID = "video_to_voice"
    }
}
