package h.Hchat.hooks.core

/**
 * 所有功能模块的统一接口。
 */
interface Feature {
    fun featureId(): String

    fun name(): String = featureId()

    fun isEnabled(context: FeatureContext): Boolean {
        // 1) 全局开关优先：显式设置过就按设置走。
        val key = featureId() + "_enabled"
        val prefs = context.configStore().getGlobalPrefs()
        if (prefs.contains(key)) return prefs.getBoolean(key, false)
        // 2) 白名单功能默认开启。
        if (DefaultEnabledFeatures.isDefaultEnabled(featureId())) return true
        // 3) 兼容各功能自己的开关：设置页的开关写在各功能自己的 prefs 里
        //    （如 round_avatar_enable），用户打开后必须能安装，否则"开关无效"。
        return DefaultEnabledFeatures.hasOwnSwitchOn(context, featureId())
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
