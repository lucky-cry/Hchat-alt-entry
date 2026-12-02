package h.Hchat.hooks.items.voiceforward

import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class VoiceForwardFeature : BaseFeature() {
    private var hooker: VoiceForwardHooker? = null

    override fun featureId(): String = ID

    override fun name(): String = "语音转发保存"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(VoiceForwardSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        hooker = VoiceForwardHooker(context, ::logFeatureError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) {
            scheduleInstall()
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker?.shutdown()
        hooker = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            hooker?.install() == true
        }
    }

    private fun logFeatureError(message: String, throwable: Throwable?) {
        logError(message, throwable)
    }

    companion object {
        const val ID = "voice_forward"
    }
}
