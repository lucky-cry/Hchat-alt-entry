package h.Hchat.utils

import android.content.Context
import h.Hchat.preferences.HchatStorage

/** 清理 /data/user/0/com.tencent.mm/Hchat 下的模块配置、缓存、日志和崩溃记录。 */
object HchatConfigCleaner {
    fun clearAll(context: Context): Result<Long> = runCatching {
        val dir = HchatStorage.storageDir(context)
        HchatStorage.closeAll()
        HLog.stopFileLogging()
        val released = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        dir.listFiles()?.forEach { child ->
            if (!child.deleteRecursively()) error("无法删除 ${child.name}")
        }
        if (dir.listFiles()?.isNotEmpty() == true) error("模块目录未完全清理")
        released
    }
}
