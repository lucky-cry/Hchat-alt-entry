package h.Hchat.hooks.core

import h.Hchat.utils.HLog

/**
 * 默认开启的功能白名单。
 *
 * 背景：`Feature.isEnabled` 原先默认 true，导致用户只装模块、不改任何设置时，
 * 97 个功能里 59 个都会安装 Hook（启动 30 秒内约 79 次 DexInstall），
 * 明显拖慢微信。现在改为「只有白名单默认开启」。
 *
 * 需要调整默认行为时只改这里的 [IDS]。
 */
object DefaultEnabledFeatures {
    /** 默认开启：只保留防撤回。 */
    val IDS = setOf("anti_recall")

    private const val TAG = "[Hchat:Defaults]"
    private const val REVISION_KEY = "defaults_revision"
    private const val CURRENT_REVISION = 2

    fun isDefaultEnabled(featureId: String): Boolean = featureId in IDS

    /**
     * 把新默认值物化到配置里，只执行一次。
     *
     * - 只给「配置里还没有显式键」的功能写默认值，用户手动开过的不动；
     * - 物化后设置页开关状态与运行行为一致（不会出现开关显示开但功能没跑）。
     */
    fun migrateOnce(context: FeatureContext, features: List<Feature>) {
        val store = context.configStore()
        runCatching {
            val prefs = store.getGlobalPrefs()
            if (prefs.getInt(REVISION_KEY, 0) >= CURRENT_REVISION) return
            var written = 0
            features.forEach { feature ->
                val id = runCatching { feature.featureId() }.getOrNull() ?: return@forEach
                if (id.isBlank()) return@forEach
                val key = id + "_enabled"
                if (prefs.contains(key)) return@forEach
                store.putGlobalBoolean(key, isDefaultEnabled(id))
                written++
            }
            prefs.edit().putInt(REVISION_KEY, CURRENT_REVISION).apply()
            HLog.i("$TAG 默认值迁移完成: revision=$CURRENT_REVISION written=$written")
        }.onFailure {
            HLog.e("$TAG 默认值迁移失败", it)
        }
    }
}
