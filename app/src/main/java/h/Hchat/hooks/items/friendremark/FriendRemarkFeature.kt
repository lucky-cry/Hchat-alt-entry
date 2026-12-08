package h.Hchat.hooks.items.friendremark

import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class FriendRemarkFeature : BaseFeature() {
    private var runtime: FriendRemarkRuntime? = null

    override fun featureId(): String = ID

    override fun name(): String = "新好友自动备注"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(FriendRemarkSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime = FriendRemarkRuntime(context, ::logError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) { scheduleInstall() }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        runtime?.destroy()
        runtime = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            runtime?.install() == true
        }
    }

    companion object {
        const val ID = "auto_friend_remark"
    }
}
