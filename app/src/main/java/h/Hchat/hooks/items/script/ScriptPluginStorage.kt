package h.Hchat.hooks.items.script

import android.content.Context
import java.io.File

/** 脚本插件根目录。 */
internal object ScriptPluginStorage {
    fun scriptDir(context: Context): File {
        val appContext = context.applicationContext ?: context
        val mediaRoot = try {
            appContext.externalMediaDirs?.firstOrNull { it != null }
        } catch (_: Throwable) {
            null
        }
        val root = mediaRoot ?: File("/storage/emulated/0/Android/media/${appContext.packageName}")
        return File(root, "Hchat/脚本插件")
    }

    fun ensureDirs(context: Context): File {
        val dir = scriptDir(context)
        if (!dir.isDirectory) dir.mkdirs()
        return dir
    }
}
