package h.Hchat.hooks.items.voicecountdown

import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class VoiceCountdownFeature : BaseFeature() {
    private var runtime: VoiceCountdownRuntime? = null

    override fun featureId(): String = ID

    override fun name(): String = "语音播放倒计时"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(VoiceCountdownSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime = VoiceCountdownRuntime(context)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) { scheduleInstall() }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        runtime?.destroy()
        runtime = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) { runtime?.install() == true }
    }

    companion object {
        const val ID = "voice_countdown"
    }
}
