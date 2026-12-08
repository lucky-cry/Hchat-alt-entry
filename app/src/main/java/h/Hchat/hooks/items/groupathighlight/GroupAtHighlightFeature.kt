package h.Hchat.hooks.items.groupathighlight

import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext

class GroupAtHighlightFeature : BaseFeature() {
    private var runtime: GroupAtHighlightRuntime? = null

    override fun featureId(): String = ID

    override fun name(): String = "@高亮"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(GroupAtHighlightSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        runtime = GroupAtHighlightRuntime(context, ::logError)
        scheduleInstall()
        subscribe(Events.DexReady::class.java) { scheduleInstall() }
    }

    private fun scheduleInstall() {
        DexInstallScheduler.schedule(ID, name()) {
            runtime?.install() == true
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        runtime = null
    }

    companion object {
        const val ID = "group_at_highlight"
    }
}
