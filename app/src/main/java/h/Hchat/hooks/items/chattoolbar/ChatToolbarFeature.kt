package h.Hchat.hooks.items.chattoolbar

import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class ChatToolbarFeature : BaseFeature() {
    private var runtime: ChatToolbarRuntime? = null

    override fun featureId(): String = ID

    override fun name(): String = "聊天工具栏"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(ChatToolbarSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime = ChatToolbarRuntime(context, ::logFeatureError)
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

    private fun logFeatureError(message: String, throwable: Throwable?) {
        logError(message, throwable)
    }

    companion object {
        const val ID = "chat_toolbar"
    }
}
