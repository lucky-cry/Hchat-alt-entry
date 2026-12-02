package h.Hchat.hooks.items.messageforward

import h.Hchat.event.Events
import h.Hchat.hooks.api.sns.SnsForwardContentResolver
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class MessageForwardFeature : BaseFeature() {
    private var hooker: MessageForwardHooker? = null
    private var snsHooker: SnsForwardMenuHooker? = null

    override fun featureId(): String = ID

    override fun name(): String = "转发"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(MessageForwardSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        val snsResolver = SnsForwardContentResolver(context, ::logFeatureError)
        hooker = MessageForwardHooker(context, snsResolver, ::logFeatureError)
        snsHooker = SnsForwardMenuHooker(
            context = context,
            resolver = snsResolver,
            onForward = { activity, snapshot -> hooker?.showSnsActions(activity, snapshot) },
            logger = ::logFeatureError
        )
        scheduleInstall()
        subscribe(Events.DexReady::class.java) { scheduleInstall() }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        hooker?.destroy()
        hooker = null
        snsHooker?.destroy()
        snsHooker = null
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            hooker?.install() == true
        }
        DexInstallScheduler.schedule("${ID}_sns", "朋友圈转发") {
            snsHooker?.install() == true
        }
    }

    private fun logFeatureError(message: String, throwable: Throwable?) {
        logError(message, throwable)
    }

    companion object {
        const val ID = "message_forward"
    }
}
