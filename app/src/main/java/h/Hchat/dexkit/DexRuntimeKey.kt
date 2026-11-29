package h.Hchat.dexkit

import android.content.Context
import h.Hchat.BuildConfig
import h.Hchat.hooks.api.runtime.WeChatVersionApi

/** DexFinder 运行时缓存身份与展示用短 key。 */
internal object DexRuntimeKey {
    @JvmStatic
    fun build(context: Context?, loader: ClassLoader?): String {
        // 模块版本指纹必须进入缓存身份：解析代码/目标集合变化后不能复用旧快照。
        return WeChatVersionApi.buildCacheKey(context, loader) +
            "|hchat:" + BuildConfig.VERSION_CODE + ":" + BuildConfig.VERSION_NAME
    }

    @JvmStatic
    fun shortKey(key: String?): String {
        if (key == null) return ""
        return if (key.length <= 80) key else key.substring(0, 80) + "..."
    }
}
