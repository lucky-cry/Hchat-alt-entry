package h.Hchat.hooks.items.custombottombar

import android.content.Context
import h.Hchat.event.Events
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.HLog
import java.util.Collections
import java.util.WeakHashMap

class CustomBottomBarFeature : BaseFeature() {
private var runtime: CustomBottomBarRuntime? = null

override fun featureId(): String = ID

override fun name(): String = "自定义底栏"

override fun onFeatureInit(context: FeatureContext) {
    registerSettingsProvider(CustomBottomBarSettingsProvider())
    registerSettingsProvider(FloatingBottomBarSettingsProvider())
}

override fun onFeatureInstall(context: FeatureContext) {
    runtime = obtainRuntime(context)
    if (runtime?.install(allowDexSearch = false) != true) scheduleInstall()
    runtime?.refreshCurrentActivity()
    subscribe(Events.DexReady::class.java) { scheduleInstall() }
}

override fun onFeatureDestroy(context: FeatureContext) {
    runtime?.destroy()
    runtime = null
}

private fun scheduleInstall() {
    DexInstallScheduler.schedule(ID, name()) {
        val installed = runtime?.install(allowDexSearch = true) == true
        if (installed) runtime?.refreshCurrentActivity()
        installed
    }
}

companion object {
    const val ID = "custom_bottom_bar"
    const val FLOATING_BOTTOM_BAR_TAG = "Hchat:FloatingBottomBar"

    private val earlyRuntimes = Collections.synchronizedMap(
        WeakHashMap<ClassLoader, CustomBottomBarRuntime>()
    )

    @JvmStatic
    fun installEarly(context: Context, classLoader: ClassLoader?): Boolean {
        if (classLoader == null) return false
        val runtime = synchronized(earlyRuntimes) {
            earlyRuntimes[classLoader] ?: CustomBottomBarRuntime(
                context,
                classLoader,
                null,
                ::logFeatureError
            ).also { earlyRuntimes[classLoader] = it }
        }
        return runtime.install(allowDexSearch = false)
    }

    private fun obtainRuntime(context: FeatureContext): CustomBottomBarRuntime {
        val classLoader = context.hostClassLoader()
        return synchronized(earlyRuntimes) {
            earlyRuntimes.remove(classLoader)?.also { it.attachDexKit(context) }
                ?: CustomBottomBarRuntime(context, ::logFeatureError)
        }
    }

    private fun logFeatureError(message: String, throwable: Throwable?) {
        HLog.e("[Hchat:自定义底栏] $message", throwable)
    }
}
}
