package h.Hchat.hooks.core

/**
 * 所有功能模块的统一接口。
 */
interface Feature {
    fun featureId(): String

    fun name(): String = featureId()

    fun isEnabled(context: FeatureContext): Boolean {
        // 默认只开启白名单内的功能，避免"装上即全量安装 Hook"拖慢微信。
        return context.configStore().getGlobalBoolean(
            featureId() + "_enabled",
            DefaultEnabledFeatures.isDefaultEnabled(featureId())
        )
    }

    @Throws(Throwable::class)
    fun onInit(context: FeatureContext) {
    }

    @Throws(Throwable::class)
    fun install(context: FeatureContext)

    fun onConfigChanged(context: FeatureContext, key: String?) {
    }

    fun onDestroy(context: FeatureContext) {
    }
}
