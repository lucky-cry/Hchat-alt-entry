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
    /**
     * 默认开启的功能。
     *
     * - `settings`：微信内设置入口本身，关掉后模块在微信里没有入口；
     * - `anti_recall`：唯一默认开启的业务功能。
     */
    val IDS = setOf(
        h.Hchat.hooks.items.settings.SettingsFeature.ID,
        "anti_recall"
    )

    private const val TAG = "[Hchat:Defaults]"
    private const val REVISION_KEY = "defaults_revision"
    private const val CURRENT_REVISION = 4

    fun isDefaultEnabled(featureId: String): Boolean = featureId in IDS

    private var ownSwitchCache: Set<String>? = null

    /**
     * 扫描模块自己的 prefs 文件，找出"用户已经把某个功能的开关打开"的功能 id。
     *
     * 背景：功能的设置页开关写在自己的 prefs 里（如 `round_avatar_enable`），
     * 而安装判断看全局 `<id>_enabled`。不打通就会出现"开关打开但功能没安装"。
     * 这里按 key 前缀匹配 featureId，一次扫描、整轮缓存。
     */
    fun hasOwnSwitchOn(context: FeatureContext, featureId: String): Boolean = runCatching {
        val cached = ownSwitchCache ?: scanOwnSwitches(context).also { ownSwitchCache = it }
        if (featureId in cached) return true
        val exact = FeatureEnableKeys.keyOf(featureId)
        return exact != null && ownSwitchKeys?.contains(exact) == true
    }.getOrDefault(false)

    private var ownSwitchKeys: Set<String>? = null

    private fun scanOwnSwitches(context: FeatureContext): Set<String> {
        val result = HashSet<String>()
        val trueKeys = HashSet<String>()
        val hostContext = context.hostContext()
        // 模块配置用的是 FastKV（kva/kvb/kvc），不在 shared_prefs 里，必须扫存储目录。
        val dir = h.Hchat.preferences.HchatStorage.storageDir(hostContext)
        val files = dir.listFiles()
        HLog.i("$TAG 扫描目录=" + dir.absolutePath + " files=" + (files?.size ?: -1))
        if (files == null) return result
        val names = files.map { it.name }
            .map { name -> name.substringBeforeLast('.') }
            .filter { it.startsWith("Hchat") }
            .distinct()
        HLog.i("$TAG 候选配置: " + names.size)
        names.forEach { name ->
            runCatching {
                val sp = h.Hchat.preferences.HchatStorage.preferences(hostContext, name)
                sp.all.forEach { (key, value) ->
                    if (value != true) return@forEach
                    trueKeys.add(key)
                    if (!key.endsWith("_enable") && !key.endsWith("_enabled")) return@forEach
                    val id = key.removeSuffix("_enabled").removeSuffix("_enable")
                    if (id.isNotBlank()) result.add(id)
                }
            }
        }
        ownSwitchKeys = trueKeys
        HLog.i("$TAG 用户已开功能开关: " + result.size + " 个 " + result.joinToString(","))
        return result
    }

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
            var removed = 0
            features.forEach { feature ->
                val id = runCatching { feature.featureId() }.getOrNull() ?: return@forEach
                if (id.isBlank()) return@forEach
                val key = id + "_enabled"
                // 设置入口是模块的唯一 UI 入口，必须强制开启（v2 迁移曾把它写成 false）。
                if (id == h.Hchat.hooks.items.settings.SettingsFeature.ID) {
                    if (!prefs.getBoolean(key, false)) {
                        store.putGlobalBoolean(key, true)
                        written++
                    }
                    return@forEach
                }
                if (prefs.contains(key)) {
                    // v4：清掉 v2 迁移写入的 false，让「功能自己的开关」重新生效
                    // （否则全局 false 会短路，设置页开开关也不安装）。
                    if (!prefs.getBoolean(key, false) && !isDefaultEnabled(id)) {
                        prefs.edit().remove(key).apply()
                        removed++
                    }
                    return@forEach
                }
                store.putGlobalBoolean(key, isDefaultEnabled(id))
                written++
            }
            prefs.edit().putInt(REVISION_KEY, CURRENT_REVISION).apply()
            HLog.i("$TAG 默认值迁移完成: revision=$CURRENT_REVISION written=$written removed=$removed")
        }.onFailure {
            HLog.e("$TAG 默认值迁移失败", it)
        }
    }
}
