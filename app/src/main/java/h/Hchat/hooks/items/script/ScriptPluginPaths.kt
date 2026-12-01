package h.Hchat.hooks.items.script

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** 脚本插件路径、缓存目录和文件名处理。 */
internal object ScriptPluginPaths {
    fun processScopedCacheRoot(
        context: Context,
        name: String,
        runtimeProcess: String,
        runtimeProcessName: String,
        appBrandProcess: String
    ): File {
        val root = File(context.codeCacheDir, name)
        if (runtimeProcess != appBrandProcess) return root
        val processKey = safeFileName(runtimeProcessName.ifBlank { appBrandProcess })
        return File(root, processKey)
    }

    fun resolvePluginFile(pluginDir: File, path: String): File {
        require(path.isNotBlank()) { "路径不能为空" }
        val file = File(path)
        return if (file.isAbsolute) file else File(pluginDir, path)
    }

    fun safeFileName(name: String): String {
        return name.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "plugin" }
    }

    fun safeCallbackFilePart(name: String?): String {
        return name.orEmpty()
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .ifBlank { "unknown" }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
