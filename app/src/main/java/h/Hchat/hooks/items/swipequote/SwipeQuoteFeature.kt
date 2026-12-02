package h.Hchat.hooks.items.swipequote

import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class SwipeQuoteFeature : BaseFeature() {
    private var adapter: SwipeQuoteAdapter? = null

    override fun featureId(): String = ID

    override fun name(): String = "滑动手势"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(SwipeQuoteSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        adapter = SwipeQuoteAdapter(context, ::logFeatureError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) {
            scheduleInstall()
        }
    }

    private fun logFeatureError(message: String, throwable: Throwable?) {
        logError(message, throwable)
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            adapter?.install() == true
        }
        DexInstallScheduler.schedule(REPEAT_MENU_INSTALL_KEY, "长按菜单复读") {
            adapter?.installRepeatMenu() == true
        }
    }

    companion object {
        const val ID = "swipe_quote"
        private const val REPEAT_MENU_INSTALL_KEY = "swipe_quote:repeat_menu"
    }
}
